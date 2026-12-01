package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.List;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.TimeSignature;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;

/** A tick-linear ramp. A short final interval always lands exactly on the destination. */
final class TempoRamp {
    record Grid(String label, int divisor, boolean beatRelative) {
        @Override public String toString() { return label; }

        int step(int beatTicks) {
            int base = beatRelative ? beatTicks : 4 * MMLTickTable.TPQN;
            if (base % divisor != 0 || base / divisor < MMLTicks.minimumTick())
                throw new IllegalArgumentException(text("This spacing is too short for the time signature. Select a longer interval.",
                        "이 박자표에서는 간격이 너무 짧습니다. 더 긴 간격을 선택하세요.",
                        "この拍子では間隔が短すぎます。より長い間隔を選んでください。"));
            return base / divisor;
        }
    }

    static final List<Grid> GRIDS = List.of(new Grid(text("Half note", "2분음표", "2分音符"), 2, false), new Grid(text("Quarter note", "4분음표", "4分音符"), 4, false),
            new Grid(text("Eighth note", "8분음표", "8分音符"), 8, false), new Grid(text("Sixteenth note", "16분음표", "16分音符"), 16, false), new Grid(text("32nd note", "32분음표", "32分音符"), 32, false),
            new Grid(text("64th note", "64분음표", "64分音符"), 64, false), new Grid(text("1 beat", "1박", "1拍"), 1, true), new Grid(text("1/2 beat", "1박의 1/2", "1/2拍"), 2, true),
            new Grid(text("1/4 beat", "1박의 1/4", "1/4拍"), 4, true), new Grid(text("1/8 beat", "1박의 1/8", "1/8拍"), 8, true));

    private record Span(int start, int step, int firstRow) {}
    private final List<Span> spans = new ArrayList<>();
    final int start, end, from, to;
    private int gridRows;

    static int position(MMLScore score, int bar, int beat) {
        int lastBar = new Measure(score, MMLEvent.MAX_TICK - 1).getMeasure() + 1;
        if (bar < 1 || bar > lastBar) throw new IllegalArgumentException(text("The bar is outside the score's range.", "악보에서 지정할 수 있는 마디 범위를 벗어났습니다.", "指定できる小節の範囲を超えています。"));
        int head = TimeSignature.measureToTick(score, bar - 1);
        Measure meter = new Measure(score, head);
        if (beat < 1 || beat > meter.getNumTime())
            throw new IllegalArgumentException(text("Bar %d has only %d beats.", "%d마디는 %d박까지 지정할 수 있습니다.", "%d小節は%d拍まで指定できます。").formatted(bar, meter.getNumTime()));
        int tick = head + (beat - 1) * meter.getBeatTick();
        if (tick >= MMLEvent.MAX_TICK) throw new IllegalArgumentException(text("The position exceeds the maximum score length.", "악보의 최대 길이를 벗어났습니다.", "楽譜の最大長を超えています。"));
        return tick;
    }

    TempoRamp(MMLScore score, int start, int end, int from, int to, Grid grid) {
        if (start < 0 || end <= start || end >= MMLEvent.MAX_TICK)
            throw new IllegalArgumentException(text("Choose an end position after the start position.", "끝 위치를 시작 위치보다 뒤로 지정하세요.", "終了位置を開始位置より後に設定してください。"));
        if (Math.min(from, to) < 32 || Math.max(from, to) > 255)
            throw new IllegalArgumentException(text("Enter a tempo between 32 and 255 BPM.", "템포는 32~255 BPM 범위에서 입력하세요.", "テンポは32～255 BPMで入力してください。"));
        this.start = start; this.end = end; this.from = from; this.to = to;
        int cursor = start;
        int beat = new Measure(score, start).getBeatTick();
        if (grid.beatRelative()) {
            for (TimeSignature meter : score.getTimeSignatureList()) {
                int boundary = meter.getTickOffset();
                if (boundary <= start) continue;
                if (boundary >= end) break;
                addSpan(cursor, boundary, grid.step(beat));
                cursor = boundary;
                beat = meter.getBaseTick();
            }
        }
        addSpan(cursor, end, grid.step(beat));
    }

    private void addSpan(int a, int b, int step) {
        spans.add(new Span(a, step, gridRows));
        gridRows += (b - a + step - 1) / step;
    }

    int size() { return gridRows + 1; }

    int tick(int row) {
        if (row == gridRows) return end;
        int lo = 0, hi = spans.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (spans.get(mid).firstRow() <= row) lo = mid;
            else hi = mid - 1;
        }
        var span = spans.get(lo);
        return span.start() + (row - span.firstRow()) * span.step();
    }

    int bpm(int tick) {
        long length = end - start;
        return (int)((from * length + (long)(to - from) * (tick - start) + length / 2) / length);
    }

    List<MMLTempoEvent> merged(List<MMLTempoEvent> existing) {
        var result = new ArrayList<MMLTempoEvent>();
        for (var event : existing) if (event.getTickOffset() < start) result.add(event);
        for (int i = 0; i < size(); i++) {
            int tick = tick(i);
            result.add(new MMLTempoEvent(bpm(tick), tick));
        }
        for (var event : existing) if (event.getTickOffset() > end) result.add(event);
        return result;
    }
}
