package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.FlowLayout;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.SwingUtilities;

import jp.fourthline.mabiicco.AppLanguage;

/** This build's one-time choice, resolved before the application settings singleton loads. */
public final class SoundpackFirstRun {
    public static final String BUILD = "1.6.7";
    public static final String SEEN = "eyeotcco.soundbank.firstRunChoice." + BUILD;
    public static final String SEEDED = "eyeotcco.soundbank.seededDefaults";
    private static final String PC_MODE = "ui.pc_mabinogi_editing";
    private static final String[] SOUND_KEYS = { "app.dls_file", "function.sound_env",
            "function.use_default_soundbank", "eyeotcco.soundbank.explicitMode" };

    public enum Choice { NEW_PACK, EXISTING, CANCEL }

    private SoundpackFirstRun() {}

    public static String buildVersion() {
        String manifest = SoundpackFirstRun.class.getPackage().getImplementationVersion();
        return manifest != null ? manifest : System.getProperty("jpackage.app-version", "");
    }

    public static boolean initialize(Path config, Path originalHome, Path appRoot, Path installedConfig)
            throws IOException {
        return completeSelection(config, buildVersion(), previousConfigs(originalHome, appRoot, installedConfig),
                SoundpackFirstRun::showChooser);
    }

    /** Known prior locations only. No directory scan or user settings are shipped in the build. */
    public static List<Path> previousConfigs(Path originalHome, Path appRoot, Path installedConfig) {
        LinkedHashSet<Path> candidates = new LinkedHashSet<>();
        Path parent = appRoot.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            List<Path> roots = new java.util.ArrayList<>();
            roots.add(parent);
            Path grandparent = parent.getParent();
            if (grandparent != null && (parent.getFileName().toString().startsWith("Eyeotcco-1.6.1-Test5")
                    || parent.getFileName().toString().startsWith("Eyeotcco-1.6.1-Test6")
                    || parent.getFileName().toString().startsWith("Eyeotcco-1.6.1-Test7")
                    || parent.getFileName().toString().equals("Eyeotcco-1.6.1-Windows-x64"))) {
                roots.add(grandparent);
            }
            // Windows extraction can retain the ZIP name as an outer directory.
            // Prefer the newest prior test across both known layouts.
            for (String previous : new String[]{"Test7", "Test6", "Test5", "Test4"}) {
                for (Path root : roots) {
                    candidates.add(root.resolve("Eyeotcco-1.6.1-" + previous + "/user-data/.mabiicco.config"));
                    if (!previous.equals("Test4")) candidates.add(root.resolve("Eyeotcco-" + previous + "/user-data/.mabiicco.config"));
                    candidates.add(root.resolve("Eyeotcco-1.6.1-" + previous + "-Windows-x64/Eyeotcco-1.6.1-"
                            + previous + "/user-data/.mabiicco.config"));
                }
            }
        }
        if (installedConfig != null) candidates.add(installedConfig);
        candidates.add(originalHome.resolve(".mabiicco.config"));
        Path own = appRoot.resolve("user-data/.mabiicco.config").toAbsolutePath().normalize();
        return candidates.stream().map(p -> p.toAbsolutePath().normalize()).filter(p -> !p.equals(own)).toList();
    }

    /** A cancelled prompt performs no write; a successful selection is committed in one replacement. */
    public static boolean completeSelection(Path config, String version, List<Path> priorConfigs,
            Supplier<Choice> chooser) throws IOException {
        if (!BUILD.equals(version)) return true;
        Properties current = read(config);
        // The public build preserves completed test-build choices without rewriting settings.
        if (current.containsKey(SEEN) || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.6")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.5")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.4")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.3")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.2")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.1")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.1-test.5")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.1-test.6")
                || current.containsKey("eyeotcco.soundbank.firstRunChoice.1.6.1-test.7")) return true;
        Choice choice = chooser.get();
        if (choice == null || choice == Choice.CANCEL) return false;

        Properties next = new Properties();
        next.putAll(current);
        if (choice == Choice.NEW_PACK) {
            next.setProperty("app.dls_file", "@sorisomun-soundbank");
            next.setProperty("function.sound_env", "MABINOGI");
            next.setProperty("function.use_default_soundbank", "false");
            next.setProperty("eyeotcco.soundbank.explicitMode", "true");
            next.setProperty(PC_MODE, "false");
        } else {
            Properties previous = current;
            if (!Files.isRegularFile(config) || Boolean.parseBoolean(current.getProperty(SEEDED))) {
                previous = new Properties();
                for (Path candidate : priorConfigs) {
                    if (candidate.toAbsolutePath().normalize().equals(config.toAbsolutePath().normalize())) continue;
                    if (!Files.isRegularFile(candidate)) continue;
                    Properties source;
                    try { source = read(candidate); }
                    catch (IOException | IllegalArgumentException e) {
                        System.err.println("Eyeotcco: could not read previous sound settings: " + candidate);
                        continue;
                    }
                    if (Boolean.parseBoolean(source.getProperty(SEEDED))) continue;
                    if (hasSoundSettings(source)) { previous = source; break; }
                }
            }
            for (String key : SOUND_KEYS) {
                next.remove(key);
                String value = previous.getProperty(key);
                if (value != null) next.setProperty(key, value);
            }
            next.setProperty(PC_MODE, Boolean.toString(Boolean.parseBoolean(previous.getProperty(PC_MODE))));
        }
        next.remove(SEEDED);
        next.setProperty(SEEN, choice == Choice.NEW_PACK ? "sorisomun-spirit" : "existing");
        write(config, next);
        return true;
    }

    private static boolean hasSoundSettings(Properties settings) {
        for (String key : SOUND_KEYS) if (settings.containsKey(key)) return true;
        return settings.containsKey(PC_MODE);
    }

    private static Properties read(Path file) throws IOException {
        Properties result = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) { result.load(input); }
        }
        return result;
    }

    private static void write(Path file, Properties values) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".soundpack-choice-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temp)) {
                values.store(output, "Eyeotcco: independent local settings (MMI compatible)");
            }
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }

    private static Choice showChooser() {
        if (GraphicsEnvironment.isHeadless()) return Choice.CANCEL;
        if (SwingUtilities.isEventDispatchThread()) return showDialog();
        Choice[] choice = { Choice.CANCEL };
        try { SwingUtilities.invokeAndWait(() -> choice[0] = showDialog()); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (java.lang.reflect.InvocationTargetException e) {
            throw new IllegalStateException("Could not show the soundpack selection", e.getCause());
        }
        return choice[0];
    }

    private static Choice showDialog() {
        Font normal = AppLanguage.uiFont(Font.PLAIN, 13);
        Font bold = AppLanguage.uiFont(Font.BOLD, 14);
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(10, 8, 8, 8));
        JLabel heading = new JLabel(text("Choose your playback soundpack", "사용할 음원팩을 선택해 주세요", "再生に使う音源パックを選択"));
        heading.setFont(AppLanguage.uiFont(Font.BOLD, 18));
        heading.setAlignmentX(0);
        body.add(heading);
        body.add(Box.createVerticalStrut(8));
        JLabel note = new JLabel(text("Choose once for this build. Your selection will be kept.",
                "이번 빌드에서 한 번 선택하며, 이후에도 선택한 음원팩을 사용합니다.",
                "このビルドで一度だけ選択します。選択した音源は引き続き使用されます。"));
        note.setFont(normal);
        note.setAlignmentX(0);
        body.add(note);
        body.add(Box.createVerticalStrut(18));

        JRadioButton newPack = new JRadioButton(text("Sorisomun + Spirit soundpacks", "소리소문 + 스피릿 음원팩", "ソリソムン + Spirit 音源パック"), true);
        JRadioButton existing = new JRadioButton(text("Existing soundpack", "기존 음원팩", "これまでの音源パック"));
        ButtonGroup group = new ButtonGroup();
        group.add(newPack);
        group.add(existing);
        for (JRadioButton button : new JRadioButton[] { newPack, existing }) button.setFont(bold);
        body.add(option(newPack, text("Sorisomun for mobile; turn on PC mode to use Spirit.",
                "모바일은 소리소문, PC 모드를 켜면 스피릿으로 재생합니다.",
                "モバイルはソリソムン、PC モードでは Spirit を使用します。"), normal));
        body.add(Box.createVerticalStrut(8));
        body.add(option(existing, text("Keep the soundpack and playback settings you used before.",
                "이전에 사용하던 음원팩과 재생 설정을 유지합니다.",
                "これまで使用していた音源と再生設定を引き継ぎます。"), normal));
        body.add(Box.createVerticalStrut(8));

        // There is no editor window yet. A real top-level frame makes the first-run
        // choice visible in the taskbar and accessible to window/focus management.
        JFrame frame = new JFrame(text("Eyeotcco · Soundpack", "이엇꼬 · 음원팩 선택", "Eyeotcco · 音源選択"));
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setResizable(false);
        frame.add(body, BorderLayout.CENTER);
        JButton start = new JButton(text("Start with selection", "선택한 음원으로 시작", "選択した音源で開始"));
        JButton cancel = new JButton(text("Cancel", "취소", "キャンセル"));
        start.setFont(normal);
        cancel.setFont(normal);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setBorder(BorderFactory.createEmptyBorder(0, 12, 16, 12));
        actions.add(cancel);
        actions.add(start);
        frame.add(actions, BorderLayout.SOUTH);
        frame.getRootPane().setDefaultButton(start);
        Choice[] result = { Choice.CANCEL };
        SecondaryLoop waiting = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) { waiting.exit(); }
        });
        cancel.addActionListener(event -> frame.dispose());
        start.addActionListener(event -> {
            if (newPack.isSelected() && !newPackAvailable()) {
                JOptionPane.showMessageDialog(frame, text("The bundled soundpacks are missing. Reinstall the complete application and try again.",
                        "내장 음원팩을 찾을 수 없습니다. 전체 설치 파일로 다시 설치한 뒤 실행해 주세요.",
                        "内蔵音源が見つかりません。完全なインストーラーで再インストールしてから再実行してください。"),
                        "Eyeotcco", JOptionPane.ERROR_MESSAGE);
                return;
            }
            result[0] = newPack.isSelected() ? Choice.NEW_PACK : Choice.EXISTING;
            frame.dispose();
        });
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        frame.toFront();
        start.requestFocusInWindow();
        waiting.enter();
        return result[0];
    }

    private static JPanel option(JRadioButton button, String description, Font font) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setAlignmentX(0);
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(212, 219, 215)),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)));
        panel.add(button, BorderLayout.NORTH);
        JLabel detail = new JLabel(description);
        detail.setFont(font);
        detail.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
        panel.add(detail, BorderLayout.CENTER);
        return panel;
    }

    private static boolean newPackAvailable() {
        String sori = System.getProperty("eyeotcco.sorisomunSoundbank");
        String spirit = System.getProperty("eyeotcco.spiritSoundbankDirectory");
        if (sori == null || spirit == null || !Files.isRegularFile(Path.of(sori))) return false;
        for (int i = 1; i <= 5; i++) {
            if (!Files.isRegularFile(Path.of(spirit, "MSXspirit0" + i + ".dls"))) return false;
        }
        return true;
    }
}
