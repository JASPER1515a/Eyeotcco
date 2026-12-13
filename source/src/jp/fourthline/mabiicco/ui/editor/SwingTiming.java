package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.io.ByteArrayInputStream;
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

/** Maps absolute note edges through one shared, bar-relative swing grid. */
public final class SwingTiming {
    private static final int MIN = MMLTicks.minimumTick();
    private final MMLScore source;
    private final int unit, pair, from, to;
    private boolean stabilize;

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

    private SwingTiming(MMLScore source, int unit, int fromFirst, int fromSecond, int first, int second) {
        if (unit != 8 && unit != 16) throw new IllegalArgumentException(text(
                "Choose eighth or sixteenth notes.", "8분음표 또는 16분음표를 선택하세요.", "8分音符または16分音符を選んでください。"));
        this.source = source;
        this.unit = unit;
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
        return new SwingTiming(source, unit, fromFirst, fromSecond, first, second).transform();
    }

    static MMLScore stabilized(MMLScore source, int unit, int a, int b, int c, int d) throws Exception {
        var timing = new SwingTiming(source, unit, a, b, c, d);
        timing.stabilize = true;
        return timing.transform();
    }

    private int division(int first, int second) {
        int split = SwingGrid.split(unit, first, second);
        if (split < MIN || pair - split < MIN) {
            throw new IllegalArgumentException(text("Both sides of the swing ratio must be at least 6 ticks.",
                    "스윙 비율의 앞뒤 길이가 각각 6틱 이상이어야 합니다.", "スウィングの前後の長さはそれぞれ6ティック以上にしてください。"));
        }
        return split;
    }

    private int map(int tick) {
        if (from == to && !stabilize) return tick;
        var measure = new Measure(source, tick);
        int bar = measure.measuredTick();
        int within = (tick - bar) % pair;
        int start = tick - within;
        // An unmatched final subdivision in 3/8, 5/8, etc. never borrows from the next bar.
        if (within == 0 || start + pair > bar + measure.getMeasureTick()) return tick;
        // Stabilize absolute edges only. Never add a rounding error to the next pair.
        if (stabilize) {
            int tolerance = unit == 8 ? 3 : 2;
            if (within <= tolerance) return start;
            if (pair - within <= tolerance) return start + pair;
            if (Math.abs(within - from) <= tolerance) return start + to;
        }
        if (within <= from) return start + inner(within, from, to);
        return start + to + inner(within - from, pair - from, pair - to);
    }

    private int inner(int offset, int oldSpan, int newSpan) {
        int target = (offset * newSpan + oldSpan / 2) / oldSpan;
        if (!stabilize || offset == oldSpan || from == to) return target;
        // If a subdivision lands on an unsupported length, move the shared
        // boundary by at most two ticks while retaining the exact pair length.
        for (int delta : new int[]{0, -1, 1, -2, 2}) {
            int candidate = target + delta;
            if (valid(candidate) && valid(newSpan - candidate)) return candidate;
        }
        return target;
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
        int lastEnd = target.getStartOffset(part);
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            int start = map(n.getTickOffset()), end = map(n.getEndTick());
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
            for (int offset : n.getPreservedTieOffsets()) {
                int boundary = map(n.getTickOffset() + offset);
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
