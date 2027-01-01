package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import jp.fourthline.mabiicco.VisualStyle;
import jp.fourthline.mabiicco.VisualStyle.Palette;

/** Live, reversible color choices for the light editor. Only Apply writes settings. */
final class PalettePanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final String PREFIX = "eyeotcco.palette.";
    private static final String[] ROLES = {"selection", "button", "background"};
    private final String[] titles = {
        text("Selection", "선택 항목", "選択項目"),
        text("Buttons", "버튼", "ボタン"),
        text("Background", "배경", "背景")
    };
    private final String[] names = {
        text("Blue", "블루", "ブルー"), text("Forest", "포레스트", "フォレスト"),
        text("Lilac", "라일락", "ライラック"), text("Rose", "로즈", "ローズ"),
        text("Amber", "앰버", "アンバー"), text("Graphite", "그래파이트", "グラファイト")
    };
    private final String help = text("Dark backgrounds are lightened for readability.",
        "글자가 잘 보이도록 어두운 배경색은 밝게 조정합니다.", "文字が見やすいように暗い背景色は明るく調整します。");
    private final JLabel hint = new JLabel(help);
    private final JLabel currentName = new JLabel();
    private final JTextField[] hex = new JTextField[3];
    private final Swatch[] wheels = new Swatch[3];
    private final JButton apply = new JButton(text("Apply", "적용", "適用"));
    private final JButton cancel = new JButton(text("Cancel", "취소", "キャンセル"));
    private final Swatch[] schemes = new Swatch[VisualStyle.PRESETS.size()];
    private final Swatch[][] samples = new Swatch[3][];
    private final JPanel preview = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 7));
    private final JLabel selection = new JLabel(titles[0], SwingConstants.CENTER);
    private final JLabel button = new JLabel(titles[1], SwingConstants.CENTER);
    private Palette palette;
    private boolean syncing;
    private boolean closed;

    PalettePanel(Palette initial) {
        super(new BorderLayout(0, 18));
        palette = initial;
        setName(PREFIX + "editor");
        setBorder(BorderFactory.createEmptyBorder(20, 22, 16, 22));
        var list = new JPanel(new GridLayout(1, 0, 5, 0));
        for (int i = 0; i < schemes.length; i++) {
            var value = VisualStyle.PRESETS.get(i);
            var choice = new Swatch(value, null, names[i], 71, 73);
            choice.setName(PREFIX + "preset." + i);
            choice.addActionListener(e -> choose(value, -1));
            list.add(schemes[i] = choice);
        }
        var header = new JPanel(new BorderLayout());
        header.add(title(text("Presets", "추천 조합", "おすすめの配色")), BorderLayout.WEST);
        header.add(currentName, BorderLayout.EAST);
        var presets = new JPanel(new BorderLayout(0, 8));
        presets.add(header, BorderLayout.NORTH);
        presets.add(list);
        add(presets, BorderLayout.NORTH);

        var editor = new JPanel(new BorderLayout(0, 8));
        editor.add(title(text("Custom colors", "색상 조절", "色の調整")), BorderLayout.NORTH);
        var rows = new JPanel(new GridBagLayout());
        for (int i = 0; i < hex.length; i++) addRow(rows, i);
        editor.add(rows);
        hint.setFont(hint.getFont().deriveFont(12f));
        // Preview only local controls. Do not touch UIManager or the score while editing.
        preview.setName(PREFIX + "preview");
        preview.setBorder(BorderFactory.createLineBorder(StudioButton.color("divider")));
        var caption = new JLabel(text("Light preview", "화이트 모드 미리보기", "ライトのプレビュー"));
        caption.setForeground(new Color(0x263139));
        preview.add(caption);
        for (var sample : new JLabel[]{selection, button}) {
            sample.setOpaque(true);
            sample.setBorder(BorderFactory.createEmptyBorder(4, 14, 4, 14));
            preview.add(sample);
        }
        var info = new JPanel(new BorderLayout(0, 8));
        info.add(hint, BorderLayout.NORTH);
        info.add(preview);
        editor.add(info, BorderLayout.SOUTH);
        add(editor);

        var reset = new JButton(text("Restore defaults", "기본값 복원", "標準に戻す"));
        reset.setName(PREFIX + "reset");
        reset.addActionListener(e -> choose(VisualStyle.PRESETS.get(0), -1));
        cancel.setName(PREFIX + "cancel");
        apply.setName(PREFIX + "apply");
        var confirm = new JPanel(new GridLayout(1, 2, 8, 0));
        confirm.add(cancel);
        confirm.add(apply);
        var footer = new JPanel(new BorderLayout());
        footer.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, StudioButton.color("divider")),
            BorderFactory.createEmptyBorder(13, 0, 0, 0)));
        footer.add(reset, BorderLayout.WEST);
        footer.add(confirm, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        choose(initial, -1);
    }

    private static JLabel title(String text) {
        var label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 14f));
        return label;
    }

    private void addRow(JPanel grid, int role) {
        var label = new JLabel(titles[role]);
        label.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
        var c = new GridBagConstraints();
        c.gridy = role;
        c.gridx = 0;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(4, 0, 4, 14);
        grid.add(label, c);

        var colors = new JPanel(new GridLayout(1, 0, 2, 0));
        var values = VisualStyle.PRESETS.stream().map(p -> at(p, role)).toList();
        samples[role] = new Swatch[values.size()];
        for (int j = 0; j < values.size(); j++) {
            var value = values.get(j);
            var dot = new Swatch(null, value, titles[role] + " · " + names[j] + " " + code(value), 32, 32);
            dot.setName(PREFIX + ROLES[role] + ".sample." + j);
            dot.addActionListener(e -> edit(role, value));
            colors.add(samples[role][j] = dot);
        }
        c.gridx++;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        grid.add(colors, c);

        var custom = wheels[role] = new Swatch(null, null, text("Choose color", "다른 색상 선택", "別の色を選択") + " · " + titles[role], 34, 34);
        custom.setName(PREFIX + ROLES[role] + ".color");
        custom.addActionListener(e -> {
            Color color = JColorChooser.showDialog(this, titles[role], at(palette, role), false);
            if (color != null) edit(role, color);
            else custom.setSelected(custom.chosen != null);
        });
        c.gridx++;
        c.weightx = 0;
        c.insets = new Insets(4, 0, 4, 6);
        grid.add(custom, c);

        var field = hex[role] = new JTextField(8);
        field.setName(PREFIX + ROLES[role] + ".hex");
        field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        field.setHorizontalAlignment(JTextField.CENTER);
        field.setToolTipText(text("Hex color", "16진수 색상 코드", "16進カラーコード") + " · #RRGGBB");
        field.getAccessibleContext().setAccessibleName(titles[role] + " · HEX");
        field.addActionListener(e -> commitField(role));
        field.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                if (!closed && !e.isTemporary() && !syncing && e.getOppositeComponent() != cancel) commitField(role);
            }
        });
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { validateInputs(); }
            @Override public void removeUpdate(DocumentEvent e) { validateInputs(); }
            @Override public void changedUpdate(DocumentEvent e) { validateInputs(); }
        });
        label.setLabelFor(field);
        c.gridx++;
        c.insets = new Insets(4, 0, 4, 0);
        grid.add(field, c);
    }

    private static String code(Color c) { return String.format(Locale.ROOT, "#%06X", c.getRGB() & 0xFFFFFF); }

    private static Color at(Palette palette, int role) {
        return switch (role) {
            case 0 -> palette.selection();
            case 1 -> palette.button();
            default -> palette.background();
        };
    }

    private static Color parse(JTextField field) {
        String raw = field.getText().trim();
        if (raw.startsWith("#")) raw = raw.substring(1);
        return raw.matches("[0-9a-fA-F]{6}") ? new Color(Integer.parseInt(raw, 16)) : null;
    }

    private void validateInputs() {
        if (syncing) return;
        boolean valid = true;
        for (var field : hex) {
            boolean error = parse(field) == null;
            field.putClientProperty("JComponent.outline", error ? "error" : null);
            valid &= !error;
        }
        apply.setEnabled(valid);
        hint.setForeground(StudioButton.color(valid ? "muted" : "error"));
        hint.setText(valid ? help : text("Enter six hexadecimal digits, for example #0066CC.",
            "색상 코드를 #0066CC처럼 여섯 자리로 입력해 주세요.", "#0066CC のように6桁の16進数で入力してください。"));
    }

    private void commitField(int role) {
        Color c = parse(hex[role]);
        if (c != null && !code(at(palette, role)).equals(hex[role].getText())) edit(role, c);
    }

    private void edit(int role, Color color) {
        choose(new Palette(role == 0 ? color : palette.selection(), role == 1 ? color : palette.button(),
            role == 2 ? color : palette.background()), role);
    }

    private void choose(Palette value, int changedRole) {
        palette = value;
        int active = VisualStyle.PRESETS.indexOf(value);
        syncing = true;
        try {
            for (int i = 0; i < schemes.length; i++) schemes[i].setSelected(i == active);
            currentName.setText(active < 0 ? text("Custom", "사용자 설정", "カスタム") : names[active]);
            for (int i = 0; i < hex.length; i++) {
                Color color = at(value, i);
                boolean custom = true;
                for (var dot : samples[i]) {
                    dot.setSelected(color.equals(dot.color));
                    if (dot.isSelected()) custom = false;
                }
                wheels[i].chosen = custom ? color : null;
                wheels[i].setSelected(custom);
                if (changedRole < 0 || changedRole == i) hex[i].setText(code(color));
            }
            preview.setBackground(value.background());
            selection.setBackground(value.selection());
            selection.setForeground(VisualStyle.foreground(value.selection()));
            button.setBackground(value.button());
            button.setForeground(VisualStyle.foreground(value.button()));
        } finally {
            syncing = false;
        }
        currentName.setForeground(StudioButton.color("muted"));
        validateInputs();
        repaint();
    }

    static void open(Component owner, Consumer<Palette> save) {
        var panel = new PalettePanel(VisualStyle.current());
        Window window = owner == null ? null : owner instanceof Window w ? w : SwingUtilities.getWindowAncestor(owner);
        var dialog = new JDialog(window, text("Light palette", "화이트 팔레트", "ライトの配色"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(panel);
        dialog.getRootPane().setDefaultButton(panel.apply);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        panel.cancel.addActionListener(e -> dialog.dispose());
        boolean[] accepted = {false};
        panel.apply.addActionListener(e -> {
            if (!panel.apply.isEnabled()) return;
            for (int role = 0; role < panel.hex.length; role++) panel.commitField(role);
            accepted[0] = true;
            dialog.dispose();
        });
        dialog.setResizable(false);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        panel.closed = true;
        if (accepted[0]) save.accept(panel.palette);
    }

    /** The same control paints a preset, an individual sample, or a hue chooser. */
    private static final class Swatch extends JToggleButton {
        private static final long serialVersionUID = 1L;
        private final Palette preset;
        private final Color color;
        private Color chosen;

        Swatch(Palette preset, Color color, String name, int w, int h) {
            this.preset = preset;
            this.color = color;
            setToolTipText(name);
            getAccessibleContext().setAccessibleName(name);
            setPreferredSize(new Dimension(w, h));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setRolloverEnabled(true);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder());
        }

        @Override protected void paintComponent(Graphics graphics) {
            var g = (Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                int w = getWidth(), h = getHeight();
                var ink = StudioButton.color("text");
                if (hasFocus() || getModel().isRollover()) {
                    g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), hasFocus() ? 27 : 13));
                    g.fillRoundRect(0, 0, w, h, 12, 12);
                }
                if (getModel().isPressed()) g.translate(0, 1);
                if (preset != null) {
                    var tile = new RoundRectangle2D.Double(4, 4, w - 8, 42, 12, 12);
                    g.setColor(preset.background());
                    g.fill(tile);
                    g.setColor(new Color(0, 0, 0, 38));
                    g.draw(tile);
                    g.setColor(preset.selection());
                    g.fillRoundRect(12, 14, w/2, 9, 5, 5);
                    g.setColor(preset.button());
                    g.fillRoundRect(w/2-4, 27, w/2-8, 9, 5, 5);
                    g.setColor(isSelected() ? StudioButton.color("accentInk") : ink);
                    if (isSelected()) {
                        g.setStroke(new BasicStroke(2));
                        g.drawRoundRect(1, 1, w-2, 48, 17, 17);
                    }
                    g.setFont(getFont().deriveFont(isSelected() ? Font.BOLD : Font.PLAIN, 12f));
                    String caption = getToolTipText();
                    g.drawString(caption, (w - g.getFontMetrics().stringWidth(caption)) / 2, 66);
                    return;
                }
                int x = (w-22)/2, y = (h-22)/2;
                if (color == null) {
                    for (int i = 0; i < 90; i++) {
                        g.setColor(Color.getHSBColor(i/90f, .74f, .96f));
                        g.fillArc(x, y, 22, 22, 4*i, 7);
                    }
                    g.setColor(Color.WHITE);
                    g.fillOval(x+4,y+4,14,14);
                    if (chosen != null) {
                        g.setColor(chosen);
                        g.fillOval(x+5,y+5,12,12);
                        g.setColor(new Color(0,0,0,40));
                        g.drawOval(x+5,y+5,12,12);
                        g.setColor(ink);
                        g.setStroke(new BasicStroke(1.5f));
                        g.drawOval(x-2,y-2,26,26);
                    }
                    return;
                }
                g.setColor(color);
                g.fillOval(x,y,22,22);
                g.setColor(new Color(0,0,0,34));
                g.drawOval(x,y,22,22);
                if (isSelected()) {
                    g.setColor(VisualStyle.foreground(color));
                    g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    var mark = new Path2D.Double();
                    mark.moveTo(x+6,y+11);
                    mark.lineTo(x+10,y+15);
                    mark.lineTo(x+16,y+8);
                    g.draw(mark);
                }
            } finally { g.dispose(); }
        }
    }
}
