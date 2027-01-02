/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import javax.sound.midi.Sequencer;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.Timer;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.BorderFactory;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.IEditState;
import jp.fourthline.mabiicco.IFileState;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.tie.ScoreValidationDialog;
import jp.fourthline.mabiicco.tie.ScorebookCutBar;
import jp.fourthline.mabiicco.tie.ScorebookExportDialog;
import jp.fourthline.mabiicco.tie.ScorebookCharacterCounter;
import jp.fourthline.mabiicco.ui.PianoRollView.NoteHeight;
import jp.fourthline.mabiicco.ui.PianoRollView.PaintMode;
import jp.fourthline.mabiicco.ui.color.ScaleColor;
import jp.fourthline.mabiicco.ui.editor.KeyboardEditor;
import jp.fourthline.mabiicco.ui.editor.MMLEditor;
import jp.fourthline.mabiicco.ui.editor.MMLScoreUndoEdit;
import jp.fourthline.mabiicco.ui.editor.MMLTextEditor;
import jp.fourthline.mabiicco.ui.editor.VelocityEditor;
import jp.fourthline.mabiicco.ui.mml.MMLInputPanel;
import jp.fourthline.mabiicco.ui.mml.MMLOutputPanel;
import jp.fourthline.mabiicco.ui.mml.MMLPartChangePanel;
import jp.fourthline.mabiicco.ui.mml.MMLXImportPanel;
import jp.fourthline.mabiicco.ui.mml.TrackPropertyPanel;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.MMLVerifyException;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.core.MMLTicks;
import jp.fourthline.mmlTools.core.NanoTime;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.IntConsumer;
import jp.fourthline.mabiicco.MabiIccoExecutor;

/**
 * 主表示部.
 * 
 * <pre>
 * MMLSeqView
 *  |
 *  +- mainPanel
 *  |  |
 *  |  +- {@link PianoRollView} (JScrollPane 内）
 *  |  |
 *  |  +- {@link KeyboardView} (JScrollPane の行ヘッダ）
 *  |  |
 *  |  +- {@link ColumnPanel} (JScrollPane の列ヘッダ）
 *  |  |
 *  |  +- {@link VelocityEditor} (JScrollPane 内）
 *  |
 *  +- {@link MMLTrackView} ({@link TrackTabbedPane} extends JTabbedPane 内)
 * </pre>
 */
public final class MMLSeqView extends AbstractMMLManager implements ChangeListener, ActionListener, MainView {
	private static final int INITIAL_TRACK_COUNT = 1;

	private final JScrollPane scrollPane;
	private final PianoRollView pianoRollView;
	private final PianoRollScaler pianoRollScaler;
	private final KeyboardView keyboardView;
	private final JTabbedPane tabbedPane;
	private final TrackRail trackRail;
	private final ColumnPanel columnView;
	private final JScrollPane velocityScrollPane;
	private final JPanel mainPanel;

	private final MMLScoreUndoEdit undoEdit = new MMLScoreUndoEdit(this);
	private Object documentSessionKey = new Object();
	private Object documentRebuildKey = new Object();
	private ScorebookCutBar scorebookCutBar;
	private ScorebookCharacterCounter scorebookCharacterCounter;
	private JPanel scorebookColumnHeader;
	private JPanel scorebookCutToolbar;
	private JButton scorebookCutDone, scorebookCutUndo, scorebookCutClose, scorebookCutRemoveInvalid;
	private JLabel scorebookCutCount;
	private boolean scorebookCutMode;
	private Object scorebookCutDocument;
	private Consumer<List<Integer>> scorebookCutChanged;
	private Runnable scorebookCutFinished;
	private PaintMode scorebookPreviousPaintMode;
	private final Timer scorebookCutTimer = new Timer(180, event -> refreshScorebookCutControls());

	/** Stable across edits and undo/redo; replaced when another document is loaded. */
	public Object getDocumentSessionKey() {
		return documentSessionKey;
	}

	/** Distinguishes an undo/recovery reconstruction from deliberate track replacement. */
	public Object getDocumentRebuildKey() {
		return documentRebuildKey;
	}

	private final MMLEditor editor;
	private final java.util.concurrent.atomic.AtomicLong playbackRequest = new java.util.concurrent.atomic.AtomicLong();
	private final KeyboardEditor keyboardEditor;
	private final VelocityEditor velocityEditor;

	private final JPanel panel;

	private final Frame parentFrame;

	/**
	 * Create the panel.
	 * @param parentFrame 関連付けるFrame
	 */
	public MMLSeqView(Frame parentFrame) {
		this.parentFrame = parentFrame;
		panel = new JPanel(false) {
			private static final long serialVersionUID = 1L;
			@Override public void doLayout() {
				syncSidebar();
				super.doLayout();
			}
		};
		panel.setLayout(new BorderLayout(0, 0));

		// Scroll View (KeyboardView, PianoRollView) - CENTER
		mainPanel = new JPanel(new BorderLayout());
		pianoRollView = new PianoRollView();
		keyboardView = new KeyboardView(this, pianoRollView);
		scrollPane = new JScrollPane(pianoRollView, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
		scrollPane.getVerticalScrollBar().setUnitIncrement(pianoRollView.getNoteHeight());
		mainPanel.add(scrollPane, BorderLayout.CENTER);

		// create mml editor
		editor = new MMLEditor(parentFrame, keyboardView, pianoRollView, this);
		columnView = new ColumnPanel(parentFrame, pianoRollView, this, editor);

		// Scroll View (VelocityEditor)
		velocityEditor = new VelocityEditor(this, pianoRollView, editor);
		velocityScrollPane = new JScrollPane(velocityEditor,  ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
		mainPanel.add(velocityScrollPane, BorderLayout.SOUTH);
		velocityScrollPane.setRowHeaderView(new VelocityEditor.VelocityEditorHeader(velocityEditor, velocityEditor));
		UIUtils.scrollChain(scrollPane, velocityScrollPane);
		setVelocityViewEnable(MabiIccoProperties.getInstance().enableEdit.get());

		panel.add(mainPanel, BorderLayout.CENTER);
		pianoRollView.setViewportAndParent(scrollPane.getViewport(), this);

		// MMLTrackView (tab) - SOUTH
		tabbedPane = new TrackTabbedPane(this);
		tabbedPane.addChangeListener(this);
		panel.add(tabbedPane, BorderLayout.SOUTH);
		trackRail = new TrackRail(this, tabbedPane);
		trackRail.setVisible(false);
		// Keep both time-aligned scroll panes in the same center column.
		panel.add(trackRail, BorderLayout.WEST);

		// PianoRollScaler
		pianoRollScaler = new PianoRollScaler(this, pianoRollView, scrollPane, this, editor);
		pianoRollScaler.addScrollPane(scrollPane);
		pianoRollScaler.addScrollPane(velocityScrollPane);
		pianoRollScaler.addChangeScaleListener(velocityEditor);

		// create keyboard editor
		keyboardEditor = new KeyboardEditor(parentFrame, this, keyboardView, editor, pianoRollView);

		scrollPane.setRowHeaderView(keyboardView);
		// Redraw the narrow keyboard guide under a stationary pointer during wheel scrolling.
		scrollPane.getRowHeader().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
		scrollPane.setColumnHeaderView(columnView);
		scrollPane.setCorner(JScrollPane.UPPER_LEFT_CORNER, new MeterCorner());

		initialSetView();
		initializeMMLTrack();
		refreshTrackPanelLayout();

		startSequenceThread();
	}

	private final class MeterCorner extends javax.swing.JComponent {
		private static final long serialVersionUID = 1L;
		@Override protected void paintComponent(java.awt.Graphics g) {
			if (!jp.fourthline.mabiicco.VisualStyle.modern()) return;
			int w = getWidth(), h = getHeight();
			g.setColor(ColumnPanel.rulerSurface());
			g.fillRect(0, 0, w, h);
			g.setColor(ColumnPanel.rulerEdge());
			g.fillRect(w-1, 0, 1, h);
			g.fillRect(0, h-1, w, 1);
			if (mmlScore == null) return;
			var m = new Measure(mmlScore, Math.max(0, (int)getSequencePosition()));
			try {
				String signature = m.timeCount() + "/" + m.timeBase();
				g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 12));
				g.setColor(StudioButton.color("muted"));
				var fm = g.getFontMetrics();
				g.drawString(signature, (w-fm.stringWidth(signature))/2, (h+fm.getAscent()-fm.getDescent())/2);
			} catch (jp.fourthline.mmlTools.core.MMLException ignored) {}
		}
	}

	/** Keep the instrument guide visible without covering pitches at the top of the roll. */
	JLabel timbreGuide() {
		JLabel label = new JLabel(pianoRollView.boundaryStatus()) {
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Color getForeground() { return StudioButton.color("muted"); }
			@Override public Dimension getPreferredSize() {
				var d = super.getPreferredSize();
				if (getParent() != null && getParent().getWidth() > 0) d.width = Math.min(d.width, getParent().getWidth() / 2);
				return d;
			}
		};
		label.setBorder(new javax.swing.border.EmptyBorder(0,0,0,10));
		label.setToolTipText(label.getText());
		pianoRollView.addPropertyChangeListener("instrumentGuide", e -> {
			label.setText(pianoRollView.boundaryStatus());
			label.setToolTipText(label.getText());
		});
		var guide = new java.awt.event.MouseAdapter() {
			private boolean showing;
			private void display(String hint) {
				if (hint==null && !showing) return;
				showing = hint!=null;
				String value = showing ? hint : pianoRollView.boundaryStatus();
				if (!value.equals(label.getText())) {
					label.setText(value);
					label.setToolTipText(value);
				}
			}
			@Override public void mouseMoved(java.awt.event.MouseEvent e) { display(pianoRollView.slurHint(e)); }
			@Override public void mousePressed(java.awt.event.MouseEvent e) { display(null); }
			@Override public void mouseExited(java.awt.event.MouseEvent e) { display(null); }
		};
		pianoRollView.addMouseMotionListener(guide);
		pianoRollView.addMouseListener(guide);
		scrollPane.getViewport().addChangeListener(e -> guide.display(null));
		return label;
	}

	void refreshRail() {
		if (trackRail != null) trackRail.refresh();
	}

	void toggleSidebar() {
		if (!sidebarAvailable()) return;
		var preference = MabiIccoProperties.getInstance().trackSidebar;
		preference.set(!preference.get());
		syncSidebar();
		panel.revalidate();
		panel.repaint();
	}

	private boolean sidebarAvailable() {
		return jp.fourthline.mabiicco.VisualStyle.modern() && panel.getWidth() >= 1080 && javax.swing.UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf;
	}

	private void syncSidebar() {
		if (trackRail == null) return;
		boolean available = sidebarAvailable();
		boolean shown = available && MabiIccoProperties.getInstance().trackSidebar.get();
		panel.putClientProperty("eyeotcco.sidebarAvailable", available);
		if (trackRail.isVisible() == shown) return;
		trackRail.setVisible(shown);
		((TrackTabbedPane)tabbedPane).setRailVisible(shown);
		panel.putClientProperty("eyeotcco.sidebarShown", shown);
		refreshTrackPanelLayout();
	}

	public void setNoteAlignChanger(IntConsumer noteAlignChanger) {
		keyboardEditor.setNoteAlignChanger(noteAlignChanger);
	}

	public boolean recovery(String s) {
		boolean result = undoEdit.recover(s);
		System.out.println("recover: "+result);
		if (result) {
			documentRebuildKey = new Object();
			mmlScore = mmlScore.toGeneratedScore(false);
			undoEdit.revertState();
			updateTrackTabIcon();
			updateActivePart(false);
			updateProgramSelect();
		}
		return result;
	}

	public String getRecoveryData() {
		return undoEdit.getBackupString();
	}

	private boolean currentEditMode = true;
	@Override
	public void repaint() {
		boolean editMode = MabiIccoProperties.getInstance().enableEdit.get();
		if (currentEditMode != editMode) {
			currentEditMode = editMode;
			for (int i = 0; i < tabbedPane.getTabCount(); i++) {
				MMLTrackView view = (MMLTrackView) tabbedPane.getComponentAt(i);
				view.setVisibleMMLTextPanel(currentEditMode);
			}
			resetTrackView();
		}
		setVelocityViewEnable(editMode);
		refreshTrackPanelLayout();

		panel.repaint();
	}

	public JPanel getPanel() {
		return panel;
	}

	/** Let the real tab container follow compact card sizes, including its look-and-feel tab strip. */
	void refreshTrackPanelLayout() {
		if (tabbedPane == null) return;
		int height;
		if (MabiIccoProperties.getInstance().compactTrackPanel.get()) {
			boolean tabs = jp.fourthline.mabiicco.VisualStyle.modern() && trackRail != null && !trackRail.isVisible()
					&& javax.swing.UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf;
			for (int i = 0; i < tabbedPane.getTabCount(); i++) {
				if (tabbedPane.getComponentAt(i) instanceof MMLTrackView track) track.reserveTabSpace(tabs);
			}
			// Clear the old explicit 200px size before asking the tab UI to measure its children.
			tabbedPane.setPreferredSize(null);
			tabbedPane.invalidate();
			height = Math.max(60, tabbedPane.getPreferredSize().height);
		} else height = currentEditMode ? 200 : 60;
		tabbedPane.setPreferredSize(new Dimension(0, height));
		tabbedPane.revalidate();
		panel.revalidate();
	}

	private void initialSetView() {
		EventQueue.invokeLater(() -> {
			// (ピアノロール全体の高さ / 2) - （表示領域 / 2）＝真ん中の座標。
			int y = (pianoRollView.getTotalHeight() / 2) - (scrollPane.getHeight() / 2);

			// 初期のView位置
			scrollPane.getViewport().setViewPosition(new Point(0, y));
		});
	}

	public void initializeMMLTrack() {
		resetScorebookCuts();
		documentSessionKey = new Object();
		documentRebuildKey = new Object();
		mmlScore = new MMLScore();
		tabbedPane.removeAll();
		for (int i = 0; i < INITIAL_TRACK_COUNT; i++) {
			addMMLTrack(null);
		}

		panel.repaint();
		undoEdit.initState();
	}

	private String getNewTrackName() {
		LinkedList<String> list = new LinkedList<>();
		for (int i = 0; i <= MMLScore.MAX_TRACK; i++) {
			list.add("Track" + (i+1));
		}
		for (var track : mmlScore.getTrackList()) {
			list.remove(track.getTrackName());
		}
		return list.getFirst();
	}

	/**
	 * トラックの追加。作成したトラックを選択状態にします。
	 */
	@Override
	public void addMMLTrack(MMLTrack newTrack) {
		if (newTrack == null) {
			newTrack = new MMLTrack();
			newTrack.setProgram(MabiDLS.getInstance().defaultTrackProgram());
			newTrack.setTrackName( getNewTrackName() );
		}

		int trackIndex = mmlScore.addTrack(newTrack);
		if (trackIndex < 0) {
			return;
		}

		// トラックビューの追加
		tabbedPane.add(newTrack.getTrackName(), MMLTrackView.getInstance(trackIndex, this, this));
		tabbedPane.setSelectedIndex(trackIndex);
		updateTrackTabIcon();
		MabiDLS.getInstance().setMute(trackIndex, false);

		// エディタ更新
		updateActivePart(true);
		updateSelectedTrackAndMMLPart();
		updateProgramSelect();
	}

	/**
	 * 現在選択中のトラックを移動します.
	 * @param toIndex 移動先index
	 */
	@Override
	public void moveTrack(int toIndex) {
		int fromIndex = tabbedPane.getSelectedIndex();
		MabiDLS mabiDLS = MabiDLS.getInstance();

		boolean mute = mabiDLS.getMute(fromIndex);
		mmlScore.moveTrack(fromIndex, toIndex);

		if (fromIndex < toIndex) {
			for (int i = fromIndex; i < toIndex; i++) {
				mabiDLS.setMute(i, mabiDLS.getMute(i+1));
			}
		} else {
			for (int i = fromIndex; i > toIndex; i--) {
				mabiDLS.setMute(i, mabiDLS.getMute(i-1));
			}
		}

		mabiDLS.setMute(toIndex, mute);
		tabbedPane.setSelectedIndex(toIndex);

		resetTrackView();
		updateActivePart(false);
	}

	/**
	 * トラックの削除
	 * 現在選択中のトラックを削除します。
	 */
	public void removeMMLTrack() {
		int index = tabbedPane.getSelectedIndex();

		mmlScore.removeTrack(index);
		resetTrackView();

		// mute設定へ反映.
		for (int i = index; i < mmlScore.getTrackCount(); i++) {
			MabiDLS mabiDLS = MabiDLS.getInstance();
			mabiDLS.setMute(i, mabiDLS.getMute(i+1));
		}

		if (mmlScore.getTrackCount() == 0) {
			addMMLTrack(null);
		} else {
			// ピアノロール更新
			mainPanel.repaint();
			// エディタ更新
			updateSelectedTrackAndMMLPart();
		}

		updateActivePart(true);
	}

	private void updateTrackTabIcon() {
		refreshRail();
		int len = tabbedPane.getTabCount();

		for (int i = 0; i < len; i++) {
			tabbedPane.setIconAt(i, PartButtonIcon.getInstance(1, i));
		}
	}

	/**
	 * 再生スタート（現在のシーケンス位置を使用）
	 */
	public void startSequence() {
		startSequence(null, false);
	}

	public int rhythmSourceTick() {
		int tick = editor.rhythmSourceTick();
		return tick >= 0 ? tick : (int)getEditSequencePosition();
	}

	public MMLEditor.TickRange timeSelection() {
		return editor.timeSelection();
	}

	public void startSequence(MMLEditor.TickRange interval, boolean resume) {
		playbackIndexDirty = true;
		long cursor = pianoRollView.getSequencePosition();
		long start = interval != null && (!resume || cursor < interval.start() || cursor >= interval.end())
				? interval.start() : cursor;
		if (interval != null) pianoRollView.setSequenceTick(start);
		long request = playbackRequest.incrementAndGet();
		var score = mmlScore;
		MabiIccoExecutor.getInstance().submit(() -> {
			NanoTime time = NanoTime.start();
			var dls = MabiDLS.getInstance();
			try {
				synchronized (dls) {
					if (request != playbackRequest.get()) return;
					if (interval == null) dls.createSequenceAndStart(score, start);
					else {
						dls.createSequenceAndStart(score, start, interval.start(), interval.end());
						if (!dls.isRangeLoopActive()) throw new IllegalStateException(
								text("Cannot loop this selection.", "이 구간을 반복할 수 없습니다.", "選択範囲をループできません。"));
					}
				}
				ActionDispatcher.getInstance().showTime("play", time);
			} catch (RuntimeException failure) {
				java.awt.EventQueue.invokeLater(() -> {
					if (request != playbackRequest.get()) return;
					ActionDispatcher.getInstance().doAction(this, ActionDispatcher.STOP);
					JOptionPane.showMessageDialog(parentFrame, failure.getMessage());
				});
			}
		});
	}

	public void stopPlayback() {
		playbackRequest.incrementAndGet();
		var dls = MabiDLS.getInstance();
		synchronized (dls) {
			dls.getSequencer().stop();
			dls.clearRangeLoop();
		}
	}

	/** Commit the checked copy through the existing single-step undo stack. */
	public void applyTiming(MMLScore result) {
		if (result == mmlScore || java.util.Arrays.equals(mmlScore.getObjectState(), result.getObjectState())) return;
		documentRebuildKey = new Object();
		mmlScore = result;
		resetTrackView();
		updateSelectedTrackAndMMLPart();
		updateActivePart(false);
		restoreScorebookCutBar();
		updatePianoRollView();
	}

	/**
	 * 新規で複数のトラックをセットする。
	 */
	@Override
	public void setMMLScore(MMLScore score) {
		resetScorebookCuts();
		documentSessionKey = new Object();
		documentRebuildKey = new Object();
		mmlScore = score;

		tabbedPane.removeAll();

		int trackCount = 0;
		for (MMLTrack track : score.getTrackList()) {
			String name = track.getTrackName();
			if (name == null) {
				name = "Track"+(trackCount+1);
			}

			tabbedPane.add(name, MMLTrackView.getInstance(trackCount, this, this));
			trackCount++;
		}

		undoEdit.initState();
		initialSetView();
		pianoRollView.setSequenceTick(0);
		updateTrackTabIcon();
		updateActivePart(false);
		updateProgramSelect();

		mainPanel.repaint();
		Object openedDocument = documentSessionKey;
		if (score.getScorebookPlan() != null && score.getScorebookPlan().manual()) {
			EventQueue.invokeLater(() -> {
				if (documentSessionKey == openedDocument && !scorebookCutMode)
					ScorebookExportDialog.resumeSavedCuts(parentFrame, this);
			});
		}
	}

	/**
	 * 現在のトラックにMMLを設定する。
	 */
	@Override
	public void setMMLselectedTrack(MMLTrack mml) {
		if (mmlScore.getTrackCount() == 1) {
			mmlScore.getTempoEventList().clear();
		}
		int index = tabbedPane.getSelectedIndex();
		mmlScore.setTrack(index, mml);
		tabbedPane.setTitleAt(index, mml.getTrackName());
		refreshRail();

		// 表示を更新
		MMLTrackView view = (MMLTrackView)tabbedPane.getComponentAt(index);
		view.updateTrack();
		updateSelectedTrackAndMMLPart();
		updateActivePart(false);
	}

	/**
	 * 現在選択中のトラックを取得する。
	 * @return 選択中のMMLTrack
	 */
	public MMLTrack getSelectedTrack() {
		int index = tabbedPane.getSelectedIndex();
		if (index < 0) {
			index = 0;
		}
		return mmlScore.getTrack(index);
	}

	public PaintMode getPaintMode() {
		return pianoRollView.getPaintMode();
	}

	public void setPaintMode(PaintMode mode) {
		pianoRollView.setPaintMode(mode);
	}

	public void editTrackPropertyAction() {
		MMLTrack track = getSelectedTrack();
		new TrackPropertyPanel(track, this).showDialog(parentFrame);
		tabbedPane.setTitleAt(tabbedPane.getSelectedIndex(), track.getTrackName());
		refreshRail();
	}

	private void setViewPosition(int x) {
		JViewport viewport = scrollPane.getViewport();
		Point point = viewport.getViewPosition();
		Dimension dim = viewport.getExtentSize();
		double x1 = point.getX();
		double x2 = x1 + dim.getWidth();

		if ( (x < x1) || (x > x2) ) {
			point.setLocation(x, point.getY());
			viewport.setViewPosition(point);
		}
	}

	public void setPianoRollHeightScale(NoteHeight nh) {
		// Anchor the visible pitch, including when the whole keyboard originally fit on screen.
		JViewport viewport = scrollPane.getViewport();
		Point point = viewport.getViewPosition();
		int extent = viewport.getExtentSize().height;
		double center = (point.y + Math.min(extent, pianoRollView.getTotalHeight()) / 2.0) / pianoRollView.getNoteHeight();
		pianoRollView.setNoteHeight(nh);
		keyboardView.updateHeight();
		scrollPane.getVerticalScrollBar().setUnitIncrement(pianoRollView.getNoteHeight());
		viewport.doLayout();
		scrollPane.getRowHeader().doLayout();
		int y = (int)Math.round(center * pianoRollView.getNoteHeight() - extent / 2.0);
		point.y = Math.max(0, Math.min(y, pianoRollView.getTotalHeight() - extent));
		viewport.setViewPosition(point);
		scrollPane.repaint();
	}

	/**
	 * 表示ライン表示を現在のシーケンス位置に戻す
	 */
	public void resetViewPosition() {
		setViewPosition(pianoRollView.getSequenceX());
	}

	/**
	 * シーケンスの現在位置を先頭に戻す
	 */
	public void setStartPosition() {
		Sequencer sequencer = MabiDLS.getInstance().getSequencer();
		if (!sequencer.isRunning()) {
			setViewPosition(0);
			pianoRollView.setSequenceTick(0);
			panel.repaint();
		} else {
			MabiDLS.getInstance().seekPreview(mmlScore, 0);
		}
	}

	/**
	 * 現在のTickにシーケンスを設定する。（一時停止用）
	 */
	public void pauseTickPosition() {
		Sequencer sequencer = MabiDLS.getInstance().getSequencer();
		long tick = sequencer.getTickPosition();
		tick -= tick % MMLTicks.minimumTick();
		pianoRollView.setSequenceTick(tick);
	}

	public void inputClipBoardAction() {
		MMLInputPanel mmlInputDialog = new MMLInputPanel(parentFrame, getNewTrackName(), this);
		mmlInputDialog.showDialog();
	}

	public void mml_xImportAction() {
		new MMLXImportPanel(parentFrame, getNewTrackName(), this).showDialog();
	}

	public void mml_xExportAction() {
		var track = getSelectedTrack();
		if (!track.mmlRank().canCompose()) {
			if (!ScoreValidationDialog.beforeExport(parentFrame, this)) return;
			MMLOutputPanel.createSelectedTrackMMLSplitPanel(parentFrame, track, mmlScore).showDialog();
		}
	}

	public void outputClipBoardAction() {
		if (!ScoreValidationDialog.beforeExport(parentFrame, this)) return;
		MMLOutputPanel outputPanel = new MMLOutputPanel(parentFrame, mmlScore.getTrackList(), mmlScore);
		outputPanel.showDialog();
	}

	public void mmlImport() {
		String text = MMLInputPanel.getClipboardString();
		if (new MMLTrack().setMML(text).isEmpty()) {
			return;
		}

		getSelectedTrack().setMabiMML(text);
		resetTrackView();
		undoEdit.saveState();
		panel.repaint();
	}

	public void mmlExport() {
		if (!ScoreValidationDialog.beforeExport(parentFrame, this)) return;
		String text = getActiveTrack().getMabiMML();
		MMLOutputPanel.copyToClipboard(parentFrame, text, AppResource.appText("mml.output.done"));
	}

	private void updateSelectedTrackAndMMLPart() {
		MMLTrackView view = (MMLTrackView) tabbedPane.getSelectedComponent();
		if (view != null) {
			view.updateMuteButton();
			int program = getActivePartProgram();

			if (MabiDLS.getInstance().isRangeLoopActive()) editor.refreshRangeSelection();
			else editor.reset();

			InstClass inst = MabiDLS.getInstance().getInstByProgram(program);
			pianoRollView.setRelativeInst(inst);
			keyboardView.setRelativeInst(inst);

			mainPanel.repaint();
		}
	}

	/** Refresh sound-dependent guides without resetting selection or editing the score. */
	public void refreshCurrentInstrumentView() {
		if (tabbedPane.getSelectedComponent() == null) return;
		InstClass inst = MabiDLS.getInstance().getInstByProgram(getActivePartProgram());
		pianoRollView.setRelativeInst(inst);
		keyboardView.setRelativeInst(inst);
		mainPanel.repaint();
	}

	@Override
	public int getActiveTrackIndex() {
		return tabbedPane.getSelectedIndex();
	}

	@Override
	public int getActiveMMLPartIndex() {
		MMLTrackView view = (MMLTrackView) tabbedPane.getSelectedComponent();
		return (view != null) ? view.getSelectedMMLPartIndex() : 0;
	}

	@Override
	public MMLEventList getActiveMMLPart() {
		if (!currentEditMode) {
			return null;
		}
		MMLTrack track = getActiveTrack();
		return track.getMMLEventAtIndex(getActiveMMLPartIndex());
	}

	/**
	 * 編集時の音符基準長を設定します.
	 * @param alignTick 基準tick
	 */
	public void setEditAlign(int alignTick) {
		editor.setEditAlign(alignTick);
	}

	public PianoRollScaler getPianoRollScaler() {
		return this.pianoRollScaler;
	}

	/**
	 * MMLTrackViewのタブを再構築する.
	 * トラック追加/削除のundo, redo時に実行される.
	 */
	private void resetTrackView() {
		playbackIndexDirty = true;
		int selectedTab = tabbedPane.getSelectedIndex();
		int selectedPart = ((MMLTrackView) tabbedPane.getSelectedComponent()).getSelectedMMLPartIndex();

		tabbedPane.removeAll();
		int i = 0;
		for (MMLTrack track : mmlScore.getTrackList()) {
			tabbedPane.add(track.getTrackName(), MMLTrackView.getInstance(i, this, this));
			i++;
		}

		if (selectedTab >= i) {
			selectedTab = i-1;
		}
		if (mmlScore.getTrackCount() > 0) {
			MMLTrack track = mmlScore.getTrack(selectedTab);
			int program = track.getProgram();
			if (!InstClass.getEnablePartByProgram(program)[selectedPart]) {
				if ( (selectedPart == 3) && (track.getSongProgram() >= 0) ) {
				} else {
					selectedPart = InstClass.getFirstPartNumberOnProgram(program);
				}
			}

			tabbedPane.setSelectedIndex(selectedTab);
			((MMLTrackView) tabbedPane.getSelectedComponent()).setSelectMMLPartOfIndex(selectedPart);
			updateTrackTabIcon();
		}
	}

	public void undo() {
		if (undoEdit.canUndo()) {
			var time = NanoTime.start();
			undoEdit.undo();
			documentRebuildKey = new Object();
			mmlScore = mmlScore.toGeneratedScore(false);
			resetTrackView();
			updateSelectedTrackAndMMLPart();
			updateActivePart(false);
			restoreScorebookCutBar();
			ActionDispatcher.getInstance().showTime("undo", time);
		}
	}

	public void redo() {
		if (undoEdit.canRedo()) {
			var time = NanoTime.start();
			undoEdit.redo();
			documentRebuildKey = new Object();
			mmlScore = mmlScore.toGeneratedScore(false);
			resetTrackView();
			updateSelectedTrackAndMMLPart();
			updateActivePart(false);
			restoreScorebookCutBar();
			ActionDispatcher.getInstance().showTime("redo", time);
		}
	}

	public void nextStepTimeTo(boolean next) {
		int tick = (int) pianoRollView.getSequencePlayPosition();
		tick = Measure.nextMeasure(mmlScore, tick, next);
		Sequencer sequencer = MabiDLS.getInstance().getSequencer();
		if (!sequencer.isRunning()) {
			pianoRollView.setSequenceTick(tick);
			panel.repaint();
		} else {
			// 移動先のテンポに設定する.
			MabiDLS.getInstance().seekPreview(mmlScore, tick);
		}

		updatePianoRollView();
	}

	public void partChange() {
		MMLPartChangePanel panel = new MMLPartChangePanel(parentFrame, this, editor);
		panel.showDialog();
	}

	@Override
	public void stateChanged(ChangeEvent e) {
		Object sourceObject = e.getSource();
		if (sourceObject == tabbedPane) {
			updateSelectedTrackAndMMLPart();
			refreshTrackPanelLayout();
		}
	}

	@Override
	public void actionPerformed(ActionEvent arg0) {
		updateSelectedTrackAndMMLPart();
	}

	@Override
	public void generateActiveTrack() {
		// 単一のTrackだけを更新したいところであるが, 整合性を保つために全体をGenerateする. 
		updateActivePart(true);
	}

	@Override
	public void updateActivePart(boolean generate) {
		playbackIndexDirty = true;
		NanoTime time = NanoTime.start();
		if (generate) {
			try {
				mmlScore.generateAll();
			} catch (MMLExceptionList | MMLVerifyException e) {
				showErrMessage(mmlScore, e);
				System.err.println("REVERT: " + e.getMessage());
				undoEdit.revertState();
				documentRebuildKey = new Object();
				editor.reset();
			}
			panel.repaint();
		}

		updateAllMMLPart();
		ActionDispatcher.getInstance().showTime("update", time);
	}

	private void updateAllMMLPart() {
		playbackIndexDirty = true;
		if (tabbedPane.getTabCount() != mmlScore.getTrackCount()) {
			resetTrackView();
			updateProgramSelect();
		}
		// すべての全パートMMLテキストを更新します. 
		int count = tabbedPane.getTabCount();
		for (int i = 0; i < count; i++) {
			MMLTrackView view = (MMLTrackView) tabbedPane.getComponentAt(i);
			view.updateTrack();
		}

		refreshRail();
		if (!refreshPlayingRange()) MabiDLS.getInstance().updateMidiControl(mmlScore);
		undoEdit.saveState();
		panel.repaint();
	}

	@Override
	public void updateActiveTrackProgram(int trackIndex, int program, int songProgram) {
		var track = mmlScore.getTrack(trackIndex);
		int oldProgram = track.getProgram();
		track.setProgram(program);
		track.setSongProgram(songProgram);

		if (trackIndex == getActiveTrackIndex()) {
			editor.refreshRangeSelection();
			refreshCurrentInstrumentView();
		}
		if (MMLTrack.percussionMotionFix.apply(oldProgram) != MMLTrack.percussionMotionFix.apply(program)) {
			// 打楽器モーション補正の値が変わる場合はMML再生成する.
			generateActiveTrack();
		} else {
			undoEdit.saveState();
			refreshPlayingRange();
		}
		if (!MabiDLS.getInstance().isRangeLoopActive()) updateProgramSelect();
	}

	@Override
	public boolean selectTrackOnExistNote(int note, int tickOffset) {
		PaintMode mode = pianoRollView.getPaintMode();
		int activeTrackIndex = tabbedPane.getSelectedIndex();
		int trackCount = mmlScore.getTrackCount();
		for (int i = 0; i < trackCount; i++) {
			int partIndex = 0;
			int trackIndex = (i + activeTrackIndex) % trackCount;
			MMLTrack track = mmlScore.getTrack(trackIndex);
			if ( (mode == PaintMode.ALL_TRACK) || 
					( (mode == PaintMode.ACTIVE_TRACK) && (track == getSelectedTrack()))) {
				for (MMLEventList eventList : track.getMMLEventList()) {
					MMLNoteEvent noteEvent = eventList.searchOnTickOffset(tickOffset);
					if ( (noteEvent != null) && (note == noteEvent.getNote()) ) {
						tabbedPane.setSelectedIndex(trackIndex);
						MMLTrackView view = (MMLTrackView) tabbedPane.getSelectedComponent();
						view.setSelectMMLPartOfIndex(partIndex);
						updateSelectedTrackAndMMLPart();
						return true;
					}
					partIndex++;
				}
			}
		}

		return false;
	}

	public void switchTrack(boolean toNext) {
		int count = tabbedPane.getTabCount();
		if (count < 2) return;
		int next = tabbedPane.getSelectedIndex() + (toNext ? 1 : -1);
		// The tab change listener updates the editor and selected instrument once.
		tabbedPane.setSelectedIndex(Math.floorMod(next, count));
	}

	public void switchMMLPart(boolean toNext) {
		if (tabbedPane.getSelectedComponent() instanceof MMLTrackView view) {
			int previous = view.getSelectedMMLPartIndex();
			view.switchMMLPart(toNext);
			if (previous != view.getSelectedMMLPartIndex()) updateSelectedTrackAndMMLPart();
		}
	}

	public IFileState getFileState() {
		return undoEdit;
	}

	public IEditState getEditState() {
		return editor;
	}

	public long getEditSequencePosition() {
		return pianoRollView.getSequencePosition();
	}

	/** Enter cut selection on the real piano roll; the score and tempo header stay intact. */
	public void beginScorebookCuts(List<Integer> cuts, int selectedTick, Consumer<List<Integer>> onChange, Runnable done) {
		beginScorebookCuts(cuts, selectedTick, onChange, done, null);
	}

	public void beginScorebookCuts(List<Integer> cuts, int selectedTick, Consumer<List<Integer>> onChange, Runnable done,
			Supplier<ScorebookCharacterCounter.Input> countInput) {
		if (!javax.swing.SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
		var sequencer = MabiDLS.getInstance().getSequencer();
		if (sequencer != null && sequencer.isRunning()) return;
		if (scorebookCutMode) stopScorebookCuts();
		if (scorebookCutBar == null) initializeScorebookCutControls();
		scorebookCutChanged = null;
		var plan = mmlScore.getScorebookPlan();
		if (plan == null ? !cuts.isEmpty() : !plan.cuts().equals(cuts))
			ScorebookExportDialog.commitCutEdit(this, cuts);
		scorebookCutBar.setCuts(cuts);
		scorebookCutBar.setSelectedTick(selectedTick);
		scorebookCutDocument = documentSessionKey;
		scorebookCutChanged = onChange;
		scorebookCutFinished = done;
		scorebookPreviousPaintMode = pianoRollView.getPaintMode();
		pianoRollView.setPaintMode(PaintMode.ALL_TRACK);
		scorebookCutMode = true;
		scorebookColumnHeader.add(scorebookCutBar, BorderLayout.NORTH);
		scorebookColumnHeader.add(columnView, BorderLayout.CENTER);
		scrollPane.setColumnHeaderView(scorebookColumnHeader);
		mainPanel.add(scorebookCutToolbar, BorderLayout.NORTH);
		pianoRollView.setScorebookOverlayPainter(scorebookCutBar::paintOverlay);
		scorebookCutBar.setEditingEnabled(true);
		if (countInput != null) scorebookCharacterCounter = new ScorebookCharacterCounter(scorebookCutBar, countInput,
				this::getMMLScore, () -> { scorebookColumnHeader.revalidate(); mainPanel.revalidate(); mainPanel.repaint(); });
		scorebookCutTimer.start();
		refreshScorebookCutControls();
		mainPanel.revalidate(); mainPanel.repaint();
		if (selectedTick >= 0) focusScorebookPosition(selectedTick);
	}

	/** Record one complete gesture, including the part assignments used to split the score. */
	public void commitScorebookPlan(MMLScore.ScorebookPlan plan, List<List<Integer>> groups) {
		List<MMLTrack> tracks = mmlScore.getTrackList();
		if (groups != null && groups.size() != tracks.size()) throw new IllegalArgumentException("Track count changed");
		boolean changed = !plan.equals(mmlScore.getScorebookPlan());
		if (groups != null) {
			for (int i = 0; i < tracks.size(); i++) {
				if (!tracks.get(i).getScorebookGroups().equals(groups.get(i))) {
					tracks.get(i).setScorebookGroups(groups.get(i));
					changed = true;
				}
			}
		}
		if (changed) {
			mmlScore.setScorebookPlan(plan);
			undoEdit.saveState();
		}
	}

	private void restoreScorebookCutBar() {
		if (!scorebookCutMode) return;
		var plan = mmlScore.getScorebookPlan();
		if (scorebookCharacterCounter != null) scorebookCharacterCounter.invalidateSnapshot();
		scorebookCutBar.setCuts(plan == null ? List.of() : plan.cuts());
	}

	private void initializeScorebookCutControls() {
		scorebookCutBar = new ScorebookCutBar(pianoRollView, this::getMMLScore, editor::getEditAlign,
				cuts -> ScorebookExportDialog.commitCutEdit(this, cuts), this::scorebookCutSelectionChanged);
		scorebookCutBar.useDocumentUndo(undoEdit::canUndo, this::undo);
		scorebookCutBar.setEditGuard(this::canEditScorebookCuts);
		scorebookColumnHeader = new JPanel(new BorderLayout()) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getPreferredSize() {
				return new Dimension(pianoRollView.getWidth(), columnView.getPreferredSize().height + scorebookCutBar.getPreferredSize().height);
			}
		};
		scorebookCutToolbar = new JPanel(new BorderLayout(8, 0));
		scorebookCutToolbar.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
		JPanel caption = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
		caption.add(new JLabel(text("Cut score", "악보 자르기", "楽譜をカット")));
		scorebookCutCount = new JLabel(); caption.add(scorebookCutCount);
		caption.add(new JLabel(text("Click to add or remove · Drag to select a range", "클릭: 추가·해제 · 드래그: 구간 선택", "クリックで追加・解除、ドラッグで範囲選択")));
		scorebookCutToolbar.add(caption, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
		scorebookCutUndo = new JButton(text("Undo", "되돌리기", "元に戻す"));
		scorebookCutDone = new JButton(text("Split", "분할하기", "分割する"));
		scorebookCutClose = new JButton(text("Close", "닫기", "閉じる"));
		scorebookCutRemoveInvalid = new JButton(text("Clear out-of-range cuts", "범위 밖 선 지우기", "範囲外の分割線を削除"));
		for (JButton button : List.of(scorebookCutUndo, scorebookCutDone, scorebookCutClose, scorebookCutRemoveInvalid))
			button.setFocusable(false);
		scorebookCutRemoveInvalid.setVisible(false);
		buttons.add(scorebookCutRemoveInvalid); buttons.add(scorebookCutUndo); buttons.add(scorebookCutDone); buttons.add(scorebookCutClose);
		scorebookCutToolbar.add(buttons, BorderLayout.EAST);
		scorebookCutUndo.addActionListener(event -> { if (canEditScorebookCuts()) scorebookCutBar.undo(); });
		scorebookCutRemoveInvalid.addActionListener(event -> { if (canEditScorebookCuts()) scorebookCutBar.removeSelected(); });
		scorebookCutDone.addActionListener(event -> {
			if (!canEditScorebookCuts()) return;
			Object document = documentSessionKey;
			Runnable finish = scorebookCutFinished;
			scorebookCutSelectionChanged();
			stopScorebookCuts();
			EventQueue.invokeLater(() -> { if (documentSessionKey == document && finish != null) finish.run(); });
		});
		scorebookCutClose.addActionListener(event -> stopScorebookCuts());
		pianoRollScaler.addChangeScaleListener(position -> {
			if (scorebookCutMode) { scorebookColumnHeader.revalidate(); scorebookColumnHeader.repaint(); }
		});
	}

	private boolean canEditScorebookCuts() {
		var sequencer = MabiDLS.getInstance().getSequencer();
		return scorebookCutMode && scorebookCutDocument == documentSessionKey
				&& (sequencer == null || !sequencer.isRunning());
	}

	private void scorebookCutSelectionChanged() {
		if (scorebookCutMode && scorebookCutDocument == documentSessionKey && scorebookCutChanged != null)
			scorebookCutChanged.accept(scorebookCutBar.cuts());
		if (scorebookCharacterCounter != null) scorebookCharacterCounter.selectionChanged();
		refreshScorebookCutControls();
		pianoRollView.repaint();
	}

	private void refreshScorebookCutControls() {
		if (!scorebookCutMode || scorebookCutBar == null) return;
		if (scorebookCharacterCounter != null) scorebookCharacterCounter.poll();
		boolean enabled = canEditScorebookCuts();
		scorebookCutBar.setEditingEnabled(enabled);
		scorebookCutUndo.setEnabled(enabled && scorebookCutBar.canUndo());
		scorebookCutRemoveInvalid.setVisible(scorebookCutBar.isSelectedCutOutsideScore());
		scorebookCutRemoveInvalid.setEnabled(enabled);
		scorebookCutDone.setEnabled(enabled);
		int count = scorebookCutBar.cuts().size();
		scorebookCutCount.setText(text("Cuts: %d · Pages: %d", "%d곳 · %d장", "%dか所・%dページ").formatted(count, count + 1));
		scorebookColumnHeader.revalidate(); scorebookCutBar.repaint();
	}

	public boolean isScorebookCutMode() { return scorebookCutMode; }
	public int getScorebookCutPosition() { return scorebookCutBar == null ? (int)getEditSequencePosition() : scorebookCutBar.selectedTick(); }

	public void stopScorebookCuts() {
		scorebookCutTimer.stop();
		if (scorebookCharacterCounter != null) { scorebookCharacterCounter.close(); scorebookCharacterCounter = null; }
		if (!scorebookCutMode) return;
		scorebookCutMode = false;
		scorebookCutChanged = null;
		scorebookCutFinished = null;
		scorebookCutDocument = null;
		pianoRollView.setScorebookOverlayPainter(null);
		if (pianoRollView.getPaintMode() == PaintMode.ALL_TRACK && scorebookPreviousPaintMode != null)
			pianoRollView.setPaintMode(scorebookPreviousPaintMode);
		mainPanel.remove(scorebookCutToolbar);
		scrollPane.setColumnHeaderView(columnView);
		mainPanel.revalidate(); mainPanel.repaint();
	}

	private void resetScorebookCuts() {
		stopScorebookCuts();
		scorebookCutChanged = null; scorebookCutFinished = null; scorebookCutDocument = null;
		if (scorebookCutBar != null) scorebookCutBar.setCuts(List.of());
	}

	/** Reveal a scorebook cut for listening/editing, without changing notes or selection. */
	public boolean focusScorebookPosition(int tick) {
		if (tick < 0 || tick > mmlScore.getTotalTickLengthWithAll()) return false;
		var sequencer = MabiDLS.getInstance().getSequencer();
		if (sequencer != null && sequencer.isRunning()) return false;
		pianoRollView.setSequenceTick(tick);
		JViewport viewport = scrollPane.getViewport();
		Dimension extent = viewport.getExtentSize();
		Point point = viewport.getViewPosition();
		int x = pianoRollView.convertTicktoX(tick);
		int maximumX = Math.max(0, pianoRollView.getWidth() - extent.width);
		point.x = Math.max(0, Math.min(maximumX, x - extent.width / 3));
		viewport.setViewPosition(point);
		UIUtils.viewportSetPositionWorkaround(viewport, point);
		panel.repaint();
		return true;
	}

	/** Select an audited part and reveal its exact time/pitch without editing the score. */
	public boolean focusValidationIssue(ScoreValidation.Issue issue) {
		if (issue == null || issue.trackIndex() < 0 || issue.trackIndex() >= mmlScore.getTrackCount()
				|| issue.trackIndex() >= tabbedPane.getTabCount()) return false;
		var sequencer = MabiDLS.getInstance().getSequencer();
		if (sequencer != null && sequencer.isRunning()) return false;
		tabbedPane.setSelectedIndex(issue.trackIndex());
		MMLTrackView trackView = (MMLTrackView) tabbedPane.getSelectedComponent();
		if (issue.partIndex() >= 0 && issue.partIndex() < 4) {
			trackView.setSelectMMLPartOfIndex(issue.partIndex());
		}
		updateSelectedTrackAndMMLPart();
		if (issue.partIndex() < 0 || issue.partIndex() >= 4 || issue.tick() < 0) {
			panel.repaint();
			return true;
		}
		var part = mmlScore.getTrack(issue.trackIndex()).getMMLEventAtIndex(issue.partIndex());
		MMLNoteEvent target = null;
		for (MMLNoteEvent note : part.getMMLNoteEventList()) {
			if (note.getTickOffset() == issue.tick() && (issue.note() == Integer.MIN_VALUE || note.getNote() == issue.note())) {
				target = note;
				break;
			}
		}
		if (target == null) {
			for (MMLNoteEvent note : part.getMMLNoteEventList()) {
				if (note.getTickOffset() <= issue.tick() && note.getEndTick() > issue.tick()
						&& (issue.note() == Integer.MIN_VALUE || note.getNote() == issue.note())) {
					target = note;
					break;
				}
			}
		}
		editor.selectNote(target);
		pianoRollView.setSequenceTick(issue.tick());
		JViewport viewport = scrollPane.getViewport();
		Dimension extent = viewport.getExtentSize();
		Point point = viewport.getViewPosition();
		int x = pianoRollView.convertTicktoX(issue.tick());
		int pitch = target == null ? issue.note() : target.getNote();
		int y = pitch >= -1 && pitch < 108 ? pianoRollView.convertNote2Y(pitch) : point.y + extent.height / 2;
		int maximumX = Math.max(0, pianoRollView.getWidth() - extent.width);
		int maximumY = Math.max(0, pianoRollView.getHeight() - extent.height);
		point.setLocation(Math.max(0, Math.min(maximumX, x - extent.width / 3)),
				Math.max(0, Math.min(maximumY, y - extent.height / 2)));
		viewport.setViewPosition(point);
		UIUtils.viewportSetPositionWorkaround(viewport, point);
		panel.repaint();
		return true;
	}

	public void addTicks(boolean isMeasure) {
		int tickPosition = (int) pianoRollView.getSequencePosition();
		mmlScore.addTicks(tickPosition, isMeasure);
		updateActivePart(true);
	}

	public void removeTicks(boolean isMeasure) {
		int tickPosition = (int) pianoRollView.getSequencePosition();
		mmlScore.removeTicks(tickPosition, isMeasure);
		updateActivePart(true);
	}

	// PianoRoll, Sequence系の描画を行うスレッドを開始します.
	private final PlaybackWindow playbackWindow = new PlaybackWindow();
	private volatile boolean playbackIndexDirty = true;
	private int previousFrame = -1;

	private void startSequenceThread() {
		Timer timer = new Timer(25, (t) -> {
			if (MabiDLS.getInstance().getSequencer().isRunning()) {
				updatePianoRollView(true);
			} else if (previousFrame >= 0) {
				previousFrame = -1;
				playbackWindow.clear();
				scrollPane.repaint();
			}
		});
		timer.setInitialDelay(500);
		timer.start();
	}

	@Override
	public void updatePianoRollView() {
		updatePianoRollView(false);
	}

	private void updatePianoRollView(boolean updateSequenceBar) {
		JViewport viewport = scrollPane.getViewport();
		Point point = viewport.getViewPosition();
		int note = pianoRollView.convertY2Note(point.y)-1;
		updatePianoRollView(note, updateSequenceBar);
	}

	@Override
	public void updatePianoRollView(int note) {
		updatePianoRollView(note, false);
	}

	public enum ScrollFollowMode implements SettingButtonGroupItem {
		NORMAL {
			@Override
			protected int nextPosition(MMLSeqView p, Point point, int curPositionTick, int curPositionX, Dimension dim) {
				int positionX = point.x;
				int x1 = point.x;
				var measure = new Measure(p.mmlScore, curPositionTick);
				int measuredPositionX = p.pianoRollView.convertTicktoX(measure.measuredTick());
				int x2 = p.pianoRollView.convertTicktoX(Measure.measuredTick(p.mmlScore, (int)p.pianoRollView.convertXtoTick(x1 + dim.width) - measure.getMeasureTick()));
				if ( (x1 > curPositionX) || (x1 + dim.width < curPositionX) ) {
					positionX = curPositionX;
				} else if (measuredPositionX > x2) {
					if (dim.width > p.pianoRollView.convertTicktoX(measure.getMeasureTick())) {
						if (p.pianoRollView.getWidth() - dim.width > x1) {
							positionX = measuredPositionX;
						}
					}
				}
				return positionX;
			}
		},
		FIX {
			@Override
			protected int nextPosition(MMLSeqView p, Point point, int curPositionTick, int curPositionX, Dimension dim) {
				return Math.min(Math.max(0, curPositionX - dim.width / 5), p.pianoRollView.getWidth() - dim.width);
			}
		};
		@Override
		public String getButtonName() {
			return name().toLowerCase();
		}
		protected abstract int nextPosition(MMLSeqView p, Point point, int curPositionTick, int curPositionX, Dimension dim);
	}

	private void updatePianoRollView(int note, boolean updateSequenceBar) {
		if (!updateSequenceBar) mainPanel.repaint();

		pianoRollView.updateRunningSequencePosition();
		int curPositionTick = (int) pianoRollView.getSequencePlayPosition();
		int curPositionX = pianoRollView.convertTicktoX(curPositionTick);
		JViewport viewport = scrollPane.getViewport();
		Point point = viewport.getViewPosition();
		Dimension dim = viewport.getExtentSize();

		// 次の移動位置
		int positionX = MabiIccoProperties.getInstance().scrollFollowMode.get().nextPosition(this, point, curPositionTick, curPositionX, dim);

		long positionY = pianoRollView.convertNote2Y(note);
		int y1 = point.y;
		int y2 = y1 + dim.height - pianoRollView.getNoteHeight() * 2;
		if (positionY < y1) {
		} else if (positionY > y2) {
			positionY -= dim.height;
			positionY += pianoRollView.getNoteHeight() * 2;
		} else {
			positionY = point.y;
		}
		boolean moved = point.x != positionX || point.y != positionY;
		if (moved || !updateSequenceBar) {
			point.setLocation(positionX, positionY);
			viewport.setViewPosition(point);
			UIUtils.viewportSetPositionWorkaround(viewport, point);
		}
		if (updateSequenceBar) {
			if (playbackIndexDirty) {
				playbackIndexDirty = false;
				playbackWindow.clear();
				previousFrame = -1;
			}
			if (moved || previousFrame < 0 || scorebookCutMode) {
				scrollPane.repaint();
			} else if (previousFrame != curPositionTick) {
				if (playbackWindow.damage(mmlScore, previousFrame, curPositionTick)) {
					int left = Math.max(point.x, pianoRollView.convertTicktoX(playbackWindow.span[0]) - 5);
					int right = Math.min(point.x + dim.width, pianoRollView.convertTicktoX(playbackWindow.span[1]) + 6);
					if (right > left) pianoRollView.repaint(left, point.y, right - left, dim.height);
				} else {
					pianoRollView.repaint();
				}
				columnView.repaint();
				keyboardView.repaint();
			}
			previousFrame = curPositionTick;
		}
	}

	@Override
	public int getActivePartProgram() {
		MMLTrackView view = (MMLTrackView) tabbedPane.getSelectedComponent();
		MMLTrack track = getSelectedTrack();
		if (view != null) {
			int part = view.getSelectedMMLPartIndex();
			if (part == 3) {
				return MabiDLS.getInstance().selectSongProgram(track.getProgram(), track.getSongProgram());
			}

			return track.getProgram();
		}

		return 0;
	}

	private final java.util.concurrent.atomic.AtomicLong mixRequest = new java.util.concurrent.atomic.AtomicLong();

	/** Coalesce quick edits. A queued mix change must never resume a paused or replaced preview. */
	private boolean refreshPlayingRange() {
		var dls = MabiDLS.getInstance();
		if (!dls.isRangeLoopActive()) return false;
		long playback = playbackRequest.get();
		long mix = mixRequest.incrementAndGet();
		var score = mmlScore;
		MabiIccoExecutor.getInstance().submit(() -> {
			if (mix != mixRequest.get() || playback != playbackRequest.get()) return;
			try {
				dls.refreshRangeMix(score, () -> mix == mixRequest.get() && playback == playbackRequest.get());
			} catch (RuntimeException failure) {
				EventQueue.invokeLater(() -> {
					if (mix == mixRequest.get() && playback == playbackRequest.get()) {
						JOptionPane.showMessageDialog(parentFrame, failure.getMessage());
					}
				});
			}
		});
		return true;
	}

	public void commitTrackVolume(MMLTrack track, int volume) {
		if (track != getSelectedTrack() || volume == track.getVolume()) return;
		track.setVolume(volume);
		MabiDLS.getInstance().setTrackVolume(getActiveTrackIndex(), volume);
		undoEdit.saveState();
	}

	private void updateProgramSelect() {
		MabiIccoExecutor.getInstance().submit(() -> MabiDLS.getInstance().loadRequiredInstruments(mmlScore));
	}

	public void showKeyboardInput() {
		editor.reset();
		repaint();
		keyboardEditor.setVisible(true);
	}

	public void setScaleColor(ScaleColor scaleColor) {
		pianoRollView.setScaleColor(scaleColor);
		pianoRollView.repaint();
	}

	@Override
	public long getSequencePosition() {
		return pianoRollView.getSequencePlayPosition();
	}

	public void mmlTextEditor() {
		if (MabiDLS.getInstance().getSequencer().isRunning()) {
			return;
		}
		try {
			new MMLTextEditor(parentFrame, this, pianoRollView).showDialog();
		} catch (MMLExceptionList e) {
			showErrMessage(mmlScore, e);
		}
	}

	private void setVelocityViewEnable(boolean editMode) {
		boolean b = MabiIccoProperties.getInstance().velocityEditor.get() && editMode;
		if (b != velocityScrollPane.isVisible()) {
			velocityScrollPane.setVisible(b);
			mainPanel.revalidate();
			mainPanel.repaint();
		}
	}

	private void showErrMessage(MMLScore score, Exception e) {
		var errView = new MMLErrView(score);
		EventQueue.invokeLater(() -> {
			String msg = AppResource.appText("fail.mml_modify") + "\n" + e.getLocalizedMessage();
			String options[] = { "OK", "detail" };
			int r = JOptionPane.showOptionDialog(parentFrame, msg, AppResource.getAppTitle(), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
			if (r == 1) {
				errView.showMMLErrList(parentFrame);
			}
		});
	}
}
