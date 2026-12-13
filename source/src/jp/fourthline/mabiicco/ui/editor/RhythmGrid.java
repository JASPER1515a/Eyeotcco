package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javax.swing.*;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mmlTools.core.MMLTickTable;
import static jp.fourthline.mabiicco.ui.editor.CustomRhythm.MIN;

/** One bar of three independent voices. Grid resolution affects the pencil, never imported notes. */
final class RhythmGrid extends JComponent implements Scrollable {
    private static final long serialVersionUID = 1L;
    private static final int QUARTER = MMLTickTable.TPQN;
    private static final int GUTTER = 72, HEADER = 26;
    private final Runnable changed;
    private Bar bar = Bar.empty(4 * QUARTER);
    private int step = QUARTER / 4, volume = 8;
    private int part = -1, anchor, cursor;
    private boolean erase;

    RhythmGrid(Runnable changed) {
        this.changed = Objects.requireNonNull(changed);
        setFont(UIManager.getFont("Label.font"));
        setOpaque(true);
        setAutoscrolls(true);
        setToolTipText("");
        var mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!isEnabled() || (!SwingUtilities.isLeftMouseButton(e) && !SwingUtilities.isRightMouseButton(e))) return;
                part = rowAt(e);
                if (part < 0) return;
                anchor = cursor = tick(e.getX());
                erase = SwingUtilities.isRightMouseButton(e);
                repaint();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (part < 0) return;
                cursor = tick(e.getX());
                scrollRectToVisible(new Rectangle(e.getX() - GUTTER, 0, GUTTER + 1, HEADER));
                repaint();
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (part < 0) return;
                cursor = tick(e.getX());
                int row = part;
                part = -1;
                if (isEnabled()) {
                    var hits = new ArrayList<>(bar.parts().get(row));
                    hits.removeIf(RhythmGrid.this::overlaps);
                    if (!erase) {
                        hits.add(new Hit(start(), end() - start(), volume));
                        hits.sort(Comparator.comparingInt(Hit::start));
                    }
                    replace(row, hits);
                }
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    void setBar(Bar value) {
        bar = Objects.requireNonNull(value);
        part = -1;
        revalidate();
        repaint();
    }

    Bar bar() { return bar; }

    void setStep(int ticks) {
        if (ticks < MIN) throw new IllegalArgumentException();
        step = ticks;
        part = -1;
        revalidate();
        repaint();
    }

    void setVolume(int value) {
        if (value < 1 || value > 15) throw new IllegalArgumentException();
        volume = value;
    }

    void clearPart(int index) {
        part = -1;
        replace(index, List.of());
        repaint();
    }

    private void replace(int row, List<Hit> hits) {
        if (hits.equals(bar.parts().get(row))) return;
        var parts = new ArrayList<>(bar.parts());
        parts.set(row, hits);
        bar = new Bar(bar.ticks(), parts);
        changed.run();
    }

    private int x(int tick) { return GUTTER + (int)((long)tick * (getWidth() - GUTTER) / bar.ticks()); }
    private int y(int row) { return HEADER + row * (getHeight() - HEADER) / 3; }
    private int tick(int x) {
        int pixel = Math.max(0, Math.min(getWidth() - GUTTER - 1, x - GUTTER));
        return (int)(((pixel + 1L) * bar.ticks() - 1) / Math.max(1, getWidth() - GUTTER));
    }

    private int rowAt(MouseEvent e) {
        if (e.getX() < getVisibleRect().x + GUTTER || e.getX() >= getWidth() || e.getY() < HEADER) return -1;
        for (int row = 0; row < 3; row++) if (e.getY() < y(row + 1)) return row;
        return -1;
    }

    // A small remainder at the right edge belongs to the previous playable cell.
    private int cell(int tick) { return Math.min(tick, bar.ticks() - MIN) / step * step; }
    private int start() { return erase ? Math.min(anchor, cursor) : cell(Math.min(anchor, cursor)); }
    private int end() {
        if (erase) return Math.max(anchor, cursor) + 1;
        int last = cell(Math.max(anchor, cursor));
        return bar.ticks() - last - step < MIN ? bar.ticks() : last + step;
    }
    private boolean overlaps(Hit h) { return h.start() < end() && h.end() > start(); }

    @Override public String getToolTipText(MouseEvent e) {
        int row = rowAt(e);
        if (row < 0) return null;
        int t = tick(e.getX());
        for (Hit hit : bar.parts().get(row)) {
            if (hit.start() <= t && t < hit.end()) {
                return text("Start %d · Length %d ticks · V%d", "시작 %d틱 · 길이 %d틱 · V%d", "開始 %d · 長さ %dティック · V%d")
                        .formatted(hit.start(), hit.length(), hit.volume());
            }
        }
        return text("Click to add, drag to extend, right-click to erase.",
                "클릭으로 입력 · 드래그로 길이 지정 · 우클릭으로 삭제",
                "クリックで入力、ドラッグで長さを指定、右クリックで削除");
    }

    @Override public Dimension getPreferredSize() {
        int cells = (bar.ticks() - MIN) / step + 1;
        return new Dimension(GUTTER + Math.max(bar.ticks(), 32 * cells), 168);
    }
    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(640, 168); }
    @Override public boolean getScrollableTracksViewportWidth() {
        return getParent() instanceof JViewport v && v.getWidth() >= getPreferredSize().width;
    }
    @Override public boolean getScrollableTracksViewportHeight() { return true; }
    @Override public int getScrollableUnitIncrement(Rectangle r, int axis, int direction) { return 32; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int axis, int direction) { return Math.max(32, r.width - GUTTER - 32); }

    private static void centered(Graphics2D g, String s, int left, int top, int width, int height) {
        var fm = g.getFontMetrics();
        int w = fm.stringWidth(s);
        if (w + 2 <= width) g.drawString(s, left + (width - w) / 2, top + (height - fm.getHeight()) / 2 + fm.getAscent());
    }

    @Override protected void paintComponent(Graphics graphics) {
        var g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color paper = UIManager.getColor("Table.background");
            Color panel = UIManager.getColor("Panel.background");
            Color ink = UIManager.getColor("Label.foreground");
            Color line = UIManager.getColor("Table.gridColor");
            Color accent = UIManager.getColor("Eyeotcco.accent");
            if (accent == null) accent = ink;
            g.setColor(panel);
            g.fillRect(0, 0, getWidth(), getHeight());
            // Quarter-note ruler. The smaller ticks show the chosen input resolution.
            for (int i = 0; i < bar.ticks(); i += QUARTER) {
                int w = x(Math.min(i + QUARTER, bar.ticks())) - x(i);
                if ((i / QUARTER) % 2 == 0) {
                    g.setColor(paper);
                    g.fillRect(x(i), HEADER, w, getHeight() - HEADER);
                }
                g.setColor(ink);
                g.drawString(Integer.toString(i / QUARTER + 1), x(i) + 5, HEADER - 7);
                g.setColor(line);
                g.drawLine(x(i), 0, x(i), getHeight());
            }
            g.setColor(line);
            for (int i = step; i <= bar.ticks() - MIN; i += step) {
                if (i % QUARTER != 0) g.drawLine(x(i), HEADER - 4, x(i), getHeight());
            }
            for (int row = 0; row < 3; row++) {
                for (Hit hit : bar.parts().get(row)) {
                    if (row == part && overlaps(hit)) continue;
                    paintNote(g, row, hit, accent, ink);
                }
                if (row == part && !erase) paintNote(g, row, new Hit(start(), end() - start(), volume), accent, ink);
            }
            // Keep the three part labels visible while scrolling through fine divisions.
            int left = getVisibleRect().x;
            g.setColor(panel);
            g.fillRect(left, 0, GUTTER, getHeight());
            for (int row = 0; row < 3; row++) {
                g.setColor(ink);
                centered(g, text("Part %d", "%d파트", "パート%d").formatted(row + 1),
                        left, y(row), GUTTER, y(row + 1) - y(row));
                g.setColor(line);
                g.drawLine(left, y(row), getWidth(), y(row));
            }
            g.drawLine(left + GUTTER, 0, left + GUTTER, getHeight());
        } finally {
            g.dispose();
        }
    }

    private void paintNote(Graphics2D g, int row, Hit hit, Color accent, Color ink) {
        int left = x(hit.start()) + 1;
        int top = y(row) + 4;
        int w = Math.max(1, x(hit.end()) - left - 1);
        int h = Math.max(1, y(row + 1) - top - 4);
        g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 52));
        g.fillRoundRect(left, top, w, h, 6, 6);
        g.setColor(accent);
        g.drawRoundRect(left, top, w - 1, h - 1, 6, 6);
        if (w > 6) g.fillRect(left + 3, top + h - 5, Math.max(1, (w - 6) * hit.volume() / 15), 2);
        g.setColor(ink);
        String label = "V" + hit.volume();
        if (g.getFontMetrics().stringWidth(label) + 2 > w) label = Integer.toString(hit.volume());
        centered(g, label, left, top, w, h - 3);
    }
}
