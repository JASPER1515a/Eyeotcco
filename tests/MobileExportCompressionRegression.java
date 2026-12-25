import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import jp.fourthline.mabiicco.tie.ScorebookSplitter;
import jp.fourthline.mmlTools.MMLBuilder;
import jp.fourthline.mmlTools.MMLConverter;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.MobileExportOptimizer;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.optimizer.MMLStringOptimizer;

/** Semantic regressions for the detached, lossless mobile export alternative. */
public final class MobileExportCompressionRegression {
    private static int assertions;
    private static void check(boolean ok, String message) {
        assertions++;
        if (!ok) throw new AssertionError(message);
    }

    private static List<MMLEventList> parts(String source) {
        return new MMLTrack().setMML(source).getMMLEventList().stream().filter(p -> !p.isEmpty()).toList();
    }

    private static List<String> codes(String mml) {
        check(mml != null && mml.startsWith("MML@") && mml.endsWith(";"), "Valid MML wrapper");
        return Arrays.asList(mml.substring(4, mml.length() - 1).split(",", -1));
    }

    private static String signature(List<MMLEventList> parts) {
        StringBuilder result = new StringBuilder();
        for (MMLEventList part : parts) {
            result.append("PART");
            for (MMLNoteEvent note : part.getMMLNoteEventList()) result.append(note).append(':')
                    .append(note.isTieToNext()).append(':').append(note.getPreservedTieOffsets())
                    .append(':').append(note.getTuningBase()).append(';');
            result.append(part.getGlobalTempoList());
        }
        return result.toString();
    }

    /** The pre-update generation path, retained here only to measure the no-growth guarantee. */
    private static List<String> baseline(List<MMLEventList> original, boolean allowN) throws Exception {
        List<MMLEventList> copies = MobileExportOptimizer.copyParts(original, false);
        List<String> result = new ArrayList<>();
        try (var scope = MMLTickTable.getInstance().useThreadTable(MMLTickTable.Switch.MB)) {
            List<MMLTempoEvent> tempos = new ArrayList<>(copies.get(0).getGlobalTempoList());
            for (int i = 0; i < copies.size(); i++) {
                List<MMLEventList> related = new ArrayList<>();
                for (int j = 1; j < copies.size(); j++) related.add(copies.get((i + j) % copies.size()));
                String raw = MMLBuilder.create(copies.get(i), 0, MMLBuilder.INIT_OCT)
                        .setNoTempoVZeroCombine().toMMLStringMusicQ(tempos, related);
                result.add(new MMLStringOptimizer(raw).setDisableNopt(!allowN).optimizeGen2());
            }
        }
        return result;
    }

    private static List<String> convert(List<MMLEventList> original, boolean allowN) throws Exception {
        MMLConverter converter = new MMLConverter(MMLTickTable.Switch.MB);
        converter.setOption(allowN);
        return codes(converter.convertMML(original));
    }

    private static void roundTrip(String source, boolean allowN) throws Exception {
        List<MMLEventList> original = parts(source);
        String before = signature(original);
        List<String> oldCodes = baseline(original, allowN), actual = convert(original, allowN);
        check(oldCodes.size() == actual.size(), "Part count preserved: " + source);
        List<MMLEventList> output = new ArrayList<>();
        for (int i = 0; i < actual.size(); i++) {
            MMLEventList parsed = new MMLEventList(actual.get(i));
            MMLEventList oldParsed = new MMLEventList(oldCodes.get(i));
            check(actual.get(i).length() <= oldCodes.get(i).length(), "No part gets longer: " + source);
            check(MobileExportOptimizer.sameNotes(original.get(i), parsed, false), "Audible notes/slurs/tuning preserved: " + source);
            check(MobileExportOptimizer.sameNotes(oldParsed, parsed, true), "Silent tempo carrier notes preserved: " + source);
            check(MobileExportOptimizer.sameTempoEvents(oldParsed.getGlobalTempoList(), parsed.getGlobalTempoList()),
                    "Tempo assignment preserved in each output part: " + source);
            check(MobileExportOptimizer.usesMobileLengths(actual.get(i)), "Only mobile note lengths: " + source);
            output.add(parsed);
        }
        check(MobileExportOptimizer.sameGroupTempo(original, output), "Merged source tempo clock preserved: " + source);
        check(before.equals(signature(original)), "Source editable notation was not changed: " + source);
    }

    private static void fallbackAndInvalidCandidates() throws Exception {
        List<MMLEventList> original = parts("MML@c24&c64.&c64&c16d4,,;");
        check(original.get(0).getMMLNoteEventList().get(0).getTick() == 55, "Regression really contains 55 ticks");
        boolean compactFailed = false;
        try { baseline(MobileExportOptimizer.copyParts(original, true), true); }
        catch (MMLExceptionList expected) { compactFailed = true; }
        check(compactFailed, "The optional 55-tick regeneration fails");
        check(convert(original, true).equals(baseline(original, true)), "55-tick fallback keeps the valid baseline");

        MMLEventList note = new MMLEventList("t120c4&c4d4");
        String old = "t120c4&c4d4";
        check(MobileExportOptimizer.chooseShorter(note, old, "c2d").equals(old), "Reject lost part-local explicit tempo");
        check(MobileExportOptimizer.chooseShorter(note, old, "t120c2e").equals(old), "Reject changed pitch");
        check(MobileExportOptimizer.chooseShorter(note, old, null).equals(old), "Null candidate keeps baseline");
        check(MobileExportOptimizer.chooseShorter(note, old, old + "v8").equals(old), "Longer candidate keeps baseline");
        MMLEventList silent = new MMLEventList("v0c4v8d4&d4");
        check(MobileExportOptimizer.chooseShorter(silent, "v0c4v8d4&d4", "rd2").equals("v0c4v8d4&d4"),
                "Reject changed silent tempo carrier note");

        MMLEventList broken = new MMLEventList("");
        broken.getMMLNoteEventList().add(new MMLNoteEvent(48, 5, 0, 8));
        try { convert(List.of(broken), true); throw new AssertionError("Invalid duration should fail"); }
        catch (MMLExceptionList expected) {
            check(expected.getErr().get(0).getRelationPart() == broken, "Baseline error identifies the caller's part");
        }
    }

    private static void scorebook() throws Exception {
        for (String source : List.of("MML@c4&c4d4,,;", "MML@c4&o4c4d4,,;", "MML@c8&c8&d8&d8e4,,;",
                "MML@t120c4&t150c4v5d4,,;", "MML@l64c&c&c&cd4,,;", "MML@c24&c64.&c64&c16d4,,;")) {
            MMLTrack track = new MMLTrack().setMML(source);
            MMLScore score = new MMLScore();
            score.addTrack(track);
            MMLEventList original = track.getMMLEventAtIndex(0);
            String before = signature(List.of(original));
            var groups = List.of(List.of(new ScorebookSplitter.SourcePart(0, 0, "Melody", original)));
            var result = ScorebookSplitter.splitGroupedAtCuts(score, groups, ScorebookSplitter.Options.defaults(), List.of());
            check(result.success(), "Scorebook export succeeds: " + source + " " + result.errors() + result.problems());
            check(result.pages().size() == 1, "Single page export");
            String code = result.pages().get(0).partMml().get(0);
            check(MobileExportOptimizer.sameNotes(original, new MMLEventList(code), false), "Scorebook retains notes, real ties and tuning");
            check(code.length() <= 2400, "Scorebook part limit enforced");
            var counts = ScorebookSplitter.countGroupedAtCuts(score, groups, ScorebookSplitter.Options.defaults(), List.of());
            check(counts.size() == 1 && counts.get(0).partCharacters().equals(List.of(code.length())), "Scorebook count equals actual output");
            check(before.equals(signature(List.of(original))), "Scorebook never modifies original notation");
            if (source.equals("MML@c4&c4d4,,;")) check(code.contains("c2d") && !code.contains("&"), "Scorebook uses compact note representation: " + code);
        }
        check(ScorebookSplitter.Options.defaults().allowNopt(), "New scorebook defaults allow N optimization");
    }

    private static void shortLengths() throws Exception {
        // Repeated short rests can save one character each at L64 or L32.
        // Both the N-enabled and the literal-note paths must use the same optimization.
        for (boolean n : List.of(false, true)) {
            for (String body : List.of("l64" + "cdr32".repeat(128), "l32" + "efr16".repeat(128))) {
                var source = parts("MML@" + body + ",,;");
                String old = baseline(source, n).get(0);
                String next = convert(source, n).get(0);
                check(old.length() - next.length() >= 120, "Short rests save more than 100 characters");
                check(!next.contains("n") || n, "Respect N option");
                check(MobileExportOptimizer.sameNotes(source.get(0), new MMLEventList(next), true), "Short rest timing");
                check(MobileExportOptimizer.usesMobileLengths(next), "Only supported lengths");
            }
            // 42 ticks must use legal lengths in mobile output. R9 drifts in the game.
            var mixed = parts("MML@t86l64" + "cdefg16.&gab".repeat(40) + ",,;");
            String code = convert(mixed, n).get(0);
            check(code.length() <= baseline(mixed, n).get(0).length(), "64th tied durations do not grow");
            check(MobileExportOptimizer.sameNotes(mixed.get(0), new MMLEventList(code), true), "42-tick notes preserved");
            check(MobileExportOptimizer.usesMobileLengths(code), "42 ticks use mobile notation");
            roundTrip("MML@t86l64c&c&c&cv3defr32gr32a&o4al32r16c&d,,;", n);
            roundTrip("MML@l64e&f&g&av2b>cl32r16<v0dt145v6e,,;", n);
        }
        String padded = "l64" + "cdr32".repeat(20) + "r1.";
        String shorter = MobileExportOptimizer.compact(new MMLEventList(padded), padded, true);
        check(shorter.length() < padded.length() && new MelodyParser(padded).getLength() == new MelodyParser(shorter).getLength(),
                "Final scorebook padding is preserved");
        check(MobileExportOptimizer.chooseShorter(new MMLEventList("c"), "cr4", "c").equals("cr4"), "Reject missing final rest");
    }

    private static void dottedRestRuns() throws Exception {
        // At L64, R32R. is 12 + 9 ticks and RRR. is 6 + 6 + 9. L32 doubles those values.
        // The final note makes even the last gap observable after the exported part is parsed.
        for (int length : List.of(64, 32)) {
            String prefix = "t120l" + length;
            String gap = "r" + (length / 2) + "r.";
            String body = prefix + ("cccc" + gap).repeat(128) + "c";
            var input = parts("MML@" + body + ",,;");
            String before = signature(input);
            for (boolean allowN : List.of(false, true)) {
                String code = convert(input, allowN).get(0);
                check(code.length() <= body.length() - 128, "L" + length + " saves one character per dotted rest group");
                check(MobileExportOptimizer.usesMobileLengths(code) && !code.contains("[") && !code.contains("]"),
                        "No fractional approximations or repeat brackets");
                var output = new MMLEventList(code);
                check(MobileExportOptimizer.sameNotes(input.get(0), output, true), "Preserve every onset after a dotted rest");
                check(MobileExportOptimizer.sameTempoEvents(input.get(0).getGlobalTempoList(), output.getGlobalTempoList()),
                        "Preserve tempo on repeated dotted rests");
                check(before.equals(signature(input)), "Dotted rest export leaves the input unchanged");
            }
            // The editor rounds these lengths to equal ticks, but the game can accumulate a delay.
            String exact = prefix + "c" + gap + "d";
            String approximate = prefix + "cr" + (length == 64 ? 18 : 9) + "d";
            check(MobileExportOptimizer.chooseShorter(new MMLEventList(exact), exact, approximate).equals(exact),
                    "Reject inexact fractional rest " + approximate);
        }
        roundTrip("MML@t90l64ccccr32r.ccccr32t150r.v5dl32eeeer16r.f,,;", true);
    }

    private static void threadIsolation() throws Exception {
        MMLTickTable table = MMLTickTable.getInstance();
        MMLTickTable.Switch previous = table.getTableInvSwitch();
        table.tableInvSwitch(MMLTickTable.Switch.FULL);
        try {
            try (var mb = table.useThreadTable(MMLTickTable.Switch.MB)) {
                check(table.effectiveTable() == MMLTickTable.Switch.MB, "Scoped mobile vocabulary");
                try (var full = table.useThreadTable(MMLTickTable.Switch.FULL)) {
                    check(table.effectiveTable() == MMLTickTable.Switch.FULL, "Nested full vocabulary");
                }
                check(table.effectiveTable() == MMLTickTable.Switch.MB, "Mobile vocabulary restored");
            }
            check(table.effectiveTable() == MMLTickTable.Switch.FULL, "Global vocabulary restored");
            CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                try { roundTrip("MML@c4&c4d4,,;", true); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            future.join();
            check(table.getTableInvSwitch() == MMLTickTable.Switch.FULL, "Background export leaves global duration table unchanged");
            // 7 ticks is legal in FULL but not in the mobile table; no thread scope may leak.
            check(!new MMLTicks("c", 7).toMMLText().isEmpty(), "Full duration generation still works after mobile export");
        } finally { table.tableInvSwitch(previous); }
    }

    public static void main(String[] args) throws Exception {
        List<String> cases = List.of("MML@c4&c4d4,,;", "MML@c4&o4c4d4,,;", "MML@c4&d4&e4,,;",
                "MML@c8&c8&d8&d8e4,,;", "MML@t120c4&t150c4d4,,;", "MML@t120c4&t150o4c4d4,,;",
                "MML@t120c4&t150d4e4,,;", "MML@v8c4&v4c4d4,,;", "MML@v8c4&v4d4e4,,;",
                "MML@l8n48&n48n50,,;", "MML@l8n48&o4n48n50,,;", "MML@l4o4b&o5c&o4b,,;",
                "MML@c8r8r8c8,,;", "MML@l64c&c&c&cd4,,;", "MML@l12c&c&c&cd4,,;",
                "MML@l32c&c&c&c&cd4,,;", "MML@t120l64c&c&t150c&cd4,,;", "MML@c24&c64.&c64&c16d4,,;",
                "MML@l12c3&c6d3&d6e,,;", "MML@v0c4v8d4&d4e4,,;", "MML@t120c2&t150c2d4,r2e2f4,;",
                "MML@t120c2&t150c2d4,r2e2&f4,g4&g4r2a4;", "MML@o3b+4&o4c4c-4&<b4,,;",
                "MML@c1&c1&c1&c1&c1&c1&c1&c1d4,,;");
        for (boolean allowN : List.of(false, true)) for (String source : cases) roundTrip(source, allowN);
        check(convert(parts("MML@c4&c4d4,,;"), true).equals(List.of("c2d")), "Ordinary notation tie compresses to c2");
        fallbackAndInvalidCandidates();
        shortLengths();
        dottedRestRuns();
        scorebook();
        threadIsolation();
        System.out.println("PASS MobileExportCompressionRegression: " + assertions + " assertions");
    }
}
