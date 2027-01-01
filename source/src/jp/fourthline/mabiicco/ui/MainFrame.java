/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppResource.appText;
import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.Component;
import java.awt.Container;
import java.awt.Image;
import java.awt.Insets;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.VisualStyle;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.AppLanguage;
import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.IEditStateObserver;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;
import jp.fourthline.mabiicco.tie.ScorebookExportDialog;
import jp.fourthline.mabiicco.ui.editor.TempoAutomationDialog;
import jp.fourthline.mabiicco.ui.editor.ChordDialog;
import jp.fourthline.mabiicco.ui.editor.SwingDialog;
import jp.fourthline.mabiicco.tie.EyeotccoIcon;
import jp.fourthline.mabiicco.tie.ScoreValidationDialog;
import jp.fourthline.mabiicco.ui.PianoRollView.PaintMode;
import jp.fourthline.mabiicco.ui.color.GrayNoteTone;
import jp.fourthline.mabiicco.ui.editor.EditTool;
import jp.fourthline.mabiicco.ui.editor.NoteAlign;

import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JButton;

import java.awt.event.ActionListener;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

import javax.swing.AbstractAction;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenuBar;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.ButtonGroup;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.KeyStroke;
import javax.swing.JToolBar;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.SwingUtilities;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Dimension;
import java.awt.event.KeyEvent;
import java.awt.event.InputEvent;
import java.io.File;


/**
 * メイン画面.
 * Menu, ツールバー, 主表示部 {@link MMLSeqView} を生成する.
 */
public final class MainFrame extends JFrame implements ComponentListener, ActionListener {
	private static final long serialVersionUID = -7484797594534384422L;

	private final JPanel contentPane;
	private final JPanel northPanel = new JPanel(new BorderLayout());
	private final JLabel brand = new JLabel();
	private final JTextField statusField;
	private final JMenu noteHeightMenu;
	private JMenu themeMenu;
	private JMenuItem paletteItem;
	private JCheckBoxMenuItem visualItem;
	private AppearanceButton visualButton, paletteButton;
	private JButton sidebarButton, pauseButton;
	private JLabel editTitle;
	private JToolBar exportGroup;
	private WrapRow transportRow;
	private JMenu soundEnvironmentMenu;
	private JCheckBoxMenuItem defaultSoundMenu;
	private final MMLSeqView mmlSeqView;
	private final JComboBox<NoteAlign> noteTypeSelect = new EditorComboBox<>(NoteAlign.values());
	private final JComboBox<PaintMode> paintModeSelect = new EditorComboBox<>(PaintMode.values());
	private final TimeBox timeBox;

	private final ActionListener listener;

	private final MabiIccoProperties appProperties = MabiIccoProperties.getInstance();

	/** シーケンス再生中に無効化する機能のリスト */
	private final ArrayList<PlayStateComponent<?>> noplayFunctions = new ArrayList<>();

	/** ショートカットキー情報 */
	private final Map<String, List<KeyStroke>> shortcutMap = new LinkedHashMap<>();

	/** 状態が変化するメニューたち */
	private PlayStateComponent<JMenuItem> reloadMenuItem = null;
	private PlayStateComponent<JMenuItem> undoMenu = null;
	private PlayStateComponent<JMenuItem> redoMenu = null;
	private PlayStateComponent<JMenuItem> saveMenuItem = null;
	private PlayStateComponent<JMenuItem> cutMenu = null;
	private PlayStateComponent<JMenuItem> copyMenu = null;
	private PlayStateComponent<JMenuItem> pasteMenu = null;
	private PlayStateComponent<JMenuItem> deleteMenu = null;
	private PlayStateComponent<JMenuItem> removeRestsBetweenNotesMenu = null;
	private PlayStateComponent<JMenuItem> octUpMenu = null;
	private PlayStateComponent<JMenuItem> octDownMenu = null;
	private PlayStateComponent<JMenuItem> trackPropertyMenu;
	private PlayStateComponent<JMenuItem> velocityUpMenu = null;
	private PlayStateComponent<JMenuItem> velocityDownMenu = null;
	private PlayStateComponent<JMenuItem> xExportMenu = null;

	private JButton loopButton = null;
	private JButton rangeLoopButton;

	private final MenuWithIndex[] fileHistory = new MenuWithIndex[ MabiIccoProperties.MAX_FILE_HISTORY ];

	private List<JToggleButton> editToolButton;

	/**
	 * Create the frame.
	 * @param listener 関連付けるActionListener
	 */
	public MainFrame(ActionListener listener, IEditStateObserver editStateObserver) {
		this.listener = listener;

		setTitleAndFileName(null);
		setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
		loadWindowProperties();
		addComponentListener(this);
		setIconImages(List.of(EyeotccoBrand.icon(16).getImage(), EyeotccoBrand.icon(32).getImage(),
				EyeotccoBrand.icon(48).getImage(), EyeotccoBrand.icon(256).getImage()));

		noteHeightMenu = UIUtils.groupMenu("menu.noteHeight", appProperties.pianoRollNoteHeight);
		setJMenuBar(createMenuBar());
		TopUiScale.watchMenus(getJMenuBar(), appProperties.topUiScale);

		contentPane = new JPanel();
		initKeyAction();
		contentPane.setBorder(new EmptyBorder(0, 0, 0, 0));
		setContentPane(contentPane);
		contentPane.setLayout(new BorderLayout(0, 0));

		northPanel.setBorder(new EmptyBorder(0, 0, 0, 0));
		contentPane.add(northPanel, BorderLayout.NORTH);

		mmlSeqView = new MMLSeqView(this);
		mmlSeqView.setNoteAlignChanger(this::changeNoteTypeSelect);
		contentPane.add(mmlSeqView.getPanel(), BorderLayout.CENTER);
		contentPane.setFocusable(false);

		timeBox = new TimeBox(mmlSeqView);
		northPanel.add(createToolBar(), BorderLayout.CENTER);
		updateTopUiScale();

		JPanel southPanel = new JPanel();
		contentPane.add(southPanel, BorderLayout.SOUTH);
		southPanel.setLayout(new BorderLayout(0, 0));
		styleStatusBar(southPanel, mmlSeqView);

		statusField = new JTextField();
		statusField.setEditable(false);
		statusField.setOpaque(false);
		statusField.setFocusable(false);
		statusField.setBorder(new EmptyBorder(5, 7, 5, 7));
		southPanel.add(statusField, BorderLayout.CENTER);
		southPanel.add(noteHeightPanel(noteHeightMenu), BorderLayout.EAST);
		statusField.setColumns(10);

		setCanReloadFile(false);
		setCanUndo(false);
		setCanRedo(false);
		setCanSaveFile(false);
		setSelectedEdit(false);
		setPasteEnable(false);
		setRemoveRestsBetweenNotesEnable(false);
		setXExport(false);

		// 閉じるボタンへのアクション設定
		setDefaultCloseOperation( DO_NOTHING_ON_CLOSE );
		addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				quitEvent();
			}

			@Override
			public void windowActivated(WindowEvent e) {
				// ウィンドウがアクティベートされたときにペースト可能などを更新する.
				editStateObserver.notifyUpdateEditState();
			}
		});
	}

	/** Both controls use the Settings menu's existing resize and preference action. */
	static void styleStatusBar(JPanel panel, MMLSeqView seq) {
		panel.setBorder(new EmptyBorder(4, 14, 4, 10) {
			private static final long serialVersionUID = 1L;
			@Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
				g.setColor(StudioButton.color("divider"));
				g.fillRect(x, y, w, 1);
			}
		});
		panel.add(seq.timbreGuide(), BorderLayout.WEST);
	}

	static JPanel noteHeightPanel(JMenu menu) {
		JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		panel.setName("eyeotcco.noteHeight");
		JLabel label = new JLabel(menu.getText());
		JButton smaller = heightButton("-", text("Decrease note height", "노트 높이 줄이기", "ノートの高さを下げる"));
		JButton larger = heightButton("+", text("Increase note height", "노트 높이 늘리기", "ノートの高さを上げる"));
		JComboBox<String> size = new EditorComboBox<>(Arrays.stream(PianoRollView.NoteHeight.values())
				.map(PianoRollView.NoteHeight::getButtonName).toArray(String[]::new));
		stylePicker(size);
		size.setFocusable(false);
		size.setMaximumRowCount(size.getItemCount());
		label.setLabelFor(size);
		panel.add(label);
		panel.add(smaller);
		panel.add(size);
		panel.add(larger);
		for (int i = 0; i < menu.getItemCount(); i++) {
			int index = i;
			JMenuItem item = menu.getItem(i);
			if (item.isSelected()) size.setSelectedIndex(index);
			item.addItemListener(e -> {
				if (item.isSelected()) size.setSelectedIndex(index);
			});
		}
		smaller.addActionListener(e -> size.setSelectedIndex(size.getSelectedIndex() - 1));
		larger.addActionListener(e -> size.setSelectedIndex(size.getSelectedIndex() + 1));
		Runnable refresh = () -> {
			int index = size.getSelectedIndex();
			smaller.setEnabled(index > 0);
			larger.setEnabled(index < size.getItemCount() - 1);
			JMenuItem choice = menu.getItem(index);
			if (!choice.isSelected()) choice.doClick(0);
		};
		size.addActionListener(e -> refresh.run());
		refresh.run();
		return panel;
	}

	private static JButton heightButton(String symbol, String tooltip) {
		JButton button = new StudioButton(symbol, null);
		button.setFocusable(false);
		button.setFont(button.getFont().deriveFont(java.awt.Font.BOLD, 15f));
		button.setPreferredSize(new Dimension(30, 27));
		button.setMargin(new Insets(0, 6, 0, 6));
		button.putClientProperty("JButton.minimumWidth", 28);
		button.setToolTipText(tooltip);
		button.getAccessibleContext().setAccessibleName(tooltip);
		return button;
	}

	private void quitEvent() {
		ActionEvent event = new ActionEvent(this, 0, ActionDispatcher.QUIT);
		this.listener.actionPerformed(event);
	}

	private PlayStateComponent<JMenuItem> createMenuItem(JMenu menu, String name, String actionCommand) {
		return createMenuItem(menu, name, actionCommand, false, null);
	}

	private PlayStateComponent<JMenuItem> createMenuItem(JMenu menu, String name, String actionCommand, boolean noplayFunction) {
		return createMenuItem(menu, name, actionCommand, noplayFunction, null);
	}

	private PlayStateComponent<JMenuItem> createMenuItem(JMenu menu, String name, String actionCommand, KeyStroke keyStroke) {
		return createMenuItem(menu, name, actionCommand, false, keyStroke);
	}

	private PlayStateComponent<JMenuItem> createMenuItem(JMenu menu, String name, String actionCommand, boolean noplayFunction, KeyStroke keyStroke) {
		JMenuItem menuItem = new JMenuItem(appText(name));
		String iconName = appText(name+".icon");
		if (!iconName.equals(name+".icon")) {
			Icon icon = AppResource.getImageIcon(iconName);
			if (icon != null) {
				menuItem.setIcon(icon);
			}
		}
		return createMenuItem(menu, menuItem, actionCommand, noplayFunction, keyStroke);
	}

	private PlayStateComponent<JMenuItem> createMenuItem(JMenu menu, JMenuItem menuItem, String actionCommand, boolean noplayFunction, KeyStroke keyStroke) {
		PlayStateComponent<JMenuItem> c = new PlayStateComponent<>(menuItem);
		menuItem.addActionListener(listener);
		menuItem.setActionCommand(actionCommand);

		if (noplayFunction) {
			noplayFunctions.add(c);
		}
		if (keyStroke != null) {
			menuItem.setAccelerator(keyStroke);
			addShortcutMap(menuItem.getText(), keyStroke);
		}

		menu.add(menuItem);
		return c;
	}

	private JMenuBar createMenuBar() {
		JMenuBar menuBar = new JMenuBar();
		menuBar.setBorder(new EmptyBorder(1, 7, 0, 7));

		/************************* File Menu *************************/
		JMenu fileMenu = new JMenu(appText("menu.file"));
		menuBar.add(fileMenu);

		createMenuItem(fileMenu, "menu.newFile", ActionDispatcher.NEW_FILE, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK));
		createMenuItem(fileMenu, "menu.openFile", ActionDispatcher.FILE_OPEN, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK));
		reloadMenuItem = createMenuItem(fileMenu, "menu.reloadFile", ActionDispatcher.RELOAD_FILE, true);
		saveMenuItem = createMenuItem(fileMenu, "menu.saveFile", ActionDispatcher.SAVE_FILE,
				KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK));
		createMenuItem(fileMenu, "menu.saveAsFile", ActionDispatcher.SAVEAS_FILE,
				KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));

		fileMenu.add(new JSeparator());

		createMenuItem(fileMenu, "mml.input.import", ActionDispatcher.FILE_IMPORT, true);
		if (SheetMusicImport.supported()) {
			createMenuItem(fileMenu, new JMenuItem(SheetMusicImport.TITLE + " (PDF, JPG, PNG)…"),
					ActionDispatcher.SHEET_IMPORT, true, null);
		}
		createMenuItem(fileMenu, "menu.midiExport", ActionDispatcher.MIDI_EXPORT);
		createMenuItem(fileMenu, "wavout", ActionDispatcher.WAVOUT, true);
		createMenuItem(fileMenu, "mml.export", ActionDispatcher.OTHER_MML_EXPORT);
		createMenuItem(fileMenu, "menu.scoreProperty", ActionDispatcher.SCORE_PROPERTY);

		fileMenu.add(new JSeparator());

		for (int i = 0; i < fileHistory.length; i++) {
			fileHistory[i] = new MenuWithIndex();
			createMenuItem(fileMenu, fileHistory[i], ActionDispatcher.FILE_OPEN_WITH_HISTORY, true, null);
		}
		updateFileHistoryMenu();

		fileMenu.add(new JSeparator());

		createMenuItem(fileMenu, "menu.quit", ActionDispatcher.QUIT);

		/************************* Edit Menu *************************/
		JMenu editMenu = new JMenu(appText("menu.edit"));
		menuBar.add(editMenu);

		undoMenu = createMenuItem(editMenu, "menu.undo", ActionDispatcher.UNDO,
				KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK));
		redoMenu = createMenuItem(editMenu, "menu.redo", ActionDispatcher.REDO,
				KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK));

		editMenu.add(new JSeparator());	

		cutMenu = createMenuItem(editMenu, "menu.cut", ActionDispatcher.CUT,
				KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK));
		copyMenu = createMenuItem(editMenu, "menu.copy", ActionDispatcher.COPY,
				KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK));
		pasteMenu = createMenuItem(editMenu, "menu.paste", ActionDispatcher.PASTE,
				KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK));
		deleteMenu = createMenuItem(editMenu, "menu.delete", ActionDispatcher.DELETE,
				KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));

		editMenu.add(new JSeparator());

		createMenuItem(editMenu, "menu.selectAll", ActionDispatcher.SELECT_ALL,
				KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK));

		editMenu.add(new JSeparator());

		createMenuItem(editMenu, "menu.changePart", ActionDispatcher.PART_CHANGE, true);
		createMenuItem(editMenu, "menu.addMeasure", ActionDispatcher.ADD_MEASURE, true);
		createMenuItem(editMenu, "menu.removeMeasure", ActionDispatcher.REMOVE_MEASURE, true);
		createMenuItem(editMenu, "menu.addBeat", ActionDispatcher.ADD_BEAT, true);
		createMenuItem(editMenu, "menu.removeBeat", ActionDispatcher.REMOVE_BEAT, true);
		createMenuItem(editMenu, "edit.transpose", ActionDispatcher.TRANSPOSE, true);
		createMenuItem(editMenu, "edit.tracks.velocity", ActionDispatcher.TRACKS_EDIT, true);
		removeRestsBetweenNotesMenu = createMenuItem(editMenu, "edit.remove_rests_between_notes", ActionDispatcher.REMOVE_RESTS_BETWEEN_NOTES, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, InputEvent.SHIFT_DOWN_MASK));
		octUpMenu = createMenuItem(editMenu, "edit.oct_up", ActionDispatcher.OCTAVE_UP, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.SHIFT_DOWN_MASK));
		octDownMenu = createMenuItem(editMenu, "edit.oct_down", ActionDispatcher.OCTAVE_DOWN, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK));
		velocityUpMenu = createMenuItem(editMenu, "edit.velocity_up", ActionDispatcher.VELOCITY_UP, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK));
		velocityDownMenu = createMenuItem(editMenu, "edit.velocity_down", ActionDispatcher.VELOCITY_DOWN, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK));
		if (MabiIccoProperties.getInstance().soundEnv.get().useDLS()) {
			createMenuItem(editMenu, "edit.drum_convert", ActionDispatcher.MIDI_MABI_DRUM_CONVERT, true);
		}

		editMenu.add(new JSeparator());

		createMenuItem(editMenu, "view.setUserViewMeasure", ActionDispatcher.SET_USER_VIEW_MEASURE, true, 
				KeyStroke.getKeyStroke(KeyEvent.VK_L, InputEvent.CTRL_DOWN_MASK));
		JMenuItem tempoAutomation = new JMenuItem(TempoAutomationDialog.TITLE);
		tempoAutomation.setName("eyeotcco.tempo.automation");
		tempoAutomation.addActionListener(e -> TempoAutomationDialog.show(this, mmlSeqView, mmlSeqView.getEditSequencePosition()));
		editMenu.add(tempoAutomation);
		noplayFunctions.add(new PlayStateComponent<>(tempoAutomation));
		JMenuItem swing = new JMenuItem(SwingDialog.TITLE + "…");
		swing.setName("eyeotcco.notes.swing");
		swing.addActionListener(e -> SwingDialog.show(this, mmlSeqView, 0, 0));
		editMenu.add(swing);
		noplayFunctions.add(new PlayStateComponent<>(swing));
		createMenuItem(editMenu, "edit.allClearTempo", ActionDispatcher.ALL_CLEAR_TEMPO, true);
		createMenuItem(editMenu, "mml.generate", ActionDispatcher.MML_GENERATE, true);
		createMenuItem(editMenu, "edit.keyboard.input", ActionDispatcher.KEYBOARD_INPUT, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK));
		createMenuItem(editMenu, "mml.text_edit", ActionDispatcher.MML_TEXT_EDIT, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_J, InputEvent.CTRL_DOWN_MASK));

		/************************* Track Menu *************************/
		JMenu trackMenu = new JMenu(appText("menu.track"));
		menuBar.add(trackMenu);

		createMenuItem(trackMenu, "menu.addTrack", ActionDispatcher.ADD_TRACK, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_T, InputEvent.CTRL_DOWN_MASK));
		createMenuItem(trackMenu, "menu.removeTrack", ActionDispatcher.REMOVE_TRACK, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_T, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
		createMenuItem(trackMenu, "menu.duplicateTrack", ActionDispatcher.DUPLICATE_TRACK, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_D, InputEvent.CTRL_DOWN_MASK));

		JMenuItem chordInput = new JMenuItem(ChordDialog.TITLE + "…");
		chordInput.addActionListener(e -> ChordDialog.show(this, mmlSeqView));
		trackMenu.add(chordInput);
		noplayFunctions.add(new PlayStateComponent<>(chordInput));
		JMenuItem bassInput = new JMenuItem(ChordDialog.BASS + "…");
		bassInput.addActionListener(e -> ChordDialog.show(this, mmlSeqView, true));
		trackMenu.add(bassInput);
		noplayFunctions.add(new PlayStateComponent<>(bassInput));
		trackMenu.add(new JSeparator());

		trackPropertyMenu = createMenuItem(trackMenu, "menu.trackProperty", ActionDispatcher.TRACK_PROPERTY, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK));
		createMenuItem(trackMenu, "edit.tracks.view", ActionDispatcher.TRACKS_VIEW, false);

		trackMenu.add(new JSeparator());

		createMenuItem(trackMenu, "menu.mml_import", ActionDispatcher.MML_IMPORT, true,
				KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
		createMenuItem(trackMenu, "menu.mml_export", ActionDispatcher.MML_EXPORT,
				KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));

		trackMenu.add(new JSeparator());

		createMenuItem(trackMenu, "menu.mml_x_import", ActionDispatcher.MML_X_IMPORT, true);
		xExportMenu = createMenuItem(trackMenu, "menu.mml_x_export", ActionDispatcher.MML_X_EXPORT, true);

		/************************* Play Menu *************************/
		JMenu playMenu = new JMenu(appText("menu.operate"));
		menuBar.add(playMenu);

		createMenuItem(playMenu, "menu.head", ActionDispatcher.SET_START_POSITION,
				KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0));
		createMenuItem(playMenu, "menu.play", ActionDispatcher.PLAY,
				KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0));
		createMenuItem(playMenu, "menu.stop", ActionDispatcher.STOP,
				KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
		createMenuItem(playMenu, "menu.pause", ActionDispatcher.PAUSE);
		createMenuItem(playMenu, "menu.rangeLoop", ActionDispatcher.RANGE_LOOP,
				KeyStroke.getKeyStroke(KeyEvent.VK_F5, InputEvent.SHIFT_DOWN_MASK));

		playMenu.add(new JSeparator());	

		createMenuItem(playMenu, "menu.prev", ActionDispatcher.PREV_TIME,
				KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0));
		createMenuItem(playMenu, "menu.next", ActionDispatcher.NEXT_TIME,
				KeyStroke.getKeyStroke(KeyEvent.VK_F6, 0));

		/************************* Setting Menu *************************/
		JMenu settingMenu = new JMenu(appText("menu.setting"));
		menuBar.add(settingMenu);
		settingMenu.add(createLanguageMenu(appProperties.language, listener));
		UIUtils.createGroupMenu(settingMenu, "ui.top_ui_size", appProperties.topUiScale);
		JMenuItem trackPanelSettings = new JMenuItem(TrackPanelSettingsDialog.TITLE);
		trackPanelSettings.addActionListener(e -> TrackPanelSettingsDialog.show(this));
		settingMenu.add(trackPanelSettings);
		// 表示に関わる設定
		settingMenu.add(noteHeightMenu);
		UIUtils.createGroupMenu(settingMenu, "menu.scale_color", appProperties.scaleColor);
		createCheckMenu(settingMenu, "view.tempo", appProperties.enableViewTempo);
		createCheckMenu(settingMenu, "view.marker", appProperties.enableViewMarker);
		createCheckMenu(settingMenu, "view.range", appProperties.viewRange);
		createCheckMenu(settingMenu, "view.hideTimbreBoundaryLabels", appProperties.hideTimbreBoundaryLabels);
		createCheckMenu(settingMenu, "view.instAttr", appProperties.instAttr);
		createCheckMenu(settingMenu, "view.showAllVelocity", appProperties.showAllVelocity);
		createCheckMenu(settingMenu, "view.velocity", appProperties.viewVelocityLine);
		themeMenu = UIUtils.groupMenu("ui.laf", appProperties.laf);
		settingMenu.add(themeMenu);
		visualItem = new JCheckBoxMenuItem(text("New visual", "뉴 비주얼", "新しい表示"), VisualStyle.modern());
		visualItem.addActionListener(e -> switchVisual());
		settingMenu.add(visualItem);
		paletteItem = new JMenuItem(text("Light palette…", "화이트 팔레트…", "ライトの配色…"));
		paletteItem.addActionListener(e -> editPalette());
		paletteItem.setVisible(VisualStyle.modern());
		settingMenu.add(paletteItem);
		JCheckBoxMenuItem motion = new JCheckBoxMenuItem(
				text("Reduce motion", "동작 줄이기", "動きを減らす"), appProperties.reduceMotion.get());
		motion.addActionListener(event -> {
			appProperties.reduceMotion.set(motion.isSelected());
			contentPane.repaint();
		});
		settingMenu.add(motion);
		JMenu grayNotes = new JMenu(text("Gray mode note colors", "그레이모드 노트 색상", "グレーモードの音符色"));
		ButtonGroup grayNoteGroup = new ButtonGroup();
		for (GrayNoteTone tone : GrayNoteTone.values()) {
			JRadioButtonMenuItem item = new JRadioButtonMenuItem(tone.toString(), appProperties.grayNoteTone.get() == tone);
			item.addActionListener(e -> { appProperties.grayNoteTone.set(tone); repaint(); });
			grayNoteGroup.add(item); grayNotes.add(item);
		}
		settingMenu.add(grayNotes);
		createCheckMenu(settingMenu, "ui.scale_disable", appProperties.uiscaleDisable);
		UIUtils.createGroupMenu(settingMenu, "ui.scroll_follow_mode", appProperties.scrollFollowMode);
		settingMenu.add(new JSeparator());
		// 機能に関わる設定
		createCheckMenu(settingMenu, "edit.enable", appProperties.enableEdit);
		createCheckMenu(settingMenu, "edit.active_part_switch", appProperties.activePartSwitch);
		createCheckMenu(settingMenu, "clickPlayMenu", appProperties.enableClickPlay);
		createCheckMenu(settingMenu, "edit.tempoDeleteWithConvert", appProperties.enableTempoDeleteWithConvert);
		UIUtils.createGroupMenu(settingMenu, "ui.mouse_scroll_width", appProperties.mouseScrollWidth);
		createCheckMenu(settingMenu, "velocity_editor", appProperties.velocityEditor);
		settingMenu.add(new JSeparator());
		// MML生成に関わる設定
		//		createCheckMenu(settingMenu, "mml.precise_optimize", appProperties.enableMMLPreciseOptimize, ActionDispatcher.MML_GENERATE);
		UIUtils.createGroupMenu(settingMenu, "mml.optimize_level", appProperties.mmlOptimizeLevel);
		//		createCheckMenu(settingMenu, "mml.tempo_allow_chord_part", appProperties.mmlTempoAllowChordPart, ActionDispatcher.MML_GENERATE);
		createCheckMenu(settingMenu, "mml.percussion_motion_fix", appProperties.percussionMotionFix, ActionDispatcher.MML_GENERATE);
		createCheckMenu(settingMenu, "mml.vzero_tempo", appProperties.mmlVZeroTempo, ActionDispatcher.MML_GENERATE);
		createCheckMenu(settingMenu, "mml.fix64_tempo", appProperties.mmlFix64Tempo, ActionDispatcher.MML_GENERATE);
		createMenuItem(settingMenu, "mml.emptyCorrection", ActionDispatcher.INPUT_EMPTY_CORRECTION, true);
		createCheckMenu(settingMenu, "mml.regenerate_with_open", appProperties.reGenerateWithOpen);
		settingMenu.add(new JSeparator());
		// DLSに関わる設定
		//		createGroupMenu(settingMenu, "menu.overlap_mode", appProperties.overlapMode);  // 2023/04/19 のアップデートにより、重複音が問題なくできるようになったので固定値へ変更
		soundEnvironmentMenu = UIUtils.groupMenu("menu.sound_env", appProperties.soundEnv);
		settingMenu.add(soundEnvironmentMenu);
		createCheckMenu(settingMenu, "menu.useDefaultSoundbank", appProperties.useDefaultSoundBank, ActionDispatcher.SHOW_RESTART_DIALOG, true);
		createMenuItem(settingMenu, "menu.select_dls", ActionDispatcher.SELECT_DLS, true);

		/************************* Help Menu *************************/
		JMenu helpMenu = new JMenu(appText("menu.help"));
		menuBar.add(helpMenu);

		createMenuItem(helpMenu, "menu.about", ActionDispatcher.ABOUT);
		JMenuItem changes = new JMenuItem(ReleaseNotes.TITLE);
		changes.addActionListener(e -> ReleaseNotes.show(this, false));
		helpMenu.add(changes);
		createMenuItem(helpMenu, "menu.shortcutInfo", ActionDispatcher.SHORTCUT_INFO);
		createMenuItem(helpMenu, "menu.mmlErrList", ActionDispatcher.MML_ERR_LIST);
		createMenuItem(helpMenu, "menu.instList", ActionDispatcher.INST_LIST);
		createMenuItem(helpMenu, "menu.polyphonyMonitor", ActionDispatcher.POLYPHONY_MONITOR);
		createMenuItem(helpMenu, "menu.licenses", ActionDispatcher.SHOW_LICENSES);

		menuBar.add(javax.swing.Box.createHorizontalGlue());
		paletteButton = new AppearanceButton(true, this::editPalette);
		visualButton = new AppearanceButton(false, this::switchVisual);
		menuBar.add(paletteButton);
		menuBar.add(visualButton);
		return menuBar;
	}

	// Preserve the same frame, tab and selection models, listeners, undo stack, and transport.
	private void switchVisual() {
		if (appProperties.switchVisual()) applyAppearance(true);
		else visualItem.setSelected(VisualStyle.modern());
	}

	/** FlatLaf color changes keep the same track controls, sizes and content. */
	public void applyAppearance(boolean layoutChanged) {
		SwingUtilities.updateComponentTreeUI(getRootPane());
		updateTopUiScale();
		if (layoutChanged) {
			MMLTrackView.refreshLayoutPreferences();
		} else {
			MMLTrackView.refreshDetachedThemes();
			mmlSeqView.refreshTrackPanelLayout();
		}
		ActionDispatcher.getInstance().refreshAuxiliaryWindows();
		getRootPane().revalidate();
		getRootPane().repaint();
	}

	private void editPalette() {
		if (!VisualStyle.modern()) return;
		PalettePanel.open(this, colors -> {
			if (colors.equals(VisualStyle.current())) return;
			VisualStyle.save(colors);
			// The palette belongs to Light. Never change the current theme to edit it.
			if (appProperties.laf.get() == Laf.LIGHT) {
				if (Laf.LIGHT.update() != null) applyAppearance(false);
			} else {
				paletteButton.repaint();
			}
		});
	}

	private static class MenuWithIndex extends JMenuItem implements IntSupplier {
		private static final long serialVersionUID = -7944526274796801310L;
		private int index;
		private MenuWithIndex() {
			super();
		}
		public void set(int index) {
			this.index = index;
		}
		@Override
		public int getAsInt() {
			return this.index;
		}
	}

	static JMenu createLanguageMenu(MabiIccoProperties.Property<String> preference, ActionListener listener) {
		JMenu menu = new JMenu(text("Language", "언어", "言語"));
		menu.setName("eyeotcco.language");
		ButtonGroup group = new ButtonGroup();
		AppLanguage selected = AppLanguage.fromCode(preference.get());
		for (AppLanguage language : AppLanguage.values()) {
			JRadioButtonMenuItem item = new JRadioButtonMenuItem(language.menuLabel(), language == selected);
			item.setFont(language.font(item.getFont().getStyle(), item.getFont().getSize()));
			item.addActionListener(event -> {
				if (language != AppLanguage.fromCode(preference.get())) {
					preference.set(language.code);
					listener.actionPerformed(new ActionEvent(item, ActionEvent.ACTION_PERFORMED,
							ActionDispatcher.SHOW_RESTART_DIALOG));
				}
			});
			menu.add(item);
			group.add(item);
		}
		return menu;
	}

	/**
	 * 有効/無効の設定ボタンを作成します.
	 * @param settingMenu
	 */
	private void createCheckMenu(JMenu settingMenu, String itemName, MabiIccoProperties.Property<Boolean> property) {
		createCheckMenu(settingMenu, itemName, property, null, false);
	}

	private void createCheckMenu(JMenu settingMenu, String itemName, MabiIccoProperties.Property<Boolean> property, String actionCommand) {
		createCheckMenu(settingMenu, itemName, property, actionCommand, false);
	}

	private void createCheckMenu(JMenu settingMenu, String itemName, MabiIccoProperties.Property<Boolean> property, String actionCommand, boolean noplayFunction) {
		createCheckMenu(settingMenu, itemName, property, actionCommand, noplayFunction, null);
	}

	private void createCheckMenu(JMenu settingMenu, String itemName, MabiIccoProperties.Property<Boolean> property, String actionCommand, boolean noplayFunction, KeyStroke keyStroke) {
		JCheckBoxMenuItem menuItem = new JCheckBoxMenuItem(appText(itemName));
		if (property == appProperties.useDefaultSoundBank) defaultSoundMenu = menuItem;
		String detail = itemName+".detail";
		String toolTipText = appText(detail); 
		if (toolTipText != detail) {
			menuItem.setToolTipText(toolTipText);
		}
		settingMenu.add(menuItem);

		menuItem.setSelected( property.get() );
		menuItem.setActionCommand(actionCommand);
		menuItem.addActionListener((e) -> {
			boolean b = property.get();
			property.set(!b);
			menuItem.setSelected(!b);
			if (mmlSeqView != null) {
				mmlSeqView.repaint();
			}
			if (actionCommand != null) {
				this.listener.actionPerformed(e);
			}
		});
		if (noplayFunction) {
			noplayFunctions.add(new PlayStateComponent<>(menuItem));
		}
		if (keyStroke != null) {
			menuItem.setAccelerator(keyStroke);
			addShortcutMap(menuItem.getText(), keyStroke);
		}
	}

	private PlayStateComponent<JButton> createToolButton(JComponent target, String title, String command, boolean noplayFunction) {
		JButton button = new StudioButton();
		boolean play = ActionDispatcher.PLAY.equals(command);
		if (play) button.setName("eyeotcco.play");
		var c = new PlayStateComponent<>(button);
		button.setToolTipText(appText(title));
		button.getAccessibleContext().setAccessibleName(appText(title));
		button.setIcon(new EyeotccoIcon(command));
		button.setMargin(new Insets(5, 6, 5, 6));
		button.setPreferredSize(play ? new Dimension(44, 40) : new Dimension(33, 33));
		button.setMinimumSize(button.getPreferredSize());
		button.setFocusable(false);
		button.addActionListener(listener);
		button.setActionCommand(command);

		if (noplayFunction) {
			noplayFunctions.add(c);
		}

		target.add(button);
		return c;
	}

	private JComponent createToolBar() {
		JPanel tools = new JPanel(new BorderLayout(0, 3));
		tools.setName("eyeotcco.tools");
		WrapRow top = transportRow = new WrapRow();
		WrapRow bottom = new WrapRow();
		bottom.editorStrip = true;
		tools.add(top, BorderLayout.NORTH);
		tools.add(bottom, BorderLayout.CENTER);

		brand.setName("eyeotcco.brand");
		brand.setBorder(new EmptyBorder(0, 7, 0, 9));
		JToolBar identity = toolGroup();
		var sidebar = new StudioButton("", new EyeotccoIcon("sidebar"));
		sidebarButton = sidebar;
		sidebar.setName("eyeotcco.sidebar");
		sidebar.setPreferredSize(new Dimension(36,36));
		String hint = text("Show or hide tracks", "트랙 사이드바 표시 또는 숨기기", "トラックサイドバーの表示切り替え");
		sidebar.getAccessibleContext().setAccessibleName(hint);
		sidebar.setToolTipText(hint);
		sidebar.addActionListener(e -> mmlSeqView.toggleSidebar());
		mmlSeqView.getPanel().addPropertyChangeListener("eyeotcco.sidebarShown", e -> {
			boolean shown = Boolean.TRUE.equals(e.getNewValue());
			sidebar.setSelected(shown);
			bindNavigationKeys(shown);
		});
		mmlSeqView.getPanel().addPropertyChangeListener("eyeotcco.sidebarAvailable", e -> {
			boolean enabled = Boolean.TRUE.equals(e.getNewValue());
			sidebar.setEnabled(enabled);
			sidebar.setToolTipText(enabled ? hint : text("Tracks are in the bottom tabs", "현재 창에서는 하단 탭으로 트랙을 선택합니다", "下のタブでトラックを選択できます"));
		});
		identity.add(sidebar);
		identity.add(brand);
		top.add(identity);
		top.setBorder(new EmptyBorder(2, 4, 5, 6));
		bottom.setBorder(new EmptyBorder(1, 5, 1, 4));
		JToolBar files = toolGroup();
		createToolButton(files, "menu.newFile", ActionDispatcher.NEW_FILE, true);
		createToolButton(files, "menu.openFile", ActionDispatcher.FILE_OPEN, true);
		top.add(files);
		JToolBar transport = toolGroup();
		createToolButton(transport, "menu.head", ActionDispatcher.SET_START_POSITION, false);
		createToolButton(transport, "menu.prev", ActionDispatcher.PREV_TIME, false);
		var play = createToolButton(transport, "menu.play", ActionDispatcher.PLAY, false).get();
		timeBox.onPlayback(running -> {
			play.setSelected(running);
			String title = appText(running ? "menu.pause" : "menu.play");
			play.setToolTipText(title);
			play.getAccessibleContext().setAccessibleName(title);
		});
		createToolButton(transport, "menu.next", ActionDispatcher.NEXT_TIME, false);
		pauseButton = createToolButton(transport, "menu.pause", ActionDispatcher.PAUSE, false).get();
		pauseButton.setVisible(!VisualStyle.modern());
		createToolButton(transport, "menu.stop", ActionDispatcher.STOP, false);
		loopButton = createToolButton(transport, "menu.loop", ActionDispatcher.TOGGLE_LOOP, false).get();
		rangeLoopButton = createToolButton(transport, "menu.rangeLoop", ActionDispatcher.RANGE_LOOP, false).get();
		rangeLoopButton.setToolTipText(appText("menu.rangeLoop") + "  (Shift+F5)");
		transport.setName("eyeotcco.transport");
		transport.setBorder(new EmptyBorder(1, 6, 1, 6));
		top.add(transport);
		timeBox.setFont(AppResource.MONO_FONT);
		timeBox.setFocusable(false);
		timeBox.setType(appProperties.timebox.get());
		timeBox.addActionListener((t) -> appProperties.timebox.set(timeBox.getType()));
		timeBox.setPreferredSize(new Dimension(258, 42));
		top.add(timeBox);

		JButton verify = new StudioButton(text("Check all tracks", "전체 검사", "全トラックを検査"), new EyeotccoIcon("check"));
		verify.setName("eyeotcco.validate");
		verify.setToolTipText(text("Check every track for export and slur errors.", "모든 트랙의 내보내기·이음줄 오류를 검사합니다.", "全トラックの書き出しエラーとスラーを検査します。"));
		verify.setFocusable(false);
		verify.setMargin(new Insets(6, 11, 6, 11));
		verify.addActionListener(event -> ScoreValidationDialog.show(this, mmlSeqView));
		noplayFunctions.add(new PlayStateComponent<>(verify));
		top.trailing = top.getComponentCount();
		addActionGroup(top, verify);
		JButton export = new StudioButton(text("Mobile export", "모바일 내보내기", "モバイル用に書き出し"), new EyeotccoIcon("export"));
		export.setName("eyeotcco.export");
		export.setFont(export.getFont().deriveFont(Font.BOLD));
		export.setToolTipText(text("Check all tracks and export MML for Mabinogi Mobile.", "전체 오류 검사를 거쳐 마비노기 모바일 MML을 내보냅니다.", "全トラックを検査してマビノギモバイル用の MML を書き出します。"));
		export.setFocusable(false);
		export.setMargin(new Insets(6, 11, 6, 11));
		export.setActionCommand(ActionDispatcher.OTHER_MML_EXPORT);
		export.addActionListener(listener);
		noplayFunctions.add(new PlayStateComponent<>(export));

		JButton scorebook = new StudioButton(text("Split scorebook", "악보집 분할", "楽譜集を分割"), new EyeotccoIcon("split"));
		scorebook.setName("eyeotcco.scorebook");
		scorebook.setToolTipText(text("Split selected parts together at automatic or manual cut positions.", "자동 분할 또는 직접 고른 자르기 위치로 모든 선택 파트를 함께 나눕니다.", "選択した全パートを、自動または手動で指定した位置で一緒に分割します。"));
		scorebook.setFocusable(false);
		scorebook.setMargin(new Insets(6, 11, 6, 11));
		scorebook.addActionListener(event -> ScorebookExportDialog.show(this));
		noplayFunctions.add(new PlayStateComponent<>(scorebook));
		addActionGroup(top, scorebook);
		addActionGroup(top, export);
		exportGroup = (JToolBar)export.getParent();

		JToolBar edit = toolGroup();
		edit.setName("eyeotcco.editTools");
		editTitle = toolLabel(text("Edit", "편집", "編集"));
		editTitle.setVisible(!VisualStyle.modern());
		edit.add(editTitle);
		editToolButton = UIUtils.createGroupJToggleButton(edit, EditTool.values(), EditTool.NORMAL);
		editToolButton.forEach(b -> b.addItemListener(event -> bottom.repaint()));
		String[] editIcons = {"select", "split", "glue"};
		for (int i = 0; i < editToolButton.size(); i++) {
			var button = editToolButton.get(i);
			button.setName("eyeotcco.segment");
			button.setFocusable(false);
			button.setIcon(new EyeotccoIcon(editIcons[i]));
			button.getAccessibleContext().setAccessibleName(EditTool.values()[i].getButtonName());
			button.setText("");
			button.setPreferredSize(new Dimension(36, 34));
			button.setMinimumSize(new Dimension(32, 32));
			button.setMargin(new Insets(5, 6, 5, 6));
		}
		bottom.add(edit);
		JToolBar duration = toolGroup();
		duration.add(toolLabel(text("Length", "길이", "音価")));
		stylePicker(noteTypeSelect);
		stylePicker(paintModeSelect);
		noteTypeSelect.setFocusable(false);
		noteTypeSelect.addActionListener(this);
		noteTypeSelect.setSelectedItem(NoteAlign.DEFAULT_ALIGN);
		setEditAlign();
		noteTypeSelect.setPreferredSize(new Dimension(90, 28));
		duration.add(noteTypeSelect);
		bottom.add(duration);
		JToolBar display = toolGroup();
		display.add(toolLabel(text("View", "보기", "表示")));
		paintModeSelect.setFocusable(false);
		paintModeSelect.addActionListener(this);
		paintModeSelect.setSelectedItem( mmlSeqView.getPaintMode() );
		paintModeSelect.setPreferredSize(new Dimension(117, 28));
		display.add(paintModeSelect);
		createToolButton(display, "view.scale.up", ActionDispatcher.VIEW_SCALE_UP, false);
		createToolButton(display, "view.scale.down", ActionDispatcher.VIEW_SCALE_DOWN, false);
		bottom.add(display);
		JToolBar measures = toolGroup();
		measures.add(toolLabel(text("Measure", "마디", "小節")));
		createToolButton(measures, "menu.addMeasure", ActionDispatcher.ADD_MEASURE, true);
		createToolButton(measures, "menu.removeMeasure", ActionDispatcher.REMOVE_MEASURE, true);
		createToolButton(measures, "menu.addBeat", ActionDispatcher.ADD_BEAT, true);
		createToolButton(measures, "menu.removeBeat", ActionDispatcher.REMOVE_BEAT, true);
		bottom.add(measures);
		JToolBar clipboard = toolGroup();
		clipboard.add(toolLabel("MML"));
		createToolButton(clipboard, "menu.inputMML", ActionDispatcher.INPUT_FROM_CLIPBOARD, true);
		createToolButton(clipboard, "menu.outputMML", ActionDispatcher.OUTPUT_TO_CLIPBOARD, false);
		bottom.add(clipboard);
		JToolBar monitors = toolGroup();
		var soundMonitor = new LevelMonitor();
		soundMonitor.setToolTipText(text("Output level", "출력 레벨", "出力レベル"));
		monitors.add(soundMonitor);
		var ployMonitor = PolyphonyMonitor.getInstance().getTextField();
		ployMonitor.setFont(AppLanguage.uiFont(Font.PLAIN, 12));
		ployMonitor.setOpaque(false);
		ployMonitor.setBorder(new EmptyBorder(0, 9, 0, 1));
		ployMonitor.setPreferredSize(new Dimension(100, 24));
		ployMonitor.setToolTipText(text("Active voices", "현재 발음 수", "現在の発音数"));
		monitors.add(ployMonitor);
		bottom.trailing = bottom.getComponentCount();
		bottom.add(monitors);
		return tools;
	}

	private static void addActionGroup(JPanel row, JButton action) {
		JToolBar group = toolGroup();
		action.setFont(AppLanguage.uiFont(action.getFont().getStyle(), 13));
		group.add(action);
		row.add(group);
	}

	public void updateTopUiScale() {
		TopUiScale scale = appProperties.topUiScale.get();
		boolean modern = VisualStyle.modern();
		visualButton.sync(scale);
		paletteButton.sync(scale);
		visualItem.setSelected(modern);
		paletteItem.setVisible(modern);
		for (Component c : themeMenu.getMenuComponents()) {
			if (c instanceof JRadioButtonMenuItem item && c instanceof java.util.function.Supplier<?> setting
					&& setting.get() == appProperties.laf.get()) item.setSelected(true);
		}
		sidebarButton.setVisible(modern);
		pauseButton.setVisible(!modern);
		editTitle.setVisible(!modern);
		int order = modern ? 6 : 5;
		if (transportRow.getComponentZOrder(exportGroup) != order) transportRow.setComponentZOrder(exportGroup,order);
		scale.apply(getJMenuBar(), northPanel);
		contentPane.setBorder(modern ? new EmptyBorder(0,0,0,0) : new EmptyBorder(6,8,5,8));
		northPanel.setBorder(new EmptyBorder(0,0,modern ? 0 : 7,0));
		timeBox.setPreferredSize(new Dimension(scale.px(modern ? 258 : 240),scale.px(modern ? 42 : 32)));
		noteTypeSelect.setPreferredSize(new Dimension(scale.px(modern ? 90 : 110),scale.px(modern ? 28 : 30)));
		paintModeSelect.setPreferredSize(new Dimension(scale.px(modern ? 117 : 124),scale.px(modern ? 28 : 30)));
		// Switching from FlatLaf to the system theme can make toolbar buttons
		// focusable again. Their own Space binding would then take priority over Play.
		keepSpaceForPlayback(contentPane);
		if (modern) {
			brand.setIcon(null);
			brand.setFont(AppLanguage.uiFont(Font.BOLD, scale.px(16)));
			brand.setText(EyeotccoBrand.LOCAL_NAME);
			brand.setToolTipText(EyeotccoBrand.TITLE + " · " + EyeotccoBrand.VERSION);
		} else {
			brand.setIcon(EyeotccoBrand.toolbarIcon(scale.px(36)));
			brand.setIconTextGap(scale.px(8));
			brand.setText("<html><b style='font-size:" + scale.px(15) + "px'>" + EyeotccoBrand.NAME
					+ "</b><br><span style='font-size:" + scale.px(10) + "px'>" + text("", EyeotccoBrand.KOREAN_NAME + " · ", "")
					+ EyeotccoBrand.VERSION + "</span></html>");
		}
		if (statusField != null) statusField.setOpaque(false);
	}

	private static void keepSpaceForPlayback(Container parent) {
		for (Component child : parent.getComponents()) {
			if (parent instanceof JToolBar && child instanceof javax.swing.AbstractButton button) {
				button.setFocusable(false);
			} else if (child instanceof Container nested) {
				keepSpaceForPlayback(nested);
			}
		}
	}

	private static JLabel toolLabel(String text) {
		JLabel label = new JLabel(text) {
			private static final long serialVersionUID = 1L;
			@Override public void updateUI() {
				super.updateUI();
				Color muted = UIManager.getColor("Eyeotcco.muted");
				if (muted != null) setForeground(muted);
			}
		};
		label.setBorder(new EmptyBorder(0, 5, 0, 9));
		return label;
	}

	private static JToolBar toolGroup() {
		JToolBar group = UIUtils.createToolBar();
		group.setOpaque(false);
		group.setBorder(new EmptyBorder(0, 1, 0, 1));
		return group;
	}

	/** Windows installs a plain EmptyBorder which FlatLaf cannot style or replace. */
	static final class EditorComboBox<E> extends JComboBox<E> {
		private static final long serialVersionUID = 1L;
		EditorComboBox(E[] items) { super(items); }

		@Override public void updateUI() {
			if (UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf
					&& getBorder() instanceof EmptyBorder && !(getBorder() instanceof javax.swing.plaf.UIResource)) {
				setBorder(null);
			}
			super.updateUI();
		}
	}

	static void stylePicker(JComboBox<?> combo) {
		combo.putClientProperty("FlatLaf.style", "borderWidth: 0; focusWidth: 0; arc: 10; buttonStyle: none");
		combo.setFont(AppLanguage.uiFont(Font.PLAIN, 12));
		combo.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
	}

	/** Groups wrap as a whole on smaller screens instead of hiding transport or export controls. */
	static final class WrapRow extends JPanel {
		private static final long serialVersionUID = 1L;
		private int laidOutWidth = -1;
		private boolean editorStrip;
		private int trailing = -1;

		@Override public void doLayout() {
			super.doLayout();
			if (!VisualStyle.modern() || trailing < 1 || trailing >= getComponentCount() || !getComponentOrientation().isLeftToRight()) return;
			// Make room between editing and delivery. Leave wrapped rows in normal reading order.
			Component first = getComponent(0), last = getComponent(getComponentCount()-1);
			if (last.getY() >= first.getY()+first.getHeight()) return;
			int gap = ((FlowLayout)getLayout()).getHgap();
			int shift = getWidth()-getInsets().right-gap-last.getX()-last.getWidth();
			if (shift > 0) for (int i = trailing; i < getComponentCount(); i++) {
				Component child = getComponent(i);
				child.setLocation(child.getX()+shift, child.getY());
			}
			if (!editorStrip && trailing == 4) {
				// Balance the transport between the left file controls and right export actions.
				int room = getComponent(trailing).getX() - gap - getComponent(3).getX() - getComponent(3).getWidth();
				int center = (getWidth() - getComponent(2).getX() - getComponent(3).getX() - getComponent(3).getWidth())/2;
				for (int i = 2; i < trailing; i++) {
					Component c = getComponent(i);
					c.setLocation(c.getX() + Math.max(0, Math.min(center, room - gap*2)), c.getY());
				}
			}
		}

		@Override protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			if (!VisualStyle.modern()) return;
			Color strip = UIManager.getColor("Eyeotcco.strip");
			Color divider = UIManager.getColor("Eyeotcco.divider");
			if (strip == null || divider == null) return;
			Graphics2D g = (Graphics2D)graphics.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setColor(strip);
				if (editorStrip) {
					g.fillRect(0, 0, getWidth(), getHeight());
					g.setColor(divider);
					g.fillRect(0, 0, getWidth(), 1);
					g.fillRect(0, getHeight()-1, getWidth(), 1);
				}
				int gap = ((FlowLayout)getLayout()).getHgap();
				for (int i = 0; i < getComponentCount(); i++) {
					Component child = getComponent(i);
					if (!child.isVisible()) continue;
					if (child instanceof JToolBar bar && "eyeotcco.editTools".equals(bar.getName())) {
						int x = bar.getX(), y = bar.getY(), w = bar.getWidth(), h = bar.getHeight();
						g.setColor(StudioButton.color("well"));
						g.fillRoundRect(x, y+1, w, h-2, 14, 14);
						for (Component part : bar.getComponents()) {
							if (part instanceof JToggleButton button && button.isSelected()) {
								float px = StudioMotion.value(this,"toolX",part.getX(),175);
								g.setColor(StudioButton.color("surface"));
								g.fill(new java.awt.geom.RoundRectangle2D.Float(x+px+1, y+3, part.getWidth()-2, h-6, 11, 11));
							}
						}
					}
					if (!editorStrip || i == 0 || child.getX() <= gap) continue;
					int x = child.getX()-(gap+1)/2;
					int pad = child.getHeight()/4;
					g.setColor(divider);
					g.drawLine(x, child.getY()+pad, x, child.getY()+child.getHeight()-pad);
				}
			} finally { g.dispose(); }
		}

		WrapRow() {
			super(new FlowLayout(FlowLayout.LEFT, 9, 3));
			setOpaque(false);
			addComponentListener(new java.awt.event.ComponentAdapter() {
				@Override public void componentResized(ComponentEvent event) {
					if (laidOutWidth != getWidth()) {
						laidOutWidth = getWidth();
						revalidate();
					}
				}
			});
		}
		@Override public Dimension getPreferredSize() {
			int width = getWidth();
			Container parent = getParent();
			if (parent != null && parent.getWidth() > 0) {
				Insets padding = parent.getInsets();
				width = parent.getWidth() - padding.left - padding.right;
			}
			if (width <= 0) {
				var window = SwingUtilities.getWindowAncestor(this);
				if (window != null) width = window.getWidth() - window.getInsets().left - window.getInsets().right - 16;
			}
			if (width <= 0) width = 1140;
			Insets insets = getInsets();
			FlowLayout layout = (FlowLayout)getLayout();
			int hgap = layout.getHgap(), vgap = layout.getVgap();
			int available = Math.max(1, width - insets.left - insets.right - 2*hgap);
			if (!editorStrip && trailing == 4 && getComponentCount() == 7) {
				int unit = ((JButton)((JToolBar)getComponent(4)).getComponent(0)).getIcon().getIconWidth();
				boolean compact = available < unit*60;
				for (int i = 4; i <= 6; i++) {
					StudioButton action = (StudioButton)((JToolBar)getComponent(i)).getComponent(0);
					action.symbolOnly(VisualStyle.modern() && (i < 6 ? compact : available < unit*53));
				}
			}
			int rowWidth = 0, rowHeight = 0, height = 2*vgap, widest = 0;
			for (Component child : getComponents()) if (child.isVisible()) {
				Dimension size = child.getPreferredSize();
				if (rowWidth > 0 && rowWidth + hgap + size.width > available) {
					widest = Math.max(widest, rowWidth); height += rowHeight + vgap; rowWidth = 0; rowHeight = 0;
				}
				rowWidth += (rowWidth == 0 ? 0 : hgap) + size.width;
				rowHeight = Math.max(rowHeight, size.height);
			}
			return new Dimension(Math.max(widest, rowWidth) + 2*hgap + insets.left + insets.right,
					height + rowHeight + insets.top + insets.bottom);
		}
	}

	public void setTitleAndFileName(String filename) {
		setTitle(filename == null || filename.isBlank() ? AppResource.getAppTitle()
				: filename + " — " + AppResource.getAppTitle());
	}

	private Rectangle normalBounds;
	private boolean wasMaximized;

	private void loadWindowProperties() {
		var screens = new ArrayList<Rectangle>();
		for (var device : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
			var config = device.getDefaultConfiguration();
			Rectangle bounds = config.getBounds();
			Insets insets = getToolkit().getScreenInsets(config);
			screens.add(new Rectangle(bounds.x + insets.left, bounds.y + insets.top,
					bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom));
		}
		normalBounds = restoreBounds(appProperties.getWindowRect(), screens);
		setBounds(normalBounds);
		wasMaximized = appProperties.windowMaximize.get();
		if (wasMaximized) setExtendedState(MAXIMIZED_BOTH);
		addWindowStateListener(event -> updateWindowProperties());
	}

	static Rectangle restoreBounds(Rectangle saved, List<Rectangle> screens) {
		Rectangle primary = screens.get(0);
		if (saved == null || saved.width < 160 || saved.height < 100) {
			saved = new Rectangle(primary.x + 40, primary.y + 40, 1200, 850);
		}
		for (Rectangle screen : screens) {
			Rectangle visible = screen.intersection(saved);
			if (saved.width <= screen.width && saved.height <= screen.height
					&& visible.width >= 120 && visible.height >= 50 && saved.y >= screen.y - 10
					&& saved.y <= screen.y + screen.height - 40) return new Rectangle(saved);
		}
		// The last display was disconnected, or its saved coordinates are unusable.
		int w = Math.min(saved.width, primary.width);
		int h = Math.min(saved.height, primary.height);
		return new Rectangle(primary.x + (primary.width - w) / 2, primary.y + (primary.height - h) / 2, w, h);
	}

	private void updateWindowProperties() {
		int state = getExtendedState();
		if (!isShowing() || (state & ICONIFIED) != 0) return;
		wasMaximized = (state & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
		if (state == NORMAL) normalBounds = getBounds();
	}

	public void saveWindowProperties() {
		updateWindowProperties();
		appProperties.saveWindowState(normalBounds, wasMaximized);
	}

	public MMLSeqView getMMLSeqView() {
		return mmlSeqView;
	}

	// JFrameのイベント
	@Override
	public void componentHidden(ComponentEvent e) {}

	@Override
	public void componentMoved(ComponentEvent e) {
		updateWindowProperties();
	}

	@Override
	public void componentResized(ComponentEvent e) {
		updateWindowProperties();
	}

	@Override
	public void componentShown(ComponentEvent e) {}

	/**
	 * 再生中に各機能を無効化する。
	 */
	public void disableNoplayItems() {
		for (PlayStateComponent<?> component : noplayFunctions) {
			component.setNoplay(false);
		}
	}

	/**
	 * 再生中に無効化されている機能を有効にする。
	 */
	public void enableRangeMixItems() {
		trackPropertyMenu.setNoplay(true);
		velocityUpMenu.setNoplay(true);
		velocityDownMenu.setNoplay(true);
	}

	public void enableNoplayItems() {
		for (PlayStateComponent<?> component : noplayFunctions) {
			component.setNoplay(true);
		}
		EventQueue.invokeLater(() -> {
			mmlSeqView.resetViewPosition();
			mmlSeqView.repaint();
		});
	}

	private void setEditAlign() {
		NoteAlign noteAlign = (NoteAlign) noteTypeSelect.getSelectedItem();
		int alignTick = noteAlign.getAlign();
		mmlSeqView.setEditAlign(alignTick);
	}

	@Override
	public void actionPerformed(ActionEvent e) {
		Object source = e.getSource();

		if (source.equals(noteTypeSelect)) {
			setEditAlign();
		} else if (source.equals(paintModeSelect)) {
			PaintMode mode = (PaintMode) paintModeSelect.getSelectedItem();
			mmlSeqView.setPaintMode(mode);
			mmlSeqView.repaint();
		}
	}

	/**
	 * 再読み込みUIの有効化
	 * @param b trueで再読み込みUIが有効
	 */
	public void setCanReloadFile(boolean b) {
		reloadMenuItem.setEnabled(b);
	}

	/**
	 * Undo-UIの有効化
	 * @param b trueでUndo-UIが有効
	 */
	public void setCanUndo(boolean b) {
		undoMenu.setEnabled(b);
	}

	/**
	 * Redo-UIの有効化
	 * @param b trueでRedo-UIが有効
	 */
	public void setCanRedo(boolean b) {
		redoMenu.setEnabled(b);
	}

	/**
	 * 上書き保存UIの有効化
	 * @param b trueで上書き保存UIが有効
	 */
	public void setCanSaveFile(boolean b) {
		saveMenuItem.setEnabled(b);
	}

	public void setSelectedEdit(boolean b) {
		cutMenu.setEnabled(b);
		copyMenu.setEnabled(b);
		deleteMenu.setEnabled(b);
		octUpMenu.setEnabled(b);
		octDownMenu.setEnabled(b);
		velocityUpMenu.setEnabled(b);
		velocityDownMenu.setEnabled(b);
	}

	public void setPasteEnable(boolean b) {
		pasteMenu.setEnabled(b);
	}

	public void setRemoveRestsBetweenNotesEnable(boolean b) {
		removeRestsBetweenNotesMenu.setEnabled(b);
	}

	public void setXExport(boolean b) {
		xExportMenu.setEnabled(b);
	}

	public void updateRangeLoop(boolean b) {
		rangeLoopButton.setSelected(b);
	}

	public void updateLoop(boolean b) {
		loopButton.setSelected(b);
	}

	public void updateFileHistoryMenu() {
		File[] fileList = appProperties.getFileHistory();
		for (int i = 0; i < fileHistory.length; i++) {
			if ( (i < fileList.length) && (fileList[i] != null) ) {
				fileHistory[i].setText( (i+1) + " " + fileList[i].getName() );
				fileHistory[i].setToolTipText(fileList[i].getAbsolutePath());
				fileHistory[i].set(i);
				fileHistory[i].setVisible(true);
			} else {
				fileHistory[i].setVisible(false);
			}
		}
	}

	public void setStatusText(String text) {
		statusField.setText(text);
	}

	/**
	 * 編集中ノート変更
	 * @param index
	 */
	private void changeNoteTypeSelect(int index) {
		if ( (index >= 0) && (index < noteTypeSelect.getItemCount()) )
			noteTypeSelect.setSelectedIndex(index);
	}

	/**
	 * 編集ツールの変更
	 */
	private void changeEditTool(int index) {
		if ( (index >= 0) && (index < editToolButton.size()) ) {
			var item = editToolButton.get(index);
			item.setSelected(true);
			listener.actionPerformed(new ActionEvent(item, 0, ActionDispatcher.CHANGE_ACTION));
		}
	}

	private void addShortcutMap(String text, KeyStroke keyStroke) {
		shortcutMap.values().forEach(t -> {
			t.forEach(k -> {
				if (k.equals(keyStroke)) {
					throw new AssertionError("addShortcutMap ERROR: " + text + " / " + k);
				}
			});
		});
		if (shortcutMap.containsKey(text)) {
			shortcutMap.get(text).add(keyStroke);
		} else {
			var list = new ArrayList<KeyStroke>();
			list.add(keyStroke);
			shortcutMap.put(text, list);
		}
	}

	public Map<String, List<KeyStroke>> getShortcutMap() {
		return shortcutMap;
	}

	// Use the rendered track axis, including automatic fallback to bottom tabs.
	private void bindNavigationKeys(boolean sidebar) {
		bindNavigationKey(ActionDispatcher.SWITCH_TRACK_NEXT, sidebar ? KeyEvent.VK_DOWN : KeyEvent.VK_RIGHT, "shortcut.track_next");
		bindNavigationKey(ActionDispatcher.SWITCH_TRACK_PREV, sidebar ? KeyEvent.VK_UP : KeyEvent.VK_LEFT, "shortcut.track_prev");
		bindNavigationKey(ActionDispatcher.SWITCH_MMLPART_NEXT, sidebar ? KeyEvent.VK_RIGHT : KeyEvent.VK_DOWN, "shortcut.part_next");
		bindNavigationKey(ActionDispatcher.SWITCH_MMLPART_PREV, sidebar ? KeyEvent.VK_LEFT : KeyEvent.VK_UP, "shortcut.part_prev");
	}

	private void bindNavigationKey(String command, int code, String description) {
		var stroke = KeyStroke.getKeyStroke(code, 0);
		String label = appText(description);
		if (contentPane.getActionMap().get(command) == null) {
			createKeyAction(command, stroke,
					() -> listener.actionPerformed(new ActionEvent(this, 0, command)), label);
		} else {
			// All four plain arrows are reassigned together. Keep actions and help order.
			KeyAction.bind(contentPane, stroke, command);
			shortcutMap.get(label).set(0, stroke);
		}
	}

	private void initKeyAction() {
		createKeyAction("select_paintMode.activePart",
				KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0),
				() -> paintModeSelect.setSelectedItem(PaintMode.ACTIVE_PART),
				appText("shortcut.select_paintMode.activePart"));
		createKeyAction("select_paintMode.activeTrack",
				KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0),
				() -> paintModeSelect.setSelectedItem(PaintMode.ACTIVE_TRACK),
				appText("shortcut.select_paintMode.activeTrack"));
		createKeyAction("select_paintMode.allTrack",
				KeyStroke.getKeyStroke(KeyEvent.VK_F12, 0),
				() -> paintModeSelect.setSelectedItem(PaintMode.ALL_TRACK),
				appText("shortcut.select_paintMode.allTrack"));

		bindNavigationKeys(false);

		createKeyAction(ActionDispatcher.PLAY,
				KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0),
				() -> this.listener.actionPerformed(new ActionEvent(this, 0, ActionDispatcher.PLAY)),
				appText("shortcut.play"));

		// 編集ノート長選択
		for (var noteAlign : NoteAlign.values()) {
			if (noteAlign.getKeyCodeList() != null) {
				AtomicInteger i = new AtomicInteger();
				noteAlign.getKeyCodeList().forEach(keyCode -> 
				createKeyAction(noteAlign.name()+"."+(i.incrementAndGet()),
						KeyStroke.getKeyStroke(keyCode, 0),
						() -> changeNoteTypeSelect(Arrays.asList(NoteAlign.values()).indexOf(noteAlign)),
						noteAlign.toString()));
			}
		}

		// 編集ツール選択
		for (var tool : EditTool.values()) {
			var keyCode = tool.getKeyCode();
			createKeyAction("edit_tool." + tool.toString(),
					KeyStroke.getKeyStroke(keyCode, 0),
					() -> changeEditTool(List.of(EditTool.values()).indexOf(tool)),
					AppResource.appText("edit_tool") + ": " + tool.getButtonName());
		}
	}

	public void refreshSoundSettings() {
		defaultSoundMenu.setSelected(appProperties.useDefaultSoundBank.get());
		for (var item : soundEnvironmentMenu.getMenuComponents()) {
			if (item instanceof JMenuItem radio && item instanceof java.util.function.Supplier<?> value) {
				radio.setSelected(value.get() == appProperties.soundEnv.get());
			}
		}
	}

	private void createKeyAction(String name, KeyStroke stroke, Runnable func, String text) {
		new KeyAction(name, stroke, contentPane, func);
		addShortcutMap(text, stroke);
	}

	private static final class KeyAction extends AbstractAction {
		private static final long serialVersionUID = -5439131294063926971L;
		private Runnable function;
		private KeyAction() {}
		private KeyAction(String name, KeyStroke stroke, JComponent rootPane, Runnable func) {
			this.function = func;
			bind(rootPane, stroke, name);
			rootPane.getActionMap().put(name, this);
		}

		private static void bind(JComponent rootPane, KeyStroke stroke, String name) {
			rootPane.getInputMap().put(stroke, name);
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, name);
		}

		@Override
		public void actionPerformed(ActionEvent e) {
			this.function.run();
		}
	}

	/**
	 * 再生時に無効化することのできるコンポーネント
	 */
	static final class PlayStateComponent<T extends JComponent> {
		private boolean noplay = true;
		private boolean enable = true;
		private final T component;
		PlayStateComponent(T component) {
			this.component = component;
		}
		void setNoplay(boolean noplay) {
			this.noplay = noplay;
			component.setEnabled(this.enable && this.noplay);
		}
		void setEnabled(boolean enable) {
			this.enable = enable;
			component.setEnabled(this.enable && this.noplay);
		}
		T get() {
			return component;
		}
	}
}
