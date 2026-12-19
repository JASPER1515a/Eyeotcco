package jp.fourthline.mabiicco.tie;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import jp.fourthline.mabiicco.Laf;

/** Render real Swing controls and verify dark contrast and repeated theme changes. */
public final class DarkThemeRegression {
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static double channel(int value) { double c = value / 255d; return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4); }
    private static double luminance(Color c) { return .2126 * channel(c.getRed()) + .7152 * channel(c.getGreen()) + .0722 * channel(c.getBlue()); }
    private static double contrast(Color a, Color b) { double x = luminance(a), y = luminance(b); return (Math.max(x,y)+.05)/(Math.min(x,y)+.05); }
    private static void contrast(String foreground, String background, double minimum) {
        Color fg = UIManager.getColor(foreground), bg = UIManager.getColor(background);
        require(fg != null && bg != null, "missing theme role " + foreground + " / " + background);
        double ratio = contrast(fg, bg);
        require(ratio >= minimum, foreground + " on " + background + " contrast=" + ratio + " < " + minimum);
    }
    private static JPanel group(String title, LayoutManager layout) {
        JPanel panel = new JPanel(layout); panel.setBorder(BorderFactory.createTitledBorder(title)); return panel;
    }
    private static void row(JPanel panel, String name, Component control) { panel.add(new JLabel(name)); panel.add(control); }
    private record Fixture(JRootPane root, JPanel input, JTextArea area, JTextPane rich, JSpinner spinner, JCheckBox check, JRadioButton radio, JTable table) {}
    private static Fixture fixture() {
        JRootPane root = new JRootPane(); JPanel page = new JPanel(new BorderLayout(12, 12));
        page.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16)); root.setContentPane(page);
        JMenuBar menu = new JMenuBar();
        for (String name : new String[]{"파일", "편집", "재생", "설정", "도움말"}) menu.add(new JMenu(name));
        root.setJMenuBar(menu);
        JLabel heading = new JLabel("이엇꼬 · 악보 설정과 모바일 내보내기"); heading.setFont(heading.getFont().deriveFont(Font.BOLD, 18f)); page.add(heading, BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout(12, 12));
        JTabbedPane tabs = new JTabbedPane(); tabs.addTab("악기 · 글자 수", body); tabs.addTab("템포 오토메이션", new JPanel());
        tabs.addTab("사용 안 함", new JPanel()); tabs.setEnabledAt(2, false); page.add(tabs);
        JPanel left = new JPanel(new BorderLayout(0, 10)); left.setPreferredSize(new Dimension(310, 500));
        JPanel input = group("입력 · 파트 설정", new GridLayout(0, 2, 8, 12));
        row(input, "악보 이름", new JTextField("바람의 속삭임"));
        row(input, "악기", new JComboBox<>(new String[]{"피아노 (모바일)", "플루트", "바이올린"}));
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(120, 32, 255, 1)); row(input, "템포 (BPM)", spinner);
        row(input, "출력 글자 수", new JFormattedTextField(2399));
        JTextField readonly = new JTextField("현재 악기 기준"); readonly.setEditable(false); row(input, "읽기 전용", readonly);
        JTextField disabled = new JTextField("사용하지 않는 파트"); disabled.setEnabled(false); row(input, "비활성화", disabled);
        JCheckBox check = new JCheckBox("N 명령 허용", true); JRadioButton radio = new JRadioButton("간결한 구성", true);
        input.add(check); input.add(radio);
        JCheckBox disabledCheck = new JCheckBox("사용 안 함", true); disabledCheck.setEnabled(false); input.add(disabledCheck);
        JRadioButton disabledRadio = new JRadioButton("사용 안 함", true); disabledRadio.setEnabled(false); input.add(disabledRadio);
        left.add(input);
        JPanel info = group("안내", new GridLayout(0, 1, 0, 6));
        info.add(new JLabel("실제 출력 길이: 2,399 / 2,400"));
        JLabel muted = new JLabel("현재 악기 모바일 내보내기 기준"); muted.setName("muted"); info.add(muted);
        JLabel warning = new JLabel("확인: 파트 배치를 확인하세요"); warning.setName("warning"); info.add(warning);
        JLabel error = new JLabel("오류: 2,400자를 초과했습니다"); error.setName("error"); info.add(error);
        left.add(info, BorderLayout.SOUTH); body.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new BorderLayout(8, 10));
        JTextArea area = new JTextArea("MML@t120l8cdefgab>c,ceg,egb;\n모바일 내보내기 미리보기\n선택한 텍스트와 편집 가능한 입력란을 확인합니다.", 4, 40);
        area.select(0, 12); JPanel preview = group("MML 텍스트", new BorderLayout()); preview.add(new JScrollPane(area)); right.add(preview, BorderLayout.NORTH);
        JPanel data = new JPanel(new GridLayout(1, 2, 10, 0));
        JTable table = new JTable(new Object[][]{{"멜로디", 2399}, {"화음 1", 1053}, {"화음 2", 1106}}, new String[]{"파트", "실제 글자 수"});
        table.setRowSelectionInterval(1, 1); table.setFillsViewportHeight(true);
        JScrollPane tableScroll = new JScrollPane(table); tableScroll.setColumnHeaderView(table.getTableHeader()); data.add(tableScroll);
        JPanel lists = new JPanel(new GridLayout(2, 1, 0, 8)); JList<String> list = new JList<>(new String[]{"악기 1 · 피아노", "악기 2 · 플루트", "악기 3 · 바이올린"}); list.setSelectedIndex(1);
        lists.add(new JScrollPane(list)); JTextPane rich = new JTextPane(); rich.setText("텍스트 문서\n설정과 안내문이 충분히 밝게 표시됩니다."); lists.add(new JScrollPane(rich)); data.add(lists); right.add(data);
        JPanel state = group("버튼 상태", new GridLayout(2, 3, 8, 8));
        JButton normal = new JButton("기본 상태"); state.add(normal);
        JButton hover = new JButton("마우스 올림"); hover.getModel().setRollover(true); state.add(hover);
        JButton pressed = new JButton("누른 상태"); pressed.getModel().setArmed(true); pressed.getModel().setPressed(true); state.add(pressed);
        state.add(new JToggleButton("선택됨", true)); JButton off = new JButton("사용 안 함"); off.setEnabled(false); state.add(off);
        JButton primary = new JButton("적용 · 기본 버튼"); state.add(primary); root.setDefaultButton(primary); right.add(state, BorderLayout.SOUTH);
        body.add(right);
        JPanel footer = new JPanel(new BorderLayout(12, 0)); JProgressBar progress = new JProgressBar(0, 100); progress.setValue(62); progress.setStringPainted(true); footer.add(progress);
        JToolTip tip = normal.createToolTip(); tip.setTipText("내보내기 · 설명과 테두리를 확인하세요"); footer.add(tip, BorderLayout.EAST); page.add(footer, BorderLayout.SOUTH);
        return new Fixture(root, input, area, rich, spinner, check, radio, table);
    }
    private static void statusColors(Container root) {
        for (Component child : root.getComponents()) {
            if ("muted".equals(child.getName())) child.setForeground(UIManager.getColor("Eyeotcco.muted"));
            if ("warning".equals(child.getName())) child.setForeground(UIManager.getColor("Eyeotcco.warning"));
            if ("error".equals(child.getName())) child.setForeground(UIManager.getColor("Eyeotcco.error"));
            if (child instanceof Container nested) statusColors(nested);
        }
    }
    private static void layout(Container parent) { parent.doLayout(); for (Component child : parent.getComponents()) if (child instanceof Container nested) layout(nested); }
    private static void render(Fixture fixture, Path target) throws Exception {
        statusColors(fixture.root); fixture.root.setSize(1080, 700); layout(fixture.root);
        BufferedImage image = new BufferedImage(1080, 700, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); fixture.root.paint(g); g.dispose(); ImageIO.write(image, "png", target.toFile());
    }
    private static Map<String, Integer> snapshot() {
        Map<String, Integer> result = new TreeMap<>();
        for (Object raw : UIManager.getLookAndFeelDefaults().keySet()) if (raw instanceof String key) {
            Color value = UIManager.getColor(key); if (value != null) result.put(key, value.getRGB());
        }
        return result;
    }
    private static void darkChecks(Fixture f) {
        for (String prefix : new String[]{"Label", "CheckBox", "RadioButton", "Button", "ToggleButton", "ComboBox", "Spinner", "TextField", "FormattedTextField", "PasswordField", "TextArea", "TextPane", "EditorPane", "Table", "TableHeader", "List", "Tree", "Menu", "MenuItem", "ToolTip"}) {
            contrast(prefix + ".foreground", prefix.equals("Label") ? "Panel.background" : prefix + ".background", 4.5);
        }
        for (String state : new String[]{"", "hover", "pressed", "focused"}) {
            contrast("Button.default." + (state.isEmpty() ? "foreground" : state + "Foreground"),
                    "Button.default." + (state.isEmpty() ? "background" : state + "Background"), 4.5);
        }
        for (String prefix : new String[]{"TextField", "TextArea", "Table", "List", "Tree"}) contrast(prefix + ".selectionForeground", prefix + ".selectionBackground", 4.5);
        contrast("TitledBorder.titleColor", "Panel.background", 4.5);
        contrast("Label.disabledForeground", "Panel.background", 3);
        contrast("CheckBox.disabledText", "Panel.background", 3);
        contrast("Eyeotcco.muted", "Eyeotcco.surface", 4.5);
        contrast("Eyeotcco.error", "Eyeotcco.surface", 4.5);
        contrast("Eyeotcco.warning", "Eyeotcco.surface", 4.5);
        contrast("Component.borderColor", "TextField.background", 2.5);
        contrast("CheckBox.icon.checkmarkColor", "CheckBox.icon.selectedBackground", 4.5);
        contrast("ProgressBar.selectionForeground", "ProgressBar.foreground", 4.5);
        contrast("ProgressBar.selectionBackground", "ProgressBar.background", 4.5);
        for (Component c : new Component[]{f.area, f.rich, f.check, f.radio, ((JSpinner.DefaultEditor)f.spinner.getEditor()).getTextField()})
            require(contrast(c.getForeground(), c.getBackground()) >= 4.5, "actual component contrast " + c.getClass().getSimpleName());
        require(contrast(((TitledBorder)f.input.getBorder()).getTitleColor(), f.input.getBackground()) >= 4.5, "actual titled border contrast");
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-dark-theme-"); System.setProperty("user.home", home.toString());
        Path images = args.length > 0 ? Path.of(args[0]) : null; if (images != null) Files.createDirectories(images);
        boolean renderOnly = Boolean.getBoolean("eyeotcco.theme.renderOnly");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Laf.LIGHT.update(); Fixture fixture = fixture(); Map<String, Integer> light = snapshot();
                    for (Laf theme : new Laf[]{Laf.LIGHT, Laf.DARK, Laf.GRAY, Laf.LIGHT, Laf.DARK}) {
                        if (theme == Laf.DARK && !renderOnly) {
                            UIManager.put("TextArea.background", Color.WHITE);
                            UIManager.put("CheckBox.foreground", Color.BLACK);
                            UIManager.put("Button.focusedBackground", Color.WHITE);
                        }
                        theme.update(); SwingUtilities.updateComponentTreeUI(fixture.root);
                        if (!renderOnly && theme == Laf.DARK) darkChecks(fixture);
                        if (!renderOnly && theme == Laf.LIGHT) require(light.equals(snapshot()), "light theme colors changed after round trip");
                        if (images != null) render(fixture, images.resolve(theme.name().toLowerCase() + ".png"));
                    }
                    if (!renderOnly) {
                        // Installing plain FlatLaf must drop all Eyeotcco overrides, proving they are not persistent developer defaults.
                        com.formdev.flatlaf.FlatLightLaf.setup();
                        require(UIManager.getColor("Eyeotcco.accent") == null, "theme colors leaked into native FlatLaf");
                        require(UIManager.getColor("TextArea.foreground").getRed() < 100, "dark text survived a LAF reset");
                    }
                } catch (Exception error) { throw new RuntimeException(error); }
            });
        } finally {
            try (var paths = Files.walk(home)) { for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
        System.out.println("PASS dark theme: common controls, disabled/selected/default states, readable contrast, visible borders and full theme round trips");
    }
}
