package jp.fourthline.mabiicco.ui.color;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.sound.midi.Sequencer;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

/** Tests translucent note paint, palette identity, and real piano-roll rendering without audio. */
public final class DarkPianoColorRegression {
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static double linear(int value) {
        double s = value / 255.0;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }
    private static double luminance(Color color) {
        return .2126 * linear(color.getRed()) + .7152 * linear(color.getGreen()) + .0722 * linear(color.getBlue());
    }
    private static double contrast(Color a, Color b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
    }
    /** Use Java2D's real alpha compositing instead of comparing the opaque source RGB. */
    private static Color painted(Color foreground, Color background) {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(background); graphics.fillRect(0, 0, 1, 1);
            graphics.setColor(foreground); graphics.fillRect(0, 0, 1, 1);
        } finally { graphics.dispose(); }
        return new Color(image.getRGB(0, 0));
    }
    private static Color[][] palette() {
        Color[][] values = new Color[12][10];
        for (int track = 0; track < values.length; track++) {
            var palette = ColorPalette.getInstance(track);
            values[track][0] = palette.getActiveFillColor();
            values[track][1] = palette.getActiveRectColor();
            for (int part = 0; part < 4; part++) {
                values[track][2 + 2 * part] = palette.getPartFillColor(part);
                values[track][3 + 2 * part] = palette.getPartRectColor(part);
            }
        }
        return values;
    }
    private static void same(Color[][] expected, Color[][] actual, String message) {
        require(Arrays.deepEquals(expected, actual), message);
    }
    private static Color[] rows() {
        Color[] result = new Color[12];
        for (int i = 0; i < result.length; i++) result[i] = ScaleColor.C_MAJOR.getColor(i);
        return result;
    }
    private static void theme(Laf theme) {
        MabiIccoProperties.getInstance().laf.set(theme);
        require(theme.update() != null, "theme failed: " + theme);
    }
    private static void checkDark(Color[][] light, Color[][] dark) {
        for (int track = 0; track < light.length; track++) for (int slot = 0; slot < light[track].length; slot++) {
            Color before = light[track][slot], after = dark[track][slot];
            require(before.getAlpha() == after.getAlpha(), "alpha changed for track " + track + ", slot " + slot);
            int[] source = {before.getRed(), before.getGreen(), before.getBlue()};
            int[] target = {after.getRed(), after.getGreen(), after.getBlue()};
            for (int a = 0; a < 3; a++) for (int b = a + 1; b < 3; b++)
                require(Integer.signum(source[a] - source[b]) == Integer.signum(target[a] - target[b]),
                        "track hue channel order changed for track " + track + ", slot " + slot);
            if (slot % 2 == 0 || slot == 1) {
                double minimum = slot == 1 ? 4.5 : 3.0;
                for (Color row : rows()) {
                    double measured = contrast(painted(after, row), row);
                    require(measured >= minimum, "track " + track + ", slot " + slot
                            + " composited contrast " + measured + " < " + minimum);
                }
            }
        }
    }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }
    private static void render(Path output) throws Exception {
        var prefs = MabiIccoProperties.getInstance();
        prefs.viewRange.set(false); prefs.instAttr.set(false); prefs.showAllVelocity.set(true);
        var score = new MMLScore();
        for (int track = 0; track < 12; track++) {
            int note = 44 + track * 3;
            String melody = track == 0 ? "v8l4n60&n63v12n65r4n60"
                    : "l4v" + (4 + track % 10) + "n" + note + "n" + note + "r4n" + note + "n" + note;
            score.addTrack(new MMLTrack().setMML(melody, "", "", ""));
        }
        var instrument = new InstClass("Piano,N", 0, 0, null);
        MabiDLS.getInstance().getAllInst().add(instrument);
        var sequencer = MabiDLS.class.getDeclaredField("sequencer");
        sequencer.setAccessible(true);
        sequencer.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(),
                new Class<?>[]{Sequencer.class}, (proxy, method, arguments) -> defaultValue(method.getReturnType())));
        IMMLManager manager = (IMMLManager)Proxy.newProxyInstance(IMMLManager.class.getClassLoader(),
                new Class<?>[]{IMMLManager.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "getMMLScore" -> score;
                    case "getActiveTrack" -> score.getTrack(0);
                    case "getActiveMMLPart" -> score.getTrack(0).getMMLEventAtIndex(0);
                    default -> defaultValue(method.getReturnType());
                });
        var roll = new PianoRollView();
        roll.setNoteHeight(PianoRollView.NoteHeight.H14);
        var viewport = new JViewport();
        viewport.setSize(1100, 630);
        viewport.setExtentSize(new Dimension(1100, 630));
        viewport.setView(roll);
        roll.setViewportAndParent(viewport, manager);
        roll.setRelativeInst(instrument);
        roll.setWideScale(.8);
        roll.setSize(Math.max(1100, roll.getPreferredSize().width), roll.getTotalHeight());
        viewport.setViewPosition(new Point(0, roll.convertNote2Y(80)));
        var image = new BufferedImage(1100, 630, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try { viewport.paint(graphics); } finally { graphics.dispose(); }
        require(new Color(image.getRGB(1000, 5)).getRed() < 100, "real piano canvas retained a light background");
        if (output != null) {
            Files.createDirectories(output.toAbsolutePath().getParent());
            ImageIO.write(image, "png", output.toFile());
        }
    }
    private static void check(Path output) throws Exception {
        var prefs = MabiIccoProperties.getInstance();
        prefs.grayNoteTone.set(GrayNoteTone.GRAYSCALE);
        theme(Laf.LIGHT);
        Color[][] light = palette();
        Color[] lightRows = rows();
        Color lightBorder = ScaleColor.borderColor();
        theme(Laf.DARK);
        require(ColorSet.isDark() && !ColorSet.isGray(), "dark theme state");
        Color[][] dark = palette();
        require(!Arrays.equals(lightRows, rows()), "dark rows reused light colors");
        require(!lightBorder.equals(ScaleColor.borderColor()), "dark grid border reused light color");
        checkDark(light, dark);
        theme(Laf.GRAY);
        require(prefs.grayNoteTone.get() == GrayNoteTone.GRAYSCALE && ColorSet.useGrayNotes(), "gray preference lost");
        require(!light[0][0].equals(palette()[0][0]), "gray note palette lost");
        theme(Laf.LIGHT);
        same(light, palette(), "light note palette not restored exactly");
        require(Arrays.equals(lightRows, rows()) && lightBorder.equals(ScaleColor.borderColor()), "light canvas not restored");
        prefs.grayNoteTone.set(GrayNoteTone.VIVID);
        theme(Laf.GRAY);
        same(light, palette(), "vivid gray preference did not retain original track colors");
        theme(Laf.DARK);
        same(dark, palette(), "gray preference leaked into dark note colors");
        require(prefs.grayNoteTone.get() == GrayNoteTone.VIVID, "theme switch rewrote gray note preference");
        render(output);
        theme(Laf.LIGHT);
        same(light, palette(), "second roundtrip did not restore light palette");
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home", Files.createTempDirectory("eyeotcco-dark-piano-").toString());
        SwingUtilities.invokeAndWait(() -> {
            try { check(args.length == 0 ? null : Path.of(args[0])); }
            catch (Exception error) { throw new RuntimeException(error); }
        });
        System.out.println("PASS 12-track alpha/hue, composited fill and border contrast, theme roundtrips, gray preference, real piano render");
    }
}
