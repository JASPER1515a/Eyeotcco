package jp.fourthline.mabiicco.ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import javax.sound.midi.Sequencer;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;

/** Paint the actual boundary layer in isolation, without a soundbank or a visible window. */
public final class TimbreBoundaryLabelRegression {
    private static final int WIDTH = 900;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void verify(PianoRollView roll, boolean hidden) throws Exception {
        var image = new BufferedImage(WIDTH, roll.getTotalHeight(), BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            var paint = PianoRollView.class.getDeclaredMethod("paintTieBoundaries", Graphics2D.class);
            paint.setAccessible(true);
            paint.invoke(roll, g);
        } finally {
            g.dispose();
        }
        for (int boundary : new int[]{48, 63, 75}) {
            int y = roll.convertNote2Y(boundary) + roll.getNoteHeight();
            check(image.getRGB(1, y) != 0, "line disappeared at " + boundary);
            boolean label = false;
            for (int x = WIDTH / 2; x < WIDTH; x++) label |= image.getRGB(x, y - 6) != 0;
            check(label != hidden, "wrong label visibility at " + boundary);
            check(roll.crossesInstrumentTieBoundary(boundary - 1, boundary)
                    && !roll.crossesInstrumentTieBoundary(boundary, boundary + 1), "boundary check changed");
        }
    }

    private static void run(boolean previouslyHidden) throws Exception {
        var preference = MabiIccoProperties.getInstance().hideTimbreBoundaryLabels;
        check(preference.get() == previouslyHidden, "wrong saved preference");
        var sequencer = MabiDLS.class.getDeclaredField("sequencer");
        sequencer.setAccessible(true);
        sequencer.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(),
                new Class<?>[]{Sequencer.class}, (proxy, method, args) -> false));
        var roll = new PianoRollView();
        var viewport = new JViewport();
        viewport.setSize(WIDTH, roll.getTotalHeight());
        viewport.setView(roll);
        roll.setSize(WIDTH, roll.getTotalHeight());
        roll.setViewportAndParent(viewport, null);
        roll.setRelativeInst(new InstClass("Flute", 0, 1029, null));
        verify(roll, previouslyHidden);
        preference.set(!previouslyHidden);
        verify(roll, !previouslyHidden);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            SwingUtilities.invokeAndWait(() -> {
                try { run(Boolean.parseBoolean(args[0])); }
                catch (Exception ex) { throw new AssertionError(ex); }
            });
            return;
        }
        var home = Files.createTempDirectory("eyeotcco-labels-");
        try {
            String binary = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
            for (boolean hidden : new boolean[]{false, true, false}) {
                var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", binary).toString(),
                        "-Djava.awt.headless=true", "-Duser.home=" + home,
                        "--add-exports", "java.desktop/com.sun.media.sound=ALL-UNNAMED",
                        "--add-exports", "java.desktop/sun.swing=ALL-UNNAMED",
                        "-cp", System.getProperty("java.class.path"), TimbreBoundaryLabelRegression.class.getName(),
                        Boolean.toString(hidden)).inheritIO().start();
                check(process.waitFor() == 0, "label preference test failed");
            }
        } finally {
            try (var files = Files.walk(home)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
        System.out.println("PASS timbre labels hidden and restored across restarts, lines and checks intact");
    }
}
