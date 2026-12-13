package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.List;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** A monophonic bass part. Rhythm supplies the attacks, style assigns their pitches. */
final class BassLine {
    private BassLine() {}

    enum Style {
        ROOT(text("Root or slash bass", "근음 반복 · 슬래시 베이스", "ルート・分数コードのベース")),
        FIFTH(text("Root and fifth", "근음과 5도 교대", "ルートと5度の交互")),
        OCTAVE(text("Octave alternation", "옥타브 교대", "オクターブ交互")),
        ROOT_FIFTH_OCTAVE(text("Root, fifth, octave, fifth", "근음 · 5도 · 옥타브 · 5도", "ルート・5度・オクターブ・5度")),
        CHORD_TONES(text("Broken chord", "코드톤 분산", "コードトーン分散")),
        WALKING(text("Walking bass", "워킹 베이스", "ウォーキングベース")),
        APPROACH(text("Chromatic approach", "다음 코드 반음 접근", "次のコードに半音で接近")),
        BOOGIE(text("Boogie-woogie", "부기우기", "ブギウギ"));

        private final String label;
        Style(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    enum Pulse {
        HOLD(text("Whole bar", "한 마디 지속", "小節いっぱい"), 0, "X"),
        HALF_NOTES(text("Half notes", "2분음표", "2分音符"), 2, "Xx"),
        QUARTERS(text("Quarter notes", "4분음표", "4分音符"), 4, "Xxxx"),
        EIGHTHS(text("Eighth notes", "8분음표", "8分音符"), 8, "Xoxoxoxo"),
        SIXTEENTHS(text("Sixteenth notes", "16분음표", "16分音符"), 16, "Xoxo"),
        OFFBEAT(text("Offbeat eighths", "엇박 8분음표", "8分裏拍"), 8, ".X.x"),
        DOTTED(text("Dotted eighth + sixteenth", "점8분음표 + 16분음표", "付点8分＋16分"), 16, "X--o"),
        SYNCOPATION(text("Syncopation · 3+3+2", "당김음 · 3+3+2", "シンコペーション・3+3+2"), 8, "X--x--x-"),
        SHUFFLE(text("Shuffle · 2:1", "셔플 · 2:1", "シャッフル・2:1"), 12, "X-o"),
        TRIPLETS(text("Eighth triplets", "8분 셋잇단음표", "8分3連符"), 12, "Xox"),
        ROCK(text("Rock · driving eighths", "록 · 8비트", "ロック・8ビート"), 8, "X-xoXxX-"),
        FUNK(text("Funk · sixteenths", "펑크 · 16비트", "ファンク・16ビート"), 16, "X-.o..x.X-.x..ox"),
        DISCO(text("Disco · short and long", "디스코 · 짧게 길게", "ディスコ・短長"), 16, "X.x-"),
        REGGAE(text("Reggae · offbeat", "레게 · 엇박", "レゲエ・裏拍"), 16, "..X-..x."),
        BALLAD_68(text("Ballad · 6/8", "발라드 · 6/8", "バラード・6/8"), 8, "X--x-o");

        private final String label;
        private final int division;
        // X strong, x medium, o light, - sustain, . rest
        private final String pattern;
        Pulse(String label, int division, String pattern) {
            this.label = label;
            this.division = division;
            this.pattern = pattern;
        }
        @Override public String toString() { return label; }

        private List<Hit> attacks(int ticks, int level) {
            var result = new ArrayList<Hit>();
            int step = division == 0 ? ticks : MMLTickTable.TPQN * 4 / division;
            for (int t = 0, slot = 0; t < ticks; t += step, slot++) {
                int left = ticks - t;
                // End a partial triplet beat on exact, playable subdivisions.
                if (division == 12 && slot % 3 == 0 && left < MMLTickTable.TPQN && left % 24 != 0) {
                    int group = 3 * CustomRhythm.MIN;
                    step = CustomRhythm.MIN * ((left + group - 1) / group);
                }
                int index = slot % pattern.length();
                char c = pattern.charAt(index);
                if (c == '.' || c == '-') continue;
                int length = step;
                while (++index < pattern.length() && pattern.charAt(index) == '-') length += step;
                int accent = c == 'X' ? 0 : c == 'x' ? 1 : 3;
                // Hit stores audible velocities only. Apply a requested V0 when emitting MML.
                result.add(new Hit(t, Math.min(length, left), Math.max(1, level - accent)));
            }
            return result;
        }
    }

    private static int fold(int pitch) {
        if (pitch < 12) return 12 + Math.floorMod(pitch, 12);
        if (pitch > 47) return 36 + Math.floorMod(pitch, 12);
        return pitch;
    }

    // Respect diminished and augmented fifths and use an actual chord tone for inversions.
    private static int closestDegree(int[] chord, int target) {
        int best = Math.floorMod(chord[1] - chord[0], 12);
        for (int i = 2; i < chord.length; i++) {
            int degree = Math.floorMod(chord[i] - chord[0], 12);
            if (Math.abs(degree - target) < Math.abs(best - target)) best = degree;
        }
        return best;
    }

    private static int leadIn(int previous, int next) {
        if (next == 12) return 13;
        if (next == 47) return 46;
        int approach = previous < next ? next - 1 : next + 1;
        return previous == approach ? 2 * next - approach : approach;
    }

    static void write(List<MMLNoteEvent> voice, int start, int ticks, int[] chord, int[] nextChord,
                      Style style, Pulse pulse, List<Hit> custom, int level) {
        if (ticks < CustomRhythm.MIN || ticks > CustomRhythm.MAX_TICKS || start < 0 ||
                (long)start + ticks >= MMLEvent.MAX_TICK || level < 0 || level > 15 ||
                chord.length < 2 || nextChord.length == 0 || style == null || (pulse == null) == (custom == null)) {
            throw new IllegalArgumentException(text("Check the bass settings.", "베이스 설정을 확인하세요.", "ベースの設定を確認してください。"));
        }
        var hits = pulse == null ? custom : pulse.attacks(ticks, level);
        int last = voice.isEmpty() ? start : voice.get(voice.size() - 1).getEndTick();
        for (var hit : hits) {
            int gap = start + hit.start() - last;
            if (hit.end() > ticks || gap < 0 || (gap > 0 && gap < CustomRhythm.MIN)) {
                throw new IllegalArgumentException(text("Check the bass note spacing and bar length.",
                        "베이스 음 사이의 간격과 마디 길이를 확인하세요.", "ベースの音符の間隔と小節の長さを確認してください。"));
            }
            last = start + hit.end();
        }

        int bass = fold(chord[0]);
        int fifth = fold(bass + closestDegree(chord, 7));
        int octave = bass < 36 ? bass + 12 : bass - 12;
        int third = closestDegree(chord, 4);
        int next = fold(nextChord[0]);
        int previous = bass;
        for (int i = 0; i < hits.size(); i++) {
            var hit = hits.get(i);
            boolean pickup = i > 0 && i == hits.size() - 1;
            int pitch = switch (style) {
                case ROOT -> bass;
                case FIFTH -> i % 2 == 0 ? bass : fifth;
                case OCTAVE -> i % 2 == 0 ? bass : octave;
                case ROOT_FIFTH_OCTAVE -> i % 2 != 0 ? fifth : i % 4 == 0 ? bass : octave;
                case CHORD_TONES -> bass + chord[i % chord.length] - chord[0];
                case WALKING -> pickup ? leadIn(previous, next) : switch (i % 4) {
                    case 0 -> bass;
                    case 1 -> bass + (next < bass ? -2 : 2);
                    case 2 -> next < bass ? bass + closestDegree(chord, 7) - 12 : bass + third;
                    default -> fifth;
                };
                case APPROACH -> pickup ? leadIn(previous, next) : bass;
                case BOOGIE -> switch (i % 8) {
                    case 0 -> bass;
                    case 1, 7 -> bass + third;
                    case 2, 6 -> fifth;
                    case 3, 5 -> bass + 9;
                    default -> bass + 10;
                };
            };
            previous = fold(pitch);
            int volume = pulse != null && level == 0 ? 0 : hit.volume();
            voice.add(new MMLNoteEvent(previous, hit.length(), start + hit.start(), volume));
        }
    }
}
