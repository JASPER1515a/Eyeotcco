package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import javax.sound.midi.Sequencer;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScorebookCutBar;
import jp.fourthline.mabiicco.ui.mml.TrackPropertyPanel;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

/** Real status labels and already-open scorebook overlays must follow theme changes. */
public final class DarkDialogColorRegression {
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static Object field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    private static double channel(int value) {
        double s = value / 255.0;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }
    private static double luminance(Color color) {
        return .2126 * channel(color.getRed()) + .7152 * channel(color.getGreen()) + .0722 * channel(color.getBlue());
    }
    private static double contrast(Color a, Color b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
    }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home", Files.createTempDirectory("eyeotcco-dark-dialog-").toString());
        SwingUtilities.invokeAndWait(() -> {
            try { check(); } catch (Exception error) { throw new RuntimeException(error); }
        });
        System.out.println("PASS property status contrast and live scorebook count/tooltip theme updates");
    }
    private static void check() throws Exception {
        var score = new MMLScore();
        var track = new MMLTrack().setMML("c1", "", "", "");
        score.addTrack(track);
        IMMLManager manager = (IMMLManager)Proxy.newProxyInstance(IMMLManager.class.getClassLoader(),
                new Class<?>[]{IMMLManager.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getMMLScore")) return score;
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    if (method.getReturnType() == long.class) return 0L;
                    return null;
                });
        var sequencer = MabiDLS.class.getDeclaredField("sequencer");
        sequencer.setAccessible(true);
        sequencer.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(),
                new Class<?>[]{Sequencer.class}, (proxy, method, arguments) -> defaultValue(method.getReturnType())));
        var piano = new PianoRollView();
        var bar = new ScorebookCutBar(piano, () -> score, () -> 96, null, null);
        bar.setCountEndTick(38400);
        bar.setCharacterCounts(List.of(new ScorebookCutBar.SegmentCharacters(1, 0, 38400,
                List.of(new ScorebookCutBar.TrackCharacters(0, "Piano", List.of(0, 1, 2), List.of(2500, 100, 100), 2400)), null)));
        bar.setSize(1200, 70);
        for (Laf theme : new Laf[]{Laf.LIGHT, Laf.DARK, Laf.GRAY, Laf.DARK, Laf.LIGHT}) {
            MabiIccoProperties.getInstance().laf.set(theme);
            require(theme.update() != null, "theme failed: " + theme);
            SwingUtilities.updateComponentTreeUI(bar);
            var panel = new TrackPropertyPanel(track, manager);
            Color foreground = UIManager.getColor("Label.foreground");
            Color background = UIManager.getColor("Panel.background");
            for (String optionName : new String[]{"instOption", "songOption"}) {
                Object option = field(panel, optionName);
                for (String labelName : new String[]{"startOffsetText", "attackDelayCorrectText"}) {
                    var label = (JLabel)field(option, labelName);
                    require(label.getForeground().equals(foreground), theme + " hardcoded label: " + labelName);
                    require(contrast(label.getForeground(), background) >= 4.5, theme + " unreadable property label");
                }
            }
            Color error = UIManager.getColor("Eyeotcco.error");
            String hex = String.format(Locale.ROOT, "#%06x", error.getRGB() & 0xffffff);
            String tooltip = bar.getToolTipText(new MouseEvent(bar, MouseEvent.MOUSE_MOVED,
                    0, 0, 5, 5, 0, false));
            require(tooltip != null && tooltip.contains("color='" + hex + "'"), theme + " stale tooltip error color");
            var image = new BufferedImage(bar.getWidth(), bar.getHeight(), BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            try { bar.paint(graphics); } finally { graphics.dispose(); }
            int errorPixels = 0;
            for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++)
                if ((image.getRGB(x, y) & 0xffffff) == (error.getRGB() & 0xffffff)) errorPixels++;
            require(errorPixels > 10, theme + " over-limit count not drawn using theme error color");
            require(contrast(error, background) >= 4.5, theme + " unreadable over-limit count");
        }
    }
}
