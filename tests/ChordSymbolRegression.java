package jp.fourthline.mabiicco.ui.editor;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

public final class ChordSymbolRegression {
    private static void check(boolean ok, String expected) {
        if (!ok) throw new AssertionError(expected);
    }

    private static void exact(String symbol, int... notes) {
        var actual = ChordSymbol.pitches(symbol, 4);
        check(Arrays.equals(notes, actual), symbol + " should be " + Arrays.toString(notes) + ", got " + Arrays.toString(actual));
    }

    private static void reject(String symbol) {
        try {
            ChordSymbol.pitches(symbol, 4);
            throw new AssertionError("Should reject " + symbol);
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage() != null && !expected.getMessage().isBlank(), "missing explanation");
        }
    }

    private static void catalog() {
        var roots = ChordSymbol.ROOTS;
        var types = ChordSymbol.QUALITIES;
        check(roots.size() == 21 && new HashSet<>(roots).size() == roots.size(), "root spellings");
        check(types.get(0).isEmpty() && types.size() >= 60 && new HashSet<>(types).size() == types.size(), "qualities");
        var classes = new HashSet<Integer>();
        for (var root : roots) {
            int shift = "C D EF G A B".indexOf(root.charAt(0)) + (root.endsWith("#") ? 1 : root.endsWith("b") ? -1 : 0);
            classes.add(Math.floorMod(shift, 12));
            for (var suffix : types) {
                String symbol = root + suffix;
                int[] chord = ChordSymbol.pitches(symbol, 4);
                int[] base = ChordSymbol.pitches("C" + suffix, 4);
                check(chord.length >= 2 && chord.length == base.length && chord[0] == 48 + shift, symbol);
                for (int i = 0; i < chord.length; i++) {
                    check(chord[i] == base[i] + shift && (i == 0 || chord[i] > chord[i-1]), "transpose " + symbol);
                }
                int[] slashed = ChordSymbol.pitches(symbol + "/Bb", 4);
                check(Math.floorMod(slashed[0], 12) == 10, "slash " + symbol);
                for (int i = 1; i < slashed.length; i++) check(slashed[i] > slashed[i-1], "slash order " + symbol);
            }
        }
        check(classes.size() == 12, "missing pitch class");
        System.out.println("PASS " + types.size() + " chord types, " + roots.size() + " roots, "
                + roots.size()*types.size() + " symbols including slash checks");
    }

    public static void main(String[] args) {
        catalog();
        exact("G", 55,59,62);
        exact("B7", 59,63,66,69);
        exact("Em", 52,55,59);
        exact("Dm", 50,53,57);
        exact("G7", 55,59,62,65);
        exact("F♯m", 54,57,61);
        exact("B♭maj7", 58,62,65,69);
        exact("C#5", 49,56);
        exact("b7", 59,63,66,69);
        exact("Ｂ７", 59,63,66,69);
        exact("C⁷", 48,52,55,58);
        exact("C6/9", 48,52,55,57,62);
        exact("Cm69", 48,51,55,57,62);
        exact("Csus", 48,53,55);
        exact("C7sus2", 48,50,55,58);
        exact("C7sus4b9", 48,53,55,58,61);
        exact("Cø", 48,51,54,58);
        exact("CØ7", 48,51,54,58);
        exact("Cø9", 48,51,54,58,62);
        for (var q : List.of("m7b5", "m7-5", "min7(♭5)", "-7(b5)")) exact("C"+q, 48,51,54,58);
        for (var q : List.of("°7", "dim7", "o7", "DIM7")) exact("C"+q, 48,51,54,57);
        for (var q : List.of("min7", "Minor7", "m7", "-7", "−7")) exact("C"+q, 48,51,55,58);
        for (var q : List.of("maj7", "Major7", "M7", "Δ7", "∆7", "△7", "Δ")) exact("C"+q, 48,52,55,59);
        for (var q : List.of("mMaj7", "mM7", "m(M7)", "minMaj7", "m(maj7)", "-Δ7")) exact("C"+q, 48,51,55,59);
        for (var q : List.of("7#5", "7+5", "+7", "aug7")) exact("C"+q, 48,52,56,58);
        exact("C7b5", 48,52,54,58);
        exact("Cadd2", 48,50,52,55);
        exact("Cadd9", 48,52,55,62);
        exact("Cmadd11", 48,51,55,65);
        exact("C9", 48,52,55,58,62);
        exact("CM9", 48,52,55,59,62);
        exact("Cm11", 48,51,55,58,62,65);
        exact("C13", 48,52,55,58,62,65,69);
        exact("Cmaj13#11", 48,52,55,59,62,66,69);
        exact("C7(b9,#11)", 48,52,55,58,61,66);
        exact(" G7 ( ♭9, ♯11 ) ", 55,59,62,65,68,73);
        exact("C7b9#11", 48,52,55,58,61,66);
        exact("C7(b9)(#11)", 48,52,55,58,61,66);
        exact("C7(b9,#9,b13)", 48,52,55,58,61,63,68);
        exact("C7alt", 48,52,54,56,58,61,63);
        exact("C7(no5)", 48,52,58);
        exact("C(omit3)", 48,55);
        exact("C9#5omit5", 48,52,58,62);
        exact("C/E", 40,48,55);
        exact("C/G", 43,48,52);
        exact("C/C", 48,52,55);
        exact("C/Bb", 46,48,52,55);
        exact("B7/D#", 51,59,66,69);
        exact("C6/9/E", 40,48,55,57,62);
        exact("C9/D", 38,48,52,55,58);
        exact("B[0,4,7,10]", 59,63,66,69);
        exact("C[0, 2, 12, 36]/D", 38,48,60,84);
        exact("C[0,7]/A", 45,48,55);
        for (String symbol : List.of("", "H7", "C##", "Cww", "B7/G7", "B7//E", "B7/", "B7E", "Cmaj7?",
                "C7(,b9)", "C7()", "C7(#5,)", "C7b9,", "C7#9xx", "C7b99", "C7(99)", "C7(b99)", "C7,9", "C7((9))", "C7(9",
                "C7(9))", "C7(9,,11)", "C7b", "C7altX", "C7(b9,#14)", "C7(no3,no5,no7)", "C5no5",
                "C[0]", "C[1,4]", "C[0,4,4]", "C[0,6,4]", "C[0,37]", "C[0,4,7,]", "C[0,-1]",
                "C[0,1,2,3,4,5,6,7,8,9,10,11,12]", "C[0,7]xyz", "C[0,3,7", "C\n7")) reject(symbol);
        reject(null);
        System.out.println("PASS G B7 Em Dm G, extensions, modifiers, aliases, inversions, pedal tones, custom intervals, errors");
    }
}
