package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.MMLSeqView;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mabiicco.tie.ScoreValidation.Issue;
import jp.fourthline.mabiicco.tie.ScoreValidation.Result;
import jp.fourthline.mabiicco.tie.ScoreValidation.Severity;

/** Read-only inspection. A modal scan prevents edits while the converter uses its tick table. */
public final class ScoreValidationDialog extends JDialog {
    private static final long serialVersionUID = 1L;
    private static final Color ERROR_COLOR = new Color(170, 35, 35);
    private static final Color ADVICE_COLOR = new Color(150, 85, 0);
    private static final Color OK_COLOR = new Color(35, 120, 60);

    private static Color statusColor(Color light, Color dark) {
        Color background = UIManager.getColor("Panel.background");
        boolean darkTheme = background != null
                && (background.getRed() * 299 + background.getGreen() * 587 + background.getBlue() * 114) < 128000;
        return darkTheme ? dark : light;
    }

    private static Color errorColor() { return statusColor(ERROR_COLOR, new Color(241, 141, 136)); }
    private static Color adviceColor() { return statusColor(ADVICE_COLOR, new Color(226, 197, 111)); }
    private static Color okColor() { return statusColor(OK_COLOR, new Color(145, 204, 160)); }

    private final MMLSeqView view;
    private final MMLScore score;
    private final boolean exportRequested;
    private final boolean mobile;
    private final boolean allowNopt;
    private final IssueTableModel model;
    private final JTable table;
    private final TableRowSorter<IssueTableModel> sorter;
    private final JLabel summary = new JLabel(text("Validating all tracks…", "전체 트랙을 검사하고 있습니다…", "全トラックを検証中…"));
    private final JLabel scope = new JLabel();
    private final JLabel formatScope = new JLabel();
    private final JLabel shownCount = new JLabel(" ");
    private final JProgressBar progress = new JProgressBar();
    private final JComboBox<String> filter = new JComboBox<>(new String[]{text("All results", "모든 결과", "すべての結果"), text("Errors only", "오류만", "エラーのみ"), text("Warnings and notices", "주의·안내만", "注意と情報のみ")});
    private final JTextField search = new JTextField(22);
    private final JTextArea detail = new JTextArea(4, 60);
    private final JButton jump = new JButton(text("Go to position", "위치로 이동", "該当箇所へ移動"));
    private final JButton close = new JButton(text("Close", "닫기", "閉じる"));
    private final JButton proceed = new JButton(text("Export after review", "안내 확인 후 내보내기", "内容を確認して書き出す"));
    private boolean busy = true;
    private boolean accepted;
    private boolean suppliedScope;
    private Result result;

    private ScoreValidationDialog(Frame owner, MMLSeqView view, boolean exportRequested,
            boolean mobile, boolean allowNopt) {
        super(owner, text("Validate all tracks · Eyeotcco", "전체 트랙 오류 검증 · Eyeotcco", "全トラックを検証 · Eyeotcco"), true);
        this.view = view;
        this.score = view.getMMLScore();
        this.exportRequested = exportRequested;
        this.mobile = mobile;
        this.allowNopt = allowNopt;
        this.model = new IssueTableModel(score);
        this.table = new JTable(model);
        this.sorter = new TableRowSorter<>(model);
        initialize();
    }

    /** Native MML export checks only native output rules. */
    public static boolean beforeExport(Frame owner, MMLSeqView view) {
        return inspect(owner, view, true, false, false, null);
    }

    /** Mobile export checks both native score consistency and the selected mobile option. */
    public static boolean beforeExport(Frame owner, MMLSeqView view, boolean allowNopt) {
        return inspect(owner, view, true, true, allowNopt, null);
    }

    /** Standalone inspection includes mobile conversion, so results name that format explicitly. */
    public static void show(Frame owner, MMLSeqView view) {
        inspect(owner, view, false, true, false, null);
    }

    /** Display an exact conversion failure captured by an export panel after it has closed. */
    public static void showResult(Frame owner, MMLSeqView view, Result result) {
        inspect(owner, view, false, true, false, result);
    }

    private static boolean inspect(Frame owner, MMLSeqView view, boolean exportRequested,
            boolean mobile, boolean allowNopt, Result supplied) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        if (view == null) return false;
        var sequencer = MabiDLS.getInstance().getSequencer();
        if (sequencer != null && sequencer.isRunning()) {
            JOptionPane.showMessageDialog(owner, text(
                    "Stop playback before validating all tracks.",
                    "재생을 멈춘 뒤 전체 트랙 오류 검증을 실행해 주세요.",
                    "再生を停止してから全トラックの検証を実行してください。"),
                    text("Validate all tracks", "전체 트랙 오류 검증", "全トラックを検証"), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        ScoreValidationDialog dialog = new ScoreValidationDialog(owner, view, exportRequested, mobile, allowNopt);
        if (supplied == null) dialog.startValidation();
        else {
            dialog.suppliedScope = true;
            dialog.setTitle(text("Export errors in selected parts · Eyeotcco", "선택한 파트 내보내기 오류 · Eyeotcco", "選択したパートの書き出しエラー · Eyeotcco"));
            dialog.scope.setText(text(
                    "Mobile conversion results for the selected parts. Your score and slurs are unchanged.",
                    "현재 선택한 파트 조합의 모바일 변환 결과입니다. 악보와 이음줄은 변경하지 않습니다.",
                    "現在選択しているパートのモバイル用変換結果です。楽譜とスラーは変更されません。"));
            dialog.formatScope.setText(text(
                    "To check the entire score, choose Slurs → Validate all tracks.",
                    "전체 악보를 확인하려면 ‘이음줄 → 전체 트랙 오류 검증’을 실행하세요.",
                    "楽譜全体を確認するには「スラー → 全トラックを検証」を実行してください。"));
            dialog.displayResult(supplied);
        }
        dialog.setVisible(true);
        return dialog.accepted;
    }

    private void initialize() {
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { closeWhenReady(); }
        });
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        summary.setFont(summary.getFont().deriveFont(java.awt.Font.BOLD, 15f));
        header.add(summary);
        scope.setText(text(
                "Checks every part, including hidden and muted tracks. Your score and slurs are unchanged.",
                "숨김·음소거 트랙을 포함한 모든 파트를 검사합니다. 악보와 이음줄은 변경하지 않습니다.",
                "非表示・ミュートのトラックを含む全パートを検証します。楽譜とスラーは変更されません。"));
        header.add(scope);
        formatScope.setText(mobile
                ? text(
                        "Checking standard MML and mobile export. Timbre boundary notices allow export to continue.",
                        "검사 범위: 기존 MML + 모바일 내보내기. 음색 경계 안내는 내보내기 오류와 구분됩니다.",
                        "検証対象：通常の MML とモバイル用書き出し。音色境界の注意は書き出しを妨げません。")
                : text(
                        "Checking standard MML export. Timbre boundary notices allow export to continue.",
                        "검사 범위: 기존 MML 내보내기. 음색 경계 안내는 내보내기 오류와 구분됩니다.",
                        "検証対象：通常の MML 書き出し。音色境界の注意は書き出しを妨げません。"));
        header.add(formatScope);
        header.add(new JLabel(text(
                "Measure numbers match the piano roll and start at 0. Beats start at 1.",
                "위치의 눈금 번호는 피아노롤 위쪽 숫자와 같습니다(0부터). 박은 1부터 표시합니다.",
                "小節番号はピアノロール上部の目盛りと同じく0から、拍数は1から表示します。")));
        progress.setIndeterminate(true);
        header.add(progress);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 3));
        tools.add(filter);
        tools.add(new JLabel(text("Search", "검색", "検索")));
        tools.add(search);
        tools.add(shownCount);
        header.add(tools);
        content.add(header, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSorter(sorter);
        table.setRowHeight(Math.max(25, table.getFontMetrics(table.getFont()).getHeight() + 8));
        table.setFillsViewportHeight(true);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                    boolean focused, int row, int col) {
                super.getTableCellRendererComponent(t, value, selected, focused, row, col);
                if (!selected) {
                    Severity severity = model.issueAt(t.convertRowIndexToModel(row)).severity();
                    setForeground(col == 0 ? (severity == Severity.ERROR ? errorColor() : adviceColor()) : t.getForeground());
                }
                setToolTipText(value == null ? null : value.toString());
                return this;
            }
        });
        int[] widths = {65, 60, 135, 90, 140, 75, 450};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        table.getSelectionModel().addListSelectionListener(event -> updateSelection());
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event)) jumpToIssue();
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "jumpIssue");
        table.getActionMap().put("jumpIssue", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { jumpToIssue(); }
        });
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        detail.setText(text(
                "Select a result to see its details. Double-click to jump to the corresponding track, part and note.",
                "검사가 끝나면 항목을 선택해 설명을 확인하세요. 더블클릭하면 해당 트랙·파트·음표로 이동합니다.",
                "検証後、項目を選ぶと詳細が表示されます。ダブルクリックで該当するトラック・パート・音符へ移動します。"));
        JSplitPane results = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(detail));
        results.setResizeWeight(0.8);
        results.setBorder(null);
        content.add(results, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        jump.setEnabled(false);
        jump.addActionListener(event -> jumpToIssue());
        buttons.add(jump);
        if (exportRequested) {
            proceed.setEnabled(false);
            proceed.addActionListener(event -> {
                if (!busy && result != null && !result.hasErrors() && view.getMMLScore() == score) {
                    accepted = true;
                    dispose();
                }
            });
            buttons.add(proceed);
        }
        close.setEnabled(false);
        close.addActionListener(event -> closeWhenReady());
        buttons.add(close);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeInspection");
        getRootPane().getActionMap().put("closeInspection", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { closeWhenReady(); }
        });
        filter.addActionListener(event -> applyFilter());
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilter(); }
            public void removeUpdate(DocumentEvent e) { applyFilter(); }
            public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });
        setMinimumSize(new Dimension(760, 440));
        setSize(1120, 620);
        setLocationRelativeTo(getOwner());
    }

    private void startValidation() {
        new SwingWorker<Result, Void>() {
            @Override protected Result doInBackground() {
                return mobile ? ScoreValidation.validate(score, allowNopt) : ScoreValidation.validateNative(score);
            }
            @Override protected void done() {
                try {
                    Result checked = get();
                    if (view.getMMLScore() != score) {
                        displayFailure(text(
                                "The score changed during validation. Close this window and run the check again.",
                                "검사 중 악보가 바뀌었습니다. 창을 닫고 다시 검사해 주세요.",
                                "検証中に楽譜が変更されました。このウィンドウを閉じて検証し直してください。"));
                        return;
                    }
                    displayResult(checked);
                    if (exportRequested && checked.issues().isEmpty()) {
                        accepted = true;
                        dispose();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    displayFailure(text("Validation was interrupted. Run the check again.", "검사가 중단되었습니다. 다시 검사해 주세요.", "検証が中断されました。もう一度実行してください。"));
                } catch (ExecutionException | RuntimeException e) {
                    Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                    displayFailure(text("Could not finish validation. ", "검사를 끝내지 못했습니다. ", "検証を完了できませんでした。") + cause.getClass().getSimpleName() + ": "
                            + String.valueOf(cause.getMessage()));
                }
            }
        }.execute();
    }

    private void displayFailure(String message) {
        displayResult(new Result(List.of(new Issue(Severity.ERROR, "VALIDATION_FAILED", -1, -1, -1, Integer.MIN_VALUE, message)),
                score.getTrackCount(), 0));
    }

    private void displayResult(Result checked) {
        result = checked;
        busy = false;
        progress.setIndeterminate(false);
        progress.setVisible(false);
        model.setResult(checked);
        long advice = checked.issues().stream().filter(issue -> issue.severity() != Severity.ERROR).count();
        summary.setText((suppliedScope ? text("Selected parts: ", "선택 조합: ", "選択したパート：") : "")
                + text("Tracks: %d · Parts: %d — Errors: %d · Warnings and notices: %d",
                        "%d개 트랙 · %d개 파트 검사 완료 — 오류 %d건 · 주의·안내 %d건",
                        "%dトラック・%dパートを検証 — エラー %d件・注意と情報 %d件")
                        .formatted(checked.trackCount(), checked.partCount(), checked.errorCount(), advice));
        summary.setForeground(checked.hasErrors() ? errorColor() : advice > 0 ? adviceColor() : okColor());
        close.setEnabled(true);
        proceed.setEnabled(!checked.hasErrors());
        if (checked.issues().isEmpty()) detail.setText(text(
                "No errors found in the checked parts.\nThese results reflect the current notes.",
                "검사한 범위에서 오류가 발견되지 않았습니다.\n과거 오류 표시와 관계없이 현재 음표를 다시 검사한 결과입니다.",
                "検証した範囲でエラーは見つかりませんでした。\n現在の音符を改めて検証した結果です。"));
        else if (checked.hasErrors()) detail.setText(text(
                "Fix the errors before exporting. Select a result and choose Go to position to find the notes to edit.",
                "오류가 있어 내보내기를 진행할 수 없습니다. 항목을 선택한 뒤 ‘위치로 이동’으로 수정할 곳을 확인하세요.",
                "書き出しの前にエラーを修正してください。項目を選び、「該当箇所へ移動」で修正位置を確認できます。"));
        else detail.setText(text(
                "You can export after reviewing the notices. Crossing a timbre boundary only shifts the octave under certain conditions.",
                "주의·안내 항목은 내보내기를 막지 않습니다. 음색 경계는 모든 조건에서 옥타브가 바뀐다는 뜻이 아닙니다.",
                "注意や情報があっても書き出せます。音色境界をまたぐと常にオクターブが変わるわけではありません。"));
        applyFilter();
        if (table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
    }

    private void closeWhenReady() {
        // Never release the modal owner while a worker still owns the converter's global table.
        if (!busy) dispose();
    }

    private void applyFilter() {
        int kind = filter.getSelectedIndex();
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        sorter.setRowFilter(new RowFilter<IssueTableModel, Integer>() {
            @Override public boolean include(Entry<? extends IssueTableModel, ? extends Integer> row) {
                Issue issue = model.issueAt(row.getIdentifier());
                if (kind == 1 && issue.severity() != Severity.ERROR) return false;
                if (kind == 2 && issue.severity() == Severity.ERROR) return false;
                if (query.isEmpty()) return true;
                if (issue.code().toLowerCase(Locale.ROOT).contains(query)) return true;
                for (int i = 0; i < model.getColumnCount(); i++) {
                    if (String.valueOf(model.getValueAt(row.getIdentifier(), i)).toLowerCase(Locale.ROOT).contains(query)) return true;
                }
                return false;
            }
        });
        shownCount.setText(table.getRowCount() + " / " + model.getRowCount() + text(" results shown", "건 표시", " 件を表示"));
        updateSelection();
    }

    private Issue selectedIssue() {
        int row = table.getSelectedRow();
        return row < 0 ? null : model.issueAt(table.convertRowIndexToModel(row));
    }

    private void updateSelection() {
        Issue issue = selectedIssue();
        jump.setEnabled(!busy && issue != null && issue.trackIndex() >= 0 && issue.trackIndex() < score.getTrackCount());
        jump.setText(issue != null && (issue.partIndex() < 0 || issue.tick() < 0) ? text("Go to track", "해당 트랙으로 이동", "該当トラックへ移動") : text("Go to position", "위치로 이동", "該当箇所へ移動"));
        if (issue != null) {
            detail.setText(severityText(issue.severity()) + " · " + issue.code() + "\n" + issue.message()
                    + (issue.partIndex() < 0 || issue.tick() < 0
                    ? text(
                            "\nThe exact note could not be identified. Open the track to inspect it.",
                            "\n정확한 음표 위치를 특정하지 못했습니다. 트랙을 열어 확인하세요.",
                            "\n該当する音符を特定できませんでした。トラックを開いて確認してください。")
                    : "\n" + positionText(score, issue.tick()) + " · " + noteText(issue.note())
                            + text(" (%d ticks from the start)", " (악보 시작부터 %d tick)", "（曲頭から %d ティック）").formatted(issue.tick())));
            detail.setCaretPosition(0);
        }
    }

    private void jumpToIssue() {
        Issue issue = selectedIssue();
        if (busy || issue == null || !jump.isEnabled()) return;
        if (view.getMMLScore() != score) {
            JOptionPane.showMessageDialog(this, text(
                    "The score has changed. Close this window and run the check again.",
                    "악보가 바뀌었습니다. 창을 닫고 다시 검사해 주세요.",
                    "楽譜が変更されました。このウィンドウを閉じて検証し直してください。"),
                    text("Validate all tracks", "전체 트랙 오류 검증", "全トラックを検証"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        accepted = false;
        dispose();
        view.focusValidationIssue(issue);
    }

    static String severityText(Severity severity) {
        return switch (severity) {
            case ERROR -> text("Error", "오류", "エラー");
            case WARNING -> text("Warning", "주의", "注意");
            case INFO -> text("Info", "안내", "情報");
        };
    }

    static String partText(int part) {
        return switch (part) {
            case 0 -> text("Melody", "멜로디", "メロディ");
            case 1 -> text("Harmony 1", "화음 1", "和音1");
            case 2 -> text("Harmony 2", "화음 2", "和音2");
            case 3 -> text("Song / vocal", "노래·보컬", "歌・ボーカル");
            default -> text("Entire track", "트랙 전체", "トラック全体");
        };
    }

    static String positionText(MMLScore score, int tick) {
        if (tick < 0) return text("Unknown position", "위치 확인 필요", "位置不明");
        Measure measure = new Measure(score, tick);
        int remainder = tick - measure.measuredTick() - measure.getBeat() * measure.getBeatTick();
        return text("Measure %d · Beat %d", "눈금 %d · %d박", "小節 %d・%d拍目").formatted(measure.getMeasure(), measure.getBeat() + 1)
                + (remainder == 0 ? "" : " +" + remainder);
    }

    static String noteText(int note) {
        if (note == Integer.MIN_VALUE) return "—";
        return note < -1 || note >= 108 ? text("Note number ", "음 번호 ", "音符番号 ") + note : MMLNoteEvent.keyToAbsNote(note);
    }

    static final class IssueTableModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLUMNS = {
                text("Severity", "구분", "種別"),
                text("Track", "트랙", "トラック"),
                text("Track name", "트랙 이름", "トラック名"),
                text("Part", "파트", "パート"),
                text("Measure / beat", "눈금·박", "小節・拍"),
                text("Note", "음", "音符"),
                text("Result", "검사 결과", "検証結果")
        };
        private final MMLScore score;
        private List<Issue> issues = List.of();
        IssueTableModel(MMLScore score) { this.score = score; }
        void setResult(Result result) { issues = List.copyOf(result.issues()); fireTableDataChanged(); }
        Issue issueAt(int row) { return issues.get(row); }
        @Override public int getRowCount() { return issues.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int column) { return COLUMNS[column]; }
        @Override public Object getValueAt(int row, int column) {
            Issue issue = issueAt(row);
            boolean trackExists = issue.trackIndex() >= 0 && issue.trackIndex() < score.getTrackCount();
            return switch (column) {
                case 0 -> severityText(issue.severity());
                case 1 -> trackExists ? Integer.toString(issue.trackIndex() + 1) : "—";
                case 2 -> trackExists ? score.getTrack(issue.trackIndex()).getTrackName() : text("Entire score", "악보 전체", "楽譜全体");
                case 3 -> partText(issue.partIndex());
                case 4 -> positionText(score, issue.tick());
                case 5 -> noteText(issue.note());
                case 6 -> issue.message();
                default -> "";
            };
        }
    }
}
