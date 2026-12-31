/*
 * Copyright (C) 2023-2025 たんらる
 */
package jp.fourthline.mabiicco;

import java.awt.Font;
import java.util.ArrayList;

import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.UnsupportedLookAndFeelException;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;

import jp.fourthline.mabiicco.ui.SettingButtonGroupItem;

public enum Laf implements SettingButtonGroupItem {
	SYSTEM(UIManager.getSystemLookAndFeelClassName(), "ui.system", true),
	LIGHT(FlatLightLaf.class.getCanonicalName(), "ui.light", true),
	DARK(FlatDarkLaf.class.getCanonicalName(), "ui.dark", false),
	GRAY(FlatLightLaf.class.getCanonicalName(), "ui.gray", true);

	private final String lafName;
	private final String text;
	private final boolean lightMode;

	private Laf(String lafName, String text, boolean lightMode) {
		this.lafName = lafName;
		this.text = AppResource.appText(text);
		this.lightMode = lightMode;
	}

	public Laf update() {
		try {
			UIManager.setLookAndFeel( lafName );
			setUIFont();
			VisualStyle.setWhite(this == LIGHT);
			jp.fourthline.mabiicco.tie.EyeotccoTheme.install(lightMode, this == GRAY);
		} catch (ClassNotFoundException | InstantiationException | IllegalAccessException
				| UnsupportedLookAndFeelException e) {
			e.printStackTrace();
			return null;
		}
		return this;
	}

	@Override
	public String getButtonName() {
		return text;
	}

	public boolean isLight() {
		return lightMode;
	}

	/**
	 * フォント設定の行う.
	 * laf変更時は設定維持されているので更新不要.
	 */
	private static void setUIFont() {
		var defaults = UIManager.getDefaults();
		UIManager.put("defaultFont", new FontUIResource(AppLanguage.uiFont(Font.PLAIN, 12)));
		for (Object key : new ArrayList<>(defaults.keySet())) {
			if (key instanceof String name && name.endsWith(".font")) {
				Font original = defaults.getFont(key);
				if (original != null) {
					UIManager.put(key, new FontUIResource(AppLanguage.uiFont(original.getStyle(), original.getSize())));
				}
			}
		}
	}
}
