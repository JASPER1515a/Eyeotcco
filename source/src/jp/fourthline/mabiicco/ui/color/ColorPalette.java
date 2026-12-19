/*
 * Copyright (C) 2014-2022 たんらる
 */

package jp.fourthline.mabiicco.ui.color;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

final class ColorPalette {
	private enum ColorPattern {
		ACTIVE(250, 200, 0),
		MELODY(0, 200, 0),
		CHORD1(0, 200, 40),
		CHORD2(0, 200, 80),
		SONGEX(0, 200, 120),
		UNUSED(0, 80, 0) {
			@Override
			public Color getFillColor(Color baseColor) {
				return Color.GRAY;
			}
		};

		protected Color filter(Color color) {
			return new Color(
					limit(color.getRed()+beta), 
					limit(color.getGreen()+beta), 
					limit(color.getBlue()+beta), 
					color.getAlpha());
		}
		private static int limit(int a) {
			if (a > 255) return 255;
			if (a < 0)   return 0;
			return a;
		}

		private final int rectAlpha;
		private final int fillAlpha;
		private final int beta;
		ColorPattern(int rectAlpha, int fillAlpha, int beta) {
			this.rectAlpha = rectAlpha;
			this.fillAlpha = fillAlpha;
			this.beta = beta;
		}

		public Color getRectColor(Color baseColor) {
			return filter(new Color(
					baseColor.getRed(),
					baseColor.getGreen(),
					baseColor.getBlue(),
					rectAlpha));
		}

		public Color getFillColor(Color baseColor) {
			return filter(new Color(
					baseColor.getRed(),
					baseColor.getGreen(),
					baseColor.getBlue(),
					fillAlpha));
		}
	}

	private static final Color[] trackBaseColor = {
		new Color(200, 0, 0),
		new Color(0, 200, 0),
		new Color(0, 0, 200),
		Color.decode("#FF4400"),
		Color.decode("#00AAFF"),
		Color.decode("#FF00D0"),
		Color.decode("#009933"),
		Color.decode("#FF5564"),
		Color.decode("#8100FF"),
		Color.decode("#891D1D"),
		Color.decode("#A78100"),
		Color.decode("#00600B"),
	};

	private static ArrayList<ColorPalette> instanceList = null;
	public static void createInstance() {
		instanceList = new ArrayList<>();
		for (Color baseColor : trackBaseColor) {
			instanceList.add( new ColorPalette(baseColor) );
		}
	}

	public static int getInstanceSize() {
		return trackBaseColor.length;
	}
	public static ColorPalette getInstance(int trackIndex) {
		if (instanceList == null) {
			createInstance();
		}
		int index = trackIndex % instanceList.size();
		return instanceList.get(index);
	}

	private Color baseColor;
	private final ArrayList<Color> rectColorTable = new ArrayList<>();
	private final ArrayList<Color> fillColorTable = new ArrayList<>();
	private final ArrayList<Color> grayRect = new ArrayList<>();
	private final ArrayList<Color> grayFill = new ArrayList<>();
	private final ArrayList<Color> darkRect = new ArrayList<>();
	private final ArrayList<Color> darkFill = new ArrayList<>();

	public ColorPalette(Color baseColor) {
		setColor(baseColor);
	}

	public void setColor(Color baseColor) {
		rectColorTable.clear();
		fillColorTable.clear();
		grayRect.clear();
		grayFill.clear();
		darkRect.clear();
		darkFill.clear();
		this.baseColor = baseColor;
		for (ColorPattern pattern : ColorPattern.values()) {
			rectColorTable.add( pattern.getRectColor(baseColor) );
			fillColorTable.add( pattern.getFillColor(baseColor) );
			grayRect.add(ColorSet.muted(pattern.getRectColor(baseColor)));
			grayFill.add(ColorSet.muted(pattern.getFillColor(baseColor)));
			darkRect.add(darkNote(pattern.getRectColor(baseColor), 4.5));
			darkFill.add(darkNote(pattern.getFillColor(baseColor), pattern == ColorPattern.UNUSED ? 1.5 : 3.0));
		}
	}

	/** Keep each track's hue, while making its actual translucent paint readable on dark rows. */
	private static Color darkNote(Color source, double minimumContrast) {
		if (source.getAlpha() < 128) return source;
		Color background = new Color(0x2E383E);
		var sample = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
		var graphics = sample.createGraphics();
		try { for (int step = 0; step <= 20; step++) {
			double mix = step / 20.0;
			Color candidate = new Color((int)Math.round(source.getRed() + (255-source.getRed())*mix),
					(int)Math.round(source.getGreen() + (255-source.getGreen())*mix),
					(int)Math.round(source.getBlue() + (255-source.getBlue())*mix), source.getAlpha());
			// Match Java2D's integer alpha rounding used by the piano-roll painter.
			graphics.setColor(background); graphics.fillRect(0, 0, 1, 1);
			graphics.setColor(candidate); graphics.fillRect(0, 0, 1, 1);
			Color painted = new Color(sample.getRGB(0, 0));
			if ((luminance(painted)+0.05)/(luminance(background)+0.05) >= minimumContrast || step == 20) return candidate;
		} } finally { graphics.dispose(); }
		return source;
	}

	private static double luminance(Color color) {
		double[] linear = new double[3]; int[] channel = {color.getRed(),color.getGreen(),color.getBlue()};
		for (int i=0;i<3;i++) { double value=channel[i]/255.0; linear[i]=value<=0.04045?value/12.92:Math.pow((value+0.055)/1.055,2.4); }
		return linear[0]*0.2126+linear[1]*0.7152+linear[2]*0.0722;
	}

	public Color getBaseColor() {
		return this.baseColor;
	}

	private Color getColor(List<Color> colorList, ColorPattern pattern) {
		if (ColorSet.useGrayNotes()) colorList = colorList == rectColorTable ? grayRect : grayFill;
		else if (ColorSet.isDark()) colorList = colorList == rectColorTable ? darkRect : darkFill;
		return colorList.get(pattern.ordinal());
	}

	public Color getActiveRectColor() {
		return getColor( rectColorTable, ColorPattern.ACTIVE );
	}

	public Color getActiveFillColor() {
		return getColor( fillColorTable, ColorPattern.ACTIVE );
	}

	public Color getPartRectColor(int part) {
		return getColor( rectColorTable, getColorType(part) );
	}

	public Color getPartFillColor(int part) {
		return getColor( fillColorTable, getColorType(part) );
	}

	public Color getUnusedFillColor() {
		return getColor( fillColorTable, ColorPattern.UNUSED );
	}

	public ColorPattern getColorType(int part) {
		switch (part) {
		case 0:
			return ColorPattern.MELODY;
		case 1:
			return ColorPattern.CHORD1;
		case 2:
			return ColorPattern.CHORD2;
		case 3:
			return ColorPattern.SONGEX;
		}
		return ColorPattern.UNUSED;
	}

	public static String toText(Color c) {
		return String.format("%08x", c.getRGB());
	}

	public static Color toColor(String s) {
		return new Color(Integer.parseUnsignedInt(s, 16), true);
	}

	public static void main(String[] args) {
		ColorManager colorManager = ColorManager.defaultColor();
		int track = 12;
		int part = 4;
		for (int i = 0; i < track; i++) {
			System.out.println( "rectA="+ColorPalette.toText( colorManager.getActiveRectColor(i) ));
			System.out.println( "fillA="+ColorPalette.toText( colorManager.getActiveFillColor(i) ));
			for (int j = 0; j < part; j++) {
				System.out.println( "rect"+j+"="+ColorPalette.toText( colorManager.getPartRectColor(i, j) ));
				System.out.println( "fill"+j+"="+ColorPalette.toText( colorManager.getPartFillColor(i, j) ));
			}
		}
		System.out.println( "unused="+ColorPalette.toText( colorManager.getUnusedFillColor() ));
	}
}
