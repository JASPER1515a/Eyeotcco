package jp.fourthline.mabiicco.tie;

import java.awt.Color;
import java.awt.Insets;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;

/** Application chrome only. Score colours, note geometry and editing rules are unchanged. */
public final class EyeotccoTheme {
    private EyeotccoTheme() {}

    private static ColorUIResource color(int rgb) { return new ColorUIResource(new Color(rgb)); }
    private static void colors(Object value, String... keys) {
        for (String key : keys) UIManager.put(key, value);
    }

    public static void install(boolean light) {
        var background = color(light ? 0xF4F5EF : 0x222B27);
        var surface = color(light ? 0xFDFDF9 : 0x2B3630);
        var text = color(light ? 0x263C31 : 0xE5ECE5);
        var muted = color(light ? 0x657368 : 0xA6B5AA);
        var border = color(light ? 0xD7DFD4 : 0x46564B);
        var selected = color(light ? 0xE2ECD9 : 0x405C49);
        var accent = color(light ? 0x345641 : 0x8FC19A);
        UIManager.put("Eyeotcco.accent", accent);
        UIManager.put("Eyeotcco.primary", color(light ? 0x345641 : 0x477554));
        UIManager.put("Eyeotcco.primaryHover", color(light ? 0x42674D : 0x527D5D));
        UIManager.put("Eyeotcco.primaryPressed", color(light ? 0x274231 : 0x395E43));
        UIManager.put("Eyeotcco.onPrimary", color(0xFFFFFF));
        UIManager.put("Eyeotcco.muted", muted);
        UIManager.put("Eyeotcco.border", border);
        colors(background, "Panel.background", "control", "TabbedPane.background", "ScrollPane.background");
        colors(surface, "ToolBar.background", "MenuBar.background", "Menu.background", "MenuItem.background",
                "PopupMenu.background", "CheckBoxMenuItem.background", "RadioButtonMenuItem.background",
                "Button.background", "ToggleButton.background", "ComboBox.background", "TextField.background",
                "Table.background", "TableHeader.background", "List.background");
        colors(text, "Label.foreground", "Button.foreground", "ToggleButton.foreground", "ComboBox.foreground",
                "TextField.foreground", "TextArea.foreground", "Menu.foreground", "MenuItem.foreground",
                "CheckBoxMenuItem.foreground", "RadioButtonMenuItem.foreground", "Table.foreground",
                "TableHeader.foreground", "List.foreground", "TabbedPane.foreground");
        colors(selected, "Button.hoverBackground", "Button.selectedBackground", "ToggleButton.selectedBackground",
                "Table.selectionBackground", "List.selectionBackground", "ComboBox.selectionBackground",
                "Menu.selectionBackground", "MenuItem.selectionBackground", "CheckBoxMenuItem.selectionBackground",
                "RadioButtonMenuItem.selectionBackground", "TextField.selectionBackground");
        colors(text, "Button.selectedForeground", "ToggleButton.selectedForeground",
                "Table.selectionForeground", "List.selectionForeground", "ComboBox.selectionForeground",
                "Menu.selectionForeground", "MenuItem.selectionForeground", "CheckBoxMenuItem.selectionForeground",
                "RadioButtonMenuItem.selectionForeground", "TextField.selectionForeground");
        colors(border, "Component.borderColor", "Button.borderColor", "ComboBox.borderColor",
                "Separator.foreground", "Table.gridColor", "ToolBar.separatorColor");
        colors(accent, "Component.focusColor", "Component.focusedBorderColor", "TabbedPane.underlineColor",
                "CheckBox.icon.selectedBackground", "CheckBox.icon.selectedBorderColor", "RadioButton.icon.selectedBackground");
        // JOptionPane's default button uses separate FlatLaf state colours. Changing only its
        // normal fill leaves FlatLightLaf's almost-white focus fill under our white caption.
        // Define every default-button state explicitly instead of inheriting derived colours.
        var primary = UIManager.getColor("Eyeotcco.primary");
        var primaryHover = UIManager.getColor("Eyeotcco.primaryHover");
        var primaryPressed = UIManager.getColor("Eyeotcco.primaryPressed");
        colors(primary, "Button.default.background", "Button.default.startBackground",
                "Button.default.endBackground", "Button.default.focusedBackground",
                "Button.default.borderColor", "Button.default.startBorderColor", "Button.default.endBorderColor");
        colors(primaryHover, "Button.default.hoverBackground", "Button.default.hoverBorderColor");
        UIManager.put("Button.default.pressedBackground", primaryPressed);
        colors(color(0xFFFFFF), "Button.default.foreground", "Button.default.focusedForeground",
                "Button.default.hoverForeground", "Button.default.pressedForeground");
        colors(accent, "Button.default.focusColor", "Button.default.focusedBorderColor");
        UIManager.put("ProgressBar.foreground", color(light ? 0xC9AA37 : 0xD5BF60));
        UIManager.put("ProgressBar.background", border);
        UIManager.put("TabbedPane.selectedBackground", surface);
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 12);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Button.margin", new Insets(4, 9, 4, 9));
        UIManager.put("TabbedPane.tabHeight", 28);
        UIManager.put("TabbedPane.tabSelectionHeight", 3);
        UIManager.put("TabbedPane.contentSeparatorHeight", 1);
        UIManager.put("Table.showHorizontalLines", false);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
    }
}
