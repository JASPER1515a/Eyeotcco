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

/** A ready-to-insert pattern in absolute score ticks. Build and validate before touching a part. */
final class ChordPattern {
    enum Rhythm {
        HOLD(text("Hold for one bar", "한 마디 지속", "小節いっぱい")),
        QUARTERS(text("Quarter notes", "4분음표 반복", "4分音符")),
        EIGHTHS(text("Eighth notes", "8분음표 반복", "8分音符")),
        SIXTEENTHS(text("Sixteenth notes", "16분음표 반복", "16分音符")),
        OFFBEAT(text("Offbeat eighths", "엇박 8분음표", "8分裏拍")),
        BASS_CHORD(text("Bass and chord", "베이스와 코드 교대", "ベースと和音")),
        UP(text("Arpeggio · up", "아르페지오 · 상행", "アルペジオ・上行")),
        DOWN(text("Arpeggio · down", "아르페지오 · 하행", "アルペジオ・下行")),
        BROKEN(text("Arpeggio · up and down", "아르페지오 · 왕복", "アルペジオ・往復")),
        POP(text("Guitar · pop strum", "기타 · 팝 스트로크", "ギター・ポップストローク"), 2, "D-DU-UDU"),
        FOLK(text("Guitar · folk", "기타 · 포크", "ギター・フォーク"), 2, "B-DUF-DU"),
        GUITAR_16(text("Guitar · 16-beat", "기타 · 16비트", "ギター・16ビート"), 4, "D..U.UD.D..U.UDU"),
        BALLAD(text("Guitar · ballad arpeggio", "기타 · 발라드 아르페지오", "ギター・バラードアルペジオ"), 2, "01232121"),
        ROCK(text("Guitar · 8-beat rock", "기타 · 록 8비트", "ギター・8ビートロック"), 2, "D-D-DUDU"),
        COUNTRY(text("Guitar · country", "기타 · 컨트리", "ギター・カントリー"), 2, "B.DUFDUD"),
        REGGAE(text("Guitar · reggae", "기타 · 레게", "ギター・レゲエ"), 4, "..U."),
        FUNK(text("Guitar · funk", "기타 · 펑크 (Funk)", "ギター・ファンク"), 4, "D..U..D..U.U.D.U"),
        RUMBA(text("Guitar · rumba", "기타 · 룸바", "ギター・ルンバ"), 2, "D--U--D-"),
        ACOUSTIC_68(text("Guitar · acoustic 6/8", "기타 · 어쿠스틱 6/8", "ギター・アコースティック 6/8"), 2, "B-DUDU"),
        WALTZ(text("Piano · waltz", "피아노 · 왈츠", "ピアノ・ワルツ"), 1, "BHH"),
        SYNCOPATED(text("Piano · pop syncopation", "피아노 · 팝 당김음", "ピアノ・ポップシンコペーション"), 2, "A--H-HH-"),
        PIANO_BALLAD(text("Piano · ballad", "피아노 · 발라드", "ピアノ・バラード"), 2, "B-H---H-"),
        DISCO(text("Piano · disco", "피아노 · 디스코", "ピアノ・ディスコ"), 2, "BHFH"),
        ALBERTI(text("Arpeggio · Alberti bass", "아르페지오 · 알베르티 베이스", "アルペジオ・アルベルティバス"), 4, "0212"),
        TRIPLET(text("Arpeggio · triplets", "아르페지오 · 셋잇단", "アルペジオ・3連符"), 3, "012321"),
        CASCADE(text("Arpeggio · cascading 16ths", "아르페지오 · 16분 캐스케이드", "アルペジオ・16分カスケード"), 4, "0321"),
        SWING(text("Swing · chords", "스윙 · 코드", "スウィング・コード"), 3, "A-A"),
        SHUFFLE(text("Shuffle · bass", "셔플 · 베이스", "シャッフル・ベース"), 3, "B-HF-H");

        private final String label;
        private final int divisions;
        // D/U strum, B/F bass, A/H full/upper chord, - sustain, . rest.
        // Digits pick chord tones in a single part, starting at zero.
        private final String pattern;
        Rhythm(String label) { this(label, 2, null); }
        Rhythm(String label, int divisions, String pattern) {
            this.label = label;
            this.divisions = divisions;
            this.pattern = pattern;
        }
        @Override public String toString() { return label; }
        boolean arpeggio() {
            return this == UP || this == DOWN || this == BROKEN
                    || (pattern != null && Character.isDigit(pattern.charAt(0)));
        }
    }

    static final int MAX_CHORDS = 8;

    // A short chord progression cycles to cover at least one complete saved rhythm.
    // Keep longer requested runs intact, even when the lengths are not multiples.
    static long barCount(int chords, int repeats, CustomRhythm saved, boolean clip) {
        long requested = (long)chords * repeats;
        return saved == null || clip ? requested : Math.max(requested, saved.bars().size());
    }

    private static final int QUARTER = MMLTickTable.TPQN;
    private final List<List<MMLNoteEvent>> voices = new ArrayList<>();
    final int start, end;

    static int[] pitches(String chord, int octave) {
        return ChordSymbol.pitches(chord, octave);
    }

    ChordPattern(MMLScore score, String symbol, int octave, int volume, int startBar, int bars, Rhythm rhythm) {
        this(score, List.of(symbol), octave, volume, startBar, bars, rhythm);
    }

    ChordPattern(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats, Rhythm rhythm) {
        this(score, symbols, octave, volume, startBar, repeats, rhythm, false);
    }

    ChordPattern(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                 Rhythm rhythm, boolean uniform) {
        this(score, symbols, octave, volume, startBar, repeats, rhythm, null, 0, uniform, null, null, false);
    }

    ChordPattern(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                 CustomRhythm saved, int pairMask, boolean uniform) {
        this(score, symbols, octave, volume, startBar, repeats, saved, pairMask, uniform, false);
    }

    ChordPattern(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                 CustomRhythm saved, int pairMask, boolean uniform, boolean clip) {
        this(score, symbols, octave, volume, startBar, repeats, null, saved, pairMask, uniform, null, null, clip);
    }

    static ChordPattern bass(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                             BassLine.Style style, BassLine.Pulse pulse, CustomRhythm saved, boolean uniform) {
        return bass(score, symbols, octave, volume, startBar, repeats, style, pulse, saved, uniform, false);
    }

    static ChordPattern bass(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                             BassLine.Style style, BassLine.Pulse pulse, CustomRhythm saved, boolean uniform, boolean clip) {
        if (style == null || (pulse == null) == (saved == null) || octave < 1 || octave > 3
                || (saved != null && Integer.bitCount(saved.mask()) != 1)) {
            throw new IllegalArgumentException(text("Choose one bass pattern in o1–o3.",
                    "o1~o3에서 베이스 리듬을 한 파트만 고르세요.", "o1～o3でベースのリズムを1パート選んでください。"));
        }
        return new ChordPattern(score, symbols, octave, volume, startBar, repeats, null, saved, 0, uniform, style, pulse, clip);
    }

    private ChordPattern(MMLScore score, List<String> symbols, int octave, int volume, int startBar, int repeats,
                         Rhythm rhythm, CustomRhythm saved, int pairMask, boolean uniform,
                         BassLine.Style bass, BassLine.Pulse pulse, boolean clip) {
        long nextBar = startBar + barCount(symbols.size(), repeats, saved, clip);
        if (symbols.isEmpty() || symbols.size() > MAX_CHORDS || repeats < 1 || nextBar > Integer.MAX_VALUE
                || octave < 0 || octave > 8 || volume < 0 || volume > 15) {
            throw new IllegalArgumentException(text("Check the progression, repeats, octave and volume.",
                    "코드 진행, 반복 횟수, 옥타브와 볼륨을 확인하세요.", "コード進行、繰り返し回数、オクターブと音量を確認してください。"));
        }
        start = TempoRamp.position(score, startBar, 1);
        end = TempoRamp.position(score, (int) nextBar, 1);
        var progression = new ArrayList<int[]>();
        for (String symbol : symbols) {
            int[] tones;
            try {
                tones = pitches(symbol, octave);
                if (bass == null && (tones[0] < 0 || tones[tones.length - 1] > 107))
                    throw new IllegalArgumentException(text("Check the octave.", "옥타브를 확인하세요.", "オクターブを確認してください。"));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(text("Bar %d · ", "%d마디 · ", "%d小節目・")
                        .formatted(startBar + progression.size()) + ex.getMessage(), ex);
            }
            progression.add(tones);
            int count = bass != null ? 1 : saved != null ? saved.voiceCount() : rhythm.arpeggio() ? 1 : Math.min(3, tones.length);
            while (voices.size() < count) voices.add(new ArrayList<>());
        }
        int bar = 0;
        for (int tick = start; tick < end; bar++) {
            var meter = new Measure(score, tick);
            int[] tones = progression.get(bar % progression.size());
            if (bass != null) {
                var next = progression.get((bar + 1) % progression.size());
                var pattern = saved == null ? null : saved.projected(bar, meter.getMeasureTick(),
                        Integer.numberOfTrailingZeros(saved.mask()));
                BassLine.write(voices.get(0), tick, meter.getMeasureTick(), tones, next, bass, pulse, pattern, volume);
            } else if (saved == null) {
                writeBar(tick, meter, tones, volume, rhythm);
            } else {
                saved.write(voices, bar, tick, meter.getMeasureTick(), chordVoicing(tones), pairMask);
            }
            tick += meter.getMeasureTick();
        }
        voices.removeIf(List::isEmpty);
        // Remove dynamic accents without changing the performance timing or earlier notes.
        if (uniform) voices.forEach(part -> part.forEach(note -> note.setVelocity(volume)));
        if (voices.isEmpty()) throw new IllegalArgumentException(text("Choose a longer bar or a different rhythm.",
                "이 박자표에 맞는 다른 리듬을 선택하세요.", "この拍子に合うリズムを選択してください。"));
    }

    /** Preserve the bass, a defining inner tone and the highest extension.
     *  The arpeggio and bass generators still receive the complete chord. */
    static int[] chordVoicing(int[] chord) {
        if (chord.length <= 3) return chord;
        int low = chord[0], high = chord[chord.length - 1];
        // add2 and add4 are written below the fifth. Drop the unaltered fifth first.
        if (chord.length == 4 && high - low == 7) return new int[]{low, chord[1], chord[2]};
        int middle = chord[1];
        // If the fifth is altered, keep it instead of losing that alteration.
        // For a major extension the major seventh distinguishes it from a dominant.
        for (int i = 1; i < chord.length - 1; i++) {
            int degree = chord[i] - low;
            if (degree == 6 || degree == 8 || degree == 11) {
                middle = chord[i];
                break;
            }
            if (degree == 3 || degree == 4 || (degree == 5 && middle - low == 2)) middle = chord[i];
        }
        return new int[]{low, middle, high};
    }

    private void writeBar(int bar, Measure meter, int[] chord, int volume, Rhythm rhythm) {
        int stop = bar + meter.getMeasureTick();
        int[] tones = rhythm.arpeggio() ? chord : chordVoicing(chord);
        int step = switch (rhythm) {
            case HOLD -> meter.getMeasureTick();
            case QUARTERS -> QUARTER;
            case SIXTEENTHS -> QUARTER / 4;
            case BASS_CHORD -> meter.getBeatTick();
            default -> QUARTER / rhythm.divisions;
        };
        for (int j = 0, tick = bar; tick < stop; j++, tick += step) {
            int left = stop - tick;
            if (rhythm.divisions == 3 && j % 3 == 0 && left < QUARTER && left % (QUARTER / 4) != 0) {
                // A partial beat in an odd 32nd/64th meter could leave 2 or 4 ticks.
                // Fit at most three slots in that tail on the 64th-note grid.
                int quantum = MMLTicks.minimumTick();
                step = quantum * ((left + 3 * quantum - 1) / (3 * quantum));
            }
            int duration = Math.min(step, left);
            if (rhythm.arpeggio()) {
                int cycle = (tones.length - 1) * 2;
                int key = switch (rhythm) {
                    case DOWN -> tones[tones.length - 1 - j % tones.length];
                    case BROKEN -> tones[Math.min(j % cycle, cycle - j % cycle)];
                    case UP -> tones[j % tones.length];
                    default -> pickedTone(tones, rhythm.pattern.charAt(j % rhythm.pattern.length()) - '0');
                };
                int level = switch (rhythm) {
                    case BALLAD -> soften(volume, BALLAD_ACCENTS[j % 8]);
                    case ALBERTI, TRIPLET, CASCADE -> soften(volume, j % rhythm.divisions == 0 ? 0 : 2);
                    default -> volume;
                };
                voices.get(0).add(new MMLNoteEvent(key, duration, tick, level));
            } else if (rhythm.pattern != null) {
                playSlot(rhythm.pattern, j, tick, step, stop, chord, tones, volume);
            } else if (rhythm != Rhythm.OFFBEAT || j % 2 == 1) {
                for (int part = 0; part < tones.length; part++) {
                    if (rhythm == Rhythm.BASS_CHORD && (part == 0) != (j % 2 == 0)) continue;
                    voices.get(part).add(new MMLNoteEvent(tones[part], duration, tick, volume));
                }
            }
        }
    }

    private static final int[] BALLAD_ACCENTS = {0, 3, 2, 1, 1, 3, 2, 3};

    private static int pickedTone(int[] tones, int index) {
        if (index < tones.length) return tones[index];
        if (index == tones.length && tones[0] + 12 <= 107) return tones[0] + 12;
        return tones[1];
    }

    private static int soften(int volume, int amount) {
        return volume == 0 ? 0 : Math.max(1, volume - amount);
    }

    private void playSlot(String pattern, int index, int tick, int step, int stop, int[] chord, int[] tones, int volume) {
        int slot = index % pattern.length();
        char stroke = pattern.charAt(slot);
        if (stroke == '.' || stroke == '-') return;
        int length = step;
        for (int next = slot + 1; next < pattern.length() && pattern.charAt(next) == '-'; next++) length += step;
        length = Math.min(stop - tick, length);
        if (stroke == 'B' || stroke == 'F') {
            int bass = chord[0];
            if (stroke == 'F') {
                bass = chord[Math.min(2, chord.length - 1)];
                if (bass >= 12) bass -= 12;
            }
            voices.get(0).add(new MMLNoteEvent(bass, length, tick, volume));
            return;
        }
        if (stroke == 'A' || stroke == 'H') {
            int level = soften(volume, stroke == 'H' ? 2 : slot == 0 ? 0 : 1);
            for (int part = stroke == 'H' ? 1 : 0; part < tones.length; part++)
                voices.get(part).add(new MMLNoteEvent(tones[part], length, tick, level));
            return;
        }
        // A 64th-note spread reverses for upstrokes. Release together at the next grid boundary.
        int spread = length >= tones.length * MMLTicks.minimumTick() ? MMLTicks.minimumTick() : 0;
        int accent = stroke == 'U' ? 3 : (slot * step % (QUARTER * 2) == 0 ? 0 : 1);
        for (int part = 0; part < tones.length; part++) {
            int order = stroke == 'U' ? tones.length - 1 - part : part;
            int delay = order * spread;
            voices.get(part).add(new MMLNoteEvent(tones[part], length - delay, tick + delay,
                    soften(volume, accent + (order == 0 ? 0 : 1))));
        }
    }

    boolean insert(MMLTrack target, boolean[] enabled) {
        List<Integer> free = new ArrayList<>();
        for (int part = 0; part < 3; part++) {
            if (part >= enabled.length || !enabled[part] || start < target.getStartOffset(part)) continue;
            var notes = target.getMMLEventAtIndex(part).getMMLNoteEventList();
            if (notes.stream().noneMatch(n -> n.getTickOffset() < end && n.getEndTick() > start)) free.add(part);
        }
        if (free.size() < voices.size()) return false;
        for (int voice = 0; voice < voices.size(); voice++) {
            var list = target.getMMLEventAtIndex(free.get(voice)).getMMLNoteEventList();
            int at = 0;
            while (at < list.size() && list.get(at).getTickOffset() < start) at++;
            list.addAll(at, voices.get(voice));
        }
        return true;
    }
}
