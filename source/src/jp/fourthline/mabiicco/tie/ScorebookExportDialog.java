package jp.fourthline.mabiicco.tie;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.MainFrame;
import jp.fourthline.mabiicco.ui.MMLSeqView;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.TimeSignature;
import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.MMLTicks;

/** Modal, read-only scorebook preparation. All calculation operates on detached data. */
public final class ScorebookExportDialog extends JDialog {
    private static final long serialVersionUID = 1L;
    private static ScorebookExportDialog activeDialog;
    private static final Map<Object, SavedSettings> SESSION_SETTINGS = new WeakHashMap<>();
    private final ExportPanel panel;

    private ScorebookExportDialog(Frame owner, MMLScore score, MMLSeqView view) {
        super(owner, "악보집 분할 · 악보 자르기 · Eyeotcco", true);
        panel = new ExportPanel(score, this::dispose, view == null ? null : new SourceNavigator() {
            @Override public MMLScore currentScore() { return view.getMMLScore(); }
            @Override public boolean focus(ScoreValidation.Issue issue) { return view.focusValidationIssue(issue); }
            @Override public int currentTick() { return (int)Math.min(Integer.MAX_VALUE, Math.max(0L, view.getEditSequencePosition())); }
            @Override public boolean focusTick(int tick) { return view.focusScorebookPosition(tick); }
            @Override public Object documentKey() { return view.getDocumentSessionKey(); }
            @Override public boolean canEditCuts() { return true; }
            @Override public int cutPosition() { return view.getScorebookCutPosition(); }
            @Override public void editCuts(List<Integer> values, int tick, java.util.function.Consumer<List<Integer>> changed, Runnable done) {
                view.beginScorebookCuts(values, tick, changed, done, () -> characterCountInput(view));
            }
            @Override public void commitPlan(MMLScore.ScorebookPlan plan, List<List<Integer>> groups) {
                view.commitScorebookPlan(plan, groups);
            }
            @Override public void reopenForCalculation() {
                show(owner, view.getMMLScore(), view, true);
            }
        }, view == null ? score : view.getDocumentSessionKey(), view == null ? null : view.getDocumentRebuildKey());
        setContentPane(panel);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { panel.closeWhenReady(); }
        });
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "closeScorebook");
        getRootPane().getActionMap().put("closeScorebook", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { panel.closeWhenReady(); }
        });
        var icon = EyeotccoBrand.icon(64);
        if (icon != null) setIconImage(icon.getImage());
        setMinimumSize(new Dimension(850, 660));
        pack();
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(getWidth(), screen.width - 40), Math.min(getHeight(), screen.height - 70));
        setLocationRelativeTo(owner);
    }

    @Override public void dispose() {
        if (panel != null) panel.rememberSettings();
        super.dispose();
    }

    public static void resumeSavedCuts(Frame owner, MMLSeqView view) {
        var plan = view.getMMLScore().getScorebookPlan();
        if (plan == null || !plan.manual()) return;
        view.beginScorebookCuts(plan.cuts(), -1, null, () -> show(owner, view.getMMLScore(), view, true),
                () -> characterCountInput(view));
    }

    public static void show(MainFrame owner) {
        if (owner != null) show(owner, owner.getMMLSeqView().getMMLScore(), owner.getMMLSeqView());
    }

    public static void show(Frame owner, MMLScore score) {
        show(owner, score, null);
    }

    private static void show(Frame owner, MMLScore score, MMLSeqView view) {
        show(owner, score, view, false);
    }

    private static void show(Frame owner, MMLScore score, MMLSeqView view, boolean calculateOnOpen) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        if (score == null) return;
        var sequencer = MabiDLS.getInstance().getSequencer();
        if (sequencer != null && sequencer.isRunning()) {
            JOptionPane.showMessageDialog(owner, "재생을 멈춘 뒤 악보집 분할을 실행해 주세요.",
                    "악보집 분할", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (activeDialog != null) { activeDialog.toFront(); return; }
        if (view != null) view.stopScorebookCuts();
        try {
            activeDialog = new ScorebookExportDialog(owner, score, view);
            if (calculateOnOpen) {
                ScorebookExportDialog opened = activeDialog;
                SwingUtilities.invokeLater(() -> {
                    if (opened.isDisplayable() && (view == null || view.getMMLScore() == score)) opened.panel.startCalculation();
                });
            }
            activeDialog.setVisible(true);
        }
        catch (RuntimeException failure) {
            JOptionPane.showMessageDialog(owner, "악보집 준비 화면을 열지 못했습니다.\n" + concise(failure),
                    "악보집 분할", JOptionPane.ERROR_MESSAGE);
        } finally { activeDialog = null; }
    }

    static String concise(Throwable failure) {
        String text = failure.getMessage();
        return text == null || text.isBlank() ? failure.getClass().getSimpleName() : text;
    }

    /** Only tempo and meter are needed by the splitter and original-position display. */
    static MMLScore timingSnapshot(MMLScore source) {
        MMLScore copy = new MMLScore();
        copy.setTitle(source.getTitle());
        copy.setBaseTime(source.getBaseTime());
        source.getTempoEventList().forEach(tempo -> copy.getTempoEventList().add(tempo.clone()));
        try {
            int whole = MMLTicks.getTick("1");
            for (TimeSignature signature : source.getTimeSignatureList()) {
                copy.addTimeSignature(new TimeSignature(copy, signature.getTickOffset(),
                        signature.getNumTime(), whole / signature.getBaseTick()));
            }
        } catch (MMLException failure) { throw new IllegalArgumentException("박자표를 복사하지 못했습니다.", failure); }
        return copy;
    }

    static String position(MMLScore score, int tick) {
        Measure measure = new Measure(score, tick);
        int remainder = tick - measure.measuredTick() - measure.getBeat() * measure.getBeatTick();
        return "눈금 " + measure.getMeasure() + " · " + (measure.getBeat() + 1) + "박"
                + (remainder == 0 ? "" : " +" + remainder + "틱");
    }

    static String musicalPosition(MMLScore score, int tick) {
        if (tick < 0) return "위치 확인 필요";
        Measure measure = new Measure(score, tick);
        int remainder = tick - measure.measuredTick() - measure.getBeat() * measure.getBeatTick();
        String result = "눈금 " + measure.getMeasure() + " · " + (measure.getBeat() + 1) + "박";
        if (remainder == 0) return result;
        int a = remainder, b = measure.getBeatTick();
        while (b != 0) { int next = a % b; a = b; b = next; }
        return result + " +" + (remainder / a) + "/" + (measure.getBeatTick() / a) + "박";
    }

    interface SourceNavigator {
        MMLScore currentScore();
        boolean focus(ScoreValidation.Issue issue);
        default int currentTick() { return -1; }
        default boolean focusTick(int tick) { return false; }
        default Object documentKey() { return null; }
        default boolean canEditCuts() { return false; }
        default int cutPosition() { return currentTick(); }
        default void editCuts(List<Integer> cuts, int tick, java.util.function.Consumer<List<Integer>> changed, Runnable done) {}
        default void commitPlan(MMLScore.ScorebookPlan plan, List<List<Integer>> groups) {}
        default void reopenForCalculation() {}
    }

    private record TrackSignature(String name, int program, int songProgram, int parts) {
        static TrackSignature of(MMLTrack track) {
            return new TrackSignature(track.getTrackName(), track.getProgram(), track.getSongProgram(), track.getMMLEventList().size());
        }
    }
    private record SavedTrack(WeakReference<MMLTrack> original, TrackSignature signature, List<Integer> assignments) {}
    private record SavedSettings(Object rebuildKey, boolean multiple, int scoreCount, int charLimit, boolean allowNopt,
            boolean allowSustainSplit, List<SavedTrack> tracks, boolean manualCuts, List<Integer> cutTicks, int selectedCutTick) {}

    private static SavedSettings settingsFor(MMLScore score, Object sessionKey, Object rebuildKey) {
        SavedSettings session = SESSION_SETTINGS.get(sessionKey);
        var plan = score.getScorebookPlan();
        if (plan == null) return session;
        var tracks = score.getTrackList().stream().map(track -> new SavedTrack(new WeakReference<>(track),
                TrackSignature.of(track), track.getScorebookGroups())).toList();
        int tick = session != null ? session.selectedCutTick() : plan.cuts().stream().findFirst().orElse(0);
        return new SavedSettings(rebuildKey, plan.multiple(), plan.scoreCount(), plan.charLimit(),
                plan.allowNopt(), plan.allowSustainSplit(), tracks, plan.manual(), plan.cuts(), tick);
    }

    public static void commitCutEdit(MMLSeqView view, List<Integer> cuts) {
        MMLScore score = view.getMMLScore();
        var plan = score.getScorebookPlan();
        if (plan != null) {
            view.commitScorebookPlan(plan.withCuts(cuts), null);
            return;
        }
        SavedSettings saved = SESSION_SETTINGS.get(view.getDocumentSessionKey());
        PartModel parts = new PartModel(score, () -> {});
        if (saved != null) restoreAssignments(parts, saved, score.getTrackList(), view.getDocumentRebuildKey());
        var first = new MMLScore.ScorebookPlan(true, saved != null && saved.multiple(),
                saved == null ? 3 : saved.scoreCount(), saved == null ? 2400 : saved.charLimit(),
                saved != null && saved.allowNopt(), saved != null && saved.allowSustainSplit(), cuts);
        view.commitScorebookPlan(first, captureAssignments(parts, score.getTrackList()).stream()
                .map(SavedTrack::assignments).toList());
    }

    /** Snapshot only the current document's saved export assignment, on the editing thread. */
    static ScorebookCharacterCounter.Input characterCountInput(MMLSeqView view) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        MMLScore score = view.getMMLScore();
        SavedSettings saved = settingsFor(score, view.getDocumentSessionKey(), view.getDocumentRebuildKey());
        var names = new java.util.LinkedHashMap<Integer, String>();
        for (int index = 0; index < score.getTrackCount(); index++) {
            String name = score.getTrack(index).getTrackName();
            names.put(index, name == null || name.isBlank() ? "이름 없는 트랙" : name);
        }
        MMLScore timing = timingSnapshot(score);
        if (saved == null) return new ScorebookCharacterCounter.Input(timing, List.of(),
                ScorebookSplitter.Options.defaults(), Map.copyOf(names), "악보집 분할에서 내보낼 파트를 먼저 선택하세요.");
        var options = new ScorebookSplitter.Options(saved.charLimit(), 20, saved.allowNopt(), saved.allowSustainSplit());
        PartModel parts = new PartModel(score, () -> {});
        boolean uncertain = restoreAssignments(parts, saved, List.copyOf(score.getTrackList()), view.getDocumentRebuildKey());
        String problem = uncertain ? "트랙 구성이 바뀌었습니다. 악보집 분할에서 파트 배정을 확인하세요." : parts.assignmentProblem();
        if (problem == null) SESSION_SETTINGS.put(view.getDocumentSessionKey(), new SavedSettings(view.getDocumentRebuildKey(),
                saved.multiple(), saved.scoreCount(), saved.charLimit(), saved.allowNopt(), saved.allowSustainSplit(),
                captureAssignments(parts, score.getTrackList()), saved.manualCuts(), saved.cutTicks(), saved.selectedCutTick()));
        return new ScorebookCharacterCounter.Input(timing, problem == null ? parts.groups() : List.of(),
                options, Map.copyOf(names), problem);
    }

    private static List<SavedTrack> captureAssignments(PartModel parts, List<MMLTrack> tracks) {
        List<SavedTrack> savedTracks = new ArrayList<>();
        for (int trackIndex = 0; trackIndex < tracks.size(); trackIndex++) {
            MMLTrack track = tracks.get(trackIndex);
            List<Integer> assignments = new ArrayList<>();
            for (int p = 0; p < Math.min(3, track.getMMLEventList().size()); p++) {
                int assignment = -1;
                for (int row = 0; row < parts.sources.size(); row++) {
                    var source = parts.sources.get(row);
                    if (source.trackIndex() == trackIndex && source.partIndex() == p && parts.checked[row]) assignment = parts.assignment[row];
                }
                assignments.add(assignment);
            }
            savedTracks.add(new SavedTrack(new WeakReference<>(track), TrackSignature.of(track), List.copyOf(assignments)));
        }
        return List.copyOf(savedTracks);
    }

    /** Shared by reopening the dialog and live counts; never guess a replaced track's destination. */
    private static boolean restoreAssignments(PartModel parts, SavedSettings saved, List<MMLTrack> tracks, Object rebuildKey) {
        parts.multiple = saved.multiple(); parts.groupCount = saved.multiple() ? saved.scoreCount() : 1;
        java.util.Arrays.fill(parts.checked, false); java.util.Arrays.fill(parts.assignment, -1);
        int[] mapping = new int[saved.tracks().size()]; java.util.Arrays.fill(mapping, -1);
        boolean anyOriginalSurvives = false;
        for (int old = 0; old < saved.tracks().size(); old++) {
            MMLTrack original = saved.tracks().get(old).original().get();
            for (int current = 0; current < tracks.size(); current++) if (original == tracks.get(current)) {
                mapping[old] = current; anyOriginalSurvives = true; break;
            }
        }
        // Undo/redo rebuilds all tracks. Match unique identities only after such a reconstruction.
        if (!anyOriginalSurvives && rebuildKey != null && saved.rebuildKey() != rebuildKey)
            for (int old = 0; old < saved.tracks().size(); old++) {
                TrackSignature signature = saved.tracks().get(old).signature();
                long oldCount = saved.tracks().stream().filter(track -> track.signature().equals(signature)).count();
                int found = -1, currentCount = 0;
                for (int current = 0; current < tracks.size(); current++) if (TrackSignature.of(tracks.get(current)).equals(signature)) {
                    found = current; currentCount++;
                }
                if (oldCount == 1 && currentCount == 1) mapping[old] = found;
            }
        boolean uncertain = false;
        for (int old = 0; old < saved.tracks().size(); old++) {
            var prior = saved.tracks().get(old);
            if (mapping[old] < 0) {
                if (prior.assignments().stream().anyMatch(assignment -> assignment >= 0)) uncertain = true;
                continue;
            }
            for (int row = 0; row < parts.sources.size(); row++) {
                var source = parts.sources.get(row);
                if (source.trackIndex() != mapping[old] || source.partIndex() >= prior.assignments().size()) continue;
                int assignment = prior.assignments().get(source.partIndex());
                if (assignment >= 0 && assignment < parts.groupCount) { parts.checked[row] = true; parts.assignment[row] = assignment; }
            }
        }
        return uncertain;
    }

    /** Raw state only: serialization would normalize ties and may regenerate MML. */
    private static List<Object> sourceState(MMLScore score) {
        List<Object> state = new ArrayList<>();
        state.add(score.getBaseTime());
        state.add(String.valueOf(score.getTitle()));
        state.add(score.getTempoEventList().stream().map(Object::toString).toList());
        state.add(score.getTimeSignatureList().stream().map(Object::toString).toList());
        state.add(score.getTrackCount());
        for (var track : score.getTrackList()) {
            state.add(String.valueOf(track.getTrackName()));
            state.add(track.getProgram()); state.add(track.getSongProgram());
            state.add(track.getVolume()); state.add(track.getPanpot());
            state.add(track.getMMLEventList().size());
            for (int p = 0; p < track.getMMLEventList().size(); p++) {
                state.add(track.getStartOffset(p));
                var part = track.getMMLEventAtIndex(p);
                state.add(part.getMMLNoteEventList().size());
                for (MMLNoteEvent note : part.getMMLNoteEventList()) {
                    state.add(note.clone()); state.add(note.getPreservedTieOffsets()); state.add(note.isMute());
                }
            }
        }
        return List.copyOf(state);
    }

    /** Kept separate from JDialog so layout and state transitions can be checked offscreen. */
    static final class ExportPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private final MMLScore timing;
        private final MMLScore sourceScore;
        private final List<Object> originalState;
        private final SourceNavigator navigator;
        private final Object sessionKey;
        private final Object rebuildKey;
        private final List<MMLTrack> tracksAtOpen;
        private final Runnable closeAction;
        private final PartModel parts;
        private List<Integer> cutTicks = List.of();
        private int selectedCutTick;
        private final JComboBox<String> cutMode = new JComboBox<>(new String[]{"자동 분할", "직접 자르기"});
        private final JButton adoptAutomaticCuts = new JButton("계산된 위치 조정");
        private final JButton editCuts = new JButton("악보에서 자르기");
        private final JLabel cutSummary = new JLabel();
        private JSplitPane mainSplit;
        private final JTable partTable;
        private final PageModel pages;
        private final JTable pageTable;
        private final ProblemModel problems;
        private final JTable problemTable;
        private final JButton jump = new JButton("위치로 이동");
        private final JTextArea problemDetails = new JTextArea(3, 40);
        private final JPanel resultViews = new JPanel(new CardLayout());
        private final JPanel bookRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        private final JLabel selection = new JLabel();
        private final JLabel status = new JLabel("분할할 파트를 고른 뒤 ‘분할 계산’을 누르세요.");
        private final JTextArea details = new JTextArea(2, 30);
        private final JProgressBar progress = new JProgressBar();
        private final JSpinner limit = new JSpinner(new SpinnerNumberModel(2400, 1, 2400, 100));
        private final JComboBox<String> mode = new JComboBox<>(new String[]{"악보 하나 (최대 6파트)", "다악보 동시 연주"});
        private final JSpinner scoreCount = new JSpinner(new SpinnerNumberModel(3, 2, 24, 1));
        private final JLabel scoreCountLabel = new JLabel("동시 악보 수");
        private final JComboBox<Integer> assignmentEditor = new JComboBox<>();
        private final JButton assignAutomatically = new JButton("트랙별 자동 배정");
        private final JComboBox<String> book = new JComboBox<>();
        private final JButton selectSounding = new JButton("음표 있는 파트 모두 선택");
        private final JCheckBox allowNopt = new JCheckBox("음 번호로 글자 수 줄이기");
        private final JCheckBox allowSustainSplit = new JCheckBox("긴 음·이음줄 도중 분할 허용 (다음 장에서 다시 발음)");
        private final JTabbedPane preview = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
        private final JButton calculate = new JButton("분할 계산");
        private final JButton repairAndCalculate = new JButton("미세 길이 보정 후 분할");
        private java.util.function.Predicate<JComponent> confirmTimingRepair = content -> JOptionPane.showConfirmDialog(this,
                content, "분할용 사본 길이 보정 확인", JOptionPane.OK_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE) == JOptionPane.OK_OPTION;
        private final JButton cancel = new JButton("계산 취소");
        private final JButton copy = new JButton("현재 탭 복사");
        private final JButton save = new JButton("전체 악보 저장…");
        private final JButton close = new JButton("닫기");
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final Timer elapsedTimer = new Timer(1000, event -> updateBusyStatus());
        private final List<String> previewTexts = new ArrayList<>();
        private ScorebookSplitter.Result result;
        private ScorebookSplitter.Options resultOptions;
        private ScorebookTimingRepair.Preview repairPreview;
        private List<ScorebookTimingRepair.Change> resultCorrections = List.of();
        private boolean busy;
        private boolean closeRequested;
        private long busyStartedNanos;
        private String busyMessage;
        private boolean restoringSettings;

        ExportPanel(MMLScore score, Runnable closeAction) {
            this(score, closeAction, null);
        }

        ExportPanel(MMLScore score, Runnable closeAction, SourceNavigator navigator) {
            this(score, closeAction, navigator, null, null);
        }

        ExportPanel(MMLScore score, Runnable closeAction, SourceNavigator navigator, Object sessionKey, Object rebuildKey) {
            super(new BorderLayout(8, 9));
            this.timing = timingSnapshot(score);
            this.sourceScore = score;
            this.originalState = sourceState(score);
            this.navigator = navigator;
            this.selectedCutTick = navigator == null ? 0 : Math.max(0, navigator.currentTick());
            this.sessionKey = sessionKey;
            this.rebuildKey = rebuildKey;
            this.tracksAtOpen = List.copyOf(score.getTrackList());
            this.closeAction = closeAction;
            this.parts = new PartModel(score, this::invalidateResult);
            this.partTable = new JTable(parts);
            this.pages = new PageModel(timing);
            this.pageTable = new JTable(pages);
            this.problems = new ProblemModel(timing, score.getTrackList().stream().map(track -> String.valueOf(track.getTrackName())).toList());
            this.problemTable = new JTable(problems);
            setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
            setPreferredSize(new Dimension(1040, 790));
            initialize();
            restoreSettings();
            updateRepairPreview();
            updateSelection();
            updateButtons();
        }

        private void initialize() {
            JPanel heading = new JPanel();
            heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
            JLabel title = new JLabel("악보집 만들기");
            title.setFont(title.getFont().deriveFont(Font.BOLD, 17f));
            heading.add(title);
            heading.add(new JLabel("각 악보는 멜로디와 화음을 합쳐 최대 6파트 · 20장입니다."));
            add(heading, BorderLayout.NORTH);

            JPanel input = new JPanel(new BorderLayout(0, 5));
            selection.setBorder(BorderFactory.createEmptyBorder(2, 0, 1, 0));
            JPanel inputHeading = new JPanel(new BorderLayout());
            inputHeading.add(selection, BorderLayout.CENTER);
            JPanel selectionActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            selectionActions.add(assignAutomatically);
            selectionActions.add(selectSounding);
            inputHeading.add(selectionActions, BorderLayout.EAST);
            input.add(inputHeading, BorderLayout.NORTH);
            configureTable(partTable);
            partTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
            partTable.setAutoCreateRowSorter(false);
            partTable.setDefaultRenderer(Object.class, new TooltipRenderer());
            partTable.getColumnModel().getColumn(0).setMaxWidth(45);
            partTable.getColumnModel().getColumn(1).setPreferredWidth(60);
            partTable.getColumnModel().getColumn(2).setPreferredWidth(310);
            partTable.getColumnModel().getColumn(3).setPreferredWidth(100);
            partTable.getColumnModel().getColumn(4).setPreferredWidth(220);
            partTable.getColumnModel().getColumn(5).setPreferredWidth(70);
            partTable.getColumnModel().getColumn(6).setPreferredWidth(115);
            partTable.getColumnModel().getColumn(7).setPreferredWidth(90);
            assignmentEditor.setRenderer(new DefaultListCellRenderer() {
                private static final long serialVersionUID = 1L;
                @Override public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected, boolean focused) {
                    return super.getListCellRendererComponent(list, value == null ? "미배정" : "악보 " + value, index, selected, focused);
                }
            });
            partTable.getColumnModel().getColumn(6).setCellEditor(new DefaultCellEditor(assignmentEditor));
            partTable.getColumnModel().getColumn(6).setCellRenderer(new DefaultTableCellRenderer() {
                private static final long serialVersionUID = 1L;
                @Override protected void setValue(Object value) { setText(value == null ? "—" : "악보 " + value); }
            });
            JScrollPane inputs = new JScrollPane(partTable);
            inputs.setColumnHeaderView(partTable.getTableHeader());
            inputs.setPreferredSize(new Dimension(980, 142));
            input.add(inputs, BorderLayout.CENTER);
            JPanel options = new JPanel();
            options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
            JPanel first = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 1));
            first.add(mode);
            first.add(scoreCountLabel);
            scoreCount.setPreferredSize(new Dimension(68, 28));
            first.add(scoreCount);
            options.add(first);
            JPanel limits = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 1));
            limits.add(new JLabel("파트당 글자 수"));
            limit.setPreferredSize(new Dimension(85, 28));
            limits.add(limit);
            limits.add(allowNopt);
            allowNopt.setToolTipText("모바일 내보내기의 N 명령 최적화 옵션입니다. 바꾸면 다시 분할합니다.");
            options.add(limits);
            JPanel second = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 1));
            second.add(allowSustainSplit);
            options.add(second);
            input.add(options, BorderLayout.SOUTH);

            JPanel preparation = new JPanel(new BorderLayout(0, 4));
            JPanel cutOptions = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 1));
            cutOptions.add(new JLabel("자르는 방법"));
            cutOptions.add(cutMode);
            cutOptions.add(editCuts);
            cutOptions.add(cutSummary);
            preparation.add(cutOptions, BorderLayout.NORTH);
            preparation.add(input, BorderLayout.CENTER);
            preparation.setPreferredSize(new Dimension(980, 300));
            editCuts.setToolTipText("노트 화면으로 돌아가 템포 위의 선택 바에서 자를 위치를 고릅니다.");
            adoptAutomaticCuts.setToolTipText("계산된 분할점을 실제 악보 위에서 조정합니다.");

            JPanel output = new JPanel(new BorderLayout(0, 6));
            JPanel resultHeading = new JPanel();
            resultHeading.setLayout(new BoxLayout(resultHeading, BoxLayout.Y_AXIS));
            status.setFont(status.getFont().deriveFont(Font.BOLD));
            resultHeading.add(status);
            progress.setPreferredSize(new Dimension(800, 5));
            progress.setVisible(false);
            resultHeading.add(progress);
            details.setEditable(false);
            details.setLineWrap(true);
            details.setWrapStyleWord(true);
            details.setOpaque(false);
            details.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
            details.setText("기본 설정은 음과 이음줄을 끊지 않는 위치에서 나눕니다. 눈금 번호는 피아노롤과 같이 0부터, 박은 1부터 표시합니다.");
            JScrollPane detailScroll = new JScrollPane(details);
            detailScroll.setBorder(BorderFactory.createEmptyBorder());
            detailScroll.setOpaque(false);
            detailScroll.getViewport().setOpaque(false);
            detailScroll.setPreferredSize(new Dimension(800, 43));
            resultHeading.add(detailScroll);
            bookRow.add(new JLabel("미리 볼 악보"));
            book.setPreferredSize(new Dimension(210, 27));
            bookRow.add(book);
            bookRow.add(adoptAutomaticCuts);
            resultHeading.add(bookRow);
            output.add(resultHeading, BorderLayout.NORTH);
            configureTable(pageTable);
            pageTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            pageTable.setDefaultRenderer(Object.class, new TooltipRenderer());
            int[] widths = {42, 180, 180, 80, 310, 52};
            for (int i = 0; i < widths.length; i++) pageTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            JScrollPane pageScroll = new JScrollPane(pageTable);
            pageScroll.setColumnHeaderView(pageTable.getTableHeader());
            pageScroll.setPreferredSize(new Dimension(980, 130));
            preview.setPreferredSize(new Dimension(980, 184));
            JSplitPane resultSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, pageScroll, preview);
            resultSplit.setResizeWeight(0.45);
            resultSplit.setBorder(BorderFactory.createEmptyBorder());
            resultSplit.setContinuousLayout(true);
            resultViews.add(resultSplit, "pages");
            resultViews.add(problemPanel(), "problems");
            output.add(resultViews, BorderLayout.CENTER);
            mainSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, preparation, output);
            mainSplit.setResizeWeight(0.45);
            mainSplit.setBorder(BorderFactory.createEmptyBorder());
            mainSplit.setContinuousLayout(true);
            add(mainSplit, BorderLayout.CENTER);

            JPanel actions = new JPanel(new BorderLayout());
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
            left.add(calculate);
            left.add(repairAndCalculate);
            left.add(cancel);
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 7, 0));
            right.add(copy);
            right.add(save);
            right.add(close);
            actions.add(left, BorderLayout.WEST);
            actions.add(right, BorderLayout.EAST);
            add(actions, BorderLayout.SOUTH);

            limit.addChangeListener(event -> invalidateResult());
            allowNopt.addActionListener(event -> invalidateResult());
            allowSustainSplit.addActionListener(event -> invalidateResult());
            cutMode.addActionListener(event -> {
                if (restoringSettings) return;
                invalidateResult();
                if (manualCuts()) editCutsOnScore();
            });
            editCuts.addActionListener(event -> editCutsOnScore());
            adoptAutomaticCuts.addActionListener(event -> adoptCalculatedCuts());
            mode.addActionListener(event -> {
                if (restoringSettings) return;
                if (partTable.isEditing()) partTable.getCellEditor().cancelCellEditing();
                parts.setGrouping(mode.getSelectedIndex() == 1, (Integer)scoreCount.getValue());
                if (parts.multiple && parts.selected().size() > parts.groupCount * 6)
                    scoreCount.setValue(Math.min(24, (parts.selected().size() + 5) / 6));
                updateGroupingControls();
                invalidateResult();
            });
            scoreCount.addChangeListener(event -> {
                if (restoringSettings) return;
                if (partTable.isEditing()) partTable.getCellEditor().cancelCellEditing();
                parts.setGrouping(mode.getSelectedIndex() == 1, (Integer)scoreCount.getValue());
                updateGroupingControls();
                invalidateResult();
            });
            selectSounding.addActionListener(event -> parts.selectSounding());
            assignAutomatically.addActionListener(event -> { parts.assignAutomatically(); invalidateResult(); });
            book.addActionListener(event -> {
                pages.setBookIndex(Math.max(0, book.getSelectedIndex()));
                updatePreview();
            });
            calculate.addActionListener(event -> startCalculation());
            repairAndCalculate.addActionListener(event -> confirmRepair());
            cancel.addActionListener(event -> requestCancel());
            close.addActionListener(event -> closeWhenReady());
            copy.addActionListener(event -> copyCurrent());
            save.addActionListener(event -> chooseExportDirectory());
            pageTable.getSelectionModel().addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) updatePreview(); });
            preview.addChangeListener(event -> updateButtons());
            updateGroupingControls();
            updateCutControls();
        }

        private boolean manualCuts() { return cutMode.getSelectedIndex() == 1; }

        private void updateCutControls() {
            cutMode.setEnabled(!busy);
            cutSummary.setText(manualCuts()
                    ? cutTicks.size() + "곳 선택 · " + (cutTicks.size() + 1) + "장"
                    : "글자 수에 맞춰 나눕니다.");
            cutSummary.setToolTipText("직접 자르기는 지정한 위치를 이동하거나 분할점을 추가하지 않습니다. 분할점이 없으면 한 장으로 검증합니다.");
            editCuts.setVisible(manualCuts());
            editCuts.setEnabled(!busy && navigator != null && navigator.canEditCuts());
        }

        private boolean sameDocument() {
            return navigator != null && (sessionKey == null
                    ? navigator.currentScore() == sourceScore : navigator.documentKey() == sessionKey);
        }

        private void editCutsOnScore() {
            if (busy || navigator == null || !navigator.canEditCuts()) {
                details.setText("원본 편집 창에서 악보집 분할을 열면 악보 위에서 자를 수 있습니다.");
                return;
            }
            if (!sourceUnchanged()) {
                details.setText("원본 악보가 바뀌었습니다. 이 창을 닫고 다시 열어 주세요.");
                return;
            }
            var sequencer = MabiDLS.getInstance().getSequencer();
            if (sequencer != null && sequencer.isRunning()) {
                details.setText("재생을 멈춘 뒤 원본 위치로 이동해 주세요.");
                return;
            }
            if (!manualCuts()) {
                restoringSettings = true;
                try { cutMode.setSelectedIndex(1); } finally { restoringSettings = false; }
            }
            rememberSettings();
            closeAction.run();
            // The modal nested event loop must unwind before entering the main editor.
            SwingUtilities.invokeLater(() -> {
                if (!sameDocument()) return;
                navigator.editCuts(cutTicks, selectedCutTick, values -> {
                    if (!sameDocument()) return;
                    cutTicks = List.copyOf(values);
                    selectedCutTick = Math.max(0, navigator.cutPosition());
                    rememberCutPlanOnly();
                }, () -> {
                    if (!sameDocument()) return;
                    selectedCutTick = Math.max(0, navigator.cutPosition());
                    rememberCutPlanOnly();
                    navigator.reopenForCalculation();
                });
            });
        }

        /** Do not overwrite settings changed in a newly opened dialog while the bar was active. */
        private void rememberCutPlanOnly() {
            if (sessionKey == null) return;
            SavedSettings previous = SESSION_SETTINGS.get(sessionKey);
            if (previous == null) return;
            SESSION_SETTINGS.put(sessionKey, new SavedSettings(previous.rebuildKey(), previous.multiple(),
                    previous.scoreCount(), previous.charLimit(), previous.allowNopt(), previous.allowSustainSplit(),
                    previous.tracks(), true, List.copyOf(cutTicks), selectedCutTick));
        }

        private void adoptCalculatedCuts() {
            if (busy || result == null) return;
            boolean hadCorrections = !resultCorrections.isEmpty();
            List<Integer> adopted = result.pages().stream().limit(Math.max(0, result.pages().size() - 1))
                    .map(ScorebookSplitter.Page::endTick).toList();
            restoringSettings = true;
            try {
                cutMode.setSelectedIndex(1);
                cutTicks = List.copyOf(adopted);
                if (!adopted.isEmpty()) selectedCutTick = adopted.get(0);
            } finally { restoringSettings = false; }
            invalidateResult();
            details.setText("계산된 위치를 가져왔습니다. 쉬는 곳이나 프레이즈 끝으로 옮긴 뒤 다시 계산하세요. 지정한 위치에서만 자릅니다."
                    + (hadCorrections ? "\n이전 사본의 길이 보정은 재사용하지 않습니다. 필요하면 ‘미세 길이 보정 후 분할’에서 내용을 다시 확인하세요." : ""));
            editCutsOnScore();
        }

        private static void configureTable(JTable table) {
            table.setFillsViewportHeight(true);
            table.setRowHeight(Math.max(26, table.getFontMetrics(table.getFont()).getHeight() + 8));
            table.getTableHeader().setReorderingAllowed(false);
            table.setShowVerticalLines(false);
        }

        private JPanel problemPanel() {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.add(new JLabel("오류 더블클릭·Enter: 음표 오류는 원본으로, 자르기 오류는 분할점으로 이동합니다. 눈금은 0부터, 박은 1부터입니다."), BorderLayout.NORTH);
            configureTable(problemTable);
            problemTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            problemTable.setDefaultRenderer(Object.class, new TooltipRenderer());
            int[] widths = {155, 75, 330, 75, 365};
            for (int i = 0; i < widths.length; i++) problemTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            problemTable.getSelectionModel().addListSelectionListener(event -> updateProblemSelection());
            problemTable.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent event) {
                    int row = problemTable.rowAtPoint(event.getPoint());
                    if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && row >= 0) {
                        problemTable.setRowSelectionInterval(row, row);
                        jumpToProblem();
                    }
                }
            });
            problemTable.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "jumpProblem");
            problemTable.getActionMap().put("jumpProblem", new AbstractAction() {
                private static final long serialVersionUID = 1L;
                @Override public void actionPerformed(ActionEvent event) { jumpToProblem(); }
            });
            JScrollPane tableScroll = new JScrollPane(problemTable);
            tableScroll.setColumnHeaderView(problemTable.getTableHeader());
            panel.add(tableScroll, BorderLayout.CENTER);
            problemDetails.setEditable(false);
            problemDetails.setLineWrap(true);
            problemDetails.setWrapStyleWord(true);
            JPanel detail = new JPanel(new BorderLayout(8, 0));
            detail.add(new JScrollPane(problemDetails), BorderLayout.CENTER);
            jump.setEnabled(false);
            jump.addActionListener(event -> jumpToProblem());
            JPanel action = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            action.add(jump);
            detail.add(action, BorderLayout.EAST);
            panel.add(detail, BorderLayout.SOUTH);
            return panel;
        }

        private ScorebookSplitter.Problem selectedProblem() {
            int row = problemTable.getSelectedRow();
            return row < 0 || row >= problems.getRowCount() ? null : problems.at(problemTable.convertRowIndexToModel(row));
        }

        private boolean hasTarget(ScorebookSplitter.Problem problem) {
            if (problem == null || problem.trackIndex() < 0 || problem.trackIndex() >= sourceScore.getTrackCount()
                    || problem.partIndex() < 0 || problem.partIndex() >= 3 || problem.noteTick() < 0 || problem.note() == Integer.MIN_VALUE) return false;
            return sourceScore.getTrack(problem.trackIndex()).getMMLEventAtIndex(problem.partIndex()).getMMLNoteEventList().stream()
                    .anyMatch(note -> note.getTickOffset() == problem.noteTick() && note.getNote() == problem.note());
        }

        private boolean isCutProblem(ScorebookSplitter.Problem problem) {
            return problem != null && problem.code() != null && problem.code().startsWith("MANUAL_");
        }

        private void jumpToCutProblem(ScorebookSplitter.Problem problem) {
            int tick = Math.max(0, problem.startTick());
            if (!cutTicks.contains(tick) && cutTicks.contains(problem.endTick())) tick = problem.endTick();
            else if (problem.startTick() < 0 && !cutTicks.isEmpty()) tick = cutTicks.get(0);
            selectedCutTick = tick;
            details.setText(problem.message() + "\n선택된 구간의 분할점을 옮기거나 추가·삭제한 뒤 다시 계산하세요. 원본 음표는 변경하지 않습니다.");
            editCutsOnScore();
        }

        private void updateProblemSelection() {
            var problem = selectedProblem();
            jump.setText(isCutProblem(problem) ? "자르기 위치로 이동" : "위치로 이동");
            jump.setEnabled(!busy && (isCutProblem(problem) ? navigator != null && navigator.canEditCuts() : navigator != null && hasTarget(problem)));
            if (problem == null) { problemDetails.setText(""); return; }
            if (isCutProblem(problem)) {
                problemDetails.setText(problem.message() + "\n확인할 구간: " + problems.range(problem)
                        + "\n더블클릭·Enter로 악보 위 선택 바에서 위치를 조정하세요.");
                problemDetails.setCaretPosition(0);
                return;
            }
            problemDetails.setText(problem.message() + "\n오류 구간: " + problems.range(problem)
                    + (hasTarget(problem) ? "\n수정할 음: " + ScoreValidationDialog.noteText(problem.note())
                            + " · " + musicalPosition(timing, problem.noteTick())
                            + (navigator == null ? " (원본 편집 창에서 다시 열어 주세요.)" : " — 이동 후 음표 길이와 앞뒤 간격을 확인하세요.")
                            : "\n정확한 원본 음표를 특정하지 못해 자동으로 이동할 수 없습니다."));
            problemDetails.setCaretPosition(0);
        }

        private boolean sourceUnchanged() {
            return navigator != null && navigator.currentScore() == sourceScore && originalState.equals(sourceState(sourceScore));
        }

        private void jumpToProblem() {
            var problem = selectedProblem();
            if (busy || !jump.isEnabled()) return;
            if (isCutProblem(problem)) { jumpToCutProblem(problem); return; }
            if (!hasTarget(problem)) return;
            if (!sourceUnchanged()) {
                problemDetails.setText("원본 악보가 바뀌었습니다. 이 창을 닫고 다시 분할 계산해 주세요.");
                jump.setEnabled(false);
                return;
            }
            var notes = sourceScore.getTrack(problem.trackIndex()).getMMLEventAtIndex(problem.partIndex()).getMMLNoteEventList();
            boolean targetExists = notes.stream().anyMatch(note -> note.getTickOffset() == problem.noteTick() && note.getNote() == problem.note());
            if (!targetExists) {
                problemDetails.setText("해당 원본 음표를 찾지 못했습니다. 이 창을 닫고 다시 분할 계산해 주세요.");
                jump.setEnabled(false);
                return;
            }
            var sequencer = MabiDLS.getInstance().getSequencer();
            if (sequencer != null && sequencer.isRunning()) {
                problemDetails.setText("재생을 멈춘 뒤 위치로 이동해 주세요.");
                return;
            }
            ScoreValidation.Issue issue = new ScoreValidation.Issue(ScoreValidation.Severity.ERROR, problem.code(),
                    problem.trackIndex(), problem.partIndex(), problem.noteTick(), problem.note(), problem.message());
            closeAction.run();
            navigator.focus(issue);
        }

        private void showProblems(List<ScorebookSplitter.Problem> locations, List<String> errors) {
            problems.setProblems(locations, errors);
            bookRow.setVisible(false);
            ((CardLayout)resultViews.getLayout()).show(resultViews, "problems");
            if (problems.getRowCount() > 0) problemTable.setRowSelectionInterval(0, 0);
            updateProblemSelection();
        }

        private void updateSelection() {
            int count = parts.selected().size();
            selection.setText("선택 " + count + "파트 · 악보 " + parts.groupCount + "개 · 배정 순서를 모든 장에서 유지합니다.");
            selectSounding.setEnabled(!busy && (parts.multiple || parts.soundingCount() <= 6));
        }

        private void updateGroupingControls() {
            boolean multiple = mode.getSelectedIndex() == 1;
            scoreCountLabel.setVisible(multiple);
            scoreCount.setVisible(multiple);
            scoreCount.setEnabled(multiple && !busy);
            assignAutomatically.setVisible(multiple);
            assignAutomatically.setEnabled(multiple && !busy);
            assignmentEditor.removeAllItems();
            for (int i = 1; i <= parts.groupCount; i++) assignmentEditor.addItem(i);
            revalidate();
        }

        private void invalidateResult() {
            if (restoringSettings) return;
            if (busy) return;
            result = null;
            resultOptions = null;
            resultCorrections = List.of();
            pages.setPages(List.of());
            previewTexts.clear();
            preview.removeAll();
            book.removeAllItems();
            problems.setProblems(List.of(), List.of());
            bookRow.setVisible(true);
            ((CardLayout)resultViews.getLayout()).show(resultViews, "pages");
            status.setText("설정을 확인하고 ‘분할 계산’을 누르세요.");
            String problem = parts.assignmentProblem();
            details.setText(problem == null
                    ? (manualCuts() ? "악보에서 선택한 위치대로 자릅니다. 바꾸려면 ‘악보에서 자르기’를 누르세요."
                            : "각 악보의 배정과 입력 파트를 확인하세요. 기본 설정은 긴 음과 이음줄을 끊지 않는 위치에서 나눕니다.")
                    : problem);
            updateCutControls();
            updateSelection();
            updateRepairPreview();
            updateButtons();
        }

        private void updateRepairPreview() {
            repairPreview = parts.assignmentProblem() == null ? ScorebookTimingRepair.prepare(parts.groups()) : null;
        }

        private void confirmRepair() {
            if (busy || !commitCalculationSettings() || repairPreview == null || repairPreview.changes().isEmpty()) return;
            ScorebookTimingRepair.Preview proposed = repairPreview;
            JTextArea text = new JTextArea(repairDescription(timing, proposed.changes()));
            text.setEditable(false); text.setLineWrap(true); text.setWrapStyleWord(true); text.setCaretPosition(0);
            JScrollPane scroll = new JScrollPane(text); scroll.setPreferredSize(new Dimension(720, 360));
            if (confirmTimingRepair.test(scroll)) startRepairedCalculation(proposed);
        }

        void startRepairedCalculation(ScorebookTimingRepair.Preview approved) {
            if (approved == null || approved.changes().isEmpty()) return;
            startCalculation(approved);
        }

        static String repairDescription(MMLScore timing, List<ScorebookTimingRepair.Change> changes) {
            StringBuilder text = new StringBuilder("원본 악보는 변경하지 않습니다. 이번 분할용 사본에서만 아래 음표의 끝을 조금 조정합니다.\n");
            text.append("음표 시작·템포·전체 종료 위치는 유지합니다. 다른 문제가 남아 있으면 분할이 중단될 수 있습니다.\n\n");
            for (var change : changes) {
                int cursor = Math.min(change.oldEnd(), change.newEnd()), end = Math.max(change.oldEnd(), change.newEnd());
                double milliseconds = 0;
                while (cursor < end) {
                    int next = end;
                    for (var tempo : timing.getTempoEventList()) if (tempo.getTickOffset() > cursor && tempo.getTickOffset() < next) next = tempo.getTickOffset();
                    milliseconds += (next - cursor) * 60000.0 / (96.0 * timing.getTempoOnTick(cursor));
                    cursor = next;
                }
                text.append(change.trackIndex() + 1).append("번 트랙 · ").append(ScoreValidationDialog.partText(change.partIndex()))
                        .append(" · ").append(ScoreValidationDialog.noteText(change.note())).append(" · ").append(musicalPosition(timing, change.noteTick())).append('\n')
                        .append("음 끝: ").append(musicalPosition(timing, change.oldEnd())).append(" → ").append(musicalPosition(timing, change.newEnd()))
                        .append(" (약 ").append(String.format(java.util.Locale.ROOT, "%.2f", milliseconds)).append("밀리초 ")
                        .append(change.newEnd() < change.oldEnd() ? "짧아짐" : "길어짐").append(")\n\n");
            }
            return text.toString();
        }

        private void rememberSettings() {
            if (sessionKey == null) return;
            if (partTable.isEditing()) partTable.getCellEditor().stopCellEditing();
            try { limit.commitEdit(); } catch (java.text.ParseException ignored) { }
            try { scoreCount.commitEdit(); } catch (java.text.ParseException ignored) { }
            List<SavedTrack> savedTracks = captureAssignments(parts, tracksAtOpen);
            SESSION_SETTINGS.put(sessionKey, new SavedSettings(rebuildKey, parts.multiple, (Integer)scoreCount.getValue(),
                    (Integer)limit.getValue(), allowNopt.isSelected(), allowSustainSplit.isSelected(), List.copyOf(savedTracks),
                    manualCuts(), List.copyOf(cutTicks), selectedCutTick));
            if (navigator != null && navigator.currentScore() == sourceScore
                    && (sourceScore.getScorebookPlan() != null || !cutTicks.isEmpty())) {
                var plan = new MMLScore.ScorebookPlan(manualCuts(), parts.multiple, (Integer)scoreCount.getValue(),
                        (Integer)limit.getValue(), allowNopt.isSelected(), allowSustainSplit.isSelected(), cutTicks);
                navigator.commitPlan(plan, savedTracks.stream().map(SavedTrack::assignments).toList());
            }
        }

        private void restoreSettings() {
            SavedSettings saved = settingsFor(sourceScore, sessionKey, rebuildKey);
            if (saved == null) return;
            restoringSettings = true;
            boolean uncertain = false;
            try {
                mode.setSelectedIndex(saved.multiple() ? 1 : 0);
                scoreCount.setValue(saved.scoreCount()); limit.setValue(saved.charLimit());
                allowNopt.setSelected(saved.allowNopt()); allowSustainSplit.setSelected(saved.allowSustainSplit());
                cutMode.setSelectedIndex(saved.manualCuts() ? 1 : 0);
                cutTicks = navigator != null && navigator.documentKey() != null && sourceScore.getScorebookPlan() == null
                        ? List.of() : List.copyOf(saved.cutTicks());
                if (saved.manualCuts() || !saved.cutTicks().isEmpty()) selectedCutTick = saved.selectedCutTick();
                uncertain = restoreAssignments(parts, saved, tracksAtOpen, rebuildKey);
                parts.fireTableDataChanged();
                updateGroupingControls();
            } finally { restoringSettings = false; }
            invalidateResult();
            status.setText("이 악보에서 사용한 분할 설정을 복원했습니다.");
            if (uncertain) details.setText("트랙 구성이 바뀌어 일부 파트의 이전 배정을 확인할 수 없습니다. 선택과 ‘배정할 악보’를 확인해 주세요.");
        }

        void startCalculation() {
            startCalculation(null);
        }

        private void startCalculation(ScorebookTimingRepair.Preview approvedRepair) {
            if (busy || parts.selected().isEmpty()) return;
            if (!commitCalculationSettings()) return;
            if (approvedRepair != null && approvedRepair != repairPreview) {
                details.setText("설정이 바뀌었습니다. ‘미세 길이 보정 후 분할’을 눌러 보정 내용을 다시 확인해 주세요.");
                return;
            }
            List<List<ScorebookSplitter.SourcePart>> groups = approvedRepair == null ? parts.groups() : approvedRepair.groups();
            ScorebookSplitter.Options options = new ScorebookSplitter.Options((Integer)limit.getValue(), 20,
                    allowNopt.isSelected(), allowSustainSplit.isSelected());
            boolean manual = manualCuts();
            List<Integer> selectedCuts = List.copyOf(cutTicks);
            invalidateResult();
            cancelled.set(false);
            setBusy(true, manual ? "지정한 위치에서 모든 파트를 자르고 결과를 검증하고 있습니다…"
                    : "모든 파트를 같은 시점에서 나누고 결과를 검증하고 있습니다…");
            new SwingWorker<ScorebookSplitter.Result, Void>() {
                @Override protected ScorebookSplitter.Result doInBackground() {
                    return manual ? ScorebookSplitter.splitGroupedAtCuts(timing, groups, options, selectedCuts, cancelled::get)
                            : ScorebookSplitter.splitGrouped(timing, groups, options, cancelled::get);
                }
                @Override protected void done() {
                    try {
                        ScorebookSplitter.Result calculated = get();
                        if (cancelled.get()) {
                            status.setText("분할 계산을 취소했습니다.");
                            details.setText("악보는 변경되지 않았습니다. 설정을 바꾸고 다시 계산할 수 있습니다.");
                        } else {
                            displayResult(calculated, options);
                            if (approvedRepair != null && result != null) {
                                resultCorrections = approvedRepair.changes();
                                status.setText(status.getText() + " · 사본 길이 보정 " + resultCorrections.size() + "건");
                                details.append("\n분할용 사본에만 미세 길이 보정 " + resultCorrections.size() + "건을 적용했습니다. 전체 저장에 보정내역.txt를 포함합니다.");
                                updatePreview();
                            }
                        }
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        showFailure(failure);
                    } catch (ExecutionException failure) { showFailure(failure.getCause()); }
                    finally {
                        setBusy(false, null);
                        if (closeRequested) closeAction.run();
                    }
                }
            }.execute();
        }

        private boolean commitCalculationSettings() {
            if (partTable.isEditing()) partTable.getCellEditor().stopCellEditing();
            if (parts.multiple) try { scoreCount.commitEdit(); }
            catch (java.text.ParseException failure) {
                details.setText("동시 악보 수는 2부터 24 사이의 숫자로 입력해 주세요.");
                return false;
            }
            String assignmentProblem = parts.assignmentProblem();
            if (assignmentProblem != null) { details.setText(assignmentProblem); return false; }
            try { limit.commitEdit(); }
            catch (java.text.ParseException failure) {
                details.setText("글자 수는 1부터 2400 사이의 숫자로 입력해 주세요.");
                return false;
            }
            return true;
        }

        void displayResult(ScorebookSplitter.Result calculated, ScorebookSplitter.Options options) {
            resultCorrections = List.of();
            result = calculated.success() ? calculated : null;
            resultOptions = result == null ? null : options;
            pages.setPages(result == null ? List.of() : result.pages());
            previewTexts.clear();
            preview.removeAll();
            book.removeAllItems();
            if (result == null) {
                status.setText("분할 결과를 내보낼 수 없습니다.");
                showProblems(calculated.problems(), calculated.errors());
                details.setText((manualCuts() ? "선택한 위치는 그대로입니다. 자르기 오류는 악보 위 선택 바에서 조정하세요.\n" : "")
                        + "아래 오류 목록에서 트랙·파트와 위치를 확인하세요. 원본 음표로 이동해 수정한 뒤 다시 분할할 수 있습니다.");
            } else {
                problems.setProblems(List.of(), List.of());
                bookRow.setVisible(true);
                ((CardLayout)resultViews.getLayout()).show(resultViews, "pages");
                int bookCount = result.bookCount();
                for (int b = 0; b < bookCount; b++) book.addItem("악보 " + (b + 1) + " · " + result.bookPartCounts().get(b) + "파트");
                long warnings = result.pages().stream().mapToLong(page -> page.warnings().size()).sum();
                status.setText("악보 " + bookCount + "개 × " + result.pages().size() + "장 준비 완료 · 선택 파트의 시간·글자 수 검증 완료"
                        + (warnings == 0 ? "" : " · 재발음 주의 " + warnings + "건"));
                details.setText("각 장의 선택한 파트 코드를 모두 해당 입력란에 넣으세요. 일부만 옮기면 템포가 달라질 수 있습니다.\n"
                        + "각 장의 끝 위치는 다음 장의 시작 위치입니다. 전체 저장에는 장별 MML, 파트별 입력문과 분할표를 포함합니다."
                        + (warnings == 0 ? "" : " ‘주의’ 탭에서 끊어진 긴 음·이음줄의 위치를 확인하세요."));
                if (!result.pages().isEmpty()) pageTable.setRowSelectionInterval(0, 0);
            }
            details.setCaretPosition(0);
            updateButtons();
        }

        private void showFailure(Throwable failure) {
            result = null;
            resultOptions = null;
            status.setText("분할 계산을 완료하지 못했습니다.");
            details.setText("계산을 완료하지 못했습니다. 설정을 확인한 뒤 다시 시도해 주세요.");
            pages.setPages(List.of());
            previewTexts.clear();
            preview.removeAll();
            book.removeAllItems();
            showProblems(List.of(), List.of("계산 중 문제가 발생했습니다. 정확한 원본 위치를 확인하지 못했습니다."));
        }

        private void updatePreview() {
            previewTexts.clear();
            preview.removeAll();
            int row = pageTable.getSelectedRow();
            if (result == null || row < 0 || row >= result.pages().size()) { updateButtons(); return; }
            ScorebookSplitter.Page page = result.pages().get(row);
            int selectedBook = Math.max(0, book.getSelectedIndex());
            int firstPart = result.partStart(selectedBook);
            int lastPart = result.partEnd(selectedBook);
            for (int p = firstPart; p < lastPart; p++) {
                String text = page.partMml().get(p);
                addPreview("파트 " + (p - firstPart + 1), result.sources().get(p).label() + " · " + text.length() + "자", text, true);
            }
            addPreview("전체 MML", "악보 " + (selectedBook + 1) + " · " + page.index() + "장 · 전체 MML 형식", page.mml(selectedBook), true);
            StringBuilder notes = new StringBuilder("게임의 장 전환에는 짧은 공백이 있습니다. 공백을 줄이려고 음표나 쉼표를 삭제하지 않았습니다.\n");
            if (page.warnings().isEmpty()) notes.append("\n이 장의 분할점에서 끊긴 긴 음·이음줄은 없습니다.");
            for (var warning : page.warnings()) {
                notes.append("\n악보 ").append(result.bookIndexForPart(warning.partIndex()) + 1).append(" · 파트 ")
                        .append(result.partIndexInBook(warning.partIndex()) + 1).append(" · ")
                        .append(musicalPosition(timing, warning.tick())).append('\n')
                        .append(warning.message()).append('\n');
            }
            if (!resultCorrections.isEmpty()) notes.append("\n\n").append(repairDescription(timing, resultCorrections));
            addPreview("주의", "분할점과 게임 재생", notes.toString(), false);
            updateButtons();
        }

        private void addPreview(String tab, String label, String text, boolean copyable) {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.setBorder(BorderFactory.createEmptyBorder(7, 8, 6, 8));
            JLabel caption = new JLabel(label);
            caption.setToolTipText(label);
            panel.add(caption, BorderLayout.NORTH);
            JTextArea area = new JTextArea(text);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(false);
            area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            area.setCaretPosition(0);
            panel.add(new JScrollPane(area), BorderLayout.CENTER);
            previewTexts.add(copyable ? text : null);
            preview.addTab(tab, panel);
        }

        private void copyCurrent() {
            int tab = preview.getSelectedIndex();
            if (busy || result == null || tab < 0 || tab >= previewTexts.size()) return;
            String text = previewTexts.get(tab);
            if (text == null) return;
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
                status.setText("선택한 " + preview.getTitleAt(tab) + "을 복사했습니다.");
            } catch (IllegalStateException | java.awt.HeadlessException failure) {
                status.setText("클립보드가 사용 중입니다. 잠시 후 다시 복사해 주세요.");
            }
        }

        private void chooseExportDirectory() {
            if (busy || result == null || resultOptions == null) return;
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("악보집 폴더를 만들 위치 선택");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setAcceptAllFileFilterUsed(false);
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            saveToDirectory(chooser.getSelectedFile().toPath());
        }

        /** Shared by the chooser and headless save/failure regression checks. */
        void saveToDirectory(Path parent) {
            if (busy || result == null || resultOptions == null) return;
            ScorebookSplitter.Result exportResult = result;
            ScorebookSplitter.Options options = resultOptions;
            List<ScorebookTimingRepair.Change> corrections = resultCorrections;
            setBusy(true, "새 폴더에 전체 악보를 저장하고 있습니다…");
            cancel.setEnabled(false);
            new SwingWorker<Path, Void>() {
                @Override protected Path doInBackground() throws Exception {
                    return ScorebookExportFiles.write(parent, timing, exportResult, options, corrections);
                }
                @Override protected void done() {
                    boolean succeeded = false;
                    try {
                        Path output = get();
                        succeeded = true;
                        status.setText("전체 악보 저장 완료");
                        details.setText("저장 위치: " + output + "\n사용안내.txt에서 장 순서와 파트 대응을 확인하세요.");
                        details.setCaretPosition(0);
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        showSaveFailure(failure);
                    } catch (ExecutionException failure) { showSaveFailure(failure.getCause()); }
                    finally {
                        setBusy(false, null);
                        if (closeRequested && succeeded) closeAction.run();
                        else {
                            // A close request during writing must not hide a failed export.
                            closeRequested = false;
                            close.setEnabled(true);
                        }
                    }
                }
            }.execute();
        }

        private void showSaveFailure(Throwable failure) {
            status.setText("파일 저장을 완료하지 못했습니다.");
            details.setText(concise(failure) + "\n쓰기 가능한 다른 폴더를 선택해 다시 저장해 주세요.");
        }

        private void setBusy(boolean value, String message) {
            busy = value;
            if (value) {
                busyStartedNanos = System.nanoTime();
                busyMessage = message == null ? "작업 중입니다…" : message;
                updateBusyStatus();
                elapsedTimer.restart();
            } else {
                elapsedTimer.stop();
                busyMessage = null;
                if (message != null) status.setText(message);
            }
            parts.editable = !value;
            partTable.setEnabled(!value);
            limit.setEnabled(!value);
            allowNopt.setEnabled(!value);
            allowSustainSplit.setEnabled(!value);
            mode.setEnabled(!value);
            scoreCount.setEnabled(!value && parts.multiple);
            assignAutomatically.setEnabled(!value && parts.multiple);
            selectSounding.setEnabled(!value && (parts.multiple || parts.soundingCount() <= 6));
            book.setEnabled(!value && result != null);
            progress.setVisible(value);
            progress.setIndeterminate(value);
            cancel.setEnabled(value && !cancelled.get());
            updateCutControls();
            updateButtons();
        }

        private void updateBusyStatus() {
            // A timer event already queued before stop must never overwrite a completed result.
            if (!busy || busyMessage == null) return;
            long seconds = Math.max(0, (System.nanoTime() - busyStartedNanos) / 1_000_000_000L);
            status.setText(busyMessage + " · 경과 " + seconds + "초");
        }

        private void updateButtons() {
            calculate.setEnabled(!busy && !parts.selected().isEmpty() && parts.assignmentProblem() == null);
            repairAndCalculate.setEnabled(!busy && repairPreview != null && !repairPreview.changes().isEmpty());
            if (!busy) cancel.setEnabled(false);
            book.setEnabled(!busy && result != null);
            save.setEnabled(!busy && result != null && result.success());
            int tab = preview.getSelectedIndex();
            copy.setEnabled(!busy && result != null && tab >= 0 && tab < previewTexts.size() && previewTexts.get(tab) != null);
            close.setText(busy ? "작업 정리 후 닫기" : "닫기");
            jump.setEnabled(!busy && (isCutProblem(selectedProblem()) ? navigator != null && navigator.canEditCuts()
                    : navigator != null && hasTarget(selectedProblem())));
            adoptAutomaticCuts.setEnabled(!busy && result != null && result.success() && navigator != null && navigator.canEditCuts());
            editCuts.setEnabled(!busy && navigator != null && navigator.canEditCuts());
        }

        private void requestCancel() {
            if (!busy || !cancel.isEnabled()) return;
            cancelled.set(true);
            cancel.setEnabled(false);
            busyMessage = "취소 요청을 받았습니다. 진행 중인 계산을 정리하고 있습니다…";
            updateBusyStatus();
        }

        void closeWhenReady() {
            if (!busy) { closeAction.run(); return; }
            closeRequested = true;
            requestCancel();
            close.setEnabled(false);
            busyMessage = "작업을 정리한 뒤 창을 닫습니다…";
            updateBusyStatus();
        }
    }

    private static final class PartModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLUMNS = {"선택", "트랙", "트랙 이름", "파트", "악기", "음표 수", "배정할 악보", "입력 파트"};
        private static final String[] PART_NAMES = {"멜로디", "화음 1", "화음 2"};
        private final List<ScorebookSplitter.SourcePart> sources = new ArrayList<>();
        private final List<String> tracks = new ArrayList<>();
        private final List<String> instruments = new ArrayList<>();
        private final List<Integer> noteCounts = new ArrayList<>();
        private final boolean[] checked;
        private final int[] assignment;
        private final Runnable changed;
        private boolean editable = true;
        private boolean multiple;
        private int groupCount = 1;

        PartModel(MMLScore score, Runnable changed) {
            this.changed = changed;
            int trackIndex = 0;
            for (var track : score.getTrackList()) {
                String trackName = track.getTrackName();
                if (trackName == null || trackName.isBlank()) trackName = "이름 없는 트랙";
                for (int p = 0; p < Math.min(3, track.getMMLEventList().size()); p++) {
                    int program = track.getProgram();
                    var instrument = MabiDLS.getInstance().getInstByProgram(program);
                    String instrumentName = instrument == null ? "악기 " + program : instrument.toString();
                    String label = (trackIndex + 1) + "번 " + trackName + " · " + PART_NAMES[p];
                    sources.add(new ScorebookSplitter.SourcePart(trackIndex, p, label, track.getMMLEventAtIndex(p)));
                    tracks.add(trackName);
                    instruments.add(instrumentName);
                    noteCounts.add(track.getMMLEventAtIndex(p).getMMLNoteEventList().size());
                }
                trackIndex++;
            }
            checked = new boolean[sources.size()];
            assignment = new int[sources.size()];
            java.util.Arrays.fill(assignment, -1);
            long sounding = soundingCount();
            if (sounding <= 6) for (int i = 0; i < sources.size(); i++) {
                checked[i] = noteCounts.get(i) > 0;
                if (checked[i]) assignment[i] = 0;
            }
        }
        long soundingCount() { return noteCounts.stream().filter(count -> count > 0).count(); }
        void setGrouping(boolean value, int count) {
            multiple = value;
            groupCount = value ? count : 1;
            if (!value && selected().size() > 6) java.util.Arrays.fill(checked, false);
            if (value && selected().isEmpty()) {
                for (int i = 0; i < checked.length; i++) checked[i] = noteCounts.get(i) > 0;
            }
            assignAutomatically();
        }
        void selectSounding() {
            if (!editable || (!multiple && soundingCount() > 6)) return;
            for (int i = 0; i < checked.length; i++) checked[i] = noteCounts.get(i) > 0;
            assignAutomatically();
            changed.run();
        }
        private int leastLoaded(int[] counts, int capacity) {
            int best = -1;
            for (int group = 0; group < groupCount; group++)
                if (counts[group] + capacity <= 6 && (best < 0 || counts[group] < counts[best])) best = group;
            if (best < 0) for (int group = 0; group < groupCount; group++)
                if (best < 0 || counts[group] < counts[best]) best = group;
            return best;
        }
        void assignAutomatically() {
            java.util.Arrays.fill(assignment, -1);
            int[] counts = new int[groupCount];
            var rowsByTrack = new java.util.LinkedHashMap<Integer, List<Integer>>();
            for (int row = 0; row < checked.length; row++) if (checked[row])
                rowsByTrack.computeIfAbsent(sources.get(row).trackIndex(), unused -> new ArrayList<>()).add(row);
            for (var rows : rowsByTrack.values()) {
                int group = leastLoaded(counts, rows.size());
                if (counts[group] + rows.size() <= 6) {
                    for (int row : rows) assignment[row] = group;
                    counts[group] += rows.size();
                } else for (int row : rows) {
                    group = leastLoaded(counts, 1);
                    assignment[row] = group;
                    counts[group]++;
                }
            }
            // Prefer whole original tracks. Split a track only when needed to fill an explicitly requested score.
            for (int empty = 0; empty < groupCount; empty++) if (counts[empty] == 0) {
                int donor = 0;
                for (int group = 1; group < groupCount; group++) if (counts[group] > counts[donor]) donor = group;
                if (counts[donor] <= 1) continue;
                boolean moved = false;
                for (var rows : rowsByTrack.values()) {
                    final int from = donor;
                    if (rows.size() < counts[donor] && rows.stream().allMatch(row -> assignment[row] == from)) {
                        for (int row : rows) assignment[row] = empty;
                        counts[empty] += rows.size(); counts[donor] -= rows.size(); moved = true; break;
                    }
                }
                if (!moved) for (int row = checked.length - 1; row >= 0; row--) if (checked[row] && assignment[row] == donor) {
                    assignment[row] = empty; counts[empty]++; counts[donor]--; break;
                }
            }
            fireTableDataChanged();
        }
        String assignmentProblem() {
            int selected = selected().size();
            if (selected == 0) return "분할할 멜로디·화음 파트를 선택해 주세요.";
            if (selected > groupCount * 6) return "선택한 " + selected + "파트를 담으려면 악보 수를 " + ((selected + 5) / 6) + "개 이상으로 늘려 주세요.";
            int[] counts = new int[groupCount];
            for (int row = 0; row < checked.length; row++) if (checked[row]) {
                if (assignment[row] < 0 || assignment[row] >= groupCount) return "선택한 모든 파트의 ‘배정할 악보’를 지정해 주세요.";
                counts[assignment[row]]++;
            }
            for (int group = 0; group < groupCount; group++) {
                if (counts[group] > 6) return "악보 " + (group + 1) + "에 " + counts[group] + "파트가 배정됐습니다. 한 악보에는 최대 6파트를 넣을 수 있습니다.";
                if (counts[group] == 0) return "악보 " + (group + 1) + "이 비어 있습니다. 파트를 배정하거나 동시 악보 수를 줄여 주세요.";
            }
            return null;
        }
        List<List<ScorebookSplitter.SourcePart>> groups() {
            List<List<ScorebookSplitter.SourcePart>> groups = new ArrayList<>();
            for (int group = 0; group < groupCount; group++) {
                List<ScorebookSplitter.SourcePart> values = new ArrayList<>();
                for (int row = 0; row < checked.length; row++) if (checked[row] && assignment[row] == group) values.add(sources.get(row));
                groups.add(List.copyOf(values));
            }
            return List.copyOf(groups);
        }
        private String slot(int row) {
            if (!checked[row]) return "—";
            int index = 0;
            for (int i = 0; i < row; i++) if (checked[i] && assignment[i] == assignment[row]) index++;
            return "파트 " + (index + 1);
        }
        List<ScorebookSplitter.SourcePart> selected() {
            List<ScorebookSplitter.SourcePart> values = new ArrayList<>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) values.add(sources.get(i));
            return List.copyOf(values);
        }
        @Override public int getRowCount() { return sources.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int column) { return COLUMNS[column]; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : column == 6 ? Integer.class : Object.class; }
        @Override public boolean isCellEditable(int row, int column) {
            return editable && ((column == 0 && (checked[row] || multiple || selected().size() < 6))
                    || (column == 6 && checked[row] && multiple));
        }
        @Override public Object getValueAt(int row, int column) {
            var source = sources.get(row);
            return switch (column) {
                case 0 -> checked[row]; case 1 -> source.trackIndex() + 1; case 2 -> tracks.get(row);
                case 3 -> PART_NAMES[source.partIndex()]; case 4 -> instruments.get(row);
                case 5 -> noteCounts.get(row); case 6 -> checked[row] ? assignment[row] + 1 : null; case 7 -> slot(row); default -> "";
            };
        }
        @Override public void setValueAt(Object value, int row, int column) {
            if (!isCellEditable(row, column)) return;
            if (column == 6) {
                if (!(value instanceof Integer destination) || destination < 1 || destination > groupCount) return;
                assignment[row] = destination - 1;
            } else {
                checked[row] = Boolean.TRUE.equals(value);
                if (!checked[row]) assignment[row] = -1;
                else {
                    int[] counts = new int[groupCount];
                    for (int i = 0; i < checked.length; i++) if (i != row && checked[i] && assignment[i] >= 0) counts[assignment[i]]++;
                    assignment[row] = leastLoaded(counts, 1);
                }
            }
            fireTableDataChanged();
            changed.run();
        }
    }

    private static final class ProblemModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLUMNS = {"원본 트랙", "파트", "오류 구간 (눈금·박)", "수정할 음", "문제"};
        private final MMLScore timing;
        private final List<String> trackNames;
        private List<ScorebookSplitter.Problem> problems = List.of();
        ProblemModel(MMLScore timing, List<String> trackNames) { this.timing = timing; this.trackNames = List.copyOf(trackNames); }
        void setProblems(List<ScorebookSplitter.Problem> locations, List<String> errors) {
            if (!locations.isEmpty()) problems = List.copyOf(locations);
            else problems = errors.stream().map(message -> new ScorebookSplitter.Problem(-1, -1, -1, -1, -1,
                    Integer.MIN_VALUE, "SPLIT_FAILED", message)).toList();
            fireTableDataChanged();
        }
        ScorebookSplitter.Problem at(int row) { return problems.get(row); }
        String range(ScorebookSplitter.Problem problem) {
            if (problem.startTick() < 0) return "위치 확인 필요";
            return musicalPosition(timing, problem.startTick())
                    + (problem.endTick() > problem.startTick() ? " → " + musicalPosition(timing, problem.endTick()) : "");
        }
        @Override public int getRowCount() { return problems.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int column) { return COLUMNS[column]; }
        @Override public Object getValueAt(int row, int column) {
            var problem = at(row);
            return switch (column) {
                case 0 -> problem.trackIndex() >= 0 && problem.trackIndex() < trackNames.size()
                        ? (problem.trackIndex() + 1) + " · " + trackNames.get(problem.trackIndex()) : "위치 확인 필요";
                case 1 -> problem.partIndex() >= 0 && problem.partIndex() < 3 ? ScoreValidationDialog.partText(problem.partIndex()) : "—";
                case 2 -> range(problem);
                case 3 -> ScoreValidationDialog.noteText(problem.note());
                case 4 -> problem.message(); default -> "";
            };
        }
    }

    private static final class PageModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLUMNS = {"장", "시작 위치", "끝 위치 (다음 장 시작)", "길이 (틱)", "선택 악보의 파트별 글자 수", "주의"};
        private final MMLScore timing;
        private List<ScorebookSplitter.Page> pages = List.of();
        private int bookIndex;
        PageModel(MMLScore timing) { this.timing = timing; }
        void setPages(List<ScorebookSplitter.Page> values) { pages = List.copyOf(values); fireTableDataChanged(); }
        void setBookIndex(int value) {
            bookIndex = value;
            if (!pages.isEmpty()) fireTableRowsUpdated(0, pages.size() - 1);
        }
        @Override public int getRowCount() { return pages.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int column) { return COLUMNS[column]; }
        @Override public Object getValueAt(int row, int column) {
            var page = pages.get(row);
            return switch (column) {
                case 0 -> page.index(); case 1 -> position(timing, page.startTick()); case 2 -> position(timing, page.endTick());
                case 3 -> page.endTick() - page.startTick();
                case 4 -> page.partMml().subList(page.partStart(bookIndex), page.partEnd(bookIndex)).stream().map(text -> Integer.toString(text.length())).collect(java.util.stream.Collectors.joining(" / "));
                case 5 -> page.warnings().size(); default -> "";
            };
        }
    }

    private static final class TooltipRenderer extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setToolTipText(value == null ? null : value.toString());
            return this;
        }
    }
}
