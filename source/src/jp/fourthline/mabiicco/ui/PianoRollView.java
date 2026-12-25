/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.awt.geom.CubicCurve2D;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.event.MouseInputListener;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.midi.TieSampleRegions;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.GameTieVerification;
import jp.fourthline.mabiicco.tie.TieBoundarySettings;
import jp.fourthline.mabiicco.ui.color.ColorManager;
import jp.fourthline.mabiicco.ui.color.ColorSet;
import jp.fourthline.mabiicco.ui.color.ScaleColor;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.TimeSignature;
import jp.fourthline.mmlTools.core.MMLTicks;
import jp.fourthline.mmlTools.core.MMLException;


/**
 * ピアノロール表示を行うためのビューです.
 */
public final class PianoRollView extends JPanel {
	private static final long serialVersionUID = -7229093886476553295L;
	private java.util.function.BiConsumer<Graphics2D, Integer> scorebookOverlayPainter;

	/** Presentation only; cut selection is handled by the separate ruler bar. */
	public void setScorebookOverlayPainter(java.util.function.BiConsumer<Graphics2D, Integer> painter) {
		scorebookOverlayPainter = painter;
		repaint();
	}

	public static final int OCTNUM = 9;

	/**
	 * ノートの表示高さ
	 */
	public enum NoteHeight implements SettingButtonGroupItem {
		H6(6), H8(8), H10(10), H12(12), H14(14), H16(16), H18(18), H20(20), H22(22), H24(24);
		private final int h;
		NoteHeight(int height) {
			this.h = height;
		}
		@Override
		public String getButtonName() {
			return h + "px";
		}
	}

	private NoteHeight noteHeight;
	public int getNoteHeight() {
		return noteHeight.h;
	}

	public void setNoteHeight(NoteHeight nh) {
		noteHeight = nh;
		setPreferredSize(new Dimension(getPreferredSize().width, getTotalHeight()));
	}

	public int getTotalHeight() {
		return (12*OCTNUM*noteHeight.h)+noteHeight.h;
	}

	private double wideScale = 6; // ピアノロールの拡大/縮小率 (1~6)

	private JViewport viewport;
	private IMMLManager mmlManager;

	private long sequencePosition = 0;
	private long runningSequencePosition = 0;

	// 描画位置判定用 (tick base)
	private long startViewTick;
	private long endViewTick;

	// 選択中のノートイベント
	private List<MMLNoteEvent> selectNoteList;

	// ノート情報表示オプション
	private MMLNoteEvent paintNoteInfo = null;

	// 選択用の枠
	private Rectangle selectingRect;
	private MMLEventList rangePart;
	private int rangeStart, rangeEnd;

	public void setSelectionRange(MMLEventList part, int start, int end) {
		rangePart = part;
		rangeStart = start;
		rangeEnd = end;
	}

	// draw valid range
	private InstClass relativeInst;
	private final Map<InstClass, TieSampleRegions> tieRegionProfiles = new IdentityHashMap<>();
	private TieSampleRegions tieSampleRegions = TieSampleRegions.from(null);

	// スケール表示の色
	private ScaleColor scaleColor = ScaleColor.C_MAJOR;

	// pitch range border
	private static final ColorSet pitchRangeBorderColor = ColorSet.create(Color.RED, new Color(0xFF9292));
	// Retained only for callers of the legacy static helper; never drawn as game evidence.
	private static final int[] TIE_BOUNDARIES = { 40, 52, 65 };
	private static final ColorSet TIE_COLOR = ColorSet.create(new Color(20, 105, 150), new Color(0x8ACBEF));
	private static final ColorSet TIE_WARNING_COLOR = ColorSet.create(new Color(185, 95, 0), new Color(0xF4C77A));
	private static final ColorSet TIE_OBSERVED_COLOR = ColorSet.create(new Color(126, 57, 160), new Color(0xD0AEF0));
	private static final BasicStroke TIE_BOUNDARY_STROKE = new BasicStroke(1f,
			BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 6f, 5f }, 0f);

	public void setScaleColor(ScaleColor scaleColor) {
		this.scaleColor = scaleColor;
	}

	private static final ColorSet noSoundColor = ColorSet.create(new Color(0.9f, 0.8f, 0.8f), new Color(0x403137));
	private static final ColorSet outRangeColor = ColorSet.create(new Color(230, 204, 204), new Color(0x403137));

	private static final ColorSet subdivisionBorder = ColorSet.create(Color.GRAY, new Color(0x4C5D68));
	private static final ColorSet beatBorder = ColorSet.create(Color.GRAY, new Color(0x667780));
	private static final ColorSet measureBorder = ColorSet.create(new Color(0.3f, 0.2f, 0.3f), new Color(0xABC4D6));
	private static final ColorSet octaveBorder = ColorSet.create(new Color(0.3f, 0.2f, 0.3f), new Color(0x7091A5));

	private static final ColorSet shadowColor = ColorSet.create(Color.GRAY, new Color(0x141A1E));

	private static final ColorSet START_OFFSET_COLOR = ColorSet.create(new Color(0.9f, 0.8f, 0.8f), new Color(0x3B2E33));
	private static final ColorSet seqBarColor = ColorSet.create(Color.RED, new Color(0xFF9292));
	private static final ColorSet vStrColor = ColorSet.create(Color.DARK_GRAY, new Color(0xE8EDF0));

	private static Color annotationBackground(Color light) {
		if (!ColorSet.isDark()) return light;
		Color surface = UIManager.getColor("Eyeotcco.surface");
		if (surface == null) surface = new Color(0x2F353A);
		return new Color(surface.getRed(), surface.getGreen(), surface.getBlue(), 242);
	}

	private static Color selectionOutline() {
		return ColorSet.isDark() ? new Color(0x8ACBEF) : ColorSet.isGray() ? new Color(0x2B506E) : Color.BLUE;
	}

	private static final int DRAW_START_MARGIN = 192;

	private final MabiIccoProperties properties = MabiIccoProperties.getInstance();

	public enum PaintMode {
		ALL_TRACK("paintMode.all_track"), 
		ACTIVE_TRACK("paintMode.active_track"),
		ACTIVE_PART("paintMode.active_part");

		private final String resourceName;
		PaintMode(String name) {
			resourceName = AppResource.appText(name);
		}
		public String toString() {
			return resourceName;
		}
	}
	private PaintMode paintMode = PaintMode.ALL_TRACK;

	public PaintMode getPaintMode() {
		return paintMode;
	}

	public void setPaintMode(PaintMode mode) {
		paintMode = mode;
	}

	/**
	 * Create the panel.
	 */
	public PianoRollView() {
		super();
		this.noteHeight = properties.pianoRollNoteHeight.get();
		setPreferredSize(new Dimension(0, getTotalHeight()));
		this.scaleColor = properties.scaleColor.get();
		setSequenceTick(0);
		// Dynamic note help only: a component-wide fallback follows the pointer
		// across empty score space even after it leaves the edited tie.
		ToolTipManager.sharedInstance().registerComponent(this);
	}

	/**
	 * ピアノロール上で編集を行うためのマウス入力のイベントリスナーを登録します.
	 * @param listener  編集時処理を行うMMLEditor.
	 */
	public void addMouseInputListener(MouseInputListener listener) {
		this.addMouseListener(listener);
		this.addMouseMotionListener(listener);
	}

	public void setViewportAndParent(JViewport viewport, IMMLManager mmlManager) {
		// Boundary labels stay at the viewport edges. Blitting would copy them into the score on each scroll.
		viewport.setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		this.viewport = viewport;
		this.mmlManager = mmlManager;
	}

	public void setSelectNote(List<MMLNoteEvent> list) {
		selectNoteList = list;
	}

	public void setPaintNoteInfo(MMLNoteEvent note) {
		paintNoteInfo = note;
	}

	public void setSelectingArea(Rectangle rect) {
		selectingRect = rect;
	}

	public int getNewWidth() {
		updateViewWidthTrackLength();
		return Math.max(getWidth(), getPreferredSize().width);
	}

	/**
	 * 現在のトラックの内容に合わせた幅に設定します.
	 */
	private void updateViewWidthTrackLength() {
		MMLScore mmlScore = mmlManager.getMMLScore();
		long tickLength = mmlScore.getTotalTickLengthWithAll();
		long userTickLength = TimeSignature.measureToTick(mmlScore, mmlScore.getUserViewMeasure());
		try {
			// 最後に12小節分のマージンを作成します.
			int t1 = MMLTicks.getTick("1");
			tickLength += t1*12;
			tickLength -= tickLength % t1;
			tickLength += mmlManager.getActiveMMLPartStartOffset();
		} catch (MMLException e) {
			e.printStackTrace();
		}
		int width = convertTicktoX(tickLength);
		int userWidth = convertTicktoX(userTickLength);
		if (width < userWidth) {
			width = userWidth;
		}

		var dim = getPreferredSize();
		var height = getTotalHeight();
		if ((dim.width != width) || (dim.height != height)) {
			super.setPreferredSize(new Dimension(width, height));
		}
		revalidate();
	}

	/**
	 * ピアノロールの横方向の拡大/縮小スケールを設定します.
	 * @param scale
	 */
	public void setWideScale(double scale) {
		if ( (scale > 6.0) || (scale < 0.1) ) {
			return;
		}
		// 拡大/縮小したときの表示幅を調整します.
		this.wideScale = scale;
		updateViewWidthTrackLength();
	}

	/**
	 * pointが表示領域になければ、Viewportをスクロールする.
	 * pointの位置は表示領域内に補正される.
	 * @param point
	 */
	public void onViewScrollPoint(Point point) {
		int y = point.y;
		int y1 = viewport.getViewPosition().y;
		int y2 = y1 + viewport.getHeight() - noteHeight.h;
		int x = viewport.getViewPosition().x;
		if (x + viewport.getWidth() < point.x) {
			x++;
		}

		if (y < y1) {
			// up-scroll
			y1 -= noteHeight.h;
			if (y1 < 0) {
				y1 = 0;
			}
			y = y1;
		} else if (y > y2) {
			// down-scroll
			y1 += noteHeight.h;
			if (y1 > getHeight() - viewport.getHeight()) {
				y1 = getHeight() - viewport.getHeight();
				y = y2;
			} else {
				y = y2 + noteHeight.h;
			}
		}

		viewport.setViewPosition(new Point(x, y1));
		point.y = y;
	}

	public double getWideScale() {
		return this.wideScale;
	}

	public long convertXtoTick(int x) {
		return (long)(x * wideScale);
	}

	public int convertTicktoX(long tick) {
		return (int)(tick / wideScale);
	}

	/**
	 * Panel上のy座標をnote番号に変換します.
	 * @param y
	 * @return
	 */
	public int convertY2Note(int y) {
		if (y < 0) y = 0;
		int note = (OCTNUM*12-(y/noteHeight.h)) -1;
		if (note < -1) note = -1;

		return note;
	}

	/**
	 * note番号をPanel上のy座標に変換します.
	 * @param note
	 * @return
	 */
	public int convertNote2Y(int note) {
		int y = OCTNUM*12 - note - 1;
		y *= noteHeight.h;
		return y;
	}

	public long getSequencePosition() {
		return sequencePosition;
	}

	public int getSequenceX() {
		return convertTicktoX( sequencePosition );
	}

	public void updateRunningSequencePosition() {
		runningSequencePosition = MabiDLS.getInstance().getSequencer().getTickPosition();
	}

	public long getSequencePlayPosition() {
		long position = sequencePosition;
		if (MabiDLS.getInstance().getSequencer().isRunning()) {
			return runningSequencePosition;
		}

		return position;
	}

	public void setSequenceTick(long tick) {
		if (!MabiDLS.getInstance().getSequencer().isRunning()) {
			if (tick < 0) {
				tick = 0;
			}
			sequencePosition = tick;
		}
	}

	/**
	 * 現在の描画位置 tick値を更新します.
	 */
	private void updateViewTick() {
		double x = viewport.getViewPosition().getX();
		double width = viewport.getExtentSize().getWidth();
		startViewTick = convertXtoTick((int)x);
		endViewTick = convertXtoTick((int)(x + width));
	}

	private boolean showAllVelocity = false;

	/**
	 * 1オクターブ 12 x 6
	 * 9オクターブ分つくると、648
	 */
	@Override
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		showAllVelocity = properties.showAllVelocity.get();
		updateViewTick();
		int height = getTotalHeight();

		// FIXME: しぼったほうがいいかも？
		updateViewWidthTrackLength();
		int startOffsetX = convertTicktoX(mmlManager.getActiveMMLPartStartOffset());

		Graphics2D g2 = (Graphics2D)g.create();
		UIUtils.setRenderingHint(g2);
		for (int i = 0; i <= OCTNUM; i++) {
			paintOctPianoLine(g2, i, startOffsetX);
		}

		paintMeasure(g2);
		paintPitchRangeBorder(g2);
		paintTieBoundaries(g2);

		if (rangePart != null && rangePart == mmlManager.getActiveMMLPart()) {
			int left = convertTicktoX(rangeStart);
			int right = convertTicktoX(rangeEnd);
			g2.setColor(new Color(67, 127, 174, 25));
			g2.fillRect(left, 0, Math.max(1, right - left), height);
			g2.setColor(ColorSet.isDark() ? new Color(0x8ACBEF) : ColorSet.isGray() ? new Color(0x405E73) : new Color(0x5283AB));
			g2.drawLine(left, 0, left, height);
			g2.drawLine(right, 0, right, height);
		}
		paintOtherTrack(g2);
		paintActiveTrack(g2);
		paintSelectedNote(g2);
		paintExplicitTies(g2, mmlManager.getActiveMMLPart(), true, relativeInst);
		paintNoteInfo(g2);
		paintSelectingArea(g2);
		if (scorebookOverlayPainter != null) {
			Graphics2D overlay = (Graphics2D)g2.create();
			try { scorebookOverlayPainter.accept(overlay, height); }
			finally { overlay.dispose(); }
		}
		paintSequenceLine(g2, height);
		paintBoundaryStatus(g2);

		// 残りの領域があれば塗りつぶす
		if (height < getHeight()) {
			g2.setColor(ColorSet.isDark() ? new Color(0x252D32) : Color.LIGHT_GRAY);
			g2.fillRect(0, height+1, getWidth(), getHeight() - height);
		}

		g2.dispose();
	}

	/** Touching a reported boundary is deliberately marked for inspection too. */
	public static boolean crossesTieBoundary(int from, int to) {
		if (from == to || from < -1 || to < -1) return false;
		int lower = Math.min(from, to);
		int upper = Math.max(from, to);
		for (int boundary : TIE_BOUNDARIES) {
			if (lower <= boundary && upper >= boundary) return true;
		}
		return false;
	}

	public boolean crossesInstrumentTieBoundary(int from, int to) {
		return TieBoundarySettings.profileFor(relativeInst).crosses(from, to);
	}

	private TieSampleRegions tieProfile(InstClass instrument) {
		return tieRegionProfiles.computeIfAbsent(instrument, TieSampleRegions::from);
	}

	private void paintTieBoundaries(Graphics2D graphics) {
		Graphics2D g = (Graphics2D) graphics.create();
		var profile = TieBoundarySettings.profileFor(relativeInst);
		if (TieBoundarySettings.showLocalZones()) {
			for (int boundary : tieSampleRegions.boundaries()) {
				if (java.util.Arrays.stream(profile.mmlBoundaries()).noneMatch(value -> value == boundary))
					paintBoundaryLine(g, boundary, text("Local sample ", "로컬 음원 ", "ローカル音源 ") + noteName(boundary), ColorSet.isDark() ? new Color(0xB5C0C8) : new Color(105, 105, 105), true);
			}
		}
		for (int boundary : profile.mmlBoundaries()) {
			String label = text("Timbre boundary ", "음색 경계 ", "音色境界 ") + noteName(boundary);
			if (profile.isUserConfirmedBoundary(boundary))
				label += text(" (confirmed in-game)", " (게임 내 확인)", "（ゲーム内で確認）");
			paintBoundaryLine(g, boundary, label, TIE_WARNING_COLOR.get(), false);
		}
		g.dispose();
	}

	private static String noteName(int note) {
		return MMLNoteEvent.keyToAbsNote(note).toLowerCase(java.util.Locale.ROOT);
	}

	private void paintBoundaryLine(Graphics2D g, int boundary, String label, Color color, boolean dotted) {
		int left = viewport.getViewPosition().x;
		int right = left + viewport.getExtentSize().width;
		int y = convertNote2Y(boundary) + noteHeight.h;
		g.setStroke(dotted ? new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {2f, 5f}, 0f) : TIE_BOUNDARY_STROKE);
		g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 160));
		g.drawLine(left, y, right, y);
		// The optional local-sample overlay has its own setting in the Slurs menu.
		if (!dotted && properties.hideTimbreBoundaryLabels.get()) return;
		FontMetrics font = g.getFontMetrics();
		label = BasicGraphicsUtils.getClippedString(this, font, label, Math.max(0, right - left - 18));
		int w = font.stringWidth(label);
		int x = Math.max(left + 8, right - w - 10);
		int baseline = y - 3;
		g.setColor(annotationBackground(ColorSet.isGray() ? new Color(214, 211, 201, 235) : new Color(255, 250, 242, 235)));
		g.fillRoundRect(x - 3, baseline - font.getAscent(), w + 6, font.getHeight(), 4, 4);
		g.setColor(color);
		g.drawString(label, x, baseline);
	}

	private void paintBoundaryStatus(Graphics2D graphics) {
		var profile = TieBoundarySettings.profileFor(relativeInst);
		String status = profile.hasDefinition() ? profile.displayName() + text(
				" · Timbre boundaries (independent of octave shifts)", " · 음색 경계 (옥타브 변화와 구분)", "・音色境界（オクターブ変化とは別）")
				: text("No timbre data · Choose an instrument in the Slurs menu", "음색 경계: 자료 없음 · 이음줄 메뉴에서 악기 지정", "音色境界データなし・スラーメニューで楽器を指定");
		Graphics2D g = (Graphics2D) graphics.create();
		FontMetrics font = g.getFontMetrics();
		status = BasicGraphicsUtils.getClippedString(this, font, status, Math.max(0, viewport.getExtentSize().width - 16));
		int x = viewport.getViewPosition().x + 8;
		int top = viewport.getViewPosition().y + 5;
		g.setColor(annotationBackground(new Color(255, 255, 255, 225)));
		g.fillRoundRect(x - 3, top, font.stringWidth(status) + 6, font.getHeight(), 4, 4);
		g.setColor(ColorSet.isDark() ? new Color(0xE8EDF0) : Color.DARK_GRAY);
		g.drawString(status, x, top + font.getAscent());
		g.dispose();
	}

	/** Match only the timing, volume and two-note chain actually recorded in game. */
	public static Optional<GameTieVerification.Observation> measuredTie(MMLEventList part, MMLNoteEvent from, InstClass instrument) {
		if (part == null || from == null || instrument == null || instrument.getProgram() != 1029 || !from.isTieToNext()
				|| !"flute".equals(TieBoundarySettings.profileFor(instrument).instrumentKey())) return Optional.empty();
		MMLNoteEvent to = part.getTieSuccessor(from);
		if (to == null || from.isMute() || to.isMute() || from.getTick() != 48 || to.getTick() != 48
				|| from.getVelocity() != 10 || to.getVelocity() != 10
				|| (to.isTieToNext() && part.getTieSuccessor(to) != null)) return Optional.empty();
		var notes = part.getMMLNoteEventList();
		int index = notes.indexOf(from);
		if (index > 0) {
			var previous = notes.get(index - 1);
			if (previous.isTieToNext() && part.getTieSuccessor(previous) == from) return Optional.empty();
		}
		if (MMLTempoEvent.searchOnTick(part.getGlobalTempoList(), from.getTickOffset()) != 120) return Optional.empty();
		for (var tempo : part.getGlobalTempoList()) {
			if (tempo.getTickOffset() > from.getTickOffset() && tempo.getTickOffset() < to.getEndTick() && tempo.getTempo() != 120)
				return Optional.empty();
		}
		return GameTieVerification.loadBundled().findExact(1029, from.getNote(), from.getNote(), to.getNote(), 10, 2);
	}

	private void paintExplicitTies(Graphics2D graphics, MMLEventList part, boolean active, InstClass instrument) {
		if (part == null) return;
		var profile = TieBoundarySettings.profileFor(instrument);
		Graphics2D g = (Graphics2D) graphics.create();
		g.setStroke(new BasicStroke(active ? 2f : 1f));
		for (MMLNoteEvent from : part.getMMLNoteEventList()) {
			if (!from.isTieToNext()) continue;
			MMLNoteEvent to = part.getTieSuccessor(from);
			if (to == null || to.getTickOffset() < startViewTick || from.getEndTick() > endViewTick) continue;
			int x1 = Math.max(convertTicktoX(from.getTickOffset()) + 1, convertTicktoX(from.getEndTick()) - 8);
			int x2 = Math.min(convertTicktoX(to.getEndTick()) - 1, convertTicktoX(to.getTickOffset()) + 8);
			int y1 = convertNote2Y(from.getNote()) + noteHeight.h / 2;
			int y2 = convertNote2Y(to.getNote()) + noteHeight.h / 2;
			boolean warning = profile.crosses(from.getNote(), to.getNote());
			var observed = measuredTie(part, from, instrument);
			Color color = (observed.isPresent() ? TIE_OBSERVED_COLOR : warning ? TIE_WARNING_COLOR : TIE_COLOR).get();
			g.setColor(color);
			g.draw(new CubicCurve2D.Double(x1, y1, x1 + 6, y1 + 15, x2 - 6, y2 + 15, x2, y2));
			if (active) {
				String label = observed.map(row -> "& " + (row.octaveShift() > 0 ? "+" : "") + row.octaveShift() + text(" oct", "옥", "オクターブ"))
						.orElse(warning ? "&△" : "&");
				int x = (x1 + x2 - g.getFontMetrics().stringWidth(label)) / 2;
				int y = (y1 + y2) / 2 + 15;
				g.setColor(annotationBackground(ColorSet.isGray() ? new Color(207, 213, 217, 235) : new Color(255, 255, 255, 235)));
				g.fillRoundRect(x - 2, y - 12, g.getFontMetrics().stringWidth(label) + 4, 15, 4, 4);
				g.setColor(color);
				g.drawString(label, x, y);
			}
		}
		g.dispose();
	}

	@Override
	public String getToolTipText(MouseEvent event) {
		if (event == null || event.getX() < 0 || event.getY() < 0
				|| event.getX() >= getWidth() || event.getY() >= getHeight()) return null;
		MMLEventList part = mmlManager == null ? null : mmlManager.getActiveMMLPart();
		if (part != null) {
			MMLNoteEvent note = part.searchOnTickOffset(convertXtoTick(event.getX()));
			if (note != null && note.getNote() == convertY2Note(event.getY())) {
				if (selectNoteList != null && selectNoteList.size() > 1 && selectNoteList.stream().anyMatch(selected -> selected == note)) {
					return text("Alt+click to link selected notes with &. Use Alt+Shift+click or the context menu to unlink them.",
							"Alt+클릭: 선택 노트 사이 & 추가 · Alt+Shift+클릭 또는 오른쪽 메뉴: 선택 노트 사이 & 해제",
							"Alt＋クリックで選択した音符を & で接続。Alt＋Shift＋クリックまたは右クリックメニューで解除します。");
				}
				MMLNoteEvent next = part.getTieSuccessor(note);
				String action = note.isTieToNext() ? text("Alt+click to remove the & link", "Alt+클릭: & 이음줄 해제", "Alt＋クリックで & の接続を解除")
						: text("Alt+click to link to the next note with &", "Alt+클릭: 다음 노트와 & 연결", "Alt＋クリックで次の音符と & で接続");
				if (next == null) return action + text(" (no adjacent next note)", " (바로 이어지는 다음 노트 없음)", "（直後に続く音符がありません）");
				if (note.hasDeferredTieTo(next)) return text("Timbre limit: this link is suspended. Changing the pitch checks it again. Alt+Shift+click to remove it.",
						"음색 한계로 보류된 이음줄 · 음높이를 바꾸면 다시 판정합니다. Alt+Shift+클릭으로 해제",
						"音色の制限により接続を保留しています。音高を変えると再判定します。Alt＋Shift＋クリックで解除できます。");
				if (!note.isTieToNext() && crossesInstrumentTieBoundary(note.getNote(), next.getNote()))
					return text("Timbre limit: these two notes cannot be linked.", "음색 한계 · 이 두 음은 이음줄로 연결할 수 없습니다.", "音色の制限により、この2音は接続できません。");
				var observation = measuredTie(part, note, relativeInst);
				if (observation.isPresent()) {
					int shift = observation.get().octaveShift();
					return action + text(" · In-game octave shift of the next note: %s (two linked eighth notes at v10, t120)",
							" · 게임 실측: 다음 음이 일반음보다 %s옥타브 (v10·t120·8분음표 두 음 연결 조건)",
							"・ゲーム内実測：次の音のオクターブ差は %s（v10・t120で8分音符2つを接続）").formatted((shift > 0 ? "+" : "") + shift);
				}
				var profile = TieBoundarySettings.profileFor(relativeInst);
				if (profile.crosses(note.getNote(), next.getNote())) {
					return action + text(" · Crosses a timbre boundary. The octave shift for this link is unverified.",
							" · 음색 경계를 넘습니다. 이 조건에서의 옥타브 변화는 아직 확인되지 않았습니다.",
							"・音色境界を越えています。この接続でのオクターブ変化は未検証です。");
				}
				return action + (profile.hasDefinition() ? "" : text(" · No boundary data is assigned to this instrument.", " · 이 악기의 경계 자료가 지정되지 않았습니다.", "・この楽器には境界データが設定されていません。"));
			}
		}
		return null;
	}

	private void paintOctPianoLine(Graphics2D g, int pos, int startOffsetX) {
		int startY = 12 * noteHeight.h * pos;
		int octave = OCTNUM - pos - 1;
		int yLimit = getTotalHeight();

		// グリッド
		int width = getWidth();
		for (int i = 0; i < 12; i++) {
			int y = startY + i*noteHeight.h;
			if (y > yLimit) return;
			int line = octave*12 + (11-i);
			Color fillColor = scaleColor.getColor(i);
			if (!properties.enableEdit.get()) {
				// 編集モード時は境界表示しない
			} else if (properties.viewRange.get() && !relativeInst.checkPitchRange(line)) {
				fillColor = outRangeColor.get();
			} else if ( (properties.instAttr.get()) && (!relativeInst.isValid(line)) ) {
				fillColor = noSoundColor.get();
			}
			g.setColor(fillColor);
			g.fillRect(0, y, width, noteHeight.h);
			g.setColor(START_OFFSET_COLOR.get());
			g.fillRect(0, y, startOffsetX, noteHeight.h);
			if (i == 0) {
				g.setColor(octaveBorder.get());
			} else {
				g.setColor(ScaleColor.borderColor());
			}
			g.drawLine(0, y, width, y);
		}
		g.setColor(octaveBorder.get());
		g.drawLine(0, 12*noteHeight.h+startY, width, 12*noteHeight.h+startY);
	}

	private void paintPitchRangeBorder(Graphics2D g) {
		if (!properties.enableEdit.get()) {
			// 編集モード時は境界表示しない
		} else if (properties.viewRange.get()) {
			int width = getWidth();
			int y1 = convertNote2Y(relativeInst.getLowerNote()-1);
			int y2 = convertNote2Y(relativeInst.getUpperNote());
			g.setColor(pitchRangeBorderColor.get());
			g.drawLine(0, y1, width, y1);
			g.drawLine(0, y2, width, y2);
		}
	}

	void paintSequenceLine(Graphics2D g, int height) {
		long position = getSequencePlayPosition();
		int x = convertTicktoX(position);
		g.setColor(seqBarColor.get());
		g.drawLine(x, 0, x, height);
	}

	/**
	 * 補助線の描画.
	 */
	private static final float[] dash = { 2.0f, 4.0f };
	private static final BasicStroke dashStroke = new BasicStroke(1.0f, 
			BasicStroke.CAP_BUTT, 
			BasicStroke.JOIN_MITER, 
			10.0f, 
			dash, 
			0.0f);
	private void paintHalfMeasure(Graphics2D g, int offset, int w) {
		int y = getTotalHeight();
		Stroke oldStroke = g.getStroke();
		g.setStroke(dashStroke);
		g.setColor(subdivisionBorder.get());

		int step = w;
		while (step >= 32) {
			step /= 2;
		}
		for (int x = offset + step; x < (offset + w); x+=step) {
			g.drawLine(x, 0, x, y);
		}

		g.setStroke(oldStroke);
	}

	private static final BasicStroke boldStroke = new BasicStroke(2.0f);
	private static final BasicStroke dottedStroke = new BasicStroke( 1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f, new float[] { 4.0f, 2.0f }, 0.0f );
	void drawBarLine(Graphics2D g, int measure, int x, int height) {
		Stroke backup = g.getStroke();
		var type = mmlManager.getMMLScore().getBarLineTypeMap().get(measure);
		if (type != null) {
			switch (type) {
			case BOLD:
				g.setStroke(boldStroke);
				break;
			case DOTTED:
				g.setStroke(dottedStroke);
				break;
			case DOUBLE:
				g.drawLine(x-1, 0, x-1, height);
				x++;
				break;
			case FINAL:
				g.drawLine(x-2, 0, x-2, height);
				x++;
				g.setStroke(boldStroke);
				break;
			default:
				break;
			}
		}
		g.drawLine(x, 0, x, height);
		g.setStroke(backup);
	}

	/**
	 * メジャーを表示します。
	 */
	private void paintMeasure(Graphics2D g) {
		MMLScore score = mmlManager.getMMLScore();
		int beatCount = 0;
		int totalTick = 0;
		int y = getTotalHeight();

		var measure = new Measure(score, (int) startViewTick);
		totalTick = measure.measuredTick();
		int numTime = measure.getNumTime();
		int beatTick = measure.getBeatTick();

		while (totalTick <= endViewTick) {
			if (totalTick >= startViewTick-beatTick) {
				int x = convertTicktoX(totalTick);
				if (beatCount%numTime == 0) {
					g.setColor(measureBorder.get());
					drawBarLine(g, measure.getMeasure(), x, y);
				} else {
					g.setColor(beatBorder.get());
					g.drawLine(x, 0, x, y);
				}
				paintHalfMeasure(g, x, convertTicktoX(beatTick));
			}

			totalTick += beatTick;
			beatCount++;
			if (beatCount >= numTime) {
				beatCount = 0;
				measure = new Measure(score, totalTick);
				numTime = measure.getNumTime();
				beatTick = measure.getBeatTick();
			}
		}
	}

	private void drawNote(Graphics2D g, MMLNoteEvent noteEvent, Color rectColor, Color fillColor, boolean drawOption, MMLNoteEvent prevNote) {
		int note = noteEvent.getNote();
		int tick = noteEvent.getTick();
		int offset = noteEvent.getTickOffset();
		int x = convertTicktoX(offset);
		int y = convertNote2Y(note) +1;
		int width = convertTicktoX(tick) -1;
		int height = noteHeight.h-2;
		if (width > 1) width--;

		if (drawOption) {
			// shadow
			UIUtils.drawRect(g, shadowColor.get(), shadowColor.get(), x+2, y+2, width, height);
		}
		UIUtils.drawRect(g, rectColor, fillColor, x, y, width, height);

		if (drawOption) {
			// velocityの描画.
			int velocity = noteEvent.getVelocity();
			if ( showAllVelocity || (prevNote == null) || (prevNote.getVelocity() != velocity) ) {
				String s = "V" + velocity;
				g.setColor(vStrColor.get());
				g.drawString(s, x, y);
			}
		}
	}

	/**
	 * ノートイベントが現在の表示範囲内であるかどうかを判定する.
	 * @param noteEvent
	 * @return  0: 表示範囲内, -1: 表示範囲より前, +1: 表示範囲より後
	 */
	public int isValidDrawNote(MMLNoteEvent noteEvent) {
		if ( (noteEvent.getEndTick() < startViewTick) && (noteEvent.getTickOffset() < startViewTick - DRAW_START_MARGIN) ) {
			return -1;
		}
		if (noteEvent.getTickOffset() > endViewTick) {
			return 1;
		}
		return 0;
	}

	/**
	 * MMLEventリストのロールを表示します。
	 * @param g
	 * @param mmlPart
	 */
	private void paintMMLPart(Graphics2D g, List<MMLNoteEvent> mmlPart, Color rectColor, Color fillColor, boolean drawOption) {
		MMLNoteEvent prevNote = new MMLNoteEvent(0, 0, 0, MMLNoteEvent.INIT_VOL);
		Color tempMuteColor = ColorManager.defaultColor().getUnusedFillColor();

		// 現在のView範囲のみを描画する.
		for (MMLNoteEvent noteEvent : mmlPart) {
			int t = isValidDrawNote(noteEvent);
			if (t < 0) {
				prevNote = noteEvent;
				continue;
			} else if (t > 0) {
				break;
			}

			drawNote(g, noteEvent, rectColor, noteEvent.isMute() ? tempMuteColor : fillColor, drawOption, prevNote);
			prevNote = noteEvent;
		}
	}

	/**
	 * 1トラック分のロールを表示します。（アクティブトラックは表示しない）
	 * @param g
	 * @param index トラックindex
	 */
	private void paintMMLTrack(Graphics2D g, int index, MMLTrack track) {
		if (!track.isVisible()) {
			return;
		}

		boolean[] instEnable = InstClass.getEnablePartByProgram(track.getProgram());
		boolean[] songExEnable = InstClass.getEnablePartByProgram(track.getSongProgram());
		MMLEventList activePart = mmlManager.getActiveMMLPart();

		int colorIndex = 0;
		int count = track.getMMLEventList().size();
		for (int i = 0; i < count; i++) {
			MMLEventList targetPart = track.getMMLEventAtIndex(i);
			if (targetPart == activePart) {
				colorIndex++;
				continue;
			}
			Color rectColor = ColorManager.defaultColor().getPartRectColor(index, colorIndex);
			Color fillColor = ColorManager.defaultColor().getPartFillColor(index, colorIndex);
			if ( !instEnable[i] && !songExEnable[i] ) {
				fillColor = ColorManager.defaultColor().getUnusedFillColor();
			} else {
				colorIndex++;
			}
			paintMMLPart(g, targetPart.getMMLNoteEventList(), rectColor, fillColor, false);
			int program = track.getProgram();
			if (i == 3) {
				// Missing soundbanks must still allow the score to be drawn.
				program = MabiDLS.getInstance().getInstByProgram(program) != null
						? MabiDLS.getInstance().selectSongProgram(program, track.getSongProgram())
						: (track.getSongProgram() >= 0 ? track.getSongProgram() : program);
			}
			paintExplicitTies(g, targetPart, false, MabiDLS.getInstance().getInstByProgram(program));
		}
	}

	private void paintActiveTrack(Graphics2D g) {
		int trackIndex = mmlManager.getActiveTrackIndex();
		if (paintMode != PaintMode.ACTIVE_PART) {
			paintMMLTrack(g, trackIndex, mmlManager.getMMLScore().getTrack(trackIndex));
		}
		MMLEventList activePart = mmlManager.getActiveMMLPart();
		if (activePart != null) {
			Color rectColor = ColorManager.defaultColor().getActiveRectColor(trackIndex);
			Color fillColor = ColorManager.defaultColor().getActiveFillColor(trackIndex);
			paintMMLPart(g, activePart.getMMLNoteEventList(), rectColor, fillColor, true);
		}
	}

	private void paintOtherTrack(Graphics2D g) {
		MMLScore mmlScore = mmlManager.getMMLScore();
		if (paintMode != PaintMode.ALL_TRACK) {
			return;
		}
		if (mmlScore != null) {
			var activeTrack = mmlManager.getActiveTrack();
			int count = mmlScore.getTrackCount();
			for (int i = 0; i < count; i++) {
				MMLTrack track = mmlScore.getTrack(i);
				if (track != activeTrack) {
					paintMMLTrack(g, i, track);
				}
			}
		}
	}

	private void paintNoteInfo(Graphics2D g) {
		if (paintNoteInfo != null) {
			int offset = paintNoteInfo.getTickOffset() - mmlManager.getActiveMMLPartStartOffset();
			String offsetText = "start = " + offset;
			String lenText = "N/A";
			try {
				lenText = paintNoteInfo.toMMLString();
			} catch (MMLException e) {}
			lenText =  paintNoteInfo.getTick() + ": " + lenText;
			int x1 = convertTicktoX(paintNoteInfo.getTickOffset());
			int x2 = convertTicktoX(paintNoteInfo.getEndTick());
			int y = convertNote2Y(paintNoteInfo.getNote())-2;
			g.setColor(ColorSet.isDark() ? new Color(0x252D32) : Color.WHITE);
			g.drawString(offsetText, x1-1, y-12-1);
			g.drawString(lenText, x2-1, y-1);
			g.drawString(offsetText, x1+1, y-12+1);
			g.drawString(lenText, x2+1, y+1);
			g.setColor(selectionOutline());
			g.drawString(offsetText, x1, y-12);
			g.drawString(lenText, x2, y);
		}
	}

	private void paintSelectedNote(Graphics2D g) {
		// 選択中ノートの表示
		if (selectNoteList != null) {
			if (ColorSet.useGrayNotes()) {
				paintMMLPart(g, selectNoteList, new Color(0x795621), new Color(0xE7BD71), false);
			} else {
				paintMMLPart(g, selectNoteList, Color.YELLOW, Color.YELLOW, false);
			}
		}
	}

	private void paintSelectingArea(Graphics2D g) {
		if (selectingRect != null) {
			g.setColor(selectionOutline());
			g.draw(selectingRect);
		}
	}

	public void setRelativeInst(InstClass inst) {
		this.relativeInst = inst;
		this.tieSampleRegions = tieProfile(inst);
		repaint();
	}
}
