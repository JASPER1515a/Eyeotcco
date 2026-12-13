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
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.scale(size / 18.0, size / 18.0);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color color = c == null ? UIManager.getColor("Label.foreground") : c.getForeground();
            if (c != null && !c.isEnabled()) color = UIManager.getColor("Label.disabledForeground");
            g.setColor(color == null ? Color.DARK_GRAY : color);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (kind) {
            case "new_file":
                path(g, false, 3,16,3,2,10,2,14,6,14,16,3,16); path(g,false,10,2,10,6,14,6);
                g.drawLine(6,10,11,10); g.drawLine(8,8,8,13); break;
            case "file_open":
                path(g,false,2,6,2,3,7,3,9,5,16,5,16,7); path(g,false,2,6,4,15,15,15,17,7,5,7,4,15); break;
            case "play": path(g,true,5,3,15,9,5,15); break;
            case "stop": g.fillRoundRect(4,4,11,11,2,2); break;
            case "pause": g.fillRoundRect(4,3,3,12,1,1); g.fillRoundRect(11,3,3,12,1,1); break;
            case "set_start_position": g.drawLine(3,3,3,15); path(g,true,14,3,5,9,14,15); break;
            case "prev_time": path(g,false,12,3,6,9,12,15); break;
            case "next_time": path(g,false,6,3,12,9,6,15); break;
            case "range_loop":
                g.drawLine(2,3,2,15); g.drawLine(16,3,16,15);
                path(g,false,5,6,13,6,10,3); path(g,false,13,12,5,12,8,15); break;
            case "toggle_loop":
                path(g,false,14,5,5,5,2,8,2,12,5,14,14,14,16,11); path(g,false,11,2,14,5,11,8); break;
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
            case "export": path(g,false,3,10,3,15,15,15,15,10); g.drawLine(9,12,9,2); path(g,false,5,6,9,2,13,6); break;
            case "select": path(g,false,4,2,4,15,8,11,11,16,13,15,10,10,15,9,4,2); break;
            case "split": g.drawOval(2,11,5,5); g.drawOval(11,11,5,5); path(g,false,5,12,13,2); path(g,false,13,12,5,2); break;
            case "glue": g.drawRoundRect(1,6,9,6,5,5); g.drawRoundRect(8,6,9,6,5,5); break;
            default: g.drawRoundRect(3,3,12,12,3,3); g.drawLine(6,9,12,9); break;
            }
        } finally { g.dispose(); }
    }
}
