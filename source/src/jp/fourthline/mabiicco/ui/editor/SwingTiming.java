package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLScoreSerializer;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.MMLVerifyException;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;
import jp.fourthline.mmlTools.core.MMLException;

/** Change only complete, bar-relative pairs on the selected grid in each part. */
public final class SwingTiming {
    private static final int MIN = MMLTicks.minimumTick();
    private final MMLScore source;
    private final int unit, pair, from, to;
    private final boolean stabilize, includeTriplets;

    /** Check the actual mobile duration table, including tied representations. */
    private static final boolean[] supported = mobileLengths();
    private static boolean[] mobileLengths() {
        boolean[] ok = new boolean[2 * MMLTickTable.TPQN + 1];
        try (var scope = MMLTickTable.getInstance().useThreadTable(MMLTickTable.Switch.MB)) {
            for (int n = MIN; n < ok.length; n++) {
                try {
                    new MMLTicks("c", n).toMMLText();
                    ok[n] = true;
                } catch (MMLException ex) { /* no representation at this length */ }
            }
        }
        return ok;
    }

    private static boolean valid(int ticks) {
        return ticks >= supported.length || (ticks >= MIN && supported[ticks]);
    }

    private SwingTiming(MMLScore source, int unit, int fromFirst, int fromSecond, int first, int second,
                        boolean stabilize, boolean includeTriplets) {
        if (unit != 8 && unit != 16) throw new IllegalArgumentException(text(
                "Choose eighth or sixteenth notes.", "8분음표 또는 16분음표를 선택하세요.", "8分音符または16分音符を選んでください。"));
        this.source = source;
        this.unit = unit;
        this.stabilize = stabilize;
        this.includeTriplets = includeTriplets;
        pair = 8 * MMLTickTable.TPQN / unit;
        from = division(fromFirst, fromSecond);
        to = division(first, second);
    }

    /** Apply swing to a straight (1:1) score without modifying it. */
    public static MMLScore apply(MMLScore source, int unit, int first, int second) throws Exception {
        return apply(source, unit, 1, 1, first, second);
    }

    /** Remap an existing swing ratio. A destination of 1:1 restores straight pair subdivisions. */
    public static MMLScore apply(MMLScore source, int unit, int fromFirst, int fromSecond,
                                 int first, int second) throws Exception {
        return apply(source, unit, fromFirst, fromSecond, first, second, false, false);
    }

    static MMLScore stabilized(MMLScore source, int unit, int a, int b, int c, int d) throws Exception {
        return apply(source, unit, a, b, c, d, true, false);
    }

    static MMLScore apply(MMLScore source, int unit, int a, int b, int c, int d,
                          boolean stabilize, boolean includeTriplets) throws Exception {
        return new SwingTiming(source, unit, a, b, c, d, stabilize, includeTriplets).transform();
    }

    // Keep the middle third intact. Divide the other two thirds in the same
    // ratio as the pair, rounding to a mobile-safe duration on both ends.
    static int tripletFirst(int pair, int split) {
        int outer = 2 * (pair / 3);
        int ideal = (2 * split + 1) / 3;
        for (int radius = 0; radius <= outer; radius++) {
            for (int n : new int[]{ideal - radius, ideal + radius}) {
                if (valid(n) && valid(outer - n)) return n;
            }
        }
        return pair / 3;
    }

    private boolean completeTriplet(List<MMLNoteEvent> notes, int index, int span) {
        if (index + 2 >= notes.size()) return false;
        var a = notes.get(index);
        var b = notes.get(index + 1);
        var c = notes.get(index + 2);
        int start = a.getTickOffset();
        if (a.getEndTick() != b.getTickOffset() || b.getTick() != span / 3
                || b.getEndTick() != c.getTickOffset() || c.getEndTick() != start + span) return false;
        var measure = new Measure(source, start);
        int bar = measure.measuredTick();
        return (start - bar) % span == 0 && start + span <= bar + measure.getMeasureTick();
    }

    private Map<Integer, Integer> tripletEdges(List<MMLNoteEvent> notes) {
        if (!includeTriplets) return Map.of();
        var edges = new HashMap<Integer, Integer>();
        int third = pair / 3;
        int before = tripletFirst(pair, from);
        int after = tripletFirst(pair, to);
        for (int i = 0; i + 2 < notes.size(); i++) {
            var a = notes.get(i);
            // Straight triplets can coexist with pairs that were swung earlier.
            if (a.getTick() == after || (a.getTick() != before && a.getTick() != third)) continue;
            if (!completeTriplet(notes, i, pair)) continue;
            int start = a.getTickOffset();
            edges.put(a.getEndTick(), start + after);
            edges.put(notes.get(i + 1).getEndTick(), start + after + third);
            i += 2;
        }
        return edges;
    }

    private int division(int first, int second) {
        int split = SwingGrid.split(unit, first, second);
        if (split < MIN || pair - split < MIN) {
            throw new IllegalArgumentException(text("Both sides of the swing ratio must be at least 6 ticks.",
                    "스윙 비율의 앞뒤 길이가 각각 6틱 이상이어야 합니다.", "スウィングの前後の長さはそれぞれ6ティック以上にしてください。"));
        }
        return split;
    }

    private int tolerance() {
        return stabilize ? (unit == 8 ? 3 : 2) : 0;
    }

    // A midpoint may be shared by two eighths or by the middle two of four
    // sixteenths. Decide for the whole pair before moving either endpoint.
    private Set<Integer> protectedPairs(List<MMLNoteEvent> notes, int origin) {
        var keep = new HashSet<Integer>();
        int bar = Measure.measuredTick(source, origin);
        if ((origin - bar) % pair != 0) keep.add(origin - (origin - bar) % pair);
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            // A longer triplet has an attack at tick 32 too, but it spans
            // both sixteenth pairs. Do not straighten only half of it.
            if (unit == 16 && note.getTick() == 2 * pair / 3 && completeTriplet(notes, i, 2 * pair)) {
                keep.add(note.getTickOffset());
                keep.add(note.getTickOffset() + pair);
            }
            checkEdge(keep, note.getTickOffset());
            checkEdge(keep, note.getEndTick());
            if (!notationInsideSwing(note)) {
                for (int offset : note.getPreservedTieOffsets()) checkEdge(keep, note.getTickOffset() + offset);
            }
        }
        return keep;
    }

    // A duration such as 58 ticks is written as 48 & 10 in MMI. On reload
    // that spelling must not turn one swung note into two rhythmic attacks.
    private boolean notationInsideSwing(MMLNoteEvent note) {
        if (from * 2 == pair || !note.hasPreservedTieOffsets()) return false;
        int tick = note.getTickOffset();
        int within = (tick - Measure.measuredTick(source, tick)) % pair;
        return (within == 0 && note.getTick() == from)
                || (within == from && note.getTick() == pair - from);
    }

    private void checkEdge(Set<Integer> keep, int tick) {
        int within = (tick - Measure.measuredTick(source, tick)) % pair;
        int tolerance = tolerance();
        if (within > tolerance && pair - within > tolerance && Math.abs(within - from) > tolerance) {
            keep.add(tick - within);
        }
    }

    private int map(int tick, Set<Integer> keep, Map<Integer, Integer> triplets) {
        Integer edge = triplets.get(tick);
        if (edge != null) return edge;
        if (from == to && !stabilize) return tick;
        var measure = new Measure(source, tick);
        int bar = measure.measuredTick();
        int within = (tick - bar) % pair;
        int start = tick - within;
        // An unmatched final subdivision in 3/8, 5/8, etc. never borrows from the next bar.
        if (within == 0 || start + pair > bar + measure.getMeasureTick() || keep.contains(start)) return tick;
        // Stabilize absolute edges only. Never add a rounding error to the next pair.
        if (stabilize) {
            int tolerance = tolerance();
            if (within <= tolerance) return start;
            if (pair - within <= tolerance) return start + pair;
            if (Math.abs(within - from) <= tolerance) return start + to;
        }
        return within == from ? start + to : tick;
    }

    private MMLScore transform() throws Exception {
        // Copy project metadata independently. Use live note lists below, since edits may predate MML generation.
        var result = new MMLScore();
        new MMLScoreSerializer(result).parse(new ByteArrayInputStream(source.getObjectState()));
        result.setUserViewMeasure(source.getUserViewMeasure());
        result.getTempoEventList().clear();
        for (var tempo : source.getTempoEventList()) result.getTempoEventList().add(tempo.clone());
        for (int i = 0; i < source.getTrackCount(); i++) {
            var original = source.getTrack(i);
            var target = result.getTrack(i);
            target.setScorebookGroups(original.getScorebookGroups());
            for (int p = 0; p < original.getMMLEventList().size(); p++) {
                remapPart(original, target, i, p);
            }
        }
        try {
            return result.generateAll();
        } catch (MMLExceptionList | MMLVerifyException ex) {
            throw new IllegalArgumentException(text("MML cannot represent this timing. Try a milder swing ratio.",
                    "이 타이밍은 MML로 표현할 수 없습니다. 스윙 비율을 1:1에 더 가깝게 조정하세요.",
                    "このタイミングはMMLで表現できません。スウィングの比率を1:1に近づけてください。"), ex);
        }
    }

    private void remapPart(MMLTrack original, MMLTrack target, int track, int part) {
        var notes = original.getMMLEventAtIndex(part).getMMLNoteEventList();
        var events = target.getMMLEventAtIndex(part).getMMLNoteEventList();
        events.clear();
        var keep = protectedPairs(notes, original.getStartOffset(part));
        var triplets = tripletEdges(notes);
        int lastEnd = target.getStartOffset(part);
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            int start = map(n.getTickOffset(), keep, triplets), end = map(n.getEndTick(), keep, triplets);
            int gap = start - lastEnd;
            int oldEnd = i == 0 ? original.getStartOffset(part) : notes.get(i - 1).getEndTick();
            if (gap < 0 || (gap > 0 && gap < MIN) || end >= MMLEvent.MAX_TICK ||
                    (gap == 0 && oldEnd < n.getTickOffset())) {
                throw tooShort(track, part, n);
            }
            if (stabilize && gap > 0 && !valid(gap)) throw unstable(track, part, n);
            var event = new MMLNoteEvent(n.getNote(), end - start, start, n.getVelocity());
            event.setMute(n.isMute());
            event.setTuningNote(n.getTuningBase());
            event.setTieToNext(n.isTieToNext());
            int previous = start;
            boolean respell = n.getTick() != end - start && (notationInsideSwing(n)
                    || triplets.containsKey(n.getTickOffset()) || triplets.containsKey(n.getEndTick()));
            for (int offset : n.getPreservedTieOffsets()) {
                int boundary = respell
                        ? start + (offset * (end - start) + n.getTick() / 2) / n.getTick()
                        : map(n.getTickOffset() + offset, keep, triplets);
                // A mobile export may need several tied tokens for a single note.
                // Let the writer choose a new spelling if an old split no longer fits.
                if (respell && (!valid(boundary - previous) || !valid(end - boundary))) continue;
                if (boundary - previous < MIN) throw tooShort(track, part, n);
                if (stabilize && !valid(boundary - previous)) throw unstable(track, part, n);
                event.addTieOffset(boundary - start);
                previous = boundary;
            }
            if (end - previous < MIN) throw tooShort(track, part, n);
            if (stabilize && (!valid(end - previous) || !valid(end - start))) throw unstable(track, part, n);
            if (i > 0 && notes.get(i - 1).hasDeferredTieTo(n)) events.get(i - 1).deferTieTo(event);
            events.add(event);
            lastEnd = end;
        }
    }

    private static IllegalArgumentException unstable(int track, int part, MMLNoteEvent note) {
        return new IllegalArgumentException(text(
                "Track %d, part %d near tick %d contains a duration unavailable on mobile. Try a different ratio or disable stabilization.",
                "%d번 트랙 %d번 파트의 %d틱 부근에 모바일에서 표현할 수 없는 길이가 있습니다. 다른 비율을 고르거나 노트 안정화를 해제하세요.",
                "トラック%d、パート%dの%dティック付近の長さはモバイルで表現できません。比率を変更するか、安定化を解除してください。")
                .formatted(track + 1, part + 1, note.getTickOffset()));
    }

    private static IllegalArgumentException tooShort(int track, int part, MMLNoteEvent note) {
        return new IllegalArgumentException(text(
                "Track %d, part %d at tick %d would contain a note or rest too short for MML.",
                "%d번 트랙의 %d번 파트에서 %d틱 부근의 음표나 쉼표가 MML로 표현하기에 너무 짧아집니다.",
                "トラック%d、パート%dの%dティック付近の音符または休符がMMLで表現できる長さを下回ります。")
                .formatted(track + 1, part + 1, note.getTickOffset()));
    }
}
