package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.sound.midi.*;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Real MMLSeqView integration: card preferences must resize the outer pane and free piano-roll space. */
public final class TrackPanelContainerRegression {
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == int.class) return 0;
        return null;
    }
    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> defaultValue(method.getReturnType())));
    }
    private static void setMidi(String name, Object value) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name); field.setAccessible(true); field.set(MabiDLS.getInstance(), value);
    }
    private static Object member(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static Component named(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container nested) { Component found = named(nested, name); if (found != null) return found; }
        }
        return null;
    }
    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-panel-container-");
        System.setProperty("user.home", home.toString());
        int exit = 0;
        try {
            var theme = jp.fourthline.mabiicco.Laf.valueOf(System.getProperty("eyeotcco.test.theme", "LIGHT"));
            MabiIccoProperties.getInstance().laf.set(theme); theme.update();
            setMidi("sequencer", stub(Sequencer.class));
            MidiChannel[] channels = new MidiChannel[MMLScore.MAX_TRACK * 8]; Arrays.fill(channels, stub(MidiChannel.class));
            setMidi("channel", channels); setMidi("midiChannelProgram", new int[channels.length]); setMidi("allLoaded", true);
            MabiDLS.getInstance().getAllInst().add(new InstClass("Piano,N", 0, 0, null));
            SwingUtilities.invokeAndWait(() -> {
                try { check(args.length == 0 ? null : Path.of(args[0])); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            System.out.println("PASS real MMLSeqView outer height, both toggles, size changes, edit mode, narrow window and recovered piano-roll space");
        } catch (Throwable error) { error.printStackTrace(); exit = 1; }
        finally {
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
            try (var paths = Files.walk(home)) { for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
        // MMLSeqView owns a repeating playback timer. This standalone integration process has finished.
        System.exit(exit);
    }
    private static void check(Path images) throws Exception {
        var prefs = MabiIccoProperties.getInstance();
        MMLSeqView seq = new MMLSeqView(null); JPanel panel = seq.getPanel(); panel.setSize(1200, 700); layout(panel);
        var tabs = (JTabbedPane)((BorderLayout)panel.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
        var piano = (JPanel)((BorderLayout)panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
        int compactHeight = tabs.getHeight(), compactPiano = piano.getHeight();
        require(compactHeight >= 110 && compactHeight <= 150, "compact outer panel must shrink, got " + compactHeight);
        require(tabs.getSelectedComponent().getHeight() <= tabs.getSelectedComponent().getPreferredSize().height + 6, "compact child stretched with blank padding");
        JButton toggle = (JButton)named(tabs, "eyeotcco.trackPanel.toggle");
        toggle.doClick(0); layout(panel); require(tabs.getHeight() == 200, "legacy outer height restored");
        require(piano.getHeight() < compactPiano, "compact layout must free real piano-roll space");
        toggle.doClick(0); layout(panel); require(tabs.getHeight() == compactHeight, "toggle restores compact outer height immediately");
        prefs.trackCardHeight.set(96); prefs.trackPanelScale.set(125); MMLTrackView.refreshLayoutPreferences(); layout(panel);
        require(tabs.getHeight() > compactHeight + 40, "settings resize outer pane: " + tabs.getHeight() + " vs " + compactHeight);
        prefs.trackCardHeight.set(64); prefs.trackPanelScale.set(100); MMLTrackView.refreshLayoutPreferences(); layout(panel);
        require(tabs.getHeight() == compactHeight, "default size restores outer pane");
        panel.setSize(500, 700); layout(panel); require(tabs.getHeight() == compactHeight, "narrow window keeps compact height");
        Rectangle button = SwingUtilities.convertRectangle(toggle.getParent(), toggle.getBounds(), panel);
        require(button.x + button.width <= panel.getWidth(), "right toggle remains accessible");
        prefs.enableEdit.set(false); seq.repaint(); layout(panel); require(tabs.getHeight() < compactHeight, "edit off collapses outer pane");
        prefs.enableEdit.set(true); seq.repaint(); layout(panel); require(tabs.getHeight() == compactHeight, "edit on restores compact pane");
        panel.setSize(1200, 700); layout(panel);
        if (images != null) {
            Files.createDirectories(images);
            for (int i = 0; i < 3; i++) ((PartSummaryCard)named(tabs, "eyeotcco.part." + i)).count(0);
            var image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics(); panel.paint(g); g.dispose(); ImageIO.write(image, "png", images.resolve("real-seq-layout.png").toFile());
        }
        InstClass oldInstrument = MabiDLS.getInstance().getInstByProgram(0);
        InstClass spirit = new InstClass("Spirit piano,N", 0, 0, null);
        setMidi("selectedInsts", new java.util.ArrayList<>(java.util.List.of(oldInstrument)));
        setMidi("pcInsts", new java.util.ArrayList<>(java.util.List.of(spirit)));
        MMLTrackView.refreshLayoutPreferences();
        JCheckBox pc = (JCheckBox)named(tabs, "eyeotcco.trackPanel.pcEditing");
        for (boolean enabled : new boolean[]{true, false}) {
            pc.doClick(0);
            InstClass expected = enabled ? spirit : oldInstrument;
            require(member(member(seq, "pianoRollView"), "relativeInst") == expected, "piano-roll guides must follow the active sound source immediately");
            require(member(member(seq, "keyboardView"), "relativeInst") == expected, "keyboard range must follow the active sound source immediately");
            require(seq.getMMLScore().getTrack(0).getProgram() == 0, "changing the source must not rewrite the score program");
        }
        System.out.println("Actual tabbed-pane heights: compact=" + compactHeight + ", legacy=200; piano-roll gain=" + (200 - compactHeight));
    }
}
