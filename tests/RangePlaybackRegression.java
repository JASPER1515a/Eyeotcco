import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sound.midi.*;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Real sequencer and extended-channel receiver, without an audio device or sound bank. */
public final class RangePlaybackRegression {
    private static final MabiDLS editor = MabiDLS.getInstance();
    private static final int STRIDE = MMLScore.MAX_TRACK * 4;
    private static final int CHANNELS = STRIDE * 4;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void set(String field, Object value) throws Exception {
        var f = MabiDLS.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(editor, value);
    }

    private static final class Monitor implements Receiver {
        final int[] bends = new int[CHANNELS];
        final int[] ranges = new int[CHANNELS];
        final List<Integer> attackRanges = new ArrayList<>();
        final List<Integer> notes = new ArrayList<>();
        final List<Integer> pitches = new ArrayList<>();
        final Set<Integer> held = new HashSet<>();
        boolean duplicate;

        Monitor() { Arrays.fill(bends, 8192); }

        public synchronized void send(MidiMessage midi, long stamp) {
            if (!(midi instanceof ShortMessage m)) return;
            int ch = m.getChannel(), key = ch * 128 + m.getData1();
            if (m.getCommand() == ShortMessage.CONTROL_CHANGE && m.getData1() == 6) {
                ranges[ch] = m.getData2();
            } else if (m.getCommand() == ShortMessage.PITCH_BEND) {
                bends[ch] = m.getData1() + 128 * m.getData2();
            } else if (m.getCommand() == ShortMessage.NOTE_ON && m.getData2() > 0) {
                if (!held.add(key)) duplicate = true;
                notes.add(key);
                pitches.add(bends[ch]);
                attackRanges.add(ranges[ch]);
                notifyAll();
            } else if (m.getCommand() == ShortMessage.NOTE_OFF || m.getCommand() == ShortMessage.NOTE_ON) {
                held.remove(key);
            }
        }

        synchronized void await(int count) throws Exception {
            long deadline = System.nanoTime() + 4_000_000_000L;
            while (notes.size() < count && System.nanoTime() < deadline) wait(20);
            check(notes.size() >= count, "Expected " + count + " attacks, got " + notes);
        }

        synchronized void reset() {
            check(!duplicate && held.isEmpty(), "Missing release or duplicate attack " + held);
            notes.clear();
            pitches.clear();
            attackRanges.clear();
        }
        public void close() {}
    }

    private static void add(MMLTrack track, int part, int key, int start, int ticks, int volume, boolean tie) {
        var event = new MMLNoteEvent(key, ticks, start, volume);
        event.setTieToNext(tie);
        track.getMMLEventAtIndex(part).addMMLNoteEvent(event);
    }

    private static MMLScore sample() {
        var score = new MMLScore();
        var first = new MMLTrack();
        add(first, 0, 48, 0, 48, 10, false);
        add(first, 0, 50, 48, 48, 10, false);
        add(first, 0, 52, 96, 48, 10, false);
        add(first, 0, 54, 144, 48, 0, false);
        add(first, 1, 55, 0, 144, 8, false);
        score.addTrack(first);
        var second = new MMLTrack();
        add(second, 0, 60, 0, 144, 7, false);
        score.addTrack(second);
        score.getTempoEventList().add(new MMLTempoEvent(240, 0));
        score.getTempoEventList().add(new MMLTempoEvent(120, 48));
        return score;
    }

    private static void verifySpan(Sequencer player, Monitor monitor, boolean slurs) throws Exception {
        TiePreview.setEnabled(slurs);
        var score = sample();
        editor.setLoop(true);
        editor.createSequenceAndStart(score, 200, 24, 96);
        check(editor.isRangeLoopActive() && editor.isLoop(), "independent modes");
        check(player.getLoopStartPoint() == 24 && player.getTickLength() == 96, "absolute range");
        check(player.getLoopCount() == Sequencer.LOOP_CONTINUOUSLY, "native loop");
        check(player.getSequence().getMicrosecondLength() == 375000, "tempo changes retained");
        int releases = 0;
        for (Track track : player.getSequence().getTracks()) {
            for (int i = 0; i < track.size(); ++i) {
                MidiEvent event = track.get(i);
                if (!(event.getMessage() instanceof ShortMessage msg)) continue;
                check(event.getTick() >= 24 && event.getTick() <= 96, "unclipped voice");
                if (event.getTick() == 96) {
                    check(msg.getCommand() == ShortMessage.NOTE_OFF, "right edge attack");
                    ++releases;
                }
            }
        }
        check(releases == 3, "all parts released at end");
        monitor.await(8);
        player.stop();
        check(monitor.notes.subList(0, 8).equals(List.of(60, 128+67, 512+72, 62,
                60, 128+67, 512+72, 62)), "partial voices and exact repeat " + monitor.notes);
        check(editor.isRangeLoopActive(), "pause retains range");
        editor.seekPreview(180);
        check(!player.isRunning() && player.getTickPosition() == 24, "paused seek stays in range");
        monitor.reset();
        editor.createSequenceAndStart(score, 60, 24, 96);
        monitor.await(7);
        player.stop();
        check(monitor.notes.subList(0, 7).equals(List.of(62, 128+67, 512+72,
                60, 128+67, 512+72, 62)), "resume only on first pass " + monitor.notes);
        monitor.reset();
        editor.createSequenceAndStart(score, 24, 24, 96);
        monitor.await(3);
        editor.seekPreview(60);
        monitor.await(6);
        check(editor.isRangeLoopActive() && player.getLoopStartPoint() == 24, "seek retains range");
        editor.seekPreview(130);
        check(player.getTickPosition() >= 24 && player.getTickPosition() <= 96, "outside seek");
        player.stop();
        monitor.reset();
        editor.clearRangeLoop();
        check(!editor.isRangeLoopActive() && editor.isLoop() && player.getLoopCount() == 0
                && player.getLoopStartPoint() == 0 && player.getLoopEndPoint() == -1, "reset defaults");
        editor.setLoop(false);
    }

    private static void checkTies(Sequencer player, Monitor monitor) throws Exception {
        TiePreview.setEnabled(true);
        var score = new MMLScore();
        var track = new MMLTrack();
        add(track, 0, 48, 0, 24, 9, true);
        add(track, 0, 51, 24, 24, 8, true);
        add(track, 0, 46, 48, 48, 8, false);
        score.addTrack(track);
        score.getTempoEventList().add(new MMLTempoEvent(240, 0));
        editor.createSequenceAndStart(score, 55, 28, 74);
        monitor.await(3);
        player.stop();
        check(monitor.pitches.get(0) < 8192 && monitor.pitches.get(1) > 8192
                && monitor.pitches.get(2).equals(monitor.pitches.get(1)), "held pitch " + monitor.pitches);
        check(monitor.notes.stream().allMatch(n -> n == STRIDE * 128 + 60), "extended chain channel");
        check(monitor.bends[STRIDE] == 8192, "pitch reset after stop");
        monitor.reset();
        editor.createSequenceAndStart(score, 28, 28, 74);
        monitor.await(2);
        player.stop();
        check(monitor.attackRanges.get(0) == 4 && monitor.attackRanges.get(1) == 4,
                "all pitch controls restored on the first tick " + monitor.attackRanges);
        monitor.reset();
    }

    private static void checkSilence(Sequencer player, Monitor monitor) throws Exception {
        var score = sample();
        editor.createSequenceAndStart(score, 0, 160, 208);
        check(player.getTickLength() == 208, "silent tail and extra space");
        long last = 160, deadline = System.nanoTime() + 3_000_000_000L;
        int wraps = 0;
        while (wraps < 2 && player.isRunning() && System.nanoTime() < deadline) {
            long tick = player.getTickPosition();
            if (tick < last) ++wraps;
            last = tick;
            Thread.sleep(4);
        }
        player.stop();
        check(wraps == 2 && monitor.notes.isEmpty(), "silent passes through V0");
        editor.createSequenceAndStart(score, 47, 47, 48);
        monitor.await(6);
        player.stop();
        monitor.reset();
        editor.createSequenceAndStart(score, 0);
        check(!editor.isRangeLoopActive() && player.getLoopCount() == 0 && player.getTickLength() == 192,
                "regular playback after range");
        player.stop();
        monitor.reset();
        for (int i = 0; i < 6; ++i) {
            editor.createSequenceAndStart(score, 0, 0, 24);
            monitor.await(3);
            editor.seekPreview(4);
            monitor.await(6);
            editor.clearRangeLoop();
            check(!player.isRunning(), "rapid cancellation");
            monitor.reset();
        }
        editor.createSequenceAndStart(score, 0, 80, 80);
        check(!editor.isRangeLoopActive(), "empty range");
        player.stop();
        monitor.reset();
    }

    public static void main(String[] args) throws Exception {
        var channels = new MidiChannel[CHANNELS];
        Arrays.fill(channels, Proxy.newProxyInstance(MidiChannel.class.getClassLoader(),
                new Class<?>[] { MidiChannel.class }, (proxy, method, params) -> null));
        editor.getAllInst().add(new InstClass("Test,N", 0, 0, null));
        set("channel", channels);
        set("midiChannelProgram", new int[CHANNELS]);
        set("allLoaded", true);
        var monitor = new Monitor();
        try (Sequencer player = MidiSystem.getSequencer(false)) {
            player.open();
            set("sequencer", player);
            player.getTransmitter().setReceiver(new ExtendMessage.ExtendReceiver(monitor, CHANNELS));
            verifySpan(player, monitor, true);
            verifySpan(player, monitor, false);
            checkTies(player, monitor);
            checkSilence(player, monitor);
        }
        System.out.println("Range playback checks passed.");
    }
}
