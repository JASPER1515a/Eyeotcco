package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.awt.Rectangle;
import java.io.File;
import java.util.List;
import javax.sound.midi.*;
import javax.swing.UIManager;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mabiicco.ui.color.ColorSet;
import jp.fourthline.mmlTools.*;

public final class UpdateRegression {
    private static void check(boolean result, String why) {
        if (!result) throw new AssertionError(why);
    }

    public static void main(String[] args) throws Exception {
        var preferences = MabiIccoProperties.getInstance();
        var primary = new Rectangle(0, 0, 1920, 1040);
        var secondary = new Rectangle(-1600, -200, 1600, 900);
        var saved = new Rectangle(-1500, -160, 1100, 700);
        preferences.saveWindowState(saved, true);
        check(preferences.getWindowRect().equals(saved) && preferences.windowMaximize.get(), "save negative coordinates");
        check(MainFrame.restoreBounds(saved, List.of(primary, secondary)).equals(saved), "restore second display");
        check(primary.contains(MainFrame.restoreBounds(saved, List.of(primary))), "disconnected display");
        check(primary.contains(MainFrame.restoreBounds(null, List.of(primary))), "missing config");
        var note = ColorSet.create(new Color(200, 0, 0, 120), Color.WHITE);
        preferences.laf.set(Laf.GRAY);
        check(Laf.GRAY.update() == Laf.GRAY && ColorSet.isGray(), "activate gray");
        check(note.get().getRed() - note.get().getGreen() < 100 && note.get().getAlpha() == 120, "muted color");
        check(UIManager.getColor("Panel.background").getRed() < 220, "gray panel");
        preferences.laf.set(Laf.DARK);
        Laf.DARK.update();
        check(!ColorSet.isGray() && note.get().equals(Color.WHITE), "switch to dark");
        preferences.laf.set(Laf.LIGHT);
        Laf.LIGHT.update();
        check(note.get().getRed() == 200 && note.get().getGreen() == 0, "restore light");
        String notes = ReleaseNotes.content();
        check(notes.contains(jp.fourthline.mabiicco.tie.EyeotccoBrand.class.getPackage().getImplementationVersion())
                && notes.contains("MML") && !notes.contains("## "), "localized release notes for this build");
        for (String ext : List.of("pdf", "JPG", "Jpeg", "png")) check(SheetMusicImport.accepts(new File("a." + ext)), ext);
        check(!SheetMusicImport.accepts(new File("a.mmi")) && !SheetMusicImport.accepts(null), "other formats");
        var mark = new RecognitionReport();
        check(!mark.record("MARK_ONLY"), "empty instruction");
        check(mark.record("MARK 140 8") && mark.record("MARK_ONLY") && mark.bpm == 140
                && mark.swingUnit == 8 && mark.markOnly, "direction-only image");
        var review = new RecognitionReport();
        check(review.record("RESULT 1 39 ok 2,5"), "vector report");
        check(review.record("REVIEW 1 9 gap,disagree"), "measure warning");
        check(review.record("UNMATCHED 1 1"), "unresolved PDF evidence");
        check(!review.record("debug line"), "ignore unrelated output");
        String summary = review.describe(new MMLScore());
        check(summary.contains("39") && summary.contains("2, 5") && summary.contains("9"), "visible review");
        var dls = MabiDLS.getInstance();
        dls.getAllInst().add(new InstClass("Test,N", 0, 0, null));
        var score = new MMLScore();
        score.addTrack(new MMLTrack().setMML("MML@t240v12c4v0d1,,;"));
        var sequence = dls.createSequenceOnSepChannel(score);
        check(sequence.getTickLength() == 480 && sequence.getMicrosecondLength() == 1250000, "trailing V0");
        check(dls.createSequenceOnSepChannel(score, 240).getTickLength() == 480, "resume in silence");
        int attacks = 0;
        for (var track : sequence.getTracks()) for (int i = 0; i < track.size(); i++) {
            if (track.get(i).getMessage() instanceof ShortMessage msg &&
                    msg.getCommand() == ShortMessage.NOTE_ON && msg.getData2() > 0) attacks++;
        }
        check(attacks == 1, "no extra attack");
        score.addTrack(new MMLTrack().setMML("MML@v0c1&c1,,;"));
        check(dls.createSequenceOnSepChannel(score).getTickLength() == 768, "longest track");
        score.removeTrack(0);
        check(dls.createSequenceOnSepChannel(score).getTickLength() == 768, "all silent");
        System.out.println("PASS display bounds, theme changes, release resource, image types, silent tail, seek and multiple tracks");
    }
}
