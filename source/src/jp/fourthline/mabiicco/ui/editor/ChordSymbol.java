package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Shared chord vocabulary and interval parser for the accompaniment and bass editors. */
final class ChordSymbol {
    private ChordSymbol() {}

    static final List<String> ROOTS = List.of("C", "C#", "Db", "D", "D#", "Eb", "E", "F", "F#", "Gb",
            "G", "G#", "Ab", "A", "A#", "Bb", "B", "Cb", "B#", "E#", "Fb");

    // The picker lists common spellings. The parser also accepts combinations not in the picker.
    static final List<List<String>> GROUPS = List.of(
            List.of("", "m", "5", "dim", "aug", "(b5)"),
            List.of("6", "m6", "6/9", "m6/9", "7", "maj7", "m7", "mMaj7", "dim7", "m7b5",
                    "aug7", "augMaj7", "dimMaj7"),
            List.of("sus2", "sus4", "6sus2", "6sus4", "7sus2", "7sus4", "maj7sus2", "maj7sus4",
                    "9sus4", "13sus4", "7sus4b9", "13sus4b9", "sus4add9"),
            List.of("9", "maj9", "m9", "mMaj9", "m9b5", "aug9", "augMaj9",
                    "11", "maj11", "m11", "mMaj11", "m11b5", "13", "maj13", "m13", "mMaj13"),
            List.of("add2", "madd2", "add4", "madd4", "add9", "madd9", "add11", "madd11",
                    "add#11", "add13", "madd13", "add9add11", "madd9add11", "7no3", "7no5",
                    "maj7no5", "m7no5", "9no5", "11no3", "13no11"),
            List.of("7b5", "7#5", "7b9", "7#9", "7#11", "7b13", "7alt",
                    "7(b5,b9)", "7(b5,#9)", "7(#5,b9)", "7(#5,#9)", "7(b9,#11)", "7(#9,#11)",
                    "7(b9,b13)", "7(#9,b13)", "7(#11,b13)", "9b5", "9#5", "9#11", "9b13",
                    "13b9", "13#9", "13#11", "13(b9,#11)", "13(#9,#11)",
                    "maj7b5", "maj7#5", "maj7#11", "maj9#11", "maj13#11",
                    "m7#5", "m7b9", "m7add11", "m9b13", "mMaj7#5")
    );
    static final List<String> QUALITIES = GROUPS.stream().flatMap(List::stream).toList();

    private static final Pattern SYMBOL = Pattern.compile("([A-Ga-g][#b]?)(.*?)(?:/([A-Ga-g][#b]?))?");
    private static final Pattern WORD = Pattern.compile("(?i)maj(?:or)?|min(?:or)?|dim(?:inished)?|aug(?:mented)?");
    private static final Pattern BASE = Pattern.compile("((?:m|aug|dim)?M|dim|aug|m|ø)?(6/9|69|13|11|9|7|6|5|4|2)?");
    private static final Pattern MOD = Pattern.compile("(?i)(sus[24]?|(?:add|omit|no)?[#b+\\-]?(?:13|11|[2345679]))");
    private static final Pattern OFFSET = Pattern.compile("0|[1-9][0-9]?");
    private static final int[] MAJOR = {-1, 0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21};

    static int[] pitches(String symbol, int octave) {
        if (symbol == null || symbol.length() > 128 || symbol.chars().anyMatch(Character::isISOControl))
            throw invalid();
        var input = Normalizer.normalize(symbol, Normalizer.Form.NFKC).strip()
                .replace(" ", "").replace('♯', '#').replace('♭', 'b').replace('−', '-');
        var match = SYMBOL.matcher(input);
        if (!match.matches()) throw invalid();
        int root = octave * 12 + pitch(match.group(1));
        String suffix = match.group(2);
        int[] notes = suffix.startsWith("[") ? explicit(suffix) : new Formula().parse(suffix);
        for (int i = 0; i < notes.length; i++) notes[i] += root;
        if (match.group(3) == null) return notes;

        // Move an existing chord tone below the root, or add the specified pedal bass.
        int distance = Math.floorMod(root - pitch(match.group(3)), 12);
        if (distance == 0) return notes;
        int low = root - distance;
        int i = 1;
        while (i < notes.length && Math.floorMod(notes[i] - low, 12) != 0) i++;
        if (i == notes.length) notes = Arrays.copyOf(notes, i + 1);
        System.arraycopy(notes, 0, notes, 1, i);
        notes[0] = low;
        return notes;
    }

    /** Spell the third, seventh and extensions by degree, even on enharmonic roots. */
    static Map<Integer, String> spell(String root, String suffix, int octave) {
        var names = new HashMap<Integer, String>();
        int low = 12 * octave + pitch(root);
        names.put(low, root);
        if (suffix.startsWith("[")) return names;
        var formula = new Formula();
        formula.parse(Normalizer.normalize(suffix, Normalizer.Form.NFKC).replace('−', '-'));
        String letters = "CDEFGAB";
        int first = letters.indexOf(root.charAt(0));
        formula.tones.forEach((degree, offsets) -> {
            String letter = String.valueOf(letters.charAt((first + degree - 1) % 7));
            for (int offset : offsets) {
                int alter = Math.floorMod(low + offset - pitch(letter) + 6, 12) - 6;
                if (Math.abs(alter) <= 2)
                    names.putIfAbsent(low + offset, letter + (alter < 0 ? "b" : "#").repeat(Math.abs(alter)));
            }
        });
        return names;
    }

    private static int pitch(String name) {
        int pitch = "C D EF G A B".indexOf(Character.toUpperCase(name.charAt(0)));
        return pitch + (name.length() == 1 ? 0 : name.charAt(1) == '#' ? 1 : -1);
    }

    /** Exact intervals in semitones, including the root, e.g. B[0,4,7,10]. */
    private static int[] explicit(String text) {
        if (!text.endsWith("]")) throw badIntervals();
        var fields = text.substring(1, text.length() - 1).split(",", -1);
        if (fields.length < 2 || fields.length > 12) throw badIntervals();
        var notes = new int[fields.length];
        for (int i = 0; i < fields.length; i++) {
            if (!OFFSET.matcher(fields[i]).matches()) throw badIntervals();
            notes[i] = Integer.parseInt(fields[i]);
            if (notes[i] > 36 || (i == 0 ? notes[i] != 0 : notes[i] <= notes[i - 1])) throw badIntervals();
        }
        return notes;
    }

    private static String aliases(String suffix) {
        var s = WORD.matcher(suffix).replaceAll(m -> switch (m.group().substring(0, 3).toLowerCase(java.util.Locale.ROOT)) {
            case "maj" -> "M";
            case "min" -> "m";
            case "dim" -> "dim";
            default -> "aug";
        }).replace('Ø','ø').replace('△','Δ').replace('∆','Δ');
        s = s.replace("(M7)", "M7").replace("(M9)", "M9").replace("(Δ7)", "M7");
        if (s.endsWith("Δ")) s += "7";
        s = s.replace('Δ', 'M');
        if (s.startsWith("-")) return "m" + s.substring(1);
        if (s.startsWith("+")) return "aug" + s.substring(1);
        if (s.startsWith("°") || (s.regionMatches(true, 0, "o", 0, 1) &&
                !s.regionMatches(true, 0, "omit", 0, 4))) return "dim" + s.substring(1);
        return s;
    }

    // Remember degrees independently so that e.g. add2 vs add9, b9 plus #9, and no5
    // after a fifth alteration retain their musical meaning.
    private static final class Formula {
        private final Map<Integer, Set<Integer>> tones = new HashMap<>();
        private final Set<Integer> altered = new HashSet<>();
        private boolean suspended;

        private void put(int degree, int accidental) {
            tones.computeIfAbsent(degree, k -> new HashSet<>()).add(MAJOR[degree] + accidental);
        }

        int[] parse(String raw) {
            String suffix = aliases(raw);
            var match = BASE.matcher(suffix);
            if (!match.lookingAt()) throw invalid();
            String quality = match.group(1) == null ? "" : match.group(1);
            String extension = match.group(2) == null ? "" : match.group(2);
            String rest = suffix.substring(match.end());
            boolean half = quality.equals("ø");
            boolean dim = quality.startsWith("dim");
            boolean aug = quality.startsWith("aug");
            boolean minor = quality.startsWith("m");
            boolean majorSeven = quality.endsWith("M");
            if (half && extension.isEmpty()) extension = "7";
            if (rest.equalsIgnoreCase("alt") && quality.isEmpty() && (extension.isEmpty() || extension.equals("7"))) {
                extension = "7";
                rest = "(b5,#5,b9,#9)";
            }
            if ((half || majorSeven && !quality.equals("M")) &&
                    !List.of("7", "9", "11", "13").contains(extension)) throw invalid();
            put(1, 0);
            if (!extension.equals("5")) put(3, minor || dim || half ? -1 : 0);
            put(5, aug ? 1 : dim || half ? -1 : 0);
            switch (extension) {
                case "" -> {}
                case "2" -> put(2, 0);
                case "4" -> suspend(4);
                case "5" -> { if (!quality.isEmpty()) throw invalid(); }
                case "6", "69", "6/9" -> {
                    put(6, 0);
                    if (!extension.equals("6")) put(9, 0);
                }
                case "7", "9", "11", "13" -> {
                    put(7, majorSeven ? 0 : dim ? -2 : -1);
                    for (int d = 9; d <= Integer.parseInt(extension); d += 2) put(d, 0);
                }
                default -> throw invalid();
            }
            modifiers(rest);
            int[] result = tones.values().stream().flatMap(Set::stream).mapToInt(Integer::intValue)
                    .distinct().sorted().toArray();
            if (result.length < 2) throw invalid();
            return result;
        }

        private void suspend(int degree) {
            if (suspended || !tones.containsKey(3)) throw invalid();
            suspended = true;
            tones.remove(3);
            put(degree, 0);
        }

        private void modifiers(String rest) {
            var matcher = MOD.matcher(rest);
            int pos = 0;
            boolean grouped = false;
            while (pos < rest.length()) {
                if (rest.charAt(pos) == '(') {
                    if (grouped) throw invalid();
                    grouped = true;
                    pos++;
                }
                if (!matcher.region(pos, rest.length()).lookingAt()) throw invalid();
                String token = matcher.group().toLowerCase(java.util.Locale.ROOT);
                if (token.startsWith("sus")) suspend(token.equals("sus2") ? 2 : 4);
                else apply(token, grouped);
                pos = matcher.end();
                if (grouped && pos < rest.length()) {
                    char sep = rest.charAt(pos);
                    if (sep == ')') {
                        grouped = false;
                        pos++;
                    } else if (sep == ',') pos++;
                    else if (Character.isDigit(sep)) throw invalid();
                }
            }
            if (grouped) throw invalid();
        }

        private void apply(String token, boolean grouped) {
            boolean remove = token.startsWith("omit") || token.startsWith("no");
            boolean add = token.startsWith("add");
            int pos = remove ? (token.startsWith("no") ? 2 : 4) : add ? 3 : 0;
            int delta = switch (token.charAt(pos)) {
                case '#', '+' -> 1;
                case 'b', '-' -> -1;
                default -> 0;
            };
            if (delta != 0) pos++;
            if (pos == 0 && !grouped) throw invalid();
            int degree = Integer.parseInt(token.substring(pos));
            if (remove) {
                if (delta != 0 || tones.remove(degree) == null) throw invalid();
            } else {
                if (!add && delta != 0 && altered.add(degree)) tones.remove(degree);
                put(degree, delta);
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(text("Check the chord symbol. Try B7, F#m7, G7(b9,#11) or C/E.",
                "코드 기호를 확인하세요. B7, F#m7, G7(b9,#11), C/E처럼 입력하세요.",
                "コード記号を確認してください。B7、F#m7、G7(b9,#11)、C/E などを入力できます。"));
    }

    private static IllegalArgumentException badIntervals() {
        return new IllegalArgumentException(text("Enter 2 to 12 ascending semitone offsets from 0 to 36, starting with 0. Try C[0,4,7].",
                "0부터 시작해 36까지 반음 간격을 2~12개 오름차순으로 입력하세요. C[0,4,7]처럼 입력할 수 있습니다.",
                "0から36までの半音数を0から昇順に2～12個入力してください。例 C[0,4,7]"));
    }
}
