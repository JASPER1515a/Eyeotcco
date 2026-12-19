package jp.fourthline.mabiicco.ui;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mmlTools.MMLConverter;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.optimizer.MMLStringOptimizer;

/** Counts must describe the detached selection that was requested, even while the user edits. */
public final class MobilePartCountRegression {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("user.home", Files.createTempDirectory("eyeotcco-count-test-").toString());
        MMLStringOptimizer.setOptimizeLevel(3);
        MMLScore score = new MMLScore();
        MMLTrack track = new MMLTrack().setMML("t120c4&c4d8e8f4", "", "o3c2g2", "");
        score.addTrack(track);
        var selected = List.of(track.getMMLEventAtIndex(0), track.getMMLEventAtIndex(2));
        var converter = new MMLConverter(MMLTickTable.Switch.MB);
        converter.setOption(true);
        String output = converter.convertMML(ScoreValidation.detachedParts(selected));
        check(output != null, "Fixture conversion failed");
        String[] parts = output.substring(4, output.length() - 1).split(",", -1);
        int[] expected = {parts[0].length(), 0, parts[1].length()};
        var result = new AtomicReference<MobilePartCountService.Result>();
        var callbackFailure = new AtomicReference<Throwable>();
        var done = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            MobilePartCountService.request(score, 0, value -> {
                try {
                    check(SwingUtilities.isEventDispatchThread(), "Callback must run on EDT");
                    result.set(value);
                } catch (Throwable ex) { callbackFailure.set(ex); }
                finally { done.countDown(); }
            });
            // Editing after submission must not change the pending calculation's snapshot.
            track.getMMLEventAtIndex(0).getMMLNoteEventList().clear();
        });
        check(done.await(30, TimeUnit.SECONDS), "Count callback timed out");
        if (callbackFailure.get() != null) throw new AssertionError(callbackFailure.get());
        check(result.get().error() == null, "Valid count failed: " + result.get().error());
        check(Arrays.equals(expected, result.get().counts()), "Empty middle slot or snapshot count changed");
        check(track.getMMLEventAtIndex(0).isEmpty(), "Count operation rewrote the live score");
        int[] mutable = result.get().counts(); mutable[0] = -1;
        check(result.get().counts()[0] == expected[0], "Result exposes a mutable count array");

        var badDone = new CountDownLatch(1);
        MobilePartCountService.request(score, 99, value -> {
            try {
                check(SwingUtilities.isEventDispatchThread(), "Invalid request callback must run on EDT");
                check(value.error() != null, "Missing track must not masquerade as a zero count");
            } catch (Throwable ex) { callbackFailure.set(ex); }
            finally { badDone.countDown(); }
        });
        check(badDone.await(30, TimeUnit.SECONDS), "Invalid count callback timed out");
        if (callbackFailure.get() != null) throw new AssertionError(callbackFailure.get());
        var empty = MobilePartCountService.count(List.of(), List.of());
        check(empty.error() == null && Arrays.equals(new int[3], empty.counts()), "Empty score count");
        // A raw note clone loses target identity. Count validation must inspect the original first.
        var brokenScore = new MMLScore();
        var brokenTrack = new MMLTrack().setMML("c&d", "", "", "");
        brokenScore.addTrack(brokenTrack);
        var brokenPart = brokenTrack.getMMLEventAtIndex(0);
        brokenPart.getMMLNoteEventList().set(1, brokenPart.getMMLNoteEventList().get(1).clone());
        var brokenDone = new CountDownLatch(1);
        MobilePartCountService.request(brokenScore, 0, value -> {
            try { check(value.error() != null, "Broken live tie must not show an exportable count"); }
            catch (Throwable ex) { callbackFailure.set(ex); }
            finally { brokenDone.countDown(); }
        });
        check(brokenDone.await(30, TimeUnit.SECONDS), "Broken tie callback timed out");
        if (callbackFailure.get() != null) throw new AssertionError(callbackFailure.get());
        System.out.println("Mobile part count regression passed (snapshot, slot mapping, EDT, immutable result, invalid selection).");
    }
}
