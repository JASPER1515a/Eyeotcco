package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.ui.StudioButton.color;
import static jp.fourthline.mabiicco.ui.StudioMotion.mix;
import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.VisualStyle;

/** A persistent way back, regardless of toolbar wrapping, sidebar visibility, or track count. */
final class AppearanceButton extends JButton {
    private static final long serialVersionUID = 1L;
    private final boolean palette;
    private int unit = 16;

    AppearanceButton(boolean palette, Runnable action) {
        this.palette = palette;
        setName(palette ? "eyeotcco.palette" : "eyeotcco.visual");
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addActionListener(e -> action.run());
        sync(TopUiScale.P100);
    }
    @Override public void updateUI() {
        super.updateUI();
        setOpaque(false);
        setFocusable(false);
        setBorderPainted(false);
        setContentAreaFilled(false);
        setRolloverEnabled(true);
    }
    void sync(TopUiScale scale) {
        boolean modern = VisualStyle.modern();
        setVisible(!palette || modern);
        setText(palette ? text("Palette", "팔레트", "パレット")
                : modern ? text("Classic", "기존 화면", "従来の表示") : text("New visual", "뉴 비주얼", "新しい表示"));
        setToolTipText(palette ? text("Edit the light theme palette", "화이트 테마의 색상 조절", "ライトテーマの配色を編集")
                : modern ? text("Return to classic view", "기존 화면으로 돌아가기", "従来の表示に戻す")
                : text("Switch to the new editor layout", "뉴 비주얼로 전환", "新しい表示に切り替える"));
        getAccessibleContext().setAccessibleName(getToolTipText());
        setFont(AppLanguage.uiFont(Font.PLAIN,Math.max(11,scale.px(12))));
        unit = Math.max(14,scale.px(16));
        revalidate();
        repaint();
    }
    @Override public Dimension getPreferredSize() {
        var fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(getText()) + unit + 28, Math.max(unit+14,fm.getHeight()+12));
    }
    @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    @Override public Dimension getMinimumSize() { return getPreferredSize(); }
    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g=(Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();
            boolean next = !palette && !VisualStyle.modern();
            float over = getModel().isPressed() ? .16f : getModel().isRollover() ? .09f : 0;
            Color ink = next ? color("accentInk") : color("text");
            Color surface = color("background");
            if (!palette || over>0) {
                g.setColor(mix(next?color("selection"):surface,ink,over+(next || palette ? 0 : .055f)));
                g.fillRoundRect(2,3,w-4,h-6,13,13);
            }
            g.setColor(ink);
            g.setFont(getFont());
            var fm=g.getFontMetrics();
            g.drawString(getText(),unit+16,(h+fm.getAscent()-fm.getDescent())/2);
            g.translate(10,(h-unit)*.5); g.scale(unit/16.,unit/16.);
            g.setStroke(new BasicStroke(1.25f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            if (palette) {
                var scheme=VisualStyle.current();
                g.setColor(scheme.selection());
                g.fill(new Ellipse2D.Double(0,1,14,14));
                g.setColor(scheme.button());
                g.fill(new Arc2D.Double(0,1,14,14,-45,180,Arc2D.CHORD));
                g.setColor(scheme.background());g.fillOval(4,5,6,6);
                g.setColor(new Color(0,0,0,48));g.drawOval(0,1,14,14);
            } else {
                g.drawRoundRect(1,2,14,12,4,4);
                if (next) g.drawLine(6,2,6,14); else g.drawLine(1,10,15,10);
            }
        } finally {g.dispose();}
    }
}
