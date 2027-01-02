import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JRadioButton;
import javax.swing.SwingUtilities;

import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.tie.SoundpackFirstRun;
import jp.fourthline.mabiicco.tie.SoundpackFirstRun.Choice;

/** Covers first-run persistence and migration without opening the application or user's settings. */
public final class SoundpackFirstRunRegression {
    private static final String FILES = "app.dls_file";
    private static final String ENV = "function.sound_env";
    private static final String DEFAULT = "function.use_default_soundbank";
    private static final String EXPLICIT = "eyeotcco.soundbank.explicitMode";
    private static final String PC = "ui.pc_mabinogi_editing";
    private static int checked;

    private static void check(boolean value, String detail) {
        if (!value) throw new AssertionError(detail);
        checked++;
    }

    private static void save(Path file, String... entries) throws Exception {
        Properties values = new Properties();
        for (int i = 0; i < entries.length; i += 2) values.setProperty(entries[i], entries[i + 1]);
        Files.createDirectories(file.getParent());
        try (var output = Files.newOutputStream(file)) { values.store(output, "test fixture"); }
    }

    private static Properties read(Path file) throws Exception {
        Properties values = new Properties();
        try (var input = Files.newInputStream(file)) { values.load(input); }
        return values;
    }

    private static boolean choose(Path config, List<Path> prior, Choice choice) throws Exception {
        return SoundpackFirstRun.completeSelection(config, SoundpackFirstRun.BUILD, prior, () -> choice);
    }

    private static <T extends Component> T find(Container parent, Class<T> type, String label) {
        for (Component child : parent.getComponents()) {
            String text = child instanceof javax.swing.AbstractButton button ? button.getText() : "";
            if (type.isInstance(child) && label.equals(text)) return type.cast(child);
            if (child instanceof Container nested) {
                T result = find(nested, type, label);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void uiChoice(String action, Choice expected) throws Exception {
        var method = SoundpackFirstRun.class.getDeclaredMethod("showChooser");
        method.setAccessible(true);
        FutureTask<Choice> result = new FutureTask<>(() -> (Choice) method.invoke(null));
        Thread worker = new Thread(result, "soundpack-chooser-regression");
        worker.setDaemon(true);
        worker.start();
        JFrame[] shown = new JFrame[1];
        try {
            for (int i = 0; i < 160 && shown[0] == null; i++) {
                SwingUtilities.invokeAndWait(() -> {
                    for (Window window : Window.getWindows()) {
                        if (window instanceof JFrame frame && frame.isShowing()
                                && frame.getTitle().equals(AppLanguage.text("Eyeotcco · Soundpack", "이엇꼬 · 음원팩 선택", "Eyeotcco · 音源選択"))) {
                            shown[0] = frame;
                            break;
                        }
                    }
                });
                if (shown[0] == null) Thread.sleep(25);
            }
            check(shown[0] != null, "Chooser is a visible top-level frame: " + action);
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = shown[0];
                check(frame.getOwner() == null && frame.getWidth() > 300 && frame.getHeight() > 150,
                        "Chooser has no hidden owner and has usable bounds");
                var newPack = find(frame, JRadioButton.class, AppLanguage.text("Sorisomun + Spirit soundpacks", "소리소문 + 스피릿 음원팩", "ソリソムン + Spirit 音源パック"));
                var existing = find(frame, JRadioButton.class, AppLanguage.text("Existing soundpack", "기존 음원팩", "これまでの音源パック"));
                check(newPack != null && existing != null && newPack.isSelected() && !existing.isSelected(),
                        "Two options shown with new bundle selected");
                if ("close".equals(action)) frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                else if ("cancel".equals(action)) find(frame, JButton.class, AppLanguage.text("Cancel", "취소", "キャンセル")).doClick();
                else {
                    if ("existing".equals(action)) existing.doClick();
                    find(frame, JButton.class, AppLanguage.text("Start with selection", "선택한 음원으로 시작", "選択した音源で開始")).doClick();
                }
            });
            check(result.get(5, TimeUnit.SECONDS) == expected, "Chooser completed: " + action);
            check(!shown[0].isDisplayable(), "Chooser disposed before continuing startup");
        } finally {
            if (shown[0] != null) SwingUtilities.invokeAndWait(() -> shown[0].dispose());
        }
    }

    private static void checkUi(Path temp) throws Exception {
        Path sori = Files.createFile(temp.resolve("Sorisomun_Complete.dls"));
        Path spirit = Files.createDirectory(temp.resolve("Spirit"));
        for (int i = 1; i <= 5; i++) Files.createFile(spirit.resolve("MSXspirit0" + i + ".dls"));
        System.setProperty("eyeotcco.sorisomunSoundbank", sori.toString());
        System.setProperty("eyeotcco.spiritSoundbankDirectory", spirit.toString());
        uiChoice("cancel", Choice.CANCEL);
        uiChoice("close", Choice.CANCEL);
        uiChoice("existing", Choice.EXISTING);
        uiChoice("new", Choice.NEW_PACK);
    }

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("eyeotcco-first-pack-");
        try {
            Path config = temp.resolve("app/user-data/.mabiicco.config");
            check("1.6.7".equals(SoundpackFirstRun.BUILD), "1.6.7 is the designated build");
            String packaged = SoundpackFirstRun.class.getPackage().getImplementationVersion();
            check(packaged == null || packaged.equals(SoundpackFirstRun.BUILD),
                    "Packaged editor must enable the first-run chooser");
            for (String version : new String[] { "", "1.6.1-test.4", "1.6.1-test.5", "1.6.1-test.6", "1.6.1-test.7", "1.6.1-test.50", "1.6.1" }) {
                check(SoundpackFirstRun.completeSelection(config, version, List.of(), () -> {
                    throw new AssertionError("Prompted outside the designated build: " + version);
                }), "Other build can start");
                check(!Files.exists(config), "Other build did not create settings");
            }

            save(config, SoundpackFirstRun.SEEDED, "true", "ui.language", "ko", PC, "true");
            byte[] before = Files.readAllBytes(config);
            check(!choose(config, List.of(), Choice.CANCEL), "Cancel aborts startup");
            check(Arrays.equals(before, Files.readAllBytes(config)), "Cancel preserves config byte for byte");
            check(!read(config).containsKey(SoundpackFirstRun.SEEN), "Cancel is not marked seen");

            check(choose(config, List.of(), Choice.NEW_PACK), "New pack starts");
            Properties selected = read(config);
            check("@sorisomun-soundbank".equals(selected.getProperty(FILES)), "Portable Sori token saved");
            check("MABINOGI".equals(selected.getProperty(ENV)), "Mabinogi playback selected");
            check("false".equals(selected.getProperty(DEFAULT)), "External DLS selected");
            check("true".equals(selected.getProperty(EXPLICIT)), "Choice is explicit");
            check("false".equals(selected.getProperty(PC)), "New bundle starts with mobile Sori");
            check("ko".equals(selected.getProperty("ui.language")), "UI language preserved");
            check(!selected.containsKey(SoundpackFirstRun.SEEDED), "Seed consumed after successful choice");
            check("sorisomun-spirit".equals(selected.getProperty(SoundpackFirstRun.SEEN)), "Choice marker persisted");
            before = Files.readAllBytes(config);
            check(SoundpackFirstRun.completeSelection(config, SoundpackFirstRun.BUILD, List.of(), () -> {
                throw new AssertionError("Selection repeated");
            }), "Subsequent launch starts without chooser");
            check(Arrays.equals(before, Files.readAllBytes(config)), "Repeated startup does not rewrite settings");
            check(SoundpackFirstRun.completeSelection(config, "1.7.0", List.of(), () -> Choice.EXISTING), "Future build starts");
            check(Arrays.equals(before, Files.readAllBytes(config)), "Future build retains the selected token");

            Path sibling = temp.resolve("Eyeotcco-1.6.1-Test4/user-data/.mabiicco.config");
            Path installed = temp.resolve("installed/user-data/.mabiicco.config");
            Path original = temp.resolve("home/.mabiicco.config");
            String pathList = "C:\\음원 폴더\\custom.dls,C:\\other\\bank.dls";
            save(sibling, FILES, pathList, ENV, "OTHER", DEFAULT, "true", EXPLICIT, "kept-exactly",
                    PC, "true", "app.recent_file", "private-score.mmi", "ui.language", "ja");
            save(installed, FILES, "installed.dls");
            save(original, FILES, "original.dls");
            byte[] priorBytes = Files.readAllBytes(sibling);
            save(config, SoundpackFirstRun.SEEDED, "true", "ui.language", "ko", ENV, "MABINOGI");
            check(choose(config, List.of(sibling, installed, original), Choice.EXISTING), "Existing pack starts");
            selected = read(config);
            Properties source = read(sibling);
            for (String key : new String[] { FILES, ENV, DEFAULT, EXPLICIT }) {
                check(source.getProperty(key).equals(selected.getProperty(key)), "Raw prior value preserved: " + key);
            }
            check("true".equals(selected.getProperty(PC)), "Prior PC mode preserved");
            check("ko".equals(selected.getProperty("ui.language")), "Only sound settings imported");
            check(!selected.containsKey("app.recent_file"), "No score history migrated");
            check(Arrays.equals(priorBytes, Files.readAllBytes(sibling)), "Prior installation untouched");

            save(config, FILES, "own.dls", ENV, "MABINOGI", DEFAULT, "false", EXPLICIT, "false", PC, "true");
            check(choose(config, List.of(sibling), Choice.EXISTING), "Existing real settings accepted");
            selected = read(config);
            check("own.dls".equals(selected.getProperty(FILES)), "Current real config wins over migration");
            check("false".equals(selected.getProperty(EXPLICIT)), "Raw false explicit marker preserved");
            check("true".equals(selected.getProperty(PC)), "Current PC mode retained");

            save(config, FILES, "", PC, "invalid");
            check(choose(config, List.of(sibling), Choice.EXISTING), "Empty raw selection retained");
            selected = read(config);
            check("".equals(selected.getProperty(FILES)), "Empty DLS value not replaced");
            check(!selected.containsKey(ENV) && !selected.containsKey(DEFAULT) && !selected.containsKey(EXPLICIT),
                    "Absent raw keys remain absent");
            check("false".equals(selected.getProperty(PC)), "Invalid PC mode falls back to mobile");

            save(config, SoundpackFirstRun.SEEDED, "true", ENV, "MABINOGI", DEFAULT, "true");
            save(sibling, SoundpackFirstRun.SEEDED, "true", FILES, "unselected-seed.dls");
            check(choose(config, List.of(sibling, installed, original), Choice.EXISTING), "Seeded prior sample skipped");
            check("installed.dls".equals(read(config).getProperty(FILES)), "Installed config is second priority");
            check(!read(config).containsKey(DEFAULT), "Synthetic default is removed when absent in original");

            save(config, SoundpackFirstRun.SEEDED, "true", DEFAULT, "true");
            check(choose(config, List.of(temp.resolve("missing")), Choice.EXISTING), "Fresh existing fallback works");
            check(!read(config).containsKey(DEFAULT) && !read(config).containsKey(FILES), "Fallback preserves ordinary old defaults");

            Path fresh = temp.resolve("new/user-data/.mabiicco.config");
            check(!choose(fresh, List.of(original), Choice.CANCEL) && !Files.exists(fresh), "Cancel does not create absent config");
            check(choose(fresh, List.of(original), Choice.EXISTING), "Fresh config migrates on confirmed choice");
            check("original.dls".equals(read(fresh).getProperty(FILES)), "Original-home source accepted");

            List<Path> locations = SoundpackFirstRun.previousConfigs(temp.resolve("home"),
                    temp.resolve("Eyeotcco-1.6.1-Test5"), installed);
            check(locations.indexOf(sibling.toAbsolutePath().normalize()) < locations.indexOf(installed.toAbsolutePath().normalize()), "Prior test profile before installed app");
            check(locations.indexOf(installed.toAbsolutePath().normalize()) < locations.indexOf(original.toAbsolutePath().normalize()), "Installed app before original home");
            check(!locations.contains(temp.resolve("Eyeotcco-1.6.1-Test5/user-data/.mabiicco.config")), "Own config excluded");
            Path nestedRoot = temp.resolve("nested/Eyeotcco-1.6.1-Windows-x64/Eyeotcco-1.6.1");
            Path nestedConfig = nestedRoot.resolve("user-data/.mabiicco.config");
            Path nestedTest7 = temp.resolve("nested/Eyeotcco-1.6.1-Test7-Windows-x64/Eyeotcco-1.6.1-Test7/user-data/.mabiicco.config");
            Path nestedTest6 = temp.resolve("nested/Eyeotcco-1.6.1-Test6-Windows-x64/Eyeotcco-1.6.1-Test6/user-data/.mabiicco.config");
            Path nestedTest5 = temp.resolve("nested/Eyeotcco-1.6.1-Test5-Windows-x64/Eyeotcco-1.6.1-Test5/user-data/.mabiicco.config");
            Path nestedTest4 = temp.resolve("nested/Eyeotcco-1.6.1-Test4-Windows-x64/Eyeotcco-1.6.1-Test4/user-data/.mabiicco.config");
            save(nestedConfig, SoundpackFirstRun.SEEDED, "true");
            save(nestedTest7, FILES, "test7-custom.dls", PC, "true");
            save(nestedTest6, FILES, "test6-custom.dls", PC, "true");
            save(nestedTest5, FILES, "test5-custom.dls", PC, "true");
            save(nestedTest4, FILES, "test4-custom.dls", PC, "false");
            var nestedLocations = SoundpackFirstRun.previousConfigs(temp.resolve("home"), nestedRoot, installed);
            check(!nestedLocations.contains(nestedConfig.toAbsolutePath().normalize()), "Own nested public-build config excluded");
            check(nestedLocations.contains(temp.resolve("nested/Eyeotcco-1.6.1-Test7/user-data/.mabiicco.config").toAbsolutePath().normalize()), "Direct Test7 candidate discovered");
            check(nestedLocations.contains(temp.resolve("nested/Eyeotcco-Test7/user-data/.mabiicco.config").toAbsolutePath().normalize()), "Installed Test7 short-name candidate discovered");
            check(nestedLocations.contains(nestedTest7.toAbsolutePath().normalize()), "Nested Test7 ZIP extraction discovered");
            check(nestedLocations.indexOf(nestedTest7.toAbsolutePath().normalize()) < nestedLocations.indexOf(nestedTest6.toAbsolutePath().normalize()), "Test7 preferred over Test6 across extraction layouts");
            byte[] test7Before = Files.readAllBytes(nestedTest7);
            check(choose(nestedConfig, nestedLocations, Choice.EXISTING), "Public build accepts the nested Test7 selection");
            check("test7-custom.dls".equals(read(nestedConfig).getProperty(FILES)) && "true".equals(read(nestedConfig).getProperty(PC)), "Nested Test7 soundpack and PC preference retained");
            check(Arrays.equals(test7Before, Files.readAllBytes(nestedTest7)), "Prior Test7 config untouched during migration");
            Files.delete(nestedTest7);
            save(nestedConfig, SoundpackFirstRun.SEEDED, "true");
            check(nestedLocations.contains(temp.resolve("nested/Eyeotcco-1.6.1-Test6/user-data/.mabiicco.config").toAbsolutePath().normalize()), "Direct Test6 candidate retained");
            check(nestedLocations.contains(nestedTest6.toAbsolutePath().normalize()), "Nested Test6 ZIP extraction discovered");
            check(nestedLocations.indexOf(nestedTest6.toAbsolutePath().normalize()) < nestedLocations.indexOf(nestedTest5.toAbsolutePath().normalize()), "Test6 preferred over Test5 across extraction layouts");
            byte[] test6Before = Files.readAllBytes(nestedTest6);
            check(choose(nestedConfig, nestedLocations, Choice.EXISTING), "Nested Test6 fallback succeeds");
            check("test6-custom.dls".equals(read(nestedConfig).getProperty(FILES)) && "true".equals(read(nestedConfig).getProperty(PC)), "Nested Test6 soundpack and PC preference retained");
            check(Arrays.equals(test6Before, Files.readAllBytes(nestedTest6)), "Prior Test6 config untouched during migration");
            Files.delete(nestedTest6);
            save(nestedConfig, SoundpackFirstRun.SEEDED, "true");
            check(nestedLocations.contains(nestedTest5.toAbsolutePath().normalize()), "Nested Test5 ZIP extraction discovered");
            check(nestedLocations.contains(nestedTest4.toAbsolutePath().normalize()), "Nested Test4 fallback discovered");
            check(nestedLocations.indexOf(nestedTest5.toAbsolutePath().normalize()) < nestedLocations.indexOf(nestedTest4.toAbsolutePath().normalize()), "Test5 preferred over Test4 across extraction layouts");
            check(choose(nestedConfig, nestedLocations, Choice.EXISTING), "Nested Test5 fallback succeeds");
            check("test5-custom.dls".equals(read(nestedConfig).getProperty(FILES)) && "true".equals(read(nestedConfig).getProperty(PC)), "Nested Test5 soundpack and PC preference retained");
            Files.delete(nestedTest5);
            save(nestedConfig, SoundpackFirstRun.SEEDED, "true");
            check(choose(nestedConfig, nestedLocations, Choice.EXISTING), "Nested Test4 fallback succeeds");
            check("test4-custom.dls".equals(read(nestedConfig).getProperty(FILES)), "Nested Test4 soundpack fallback retained");
            for (String previous : new String[]{"1.6.6", "1.6.5", "1.6.4", "1.6.3", "1.6.2", "1.6.1", "1.6.1-test.5", "1.6.1-test.6", "1.6.1-test.7"}) {
                save(config, "eyeotcco.soundbank.firstRunChoice." + previous, "existing", FILES, "custom.dls", PC, "true");
                before = Files.readAllBytes(config);
                check(SoundpackFirstRun.completeSelection(config, SoundpackFirstRun.BUILD, List.of(), () -> {
                    throw new AssertionError(previous + " choice prompted again during the update");
                }), previous + " update skips the soundpack prompt");
                check(Arrays.equals(before, Files.readAllBytes(config)), previous + " selection and settings retained byte for byte");
            }
            if (Arrays.asList(args).contains("--ui")) checkUi(temp);
            System.out.println("SoundpackFirstRunRegression: " + checked + " checks passed");
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
