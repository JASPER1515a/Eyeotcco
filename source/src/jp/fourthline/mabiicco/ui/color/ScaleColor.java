/*
 * Copyright (C) 2021-2023 たんらる
 */

package jp.fourthline.mabiicco.ui.color;

import java.awt.Color;

import jp.fourthline.mabiicco.VisualStyle;
import jp.fourthline.mabiicco.ui.SettingButtonGroupItem;

public enum ScaleColor implements SettingButtonGroupItem {
	C_MAJOR( "scale_color.c_major",  0), // ハ長調, イ短調
	G_MAJOR( "scale_color.g_major",  7), // ト長調, ホ短調
	D_MAJOR( "scale_color.d_major",  2), // ニ長調, ロ短調
	A_MAJOR( "scale_color.a_major",  9), // イ長調, 嬰ヘ短調
	E_MAJOR( "scale_color.e_major",  4), // ホ長調, 嬰ハ短調
	B_MAJOR( "scale_color.b_major",  11), // ロ長調, 変ハ長調, 嬰ト短調, 変イ短調
	Gb_MAJOR("scale_color.gb_major", 6), // 嬰ヘ長調, 変ト長調, 嬰ニ短調, 変ホ長調
	Db_MAJOR("scale_color.db_major", 1), // 嬰ハ長調, 変ニ長調, 嬰イ短調, 変ロ短調
	Ab_MAJOR("scale_color.ab_major", 8), // 変イ長調, ヘ短調
	Eb_MAJOR("scale_color.eb_major", 3), // 変ホ長調, ハ短調
	Bb_MAJOR("scale_color.bb_major", 10), // 変ロ長調, ト短調
	F_MAJOR( "scale_color.f_major",  5); // ヘ長調, ニ短調

	private final String name;
	private final int offset;
	ScaleColor(String name, int offset) {
		this.name = name;
		this.offset = offset;
	}

	@Override
	public String getButtonName() {
		return this.name;
	}

	/** Grid colors are sampled once per repaint, so a style change never invalidates the score. */
	public record Grid(Color white, Color black, Color row, Color subdivision, Color beat, Color measure, Color octave) {
		private Grid(int white, int black, int row, int subdivision, int beat, int measure, int octave) {
			this(new Color(white), new Color(black), new Color(row), new Color(subdivision),
					new Color(beat), new Color(measure), new Color(octave));
		}
		// At six and eight pixels per semitone the dividers occupy much more of the canvas.
		public Color row(int height) {
			if (height <= 8) {
				if (this == DARK) return SMALL_ROW;
				if (this == CLASSIC_DARK) return SMALL_CLASSIC_ROW;
			}
			return row;
		}
		private Grid gray() {
			return new Grid(ColorSet.muted(white), ColorSet.muted(black), ColorSet.muted(row),
					ColorSet.muted(subdivision), ColorSet.muted(beat), ColorSet.muted(measure), ColorSet.muted(octave));
		}
		private static Color shade(Color base, int darkness) {
			return VisualStyle.mix(base, Color.BLACK, darkness/100d);
		}
		private static Grid tinted(Color base) {
			// Darken relative to the chosen paper color so bars stay stronger than beats.
			return new Grid(base, shade(base,4), shade(base,7), shade(base,8),
					shade(base,15), shade(base,36), shade(base,21));
		}
	}

	private static final Color SMALL_ROW = new Color(0x4B525D);
	private static final Color SMALL_CLASSIC_ROW = new Color(0x4F606B);
	private static final Grid CLASSIC = new Grid(0xE6E6E6,0xCCCCCC,0x999999,0x808080,0x808080,0x4D334D,0x4D334D);
	// The lightest night lane stays within the translucent note palette's contrast budget.
	private static final Grid CLASSIC_DARK = new Grid(0x2E383E,0x141D23,0x5A6C77,0x45555F,0x667780,0xABC4D6,0x819DAD);
	private static final Grid CLASSIC_GRAY = CLASSIC.gray();
	private static final Grid LIGHT = new Grid(0xFDFDFB,0xF3F4F4,0xECEDEF,0xE9EBEC,0xD6D9DD,0xA0A5AB,0xC5C9CF);
	private static final Grid DARK = new Grid(0x30343B,0x16191F,0x575E69,0x3B4048,0x5C626E,0xAEB5C0,0x808DA0);
	private static final Grid GRAY = LIGHT.gray();
	private static volatile Grid tinted;

	/** Changing an action color on its own must not recolor the paper. */
	public static boolean tintedPaper() {
		return VisualStyle.custom() && !VisualStyle.background().equals(VisualStyle.PRESETS.get(0).background());
	}

	public static Grid grid() {
		if (!VisualStyle.modern()) return ColorSet.isDark() ? CLASSIC_DARK : ColorSet.isGray() ? CLASSIC_GRAY : CLASSIC;
		if (ColorSet.isDark()) return DARK;
		if (ColorSet.isGray()) return GRAY;
		if (!tintedPaper()) return LIGHT;
		Color base = VisualStyle.background();
		Grid current = tinted;
		if (current == null || !base.equals(current.white())) tinted = current = Grid.tinted(base);
		return current;
	}

	public Color getColor(int index) { return getColor(index, grid()); }

	public Color getColor(int index, Grid grid) {
		return switch ((index+offset)%12) {
		case 1, 3, 5, 8, 10 -> grid.black();
		default -> grid.white();
		};
	}

	public static final Color BORDER_COLOR = LIGHT.row();
	public static Color borderColor() { return grid().row(); }

	/** Unmodified picker color, so the roll can recognize presets without rewriting saved colors. */
	public static Color trackBase(int trackIndex) {
		return ColorPalette.getInstance(trackIndex).getBaseColor();
	}
}
