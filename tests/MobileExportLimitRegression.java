package jp.fourthline.mabiicco.ui.mml;

import java.util.Arrays;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.ui.table.PartListTable;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

public final class MobileExportLimitRegression {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static Object field(MMLExportPanel panel, String name) {
        try {
            var field = MMLExportPanel.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(panel);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }

    private static void checkRows(PartListTable table, Integer... expected) {
        check(table.getRowCount() == expected.length, "Missing mobile part rows");
        for (int row = 0; row < expected.length; row++)
            check(java.util.Objects.equals(table.getValueAt(row, 5), expected[row]), "Wrong copy length in row " + row);
    }

    private static void tableCounts() {
        MabiDLS.getInstance().getAllInst().add(new InstClass("Piano,N", 0, 0, null));
        var score = new MMLScore();
        var track = new MMLTrack().setMML("o4co1do4eo1fo4g", "", "l64aabbcc", "");
        score.addTrack(track);
        var nativeTable = new PartListTable(score.getTrackList(), true, 6);
        check(nativeTable.getValueAt(0, 5).equals(track.getMabiMMLArray()[0].length()), "Native count unchanged");
        var table = new PartListTable(score.getTrackList(), true, 6, false);
        checkRows(table, null, null, null);
        for (int row = 0; row < 3; row++) table.setValueAt(true, row, 0);
        table.setMobilePartLengths(new int[]{2401, 56});
        checkRows(table, 2401, null, 56);
        table.setMobilePartLengths(new int[]{13, 4, 56});
        checkRows(table, 13, 4, 56);
        table.setMobilePartLengths(new int[0]);
        checkRows(table, null, null, null);
        if (java.awt.GraphicsEnvironment.isHeadless()) return;

        var panel = new MMLExportPanel(null, score, () -> null);
        try {
            var live = (PartListTable)field(panel, "table");
            var allowN = (JCheckBox)field(panel, "allowNopt");
            live.setValueAt(true, 1, 0);
            checkRows(live, null, null, null);
            live.setValueAt(true, 2, 0);
            check(live.editCellAt(0, 0), "Cannot edit mobile selection");
            ((JCheckBox)live.getEditorComponent()).doClick(0);
            for (boolean enabled : new boolean[]{true, false, true}) {
                if (allowN.isSelected() != enabled) allowN.doClick(0);
                var result = ScoreValidation.validateMobileExport(score, live.getCheckedEventList(), enabled);
                int[] lengths = MobileExportLimit.partLengths(result.text());
                check(lengths.length == 2 && result.text().equals(field(panel, "outputText")), "Wrong copy selection or N setting");
                checkRows(live, lengths[0], null, lengths[1]);
            }
            live.setValueAt(false, 0, 0);
            checkRows(live, null, null, MobileExportLimit.partLengths((String)field(panel, "outputText"))[0]);
            live.setValueAt(false, 2, 0);
            checkRows(live, null, null, null);
            live.setValueAt(true, 0, 0);
            track.getMMLEventAtIndex(2).getMMLNoteEventList().get(0).setTick(5);
            live.setValueAt(true, 2, 0);
            check("".equals(field(panel, "outputText")), "Invalid output must clear the clipboard preview");
            checkRows(live, null, null, null);
        } finally { ((JDialog)field(panel, "dialog")).dispose(); }
    }

    public static void main(String[] args) throws Exception {
        String full = "c".repeat(2400);
        check(MobileExportLimit.canExport("MML@" + full + ";"), "Exactly 2400 must fit");
        check(!MobileExportLimit.canExport("MML@" + full + "c;"), "2401 must be blocked");
        check(MobileExportLimit.canExport("MML@" + String.join(",", java.util.Collections.nCopies(6, full)) + ";"), "Six individually valid tabs must fit");
        check(!MobileExportLimit.canExport("MML@" + String.join(",", java.util.Collections.nCopies(7, "c")) + ";"), "Seven tabs cannot be copied as a six-tab export");
        check(Arrays.equals(new int[] {2400, 0, 1}, MobileExportLimit.partLengths("MML@" + full + ",,r;")), "Count only actual tab characters, preserving empty slots");
        check(!MobileExportLimit.canExport(null) && !MobileExportLimit.canExport("")
                && !MobileExportLimit.canExport("MML@;") && !MobileExportLimit.canExport("c4"), "Invalid output must be blocked");
        SwingUtilities.invokeAndWait(MobileExportLimitRegression::tableCounts);
        System.out.println("Mobile export limit regression passed (2400/2401, six-tab maximum, copy lengths, empty parts, N toggle).");
    }
}
