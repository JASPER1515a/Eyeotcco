/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.Box;
import javax.swing.BoxLayout;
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
	private final JButton muteButton = new JButton("");;
	private final JButton soloButton = new JButton("");;
	private final JButton allButton = new JButton("");;
	private final JLabel trackIndexLabel = new JLabel();

	private IMMLManager mmlManager;

	private final InstClass noUseSongEx = new InstClass(AppResource.appText("instrument.nouse_chorus")+",0", MMLTrack.NO_CHORUS, MMLTrack.NO_CHORUS, null);
	private final InstClass excludeSongPart = new InstClass(AppResource.appText("instrument.excludeSongPart")+",0", MMLTrack.EXCLUDE_SONG, MMLTrack.EXCLUDE_SONG, null);
	private int trackIndex;
	private boolean disableAction = false;

	private final JPanel mmlTextPanel = new JPanel();
	private final JPanel northPanel = new JPanel(new BorderLayout());
	private final JPanel northLPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
	private final JPanel northRPanel = new JPanel();
	private final JPanel compactContent = new JPanel(new BorderLayout());
	private final JPanel compactCards = new JPanel();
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
	private final JButton panelSettings = new JButton(text("Panel settings", "패널 설정", "パネル設定"));
	private final JPanel layoutDock = new JPanel(new GridBagLayout());
	private final JButton layoutToggle = new JButton();
	private final JCheckBox pcEditing = new JCheckBox(text("Edit PC Mabinogi scores", "PC판 마비노기 악보 편집", "PC版マビノギの楽譜を編集"));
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

		comboBox = new JComboBox<>( MabiDLS.getInstance().getEditorInstByInstType(InstType.MAIN_INST_LIST) );
		songComboBox = new JComboBox<>( MabiDLS.getInstance().getEditorInstByInstType(InstType.SUB_INST_LIST) );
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
		compactCards.setBorder(BorderFactory.createEmptyBorder(2, 8, 7, 8));
		compactScroll.setBorder(BorderFactory.createEmptyBorder());
		compactScroll.setName("eyeotcco.trackPanel.scroll");
		compactScroll.setMinimumSize(new Dimension(0, 0));
		compactScroll.getHorizontalScrollBar().setUnitIncrement(32);
		compactScroll.getHorizontalScrollBar().setPreferredSize(new Dimension(48, 10));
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
			compactCards.add(card);
			compactCards.add(Box.createHorizontalStrut(8));
		}
		summaryCards[3].song();
		String[] names = {text("Accompaniment", "반주 생성", "伴奏生成"),
				text("Tempo automation", "템포 오토메이션", "テンポオートメーション"),
				text("Apply swing", "스윙 적용", "スウィング適用")};
		for (int i = 0; i < quickActions.length; i++) {
			final int action = i;
			JButton button = new JButton(names[i]);
			button.setName("eyeotcco.trackAction." + i);
			button.setFocusable(false);
			button.setFocusPainted(false);
			button.putClientProperty("FlatLaf.style", "arc: 8");
			button.addActionListener(e -> runQuickAction(action));
			quickActions[i] = button;
			compactCards.add(button);
			if (i < quickActions.length - 1) compactCards.add(Box.createHorizontalStrut(8));
		}
		compactCards.add(Box.createHorizontalGlue());
		panelSettings.setFocusable(false);
		panelSettings.setName("eyeotcco.trackPanel.settings");
		panelSettings.setToolTipText(TrackPanelSettingsDialog.TITLE);
		panelSettings.addActionListener(e -> TrackPanelSettingsDialog.show(this));
		layoutToggle.setName("eyeotcco.trackPanel.toggle");
		layoutToggle.setFocusable(false);
		layoutToggle.setMargin(new Insets(6, 8, 6, 8));
		layoutToggle.addActionListener(e -> {
			MabiIccoProperties.getInstance().compactTrackPanel.set(!compactMode);
			refreshLayoutPreferences();
		});
		GridBagConstraints dock = new GridBagConstraints();
		dock.gridx = 0; dock.gridy = 0; dock.fill = GridBagConstraints.HORIZONTAL;
		pcEditing.setName("eyeotcco.trackPanel.pcEditing");
		pcEditing.setFocusable(false);
		pcEditing.setOpaque(false);
		pcEditing.addActionListener(e -> changePcEditing());
		layoutDock.add(pcEditing, dock);
		dock.gridy = 1; dock.insets = new Insets(4, 0, 0, 0);
		layoutDock.add(layoutToggle, dock);
		dock.gridy = 2;
		layoutDock.add(panelSettings, dock);
		countDelay.setRepeats(false);
		addHierarchyListener(e -> {
			if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
				if (isShowing()) invalidateMobileCounts();
				else { countDelay.stop(); countGeneration++; }
			}
		});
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

	/** Apply the track area settings immediately to existing tabs. */
	public static void refreshLayoutPreferences() {
		instanceList.values().forEach(MMLTrackView::applyLayoutPreferences);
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
		compactMode = prefs.compactTrackPanel.get();
		remove(mmlTextPanel); remove(northPanel); remove(compactScroll);
		compactContent.remove(northPanel);
		trackComposeLabel.setVisible(!compactMode);
		northRPanel.setVisible(!compactMode);
		toolBar.setOpaque(!compactMode);
		layoutToggle.setText(compactMode ? text("Switch to classic layout", "기존 구성으로 전환", "従来の構成に切り替え")
				: text("Switch to compact layout", "간결한 구성으로 전환", "コンパクト構成に切り替え"));
		layoutToggle.setToolTipText(compactMode ? text("Switch to classic MML rows", "기존 MML 목록으로 전환합니다", "従来のMML一覧に切り替えます")
				: text("Switch to compact cards", "간결한 카드 화면으로 전환합니다", "コンパクトカードに切り替えます"));
		((FlowLayout)northLPanel.getLayout()).setVgap(compactMode ? 1 : 5);
		((FlowLayout)northRPanel.getLayout()).setVgap(compactMode ? 1 : 5);
		int scale = compactMode ? prefs.trackPanelScale.get() : 100;
		pcEditing.setFont(javax.swing.UIManager.getFont("CheckBox.font").deriveFont(11f * scale / 100f));
		refreshPcEditingControl();
		layoutToggle.setFont(javax.swing.UIManager.getFont("Button.font").deriveFont(12f * scale / 100f));
		layoutToggle.putClientProperty("FlatLaf.style", "arc: 8");
		layoutToggle.setPreferredSize(new Dimension(Math.max(Math.round(156 * scale / 100f),
				layoutToggle.getFontMetrics(layoutToggle.getFont()).stringWidth(layoutToggle.getText()) + 24), Math.round(28 * scale / 100f)));
		for (Component component : new Component[]{comboBox, songComboBox, muteButton, soloButton, allButton, trackIndexLabel, panelSettings}) {
			originalHeaderFonts.putIfAbsent(component, component.getFont());
			originalHeaderSizes.putIfAbsent(component, component.getPreferredSize());
			Font font = originalHeaderFonts.get(component);
			component.setFont(font.deriveFont(font.getSize2D() * scale / 100f));
			if (component == panelSettings) panelSettings.setPreferredSize(null);
			else if (component != trackIndexLabel) {
				Dimension size = originalHeaderSizes.get(component);
				component.setPreferredSize(new Dimension(Math.round(size.width * scale / 100f), Math.round(size.height * scale / 100f)));
			}
		}
		panelSettings.setFont(javax.swing.UIManager.getFont("Button.font").deriveFont(11f * scale / 100f));
		panelSettings.putClientProperty("FlatLaf.style", "arc: 8");
		panelSettings.setPreferredSize(new Dimension(layoutToggle.getPreferredSize().width, Math.round(26 * scale / 100f)));
		for (PartSummaryCard card : summaryCards) card.setDisplaySize(prefs.trackCardWidth.get(), prefs.trackCardHeight.get(), prefs.trackPanelScale.get());
		for (JButton button : quickActions) {
			Font font = javax.swing.UIManager.getFont("Button.font");
			button.setFont(font.deriveFont(12f * prefs.trackPanelScale.get() / 100f));
			int width = button.getFontMetrics(button.getFont()).stringWidth(button.getText()) + Math.round(28 * prefs.trackPanelScale.get() / 100f);
			Dimension size = new Dimension(Math.max(Math.round(124 * prefs.trackPanelScale.get() / 100f), width),
					Math.round(48 * prefs.trackPanelScale.get() / 100f));
			button.setPreferredSize(size); button.setMinimumSize(size); button.setMaximumSize(size);
		}
		if (compactMode) {
			compactContent.add(northPanel, BorderLayout.NORTH);
			compactCards.setVisible(partsVisible);
			add(compactScroll, BorderLayout.CENTER);
		} else {
			add(northPanel, BorderLayout.NORTH);
			if (partsVisible) add(mmlTextPanel, BorderLayout.CENTER);
		}
		// Keep the mode switch at the right of the part area, outside the scrolling content.
		updateLayoutDock();
		add(layoutDock, BorderLayout.EAST);
		syncSummarySelection();
		invalidateMobileCounts();
		compactCards.invalidate(); compactContent.invalidate(); northPanel.invalidate(); invalidate();
		revalidate(); repaint();
		if (mmlManager instanceof MMLSeqView seq) seq.refreshTrackPanelLayout();
	}

	private void updateLayoutDock() {
		panelSettings.setVisible(compactMode && partsVisible);
		layoutDock.setBorder(BorderFactory.createEmptyBorder(0,
				6, partsVisible ? compactMode ? 12 : 5 : 0, 8));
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
			summaryCards[3].setVisible(showSong);
			compactCards.getComponent(7).setVisible(showSong);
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
		muteButton.setToolTipText(AppResource.appText("mmltrack.mute"));
		toolBar.add(muteButton);
		soloButton.setFocusable(false);
		soloButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.solo.icon")));
		soloButton.setToolTipText(AppResource.appText("mmltrack.solo"));
		toolBar.add(soloButton);
		allButton.setFocusable(false);
		allButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.all.icon")));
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
		if (MabiDLS.getInstance().getMute(trackIndex)) {
			muteButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.mute.on.icon")));
		} else {
			muteButton.setIcon(AppResource.getImageIcon(AppResource.appText("mmltrack.mute.off.icon")));
		}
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
		String str = "   "+(trackIndex+1)+"/"+mmlManager.getMMLScore().getTrackCount();
		trackIndexLabel.setText(str);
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
		int partIndex = 0;
		for (int i = 0; i < partButton.length; i++) {
			if (partButton[i].isSelected()) {
				partIndex = i;
				break;
			}
		}
		do {
			if (toNext) {
				partIndex++;
				if (partIndex >= partButton.length) {
					partIndex = 0;
				}
			} else {
				partIndex--;
				if (partIndex < 0) {
					partIndex = partButton.length - 1;
				}
			}
		} while (!partButton[partIndex].isEnabled());
		partButton[partIndex].setSelected(true);
	}

	@Override
	public void actionPerformed(ActionEvent e) {
		if (disableAction) {
			return;
		}
		Object source = e.getSource();
		if (source instanceof JComboBox<?>) {
			updateProgramChangeStatus();
		} else if (source.equals(muteButton)) {
			MabiDLS.getInstance().toggleMute(trackIndex);
			updateMuteButton();
		} else if (source.equals(soloButton)) {
			MabiDLS.getInstance().solo(trackIndex);
			updateMuteButton();
		} else if (source.equals(allButton)) {
			MabiDLS.getInstance().all();
			updateMuteButton();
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
