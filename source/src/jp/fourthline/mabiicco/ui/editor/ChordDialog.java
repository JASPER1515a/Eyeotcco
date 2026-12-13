package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.*;
import java.io.IOException;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import javax.swing.*;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.MMLSeqView;
import jp.fourthline.mmlTools.*;

public final class ChordDialog {
    public static final String TITLE = text("Insert chord accompaniment", "코드 반주 입력", "コード伴奏を入力");
    public static final String BASS = text("Insert bass line", "베이스 찍기", "ベースを入力");
    private record Progression(List<String> chords, int repeats) {}
    private static final WeakHashMap<MMLScore, Progression> previous = new WeakHashMap<>();
    private final MMLScore score;
    private final MMLTrack active;
    private final RhythmStore store;
    private final MMLEditor.TickRange selection;
    private final JPanel panel = new JPanel(new BorderLayout(6, 8));
    private final JTabbedPane tabs = new JTabbedPane();
    private final JSpinner start, repeats;
    private final JComboBox<Integer> length = new JComboBox<>();
    private final List<JComboBox<String>> chords = new ArrayList<>();
    private final JLabel repeatLabel = new JLabel(), summary = new JLabel(), notice = new JLabel();
    private final Settings accompaniment, bass;
    private boolean loading;

    public static void show(Frame owner, MMLSeqView view) { show(owner, view, false); }

    public static void show(Frame owner, MMLSeqView view, boolean useBass) {
        var track = view.getSelectedTrack();
        if (track == null || MabiDLS.getInstance().getSequencer().isRunning()) return;
        var form = new ChordDialog(view.getMMLScore(), track, (int)view.getEditSequencePosition(), view.timeSelection(),
                new RhythmStore(), useBass);
        form.open(owner, view);
    }

    public static void capture(Frame owner, MMLSeqView view) {
        var track = view.getSelectedTrack();
        if (track == null || MabiDLS.getInstance().getSequencer().isRunning()) return;
        var score = view.getMMLScore();
        var range = view.timeSelection();
        int bar = Measure.tickToMeasure(score, view.rhythmSourceTick()) + 1;
        var saved = new RhythmEditor(score, track, range, bar, 8, null).show(owner, new RhythmStore(), true);
        if (saved != null) JOptionPane.showMessageDialog(owner,
                text("Saved “%s”. Choose My rhythms in the chord or bass tab.",
                     "‘%s’ 리듬을 저장했습니다. 코드 반주 입력 또는 베이스 찍기 탭에서 ‘내 리듬’을 선택하세요.",
                     "「%s」を保存しました。コード伴奏またはベースのタブで「マイリズム」を選択してください。").formatted(saved.name()),
                RhythmEditor.TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    private static JPanel rows(Component... items) {
        var result = new JPanel(new GridLayout(0,1,0,2));
        for (var item : items) result.add(item);
        return result;
    }
    private static JPanel row(Component... items) {
        var result = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 2));
        for (var item : items) result.add(item);
        return result;
    }

    ChordDialog(MMLScore score, MMLTrack active, int tick, MMLEditor.TickRange selection, RhythmStore store, boolean useBass) {
        this.score = score;
        this.active = active;
        this.store = store;
        this.selection = selection;
        int lastBar = Measure.tickToMeasure(score, MMLEvent.MAX_TICK - 1);
        int currentBar = Math.max(1, Math.min(lastBar, Measure.tickToMeasure(score, tick) + 1));
        start = new JSpinner(new SpinnerNumberModel(currentBar, 1, lastBar, 1));
        repeats = new JSpinner(new SpinnerNumberModel(1, 1, lastBar, 1));
        var progression = previous.get(score);
        var symbols = List.of("C", "G", "Am", "F");
        var chordRow = new JPanel(new GridLayout(0,4,8,5));
        for (int i = 0; i < ChordPattern.MAX_CHORDS; i++) {
            length.addItem(i + 1);
            var chord = ChordPicker.combo(i);
            chord.setSelectedItem(progression != null && i < progression.chords.size() ? progression.chords.get(i) : symbols.get(i % symbols.size()));
            chords.add(chord);
            chordRow.add(ChordPicker.cell(i, chord));
        }
        if (progression != null) {
            length.setSelectedItem(progression.chords.size());
            repeats.setValue(progression.repeats);
        }
        var header = new JPanel(new BorderLayout(4, 6));
        header.add(row(new JLabel(text("Starting bar", "시작 마디", "開始小節")), start,
                new JLabel(text("Bars per progression", "진행 길이(마디)", "進行の小節数")), length, repeatLabel, repeats),
                BorderLayout.NORTH);
        header.add(chordRow);
        panel.add(header, BorderLayout.NORTH);
        accompaniment = new Settings(false);
        bass = new Settings(true);
        summary.setName("chord.summary");
        header.add(row(summary, accompaniment.clip, bass.clip), BorderLayout.SOUTH);
        tabs.addTab(TITLE, accompaniment.body);
        tabs.addTab(BASS, bass.body);
        tabs.setSelectedIndex(useBass ? 1 : 0);
        panel.add(tabs);
        panel.add(notice, BorderLayout.SOUTH);
        start.setName("chord.start");
        length.setName("chord.length");
        repeats.setName("chord.repeats");
        tabs.setName("chord.tabs");
        tabs.addChangeListener(e -> refresh());
        length.addActionListener(e -> resetSpan());
        repeats.addChangeListener(e -> resetSpan());
        start.addChangeListener(e -> refresh());
        reload(null, null);
        refresh();
    }

    private void resetSpan() {
        accompaniment.clip.setSelected(false);
        bass.clip.setSelected(false);
        refresh();
    }

    private int requestedBars() { return (int)length.getSelectedItem() * (int)repeats.getValue(); }
    private Settings selected() { return tabs.getSelectedIndex() == 1 ? bass : accompaniment; }

    private void refresh() {
        int bars = (int)length.getSelectedItem();
        for (int i = 0; i < chords.size(); i++) chords.get(i).setEnabled(i < bars);
        var active = selected();
        var saved = active.chosen();
        boolean longer = saved != null && saved.bars().size() > requestedBars();
        repeatLabel.setText(longer ? text("Chord repeats", "코드 반복", "コード反復")
                : bars == 1 ? text("Number of bars", "마디 수", "小節数")
                : text("Repeat count", "반복 횟수", "繰り返し回数"));
        int first = (int)start.getValue();
        long count = ChordPattern.barCount(bars, (int)repeats.getValue(), saved, active.clip.isSelected());
        summary.setText(text("Bars %d–%d · %d bars total", "%d~%d마디 · 총 %d마디", "%d～%d小節目・全%d小節")
                .formatted(first, first + count - 1, count));
        for (var s : List.of(accompaniment, bass)) {
            s.clip.setVisible(s == active && longer);
            if (s.clip.isVisible()) s.clip.setText(text("Only the first %d bars", "앞 %d마디만 입력", "先頭の%d小節のみ入力")
                    .formatted(requestedBars()));
        }
        accompaniment.update();
        bass.update();
    }

    private void reload(Settings requester, CustomRhythm result) {
        loading = true;
        try {
            var patterns = store.load();
            for (Settings s : List.of(accompaniment, bass)) {
                var previous = requester == s && result != null ? result : s.saved();
                s.bank.setModel(new DefaultComboBoxModel<>(patterns.toArray(CustomRhythm[]::new)));
                if (previous != null) {
                    for (var r : patterns) if (r.name().equals(previous.name())) s.bank.setSelectedItem(r);
                }
                s.custom.setEnabled(!patterns.isEmpty());
                if (patterns.isEmpty()) s.standard.setSelected(true);
                else if (s == requester && result != null) s.custom.setSelected(true);
                if (s == requester || previous == null || !previous.equals(s.saved())) s.selectParts();
            }
            notice.setText(store.unreadableCount() == 0 ? "" : text("Skipped %d unreadable rhythms.",
                    "읽을 수 없는 리듬 %d개를 건너뛰었습니다.", "読み込めないリズム%d件を除外しました。").formatted(store.unreadableCount()));
        } catch (IOException ex) {
            notice.setText(text("Check the user-data/rhythms folder.", "user-data/rhythms 폴더를 확인하세요.",
                    "user-data/rhythms フォルダを確認してください。"));
        } finally {
            loading = false;
            refresh();
        }
    }

    private final class Settings {
        private final boolean single;
        private final JPanel body = new JPanel(new BorderLayout());
        private final JComboBox<BassLine.Style> style = new JComboBox<>(BassLine.Style.values());
        private final JComboBox<?> presets;
        private final JComboBox<CustomRhythm> bank = new JComboBox<>();
        private final JRadioButton standard = new JRadioButton(text("Presets", "기본 리듬", "プリセット"), true);
        private final JRadioButton custom = new JRadioButton(text("My rhythms", "내 리듬", "マイリズム"));
        private final JButton modify = new JButton(text("Edit…", "수정…", "編集…"));
        private final JButton delete = new JButton(text("Delete", "삭제", "削除"));
        private final AbstractButton[] lanes = new AbstractButton[3];
        private final ButtonGroup oneLane = new ButtonGroup();
        private final JComboBox<String> pair = new JComboBox<>(new String[]{
                text("Low + middle", "낮은음 + 가운데음", "低音 + 中音"),
                text("Low + high", "낮은음 + 높은음", "低音 + 高音"),
                text("Middle + high", "가운데음 + 높은음", "中音 + 高音")});
        private final JLabel info = new JLabel(), detail = new JLabel();
        private final JSpinner octave;
        private final JSpinner volume = new JSpinner(new SpinnerNumberModel(8, 0, 15, 1));
        private final JCheckBox clip = new JCheckBox();
        private final JCheckBox uniform = new JCheckBox(text("Uniform volume", "볼륨 통일", "音量を統一"));
        private final JComboBox<String> target = new JComboBox<>(new String[]{text("Current track", "현재 트랙", "現在のトラック"),
                text("New track", "새 트랙", "新しいトラック")});

        Settings(boolean single) {
            this.single = single;
            var prefix = single ? "bass." : "chord.";
            octave = new JSpinner(single ? new SpinnerNumberModel(2, 1, 3, 1) : new SpinnerNumberModel(4, 0, 8, 1));
            presets = single ? new JComboBox<>(BassLine.Pulse.values()) : new JComboBox<>(ChordPattern.Rhythm.values());
            if (single) {
                presets.setSelectedItem(BassLine.Pulse.EIGHTHS);
                target.setSelectedIndex(1);
            }
            var mode = new ButtonGroup();
            mode.add(standard);
            mode.add(custom);
            custom.setEnabled(false);
            var create = new JButton(text("New rhythm…", "새 리듬…", "新規リズム…"));
            var measure = new JButton(text("Compare MML length", "MML 글자 수 비교", "MML 文字数の比較"));
            uniform.setToolTipText(text("All new notes use this volume. The saved rhythm stays unchanged.",
                    "생성되는 노트만 지정한 볼륨으로 통일합니다. 저장한 리듬은 유지됩니다.",
                    "生成する音符だけ音量を統一します。保存したリズムは変わりません。"));
            style.setName(prefix+"style");
            standard.setName(prefix+"standard");
            custom.setName(prefix+"custom");
            presets.setName(prefix+"presets");
            presets.setMaximumRowCount(14);
            bank.setName(prefix+"bank");
            bank.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean selected, boolean focus) {
                    putClientProperty("html.disable", Boolean.TRUE);
                    if (value instanceof CustomRhythm r)
                        value = text("%d bars · %d parts   %s", "%d마디 · %d파트   %s", "%d小節・%dパート   %s")
                                .formatted(r.bars().size(), Integer.bitCount(r.mask()), r.name());
                    return super.getListCellRendererComponent(list, value, i, selected, focus);
                }
            });
            bank.setPreferredSize(new Dimension(255, presets.getPreferredSize().height));
            pair.setName(prefix+"pair");
            volume.setName(prefix+"volume");
            uniform.setName(prefix+"uniform");
            clip.setName(prefix+"clip");
            clip.addActionListener(e -> refresh());
            octave.setName(prefix+"octave");
            target.setName(prefix+"target");
            target.setToolTipText(active.getTrackName());
            measure.setName(prefix+"count");
            create.setName(prefix+"new");
            modify.setName(prefix+"modify");
            delete.setName(prefix+"delete");
            var voices = row(new JLabel(text("Use parts", "적용할 파트", "使用パート")));
            for (int i = 0; i < lanes.length; i++) {
                var lane = single ? new JRadioButton() : new JCheckBox();
                lanes[i] = lane;
                lane.setText(text("Part %d", "%d파트", "パート%d").formatted(i+1));
                lane.setName(prefix+"lane"+i);
                if (single) oneLane.add(lane);
                lane.addActionListener(e -> update());
                voices.add(lane);
            }
            if (!single) voices.add(pair);
            var first = single ? row(new JLabel(text("Technique", "베이스 주법", "奏法")), style,
                    new JLabel(text("One voice · o1–o3", "단일 성부 · o1~o3", "単音 · o1～o3")))
                    : row(new JLabel(text("Strums use up to 3 parts. Arpeggios use 1 part.",
                            "스트로크는 최대 3파트, 아르페지오는 1파트를 사용합니다.",
                            "ストロークは最大3パート、アルペジオは1パートを使います。")));
            var form = rows(first, row(standard, presets), row(custom, bank, create, modify, delete),
                    voices, row(info), row(new JLabel(text("Root octave", "근음 옥타브", "ルートのオクターブ")), octave,
                            new JLabel(text("Volume", "볼륨", "音量")), volume, uniform), row(detail),
                    row(new JLabel(text("Destination", "입력 위치", "入力先")), target, measure));
            body.setBorder(BorderFactory.createEmptyBorder(5,5,5,5));
            body.add(form, BorderLayout.NORTH);
            standard.addActionListener(e -> { clip.setSelected(false); refresh(); });
            custom.addActionListener(e -> { clip.setSelected(false); refresh(); });
            bank.addActionListener(e -> {
                if (!loading) { selectParts(); refresh(); }
            });
            uniform.addActionListener(e -> update());
            create.addActionListener(e -> edit(null));
            modify.addActionListener(e -> edit(saved()));
            delete.addActionListener(e -> remove());
            measure.addActionListener(e -> {
                try {
                    var plan = build(false);
                    ChordCount.show(panel, plan, (int)volume.getValue());
                } catch (IllegalArgumentException | ParseException ex) { warn(panel, ex.getMessage()); }
            });
        }

        private CustomRhythm saved() { return (CustomRhythm)bank.getSelectedItem(); }

        private CustomRhythm chosen() { return custom.isSelected() ? saved() : null; }

        private void selectParts() {
            clip.setSelected(false);
            int mask = saved() == null ? 0 : saved().mask();
            if (single) oneLane.clearSelection();
            for (int i = 0; i < 3; i++)
                lanes[i].setSelected((mask & (1 << i)) != 0 && (!single || i == Integer.numberOfTrailingZeros(mask)));
            if (!single) pair.setSelectedIndex(mask == 5 ? 1 : mask == 6 ? 2 : 0);
        }

        private int checked() {
            int mask = 0;
            for (int i = 0; i < 3; i++) if (lanes[i].isSelected()) mask |= 1 << i;
            return mask;
        }

        private void update() {
            boolean mine = custom.isSelected() && saved() != null;
            presets.setEnabled(!mine);
            bank.setEnabled(mine);
            bank.setToolTipText(mine ? text("Rhythm · ", "리듬 · ", "リズム ・ ") + saved().name() : null);
            modify.setEnabled(mine);
            delete.setEnabled(mine);
            for (int i = 0; i < 3; i++) lanes[i].setEnabled(mine && (saved().mask() & 1 << i) != 0);
            pair.setEnabled(mine && Integer.bitCount(checked()) == 2);
            String pattern = "";
            if (mine) {
                int n = saved().bars().size();
                int mask = checked();
                long used = saved().bars().stream().filter(b -> (b.mask() & mask) != 0).count();
                if (n > requestedBars() && clip.isSelected()) {
                    pattern = text("First %d of %d bars", "저장된 %2$d마디 중 앞 %1$d마디", "全%2$d小節の先頭%1$d小節")
                            .formatted(requestedBars(), n);
                } else if (used < n && mask != 0) {
                    pattern = text("Notes in %d/%d bars", "%2$d마디 중 %1$d마디에 노트 있음", "全%2$d小節中%1$d小節に音符あり")
                            .formatted(used, n);
                } else if (n > requestedBars()) {
                    pattern = text("Cycle chords for %d bars", "%d마디까지 코드 반복", "%d小節分コードを反復").formatted(n);
                } else pattern = text("%d-bar rhythm", "%d마디 리듬", "%d小節のリズム").formatted(n);
                pattern += "  ·  ";
                pattern += single ? text("Select one part to play the bass.", "선택한 한 파트의 리듬으로 베이스를 연주합니다.",
                        "選択した1パートのリズムでベースを演奏します。") : RhythmEditor.mapping(checked());
            } else {
                pattern = text("Create a rhythm here or load notes from the current track.",
                        "‘새 리듬’에서 직접 찍거나 현재 트랙의 리듬을 가져올 수 있습니다.",
                        "「新規リズム」で入力するか現在のトラックから取り込めます。");
            }
            info.setText(pattern);
            boolean keepLevels = mine && !uniform.isSelected();
            volume.setEnabled(!keepLevels);
            detail.setText(uniform.isSelected() ? text("Every generated note uses the specified volume.",
                    "생성할 노트를 모두 지정한 볼륨으로 맞춥니다.", "すべての音符に指定した音量を適用します。")
                    : keepLevels ? text("Uses the saved note volumes.", "저장된 노트별 볼륨을 유지합니다.", "保存した音量を保持します。")
                    : text("Uses the preset's accents.", "기본 리듬에 설정된 강약을 사용합니다.", "プリセットの強弱を使います。"));
        }

        private void edit(CustomRhythm source) {
            try {
                start.commitEdit();
                volume.commitEdit();
                var editor = new RhythmEditor(score, active, selection, (int)start.getValue(), (int)volume.getValue(), source);
                var r = editor.show(panel, store, false);
                if (r != null) reload(this, r);
            } catch (IllegalArgumentException | ParseException ex) { warn(panel, ex.getMessage()); }
        }

        private void remove() {
            var r = saved();
            if (r == null) return;
            String question = text("Delete the saved rhythm “%s”?", "저장된 ‘%s’ 리듬을 삭제할까요?",
                    "保存済みの「%s」を削除しますか？").formatted(r.name());
            if (JOptionPane.showConfirmDialog(panel, question, RhythmEditor.TITLE, JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            try {
                store.delete(r.name());
                reload(this, null);
            } catch (IOException ex) {
                warn(panel, text("Unable to delete the saved rhythm.", "저장된 리듬을 삭제하지 못했습니다.", "削除できませんでした。"));
            }
        }
    }

    private List<String> progression() {
        var symbols = new ArrayList<String>();
        for (int i = 0; i <= length.getSelectedIndex(); i++) symbols.add(chords.get(i).getEditor().getItem().toString().strip());
        return List.copyOf(symbols);
    }

    ChordPattern build(boolean applyUniform) throws ParseException {
        var s = selected();
        for (var spinner : new JSpinner[]{start,repeats,s.octave,s.volume}) spinner.commitEdit();
        var symbols = progression();
        int oct = (int)s.octave.getValue(), v = (int)s.volume.getValue();
        int bar = (int)start.getValue(), times = (int)repeats.getValue();
        boolean uniform = applyUniform && s.uniform.isSelected();
        var saved = s.chosen() == null ? null : s.chosen().selected(s.checked());
        boolean clip = s.clip.isSelected();
        if (s.single) return ChordPattern.bass(score, symbols, oct, v, bar, times,
                (BassLine.Style)s.style.getSelectedItem(), saved == null ? (BassLine.Pulse)s.presets.getSelectedItem() : null,
                saved, uniform, clip);
        if (saved != null) return new ChordPattern(score, symbols, oct, v, bar, times, saved,
                new int[]{3, 5, 6}[s.pair.getSelectedIndex()], uniform, clip);
        return new ChordPattern(score, symbols, oct, v, bar, times, (ChordPattern.Rhythm)s.presets.getSelectedItem(), uniform);
    }

    private static void warn(Component owner, String message) {
        JOptionPane.showMessageDialog(owner, message, TITLE, JOptionPane.WARNING_MESSAGE);
    }

    private void open(Frame owner, MMLSeqView view) {
        Object[] buttons = {text("Insert", "입력", "入力"), UIManager.getString("OptionPane.cancelButtonText")};
        String title = TITLE + " / " + BASS;
        while (JOptionPane.showOptionDialog(owner, panel, title, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, buttons, buttons[0]) == 0) {
            if (view.getMMLScore() != score || view.getSelectedTrack() != active
                    || MabiDLS.getInstance().getSequencer().isRunning()) return;
            try {
                var s = selected();
                var plan = build(true);
                var symbols = progression();
                boolean add = s.target.getSelectedIndex() == 1;
                if (add && score.getTrackCount() >= MMLScore.MAX_TRACK) {
                    throw new IllegalArgumentException(text("Track limit reached.", "트랙 수가 최대입니다.", "トラック数の上限です。"));
                }
                MMLTrack track = active;
                if (add) {
                    track = new MMLTrack(active.getCommonStartOffset(), 0, 0);
                    track.setProgram(active.getProgram());
                    String kind = s.single ? BASS : s.custom.isSelected() ? s.saved().name() : s.presets.getSelectedItem().toString();
                    track.setTrackName(String.join("–", symbols) + " · " + kind);
                }
                if (!plan.insert(track, InstClass.getEnablePartByProgram(track.getProgram()))) {
                    throw new IllegalArgumentException(text("Not enough empty parts. Choose a new track or a different bar.",
                            "빈 파트가 부족하거나 트랙 시작 전입니다. 새 트랙 또는 다른 시작 마디를 선택하세요.",
                            "空きパートが足りないか、開始位置より前です。新しいトラックか別の小節を選択してください。"));
                }
                if (add) view.addMMLTrack(track);
                else view.updateActivePart(true);
                previous.put(score, new Progression(symbols, (int)repeats.getValue()));
                view.updatePianoRollView();
                return;
            } catch (ParseException | IllegalArgumentException ex) { warn(owner, ex.getMessage()); }
        }
    }
}
