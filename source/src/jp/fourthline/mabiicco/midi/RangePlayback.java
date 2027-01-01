package jp.fourthline.mabiicco.midi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import javax.sound.midi.*;
import jp.fourthline.mmlTools.MMLTempoEvent;

/** A preview-only MIDI projection. The UI continues to use absolute score ticks. */
final class RangePlayback {
    final long start, end, cursor;

    RangePlayback(long start, long end, long cursor) {
        this.start = start;
        this.end = end;
        this.cursor = position(cursor);
    }

    long position(long tick) {
        return tick >= start && tick < end ? tick : start;
    }

    Sequence clip(Sequence original, int initialTempo) throws InvalidMidiDataException {
        Sequence result = new Sequence(original.getDivisionType(), original.getResolution());
        Track[] source = original.getTracks();
        Track conductor = result.createTrack();
        for (int i = 0; i < source[0].size(); ++i) {
            MidiEvent event = source[0].get(i);
            if (event.getTick() >= end) break;
            if (event.getMessage() instanceof MetaMessage meta && meta.getType() == MMLTempoEvent.META) {
                conductor.add(event);
            }
        }
        // RealTimeSequencer uses the rewound tempo for its final timing checkpoint.
        // Restore it right at the boundary so a tempo change cannot stretch or
        // shorten the next pass. This also preserves rests and a silent V0 tail.
        byte[] tempo = new MMLTempoEvent(initialTempo, 0).getMetaData();
        conductor.add(new MidiEvent(new MetaMessage(MMLTempoEvent.META, tempo, tempo.length), end));
        // Java's seek index can land partway through a group of events at
        // one tick. Send first-pass state as a single event before the parts.
        Track initial = result.createTrack();
        var pending = new ArrayList<ShortMessage>();
        for (int i = 1; i < source.length; ++i) clipPart(source[i], result.createTrack(), pending);
        if (!pending.isEmpty()) initial.add(new MidiEvent(new FirstPass(pending), cursor));
        return result;
    }

    /**
     * For a mix edit with the same attacks and releases, keep the clock and all sounding
     * notes. Only the payloads of future messages change. Validate the entire schedule
     * first so changing to a different part layout never leaves a partially edited loop.
     */
    static boolean updateMessages(Sequence playing, Sequence updated) {
        Track[] before = playing.getTracks(), after = updated.getTracks();
        if (before.length != after.length || before.length < 2) return false;
        var changes = new java.util.IdentityHashMap<ExtendMessage, ExtendMessage>();
        // Track zero is the tempo map. Track one restores notes once on the initial seek.
        for (int i = 0; i < before.length; i++) {
            if (i == 1) continue;
            if (before[i].size() != after[i].size()) return false;
            for (int j = 0; j < before[i].size(); j++) {
                MidiEvent a = before[i].get(j), b = after[i].get(j);
                if (a.getTick() != b.getTick()) return false;
                if (a.getMessage() instanceof ExtendMessage from && b.getMessage() instanceof ExtendMessage to) {
                    if (from.getChannel() != to.getChannel() || from.getCommand() != to.getCommand()
                            || from.getData1() != to.getData1()) return false;
                    changes.put(from, from.getData2() == to.getData2() ? null : to);
                } else if (!java.util.Arrays.equals(a.getMessage().getMessage(), b.getMessage().getMessage())) {
                    return false;
                }
            }
        }
        changes.forEach(ExtendMessage::setLiveValue);
        return true;
    }

    private void clipPart(Track source, Track result, List<ShortMessage> pending) {
        // MIDI channels include extended, tied and recorded voices. A part
        // contains only one connected chain at a time, with its own controls.
        var attacks = new HashMap<Integer, MidiEvent>();
        var controls = new ArrayList<ShortMessage>();
        for (int i = 0; i < source.size(); ++i) {
            MidiEvent event = source.get(i);
            if (!(event.getMessage() instanceof ShortMessage message)) continue;
            long tick = event.getTick();
            int key = message.getChannel() * 128 + message.getData1();
            switch (message.getCommand()) {
                case ShortMessage.NOTE_ON -> {
                    if (message.getData2() > 0 && tick < end) attacks.put(key, event);
                }
                case ShortMessage.NOTE_OFF -> {
                    MidiEvent on = attacks.remove(key);
                    if (on == null) continue;
                    long begin = Math.max(start, on.getTick());
                    long stop = Math.min(end, tick);
                    if (stop <= begin) continue;
                    result.add(new MidiEvent(on.getMessage(), begin));
                    result.add(new MidiEvent(message, stop));
                    if (begin <= cursor && cursor < stop) {
                        // Restore the complete pitch-bend range and expression
                        // even when the first attack lands exactly on the cursor.
                        pending.addAll(controls);
                        if (begin < cursor) pending.add((ShortMessage) on.getMessage());
                    }
                    controls.clear();
                }
                case ShortMessage.PITCH_BEND, ShortMessage.CONTROL_CHANGE -> {
                    if (tick >= start && tick < end) {
                        result.add(event);
                        if (tick <= cursor) controls.add(message);
                    }
                }
                default -> { }  // The synth's bank-aware setup owns program selection.
            }
        }
    }

    /**
     * A seek into an already sounding voice needs one attack at the cursor.
     * Keep it on the sequencer thread so even an immediate stop releases it.
     * Later passes already attacked at the left edge or original note onset.
     */
    static final class FirstPass extends ShortMessage {
        private List<ShortMessage> pending;

        FirstPass(List<ShortMessage> messages) throws InvalidMidiDataException {
            ShortMessage first = messages.get(0);
            setMessage(first.getStatus(), first.getData1(), first.getData2());
            pending = messages;
        }

        void play(Receiver target, long stamp) {
            if (pending == null) return;
            for (ShortMessage message : pending) target.send(message, stamp);
            pending = null;
        }
    }
}
