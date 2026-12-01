package jp.fourthline.mabiicco.midi;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.sun.media.sound.DLSInstrument;
import com.sun.media.sound.DLSRegion;
import com.sun.media.sound.DLSSample;
import com.sun.media.sound.DLSSampleOptions;

/** Snapshot of the loaded DLS's sample zones, not a claim about the game engine. */
public final class TieSampleRegions {
    private static final int NOTE_COUNT = 108;
    private static final Layer[] SILENCE = new Layer[0];
    private static final Comparator<Layer> LAYER_ORDER = Comparator.comparingInt(Layer::sample)
            .thenComparingInt(Layer::root).thenComparingInt(Layer::fine)
            .thenComparingLong(Layer::channel).thenComparingInt(Layer::phase)
            .thenComparingInt(Layer::exclusive).thenComparingInt(Layer::options);

    private record Layer(int sample, int root, int fine, long channel, int phase, int exclusive, int options) {}
    private record Region(int low, int high, int velocityLow, int velocityHigh, Layer layer) {}

    private final boolean definition;
    private final int[] boundaries;
    private final Layer[][][] voices;

    private TieSampleRegions(boolean definition, int[] boundaries, Layer[][][] voices) {
        this.definition = definition;
        this.boundaries = boundaries;
        this.voices = voices;
    }

    public static TieSampleRegions from(InstClass instrument) {
        if (instrument == null || !supported(instrument.getType())
                || !(instrument.getInstrument() instanceof DLSInstrument dls)) return unknown();

        Map<DLSSample, Integer> samples = new IdentityHashMap<>();
        List<Region> regions = new ArrayList<>();
        for (DLSRegion region : dls.getRegions()) {
            if (region == null || region.getSample() == null) continue;
            DLSSample sample = region.getSample();
            DLSSampleOptions options = region.getSampleoptions();
            if (options == null) options = sample.getSampleoptions();
            if (options == null) continue;
            if (options.getUnitynote() < 0 || options.getUnitynote() > 127) continue;
            int low = Math.max(0, region.getKeyfrom()), high = Math.min(127, region.getKeyto());
            int velocityLow = Math.max(1, region.getVelfrom()), velocityHigh = Math.min(127, region.getVelto());
            if (low > high || velocityLow > velocityHigh) continue;
            int id = samples.computeIfAbsent(sample, unused -> samples.size());
            Layer layer = new Layer(id, options.getUnitynote(), options.getFinetune(), region.getChannel(),
                    region.getPhasegroup(), region.getExclusiveClass(), region.getOptions());
            regions.add(new Region(low, high, velocityLow, velocityHigh, layer));
        }
        if (regions.isEmpty()) return unknown();

        Layer[][][] voices = new Layer[NOTE_COUNT][128][];
        boolean[] playable = new boolean[NOTE_COUNT];
        for (int note = 0; note < NOTE_COUNT; note++) {
            int midi = instrument.convertNoteMML2Midi(note);
            List<Region> active = new ArrayList<>();
            for (Region region : regions) if (midi >= region.low && midi <= region.high) active.add(region);
            voices[note][0] = SILENCE;
            for (int velocity = 1; velocity < 128; velocity++) {
                List<Layer> layers = new ArrayList<>();
                for (Region region : active) {
                    if (velocity >= region.velocityLow && velocity <= region.velocityHigh) layers.add(region.layer);
                }
                layers.sort(LAYER_ORDER);
                voices[note][velocity] = layers.toArray(Layer[]::new);
                playable[note] |= !layers.isEmpty();
            }
        }
        List<Integer> changes = new ArrayList<>();
        boolean anyPlayable = playable[0];
        for (int note = 1; note < NOTE_COUNT; note++) {
            anyPlayable |= playable[note];
            if (playable[note - 1] && playable[note] && !sameZone(voices[note - 1], voices[note])) changes.add(note);
        }
        return anyPlayable ? new TieSampleRegions(true, changes.stream().mapToInt(Integer::intValue).toArray(), voices) : unknown();
    }

    private static boolean supported(InstType type) {
        return type == InstType.NORMAL || type == InstType.VOICE || type == InstType.CHORUS;
    }

    private static TieSampleRegions unknown() {
        return new TieSampleRegions(false, new int[0], null);
    }

    private static boolean sameZone(Layer[][] first, Layer[][] second) {
        for (int velocity = 1; velocity < 128; velocity++) {
            if (!Arrays.equals(first[velocity], second[velocity])) return false;
        }
        return true;
    }

    public boolean hasDefinition() { return definition; }
    public int[] boundaries() { return boundaries.clone(); }

    /** A boundary is the first note in the upper zone, in either direction. */
    public boolean crosses(int from, int to) {
        if (!definition || from < 0 || to < 0 || from >= NOTE_COUNT || to >= NOTE_COUNT || from == to) return false;
        int low = Math.min(from, to), high = Math.max(from, to);
        for (int boundary : boundaries) if (low < boundary && high >= boundary) return true;
        return false;
    }

    /**
     * Correction for one unambiguous voice reusing the exact same sample with
     * different root/fine tuning. Different samples or layered zones stay at 0.
     * Velocity is the MIDI note-on velocity (1..127), not the MML volume.
     */
    public double sameSampleRootShift(int anchorMml, int targetMml, int velocity) {
        return rootShift(anchorMml, targetMml, velocity, false);
    }

    double rootShift(int anchorMml, int targetMml, int velocity, boolean allowDifferentSample) {
        if (!definition || anchorMml < 0 || targetMml < 0 || anchorMml >= NOTE_COUNT || targetMml >= NOTE_COUNT
                || velocity < 1 || velocity > 127) return 0.0;
        Layer[] anchor = voices[anchorMml][velocity], target = voices[targetMml][velocity];
        if (anchor.length != 1 || target.length != 1 || (!allowDifferentSample && anchor[0].sample != target[0].sample)) return 0.0;
        return anchor[0].root - target[0].root + (target[0].fine - anchor[0].fine) / 100.0;
    }

    public String describe() {
        if (!definition) return text("No sample boundaries available in this soundbank.",
                "현재 음원에서 샘플 경계를 확인할 수 없습니다.", "現在の音源ではサンプル境界を確認できません。");
        return text("Sample boundaries in the current DLS: %d (unverified in game)",
                "현재 DLS 음원 기준 샘플 경계 %d개 (게임 기준 미확인)", "現在のDLS音源のサンプル境界：%dか所（ゲーム内未確認）").formatted(boundaries.length);
    }
}
