package jp.fourthline.mabiicco.midi;

import java.util.BitSet;
import java.util.List;
import javax.sound.midi.Patch;
import javax.sound.midi.Synthesizer;
import com.sun.media.sound.DLSInstrument;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLTempoEvent;

/** Direct two-note mobile recordings at v10, t120, l8. */
final class CapturedSlurs {
    static final String BANK_NAME = "Eopneunbyeol Playback Sound Pack";
    private static final String PERFORMANCE_ONLY_BANK_NAME = "Eopneunbyeol Recorded Sound Pack";
    static final String EARLIER_BANK_NAME = "Eomneunbyeol Sound Pack";
    static final int UP_BANK = 1;
    static final int DOWN_BANK = 2;
    // Upper MIDI keys where the 190 measured flute pairs reversed by an octave.
    private static final int[] FLUTE_OCTAVE_EDGES = {28, 40, 60, 75, 87, 101, 113};
    private final BitSet rising = new BitSet(128);
    private final BitSet falling = new BitSet(128);

    static boolean isNativePack(InstClass instrument) {
        var raw = instrument.getInstrument();
        return raw != null && raw.getSoundbank() != null && supportsBank(raw.getSoundbank().getName());
    }

    static boolean supportsBank(String name) {
        return hasRecordedPreviews(name) || EARLIER_BANK_NAME.equals(name);
    }

    static boolean hasRecordedPreviews(String name) {
        return BANK_NAME.equals(name) || PERFORMANCE_ONLY_BANK_NAME.equals(name);
    }

    /** Each recorded key already has its sounding pitch baked into its waveform. */
    static int recordedRootShift(int program, int anchor, int target) {
        int lo = Math.min(anchor, target), hi = Math.max(anchor, target);
        int octaves = 0;
        if (program == 1029 && lo >= 24 && hi <= 119) {
            // Sum the measured adjacent-key changes relative to the held first sample.
            for (int edge : FLUTE_OCTAVE_EDGES) if (lo < edge && edge <= hi) octaves++;
        } else if (program == 1045 && lo == 63 && hi == 64) {
            octaves = 1;
        }
        return 12 * Integer.compare(anchor, target) * octaves;
    }

    CapturedSlurs(InstClass instrument, Synthesizer synth) {
        String prefix = "EBS " + instrument.getInstrument().getName().trim();
        loadDirection(instrument, synth, UP_BANK, prefix + " Up V10 T120 L8", rising);
        loadDirection(instrument, synth, DOWN_BANK, prefix + " Down V10 T120 L8", falling);
    }

    private void loadDirection(InstClass inst, Synthesizer synth, int bank, String name, BitSet available) {
        int program = InstClass.toMidiProram(inst.getProgram());
        var preset = inst.getInstrument().getSoundbank().getInstrument(new Patch(bank, program));
        if (!(preset instanceof DLSInstrument dls) || !name.equals(preset.getName().trim())) return;
        for (var region : dls.getRegions()) {
            int key = region.getKeyfrom();
            if (region.getSample() == null) continue;
            var tuning = region.getSampleoptions() != null ? region.getSampleoptions() : region.getSample().getSampleoptions();
            if (key >= 0 && key < 128 && region.getKeyto() == key && region.getVelto() == 127
                    && tuning != null && tuning.getUnitynote() == key) {
                available.set(key);
            }
        }
        if (!available.isEmpty() && !synth.loadInstrument(preset)) available.clear();
    }

    int capturedBank(MMLNoteEvent from, MMLNoteEvent to, List<MMLTempoEvent> tempos, int delay, long resume) {
        int key = from.getNote();
        int step = to.getNote() - key;
        long start = (long) from.getTickOffset() + delay;
        long end = (long) to.getEndTick() + delay;
        if (start < resume || key < 0 || key >= 128 || Math.abs(step) != 1
                || from.getTick() != 48 || to.getTick() != 48 || from.getVelocity() != 10
                || !(step > 0 ? rising : falling).get(key)) return 0;
        if (MMLTempoEvent.searchOnTick(tempos, start) != 120) return 0;
        for (var tempo : tempos) {
            if (tempo.getTickOffset() >= end) break;
            if (tempo.getTickOffset() > start && tempo.getTempo() != 120) return 0;
        }
        return step > 0 ? UP_BANK : DOWN_BANK;
    }
}
