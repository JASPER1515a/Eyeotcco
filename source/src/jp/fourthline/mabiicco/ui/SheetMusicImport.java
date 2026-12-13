package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Frame;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.editor.SwingDialog;
import jp.fourthline.mmlTools.MMLScore;

/** All recognition happens in the portable reader. Only complete scores reach the import dialog. */
public final class SheetMusicImport {
    public static final String TITLE = text("Import sheet music", "악보 이미지 가져오기", "楽譜画像を取り込む");
    public static final FileNameExtensionFilter FILTER =
            new FileNameExtensionFilter(TITLE + " (PDF, JPG, PNG)", "pdf", "jpg", "jpeg", "png");

    private SheetMusicImport() {}

    public static boolean supported() {
        return System.getProperty("os.name", "").startsWith("Windows");
    }

    public static boolean accepts(File file) {
        return file != null && !file.isDirectory() && FILTER.accept(file);
    }

    public static void show(Frame parent, File source, MMLSeqView view, boolean newImport,
                            BiConsumer<MMLScore, String> accept) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> show(parent, source, view, newImport, accept));
            return;
        }
        if (!supported()) {
            JOptionPane.showMessageDialog(parent, text("Sheet music recognition is available on Windows.",
                    "악보 이미지 인식은 Windows에서 사용할 수 있습니다.", "楽譜画像の認識は Windows で利用できます。"),
                    TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (MabiDLS.getInstance().getSequencer().isRunning()) return;
        String[] modes = {text("Hybrid", "하이브리드 정밀 인식", "ハイブリッド高精度") + " · 28M",
                text("Fast", "빠른 인식", "高速") + " · 2M", UIManager.getString("OptionPane.cancelButtonText")};
        int choice = JOptionPane.showOptionDialog(parent, new Object[]{source.getName(),
                text("Hybrid checks the same page at two resolutions.", "정밀 인식은 두 해상도에서 같은 쪽을 읽고 결과를 대조합니다.",
                        "高精度では同じページを異なる解像度で読み取って照合します。"),
                text("Both modes use available PDF symbols and run on this PC.",
                        "두 모드 모두 읽을 수 있는 PDF 기호를 활용하며 이 PC에서 처리합니다.",
                        "どちらも読み取れる PDF 記号を活用し、この PC で処理します。")},
                TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, modes, modes[0]);
        if (choice != 0 && choice != 1) return;

        var dialog = new JDialog(parent, TITLE, true);
        var status = new JLabel(text("Loading recognition model…", "인식 모델을 불러오는 중…", "認識モデルを読み込み中…"));
        var progress = new JProgressBar();
        progress.setIndeterminate(true);
        status.setPreferredSize(new java.awt.Dimension(310, status.getPreferredSize().height + 6));
        var cancel = new JButton(modes[2]);
        var panel = new JPanel(new BorderLayout(20, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
        panel.add(status, BorderLayout.NORTH);
        panel.add(progress, BorderLayout.CENTER);
        panel.add(cancel, BorderLayout.EAST);
        dialog.setContentPane(panel);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var worker = new SwingWorker<MMLScore, String>() {
            private volatile RecognitionWorker process;
            private final RecognitionReport report = new RecognitionReport();
            private volatile boolean stopping;

            void stopRecognition() {
                stopping = true;
                cancel.setEnabled(false);
                RecognitionWorker running = process;
                if (running != null) running.stop();
            }

            @Override protected MMLScore doInBackground() throws Exception {
                Path xml = Files.createTempFile("eyeotcco-score-", ".musicxml");
                boolean complete = false;
                try {
                    if (stopping) return null;
                    process = RecognitionWorker.acquire(choice == 0 ? "28m" : "2m");
                    if (stopping) return null;
                    process.read(source.toPath(), xml, line -> publish(line), report);
                    if (stopping) return null;
                    if (report.markOnly) {
                        complete = true;
                        return null;
                    }
                    publish("CONVERT");
                    var result = parse(xml, source.getName(), report.warnings);
                    complete = true;
                    return result;
                } finally {
                    var worker = process;
                    process = null;
                    if (worker != null) {
                        if (complete && !stopping) worker.release();
                        else worker.terminate();
                    }
                    Files.deleteIfExists(xml);
                }
            }

            @Override protected void process(List<String> lines) {
                String[] parts = lines.get(lines.size() - 1).split(" ");
                if (parts[0].equals("CONVERT")) {
                    status.setText(text("Creating notes…", "노트로 변환 중…", "音符に変換中…"));
                    progress.setIndeterminate(true);
                    return;
                }
                boolean checking = parts[0].equals("CHECK");
                String label = checking ? text("Cross-checking ", "다른 해상도로 교차 확인 중  ", "照合中  ")
                        : text("Reading page ", "악보 인식 중  ", "認識中  ");
                status.setText(label + parts[1] + " / " + parts[2]);
                int total = Integer.parseInt(parts[2]);
                if (total > 1 || checking) {
                    int steps = choice == 0 ? 2 : 1;
                    progress.setIndeterminate(false);
                    progress.setMaximum(total * steps);
                    progress.setValue((Integer.parseInt(parts[1]) - 1) * steps + (checking ? 1 : 0));
                }
            }

            @Override protected void done() {
                dialog.dispose();
                if (stopping) return;
                try {
                    MMLScore result = get();
                    if (report.markOnly) {
                        SwingDialog.show(parent, view, report.bpm, report.swingUnit);
                        return;
                    }
                    if (result != null && report.hasMark()) {
                        result = SwingDialog.choose(parent, result, report.bpm, report.swingUnit, true, newImport);
                    }
                    if (result != null) accept.accept(result, report.describe(result));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    JOptionPane.showMessageDialog(parent, text("Could not read the score. Check the page quality and format.",
                            "악보를 읽지 못했습니다. 오선과 음표가 선명한 파일인지 확인해 주세요.",
                            "楽譜を読み取れませんでした。五線と音符が鮮明か確認してください。")
                            + "\n" + e.getCause().getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        cancel.addActionListener(e -> worker.stopRecognition());
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { worker.stopRecognition(); }
        });
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        worker.execute();
        dialog.setVisible(true);
    }

    static MMLScore parse(Path xml, String filename, List<String> warnings) throws Exception {
        MMLScore score = MusicXmlImport.parse(xml, warnings);
        if (score.getTrackCount() == 0 || score.getTotalTickLength() == 0) {
            throw new IOException(text("No playable notes found.", "연주할 수 있는 노트가 없습니다.", "演奏可能な音符がありません。"));
        }
        score.setTitle(filename.replaceFirst("(?i)\\.(pdf|jpe?g|png)$", ""));
        int program = MabiDLS.getInstance().defaultTrackProgram();
        for (var track : score.getTrackList()) track.setProgram(program);
        return score;
    }
}
