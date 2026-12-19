package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import java.awt.*;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;

/** Dedicated settings for the track/part area. Changes apply without a restart. */
public final class TrackPanelSettingsDialog {
    public static final String TITLE = text("Track panel display", "트랙 패널 표시 설정", "トラックパネル表示設定");
    private TrackPanelSettingsDialog() {}

    public static void show(Component parent) {
        var prefs = MabiIccoProperties.getInstance();
        var mode = new JComboBox<>(new String[]{text("Compact cards", "간결한 카드", "コンパクトカード"),
                text("Classic MML rows", "기존 MML 목록", "従来のMML一覧")});
        mode.setSelectedIndex(prefs.compactTrackPanel.get() ? 0 : 1);
        var width = new JSpinner(new SpinnerNumberModel(prefs.trackCardWidth.get().intValue(), 110, 260, 10));
        var height = new JSpinner(new SpinnerNumberModel(prefs.trackCardHeight.get().intValue(), 64, 120, 4));
        var scale = new JSpinner(new SpinnerNumberModel(prefs.trackPanelScale.get().intValue(), 75, 150, 5));
        mode.setName("eyeotcco.trackPanel.mode"); width.setName("eyeotcco.trackPanel.width");
        height.setName("eyeotcco.trackPanel.height"); scale.setName("eyeotcco.trackPanel.scale");
        var fields = new JPanel(new GridBagLayout());
        add(fields, 0, text("Layout", "화면 방식", "表示方式"), mode, "");
        add(fields, 1, text("Card width", "카드 폭", "カード幅"), width, "px");
        add(fields, 2, text("Card height", "카드 높이", "カード高さ"), height, "px");
        add(fields, 3, text("Text / control size", "글자 · 컨트롤 크기", "文字・操作サイズ"), scale, "%");
        Runnable state = () -> { boolean compact = mode.getSelectedIndex() == 0; width.setEnabled(compact); height.setEnabled(compact); scale.setEnabled(compact); };
        mode.addActionListener(e -> state.run()); state.run();
        JLabel hint = new JLabel("<html>" + text("Compact settings are independent of the main toolbar.<br>Use horizontal scrolling in narrow windows.",
                "카드 설정은 상단 도구 모음과 별도로 적용됩니다.<br>좁은 창에서는 패널을 가로로 스크롤할 수 있습니다.",
                "カード設定は上部ツールバーとは独立しています。<br>狭い画面では横にスクロールできます。") + "</html>");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton reset = new JButton(text("Defaults", "기본값", "初期値"));
        reset.addActionListener(e -> { mode.setSelectedIndex(0); width.setValue(148); height.setValue(64); scale.setValue(100); });
        JPanel bottom = new JPanel(new BorderLayout(16, 10)); bottom.add(hint); bottom.add(reset, BorderLayout.EAST);
        JPanel content = new JPanel(new BorderLayout(0, 16)); content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        content.add(fields); content.add(bottom, BorderLayout.SOUTH);
        Object[] options = {text("Apply", "적용", "適用"), text("Cancel", "취소", "キャンセル")};
        int result = JOptionPane.showOptionDialog(parent, content, TITLE, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (result != JOptionPane.OK_OPTION) return;
        try { width.commitEdit(); height.commitEdit(); scale.commitEdit(); }
        catch (java.text.ParseException invalid) { return; }
        prefs.compactTrackPanel.set(mode.getSelectedIndex() == 0);
        prefs.trackCardWidth.set((Integer)width.getValue()); prefs.trackCardHeight.set((Integer)height.getValue());
        prefs.trackPanelScale.set((Integer)scale.getValue());
        MMLTrackView.refreshLayoutPreferences();
    }

    private static void add(JPanel panel, int row, String name, JComponent field, String unit) {
        GridBagConstraints c = new GridBagConstraints(); c.gridy = row; c.insets = new Insets(5, 5, 5, 12);
        c.anchor = GridBagConstraints.LINE_START; c.gridx = 0; panel.add(new JLabel(name), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; panel.add(field, c);
        c.gridx = 2; c.fill = GridBagConstraints.NONE; c.weightx = 0; panel.add(new JLabel(unit), c);
    }
}
