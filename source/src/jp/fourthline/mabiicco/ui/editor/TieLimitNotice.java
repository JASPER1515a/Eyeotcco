package jp.fourthline.mabiicco.ui.editor;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** A single click-through warning anchored to the visible piano roll. */
final class TieLimitNotice extends JLabel {
    private static final long serialVersionUID = 1L;
    private static final int HOLD_MS = 1700;
    private static final int FADE_MS = 700;
    private final Timer timer = new Timer(32, event -> advance());
    private float opacity = 1f;
    private long started;

    TieLimitNotice() {
        setName("eyeotcco.tie.limit");
        setOpaque(true);
        setBackground(new Color(77, 48, 26));
        setForeground(Color.WHITE);
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(220, 155, 86)),
                BorderFactory.createEmptyBorder(7, 12, 7, 12)));
    }

    void showAt(JComponent anchor, String message) {
        JRootPane root = SwingUtilities.getRootPane(anchor);
        if (root == null || !anchor.isShowing()) return;
        JLayeredPane pane = root.getLayeredPane();
        Rectangle area = SwingUtilities.convertRectangle(anchor, anchor.getVisibleRect(), pane);
        setText(message);
        getAccessibleContext().setAccessibleDescription(message);
        Dimension size = getPreferredSize();
        if (getParent() != pane) pane.add(this, JLayeredPane.POPUP_LAYER);
        setBounds(Math.max(0, area.x + (area.width - size.width) / 2), Math.max(0, area.y + 12),
                size.width, size.height);
        opacity = 1f;
        started = System.nanoTime();
        repaint();
        timer.restart();
    }

    private void advance() {
        long elapsed = (System.nanoTime() - started) / 1_000_000L;
        if (elapsed >= HOLD_MS + FADE_MS || !isShowing()) {
            timer.stop();
            if (getParent() != null) {
                var parent = getParent();
                Rectangle area = getBounds();
                parent.remove(this);
                parent.repaint(area.x, area.y, area.width, area.height);
            }
        } else if (elapsed > HOLD_MS) {
            opacity = 1f - (float)(elapsed - HOLD_MS) / FADE_MS;
            repaint();
        }
    }

    // Let RepaintManager redraw the piano roll behind every translucent frame.
    @Override public boolean isOpaque() { return opacity >= 1f && super.isOpaque(); }
    @Override public boolean contains(int x, int y) { return false; }
    @Override public void paint(Graphics graphics) {
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setComposite(AlphaComposite.SrcOver.derive(opacity));
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            super.paint(g);
        } finally { g.dispose(); }
    }
}
