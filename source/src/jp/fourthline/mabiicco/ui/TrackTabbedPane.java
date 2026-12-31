/*
 * Copyright (C) 2015-2022 たんらる
 */

package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import jp.fourthline.mabiicco.VisualStyle;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DragGestureEvent;
import java.awt.dnd.DragGestureListener;
import java.awt.dnd.DragSource;
import java.io.IOException;
import java.util.OptionalInt;

import javax.swing.JTabbedPane;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.ui.FlatTabbedPaneUI;
import javax.swing.TransferHandler;
import javax.swing.UIManager;

import jp.fourthline.mabiicco.midi.MabiDLS;


public final class TrackTabbedPane extends JTabbedPane implements DragGestureListener {
	private static final long serialVersionUID = -5972755124410009800L;

	static final int STRIP_HEIGHT = 33;
	private boolean railVisible;

	void setRailVisible(boolean visible) {
		if (railVisible == visible) return;
		railVisible = visible;
		invalidate();
		revalidate();
		repaint();
	}

	private OptionalInt targetIndex = OptionalInt.empty();

	public TrackTabbedPane(IMMLManager mmlManager) {
		super(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
		new DragSource().createDefaultDragGestureRecognizer(this, DnDConstants.ACTION_MOVE, this);
		setTransferHandler(new TrackTabTransferHandler(this, mmlManager));
		setFocusable(false);

	}

	@Override public void updateUI() {
		// A resize may still be queued when the theme is switched. The discarded
		// scroll-tab UI must not receive it after it has uninstalled its tabPane.
		boolean modern = VisualStyle.modern();
		putClientProperty("JTabbedPane.showContentSeparator", modern ? Boolean.FALSE : null);
		putClientProperty("JTabbedPane.tabHeight", modern ? STRIP_HEIGHT : null);
		putClientProperty("JTabbedPane.minimumTabWidth", modern ? 74 : null);
		Component[] old = getComponents();
		if (modern && UIManager.getLookAndFeel() instanceof FlatLaf) setUI(new TrackTabsUI());
		else super.updateUI();
		for (Component c : old) {
			if (c instanceof javax.swing.JViewport strip && c instanceof javax.swing.plaf.UIResource
					&& strip.getParent() == null) {
				for (var listener : strip.getChangeListeners()) strip.removeChangeListener(listener);
			}
		}
	}

	/** Paint in the tab viewport's coordinates, so scrolling and drag hit-testing stay native. */
	private static final class TrackTabsUI extends FlatTabbedPaneUI {
		@Override protected boolean hideTabArea() {
			return (tabPane instanceof TrackTabbedPane tabs && tabs.railVisible) || super.hideTabArea();
		}

		@Override protected void paintTabArea(Graphics graphics, int placement, int selected) {
			if (hideTabArea()) return;
			if (selected >= 0 && selected < tabPane.getTabCount()) {
				var g = (Graphics2D)graphics.create();
				try {
					g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
					int hover = getRolloverTab();
					if (hover >= 0 && hover != selected && hover < tabPane.getTabCount() && tabPane.isEnabledAt(hover)) {
						Rectangle r = rects[hover];
						g.setColor(hoverColor);
						g.fillRoundRect(r.x+2, r.y+3, r.width-4, r.height-6, 12, 12);
					}
					Rectangle r = rects[selected];
					// Animate only this highlight. The score, selected tab and action targets change immediately.
					float left = StudioMotion.value(tabPane, "track.x", r.x, 178);
					float width = StudioMotion.value(tabPane, "track.w", r.width, 178);
					g.setColor(UIManager.getColor("Eyeotcco.accent"));
					g.fill(new RoundRectangle2D.Float(left+8, r.y+r.height-3, width-16, 2.5f, 2.5f, 2.5f));
				} finally { g.dispose(); }
			}
			super.paintTabArea(graphics, placement, selected);
		}
		@Override protected void paintTabBackground(Graphics g, int placement, int i, int x, int y, int w, int h, boolean selected) {}
		@Override protected void paintTabSelection(Graphics g, int placement, int x, int y, int w, int h) {}
	}

	@Override public Color getForegroundAt(int index) {
		if (!VisualStyle.modern()) return super.getForegroundAt(index);
		Color ink = UIManager.getColor(index == getSelectedIndex() ? "Eyeotcco.accentInk" : "Eyeotcco.muted");
		return ink != null && isEnabledAt(index) ? ink : super.getForegroundAt(index);
	}

	@Override public Color getBackgroundAt(int index) {
		if (!VisualStyle.modern()) return super.getBackgroundAt(index);
		Color active = UIManager.getColor("Eyeotcco.selection");
		return index == getSelectedIndex() && active != null ? active : super.getBackgroundAt(index);
	}

	public boolean updateTargetIndex(OptionalInt index) {
		targetIndex = index;
		repaint();
		return index.isPresent();
	}

	@Override
	public void paint(Graphics g) {
		super.paint(g);

		if (targetIndex.isPresent() && targetIndex.getAsInt() < getTabCount()) {
			Rectangle rect = getBoundsAt(targetIndex.getAsInt());
			int x = rect.x;
			int y = rect.height;
			int[] xPoints = { x-4, x+4, x, x, x };
			int[] yPoints = { 0, 0, 4, y, 4 };
			Color accent = UIManager.getColor("Eyeotcco.accent");
			g.setColor(accent != null ? accent : getForeground());
			g.fillPolygon(xPoints, yPoints, xPoints.length);
			g.setColor(getForeground());
			g.drawPolygon(xPoints, yPoints, xPoints.length);
		}
	}

	@Override
	public void dragGestureRecognized(DragGestureEvent event) {
		Component c = event.getComponent();
		if (!(c instanceof TrackTabbedPane)) {
			return;
		}
		if (MabiDLS.getInstance().getSequencer().isRunning()) {
			// 再生中はドラッグ移動を許可しない
			return;
		}
		TrackTabbedPane tabbedPane = (TrackTabbedPane) c;

		if (tabbedPane.getTabCount() > 1) {
			event.startDrag(DragSource.DefaultMoveDrop, new TrackTabTransfer(tabbedPane));
		}
	}

	private static final class TrackTabTransfer implements Transferable {
		private final TrackTabbedPane content;
		private final DataFlavor[] f = {
				new DataFlavor(TrackTabbedPane.class, "obj/TabbedPane")
		};
		private TrackTabTransfer(TrackTabbedPane c) {
			this.content = c;
		}

		@Override
		public DataFlavor[] getTransferDataFlavors() {
			return f;
		}

		@Override
		public boolean isDataFlavorSupported(DataFlavor flavor) {
			return true;
		}

		@Override
		public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
			return content;
		}
	}


	private static final class TrackTabTransferHandler extends TransferHandler {
		private static final long serialVersionUID = -145263268894584091L;

		private final DataFlavor dataFlavor;
		private final TrackTabbedPane pane;
		private final IMMLManager mmlManager;

		public TrackTabTransferHandler(TrackTabbedPane pane, IMMLManager mmlManager) {
			super();
			this.pane = pane;
			this.mmlManager = mmlManager;
			dataFlavor = new DataFlavor(TrackTabbedPane.class, "obj/TabbedPane");
		}

		private OptionalInt getTargetIndex(Point p) {
			for (int i = 0; i < pane.getTabCount(); i++) {
				if (pane.getBoundsAt(i).contains(p)) {
					if (pane.getSelectedIndex() != i) {
						return OptionalInt.of(i);
					} else {
						break;
					}
				}
			}
			return OptionalInt.empty();
		}

		@Override
		public boolean canImport(TransferSupport support) {
			int action = support.getDropAction();
			if (action == MOVE) {
				if (support.isDataFlavorSupported(dataFlavor)) {
					Point dropPoint = support.getDropLocation().getDropPoint();
					return pane.updateTargetIndex(getTargetIndex(dropPoint));
				}
			}
			return false;
		}

		@Override
		public boolean importData(TransferSupport support) {
			Point dropPoint = support.getDropLocation().getDropPoint();
			int toIndex = getTargetIndex(dropPoint).getAsInt();

			mmlManager.moveTrack(toIndex);
			pane.updateTargetIndex(OptionalInt.empty());
			return true;
		}
	}
}
