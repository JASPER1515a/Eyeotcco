package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.ImageIcon;

/** Visual identity only. No score, soundbank or preference state is changed here. */
public final class EyeotccoBrand {
    public static final String NAME = "Eyeotcco";
    public static final String KOREAN_NAME = "이엇꼬";
    public static final String LOCAL_NAME = text(NAME, KOREAN_NAME, NAME);
    private static final String SERIES = EyeotccoBrand.class.getPackage().getImplementationVersion();
    public static final String VERSION = SERIES == null ? text("Development", "개발 버전", "開発版")
            : SERIES + " " + text("Beta", "베타", "ベータ");
    public static final String ORIGIN_NOTICE = text("Eyeotcco is an unofficial fork of MabiIcco by fourthline.",
            "이 프로그램은 fourthline이 제작한 MabiIcco를 기반으로 한 비공식 파생 버전입니다.",
            "本ソフトは fourthline 氏の MabiIcco を基にした非公式の派生版です。");
    public static final String SUPPORT_NOTICE = text("For questions and bug reports about Eyeotcco, contact JASPER1515a on GitHub.",
            "파생 버전에 관한 문의 및 버그 신고는 없는별(깃허브 홈페이지)로 보내 주세요.",
            "派生版に関するお問い合わせや不具合の報告は、GitHub の JASPER1515a までお寄せください。");
    public static final String SUPPORT_URL = "https://github.com/JASPER1515a/Eyeotcco/issues";
    public static final String TITLE = text(NAME, NAME + " · " + KOREAN_NAME, NAME);
    public static final Color FOREST = new Color(31, 59, 49);
    public static final Color CREAM = new Color(249, 247, 238);
    public static final Color GOLD = new Color(242, 199, 78);
    public static final String MASCOT_PATH = "/eyeotcco/loading-mascot.png";
    private static final Map<Integer, ImageIcon> ICONS = new ConcurrentHashMap<>();

    private EyeotccoBrand() {}

    /** Keep the launcher icon intact when the in-app theme changes. */
    public static ImageIcon toolbarIcon(int size) {
        var source = icon(size);
        if (!jp.fourthline.mabiicco.ui.color.ColorSet.isGray()) return source;
        return ICONS.computeIfAbsent(-size, ignored -> {
            var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            var g = image.createGraphics();
            try { source.paintIcon(null, g, 0, 0); } finally { g.dispose(); }
            jp.fourthline.mabiicco.ui.color.ColorSet.muteImage(image);
            return new ImageIcon(image, TITLE);
        });
    }

    /** Scale the supplied app icon for a UI surface, preserving its transparency. */
    public static ImageIcon icon(int size) {
        if (size < 1 || size > 1024) throw new IllegalArgumentException("Icon size");
        return ICONS.computeIfAbsent(size, pixels -> {
            URL resource = EyeotccoBrand.class.getResource("/eyeotcco/icon-512.png");
            if (resource == null) return null;
            ImageIcon source = new ImageIcon(resource);
            BufferedImage scaled = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(source.getImage(), 0, 0, pixels, pixels, null);
            } finally { g.dispose(); }
            return new ImageIcon(scaled, TITLE);
        });
    }
}
