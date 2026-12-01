/*
 * Copyright (C) 2022-2025 たんらる
 * Eyeotcco presentation: supplied mascot and independent application identity.
 */
package jp.fourthline.mabiicco;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.AppLanguage.uiFont;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.InvocationTargetException;
import javax.swing.ImageIcon;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.MabiIcco.ISplash;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;

/** Eyeotcco startup card. Progress remains tied to the actual loading callbacks. */
public final class Splash2 extends JDialog implements ISplash {
    private static final long serialVersionUID = 6454976933389100203L;
    private final SplashPanel splashPanel = new SplashPanel();

    public Splash2() {
        setTitle(EyeotccoBrand.TITLE);
        setUndecorated(true);
        setBackground(new Color(0, 0, 0, 0));
        var icon = EyeotccoBrand.icon(64);
        if (icon != null) setIconImage(icon.getImage());
        setContentPane(splashPanel);
        pack();
        setLocationRelativeTo(null);
    }

    @Override public void setVisible(boolean value) { onEdt(() -> super.setVisible(value)); }
    @Override public void dispose() { onEdt(super::dispose); }

    @Override public void updateProgress(String message, int value) {
        // The audio loader can call this from a worker. Never spin waiting for repaint.
        onEdt(() -> splashPanel.updateProgress(message, value));
    }

    private static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) { action.run(); return; }
        try { SwingUtilities.invokeAndWait(action); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Startup display interrupted", e);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("Startup display failed", e.getCause());
        }
    }

    /** Also usable by isolated rendering checks without opening an application window. */
    public static final class SplashPanel extends JPanel {
        private static final long serialVersionUID = -3042011501769635754L;
        private static final int WIDTH = 760;
        private static final int HEIGHT = 440;
        private static final Color MUTED = new Color(183, 202, 187);
        private final ImageIcon mascot;
        private final JLabel status;
        private final JLabel percentage;
        private final StringBuilder loadingLog = new StringBuilder();
        private int progress;

        public SplashPanel() {
            setLayout(null);
            setOpaque(false);
            setPreferredSize(new Dimension(WIDTH, HEIGHT));
            var image = Splash2.class.getResource(EyeotccoBrand.MASCOT_PATH);
            mascot = image == null ? null : new ImageIcon(image);
            addLabel(text("MUSIC EDITOR", "음악 편집기", "楽譜エディター"), 44, 75, 260, 20, uiFont(Font.BOLD, 11), MUTED);
            addLabel(EyeotccoBrand.NAME, 40, 103, 310, 71,
                    uiFont(Font.BOLD, 53), EyeotccoBrand.CREAM);
            if (!EyeotccoBrand.NAME.equals(EyeotccoBrand.LOCAL_NAME))
                addLabel(EyeotccoBrand.LOCAL_NAME, 44, 181, 260, 32, uiFont(Font.BOLD, 23), EyeotccoBrand.GOLD);
            addLabel(text("MML editor for Mabinogi Mobile", "음표를 잇는 음악 편집기", "マビノギモバイル用 MML エディター"), 44, 230, 280, 26,
                    uiFont(Font.PLAIN, 14), new Color(218, 226, 215));
            addLabel(EyeotccoBrand.VERSION, 44, 377, 150, 20,
                    uiFont(Font.PLAIN, 11), MUTED);
            status = addLabel(text("Preparing the workspace", "작업실을 준비하고 있어요", "作業画面を準備しています"), 44, 302, 239, 25,
                    uiFont(Font.PLAIN, 12), EyeotccoBrand.CREAM);
            percentage = addLabel("0%", 286, 302, 36, 25,
                    uiFont(Font.PLAIN, 12), EyeotccoBrand.GOLD);
            percentage.setHorizontalAlignment(SwingConstants.RIGHT);
            setToolTipText(text("Starting Eyeotcco", "이엇꼬 시작 준비", "Eyeotcco を起動しています"));
        }

        private JLabel addLabel(String text, int x, int y, int width, int height, Font font, Color color) {
            JLabel label = new JLabel(text);
            label.setFont(font);
            label.setForeground(color);
            label.setBounds(x, y, width, height);
            add(label);
            return label;
        }

        public void updateProgress(String message, int value) {
            if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
            progress = Math.max(0, Math.min(100, value));
            if (message != null && !message.isEmpty()) {
                loadingLog.append(message);
                String latest = message.strip();
                if (!latest.isEmpty() && !latest.equals("OK")) {
                    status.setText(latest);
                    status.setToolTipText(loadingLog.toString());
                }
            }
            if (progress == 100) status.setText(text("Ready", "준비 완료", "準備完了"));
            else if (message != null && message.strip().equals("OK"))
                status.setText(progress >= 90 ? text("Opening the score editor", "악보 편집기를 열고 있어요", "楽譜エディターを開いています")
                        : text("Loading instruments", "음원을 준비하고 있어요", "音源を読み込んでいます"));
            percentage.setText(progress + "%");
            getAccessibleContext().setAccessibleDescription(status.getText() + " " + percentage.getText());
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.clip(new RoundRectangle2D.Double(0, 0, WIDTH, HEIGHT, 24, 24));
                g.setColor(EyeotccoBrand.FOREST);
                g.fillRect(0, 0, WIDTH, HEIGHT);
                g.setColor(EyeotccoBrand.CREAM);
                g.fillRect(356, 0, WIDTH - 356, HEIGHT);
                g.setColor(new Color(231, 231, 211));
                g.fillOval(386, 73, 344, 344);
                g.setColor(new Color(226, 228, 208));
                g.setStroke(new BasicStroke(1f));
                for (int n = 0; n < 5; n++) g.drawLine(356, 155 + n * 19, WIDTH, 155 + n * 19);
                if (mascot != null) g.drawImage(mascot.getImage(), 338, 9, 439, 439, this);
                // A quiet tie motif connects the new name to the editor's purpose.
                g.setColor(EyeotccoBrand.GOLD);
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawArc(45, 38, 50, 19, 180, 180);
                g.fillOval(43, 44, 5, 5);
                g.fillOval(92, 44, 5, 5);
                g.setColor(new Color(72, 94, 79));
                g.fillRoundRect(44, 338, 278, 5, 5, 5);
                if (progress > 0) {
                    g.setColor(EyeotccoBrand.GOLD);
                    g.fillRoundRect(44, 338, Math.max(3, Math.round(278 * progress / 100f)), 5, 5, 5);
                }
            } finally { g.dispose(); }
        }
    }
}
