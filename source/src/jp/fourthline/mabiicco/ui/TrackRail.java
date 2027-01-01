package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.ui.StudioMotion.mix;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import javax.swing.*;
import static javax.swing.SwingConstants.*;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mmlTools.MMLScore;

/** Vertical presentation of the track tabs. The tabs still own selection and editing. */
@SuppressWarnings("serial")
final class TrackRail extends JPanel {
    private static final int WIDTH = 204, HEADER = 44, ROW = 46, PAD = 6;
    private static final BasicStroke PEN = new BasicStroke(1.65f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke FINE = new BasicStroke(1.25f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private final MMLSeqView seq;
    private final JTabbedPane tabs;
    private final Rows rows;
    private final JScrollPane scroll;
    private final JButton add;
    private int previousCount = -1;
    private int previousIndex = -1;

    TrackRail(MMLSeqView seq, JTabbedPane tabs) {
        super(null);
        this.seq = seq;
        this.tabs = tabs;
        setPreferredSize(new Dimension(WIDTH, HEADER + ROW));
        rows = new Rows();
        scroll = new JScrollPane(rows, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.setBorder(null);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(ROW);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(9, 0));
        scroll.getVerticalScrollBar().setFocusable(false);
        add(scroll);
        add = new JButton() {
            private boolean activated;
            @Override protected void processMouseEvent(MouseEvent e) {
                super.processMouseEvent(e);
                if (e.getID() == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(e)
                        && isEnabled() && getModel().isArmed()) {
                    activated = true;
                    super.fireActionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, getActionCommand()));
                }
                if (e.getID() == MouseEvent.MOUSE_RELEASED) activated = false;
            }
            @Override protected void fireActionPerformed(ActionEvent e) {
                if (!activated) super.fireActionPerformed(e);
            }
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = layer(graphics);
                try {
                    g.translate(getWidth()/2, getHeight()/2);
                    float f = StudioMotion.value(this, "hot", getModel().isRollover() && canAdd() ? 1 : 0, 115);
                    boolean down = getModel().isPressed();
                    float p = StudioMotion.value(this, "press", down ? 1 : 0, down ? 0 : 138);
                    g.setColor(mix(paper(), ink(), f * .07f + p * .05f));
                    g.fillRoundRect(-12, -12, 24, 24, 12, 12);
                    g.scale(1 - p*.03f, 1 - p*.03f);
                    g.setColor(canAdd() ? mix(muted(), ink(), .5f + .5f*f) : mix(paper(), muted(), .42f));
                    g.drawLine(-6, 0, 6, 0);
                    g.drawLine(0, -6, 0, 6);
                } finally { g.dispose(); }
            }
        };
        add.setBorder(null);
        add.setContentAreaFilled(false);
        add.setOpaque(false);
        add.setFocusable(false);
        add.setRolloverEnabled(true);
        add.setToolTipText(text("Add track", "트랙 추가", "トラックを追加"));
        add.getAccessibleContext().setAccessibleName(add.getToolTipText());
        add.addActionListener(e -> {
            if (canAdd()) ActionDispatcher.getInstance().doAction(add, ActionDispatcher.ADD_TRACK);
        });
        add(add);
        tabs.addChangeListener(e -> refresh());
        tabs.addPropertyChangeListener("indexForTitle", e -> refresh());
        addPropertyChangeListener("ancestor", e -> refresh());
        refresh();
    }

    private static boolean playing() {
        var sequencer = MabiDLS.getInstance().getSequencer();
        return sequencer != null && sequencer.isRunning();
    }

    private boolean canAdd() {
        return tabs.getTabCount() < MMLScore.MAX_TRACK && !playing();
    }

    @Override public void setVisible(boolean visible) {
        super.setVisible(visible);
        if (visible && rows != null) refresh();
    }

    void refresh() {
        if (!isVisible()) return;
        int count = tabs.getTabCount(), index = tabs.getSelectedIndex();
        if (count != previousCount) {
            previousCount = count;
            rows.revalidate();
            scroll.revalidate();
        }
        if (index != previousIndex) {
            previousIndex = index;
            if (index >= 0) SwingUtilities.invokeLater(() -> {
                if (isVisible() && index == tabs.getSelectedIndex())
                    rows.scrollRectToVisible(new Rectangle(0, PAD + index * ROW, 1, ROW));
            });
        }
        repaint();
    }

    @Override public void doLayout() {
        add.setBounds(getWidth() - 43, 4, 34, HEADER - 8);
        scroll.setBounds(0, HEADER, getWidth() - 1, Math.max(0, getHeight() - HEADER));
    }

    Point centerOf(int index) {
        return SwingUtilities.convertPoint(rows, rows.getWidth()/2, PAD + index*ROW + ROW/2, this);
    }

    private static Color tone(String name, int fallback) {
        Color c = UIManager.getColor("Eyeotcco." + name);
        return c == null ? new Color(fallback) : c;
    }
    private static Color paper() { return tone("rail", 0xf1f2f4); }
    private static Color ink() { return tone("text", 0x222326); }
    private static Color muted() { return tone("muted", 0x70757e); }

    private static Graphics2D layer(Graphics graphics) {
        Graphics2D g = (Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setStroke(PEN);
        return g;
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = layer(graphics);
        try {
            g.setColor(paper());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(tone("divider", 0xd9dbdf));
            g.fillRect(getWidth()-1, 0, 1, getHeight());
            g.fillRect(0, HEADER-1, getWidth()-1, 1);
            String title = text("Tracks", "트랙", "トラック");
            g.setColor(ink());
            g.setFont(AppLanguage.uiFont(Font.BOLD, 14));
            var fm = g.getFontMetrics();
            int y = (HEADER + fm.getAscent() - fm.getDescent())/2;
            g.drawString(title, 17, y);
            g.setFont(AppLanguage.uiFont(Font.PLAIN, 12));
            g.setColor(muted());
            g.drawString(Integer.toString(tabs.getTabCount()), 24 + fm.stringWidth(title), y);
        } finally { g.dispose(); }
    }

    private final class Rows extends JPanel {
        private int hover = -1, pressed = -1, destination = -1, speaker = -1, muteDown = -1;

        Rows() {
            setOpaque(false);
            setAutoscrolls(true);
            setToolTipText("");
            getAccessibleContext().setAccessibleName(text("Tracks", "트랙", "トラック"));
            var mouse = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent e) {
                    int i = rowAt(e);
                    int m = overSpeaker(e) ? i : -1;
                    if (hover != i || speaker != m) {
                        hover = i;
                        speaker = m;
                        repaint();
                    }
                }
                @Override public void mouseExited(MouseEvent e) {
                    hover = speaker = -1;
                    repaint();
                }
                @Override public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    int i = rowAt(e);
                    if (i < 0 || !tabs.isEnabledAt(i)) return;
                    if (overSpeaker(e)) {
                        muteDown = i;
                    } else {
                        tabs.setSelectedIndex(i);
                        if (e.getClickCount() == 2 && (!playing() || MabiDLS.getInstance().isRangeLoopActive())) seq.editTrackPropertyAction();
                        else if (!playing()) pressed = i;
                    }
                    repaint();
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (pressed < 0 || playing()) return;
                    int target = Math.max(0, Math.min(count()-1, (e.getY()-PAD)/ROW));
                    scrollRectToVisible(new Rectangle(0, e.getY()-12, 1, 24));
                    destination = target == pressed ? -1 : target;
                    repaint();
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    int i = rowAt(e), from = pressed, to = destination, mute = muteDown;
                    pressed = destination = muteDown = -1;
                    if (mute >= 0 && i == mute && overSpeaker(e)) {
                        MabiDLS.getInstance().toggleMute(i);
                        if (tabs.getComponentAt(i) instanceof MMLTrackView view) view.updateMuteButton();
                    } else if (from >= 0 && from == tabs.getSelectedIndex() && to >= 0 && to < count()
                            && i == to && !playing()) {
                        seq.moveTrack(to);
                    }
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private int count() { return Math.min(tabs.getTabCount(), seq.getMMLScore().getTrackCount()); }
        private int rowAt(MouseEvent e) {
            int y = e.getY()-PAD;
            return y < 0 || y/ROW >= count() || e.getX() < 0 || e.getX() >= getWidth() ? -1 : y/ROW;
        }
        private boolean overSpeaker(MouseEvent e) { return e.getX() >= getWidth()-42 && e.getX() < getWidth()-7; }
        private String name(int i) {
            String title = tabs.getTitleAt(i);
            return title == null || title.isBlank() ? text("Track", "트랙", "トラック") + " " + (i+1) : title;
        }

        @Override public String getToolTipText(MouseEvent e) {
            int i = rowAt(e);
            if (i < 0) return null;
            if (overSpeaker(e)) return MabiDLS.getInstance().getMute(i)
                    ? text("Unmute", "음소거 해제", "ミュート解除") : text("Mute", "음소거", "ミュート");
            var inst = MabiDLS.getInstance().getInstByProgram(seq.getMMLScore().getTrack(i).getProgram());
            return inst == null ? name(i) : name(i) + "  ·  " + inst;
        }

        @Override public Dimension getPreferredSize() {
            return new Dimension(1, PAD*2 + ROW*tabs.getTabCount());
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = layer(graphics);
            try {
                int n = count(), active = tabs.getSelectedIndex(), w = getWidth();
                Color accent = tone("accent", 0x087aff), on = tone("onAccent", 0xffffff);
                Rectangle clip = g.getClipBounds();
                int start = Math.max(0, (clip.y - PAD)/ROW);
                int end = Math.min(n, (clip.y + clip.height - PAD)/ROW + 1);
                for (int i = start; i < end; i++) {
                    float over = StudioMotion.value(this, "over"+i, i == hover ? 1 : 0, 115);
                    if (over > 0) {
                        g.setColor(mix(paper(), ink(), over * .058f));
                        g.fillRoundRect(8, PAD + i*ROW + 2, w-16, ROW-4, 16, 16);
                    }
                    drawRow(g, i, ink(), muted(), false);
                }
                // Clip both foreground and background to the moving selection for continuous contrast.
                if (active >= 0 && active < n) {
                    float top = StudioMotion.value(this, "selection", PAD + active*ROW, 182);
                    var shape = new RoundRectangle2D.Float(8, top+2, w-16, ROW-4, 16, 16);
                    g.setColor(accent);
                    g.fill(shape);
                    var old = g.getClip();
                    g.clip(shape);
                    for (int i = Math.max(start, (int)((top-PAD)/ROW)); i < end && PAD+i*ROW < top+ROW; i++)
                        drawRow(g, i, on, mix(accent,on,.84f), true);
                    g.setClip(old);
                }
                if (destination >= 0) {
                    int y = PAD + ROW*(destination + (destination > pressed ? 1 : 0));
                    g.setColor(accent);
                    g.fillRoundRect(10, y-1, w-20, 2, 2, 2);
                }
            } finally { g.dispose(); }
        }

        private void drawRow(Graphics2D g, int i, Color label, Color detail, boolean selected) {
            int y = PAD + i*ROW + ROW/2, x = getWidth()-26;
            boolean silent = MabiDLS.getInstance().getMute(i);
            String number = Integer.toString(i+1);
            g.setColor(detail);
            g.setFont(AppLanguage.uiFont(Font.PLAIN, 11));
            g.drawString(number, 23-g.getFontMetrics().stringWidth(number)/2, y+4);
            g.setColor(selected ? label : mix(label, detail, silent ? 1f : .27f));
            var glyph = (Graphics2D)g.create();
            glyph.translate(46, y);
            if (i == pressed) glyph.scale(.94, .94);
            glyph.translate(-12, -12);
            instrument(glyph, seq.getMMLScore().getTrack(i).getProgram());
            glyph.dispose();
            g.setColor(silent && !selected ? detail : label);
            g.setFont(AppLanguage.uiFont(Font.PLAIN, 14));
            FontMetrics fm = g.getFontMetrics();
            String title = SwingUtilities.layoutCompoundLabel(fm, name(i), null, CENTER, LEFT, CENTER, RIGHT,
                    new Rectangle(0, 0, Math.max(1, x-84), ROW), new Rectangle(), new Rectangle(), 0);
            g.drawString(title, 67, y+(fm.getAscent()-fm.getDescent())/2);
            Color speakerInk = silent ? label : detail;
            if (i == speaker) {
                g.setColor(mix(selected ? tone("accent",0x087aff) : paper(),label, i == muteDown ? .19f : .11f));
                g.fillRoundRect(x-13, y-13, 26, 26, 12, 12);
                speakerInk = label;
            }
            g.setColor(speakerInk);
            var s = (Graphics2D)g.create();
            s.translate(x-8, y-8);
            s.setStroke(FINE);
            s.drawPolygon(new int[]{1,4,8,8,4,1}, new int[]{6,6,2,14,10,10}, 6);
            if (silent) {
                s.drawLine(11,6,15,10);
                s.drawLine(11,10,15,6);
            } else {
                s.draw(new QuadCurve2D.Float(10.5f,5,13,8,10.5f,11));
                s.draw(new QuadCurve2D.Float(13,3,17,8,13,13));
            }
            s.dispose();
        }
    }

    /** Original 24-point instrument drawings, keyed to the editor's PC and mobile presets. */
    private static void instrument(Graphics2D g, int program) {
        switch (program) {
            case 21, 1045 -> {
                g.drawRoundRect(2, 5, 20, 14, 4, 4);
                g.setStroke(FINE);
                for (int x = 6; x <= 18; x += 4) {
                    g.drawLine(x, 6, x, 19);
                    if (x != 14) g.fillRoundRect(x-1, 5, 2, 9, 1, 1);
                }
            }
            case 23, 26, 22, 25, 1046 -> {
                boolean violin = program != 23 && program != 26;
                if (violin) {
                    g.rotate(.77,12,12);
                    g.translate(-1,-1);
                    g.drawLine(20,4,20,22);
                    g.drawLine(19,19,20,19);
                } else g.drawLine(12,20,12,23);
                Path2D p = new Path2D.Float();
                p.moveTo(12,7);
                p.curveTo(9,7,6,8,8,11);
                p.curveTo(9,13,6,13,6,16.5);
                p.curveTo(6,22.5,18,22.5,18,16.5);
                p.curveTo(18,13,15,13,16,11);
                p.curveTo(18,8,15,7,12,7);
                p.closePath();
                g.draw(p);
                g.drawLine(12,2,12,14);
                g.drawLine(10,3,14,3);
                g.setStroke(FINE);
                g.drawLine(10,15,14,15);
                g.fillPolygon(new int[]{10,14,12}, new int[]{20,20,16}, 3);
            }
            case 19, 24, 1048 -> {
                Path2D p = new Path2D.Float();
                p.moveTo(4,5);
                p.curveTo(10,-1,12,9,20,5);
                p.curveTo(20,12,16,18,9,21);
                p.lineTo(6,21);
                p.closePath();
                g.draw(p);
                g.drawLine(5,21,12,21);
                g.setStroke(FINE);
                g.drawLine(8,4,8,20);
                g.drawLine(11,5,11,18);
                g.drawLine(14,6,14,15);
                g.drawLine(17,6,17,11);
            }
            case 3,4,5,6,33,34,53,54,55,56,1029,1030 -> {
                g.rotate(-.74,12,12);
                g.drawRoundRect(0,10,24,4,2,2);
                g.setStroke(FINE);
                g.drawLine(18,10,18,14);
                g.fillOval(20,11,2,2);
                for (int x = 4; x <= 13; x += 3) {
                    g.fillOval(x-1,11,2,2);
                    g.drawLine(x,8,x,10);
                }
            }
            case 0,1,2,20,29,30,31,32,50,51,52,1024,1026,1064 -> {
                g.rotate(.78,12,12);
                g.drawRoundRect(10,0,4,5,2,2);
                g.drawLine(12,5,12,11);
                Path2D p = new Path2D.Float();
                p.moveTo(12,9);
                p.curveTo(9,9,6,14,6,17);
                p.curveTo(6,24,18,24,18,17);
                p.curveTo(18,14,15,9,12,9);
                g.draw(p);
                g.fillOval(10,12,4,4);
                g.drawLine(10,18,14,18);
            }
            case 27,66,67,1090 -> {
                g.drawOval(3,7,18,6);
                g.drawLine(3,10,3,17);
                g.drawLine(21,10,21,17);
                g.drawArc(3,14,18,6,180,180);
                g.drawLine(5,2,10,9);
                g.drawLine(19,2,14,9);
                g.setStroke(FINE);
                g.drawPolyline(new int[]{4,8,12,16,20}, new int[]{12,19,13,19,12},5);
            }
            case 80,81,82,83,84,90,91,92,93,94,100,110,120,121 -> {
                g.drawRoundRect(8,2,8,13,8,8);
                g.drawArc(5,5,14,13,180,180);
                g.drawLine(12,18,12,22);
                g.drawLine(8,22,16,22);
            }
            default -> {
                g.fillOval(3,15,7,5);
                g.fillOval(14,13,7,5);
                g.drawLine(9,5,9,17);
                g.drawLine(20,3,20,15);
                g.drawLine(9,5,20,3);
                g.drawLine(9,7,20,5);
            }
        }
    }
}
