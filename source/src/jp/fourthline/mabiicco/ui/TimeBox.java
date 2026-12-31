/*
 * Copyright (C) 2022-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import java.util.Arrays;
import java.util.List;

import javax.sound.midi.Sequencer;
import javax.swing.JComboBox;
import javax.swing.Timer;
import jp.fourthline.mabiicco.VisualStyle;
import javax.swing.UIManager;
import java.awt.*;
import java.awt.geom.*;
import static jp.fourthline.mabiicco.ui.StudioButton.color;
import static jp.fourthline.mabiicco.ui.StudioMotion.mix;

import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoConverter;
import jp.fourthline.mmlTools.MMLTempoEvent;


/**
 * 時間表示
 */
public final class TimeBox extends JComboBox<StringBuffer> {
	private static final long serialVersionUID = 6907274508888816165L;
	private static final int UPDATE_TIME = 200;
	private static final int RUNNING_UPDATE_TIME = 25;

	private final IMMLManager mmlManager;
	private final Sequencer sequencer;
	private final Timer timer;
	private boolean playing;
	private java.util.function.Consumer<Boolean> playback;

	void onPlayback(java.util.function.Consumer<Boolean> listener) { this.playback = listener; }

	private final StringBuffer time1 = new StringBuffer("0:00.0 / 0:00.0   120 BPM");
	private final StringBuffer time2 = new StringBuffer();

	public enum Type {
		MEASURE, TIME;
	}

	private final List<Type> types = Arrays.asList(Type.values());

	public TimeBox(IMMLManager mmlManager) {
		super();
		this.mmlManager = mmlManager;
		setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
			public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) { repaint(); }
			public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { repaint(); }
			public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { repaint(); }
		});
		addItem(time1);
		addItem(time2);
		sequencer = MabiDLS.getInstance().getSequencer();
		timer = new Timer(UPDATE_TIME, null);
		timer.addActionListener(t -> {
			update(mmlManager.getSequencePosition());
			timer.setDelay(sequencer.isRunning() ? RUNNING_UPDATE_TIME : UPDATE_TIME);
		});
		timer.setCoalesce(true);
	}

	@Override public void addNotify() {
		super.addNotify();
		timer.setInitialDelay(0);
		timer.start();
	}
	@Override public void removeNotify() {
		timer.stop();
		super.removeNotify();
	}

	/**
	 * 表示を更新する
	 * @param position
	 */
	private void update(long position) {
		MMLScore score = mmlManager.getMMLScore();
		List<MMLTempoEvent> tempoList = score.getTempoEventList();
		long time = Math.round(MMLTempoConverter.getTimeOnTickOffset(tempoList, (int)position));
		int totalTick = score.getTotalTickLength();
		long totalTime = Math.round(MMLTempoConverter.getTimeOnTickOffset(tempoList, totalTick));
		int tempo = MMLTempoEvent.searchOnTick(tempoList, (int)position);

		String str1 = String.format("%d:%02d.%d / %d:%02d.%d   %d BPM",
				(time/60/1000), (time/1000%60), (time/100%10),
				(totalTime/60/1000), (totalTime/1000%60), (totalTime/100%10),
				tempo);
		String str2 = score.getBarTextTick((int)position) + " / " + score.getBarTextTick(totalTick) + "   " + tempo + " BPM";

		boolean repaint = false;
		boolean running = sequencer.isRunning();
		if (playing != running) {
			playing = running;
			if (playback != null) playback.accept(playing);
			repaint = true;
		}
		if (!time1.toString().equals(str1)) {
			time1.replace(0, time1.length(), str1);
			repaint = true;
		}
		if (!time2.toString().equals(str2)) {
			time2.replace(0, time2.length(), str2);
			repaint = true;
		}
		if (repaint) {
			repaint();
		}
	}

	@Override public void updateUI() {
		super.updateUI();
		if (!VisualStyle.modern()) {
			setBackground(UIManager.getColor("ComboBox.background"));
			setForeground(UIManager.getColor("ComboBox.foreground"));
			return;
		}
		setOpaque(false);
		Color dial = UIManager.getColor("Eyeotcco.clock");
		Color ink = UIManager.getColor("Eyeotcco.accent");
		if (dial != null && ink != null) {
			setBackground(dial);
			setForeground(ink);
		}
	}

	// Keep the normal combo box popup, item model, accessibility and mouse handling.
	// The readout and arrow are painted together so they do not move when digits change.
	@Override protected void paintChildren(Graphics graphics) { if (!VisualStyle.modern()) super.paintChildren(graphics); }
	@Override protected void paintBorder(Graphics graphics) { if (!VisualStyle.modern()) super.paintBorder(graphics); }
	@Override protected void paintComponent(Graphics graphics) {
		if (!VisualStyle.modern()) { super.paintComponent(graphics); return; }
		Object item = getSelectedItem();
		if (item == null) return;
		String str = item.toString();
		int slash = str.indexOf(" / "), bpm = str.lastIndexOf("   ");
		if (slash < 0 || bpm <= slash) return;
		String elapsed = str.substring(0,slash), total = str.substring(slash+3,bpm);
		String tempo = str.substring(bpm+3).replace(" BPM","");
		float active = StudioMotion.value(this, "playing", playing ? 1 : 0, 170);
		float open = StudioMotion.value(this, "popup", isPopupVisible() ? 1 : 0, 135);
		Graphics2D g = (Graphics2D)graphics.create();
		try {
			g.scale(getWidth()/258d, getHeight()/42d);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setColor(mix(color("clock"),color("well"),open));
			g.fillRoundRect(1, 3, 256, 36, 15, 15);
			g.setColor(mix(color("text"),color("accentInk"),active));
			draw(g,elapsed,13,68,17,Font.BOLD);
			g.setColor(color("muted"));
			draw(g,"/",82,7,13,Font.PLAIN);
			draw(g,total,94,55,13,Font.PLAIN);
			g.setColor(color("border"));
			g.fillRect(154,11,1,20);
			g.setColor(color("text"));
			// Tempo is tied to the score at the current playhead.
			g.setStroke(new BasicStroke(1.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.fillOval(165,22,6,5);
			g.drawLine(170,24,170,14);
			g.drawLine(170,14,174,16);
			draw(g,tempo,180,29,15,Font.BOLD);
			g.setColor(color("muted"));
			draw(g,"BPM",211,23,10,Font.PLAIN);
			g.translate(245,21); g.rotate(open*Math.PI);
			g.setStroke(new BasicStroke(1.5f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
			g.drawPolyline(new int[]{-3,0,3},new int[]{-1,2,-1},3);
		} finally { g.dispose(); }
	}

	private static void draw(Graphics2D g, String text, int x, int width, int points, int weight) {
		g.setFont(new Font(Font.SANS_SERIF, weight, points));
		var fm = g.getFontMetrics();
		var tx = g.getTransform();
		g.translate(x+Math.max(0,(width-fm.stringWidth(text))/2),21);
		g.scale(Math.min(1d, width/(double)Math.max(1,fm.stringWidth(text))),1d);
		g.drawString(text,0,(fm.getAscent()-fm.getDescent())/2);
		g.setTransform(tx);
	}

	public void setType(Type type) {
		int index = types.indexOf(type);
		setSelectedIndex(index);
	}

	public Type getType() {
		return types.get(getSelectedIndex());
	}
}
