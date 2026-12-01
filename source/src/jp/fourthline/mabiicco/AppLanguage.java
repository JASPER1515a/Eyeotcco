package jp.fourthline.mabiicco;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

import javax.swing.JComponent;

/** Resolve the display language before Swing, resource bundles and instrument lists are initialized. */
public enum AppLanguage {
    SYSTEM("auto", null, null),
    ENGLISH("en", Locale.ENGLISH, "English"),
    KOREAN("ko", Locale.KOREAN, "한국어"),
    JAPANESE("ja", Locale.JAPANESE, "日本語");

    public static final String PROPERTY = "ui.language";
    private static final Locale OS_DISPLAY = Locale.getDefault(Locale.Category.DISPLAY);
    private static AppLanguage active = forSystem();
    public final String code;
    private final Locale locale;
    private final String nativeName;
    private Font baseFont;

    AppLanguage(String code, Locale locale, String nativeName) {
        this.code = code;
        this.locale = locale;
        this.nativeName = nativeName;
    }

    public static AppLanguage fromCode(String code) {
        for (AppLanguage value : values()) {
            if (value.code.equals(code)) return value;
        }
        return SYSTEM;
    }

    private static AppLanguage forSystem() {
        return switch (OS_DISPLAY.getLanguage()) {
            case "ko" -> KOREAN;
            case "ja" -> JAPANESE;
            default -> ENGLISH;
        };
    }

    public static void initialize(Path settingsFile) throws IOException {
        Properties settings = new Properties();
        if (Files.isRegularFile(settingsFile)) {
            try (InputStream input = Files.newInputStream(settingsFile)) {
                settings.load(input);
            }
        }
        AppLanguage choice = fromCode(settings.getProperty(PROPERTY));
        active = choice == SYSTEM ? forSystem() : choice;
        Locale.setDefault(active.locale);
        JComponent.setDefaultLocale(active.locale);
    }

    public static String text(String english, String korean, String japanese) {
        return switch (active) {
            case KOREAN -> korean;
            case JAPANESE -> japanese;
            default -> english;
        };
    }

    public String menuLabel() {
        return this == SYSTEM ? text("System language", "시스템 언어", "システムの言語") : nativeName;
    }

    public static Font uiFont(int style, int size) {
        return active.font(style, size);
    }

    /** The language picker also needs each endonym to be readable on a different OS language. */
    public synchronized Font font(int style, int size) {
        if (this == SYSTEM) return uiFont(style, size);
        if (baseFont == null) baseFont = selectFont();
        return baseFont.deriveFont(style, (float) size);
    }

    private Font selectFont() {
        String[] names = switch (this) {
            case KOREAN -> new String[] {"Malgun Gothic", "Apple SD Gothic Neo", "Noto Sans CJK KR", Font.DIALOG};
            case JAPANESE -> new String[] {"Yu Gothic UI", "Hiragino Sans", "Meiryo", "Noto Sans CJK JP", Font.DIALOG};
            default -> new String[] {Font.DIALOG};
        };
        String sample = switch (this) {
            case KOREAN -> "이엇꼬 설정 음색 경계 내보내기 악보집";
            case JAPANESE -> "日本語 設定 音色の境界 楽譜を書き出す 読み込み";
            default -> "Eyeotcco";
        };
        for (String name : names) {
            Font font = new Font(name, Font.PLAIN, 12);
            if (font.canDisplayUpTo(sample) < 0) return font;
        }
        String file = this == KOREAN ? "NotoSansKR-VF.ttf" : "NotoSansJP-Regular.otf";
        try (InputStream input = AppLanguage.class.getResourceAsStream("/eyeotcco/fonts/" + file)) {
            if (input != null) {
                Font bundled = Font.createFont(Font.TRUETYPE_FONT, input);
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(bundled);
                return bundled;
            }
        } catch (FontFormatException | IOException e) {
            System.err.println("Eyeotcco font: " + e.getMessage());
        }
        return new Font(Font.DIALOG, Font.PLAIN, 12);
    }
}
