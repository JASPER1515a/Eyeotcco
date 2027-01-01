/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.ui.editor;

import static jp.fourthline.mabiicco.AppLanguage.text;


import java.awt.Cursor;
import java.awt.Frame;
import java.awt.IllegalComponentStateException;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import javax.swing.event.MouseInputListener;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.IEditState;
import jp.fourthline.mabiicco.IEditStateObserver;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.IPlayNote;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.TieBoundarySettings;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mabiicco.ui.MainFrame;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLTrack;


public final class MMLEditor implements MouseInputListener, IEditState, IEditContext, IEditAlign {

	private EditMode editMode = EditMode.SELECT;
	// Keep the entire Alt gesture out of the normal move/resize/double-click path.
	private boolean tieGesture;
	private Point altRangeAnchor;
	private MMLEventList rangePart;
	private int rangeStart, rangeEnd;
	private boolean rangeDragging;
	private boolean suppressTieClick;
	private final TieLimitNotice tieLimitNotice = new TieLimitNotice();

	// 編集選択中のノート
	private final ArrayList<MMLNoteEvent> selectedNote = new ArrayList<>();
	// 編集中のdetachノートリスト
	private final ArrayList<MMLNoteEvent> detachedNote = new ArrayList<>();

	// 編集align (tick base)
	private int editAlign = 48;

	private IEditStateObserver editObserver;

	private final PianoRollView pianoRollView;
	private final IPlayNote notePlayer;
	private final IMMLManager mmlManager;

	private final JPopupMenu popupMenu = new JPopupMenu();
	private final VelocityChangeMenu velocityChangeMenu;
	private final JMenuItem createTupletMenu;
	private final JMenuItem addSelectedTiesMenu;
	private final JMenuItem removeSelectedTiesMenu;

	private final Frame parentFrame;

	private final EditorAction editorAction;

	private static final String MMLEVENT_PREFIX = "MMLEVENT@";

	@Override
	public void changeEditTool(EditTool tool) {
		changeState(tool.getEditMode());
		setCursor(tool.getCursor());
	}

	public MMLEditor(Frame parentFrame, IPlayNote notePlayer, PianoRollView pianoRoll, IMMLManager mmlManager) {
		this.notePlayer = notePlayer;
		this.pianoRollView = pianoRoll;
		this.mmlManager = mmlManager;
		this.parentFrame = parentFrame;
		this.editorAction = new EditorAction(this, mmlManager, pianoRoll, notePlayer, this::tickAlign);

		pianoRoll.setSelectNote(selectedNote);
		pianoRoll.addMouseInputListener(this);

		editMode.enter(this);

		velocityChangeMenu = new VelocityChangeMenu(popupMenu,
				() -> popupTargetNote.getVelocity(),
				t -> {
					// 音量コマンド挿入.
					mmlManager.getActiveMMLPart().setVelocityCommand(popupTargetNote, t);
					mmlManager.generateActiveTrack();
				},
				t -> {
					// 選択したノートの音量を変更する.
					for (MMLNoteEvent n : selectedNote) {
						n.setVelocity(t);
					}
					mmlManager.generateActiveTrack();
				});
		newPopupMenu(AppResource.appText("part_change"), ActionDispatcher.PART_CHANGE);
		popupMenu.add(new JSeparator());
		newPopupMenu(AppResource.appText("edit.select_previous_all"), ActionDispatcher.SELECT_PREVIOUS_ALL);
		newPopupMenu(AppResource.appText("edit.select_after_all"), ActionDispatcher.SELECT_AFTER_ALL);
		newPopupMenu(AppResource.appText("edit.select_all_same_pitch"), ActionDispatcher.SELECT_ALL_SAME_PITCH);
		newPopupMenu(AppResource.appText("edit.select_all_same_volume"), ActionDispatcher.SELECT_ALL_SAME_VOLUME);
		newPopupMenu(AppResource.appText("menu.rangeLoop"), ActionDispatcher.RANGE_LOOP);
		newPopupMenu(RhythmEditor.CAPTURE, ActionDispatcher.SAVE_RHYTHM);
		popupMenu.add(new JSeparator());
		addSelectedTiesMenu = new JMenuItem(text("Add slurs between selected notes", "선택한 노트 사이 이음줄 추가", "選択した音符間にスラーを追加"));
		addSelectedTiesMenu.addActionListener(event -> editSelectedTiesFromMenu(true));
		popupMenu.add(addSelectedTiesMenu);
		removeSelectedTiesMenu = new JMenuItem(text("Remove slurs between selected notes", "선택한 노트 사이 이음줄 해제", "選択した音符間のスラーを解除"));
		removeSelectedTiesMenu.addActionListener(event -> editSelectedTiesFromMenu(false));
		popupMenu.add(removeSelectedTiesMenu);
		popupMenu.add(new JSeparator());
		newPopupMenu(AppResource.appText("edit.set_temp_mute"), ActionDispatcher.SET_TEMP_MUTE);
		newPopupMenu(AppResource.appText("edit.unset_temp_mute"), ActionDispatcher.UNSET_TEMP_MUTE);
		newPopupMenu(AppResource.appText("edit.unset_temp_mute_all"), ActionDispatcher.UNSET_TEMP_MUTE_ALL);
		popupMenu.add(new JSeparator());
		createTupletMenu = newPopupMenu(AppResource.appText("edit.convert_tuplet"), ActionDispatcher.CONVERT_TUPLET);
		newPopupMenu(AppResource.appText("menu.delete"), ActionDispatcher.DELETE, AppResource.appText("menu.delete.icon"));
		newPopupMenu(AppResource.appText("note.properties"), ActionDispatcher.NOTE_PROPERTY);

		// laf変更反映対応
		ActionDispatcher.getInstance().addUpdateUIComponent(popupMenu);
	}

	public void setEditAlign(int alignTick) {
		editAlign = alignTick;
	}

	@Override
	public int getEditAlign() {
		return editAlign;
	}

	/**
	 * スタート位置に合わせてアライメントする
	 * @param tick
	 * @return
	 */
	private long tickAlign(long tick) {
		MMLTrack t = mmlManager.getActiveTrack();
		int activePartIndex = mmlManager.getActiveMMLPartIndex();
		int startOffset = t.getStartOffset(activePartIndex);
		int commonStartOffset = t.getCommonStartOffset();
		if ( (startOffset <= commonStartOffset) && (tick >= commonStartOffset) ) {
			startOffset = commonStartOffset;
		}
		return tick - (tick - startOffset) % editAlign;
	}

	/** 
	 * Editor reset
	 */
	public void reset() {
		popupTargetNote = null;
		altRangeAnchor = null;
		rangeDragging = false;
		applyAreaSelect();
		selectNote(null);
		if (editObserver != null) {
			editObserver.notifyUpdateEditState();
		}
	}

	public boolean selectNote(MMLNoteEvent noteEvent) {
		return selectNote(noteEvent, false);
	}

	private boolean selectNote(MMLNoteEvent noteEvent, boolean multiSelect) {
		if (noteEvent == null) {
			clearSelectionRange();
			selectedNote.clear();
		} else if (!multiSelect) {
			if (!selectedNote.contains(noteEvent)) {
				selectedNote.clear();
				selectedNote.add(noteEvent);
			}
		} else {
			if (!selectedNote.contains(noteEvent)) {
				selectedNote.add(noteEvent);
			} else {
				selectedNote.remove(noteEvent);
			}
			return false;
		}
		return true;
	}

	/**
	 * @param noteEvent1
	 * @param noteEvent2
	 * @param lookNote falseの場合は、tickOffset間にあるすべてのノートが選択される. trueの場合はnote情報もみて判定する.
	 * @param selectMode  trueの場合は反転モードON。すでに選択されているノートの場合は選択解除する
	 * @param hadNotes    追加選択しているノートのリスト
	 */
	private void selectMultipleNote(MMLNoteEvent noteEvent1, MMLNoteEvent noteEvent2, boolean lookNote, boolean selectMode) {
		int[] note = {
				noteEvent1.getNote(),
				noteEvent2.getNote()
		};
		int[] tickOffset = {
				noteEvent1.getTickOffset(),
				noteEvent2.getTickOffset()
		};

		Arrays.sort(note);
		Arrays.sort(tickOffset);

		if (!lookNote) {
			note[0] = 0;
			note[1] = 108;
		}

		selectedNote.clear();
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		for (MMLNoteEvent noteEvent : editEventList.getMMLNoteEventList()) {
			if ( (noteEvent.getNote() >= note[0]) && (noteEvent.getNote() <= note[1]) 
					&& (noteEvent.getEndTick() > tickOffset[0])
					&& (noteEvent.getTickOffset() <= tickOffset[1]) ) {
				if (!selectMode || !detachedNote.contains(noteEvent)) {
					selectedNote.add(noteEvent);
				}
			} else if (detachedNote.contains(noteEvent)) {
				selectedNote.add(noteEvent);
			}
		}
	}

	/**
	 * ポイント上にあるアクティブパートのノートを得る
	 * @param point
	 * @return   ポイント上にアクティブパートのノートがなければ nullを返す.
	 */
	private MMLNoteEvent pointToNote(Point point) {
		if (point != null) {
			if (point.y > pianoRollView.getTotalHeight()) {
				return null;
			}

			MMLEventList editEventList = mmlManager.getActiveMMLPart();
			if (editEventList == null) {
				return null;
			}

			int note = pianoRollView.convertY2Note(point.y);
			long tickOffset = pianoRollView.convertXtoTick(point.x);
			MMLNoteEvent noteEvent = editEventList.searchOnTickOffset(tickOffset);
			if ((noteEvent != null) && (noteEvent.getNote() == note)) {
				return noteEvent;
			}
		}
		return null;
	}

	/**
	 * @param point  nullのときはクリアする.
	 */
	@Override
	public boolean selectNoteByPoint(Point point, int selectModifiers) {
		if (point == null) {
			return selectNote(null);
		} else {
			MMLNoteEvent noteEvent = pointToNote(point);
			if (noteEvent == null) {
				return true;
			}

			if ( (selectedNote.size() == 1) && ((selectModifiers & InputEvent.SHIFT_DOWN_MASK) != 0) ) {
				selectMultipleNote(selectedNote.get(0), noteEvent, false, false);
				return false;
			} else {
				return selectNote(noteEvent, ((selectModifiers & InputEvent.CTRL_DOWN_MASK) != 0));
			}
		}
	}

	/**
	 * 指定されたPointに新しいノートを作成する.
	 * 作成されたNoteは、選択状態になる.
	 */
	@Override
	public void newMMLNoteAndSelected(Point p) {
		editorAction.newNoteAction(p);
	}

	/**
	 * 選択状態のノート、ノート長を更新する（ノート挿入時）
	 */
	@Override
	public void updateSelectedNoteAndTick(Point p, boolean updateNote, boolean alignment) {
		if (selectedNote.size() <= 0) {
			return;
		}
		pianoRollView.onViewScrollPoint(p);
		MMLNoteEvent noteEvent = selectedNote.get(0);
		int note = pianoRollView.convertY2Note(p.y);
		long tickOffset = pianoRollView.convertXtoTick(p.x);
		long alignedTickOffset = alignment ? tickAlign(tickOffset+editAlign) : tickOffset;
		long newTick = (alignedTickOffset - noteEvent.getTickOffset());
		if (newTick < 0) {
			newTick = 0;
		}
		if (updateNote) {
			noteEvent.setNote(note);
		}
		if (editMode == EditMode.LENGTH && !detachedNote.isEmpty()) {
			noteEvent.restoreTieNotationFrom(detachedNote.get(0));
		}
		noteEvent.setTick((int)newTick);
		// ノート情報表示
		pianoRollView.setPaintNoteInfo(!alignment ? noteEvent : null);
		notePlayer.playNote(noteEvent.getNote(), noteEvent.getVelocity());
	}

	@Override
	public void detachSelectedMMLNote() {
		detachedNote.clear();
		for (MMLNoteEvent noteEvent : selectedNote) {
			detachedNote.add(noteEvent.clone());
		}
	}
	/**
	 * 選択状態のノートを移動する
	 * 
	 * --------------------------------------------------------------
	 * | shiftOption | alignment |  function                        |
	 * --------------------------------------------------------------
	 * |    false    |   false   |アライメントなしで移動する                 |
	 * |    false    |   true    |NoteAlign設定に基づいて移動する(default)|
	 * |    true     |   false   |横方向固定でオクターブ単位でノート移動する    |
	 * |    true     |   true    |横方向固定でノート変更のみで移動する       |
	 * --------------------------------------------------------------
	 */
	@Override
	public void moveSelectedMMLNote(Point start, Point p, boolean shiftOption, boolean alignment, boolean octaveAlign, boolean showInfo) {
		int startOffset = mmlManager.getActiveMMLPartStartOffset();
		pianoRollView.onViewScrollPoint(p);
		long startTick = pianoRollView.convertXtoTick(start.x);
		long targetTick = pianoRollView.convertXtoTick(p.x);
		int pivNote = pianoRollView.convertY2Note(start.y);
		int noteDelta = pianoRollView.convertY2Note(p.y) - pivNote;
		long tickOffsetDelta = targetTick - startTick;
		long alignedTickOffsetDelta = tickOffsetDelta;
		if (shiftOption) {
			alignedTickOffsetDelta = 0;
			if (octaveAlign) {
				noteDelta += (noteDelta >= 0) ? 5 : -5;
				noteDelta -= noteDelta % 12;
			}
		} else {
			if (alignment) {
				alignedTickOffsetDelta -= (tickOffsetDelta % editAlign);
			} else {
				System.out.print("");
			}
		}
		if (detachedNote.get(0).getTickOffset() + alignedTickOffsetDelta < startOffset) {
			alignedTickOffsetDelta = startOffset - detachedNote.get(0).getTickOffset();
		}

		int velocity = detachedNote.get(0).getVelocity();
		for (int i = 0; i < selectedNote.size(); i++) {
			MMLNoteEvent note1 = detachedNote.get(i);
			MMLNoteEvent note2 = selectedNote.get(i);
			note2.setNote(note1.getNote() + noteDelta);
			note2.setTickOffset(note1.getTickOffset() + (int)alignedTickOffsetDelta);
			if ( (note1.getTickOffset() <= startTick) && (note1.getEndTick() > startTick) ) {
				velocity = note2.getVelocity();
				// ノート情報表示
				pianoRollView.setPaintNoteInfo(showInfo ? note2 : null);
			}
		}

		notePlayer.playNote( pivNote + noteDelta, velocity );
	}

	@Override
	public void editLengthSelectedMMLNote(Point start, Point p, boolean alignment) {
		if (selectedNote.size() == 1) {
			updateSelectedNoteAndTick(p, false, alignment);
		} else {
			editorAction.editLengthAction(start, p, alignment, selectedNote, detachedNote);
		}
	}

	@Override
	public void cancelEdit() {
		int i = 0;
		for (MMLNoteEvent noteEvent : selectedNote) {
			MMLNoteEvent revertNote = detachedNote.get(i++);
			noteEvent.setNote(revertNote.getNote());
			noteEvent.setTickOffset(revertNote.getTickOffset());
			noteEvent.setTick(revertNote.getTick());
			noteEvent.restoreTieNotationFrom(revertNote);
		}
		detachedNote.clear();
	}

	/**
	 * 編集選択中のノートをイベントリストに反映する.
	 * @param select trueの場合は選択状態を維持する.
	 */
	@Override
	public void applyEditNote(boolean select) {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		// A move/resize reuses the same objects. Preserve links across the temporary
		// removal only when their original endpoints are still immediate neighbours.
		List<MMLNoteEvent[]> ties = snapshotTies(editEventList);
		List<MMLNoteEvent[]> deferred = new ArrayList<>();
		MMLNoteEvent previous = null;
		for (var note : editEventList.getMMLNoteEventList()) {
			if (previous != null && previous.hasDeferredTieTo(note)) deferred.add(new MMLNoteEvent[]{previous, note});
			previous = note;
		}
		Set<MMLNoteEvent> pitchEdits = Collections.newSetFromMap(new IdentityHashMap<>());
		if (detachedNote.size() == selectedNote.size()) {
			for (int i = 0; i < selectedNote.size(); i++)
				if (selectedNote.get(i).getNote() != detachedNote.get(i).getNote()) pitchEdits.add(selectedNote.get(i));
		}
		selectedNote.forEach(note -> editEventList.deleteMMLEvent(note));
		selectedNote.forEach(note -> editEventList.addMMLNoteEvent(note));
		restoreTies(editEventList, ties);
		for (var pair : deferred) {
			if (editEventList.getTieSuccessor(pair[0]) == pair[1]) pair[0].deferTieTo(pair[1]);
			else if (pair[0].hasDeferredTieTo(pair[1])) pair[0].setTieToNext(false);
		}
		recheckPitchEdits(editEventList, pitchEdits);
		if (!select) {
			selectNote(null);
		}
		notePlayer.offNote();
		mmlManager.generateActiveTrack();
	}

	private List<MMLNoteEvent[]> snapshotTies(MMLEventList part) {
		List<MMLNoteEvent[]> ties = new ArrayList<>();
		for (MMLNoteEvent note : part.getMMLNoteEventList()) {
			if (!note.isTieToNext()) continue;
			MMLNoteEvent next = part.getTieSuccessor(note);
			if (next != null) ties.add(new MMLNoteEvent[] { note, next });
		}
		return ties;
	}

	private void restoreTies(MMLEventList part, List<MMLNoteEvent[]> ties) {
		for (MMLNoteEvent[] tie : ties) {
			if (part.getTieSuccessor(tie[0]) == tie[1]) tie[0].setTieToNext(true);
		}
	}

	@Override
	public void setCursor(Cursor cursor) {
		pianoRollView.setCursor(cursor);
	}

	@Override
	public void areaSelectingAction(Point startPoint, Point point) {
		int x1 = startPoint.x;
		int x2 = point.x;
		if (x1 > x2) {
			x2 = startPoint.x;
			x1 = point.x;
		}
		int y1 = startPoint.y;
		int y2 = Math.min(point.y, pianoRollView.getTotalHeight());
		if (y1 > y2) {
			y2 = startPoint.y;
			y1 = point.y;
		}
		Rectangle rect = new Rectangle(x1, y1, (x2-x1), (y2-y1));
		pianoRollView.setSelectingArea(rect);

		int note1 = pianoRollView.convertY2Note( y1 );
		int tickOffset1 = (int)pianoRollView.convertXtoTick( x1 );
		int note2 = pianoRollView.convertY2Note( y2 );
		int tickOffset2 = (int)pianoRollView.convertXtoTick( x2 );

		selectMultipleNote(
				new MMLNoteEvent(note1, 0, tickOffset1, 0),
				new MMLNoteEvent(note2, 0, tickOffset2, 0), true, true);
	}

	@Override
	public void applyAreaSelect() {
		pianoRollView.setSelectingArea(null);
	}

	/**
	 * Editスタートポイントがノート上であるかどうかを判定する.
	 * @param point
	 * @return ノート上の場合はtrue.
	 */
	@Override
	public boolean onExistNote(Point point) {
		return pointToNote(point) != null;
	}

	/**
	 * pointの位置で他トラックにノートが配置されていれば、アクティブパートを変更します.
	 * @param point
	 * @return アクティブパートを変更した場合はtrue.
	 */
	@Override
	public boolean selectTrackOnExistNote(Point point) {
		if (onExistNote(point)) {
			return false;
		}
		int note = pianoRollView.convertY2Note( point.y );
		int tickOffset = (int)pianoRollView.convertXtoTick( point.x );
		return mmlManager.selectTrackOnExistNote(note, tickOffset);
	}

	/**
	 * 音価編集位置にあるかどうかを判定する.
	 * @param point
	 * @return
	 */
	@Override
	public boolean isEditLengthPosition(Point point) {
		int note = pianoRollView.convertY2Note( point.y );
		int tickOffset = (int)pianoRollView.convertXtoTick( point.x );
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return false;
		}
		MMLNoteEvent noteEvent = editEventList.searchOnTickOffset( tickOffset );

		if ( (noteEvent != null) && (noteEvent.getNote() == note) ) {
			return noteEvent.getEndTick() <= tickOffset + (noteEvent.getTick() / 5);
		}

		return false;
	}

	/**
	 * Edit状態を変更する.
	 * @param nextMode
	 */
	@Override
	public EditMode changeState(EditMode nextMode) {
		if (editMode != nextMode) {
			editMode.exit(this);
			editMode = nextMode;
			editMode.enter(this);
		}

		return nextMode;
	}

	@Override
	public void mouseClicked(MouseEvent e) {
		if (suppressTieClick || e.isAltDown()) {
			suppressTieClick = false;
			e.consume();
			return;
		}
		if (SwingUtilities.isLeftMouseButton(e)) {
			if (e.getClickCount() == 2) {
				noteProperty();
			}
		}
	}

	@Override
	public void mouseEntered(MouseEvent e) {}

	@Override
	public void mouseExited(MouseEvent e) {}

	@Override
	public void mousePressed(MouseEvent e) {
		if (SwingUtilities.isRightMouseButton(e)) {
			popupTargetNote = null;
			if (e.isAltDown() && editMode == EditMode.SELECT) {
				altRangeAnchor = e.getPoint();
				rangeDragging = false;
				e.consume();
				return;
			}
			if (!onExistNote(e.getPoint())) clearSelectionRange();
		} else if (!e.isAltDown()) {
			clearSelectionRange();
		}
		suppressTieClick = false;
		if (e.isAltDown() && SwingUtilities.isLeftMouseButton(e) &&
				(editMode == EditMode.SELECT || editMode == EditMode.SPLIT || editMode == EditMode.GLUE)) {
			tieGesture = true;
			suppressTieClick = true;
			e.consume();
			toggleTieAt(e.getPoint(), e.isShiftDown());
			pianoRollView.repaint();
			return;
		}
		if (e.getY() > pianoRollView.getTotalHeight()) {
			return;
		}
		editMode.pressEvent(this, e);
		pianoRollView.repaint();
	}

	@Override
	public void mouseReleased(MouseEvent e) {
		if (altRangeAnchor != null && SwingUtilities.isRightMouseButton(e)) {
			updateAltRange(e.getPoint());
			Point anchor = altRangeAnchor;
			altRangeAnchor = null;
			if (rangeDragging) {
				applyAreaSelect();
				// A rest in this part can still contain music on other tracks.
				rangeDragging = false;
			} else if (onExistNote(anchor)) {
				selectNoteByPoint(anchor, 0);
				showPopupMenu(anchor);
			} else {
				selectNote(null);
			}
			e.consume();
			pianoRollView.repaint();
			if (editObserver != null) editObserver.notifyUpdateEditState();
			return;
		}
		if (tieGesture) {
			tieGesture = false;
			e.consume();
			pianoRollView.setPaintNoteInfo(null);
			pianoRollView.repaint();
			if (editObserver != null) editObserver.notifyUpdateEditState();
			return;
		}
		editMode.releaseEvent(this, e);
		pianoRollView.setPaintNoteInfo(null);
		pianoRollView.repaint();
		editObserver.notifyUpdateEditState();
	}

	@Override
	public void mouseDragged(MouseEvent e) {
		if (altRangeAnchor != null) {
			updateAltRange(e.getPoint());
			e.consume();
			return;
		}
		if (tieGesture) {
			e.consume();
			return;
		}
		editMode.executeEvent(this, e);
		pianoRollView.repaint();
	}

	private void clearSelectionRange() {
		rangePart = null;
		pianoRollView.setSelectionRange(null, 0, 0);
	}

	// Alt + right drag selects an interval at every pitch. Keep its limits
	// separately so repeated pitch and volume filters use the original range.
	private void updateAltRange(Point point) {
		if (!rangeDragging && altRangeAnchor.distance(point) < 4) return;
		rangeDragging = true;
		int left = Math.max(0, Math.min(altRangeAnchor.x, point.x));
		int right = Math.max(left + 1, Math.max(altRangeAnchor.x, point.x));
		rangeStart = (int) pianoRollView.convertXtoTick(left);
		rangeEnd = Math.max(rangeStart + 1, (int) pianoRollView.convertXtoTick(right));
		bindSelectionRange();
	}

	/** Preserve the absolute selection when a new instrument changes the available parts. */
	public void refreshRangeSelection() {
		if (rangePart == null || mmlManager.getActiveMMLPart() == null) {
			reset();
			return;
		}
		if (rangePart == mmlManager.getActiveMMLPart()) return;
		popupTargetNote = null;
		altRangeAnchor = null;
		rangeDragging = false;
		bindSelectionRange();
		if (editObserver != null) editObserver.notifyUpdateEditState();
	}

	private void bindSelectionRange() {
		rangePart = mmlManager.getActiveMMLPart();
		selectedNote.clear();
		if (rangePart != null) {
			for (var note : rangePart.getMMLNoteEventList()) {
				if (inRange(note)) selectedNote.add(note);
			}
		}
		pianoRollView.setSelectionRange(rangePart, rangeStart, rangeEnd);
		pianoRollView.repaint();
	}

	private boolean inRange(MMLNoteEvent note) {
		return note.getTickOffset() < rangeEnd && note.getEndTick() > rangeStart;
	}

	@Override
	public void mouseMoved(MouseEvent e) {
		if (e.isAltDown()) {
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			return;
		}
		editMode.executeEvent(this, e);
	}

	private void showTieMessage(String message) {
		if (parentFrame instanceof MainFrame frame) {
			frame.setStatusText(message);
		}
	}

	private void showTieLimit(int added, int skipped) {
		String warning = text("Intervals skipped at timbre boundaries: %d.", "음색 한계로 %d구간을 건너뛰었습니다.", "音色の制限により%d区間をスキップしました。").formatted(skipped);
		String message = added > 0 ? text("Slurs added: %d · ", "이음줄 %d개 연결 · ", "接続したスラー：%d件・").formatted(added) + warning : warning;
		showTieMessage(message);
		tieLimitNotice.showAt(pianoRollView, message);
	}

	/** An explicit tie never stretches a note or fills an existing rest. */
	private void toggleTieAt(Point point, boolean removeOnly) {
		if (point.x < 0 || point.y < 0) return;
		if (MabiDLS.getInstance().getSequencer().isRunning()) {
			showTieMessage(text("Stop playback before editing slurs with Alt+click.",
			        "재생을 멈춘 뒤 Alt+클릭으로 이음줄을 편집하세요.",
			        "再生を停止してからAlt＋クリックでスラーを編集してください。"));
			return;
		}
		MMLNoteEvent note = pointToNote(point);
		MMLEventList part = mmlManager.getActiveMMLPart();
		if (note == null || part == null || note.getNote() < -1) {
			showTieMessage(text("Alt+click a note in this part to connect it to the next note with &.",
			        "현재 파트의 노트를 Alt+클릭하면 다음 노트와 &로 연결합니다.",
			        "現在のパートの音符をAlt＋クリックすると、次の音符に&でつなぎます。"));
			return;
		}
		Set<MMLNoteEvent> selection = selectedNoteIdentities();
		if (selection.size() > 1 && selection.contains(note)) {
			editSelectedTies(part, selection, !removeOnly);
			return;
		}
		MMLNoteEvent next = part.getTieSuccessor(note);
		if (removeOnly && !note.isTieToNext() && !note.hasDeferredTieTo(next)) {
			showTieMessage(text("This note has no & connection to the next note.",
			        "이 노트에서 다음 음으로 이어지는 & 이음줄이 없습니다.",
			        "この音符から次の音符への&接続がありません。"));
			return;
		}
		if (!note.isTieToNext() && next == null) {
			showTieMessage(text("No adjacent note follows. A connection cannot cross a rest or the end of the part.",
			        "바로 이어지는 다음 노트가 없습니다. 마지막 음이나 쉼표를 건너뛰는 연결은 만들지 않습니다.",
			        "隣接する次の音符がありません。休符をまたいだり、末尾の音符からつなぐことはできません。"));
			return;
		}
		boolean enabled = !removeOnly && !note.isTieToNext();
		if (enabled && pianoRollView.crossesInstrumentTieBoundary(note.getNote(), next.getNote())) {
			if (!note.hasDeferredTieTo(next)) {
				note.deferTieTo(next);
				mmlManager.updateActivePart(false);
			}
			showTieLimit(0, 1);
			return;
		}
		note.setTieToNext(enabled);
		selectNote(null);
		selectNote(note);
		mmlManager.generateActiveTrack();
		if (editObserver != null) editObserver.notifyUpdateEditState();
		if (!enabled) {
			showTieMessage(text("Removed the & connection.", "& 이음줄을 해제했습니다.", "&接続を解除しました。"));

		} else {
			showTieMessage(text("Added the & connection. Alt+click the same note to remove it.",
			        "& 이음줄을 추가했습니다. 같은 노트를 Alt+클릭하면 해제합니다.",
			        "&接続を追加しました。同じ音符をAlt＋クリックすると解除できます。"));
		}
	}

	private void recheckPitchEdits(MMLEventList part, Set<MMLNoteEvent> changed) {
		if (changed.isEmpty()) return;
		var result = new TiePitchUpdate();
		result.apply(part, changed, pianoRollView::crossesInstrumentTieBoundary);
		showPitchUpdate(result);
	}

	void showPitchUpdate(TiePitchUpdate result) {
		if (result.blocked > 0) showTieLimit(result.restored, result.blocked);
		else if (result.restored > 0) showTieMessage(text("Slurs restored after resolving timbre limits: %d.",
		        "음색 한계가 풀려 이음줄 %d개를 연결했습니다.",
		        "音色の制限が外れ、スラー%d件を再接続しました。").formatted(result.restored));
		pianoRollView.repaint();
	}

	private Set<MMLNoteEvent> selectedNoteIdentities() {
		Set<MMLNoteEvent> selection = Collections.newSetFromMap(new IdentityHashMap<>());
		selection.addAll(selectedNote);
		return selection;
	}

	private void editSelectedTiesFromMenu(boolean enabled) {
		MMLEventList part = mmlManager.getActiveMMLPart();
		if (part != null) editSelectedTies(part, selectedNoteIdentities(), enabled);
		updateTieMenuState();
		pianoRollView.repaint();
	}

	/** Add and remove operate only on endpoint pairs inside the selection. */
	private void editSelectedTies(MMLEventList part, Set<MMLNoteEvent> selection, boolean enabled) {
		if (MabiDLS.getInstance().getSequencer().isRunning()) {
			showTieMessage(text("Stop playback before editing slurs.", "재생을 멈춘 뒤 이음줄을 편집하세요.", "再生を停止してからスラーを編集してください。"));
			return;
		}
		List<MMLNoteEvent> notes = part.getMMLNoteEventList();
		int eligible = 0;
		int changed = 0;
		int skipped = 0;
		boolean newlyDeferred = false;
		for (int i = 0; i + 1 < notes.size(); i++) {
			MMLNoteEvent from = notes.get(i);
			MMLNoteEvent to = notes.get(i + 1);
			if (!selection.contains(from) || !selection.contains(to) ||
					from.getNote() < -1 || to.getNote() < -1 || from.getEndTick() != to.getTickOffset()) continue;
			eligible++;
			boolean linked = from.isTieToNext() && part.getTieSuccessor(from) == to;
			if (enabled && !linked && pianoRollView.crossesInstrumentTieBoundary(from.getNote(), to.getNote())) {
				if (!from.hasDeferredTieTo(to)) {
					from.deferTieTo(to);
					newlyDeferred = true;
				}
				skipped++;
				continue;
			}
			if (enabled ? !linked : from.isTieToNext() || from.hasDeferredTieTo(to)) {
				from.setTieToNext(false);
				if (enabled) from.setTieToNext(true);
				changed++;
			}
		}
		if (eligible == 0) {
			showTieMessage(text("No selected notes are adjacent. Connections cannot skip a rest or an unselected note.",
			        "선택한 노트 중 바로 맞닿은 두 음이 없습니다. 쉼표나 선택하지 않은 노트는 건너뛰지 않습니다.",
			        "選択した音符に隣り合う2音がありません。休符や未選択の音符を飛び越えてつなぐことはできません。"));
			return;
		}
		if (changed == 0 && skipped > 0) {
			if (newlyDeferred) mmlManager.updateActivePart(false);
			showTieLimit(0, skipped);
			return;
		}
		if (changed == 0) {
			showTieMessage(enabled ? text("All adjacent selected notes are already connected with &.",
			        "선택한 노트 사이는 이미 모두 &로 연결되어 있습니다.",
			        "選択された隣接音符はすでにすべて&で接続されています。") : text("There are no & connections to remove between the selected notes.",
			        "선택한 노트 사이에 해제할 & 이음줄이 없습니다.",
			        "選択した音符間に解除できる&接続がありません。"));
			return;
		}
		mmlManager.generateActiveTrack();
		if (editObserver != null) editObserver.notifyUpdateEditState();
		if (skipped > 0) showTieLimit(changed, skipped);
		else showTieMessage(text("& connections between selected notes: ", "선택한 노트 사이의 & 이음줄 ", "選択した音符間の&接続を") + changed + (enabled ? text(" added.", "개를 추가했습니다.", "件追加しました。") : text(" removed.", "개를 해제했습니다.", "件解除しました。")));
	}

	private void updateTieMenuState() {
		boolean canAdd = false;
		boolean canRemove = false;
		MMLEventList part = mmlManager.getActiveMMLPart();
		if (part != null && !MabiDLS.getInstance().getSequencer().isRunning()) {
			Set<MMLNoteEvent> selection = selectedNoteIdentities();
			List<MMLNoteEvent> notes = part.getMMLNoteEventList();
			for (int i = 0; i + 1 < notes.size(); i++) {
				MMLNoteEvent from = notes.get(i), to = notes.get(i + 1);
				if (!selection.contains(from) || !selection.contains(to) ||
						from.getNote() < -1 || to.getNote() < -1 || from.getEndTick() != to.getTickOffset()) continue;
				boolean linked = from.isTieToNext() && part.getTieSuccessor(from) == to;
				canAdd |= !linked;
				canRemove |= linked || from.hasDeferredTieTo(to);
			}
		}
		addSelectedTiesMenu.setEnabled(canAdd);
		removeSelectedTiesMenu.setEnabled(canRemove);
	}

	@Override
	public boolean hasSelectedNote() {
		return !(selectedNote.isEmpty());
	}

	@Override
	public boolean isSelectedNote(MMLNoteEvent event) {
		// Equal-valued notes can belong to different parts.
		for (MMLNoteEvent note : selectedNote) if (note == event) return true;
		return false;
	}

	/** 連続した複数のノートが選択されているかどうかを判定する */
	@Override
	public boolean hasSelectedMultipleConsecutiveNotes() {
		if (selectedNote.size() >= 2) {
			List<MMLNoteEvent> activePart = mmlManager.getActiveMMLPart().getMMLNoteEventList();
			int index = 0;
			for (int i = 0; i < selectedNote.size()-1; i++) {
				for ( ; (index < activePart.size()-1) && (activePart.get(index) != selectedNote.get(i)); index++ );
				if ((index < activePart.size()-1) && (activePart.get(index+1).equals(selectedNote.get(i+1)))) {
					return true;
				}
			}
		}

		return false;
	}

	/** 音符間の休符を削除する */
	@Override
	public void removeRestsBetweenNotes() {
		List<MMLNoteEvent> activePart = mmlManager.getActiveMMLPart().getMMLNoteEventList();
		int index = 0;
		for (int i = 0; i < selectedNote.size()-1; i++) {
			for ( ; (index < activePart.size()-1) && (activePart.get(index) != selectedNote.get(i)); index++ );
			if ((index < activePart.size()-1) && (activePart.get(index+1).equals(selectedNote.get(i+1)))) {
				MMLNoteEvent note = activePart.get(index);
				note.setTick(activePart.get(index+1).getTickOffset()-note.getTickOffset());
			}
		}

		selectNote(null);
		editObserver.notifyUpdateEditState();
		mmlManager.generateActiveTrack();
	}

	/**
	 * 選択されたノートを指定数上下させる
	 * @param value
	 */
	private void selectedNoteUpDown(int value) {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		for (MMLNoteEvent noteEvent : selectedNote) {
			var note = noteEvent.getNote() + value;
			if ( (note < -1) || (note >= 108) ) {
				// 移動後に1つでも範囲外となる場合は処理しない.
				return;
			}
		}
		selectedNote.forEach(t -> t.setNote(t.getNote() + value));
		recheckPitchEdits(editEventList, selectedNoteIdentities());
		mmlManager.updateActivePart(true);
	}

	@Override
	public void octaveUp() {
		selectedNoteUpDown(12);
	}

	@Override
	public void octaveDown() {
		selectedNoteUpDown(-12);
	}

	@Override
	public void setEditStateObserver(IEditStateObserver observer) {
		this.editObserver = observer;
	}

	/**
	 * クリップボードからMMLデータを取得する
	 */
	private MMLEventList fromClipBoard() {
		MMLEventList clipEventList = null;
		Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
		try {
			String str = (String) clipboard.getData(DataFlavor.stringFlavor);
			if ( (str != null) && str.startsWith(MMLEVENT_PREFIX)) {
				clipEventList = new MMLEventList(str.substring(MMLEVENT_PREFIX.length()));
			}
		} catch (UnsupportedFlavorException | IOException e) {}

		return clipEventList;
	}

	/**
	 * クリップボードへMMLデータを設定する
	 * @param eventList     設定するMMLデータ.
	 */
	private void toClipBoard(MMLEventList eventList) {
		try {
			Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
			StringSelection selection = new StringSelection(MMLEVENT_PREFIX + eventList.getInternalMMLString());
			clipboard.setContents(selection, selection);
		} catch (MMLExceptionList e) {}
	}

	@Override 
	public boolean canPaste() {
		MMLEventList clipEventList = fromClipBoard();
		if (clipEventList == null) {
			return false;
		}
		return clipEventList.getMMLNoteEventList().size() != 0;
	}

	@Override
	public void paste(long startTick) {
		pasteNotes(fromClipBoard(), startTick);
	}

	private void pasteNotes(MMLEventList clipEventList, long startTick) {
		if (clipEventList == null || clipEventList.isEmpty()) return;
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		selectNote(null);
		int delta = (int)( startTick - clipEventList.getMMLNoteEventList().get(0).getTickOffset() );
		var profile = TieBoundarySettings.profileFor(mmlManager.getActiveTrack(), mmlManager.getActiveMMLPartIndex());
		for (MMLNoteEvent addNote : insertCopiedNotes(clipEventList, clipEventList.getMMLNoteEventList(), editEventList, delta, profile)) {
			selectNote(addNote, true);
		}

		editObserver.notifyUpdateEditState();
		mmlManager.updateActivePart(true);
	}

	@Override
	public void selectedCut() {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		MMLEventList clipEventList = snapshotSelectedNotes();
		for (MMLNoteEvent noteEvent : selectedNote) {
			editEventList.deleteMMLEvent(noteEvent);
		}

		toClipBoard(clipEventList);
		selectNote(null);
		editObserver.notifyUpdateEditState();
		mmlManager.updateActivePart(true);
	}

	@Override
	public void selectedCopy() {
		MMLEventList clipEventList = snapshotSelectedNotes();

		toClipBoard(clipEventList);
		editObserver.notifyUpdateEditState();
	}

	/** Clipboard generation may normalize dangling ties; never mutate the score. */
	private MMLEventList snapshotSelectedNotes() {
		MMLEventList snapshot = new MMLEventList("");
		MMLEventList source = mmlManager.getActiveMMLPart();
		if (source != null) insertCopiedNotes(source, selectedNote, snapshot, 0, null);
		return snapshot;
	}

	/** A clipboard snapshot has no destination profile and keeps all selected endpoint pairs. */
	static List<MMLNoteEvent> insertCopiedNotes(MMLEventList source, List<MMLNoteEvent> selected,
			MMLEventList destination, int delta, GameInstrumentBoundaries.Profile destinationProfile) {
		Set<MMLNoteEvent> selection = Collections.newSetFromMap(new IdentityHashMap<>());
		selection.addAll(selected);
		Map<MMLNoteEvent, MMLNoteEvent> copies = new IdentityHashMap<>();
		Map<MMLNoteEvent, MMLNoteEvent> links = new IdentityHashMap<>();
		List<MMLNoteEvent> orderedCopies = new ArrayList<>();
		for (MMLNoteEvent original : source.getMMLNoteEventList()) {
			if (!selection.contains(original)) continue;
			MMLNoteEvent copy = original.clone();
			copy.setTieToNext(false);
			copy.setTickOffset(original.getTickOffset() + delta);
			copies.put(original, copy);
			orderedCopies.add(copy);
			if (original.isTieToNext()) {
				MMLNoteEvent next = source.getTieSuccessor(original);
				if (next != null && selection.contains(next)) links.put(original, next);
			}
		}
		for (MMLNoteEvent copy : orderedCopies) destination.addMMLNoteEvent(copy);
		for (var link : links.entrySet()) {
			MMLNoteEvent from = copies.get(link.getKey());
			MMLNoteEvent to = copies.get(link.getValue());
			if (destination.getTieSuccessor(from) == to
					&& (destinationProfile == null || !destinationProfile.crosses(from.getNote(), to.getNote()))) {
				from.setTieToNext(true);
			}
		}
		destination.normalizeTies();
		return orderedCopies;
	}

	@Override
	public void selectedDelete() {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		for (MMLNoteEvent noteEvent : selectedNote) {
			editEventList.deleteMMLEvent(noteEvent);
		}

		selectNote(null);
		editObserver.notifyUpdateEditState();
		mmlManager.updateActivePart(true);
	}

	@Override
	public void noteProperty() {
		if (selectedNote.isEmpty()) {
			return;
		}

		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList != null) {
			new MMLNotePropertyPanel(selectedNote.toArray(new MMLNoteEvent[selectedNote.size()]), editEventList).showDialog(parentFrame);
			mmlManager.generateActiveTrack();
		}
	}

	@Override
	public void selectAll() {
		clearSelectionRange();
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList != null) {
			selectedNote.clear();
			selectedNote.addAll(editEventList.getMMLNoteEventList());
		}
	}

	@Override
	public void selectPreviousAll() {
		clearSelectionRange();
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList != null) {
			selectedNote.clear();
			for (MMLNoteEvent note : editEventList.getMMLNoteEventList()) {
				if (note.getTickOffset() <= popupTargetNote.getTickOffset()) {
					selectedNote.add(note);
				} else {
					break;
				}
			}
		}
	}

	@Override
	public void selectAfterAll() {
		clearSelectionRange();
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList != null) {
			selectedNote.clear();
			for (MMLNoteEvent note : editEventList.getMMLNoteEventList()) {
				if (note.getTickOffset() >= popupTargetNote.getTickOffset()) {
					selectedNote.add(note);
				}
			}
		}
	}

	@Override
	public void selectAllSamePitch() {
		selectMatchingPopupNote(MMLNoteEvent::getNote);
	}

	@Override
	public void selectAllSameVolume() {
		selectMatchingPopupNote(MMLNoteEvent::getVelocity);
	}

	private void selectMatchingPopupNote(ToIntFunction<MMLNoteEvent> valueOf) {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null || popupTargetNote == null ||
				editEventList.searchOnTickOffset(popupTargetNote.getTickOffset()) != popupTargetNote) return;
		int value = valueOf.applyAsInt(popupTargetNote);
		selectedNote.clear();
		for (MMLNoteEvent note : editEventList.getMMLNoteEventList()) {
			if ((rangePart != editEventList || inRange(note)) && valueOf.applyAsInt(note) == value) {
				selectedNote.add(note);
			}
		}
	}

	@Override
	public void setTempMute(boolean mute) {
		for (MMLNoteEvent noteEvent : selectedNote) {
			noteEvent.setMute(mute);
		}
		pianoRollView.repaint();
	}

	@Override
	public void setTempMuteAll() {
		for (MMLTrack track : mmlManager.getMMLScore().getTrackList()) {
			for (var eventList : track.getMMLEventList()) {
				for (var notes : eventList.getMMLNoteEventList()) {
					notes.setMute(false);
				}
			}
		}
		pianoRollView.repaint();
	}

	@Override
	public void convertTuplet() {
		MMLEventList editEventList = mmlManager.getActiveMMLPart();
		if (editEventList == null) {
			return;
		}
		int size = selectedNote.size();
		if (size < 3) {
			return;
		}

		selectedNote.sort(Comparator.comparingInt(t -> t.getTickOffset()));
		int startTick = selectedNote.get(0).getTickOffset();
		int tick = selectedNote.get(size-1).getEndTick() - startTick;
		List<MMLNoteEvent[]> ties = snapshotTies(editEventList);
		for (MMLNoteEvent noteEvent : selectedNote) {
			editEventList.deleteMMLEvent(noteEvent);
		}
		for (int i = 0; i < size; i++) {
			var noteEvent = selectedNote.get(i);
			int t1 = tick * i / size;
			int t2 = tick * (i+1) / size;
			noteEvent.setTickOffset(t1+startTick);
			noteEvent.setTick(t2-t1);
			editEventList.addMMLNoteEvent(noteEvent);
		}
		restoreTies(editEventList, ties);

		selectNote(null);
		editObserver.notifyUpdateEditState();
		mmlManager.updateActivePart(true);
	}

	public record TickRange(int start, int end) {}

	public TickRange timeSelection() {
		return rangePart != null && rangePart == mmlManager.getActiveMMLPart() && rangeEnd > rangeStart
				? new TickRange(rangeStart, rangeEnd) : null;
	}

	public TickRange selectedRange(MMLEventList from, MMLEventList to) {
		if (selectedNote.size() == 0) {
			return null;
		}
		MMLNoteEvent startNote = selectedNote.stream().min(Comparator.comparingInt(t -> t.getTickOffset())).get();
		MMLNoteEvent endNote = selectedNote.stream().max(Comparator.comparingInt(t -> t.getEndTick())).get();
		int startTick = from.getAlignmentStartTick(to, startNote.getTickOffset());
		int endTick = from.getAlignmentEndTick(to, endNote.getEndTick());
		return new TickRange(startTick, endTick);
	}

	public void changePart(MMLEventList from, MMLEventList to, boolean useSelectedNoteList, ChangePartAction action) {
		int startTick = 0;
		int endTick;
		if (useSelectedNoteList && (selectedNote.size() > 0) ) {
			var range = selectedRange(from, to);
			startTick = range.start();
			endTick = range.end();
		} else {
			endTick = (int) from.getTickLength();
			int toEndTick = (int) to.getTickLength();
			if (endTick < toEndTick) {
				endTick = toEndTick;
			}			
		}

		switch (action) {
		case SWAP:
			from.swap(to, startTick, endTick);
			break;
		case MOVE:
			from.move(to, startTick, endTick);
			break;
		case COPY:
			from.copy(to, startTick, endTick);
			break;
		default:
		}
	}

	public enum ChangePartAction {
		SWAP, MOVE, COPY
	}

	private JMenuItem newPopupMenu(String name, String command) {
		JMenuItem menu = new JMenuItem(name);
		menu.addActionListener(ActionDispatcher.getInstance());
		menu.setActionCommand(command);
		popupMenu.add(menu);
		return menu;
	}

	private JMenuItem newPopupMenu(String name, String command, String iconName) {
		JMenuItem menu = newPopupMenu(name, command);
		try {
			menu.setIcon(AppResource.getImageIcon(iconName));
		} catch (NullPointerException e) {}

		return menu;
	}

	private MMLNoteEvent popupTargetNote;

	public int rhythmSourceTick() {
		return popupTargetNote == null ? -1 : popupTargetNote.getTickOffset();
	}

	@Override
	public void showPopupMenu(Point point) {
		popupTargetNote = MabiDLS.getInstance().getSequencer().isRecording() ? null : pointToNote(point);
		if (popupTargetNote == null) return;
		velocityChangeMenu.setValue(popupTargetNote.getVelocity());
		createTupletMenu.setEnabled(selectedNote.size() >= 3);
		updateTieMenuState();

		if (hasSelectedNote()) {
			try {
				popupMenu.show(pianoRollView, point.x, point.y);
			} catch (IllegalComponentStateException e) {}
		}
	}

	/**
	 * 指定したポイントがスタート位置よりあとかどうかを判定する
	 */
	@Override
	public boolean canEditStartOffset(Point point) {
		int startOffset = mmlManager.getActiveMMLPartStartOffset();
		int tickOffset = (int)pianoRollView.convertXtoTick( point.x );
		return (startOffset <= tickOffset);
	}

	/**
	 * ノート音量の変更
	 * 選択されたノートの音量を変更する. 選択されたノートがなければ、ポイント上のノートの音量を変更する.
	 * @param point
	 * @param inc
	 */
	public void notesModifyVelocity(Point point, boolean inc) {
		MMLNoteEvent noteEvent = pointToNote(point);
		if (!selectedNote.isEmpty()) {
			selectedNote.forEach(t -> t.modifyVelocity(inc));
			mmlManager.updateActivePart(true);
		} else if (noteEvent != null) {
			noteEvent.modifyVelocity(inc);
			mmlManager.updateActivePart(true);
		}
	}

	@Override
	public void glueAction(Point p) {
		editorAction.glueAction(p);
	}

	@Override
	public void splitAction(Point p) {
		editorAction.splitAction(p);
	}
}
