package jp.fourthline.mabiicco.tie;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;
import javax.swing.UIManager;

/** Small scale-independent toolbar glyphs, painted using the current light/dark text colour. */
public final class EyeotccoIcon implements Icon {
    private final String kind;
    private final int size;
    public EyeotccoIcon(String kind) { this(kind.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT), 18); }
    private EyeotccoIcon(String kind, int size) { this.kind = kind; this.size = size; }
    public EyeotccoIcon atSize(int pixels) { return size == pixels ? this : new EyeotccoIcon(kind, pixels); }
    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }
    private static void path(Graphics2D g, boolean fill, double... points) {
        Path2D p = new Path2D.Double(); p.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
        if (fill) { p.closePath(); g.fill(p); } else g.draw(p);
    }
    @Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
        Color color = c == null ? UIManager.getColor("Label.foreground") : c.getForeground();
        if (c != null && !c.isEnabled()) color = UIManager.getColor("Label.disabledForeground");
        paint(graphics, x, y, color);
    }
    public void paint(Graphics graphics, int x, int y, Color color) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.scale(size / 18.0, size / 18.0);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color == null ? Color.DARK_GRAY : color);
            g.setStroke(new BasicStroke(1.45f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (kind) {
            case "sidebar":
                g.drawRoundRect(1,2,16,14,4,4);
                g.drawLine(7,3,7,15);
                g.setStroke(new BasicStroke(1f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.drawLine(3,6,5,6);g.drawLine(3,9,5,9);g.drawLine(3,12,5,12); break;
            case "new_file":
                path(g, false, 3,16,3,2,10,2,14,6,14,16,3,16); path(g,false,10,2,10,6,14,6);
                g.drawLine(6,10,11,10); g.drawLine(8,8,8,13); break;
            case "file_open":
                path(g,false,1.5,14,1.5,2.8,7,2.8,9,5,15.4,5,15.4,7); path(g,false,1.5,14,3.6,7.6,16.6,7.6,14.6,15,2.5,15,1.5,14); break;
            case "play": path(g,true,5,3,15,9,5,15); break;
            case "stop": g.fillRoundRect(3,3,12,12,4,4); break;
            case "pause": g.fillRoundRect(4,3,3,12,1,1); g.fillRoundRect(11,3,3,12,1,1); break;
            case "set_start_position": g.fillRoundRect(2,3,2,12,1,1); path(g,true,15,3,5,9,15,15); break;
            case "prev_time": path(g,true,9.5,3,1,9,9.5,15); path(g,true,17,3,8.5,9,17,15); break;
            case "next_time": path(g,true,1,3,9.5,9,1,15); path(g,true,8.5,3,17,9,8.5,15); break;
            case "range_loop":
                g.drawLine(2,3,2,15); g.drawLine(16,3,16,15);
                path(g,false,5,6,13,6,10,3); path(g,false,13,12,5,12,8,15); break;
            case "toggle_loop":
                path(g,false,2,8,2,6,4,4,15,4);path(g,false,12,1,15,4,12,7);
                path(g,false,16,10,16,12,14,14,3,14);path(g,false,6,11,3,14,6,17); break;
            case "view_scale_up": case "view_scale_down":
                g.drawOval(2,2,10,10); g.drawLine(11,11,16,16); g.drawLine(5,7,9,7);
                if (kind.endsWith("up")) g.drawLine(7,5,7,9); break;
            case "add_measure": case "remove_measure": case "add_beat": case "remove_beat":
                g.drawLine(2,3,2,15); g.drawLine(9,3,9,15);
                if (kind.endsWith("measure")) g.drawLine(5,3,5,15);
                else { g.fillOval(4,11,4,3); g.drawLine(7,4,7,12); }
                g.drawLine(11,9,17,9); if (kind.startsWith("add")) g.drawLine(14,6,14,12); break;
            case "input_from_clipboard": case "output_to_clipboard":
                g.drawRoundRect(3,3,11,13,2,2); g.drawRoundRect(6,1,5,4,1,1);
                if (kind.startsWith("input")) { path(g,false,6,8,9,11,12,8); g.drawLine(9,6,9,11); }
                else { path(g,false,6,10,9,7,12,10); g.drawLine(9,7,9,13); } break;
            case "check": g.drawOval(2,2,14,14); path(g,false,5,9,8,12,13,6); break;
            case "export": path(g,false,2,10,2,14,3,15,15,15,16,14,16,10); g.drawLine(9,11,9,2); path(g,false,5,6,9,2,13,6); break;
            case "select": path(g,true,2.5,1.4,4.8,15.2,8,11.3,11.7,16.4,13.6,15,9.9,10,15.2,9); break;
            case "split": g.drawOval(2,11,5,5); g.drawOval(11,11,5,5); path(g,false,5,12,13,2); path(g,false,13,12,5,2); break;
            case "glue": g.rotate(-.6,9,9);g.drawArc(1,5,9,8,70,220);g.drawArc(8,5,9,8,250,220);g.drawLine(6,9,12,9); break;
            default: g.drawRoundRect(3,3,12,12,3,3); g.drawLine(6,9,12,9); break;
            }
        } finally { g.dispose(); }
    }
}
