package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.swing.*;

/** Mouse-driven chord selection shared by accompaniment and bass. */
final class ChordPicker extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final String TITLE = text("Chord chart", "코드표", "コード表");
    private static final List<String> NOTES = List.of("C","D","E","F","G","A","B");
    private static final List<String> FREQUENT = List.of("","m","7","m7","maj7","m7b5","dim","dim7",
            "aug","5","sus2","sus4","6","9","add9","7sus4");
    private static final String[] SHARP = "C C# D D# E F F# G G# A A# B".split(" ");
    private static final String[] FLAT = "C Db D Eb E F Gb G Ab A Bb B".split(" ");
    private static final String[] OPTIONS = options();
    private static final Pattern PARTS = Pattern.compile("([A-Ga-g])([#b]?)(.*?)(?:/([A-Ga-g][#b]?))?");

    private static String[] options() {
        var ordered = new LinkedHashSet<String>();
        // Keep the original diatonic choices and all natural-root dominant sevenths together.
        ordered.addAll(List.of("C", "Dm", "Em", "F", "G", "Am", "Bdim"));
        for (String quality : List.of("7", "", "m", "m7", "maj7"))
            for (String root : NOTES) ordered.add(root + quality);
        for (String root : ChordSymbol.ROOTS)
            for (String quality : ChordSymbol.QUALITIES) ordered.add(root + quality);
        ordered.add("C/E"); // Retain the previous inversion shortcut.
        return ordered.toArray(String[]::new);
    }

    static JComboBox<String> combo(int index) {
        var chord = new JComboBox<>(OPTIONS);
        chord.setPrototypeDisplayValue("F#m7b5/E");
        chord.setName("chord." + index);
        chord.setEditable(true);
        chord.setMaximumRowCount(16);
        chord.setToolTipText(text("Browse by root and type in the chord chart.",
                "코드표에서 근음과 종류를 골라 보세요.", "コード表でルートと種類を選べます。"));
        return chord;
    }

    static JPanel cell(int index, JComboBox<String> chord) {
        String bar = text("Bar %d", "%d마디", "%d小節目").formatted(index + 1);
        var label = new JLabel(bar);
        label.setLabelFor(chord);
        var browse = new JButton(TITLE);
        browse.setName("chord.picker." + index);
        browse.setMargin(new Insets(1, 6, 1, 6));
        browse.getAccessibleContext().setAccessibleName(bar + " " + TITLE);
        browse.addActionListener(e -> {
            var picker = new ChordPicker(chord.getEditor().getItem().toString());
            Object[] choices = {text("Select", "선택", "選択"), UIManager.getString("OptionPane.cancelButtonText")};
            if (JOptionPane.showOptionDialog(chord, picker, bar + " · " + TITLE, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]) == 0) chord.setSelectedItem(picker.symbol());
        });
        chord.addPropertyChangeListener("enabled", e -> {
            label.setEnabled(chord.isEnabled());
            browse.setEnabled(chord.isEnabled());
        });
        var heading = new JPanel(new BorderLayout(4, 0));
        heading.add(label, BorderLayout.WEST);
        heading.add(browse, BorderLayout.EAST);
        var cell = new JPanel(new BorderLayout(0, 3));
        cell.add(heading, BorderLayout.NORTH);
        cell.add(chord);
        return cell;
    }

    private final JTabbedPane groups = new JTabbedPane();
    private final JComboBox<String> bass = new JComboBox<>();
    private final JLabel name = new JLabel(), tones = new JLabel(), voiced = new JLabel();
    private final List<JToggleButton> qualities = new ArrayList<>();
    private final List<JToggleButton> offsets = new ArrayList<>();
    private String letter = "C", sign = "", quality = "";

    ChordPicker(String initial) {
        super(new BorderLayout(0, 9));
        bass.setName("picker.bass");
        bass.addItem(text("Root", "근음", "ルート"));
        for (String pitch : ChordSymbol.ROOTS) bass.addItem(pitch);
        var normalized = java.text.Normalizer.normalize(initial, java.text.Normalizer.Form.NFKC)
                .strip().replace('♭','b').replace('♯','#').replace('−','-').replace(" ", "");
        var current = PARTS.matcher(normalized);
        if (current.matches()) {
            letter = current.group(1).toUpperCase(java.util.Locale.ROOT);
            sign = current.group(2);
            try {
                ChordSymbol.pitches(normalized, 4);
                quality = current.group(3);
                if (current.group(4) != null) {
                    String low = current.group(4);
                    bass.setSelectedItem(Character.toUpperCase(low.charAt(0)) + low.substring(1));
                }
            } catch (IllegalArgumentException ignored) {
                // The chart can replace an incomplete edit with a valid symbol.
            }
        }
        var heads = new JPanel(new BorderLayout(8, 0));
        heads.add(new JLabel(text("Root", "근음", "ルート")), BorderLayout.WEST);
        var letters = new JPanel(new GridLayout(1, 7, 3, 0));
        var naturals = new ButtonGroup();
        for (var key : NOTES) {
            var button = toggle(key, "picker.root." + key);
            naturals.add(button);
            button.setSelected(key.equals(letter));
            button.addActionListener(e -> { letter = key; refresh(); });
            letters.add(button);
        }
        heads.add(letters);
        var accidentals = new JPanel(new GridLayout(1, 3, 2, 0));
        var mark = new ButtonGroup();
        for (var glyph : List.of("b", "", "#")) {
            var b = toggle(glyph.isEmpty() ? text("Natural", "기본", "幹音") : glyph,
                    "picker.sign." + glyph);
            mark.add(b);
            b.setSelected(glyph.equals(sign));
            b.addActionListener(e -> { sign = glyph; refresh(); });
            accidentals.add(b);
        }
        heads.add(accidentals, BorderLayout.EAST);
        add(heads, BorderLayout.NORTH);

        var titles = List.of(text("Common", "자주 사용", "定番"), text("Basic", "기본", "基本"),
                "6 · 7", "sus", "9 · 11 · 13", "add · omit", text("Altered", "변형", "変化"));
        groups.setName("picker.groups");
        groups.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        int active = -1;
        for (int i = 0; i < titles.size(); i++) {
            var list = i == 0 ? FREQUENT : ChordSymbol.GROUPS.get(i - 1);
            if (active < 0 && list.contains(quality)) active = i;
            var buttons = new JPanel(new GridLayout(0, 4, 5, 5));
            for (var suffix : list) {
                var b = toggle("", "picker.quality." + i + "." + suffix);
                b.setActionCommand(suffix);
                b.addActionListener(e -> { quality = suffix; refresh(); });
                buttons.add(b);
                qualities.add(b);
            }
            groups.addTab(titles.get(i), scroll(buttons));
        }
        var custom = new JPanel(new BorderLayout(0, 7));
        custom.add(new JLabel(text("Choose 2–12 tones including the root. Numbers are semitones above the root.",
                "근음을 포함해 2~12음을 고르세요. 숫자는 근음에서부터의 반음 수입니다.",
                "ルートを含めて2～12音を選びます。数字はルートからの半音数です。")), BorderLayout.NORTH);
        var grid = new JPanel(new GridLayout(0, 6, 4, 4));
        for (int i = 0; i <= 36; i++) {
            var button = toggle("", "picker.interval." + i);
            button.setActionCommand(Integer.toString(i));
            button.addActionListener(e -> {
                quality = offsets.stream().filter(AbstractButton::isSelected).map(AbstractButton::getActionCommand)
                        .collect(Collectors.joining(",", "[", "]"));
                refresh();
            });
            offsets.add(button);
            grid.add(button);
        }
        custom.add(grid);
        groups.addTab(text("Build", "직접 구성", "構成音"), scroll(custom));
        groups.setSelectedIndex(active >= 0 ? active : quality.startsWith("[") ? groups.getTabCount() - 1 : 0);
        add(groups);
        var bottom = new JPanel(new BorderLayout(0, 5));
        var selected = new JPanel(new BorderLayout(12, 0));
        var low = new JPanel(new BorderLayout(6, 0));
        low.add(new JLabel(text("Slash bass", "베이스음", "ベース音")), BorderLayout.WEST);
        low.add(bass);
        name.setName("picker.selected");
        tones.setName("picker.tones");
        voiced.setName("picker.voiced");
        name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize2D() + 3));
        selected.add(name);
        selected.add(low, BorderLayout.EAST);
        bottom.add(selected, BorderLayout.NORTH);
        bottom.add(tones);
        bottom.add(voiced, BorderLayout.SOUTH);
        add(bottom, BorderLayout.SOUTH);
        bass.addActionListener(e -> refresh());
        refresh();
    }

    private static JToggleButton toggle(String title, String id) {
        var b = new JToggleButton(title);
        b.setName(id);
        b.setMargin(new Insets(4, 5, 4, 5));
        return b;
    }

    private static JScrollPane scroll(JPanel content) {
        var wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        wrapper.add(content, BorderLayout.NORTH);
        var scroll = new JScrollPane(wrapper, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(28);
        int h = new JToggleButton("B7").getPreferredSize().height;
        int w = new JLabel("Bb13(#9,#11)").getPreferredSize().width;
        scroll.setPreferredSize(new Dimension(Math.max(600, 4 * (w + 40)), Math.max(228, (h+7)*5 + 16)));
        return scroll;
    }

    String symbol() {
        return letter + sign + quality + (bass.getSelectedIndex() <= 0 ? "" : "/" + bass.getSelectedItem());
    }

    private String pitchName(int value) {
        return (sign.equals("b") ? FLAT : SHARP)[Math.floorMod(value, 12)];
    }
    private String pitchNames(int[] pitches, Map<Integer,String> spelling) {
        return Arrays.stream(pitches).mapToObj(p -> spelling.getOrDefault(p, pitchName(p)))
                .collect(Collectors.joining("  ·  "));
    }

    private void refresh() {
        String root = letter + sign;
        for (var button : qualities) {
            button.setText(root + button.getActionCommand());
            button.setSelected(quality.equals(button.getActionCommand()));
        }
        int[] notes = ChordSymbol.pitches(root + quality, 4);
        var spelling = ChordSymbol.spell(root, quality, 4);
        for (int i = 0; i < offsets.size(); i++) {
            var button = offsets.get(i);
            button.setText(spelling.getOrDefault(notes[0]+i, pitchName(notes[0]+i)) + "  +" + i);
            boolean selected = Arrays.binarySearch(notes, notes[0] + i) >= 0;
            button.setSelected(selected);
            button.setEnabled(i > 0 && (selected ? notes.length > 2 : notes.length < 12));
        }
        var all = ChordSymbol.pitches(symbol(), 4);
        if (bass.getSelectedIndex() > 0) spelling.put(all[0], (String)bass.getSelectedItem());
        name.setText(symbol());
        tones.setText(text("Chord tones   ", "구성음   ", "構成音   ") + pitchNames(all, spelling));
        voiced.setText(text("Block chord   ", "동시 연주   ", "同時に弾く音   ") + pitchNames(ChordPattern.chordVoicing(all), spelling));
    }
}
