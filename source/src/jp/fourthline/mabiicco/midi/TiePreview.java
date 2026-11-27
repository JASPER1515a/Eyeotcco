package jp.fourthline.mabiicco.midi;

import java.util.List;
import java.util.function.IntBinaryOperator;
import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import jp.fourthline.mmlTools.MMLNoteEvent;

/** Preview-only approximation: retain the first sample and its DLS tuning at each join. */
public final class TiePreview {
    private static volatile boolean enabled = true;
    private TiePreview() {}
    public static boolean isEnabled() { return enabled; }
    public static void setEnabled(boolean value) { enabled = value; }

    public static boolean supportsPitchConnection(InstClass instrument) {
        if (instrument == null) return false;
        InstType type = instrument.getType();
        return type == InstType.NORMAL || type == InstType.VOICE || type == InstType.CHORUS;
    }

    /** Dedicated tied channel protects the normal channel's release tails. */
    public static void appendPart(Track track, List<MMLNoteEvent> notes, InstClass instrument,
            int normalChannel, int tiedChannel, int attackDelay, long resumeTick,
            IntBinaryOperator velocityConverter) throws InvalidMidiDataException {
        long resume = Math.max(0, resumeTick);
        TieSampleRegions regions = null;
        for (int first = 0; first < notes.size();) {
            MMLNoteEvent note = notes.get(first);
            if (note.isMute() || !validMidi(instrument, note)) { first++; continue; }
            int last = first;
            while (last + 1 < notes.size()) {
                MMLNoteEvent from = notes.get(last), to = notes.get(last + 1);
                if (!from.isTieToNext() || from.getEndTick() != to.getTickOffset()
                        || to.isMute() || !validMidi(instrument, to)) break;
                last++;
            }
            if (last > first) {
                if (regions == null) regions = TieSampleRegions.from(instrument);
                appendChain(track, notes, first, last, instrument, regions, tiedChannel,
                        attackDelay, resume, velocityConverter);
            } else {
                long on = Math.max(resume + 1, (long) note.getTickOffset() + attackDelay + 1);
                long off = (long) note.getEndTick() + attackDelay;
                int velocity = clamp(velocityConverter.applyAsInt(note.getNote(), note.getVelocity()), 0, 127);
                if (off > on && velocity > 0) {
                    int pitch = instrument.convertNoteMML2Midi(note.getNote());
                    event(track, ShortMessage.NOTE_ON, normalChannel, pitch, velocity, on);
                    event(track, ShortMessage.NOTE_OFF, normalChannel, pitch, 0, off);
                }
            }
            first = last + 1;
        }
    }

    private static boolean validMidi(InstClass instrument, MMLNoteEvent note) {
        if (note.getNote() < -1 || note.getTick() <= 0) return false;
        int pitch = instrument.convertNoteMML2Midi(note.getNote());
        return pitch >= 0 && pitch <= 127;
    }

    private static void appendChain(Track track, List<MMLNoteEvent> notes, int first, int last,
            InstClass instrument, TieSampleRegions regions, int channel, int delay, long resume,
            IntBinaryOperator velocityConverter) throws InvalidMidiDataException {
        long end = (long) notes.get(last).getEndTick() + delay;
        long on = Math.max(resume + 1, (long) notes.get(first).getTickOffset() + delay + 1);
        if (end <= on) return;
        int anchor = instrument.convertNoteMML2Midi(notes.get(first).getNote());
        int maximumVelocity = 0, current = first;
        for (int i = first; i <= last; i++) {
            MMLNoteEvent note = notes.get(i);
            maximumVelocity = Math.max(maximumVelocity,
                    clamp(velocityConverter.applyAsInt(note.getNote(), note.getVelocity()), 0, 127));
            if ((long) note.getTickOffset() + delay <= on) current = i;
        }
        if (maximumVelocity == 0) return;
        double[] intervals = new double[last - first + 1];
        double maximumInterval = 0;
        for (int i = first; i <= last; i++) {
            MMLNoteEvent note = notes.get(i);
            double plain = instrument.convertNoteMML2Midi(note.getNote()) - anchor;
            double shifted = plain + regions.sameSampleRootShift(notes.get(first).getNote(), note.getNote(), maximumVelocity);
            // Only reuse a sample's documented tuning, never infer tuning across
            // different samples or force a game-specific octave wrap.
            double interval = Double.isFinite(shifted) && Math.abs(shifted) <= 126 ? shifted : plain;
            intervals[i - first] = interval;
            maximumInterval = Math.max(maximumInterval, Math.abs(interval));
        }
        // Gervill's positive endpoint loses pitch precision at 16383. Leave
        // one semitone of headroom so every playable MML interval is internal.
        int range = Math.min(127, Math.max(2, (int) Math.ceil(maximumInterval) + 1));
        // Remove the previous tied chain's release before changing its pitch.
        event(track, ShortMessage.CONTROL_CHANGE, channel, 120, 0, on);
        setBendRange(track, channel, range, on);
        bend(track, channel, intervals[current - first], range, on);
        expression(track, channel, notes.get(current), maximumVelocity, velocityConverter, on);
        event(track, ShortMessage.NOTE_ON, channel, anchor, maximumVelocity, on);
        for (int i = current + 1; i <= last; i++) {
            MMLNoteEvent note = notes.get(i);
            long tick = (long) note.getTickOffset() + delay;
            bend(track, channel, intervals[i - first], range, tick);
            expression(track, channel, note, maximumVelocity, velocityConverter, tick);
        }
        event(track, ShortMessage.NOTE_OFF, channel, anchor, 0, end);
        // Keep the final pitch during release. Stop or the next chain resets it.
    }

    private static void expression(Track track, int channel, MMLNoteEvent note, int maximum,
            IntBinaryOperator velocityConverter, long tick) throws InvalidMidiDataException {
        int velocity = clamp(velocityConverter.applyAsInt(note.getNote(), note.getVelocity()), 0, 127);
        int expression = (int) Math.round(127.0 * velocity / maximum);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 11, clamp(expression, 0, 127), tick);
    }

    public static int pitchBendValue(int semitones, int range) {
        return pitchBendValue((double) semitones, range);
    }

    public static int pitchBendValue(double semitones, int range) {
        if (!Double.isFinite(semitones) || range < 1 || range > 127 || Math.abs(semitones) > range)
            throw new IllegalArgumentException("Pitch range");
        double scale = semitones >= 0 ? 8191.0 : 8192.0;
        return clamp(8192 + (int) Math.round(scale * semitones / range), 0, 16383);
    }

    private static void bend(Track track, int channel, double semitones, int range, long tick)
            throws InvalidMidiDataException {
        int value = pitchBendValue(semitones, range);
        event(track, ShortMessage.PITCH_BEND, channel, value & 127, value >> 7, tick);
    }

    private static void setBendRange(Track track, int channel, int range, long tick)
            throws InvalidMidiDataException {
        event(track, ShortMessage.CONTROL_CHANGE, channel, 101, 0, tick);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 100, 0, tick);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 6, range, tick);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 38, 0, tick);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 101, 127, tick);
        event(track, ShortMessage.CONTROL_CHANGE, channel, 100, 127, tick);
    }

    private static int clamp(int value, int lower, int upper) {
        return Math.min(upper, Math.max(lower, value));
    }
    private static void event(Track track, int command, int channel, int first, int second, long tick)
            throws InvalidMidiDataException {
        track.add(new MidiEvent(new ExtendMessage(command, channel, first, second), tick));
    }
}
