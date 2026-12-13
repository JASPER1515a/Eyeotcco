package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.List;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;

/** Immutable timing only. Pitches are supplied by each destination chord. */
record CustomRhythm(String name, List<Bar> bars) {
    static final int MAX_BARS = 8;
    static final int MIN = MMLTicks.minimumTick();
    static final int MAX_TICKS = MMLTickTable.TPQN * 4 * 64;
    static final int ALL = 7;

    record Hit(int start, int length, int volume) {
        Hit {
            if (start < 0 || length < MIN || (long)start + length > MAX_TICKS || volume < 1 || volume > 15)
                throw invalidTiming();
        }
        int end() { return start + length; }
    }

    record Bar(int ticks, List<List<Hit>> parts) {
        Bar {
            if (ticks < MIN || ticks > MAX_TICKS || parts.size() != 3) throw invalidTiming();
            parts = parts.stream().map(List::copyOf).toList();
            for (var hits : parts) {
                int last = 0;
                for (var hit : hits) {
                    if (hit.start() < last || hit.end() > ticks) throw invalidTiming();
                    last = hit.end();
                }
            }
        }
        static Bar empty(int ticks) {
            return new Bar(ticks, List.of(List.of(), List.of(), List.of()));
        }
        int mask() {
            int mask = 0;
            for (int p = 0; p < 3; p++) if (!parts.get(p).isEmpty()) mask |= 1 << p;
            return mask;
        }
        Bar selected(int mask) {
            var selected = new ArrayList<List<Hit>>();
            for (int p = 0; p < 3; p++) selected.add((mask & 1 << p) == 0 ? List.of() : parts.get(p));
            return new Bar(ticks, selected);
        }
    }

    CustomRhythm {
        name = name.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 40 ||
                name.codePoints().anyMatch(n -> Character.isISOControl(n) || n == 0x2028 || n == 0x2029 ||
                        Character.getType(n) == Character.SURROGATE)) {
            throw new IllegalArgumentException(text("Enter a name with 1 to 40 characters.",
                    "리듬 이름을 1~40자로 입력하세요.", "リズム名は1～40文字で入力してください。"));
        }
        bars = List.copyOf(bars);
        if (bars.isEmpty() || bars.size() > MAX_BARS) throw invalidTiming();
        if (mask(bars) == 0) throw emptyParts();
    }

    static int mask(List<Bar> bars) {
        int mask = 0;
        for (var bar : bars) mask |= bar.mask();
        return mask;
    }
    int mask() { return mask(bars); }

    CustomRhythm selected(int parts) {
        if ((parts & mask()) == mask()) return this;
        return new CustomRhythm(name, bars.stream().map(b -> b.selected(parts)).toList());
    }

    static IllegalArgumentException emptyParts() {
        return new IllegalArgumentException(text("Choose at least one part with notes.",
                "노트가 있는 파트를 하나 이상 선택하세요.", "音符のあるパートを1つ以上選択してください。"));
    }

    private static IllegalArgumentException invalidTiming() {
        return new IllegalArgumentException(text("Check note lengths, overlaps and bar boundaries.",
                "노트 길이와 겹침, 마디 경계를 확인하세요.", "音符の長さ、重なり、小節の境界を確認してください。"));
    }

    /** Keep leading rests and split held notes at chord changes. Never retain a live note reference. */
    static Bar readBar(MMLScore score, MMLTrack track, int number, MMLEditor.TickRange clip) {
        int head = TempoRamp.position(score, number, 1);
        int ticks = new Measure(score, head).getMeasureTick();
        int left = clip == null ? head : Math.max(head, clip.start());
        int right = clip == null ? head + ticks : Math.min(head + ticks, clip.end());
        var lanes = new ArrayList<List<Hit>>();
        for (int p = 0; p < 3; p++) {
            var notes = track.getMMLEventAtIndex(p).getMMLNoteEventList();
            var hits = new ArrayList<Hit>();
            for (var n : notes) {
                if (n.getTickOffset() >= right) break;
                if (n.getEndTick() <= left || n.getVelocity() == 0 || n.isMute()) continue;
                int start = Math.max(n.getTickOffset(), left);
                int end = Math.min(n.getEndTick(), right);
                if (end <= start) continue;
                if (end - start < MIN) throw new IllegalArgumentException(text(
                        "A cut note in bar %d is shorter than 6 ticks. Adjust the selection.",
                        "%d마디에 잘린 음이 6틱보다 짧습니다. 선택 구간을 조정하세요.",
                        "%d小節目で音符が6ティック未満になります。選択範囲を調整してください。").formatted(number));
                hits.add(new Hit(start - head, end - start, n.getVelocity()));
            }
            lanes.add(hits);
        }
        return new Bar(ticks, lanes);
    }

    /** Assign parts over the whole loop. A silent bar must never change the voice count or mapping. */
    int voiceCount() { return Integer.bitCount(mask()) == 2 ? 2 : 3; }

    private static int project(int edge, int source, int target) {
        return (int)(((long)edge * target + source / 2) / source);
    }

    /** Project absolute boundaries to avoid cumulative drift across changes in meter. */
    List<Hit> projected(int index, int ticks, int source) {
        var bar = bars.get(index % bars.size());
        var hits = new ArrayList<Hit>();
        int last = 0;
        for (var hit : bar.parts().get(source)) {
            int on = project(hit.start(), bar.ticks(), ticks);
            int off = project(hit.end(), bar.ticks(), ticks);
            int gap = on - last;
            if (off - on < MIN || gap < 0 || (gap > 0 && gap < MIN)) throw new IllegalArgumentException(text(
                    "A note or rest in rhythm bar %d would be too short. Check its timing and the destination meter.",
                    "리듬 %d마디의 음표나 쉼표가 너무 짧아집니다. 리듬과 입력할 마디의 박자를 확인하세요.",
                    "リズムの%d小節目の音符か休符が短すぎます。入力先の拍子を確認してください。")
                    .formatted(index % bars.size() + 1));
            hits.add(new Hit(on, off - on, hit.volume()));
            last = off;
        }
        return hits;
    }

    void write(List<List<MMLNoteEvent>> voices, int index, int start, int ticks, int[] tones, int pairMask) {
        int mask = mask();
        int count = Integer.bitCount(mask);
        int keys = count == 2 ? pairMask : ALL;
        if (count == 2 && (Integer.bitCount(keys) != 2 || (keys & ~ALL) != 0)) throw emptyParts();
        int inputs = mask;
        for (int v = 0; v < voiceCount(); v++) {
            int source = Integer.numberOfTrailingZeros(inputs);
            if (count != 1) inputs &= inputs - 1;
            int key = Integer.numberOfTrailingZeros(keys);
            keys &= keys - 1;
            // For a power chord, complete the third voice with the octave.
            int pitch = key < tones.length ? tones[key] : tones[0] + 12;
            if (pitch > 107) throw new IllegalArgumentException(text("Lower the root octave.",
                    "근음 옥타브를 낮춰 주세요.", "ルートのオクターブを下げてください。"));
            var target = voices.get(v);
            for (var hit : projected(index, ticks, source)) {
                target.add(new MMLNoteEvent(pitch, hit.length(), start + hit.start(), hit.volume()));
            }
        }
    }

    @Override public String toString() { return name; }
}
