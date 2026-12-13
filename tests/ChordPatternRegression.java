package jp.fourthline.mabiicco.ui.editor;

import java.util.Arrays;
import java.util.List;
import jp.fourthline.mabiicco.ui.editor.ChordPattern.Rhythm;
import jp.fourthline.mmlTools.*;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;

public final class ChordPatternRegression {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static final boolean[] ENABLED = {true, true, true, false};

    private static void progression() throws Exception {
        var symbols = List.of("C", "G", "Am", "F", "Dm", "Em", "G7", "C");
        for (int length = 1; length <= 8; length++) {
            var score = new MMLScore();
            var track = new MMLTrack();
            score.addTrack(track);
            score.addTimeSignature(new TimeSignature(score, 768, 3, 4));
            var plan = new ChordPattern(score, symbols.subList(0, length), 4, 8, 2, 3, Rhythm.HOLD);
            check(plan.insert(track, ENABLED), "insert progression length " + length);
            var reopened = new MMLScore();
            reopened.putObjectState(score.generateAll().getObjectState());
            reopened.generateAll();
            var roots = reopened.getTrack(0).getMMLEventAtIndex(0).getMMLNoteEventList();
            check(roots.size() == length * 3, "wrong repeat count");
            for (int bar = 0; bar < roots.size(); bar++) {
                int start = TimeSignature.measureToTick(reopened, bar + 1);
                int end = TimeSignature.measureToTick(reopened, bar + 2);
                var note = roots.get(bar);
                check(note.getTickOffset() == start && note.getEndTick() == end, "bar lines");
                check(note.getNote() == new int[]{48, 55, 57, 53, 50, 52, 55, 48}[bar % length], "wrong chord");
            }
        }
        var score = new MMLScore();
        var track = new MMLTrack().setMML("MML@r1r1r1r1r1r1r1c4,,;");
        score.addTrack(track);
        var before = score.generateAll().getObjectState();
        var plan = new ChordPattern(score, symbols.subList(0, 4), 4, 8, 1, 2, Rhythm.POP);
        check(!plan.insert(track, ENABLED), "collision in last repeat");
        check(Arrays.equals(before, score.generateAll().getObjectState()), "partial progression");
        for (var invalid : List.of(List.of("C", "G", "H"), List.of("C", ""), java.util.Collections.nCopies(9, "C"))) {
            try {
                new ChordPattern(score, invalid, 4, 8, 1, 2, Rhythm.HOLD);
                throw new AssertionError("invalid progression accepted");
            } catch (IllegalArgumentException expected) {}
        }
        for (int bad : new int[]{0, -1, Integer.MAX_VALUE}) {
            try {
                new ChordPattern(score, symbols, 4, 8, 1, bad, Rhythm.HOLD);
                throw new AssertionError("repeat count accepted");
            } catch (IllegalArgumentException expected) {}
        }
    }

    private static void guitar() throws Exception {
        for (var rhythm : List.of(Rhythm.POP, Rhythm.FOLK, Rhythm.GUITAR_16, Rhythm.BALLAD)) {
            var score = new MMLScore();
            var track = new MMLTrack();
            score.addTrack(track);
            var symbols = List.of("C", "Am7", "G5", "C/E");
            var plan = new ChordPattern(score, symbols, 4, 10, 1, 2, rhythm);
            if (rhythm != Rhythm.BALLAD) {
                check(!plan.insert(track, new boolean[]{true, false, false}), "limited polyphony");
                check(track.getMaxTickLength() == 0, "failed insert wrote notes");
            }
            check(plan.insert(track, ENABLED), "guitar insert");
            score.generateAll();
            var bass = track.getMMLEventAtIndex(0).getMMLNoteEventList();
            var top = track.getMMLEventAtIndex(2).getMMLNoteEventList();
            check(bass.get(0).getVelocity() == 10 && bass.stream().anyMatch(n -> n.getVelocity() < 10), "accents");
            switch (rhythm) {
                case POP -> {
                    check(bass.get(0).getTick() == 96 && top.get(0).getTickOffset() == 12, "downstroke");
                    check(bass.get(2).getTickOffset() == 156 && top.get(2).getTickOffset() == 144, "upstroke");
                }
                case FOLK -> check(bass.get(3).getNote() == 43 && bass.get(3).getTickOffset() == 192,
                        "alternating folk bass");
                case GUITAR_16 -> check(top.get(1).getTickOffset() == 72, "sixteenth syncopation");
                case BALLAD -> {
                    check(top.isEmpty() && track.getMMLEventAtIndex(1).isEmpty(), "one part");
                    check(bass.get(3).getNote() == 60 && bass.get(11).getNote() == 67, "octave and seventh");
                }
                default -> throw new AssertionError();
            }
            var silent = new MMLTrack();
            check(new ChordPattern(score, symbols, 4, 0, 1, 1, rhythm).insert(silent, ENABLED), "v0 insert");
            silent.generate();
            for (var part : silent.getMMLEventList()) {
                check(part.getMMLNoteEventList().stream().allMatch(n -> n.getVelocity() == 0), "v0 changed");
            }
        }
    }
    private static MMLScore pattern(Rhythm rhythm, int volume, boolean uniform) throws Exception {
        var score = new MMLScore();
        var track = new MMLTrack();
        score.addTrack(track);
        score.addTimeSignature(new TimeSignature(score, 768, 6, 8));
        var plan = new ChordPattern(score, List.of("C", "Am7", "G5", "C/E"), 4, volume, 1, 1, rhythm, uniform);
        check(plan.insert(track, ENABLED), "cannot insert " + rhythm);
        return score.generateAll();
    }

    private static void uniformVolume() throws Exception {
        var shapes = new java.util.HashSet<String>();
        for (var rhythm : Rhythm.values()) {
            var natural = pattern(rhythm, 10, false);
            var fixed = pattern(rhythm, 10, true);
            var result = ScoreValidation.validate(fixed);
            check(!result.hasErrors(), "mobile uniform " + rhythm + " " + result.issues());
            result = ScoreValidation.validate(natural);
            check(!result.hasErrors(), "mobile natural " + rhythm + " " + result.issues());
            var reopened = new MMLScore();
            reopened.putObjectState(fixed.getObjectState());
            var shape = new StringBuilder();
            for (int part = 0; part < 3; part++) {
                var a = natural.getTrack(0).getMMLEventAtIndex(part).getMMLNoteEventList();
                var b = reopened.getTrack(0).getMMLEventAtIndex(part).getMMLNoteEventList();
                check(a.size() == b.size(), "changed attacks " + rhythm);
                for (int i = 0; i < a.size(); i++) {
                    var note = b.get(i);
                    check(note.getVelocity() == 10, "unexpected dynamic accent " + rhythm);
                    check(note.getTickOffset() == a.get(i).getTickOffset() && note.getTick() == a.get(i).getTick()
                            && note.getNote() == a.get(i).getNote(), "uniform changed timing or pitch " + rhythm);
                    if (note.getTickOffset() < 384) shape.append(part).append(':').append(note.getTickOffset())
                            .append('/').append(note.getNote()).append('/').append(note.getTick()).append(',');
                }
            }
            check(shapes.add(shape.toString()), "duplicate preset " + rhythm);
            for (int value : new int[]{0, 1, 15}) {
                var track = new MMLTrack();
                check(new ChordPattern(new MMLScore(), List.of("C"), 4, value, 1, 1, rhythm, true)
                        .insert(track, ENABLED), "volume bounds " + rhythm);
                for (var voice : track.getMMLEventList()) {
                    for (var n : voice.getMMLNoteEventList()) check(n.getVelocity() == value, "volume " + value);
                }
            }
        }
        var swing = pattern(Rhythm.SWING, 8, false).getTrack(0).getMMLEventAtIndex(0).getMMLNoteEventList();
        check(swing.get(0).getTick() == 64 && swing.get(1).getTick() == 32, "swing ratio");
        var reggae = pattern(Rhythm.REGGAE, 8, false).getTrack(0).getMMLEventAtIndex(2).getMMLNoteEventList();
        check(reggae.get(0).getTickOffset() == 48 && reggae.get(0).getTick() == 24, "reggae offbeat");
    }

    private static void shortTriplets() throws Exception {
        for (var rhythm : List.of(Rhythm.TRIPLET, Rhythm.SWING, Rhythm.SHUFFLE)) {
            for (String meter : List.of("3/32", "11/64", "27/64")) {
                var score = new MMLScore();
                score.setBaseTime(meter);
                var track = new MMLTrack();
                score.addTrack(track);
                var plan = new ChordPattern(score, "C", 4, 8, 1, 2, rhythm);
                check(plan.insert(track, ENABLED), "short bar " + rhythm);
                score.generateAll();
                check(score.getTotalTickLength() == plan.end, "partial beat drift " + rhythm);
                var result = ScoreValidation.validate(score);
                check(!result.hasErrors(), meter + " " + rhythm + " " + result.issues());
            }
        }
    }

    public static void main(String[] args) throws Exception {
        MabiDLS.getInstance().getAllInst().add(new InstClass("Test,N", 0, 0, null));
        uniformVolume();
        shortTriplets();
        check(Arrays.equals(ChordPattern.pitches("Bbmaj7", 4), new int[]{58,62,65,69}), "Bbmaj7");
        check(Arrays.equals(ChordPattern.pitches("C/E", 4), new int[]{40,48,55}), "C/E");
        check(Arrays.equals(ChordPattern.pitches("F♯m", 4), new int[]{54,57,61}), "F#m");
        try { ChordPattern.pitches("H9", 4); throw new AssertionError("invalid chord"); }
        catch (IllegalArgumentException expected) {}
        for (var rhythm : Rhythm.values()) {
            var score = new MMLScore();
            var track = new MMLTrack();
            score.addTrack(track);
            score.addTimeSignature(new TimeSignature(score, 768, 3, 4));
            var plan = new ChordPattern(score, "Dm7", 4, 10, 2, 3, rhythm);
            check(plan.start == 384 && plan.end == 1344, "bar boundaries " + rhythm);
            check(plan.insert(track, ENABLED), "insert " + rhythm);
            score.generateAll();
            var copy = new MMLScore();
            copy.putObjectState(score.getObjectState());
            int count = 0;
            int first = Integer.MAX_VALUE;
            for (int i = 0; i < 3; i++) {
                for (var note : copy.getTrack(0).getMMLEventAtIndex(i).getMMLNoteEventList()) {
                    count++;
                    first = Math.min(first, note.getTickOffset());
                    boolean accents = switch (rhythm) {
                        case HOLD, QUARTERS, EIGHTHS, SIXTEENTHS, OFFBEAT, BASS_CHORD, UP, DOWN, BROKEN -> false;
                        default -> true;
                    };
                    check(accents ? note.getVelocity() >= 6 && note.getVelocity() <= 10 : note.getVelocity() == 10,
                            "velocity " + rhythm);
                    check(note.getTickOffset() >= plan.start && note.getEndTick() <= plan.end, "outside " + rhythm);
                }
            }
            int expected = switch (rhythm) {
                case HOLD -> 9;
                case QUARTERS -> 30;
                case EIGHTHS -> 60;
                case SIXTEENTHS -> 120;
                case OFFBEAT -> 30;
                case BASS_CHORD -> 14;
                case POP -> 42;
                case FOLK -> 30;
                case GUITAR_16 -> 63;
                case UP, DOWN, BROKEN, BALLAD -> 20;
                case ROCK -> 42;
                case COUNTRY -> 39;
                case REGGAE -> 30;
                case FUNK -> 51;
                case RUMBA -> 21;
                case ACOUSTIC_68 -> 40;
                case WALTZ -> 16;
                case SYNCOPATED -> 23;
                case PIANO_BALLAD -> 11;
                case DISCO, SHUFFLE, TRIPLET -> 30;
                case ALBERTI, CASCADE -> 40;
                case SWING -> 60;
            };
            check(count == expected && first == plan.start + (rhythm == Rhythm.OFFBEAT || rhythm == Rhythm.REGGAE ? 48 : 0),
                    "note count " + rhythm + " " + count + ", first " + first);
            check(copy.getTotalTickLength() == plan.end - (rhythm == Rhythm.REGGAE ? 24 : 0), "lost duration " + rhythm);
        }
        var score = new MMLScore();
        var track = new MMLTrack().setMML("MML@c1&c1,,;");
        score.addTrack(track);
        var before = score.generateAll().getObjectState();
        check(!new ChordPattern(score, "C", 4, 8, 2, 1, Rhythm.HOLD).insert(track, ENABLED), "overwrite");
        check(Arrays.equals(before, score.generateAll().getObjectState()), "partial write");
        check(new ChordPattern(score, "C", 4, 8, 2, 1, Rhythm.UP).insert(track, ENABLED), "free voice");
        check(track.getMMLEventAtIndex(1).getMMLNoteEventList().size() == 8, "empty part");
        progression();
        guitar();
        System.out.println("PASS " + Rhythm.values().length + " rhythms, volume lock, mobile export, 1–8 bar progressions, accents, meter changes, MMI and overlap protection");
    }
}
