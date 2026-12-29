package jp.fourthline.mabiicco.ui.editor;

import java.util.Arrays;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.TimeSignature;

public final class SwingGridRegression {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void expect(MMLScore score, int unit, int... ratio) {
        int[] observed = SwingGrid.detect(score, unit);
        check(ratio.length == 0 ? observed == null : Arrays.equals(observed, ratio),
              "unit " + unit + " expected " + Arrays.toString(ratio) + " got " + Arrays.toString(observed));
    }

    private static MMLScore score() {
        var score = new MMLScore();
        score.addTrack(new MMLTrack());
        return score;
    }

    private static MMLNoteEvent note(MMLTrack track, int part, int tick, int length) {
        var notes = track.getMMLEventAtIndex(part).getMMLNoteEventList();
        var note = new MMLNoteEvent(48 + part * 5 + notes.size() % 4, length, tick);
        notes.add(note);
        return note;
    }

    private static MMLScore attacks(int... offsets) {
        var score = score();
        for (int tick : offsets) note(score.getTrack(0), 0, tick, 8);
        return score;
    }

    private static void roundTrip() throws Exception {
        // Expected splits at 96 ticks/quarter, including the stable sixteenth subdivision.
        int[][] patterns = {{1, 1, 48, 24}, {3, 2, 58, 28}, {2, 1, 64, 32}, {3, 1, 72, 36}, {1, 2, 32, 16}};
        for (var row : patterns) {
            for (int unit : new int[]{8, 16}) {
                int pair = unit == 8 ? 96 : 48;
                int split = unit == 8 ? row[2] : row[3];
                check(SwingGrid.split(unit, row[0], row[1]) == split, "wrong split");
                var s = score();
                for (int t = 0; t < 384; t += pair) {
                    note(s.getTrack(0), 0, t, split);
                    note(s.getTrack(0), 0, t + split, pair - split);
                }
                expect(s, unit, row[0], row[1]);
                var saved = s.generateAll().getObjectState();
                var reopened = new MMLScore();
                reopened.putObjectState(saved);
                reopened.generateAll();
                var before = reopened.getObjectState();
                expect(reopened, unit, row[0], row[1]);
                expect(reopened, unit == 8 ? 16 : 8);
                check(Arrays.equals(before, reopened.getObjectState()), "detection changed the score");
                SwingGrid.detect(reopened, unit)[0] = 123;
                expect(reopened, unit, row[0], row[1]);
            }
        }
        check(SwingGrid.split(16, 1_800_000_000, 1_200_000_000) == 28, "scaled ratio");
        check(SwingGrid.split(8, Integer.MAX_VALUE, Integer.MAX_VALUE) == 48, "denominator overflow");
        check(SwingGrid.split(8, 0, 1) == 0 && SwingGrid.split(4, 2, 1) == 0, "invalid split");
    }

    private static void jitterAndBars() throws Exception {
        expect(attacks(1, 63, 94, 162, 193, 255, 286, 355, 383, 448), 8, 2, 1);
        expect(attacks(0, 27, 47, 77, 97, 124, 144, 173), 16, 3, 2);
        expect(attacks(0, 29, 48, 77, 96, 125, 144, 173), 16, 3, 2); // older 29 + 19 files
        expect(attacks(0, 61, 96, 157, 192, 253), 8); // exactly between 3:2 and 2:1
        expect(attacks(0, 30, 48, 78, 96, 126), 16);
        var odd = attacks(0, 64, 96, 160, 192, 216, 239, 304, 336, 365, 385, 448);
        odd.setBaseTime("5/8");
        odd.addTimeSignature(new TimeSignature(odd, 240, 3, 8));
        odd.addTimeSignature(new TimeSignature(odd, 384, 4, 4));
        expect(odd, 8, 2, 1);
    }

    private static void sparseChords() {
        var s = attacks(0, 96, 192, 288, 384);
        s.addTrack(new MMLTrack());
        for (int part = 0; part < 3; part++) {
            note(s.getTrack(1), part, 63 + part, 12);
        }
        expect(s, 8); // A three-note chord is still a single attack.
        note(s.getTrack(1), 2, 160, 12);
        note(s.getTrack(1), 1, 352, 12);
        note(s.getTrack(0), 1, 48, 15).setVelocity(0);
        note(s.getTrack(0), 1, 144, 15).setMute(true);
        expect(s, 8, 2, 1);
        expect(attacks(0, 64, 96, 160, 192, 256, 288, 352, 384, 432), 8, 2, 1);
    }

    private static void rejectAmbiguous() {
        expect(new MMLScore(), 8);
        expect(attacks(0, 96, 192, 288, 384, 480), 8);
        expect(attacks(0, 96, 192, 288, 384, 480), 16);
        expect(attacks(48, 144, 240, 336), 8);
        expect(attacks(0, 32, 64, 96, 128, 160, 192, 224, 256), 8);
        expect(attacks(0, 32, 64, 96, 128, 160, 192, 224, 256), 16);
        expect(attacks(0, 64, 96, 160, 192, 240, 288, 336), 8);
        expect(attacks(0, 64, 96, 160), 4);
        var tied = score();
        for (int t = 0; t < 384; t += 96) note(tied.getTrack(0), 0, t, 96).addTieOffset(64);
        expect(tied, 8);
    }

    private static void mixedParts() throws Exception {
        var score = new MMLScore();
        score.addTrack(new MMLTrack().setMML("MML@l8cdef,l16cdefgabc,;"));
        score.generateAll();
        expect(score, 8, 1, 1);
        expect(score, 16, 1, 1);
        var swung = SwingTiming.apply(score, 8, 2, 1);
        var reopened = new MMLScore();
        reopened.putObjectState(swung.getObjectState());
        reopened.generateAll();
        expect(reopened, 8, 2, 1);
        expect(reopened, 16, 1, 1);
        var restored = SwingTiming.apply(reopened, 8, 2, 1, 1, 1);
        check(Arrays.equals(score.getObjectState(), restored.getObjectState()), "mixed part restore");
    }

    public static void main(String[] args) throws Exception {
        roundTrip();
        jitterAndBars();
        sparseChords();
        rejectAmbiguous();
        mixedParts();
        System.out.println("PASS swing grid inference, reopened ratios, jitter, meter changes and ambiguous attacks");
    }
}
