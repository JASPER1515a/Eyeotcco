/*
 * Copyright (C) 2013-2024 たんらる
 */

package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;

import javax.swing.JPanel;

import jp.fourthline.mabiicco.VisualStyle;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.IPlayNote;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.color.ColorSet;
import jp.fourthline.mabiicco.ui.color.ScaleColor;
import jp.fourthline.mabiicco.midi.MMLMidiTrack.OverlapMode;
import jp.fourthline.mmlTools.MMLNoteEvent;

public final class KeyboardView extends JPanel implements IPlayNote {
	private static final long serialVersionUID = -3850112420986284800L;

	public static final int HEADER_WIDTH = 60;

	private int[] playNote = null;
	private int playTrackIndex = 0;
	private int playPartIndex = 0;
	private final int DEFAULT_VELOCITY = 11;
	private final IMMLManager mmlManager;

	private final PianoRollView pianoRollView;

	private InstClass relativeInst = null;

	private static final ColorSet borderColor = ColorSet.create(new Color(0xC1C5C9), new Color(0x505257));
	private static final int OCTAVE_X = 36;
	private static final Color GUIDE_EDGE = new Color(0x8FD4FF);
	private static final Font OCTAVE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 11);
	private static final ColorSet octaveText = ColorSet.create(new Color(0x43494F), new Color(0xE5E7EB));
	private static final ColorSet octaveLine = ColorSet.create(new Color(0xC5C9CF), new Color(0x484B51));
	private static final ColorSet whiteKeyColor = ColorSet.create(new Color(0xFFFEFC), new Color(0xB5B7BB));
	private static final ColorSet blackKeyColor = ColorSet.create(new Color(0x292A2E), new Color(0x1D1E20));
	private static final ColorSet classicWhite = ColorSet.create(Color.WHITE, new Color(0xB9C4C9));
	private static final ColorSet classicBlack = ColorSet.create(Color.BLACK, new Color(0x171D22));
	private static final ColorSet classicEdge = ColorSet.create(new Color(0x4D4D4D), new Color(0x36434C));
	private static final ColorSet classicGutter = ColorSet.create(new Color(0xDFEBF4), new Color(0x213640));
	private static final ColorSet classicText = ColorSet.create(new Color(0x183856), new Color(0xD1F0FF));
	private static final ColorSet classicGround = ColorSet.create(Color.LIGHT_GRAY, new Color(0x252D32));
	private static final Font CLASSIC_FONT = OCTAVE_FONT.deriveFont(12f);
	private static final int[] CLASSIC_BLACK = {1, 2, 3, 5, 6};
	private static final int[] CLASSIC_NOTE_Y = {-2, -2, -1, -2, 1, -3, -2, -2, -1, 0, 0, 2};
	private static final ColorSet invalid = ColorSet.create(new Color(0xC53046), new Color(0xFF9292));
	private static final ColorSet overlap = ColorSet.create(new Color(0x2866B8), new Color(0x8ABEF0));
	private static final ColorSet playable = ColorSet.create(new Color(0x07685E), new Color(0x63DDC4));
	private static final int[] BLACK_KEYS = { 1, 3, 5, 8, 10 };
	// White key ends in half-row units. Sharps are centered on their hit-tested row.
	private static final int[] WHITE_EDGES = { 0, 3, 7, 11, 14, 17, 21, 24 };

	// A single unpressed octave is shared by all inactive rows, keyed by theme and note height.
	private java.awt.image.BufferedImage keyTile;
	private Color tileWhite, tileBlack, tileGround;

	private final String[] octaveLabels = new String[PianoRollView.OCTNUM];

	/**
	 * Create the panel.
	 * @param manager 関連付けるIMMLManager
	 * @param pianoRollView 関連付けるPianoRollView
	 */
	public KeyboardView(IMMLManager manager, final PianoRollView pianoRollView) {
		this.mmlManager = manager;
		this.pianoRollView = pianoRollView;
		updateHeight();

		this.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				int note = pianoRollView.convertY2Note( e.getY() );
				playNote( note, DEFAULT_VELOCITY );
			}
			@Override
			public void mouseReleased(MouseEvent e) {
				offNote();
			}
		});
		this.addMouseMotionListener(new MouseMotionAdapter() {
			@Override
			public void mouseDragged(MouseEvent e) {
				int note = pianoRollView.convertY2Note( e.getY() );
				playNote( note, DEFAULT_VELOCITY );
			}
		});

		// Both components use the same pitch coordinates. No timer or per-pixel repaint.
		var guide = new MouseAdapter() {
			private void point(MouseEvent e) {
				int y = e.getComponent().contains(e.getX(), e.getY()) ? e.getY() : -1;
				if (pianoRollView.pointAtPitch(y)) repaint();
			}
			@Override public void mouseEntered(MouseEvent e) { point(e); }
			@Override public void mouseMoved(MouseEvent e) { point(e); }
			@Override public void mouseDragged(MouseEvent e) { point(e); }
			@Override public void mouseExited(MouseEvent e) {
				if (pianoRollView.pointAtPitch(-1)) repaint();
			}
		};
		addMouseListener(guide);
		addMouseMotionListener(guide);
		pianoRollView.addMouseListener(guide);
		pianoRollView.addMouseMotionListener(guide);

		int octDelta = MabiIccoProperties.getInstance().soundEnv.get().pianoRollOctDelta();
		for (int i = 0; i < octaveLabels.length; i++) {
			octaveLabels[i] = "o" + (PianoRollView.OCTNUM - i - 1 + octDelta);
		}
	}

	public void updateHeight() {
		setPreferredSize(new Dimension(HEADER_WIDTH, pianoRollView.getTotalHeight()));
	}

	/**
	 * 1オクターブ 12 x 6
	 * 9オクターブ分つくると、648
	 */
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		int height = pianoRollView.getTotalHeight();

		Graphics2D g2 = (Graphics2D)g.create();
		UIUtils.setRenderingHint(g2);

		if (VisualStyle.modern()) paintKeys(g2, height);
		else paintClassicKeys(g2, height);
		paintOverlapRange(g2);

		if (height < getHeight()) {
			g2.setColor(VisualStyle.modern() ? ColumnPanel.rulerSurface() : classicGround.get());
			g2.fillRect(0, height+1, HEADER_WIDTH, getHeight() - height);
		}
		g2.dispose();
	}

	/** The narrow strip always mirrors physical keys, even when the editor shows another scale. */
	private void paintNightGutter(Graphics2D g, int left, int height) {
		if (!ColorSet.isDark()) return;
		int h = pianoRollView.getNoteHeight();
		var grid = ScaleColor.grid();
		int w = HEADER_WIDTH - left;
		g.setColor(grid.white());
		g.fillRect(left, 0, w, height);
		g.setColor(grid.black());
		for (int top = 0; top < height; top += 12*h) {
			if (!g.hitClip(left, top, w, 12*h)) continue;
			for (int i : BLACK_KEYS) {
				int y = top + i*h;
				if (y >= height) break;
				g.fillRect(left, y, w, h);
			}
		}
		int guide = pianoRollView.pitchGuideY();
		if (guide >= 0) {
			g.setColor(PianoRollView.PITCH_GUIDE);
			g.fillRect(left, guide + 1, w, h - 1);
			g.setColor(GUIDE_EDGE);
			g.fillRect(left, guide + 1, 3, h - 1);
		}
	}

	private void paintClassicKeys(Graphics2D g, int height) {
		final int gutter = 40;
		int h = pianoRollView.getNoteHeight(), octave = 12*h;
		g.setColor(classicWhite.get());
		g.fillRect(0, 0, HEADER_WIDTH, height);
		g.setColor(classicGutter.get());
		g.fillRect(gutter, 0, HEADER_WIDTH-gutter, height);
		boolean night = ColorSet.isDark();
		paintNightGutter(g, gutter, height);
		g.setFont(CLASSIC_FONT);
		var metrics = g.getFontMetrics();
		for (int pos=0; pos<=PianoRollView.OCTNUM; pos++) {
			int top = octave*pos;
			if (!g.hitClip(0, top, HEADER_WIDTH, octave+1)) continue;
			g.setColor(classicEdge.get());
			for (int i=0; i<7; i++) {
				int y = top + (night ? h*WHITE_EDGES[i]/2 : octave*i/7);
				if (y>height) break;
				int end = top + (night ? h*WHITE_EDGES[i+1]/2 : octave*(i+1)/7);
				g.drawRect(0, y, gutter, end - y);
			}
			for (int i : night ? BLACK_KEYS : CLASSIC_BLACK) {
				int y = top + (night ? h*i : octave*i/7 - h/2 - 1);
				if (y+h>height) break;
				g.setColor(classicBlack.get());
				g.fillRect(0,y,20,h);
				g.setColor(classicEdge.get());
				g.drawRect(0,y,20,h);
			}
			int bottom = top+octave;
			if (bottom>=height) break;
			String label = octaveLabels[pos];
			int x = gutter + (HEADER_WIDTH-gutter-metrics.stringWidth(label))/2;
			int textY = bottom - Math.max(3, (h-metrics.getAscent()+metrics.getDescent())/2);
			g.setColor(classicText.get());
			g.drawString(label,x,textY);
			if (night) g.setColor(ScaleColor.grid().octave());
			g.drawLine(gutter,bottom,HEADER_WIDTH-1,bottom);
		}
		if (playNote!=null) {
			g.setColor(Color.RED);
			for (int note : playNote) {
				int pitch = Math.floorMod(note,12);
				int x = switch (pitch) { case 1, 3, 6, 8, 10 -> 15; default -> 35; };
				g.fillOval(x,pianoRollView.convertNote2Y(note)+(night ? h/2-2 : CLASSIC_NOTE_Y[pitch]),4,4);
			}
		}
	}

	private void paintKeys(Graphics2D g2, int height) {
		g2.setColor(ColumnPanel.rulerSurface());
		g2.fillRect(0, 0, HEADER_WIDTH, height);
		paintNightGutter(g2, OCTAVE_X, height);
		g2.setFont(OCTAVE_FONT);
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setColor(borderColor.get());
		g2.drawLine(OCTAVE_X, 0, OCTAVE_X, height);
		int sounding = activePitch();
		Color accent = PianoRollView.trackAccent(mmlManager.getActiveTrackIndex());
		for (int i = 0; i <= PianoRollView.OCTNUM; i++) {
			paintOctPianoLine(g2, i, sounding, accent);
		}
	}

	// The active voice is pitch-monophonic. Seek by tick rather than rescanning the whole score.
	private int activePitch() {
		var dls = MabiDLS.getInstance();
		int index = mmlManager.getActiveTrackIndex();
		if (!dls.getSequencer().isRunning() || index < 0 || dls.getMute(index)) return Integer.MIN_VALUE;
		var part = mmlManager.getActiveMMLPart();
		if (part == null) return Integer.MIN_VALUE;
		long tick = pianoRollView.getSequencePlayPosition();
		var events = part.getMMLNoteEventList();
		int lo = 0, hi = events.size();
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (events.get(mid).getTickOffset() <= tick) lo = mid + 1;
			else hi = mid;
		}
		if (lo == 0) return Integer.MIN_VALUE;
		var event = events.get(lo - 1);
		return tick < event.getEndTick() && !event.isMute() ? event.getNote() : Integer.MIN_VALUE;
	}

	private boolean pressed(int note, int sounding) {
		if (note == sounding) return true;
		if (playNote != null) for (int n : playNote) if (n == note) return true;
		return false;
	}

	private void paintOctPianoLine(Graphics2D g, int pos, int sounding, Color accent) {
		int height = pianoRollView.getNoteHeight();
		int octHeight = height * 12;
		int startY = octHeight * pos;
		int yLimit = pianoRollView.getTotalHeight();
		if (!g.hitClip(0, startY, HEADER_WIDTH, octHeight + 1)) return;
		int highestNote = (PianoRollView.OCTNUM - pos) * 12 - 1;
		boolean lit = sounding <= highestNote && sounding > highestNote - 12;
		if (!lit && playNote == null && startY + octHeight <= yLimit &&
				g.getTransform().getType() <= java.awt.geom.AffineTransform.TYPE_TRANSLATION) {
			Color white = whiteKeyColor.get(), black = blackKeyColor.get(), ground = ColumnPanel.rulerSurface();
			if (keyTile == null || keyTile.getHeight() != octHeight || !white.equals(tileWhite) ||
					!black.equals(tileBlack) || !ground.equals(tileGround)) {
				keyTile = new java.awt.image.BufferedImage(OCTAVE_X,octHeight,java.awt.image.BufferedImage.TYPE_INT_RGB);
				var tile = keyTile.createGraphics();
				try {
					tile.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
					tile.setColor(ground);
					tile.fillRect(0,0,OCTAVE_X,octHeight);
					drawKeys(tile,0,height,octHeight,0,0,null);
				} finally { tile.dispose(); }
				tileWhite=white; tileBlack=black; tileGround=ground;
			}
			g.drawImage(keyTile,0,startY,null);
		} else {
			drawKeys(g,startY,height,yLimit,highestNote,sounding,accent);
		}
		int y = startY + octHeight;
		if (y < yLimit) {
			String label = octaveLabels[pos];
			var metrics = g.getFontMetrics();
			int cx = OCTAVE_X + (HEADER_WIDTH - OCTAVE_X) / 2;
			int cy = y - Math.max(9, height / 2);
			g.setColor(octaveText.get());
			g.drawString(label, cx - metrics.stringWidth(label) / 2, cy + 4);
			g.setColor(ColorSet.isDark() ? ScaleColor.grid().octave() : octaveLine.get());
			g.drawLine(OCTAVE_X, y, HEADER_WIDTH - 1, y);
		}
	}

	private void drawKeys(Graphics2D g, int startY, int height, int yLimit, int highestNote, int sounding, Color accent) {
		Color white = whiteKeyColor.get(), black = blackKeyColor.get();
		for (int i = 0; i < 7; i++) {
			int y = startY + height * WHITE_EDGES[i] / 2;
			if (y >= yLimit) break;
			int end = Math.min(yLimit, startY + height * WHITE_EDGES[i + 1] / 2);
			int note = highestNote - (WHITE_EDGES[i] + 1) / 2;
			g.setColor(accent != null && pressed(note, sounding) ? accent : white);
			g.fillRect(0, y, OCTAVE_X, end - y - 1);
			g.setColor(borderColor.get());
			g.fillRect(0, end - 1, OCTAVE_X, 1);
		}
		for (int i : BLACK_KEYS) {
			int y = startY + height * i;
			if (y + height > yLimit) break;
			g.setColor(accent != null && pressed(highestNote - i, sounding) ? accent : black);
			g.fillRoundRect(-3, y, 26, height, 4, 4);
		}
	}

	private void paintOverlapRange(Graphics2D g) {
		if (relativeInst == null) {
			return;
		}

		if (!MabiIccoProperties.getInstance().enableEdit.get()) {
			// 編集モードでなければ表示しない
		} else if (MabiIccoProperties.getInstance().instAttr.get()) {
			int totalHeight = pianoRollView.getTotalHeight();
			int height = pianoRollView.getNoteHeight();
			int x = HEADER_WIDTH - 1;
			OverlapMode overlapMode = MabiIccoProperties.getInstance().overlapMode.get();
			for (int i = 0; i < totalHeight; i += height) {
				int note = pianoRollView.convertY2Note(i);
				if (!relativeInst.isValid(note)) {
					g.setColor(invalid.get());
				} else if (overlapMode.isOverlap(relativeInst, note)) {
					g.setColor(overlap.get());
				} else {
					g.setColor(playable.get());
				}
				g.drawLine(x, i, x, i+height);
			}
		}
	}

	@Override
	public void playNote(int note, int velocity) {
		if (note < -1) {
			offNote();
			return;
		}
		playNote(new int[]{ note }, velocity);
	}

	@Override
	public void playNote(int[] note, int velocity) {
		if (note == null) {
			offNote();
			return;
		}
		MMLNoteEvent[] noteEvent = new MMLNoteEvent[note.length];
		for (int i = 0; i < note.length; i++) {
			noteEvent[i] = new MMLNoteEvent(note[i], 0, 0, velocity);
		}

		MabiDLS dls = MabiDLS.getInstance();
		if (!dls.getSequencer().isRunning()) {
			int trackIndex = mmlManager.getActiveTrackIndex();
			int partIndex = mmlManager.getActiveMMLPartIndex();
			if ((playTrackIndex != trackIndex) || (playPartIndex != partIndex)) {
				offNote();
			}
			dls.loadRequiredInstruments(mmlManager.getMMLScore());
			dls.playNotes(mmlManager.getMMLScore(), noteEvent, trackIndex, partIndex);
			playNote = note;
			playTrackIndex = trackIndex;
			playPartIndex = partIndex;
		}

		repaint();
	}

	@Override
	public void offNote() {
		playNote = null;
		MabiDLS.getInstance().playNote(mmlManager.getMMLScore(), Integer.MIN_VALUE, 0, playTrackIndex, playPartIndex);
		repaint();
	}

	public void setRelativeInst(InstClass inst) {
		this.relativeInst = inst;
	}
}
