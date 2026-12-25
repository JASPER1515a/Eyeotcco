package jp.fourthline.mmlTools;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import jp.fourthline.mmlTools.core.MMLTokenizer;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.ParserWarn3ML;

/** Lossless, export-only alternatives. Never changes an editor's notation metadata. */
public final class MobileExportOptimizer {
    private MobileExportOptimizer() {}

    static final Set<String> MOBILE_LENGTHS = Set.of(
            "1", "1.", "2", "2.", "4", "4.", "8", "8.", "16", "16.",
            "32", "32.", "64", "64.", "6", "12", "24", "48");

    public static boolean hasNotationTies(List<MMLEventList> parts) {
        return parts.stream().flatMap(p -> p.getMMLNoteEventList().stream())
                .anyMatch(MMLNoteEvent::hasPreservedTieOffsets);
    }

    /** Raw copy: clone() on an entire event list can normalize editable links. */
    public static MMLEventList copyPart(MMLEventList source, boolean compact) {
        MMLEventList copy = new MMLEventList("");
        for (MMLNoteEvent original : source.getMMLNoteEventList()) {
            MMLNoteEvent note = original.clone();
            if (compact && note.hasPreservedTieOffsets()) {
                MMLNoteEvent notation = new MMLNoteEvent(note.getNote(), note.getTick(),
                        note.getTickOffset(), note.getVelocity());
                notation.setTieToNext(note.isTieToNext());
                note.restoreTieNotationFrom(notation);
            }
            copy.getMMLNoteEventList().add(note);
        }
        List<MMLTempoEvent> tempos = new ArrayList<>();
        for (MMLTempoEvent tempo : source.getGlobalTempoList()) tempos.add(tempo.clone());
        copy.setGlobalTempoList(tempos);
        return copy;
    }

    public static List<MMLEventList> copyParts(List<MMLEventList> source, boolean compact) {
        return source.stream().map(part -> copyPart(part, compact)).toList();
    }

    public static boolean sameNotes(MMLEventList expected, MMLEventList actual, boolean includeSilent) {
        List<MMLNoteEvent> before = expected.getMMLNoteEventList().stream()
                .filter(n -> includeSilent || n.getVelocity() > 0).toList();
        List<MMLNoteEvent> after = actual.getMMLNoteEventList().stream()
                .filter(n -> includeSilent || n.getVelocity() > 0).toList();
        if (before.size() != after.size()) return false;
        for (int i = 0; i < before.size(); i++) {
            MMLNoteEvent a = before.get(i), b = after.get(i);
            if (a.getNote() != b.getNote() || a.getTickOffset() != b.getTickOffset()
                    || a.getTick() != b.getTick() || a.getVelocity() != b.getVelocity()
                    || a.isTieToNext() != b.isTieToNext()
                    || !Objects.equals(a.getTuningBase(), b.getTuningBase())) return false;
        }
        return true;
    }

    /** Exact part-local tempo assignment, including redundant events. */
    public static boolean sameTempoEvents(List<MMLTempoEvent> before, List<MMLTempoEvent> after) {
        if (before.size() != after.size()) return false;
        List<MMLTempoEvent> a = new ArrayList<>(before), b = new ArrayList<>(after);
        a.sort(Comparator.comparingInt(MMLTempoEvent::getTickOffset));
        b.sort(Comparator.comparingInt(MMLTempoEvent::getTickOffset));
        for (int i = 0; i < a.size(); i++) if (a.get(i).getTickOffset() != b.get(i).getTickOffset()
                || a.get(i).getTempo() != b.get(i).getTempo()) return false;
        return true;
    }

    public static boolean usesMobileLengths(String mml) {
        MMLTokenizer tokens = new MMLTokenizer(mml);
        while (tokens.hasNext()) {
            String token = tokens.next();
            if (token.isEmpty()) continue;
            char command = Character.toLowerCase(token.charAt(0));
            if (command == 'l' && !MOBILE_LENGTHS.contains(token.substring(1))) return false;
            if ("abcdefgr".indexOf(command) >= 0) {
                String length = token.substring(1).replaceFirst("^[+-]", "");
                if (!length.isEmpty() && !length.equals(".") && !MOBILE_LENGTHS.contains(length)) return false;
            }
        }
        return true;
    }

    /** Optimize the exact final spelling, after tempo placement and any scorebook padding. */
    public static String compact(MMLEventList original, String baseline, boolean allowN) {
        if (baseline.isEmpty()) return baseline;
        try {
            boolean tuning = original.getMMLNoteEventList().stream().anyMatch(MMLNoteEvent::isTuningNote);
            String candidate = MobileLengthOptimizer.optimize(baseline, allowN, tuning);
            return chooseShorter(original, baseline, candidate);
        } catch (MMLException | ParserWarn3ML | RuntimeException ignored) {
            return baseline;
        }
    }

    /** Select only shorter candidates that preserve original notes and the baseline's clock. */
    public static String chooseShorter(MMLEventList original, String baseline, String candidate) {
        if (candidate == null || candidate.length() >= baseline.length()) return baseline;
        try {
            MMLEventList oldOutput = new MMLEventList(baseline), newOutput = new MMLEventList(candidate);
            if (sameNotes(original, oldOutput, false) && sameNotes(original, newOutput, false)
                    && sameNotes(oldOutput, newOutput, true)
                    && sameTempoEvents(oldOutput.getGlobalTempoList(), newOutput.getGlobalTempoList())
                    && new MelodyParser(baseline).getLength() == new MelodyParser(candidate).getLength()
                    && usesMobileLengths(candidate)) return candidate;
        } catch (MMLException | RuntimeException ignored) {
            // An optional optimization cannot prevent an otherwise valid export.
        }
        return baseline;
    }

    /** Verify the merged tempo clock rather than requiring every part to carry all tempos. */
    public static boolean sameGroupTempo(List<MMLEventList> source, List<MMLEventList> output) {
        int end = source.stream().flatMap(p -> p.getMMLNoteEventList().stream())
                .mapToInt(MMLNoteEvent::getEndTick).max().orElse(0);
        try { return timeline(source, end).equals(timeline(output, end)); }
        catch (IllegalArgumentException conflictingTempos) { return false; }
    }

    private static Map<Integer, Integer> timeline(List<MMLEventList> parts, int end) {
        TreeMap<Integer, Integer> events = new TreeMap<>();
        for (MMLEventList part : parts) for (MMLTempoEvent tempo : part.getGlobalTempoList()) {
            int tick = tempo.getTickOffset();
            if (tick >= end) continue;
            Integer old = events.putIfAbsent(tick, tempo.getTempo());
            if (old != null && old != tempo.getTempo()) throw new IllegalArgumentException("Conflicting tempo");
        }
        TreeMap<Integer, Integer> result = new TreeMap<>();
        int previous = 120;
        for (var event : events.entrySet()) if (event.getValue() != previous) {
            result.put(event.getKey(), event.getValue());
            previous = event.getValue();
        }
        return result;
    }
}
