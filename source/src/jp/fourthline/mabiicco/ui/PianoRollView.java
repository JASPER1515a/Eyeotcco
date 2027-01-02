/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.UIManager;
import javax.swing.event.MouseInputListener;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import jp.fourthline.mabiicco.VisualStyle;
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

	// View-relative so the row follows the pointer even while scrolling with the wheel.
	private int pointerY = -1;
	static final Color PITCH_GUIDE = new Color(52, 168, 255, 68);
	private static final Color DARK_RANGE_BLACK = new Color(0x271A20);
	private static final Color DARK_OFFSET_BLACK = new Color(0x24191E);

	int pitchGuideY() {
		if (pointerY < 0 || !ColorSet.isDark() || viewport == null || pointerY >= viewport.getHeight()) return -1;
		int y = pointerY + viewport.getViewPosition().y;
		return y < getTotalHeight() ? y - y % noteHeight.h : -1;
	}

	boolean pointAtPitch(int y) {
		if (viewport == null || (!ColorSet.isDark() && pointerY < 0)) return false;
		int old = pitchGuideY();
		pointerY = ColorSet.isDark() && y >= 0 ? y - viewport.getViewPosition().y : -1;
		int next = pitchGuideY();
		if (next == old) return false;
		if (old >= 0) repaint(0, old, getWidth(), noteHeight.h);
		if (next >= 0) repaint(0, next, getWidth(), noteHeight.h);
		return true;
	}
	private IMMLManager mmlManager;

	private long sequencePosition = 0;
	private long runningSequencePosition = 0;
	// Sample the same transport clock used by the scroll follower once per paint.
	private long lightTick = -1;
	private boolean reduceMotion;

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
	private static final ColorSet TIE_COLOR = ColorSet.create(new Color(0x144979), new Color(0xA5D8FF));
	private static final ColorSet TIE_WARNING_COLOR = ColorSet.create(new Color(0xAC5100), new Color(0xFFBC55));
	private static final ColorSet TIE_OBSERVED_COLOR = ColorSet.create(new Color(0x743ABC), new Color(0xD5ABFF));
	private static final BasicStroke TIE_BOUNDARY_STROKE = new BasicStroke(1f,
			BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 4f, 6f }, 0f);

	public void setScaleColor(ScaleColor scaleColor) {
		this.scaleColor = scaleColor;
	}

	private static final ColorSet noSoundColor = ColorSet.create(new Color(0.9f, 0.8f, 0.8f), new Color(0x403137));
	private static final ColorSet outRangeColor = ColorSet.create(new Color(230, 204, 204), new Color(0x403137));

	private static final BasicStroke classicDash = new BasicStroke(1f,
			BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {2f,4f}, 0f);
	private static final ColorSet classicCursor = ColorSet.create(Color.RED, new Color(0xFF9292));
	private static final ColorSet classicOffset = ColorSet.create(new Color(0xE6CCCC), new Color(0x3B2E33));
	private static final ColorSet classicVelocity = ColorSet.create(Color.DARK_GRAY, new Color(0xE8EDF0));

	private final StudioSurface.Notes noteTiles = new StudioSurface.Notes();
	private boolean nativePixels;
	private static final Color noteEdge = new Color(16, 18, 20, 95);
	private static final Color darkInk = new Color(0x080A0C);
	private static final Color liftLabel = new Color(255,255,255,32);
	private static final Color deepenLabel = new Color(8,10,12,32);
	private static final double[] linear = new double[256];
	static {
		for (int i=0; i<linear.length; i++) {
			double c = i/255.0;
			linear[i] = c <= .04045 ? c/12.92 : Math.pow((c+.055)/1.055, 2.4);
		}
	}

	private static double labelLuminance(Color ink, int amount) {
		int inv = 255 - amount;
		return .2126*linear[amount + ink.getRed()*inv/255] + .7152*linear[amount + ink.getGreen()*inv/255]
				+ .0722*linear[amount + ink.getBlue()*inv/255];
	}
	private static final Font INLINE_VELOCITY = new Font(Font.SANS_SERIF, Font.BOLD, 10);
	// The selection is a transient editing state, even in the gray theme.
	private static final Color selectionHighlight = new Color(255,255,210,168);
	private static final Color selectedFill = new Color(0xFFE344);
	private static final Color selectedEdge = new Color(0xA96D00);
	private static final Color nightSelectedEdge = new Color(0xFFF6AD);
	private static final Color[] halo = {
			new Color(255,196,0,11), new Color(255,198,0,21),
			new Color(255,201,0,40), new Color(255,211,9,77)
	};
	private static final Color outlineShade = new Color(0x04142C);
	private static Color outline(Color fill) {
		Color edge = StudioMotion.mix(fill, ColorSet.isDark() ? Color.WHITE : outlineShade, ColorSet.isDark() ? .55f : .52f);
		return alpha(edge, 255);
	}
	// Indexed by the original picker colors. User-defined hues and gray preferences pass through.
	private static final int[] PRESET = {0xC80000,0x00C800,0x0000C8,0xFF4400,0x00AAFF,0xFF00D0,
			0x009933,0xFF5564,0x8100FF,0x891D1D,0xA78100,0x00600B};
	private static final Color[] NIGHT = colors(0xFF8581,0x60CE8D,0xA59CEB,0xFFAE66,0x5BA8FF,0xF689C0,
			0x53C5AA,0xFF94A3,0xC28BE0,0xF89274,0xE6BC5B,0xA3C676);
	private static final Color[] DAY = colors(0xC84A46,0x168055,0x6757B1,0xB85B17,0x0066CC,0xBC3C81,
			0x08786C,0xCB4158,0x9239AC,0xA04231,0x9C6A03,0x53771F);

	// Distinct second and third voices for the blue track, even at small note heights.
	private static final Color[] BLUE_NIGHT = colors(0x86BFFF, 0x42BFCE, 0x52C8A4, 0x91B4DE);
	private static final Color[] BLUE_DAY = colors(0x468DDD, 0x078CA6, 0x139D7B, 0x637EAD);

	private static Color[] colors(int... rgb) {
		Color[] result = new Color[rgb.length];
		for (int i = 0; i < rgb.length; i++) result[i] = new Color(rgb[i]);
		return result;
	}

	private static boolean preset(int track) {
		return VisualStyle.modern() && !ColorSet.useGrayNotes() &&
				(ScaleColor.trackBase(track).getRGB() & 0xffffff) == PRESET[track % PRESET.length];
	}

	static Color trackAccent(int track) {
		if (track < 0) return UIManager.getColor("Label.foreground");
		if (!preset(track)) return ColorManager.defaultColor().getActiveFillColor(track);
		return (ColorSet.isDark() ? NIGHT : DAY)[track % PRESET.length];
	}

	private static Color partAccent(int track, int part, boolean sameTrack) {
		if (!preset(track)) return ColorManager.defaultColor().getPartFillColor(track, part);
		var ink = trackAccent(track);
		// Chord voices fan out from the track hue. Inactive tracks sit one level back.
		if (track % PRESET.length == 4 && part >= 0 && part < BLUE_DAY.length) {
			ink = (ColorSet.isDark() ? BLUE_NIGHT : BLUE_DAY)[part];
		} else if (part > 0 || sameTrack) {
			if (part == 0) part = 3;
			float[] hsb = Color.RGBtoHSB(ink.getRed(), ink.getGreen(), ink.getBlue(), null);
			ink = Color.getHSBColor(hsb[0] - .062f * part, hsb[1], hsb[2]);
		}
		return alpha(ink, sameTrack ? 215 : (ColorSet.isDark() ? 160 : 132));
	}

	private static Color alpha(Color color, int value) {
		return new Color((color.getRGB() & 0x00ffffff) | value << 24, true);
	}
	private static final ColorSet START_OFFSET_COLOR = ColorSet.create(new Color(0xF8E3E6), new Color(0x3B2E39));
	private static final ColorSet seqBarColor = ColorSet.create(new Color(0xEC3737), new Color(0xFF635C));
	private static final ColorSet vStrColor = ColorSet.create(new Color(0x50565F), new Color(0xC4C7CB));
	private static final Font VELOCITY_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
	private static final String[] VELOCITIES = new String[MMLNoteEvent.MAX_VOL + 1];
	static {
		for (int i = 0; i < VELOCITIES.length; i++) VELOCITIES[i] = "V" + i;
	}

	private static Color annotationBackground(Color light) {
		if (!ColorSet.isDark()) return light;
		Color surface = UIManager.getColor("Eyeotcco.surface");
		if (surface == null) surface = new Color(0x28292C);
		return new Color(surface.getRed(), surface.getGreen(), surface.getBlue(), 242);
	}

	private static Color selectionOutline() {
		if (!VisualStyle.modern()) return ColorSet.isDark() ? new Color(0x8ACBEF) : ColorSet.isGray() ? new Color(0x2B506E) : Color.BLUE;
		if (VisualStyle.custom()) return VisualStyle.readable(VisualStyle.selection(), ScaleColor.grid().black(), 3);
		return ColorSet.isDark() ? new Color(0x5BA8FF) : ColorSet.isGray() ? new Color(0x2B506E) : new Color(0x0066CC);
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
			revalidate();
		}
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
		lightTick = MabiDLS.getInstance().getSequencer().isRunning() ? runningSequencePosition : -1;
		reduceMotion = StudioMotion.reduced();
		updateViewTick();
		// Include velocity labels and anti-aliased note edges outside the damage clip.
		Rectangle clip = g.getClipBounds();
		if (clip != null) {
			startViewTick = Math.max(startViewTick, convertXtoTick(clip.x - 48));
			endViewTick = Math.min(endViewTick, convertXtoTick(clip.x + clip.width + 8));
		}
		int height = getTotalHeight();

		// FIXME: しぼったほうがいいかも？
		updateViewWidthTrackLength();
		int startOffsetX = convertTicktoX(mmlManager.getActiveMMLPartStartOffset());

		Graphics2D g2 = (Graphics2D)g.create();
		UIUtils.setRenderingHint(g2);
		var grid = ScaleColor.grid();
		for (int i = 0; i <= OCTNUM; i++) {
			paintOctPianoLine(g2, i, startOffsetX, grid);
		}

		// Tint only the pitch lane. Grid lines, notes, ties and selection paint above it.
		int guide = pitchGuideY();
		if (guide >= 0) {
			g2.setColor(PITCH_GUIDE);
			g2.fillRect(0, guide + 1, getWidth(), noteHeight.h - 1);
		}
		paintMeasure(g2, grid);
		paintPitchRangeBorder(g2);
		paintTieBoundaries(g2);

		if (rangePart != null && rangePart == mmlManager.getActiveMMLPart()) {
			int left = convertTicktoX(rangeStart);
			int right = convertTicktoX(rangeEnd);
			g2.setColor(alpha(selectionOutline(), 25));
			g2.fillRect(left, 0, Math.max(1, right - left), height);
			g2.setColor(selectionOutline());
			g2.drawLine(left, 0, left, height);
			g2.drawLine(right, 0, right, height);
		}
		// Keep the one-pixel grid sharp. Antialias only the rounded note edges.
		var notes = (Graphics2D)g2.create();
		notes.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		notes.setFont(VELOCITY_FONT);
		nativePixels = notes.getTransform().getType() <= java.awt.geom.AffineTransform.TYPE_TRANSLATION;
		paintOtherTrack(notes);
		paintActiveTrack(notes);
		paintSelectedNote(notes);
		notes.dispose();
		paintExplicitTies(g2, mmlManager.getActiveMMLPart(), true, relativeInst);
		paintNoteInfo(g2);
		paintSelectingArea(g2);
		if (scorebookOverlayPainter != null) {
			Graphics2D overlay = (Graphics2D)g2.create();
			try { scorebookOverlayPainter.accept(overlay, height); }
			finally { overlay.dispose(); }
		}
		paintSequenceLine(g2, height);

		// 残りの領域があれば塗りつぶす
		if (height < getHeight()) {
			g2.setColor(ColorSet.isDark() ? new Color(0x191A1C) : Color.LIGHT_GRAY);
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
		g.setColor(alpha(color, 128));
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

	String boundaryStatus() {
		var profile = TieBoundarySettings.profileFor(relativeInst);
		return profile.hasDefinition() ? profile.displayName() + text(
				" · Timbre boundaries (separate from octave shifts)", " · 음색 경계 (옥타브 변화와 구분)", "・音色境界（オクターブ変化とは別）")
				: text("No timbre data · Choose an instrument in Slurs", "음색 경계 자료 없음 · 이음줄 메뉴에서 악기 지정", "音色境界データなし・スラーメニューで楽器を指定");
	}

	/** Match only the timing, volume and two-note chain actually recorded in game. */
	public static Optional<GameTieVerification.Observation> measuredTie(MMLEventList part, MMLNoteEvent from, InstClass instrument) {
		if (part == null || from == null || !from.isTieToNext() || instrument == null
				|| instrument.getProgram() != 1029) return Optional.empty();
		var notes = part.getMMLNoteEventList();
		for (int i=0; i+1<notes.size(); i++) {
			if (notes.get(i)==from) return measuredAt(part,i,instrument);
		}
		return Optional.empty();
	}

	// Drawing and pointing must not bind a not-yet-bound target in an imported score.
	private static boolean touching(MMLNoteEvent a, MMLNoteEvent b) {
		return a.getNote() >= -1 && b.getNote() >= -1 && a.getEndTick() == b.getTickOffset()
				&& (!a.isTieToNext() || a.isTieTargetCompatible(b));
	}

	private static Optional<GameTieVerification.Observation> measuredAt(MMLEventList part, int index, InstClass instrument) {
		if (instrument == null || instrument.getProgram()!=1029) return Optional.empty();
		var notes = part.getMMLNoteEventList();
		var from = notes.get(index);
		var to = notes.get(index+1);
		if (!from.isTieToNext() || !touching(from,to) || from.isMute() || to.isMute()
				|| from.getTick()!=48 || to.getTick()!=48 || from.getVelocity()!=10 || to.getVelocity()!=10
				|| (index+2<notes.size() && to.isTieToNext() && touching(to,notes.get(index+2)))
				|| (index>0 && notes.get(index-1).isTieToNext() && touching(notes.get(index-1),from))
				|| !"flute".equals(TieBoundarySettings.profileFor(instrument).instrumentKey())) return Optional.empty();
		if (MMLTempoEvent.searchOnTick(part.getGlobalTempoList(), from.getTickOffset()) != 120) return Optional.empty();
		for (var tempo : part.getGlobalTempoList()) {
			if (tempo.getTickOffset() > from.getTickOffset() && tempo.getTickOffset() < to.getEndTick() && tempo.getTempo() != 120)
				return Optional.empty();
		}
		return GameTieVerification.loadBundled().findExact(1029, from.getNote(), from.getNote(), to.getNote(), 10, 2);
	}

	// Keep both ends on their own notes. A slur uses the same path for drawing and
	// pointer feedback. The middle stays broad while each tip tapers to a hairline.
	private static final int SLUR_REACH = 42;
	private final Path2D.Double slurPath = new Path2D.Double(Path2D.WIND_NON_ZERO, 18);

	private static double reach(int width) {
		return Math.min(SLUR_REACH, Math.max(1.6, (width-1)*.41));
	}

	private Path2D.Double slurShape(List<MMLNoteEvent> notes, int index, boolean active) {
		var from=notes.get(index);
		var to=notes.get(index+1);
		int seam = convertTicktoX(to.getTickOffset());
		int a = seam - convertTicktoX(from.getTickOffset());
		int b = convertTicktoX(to.getEndTick()) - seam;
		double x = seam - .5, l = reach(a), r = reach(b);
		int y1 = convertNote2Y(from.getNote()), y2 = convertNote2Y(to.getNote());
		double scale = Math.min(1.12, .90 + noteHeight.h * .009);
		double rise = Math.min(13, 2.9 + (l+r)*.138) * scale;
		double thick = (active ? 3.3 : 1.95) * scale * Math.min(1, .66+(l+r)*.018);
		// A short note only needs the upper lane when it actually carries a velocity label.
		// Otherwise stay above the melody, away from lower harmony parts.
		int previous = index>0 ? notes.get(index-1).getVelocity() : MMLNoteEvent.INIT_VOL;
		boolean above = !VisualStyle.modern() || noteHeight.h<12;
		boolean leftLabel = (above || a<29) && (showAllVelocity || previous!=from.getVelocity());
		boolean rightLabel = (above || b<29) && (showAllVelocity || from.getVelocity()!=to.getVelocity());
		boolean below = (active && (leftLabel || rightLabel)) || Math.min(y1,y2)<rise+4;
		if (Math.max(y1,y2)+noteHeight.h+rise+4 >= getTotalHeight()) below = false;
		double dir = below ? 1 : -1;
		double edge = below ? noteHeight.h+.9 : .1;
		double leftY = y1 + edge, rightY = y2 + edge;
		double cap = (below ? Math.max(leftY,rightY) : Math.min(leftY,rightY)) + dir*rise;
		// A slightly asymmetric arch keeps steep intervals outside both rectangles.
		double dl = Math.abs(cap-leftY), dr = Math.abs(cap-rightY);
		double ls = Math.min(1,dl/(l+1)), rs = Math.min(1,dr/(r+1));
		double lc = Math.min(l*.37, thick*.74*ls), rc = Math.min(r*.37, thick*.74*rs);
		double half = dir*thick*.50;
		double ly = leftY + (cap-leftY)*.68, ry = rightY+(cap-rightY)*.68;
		double lx = x - l*(.72+.14*ls), rx = x + r*(.72+.14*rs);
		double left = x-l, right=x+r;
		var p = slurPath;
		p.reset();
		p.moveTo(left,leftY);
		p.curveTo(lx-lc*.56,ly+half*.68, x-l*.45-lc*.45,cap+half, x,cap+half);
		p.curveTo(x+r*.45+rc*.45,cap+half, rx+rc*.56,ry+half*.68, right,rightY);
		p.curveTo(rx-rc*.70,ry-half*.68, x+r*.45-rc*.55,cap-half, x,cap-half);
		p.curveTo(x-l*.45+lc*.55,cap-half, lx+lc*.70,ly-half*.68, left,leftY);
		p.closePath();
		return p;
	}

	// Find just the joins whose shoulders can enter the viewport, even if their
	// junction is outside it. The note list is ordered by onset.
	public static int firstVisibleNote(List<MMLNoteEvent> notes, long tick) {
		int lo=0, hi=notes.size();
		while (lo<hi) {
			int mid=(lo+hi)>>>1;
			if (notes.get(mid).getTickOffset()<tick) lo=mid+1;
			else hi=mid;
		}
		return Math.max(0,lo-1);
	}

	private static int firstJoin(List<MMLNoteEvent> notes, long tick) {
		return firstVisibleNote(notes, tick);
	}

	private void paintExplicitTies(Graphics2D graphics, MMLEventList part, boolean active, InstClass instrument) {
		if (part == null) return;
		var notes = part.getMMLNoteEventList();
		if (notes.size()<2) return;
		long pad = (long)Math.ceil(wideScale*(SLUR_REACH+3));
		Graphics2D g = null;
		var profile = TieBoundarySettings.profileFor(instrument);
		try {
			for (int i=firstJoin(notes,startViewTick-pad); i+1<notes.size(); i++) {
				var from=notes.get(i);
				var to=notes.get(i+1);
				if (to.getTickOffset()>endViewTick+pad) break;
				if (!from.isTieToNext() || !touching(from,to)) continue;
				if (g==null) {
					g=(Graphics2D)graphics.create();
					g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
				}
				boolean observed=measuredAt(part,i,instrument).isPresent();
				boolean warning=profile.crosses(from.getNote(),to.getNote());
				Color ink = (observed ? TIE_OBSERVED_COLOR : warning ? TIE_WARNING_COLOR : TIE_COLOR).get();
				g.setColor(active ? ink : alpha(ink,166));
				g.fill(slurShape(notes,i,active));
			}
		} finally { if (g!=null) g.dispose(); }
	}

	/** Context belongs in the footer. A floating tooltip would occlude neighboring notes. */
	String slurHint(MouseEvent event) {
		if (event==null || mmlManager==null || event.getX()<0 || event.getY()<0
				|| event.getX()>=getWidth() || event.getY()>=getHeight()) return null;
		var part=mmlManager.getActiveMMLPart();
		if (part==null) return null;
		var notes=part.getMMLNoteEventList();
		int x=event.getX(), y=event.getY();
		long tick=convertXtoTick(x);
		int idx=firstJoin(notes,tick+1);
		boolean onArc=false;
		for (int i=firstJoin(notes,convertXtoTick(x-SLUR_REACH-4)); i+1<notes.size(); i++) {
			var a=notes.get(i);
			var b=notes.get(i+1);
			if (convertTicktoX(b.getTickOffset())>x+SLUR_REACH+4) break;
			if (a.isTieToNext() && touching(a,b) && slurShape(notes,i,true).intersects(x-1.5,y-1.5,4,4)) {
				idx=i; onArc=true; break;
			}
		}
		if (idx>=notes.size()) return null;
		var note=notes.get(idx);
		if (!onArc && (note.getNote()!=convertY2Note(y) || tick<note.getTickOffset() || tick>=note.getEndTick())) return null;
		var next=idx+1<notes.size() ? notes.get(idx+1) : null;
		if (next==null || !touching(note,next)) return text("No adjacent note","바로 이어지는 음 없음","直後の音符なし");
		if (note.hasDeferredTieTo(next)) return text("Pending at timbre boundary · Alt+Shift+click to remove",
				"음색 경계로 연결 보류 · Alt+Shift+클릭으로 해제","音色境界で保留中 · Alt＋Shift＋クリックで解除");
		var observation=measuredAt(part,idx,relativeInst);
		if (observation.isPresent()) {
			int shift=observation.get().octaveShift();
			return text("Flute · measured %s oct · v10, t120, two eighths",
					"플루트 실측 · 다음 음 %s옥타브 · v10, t120, 8분음표 두 음",
					"フルート実測 · 次の音 %sオクターブ · v10, t120, 8分音符2音").formatted((shift>0?"+":"")+shift);
		}
		var profile=TieBoundarySettings.profileFor(relativeInst);
		if (profile.crosses(note.getNote(),next.getNote())) {
			return note.isTieToNext() ? text("Timbre boundary · octave shift unverified","음색 경계 통과 · 옥타브 변화 미확인","音色境界を通過 · オクターブ変化未確認")
					: text("Timbre boundary · cannot connect","음색 경계로 연결할 수 없음","音色境界のため接続できません");
		}
		if (selectNoteList!=null && selectNoteList.size()>1 && selectNoteList.stream().anyMatch(n -> n==note))
			return text("Alt+click to connect selection · Alt+Shift+click to unlink","선택한 음 · Alt+클릭으로 연결 · Alt+Shift+클릭으로 해제","選択音 · Alt＋クリックで接続 · Alt＋Shift＋クリックで解除");
		if (note.isTieToNext()) return text("Slur · Alt+click the first note to remove","이음줄 · 앞 음을 Alt+클릭하면 해제","スラー · 前の音をAlt＋クリックで解除");
		return profile.hasDefinition() ? text("Alt+click to slur the next note","Alt+클릭으로 다음 음과 연결","Alt＋クリックで次の音と接続")
				: text("Alt+click to connect · no timbre data","Alt+클릭으로 연결 · 음색 경계 자료 없음","Alt＋クリックで接続 · 音色境界データなし");
	}

	private void paintOctPianoLine(Graphics2D g, int pos, int startOffsetX, ScaleColor.Grid grid) {
		int startY = 12 * noteHeight.h * pos;
		int octave = OCTNUM - pos - 1;
		int yLimit = getTotalHeight();
		if (!g.hitClip(0, startY, getWidth(), 12 * noteHeight.h + 1)) return;

		// グリッド
		int width = getWidth();
		for (int i = 0; i < 12; i++) {
			int y = startY + i*noteHeight.h;
			if (y >= yLimit) return;
			int line = octave*12 + (11-i);
			Color fillColor = scaleColor.getColor(i, grid);
			// Preserve the pattern under the muted red range and start-offset warnings.
			boolean darkLane = ColorSet.isDark() && fillColor == grid.black();
			if (!properties.enableEdit.get()) {
				// 編集モード時は境界表示しない
			} else if (properties.viewRange.get() && !relativeInst.checkPitchRange(line)) {
				fillColor = darkLane ? DARK_RANGE_BLACK : outRangeColor.get();
			} else if ( (properties.instAttr.get()) && (!relativeInst.isValid(line)) ) {
				fillColor = darkLane ? DARK_RANGE_BLACK : noSoundColor.get();
			}
			g.setColor(fillColor);
			g.fillRect(0, y, width, noteHeight.h);
			if (startOffsetX > 0) {
				g.setColor(darkLane ? DARK_OFFSET_BLACK : (VisualStyle.modern() ? START_OFFSET_COLOR : classicOffset).get());
				g.fillRect(0, y, startOffsetX, noteHeight.h);
			}
			if (i == 0) {
				g.setColor(grid.octave());
			} else {
				g.setColor(grid.row(noteHeight.h));
			}
			g.drawLine(0, y, width, y);
		}
		g.setColor(grid.octave());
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
		int x = convertTicktoX(getSequencePlayPosition());
		g.setColor((VisualStyle.modern() ? seqBarColor : classicCursor).get());
		g.fillRect(x, 0, 1, height);
	}

	private void paintHalfMeasure(Graphics2D g, int startTick, int beatTick, ScaleColor.Grid grid, boolean classic) {
		int width = convertTicktoX(beatTick);
		int parts = width >= 160 ? 8 : width >= 80 ? 4 : width >= 40 ? 2 : 1;
		if (classic) {
			parts = 1;
			while (width / parts >= 32) parts *= 2;
		}
		if (parts == 1) return;
		Stroke previous = g.getStroke();
		if (classic) g.setStroke(classicDash);
		g.setColor(grid.subdivision());
		for (int i = 1; i < parts; i++) {
			// Divide in ticks and round only once so subdivisions do not drift at fractional zoom.
			int x = convertTicktoX(startTick + i * beatTick / parts);
			g.drawLine(x, 0, x, getTotalHeight());
		}
		if (classic) g.setStroke(previous);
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
	private void paintMeasure(Graphics2D g, ScaleColor.Grid grid) {
		boolean classic = !VisualStyle.modern();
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
					g.setColor(grid.measure());
					drawBarLine(g, measure.getMeasure(), x, y);
				} else {
					g.setColor(grid.beat());
					g.drawLine(x, 0, x, y);
				}
				paintHalfMeasure(g, totalTick, beatTick, grid, classic);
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

	private enum NoteLayer { BACKGROUND, TRACK, ACTIVE, SELECTION }

	private void drawNote(Graphics2D g, MMLNoteEvent event, Color ink, NoteLayer layer,
			MMLNoteEvent previous, boolean audible, Color edge, boolean modern) {
		int offset = event.getTickOffset();
		int x = convertTicktoX(offset);
		int y = convertNote2Y(event.getNote()) + 1;
		int span = convertTicktoX(event.getEndTick()) - x;
		int width = Math.max(1, span - 1);
		int height = noteHeight.h - 1;
		int arc = !modern || width < 5 || height < 6 ? 0 : height < 14 ? 4 : 5;
		boolean lit = modern && audible && !event.isMute() && lightTick >= offset && lightTick < event.getEndTick();
		boolean selected = layer == NoteLayer.SELECTION;
		boolean active = layer == NoteLayer.ACTIVE;
		noteTiles.draw(g, x, y, width, height, arc, ink, edge, nativePixels);
		int amount = 0;
		if (lit) {
			double phase = (double)(lightTick - offset) / Math.max(1, event.getTick());
			amount = reduceMotion ? 38 : (int)(32 + 56 * (1.0 - phase) * (1.0 - phase));
			g.setColor(alpha(Color.WHITE, amount));
			g.fillRoundRect(x, y, width, height, arc, arc);
		}
		if (lit && width >= 3) {
			g.setColor(alpha(ColorSet.isDark() ? Color.WHITE : Color.BLACK, ColorSet.isDark() ? 228 : 162));
			g.drawRoundRect(x, y, width - 1, height - 1, arc, arc);
		}
		if (selected && width >= 5) {
			g.setColor(selectionHighlight);
			g.fillRect(x+2,y+1,width-4,1);
		}
		if (event.isMute() && width >= 6) {
			g.setColor(noteEdge);
			g.drawLine(x + 2, y + height / 2, x + width - 3, y + height / 2);
		}
		boolean inline = modern && height >= 11 && width >= 28;
		if (active || (selected && inline)) {
			int velocity = event.getVelocity();
			if (selected || showAllVelocity || previous == null || previous.getVelocity() != velocity) {
				String value = velocity >= 0 && velocity < VELOCITIES.length ? VELOCITIES[velocity] : "V" + velocity;
				if (inline) {
					g.setFont(INLINE_VELOCITY);
					// Choose the stronger contrast against the sounding note, also in gray mode.
					// Custom and muted colors may be translucent over a pitch lane.
					Color body = ink.getAlpha() == 255 ? ink : StudioMotion.mix(
							scaleColor.getColor(Math.floorMod(11 - event.getNote(), 12)), ink, ink.getAlpha() / 255f);
					double light = labelLuminance(body, amount);
					boolean darkType = light >= .185;
					if (light > .177 && light < .196) {
						g.setColor(darkType ? liftLabel : deepenLabel);
						int widthNeeded = Math.min(width-3,g.getFontMetrics().stringWidth(value)+5);
						g.fillRoundRect(x+1,y+1,widthNeeded,height-2,4,4);
					}
					g.setColor(darkType ? darkInk : Color.WHITE);
					g.drawString(value, x + 4, y + height / 2 + 4);
					g.setFont(VELOCITY_FONT);
				} else {
					g.setColor((modern ? vStrColor : classicVelocity).get());
					g.drawString(value, modern ? x+1 : x, modern ? y-2 : y);
				}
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
	private void paintMMLPart(Graphics2D g, List<MMLNoteEvent> mmlPart, Color fillColor, NoteLayer layer, boolean audible) {
		MMLNoteEvent prevNote = new MMLNoteEvent(0, 0, 0, MMLNoteEvent.INIT_VOL);
		Color tempMuteColor = ColorManager.defaultColor().getUnusedFillColor();
		boolean selected = layer == NoteLayer.SELECTION;
		Color edge = selected ? (ColorSet.isDark() ? nightSelectedEdge : selectedEdge)
				: layer == NoteLayer.BACKGROUND ? null : outline(fillColor);
		Color mutedEdge = edge == null ? null : outline(tempMuteColor);
		boolean modern = VisualStyle.modern();

		// 現在のView範囲のみを描画する.
		// Selections can be unordered. A part is ordered and monophonic.
		int first = selected ? 0 : firstVisibleNote(mmlPart, startViewTick - DRAW_START_MARGIN);
		if (first > 0) prevNote = mmlPart.get(first - 1);
		for (int i = first; i < mmlPart.size(); i++) {
			MMLNoteEvent noteEvent = mmlPart.get(i);
			int t = isValidDrawNote(noteEvent);
			if (t < 0) {
				prevNote = noteEvent;
				continue;
			} else if (t > 0) {
				if (selected) continue;
				break;
			}
			int y = convertNote2Y(noteEvent.getNote());
			if (!g.hitClip(0, y - 20, getWidth(), noteHeight.h + 26)) {
				prevNote = noteEvent;
				continue;
			}
			boolean mute = noteEvent.isMute() && !selected;
			drawNote(g, noteEvent, mute ? tempMuteColor : fillColor, layer, prevNote, audible, mute ? mutedEdge : edge, modern);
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
			Color fillColor = partAccent(index, colorIndex, index == mmlManager.getActiveTrackIndex());
			if ( !instEnable[i] && !songExEnable[i] ) {
				fillColor = ColorManager.defaultColor().getUnusedFillColor();
			} else {
				colorIndex++;
			}
			paintMMLPart(g, targetPart.getMMLNoteEventList(), fillColor,
					index == mmlManager.getActiveTrackIndex() ? NoteLayer.TRACK : NoteLayer.BACKGROUND,
					(instEnable[i] || songExEnable[i]) && !MabiDLS.getInstance().getMute(index));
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
			Color fillColor = trackAccent(trackIndex);
			paintMMLPart(g, activePart.getMMLNoteEventList(), fillColor, NoteLayer.ACTIVE,
					!MabiDLS.getInstance().getMute(trackIndex));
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
			g.setColor(ColorSet.isDark() ? new Color(0x191A1C) : Color.WHITE);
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
			// The small halo is composited once behind all selected bodies. No timer or blur pass.
			for (var note : selectNoteList) {
				if (isValidDrawNote(note) != 0) continue;
				int x = convertTicktoX(note.getTickOffset()), y = convertNote2Y(note.getNote()) + 1;
				int w = Math.max(1, convertTicktoX(note.getEndTick())-x-1), h = noteHeight.h-1;
				for (int i=0; i<halo.length; i++) {
					int r = (halo.length-i) * (h<8 || w<5 ? 1 : 2) - (h<8 || w<5 ? 0 : 1);
					g.setColor(halo[i]);
					g.fillRoundRect(x-r,y-r,w+2*r,h+2*r,4+2*r,4+2*r);
				}
			}
			paintMMLPart(g, selectNoteList, selectedFill, NoteLayer.SELECTION, false);
		}
	}

	private void paintSelectingArea(Graphics2D g) {
		if (selectingRect != null) {
			g.setColor(alpha(selectionOutline(), 30));
			g.fill(selectingRect);
			g.setColor(selectionOutline());
			g.draw(selectingRect);
		}
	}

	public void setRelativeInst(InstClass inst) {
		this.relativeInst = inst;
		this.tieSampleRegions = tieProfile(inst);
		firePropertyChange("instrumentGuide", null, inst);
		repaint();
	}
}
