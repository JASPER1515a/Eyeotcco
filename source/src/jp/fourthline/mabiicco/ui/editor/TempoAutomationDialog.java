package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.text.ParseException;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mmlTools.*;

public final class TempoAutomationDialog extends JDialog {
    private static final long serialVersionUID = 1L;
    public static final String TITLE = text("Tempo Automation", "템포 오토메이션", "テンポオートメーション");
    private final IMMLManager manager;
    private final MMLScore score;
    private final JSpinner startBar, startBeat, endBar, endBeat, fromBpm, toBpm;
    private final JComboBox<TempoRamp.Grid> grid = new JComboBox<>(TempoRamp.GRIDS.toArray(TempoRamp.Grid[]::new));
    private final JLabel summary = new JLabel(" ");
    private final JButton apply = new JButton(text("Apply", "적용", "適用"));
    private final Rows rows = new Rows();
    private TempoRamp plan;

    public static void show(Frame owner, IMMLManager manager, long tick) {
        if (playing()) return;
        new TempoAutomationDialog(owner, manager, (int)Math.max(0, Math.min(MMLEvent.MAX_TICK - 1L, tick))).setVisible(true);
    }

    private static boolean playing() {
        var seq = MabiDLS.getInstance().getSequencer();
        return seq != null && seq.isRunning();
    }

    TempoAutomationDialog(Frame owner, IMMLManager manager, int tick) {
        super(owner, TITLE, true);
        this.manager = manager;
        score = manager.getMMLScore();
        var anchor = new Measure(score, tick);
        int bar = anchor.getMeasure() + 1;
        int lastBar = new Measure(score, MMLEvent.MAX_TICK - 1).getMeasure() + 1;
        startBar = spinner(bar, 1, lastBar); startBeat = spinner(anchor.getBeat() + 1, 1, 64);
        endBar = spinner(Math.min(bar + 9, lastBar), 1, lastBar); endBeat = spinner(1, 1, 64);
        int tempo = score.getTempoOnTick(tick);
        fromBpm = spinner(Math.max(32, Math.min(255, tempo)), 32, 255); toBpm = spinner(120, 32, 255);
        grid.setSelectedItem(TempoRamp.GRIDS.get(2));

        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        JPanel form = new JPanel(new GridBagLayout());
        for (int col = 0; col < 4; col++)
            cell(form, new JLabel(new String[]{"", text("Bar (from 1)", "마디 (1부터)", "小節（1から）"), text("Beat", "박", "拍"), text("Tempo (BPM)", "템포 (BPM)", "テンポ（BPM）")}[col]), col, 0);
        cell(form, new JLabel(text("Start", "시작", "開始")), 0, 1); cell(form, startBar, 1, 1);
        cell(form, startBeat, 2, 1); cell(form, fromBpm, 3, 1);
        cell(form, new JLabel(text("End", "끝", "終了")), 0, 2); cell(form, endBar, 1, 2);
        cell(form, endBeat, 2, 2); cell(form, toBpm, 3, 2);
        cell(form, new JLabel(text("Spacing", "배치 간격", "間隔")), 0, 3);
        GridBagConstraints wide = constraint(1, 3); wide.gridwidth = 3; form.add(grid, wide);
        content.add(form, BorderLayout.NORTH);

        JTable table = new JTable(rows);
        table.setName("eyeotcco.tempo.preview");
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.setPreferredScrollableViewportSize(new Dimension(410, 165));
        table.getAccessibleContext().setAccessibleName(text("Preview tempo changes to be applied", "적용할 템포 미리보기", "適用するテンポのプレビュー"));
        JPanel preview = new JPanel(new BorderLayout(0, 6));
        preview.add(summary, BorderLayout.NORTH);
        preview.add(new JScrollPane(table), BorderLayout.CENTER);
        content.add(preview, BorderLayout.CENTER);

        JButton cancel = new JButton(text("Cancel", "취소", "キャンセル"));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(cancel); actions.add(apply); content.add(actions, BorderLayout.SOUTH);
        setContentPane(content);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().setDefaultButton(apply);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        cancel.addActionListener(e -> dispose()); apply.addActionListener(this::accept);
        for (var sp : inputs()) sp.addChangeListener(e -> refresh());
        grid.addActionListener(e -> refresh());
        refresh(); pack(); setMinimumSize(getSize()); setLocationRelativeTo(owner);
    }

    private JSpinner[] inputs() { return new JSpinner[]{startBar, startBeat, endBar, endBeat, fromBpm, toBpm}; }

    private static JSpinner spinner(int value, int min, int max) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, 1));
        var editor = new JSpinner.NumberEditor(spinner, "0");
        // Keep invalid typed values visible until the Apply handler can report them.
        editor.getTextField().setFocusLostBehavior(JFormattedTextField.PERSIST);
        ((javax.swing.text.DefaultFormatter)editor.getTextField().getFormatter()).setCommitsOnValidEdit(true);
        spinner.setEditor(editor);
        return spinner;
    }

    private static GridBagConstraints constraint(int x, int y) {
        var c = new GridBagConstraints();
        c.gridx = x; c.gridy = y; c.weightx = x == 0 ? 0 : 1;
        c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(3, 0, 3, 10);
        return c;
    }

    private static void cell(JPanel panel, JComponent component, int x, int y) {
        panel.add(component, constraint(x, y));
    }

    private int value(JSpinner spinner) { return (int)spinner.getValue(); }

    private void refresh() {
        try {
            int start = TempoRamp.position(score, value(startBar), value(startBeat));
            int end = TempoRamp.position(score, value(endBar), value(endBeat));
            plan = new TempoRamp(score, start, end, value(fromBpm), value(toBpm), (TempoRamp.Grid)grid.getSelectedItem());
            long replaced = score.getTempoEventList().stream().filter(t -> t.getTickOffset() >= start && t.getTickOffset() <= end).count();
            summary.setText(text("Preview · Tempo changes: %d · Existing changes to replace: %d",
                    "미리보기  ·  %d개 배치  ·  구간 내 기존 템포 %d개 교체",
                    "プレビュー・%d件を配置・区間内の既存テンポ%d件を置換").formatted(plan.size(), replaced));
        } catch (IllegalArgumentException ex) {
            plan = null; summary.setText(ex.getMessage());
        }
        rows.fireTableDataChanged();
        apply.setEnabled(plan != null);
    }

    private void accept(ActionEvent event) {
        for (var sp : inputs()) {
            try { sp.commitEdit(); }
            catch (ParseException error) {
                summary.setText(text("Enter a whole number within the allowed range.", "입력 범위에 맞는 정수를 입력하세요.", "指定範囲の整数を入力してください。"));
                ((JSpinner.DefaultEditor)sp.getEditor()).getTextField().requestFocusInWindow();
                return;
            }
        }
        refresh();
        if (plan == null) return;
        if (manager.getMMLScore() != score || playing()) { dispose(); return; }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            if (applyTo(manager, plan)) dispose();
            else summary.setText(text("Could not generate tempo events for these notes. Increase the spacing or adjust the positions.",
                    "현재 음표 배치에서 템포를 생성하지 못했습니다. 간격을 늘리거나 위치를 조정하세요.",
                    "現在の音符配置ではテンポを生成できません。間隔を広げるか位置を調整してください。"));
        } finally { setCursor(Cursor.getDefaultCursor()); }
    }

    static boolean applyTo(IMMLManager manager, TempoRamp plan) {
        var events = manager.getMMLScore().getTempoEventList();
        var merged = plan.merged(events);
        if (events.equals(merged)) return true;
        events.clear(); events.addAll(merged);
        manager.updateActivePart(true); // Native regeneration, rollback on failure, and one undo snapshot.
        return manager.getMMLScore().getTempoEventList().equals(merged);
    }

    private final class Rows extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        @Override public int getRowCount() { return plan == null ? 0 : plan.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int col) { return new String[]{text("Bar · Beat", "마디 · 박", "小節・拍"), text("Position (ticks)", "위치 (틱)", "位置（ティック）"), text("Tempo (BPM)", "템포 (BPM)", "テンポ（BPM）")}[col]; }
        @Override public Object getValueAt(int row, int col) {
            int tick = plan.tick(row);
            if (col == 1) return tick;
            if (col == 2) return plan.bpm(tick);
            var pos = new Measure(score, tick);
            int extra = tick - pos.measuredTick() - pos.getBeat() * pos.getBeatTick();
            return text("Bar %d · Beat %d", "%d마디 %d박", "%d小節 %d拍").formatted(pos.getMeasure() + 1, pos.getBeat() + 1) + (extra == 0 ? "" : " +" + extra + text(" ticks", "틱", "ティック"));
        }
    }
}
