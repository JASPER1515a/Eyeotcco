/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;
import static jp.fourthline.mabiicco.VisualStyle.modern;
import static jp.fourthline.mabiicco.ui.StudioMotion.mix;

import javax.swing.ButtonGroup;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Ellipse2D;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.BorderFactory;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.JCheckBox;
import javax.swing.DefaultComboBoxModel;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Component;
import java.awt.Frame;
import java.awt.event.HierarchyEvent;

import javax.swing.JTextField;
import javax.swing.JComboBox;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.InstType;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.editor.ChordDialog;
import jp.fourthline.mabiicco.ui.editor.SwingDialog;
import jp.fourthline.mabiicco.ui.editor.TempoAutomationDialog;
import jp.fourthline.mmlTools.MMLTrack;

import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public final class MMLTrackView extends JPanel implements ActionListener {

	private static final long serialVersionUID = 4955513242349170508L;
	public static final String[] MMLPART_NAME = {
			AppResource.appText("melody"),
			AppResource.appText("chord1"),
			AppResource.appText("chord2"),
			AppResource.appText("song")
	};
	private final JToggleButton[] partButton;
	private final JTextField[] mmlText;

	private final JComboBox<InstClass> comboBox;
	private final JComboBox<InstClass> songComboBox;

	private final JLabel trackComposeLabel;
	private final JToolBar toolBar = new JToolBar();
	private final JButton muteButton = new JButton("");
	private final JButton soloButton = new JButton("");
	private final JButton allButton = new JButton("");
	private final JLabel trackIndexLabel = new JLabel();
	private Icon speaker = new PanelIcon(Symbol.SPEAKER, 16);
	private Icon muted = new PanelIcon(Symbol.MUTED, 16);

	private IMMLManager mmlManager;

	private final InstClass noUseSongEx = new InstClass(AppResource.appText("instrument.nouse_chorus")+",0", MMLTrack.NO_CHORUS, MMLTrack.NO_CHORUS, null);
	private final InstClass excludeSongPart = new InstClass(AppResource.appText("instrument.excludeSongPart")+",0", MMLTrack.EXCLUDE_SONG, MMLTrack.EXCLUDE_SONG, null);
	private int trackIndex;
	private boolean disableAction = false;

	private final JPanel mmlTextPanel = new JPanel();
	private final JPanel northPanel = new JPanel(new BorderLayout());
	private final JPanel northLPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
	private final JPanel northRPanel = new JPanel();
	private final JPanel compactContent = new JPanel(new BorderLayout()) {
		private static final long serialVersionUID = 1L;
		@Override public Dimension getPreferredSize() {
			// Shrink the default segments and action margins before introducing horizontal scrolling.
			Dimension size = super.getPreferredSize();
			if (modern()) size.width = getMinimumSize().width;
			return size;
		}
	};
	private final JPanel compactCards = new JPanel();
	private final JPanel compactInstruments = new JPanel(new GridBagLayout());
	private final PartSummaryCard.Strip partStrip = new PartSummaryCard.Strip();
	private final Component songGap = Box.createHorizontalStrut(8);
	private Boolean modernLayout;
	private final JScrollPane compactScroll = new JScrollPane(compactContent,
			JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
		private static final long serialVersionUID = 1L;
		@Override public Dimension getPreferredSize() {
			Dimension preferred = super.getPreferredSize();
			// Reserve the small scrollbar before it appears so narrow windows do not clip the cards.
			preferred.height = compactContent.getPreferredSize().height + getHorizontalScrollBar().getPreferredSize().height;
			return preferred;
		}
	};
	private final PartSummaryCard[] summaryCards = new PartSummaryCard[MMLPART_NAME.length];
	private final JButton[] quickActions = new JButton[3];
	private final String[] quickLabels = {text("Accompaniment", "반주 생성", "伴奏生成"),
			text("Tempo", "템포 자동화", "テンポ自動化"), text("Swing", "스윙 적용", "スウィング")};
	private final JButton panelSettings = new PanelAction("", Symbol.SETTINGS);
	private final JPanel layoutDock = new JPanel(new GridBagLayout());
	private final JButton layoutToggle = new PanelAction("", Symbol.LAYOUT);
	private final JCheckBox pcEditing = new JCheckBox(text("PC score editing", "PC 악보 편집", "PC版楽譜編集"));
	private final Map<Component, Font> originalHeaderFonts = new HashMap<>();
	private final Map<Component, Dimension> originalHeaderSizes = new HashMap<>();
	private final Timer countDelay = new Timer(180, e -> requestMobileCounts());
	private boolean compactMode;
	private boolean partsVisible = true;
	private long countGeneration;
	private static final String COUNT_SCOPE = text(
			"Current instrument mobile export · N commands enabled · 3 parts. Scorebook / six-part export can differ. Double-click to edit MML.",
			"현재 악기 모바일 내보내기 기준 · N 명령 허용 · 3파트. 악보집 / 6파트 내보내기는 배치에 따라 달라질 수 있습니다. 더블클릭: MML 편집",
			"現在の楽器のモバイル出力基準・Nコマンド許可・3パート。楽譜集／6パート出力とは異なる場合があります。ダブルクリックでMML編集。");

	public void setVisibleMMLTextPanel(boolean b) {
		partsVisible = b;
		if (compactMode) compactCards.setVisible(b);
		else if (b) add(mmlTextPanel, BorderLayout.CENTER);
		else remove(mmlTextPanel);
		if (partButton != null) updateLayoutDock();
		revalidate();
		repaint();
	}

	/**
	 * Create the panel.
	 */
	private MMLTrackView() {
		setLayout(new BorderLayout());

		northPanel.add(northLPanel, BorderLayout.WEST);
		northPanel.add(northRPanel, BorderLayout.EAST);
		add(northPanel, BorderLayout.NORTH);

		setVisibleMMLTextPanel(true);

		trackComposeLabel = new JLabel("");
		northRPanel.add(trackComposeLabel);

		GridBagLayout gridBagLayout = new GridBagLayout();
		gridBagLayout.columnWidths = new int[]{20, 0, 0, 0, 0, 20};
		gridBagLayout.rowHeights = new int[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
		gridBagLayout.columnWeights = new double[]{0.0, 0.0, 0.0, 1.0, Double.MIN_VALUE};
		gridBagLayout.rowWeights = new double[]{0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Double.MIN_VALUE};
		mmlTextPanel.setLayout(gridBagLayout);

		comboBox = new MainFrame.EditorComboBox<>( MabiDLS.getInstance().getEditorInstByInstType(InstType.MAIN_INST_LIST) );
		songComboBox = new MainFrame.EditorComboBox<>( MabiDLS.getInstance().getEditorInstByInstType(InstType.SUB_INST_LIST) );
		songComboBox.addItem(noUseSongEx);
		songComboBox.addItem(excludeSongPart);
		songComboBox.setSelectedItem(noUseSongEx);
		comboBox.setFocusable(false);
		songComboBox.setFocusable(false);

		northLPanel.add(comboBox);
		comboBox.addActionListener(this);
		comboBox.setMaximumRowCount(30);
		comboBox.setPreferredSize(new Dimension(200, 20));
		northLPanel.add(songComboBox);
		songComboBox.addActionListener(this);
		songComboBox.setMaximumRowCount(30);
		songComboBox.setPreferredSize(new Dimension(140, 20));

		toolBar.setFloatable(false);
		northPanel.add(toolBar);

		// 各パートのボタンとテキストフィールドを作成します.
		ButtonGroup bGroup = new ButtonGroup();
		partButton = new JToggleButton[MMLPART_NAME.length];
		mmlText = new JTextField[MMLPART_NAME.length];
		for (int i = 0; i < MMLPART_NAME.length; i++) {
			int gridy = 2*i + 1;

			// パートタイトル
			partButton[i] = new JToggleButton( MMLPART_NAME[i] );
			partButton[i].setFocusable(false);
			mmlTextPanel.add(partButton[i], createGridBag(1, gridy, false));
			bGroup.add(partButton[i]);

			// パートのテキストフィールド
			mmlText[i] = new JTextField();
			mmlText[i].setEditable(false);
			mmlText[i].setFocusable(false);
			mmlText[i].setFont(new Font("Monospaced", Font.PLAIN, 12));
			mmlText[i].setColumns(10);
			mmlText[i].addMouseListener(new ButtonCombAdapter(partButton[i]));
			mmlTextPanel.add(mmlText[i], createGridBag(3, gridy, true));
		}

		// 一番上のパートが初期の選択パート.
		partButton[0].setSelected(true);
		initializeCompactPanel();
	}

	private void initializeCompactPanel() {
		compactCards.setLayout(new BoxLayout(compactCards, BoxLayout.X_AXIS));
		compactScroll.setBorder(BorderFactory.createEmptyBorder());
		compactScroll.setName("eyeotcco.trackPanel.scroll");
		compactScroll.setMinimumSize(new Dimension(0, 0));
		compactScroll.getHorizontalScrollBar().setUnitIncrement(32);
		compactContent.add(compactCards, BorderLayout.CENTER);
		for (int i = 0; i < summaryCards.length; i++) {
			final int part = i;
			PartSummaryCard card = new PartSummaryCard(MMLPART_NAME[i]);
			card.setName("eyeotcco.part." + i);
			card.setToolTipText(i < 3 ? COUNT_SCOPE : text("Double-click to edit the song MML", "더블클릭: 노래 MML 편집", "ダブルクリックで歌MML編集"));
			card.addActionListener(e -> { partButton[part].doClick(0); syncSummarySelection(); });
			card.addMouseListener(new MouseAdapter() {
				@Override public void mouseClicked(MouseEvent e) {
					if (e.getClickCount() == 2 && card.isEnabled())
						ActionDispatcher.getInstance().doAction(card, ActionDispatcher.MML_TEXT_EDIT);
				}
			});
			partButton[i].addItemListener(e -> syncSummarySelection());
			summaryCards[i] = card;
		}
		summaryCards[3].song();
		String[] names = {text("Accompaniment", "반주 생성", "伴奏生成"),
				text("Tempo automation", "템포 오토메이션", "テンポオートメーション"),
				text("Apply swing", "스윙 적용", "スウィング適用")};
		for (int i = 0; i < quickActions.length; i++) {
			final int action = i;
			JButton button = new PanelAction(quickLabels[i], QUICK_SYMBOLS[i]);
			button.setToolTipText(names[i]);
			button.getAccessibleContext().setAccessibleName(names[i]);
			button.setName("eyeotcco.trackAction." + i);
			button.setFocusable(false);
			button.setFocusPainted(false);
			button.addActionListener(e -> runQuickAction(action));
			quickActions[i] = button;
		}
		panelSettings.setFocusable(false);
		panelSettings.setName("eyeotcco.trackPanel.settings");
		panelSettings.setToolTipText(TrackPanelSettingsDialog.TITLE);
		panelSettings.getAccessibleContext().setAccessibleName(TrackPanelSettingsDialog.TITLE);
		panelSettings.addActionListener(e -> TrackPanelSettingsDialog.show(this));
		layoutToggle.setName("eyeotcco.trackPanel.toggle");
		layoutToggle.setFocusable(false);
		layoutToggle.setMargin(new Insets(6, 8, 6, 8));
		layoutToggle.addActionListener(e -> {
			MabiIccoProperties.getInstance().compactTrackPanel.set(!compactMode);
			refreshLayoutPreferences();
		});
		pcEditing.setName("eyeotcco.trackPanel.pcEditing");
		pcEditing.setFocusable(false);
		pcEditing.setOpaque(false);
		pcEditing.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		pcEditing.getAccessibleContext().setAccessibleName(text("Edit PC Mabinogi scores", "PC판 마비노기 악보 편집", "PC版マビノギの楽譜を編集"));
		pcEditing.addActionListener(e -> changePcEditing());
		countDelay.setRepeats(false);
		addHierarchyListener(e -> {
			if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
				if (isShowing()) invalidateMobileCounts();
				else { countDelay.stop(); countGeneration++; }
			}
		});
	}

	private enum Symbol { SPEAKER, MUTED, SOLO, ALL, CHORD, TEMPO, SWING, LAYOUT, SETTINGS }
	private static final Symbol[] QUICK_SYMBOLS = {Symbol.CHORD, Symbol.TEMPO, Symbol.SWING};

	private static Color tone(String name, Color fallback) {
		Color color = UIManager.getColor(name);
		return color != null ? color : fallback;
	}

	/** Leaves JCheckBox semantics, accessible state, tooltips and score switching intact. */
	private record SourceSwitch(int height) implements Icon {
		@Override public int getIconWidth() { return Math.round(height*1.74f); }
		@Override public int getIconHeight() { return height; }
		@Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
			var box = (JCheckBox)c;
			var g = (Graphics2D)graphics.create();
			try {
				g.translate(x,y);
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				float on = StudioMotion.value(box, "pc.enabled", box.isSelected() ? 1 : 0, 155);
				Color accent = tone("Eyeotcco.accent", box.getForeground());
				Color base = mix(box.getBackground(), tone("Eyeotcco.text", box.getForeground()), .28f);
				Color track = mix(base, accent, on);
				if (!box.isEnabled()) track = mix(track, box.getBackground(), .5f);
				int width = getIconWidth(), inset = Math.max(1, Math.round(height*.11f));
				g.setColor(track);
				g.fillRoundRect(0, 0, width, height, height, height);
				Color thumb = mix(Color.WHITE, tone("Eyeotcco.onAccent", Color.WHITE), on);
				g.setColor(box.isEnabled() ? thumb : mix(thumb, box.getBackground(), .22f));
				float pos = inset + (width - height)*on;
				g.fill(new Ellipse2D.Float(pos, inset, height - inset*2, height - inset*2));
			} finally { g.dispose(); }
		}
	}

	/** Flat tools use a local rollover, leaving the shared inspector surface visible. */
	private static final class PanelAction extends JButton {
		private static final long serialVersionUID = 1L;
		private final Symbol symbol;
		PanelAction(String name, Symbol symbol) {
			super(name);
			this.symbol = symbol;
			setContentAreaFilled(false); setOpaque(false); setBorderPainted(false);
			setRolloverEnabled(true);
			setMargin(new Insets(0, 0, 0, 0));
			setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		}
		@Override protected void paintComponent(Graphics graphics) {
			if (!modern()) {
				super.paintComponent(graphics);
				return;
			}
			Graphics2D g = (Graphics2D)graphics.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
				boolean quick = symbol != Symbol.LAYOUT && symbol != Symbol.SETTINGS;
				float hover = StudioMotion.value(this, "over", getModel().isRollover() && isEnabled() ? 1 : 0, 138);
				float down = StudioMotion.value(this, "down", getModel().isArmed() && getModel().isPressed() ? 1 : 0, 90);
				int width = getWidth(), height = getHeight();
				Color ink = tone("Eyeotcco.text", getForeground());
				Color muted = tone("Eyeotcco.muted", ink);
				if (hover > .01f || down > .01f) {
					int arc = Math.round(14*getFont().getSize2D()/12f);
					g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), Math.round(14*hover + 15*down)));
					int side = quick ? Math.max(0, (width - getPreferredSize().width)/2) : 0;
					g.fillRoundRect(side, 0, width - side*2, height, arc, arc);
				}
				var icon = getIcon();
				int iw = icon == null ? 0 : icon.getIconWidth();
				int gap = icon == null || getText().isEmpty() ? 0 : getIconTextGap();
				g.setFont(getFont());
				var fm = g.getFontMetrics();
				int tw = fm.stringWidth(getText());
				int x = (width - iw - (quick ? 0 : gap + tw))/2;
				int lineHeight = fm.getAscent() + fm.getDescent();
				int y = (height - iw - (quick ? gap + lineHeight : 0))/2;
				if (icon != null) {
					Graphics2D iconLayer = (Graphics2D)g.create();
					try {
						float zoom = 1f - down*.07f;
						iconLayer.translate(x + iw*.5, y + iw*.5 + down - (quick ? hover : 0));
						iconLayer.scale(zoom, zoom);
						iconLayer.translate(-iw*.5, -iw*.5);
						icon.paintIcon(this, iconLayer, 0, 0);
					} finally { iconLayer.dispose(); }
				}
				g.setColor(quick ? ink : mix(muted, ink, hover));
				int textX = quick ? (width - tw)/2 : x + iw + gap;
				int baseline = (quick ? y + iw + gap : (height - lineHeight)/2) + fm.getAscent();
				g.drawString(getText(), textX, baseline + Math.round(down));
			} finally { g.dispose(); }
		}
	}

	/** Draw in logical units, using the current theme even after an in-place look-and-feel change. */
	private record PanelIcon(Symbol symbol, int size) implements Icon {
		@Override public int getIconWidth() { return size; }
		@Override public int getIconHeight() { return size; }
		@Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
			Graphics2D g = (Graphics2D)graphics.create();
			try {
				g.translate(x, y);
				g.scale(size / 16.0, size / 16.0);
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
				g.setStroke(new BasicStroke(1.25f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				Color ink = tone("Eyeotcco.text", c.getForeground());
				g.setColor(switch (symbol) {
					case MUTED -> tone("Eyeotcco.error", ink);
					case SETTINGS, LAYOUT -> tone("Eyeotcco.muted", ink);
					default -> ink;
				});
				switch (symbol) {
				case CHORD -> {
					// Three keys, black accidentals and a continuous keyboard frame.
					g.drawRoundRect(1, 2, 14, 12, 4, 4);
					g.drawLine(6, 9, 6, 14);
					g.drawLine(10, 9, 10, 14);
					g.fillRoundRect(5, 2, 2, 8, 1, 1);
					g.fillRoundRect(9, 2, 2, 8, 1, 1);
				}
				case TEMPO -> {
					var line = new Path2D.Float();
					line.moveTo(1, 12); line.lineTo(5, 12); line.lineTo(11, 4); line.lineTo(15, 4);
					g.draw(line);
					g.fillOval(3, 10, 4, 4);
					g.fillOval(9, 2, 4, 4);
				}
				case SWING -> {
					var beam = new Path2D.Float();
					beam.moveTo(6, 12); beam.lineTo(6, 4); beam.lineTo(14, 2); beam.lineTo(14, 10);
					g.draw(beam);
					g.drawLine(6, 6, 14, 4);
					g.fill(new Ellipse2D.Float(1f, 10.5f, 5.6f, 4f));
					g.fill(new Ellipse2D.Float(9f, 8.5f, 5.6f, 4f));
				}
				case LAYOUT -> {
					g.drawRoundRect(1, 2, 14, 12, 3, 3);
					g.drawLine(2, 7, 14, 7);
					g.drawLine(6, 7, 6, 13);
				}
				case SETTINGS -> {
					g.drawLine(1, 5, 6, 5); g.drawLine(11, 5, 15, 5); g.drawOval(6, 3, 4, 4);
					g.drawLine(1, 11, 3, 11); g.drawLine(8, 11, 15, 11); g.drawOval(3, 9, 4, 4);
				}
				case SOLO -> {
					g.drawArc(1, 2, 14, 14, 0, 180);
					g.drawRoundRect(1, 8, 4, 6, 2, 2);
					g.drawRoundRect(11, 8, 4, 6, 2, 2);
				}
				case ALL -> {
					g.drawLine(2, 6, 2, 10);
					g.drawLine(5, 3, 5, 13);
					g.drawLine(8, 5, 8, 11);
					g.drawLine(11, 2, 11, 14);
					g.drawLine(14, 6, 14, 10);
				}
				case SPEAKER, MUTED -> {
					var cone = new Path2D.Float();
					cone.moveTo(1, 6); cone.lineTo(4, 6); cone.lineTo(8, 2.5f);
					cone.lineTo(8, 13.5f); cone.lineTo(4, 10); cone.lineTo(1, 10); cone.closePath();
					g.draw(cone);
					if (symbol == Symbol.SPEAKER) {
						g.drawArc(5, 4, 7, 8, -42, 84);
						g.drawArc(2, 1, 13, 14, -42, 84);
					} else {
						g.drawLine(11, 6, 15, 10);
						g.drawLine(11, 10, 15, 6);
					}
				}
				}
			} finally { g.dispose(); }
		}
	}

	private void runQuickAction(int action) {
		if (!(mmlManager instanceof MMLSeqView seq)) return;
		var sequencer = MabiDLS.getInstance().getSequencer();
		if (sequencer != null && sequencer.isRunning()) return;
		var window = SwingUtilities.getWindowAncestor(this);
		Frame owner = window instanceof Frame frame ? frame : null;
		switch (action) {
		case 0 -> ChordDialog.show(owner, seq);
		case 1 -> TempoAutomationDialog.show(owner, seq, seq.getEditSequencePosition());
		case 2 -> SwingDialog.show(owner, seq, 0, 0);
		}
	}

	@Override public void updateUI() {
		super.updateUI();
		// The instrument and MML panels that are not in the current layout are
		// outside Swing's normal UI traversal. Update them before they return.
		if (compactScroll == null) return;
		for (var pane : new Component[]{northPanel, compactScroll, compactInstruments, partStrip, mmlTextPanel}) {
			if (pane.getParent()==null) SwingUtilities.updateComponentTreeUI(pane);
		}
	}

	// The frame traversal already refreshed every attached tab. Update retired
	// tabs only if they are reused, rather than repainting a previous score.
	private boolean themePending;

	static void refreshDetachedThemes() {
		for (var view : instanceList.values()) {
			if (view.getParent() == null) view.themePending = true;
		}
	}

	/** Recalculate each tab container once, after all of its tracks are ready. */
	public static void refreshLayoutPreferences() {
		var sequences = new java.util.LinkedHashSet<MMLSeqView>();
		for (var view : instanceList.values()) {
			if (view.getParent() == null) SwingUtilities.updateComponentTreeUI(view);
			view.themePending = false;
			view.applyLayoutPreferences();
			if (view.mmlManager instanceof MMLSeqView seq) sequences.add(seq);
		}
		sequences.forEach(MMLSeqView::refreshTrackPanelLayout);
	}

	private void changePcEditing() {
		var dls = MabiDLS.getInstance();
		if (mmlManager == null || !dls.setPcEditing(pcEditing.isSelected(), mmlManager.getMMLScore())) {
			pcEditing.setSelected(MabiIccoProperties.getInstance().pcMabinogiEditing.get());
			return;
		}
		refreshSoundProfiles();
		if (mmlManager instanceof MMLSeqView seq) seq.refreshCurrentInstrumentView();
	}

	public static void refreshSoundProfiles() {
		instanceList.values().forEach(MMLTrackView::refreshEditorInstruments);
	}

	/** Rebuild menus without assigning instruments or changing any existing score data. */
	private void refreshEditorInstruments() {
		var dls = MabiDLS.getInstance();
		boolean previous = disableAction;
		disableAction = true;
		try {
			InstClass main = (InstClass)comboBox.getSelectedItem();
			InstClass song = (InstClass)songComboBox.getSelectedItem();
			if (mmlManager != null && trackIndex < mmlManager.getMMLScore().getTrackCount()) {
				MMLTrack track = mmlManager.getMMLScore().getTrack(trackIndex);
				InstClass current = dls.getInstByProgram(track.getProgram());
				if (current != null) main = current;
				current = dls.getInstByProgram(track.getSongProgram());
				if (current != null) song = current;
			}
			comboBox.setModel(new DefaultComboBoxModel<>(dls.getEditorInstByInstType(InstType.MAIN_INST_LIST)));
			songComboBox.setModel(new DefaultComboBoxModel<>(dls.getEditorInstByInstType(InstType.SUB_INST_LIST)));
			songComboBox.addItem(noUseSongEx);
			songComboBox.addItem(excludeSongPart);
			// ComboBox's own setSelectedItem rejects an item outside a noneditable menu.
			comboBox.getModel().setSelectedItem(main);
			songComboBox.getModel().setSelectedItem(song);
			refreshPcEditingControl();
			if (main != null && song != null) updatePartButtonStatus();
		} finally { disableAction = previous; }
		repaint();
	}

	private void refreshPcEditingControl() {
		pcEditing.setSelected(MabiIccoProperties.getInstance().pcMabinogiEditing.get());
		boolean available = MabiDLS.getInstance().isPcSoundAvailable();
		pcEditing.setEnabled(available);
		pcEditing.setToolTipText(available
				? text("Spirit instruments for PC scores. Turning this off restores the selected mobile pack. Existing score instruments are preserved.",
						"PC 악보에 스피릿 음원팩을 사용합니다. 해제하면 선택한 모바일 음원팩으로 돌아갑니다. 기존 악보의 악기 지정은 유지됩니다.",
						"PC楽譜にSpirit音源を使用。解除すると選択したモバイル音源に戻ります。既存楽譜の楽器指定は保持されます。")
				: text("Spirit soundpack is unavailable. Extract the entire build including the soundpack folder.",
						"스피릿 음원팩을 찾을 수 없습니다. soundpack 폴더를 포함해 빌드 전체를 압축 해제해 주세요.",
						"Spirit音源がありません。soundpackフォルダを含むビルド全体を展開してください。"));
	}

	private void applyLayoutPreferences() {
		var prefs = MabiIccoProperties.getInstance();
		boolean newStyle = modern();
		compactMode = prefs.compactTrackPanel.get();
		if (modernLayout == null || modernLayout != newStyle) {
			configurePanelStyle(newStyle);
			modernLayout = newStyle;
		}
		remove(mmlTextPanel); remove(northPanel); remove(compactScroll);
		compactContent.remove(northPanel);
		trackComposeLabel.setVisible(!compactMode);
		northRPanel.setVisible(!compactMode);
		toolBar.setOpaque(!compactMode);

		layoutToggle.setToolTipText(compactMode ? text("Switch to classic MML rows", "기존 MML 목록으로 전환합니다", "従来のMML一覧に切り替えます")
				: text("Switch to compact layout", "간결한 화면으로 전환합니다", "コンパクト表示に切り替えます"));
		layoutToggle.getAccessibleContext().setAccessibleName(layoutToggle.getToolTipText());
		int scale = compactMode ? prefs.trackPanelScale.get() : 100;
		float unit = scale/100f;
		if (newStyle) styleModern(unit);
		else styleClassic(unit);
		refreshPcEditingControl();
		for (PartSummaryCard card : summaryCards) card.setDisplaySize(prefs.trackCardWidth.get(), prefs.trackCardHeight.get(), prefs.trackPanelScale.get());
		if (newStyle && compactMode) {
			placeInstrumentColumn(unit);
			reserveTabSpace(false);
		} else {
			northLPanel.add(comboBox);
			northLPanel.add(songComboBox);
			northPanel.add(toolBar, BorderLayout.CENTER);
			toolBar.add(trackIndexLabel);
		}
		if (compactMode) {
			if (!newStyle) compactContent.add(northPanel, BorderLayout.NORTH);
			compactCards.setVisible(partsVisible);
			add(compactScroll, BorderLayout.CENTER);
		} else {
			add(northPanel, BorderLayout.NORTH);
			if (partsVisible) add(mmlTextPanel, BorderLayout.CENTER);
		}
		if (mmlManager != null) updateTrackPosition();
		// Keep the mode switch at the right of the part area, outside the scrolling content.
		updateLayoutDock();
		add(layoutDock, BorderLayout.EAST);
		syncSummarySelection();
		invalidateMobileCounts();
		partStrip.invalidate(); compactCards.invalidate(); compactContent.invalidate(); northPanel.invalidate(); invalidate();
		revalidate(); repaint();
	}

	/** Reparent existing controls; keep their models, listeners, instrument and part selection. */
	private void configurePanelStyle(boolean newStyle) {
		compactCards.removeAll();
		partStrip.removeAll();
		if (newStyle) {
			compactContent.add(compactInstruments, BorderLayout.WEST);
			compactCards.add(partStrip);
			for (var card : summaryCards) partStrip.add(card);
		} else {
			compactContent.remove(compactInstruments);
			compactCards.setBorder(BorderFactory.createEmptyBorder(2, 8, 7, 8));
			for (int i=0; i<summaryCards.length; i++) {
				compactCards.add(summaryCards[i]);
				compactCards.add(i==3 ? songGap : Box.createHorizontalStrut(8));
			}
		}
		compactScroll.getHorizontalScrollBar().setPreferredSize(new Dimension(48, newStyle ? 8 : 10));
		for (int i=0; i<quickActions.length; i++) {
			if (!newStyle && i>0) compactCards.add(Box.createHorizontalStrut(8));
			compactCards.add(quickActions[i]);
		}
		if (!newStyle) compactCards.add(Box.createHorizontalGlue());
		for (var b : new JButton[]{quickActions[0], quickActions[1], quickActions[2], panelSettings, layoutToggle}) {
			b.setContentAreaFilled(!newStyle);
			b.setBorderPainted(!newStyle);
			b.setOpaque(false);
			b.putClientProperty("FlatLaf.style", newStyle ? null : "arc: 8");
			if (!newStyle) b.setIcon(null);
		}
		for (var picker : new JComboBox<?>[]{comboBox, songComboBox}) {
			if (newStyle) MainFrame.stylePicker(picker);
			else {
				picker.putClientProperty("FlatLaf.style", null);
				picker.setCursor(null);
			}
		}
		panelSettings.setText(newStyle ? "" : text("Panel settings", "패널 설정", "パネル設定"));
		pcEditing.setText(newStyle ? text("PC score editing", "PC 악보 편집", "PC版楽譜編集")
				: pcEditing.getAccessibleContext().getAccessibleName());
		pcEditing.setHorizontalAlignment(newStyle ? JCheckBox.CENTER : JCheckBox.LEADING);
		pcEditing.setMargin(newStyle ? new Insets(0,0,0,0) : UIManager.getInsets("CheckBox.margin"));
		pcEditing.setBorder(newStyle ? BorderFactory.createEmptyBorder() : UIManager.getBorder("CheckBox.border"));
		layoutDock.removeAll();
		var dock = new GridBagConstraints();
		dock.gridx = dock.gridy = 0;
		dock.gridwidth = newStyle ? 2 : 1;
		dock.fill = GridBagConstraints.HORIZONTAL;
		layoutDock.add(pcEditing, dock);
		dock.gridy = 1; dock.gridwidth = 1;
		dock.insets = new Insets(4, 0, 0, 0);
		layoutDock.add(layoutToggle, dock);
		if (newStyle) dock.gridx = 1;
		else dock.gridy = 2;
		layoutDock.add(panelSettings, dock);
	}

	private void styleModern(float unit) {
		((FlowLayout)northLPanel.getLayout()).setVgap(5);
		((FlowLayout)northRPanel.getLayout()).setVgap(5);
		layoutToggle.setText(compactMode ? text("MML rows", "MML 목록", "MML一覧")
				: text("Compact", "간결한 화면", "コンパクト"));
		pcEditing.setFont(UIManager.getFont("CheckBox.font").deriveFont(12f*unit));
		var sourceSwitch = new SourceSwitch(Math.round(16*unit));
		pcEditing.setIcon(sourceSwitch); pcEditing.setDisabledIcon(sourceSwitch); pcEditing.setDisabledSelectedIcon(sourceSwitch);
		pcEditing.setIconTextGap(Math.round(8*unit));
		pcEditing.setPreferredSize(null);
		pcEditing.setPreferredSize(new Dimension(pcEditing.getPreferredSize().width + Math.round(10*unit), Math.round(26*unit)));
		Font dockFont = UIManager.getFont("Button.font").deriveFont(Font.PLAIN, 12f*unit);
		layoutToggle.setFont(dockFont);
		int dockIconSize = Math.round(16*unit);
		layoutToggle.setIcon(new PanelIcon(Symbol.LAYOUT, dockIconSize));
		layoutToggle.setIconTextGap(Math.round(6*unit));
		int toggleWidth = layoutToggle.getFontMetrics(dockFont).stringWidth(layoutToggle.getText())
				+ dockIconSize + layoutToggle.getIconTextGap() + Math.round(14*unit);
		layoutToggle.setPreferredSize(new Dimension(toggleWidth, Math.round(28*unit)));
		for (Component component : new Component[]{comboBox, songComboBox, muteButton, soloButton, allButton, trackIndexLabel}) {
			originalHeaderFonts.putIfAbsent(component, component.getFont());
			originalHeaderSizes.putIfAbsent(component, component.getPreferredSize());
			Font font = originalHeaderFonts.get(component);
			component.setFont(compactMode ? font.deriveFont(Font.PLAIN, 12f*unit) : font);
			if (component == trackIndexLabel) continue;
			Dimension size = originalHeaderSizes.get(component);
			if (compactMode) {
				int width = component instanceof JComboBox<?> ? 174 : 30;
				size = new Dimension(Math.round(width*unit), Math.round(28*unit));
			}
			component.setPreferredSize(size);
			component.setMinimumSize(compactMode ? size : null);
			component.setMaximumSize(compactMode ? size : null);
		}
		int iconSize = Math.round(16 * unit);
		boolean wasMuted = muteButton.getIcon() == muted;
		muted = new PanelIcon(Symbol.MUTED, iconSize);
		speaker = new PanelIcon(Symbol.SPEAKER, iconSize);
		muteButton.setIcon(wasMuted ? muted : speaker);
		soloButton.setIcon(new PanelIcon(Symbol.SOLO, iconSize));
		allButton.setIcon(new PanelIcon(Symbol.ALL, iconSize));
		panelSettings.setFont(dockFont);
		panelSettings.setIcon(new PanelIcon(Symbol.SETTINGS, dockIconSize));
		panelSettings.setPreferredSize(new Dimension(Math.round(30*unit), Math.round(28*unit)));
		int actionIconSize = Math.round(20*unit);
		for (int i = 0; i < quickActions.length; i++) {
			JButton button = quickActions[i];
			button.setText(quickLabels[i]);
			button.setIcon(new PanelIcon(QUICK_SYMBOLS[i], actionIconSize));
			button.setIconTextGap(Math.round(5*unit));
			button.setFont(dockFont);
			int width = button.getFontMetrics(dockFont).stringWidth(button.getText()) + Math.round(22*unit);
			Dimension size = new Dimension(Math.max(Math.round(78*unit), width), Math.round(58*unit));
			button.setPreferredSize(size);
			button.setMinimumSize(new Dimension(width - Math.round(15*unit), size.height));
			button.setMaximumSize(new Dimension(Short.MAX_VALUE, size.height));
		}
	}

	private void placeInstrumentColumn(float unit) {
		// Keep both pickers in the same 202-point column as the track list at normal scale.
		var c = new GridBagConstraints();
		c.gridx = c.gridy = 0;
		int space = Math.round(14*unit), gap = Math.round(4*unit);
		c.insets = new Insets(0, space, gap, space);
		compactInstruments.add(comboBox, c);
		c.gridy = 1;
		c.insets = new Insets(gap, space, 0, space);
		compactInstruments.add(songComboBox, c);
		c.gridx = 1;
		c.insets = new Insets(gap, 0, 0, space);
		compactInstruments.add(toolBar, c);
		c.gridy = 0;
		c.insets = new Insets(0, 0, gap, space);
		compactInstruments.add(trackIndexLabel, c);
	}

	private void styleClassic(float unit) {
		((FlowLayout)northLPanel.getLayout()).setVgap(compactMode ? 1 : 5);
		((FlowLayout)northRPanel.getLayout()).setVgap(compactMode ? 1 : 5);
		// Distinguish the panel-only switch from the window-wide visual style command.
		layoutToggle.setText(compactMode ? text("Show MML rows", "MML 목록으로 전환", "MML一覧に切り替え")
				: text("Switch to compact layout", "간결한 구성으로 전환", "コンパクト構成に切り替え"));
		pcEditing.setFont(UIManager.getFont("CheckBox.font").deriveFont(11f * unit));
		pcEditing.setIcon(null); pcEditing.setDisabledIcon(null); pcEditing.setDisabledSelectedIcon(null);
		pcEditing.setIconTextGap(4);
		pcEditing.setPreferredSize(null);
		layoutToggle.setFont(UIManager.getFont("Button.font").deriveFont(12f * unit));
		int dockWidth = Math.max(Math.round(156 * unit), layoutToggle.getFontMetrics(layoutToggle.getFont()).stringWidth(layoutToggle.getText()) + 24);
		layoutToggle.setPreferredSize(new Dimension(dockWidth, Math.round(28 * unit)));
		panelSettings.setFont(UIManager.getFont("Button.font").deriveFont(11f * unit));
		panelSettings.setPreferredSize(new Dimension(dockWidth, Math.round(26 * unit)));
		boolean wasMuted = muteButton.getIcon() == muted;
		muted = AppResource.getImageIcon(AppResource.appText("mmltrack.mute.on.icon"));
		speaker = AppResource.getImageIcon(AppResource.appText("mmltrack.mute.off.icon"));
		muteButton.setIcon(wasMuted ? muted : speaker);
		soloButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.solo.icon")));
		allButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.all.icon")));
		for (Component c : new Component[]{comboBox, songComboBox, muteButton, soloButton, allButton, trackIndexLabel}) {
			originalHeaderFonts.putIfAbsent(c, c.getFont());
			originalHeaderSizes.putIfAbsent(c, c.getPreferredSize());
			Font f = originalHeaderFonts.get(c);
			c.setFont(f.deriveFont(f.getSize2D() * unit));
			if (c == trackIndexLabel) continue;
			Dimension size = originalHeaderSizes.get(c);
			int height = size.height;
			if (compactMode && c instanceof JComboBox<?> && !(UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf))
				height = Math.max(26, height);
			c.setPreferredSize(new Dimension(Math.round(size.width * unit), Math.round(height * unit)));
			c.setMinimumSize(null);
			c.setMaximumSize(null);
		}
		for (JButton button : quickActions) {
			button.setText(button.getToolTipText());
			button.setFont(UIManager.getFont("Button.font").deriveFont(12f * unit));
			int width = button.getFontMetrics(button.getFont()).stringWidth(button.getText()) + Math.round(28 * unit);
			Dimension size = new Dimension(Math.max(Math.round(124 * unit), width), Math.round(48 * unit));
			button.setPreferredSize(size); button.setMinimumSize(size); button.setMaximumSize(size);
		}
	}

	@Override protected void paintChildren(Graphics g) {
		super.paintChildren(g);
		if (!modern()) return;
		g.setColor(tone("Eyeotcco.divider", getBackground().darker()));
		g.fillRect(0, 0, getWidth(), 1);
	}

	// Share the vertical margin with the horizontal tabs when the sidebar folds away.
	void reserveTabSpace(boolean horizontalTabs) {
		if (!compactMode || !modern()) return;
		float scale = MabiIccoProperties.getInstance().trackPanelScale.get()/100f;
		int total = Math.max(4, 2*Math.round(19*scale) - (horizontalTabs ? TrackTabbedPane.STRIP_HEIGHT : 0));
		int left = Math.round(20*scale);
		Insets current = compactCards.getInsets();
		if (current.top+current.bottom == total && current.left == left) return;
		compactCards.setBorder(new InspectorDivider(total/2, left, total - total/2, 0));
		compactContent.invalidate();
		compactScroll.invalidate();
		invalidate();
	}

	private static final class InspectorDivider extends javax.swing.border.EmptyBorder {
		private static final long serialVersionUID = 1L;
		InspectorDivider(int top, int left, int bottom, int right) {
			super(top, left, bottom, right);
		}
		@Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
			g.setColor(tone("Eyeotcco.divider", c.getBackground().darker()));
			g.fillRect(x, y + h/5, 1, h - 2*(h/5));
		}
	}

	private void updateLayoutDock() {
		panelSettings.setVisible(compactMode && partsVisible);
		if (!modern()) {
			layoutDock.setBorder(BorderFactory.createEmptyBorder(0, 6, partsVisible ? compactMode ? 12 : 5 : 0, 8));
			return;
		}
		int margin = compactMode ? Math.round(16 * MabiIccoProperties.getInstance().trackPanelScale.get()/100f) : 10;
		layoutDock.setBorder(new InspectorDivider(0, margin, 0, margin));
	}

	private void syncSummarySelection() {
		for (int i = 0; i < summaryCards.length; i++) {
			if (summaryCards[i] != null) {
				summaryCards[i].setSelected(partButton[i].isSelected());
				summaryCards[i].setEnabled(partButton[i].isEnabled());
			}
		}
		if (summaryCards[3] != null) {
			boolean showSong = partButton[3].isEnabled() || !mmlText[3].getText().isEmpty();
			songGap.setVisible(showSong);
			if (summaryCards[3].isVisible() != showSong) {
				summaryCards[3].setVisible(showSong);
				partStrip.invalidate();
				compactCards.invalidate();
			}
			partStrip.repaint();
		}
	}

	private void invalidateMobileCounts() {
		countGeneration++;
		countDelay.stop();
		for (int i = 0; i < 3; i++) {
			summaryCards[i].pending();
			summaryCards[i].setToolTipText(COUNT_SCOPE);
		}
		if (compactMode && isShowing() && mmlManager != null) countDelay.restart();
	}

	private void requestMobileCounts() {
		if (!compactMode || !isShowing() || mmlManager == null) return;
		final long generation = countGeneration;
		MobilePartCountService.request(mmlManager.getMMLScore(), trackIndex, result -> {
			if (generation != countGeneration || !compactMode || !isShowing()) return;
			int[] counts = result.counts();
			for (int i = 0; i < 3; i++) {
				if (result.error() == null) summaryCards[i].count(counts[i]);
				else { summaryCards[i].failure(); summaryCards[i].setToolTipText(COUNT_SCOPE + " · " + result.error()); }
			}
		});
	}

	private GridBagConstraints createGridBag(int x, int y, boolean fill) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.insets = new Insets(0, 0, 5, 5);
		gbc.gridx = x;
		gbc.gridy = y;
		if (fill) {
			gbc.fill = GridBagConstraints.HORIZONTAL;
		}
		return gbc;
	}

	/**
	 * マウスクリックで関連するボタンを選択状態にする.
	 */
	private static class ButtonCombAdapter extends MouseAdapter {
		private final JToggleButton button;
		private ButtonCombAdapter(JToggleButton b) {
			button = b;
		}

		@Override
		public void mousePressed(MouseEvent e) {
			if (button.isEnabled()) {
				button.setSelected(true);
				Arrays.asList(button.getActionListeners()).forEach(t -> t.actionPerformed(null));
			}
		}

		@Override
		public void mouseClicked(MouseEvent e) {
			int clickCount = e.getClickCount();
			if (clickCount == 2) {
				ActionDispatcher.getInstance().doAction(this, ActionDispatcher.MML_TEXT_EDIT);
			}
		}
	}

	/**
	 * インデックス指定で MMLTrackViewを生成.
	 * @param trackIndex TrackTabIconを各ボタンに設定するためのIndex値.
	 * @param actionListener
	 */
	private MMLTrackView(int trackIndex, ActionListener actionListener) {
		this();
		this.trackIndex = trackIndex;

		muteButton.setFocusable(false);
		muteButton.setIcon(speaker);
		muteButton.setToolTipText(AppResource.appText("mmltrack.mute"));
		toolBar.add(muteButton);
		soloButton.setFocusable(false);
		soloButton.setIcon(new PanelIcon(Symbol.SOLO, 16));
		soloButton.setToolTipText(AppResource.appText("mmltrack.solo"));
		toolBar.add(soloButton);
		allButton.setFocusable(false);
		allButton.setIcon(new PanelIcon(Symbol.ALL, 16));
		allButton.setToolTipText(AppResource.appText("mmltrack.all"));
		toolBar.add(allButton);
		toolBar.add(trackIndexLabel);

		for (JToggleButton button : partButton) {
			button.addActionListener(actionListener);
		}
		muteButton.addActionListener(this);
		soloButton.addActionListener(this);
		allButton.addActionListener(this);
		applyLayoutPreferences();
	}

	private static final Map<Integer, MMLTrackView> instanceList = new HashMap<>();
	public static MMLTrackView getInstance(int trackIndex, ActionListener actionListener, IMMLManager mmlManager) {
		MMLTrackView view;
		if (instanceList.containsKey(trackIndex)) {
			view = instanceList.get(trackIndex);
			if (view.themePending) {
				SwingUtilities.updateComponentTreeUI(view);
				view.themePending = false;
			}
		} else {
			view = new MMLTrackView(trackIndex, actionListener);
			instanceList.put(trackIndex, view);
		}
		view.mmlManager = mmlManager;
		view.updateTrack();
		view.updateMuteButton();
		view.setSelectMMLPartOfIndex(0);
		view.updatePartButtonStatus();
		return view;
	}

	public void updateMuteButton() {
		muteButton.setEnabled(true);
		soloButton.setEnabled(true);
		allButton.setEnabled(true);
		muteButton.setIcon(MabiDLS.getInstance().getMute(trackIndex) ? muted : speaker);
	}

	/**
	 * 選択中のMMLパートのindex値を返します.
	 * @return 選択中のindex
	 */
	public int getSelectedMMLPartIndex() {
		for (int i = 0; i < MMLPART_NAME.length; i++) {
			if (partButton[i].isSelected()) {
				return i;
			}
		}

		return 0;
	}

	/**
	 * 指定されたIndexのMMLパートを選択します.
	 * @param index
	 */
	public void setSelectMMLPartOfIndex(int index) {
		for (JToggleButton button : partButton) {
			button.setSelected(false);
		}

		partButton[index].setSelected(true);
	}

	public void updateTrack() {
		MMLTrack mmlTrack = mmlManager.getMMLScore().getTrack(trackIndex);
		String[] mml = mmlTrack.getMabiMMLArray();
		for (int i = 0, len = mmlText.length; i < len; i++) {
			if (i < mml.length) {
				mmlText[i].setText(mml[i]);
			} else {
				mmlText[i].setText("");
			}
		}

		setInstProgram(mmlTrack);
		updateRankFormat(mmlTrack);
		syncSummarySelection();
		invalidateMobileCounts();
	}

	private void updateRankFormat(MMLTrack mmlTrack) {
		trackComposeLabel.setText(mmlTrack.mmlRankFormat());
		updateTrackPosition();
	}

	private void updateTrackPosition() {
		if (!modern()) {
			trackIndexLabel.setText("   " + (trackIndex+1) + "/" + mmlManager.getMMLScore().getTrackCount());
			return;
		}
		String label = compactMode ? text("Track ", "트랙 ", "トラック ") : "   ";
		trackIndexLabel.setText(label + (trackIndex + 1) + " / " + mmlManager.getMMLScore().getTrackCount());
	}

	private InstClass convertInstBySongProgram(InstClass inst, int songProgram) {
		InstClass songInst = MabiDLS.getInstance().getInstByProgram(songProgram);
		if (songInst != null) {
			return songInst;
		}

		if ( (songProgram == excludeSongPart.getProgram()) && (inst.getType() != InstType.VOICE) ) {
			return excludeSongPart;
		}
		return noUseSongEx;
	}

	private void setInstProgram(MMLTrack track) {
		int program = track.getProgram();
		int songProgram = track.getSongProgram();

		disableAction = true;
		InstClass inst = MabiDLS.getInstance().getInstByProgram(program);
		if (inst != null && inst.isMissingPreview()) {
			// The selected entry preserves the score without adding an unplayable preset to the menu.
			comboBox.getModel().setSelectedItem(inst);
		} else if (inst != null) {
			comboBox.getModel().setSelectedItem(inst);
		} else {
			comboBox.setSelectedIndex(0);
			program = ((InstClass) comboBox.getSelectedItem()).getProgram();
			track.setProgram(program);
		}

		InstClass songInst = convertInstBySongProgram(inst, songProgram);
		if (songInst.isMissingPreview()) {
			songComboBox.getModel().setSelectedItem(songInst);
		} else {
			songComboBox.getModel().setSelectedItem(songInst);
		}
		track.setSongProgram(songInst.getProgram());
		disableAction = false;

		updateProgramChangeStatus();
	}

	/**
	 * 楽器選択
	 *  N: melody, chord1, chord2
	 *  D: melody
	 *  V: songEX, songComboBoxは選択不可
	 * songEX
	 *  V: songEX
	 */
	private void updateProgramChangeStatus() {
		InstClass inst = (InstClass) comboBox.getSelectedItem();
		MMLTrack track = mmlManager.getMMLScore().getTrack(trackIndex);

		songComboBox.setVisible(inst.getType() != InstType.VOICE);

		updatePartButtonStatus();

		InstClass songInst = ((InstClass) songComboBox.getSelectedItem());
		int program = inst.getProgram();
		int songProgram = convertInstBySongProgram(inst, songInst.getProgram()).getProgram();
		if ( (track.getProgram() == program) && (track.getSongProgram() == songProgram) ) {
			return;
		}

		mmlManager.updateActiveTrackProgram(trackIndex, program, songProgram);
		updateRankFormat(track);
		invalidateMobileCounts();
	}

	private void updatePartButtonStatus() {
		InstClass inst = (InstClass) comboBox.getSelectedItem();
		InstClass songInst = ((InstClass) songComboBox.getSelectedItem());

		// 選択された楽器にあわせて、MMLパートの有効/無効化を行う.
		boolean[] instEnable = inst.getType().getEnablePart();
		boolean[] songExEnable = songInst.getType().getEnablePart();
		int iconIndex = 0;
		for (int i = 0; i < partButton.length; i++) {
			boolean b = (instEnable[i] || songExEnable[i]);
			partButton[i].setEnabled(b);
			mmlText[i].setEnabled(b);
			partButton[i].setIcon(
					(b)
					? PartButtonIcon.getInstance(iconIndex++, trackIndex) :
						PartButtonIcon.getDefautIcon() );
		}

		if (!partButton[getSelectedMMLPartIndex()].isEnabled()) {
			partButton[getSelectedMMLPartIndex()].setSelected(false);
			for (JToggleButton button : partButton) {
				if (button.isEnabled()) {
					button.setSelected(true);
				}
			}
		}
		syncSummarySelection();
	}

	public void switchMMLPart(boolean toNext) {
		int part = getSelectedMMLPartIndex();
		int step = toNext ? 1 : -1;
		for (int i = 0; i < partButton.length; i++) {
			part = Math.floorMod(part + step, partButton.length);
			if (!partButton[part].isEnabled()) continue;
			partButton[part].setSelected(true);
			var card = summaryCards[part];
			if (compactMode && partsVisible && card.isVisible()) {
				card.scrollRectToVisible(new java.awt.Rectangle(0, 0, card.getWidth(), card.getHeight()));
			}
			return;
		}
	}

	@Override
	public void actionPerformed(ActionEvent e) {
		if (disableAction) {
			return;
		}
		Object source = e.getSource();
		if (source instanceof JComboBox<?>) {
			updateProgramChangeStatus();
		} else {
			var dls = MabiDLS.getInstance();
			if (source == muteButton) dls.toggleMute(trackIndex);
			else if (source == soloButton) dls.solo(trackIndex);
			else if (source == allButton) dls.all();
			else return;
			updateMuteButton();
			if (mmlManager instanceof MMLSeqView seq) seq.refreshRail();
		}
	}

	JComboBox<InstClass> getComboBox() {
		return comboBox;
	}

	JComboBox<InstClass> getSongComboBox() {
		return songComboBox;
	}

	String getRankText() {
		return trackComposeLabel.getText();
	}
}
