package jp.fourthline.mabiicco.ui;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.tie.EyeotccoIcon;

public final class TopUiScaleRegression {
	private static void equal(Object expected, Object actual) {
		if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
	}

	public static void main(String[] args) throws Exception {
		Path home = Files.createTempDirectory("eyeotcco-top-ui-");
		System.setProperty("user.home", home.toString());
		try {
			SwingUtilities.invokeAndWait(TopUiScaleRegression::check);
			Properties saved = new Properties();
			try (var input = Files.newInputStream(home.resolve(".mabiicco.config"))) { saved.load(input); }
			equal("P125", saved.getProperty("ui.top_ui_size"));
		} finally {
			// Some JREs create a font cache under the temporary user home.
			try (var paths = Files.walk(home)) {
				for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
			}
		}
		System.out.println("Top UI size regression passed.");
	}

	private static void check() {
		var prefs = MabiIccoProperties.getInstance();
		equal(TopUiScale.P100, prefs.topUiScale.get());
		var originalNoteHeight = prefs.pianoRollNoteHeight.get();
		JMenuBar bar = new JMenuBar();
		JMenu heading = bar.add(new JMenu("Edit"));
		var submenu = heading.add("Undo");
		var nested = new JMenu("Layout");
		heading.add(nested);
		var origFont = heading.getFont().getSize2D();
		var originalPopupFont = submenu.getFont();
		TopUiScale.watchMenus(bar, prefs.topUiScale);
		var row = new MainFrame.WrapRow();
		var first = new JToolBar();
		var second = new JToolBar();
		first.setFloatable(false);
		second.setFloatable(false);
		row.add(first);
		row.add(second);
		JToggleButton button = new JToggleButton(new EyeotccoIcon("select"), true);
		button.setPreferredSize(new Dimension(32, 32));
		button.setMinimumSize(new Dimension(32, 32));
		button.setMargin(new Insets(5, 6, 5, 6));
		button.setFocusable(false);
		first.add(button);
		var combo = new JComboBox<>(new String[]{"one", "two"});
		combo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		combo.setSelectedIndex(1);
		combo.setPreferredSize(new Dimension(100, 30));
		second.add(combo);
		for (var scale : new TopUiScale[] {TopUiScale.P150, TopUiScale.P75, TopUiScale.P125, TopUiScale.P100, TopUiScale.P150}) {
			prefs.topUiScale.set(scale);
			scale.apply(bar, row);
			heading.setSelected(true);
			equal(scale.px(32), button.getPreferredSize().width);
			equal(scale.px(32), button.getMinimumSize().height);
			equal(scale.px(18), button.getIcon().getIconWidth());
			equal(scale.px(6), button.getMargin().left);
			equal(scale.px(100), combo.getPreferredSize().width);
			equal(scale.px(12), combo.getFont().getSize());
			equal(origFont * scale.px(100) / 100f, heading.getFont().getSize2D());
			equal(originalPopupFont.getSize2D() * scale.px(100) / 100f, submenu.getFont().getSize2D());
			heading.setSelected(false);
			equal(true, button.isSelected());
			equal(false, button.isFocusable());
			equal(1, combo.getSelectedIndex());
		}
		row.setSize(600, 200);
		int wide = row.getPreferredSize().height;
		int width = Math.max(first.getPreferredSize().width, second.getPreferredSize().width) + 2*TopUiScale.P150.px(9);
		row.setSize(width, 200);
		if (row.getPreferredSize().height <= wide) throw new AssertionError("Groups failed to wrap");
		row.setSize(width, row.getPreferredSize().height);
		row.doLayout();
		if (second.getY() < first.getY()+first.getHeight() || second.getY()+second.getHeight() > row.getHeight())
			throw new AssertionError("Wrapped control clipped");
		prefs.topUiScale.set(TopUiScale.P125);
		var late = bar.add(new JMenu("Mobile"));
		equal(origFont * 1.25f, late.getFont().getSize2D());
		nested.setSelected(true);
		var fresh = nested.add("Generated on opening");
		equal(originalPopupFont.getSize2D() * 1.25f, fresh.getFont().getSize2D());
		nested.setSelected(false);
		equal(originalNoteHeight, prefs.pianoRollNoteHeight.get());
	}
}
