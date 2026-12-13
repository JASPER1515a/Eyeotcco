package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.ui.editor.CustomRhythm.MAX_BARS;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.text.ParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.Measure;

/** A small, independent rhythm draft. Even loading the current selection leaves the score untouched. */
final class RhythmEditor {
    static final String TITLE = text("Custom rhythm", "커스텀 리듬", "カスタムリズム");
    static final String CAPTURE = text("Save as rhythm…", "리듬으로 저장…", "リズムとして保存…");
    private static final int[] STEPS = {96, 48, 32, 24, 16, 12, 6};
    private final MMLScore score;
    private final MMLTrack track;
    private final MMLEditor.TickRange selection;
    private final JTextField name = new JTextField(18);
    private final int lastBar;
    private final JSpinner first;
    private final JComboBox<Integer> length = new JComboBox<>();
    private final JToggleButton[] tabs = new JToggleButton[MAX_BARS];
    private final JCheckBox[] keep = new JCheckBox[3];
    private final JLabel status = new JLabel();
    private final JButton undo = new JButton(text("Undo", "되돌리기", "元に戻す"));
    private final JButton copy = new JButton(text("Copy previous bar", "앞 마디 복사", "前の小節をコピー"));
    private final RhythmGrid grid = new RhythmGrid(this::edited);
    private final JPanel panel = new JPanel(new BorderLayout(0, 6));
    private final List<Bar> bars = new ArrayList<>();
    private record Snapshot(List<Bar> bars, int length, int index, int first, int sourceBar) {}
    private final ArrayDeque<Snapshot> history = new ArrayDeque<>();
    private int index;
    private int barCount = 1;
    // Only an unedited, full-bar import can follow the source when its length grows.
    private int sourceBar;

    RhythmEditor(MMLScore score, MMLTrack track, MMLEditor.TickRange selection, int cursorBar,
                 int pencilVolume, CustomRhythm saved) {
        this.score = score;
        this.track = track;
        this.selection = selection;
        lastBar = Measure.tickToMeasure(score, MMLEvent.MAX_TICK - 1) + 1;
        int head = selection == null ? cursorBar : Measure.tickToMeasure(score, selection.start()) + 1;
        head = Math.max(1, Math.min(head, lastBar));
        first = new JSpinner(new SpinnerNumberModel(head, 1, lastBar, 1));
        for (int i = 0; i < MAX_BARS; i++) {
            length.addItem(i + 1);
            bars.add(blank(head + i));
        }
        if (saved != null) {
            name.setText(saved.name());
            setLength(saved.bars().size());
            for (int i = 0; i < saved.bars().size(); i++) bars.set(i, saved.bars().get(i));
        } else if (selection != null) {
            int count = Measure.tickToMeasure(score, selection.end() - 1) + 2 - head;
            setLength(Math.min(MAX_BARS, Math.max(1, count)));
        }
        name.setName("rhythm.name");
        first.setName("rhythm.first");
        length.setName("rhythm.length");
        grid.setName("rhythm.grid");
        undo.setName("rhythm.undo");
        copy.setName("rhythm.copy");
        var header = column();
        var footer = column();
        var load = new JButton(text("Load bars", "마디 가져오기", "小節を取り込む"));
        var loadClip = new JButton(text("Load Alt selection", "Alt 구간 가져오기", "Alt選択範囲を取り込む"));
        load.setName("rhythm.load");
        loadClip.setName("rhythm.loadClip");
        loadClip.setEnabled(selection != null);
        load.addActionListener(e -> load(false));
        loadClip.addActionListener(e -> load(true));
        var step = new JComboBox<>(new String[]{"1/4", "1/8", text("1/8 triplet", "8분 셋잇단", "8分3連符"),
                "1/16", text("1/16 triplet", "16분 셋잇단", "16分3連符"), "1/32", "1/64"});
        step.setSelectedIndex(3);
        step.addActionListener(e -> grid.setStep(STEPS[step.getSelectedIndex()]));
        var volume = new JSpinner(new SpinnerNumberModel(Math.max(1, pencilVolume), 1, 15, 1));
        grid.setVolume((int)volume.getValue());
        volume.addChangeListener(e -> grid.setVolume((int)volume.getValue()));
        header.add(row(new JLabel(text("Name", "리듬 이름", "リズム名")), name,
                new JLabel(text("Bars", "리듬 길이(마디)", "小節数")), length));
        header.add(row(new JLabel(text("Current track from bar", "현재 트랙의 시작 마디", "現在のトラックの開始小節")),
                first, load, loadClip));
        var barChooser = new JPanel(new GridLayout(1, 0, 3, 0));
        var group = new ButtonGroup();
        for (int i = 0; i < tabs.length; i++) {
            final int bar = i;
            tabs[i] = new JToggleButton(Integer.toString(i + 1));
            tabs[i].setName("rhythm.bar" + i);
            tabs[i].setMargin(new Insets(3, 8, 3, 8));
            var label = text("Bar %d", "%d마디", "%d小節目").formatted(i + 1);
            tabs[i].setToolTipText(label);
            tabs[i].getAccessibleContext().setAccessibleName(label);
            group.add(tabs[i]);
            barChooser.add(tabs[i]);
            tabs[i].addActionListener(e -> display(bar));
        }
        header.add(row(new JLabel(text("Bar", "마디", "小節")), barChooser, copy, undo));
        var clear = new JButton(text("Clear bar", "이 마디 비우기", "小節をクリア"));
        clear.addActionListener(e -> replace(Bar.empty(grid.bar().ticks())));
        copy.addActionListener(e -> {
            if (index > 0) replace(bars.get(index - 1));
        });
        undo.addActionListener(e -> restore());
        length.addActionListener(e -> resize((int)length.getSelectedItem()));
        header.add(row(new JLabel(text("Grid", "입력 간격", "グリッド")), step,
                new JLabel(text("New note volume", "찍을 음의 볼륨", "入力音量")), volume, clear));
        header.add(row(new JLabel(text("Click to add, drag for a longer note, right-drag to erase.",
                "왼쪽 클릭으로 입력하고 드래그로 길이를 정하세요. 오른쪽 드래그로 지울 수 있습니다.",
                "左クリックで入力、ドラッグで長さを指定、右ドラッグで消去します。"))));
        var scroll = new JScrollPane(grid, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        scroll.setPreferredSize(new Dimension(650, 185));
        panel.add(header, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        var parts = row(new JLabel(text("Save parts", "저장할 파트", "保存するパート")));
        for (int i = 0; i < 3; i++) {
            keep[i] = new JCheckBox(text("Part %d", "%d파트", "パート%d").formatted(i + 1), true);
            keep[i].addActionListener(e -> summary());
            parts.add(keep[i]);
        }
        footer.add(parts);
        footer.add(row(status));
        footer.add(row(new JLabel(text("Only timing and volume are saved. V0 and muted notes are rests.",
                "리듬과 볼륨만 저장합니다. V0와 임시 음소거된 노트는 쉼표로 처리합니다.",
                "タイミングと音量だけを保存します。V0とミュート中の音符は休符として扱います。"))));
        panel.add(footer, BorderLayout.SOUTH);
        display(0);
    }

    private static JPanel column() {
        var p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    private static JPanel row(Component... items) {
        var p = new JPanel(new FlowLayout(FlowLayout.LEADING, 7, 3));
        for (var item : items) p.add(item);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private Bar blank(int number) {
        int tick = TempoRamp.position(score, Math.min(lastBar, number), 1);
        return Bar.empty(new Measure(score, tick).getMeasureTick());
    }

    private int choice() {
        int result = 0;
        for (int i = 0; i < 3; i++) if (keep[i].isSelected()) result |= 1 << i;
        return result;
    }

    private void summary() {
        var active = bars.subList(0, barCount);
        int mask = CustomRhythm.mask(active);
        for (int i = 0; i < 3; i++) keep[i].setEnabled((mask & 1 << i) != 0);
        int chosen = mask & choice();
        long used = active.stream().filter(b -> (b.mask() & chosen) != 0).count();
        status.setText(text("%d bars, %d with notes", "%d마디 중 %d마디에 노트가 있습니다", "全%d小節・音符あり%d小節")
                .formatted(barCount, used) + "  ·  " + mapping(chosen));
    }

    static String mapping(int mask) {
        return switch (Integer.bitCount(mask)) {
            case 1 -> text("One pattern plays all three chord tones.", "한 파트의 리듬을 코드의 세 음에 똑같이 적용합니다.",
                    "1パートのリズムを3音すべてに適用します。");
            case 2 -> text("Two independent patterns play two chord tones.", "두 파트의 리듬을 두 음에 각각 적용합니다.",
                    "2パートのリズムを2音にそれぞれ適用します。");
            case 3 -> text("Each of the three chord tones follows its own pattern.", "세 파트의 리듬을 세 음에 각각 적용합니다.",
                    "3パートのリズムを3音にそれぞれ適用します。");
            default -> text("Draw a rhythm or load notes from the current track.",
                    "리듬을 직접 찍거나 현재 트랙에서 가져오세요.", "リズムを入力するか現在のトラックから取り込んでください。");
        };
    }

    private void display(int bar) {
        index = bar;
        for (int i = 0; i < tabs.length; i++) tabs[i].setEnabled(i < barCount);
        tabs[index].setSelected(true);
        copy.setEnabled(index > 0);
        grid.setBar(bars.get(index));
        undo.setEnabled(!history.isEmpty());
        summary();
    }

    private void snapshot() {
        if (history.size() == 50) history.removeFirst();
        history.addLast(new Snapshot(List.copyOf(bars), barCount, index, (int)first.getValue(), sourceBar));
    }

    private void restore() {
        if (history.isEmpty()) return;
        var state = history.removeLast();
        bars.clear();
        bars.addAll(state.bars());
        first.setValue(state.first());
        sourceBar = state.sourceBar();
        setLength(state.length());
        display(state.index());
    }

    private void setLength(int n) {
        barCount = n;
        length.setSelectedItem(n);
    }

    private void resize(int n) {
        if (n == barCount) return;
        // Right-click capture initially reads one bar. Fetch the additional bars
        // before mutating the draft, leaving clipped ranges and drawn notes intact.
        var extra = new ArrayList<Bar>();
        if (n > barCount && sourceBar != 0 && sourceBar == (int)first.getValue()) {
            try {
                for (int i = barCount; i < n; i++)
                    extra.add(CustomRhythm.readBar(score, track, sourceBar + i, null));
            } catch (IllegalArgumentException ex) {
                setLength(barCount);
                warn(ex.getMessage());
                return;
            }
        }
        snapshot();
        for (int i = 0; i < extra.size(); i++) bars.set(barCount + i, extra.get(i));
        if (sourceBar != (int)first.getValue()) sourceBar = 0;
        setLength(n);
        display(Math.min(index, n - 1));
    }

    private void edited() { replace(grid.bar()); }
    private void replace(Bar bar) {
        if (bars.get(index).equals(bar)) return;
        snapshot();
        sourceBar = 0;
        bars.set(index, bar);
        display(index);
    }

    private void load(boolean useSelection) {
        try {
            if (useSelection && selection == null) return;
            first.commitEdit();
            int start = (int)first.getValue();
            int size = barCount;
            if (useSelection) {
                start = Measure.tickToMeasure(score, selection.start()) + 1;
                size = Measure.tickToMeasure(score, selection.end() - 1) - start + 2;
                if (size > MAX_BARS) throw new IllegalArgumentException(text(
                        "Select up to %d bars, or use Load bars.",
                        "최대 %d마디까지 선택하거나 ‘마디 가져오기’를 사용하세요.",
                        "%d小節以内を選ぶか「小節を取り込む」を使用してください。").formatted(MAX_BARS));
            }
            var input = new ArrayList<Bar>();
            for (int i = 0; i < size; i++) {
                input.add(CustomRhythm.readBar(score, track, start + i, useSelection ? selection : null));
            }
            if (CustomRhythm.mask(input) == 0) throw new IllegalArgumentException(text(
                    "No sounding notes in the first three parts of this range.",
                    "해당 구간의 멜로디와 두 화음 파트에 소리 나는 노트가 없습니다.",
                    "この範囲の最初の3パートに発音する音符がありません。"));
            // A shorter import cannot leak a previous draft's hidden tail on expansion.
            for (int i = size; i < MAX_BARS; i++) input.add(blank(start + i));
            snapshot();
            bars.clear();
            bars.addAll(input);
            sourceBar = useSelection ? 0 : start;
            first.setValue(start);
            setLength(size);
            display(0);
        } catch (ParseException | IllegalArgumentException ex) {
            warn(ex.getMessage());
        }
    }

    private void warn(String message) {
        JOptionPane.showMessageDialog(panel.isShowing() ? panel : null, message, TITLE, JOptionPane.WARNING_MESSAGE);
    }

    private CustomRhythm build() {
        return new CustomRhythm(name.getText(), bars.subList(0, barCount).stream().map(b -> b.selected(choice())).toList());
    }

    CustomRhythm show(Component owner, RhythmStore store, boolean capture) {
        if (capture) load(selection != null);
        Object[] buttons = {text("Save rhythm", "리듬 저장", "リズムを保存"), UIManager.getString("OptionPane.cancelButtonText")};
        while (JOptionPane.showOptionDialog(owner, panel, TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, buttons, buttons[0]) == 0) {
            try {
                var result = build();
                try {
                    store.save(result, false);
                } catch (FileAlreadyExistsException duplicate) {
                    String question = text("Replace the saved rhythm “%s”?", "저장된 ‘%s’ 리듬을 덮어쓸까요?",
                            "保存済みの「%s」を上書きしますか？").formatted(result.name());
                    if (JOptionPane.showConfirmDialog(owner, question, TITLE, JOptionPane.YES_NO_OPTION,
                            JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) continue;
                    store.save(result, true);
                }
                return result;
            } catch (IllegalArgumentException ex) {
                warn(ex.getMessage());
            } catch (IOException ex) {
                warn(text("Could not save the rhythm. Check the user-data/rhythms folder.",
                        "리듬을 저장하지 못했습니다. user-data/rhythms 폴더를 확인하세요.",
                        "リズムを保存できませんでした。user-data/rhythms フォルダを確認してください。"));
            }
        }
        return null;
    }
}
