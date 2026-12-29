package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.Frame;
import java.awt.GridLayout;
import java.util.Arrays;
import java.util.WeakHashMap;
import javax.swing.*;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.MMLSeqView;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** Shared by manual editing, importing a score and importing only its performance direction. */
public final class SwingDialog {
    public static final String TITLE = text("Convert note swing", "노트 스윙 전환", "音符のスウィング変換");
    private SwingDialog() {}

    private record Ratio(int a, int b, String label) {
        int first(int pair) { return SwingGrid.split(pair == MMLTickTable.TPQN ? 8 : 16, a, b); }
        String ticks(int pair) { return first(pair) + " + " + (pair - first(pair)); }
        String thirds(int pair) {
            int lead = SwingTiming.tripletFirst(pair, first(pair));
            return lead + " + " + pair / 3 + " + " + (pair - lead - pair / 3);
        }
        @Override public String toString() { return a + ":" + b + "   " + label; }
    }
    private static final Ratio[] RATIOS = {
        new Ratio(1, 1, text("Straight", "정박", "ストレート")),
        new Ratio(3, 2, text("Light", "약한 스윙", "軽め")),
        new Ratio(2, 1, text("Triplet swing", "셋잇단 스윙", "3連符スウィング")),
        new Ratio(3, 1, text("Dotted", "점음표 스윙", "付点")),
        new Ratio(1, 2, text("Reverse", "역스윙", "逆スウィング"))
    };
    // Remember a conversion only while the same, unchanged score is open.
    private record Previous(byte[] state, int unit, Ratio ratio) {}
    private static final WeakHashMap<MMLScore, Previous> previous = new WeakHashMap<>();

    public static void show(Frame owner, MMLSeqView view, int bpm, int unit) {
        if (MabiDLS.getInstance().getSequencer().isRunning()) return;
        var score = view.getMMLScore();
        if (score.getTotalTickLength() == 0 && bpm == 0) {
            JOptionPane.showMessageDialog(owner, text("Open a score with notes before applying swing.",
                    "스윙을 적용할 노트가 없습니다. 악보를 먼저 열어 주세요.",
                    "スウィングを適用する音符のある楽譜を開いてください。"), TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        MMLScore result = choose(owner, score, bpm, unit, false, true);
        if (result != null && score == view.getMMLScore() && !MabiDLS.getInstance().getSequencer().isRunning()) {
            view.applyTiming(result);
        }
    }

    public static MMLScore choose(Frame owner, MMLScore score, int bpm, int swingUnit,
                                  boolean importing, boolean allowTempo) {
        boolean marked = bpm != 0 || swingUnit != 0;
        boolean empty = score.getTotalTickLength() == 0;
        var prior = previous.get(score);
        if (prior != null && !Arrays.equals(score.getObjectState(), prior.state)) prior = null;
        var unit = new JComboBox<>(new String[]{text("Eighth notes", "8분음표", "8分音符"),
                text("Sixteenth notes", "16분음표", "16分音符")});
        int basis = swingUnit != 0 ? swingUnit : prior != null ? prior.unit : 8;
        // Reopened scores no longer have session metadata. Favor the shorter
        // subdivision only when it is the only one with a consistent pattern.
        int[] eighths = empty ? null : SwingGrid.detect(score, 8);
        int[] sixteenths = empty ? null : SwingGrid.detect(score, 16);
        if (swingUnit == 0 && prior == null && eighths == null && sixteenths != null) basis = 16;
        unit.setSelectedIndex(basis == 16 ? 1 : 0);
        var from = new JComboBox<>(RATIOS);
        final Previous last = prior;
        var detected = new JLabel();
        var stabilize = new JCheckBox(text("Stabilize note timing", "노트 안정화", "音符のタイミングを安定化"), !marked || swingUnit != 0);
        var triplets = new JCheckBox(text("Apply swing to existing triplets", "3연음에도 스윙 적용", "既存の3連符にもスウィングを適用"));
        triplets.setName("swing.triplets");
        triplets.setToolTipText(text("Includes groups of three consecutive notes that fill one pair.",
                "기준 음표 두 개 길이를 채우는 연속된 3연음에 적용합니다.",
                "基準の音符2つ分を埋める、連続した3連符に適用します。"));
        var tripletPreview = new JLabel();
        tripletPreview.setName("swing.tripletPreview");
        var to = new JComboBox<>(RATIOS);
        to.setSelectedItem(RATIOS[2]);
        Runnable lookup = () -> {
            int value = unit.getSelectedIndex() == 0 ? 8 : 16;
            Ratio inferred = last != null && last.unit == value ? last.ratio : null;
            if (inferred == null && !empty) {
                int[] ratio = value == 8 ? eighths : sixteenths;
                if (ratio != null) for (Ratio r : RATIOS) {
                    if (ratio[0] == r.a && ratio[1] == r.b) inferred = r;
                }
            }
            from.setSelectedItem(inferred == null ? RATIOS[0] : inferred);
            detected.setText(inferred == null
                    ? text("Current ratio uncertain. Check before applying.", "현재 비율을 확정하기 어렵습니다. 적용 전에 확인하세요.",
                           "現在の比率を判別できません。適用前に確認してください。")
                    : text("Estimated current ratio   ", "현재 비율 추정   ", "推定された現在の比率   ") + inferred);
            if (marked && swingUnit == 0) to.setSelectedItem(from.getSelectedItem());
        };
        lookup.run();
        var preview = new JLabel();
        var warning = new JLabel();
        var useBpm = new JCheckBox(text("Initial tempo (BPM)", "시작 템포 (BPM)", "開始テンポ (BPM)"), bpm > 0 && allowTempo);
        var tempo = new JSpinner(new SpinnerNumberModel(bpm > 0 ? bpm : 120, 20, 360, 1));
        tempo.setEnabled(useBpm.isSelected());
        useBpm.addActionListener(e -> tempo.setEnabled(useBpm.isSelected()));
        var fields = new JPanel(new GridLayout(0, 2, 12, 6));
        if (bpm != 0 && allowTempo) {
            fields.add(useBpm);
            fields.add(tempo);
        }
        if (!empty) {
            fields.add(new JLabel(text("Note value", "기준 음표", "音符の単位")));
            fields.add(unit);
            fields.add(new JLabel(text("Current ratio", "현재 비율", "現在の比率")));
            fields.add(from);
            fields.add(new JLabel(text("Target ratio", "바꿀 비율", "変換後の比率")));
            fields.add(to);
            fields.add(new JLabel(text("Pair length (ticks)", "두 음의 길이 (틱)", "音符の長さ (ティック)")));
            fields.add(preview);
            fields.add(triplets);
            fields.add(tripletPreview);
        }
        Runnable update = () -> {
            int pair = MMLTickTable.TPQN / (unit.getSelectedIndex() + 1);
            var a = (Ratio)from.getSelectedItem();
            var b = (Ratio)to.getSelectedItem();
            preview.setText(a.ticks(pair) + "  →  " + b.ticks(pair));
            // Previously swung pairs may still be accompanied by straight triplets.
            String before = a == RATIOS[0] ? a.thirds(pair) + "  →  "
                    : text("Result  ", "적용 후  ", "変換後  ");
            tripletPreview.setText(triplets.isSelected() ? before + b.thirds(pair)
                    : text("Keep original triplet timing", "기존 3연음 유지", "元の3連符を維持"));
            tripletPreview.setEnabled(triplets.isSelected());
            warning.setText(pair == 48 && b == RATIOS[1]
                    ? text("Approximate 3:2 as 28 + 20 ticks for mobile.", "모바일 호환을 위해 3:2에 가까운 28 + 20틱을 사용합니다.",
                           "モバイル互換のため3:2に近い28 + 20ティックを使います。")
                    : text("Stabilization aligns nearby edges and checks short durations.",
                           "안정화를 켜면 박자에 가까운 노트를 정렬하고 짧은 음과 쉼표를 검사합니다.",
                           "安定化で拍に近い位置を整え、短い音符と休符をチェックします。"));
        };
        unit.addActionListener(e -> { lookup.run(); update.run(); });
        from.addActionListener(e -> update.run());
        to.addActionListener(e -> update.run());
        triplets.addActionListener(e -> update.run());
        update.run();
        var content = new java.util.ArrayList<Object>();
        if (marked) {
            String found = text("Detected", "인식한 지시", "検出した指示");
            if (bpm != 0) found += "   " + bpm + " BPM";
            if (swingUnit != 0) found += text("   1/%d swing (2:1)", "   %d분음표 스윙 (2:1)", "   %d分音符スウィング (2:1)").formatted(swingUnit);
            content.add(found);
            if (bpm != 0 && !allowTempo) content.add(text("Adding tracks keeps the project's tempo.",
                    "트랙을 추가할 때는 현재 악보의 템포를 유지합니다.", "トラックの追加時は現在の楽譜のテンポを維持します。"));
        }
        content.add(empty ? text("No notes to convert. Only the initial tempo can be set.",
                    "노트가 없어 시작 템포만 적용할 수 있습니다.", "音符がないため開始テンポのみ設定できます。")
                : importing ? text("Applies to all parts of the incoming score.",
                    "가져올 악보의 모든 파트에 적용합니다.", "読み込む楽譜の全パートに適用します。")
                : text("All tracks and parts of the open score will change. Undo with Ctrl+Z.",
                    "현재 악보의 모든 트랙과 파트에 적용합니다. Ctrl+Z로 되돌릴 수 있습니다.",
                    "現在の楽譜の全トラック・全パートに適用します。Ctrl+Zで元に戻せます。"));
        content.add(fields);
        if (!empty) {
            content.add(detected);
            content.add(stabilize);
            content.add(warning);
        }
        String apply = text("Apply", "적용", "適用");
        String skip = text("Import unchanged", "변환 없이 가져오기", "変換せずに読み込む");
        String cancel = UIManager.getString("OptionPane.cancelButtonText");
        String[] options = importing ? new String[]{apply, skip, cancel} : new String[]{apply, cancel};
        while (true) {
            int answer = JOptionPane.showOptionDialog(owner, content.toArray(), TITLE, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, apply);
            if (answer == 1 && importing) return score;
            if (answer != 0) return null;
            try {
                int value = unit.getSelectedIndex() == 0 ? 8 : 16;
                var a = (Ratio)from.getSelectedItem();
                var b = empty ? a : (Ratio)to.getSelectedItem();
                boolean align = !empty && stabilize.isSelected();
                if (a == b && !useBpm.isSelected() && !align && !triplets.isSelected()) return score;
                if (useBpm.isSelected()) tempo.commitEdit();
                var result = convert(score, value, a.a, a.b, b.a, b.b, useBpm.isSelected() ? (int)tempo.getValue() : 0,
                        align, !empty && triplets.isSelected());
                if (!empty) previous.put(result, new Previous(result.getObjectState(), value, b));
                return result;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(owner, ex.getMessage(), TITLE, JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    static MMLScore convert(MMLScore score, int unit, int a, int b, int c, int d, int bpm, boolean align) throws Exception {
        return convert(score, unit, a, b, c, d, bpm, align, false);
    }

    static MMLScore convert(MMLScore score, int unit, int a, int b, int c, int d,
                            int bpm, boolean align, boolean triplets) throws Exception {
        MMLScore result = SwingTiming.apply(score, unit, a, b, c, d, align, triplets);
        if (bpm != 0) {
            new MMLTempoEvent(bpm, 0).appendToListElement(result.getTempoEventList());
            result.generateAll();
        }
        return result;
    }
}
