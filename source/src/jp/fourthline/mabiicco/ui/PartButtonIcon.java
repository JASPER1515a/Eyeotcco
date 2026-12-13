/*
 * Copyright (C) 2014-2022 たんらる
 */

package jp.fourthline.mabiicco.ui;

import javax.swing.Icon;

import jp.fourthline.mabiicco.ui.color.ColorManager;
import jp.fourthline.mmlTools.MMLScore;

public final class PartButtonIcon {
	private static final int WIDTH = 12;
	private final static Icon[][] instance;
	private final static int indexSize;
	private final static Icon defaultIcon;

	static {
		int pattern = MMLTrackView.MMLPART_NAME.length;
		indexSize = MMLScore.MAX_TRACK;
		instance = new Icon[pattern][indexSize];
		var cm = ColorManager.defaultColor();
		for (int i = 0; i < pattern; i++) {
			for (int j = 0; j < indexSize; j++) {
				final int track = j, part = i;
				instance[i][j] = new Icon() {
					@Override public int getIconHeight() { return WIDTH; }
					@Override public int getIconWidth() { return WIDTH; }
					@Override public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
						new CircleIcon(WIDTH, cm.getPartFillColor(track, part),
								cm.getActiveFillColor(track)).paintIcon(c, g, x, y);
					}
				};
			}
		}
		defaultIcon = new CircleIcon(WIDTH, cm.getUnusedFillColor(), null);
	}

	private PartButtonIcon() {}

	public static Icon getInstance(int part, int index) {
		return instance[part][index%indexSize];
	}

	public static Icon getDefautIcon() {
		return defaultIcon;
	}
}
