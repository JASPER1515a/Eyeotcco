/*
 * Copyright (C) 2014-2022 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.VisualStyle.modern;

import java.awt.geom.Ellipse2D;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JTabbedPane;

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
						if (!modern()) {
							new CircleIcon(WIDTH, cm.getPartFillColor(track, part),
									cm.getActiveFillColor(track)).paintIcon(c, g, x, y);
							return;
						}
						Graphics2D pen = (Graphics2D)g.create();
						try {
							pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
							if (c instanceof JTabbedPane tabs) {
								float active = StudioMotion.value(tabs, "track.dot." + track, tabs.getSelectedIndex() == track ? 1f : 0f, 150);
								float d = 7f + 2f*active;
								pen.translate(x + WIDTH*.5, y + WIDTH*.5);
								pen.setColor(PianoRollView.trackAccent(track));
								pen.fill(new Ellipse2D.Float(-d/2f, -d/2f, d, d));
							} else {
								pen.setColor(cm.getPartFillColor(track, part));
								pen.fillOval(x+2, y+2, WIDTH-4, WIDTH-4);
							}
						} finally { pen.dispose(); }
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
