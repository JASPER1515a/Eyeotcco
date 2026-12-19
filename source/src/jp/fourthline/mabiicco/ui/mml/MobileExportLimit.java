package jp.fourthline.mabiicco.ui.mml;

/** Final mobile output limits, measured on each copied part rather than the score total. */
public final class MobileExportLimit {
    public static final int MAX_CHARACTERS = 2400;
    public static final int MAX_PARTS = 6;
    private MobileExportLimit() {}

    public static int[] partLengths(String output) {
        if (output == null || !output.startsWith("MML@") || !output.endsWith(";")) return new int[0];
        String body = output.substring(4, output.length() - 1);
        if (body.isEmpty()) return new int[0];
        String[] parts = body.split(",", -1);
        int[] lengths = new int[parts.length];
        for (int i = 0; i < parts.length; i++) lengths[i] = parts[i].length();
        return lengths;
    }

    public static boolean canExport(String output) {
        int[] lengths = partLengths(output);
        if (lengths.length == 0 || lengths.length > MAX_PARTS) return false;
        for (int length : lengths) if (length > MAX_CHARACTERS) return false;
        return true;
    }
}
