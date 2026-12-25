package jp.fourthline.mmlTools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTokenizer;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.core.ParserWarn3ML;
import jp.fourthline.mmlTools.optimizer.OxLxOptimizer;

/**
 * An optional second spelling for an already rendered mobile part. Search the default
 * length, octave and splits together: committing to a split before choosing L can
 * force hundreds of redundant digits in short-note passages.
 */
final class MobileLengthOptimizer {
    private MobileLengthOptimizer() {}

    private static final int REST = Integer.MIN_VALUE;
    private static final String[] NAMES = {"c","c+","d","d+","e","f","f+","g","g+","a","a+","b"};
    private static final List<String> LENGTHS = MobileExportOptimizer.MOBILE_LENGTHS.stream().sorted().toList();
    private static final int COUNT = LENGTHS.size();
    private static final int STATES = COUNT * 9;
    private static final int[] PLAIN = LENGTHS.stream().mapToInt(s ->
            s.endsWith(".") ? LENGTHS.indexOf(s.substring(0, s.length() - 1)) : -1).toArray();
    private static final String[] SET_LENGTH = LENGTHS.stream().map(s -> "l" + s).toArray(String[]::new);
    private static final Map<Integer, List<int[]>> SPLITS = splits();
    private static final Map<Integer, Integer> SHORT_REST_DEFAULTS = shortRestDefaults();

    // With L64, r32r. and rrr. both last 6 + 6 + 9 ticks. L32 doubles these values.
    // Do not substitute fractional denominators such as r9: the game's timing can
    // differ from the integer ticks used by the editor.
    private static Map<Integer, Integer> shortRestDefaults() {
        var table = MMLTickTable.getInstance().getTable();
        Map<Integer, Integer> defaults = new HashMap<>();
        for (String length : List.of("64", "32")) {
            int ticks = 2 * table.get(length) + table.get(length + ".");
            defaults.put(ticks, LENGTHS.indexOf(length));
        }
        return defaults;
    }

    // A bounded, mobile-only vocabulary, independent of the PC optimizer's active table.
    private static Map<Integer, List<int[]>> splits() {
        Map<Integer, List<int[]>> result = new HashMap<>();
        var table = MMLTickTable.getInstance().getTable();
        int[] ticks = LENGTHS.stream().mapToInt(table::get).toArray();
        for (int i = 0; i < COUNT; i++)
            result.computeIfAbsent(ticks[i], k -> new ArrayList<>()).add(new int[]{i});
        for (int i = 0; i < COUNT; i++) for (int j = 0; j < COUNT; j++)
            result.computeIfAbsent(ticks[i] + ticks[j], k -> new ArrayList<>()).add(new int[]{i, j});
        for (int i = 0; i < COUNT; i++) for (int j = 0; j < COUNT; j++) for (int k = 0; k < COUNT; k++) {
            var list = result.computeIfAbsent(ticks[i] + ticks[j] + ticks[k], key -> new ArrayList<>());
            // Keep the compact rrr spelling (e.g. L64 r32.) as well as durations
            // that the mobile vocabulary can only represent with three symbols.
            if (list.isEmpty() || list.get(0).length == 3 || (i == j && j == k)) list.add(new int[]{i, j, k});
        }
        return result;
    }

    private record Span(String commands, int pitch, int ticks, boolean tied, boolean explicit) {}

    private static List<Span> read(String mml, boolean tuning) throws MMLException, ParserWarn3ML {
        List<Span> spans = new ArrayList<>();
        MelodyParser parser = new MelodyParser("");
        MMLTokenizer tokenizer = new MMLTokenizer(mml);
        StringBuilder commands = new StringBuilder();
        boolean tied = false, explicit = false;
        while (tokenizer.hasNext()) {
            String token = tokenizer.next();
            char ch = Character.toLowerCase(token.charAt(0));
            if (ch == 't' || ch == 'v') { commands.append(token); continue; }
            if (ch == '&') { tied = true; continue; }
            if (ch == 'o' && tied) explicit = true;
            int ticks = parser.noteGT(token);
            if (!MMLTokenizer.isNote(ch)) continue;
            int pitch = parser.getNoteNumber();
            int last = spans.size() - 1;
            // Do not cross a tempo, volume, articulation or tuning boundary.
            if (last >= 0 && commands.length() == 0 && !explicit && (pitch == REST || (tied && !tuning))) {
                Span prev = spans.get(last);
                if (prev.pitch == pitch && SPLITS.containsKey(prev.ticks + ticks)) {
                    spans.set(last, new Span(prev.commands, pitch, prev.ticks + ticks, prev.tied, prev.explicit));
                    tied = false;
                    continue;
                }
            }
            spans.add(new Span(commands.toString(), pitch, ticks, tied, explicit));
            commands.setLength(0);
            tied = explicit = false;
        }
        if (tied || commands.length() != 0) throw new IllegalArgumentException("Trailing commands");
        return spans;
    }

    // Each state keeps a back pointer, not a copy of the whole score.
    private record Path(Path previous, int size, String text) {}
    private static final class Choices {
        final Path[] paths = new Path[STATES];
        final int[] active = new int[STATES];
        int count;
        Path best;

        void offer(int state, Path from, String commands, String octave, String join, String note, String suffix) {
            int size = from.size + commands.length() + octave.length() + join.length() + note.length() + suffix.length();
            if (paths[state] != null && paths[state].size <= size) return;
            if (paths[state] == null) active[count++] = state;
            Path path = new Path(from, size, commands + octave + join + note + suffix);
            paths[state] = path;
            if (best == null || size < best.size) best = path;
        }
    }

    private static void emit(Choices next, Path path, int octave, int def, int len,
            String commands, String move, String join, String name, boolean numeric) {
        String length = LENGTHS.get(len);
        int base = octave * COUNT;
        if (!numeric || def == len) {
            String suffix = def == len ? "" : def == PLAIN[len] ? "." : length;
            next.offer(base + def, path, commands, move, join, name, suffix);
        }
        // A change to L need only occur at the first note that actually uses it.
        if (def != len) next.offer(base + len, path, commands.concat(SET_LENGTH[len]), move, join, name, "");
        int plain = PLAIN[len];
        if (!numeric && plain >= 0 && plain != def) {
            next.offer(base + plain, path, commands.concat(SET_LENGTH[plain]), move, join, name, ".");
        }
    }

    private static void step(Choices prev, Choices next, Span span, int len, boolean first, boolean allowN) {
        int pitch = span.pitch;
        String commands = first ? span.commands : "";
        String join = (first ? span.tied : pitch != REST) ? "&" : "";
        boolean explicit = first && span.explicit;
        for (int i = 0; i < prev.count; i++) {
            int state = prev.active[i], oct = state / COUNT, def = state % COUNT;
            Path p = prev.paths[state];
            // From the shortest prefix, O and L can restore any state for this cost.
            if (p.size > prev.best.size + 3 + LENGTHS.get(def).length()) continue;
            if (pitch == REST) {
                emit(next, p, oct, def, len, commands, "", "", "r", false);
                continue;
            }
            int target = Math.max(0, pitch / 12);
            String name = pitch == -1 ? "c-" : NAMES[pitch % 12];
            String move = explicit ? "" : OxLxOptimizer.getOctaveString(oct, target);
            emit(next, p, target, def, len, commands, move, explicit ? "&o" + target : join, name, false);
            if (!explicit && ((pitch % 12 == 0 && target > 0) || (pitch % 12 == 11 && target < 8))) {
                int alt = target + (pitch % 12 == 0 ? -1 : 1);
                emit(next, p, alt, def, len, commands, OxLxOptimizer.getOctaveString(oct, alt), join,
                        alt < target ? "b+" : "c-", false);
            }
            if (allowN && !explicit && pitch >= 0 && pitch <= 96 && oct != target)
                emit(next, p, oct, def, len, commands, "", join, "n" + pitch, true);
        }
    }

    // Offer a single spelling for the entire rest, keeping the existing candidates
    // for notes and ties. Charge any change of L to the path that uses it.
    private static void offerShortRest(Choices current, Choices next, Span span) {
        Integer length = SHORT_REST_DEFAULTS.get(span.ticks);
        if (length == null) return;
        for (int i = 0; i < current.count; i++) {
            int state = current.active[i];
            int target = state - state % COUNT + length;
            String change = state == target ? "" : SET_LENGTH[length];
            next.offer(target, current.paths[state], span.commands, change, "", "rrr.", "");
        }
    }

    static String optimize(String code, boolean allowN, boolean tuning) throws MMLException, ParserWarn3ML {
        Choices current = new Choices();
        current.offer(4 * COUNT + LENGTHS.indexOf("4"), new Path(null, 0, ""), "", "", "", "", "");
        for (Span span : read(code, tuning)) {
            Choices next = new Choices();
            var variants = SPLITS.get(span.ticks);
            if (variants == null) return code;
            for (int[] split : variants) {
                if (split.length > 1 && span.pitch != REST && tuning) break;
                if (split.length == 3 && span.pitch != REST && variants.get(0).length == 1) continue;
                Choices path = current;
                for (int i = 0; i < split.length; i++) {
                    Choices dest = (i == split.length - 1) ? next : new Choices();
                    step(path, dest, span, split[i], i == 0, allowN);
                    path = dest;
                }
            }
            if (span.pitch == REST && !span.tied) offerShortRest(current, next, span);
            current = next;
        }
        Path end = current.best;
        if (end.size >= code.length()) return code;
        char[] result = new char[end.size];
        for (Path p = end; p.previous != null; p = p.previous)
            p.text.getChars(0, p.text.length(), result, p.previous.size);
        return new String(result);
    }
}
