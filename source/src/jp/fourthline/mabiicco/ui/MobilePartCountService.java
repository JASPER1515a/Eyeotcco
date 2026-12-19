package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.tie.ScorebookSplitter;
import jp.fourthline.mmlTools.MMLConverter;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** Counts the current instrument's exact three-part mobile export without blocking editing. */
public final class MobilePartCountService {
    private MobilePartCountService() {}

    public record Result(int[] counts, String error) {
        public Result { counts = counts.clone(); }
        @Override public int[] counts() { return counts.clone(); }
    }

    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 30,
            TimeUnit.SECONDS, new LinkedBlockingDeque<>(64), runnable -> {
                Thread thread = new Thread(runnable, "Eyeotcco-mobile-count");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());

    /** Snapshot on the EDT; every callback is delivered on the EDT. Callers discard stale generations. */
    public static void request(MMLScore score, int trackIndex, Consumer<Result> callback) {
        Objects.requireNonNull(callback);
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> request(score, trackIndex, callback));
            return;
        }
        if (score == null || trackIndex < 0 || trackIndex >= score.getTrackCount()) {
            callback.accept(new Result(new int[3], text("No instrument", "악기를 선택하세요", "楽器を選択してください")));
            return;
        }
        List<MMLEventList> selected = new ArrayList<>();
        List<Integer> slots = new ArrayList<>();
        var track = score.getTrack(trackIndex);
        for (int part = 0; part < 3; part++) {
            var events = track.getMMLEventAtIndex(part);
            if (!events.isEmpty()) {
                // Validate live link identities before a raw snapshot drops those references.
                var source = new ScorebookSplitter.SourcePart(trackIndex, part, "", events);
                if (source.hasStructuralProblems()) {
                    callback.accept(failed());
                    return;
                }
                selected.add(source.events()); slots.add(part);
            }
        }
        List<MMLEventList> snapshot = List.copyOf(selected);
        WORKER.execute(() -> {
            Result result = count(snapshot, slots);
            SwingUtilities.invokeLater(() -> callback.accept(result));
        });
    }

    static Result count(List<MMLEventList> snapshot, List<Integer> slots) {
        int[] counts = new int[3];
        if (snapshot.isEmpty()) return new Result(counts, null);
        try {
            var converter = new MMLConverter(MMLTickTable.Switch.MB);
            converter.setOption(true);
            String output = converter.convertMML(snapshot);
            if (output == null || !output.startsWith("MML@") || !output.endsWith(";"))
                return failed();
            String[] parts = output.substring(4, output.length() - 1).split(",", -1);
            if (parts.length != slots.size()) return failed();
            for (int index = 0; index < parts.length; index++) counts[slots.get(index)] = parts[index].length();
            return new Result(counts, null);
        } catch (Exception ex) {
            return new Result(counts, text("Mobile conversion needs attention", "모바일 변환을 확인해 주세요", "モバイル変換を確認してください")
                    + ": " + Objects.toString(ex.getLocalizedMessage(), ex.getClass().getSimpleName()));
        }
    }

    private static Result failed() {
        return new Result(new int[3], text("Mobile conversion verification failed", "모바일 변환 검증 오류", "モバイル変換の検証エラー"));
    }
}
