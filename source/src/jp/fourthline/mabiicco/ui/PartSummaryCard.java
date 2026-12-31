package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.VisualStyle.modern;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.text.NumberFormat;
import static jp.fourthline.mabiicco.ui.StudioMotion.mix;
import javax.swing.*;

/** One segment of the shared part selector. The count is the verified export length. */
final class PartSummaryCard extends JToggleButton {
    private static final long serialVersionUID = 1L;
    private static final int LIMIT = 2400, PENDING = -2;
    private static final String UNIT = " / 2,400";
    private final String title;
    private String number = "—", detail = "";
    private int used = -1;
    private int scale = 100;
    PartSummaryCard(String title) {
        this.title = title; setText(title); setContentAreaFilled(false); setBorderPainted(false);
        setOpaque(false); setFocusable(false); setFocusPainted(false); setMargin(new Insets(0, 0, 0, 0));
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        getAccessibleContext().setAccessibleName(title);
    }
    void setDisplaySize(int width, int height, int percent) {
        scale = percent; setPreferredSize(new Dimension(Math.round(width*percent/100f), Math.round(height*percent/100f)));
        // Only the default width adapts. Explicit display settings remain exact.
        setMinimumSize(new Dimension(modern() && width == 148 ? px(100) : getPreferredSize().width, getPreferredSize().height));
        setMaximumSize(getPreferredSize()); repaint();
    }
    private void display(int used, String number, String detail) {
        this.used = used;
        this.number = number;
        this.detail = detail;
        getAccessibleContext().setAccessibleDescription(title + " " + countText() + " " + detail);
        repaint();
    }
    void pending() { display(PENDING, "…", text("Calculating", "계산 중", "計算中")); }
    void count(int value) {
        display(value, NumberFormat.getIntegerInstance().format(value),
                value > LIMIT ? text("Split required", "분할 필요", "分割が必要") : "");
    }
    void failure() { display(-1, "—", text("Check export", "내보내기 확인", "出力を確認")); }
    void song() { display(-1, "MML", text("Song part", "노래 파트", "歌パート")); }
    String countText() { return used >= 0 ? number + UNIT : number; }
    private int px(float value) { return Math.round(value*scale/100f); }
    private static Color color(String key, Color fallback) {
        Color value = UIManager.getColor(key); return value == null ? fallback : value;
    }
    /** A shared track keeps the selected face continuous when changing parts by mouse or keyboard. */
    static final class Strip extends JPanel {
        private static final long serialVersionUID = 1L;
        Strip() {
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setOpaque(false);
        }
        @Override protected void paintComponent(Graphics graphics) {
            if (!modern() || getComponentCount() == 0) return;
            var first = (PartSummaryCard)getComponent(0);
            int w = getWidth(), h = getHeight(), cell = first.getWidth();
            if (cell <= 0 || h <= 0) return;
            var g = (Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color ink = color("Eyeotcco.text", first.getForeground());
                Color surface = color("Eyeotcco.surface", first.getBackground());
                Color well = color("Eyeotcco.well", mix(surface, ink, .08f));
                int radius = first.px(10), pad = first.px(3);
                g.setColor(well);
                g.fillRoundRect(0, 0, w, h, radius*2, radius*2);
                float selected = -1f;
                for (Component c : getComponents()) {
                    if (!c.isVisible()) continue;
                    if (((PartSummaryCard)c).isSelected() && c.isEnabled()) selected = c.getX()/(float)cell;
                    if (c.getX() > 0) {
                        g.setColor(mix(well, ink, .14f));
                        g.fillRect(c.getX(), first.px(12), 1, h - first.px(24));
                    }
                }
                if (selected < 0) return;
                float x = cell * StudioMotion.value(this, "part.x", selected, 185);
                x = Math.max(0, Math.min(w - cell, x));
                int arc = (radius - pad + 1)*2;
                // A light rim separates the active segment from the silver well in both themes.
                if (surface.getRed() < ink.getRed()) surface = mix(well, ink, .15f);
                g.setColor(mix(well, ink, .11f));
                g.fill(new RoundRectangle2D.Float(x + pad-1, pad-1, cell - 2*pad+2, h - 2*pad+2, arc+2, arc+2));
                g.setColor(surface);
                g.fill(new RoundRectangle2D.Float(x + pad, pad, cell - 2*pad, h - 2*pad, arc, arc));
            } finally { g.dispose(); }
        }
    }

    private void paintClassic(Graphics graphics) {
        boolean overflow = used > LIMIT;
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color panel = color("Panel.background", Color.WHITE);
            boolean dark = panel.getRed()+panel.getGreen()+panel.getBlue()<360;
            Color foreground = color("Label.foreground", Color.DARK_GRAY);
            Color secondary = color("Eyeotcco.muted", mix(panel, foreground, .70f));
            Color accent = color("Eyeotcco.accent", new Color(66, 87, 103));
            Color warning = dark ? new Color(245, 148, 144) : new Color(163, 52, 56);
            Color surface = color("TextField.background", mix(panel, Color.WHITE, .28f));
            Color fill = isSelected() ? mix(surface, accent, dark ? .14f : .08f) : mix(panel, surface, .70f);
            if (getModel().isRollover() && isEnabled()) fill = mix(fill, accent, .05f);
            g.setColor(fill); g.fill(new RoundRectangle2D.Float(1, 1, getWidth()-2, getHeight()-2, px(8), px(8)));
            g.setStroke(new BasicStroke(isFocusOwner() ? 1.7f : 1f));
            g.setColor(isSelected() || isFocusOwner() ? mix(fill, accent, .70f)
                    : color("Eyeotcco.border", mix(fill, foreground, .18f)));
            g.draw(new RoundRectangle2D.Float(1, 1, getWidth()-3, getHeight()-3, px(8), px(8)));
            if (isSelected()) {
                g.setColor(accent);
                g.fillRoundRect(px(1), px(12), Math.max(2, px(3)), getHeight()-px(24), 3, 3);
            }
            Font base = UIManager.getFont("Label.font"); if (base == null) base = getFont();
            if (!isEnabled()) foreground = secondary;
            int left = px(14);
            int extraHeight = Math.max(0, getHeight()-px(64));
            int titleY = px(21)+extraHeight/2;
            int numberY = px(46)+extraHeight/2;
            g.setFont(base.deriveFont(Font.PLAIN, 12f*scale/100f)); g.setColor(secondary); g.drawString(title, left, titleY);
            if (overflow && isEnabled()) {
                g.setFont(base.deriveFont(Font.BOLD, 12f*scale/100f)); g.setColor(warning);
                g.drawString("!", getWidth()-left-g.getFontMetrics().stringWidth("!"), titleY);
            }
            boolean metered = isEnabled() && used >= 0;
            String value = !isEnabled() ? "—" : metered ? number : detail;
            String unit = metered ? UNIT : "";
            Font valueFont = base.deriveFont(Font.BOLD, (metered ? 18f : 12f)*scale/100f);
            Font unitFont = base.deriveFont(Font.PLAIN, 11f*scale/100f);
            while (valueFont.getSize2D()>7f*scale/100f && g.getFontMetrics(valueFont).stringWidth(value)
                    + g.getFontMetrics(unitFont).stringWidth(unit)>getWidth()-2*left)
                valueFont=valueFont.deriveFont(valueFont.getSize2D()-.5f);
            g.setFont(valueFont); g.setColor(overflow && isEnabled() ? warning : foreground);
            g.drawString(value, left, numberY);
            int numberWidth = g.getFontMetrics().stringWidth(value);
            g.setFont(unitFont); g.setColor(secondary); g.drawString(unit, left+numberWidth, numberY);
        } finally { g.dispose(); }
    }

    @Override protected void paintComponent(Graphics graphics) {
        if (!modern()) {
            paintClassic(graphics);
            return;
        }
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean metered = isEnabled() && used >= 0;
            boolean overflow = metered && used > LIMIT;
            float active = StudioMotion.value(this, "selected", isEnabled() && isSelected() ? 1 : 0, 150);
            float hover = StudioMotion.value(this, "hover", isEnabled() && getModel().isRollover() ? 1 : 0, 120);
            float press = StudioMotion.value(this, "press", getModel().isPressed() && getModel().isArmed() ? 1 : 0, 88);
            Color ink = color("Eyeotcco.text", getForeground());
            Color secondary = color("Eyeotcco.muted", ink);
            Color accent = color("Eyeotcco.accentInk", color("Eyeotcco.accent", ink));
            Color error = color("Eyeotcco.error", Color.RED.darker());
            Color disabled = color("Eyeotcco.disabled", secondary);
            int inset = Math.min(px(15), w/10), width = w - 2*inset;
            if (hover > .01f || press > .01f) {
                int pad = px(3);
                g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), Math.round(9*hover + 13*press)));
                g.fillRoundRect(pad, pad, w - 2*pad, h - 2*pad, px(16), px(16));
            }
            Font base = UIManager.getFont("Label.font");
            if (base == null) base = getFont();
            float unit = scale / 100f;
            int titleY = h/2 - px(9), countY = h/2 + px(11);
            Font titleFont = base.deriveFont(Font.BOLD, 12f*unit);
            g.setFont(titleFont);
            g.setColor(isEnabled() ? mix(secondary, ink, .38f + active*.62f) : disabled);
            g.drawString(title, inset, titleY);
            int titleWidth = g.getFontMetrics().stringWidth(title);
            if (active > .01f) {
                int d = Math.round(px(6)*active);
                g.setColor(accent);
                g.fillOval(w - inset - px(3) - d/2, titleY - px(4) - d/2, d, d);
            }
            if (overflow) {
                int right = w - inset - px(13);
                g.setFont(base.deriveFont(Font.PLAIN, 11f*unit));
                String alert = g.getFontMetrics().stringWidth(detail) <= right - inset - titleWidth - px(5) ? detail : "!";
                g.setColor(error);
                g.drawString(alert, right - g.getFontMetrics().stringWidth(alert), titleY);
            }
            // Keep exact counts, including the thousands separator. Shrink the pair only if needed.
            String value = !isEnabled() ? "—" : metered ? number : detail;
            Font valueFont = base.deriveFont(Font.PLAIN, (metered ? 15f : 12f)*unit);
            Font unitFont = base.deriveFont(Font.PLAIN, 11f*unit);
            int need = g.getFontMetrics(valueFont).stringWidth(value) + (metered ? g.getFontMetrics(unitFont).stringWidth(UNIT) : 0);
            if (need > width) {
                float factor = (width-2f)/need;
                valueFont = valueFont.deriveFont(valueFont.getSize2D()*factor);
                unitFont = unitFont.deriveFont(unitFont.getSize2D()*factor);
            }
            g.setFont(valueFont);
            g.setColor(!isEnabled() ? disabled : overflow ? error : metered ? ink : secondary);
            g.drawString(value, inset, countY);
            if (metered) {
                int valueWidth = g.getFontMetrics().stringWidth(value);
                g.setFont(unitFont);
                g.setColor(secondary);
                g.drawString(UNIT, inset + valueWidth, countY);
            }
            if (metered || (isEnabled() && used == PENDING)) {
                int y = countY + px(7), bar = Math.max(1, px(2));
                g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 33));
                g.fillRect(inset, y, width, bar);
                // Keep the previous length while recomputing. Only the thin line animates.
                if (metered) {
                    float target = Math.min(used, LIMIT)/(float)LIMIT;
                    float usage = StudioMotion.value(this, "usage", target, 180);
                    g.setColor(overflow ? error : mix(secondary, accent, active));
                    if (usage > 0) g.fillRect(inset, y, Math.min(width, Math.max(1, Math.round(width*usage))), bar);
                }
            }
        } finally { g.dispose(); }
    }
}
