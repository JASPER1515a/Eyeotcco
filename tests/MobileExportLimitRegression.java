package jp.fourthline.mabiicco.ui.mml;

import java.util.Arrays;

public final class MobileExportLimitRegression {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        String full = "c".repeat(2400);
        check(MobileExportLimit.canExport("MML@" + full + ";"), "Exactly 2400 must fit");
        check(!MobileExportLimit.canExport("MML@" + full + "c;"), "2401 must be blocked");
        check(MobileExportLimit.canExport("MML@" + String.join(",", java.util.Collections.nCopies(6, full)) + ";"), "Six individually valid tabs must fit");
        check(!MobileExportLimit.canExport("MML@" + String.join(",", java.util.Collections.nCopies(7, "c")) + ";"), "Seven tabs cannot be copied as a six-tab export");
        check(Arrays.equals(new int[] {2400, 0, 1}, MobileExportLimit.partLengths("MML@" + full + ",,r;")), "Count only actual tab characters, preserving empty slots");
        check(!MobileExportLimit.canExport(null) && !MobileExportLimit.canExport("")
                && !MobileExportLimit.canExport("MML@;") && !MobileExportLimit.canExport("c4"), "Invalid output must be blocked");
        System.out.println("Mobile export limit regression passed (2400/2401, per-tab limit, six-tab maximum, output format).");
    }
}
