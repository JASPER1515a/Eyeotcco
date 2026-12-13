package jp.fourthline.mabiicco.ui.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.ui.editor.BassLine.Pulse;
import jp.fourthline.mabiicco.ui.editor.BassLine.Style;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.TimeSignature;

public final class BassLineRegression {
    private static final int[] C = ChordPattern.pitches("C", 2);
    private static final int[] G = ChordPattern.pitches("G", 2);

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void notes(int[] chord, int[] next, Style style, Pulse pulse, int... expected) {
        var events = new ArrayList<MMLNoteEvent>();
        BassLine.write(events, 0, 384, chord, next, style, pulse, null, 8);
        var actual = events.stream().mapToInt(MMLNoteEvent::getNote).toArray();
        check(Arrays.equals(actual, expected), style + " " + Arrays.toString(actual));
    }

    private static void pitch() {
        notes(C, G, Style.ROOT, Pulse.QUARTERS, 24, 24, 24, 24);
        notes(ChordPattern.pitches("C/E", 2), G, Style.ROOT, Pulse.QUARTERS, 16, 16, 16, 16);
        notes(C, G, Style.FIFTH, Pulse.QUARTERS, 24, 31, 24, 31);
        notes(ChordPattern.pitches("Bdim", 1), G, Style.FIFTH, Pulse.HALF_NOTES, 23, 29);
        notes(ChordPattern.pitches("Caug", 2), G, Style.FIFTH, Pulse.HALF_NOTES, 24, 32);
        notes(C, G, Style.OCTAVE, Pulse.QUARTERS, 24, 36, 24, 36);
        notes(ChordPattern.pitches("B", 3), G, Style.OCTAVE, Pulse.QUARTERS, 47, 35, 47, 35);
        notes(C, G, Style.ROOT_FIFTH_OCTAVE, Pulse.QUARTERS, 24, 31, 36, 31);
        notes(ChordPattern.pitches("Cm7", 2), G, Style.CHORD_TONES, Pulse.QUARTERS, 24, 27, 31, 34);
        notes(C, G, Style.WALKING, Pulse.QUARTERS, 24, 26, 28, 30);
        notes(G, C, Style.APPROACH, Pulse.QUARTERS, 31, 31, 31, 25);
        notes(C, G, Style.APPROACH, Pulse.HOLD, 24);
        notes(C, G, Style.BOOGIE, Pulse.SHUFFLE, 24, 28, 31, 33, 34, 33, 31, 28);
        notes(ChordPattern.pitches("F#m7/C#", 0), G, Style.ROOT, Pulse.HOLD, 13);
        notes(ChordPattern.pitches("Bmaj7", 8), G, Style.ROOT, Pulse.HOLD, 47);
    }

    private static void custom() {
        var hits = List.of(new Hit(12, 36, 7), new Hit(48, 48, 15), new Hit(192, 64, 12), new Hit(256, 32, 1));
        for (var style : Style.values()) {
            var voice = new ArrayList<MMLNoteEvent>();
            BassLine.write(voice, 0, 384, C, G, style, null, List.of(), 8);
            check(voice.isEmpty(), "inserted during silent bar");
            BassLine.write(voice, 384, 288, G, C, style, null, hits, 0);
            for (int i = 0; i < hits.size(); i++) {
                var note = voice.get(i);
                var hit = hits.get(i);
                check(note.getTickOffset() == 384 + hit.start() && note.getTick() == hit.length() &&
                        note.getVelocity() == hit.volume(), "changed custom timing or velocity");
            }
            check(voice.get(0).getNote() == 31, "lost initial bass");
            try {
                BassLine.write(voice, 672, 288, C, G, style, null,
                        List.of(new Hit(0, 48, 7), new Hit(47, 12, 8)), 8);
                throw new AssertionError("overlap was accepted");
            } catch (IllegalArgumentException expected) {}
            check(voice.size() == hits.size(), "partial write");
        }
    }

    private static void patterns() {
        var shapes = new HashSet<String>();
        for (var pulse : Pulse.values()) {
            var voice = new ArrayList<MMLNoteEvent>();
            BassLine.write(voice, 0, 384, C, G, Style.ROOT, pulse, null, 0);
            var shape = new StringBuilder();
            for (var note : voice) {
                check(note.getVelocity() == 0, "lost V0");
                shape.append(note.getTickOffset()).append('/').append(note.getTick()).append(',');
            }
            check(!voice.isEmpty() && shapes.add(shape.toString()), "empty or duplicate rhythm " + pulse);
            if (pulse == Pulse.SHUFFLE) {
                check(voice.get(0).getTick() == 64 && voice.get(1).getTick() == 32, "shuffle pair");
            }
            if (pulse == Pulse.OFFBEAT) check(voice.get(0).getTickOffset() == 48, "offbeat");
            if (pulse == Pulse.BALLAD_68) check(voice.get(1).getTickOffset() == 144, "compound accent");
        }
        for (String symbol : List.of("C/G", "Cadd9", "F#m7/C#", "Bbmaj7", "Bdim7", "G5", "Aø7")) {
            for (int octave : new int[]{0, 1, 2, 3, 8}) {
                int[] chord = ChordPattern.pitches(symbol, octave);
                for (var style : Style.values()) {
                    var voice = new ArrayList<MMLNoteEvent>();
                    BassLine.write(voice, 96, 384, chord, G, style, Pulse.EIGHTHS, null, 1);
                    for (var n : voice) {
                        check(n.getNote() >= 12 && n.getNote() <= 47 && n.getVelocity() == 1, "range or velocity");
                    }
                    check(Math.floorMod(chord[0] - voice.get(0).getNote(), 12) == 0, "folded pitch class");
                }
            }
        }
    }

    private static void mobile() throws Exception {
        // Repeating C–G–Am–F with meter changes. Exercise every pulse and style in one score.
        for (var pulse : Pulse.values()) {
            var score = new MMLScore();
            score.addTimeSignature(new TimeSignature(score, 768, 3, 4));
            score.addTimeSignature(new TimeSignature(score, 1344, 6, 8));
            var chords = List.of(C, G, ChordPattern.pitches("Am7", 2), ChordPattern.pitches("F/A", 2));
            for (var style : Style.values()) {
                var track = new MMLTrack();
                score.addTrack(track);
                var voice = track.getMMLEventAtIndex(0).getMMLNoteEventList();
                for (int i = 0; i < 8; i++) {
                    int head = TimeSignature.measureToTick(score, i);
                    int end = TimeSignature.measureToTick(score, i + 1);
                    int first = voice.size();
                    BassLine.write(voice, head, end - head, chords.get(i % 4), chords.get((i + 1) % 4), style, pulse, null, 10);
                    check(first < voice.size() && voice.get(first).getTickOffset() >= head
                            && voice.get(voice.size() - 1).getEndTick() <= end, "bar overflow " + pulse);
                    if (style == Style.APPROACH && voice.size() - first > 1) {
                        int last = voice.get(voice.size() - 1).getNote();
                        check(Math.abs(last - chords.get((i + 1) % 4)[0]) == 1, "next bass mismatch");
                    }
                }
                check(track.getMMLEventAtIndex(1).isEmpty() && track.getMMLEventAtIndex(2).isEmpty(), "multiple parts");
            }
            var reopened = new MMLScore();
            reopened.putObjectState(score.generateAll().getObjectState());
            var checked = ScoreValidation.validate(reopened.generateAll());
            check(!checked.hasErrors(), pulse + " " + checked.issues());
        }
    }

    public static void main(String[] args) throws Exception {
        MabiDLS.getInstance().getAllInst().add(new InstClass("Test,N", 0, 0, null));
        pitch();
        custom();
        patterns();
        mobile();
        System.out.println("PASS bass styles, 15 rhythms, slash chords, pickups, custom timing, range, MMI and mobile export");
    }
}
