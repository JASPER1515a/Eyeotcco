package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import jp.fourthline.mmlTools.MMLScore;

/** Debounced, detached character measurement; only the newest plan may reach the ruler. */
public final class ScorebookCharacterCounter implements AutoCloseable {
    public record Input(MMLScore timing, List<List<ScorebookSplitter.SourcePart>> groups,
            ScorebookSplitter.Options options, Map<Integer, String> trackNames, String error) {
        public Input {
            groups = groups.stream().map(List::copyOf).toList();
            trackNames = Map.copyOf(trackNames);
        }
    }
    private final ScorebookCutBar bar;
    private final Supplier<Input> input;
    private final Supplier<MMLScore> liveScore;
    private final Runnable relayout;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Eyeotcco-character-count"); thread.setDaemon(true); return thread;
    });
    private final Timer delay = new Timer(350, event -> launch());
    private final Map<List<Integer>, List<ScorebookCutBar.SegmentCharacters>> cache = new LinkedHashMap<>(8, .75f, true) {
        private static final long serialVersionUID = 1L;
        @Override protected boolean removeEldestEntry(Map.Entry<List<Integer>, List<ScorebookCutBar.SegmentCharacters>> entry) {
            return size() > 8;
        }
    };
    private Future<?> task;
    private long generation, observed = Long.MIN_VALUE, lastPoll;
    private List<Integer> observedCuts = List.of();
    private boolean gesture, closed;
    private int selectedEnd = -1;

    public ScorebookCharacterCounter(ScorebookCutBar bar, Supplier<Input> input,
            Supplier<MMLScore> liveScore, Runnable relayout) {
        this.bar = bar; this.input = input; this.liveScore = liveScore; this.relayout = relayout;
        delay.setRepeats(false);
        refresh(true);
    }
    /** Undo can replace assignments while all note pitches and positions stay identical. */
    public void invalidateSnapshot() { observed = Long.MIN_VALUE; }
    public void poll() { refresh(false); }
    public void selectionChanged() { refresh(true); }

    private void refresh(boolean immediate) {
        if (closed) return;
        long now = System.nanoTime();
        if (!immediate && now - lastPoll < 300_000_000L) return;
        lastPoll = now;
        long current = fingerprint(liveScore.get());
        List<Integer> cuts = bar.cuts();
        boolean selecting = bar.isGestureActive();
        boolean changedMusic = current != observed;
        if (!changedMusic && cuts.equals(observedCuts) && selecting == gesture) return;
        if (changedMusic) { cache.clear(); selectedEnd = -1; bar.setCountEndTick(-1); }
        observed = current; observedCuts = cuts; gesture = selecting;
        generation++; delay.stop();
        if (task != null) task.cancel(true);
        if (selecting) {
            bar.setCountState(text("Choosing a cut point…", "위치 선택 중…", "分割位置を選択中…")); relayout.run(); return;
        }
        List<ScorebookCutBar.SegmentCharacters> remembered = cache.get(cuts);
        if (remembered != null) {
            bar.setCountEndTick(selectedEnd); bar.setCharacterCounts(remembered); relayout.run(); return;
        }
        bar.setCountState(text("Counting characters…", "글자 수 계산 중…", "文字数を計算中…")); relayout.run(); delay.restart();
    }

    private void launch() {
        if (closed || bar.isGestureActive()) return;
        if (observed != fingerprint(liveScore.get()) || !observedCuts.equals(bar.cuts())) { refresh(true); return; }
        Input snapshot;
        try { snapshot = input.get(); }
        catch (RuntimeException failure) { selectedEnd = -1; bar.setCountEndTick(-1); showState(text("Check the part assignments.", "파트 배정을 다시 확인하세요.", "パートの割り当てを確認してください。")); return; }
        if (snapshot == null || snapshot.error() != null && !snapshot.error().isBlank()) {
            selectedEnd = -1; bar.setCountEndTick(-1);
            showState(snapshot == null ? text("Check the part assignments.", "파트 배정을 다시 확인하세요.", "パートの割り当てを確認してください。") : snapshot.error()); return;
        }
        selectedEnd = snapshot.groups().stream().flatMap(List::stream)
                .flatMap(source -> source.events().getMMLNoteEventList().stream())
                .mapToInt(note -> note.getEndTick()).max().orElse(0);
        bar.setCountEndTick(selectedEnd); relayout.run();
        final long requested = generation, music = observed;
        final List<Integer> cuts = List.copyOf(observedCuts);
        task = worker.submit(() -> {
            try {
                var result = ScorebookSplitter.countGroupedAtCuts(snapshot.timing(), snapshot.groups(), snapshot.options(), cuts,
                        () -> Thread.currentThread().isInterrupted());
                var display = display(snapshot, result);
                SwingUtilities.invokeLater(() -> {
                    if (!stillCurrent(requested, music, cuts)) return;
                    cache.put(cuts, display);
                    bar.setCharacterCounts(display); relayout.run();
                });
            } catch (RuntimeException failure) {
                SwingUtilities.invokeLater(() -> {
                    if (stillCurrent(requested, music, cuts)) showState(text("Character count failed. Check the split results for details.",
                            "글자 수를 계산하지 못했습니다. 분할 검사에서 확인하세요.",
                            "文字数を計算できませんでした。分割結果で詳細を確認してください。"));
                });
            }
        });
    }
    private boolean stillCurrent(long requested, long music, List<Integer> cuts) {
        if (closed || generation != requested) return false;
        if (bar.isGestureActive() || !bar.cuts().equals(cuts) || fingerprint(liveScore.get()) != music) {
            refresh(true); return false;
        }
        return true;
    }
    private void showState(String status) { bar.setCountState(status); relayout.run(); }

    static List<ScorebookCutBar.SegmentCharacters> display(Input input, List<ScorebookSplitter.SegmentCount> measured) {
        var sources = input.groups().stream().flatMap(List::stream).toList();
        List<ScorebookCutBar.SegmentCharacters> result = new ArrayList<>();
        for (var page : measured) {
            String error = page.problems().isEmpty() ? null : page.problems().get(0).message();
            List<ScorebookCutBar.TrackCharacters> tracks = new ArrayList<>();
            if (error == null && page.partCharacters().size() == sources.size()) {
                Map<Integer, List<Integer>> slots = new TreeMap<>();
                for (int i = 0; i < sources.size(); i++) slots.computeIfAbsent(sources.get(i).trackIndex(), unused -> new ArrayList<>()).add(i);
                for (var entry : slots.entrySet()) {
                    var indexes = entry.getValue().stream().map(slot -> sources.get(slot).partIndex()).toList();
                    var counts = entry.getValue().stream().map(page.partCharacters()::get).toList();
                    tracks.add(new ScorebookCutBar.TrackCharacters(entry.getKey(), input.trackNames().getOrDefault(entry.getKey(), text("Track ", "트랙 ", "トラック ") + (entry.getKey() + 1)),
                            indexes, counts, input.options().charLimit()));
                }
            } else if (error == null) error = text("The character count for this range is unavailable.", "이 구간의 글자 수를 확인할 수 없습니다.", "この区間の文字数を確認できません。");
            result.add(new ScorebookCutBar.SegmentCharacters(page.index(), page.startTick(), page.endTick(), tracks, error));
        }
        return List.copyOf(result);
    }

    /** Numeric read only fingerprint; avoids serializing or regenerating a live score. */
    static long fingerprint(MMLScore score) {
        if (score == null) return 0;
        long h = mix(1469598103934665603L, System.identityHashCode(score));
        h = mix(h, score.getTimeCountOnly()); h = mix(h, score.getBeatTick());
        for (var tempo : score.getTempoEventList()) { h = mix(h, tempo.getTickOffset()); h = mix(h, tempo.getTempo()); }
        for (var signature : score.getTimeSignatureList()) {
            h = mix(h, signature.getTickOffset()); h = mix(h, signature.getNumTime()); h = mix(h, signature.getBaseTick());
        }
        h = mix(h, score.getTrackCount());
        for (var track : score.getTrackList()) {
            h = mix(h, System.identityHashCode(track)); h = mix(h, String.valueOf(track.getTrackName()).hashCode());
            h = mix(h, track.getProgram()); h = mix(h, track.getSongProgram());
            for (int p = 0; p < Math.min(3, track.getMMLEventList().size()); p++) {
                h = mix(h, track.getStartOffset(p));
                var notes = track.getMMLEventAtIndex(p).getMMLNoteEventList();
                h = mix(h, notes.size());
                for (int i = 0; i < notes.size(); i++) {
                    var note = notes.get(i);
                    h = mix(h, System.identityHashCode(note)); h = mix(h, note.getNote()); h = mix(h, note.getTickOffset());
                    h = mix(h, note.getTick()); h = mix(h, note.getVelocity()); h = mix(h, note.isTieToNext() ? 1 : 0);
                    h = mix(h, note.isTieTargetCompatible(i + 1 < notes.size() ? notes.get(i + 1) : null) ? 1 : 0);
                    var offsets = note.getPreservedTieOffsets(); h = mix(h, offsets.size());
                    for (int offset : offsets) h = mix(h, offset);
                }
            }
        }
        return h;
    }
    private static long mix(long value, int next) { return (value ^ next) * 1099511628211L; }

    @Override public void close() {
        closed = true; generation++; delay.stop();
        if (task != null) task.cancel(true);
        worker.shutdownNow(); cache.clear();
        bar.setCountState(null); bar.setCountEndTick(-1); relayout.run();
    }
}
