package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.text.NumberFormat;
import javax.swing.*;

/** Compact, keyboard-accessible part selector with a verified export character count. */
final class PartSummaryCard extends JToggleButton {
    private static final long serialVersionUID = 1L;
    private final String title;
    private String count = "—", detail = "";
    private boolean overflow;
    private int scale = 100;
    PartSummaryCard(String title) {
        this.title = title; setText(title); setContentAreaFilled(false); setBorderPainted(false);
        setOpaque(false); setFocusable(false); setFocusPainted(false); setMargin(new Insets(0, 0, 0, 0));
        getAccessibleContext().setAccessibleName(title);
    }
    void setDisplaySize(int width, int height, int percent) {
        scale = percent; setPreferredSize(new Dimension(Math.round(width*percent/100f), Math.round(height*percent/100f)));
        setMinimumSize(getPreferredSize()); setMaximumSize(getPreferredSize()); repaint();
    }
    void pending() { count = "…"; detail = text("Calculating", "계산 중", "計算中"); overflow = false; repaint(); }
    void count(int value) {
        count = NumberFormat.getIntegerInstance().format(value) + " / 2,400";
        overflow = value > 2400;
        detail = overflow ? text("Split required", "분할 필요", "分割が必要") : "";
        getAccessibleContext().setAccessibleDescription(title + " " + count + " " + detail); repaint();
    }
    void failure() { count = "—"; detail = text("Check export", "내보내기 확인", "出力を確認"); overflow = false; repaint(); }
    void song() { count = "MML"; detail = text("Song part", "노래 파트", "歌パート"); overflow = false; repaint(); }
    String countText() { return count; }
    private int px(float value) { return Math.round(value*scale/100f); }
    private static Color blend(Color base, Color tint, float amount) {
        return new Color(Math.round(base.getRed()*(1-amount)+tint.getRed()*amount),
                Math.round(base.getGreen()*(1-amount)+tint.getGreen()*amount),
                Math.round(base.getBlue()*(1-amount)+tint.getBlue()*amount));
    }
    private static Color color(String key, Color fallback) {
        Color value = UIManager.getColor(key); return value == null ? fallback : value;
    }
    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color panel = color("Panel.background", Color.WHITE);
            boolean dark = panel.getRed()+panel.getGreen()+panel.getBlue()<360;
            Color foreground = color("Label.foreground", Color.DARK_GRAY);
            Color secondary = color("Eyeotcco.muted", blend(panel, foreground, .70f));
            Color accent = color("Eyeotcco.accent", new Color(66, 87, 103));
            Color warning = dark ? new Color(245, 148, 144) : new Color(163, 52, 56);
            Color surface = color("TextField.background", blend(panel, Color.WHITE, .28f));
            Color fill = isSelected() ? blend(surface, accent, dark ? .14f : .08f) : blend(panel, surface, .70f);
            if (getModel().isRollover() && isEnabled()) fill = blend(fill, accent, .05f);
            g.setColor(fill); g.fill(new RoundRectangle2D.Float(1, 1, getWidth()-2, getHeight()-2, px(8), px(8)));
            g.setStroke(new BasicStroke(isFocusOwner() ? 1.7f : 1f));
            g.setColor(isSelected() || isFocusOwner() ? blend(fill, accent, .70f)
                    : color("Eyeotcco.border", blend(fill, foreground, .18f)));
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
            String value = isEnabled() ? count : "—";
            int slash = value.indexOf(" / ");
            String number = slash < 0 ? value : value.substring(0, slash);
            String unit = slash < 0 ? "" : value.substring(slash);
            if (slash < 0 && !detail.isBlank() && isEnabled()) number = detail;
            Font valueFont = base.deriveFont(Font.BOLD, (slash < 0 ? 12f : 18f)*scale/100f);
            Font unitFont = base.deriveFont(Font.PLAIN, 11f*scale/100f);
            while (valueFont.getSize2D()>7f*scale/100f && g.getFontMetrics(valueFont).stringWidth(number)
                    + g.getFontMetrics(unitFont).stringWidth(unit)>getWidth()-2*left)
                valueFont=valueFont.deriveFont(valueFont.getSize2D()-.5f);
            g.setFont(valueFont); g.setColor(overflow && isEnabled() ? warning : foreground);
            g.drawString(number, left, numberY);
            int numberWidth = g.getFontMetrics().stringWidth(number);
            g.setFont(unitFont); g.setColor(secondary); g.drawString(unit, left+numberWidth, numberY);
        } finally { g.dispose(); }
    }
}
