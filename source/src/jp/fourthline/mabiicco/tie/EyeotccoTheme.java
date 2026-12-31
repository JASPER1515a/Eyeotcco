package jp.fourthline.mabiicco.tie;

import java.awt.Color;
import jp.fourthline.mabiicco.VisualStyle;
import static jp.fourthline.mabiicco.VisualStyle.mix;
import java.awt.Insets;
import javax.swing.UIManager;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;

/** Shared component and dialog colors, with complete foreground and state pairs for every theme. */
public final class EyeotccoTheme {
    private EyeotccoTheme() {}

    private static ColorUIResource color(int rgb) { return new ColorUIResource(new Color(rgb)); }

    private static void put(String key, Object value) {
        // Developer defaults survive setLookAndFeel(). Clear our former overrides and keep
        // colors in the LAF defaults so another theme never inherits stale light state colors.
        UIManager.put(key, null);
        UIManager.getLookAndFeelDefaults().put(key, value);
    }

    private static void colors(Object value, String... keys) {
        for (String key : keys) put(key, value);
    }

    public static void install(boolean light, boolean gray) {
        boolean modern = VisualStyle.modern();
        boolean custom = VisualStyle.custom() && light && !gray;
        ColorUIResource background, surface, text, muted, border, outline, selected, accent, hover, pressed, disabledBackground, disabledText, primary, primaryHover, primaryPressed, onPrimary, onAccent;
        if (!modern) {
            background = color(gray ? 0xC6CBCF : light ? 0xF4F5EF : 0x252A2E);
            surface = color(gray ? 0xD5D9DC : light ? 0xFDFDF9 : 0x2F353A);
            text = color(gray ? 0x263139 : light ? 0x263C31 : 0xE8EDF0);
            muted = color(gray ? 0x4C5B65 : light ? 0x657368 : 0xB5C0C8);
            border = color(gray ? 0x9BA5AD : light ? 0xD7DFD4 : 0x71808A);
            selected = color(gray ? 0xACBFCB : light ? 0xE2ECD9 : 0x344C47);
            accent = color(gray ? 0x425767 : light ? 0x345641 : 0x8AD0B6);
            hover = color(gray ? 0xC3CED5 : light ? 0xEDF1E7 : 0x39434A);
            pressed = color(gray ? 0xB3C3CE : light ? 0xDCE7D2 : 0x44535A);
            disabledBackground = color(gray ? 0xC8CED2 : light ? 0xECEFE6 : 0x293034);
            disabledText = color(gray ? 0x66727B : light ? 0x7A8378 : 0xA0ACB4);
            primary = color(gray ? 0x425767 : light ? 0x345641 : 0x376B5C);
            primaryHover = color(gray ? 0x526B7D : light ? 0x42674D : 0x427B69);
            primaryPressed = color(gray ? 0x344551 : light ? 0x274231 : 0x2D594C);
            onPrimary = color(0xFFFFFF);
            onAccent = color(light ? 0xFFFFFF : 0x202A27);
            outline = border;
        } else {
            background = color(gray ? 0xC6CBD1 : light ? 0xFAFAFB : 0x1C1C1E);
            surface = color(gray ? 0xE0E3E8 : light ? 0xFFFFFF : 0x2C2C2E);
            text = color(gray ? 0x171C25 : light ? 0x1D1D1F : 0xF5F5F7);
            muted = color(gray ? 0x414A58 : light ? 0x616168 : 0xAEAFB5);
            border = color(gray ? 0x9299A4 : light ? 0xD1D1D6 : 0x454548);
            outline = color(gray ? 0x657485 : light ? 0x83848A : 0x797A80);
            selected = color(gray ? 0xB4BDCB : light ? 0xD9EBFF : 0x1F4368);
            accent = color(gray ? 0x3C4F65 : light ? 0x0066CC : 0x5BA8FF);
            hover = color(gray ? 0xC5CBD5 : light ? 0xE8E8EB : 0x353537);
            pressed = color(gray ? 0xB3BCCA : light ? 0xDCDCE1 : 0x444449);
            disabledBackground = color(gray ? 0xCDD2D9 : light ? 0xEDEDF0 : 0x232325);
            disabledText = color(gray ? 0x525965 : light ? 0x696970 : 0x929298);
            primary = accent;
            primaryHover = color(gray ? 0x475A71 : light ? 0x005BBB : 0x85BEFF);
            primaryPressed = color(gray ? 0x23364C : light ? 0x004B9E : 0x4399F6);
            onPrimary = color(light ? 0xFFFFFF : 0x091829);
            onAccent = onPrimary;
        }
        if (custom) {
            var p = VisualStyle.current();
            background = new ColorUIResource(p.background());
            surface = new ColorUIResource(mix(background,Color.WHITE,.72));
            accent = new ColorUIResource(p.selection());
            primary = new ColorUIResource(p.button());
            onPrimary = new ColorUIResource(VisualStyle.foreground(primary));
            onAccent = new ColorUIResource(VisualStyle.foreground(accent));
            Color pressTarget = onPrimary.equals(Color.WHITE) ? Color.BLACK : Color.WHITE;
            primaryHover = new ColorUIResource(mix(primary,pressTarget,.085));
            primaryPressed = new ColorUIResource(mix(primary,pressTarget,.17));
            selected = new ColorUIResource(mix(surface,accent,.17));
            border = new ColorUIResource(mix(background,text,.19));
            muted = new ColorUIResource(VisualStyle.readable(muted,background,5.2));
            hover = new ColorUIResource(mix(background,text,.07));
            pressed = new ColorUIResource(mix(background,text,.13));
            disabledBackground = new ColorUIResource(mix(background,text,.055));
            disabledText = new ColorUIResource(VisualStyle.readable(disabledText,background,4.8));
        }
        var accentInk = custom ? new ColorUIResource(VisualStyle.readable(accent, background, 5.1)) : accent;
        var buttonInk = custom ? new ColorUIResource(VisualStyle.readable(primary, background, 3.4)) : primary;
        put("Eyeotcco.buttonInk", buttonInk);
        put("Eyeotcco.accentInk", accentInk);
        put("Eyeotcco.onAccent", onAccent);
        put("Eyeotcco.play", custom ? buttonInk : gray ? color(0x405876) : accent);
        put("Eyeotcco.playInk", onPrimary);
        put("Eyeotcco.well", custom ? new ColorUIResource(mix(background,text,.085)) : color(gray ? 0xC0C6CE : light ? 0xE7E7EA : 0x38383B));
        put("Eyeotcco.rail", custom ? new ColorUIResource(mix(background,text,.045)) : color(gray ? 0xD4D8DF : light ? 0xF1F2F4 : 0x262628));
        put("Eyeotcco.strip", custom ? new ColorUIResource(mix(background,text,.035)) : color(gray ? 0xD4D8DF : light ? 0xF2F2F4 : 0x252528));
        put("Eyeotcco.divider", custom ? border : color(gray ? 0xA8ADBA : light ? 0xD7D7DB : 0x404043));
        put("Eyeotcco.clock", custom ? new ColorUIResource(mix(background,text,.066)) : color(gray ? 0xDBDFE4 : light ? 0xECECEF : 0x323235));
        put("Eyeotcco.background", background); put("Eyeotcco.surface", surface);
        put("Eyeotcco.text", text); put("Eyeotcco.muted", muted); put("Eyeotcco.border", border);
        put("Eyeotcco.selection", selected); put("Eyeotcco.disabled", disabledText);
        put("Eyeotcco.accent", accent); put("Eyeotcco.primary", primary);
        put("Eyeotcco.primaryHover", primaryHover); put("Eyeotcco.primaryPressed", primaryPressed);
        put("Eyeotcco.onPrimary", onPrimary);
        colors(color(gray ? 0x8E2020 : light ? 0xAA2323 : 0xFF9B9B), "Eyeotcco.error", "Eyeotcco.errorForeground");
        put("Eyeotcco.warning", color(gray ? 0x674600 : light ? 0x8A5B00 : 0xF4C77A));

        colors(background, "Panel.background", "control", "TabbedPane.background", "ScrollPane.background",
                "Viewport.background", "OptionPane.background", "CheckBox.background", "RadioButton.background",
                "ScrollBar.background", "ScrollBar.track", "SplitPane.background");
        colors(surface, "text", "ToolBar.background", "MenuBar.background", "Menu.background", "MenuItem.background",
                "PopupMenu.background", "CheckBoxMenuItem.background", "RadioButtonMenuItem.background",
                "Button.background", "Button.startBackground", "Button.endBackground", "ToggleButton.background",
                "ComboBox.background", "ComboBox.buttonBackground", "ComboBox.buttonEditableBackground",
                "TextField.background", "FormattedTextField.background", "PasswordField.background",
                "TextArea.background", "TextPane.background", "EditorPane.background", "Spinner.background",
                "Spinner.buttonBackground", "Table.background", "TableHeader.background", "List.background",
                "Tree.background", "Tree.textBackground", "ToolTip.background", "TitlePane.background",
                "TitlePane.inactiveBackground", "ToolBar.floatingBackground", "ToolBar.dockingBackground");
        colors(text, "textText", "controlText", "Label.foreground", "Button.foreground",
                "ToggleButton.foreground", "CheckBox.foreground", "RadioButton.foreground", "ComboBox.foreground",
                "TextField.foreground", "FormattedTextField.foreground", "PasswordField.foreground",
                "TextArea.foreground", "TextPane.foreground", "EditorPane.foreground", "Spinner.foreground",
                "MenuBar.foreground", "Menu.foreground", "MenuItem.foreground", "CheckBoxMenuItem.foreground",
                "RadioButtonMenuItem.foreground", "PopupMenu.foreground", "Table.foreground", "TableHeader.foreground",
                "List.foreground", "Tree.foreground", "Tree.textForeground", "TabbedPane.foreground",
                "OptionPane.foreground", "OptionPane.messageForeground", "ToolTip.foreground", "TitledBorder.titleColor",
                "TitlePane.foreground", "ProgressBar.selectionBackground", "Table.focusCellForeground");
        for (String prefix : new String[]{"TextField", "FormattedTextField", "PasswordField", "TextArea", "TextPane", "EditorPane"}) {
            put(prefix + ".caretForeground", text);
            put(prefix + ".selectionBackground", selected); put(prefix + ".selectionForeground", text);
            put(prefix + ".inactiveBackground", disabledBackground); put(prefix + ".inactiveForeground", disabledText);
            put(prefix + ".disabledBackground", disabledBackground); put(prefix + ".disabledForeground", disabledText);
            put(prefix + ".placeholderForeground", muted);
        }
        for (String prefix : new String[]{"Label", "Button", "ToggleButton", "CheckBox", "RadioButton", "ComboBox",
                "Spinner", "Menu", "MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "TabbedPane"}) {
            put(prefix + ".disabledForeground", disabledText); put(prefix + ".disabledText", disabledText);
            put(prefix + ".disabledBackground", disabledBackground);
        }
        colors(disabledText, "textInactiveText", "Label.disabledShadow", "TitlePane.inactiveForeground");
        colors(selected, "textHighlight", "Button.selectedBackground", "ToggleButton.selectedBackground",
                "Button.toolbar.selectedBackground", "ToggleButton.toolbar.selectedBackground",
                "Table.selectionBackground", "List.selectionBackground", "ComboBox.selectionBackground",
                "Tree.selectionBackground", "Table.selectionInactiveBackground", "List.selectionInactiveBackground",
                "Tree.selectionInactiveBackground", "Menu.selectionBackground", "MenuItem.selectionBackground",
                "CheckBoxMenuItem.selectionBackground", "RadioButtonMenuItem.selectionBackground");
        colors(text, "textHighlightText", "Button.selectedForeground", "ToggleButton.selectedForeground",
                "Table.selectionForeground", "List.selectionForeground", "ComboBox.selectionForeground",
                "Tree.selectionForeground", "Table.selectionInactiveForeground", "List.selectionInactiveForeground",
                "Tree.selectionInactiveForeground", "Menu.selectionForeground", "MenuItem.selectionForeground",
                "CheckBoxMenuItem.selectionForeground", "RadioButtonMenuItem.selectionForeground", "TabbedPane.selectedForeground");
        colors(hover, "Button.hoverBackground", "ToggleButton.hoverBackground", "Button.focusedBackground",
                "ToggleButton.focusedBackground", "Button.toolbar.hoverBackground", "ToggleButton.toolbar.hoverBackground",
                "MenuBar.hoverBackground", "MenuItem.underlineSelectionBackground", "TabbedPane.hoverColor",
                "TabbedPane.focusColor", "TabbedPane.buttonHoverBackground");
        colors(pressed, "Button.pressedBackground", "ToggleButton.pressedBackground", "Button.toolbar.pressedBackground",
                "ToggleButton.toolbar.pressedBackground", "TabbedPane.buttonPressedBackground");
        colors(disabledBackground, "Button.disabledSelectedBackground", "ToggleButton.disabledSelectedBackground");
        colors(text, "Button.hoverForeground", "Button.pressedForeground", "Button.focusedForeground",
                "ToggleButton.hoverForeground", "ToggleButton.pressedForeground", "ToggleButton.focusedForeground");
        colors(outline, "Component.borderColor");
        colors(border, "Component.disabledBorderColor", "Button.borderColor",
                "Button.startBorderColor", "Button.endBorderColor", "Button.disabledBorderColor", "ToggleButton.borderColor",
                "ComboBox.borderColor", "ComboBox.buttonSeparatorColor", "ComboBox.buttonDisabledSeparatorColor",
                "Spinner.borderColor", "Spinner.buttonSeparatorColor", "Spinner.buttonDisabledSeparatorColor",
                "Separator.foreground", "Table.gridColor", "TableHeader.bottomSeparatorColor", "TableHeader.cellBorderColor",
                "ToolBar.separatorColor", "PopupMenu.borderColor", "MenuBar.borderColor", "ToolTip.borderColor",
                "TabbedPane.contentAreaColor", "Tree.hash", "ToolBar.floatingForeground", "ToolBar.dockingForeground");
        colors(accentInk, "Component.focusColor", "Component.focusedBorderColor", "Component.accentColor", "Component.linkColor",
                "Button.focusedBorderColor", "Button.hoverBorderColor", "ToggleButton.focusedBorderColor",
                "TabbedPane.underlineColor", "TabbedPane.inactiveUnderlineColor", "Tree.selectionBorderColor",
                "List.cellFocusColor", "Table.cellFocusColor");
        for (String prefix : new String[]{"CheckBox.icon", "RadioButton.icon"}) {
            put(prefix + ".background", surface); put(prefix + ".borderColor", border);
            put(prefix + ".selectedBackground", accent); put(prefix + ".selectedBorderColor", accent);
            put(prefix + ".checkmarkColor", onAccent); put(prefix + ".hoverBackground", hover);
            put(prefix + ".pressedBackground", pressed); put(prefix + ".focusedBackground", hover);
            put(prefix + ".hoverBorderColor", accent); put(prefix + ".pressedBorderColor", accent);
            put(prefix + ".focusedBorderColor", accent); put(prefix + ".hoverSelectedBackground", accent);
            put(prefix + ".pressedSelectedBackground", accent); put(prefix + ".focusedSelectedBackground", accent);
            put(prefix + ".disabledBackground", disabledBackground); put(prefix + ".disabledBorderColor", border);
            put(prefix + ".disabledCheckmarkColor", disabledText);
        }
        colors(text, "ComboBox.buttonArrowColor", "Spinner.buttonArrowColor", "ScrollBar.buttonArrowColor",
                "Menu.icon.arrowColor", "Tree.icon.expandedColor", "Tree.icon.collapsedColor", "Table.sortIconColor");
        colors(accentInk, "ComboBox.buttonHoverArrowColor", "ComboBox.buttonPressedArrowColor", "Spinner.buttonHoverArrowColor",
                "Spinner.buttonPressedArrowColor", "CheckBoxMenuItem.icon.checkmarkColor", "RadioButtonMenuItem.icon.checkmarkColor");
        colors(disabledText, "ComboBox.buttonDisabledArrowColor", "Spinner.buttonDisabledArrowColor",
                "ScrollBar.buttonDisabledArrowColor", "Menu.icon.disabledArrowColor");
        colors(muted, "Menu.acceleratorForeground", "MenuItem.acceleratorForeground", "CheckBoxMenuItem.acceleratorForeground",
                "RadioButtonMenuItem.acceleratorForeground", "TabbedPane.closeForeground");
        colors(text, "Menu.acceleratorSelectionForeground", "MenuItem.acceleratorSelectionForeground",
                "CheckBoxMenuItem.acceleratorSelectionForeground", "RadioButtonMenuItem.acceleratorSelectionForeground");

        // Default/focused buttons must retain a readable caption in every state.
        colors(primary, "Button.default.background", "Button.default.startBackground", "Button.default.endBackground",
                "Button.default.focusedBackground", "Button.default.borderColor", "Button.default.startBorderColor", "Button.default.endBorderColor");
        colors(primaryHover, "Button.default.hoverBackground", "Button.default.hoverBorderColor");
        put("Button.default.pressedBackground", primaryPressed);
        colors(onPrimary, "Button.default.foreground", "Button.default.focusedForeground", "Button.default.hoverForeground", "Button.default.pressedForeground");
        colors(accent, "Button.default.focusColor", "Button.default.focusedBorderColor");
        put("ProgressBar.foreground", accent);
        put("ProgressBar.selectionForeground", onAccent); put("ProgressBar.background", disabledBackground);
        colors(accent, "Slider.trackValueColor", "Slider.thumbColor");
        colors(border, "Slider.trackColor", "Slider.disabledTrackColor", "Slider.disabledThumbColor", "Slider.tickColor");
        put("ScrollBar.thumb", color(gray ? 0x858B95 : light ? 0xB9BBC0 : 0x525256));
        colors(muted, "ScrollBar.hoverThumbColor", "ScrollBar.pressedThumbColor");
        put("TabbedPane.selectedBackground", selected); put("TabbedPane.disabledUnderlineColor", disabledText);
        put("TitledBorder.border", new BorderUIResource.LineBorderUIResource(border));
        put("ToolTip.border", new BorderUIResource.CompoundBorderUIResource(new BorderUIResource.LineBorderUIResource(border),
                new BorderUIResource.EmptyBorderUIResource(4, 6, 4, 6)));

        if (!modern) {
            put("TabbedPane.selectedBackground", surface);
            put("ScrollBar.thumb", color(gray ? 0x929DA6 : light ? 0xADB7A9 : 0x65737C));
            put("ProgressBar.foreground", color(gray ? 0x587386 : light ? 0xC9AA37 : 0x8AD0B6));
            put("ProgressBar.selectionForeground", light ? onPrimary : onAccent);
            put("ProgressBar.background", light ? border : disabledBackground);
            put("Component.arc", 10); put("Button.arc", 12); put("TextComponent.arc", 8);
            put("ScrollBar.thumbArc", 999); put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2)); put("ScrollBar.width", 12);
            put("Component.focusWidth", 1); put("Button.margin", new Insets(4, 9, 4, 9));
            put("TabbedPane.tabHeight", 28); put("TabbedPane.tabSelectionHeight", 3); put("TabbedPane.contentSeparatorHeight", 1);
        } else {
            put("Component.arc", 10); put("Button.arc", 12); put("TextComponent.arc", 10);
            put("ComboBox.buttonStyle", "none");
            put("ComboBox.buttonSeparatorWidth", 0);
            put("ComboBox.padding", new Insets(3, 8, 3, 4));
            put("ComboBox.popupInsets", new Insets(4, 4, 4, 4));
            put("MenuBar.background", background); put("MenuBar.borderColor", background);
            put("MenuBar.itemMargins", new Insets(5, 10, 3, 10));
            put("MenuItem.selectionArc", 10);
            put("MenuItem.selectionInsets", new Insets(0, 4, 0, 4));
            put("ScrollPane.border", new BorderUIResource.EmptyBorderUIResource(0, 0, 0, 0));
            put("ScrollBar.thumbArc", 999); put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2)); put("ScrollBar.width", 10);
            put("Component.focusWidth", 1); put("Button.margin", new Insets(4, 9, 4, 9));
            put("TabbedPane.tabHeight", 29); put("TabbedPane.tabSelectionHeight", 2); put("TabbedPane.contentSeparatorHeight", 1);
        }
        put("Table.showHorizontalLines", false); put("Table.showVerticalLines", false);
        put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
    }
}
