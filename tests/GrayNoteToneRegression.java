package jp.fourthline.mabiicco.ui.color;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.MabiIccoProperties;

public final class GrayNoteToneRegression {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-gray-note-test-");
        System.setProperty("user.home", home.toString());
        var prefs = MabiIccoProperties.getInstance();
        check(prefs.grayNoteTone.get() == GrayNoteTone.GRAYSCALE, "Keep the existing default");
        ColorSet surface = ColorSet.create(new Color(240, 230, 220), new Color(30, 40, 50));
        var palette = ColorPalette.getInstance(0);
        prefs.laf.set(Laf.LIGHT);
        Color vivid = palette.getActiveFillColor();
        Color vividBorder = palette.getActiveRectColor();
        Color inactive = palette.getPartFillColor(1);
        prefs.laf.set(Laf.GRAY);
        Color graySurface = surface.get();
        check(ColorSet.useGrayNotes(), "Gray theme should initially use gray notes");
        check(!palette.getActiveFillColor().equals(vivid), "Gray palette not applied");
        check(palette.getActiveFillColor().getAlpha() == vivid.getAlpha(), "Note transparency changed");
        prefs.grayNoteTone.set(GrayNoteTone.VIVID);
        check(ColorSet.isGray() && !ColorSet.useGrayNotes(), "Vivid notes must retain gray interface");
        check(surface.get().equals(graySurface), "Note preference recolored the interface");
        check(palette.getActiveFillColor().equals(vivid), "Vivid fill differs from original");
        check(palette.getActiveRectColor().equals(vividBorder), "Vivid border differs from original");
        check(palette.getPartFillColor(1).equals(inactive), "Inactive part did not update");
        prefs.laf.set(Laf.DARK);
        Color darkSurface = surface.get();
        Color darkNote = palette.getActiveFillColor();
        prefs.grayNoteTone.set(GrayNoteTone.GRAYSCALE);
        check(!ColorSet.useGrayNotes(), "Gray note setting leaked into dark theme");
        check(palette.getActiveFillColor().equals(darkNote) && surface.get().equals(darkSurface), "Gray preference changed the dark theme palette");
        prefs.laf.set(Laf.GRAY);
        check(ColorSet.useGrayNotes(), "Saved preference not reapplied after theme change");
        prefs.grayNoteTone.set(GrayNoteTone.VIVID);
        var saved = new Properties();
        try (var input = Files.newInputStream(home.resolve(".mabiicco.config"))) { saved.load(input); }
        check("VIVID".equals(saved.getProperty("ui.gray_note_tone")), "Note tone not persisted");
        System.out.println("Gray note tone regression passed (active/inactive palettes, alpha, theme isolation, saved preference).");
    }
}
