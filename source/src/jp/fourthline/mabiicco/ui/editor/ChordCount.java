package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** Mobile MML length for a generated accompaniment in isolation. */
final class ChordCount {
    private ChordCount() {}

    record Counts(int original, int uniform) {
        int saved() { return original - uniform; }
        String summary(int volume) {
            String change = saved() == 0 ? text("Same length", "글자 수 동일", "文字数は同じです")
                    : (saved() > 0 ? text("%,d fewer characters", "%,d자 감소", "%,d文字減少")
                                   : text("%,d more characters", "%,d자 증가", "%,d文字増加")).formatted(Math.abs(saved()));
            return text("Original dynamics   %,d characters\nUniform V%d   %,d characters",
                    "기존 셈여림   %,d자\n볼륨 통일 V%d   %,d자",
                    "元の強弱   %,d文字\n音量統一 V%d   %,d文字").formatted(original, volume, uniform)
                    + "\n" + change + "\n\n"
                    + text("New track only, including leading rests and MML@…;\nExisting music and tempo changes are excluded.",
                           "새 트랙의 반주만 계산합니다. 앞부분 쉼표와 MML@…;를 포함합니다.\n기존 악보와 템포 명령은 제외합니다.",
                           "新規トラックの伴奏のみ。先頭の休符と MML@…; を含みます。\n既存の音符とテンポ指定は含みません。");
        }
    }

    static Counts compare(ChordPattern original, int volume) {
        if (volume < 0 || volume > 15) throw new IllegalArgumentException("V" + volume);
        var track = new MMLTrack();
        var score = new MMLScore();
        score.addTrack(track);
        if (!original.insert(track, new boolean[]{true, true, true}))
            throw new IllegalArgumentException(text("Cannot place the accompaniment.", "반주를 배치하지 못했습니다.", "伴奏を配置できません。"));
        // The converter changes the global duration table. Serialize both passes
        // with the editor's validator and never operate on a live editor track.
        synchronized (ScoreValidation.class) {
            int before = count(score, track);
            var uniform = new MMLTrack();
            var fixedScore = new MMLScore();
            fixedScore.addTrack(uniform);
            for (int i = 0; i < 3; i++) {
                var notes = uniform.getMMLEventAtIndex(i).getMMLNoteEventList();
                for (var source : track.getMMLEventAtIndex(i).getMMLNoteEventList()) {
                    var copy = source.clone();
                    copy.setVelocity(volume);
                    notes.add(copy);
                }
            }
            return new Counts(before, count(fixedScore, uniform));
        }
    }

    private static int count(MMLScore score, MMLTrack track) {
        var parts = track.getMMLEventList().stream().filter(p -> !p.isEmpty()).toList();
        var result = ScoreValidation.validateMobileExport(score, parts, false);
        if (result.hasErrors()) {
            throw new IllegalArgumentException(result.issues().stream()
                    .filter(i -> i.severity() == ScoreValidation.Severity.ERROR)
                    .findFirst().orElseThrow().message());
        }
        return result.text().length();
    }

    static void show(Component owner, ChordPattern original, int volume) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> show(owner, original, volume));
            return;
        }
        String title = text("Compare MML length", "MML 글자 수 비교", "MML 文字数の比較");
        Window window = owner instanceof Window w ? w : owner == null ? null : SwingUtilities.getWindowAncestor(owner);
        var dialog = new JDialog(window, title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var pane = new JPanel(new BorderLayout(0, 10));
        pane.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        pane.add(new JLabel(text("Measuring mobile MML…", "모바일 MML 글자 수 계산 중…",
                "モバイル用 MML の文字数を計算中…")), BorderLayout.NORTH);
        var progress = new JProgressBar();
        progress.setIndeterminate(true);
        pane.add(progress);
        dialog.setContentPane(pane);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        var worker = new SwingWorker<Counts, Void>() {
            @Override protected Counts doInBackground() { return compare(original, volume); }
            @Override protected void done() { dialog.dispose(); }
        };
        // Start from the modal event loop, never before the editor is disabled.
        // The EDT can still repaint with the normal table during mobile export.
        try (var scope = MMLTickTable.getInstance().useThreadTable(MMLTickTable.Switch.FULL)) {
            SwingUtilities.invokeLater(worker::execute);
            dialog.setVisible(true);
        }
        try {
            JOptionPane.showMessageDialog(owner, worker.get().summary(volume), title, JOptionPane.INFORMATION_MESSAGE);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException ex) {
            JOptionPane.showMessageDialog(owner, text("Cannot measure this accompaniment.", "반주의 글자 수를 계산할 수 없습니다.",
                    "伴奏の文字数を計算できません。") + "\n" + ex.getCause().getMessage(), title, JOptionPane.WARNING_MESSAGE);
        }
    }
}
