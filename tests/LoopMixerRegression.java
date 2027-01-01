package jp.fourthline.mabiicco.ui;

import java.awt.Container;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.midi.*;
import javax.swing.*;
import jp.fourthline.mabiicco.*;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mabiicco.ui.editor.MMLEditor;
import jp.fourthline.mabiicco.ui.mml.TrackPropertyPanel;
import jp.fourthline.mmlTools.*;

/** Desktop test. Only the MIDI output channels are silent. The sequencer runs in real time. */
public final class LoopMixerRegression implements Receiver {
    private static final MMLEditor.TickRange RANGE = new MMLEditor.TickRange(96, 288);
    private final MabiDLS dls = MabiDLS.getInstance();
    private final Sequencer player;
    private final AtomicInteger program = new AtomicInteger(-1), volume = new AtomicInteger(-1);
    private MainFrame frame;
    private MMLSeqView view;
    private JButton loopButton;
    private JComboBox<?> instruments;
    private JMenuItem properties;
    private int lastKey, wraps, velocity, escapedKey = -1;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Object member(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private void setMidi(String name, Object value) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(dls, value);
    }

    private static <T> T edt(Callable<T> task) throws Exception {
        var next = new FutureTask<>(task);
        SwingUtilities.invokeLater(next);
        return next.get(12, TimeUnit.SECONDS);
    }

    private LoopMixerRegression(Sequencer player) throws Exception {
        this.player = player;
        var channels = new MidiChannel[MMLScore.MAX_TRACK * 16];
        for (int i = 0; i < channels.length; ++i) {
            int channel = i;
            channels[i] = (MidiChannel) Proxy.newProxyInstance(MidiChannel.class.getClassLoader(),
                    new Class<?>[]{MidiChannel.class}, (p, method, args) -> {
                if (channel == 0) {
                    if (method.getName().equals("programChange")) program.set((int) args[args.length - 1]);
                    if (method.getName().equals("controlChange") && (int) args[0] == 7) volume.set((int) args[1]);
                }
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class) return 0;
                return null;
            });
        }
        setMidi("channel", channels);
        setMidi("midiChannelProgram", new int[channels.length]);
        setMidi("allLoaded", true);
        setMidi("sequencer", player);
        setMidi("synthesizer", MidiSystem.getSynthesizer()); // Never opened.
        setMidi("wavout", new WavoutDataLine());
        dls.getAllInst().add(new InstClass("Piano,N", 0, 0, null));
        dls.getAllInst().add(new InstClass("Strings,N", 0, 1, null));
        player.getTransmitter().setReceiver(new ExtendMessage.ExtendReceiver(this, channels.length));
    }

    @Override public synchronized void send(MidiMessage message, long timestamp) {
        if (!(message instanceof ShortMessage m) || m.getCommand() != ShortMessage.NOTE_ON || m.getData2() == 0) return;
        int key = m.getData1();
        if (key != 62 && key != 64) escapedKey = key;
        if (lastKey == 64 && key == 62) {
            ++wraps;
            velocity = m.getData2();
        }
        lastKey = key;
        notifyAll();
    }
    @Override public void close() {}

    private synchronized int awaitWrap(String stage, int below) throws Exception {
        int before = wraps;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (escapedKey < 0 && (wraps == before || velocity >= below) && System.nanoTime() < deadline) wait(30);
        check(escapedKey < 0, stage + " heard a note outside the selected interval, MIDI key " + escapedKey);
        check(wraps > before, stage + " did not repeat the last note followed by the first");
        check(velocity > 0 && velocity < below, stage + " unexpected attack velocity " + velocity);
        return velocity;
    }

    private Void start() throws Exception {
        var dispatcher = ActionDispatcher.getInstance();
        dispatcher.setTestMode(true);
        frame = new MainFrame(dispatcher, dispatcher);
        dispatcher.setMainFrame(frame);
        view = frame.getMMLSeqView();
        var score = new MMLScore();
        var track = new MMLTrack();
        // The leading and trailing notes are sentinels for accidental whole-score playback.
        for (int i = 0; i < 4; i++)
            track.getMMLEventAtIndex(0).addMMLNoteEvent(new MMLNoteEvent(48 + 2*i, 96, 96*i, 10));
        score.addTrack(track);
        score.getTempoEventList().add(new MMLTempoEvent(240, 0));
        score.generateAll();
        view.setMMLScore(score);
        var tabs = (JTabbedPane) member(view, "tabbedPane");
        instruments = (JComboBox<?>) member(tabs.getSelectedComponent(), "comboBox");
        loopButton = (JButton) member(frame, "rangeLoopButton");
        for (var top : frame.getJMenuBar().getComponents()) if (top instanceof JMenu menu)
            for (var item : menu.getMenuComponents()) if (item instanceof JMenuItem entry
                    && ActionDispatcher.TRACK_PROPERTY.equals(entry.getActionCommand())) properties = entry;
        check(properties != null && properties.isEnabled(), "track properties menu missing");
        var roll = (PianoRollView) member(view, "pianoRollView");
        var editor = (MMLEditor) member(view, "editor");
        int mods = MouseEvent.ALT_DOWN_MASK | MouseEvent.BUTTON3_DOWN_MASK;
        int from = roll.convertTicktoX(RANGE.start()), to = roll.convertTicktoX(RANGE.end());
        editor.mousePressed(new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, 1, mods, from, 60, 1, false, MouseEvent.BUTTON3));
        editor.mouseDragged(new MouseEvent(roll, MouseEvent.MOUSE_DRAGGED, 2, mods, to, 60, 0, false, MouseEvent.NOBUTTON));
        editor.mouseReleased(new MouseEvent(roll, MouseEvent.MOUSE_RELEASED, 3, 0, to, 60, 1, false, MouseEvent.BUTTON3));
        check(RANGE.equals(view.timeSelection()), "Alt + right drag failed " + view.timeSelection());
        loopButton.doClick(0);
        return null;
    }

    private void verify(String stage, int expectedProgram, int expectedVolume) throws Exception {
        edt(() -> {
            check(dls.getSequencer() == player && player.isRunning() && dls.isRangeLoopActive()
                    && player.getLoopStartPoint() == RANGE.start() && player.getTickLength() == RANGE.end()
                    && player.getLoopCount() == Sequencer.LOOP_CONTINUOUSLY, stage + " lost native loop");
            check(loopButton.isSelected() && RANGE.equals(view.timeSelection()), stage + " lost selection "
                    + view.timeSelection() + ", MIDI program=" + program + ", volume menu enabled=" + properties.isEnabled());
            check(view.getActiveTrack().getProgram() == expectedProgram && program.get() == expectedProgram,
                    stage + " MIDI program " + program);
            check(view.getActiveTrack().getVolume() == expectedVolume && volume.get() == expectedVolume,
                    stage + " MIDI CC7 " + volume);
            return null;
        });
        System.out.println("PASS " + stage + " at " + RANGE + " program=" + program + " CC7=" + volume);
    }

    private static <T> T find(Container parent, Class<T> type) {
        for (var c : parent.getComponents()) {
            if (type.isInstance(c)) return type.cast(c);
            if (c instanceof Container nested) {
                var match = find(nested, type);
                if (match != null) return match;
            }
        }
        return null;
    }

    /** Drive the actual modal OK/Cancel flow, including live preview before either outcome. */
    private Void adjustVolume(int value, boolean accept) {
        check(properties.isEnabled(), "track properties disabled during playback");
        var error = new AtomicReference<Throwable>();
        var handled = new AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            for (Window w : Window.getWindows()) if (w instanceof JDialog dialog && dialog.isShowing()) {
                var panel = find(dialog, TrackPropertyPanel.class);
                if (panel == null) continue;
                try {
                    var spinner = (JSpinner) member(panel, "volumeSpinner");
                    int original = view.getActiveTrack().getVolume();
                    check(spinner.isEnabled() && (int) spinner.getValue() == original, "wrong initial volume");
                    spinner.setValue(value);
                    check(volume.get() == value, "spinner did not preview CC7");
                    var slider = java.util.Arrays.stream(panel.getComponents()).filter(c -> c instanceof JSlider s
                            && s.getMaximum() == 127 && s.getValue() == value).map(JSlider.class::cast).findFirst()
                            .orElseThrow(() -> new AssertionError("volume slider did not follow spinner"));
                    slider.setValue(value + 1);
                    check((int) spinner.getValue() == value + 1 && volume.get() == value + 1, "slider did not preview CC7");
                    check(view.getActiveTrack().getVolume() == original, "preview edited score before OK");
                    slider.setValue(value);
                    check(player.isRunning() && dls.isRangeLoopActive(), "preview stopped loop");
                    handled.set(true);
                    find(dialog, JOptionPane.class).setValue(accept ? JOptionPane.OK_OPTION : JOptionPane.CANCEL_OPTION);
                } catch (Throwable t) {
                    error.set(t);
                    dialog.dispose();
                }
                return;
            }
        });
        properties.doClick(0);
        if (error.get() != null) throw new AssertionError("volume dialog", error.get());
        check(handled.get(), "track properties did not open");
        return null;
    }

    private void run() throws Exception {
        ActionDispatcher.getInstance().initialize();
        edt(this::start);
        awaitWrap("start", 128);
        verify("start", 0, MMLTrack.INITIAL_VOLUME);
        edt(() -> {
            check(instruments.isEnabled(), "instrument chooser disabled during playback");
            instruments.setSelectedItem(dls.getInstByProgram(1));
            return null;
        });
        awaitWrap("instrument", 128);
        verify("instrument", 1, MMLTrack.INITIAL_VOLUME);
        edt(() -> adjustVolume(31, false));
        awaitWrap("cancel", 128);
        verify("cancel preview", 1, MMLTrack.INITIAL_VOLUME);
        edt(() -> adjustVolume(47, true));
        int previous = awaitWrap("volume", 128);
        verify("confirm volume", 1, 47);
        edt(() -> {
            view.getActiveMMLPart().getMMLNoteEventList().get(1).setVelocity(3);
            view.updateActivePart(true); // Same commit path as VelocityEditor.
            return null;
        });
        int changed = awaitWrap("velocity", previous);
        verify("velocity " + previous + " -> " + changed, 1, 47);
        edt(() -> {
            var dispatcher = ActionDispatcher.getInstance();
            dispatcher.doAction(frame, ActionDispatcher.PAUSE);
            check(!player.isRunning() && loopButton.isSelected() && RANGE.equals(view.timeSelection()), "pause lost range");
            dispatcher.doAction(frame, ActionDispatcher.PLAY);
            return null;
        });
        awaitWrap("resume", previous);
        verify("resume", 1, 47);
        edt(() -> {
            loopButton.doClick(0);
            check(!player.isRunning() && !loopButton.isSelected() && !dls.isRangeLoopActive(), "stop left a loop");
            view.undo();
            check(view.getActiveMMLPart().getMMLNoteEventList().get(1).getVelocity() == 10
                    && view.getActiveTrack().getVolume() == 47, "velocity undo altered mixer");
            view.undo();
            check(view.getActiveTrack().getVolume() == MMLTrack.INITIAL_VOLUME
                    && view.getActiveTrack().getProgram() == 1, "volume was not one undo step");
            view.undo();
            check(view.getActiveTrack().getProgram() == 0, "cancel or live preview polluted undo history");
            System.out.println("PASS stop and undo velocity, volume, instrument");
            return null;
        });
    }

    public static void main(String[] args) {
        int status = 1;
        try {
            var home = Files.createTempDirectory("eyeotcco-loop-mixer-");
            System.setProperty("user.home", home.toString());
            try (Sequencer player = MidiSystem.getSequencer(false)) {
                player.open();
                var prefs = MabiIccoProperties.getInstance();
                prefs.newVisual.set(true);
                prefs.laf.set(Laf.DARK);
                Laf.DARK.update();
                try (var test = new LoopMixerRegression(player)) {
                    test.run();
                }
            } finally {
                edt(() -> { for (var w : Window.getWindows()) w.dispose(); return null; });
                try (var paths = Files.walk(home)) {
                    for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
            status = 0;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        System.exit(status);
    }
}
