import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.sound.midi.Instrument;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** AWT loads this external observer only during the LaunchServices smoke test. */
public final class MacEditorWindow {
    public MacEditorWindow() {
        SwingUtilities.invokeLater(() -> {
            var timer = new Timer(500, event -> {
                for (Frame frame : Frame.getFrames()) {
                    if (frame.isShowing() && frame.getClass().getName().equals("jp.fourthline.mabiicco.ui.MainFrame")) {
                        try {
                            Path log = Path.of(System.getenv("EYEOTCCO_EVIDENCE"), "launch.log");
                            try (var lines = Files.lines(log)) {
                                if (lines.noneMatch(line -> line.matches("started [0-9]+ms"))) return;
                            }
                            ((Timer) event.getSource()).stop();
                            verify((JFrame) frame);
                        } catch (Throwable failure) {
                            failure.printStackTrace();
                            System.exit(2);
                        }
                        return;
                    }
                }
            });
            timer.start();
        });
    }

    private static void verify(JFrame frame) throws Exception {
        Path contents = Path.of(System.getenv("EYEOTCCO_CONTENTS")).toRealPath();
        Path evidence = Path.of(System.getenv("EYEOTCCO_EVIDENCE"));
        if (!Files.isSameFile(Path.of(System.getProperty("java.home")), contents.resolve("runtime"))) {
            throw new AssertionError("The editor did not use its bundled runtime");
        }
        String language = Locale.getDefault().getLanguage();
        if (!language.equals(System.getenv("EYEOTCCO_EXPECTED_LANGUAGE"))) {
            throw new AssertionError("The editor did not follow the Mac display language: " + language);
        }
        String expectedTitle = switch (language) {
            case "ko" -> "1.5 베타";
            case "ja" -> "1.5 ベータ";
            default -> "1.5 Beta";
        };
        if (!frame.getTitle().contains(expectedTitle) || frame.getJMenuBar().getMenuCount() == 0) {
            throw new AssertionError("Unexpected editor window: " + frame.getTitle());
        }

        // The observer is on the boot class path. Read the live editor's singleton
        // through its class loader without introducing app classes into the probe.
        Class<?> type = Class.forName("jp.fourthline.mabiicco.midi.MabiDLS", false, frame.getClass().getClassLoader());
        Object midi = type.getMethod("getInstance").invoke(null);
        Map<?, ?> loaded = (Map<?, ?>) type.getMethod("getInstsMap").invoke(midi);
        Path bank = contents.resolve("Resources/soundpack/Eopneunbyeol.dls").toRealPath();
        boolean found = false;
        for (var entry : loaded.entrySet()) {
            if (entry.getKey() instanceof File file && Files.isSameFile(file.toPath(), bank)
                    && entry.getValue() instanceof List<?> patches && !patches.isEmpty()) {
                found = true;
                break;
            }
        }
        if (!found) throw new AssertionError("Packaged soundbank missing from editor: " + loaded.keySet());
        int[] programs = {0, 2, 5, 6, 21, 22, 24, 29, 40, 41, 42, 43, 66, 68, 77};
        for (int raw : programs) {
            int program = 1024 + raw;
            Object patch = type.getMethod("getInstByProgram", int.class).invoke(midi, program);
            if (patch == null) throw new AssertionError("Missing mobile preset " + program);
            Instrument instrument = (Instrument) patch.getClass().getMethod("getInstrument").invoke(patch);
            if (instrument == null || instrument.getPatch().getProgram() != raw
                    || !"Eopneunbyeol Playback Sound Pack".equals(instrument.getSoundbank().getName())) {
                throw new AssertionError("Wrong soundbank for mobile preset " + program);
            }
        }

        BufferedImage pixels = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = pixels.createGraphics();
        try {
            frame.paintAll(graphics);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(pixels, "png", evidence.resolve("editor.png").toFile());
        Files.writeString(evidence.resolve("window.txt"), String.join("\n",
                "OS: " + System.getProperty("os.name") + " " + System.getProperty("os.version"),
                "Architecture: " + System.getProperty("os.arch"),
                "Runtime: " + System.getProperty("java.home"),
                "Window: " + frame.getTitle(),
                "Visible editor: " + frame.getWidth() + " x " + frame.getHeight(),
                "Loaded soundbank: " + bank,
                "Mobile programs verified: " + programs.length, ""));
        System.exit(0);
    }
}
