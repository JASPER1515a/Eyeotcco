package jp.fourthline.mabiicco.tie;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import jp.fourthline.mmlTools.MMLBuilder;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.optimizer.MMLStringOptimizer;

/** Synchronized, independently playable score pages. Never edits the supplied score. */
public final class ScorebookSplitter {
    private ScorebookSplitter() {}

    /** Snapshot immediately on the caller's thread, without clone() normalizing broken ties. */
    public static final class SourcePart {
        private final int trackIndex, partIndex;
        private final String label;
        private final MMLEventList events;
        private final List<Problem> problems;
        public SourcePart(int trackIndex, int partIndex, String label, MMLEventList events) {
            this.trackIndex = trackIndex;
            this.partIndex = partIndex;
            this.label = Objects.requireNonNullElse(label, "파트");
            this.problems = structuralProblems(trackIndex, partIndex, events);
            this.events = rawCopy(events);
        }
        public int trackIndex() { return trackIndex; }
        public int partIndex() { return partIndex; }
        public String label() { return label; }
        public boolean hasStructuralProblems() { return !problems.isEmpty(); }
        public MMLEventList events() { return rawCopy(events); }
    }

    public record Options(int charLimit, int maxPages, boolean allowNopt, boolean allowSustainSplit) {
        public Options {
            if (charLimit < 1 || charLimit > 2400) throw new IllegalArgumentException("파트당 글자 제한은 1~2400입니다.");
            if (maxPages < 1 || maxPages > 20) throw new IllegalArgumentException("악보집의 장수 제한은 1~20입니다.");
        }
        public static Options defaults() { return new Options(2400, 20, false, false); }
    }
    /** partIndex is the selected source slot; tick is absolute in the original score. */
    public record Warning(int partIndex, int tick, String message) {}
    /** Original score coordinates. Unknown positions are -1; an absent note uses Integer.MIN_VALUE.
     * The problem range and the note to select are separate (for example, a rest selects its next note).
     */
    public record Problem(int trackIndex, int partIndex, int startTick, int endTick,
            int noteTick, int note, String code, String message) {}
    public record Page(int index, int startTick, int endTick, List<String> partMml, List<Warning> warnings,
            List<Integer> bookPartCounts) {
        /** Compatibility constructor: the previous flat selection is grouped in sixes. */
        public Page(int index, int startTick, int endTick, List<String> partMml, List<Warning> warnings) {
            this(index, startTick, endTick, partMml, warnings, defaultBookCounts(partMml.size()));
        }
        public Page {
            partMml = List.copyOf(partMml); warnings = List.copyOf(warnings);
            bookPartCounts = checkedBookCounts(bookPartCounts, partMml.size());
        }
        public int maxCharacters() { return partMml.stream().mapToInt(String::length).max().orElse(0); }
        public int bookCount() { return bookPartCounts.size(); }
        public int partStart(int bookIndex) { return startOfBook(bookPartCounts, bookIndex); }
        public int partEnd(int bookIndex) { return partStart(bookIndex) + bookPartCounts.get(bookIndex); }
        public String mml(int bookIndex) {
            return "MML@" + String.join(",", partMml.subList(partStart(bookIndex), partEnd(bookIndex))) + ";";
        }
        public String mml() {
            if (bookCount() != 1) throw new IllegalStateException("다악보 동시 연주는 악보 번호를 지정해 출력하세요.");
            return mml(0);
        }
    }
    public record Result(List<Page> pages, List<String> errors, List<SourcePart> sources, List<Integer> bookPartCounts,
            List<Problem> problems) {
        /** Compatibility constructor for callers using the previous flat six-part grouping. */
        public Result(List<Page> pages, List<String> errors, List<SourcePart> sources) {
            this(pages, errors, sources, defaultBookCounts(sources.size()), List.of());
        }
        public Result(List<Page> pages, List<String> errors, List<SourcePart> sources, List<Integer> bookPartCounts) {
            this(pages, errors, sources, bookPartCounts, List.of());
        }
        public Result {
            pages = List.copyOf(pages); errors = List.copyOf(errors); sources = List.copyOf(sources);
            problems = List.copyOf(problems);
            bookPartCounts = checkedBookCounts(bookPartCounts, sources.size());
            for (Page page : pages) if (!page.bookPartCounts().equals(bookPartCounts))
                throw new IllegalArgumentException("장별 악보 배정이 결과의 파트 배정과 다릅니다.");
        }
        public int bookCount() { return bookPartCounts.size(); }
        public int partStart(int bookIndex) { return startOfBook(bookPartCounts, bookIndex); }
        public int partEnd(int bookIndex) { return partStart(bookIndex) + bookPartCounts.get(bookIndex); }
        public int bookIndexForPart(int globalPartIndex) {
            if (globalPartIndex < 0 || globalPartIndex >= sources.size()) throw new IndexOutOfBoundsException("파트 번호");
            for (int book = 0, end = 0; book < bookCount(); book++) {
                end += bookPartCounts.get(book);
                if (globalPartIndex < end) return book;
            }
            throw new AssertionError("파트 배정 불일치");
        }
        public int partIndexInBook(int globalPartIndex) {
            return globalPartIndex - partStart(bookIndexForPart(globalPartIndex));
        }
        public boolean success() { return errors.isEmpty() && problems.isEmpty() && !pages.isEmpty(); }
    }

    private static List<Integer> defaultBookCounts(int parts) {
        List<Integer> counts = new ArrayList<>();
        while (parts > 0) { int count = Math.min(parts, 6); counts.add(count); parts -= count; }
        return List.copyOf(counts);
    }
    private static List<Integer> checkedBookCounts(List<Integer> counts, int parts) {
        List<Integer> copied = List.copyOf(counts);
        int sum = 0;
        for (int count : copied) {
            if (count < 1 || count > 6) throw new IllegalArgumentException("각 악보에는 파트를 1~6개 배정해야 합니다.");
            sum += count;
        }
        if (sum != parts) throw new IllegalArgumentException("악보별 파트 수의 합계가 선택 파트 수와 다릅니다.");
        return copied;
    }
    private static int startOfBook(List<Integer> counts, int bookIndex) {
        if (bookIndex < 0 || bookIndex >= counts.size()) throw new IndexOutOfBoundsException("악보 번호");
        int start = 0;
        for (int i = 0; i < bookIndex; i++) start += counts.get(i);
        return start;
    }

    public static Result split(MMLScore score, List<SourcePart> selected, Options options) {
        return split(score, selected, options, () -> false);
    }

    public static Result split(MMLScore score, List<SourcePart> selected, Options options, BooleanSupplier cancelled) {
        List<SourcePart> sources = List.copyOf(selected);
        List<List<SourcePart>> groups = new ArrayList<>();
        for (int first = 0; first < sources.size(); first += 6)
            groups.add(sources.subList(first, Math.min(first + 6, sources.size())));
        return splitGrouped(score, groups, options, cancelled);
    }

    public static Result splitGrouped(MMLScore score, List<List<SourcePart>> groups, Options options) {
        return splitGrouped(score, groups, options, () -> false);
    }

    /** Actual score assignments, each with 1..6 parts. Sources are flattened in group order.
     * Every group shares the same cut plan; tempo can only be delegated within its own group.
     */
    public static Result splitGrouped(MMLScore score, List<List<SourcePart>> groups, Options options, BooleanSupplier cancelled) {
        return splitGroupedInternal(score, groups, options, null, cancelled);
    }

    /** Split only at the requested original-score positions. No automatic cuts are
     * added, removed or moved. The song start/end are implicit; an empty list asks
     * for one page. Input order is immaterial, but duplicate/outside cuts are errors.
     */
    public static Result splitGroupedAtCuts(MMLScore score, List<List<SourcePart>> groups, Options options,
            List<Integer> cutTicks) {
        return splitGroupedAtCuts(score, groups, options, cutTicks, () -> false);
    }

    public static Result splitGroupedAtCuts(MMLScore score, List<List<SourcePart>> groups, Options options,
            List<Integer> cutTicks, BooleanSupplier cancelled) {
        Objects.requireNonNull(cutTicks);
        return splitGroupedInternal(score, groups, options, new ArrayList<>(cutTicks), cancelled);
    }

    /** Exact optimized part-code lengths in flattened group order (without MML@/commas/semicolon).
     * Empty counts mean that this interval cannot be rendered; they never mean zero characters.
     * Counts may exceed the configured limit, so callers must compare each part separately.
     */
    public record SegmentCount(int index, int startTick, int endTick, List<Integer> partCharacters,
            List<Problem> problems) {
        public SegmentCount { partCharacters = List.copyOf(partCharacters); problems = List.copyOf(problems); }
    }

    public static List<SegmentCount> countGroupedAtCuts(MMLScore score, List<List<SourcePart>> groups,
            Options options, List<Integer> cutTicks) {
        return countGroupedAtCuts(score, groups, options, cutTicks, () -> false);
    }

    /** Read-only preview of the requested intervals. Uses the same rendering choices as export
     * when they fit, and retries without a size ceiling only to measure an oversized interval.
     * A bad interval does not hide valid neighbors. Cancellation propagates to the preview worker.
     */
    public static List<SegmentCount> countGroupedAtCuts(MMLScore score, List<List<SourcePart>> groups,
            Options options, List<Integer> cutTicks, BooleanSupplier cancelled) {
        Objects.requireNonNull(score); Objects.requireNonNull(options); Objects.requireNonNull(cancelled);
        Objects.requireNonNull(cutTicks);
        List<List<SourcePart>> copiedGroups = groups.stream().map(List::copyOf).toList();
        List<SourcePart> sources = copiedGroups.stream().flatMap(List::stream).toList();
        List<Problem> problems = new ArrayList<>();
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (copiedGroups.isEmpty() || copiedGroups.size() > MMLScore.MAX_TRACK
                || copiedGroups.stream().anyMatch(group -> group.isEmpty() || group.size() > 6)
                || sources.size() > MMLScore.MAX_TRACK * 3)
            problems.add(new Problem(-1, -1, -1, -1, -1, Integer.MIN_VALUE, "COUNT_ASSIGNMENT",
                    "각 악보의 파트 배정을 확인해 주세요. 악보마다 1~6파트가 필요합니다."));
        Set<Long> assigned = new HashSet<>();
        for (SourcePart part : sources) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (part.partIndex == 3) problems.add(problem(part, -1, -1, null, "SONG_PART", "노래 파트는 모바일 악보에서 제외하세요."));
            long identity = ((long)part.trackIndex << 32) | (part.partIndex & 0xffffffffL);
            if (!assigned.add(identity)) problems.add(problem(part, -1, -1, null, "DUPLICATE_PART", "같은 원본 파트가 여러 번 배정되었습니다. 악보 배정을 확인하세요."));
            problems.addAll(part.problems);
        }
        if (!problems.isEmpty()) return unknownCounts(sources, cutTicks, problems);
        synchronized (ScoreValidation.class) {
            MMLTickTable table = MMLTickTable.getInstance();
            try (var scope = table.useThreadTable(MMLTickTable.Switch.MB)) {
                return new Planner(score, sources, copiedGroups.stream().map(List::size).toList(), options, cancelled)
                        .countAtCuts(new ArrayList<>(cutTicks));
            } catch (CancellationException ex) { throw ex; }
            catch (RuntimeException ex) {
                return unknownCounts(sources, cutTicks, List.of(new Problem(-1, -1, -1, -1, -1, Integer.MIN_VALUE,
                        "COUNT_FAILED", "이 구간의 글자 수를 확인하지 못했습니다. 음표·박자·템포 설정을 확인해 주세요.")));
            }
        }
    }

    private static List<SegmentCount> unknownCounts(List<SourcePart> sources, List<Integer> requested, List<Problem> problems) {
        int total = sources.stream().flatMap(source -> source.events.getMMLNoteEventList().stream())
                .mapToInt(MMLNoteEvent::getEndTick).max().orElse(0);
        TreeSet<Integer> ends = new TreeSet<>();
        for (Integer tick : requested) if (tick != null && tick > 0 && tick < total) ends.add(tick);
        ends.add(Math.max(0, total));
        List<SegmentCount> counts = new ArrayList<>();
        int start = 0;
        for (int end : ends) { counts.add(new SegmentCount(counts.size() + 1, start, end, List.of(), problems)); start = end; }
        return List.copyOf(counts);
    }

    private static Result splitGroupedInternal(MMLScore score, List<List<SourcePart>> groups, Options options,
            List<Integer> cutTicks, BooleanSupplier cancelled) {
        Objects.requireNonNull(score); Objects.requireNonNull(options); Objects.requireNonNull(cancelled);
        List<List<SourcePart>> copiedGroups = groups.stream().map(List::copyOf).toList();
        List<SourcePart> sources = copiedGroups.stream().flatMap(List::stream).toList();
        if (copiedGroups.isEmpty() || copiedGroups.size() > MMLScore.MAX_TRACK)
            return failure(sources, "동시에 연주할 악보를 1~" + MMLScore.MAX_TRACK + "개 선택하세요.");
        for (int book = 0; book < copiedGroups.size(); book++) {
            int count = copiedGroups.get(book).size();
            if (count < 1 || count > 6) return failure(sources, "악보 " + (book + 1) + ": 파트를 1~6개 배정해야 합니다.");
        }
        List<Integer> bookPartCounts = copiedGroups.stream().map(List::size).toList();
        if (sources.size() > MMLScore.MAX_TRACK * 3)
            return failure(sources, bookPartCounts, "모바일 악기 파트의 지원 개수를 넘었습니다.");
        Set<Long> assigned = new HashSet<>();
        List<Problem> sourceProblems = new ArrayList<>();
        for (SourcePart part : sources) {
            if (part.partIndex == 3) sourceProblems.add(problem(part, -1, -1, null, "SONG_PART", "노래 파트는 모바일 악보에서 제외하세요."));
            long identity = ((long) part.trackIndex << 32) | (part.partIndex & 0xffffffffL);
            if (!assigned.add(identity)) sourceProblems.add(problem(part, -1, -1, null, "DUPLICATE_PART", "같은 원본 파트가 여러 번 배정되었습니다. 악보 배정을 확인하세요."));
            sourceProblems.addAll(part.problems);
        }
        if (!sourceProblems.isEmpty()) return failure(sources, bookPartCounts, sourceProblems);
        // Use the existing validation lock because the inverse duration table is global.
        synchronized (ScoreValidation.class) {
            MMLTickTable table = MMLTickTable.getInstance();
            MMLTickTable.Switch previous = table.getTableInvSwitch();
            try {
                table.tableInvSwitch(MMLTickTable.Switch.MB);
                Planner planner = new Planner(score, sources, bookPartCounts, options, cancelled);
                return cutTicks == null ? planner.run() : planner.runAtCuts(cutTicks);
            } catch (CancellationException ex) {
                return failure(sources, bookPartCounts, "악보집 분할을 취소했습니다.");
            } catch (RuntimeException ex) {
                return failure(sources, bookPartCounts, "악보집 분할을 완료하지 못했습니다. 원본 악보의 음표·박자·템포 설정을 확인한 뒤 다시 계산하세요.");
            } finally { table.tableInvSwitch(previous); }
        }
    }

    private static Result failure(List<SourcePart> sources, String error) {
        return failure(sources, defaultBookCounts(sources.size()), error);
    }
    private static Result failure(List<SourcePart> sources, List<Integer> counts, String error) {
        return new Result(List.of(), List.of(error), sources, counts,
                List.of(new Problem(-1, -1, -1, -1, -1, Integer.MIN_VALUE, "SPLIT_FAILED", error)));
    }
    private static Result failure(List<SourcePart> sources, List<Integer> counts, List<Problem> problems) {
        return new Result(List.of(), problems.stream().map(Problem::message).toList(), sources, counts, problems);
    }
    private static Problem problem(SourcePart source, int start, int end, MMLNoteEvent anchor, String code, String message) {
        return problem(source.trackIndex, source.partIndex, start, end, anchor, code, message);
    }
    private static Problem problem(int track, int part, int start, int end, MMLNoteEvent anchor, String code, String message) {
        boolean knownNote = anchor != null && anchor.getTickOffset() >= 0;
        return new Problem(track, part, start < 0 ? -1 : start, end < 0 ? -1 : end,
                knownNote ? anchor.getTickOffset() : -1, knownNote ? anchor.getNote() : Integer.MIN_VALUE, code, message);
    }
    private static MMLEventList rawCopy(MMLEventList source) {
        MMLEventList result = new MMLEventList("");
        if (source != null) {
            for (MMLNoteEvent note : source.getMMLNoteEventList()) if (note != null) result.getMMLNoteEventList().add(note.clone());
            for (MMLTempoEvent tempo : source.getGlobalTempoList()) if (tempo != null) result.getGlobalTempoList().add(tempo.clone());
        }
        return result;
    }
    private static List<Problem> structuralProblems(int track, int part, MMLEventList source) {
        List<Problem> problems = new ArrayList<>();
        if (source == null) return List.of(problem(track, part, -1, -1, null, "MISSING_PART", "파트 정보를 읽을 수 없습니다."));
        var notes = source.getMMLNoteEventList();
        int previousEnd = 0;
        for (int i = 0; i < notes.size(); i++) {
            MMLNoteEvent note = notes.get(i);
            if (note == null) { problems.add(problem(track, part, -1, -1, null, "MISSING_NOTE", "음표 정보를 읽을 수 없습니다.")); continue; }
            int start = note.getTickOffset(), end = Math.max(start, note.getEndTick());
            if (note.getTick() <= 0 || start < 0 || note.getEndTick() < start)
                problems.add(problem(track, part, start, end, note, "NOTE_DURATION", "음표의 시작 위치나 길이가 올바르지 않습니다. 음표 길이를 다시 지정하세요."));
            else if (start < previousEnd)
                problems.add(problem(track, part, start, Math.min(end, previousEnd), note, "NOTE_OVERLAP", "같은 파트의 앞 음표와 겹칩니다. 겹침을 정리하거나 다른 파트로 옮기세요."));
            if (note.getNote() < -1 || note.getNote() >= 108)
                problems.add(problem(track, part, start, end, note, "NOTE_PITCH", "모바일 악보로 표현할 수 없는 음높이입니다."));
            for (int tick : note.getPreservedTieOffsets()) if (tick <= 0 || tick >= note.getTick()) {
                problems.add(problem(track, part, start, end, note, "TIE_OFFSET", "음표 안의 이음줄 위치가 음표 길이를 벗어났습니다. 이음줄을 해제하고 다시 연결하세요."));
                break;
            }
            if (note.isTieToNext()) {
                MMLNoteEvent next = i + 1 < notes.size() ? notes.get(i + 1) : null;
                if (next == null || note.getEndTick() != next.getTickOffset() || !note.isTieTargetCompatible(next))
                    problems.add(problem(track, part, note.getEndTick(), note.getEndTick(), note, "TIE_BROKEN", "이어질 다음 음표가 없거나 맞닿지 않습니다. 이음줄을 해제하거나 연결할 음표를 확인하세요."));
            }
            previousEnd = note.getEndTick();
        }
        return List.copyOf(problems);
    }

    private static final class Planner {
        private final MMLScore score;
        private final List<SourcePart> sources;
        private final List<Integer> bookPartCounts;
        private final Options options;
        private final BooleanSupplier cancelled;
        private final List<MMLTempoEvent> tempos = new ArrayList<>();
        private final List<List<MMLNoteEvent>> audible = new ArrayList<>();
        private final TreeSet<Integer> barLines = new TreeSet<>();
        private final Set<Long> failedStates = new HashSet<>();
        // A page depends on its source interval, not on the DFS depth/page number.
        // Keep failed edges as well as successful pages across backtracking states.
        private static final int MAX_CACHED_FAILURES = 65_536;
        private static final int MAX_CACHED_PAGES = 256;
        private static final long MAX_CACHED_PAGE_CHARACTERS = 2_000_000;
        private final Map<Long, Boolean> failedPages = new LinkedHashMap<>(256, 0.75f, true) {
            private static final long serialVersionUID = 1L;
            @Override protected boolean removeEldestEntry(Map.Entry<Long, Boolean> entry) {
                return size() > MAX_CACHED_FAILURES;
            }
        };
        private final Map<Long, Page> renderedPages = new LinkedHashMap<>(32, 0.75f, true);
        private long cachedPageCharacters;
        private byte[] startFeasibility;
        private int total;
        private List<Problem> lastProblems = List.of();
        private int overLimitSlot = -1;
        private int renderCharLimit;
        Planner(MMLScore score, List<SourcePart> sources, List<Integer> bookPartCounts, Options options, BooleanSupplier cancelled) {
            this.score = score; this.sources = sources; this.options = options; this.cancelled = cancelled;
            this.bookPartCounts = bookPartCounts;
            this.renderCharLimit = options.charLimit();
            TreeMap<Integer, Integer> tempoMap = new TreeMap<>();
            for (MMLTempoEvent tempo : score.getTempoEventList()) {
                if (tempo == null || tempo.getTickOffset() < 0) throw new IllegalArgumentException("템포 위치가 잘못되었습니다.");
                Integer old = tempoMap.put(tempo.getTickOffset(), tempo.getTempo());
                if (old != null && old != tempo.getTempo()) throw new IllegalArgumentException("같은 위치에 서로 다른 템포가 있습니다.");
            }
            // Repeating the current tempo has no playback effect. Inserting it
            // inside a held note can nevertheless create an impossible tiny MML
            // fragment, so plan and render only actual tempo changes.
            int previousTempo = 120;
            for (var entry : tempoMap.entrySet()) {
                if (entry.getValue() != previousTempo) tempos.add(new MMLTempoEvent(entry.getValue(), entry.getKey()));
                previousTempo = entry.getValue();
            }
            for (SourcePart source : sources) {
                List<MMLNoteEvent> notes = source.events.getMMLNoteEventList();
                if (!notes.isEmpty()) total = Math.max(total, notes.get(notes.size() - 1).getEndTick());
                audible.add(notes.stream().filter(note -> note.getVelocity() > 0).toList());
            }
        }
        private void checkCancelled() {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }
        Result run() {
            checkCancelled();
            if (total <= 0) return failure(sources, bookPartCounts, "선택한 파트에 분할할 음표가 없습니다.");
            List<Problem> impossible = unsupportedMobileDurations();
            if (!impossible.isEmpty()) return failure(sources, bookPartCounts, impossible);
            List<Integer> cuts = candidates();
            startFeasibility = new byte[cuts.size()];
            List<Page> pages = new ArrayList<>();
            if (!plan(cuts, 0, pages)) {
                String message = "모든 파트가 글자 제한과 악보집당 " + options.maxPages()
                        + "장 제한을 지키는 " + (options.allowSustainSplit() ? "분할점을 찾지 못했습니다." : "안전한 공통 분할점을 찾지 못했습니다. 긴 음·이음줄이 계속되는 구간을 확인하거나 '긴 음·이음줄 분할 허용'을 선택하세요.");
                return lastProblems.isEmpty() ? failure(sources, bookPartCounts, message)
                        : new Result(List.of(), List.of(message), sources, bookPartCounts, lastProblems);
            }
            return new Result(pages, List.of(), sources, bookPartCounts);
        }

        Result runAtCuts(List<Integer> requested) {
            checkCancelled();
            if (total <= 0) return failure(sources, bookPartCounts, "선택한 파트에 자를 음표가 없습니다.");
            List<Problem> problems = new ArrayList<>();
            TreeSet<Integer> cuts = new TreeSet<>();
            for (Integer tick : requested) {
                checkCancelled();
                if (tick == null || tick <= 0 || tick >= total) {
                    int position = tick == null || tick < 0 ? -1 : tick;
                    problems.add(new Problem(-1, -1, position, position, -1, Integer.MIN_VALUE,
                            "MANUAL_CUT_RANGE", "자르기 위치는 곡의 시작과 끝 사이에 있어야 합니다. 시작과 끝은 자동으로 포함됩니다."));
                } else if (!cuts.add(tick)) {
                    problems.add(new Problem(-1, -1, tick, tick, -1, Integer.MIN_VALUE,
                            "MANUAL_CUT_DUPLICATE", "같은 자르기 위치가 두 번 지정되었습니다. 중복된 위치를 지우세요."));
                }
            }
            if (cuts.size() + 1 > options.maxPages()) problems.add(new Problem(-1, -1, -1, -1, -1, Integer.MIN_VALUE,
                    "MANUAL_PAGE_LIMIT", "지정한 자르기 위치대로 나누면 " + (cuts.size() + 1) + "장입니다. 악보집당 "
                            + options.maxPages() + "장 이내가 되도록 자르기 위치를 줄이세요."));
            if (!problems.isEmpty()) return failure(sources, bookPartCounts, problems);
            problems.addAll(unsupportedMobileDurations());
            if (!options.allowSustainSplit()) {
                for (int cut : cuts) for (int slot = 0; slot < sources.size(); slot++) {
                    checkCancelled();
                    SourcePart source = sources.get(slot);
                    for (MMLNoteEvent note : audible.get(slot)) {
                        checkCancelled();
                        if (note.getTickOffset() >= cut) break;
                        if (note.getEndTick() > cut || note.isTieToNext() && note.getEndTick() == cut) {
                            problems.add(problem(source, cut, cut, note, "MANUAL_CUT_SUSTAIN",
                                    "선택한 자르기 위치가 긴 음 또는 이음줄 도중입니다. 위치를 옮기거나 ‘긴 음·이음줄 도중 분할 허용’을 선택하세요. 허용하면 다음 장에서 다시 발음됩니다."));
                            break;
                        }
                    }
                }
            }
            if (!problems.isEmpty()) return failure(sources, bookPartCounts, problems);
            cuts.add(total);
            List<Page> pages = new ArrayList<>();
            int start = 0;
            for (int end : cuts) {
                checkCancelled();
                List<Problem> fragments = manualFragmentProblems(start, end);
                if (!fragments.isEmpty()) problems.addAll(fragments);
                else {
                    lastProblems = List.of(); overLimitSlot = -1;
                    Page page = render(pages.size() + 1, start, end);
                    if (page != null && page.maxCharacters() <= options.charLimit()) pages.add(page);
                    else {
                        if (!lastProblems.isEmpty()) problems.addAll(lastProblems);
                        if (overLimitSlot >= 0) {
                            SourcePart source = sources.get(overLimitSlot);
                            problems.add(problem(source, start, end, manualAnchor(source, start, end), "MANUAL_SEGMENT_LIMIT",
                                    "지정한 이 구간을 파트당 " + options.charLimit() + "자 안에 담지 못했습니다. 구간 안에 자르기 위치를 추가하거나 경계를 옮기세요. 자동으로 더 자르지는 않습니다."));
                        } else if (lastProblems.isEmpty()) {
                            problems.add(new Problem(-1, -1, start, end, -1, Integer.MIN_VALUE, "MANUAL_SEGMENT_RENDER",
                                    "지정한 구간을 음표·템포·이음줄을 유지한 채 변환하지 못했습니다. 구간의 시작 또는 끝 위치를 옮겨 다시 확인하세요."));
                        }
                    }
                }
                start = end;
            }
            return problems.isEmpty() ? new Result(pages, List.of(), sources, bookPartCounts)
                    : failure(sources, bookPartCounts, problems);
        }

        private List<SegmentCount> countAtCuts(List<Integer> requested) {
            checkCancelled();
            TreeSet<Integer> ends = new TreeSet<>();
            List<Problem> invalid = new ArrayList<>();
            if (total <= 0) invalid.add(new Problem(-1, -1, -1, -1, -1, Integer.MIN_VALUE,
                    "COUNT_EMPTY", "선택한 파트에 자를 음표가 없습니다."));
            for (Integer tick : requested) {
                checkCancelled();
                if (tick == null || tick <= 0 || tick >= total) {
                    int at = tick == null || tick < 0 ? -1 : tick;
                    invalid.add(new Problem(-1, -1, at, at, -1, Integer.MIN_VALUE, "MANUAL_CUT_RANGE",
                            "자르기 위치는 곡의 시작과 끝 사이에 있어야 합니다."));
                } else if (!ends.add(tick)) invalid.add(new Problem(-1, -1, tick, tick, -1, Integer.MIN_VALUE,
                        "MANUAL_CUT_DUPLICATE", "같은 자르기 위치가 두 번 지정되었습니다."));
            }
            if (!invalid.isEmpty()) return unknownCounts(sources, requested, invalid);
            ends.add(total);
            List<Problem> originalProblems = unsupportedMobileDurations();
            List<SegmentCount> counts = new ArrayList<>();
            int start = 0;
            for (int end : ends) {
                checkCancelled();
                List<Problem> problems = new ArrayList<>();
                for (Problem problem : originalProblems) if (problem.startTick() < end && problem.endTick() > start)
                    problems.add(problem);
                if (problems.isEmpty()) problems.addAll(manualFragmentProblems(start, end));
                if (!options.allowSustainSplit()) {
                    if (start > 0) problems.addAll(sustainProblemsAt(start));
                    if (end < total) problems.addAll(sustainProblemsAt(end));
                }
                Page page = null;
                if (problems.isEmpty()) {
                    try {
                        lastProblems = List.of(); overLimitSlot = -1;
                        renderCharLimit = options.charLimit();
                        page = render(counts.size() + 1, start, end);
                        if (page == null) {
                            // Keep successful export's exact code choice. Only a failed interval
                            // gets this second pass, to expose its real over-limit length.
                            checkCancelled();
                            lastProblems = List.of(); overLimitSlot = -1;
                            renderCharLimit = Integer.MAX_VALUE;
                            page = render(counts.size() + 1, start, end);
                        }
                        if (page == null) problems.addAll(lastProblems.isEmpty()
                                ? List.of(new Problem(-1, -1, start, end, -1, Integer.MIN_VALUE, "MANUAL_SEGMENT_RENDER",
                                        "이 구간을 음표·템포·이음줄을 유지한 채 변환하지 못해 글자 수를 확인할 수 없습니다."))
                                : lastProblems);
                    } catch (CancellationException ex) { throw ex; }
                    catch (RuntimeException ex) {
                        problems.add(new Problem(-1, -1, start, end, -1, Integer.MIN_VALUE, "COUNT_FAILED",
                                "이 구간의 글자 수를 확인하지 못했습니다."));
                    } finally { renderCharLimit = options.charLimit(); }
                }
                counts.add(new SegmentCount(counts.size() + 1, start, end,
                        page == null ? List.of() : page.partMml().stream().map(String::length).toList(), problems));
                start = end;
            }
            return List.copyOf(counts);
        }

        private List<Problem> sustainProblemsAt(int cut) {
            List<Problem> problems = new ArrayList<>();
            for (int slot = 0; slot < sources.size(); slot++) {
                checkCancelled();
                for (MMLNoteEvent note : audible.get(slot)) {
                    checkCancelled();
                    if (note.getTickOffset() >= cut) break;
                    if (note.getEndTick() > cut || note.isTieToNext() && note.getEndTick() == cut) {
                        problems.add(problem(sources.get(slot), cut, cut, note, "MANUAL_CUT_SUSTAIN",
                                "긴 음 또는 이음줄 도중의 자르기 위치입니다. 위치를 옮기거나 중간 분할을 허용해 주세요."));
                        break;
                    }
                }
            }
            return problems;
        }

        private static MMLNoteEvent manualAnchor(SourcePart source, int start, int end) {
            MMLNoteEvent previous = null;
            for (MMLNoteEvent note : source.events.getMMLNoteEventList()) {
                if (note.getEndTick() > start) return note;
                previous = note;
            }
            return previous;
        }

        /** Diagnose newly created tiny fragments at the selected cut itself,
         * without suggesting that a valid original note is broken. */
        private List<Problem> manualFragmentProblems(int start, int end) {
            List<Problem> problems = new ArrayList<>();
            for (int slot = 0; slot < sources.size(); slot++) {
                checkCancelled();
                SourcePart source = sources.get(slot);
                int previousEnd = start;
                MMLNoteEvent last = null;
                for (MMLNoteEvent note : audible.get(slot)) {
                    checkCancelled();
                    if (note.getTickOffset() >= end) break;
                    if (note.getEndTick() <= start) continue;
                    int left = Math.max(start, note.getTickOffset()), right = Math.min(end, note.getEndTick());
                    checkMobileDuration(problems, source, "MANUAL_CUT_REST_LENGTH", previousEnd, left - previousEnd, note,
                            "선택한 자르기 위치 때문에 너무 짧은 쉼표가 생깁니다. 자르기 위치를 조금 옮기세요. 원본 음표의 오류는 아닙니다.");
                    checkMobileDuration(problems, source, "MANUAL_CUT_NOTE_LENGTH", left, right - left, note,
                            "선택한 자르기 위치에서 나뉜 음이 모바일에서 표현하기에 너무 짧습니다. 자르기 위치를 조금 옮기세요.");
                    previousEnd = right; last = note;
                }
                checkMobileDuration(problems, source, "MANUAL_CUT_TAIL_LENGTH", previousEnd, end - previousEnd,
                        last == null ? manualAnchor(source, start, end) : last,
                        "선택한 구간의 끝에 모바일에서 표현할 수 없는 짧은 쉼표가 생깁니다. 자르기 위치를 조금 옮기세요. 원본 음표의 오류는 아닙니다.");
            }
            return problems;
        }

        /** Necessary condition only, independent of greedy MMLTicks rendering.
         * The mobile vocabulary consists of sums of 6, 8 and 9 ticks. Every duration
         * 20..25 is representable; adding 6 proves every larger duration is too.
         * In particular 29 is legal even if a greedy/three-token renderer rejects it.
         */
        private static boolean mobileDurationPossible(int ticks) {
            return ticks == 0 || ticks == 6 || ticks == 8 || ticks == 9 || ticks == 12
                    || ticks == 14 || ticks == 15 || ticks == 16 || ticks == 17 || ticks == 18 || ticks >= 20;
        }
        private void checkMobileDuration(List<Problem> problems, SourcePart source, String code, int start, int duration,
                MMLNoteEvent anchor, String message) {
            if (!mobileDurationPossible(duration)) problems.add(problem(source, start, start + duration, anchor, code, message));
        }
        private List<Problem> unsupportedMobileDurations() {
            List<Problem> problems = new ArrayList<>();
            for (int slot = 0; slot < sources.size(); slot++) {
                SourcePart source = sources.get(slot);
                int previousEnd = 0;
                MMLNoteEvent lastNote = null;
                // Temporary mute has no export semantics. Zero-volume events may
                // become rests, so only audible onsets/ends are mandatory here.
                for (MMLNoteEvent note : audible.get(slot)) {
                    checkCancelled();
                    checkMobileDuration(problems, source, "MOBILE_REST_LENGTH", previousEnd, note.getTickOffset() - previousEnd, note,
                            "이 쉼표는 모바일 음길이로 정확히 표현할 수 없습니다. 뒤 음표의 시작 위치나 앞 음표의 끝 위치를 확인하세요.");
                    checkMobileDuration(problems, source, "MOBILE_NOTE_LENGTH", note.getTickOffset(), note.getTick(), note,
                            "이 음표의 길이를 모바일에서 정확히 표현할 수 없습니다. 음표 길이를 확인하세요.");
                    // These offsets only subdivide one held, same-pitch event. The
                    // original renderer can repair their notation without changing
                    // pitch, onset, duration, volume or external/manual connections.
                    // Reject only when retaining the number of '&' marks is impossible.
                    if (!note.getPreservedTieOffsets().isEmpty()
                            && (long) (note.getPreservedTieOffsets().size() + 1) * 6 > note.getTick())
                        problems.add(problem(source, note.getTickOffset(), note.getEndTick(), note, "MOBILE_TIE_LENGTH",
                                "이 음표는 이음줄 표기를 모두 유지하기에 너무 짧습니다. 음표 길이와 내부 이음줄을 확인하세요."));
                    previousEnd = note.getEndTick();
                    lastNote = note;
                }
                // All selected parts must reach the same final tick, including
                // silent parts and tails that contain zero-volume source events.
                checkMobileDuration(problems, source, "MOBILE_TAIL_LENGTH", previousEnd, total - previousEnd, lastNote,
                        "다른 파트와 끝을 맞추는 쉼표를 모바일에서 정확히 표현할 수 없습니다. 이 파트의 마지막 음표와 곡의 끝 위치를 확인하세요.");
            }
            return problems;
        }

        private boolean plan(List<Integer> cuts, int start, List<Page> pages) {
            checkCancelled();
            if (start == total) return true;
            int remaining = options.maxPages() - pages.size();
            if (remaining == 0 || (long) noteCount(start, total) > (long) remaining * options.charLimit()) return false;
            long state = ((long) start << 6) | remaining;
            if (failedStates.contains(state)) return false;
            Set<Integer> rejected = new HashSet<>();
            while (true) {
                Page page = choose(cuts, start, pages.size() + 1, rejected);
                if (page == null) break;
                pages.add(page);
                if (plan(cuts, page.endTick(), pages)) return true;
                pages.remove(pages.size() - 1);
                rejected.add(page.endTick());
            }
            failedStates.add(state);
            return false;
        }

        private List<Integer> candidates() {
            TreeSet<Integer> points = new TreeSet<>(); points.add(total);
            List<int[]> forbidden = new ArrayList<>();
            for (SourcePart part : sources) for (MMLNoteEvent note : part.events.getMMLNoteEventList()) {
                checkCancelled();
                if (note.getTickOffset() > 0) points.add(note.getTickOffset());
                points.add(note.getEndTick());
                if (!options.allowSustainSplit()) {
                    if (note.getTick() > 1) forbidden.add(new int[]{note.getTickOffset() + 1, note.getEndTick() - 1});
                    if (note.isTieToNext()) forbidden.add(new int[]{note.getEndTick(), note.getEndTick()});
                }
            }
            for (int tick = 0; tick < total;) {
                checkCancelled();
                int next = Measure.nextMeasure(score, tick, true);
                if (next <= tick) throw new IllegalArgumentException("박자표에서 다음 마디를 계산하지 못했습니다.");
                if (next < total) { points.add(next); barLines.add(next); }
                tick = next;
                if (points.size() > 500000) throw new IllegalArgumentException("곡의 길이가 지원 범위를 넘습니다. 별도 구간으로 나누세요.");
            }
            forbidden.sort(Comparator.comparingInt(a -> a[0]));
            List<int[]> merged = new ArrayList<>();
            for (int[] interval : forbidden) {
                if (merged.isEmpty() || merged.get(merged.size() - 1)[1] + 1L < interval[0]) merged.add(interval.clone());
                else merged.get(merged.size() - 1)[1] = Math.max(merged.get(merged.size() - 1)[1], interval[1]);
            }
            List<Integer> result = new ArrayList<>(); int interval = 0;
            for (int tick : points) {
                while (interval < merged.size() && merged.get(interval)[1] < tick) interval++;
                if (interval == merged.size() || merged.get(interval)[0] > tick) result.add(tick);
            }
            return result;
        }

        /** Packing is heuristic, but every accepted endpoint is independently rendered and verified.
         * Optimized lengths are not monotonic: failed probes never invalidate a known valid page.
         * When no probe fits, exhaust all candidates allowed by the per-note character lower bound.
         */
        private Page choose(List<Integer> cuts, int start, int pageNumber, Set<Integer> rejected) {
            int from = upperBound(cuts, start), upper = cuts.size() - 1;
            if (from > upper) return null;
            while (upper >= from && noteCount(start, cuts.get(upper)) > options.charLimit()) {
                int low = from, high = upper;
                while (low < high) {
                    int middle = (low + high + 1) >>> 1;
                    if (noteCount(start, cuts.get(middle)) <= options.charLimit()) low = middle; else high = middle - 1;
                }
                upper = noteCount(start, cuts.get(low)) <= options.charLimit() ? low : low - 1;
            }
            if (upper < from) return null;
            int target = from, budget = Math.max(1, options.charLimit() / 6);
            for (int low = from, high = upper; low <= high;) {
                int mid = (low + high) >>> 1;
                if (noteCount(start, cuts.get(mid)) <= budget) { target = mid; low = mid + 1; }
                else high = mid - 1;
            }
            Page best = attempt(rejected, cuts, start, target, pageNumber); int bestIndex = best == null ? from - 1 : target;
            int high = upper + 1;
            if (best != null) {
                while (bestIndex < upper) {
                    int next = Math.min(upper, bestIndex + Math.max(1, (bestIndex - from + 1) / 2));
                    Page probe = attempt(rejected, cuts, start, next, pageNumber);
                    if (probe == null) { high = next; break; }
                    best = probe; bestIndex = next;
                }
            } else high = target;
            int low = bestIndex;
            while (high - low > 1) {
                int next = (low + high) >>> 1;
                Page probe = attempt(rejected, cuts, start, next, pageNumber);
                if (probe != null) { best = probe; bestIndex = next; low = next; } else high = next;
            }
            if (best == null) {
                for (int i = from; i <= upper; i++) {
                    Page probe = attempt(rejected, cuts, start, i, pageNumber);
                    if (probe != null) { best = probe; bestIndex = i; break; }
                }
            }
            if (best != null && best.endTick() != total) {
                Integer bar = barLines.floor(best.endTick());
                if (bar != null && bar > start && bar - start >= (best.endTick() - start) * 0.85) {
                    int index = Collections.binarySearch(cuts, bar);
                    if (index >= from && index <= bestIndex) {
                        Page probe = attempt(rejected, cuts, start, index, pageNumber);
                        if (probe != null) best = probe;
                    }
                }
            }
            return best;
        }
        private static int upperBound(List<Integer> values, int tick) {
            int low = 0, high = values.size();
            while (low < high) { int mid = (low + high) >>> 1; if (values.get(mid) <= tick) low = mid + 1; else high = mid; }
            return low;
        }
        private int noteCount(int start, int end) {
            int max = 0;
            for (List<MMLNoteEvent> notes : audible) {
                int low = firstEndingAfter(notes, start), high = low;
                int right = notes.size();
                while (high < right) { int mid = (high + right) >>> 1; if (notes.get(mid).getTickOffset() < end) high = mid + 1; else right = mid; }
                max = Math.max(max, high - low);
            }
            return max;
        }
        private Page attempt(Set<Integer> rejected, List<Integer> cuts, int start, int index, int number) {
            checkCancelled();
            int end = cuts.get(index);
            if (rejected.contains(end)) return null;
            if (startFeasibility[index] == 0) startFeasibility[index] = (byte) (canStartAt(end) ? 1 : 2);
            if (startFeasibility[index] == 2) return null;
            long key = ((long) start << 32) | (end & 0xffffffffL);
            if (failedPages.get(key) != null) return null;
            Page cached = renderedPages.get(key);
            if (cached != null) return cached.index() == number ? cached
                    : new Page(number, start, end, cached.partMml(), cached.warnings(), bookPartCounts);
            Page page = render(number, start, end);
            if (page != null && page.maxCharacters() > options.charLimit()) page = null;
            if (page == null) failedPages.put(key, Boolean.TRUE);
            else {
                long characters = page.partMml().stream().mapToLong(String::length).sum();
                if (characters <= MAX_CACHED_PAGE_CHARACTERS) {
                    renderedPages.put(key, page);
                    cachedPageCharacters += characters;
                    var iterator = renderedPages.entrySet().iterator();
                    while (renderedPages.size() > MAX_CACHED_PAGES || cachedPageCharacters > MAX_CACHED_PAGE_CHARACTERS) {
                        Page old = iterator.next().getValue();
                        cachedPageCharacters -= old.partMml().stream().mapToLong(String::length).sum();
                        iterator.remove();
                    }
                }
            }
            return page;
        }

        /** A cut must not leave an unrepresentable leading rest or sustained fragment. */
        private boolean canStartAt(int start) {
            if (start == total) return true;
            for (SourcePart source : sources) {
                var notes = source.events.getMMLNoteEventList();
                int index = firstEndingAfter(notes, start);
                if (index == notes.size()) continue;
                var first = notes.get(index);
                int length = first.getTickOffset() > start ? first.getTickOffset() - start : first.getEndTick() - start;
                try { new MMLTicks("r", length, false).toMMLText(); }
                catch (MMLException ex) { return false; }
            }
            return true;
        }

        private Page render(int number, int start, int end) {
            List<String> outputs = new ArrayList<>(); List<Warning> warnings = new ArrayList<>();
            List<MMLEventList> crops = new ArrayList<>();
            int duration = end - start;
            int initialTempo = MMLTempoEvent.searchOnTick(tempos, start);
            List<MMLTempoEvent> pageTempos = new ArrayList<>(); pageTempos.add(new MMLTempoEvent(initialTempo, 0));
            for (MMLTempoEvent tempo : tempos) if (tempo.getTickOffset() > start && tempo.getTickOffset() < end)
                pageTempos.add(new MMLTempoEvent(tempo.getTempo(), tempo.getTickOffset() - start));
            // A virtual related voice supplies only the common end time. It is never emitted.
            // It spans interior tempo points so the builder cannot delegate a tempo to it.
            MMLEventList timing = new MMLEventList("");
            timing.getMMLNoteEventList().add(new MMLNoteEvent(48, duration, 0, 0));
            for (int slot = 0; slot < sources.size(); slot++) {
                checkCancelled();
                SourcePart source = sources.get(slot);
                MMLEventList crop = new MMLEventList("");
                var notes = source.events.getMMLNoteEventList();
                int first = firstEndingAfter(notes, start);
                for (int i = first; i < notes.size() && notes.get(i).getTickOffset() < end; i++) {
                    MMLNoteEvent note = notes.get(i);
                    int left = Math.max(start, note.getTickOffset()), right = Math.min(end, note.getEndTick());
                    if (right <= left) continue;
                    MMLNoteEvent copy = note.copyWithRange(left, right - left);
                    copy.setTickOffset(left - start);
                    if (right == end) copy.setTieToNext(false);
                    crop.getMMLNoteEventList().add(copy);
                    if (end < total && (note.getEndTick() > end || note.isTieToNext() && note.getEndTick() == end))
                        warnings.add(new Warning(slot, end, "긴 음 또는 이음줄을 여기서 나눕니다. 다음 장에서 새로 발음되며 게임의 장 전환 공백도 생깁니다."));
                }
                crops.add(crop);
            }
            for (int bookIndex = 0, first = 0; bookIndex < bookPartCounts.size(); first += bookPartCounts.get(bookIndex++)) {
                // A failed trial for a previous book may have been repaired by
                // tempo delegation. Only the book currently failing can supply
                // diagnostics for this interval.
                lastProblems = List.of(); overLimitSlot = -1;
                int last = first + bookPartCounts.get(bookIndex);
                List<String> book = new ArrayList<>();
                boolean independent = true;
                try {
                    for (int slot = first; slot < last; slot++) {
                        checkCancelled();
                        String text = renderPart(crops.get(slot), copyTempos(pageTempos), List.of(timing), initialTempo, duration);
                        verifyTempos(List.of(text), duration, pageTempos);
                        if (text.length() > renderCharLimit) { overLimitSlot = slot; independent = false; break; }
                        book.add(text);
                    }
                } catch (MMLException | MMLExceptionList | IllegalArgumentException ex) { independent = false; }
                if (!independent) {
                    // The game's six parts share a tempo clock. A tempo lying inside an
                    // unrepresentable fragment may be emitted at another part's note boundary,
                    // exactly as the existing mobile converter does. Never delegate across books.
                    book.clear();
                    List<MMLTempoEvent> shared = copyTempos(pageTempos);
                    int currentSlot = -1;
                    boolean sharedSucceeded = true;
                    try {
                        for (int slot = first; slot < last; slot++) {
                            currentSlot = slot;
                            checkCancelled();
                            List<MMLEventList> related = new ArrayList<>();
                            for (int other = first; other < last; other++) if (other != slot) related.add(crops.get(other));
                            related.add(timing);
                            String text = renderPart(crops.get(slot), shared, related, initialTempo, duration);
                            if (text.length() > renderCharLimit) { overLimitSlot = slot; sharedSucceeded = false; break; }
                            book.add(text);
                        }
                        currentSlot = -1; // A combined tempo mismatch belongs to the whole score, not an arbitrary voice.
                        if (sharedSucceeded) verifyTempos(book, duration, pageTempos);
                    } catch (MMLException | MMLExceptionList | IllegalArgumentException ex) {
                        lastProblems = renderProblems(ex, currentSlot, start, crops);
                        sharedSucceeded = false;
                    }
                    if (!sharedSucceeded) {
                        book = renderAssignedBook(crops.subList(first, last), timing, pageTempos, initialTempo, duration, first);
                        if (book == null) return null;
                    }
                }
                outputs.addAll(book);
            }
            return new Page(number, start, end, outputs, warnings, bookPartCounts);
        }

        /** MusicQ's greedy delegation can place a tempo in an illegal short
         * fragment although another voice can carry it exactly. Allocate only
         * within this book, using the actual note/rest cells and memoized exact
         * duration states. The original renderer and final verifiers remain the
         * authority for the emitted notes, ties, clock and character limits.
         */
        private List<String> renderAssignedBook(List<MMLEventList> crops, MMLEventList timing,
                List<MMLTempoEvent> pageTempos, int initialTempo, int duration, int firstSlot) {
            List<MMLTempoEvent> changes = pageTempos.stream().filter(t -> t.getTickOffset() > 0).toList();
            TempoAllocation allocation = new TempoAllocation(crops, changes, duration);
            // Different deterministic preference orders spread commands across
            // crowded voices without changing the musical timeline.
            for (int preference = 0; preference < crops.size(); preference++) {
                checkCancelled();
                int[] owners = allocation.find(preference);
                if (owners == null) return null;
                List<List<MMLTempoEvent>> assigned = new ArrayList<>();
                for (int voice = 0; voice < crops.size(); voice++) assigned.add(new ArrayList<>());
                for (int event = 0; event < owners.length; event++) assigned.get(owners[event]).add(changes.get(event).clone());
                List<String> result = new ArrayList<>();
                try {
                    for (int voice = 0; voice < crops.size(); voice++) {
                        String text = renderPart(crops.get(voice), assigned.get(voice), List.of(timing), initialTempo, duration);
                        if (text.length() > renderCharLimit) { overLimitSlot = firstSlot + voice; result.clear(); break; }
                        result.add(text);
                    }
                    if (result.size() == crops.size()) {
                        verifyTempos(result, duration, pageTempos);
                        return result;
                    }
                } catch (MMLException | MMLExceptionList | IllegalArgumentException failure) {
                    // This allocation's notation or size may differ from another
                    // allocation with the same clock. Do not memoize it as a
                    // mathematically impossible timing state.
                }
            }
            return null;
        }

        private record TempoCell(int start, int end, MMLNoteEvent note) {}
        private final class TempoAllocation {
            private final List<List<TempoCell>> cells = new ArrayList<>();
            private final List<Map<Long, Boolean>> spanCache = new ArrayList<>();
            private final List<List<Map<Integer, Boolean>>> tailReachable = new ArrayList<>();
            private final List<MMLTempoEvent> changes;
            private final int[][] cellAt;
            private final int voices;
            TempoAllocation(List<MMLEventList> crops, List<MMLTempoEvent> changes, int duration) {
                this.changes = changes; this.voices = crops.size();
                cellAt = new int[changes.size() + 1][voices];
                for (int voice = 0; voice < voices; voice++) {
                    List<TempoCell> voiceCells = new ArrayList<>();
                    int cursor = 0;
                    for (var note : crops.get(voice).getMMLNoteEventList()) {
                        if (note.getTickOffset() > cursor) voiceCells.add(new TempoCell(cursor, note.getTickOffset(), null));
                        voiceCells.add(new TempoCell(note.getTickOffset(), note.getEndTick(), note));
                        cursor = note.getEndTick();
                    }
                    if (cursor < duration) voiceCells.add(new TempoCell(cursor, duration, null));
                    cells.add(voiceCells); spanCache.add(new java.util.HashMap<>());
                    List<Map<Integer, Boolean>> tails = new ArrayList<>();
                    for (int ignored = 0; ignored < voiceCells.size(); ignored++) tails.add(new java.util.HashMap<>());
                    tailReachable.add(tails);
                    int cell = 0;
                    for (int event = 0; event <= changes.size(); event++) {
                        int tick = event == changes.size() ? duration : changes.get(event).getTickOffset();
                        while (cell < voiceCells.size() && voiceCells.get(cell).end() <= tick) cell++;
                        cellAt[event][voice] = cell;
                    }
                }
            }
            private boolean span(int voice, int cellIndex, int start, int end) {
                if (start == end) return true;
                if (!mobileDurationPossible(end - start)) return false;
                long key = ((long) start << 32) | (end & 0xffffffffL);
                Boolean known = spanCache.get(voice).get(key);
                if (known != null) return known;
                TempoCell cell = cells.get(voice).get(cellIndex);
                boolean supported;
                try {
                    if (cell.note() == null) new MMLTicks("r", end - start, false).toMMLText();
                    else cell.note().copyWithRange(start, end - start).toMMLString(new MMLNoteEvent(48, 0, start, 8));
                    supported = true;
                } catch (MMLException failure) { supported = false; }
                spanCache.get(voice).put(key, supported);
                return supported;
            }
            /** Necessary suffix feasibility, with optional future tempo cuts.
             * This catches a bad final rest before exploring unrelated earlier
             * assignments, and prevents skipping a voice's last usable cut.
             */
            private boolean tail(int voice, int cellIndex, int start, int afterEvent) {
                TempoCell cell = cells.get(voice).get(cellIndex);
                if (span(voice, cellIndex, start, cell.end())) return true;
                for (int event = afterEvent + 1; event < changes.size(); event++) {
                    int tick = changes.get(event).getTickOffset();
                    if (tick >= cell.end()) break;
                    if (tick <= start || tick <= cell.start()) continue;
                    if (!span(voice, cellIndex, start, tick)) continue;
                    Map<Integer, Boolean> cache = tailReachable.get(voice).get(cellIndex);
                    Boolean reaches = cache.get(event);
                    if (reaches == null) {
                        reaches = tail(voice, cellIndex, tick, event);
                        cache.put(event, reaches);
                    }
                    if (reaches) return true;
                }
                return false;
            }
            /** Advance across completed cells, checking their final pieces. */
            private int[] advance(int previousEvent, int[] previous, int event) {
                int[] state = previous.clone();
                for (int voice = 0; voice < voices; voice++) {
                    int oldCell = previousEvent < 0 ? 0 : cellAt[previousEvent][voice];
                    int nextCell = cellAt[event][voice];
                    while (oldCell < nextCell) {
                        TempoCell cell = cells.get(voice).get(oldCell);
                        if (!span(voice, oldCell, state[voice], cell.end())) return null;
                        state[voice] = cell.end(); oldCell++;
                    }
                }
                return state;
            }
            private String stateKey(int event, int[] state) {
                return event + ":" + java.util.Arrays.toString(state);
            }
            int[] find(int preference) {
                int count = changes.size();
                int[][] states = new int[count + 1][];
                int[][] choices = new int[count][];
                int[] next = new int[count], owners = new int[count];
                Set<String> impossible = new HashSet<>();
                for (int voice = 0; voice < voices; voice++) for (int cell = 0; cell < cells.get(voice).size(); cell++) {
                    checkCancelled();
                    if (!tail(voice, cell, cells.get(voice).get(cell).start(), -1)) return null;
                }
                states[0] = advance(-1, new int[voices], 0);
                if (states[0] == null) return null;
                int depth = 0;
                while (depth >= 0) {
                    checkCancelled();
                    if (depth == count) return owners.clone();
                    if (choices[depth] == null) {
                        int tick = changes.get(depth).getTickOffset();
                        List<Integer> candidates = new ArrayList<>();
                        for (int voice = 0; voice < voices; voice++) {
                            int cellIndex = cellAt[depth][voice];
                            TempoCell cell = cells.get(voice).get(cellIndex);
                            if (span(voice, cellIndex, states[depth][voice], tick)
                                    && mobileDurationPossible(cell.end() - tick)) candidates.add(voice);
                        }
                        final int event = depth;
                        candidates.sort(Comparator.comparingInt((Integer voice) -> {
                            TempoCell cell = cells.get(voice).get(cellAt[event][voice]);
                            int boundary = cell.start() == tick ? 0 : cell.note() == null ? voices : 2 * voices;
                            return boundary + Math.floorMod(voice - preference, voices);
                        }));
                        choices[depth] = candidates.stream().mapToInt(Integer::intValue).toArray(); next[depth] = 0;
                    }
                    boolean descended = false;
                    while (next[depth] < choices[depth].length) {
                        int voice = choices[depth][next[depth]++];
                        int[] updated = states[depth].clone(); updated[voice] = changes.get(depth).getTickOffset();
                        boolean completable = true;
                        for (int other = 0; other < voices; other++)
                            if (!tail(other, cellAt[depth][other], updated[other], depth)) { completable = false; break; }
                        if (!completable) continue;
                        int[] advanced = advance(depth, updated, depth + 1);
                        if (advanced == null || impossible.contains(stateKey(depth + 1, advanced))) continue;
                        owners[depth] = voice; states[++depth] = advanced;
                        if (depth < count) choices[depth] = null;
                        descended = true; break;
                    }
                    if (!descended) {
                        // Bound memo memory, not the search or musical accuracy.
                        if (impossible.size() >= MAX_CACHED_FAILURES) impossible.clear();
                        impossible.add(stateKey(depth, states[depth])); choices[depth] = null; depth--;
                    }
                }
                return null;
            }
        }

        private static List<MMLTempoEvent> copyTempos(List<MMLTempoEvent> tempos) {
            return tempos.stream().map(MMLTempoEvent::clone).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        }

        /** A verified local mismatch; coordinates are relative to the tentative page. */
        private static final class RenderFailure extends IllegalArgumentException {
            private static final long serialVersionUID = 1L;
            private final String code;
            private final int start, end;
            private final MMLNoteEvent anchor;
            RenderFailure(String code, String message, int start, int end, MMLNoteEvent anchor) {
                super(message); this.code = code; this.start = start; this.end = end; this.anchor = anchor;
            }
        }
        private MMLNoteEvent originalAnchor(int slot, int absolute, int pitch) {
            if (slot < 0 || absolute < 0) return null;
            var notes = sources.get(slot).events.getMMLNoteEventList();
            int index = firstEndingAfter(notes, absolute);
            if (index >= notes.size()) return null;
            var note = notes.get(index);
            return note.getTickOffset() <= absolute && note.getNote() == pitch ? note : null;
        }
        private Problem renderProblem(int slot, int pageStart, int start, int end, MMLNoteEvent localNote,
                String code, String message) {
            MMLNoteEvent anchor = localNote == null || localNote.getTick() <= 0 ? null
                    : originalAnchor(slot, pageStart + localNote.getTickOffset(), localNote.getNote());
            int track = slot < 0 ? -1 : sources.get(slot).trackIndex;
            int part = slot < 0 ? -1 : sources.get(slot).partIndex;
            return problem(track, part, start < 0 ? -1 : pageStart + start, end < 0 ? -1 : pageStart + end, anchor, code, message);
        }
        private List<Problem> renderProblems(Exception failure, int slot, int pageStart, List<MMLEventList> crops) {
            if (failure instanceof RenderFailure detail)
                return List.of(renderProblem(slot, pageStart, detail.start, detail.end, detail.anchor, detail.code, detail.getMessage()));
            if (failure instanceof MMLExceptionList list) {
                List<Problem> problems = new ArrayList<>();
                for (var entry : list.getErr()) {
                    int related = -1;
                    for (int i = 0; i < crops.size(); i++) if (crops.get(i) == entry.getRelationPart()) { related = i; break; }
                    // Builder entries may identify a surrounding note rather than the bad
                    // rest/tempo fragment itself. Keep that real note as a navigation anchor,
                    // but do not invent an exact problem range from it.
                    problems.add(renderProblem(related, pageStart, -1, -1, entry.getNote(), "MOBILE_RENDER",
                            "분할한 구간의 음길이·쉼표·템포를 모바일 악보로 바꾸지 못했습니다. 해당 파트의 음표와 템포 배치를 확인하세요."));
                }
                if (!problems.isEmpty()) return List.copyOf(problems);
            }
            return List.of(renderProblem(slot, pageStart, -1, -1, null, "PAGE_VERIFY",
                    "분할한 구간의 음표와 템포를 정확히 확인하지 못했습니다. 정확한 음표 위치를 특정하지 못했으므로 파트와 분할 설정을 확인하세요."));
        }

        private String renderPart(MMLEventList crop, List<MMLTempoEvent> tempos, List<MMLEventList> related,
                int initialTempo, int duration) throws MMLException, MMLExceptionList {
            String raw = MMLBuilder.create(crop).setNoTempoVZeroCombine().toMMLStringMusicQ(tempos, related);
            int used = new MelodyParser(raw).getLength();
            if (used > duration) throw new RenderFailure("PAGE_LENGTH", "변환한 파트의 길이가 분할 끝을 넘었습니다. 음표와 템포 배치를 확인하세요.", -1, -1, null);
            try { raw += new MMLTicks("r", duration - used, false).toMMLText(); }
            catch (MMLException failure) {
                throw new RenderFailure("PAGE_TAIL_LENGTH", "분할한 장의 끝 쉼표를 모바일 음길이로 표현하지 못했습니다. 마지막 음표와 분할 위치를 확인하세요.",
                        used, duration, crop.getLastNote());
            }
            String text = new MMLStringOptimizer(raw).setDisableNopt(!options.allowNopt()).optimizeGen2();
            // Keep independent page initial state explicit AFTER optimization, even when the
            // optimizer could remove defaults as redundant. Interior tempos may be shared.
            text = "t" + initialTempo + "o4l4v8" + text;
            verifyNotes(crop, text, duration);
            return text;
        }

        private void verifyNotes(MMLEventList expected, String text, int duration) throws MMLException {
            if (new MelodyParser(text).getLength() != duration) throw new RenderFailure("PAGE_LENGTH", "쉼표를 포함한 파트 길이가 변환 전후에 달라졌습니다.", -1, -1, null);
            MMLEventList parsed = new MMLEventList(text);
            var before = expected.getMMLNoteEventList().stream().filter(n -> n.getVelocity() > 0).toList();
            var after = parsed.getMMLNoteEventList().stream().filter(n -> n.getVelocity() > 0).toList();
            if (before.size() != after.size()) {
                MMLNoteEvent missing = null;
                for (int i = 0; i < before.size(); i++) if (i >= after.size() || !before.get(i).toString().equals(after.get(i).toString())) { missing = before.get(i); break; }
                throw new RenderFailure("NOTE_VERIFY", "변환한 악보의 음표 수가 원본과 다릅니다. 해당 음표 주변을 확인하세요.",
                        missing == null ? -1 : missing.getTickOffset(), missing == null ? -1 : missing.getEndTick(), missing);
            }
            for (int i = 0; i < before.size(); i++) {
                var a = before.get(i); var b = after.get(i);
                if (a.getNote() != b.getNote() || a.getTickOffset() != b.getTickOffset() || a.getTick() != b.getTick()
                        || a.getVelocity() != b.getVelocity() || a.isTieToNext() != b.isTieToNext())
                    throw new RenderFailure("NOTE_VERIFY", "변환 전후의 음높이·시작 위치·길이·음량 또는 이음줄이 다릅니다. 해당 음표를 확인하세요.",
                            a.getTickOffset(), a.getEndTick(), a);
                if (!b.getPreservedTieOffsets().containsAll(a.getPreservedTieOffsets())
                        && (exactTieNotationSupported(a) || b.getPreservedTieOffsets().size() < a.getPreservedTieOffsets().size()))
                    throw new RenderFailure("TIE_VERIFY", "음표 안의 이음줄 표기가 변환 전후에 달라졌습니다. 해당 음표의 이음줄을 확인하세요.",
                            a.getTickOffset(), a.getEndTick(), a);
            }
        }
        /** Keep every legal original notation boundary. Only the existing renderer's
         * repair of unrenderable same-pitch subdivisions may move boundaries, and
         * the caller still requires at least the original number of '&' marks.
         */
        private static boolean exactTieNotationSupported(MMLNoteEvent note) {
            int previous = 0;
            List<Integer> boundaries = new ArrayList<>(note.getPreservedTieOffsets());
            boundaries.add(note.getTick());
            try {
                for (int end : boundaries) {
                    MMLTicks length = new MMLTicks("c", end - previous);
                    if (note.getTuningBase() == null) length.toMMLText();
                    else length.toMMLTextByBase(note.getTuningBase());
                    previous = end;
                }
                return true;
            } catch (MMLException failure) { return false; }
        }
        private void verifyTempos(List<String> parts, int duration, List<MMLTempoEvent> expectedTempos) {
            TreeMap<Integer, Integer> actual = new TreeMap<>();
            for (String text : parts) for (MMLTempoEvent tempo : new MMLEventList(text).getGlobalTempoList()) {
                if (tempo.getTickOffset() >= duration) continue;
                Integer previous = actual.put(tempo.getTickOffset(), tempo.getTempo());
                if (previous != null && previous != tempo.getTempo()) throw new RenderFailure("TEMPO_VERIFY", "같은 악보 안의 파트 템포가 충돌합니다. 이 위치의 템포 설정을 확인하세요.",
                        tempo.getTickOffset(), tempo.getTickOffset(), null);
            }
            List<MMLTempoEvent> parsedTempos = new ArrayList<>();
            actual.forEach((tick, tempo) -> parsedTempos.add(new MMLTempoEvent(tempo, tick)));
            TreeSet<Integer> ticks = new TreeSet<>(actual.keySet()); ticks.add(0);
            for (MMLTempoEvent tempo : expectedTempos) ticks.add(tempo.getTickOffset());
            for (int tick : ticks) if (MMLTempoEvent.searchOnTick(expectedTempos, tick) != MMLTempoEvent.searchOnTick(parsedTempos, tick))
                throw new RenderFailure("TEMPO_VERIFY", "변환 전후에 템포가 적용되는 위치가 달라졌습니다. 이 위치의 템포 설정을 확인하세요.", tick, tick, null);
        }
        private static int firstEndingAfter(List<MMLNoteEvent> notes, int tick) {
            int low = 0, high = notes.size();
            while (low < high) { int mid = (low + high) >>> 1; if (notes.get(mid).getEndTick() <= tick) low = mid + 1; else high = mid; }
            return low;
        }
    }
}
