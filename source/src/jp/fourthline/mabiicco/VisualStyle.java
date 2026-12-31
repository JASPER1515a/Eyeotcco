package jp.fourthline.mabiicco;

import java.awt.Color;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Application appearance. No score, instrument, or MIDI state is stored here. */
public final class VisualStyle {
    private VisualStyle() {}

    public record Palette(Color selection, Color button, Color background) {
        public Palette {
            selection = opaque(selection);
            button = opaque(button);
            Color paper = opaque(background);
            // A white theme keeps a legible pitch grid, even for a fully saturated custom swatch.
            background = paper;
            for (int i = 1; luminance(background) < .74 && i <= 100; i++)
                background = mix(paper, Color.WHITE, i / 100.0);
        }

        private static Color opaque(Color c) {
            return new Color(Objects.requireNonNull(c).getRGB());
        }
        public String encode() {
            return String.format(Locale.ROOT, "%06X,%06X,%06X", selection.getRGB() & 0xffffff,
                    button.getRGB() & 0xffffff, background.getRGB() & 0xffffff);
        }
        public static Palette read(String value) {
            if (value == null || !value.matches("(?i)[0-9a-f]{6}(,[0-9a-f]{6}){2}")) return PRESETS.get(0);
            return palette(Integer.parseInt(value,0,6,16), Integer.parseInt(value,7,13,16), Integer.parseInt(value,14,20,16));
        }
    }
    private static Palette palette(int selection, int button, int paper) {
        return new Palette(new Color(selection),new Color(button),new Color(paper));
    }
    public static final List<Palette> PRESETS = List.of(
            palette(0x0066CC,0x0066CC,0xFAFAFB),
            palette(0x14765B,0x08664F,0xF0F7F3),
            palette(0x7355B7,0x6545AC,0xF5F2FB),
            palette(0xB44967,0xAA3657,0xFCF2F4),
            palette(0xA45A16,0x92480D,0xFCF6EB),
            palette(0x4E5C70,0x303C50,0xF1F3F6));

    private static volatile Palette active = PRESETS.get(0);
    private static volatile boolean modern, white;
    static void setModern(boolean value) { modern = value; }
    static void setWhite(boolean value) { white = value; }
    static void load(String source) { active = Palette.read(source); }
    public static boolean modern() { return modern; }
    public static boolean custom() { return modern && white && !active.equals(PRESETS.get(0)); }
    public static Palette current() { return active; }
    public static Color selection() { return active.selection(); }
    public static Color background() { return active.background(); }
    public static void preview(Palette p) { active = Objects.requireNonNull(p); }
    public static void save(Palette p) { MabiIccoProperties.getInstance().whitePalette.set(p.encode()); }

    public static Color mix(Color from, Color to, double t) {
        double a = 1-t;
        return new Color((int)Math.round(from.getRed()*a + to.getRed()*t),
                (int)Math.round(from.getGreen()*a + to.getGreen()*t),
                (int)Math.round(from.getBlue()*a + to.getBlue()*t));
    }
    private static double channel(int c) {
        double v = c/255d;
        return v <= .04045 ? v/12.92 : Math.pow((v+.055)/1.055,2.4);
    }
    public static double luminance(Color c) {
        return channel(c.getRed())*.2126 + channel(c.getGreen())*.7152 + channel(c.getBlue())*.0722;
    }
    public static Color foreground(Color fill) {
        double l = luminance(fill);
        if (l <= .18) return Color.WHITE;
        return l >= .22 ? new Color(0x111317) : Color.BLACK;
    }
    public static Color readable(Color color, Color background, double minimum) {
        double bg = luminance(background)+.05;
        Color ink = color;
        for (int i=1; (luminance(ink)+.05)*minimum > bg && i<=50; i++) ink = mix(color,Color.BLACK,i*.02);
        return ink;
    }
}
