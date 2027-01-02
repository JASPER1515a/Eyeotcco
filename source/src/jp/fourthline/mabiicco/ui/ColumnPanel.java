/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import javax.sound.midi.Sequencer;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import jp.fourthline.mabiicco.VisualStyle;
import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.color.ColorSet;
import jp.fourthline.mabiicco.ui.color.ColorManager;
import jp.fourthline.mabiicco.ui.color.ScaleColor;
import jp.fourthline.mabiicco.ui.editor.IEditAlign;
import jp.fourthline.mabiicco.ui.editor.BarLineEditor;
import jp.fourthline.mabiicco.ui.editor.IMarkerEditor;
import jp.fourthline.mabiicco.ui.editor.MMLTempoEditor;
import jp.fourthline.mabiicco.ui.editor.TempoAutomationDialog;
import jp.fourthline.mabiicco.ui.editor.MarkerEditor;
import jp.fourthline.mabiicco.ui.editor.StartOffsetEditor;
import jp.fourthline.mabiicco.ui.editor.TimeSignatureEditor;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.Marker;
import jp.fourthline.mmlTools.TimeSignature;
import jp.fourthline.mmlTools.core.MMLException;


public final class ColumnPanel extends JPanel implements MouseListener, MouseMotionListener, IViewTargetMarker {
	private static final long serialVersionUID = -6609938350741425221L;

	private static final ColorSet BEAT_BORDER_COLOR = ColorSet.create(new Color(0xA0A5AB), new Color(0x747981));
	private static final ColorSet CLASSIC_EDGE = ColorSet.create(new Color(0x666666), new Color(0x71808A));
	private static final ColorSet CLASSIC_TEXT = ColorSet.create(Color.DARK_GRAY, Color.LIGHT_GRAY);
	private static final Color CLASSIC_TEMPO = new Color(0x66CCCC);
	private static final Color CLASSIC_MARKER = new Color(0x33CC33);
	private static final Color CLASSIC_TIME = new Color(0xFFA500);
	private static final java.awt.BasicStroke CLASSIC_DASH = new java.awt.BasicStroke(1f,java.awt.BasicStroke.CAP_BUTT,
			java.awt.BasicStroke.JOIN_MITER,10f,new float[]{2f,4f},0f);

	static Color rulerSurface() {
		if (!VisualStyle.modern()) return javax.swing.UIManager.getColor("Panel.background");
		return ScaleColor.tintedPaper() ? VisualStyle.mix(VisualStyle.background(), Color.BLACK, .025) : RULER_SURFACE.get();
	}
	static Color rulerEdge() {
		if (!VisualStyle.modern()) return CLASSIC_EDGE.get();
		return ScaleColor.tintedPaper() ? VisualStyle.mix(VisualStyle.background(), Color.BLACK, .18) : RULER_DETAIL.get();
	}
	private static boolean tintCurrentMeasure() {
		return VisualStyle.custom() && (ScaleColor.tintedPaper() ||
				!VisualStyle.selection().equals(VisualStyle.PRESETS.get(0).selection()));
	}
	private static Color currentSurface() {
		return tintCurrentMeasure() ? VisualStyle.mix(VisualStyle.background(), VisualStyle.selection(), .12)
				: CURRENT_SURFACE.get();
	}
	private static Color currentText() {
		return tintCurrentMeasure() ? VisualStyle.readable(VisualStyle.selection(), currentSurface(), 4.5)
				: CURRENT_TEXT.get();
	}
	private static final ColorSet RULER_SURFACE = ColorSet.create(new Color(0xF4F5F6), new Color(0x28292C));
	private static final ColorSet RULER_NUMBERS = ColorSet.create(new Color(0xFAFAFB), new Color(0x2C2D30));
	private static final ColorSet RULER_DETAIL = ColorSet.create(new Color(0xCCD0D5), new Color(0x414347));
	private static final ColorSet MEASURE_TEXT = ColorSet.create(new Color(0x40454B), new Color(0xD6D9DC));
	private static final Font MEASURE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
	private static final Font MARKER_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
	private static final ColorSet CURRENT_SURFACE = ColorSet.create(new Color(0xE1EDFA), new Color(0x273D57));
	private static final ColorSet CURRENT_TEXT = ColorSet.create(new Color(0x0066CC), new Color(0x82BBFF));
	private static final ColorSet TEMPO_MAKER_FILL_COLOR = ColorSet.create(new Color(0x157B6E), new Color(0x66CDBA));
	private static final ColorSet MAKER_FILL_COLOR = ColorSet.create(new Color(0x478949), new Color(0x8CBD82));
	private static final ColorSet TIME_SIGNATURE_FILL_COLOR = ColorSet.create(new Color(0xB47717), new Color(0xF1BE68));
	private static final Color TARGET_MAKER_FILL_COLOR = new Color(0.9f, 0.7f, 0.0f, 0.6f);
	private static final ColorSet START_COMMON_OFFSET_COLOR = ColorSet.create(new Color(255, 167, 227), Color.decode("#993366"));
	private static final ColorSet START_OFFSET_COLOR = ColorSet.create(new Color(255, 202, 227), Color.decode("#996666"));
	private static final ColorSet TEXT_COLOR = ColorSet.create(new Color(0x32363B), new Color(0xC4C7CB));
	private static final ColorSet WARN_COLOR = ColorSet.create(Color.decode("#FFC107"), Color.decode("#FFDD44"));
	private static final int DRAW_HEIGHT = 32;
	private static final int DRAW_OFFSET_HEIGHT = 6;
	private static final int DRAW_HEIGHT_ERR_BAR = 10;

	private final PianoRollView pianoRollView;
	private final IMMLManager mmlManager;
	private final IEditAlign editAlign;

	private int popupTick;
	private final javax.swing.JMenuItem tempoAutomation = new javax.swing.JMenuItem(TempoAutomationDialog.TITLE);
	private final JPopupMenu popupMenu = new JPopupMenu();
	private final ArrayList<IMarkerEditor> markerEditor = new ArrayList<>();

	private final MabiDLS dls = MabiDLS.getInstance();
	private final MabiIccoProperties appProperties = MabiIccoProperties.getInstance();

	private OptionalInt targetMarker = OptionalInt.empty();

	public ColumnPanel(Frame parentFrame, PianoRollView pianoRollView, IMMLManager mmlManager, IEditAlign editAlign) {
		super();
		this.pianoRollView = pianoRollView;
		this.mmlManager = mmlManager;
		this.editAlign = editAlign;
		addMouseListener(this);
		addMouseMotionListener(this);
		javax.swing.ToolTipManager.sharedInstance().registerComponent(this);

		var tempoEditor = new MMLTempoEditor(parentFrame, mmlManager, editAlign, this);
		markerEditor.add( tempoEditor );
		markerEditor.add( new MarkerEditor(parentFrame, mmlManager, editAlign, this) );
		markerEditor.add( new TimeSignatureEditor(parentFrame, mmlManager, editAlign, this) );
		markerEditor.add( new BarLineEditor(parentFrame, mmlManager, this) );
		markerEditor.add( new StartOffsetEditor(parentFrame, mmlManager, editAlign, this) );

		// popupMenu に各MenuItemを登録する.
		markerEditor.forEach(t -> t.getMenuItems().forEach(popupMenu::add));
		tempoAutomation.addActionListener(e -> TempoAutomationDialog.show(parentFrame, mmlManager, popupTick));
		popupMenu.insert(tempoAutomation, tempoEditor.getMenuItems().size());

		popupMenu.addPopupMenuListener(new PopupMenuListener() {
			@Override
			public void popupMenuWillBecomeVisible(PopupMenuEvent e) {}

			@Override
			public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
				PaintOff();
				pianoRollView.repaint();
			}

			@Override
			public void popupMenuCanceled(PopupMenuEvent e) {}
		});

		// laf変更反映対応
		ActionDispatcher.getInstance().addUpdateUIComponent(popupMenu);
	}

	@Override
	public Dimension getPreferredSize() {
		return new Dimension(getWidth(), DRAW_HEIGHT+(DRAW_OFFSET_HEIGHT*2));
	}

	@Override
	public int getWidth() {
		return pianoRollView.getWidth();
	}

	@Override
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		Graphics2D g2 = (Graphics2D)g.create();

		UIUtils.setRenderingHint(g2);

		if (!VisualStyle.modern()) {
			paintStartOffset(g2);
			paintErr(g2);
			paintWarn(g2);
			paintRuler(g2, -1);
			paintMarker(g2);
			paintTempoEvents(g2);
			paintTimeSignature(g2);
			pianoRollView.paintSequenceLine(g2, getHeight());
			paintTargetMarker(g2);
			if (appProperties.viewVelocityLine.get()) paintVelocityLine(g2);
			g2.dispose();
			return;
		}
		g2.setColor(rulerSurface());
		g2.fillRect(0, 0, getWidth(), getHeight());
		g2.setColor(ScaleColor.tintedPaper() ? VisualStyle.background() : RULER_NUMBERS.get());
		g2.fillRect(0, 0, getWidth(), 16);
		long currentTick = pianoRollView.getSequencePlayPosition();
		var measure = new jp.fourthline.mmlTools.Measure(mmlManager.getMMLScore(), (int)currentTick);
		int start = pianoRollView.convertTicktoX(measure.measuredTick());
		int end = pianoRollView.convertTicktoX(measure.measuredTick() + measure.getNumTime() * measure.getBeatTick());
		g2.setColor(currentSurface());
		g2.fillRect(start, 0, end - start, 16);
		paintStartOffset(g2);
		paintErr(g2);
		paintWarn(g2);
		if (appProperties.viewVelocityLine.get()) {
			paintVelocityLine(g2);
		}
		paintRuler(g2, currentTick);
		g2.setFont(MARKER_FONT);
		paintMarker(g2);
		paintTempoEvents(g2);
		paintTimeSignature(g2);
		paintTargetMarker(g2);

		pianoRollView.paintSequenceLine(g2, getHeight());
		// The playhead tip marks the same tick as the line through the roll.
		int cursor = pianoRollView.convertTicktoX(pianoRollView.getSequencePlayPosition());
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.translate(cursor + .5, 0);
		Path2D tip = new Path2D.Float();
		tip.moveTo(-4.5, 2); tip.quadTo(-4.5, 0, -2.5, 0);
		tip.lineTo(2.5, 0); tip.quadTo(4.5, 0, 4.5, 2);
		tip.lineTo(4.5, 6); tip.lineTo(0, 10.5); tip.lineTo(-4.5, 6); tip.closePath();
		g2.fill(tip);
		g2.dispose();
	}

	/**
	 * スタート位置未満の背景
	 */
	private void paintStartOffset(Graphics2D g) {
		int width = getWidth();
		if (VisualStyle.modern()) {
			g.setColor(rulerEdge());
			g.drawLine(0, getHeight() - 1, width, getHeight() - 1);
		} else {
			var previous = g.getStroke();
			g.setStroke(CLASSIC_DASH);
			g.setColor(ColorSet.isDark() ? CLASSIC_EDGE.get() : Color.GRAY);
			g.drawLine(0, DRAW_HEIGHT, width, DRAW_HEIGHT);
			g.setStroke(previous);
		}

		int x1 = pianoRollView.convertTicktoX(mmlManager.getActiveTrack().getCommonStartOffset());
		int x2 = pianoRollView.convertTicktoX(mmlManager.getActiveMMLPartStartOffset());

		g.setColor(START_COMMON_OFFSET_COLOR.get());
		g.fillRect(0, DRAW_HEIGHT, x1, DRAW_OFFSET_HEIGHT);

		g.setColor(START_OFFSET_COLOR.get());
		g.fillRect(0, DRAW_HEIGHT+DRAW_OFFSET_HEIGHT, x2, DRAW_OFFSET_HEIGHT);
	}

	/**
	 * エラー箇所の表示
	 */
	private void paintErr(Graphics2D g) {
		var errList = mmlManager.getMMLScore().getMMLErr();
		g.setColor(Color.RED);
		for (var item : errList) {
			int x = pianoRollView.convertTicktoX(item.getNote().getTickOffset());
			int width = Math.max(pianoRollView.convertTicktoX(item.getNote().getTick()), 2);
			g.fillRect(x, 1, width, DRAW_HEIGHT_ERR_BAR);
		}
	}

	/**
	 * 警告の表示
	 */
	private void paintWarn(Graphics2D g) {
		g.setColor(WARN_COLOR.get());
		for (var track : mmlManager.getMMLScore().getTrackList()) {
			for (var t : track.getLogger().getEntryList()) {
				int x = pianoRollView.convertTicktoX(t.getTickOffset());
				g.fillRect(x-1, 1, 3, DRAW_HEIGHT_ERR_BAR);
			}
		}
	}

	/**
	 * ルーラを表示します。
	 */
	private void paintRuler(Graphics2D g, long currentTick) {
		MMLScore score = mmlManager.getMMLScore();
		var timeSignatureIterator = score.getTimeSignatureList().iterator();
		int beatTick = score.getBeatTick();
		int measureTick = score.getTimeCountOnly() * beatTick;
		int m = 0;
		int md = 0;
		int y2 = getHeight();
		long length = pianoRollView.convertXtoTick( getWidth() );
		var clip = g.getClipBounds();
		var originalFont = g.getFont();
		boolean modern = VisualStyle.modern();
		if (modern) g.setFont(MEASURE_FONT);
		Color line = ScaleColor.tintedPaper() ? ScaleColor.grid().measure()
				: (modern ? BEAT_BORDER_COLOR : CLASSIC_EDGE).get();
		int digitWidth = g.getFontMetrics().charWidth('0');
		int nextLabel = Integer.MIN_VALUE;

		int nextMeasureOffset = 0;
		TimeSignature timeSignature = timeSignatureIterator.hasNext() ? timeSignatureIterator.next() : null;
		if (timeSignature != null) {
			nextMeasureOffset = timeSignature.getMeasureOffset();
		}

		while (md < length) {
			int x = pianoRollView.convertTicktoX(md);
			if (x > clip.x + clip.width + 3) break;

			if ( (timeSignature != null) && (m >= nextMeasureOffset) ) {
				beatTick = timeSignature.getBaseTick();
				measureTick = timeSignature.getNumTime() * beatTick;
				timeSignature = timeSignatureIterator.hasNext() ? timeSignatureIterator.next() : null;
				if (timeSignature != null) {
					nextMeasureOffset = timeSignature.getMeasureOffset();
				}
			}
			int endX = pianoRollView.convertTicktoX(md + measureTick);
			if (endX + 3 >= clip.x) {
				g.setColor(line);
				pianoRollView.drawBarLine(g, m, x, y2);
				if (modern && pianoRollView.convertTicktoX(beatTick) >= 8) {
					for (int t = beatTick; t < measureTick; t += beatTick) {
						int beatX = pianoRollView.convertTicktoX(md + t);
						g.drawLine(beatX, y2 - 5, beatX, y2 - 1);
					}
				}
			}
			// Base the label stride on the bar number rather than the repaint clip.
			int digits = m < 10 ? 1 : m < 100 ? 2 : m < 1000 ? 3 : m < 10000 ? 4 : 5;
			if (!modern || x >= nextLabel) {
				nextLabel = x + 13 + digits * digitWidth;
				if (nextLabel >= clip.x) {
					g.setColor(!modern ? line : md <= currentTick && currentTick < md + measureTick ? currentText() : MEASURE_TEXT.get());
					g.drawString(Integer.toString(m), x + (modern ? 8 : 2), modern ? 12 : 10);
				}
			}
			m++;
			md += measureTick;
		}
		g.setFont(originalFont);
	}

	/**
	 * テンポを表示します.
	 */
	private void paintTempoEvents(Graphics2D g) {
		if (!appProperties.enableViewTempo.get()) return;
		var events = mmlManager.getMMLScore().getTempoEventList();
		var clip = g.getClipBounds();
		int width = g.getFontMetrics().stringWidth("t255") + 14;
		int first = firstTempoAt(events, pianoRollView.convertXtoTick(clip.x - width));
		int nextLabelX = Integer.MIN_VALUE;
		for (int i = first; i < events.size(); i++) {
			var tempo = events.get(i);
			int x = pianoRollView.convertTicktoX(tempo.getTickOffset());
			if (x > clip.x + clip.width + 4) break;
			if (x >= nextLabelX) {
				drawMarker(g, tempo, VisualStyle.modern() ? TEMPO_MAKER_FILL_COLOR.get() : CLASSIC_TEMPO, 0);
				nextLabelX = x + width;
			} else {
				g.setColor(VisualStyle.modern() ? TEMPO_MAKER_FILL_COLOR.get() : CLASSIC_TEMPO);
				g.drawLine(x, DRAW_HEIGHT - 1, x, DRAW_HEIGHT + 1);
			}
		}
	}

	private static int firstTempoAt(List<MMLTempoEvent> events, long tick) {
		int lo = 0, hi = events.size();
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (events.get(mid).getTickOffset() < tick) lo = mid + 1;
			else hi = mid;
		}
		return lo;
	}

	@Override
	public String getToolTipText(MouseEvent e) {
		if (!appProperties.enableViewTempo.get() || e.getY() < DRAW_HEIGHT - 11 || e.getY() > DRAW_HEIGHT + 2) return null;
		var events = mmlManager.getMMLScore().getTempoEventList();
		int next = firstTempoAt(events, pianoRollView.convertXtoTick(e.getX()));
		int nearest = -1, distance = 5;
		for (int i = Math.max(0, next - 1); i < Math.min(events.size(), next + 1); i++) {
			int d = Math.abs(e.getX() - pianoRollView.convertTicktoX(events.get(i).getTickOffset()));
			if (d < distance) { nearest = i; distance = d; }
		}
		return nearest < 0 ? null : events.get(nearest).toMMLString();
	}

	private void paintMarker(Graphics2D g) {
		if (appProperties.enableViewMarker.get()) {
			for (Marker marker : mmlManager.getMMLScore().getMarkerList()) {
				drawMarker(g, marker, VisualStyle.modern() ? MAKER_FILL_COLOR.get() : CLASSIC_MARKER, -11);
			}
		}
	}

	private void paintTimeSignature(Graphics2D g) {
		for (TimeSignature ts : mmlManager.getMMLScore().getTimeSignatureList()) {
			drawMarker(g, ts, VisualStyle.modern() ? TIME_SIGNATURE_FILL_COLOR.get() : CLASSIC_TIME, 11);
		}
	}

	private void drawMarker(Graphics2D g, MMLEvent event, Color color, int dy) {
		try {
			String s = event.toMMLString();
			int x = pianoRollView.convertTicktoX(event.getTickOffset());
			int[] xPoints = { x-3, x+3, x+3, x, x-3 };
			int[] yPoints = { -10, -10, -4, -1, -4 };
			for (int i = 0; i < yPoints.length; i++) {
				yPoints[i] += DRAW_HEIGHT + dy;
			}

			// label
			g.setColor((VisualStyle.modern() ? TEXT_COLOR : CLASSIC_TEXT).get());
			g.drawString(s, x+6, DRAW_HEIGHT-2+dy);

			// icon
			g.setColor(color);
			g.fillPolygon(xPoints, yPoints, xPoints.length);
			if (!VisualStyle.modern()) {
				g.setColor(CLASSIC_EDGE.get());
				g.drawPolygon(xPoints, yPoints, xPoints.length);
			}
		} catch (MMLException e) {
			e.printStackTrace();
		}
	}

	private void paintTargetMarker(Graphics2D g) {
		if (targetMarker.isEmpty()) {
			return;
		}

		int x = pianoRollView.convertTicktoX( targetMarker.getAsInt() );
		int[] xPoints = { x-5, x+5, x+5, x, x-5 };
		int[] yPoints = { 8, 8, DRAW_HEIGHT-5, DRAW_HEIGHT, DRAW_HEIGHT-5 };

		// icon
		g.setColor(TARGET_MAKER_FILL_COLOR);
		g.fillPolygon(xPoints, yPoints, xPoints.length);
		g.setColor((VisualStyle.modern() ? BEAT_BORDER_COLOR : CLASSIC_EDGE).get());
		g.drawPolygon(xPoints, yPoints, xPoints.length);
	}

	private void paintVelocityLine(Graphics2D g) {
		MMLEventList activePart = mmlManager.getActiveMMLPart();
		if (activePart == null) {
			return;
		}

		int trackIndex = mmlManager.getActiveTrackIndex();
		boolean modern = VisualStyle.modern();
		Color ink = PianoRollView.trackAccent(trackIndex);
		g.setColor(modern ? new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 134)
				: ColorManager.defaultColor().getActiveRectColor(trackIndex));

		var notes = activePart.getMMLNoteEventList();
		var clip = g.getClipBounds();
		int first = clip == null ? 0 : PianoRollView.firstVisibleNote(notes, pianoRollView.convertXtoTick(clip.x - 2));
		for (int i = first; i < notes.size(); i++) {
			var noteEvent = notes.get(i);
			if (clip != null && pianoRollView.convertTicktoX(noteEvent.getTickOffset()) > clip.x + clip.width) break;
			int x = pianoRollView.convertTicktoX( noteEvent.getTickOffset() );
			int width = pianoRollView.convertTicktoX(noteEvent.getEndTick()) - x;
			int velocity = noteEvent.getVelocity();
			if (velocity < 0)  velocity = 0;
			if (velocity > MMLNoteEvent.MAX_VOL) velocity = MMLNoteEvent.MAX_VOL;
			int y = DRAW_HEIGHT - velocity - 2;
			if (modern) g.fillRect(x, y, Math.max(1, width - 1), 2);
			else g.drawLine(x, y, x+width-1, y);
		}
	}

	private void setSequenceBar(int x) {
		Sequencer sequencer = dls.getSequencer();
		if (!sequencer.isRunning()) {
			long tick = pianoRollView.convertXtoTick(x);
			tick -= tick % editAlign.getEditAlign();
			pianoRollView.setSequenceTick(tick);
			repaint();
			pianoRollView.repaint();
		} else {
			long tick = pianoRollView.convertXtoTick(x);
			// 移動先のテンポに設定する.
			int tempo = mmlManager.getMMLScore().getTempoOnTick(tick);
			dls.seekPreview(mmlManager.getMMLScore(), tick);
			System.out.printf("Sequence update: tick(%d), tempo(%d)\n", tick, tempo);
		}
	}

	private void playAllNoteOnTick(int x) {
		Sequencer sequencer = dls.getSequencer();
		if (!appProperties.enableClickPlay.get()) {
			return;
		}
		if (!sequencer.isRunning()) {
			MMLScore score = mmlManager.getMMLScore();
			long tick = pianoRollView.convertXtoTick(x);
			int trackIndex = 0;
			List<MMLNoteEvent[]> noteListArray = score.getNoteListOnTickOffset(tick);
			for (MMLNoteEvent[] noteList : noteListArray) {
				int partIndex = 0;
				for (MMLNoteEvent noteEvent : noteList) {
					if (x < 0) {
						dls.playNotes(score, null, trackIndex, partIndex);
					} else {
						dls.playNotes(score, new MMLNoteEvent[] { noteEvent }, trackIndex, partIndex);
					}
					partIndex++;
				}
				trackIndex++;
			}
		}
	}

	private void popupAction(Component component, int x, int y) {
		int targetTick = (int)pianoRollView.convertXtoTick(x);
		int delta = (int)pianoRollView.convertXtoTick(6);

		// クリックした位置に、テンポ/マーカー イベントがあれば削除モードになります.
		markerEditor.forEach(t -> t.activateEditMenuItem(targetTick, delta));

		popupTick = Math.max(0, targetTick);
		tempoAutomation.setEnabled(dls.getSequencer() == null || !dls.getSequencer().isRunning());
		popupMenu.show(component, x, y);
	}

	@Override
	public void mouseClicked(MouseEvent e) {
		int x = e.getX();
		int y = e.getY();

		if (SwingUtilities.isLeftMouseButton(e)) {
		} else if (SwingUtilities.isRightMouseButton(e)) {
			popupAction(e.getComponent(), x, y);
		}
	}

	@Override
	public void mouseEntered(MouseEvent e) {}

	@Override
	public void mouseExited(MouseEvent e) {}

	@Override
	public void mousePressed(MouseEvent e) {
		int x = e.getX();

		if (SwingUtilities.isLeftMouseButton(e)) {
			setSequenceBar(x);
			playAllNoteOnTick(x);
		}
	}

	@Override
	public void mouseReleased(MouseEvent e) {
		if (SwingUtilities.isLeftMouseButton(e)) {
			playAllNoteOnTick(-1);
		}
	}

	@Override
	public void mouseDragged(MouseEvent e) {
		int x = e.getX();
		if (SwingUtilities.isLeftMouseButton(e)) {
			playAllNoteOnTick(x);
		}
	}

	@Override
	public void mouseMoved(MouseEvent e) {}

	@Override
	public void PaintOnTarget(int tickOffset) {
		this.targetMarker = OptionalInt.of( tickOffset );
		repaint();
	}

	@Override
	public void PaintOff() {
		this.targetMarker = OptionalInt.empty();
		repaint();
	}
}
