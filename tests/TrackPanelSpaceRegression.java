package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sound.midi.*;
import javax.swing.*;
import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.MMLScore;

/** The real window shortcut must keep Space for playback after using the compact controls. */
public final class TrackPanelSpaceRegression {
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            Class<?> result = method.getReturnType();
            if (result == VoiceStatus[].class) return new VoiceStatus[0];
            if (result == boolean.class) return false;
            if (result == long.class) return 0L;
            if (result == float.class) return 0f;
            if (result == double.class) return 0d;
            if (result == int.class) return 0;
            return null;
        }));
    }
    private static void setMidi(String name, Object value) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name); field.setAccessible(true); field.set(MabiDLS.getInstance(), value);
    }
    private static Component named(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container nested) { Component found = named(nested, name); if (found != null) return found; }
        }
        return null;
    }
    private static void space(MainFrame frame) {
        JComponent shortcuts = (JComponent)frame.getContentPane();
        KeyStroke stroke = KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0);
        Object command = shortcuts.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
        require(ActionDispatcher.PLAY.equals(command), "Space must remain mapped to playback");
        KeyEvent event = new KeyEvent(shortcuts, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_SPACE, ' ');
        require(SwingUtilities.processKeyBindings(event), "Space event must dispatch through Swing");
        SwingUtilities.processKeyBindings(new KeyEvent(shortcuts, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, KeyEvent.VK_SPACE, ' '));
    }
    private static int checkTools(Container parent) {
        int editTools = 0;
        for (Component c : parent.getComponents()) {
            if (parent instanceof JToolBar && c instanceof AbstractButton b) {
                require(!b.isFocusable(), "Space can trigger toolbar control " + b.getToolTipText());
                if (b instanceof JToggleButton && ActionDispatcher.CHANGE_ACTION.equals(b.getActionCommand())) editTools++;
            } else if (c instanceof Container nested) editTools += checkTools(nested);
        }
        return editTools;
    }
    private static void checkCutButtons(MMLSeqView view) {
        try {
            for (String name : new String[]{"scorebookCutUndo", "scorebookCutDone", "scorebookCutClose", "scorebookCutRemoveInvalid"}) {
                var field = MMLSeqView.class.getDeclaredField(name);
                field.setAccessible(true);
                require(!((JButton)field.get(view)).isFocusable(), name + " must leave Space for playback");
            }
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void check() {
        AtomicInteger plays = new AtomicInteger(), cardActions = new AtomicInteger(), toggleActions = new AtomicInteger();
        MainFrame frame = new MainFrame(e -> { if (ActionDispatcher.PLAY.equals(e.getActionCommand())) plays.incrementAndGet(); }, () -> {});
        String[] names = {"eyeotcco.part.0", "eyeotcco.part.1", "eyeotcco.part.2", "eyeotcco.part.3",
                "eyeotcco.trackAction.0", "eyeotcco.trackAction.1", "eyeotcco.trackAction.2",
                "eyeotcco.trackPanel.toggle", "eyeotcco.trackPanel.settings", "eyeotcco.trackPanel.pcEditing"};
        for (String name : names) {
            Component control = named(frame, name);
            require(control != null && !control.isFocusable(), name + " must not capture Space or regain focus after its dialog closes");
        }
        var card = (AbstractButton)named(frame, "eyeotcco.part.1");
        card.addActionListener(e -> cardActions.incrementAndGet());
        card.doClick(0); space(frame);
        require(plays.get() == 1 && cardActions.get() == 1, "Space after a part click must play, not click the part again");
        var toggle = (AbstractButton)named(frame, "eyeotcco.trackPanel.toggle");
        toggle.addActionListener(e -> toggleActions.incrementAndGet());
        toggle.doClick(0); space(frame);
        require(plays.get() == 2 && toggleActions.get() == 1, "Space after legacy switch must play, not switch again");
        toggle.doClick(0); space(frame);
        require(plays.get() == 3 && toggleActions.get() == 2, "Space after compact switch must play");
        for (int index = 0; index < 3; index++) {
            var quick = (AbstractButton)named(frame, "eyeotcco.trackAction." + index);
            AtomicInteger opens = new AtomicInteger(); quick.addActionListener(e -> opens.incrementAndGet());
            space(frame); require(opens.get() == 0, "Space must not reopen quick dialog " + index);
        }
        require(plays.get() == 6, "all Space commands reached the real MainFrame playback listener");
        var view = frame.getMMLSeqView();
        view.beginScorebookCuts(java.util.List.of(), -1, cuts -> {}, () -> {});
        require(checkTools(frame.getContentPane()) == 3, "expected three edit tools");
        checkCutButtons(view);
        for (Laf laf : new Laf[]{Laf.LIGHT, Laf.SYSTEM, Laf.DARK, Laf.GRAY}) {
            require(laf.update() != null, "cannot load theme " + laf);
            SwingUtilities.updateComponentTreeUI(frame);
            frame.updateTopUiScale();
            require(checkTools(frame.getContentPane()) == 3, "missing edit tools after theme " + laf);
            checkCutButtons(view);
            int before = plays.get();
            space(frame);
            require(plays.get() == before + 1, "Space must play once after changing theme " + laf);
        }
        view.stopScorebookCuts();
        frame.dispose();
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-space-"); System.setProperty("user.home", home.toString());
        int exit = 0;
        try {
            Laf.SYSTEM.update(); setMidi("sequencer", stub(Sequencer.class)); setMidi("synthesizer", stub(Synthesizer.class));
            MidiChannel[] channels = new MidiChannel[MMLScore.MAX_TRACK * 8]; Arrays.fill(channels, stub(MidiChannel.class));
            setMidi("channel", channels); setMidi("midiChannelProgram", new int[channels.length]); setMidi("allLoaded", true);
            // The monitor only attaches a callback; allocate its silent backing object without opening an audio device.
            var unsafeClass = Class.forName("sun.misc.Unsafe"); var unsafeField = unsafeClass.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            setMidi("wavout", unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafeField.get(null), WavoutDataLine.class));
            MabiDLS.getInstance().getAllInst().add(new InstClass("Piano,N", 0, 0, null));
            SwingUtilities.invokeAndWait(TrackPanelSpaceRegression::check);
            System.out.println("PASS Space playback with track controls, edit tools, scorebook cuts and theme changes");
        } catch (Throwable error) { error.printStackTrace(); exit = 1; }
        finally {
            SwingUtilities.invokeAndWait(() -> { for (Window window : Window.getWindows()) window.dispose(); });
            try (var paths = Files.walk(home)) { for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
        System.exit(exit);
    }
}
