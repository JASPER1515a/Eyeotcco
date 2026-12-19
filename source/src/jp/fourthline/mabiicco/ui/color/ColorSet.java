/*
 * Copyright (C) 2023 たんらる
 */
package jp.fourthline.mabiicco.ui.color;

import java.awt.Color;
import java.util.ArrayList;
import java.util.function.Supplier;

/**
 * ライトカラーとダークカラーのセット
 */
public final class ColorSet implements Supplier<Color> {

	private static final ArrayList<ColorSet> list = new ArrayList<>();

	public static ColorSet create(Color lightColor, Color darkColor) {
		var o = new ColorSet(lightColor, darkColor, ColorSet.lightMode);
		list.add(o);
		return o;
	}

	public static ColorSet create(Color color) {
		return create(color, color);
	}

	private static boolean lightMode = true;
	private static boolean grayMode;
	private static boolean grayNotes = true;

	public static boolean isGray() { return grayMode; }
	public static boolean isDark() { return !lightMode; }
	/** The note palette can stay vivid while the surrounding interface remains gray. */
	public static boolean useGrayNotes() { return grayMode && grayNotes; }
	public static void setGrayNotes(boolean value) { grayNotes = value; }

	/** Keep hues recognizable, compress extremes and preserve transparency. */
	public static Color muted(Color color) {
		int r = color.getRed(), g = color.getGreen(), b = color.getBlue();
		int luma = (r * 3 + g * 6 + b) / 10;
		int neutral = 20 + luma * 35 / 100;
		return new Color(neutral + r * 41 / 100, neutral + g * 41 / 100 + 2,
				neutral + b * 41 / 100 + 4, color.getAlpha());
	}

	public static void muteImage(java.awt.image.BufferedImage image) {
		for (int row = 0; row < image.getHeight(); row++) {
			for (int col = 0; col < image.getWidth(); col++) {
				var pixel = new Color(image.getRGB(col, row), true);
				image.setRGB(col, row, muted(pixel).getRGB());
			}
		}
	}

	public static void update(boolean lightMode) {
		update(lightMode, false);
	}

	public static void update(boolean lightMode, boolean gray) {
		grayMode = gray;
		ColorSet.lightMode = lightMode;
		list.forEach(t -> t.changeCurrentColor(lightMode));
	}

	private void changeCurrentColor(boolean lightMode) {
		currentColor = grayMode ? muted(lightColor) : lightMode ? lightColor : darkColor;
	}

	private final Color lightColor;
	private final Color darkColor;
	private Color currentColor;

	private ColorSet(Color lightColor, Color darkColor, boolean lightMode) {
		this.lightColor = lightColor;
		this.darkColor = darkColor;
		changeCurrentColor(lightMode);
	}

	@Override
	public Color get() {
		return currentColor;
	}
}
