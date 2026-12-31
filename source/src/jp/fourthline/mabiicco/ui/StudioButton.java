package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.ui.StudioMotion.mix;
import static jp.fourthline.mabiicco.ui.StudioMotion.value;
import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import jp.fourthline.mabiicco.tie.EyeotccoIcon;

/** Toolbar paint is independent of the native button border. The Swing model still owns every action. */
final class StudioButton extends JButton {
    private static final long serialVersionUID = 1L;

    StudioButton() { this("", null); }
    StudioButton(String caption, Icon icon) {
        super(caption, icon);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setIconTextGap(7);
        setFocusable(false);
    }
    @Override public void updateUI() {
        super.updateUI();
        setOpaque(false);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setRolloverEnabled(true);
    }

    @Override public Dimension getMaximumSize() { return getPreferredSize(); }

    private boolean symbolOnly;
    void symbolOnly(boolean value) {
        if (symbolOnly == value) return;
        symbolOnly = value;
        if (getParent() != null) getParent().invalidate();
    }
    @Override public Dimension getPreferredSize() {
        if (isPreferredSizeSet() || getText() == null || getText().isBlank()) return super.getPreferredSize();
        var metrics = getFontMetrics(getFont());
        int unit = getIcon() == null ? 18 : getIcon().getIconWidth();
        return new Dimension(symbolOnly ? unit*2 : metrics.stringWidth(getText()) + unit + Math.round(1.55f*unit),
                Math.max(unit*2, metrics.getHeight()+6));
    }

    @Override protected void paintComponent(Graphics graphics) { draw(this, graphics); }

    static Color color(String role) {
        Color c = UIManager.getColor("Eyeotcco." + role);
        return c != null ? c : Color.GRAY;
    }

    static void draw(AbstractButton b, Graphics graphics) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return;
        var model = b.getModel();
        boolean enabled = b.isEnabled();
        boolean hover = model.isRollover() && enabled;
        boolean press = model.isArmed() && model.isPressed() && enabled;
        float over = value(b, "over", hover ? 1 : 0, hover ? 110 : 155);
        float down = value(b, "press", press ? 1 : 0, press ? 0 : 165);
        float selected = value(b, "on", model.isSelected() ? 1 : 0, 145);
        boolean main = "eyeotcco.export".equals(b.getName());
        boolean play = "eyeotcco.play".equals(b.getName());
        boolean action = b.getText() != null && !b.getText().isEmpty() && !(b instanceof StudioButton s && s.symbolOnly);
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            if (!enabled) g.setComposite(AlphaComposite.SrcOver.derive(0.50f));
            double scale = 1 - down * (action ? .022 : .055);
            g.translate(w*.5, h*.5); g.scale(scale, scale); g.translate(-w*.5, -h*.5);
            if (play && jp.fourthline.mabiicco.VisualStyle.modern()) { play(g, w, h, over, down, selected); return; }
            boolean segment = "eyeotcco.segment".equals(b.getName());
            boolean sidebar = "eyeotcco.sidebar".equals(b.getName());
            float pad = action ? 1 : Math.max(1f, h / 15f);
            float arc = Math.min(h - pad*2, action ? h*.44f : h*.39f);
            var shape = new RoundRectangle2D.Float(pad, pad, w-2*pad, h-2*pad, arc, arc);
            Color ink = color("text");
            if (main) {
                g.setColor(mix(mix(color("primary"),color("primaryHover"),over),color("primaryPressed"),down));
                g.fill(shape);
                ink = color("onPrimary");
            } else {
                float f = over*.065f + down*.075f;
                if ((!segment && !sidebar) || !jp.fourthline.mabiicco.VisualStyle.modern()) f += selected*.13f;
                Color wash = (segment || sidebar) ? ink : mix(ink,color("accent"),selected);
                g.setColor(new Color(wash.getRed(),wash.getGreen(),wash.getBlue(),Math.round(255*f)));
                if (f > 0) g.fill(shape);
                ink = mix(ink, color("accentInk"), selected);
            }
            var icon = b.getIcon();
            int width = icon != null ? icon.getIconWidth() : 0;
            FontMetrics fm = g.getFontMetrics(b.getFont());
            int gap = width == 0 || !action ? 0 : Math.round(width * .37f);
            int textW = action ? fm.stringWidth(b.getText()) : 0;
            int x = (w - width - textW - gap)/2, mid = h/2;
            if (icon instanceof EyeotccoIcon symbol) {
                symbol.paint(g, x, mid-icon.getIconHeight()/2, ink);
            } else if (icon != null) {
                icon.paintIcon(b, g, x, mid-icon.getIconHeight()/2);
            }
            if (action) {
                g.setColor(ink);
                g.setFont(b.getFont());
                g.drawString(b.getText(), x+width+gap, mid + (fm.getAscent()-fm.getDescent())/2);
            }
        } finally { g.dispose(); }
    }

    private static void play(Graphics2D g,int w,int h,float over,float down,float running) {
        g.translate(w*.5, h*.5);
        double unit = Math.min(w,h) / 30d;
        g.scale(unit, unit);
        g.setColor(mix(color("play"), color("text"), over*.12f + down*.15f));
        // Morph the two halves of one triangle into parallel pause bars.
        double left=-4.8-running*.8, cut=.75 - running*2.55, right=7.9-running*2.3;
        double outer=6.65-.4*running, inner=3.75+2.5*running, tip=.15+6.10*running;
        double next=.7+running*1.1;
        Path2D.Double p = new Path2D.Double();
        p.moveTo(left,-outer);p.lineTo(cut,-inner);p.lineTo(cut,inner);p.lineTo(left,outer);p.closePath();
        p.moveTo(next,-inner);p.lineTo(right,-tip);p.lineTo(right,tip);p.lineTo(next,inner);p.closePath();
        g.setStroke(new BasicStroke(.95f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.fill(p);g.draw(p);
    }
}
