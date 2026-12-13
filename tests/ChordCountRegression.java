package jp.fourthline.mabiicco.ui.editor;

import java.util.Arrays;
import java.util.List;
import jp.fourthline.mabiicco.ui.editor.ChordPattern.Rhythm;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mmlTools.*;
import jp.fourthline.mmlTools.core.MMLTickTable;

public final class ChordCountRegression {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static int exported(ChordPattern plan) {
        var score = new MMLScore();
        var track = new MMLTrack();
        score.addTrack(track);
        check(plan.insert(track, new boolean[]{true, true, true}), "placement");
        var parts = track.getMMLEventList().stream().filter(p -> !p.isEmpty()).toList();
        var result = ScoreValidation.validateMobileExport(score, parts, false);
        check(!result.hasErrors() && result.text().startsWith("MML@") && result.text().endsWith(";"), "export");
        return result.text().length();
    }
    public static void main(String[] args) throws Exception {
        var source = new MMLScore();
        source.addTrack(new MMLTrack().setMML("MML@t123l8cdefgabc,,;"));
        var before = source.generateAll().getObjectState();
        var progression = List.of("C", "G", "Am", "F");
        var table = MMLTickTable.getInstance();
        var previous = table.getTableInvSwitch();
        for (var rhythm : List.of(Rhythm.GUITAR_16, Rhythm.POP, Rhythm.BALLAD, Rhythm.HOLD)) {
            var natural = new ChordPattern(source, progression, 4, 8, 1, 2, rhythm, false);
            var result = ChordCount.compare(natural, 8);
            var fixed = new ChordPattern(source, progression, 4, 8, 1, 2, rhythm, true);
            check(result.original() == exported(natural), "changed original");
            check(result.uniform() == exported(fixed), "different uniform export");
            check(rhythm == Rhythm.HOLD ? result.saved() == 0 : result.saved() > 0, "dynamics");
            check(result.summary(8).contains("V8"), "summary");
            System.out.println(rhythm.name() + " " + result);
        }
        var start = ChordCount.compare(new ChordPattern(source, "C", 4, 8, 1, 1, Rhythm.HOLD), 8);
        var late = ChordCount.compare(new ChordPattern(source, "C", 4, 8, 5, 1, Rhythm.HOLD), 8);
        check(start.original() < late.original(), "missing rests");
        var saved = new CustomRhythm("두 박", List.of(new CustomRhythm.Bar(384, List.of(List.of(
                new CustomRhythm.Hit(48, 48, 12), new CustomRhythm.Hit(192, 96, 5)), List.of(), List.of()))));
        var original = new ChordPattern(source, progression, 4, 8, 2, 1, saved, 3, false);
        var custom = ChordCount.compare(original, 8);
        check(custom.original() == exported(original) && custom.uniform() == exported(
                new ChordPattern(source, progression, 4, 8, 2, 1, saved, 3, true)), "custom");
        check(table.getTableInvSwitch() == previous && Arrays.equals(before, source.getObjectState()), "state");
        System.out.println("PASS isolated mobile counts, dynamics, rests, custom patterns and original state");
    }
}
