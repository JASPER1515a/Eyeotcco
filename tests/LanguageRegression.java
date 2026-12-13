package jp.fourthline.mabiicco.ui;

import java.awt.Font;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;
import jp.fourthline.mmlTools.core.ResourceLoader;

public final class LanguageRegression {
    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 3) {
            check(args[0], args[1], args[2]);
            return;
        }
        Path home = Files.createTempDirectory("eyeotcco-language-");
        try {
            run(home, "en", "en", "auto", "ja"); // fresh English install; select Japanese
            run(home, "en", "ja", "ja", "ko");   // restart; select Korean
            run(home, "ja", "ko", "ko", "auto"); // manual Korean persists after an OS change
            run(home, "ja", "ja", "auto", "auto");
            run(home, "ko", "ko", "auto", "auto");
            run(home, "de", "en", "auto", "en"); // unsupported display language
            run(home, "ko", "en", "en", "auto");
        } finally {
            try (var files = Files.walk(home)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        System.out.println("Language selection, persisted overrides, resources and font coverage passed.");
    }

    private static void run(Path home, String display, String active, String saved, String next) throws Exception {
        String javaName = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", javaName);
        int result = new ProcessBuilder(java.toString(), "-Djava.awt.headless=true",
                "-Duser.home=" + home, "-Duser.language=en", "-Duser.language.display=" + display,
                "--add-exports", "java.desktop/com.sun.media.sound=ALL-UNNAMED",
                "--add-exports", "java.desktop/sun.swing=ALL-UNNAMED",
                "-cp", System.getProperty("java.class.path"), LanguageRegression.class.getName(),
                active, saved, next).inheritIO().start().waitFor();
        equal(0, result);
    }

    private static void check(String expected, String saved, String next) throws Exception {
        AppLanguage.initialize(Path.of(System.getProperty("user.home"), ".mabiicco.config"));
        equal(expected, Locale.getDefault().getLanguage());
        equal(expected, JComponent.getDefaultLocale().getLanguage());
        String series = EyeotccoBrand.class.getPackage().getImplementationVersion();
        if (series == null) throw new AssertionError("Missing release version in packaged editor");
        String version = series + " " + switch (expected) {
            case "ko" -> "베타";
            case "ja" -> "ベータ";
            default -> "Beta";
        };
        equal(version, AppResource.getVersionText());
        String languageHeading = switch (expected) {
            case "ko" -> "한국어";
            case "ja" -> "日本語";
            default -> "English";
        };
        try (var in = ReleaseNotes.class.getResourceAsStream("/eyeotcco/RELEASE.md")) {
            String body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
            String section = body.split("## " + languageHeading + "\n", 2)[1].split("\n## ", 2)[0].strip();
            equal(section, ReleaseNotes.content());
        }
        equal(true, ReleaseNotes.shouldShow(series, "", true));
        equal(true, ReleaseNotes.shouldShow(series, "1.5.5", true));
        equal(false, ReleaseNotes.shouldShow(series, series, true));
        equal(true, ReleaseNotes.shouldShow(series, series, false));
        if (!AppResource.getAppTitle().endsWith(" | " + version)) throw new AssertionError(AppResource.getAppTitle());
        String[] labels = switch (expected) {
            case "ko" -> new String[] {"파일", "류트,N", "연습", "언어", "상단 UI 크기", "같은 볼륨의 노트 전체 선택"};
            case "ja" -> new String[] {"ファイル", "リュート,N", "練習", "言語", "上部 UI のサイズ", "同じ音量の音符をすべて選択"};
            default -> new String[] {"File", "Lute,N", "Practice", "Language", "Top UI size", "Select all notes with the same volume"};
        };
        equal(labels[0], AppResource.appText("menu.file"));
        equal(labels[4], AppResource.appText("ui.top_ui_size"));
        equal(labels[5], AppResource.appText("edit.select_all_same_volume"));
        equal(labels[1], ResourceBundle.getBundle("instrument", new ResourceLoader()).getString("0"));
        String rank = ResourceBundle.getBundle("rank", new ResourceLoader()).getString("RANK_t");
        equal(labels[2], rank.substring(rank.lastIndexOf(',') + 1).strip());
        SwingUtilities.invokeAndWait(() -> {
            Laf.LIGHT.update();
            equal(-1, UIManager.getFont("Button.font").canDisplayUpTo(labels[3]));
            var preference = MabiIccoProperties.getInstance().language;
            equal(saved, preference.get());
            var command = new AtomicReference<String>();
            var menu = MainFrame.createLanguageMenu(preference, e -> command.set(e.getActionCommand()));
            equal(labels[3], menu.getText());
            for (AppLanguage choice : AppLanguage.values()) {
                var item = menu.getItem(choice.ordinal());
                equal(-1, item.getFont().canDisplayUpTo(item.getText()));
                equal(choice.code.equals(saved), item.isSelected());
            }
            menu.getItem(AppLanguage.fromCode(next).ordinal()).doClick(0);
            equal(next, preference.get());
            equal(saved.equals(next) ? null : ActionDispatcher.SHOW_RESTART_DIALOG, command.get());
        });
        for (String[] fallback : new String[][] {
                {"NotoSansKR-VF.ttf", "한국어 악보집"}, {"NotoSansJP-Regular.otf", "日本語 楽譜集を分割"}
        }) {
            try (InputStream in = AppLanguage.class.getResourceAsStream("/eyeotcco/fonts/" + fallback[0])) {
                equal(-1, Font.createFont(Font.TRUETYPE_FONT, in).canDisplayUpTo(fallback[1]));
            }
        }
    }
}
