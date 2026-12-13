import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import javax.sound.midi.Sequencer;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import jp.fourthline.mabiicco.ActionDispatcher;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mabiicco.ui.editor.MMLEditor;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;

/** Right-click hit testing, selection scope and a subsequent batch edit on the Swing EDT. */
public final class SameVolumeSelectionRegression {
    private final MMLEventList melody = new MMLEventList("v15c4v0d4v15d4r4v0f4v7a4");
    private final MMLEventList harmony = new MMLEventList("v0c4d4");
    private MMLEventList current = melody;
    private final PianoRollView roll = new PianoRollView();
    private final MMLEditor editor;
    private int scoreChanges;

    private SameVolumeSelectionRegression() {
        IMMLManager manager = (IMMLManager) Proxy.newProxyInstance(IMMLManager.class.getClassLoader(),
                new Class<?>[]{IMMLManager.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getActiveMMLPart" -> current;
                    case "getActiveMMLPartStartOffset" -> 0;
                    case "updateActivePart", "generateActiveTrack" -> { scoreChanges++; yield null; }
                    default -> throw new AssertionError("Unexpected manager call: " + method);
                });
        editor = new MMLEditor(null, null, roll, manager);
        editor.setEditStateObserver(() -> {});
    }

    private Point point(MMLNoteEvent note) {
        return new Point(roll.convertTicktoX(note.getTickOffset()) + 2,
                roll.convertNote2Y(note.getNote()) + roll.getNoteHeight() / 2);
    }

    private void rightClick(Point p) {
        editor.mousePressed(new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, 1,
                InputEvent.BUTTON3_DOWN_MASK, p.x, p.y, 1, false, MouseEvent.BUTTON3));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void selected(int... indexes) {
        List<MMLNoteEvent> notes = melody.getMMLNoteEventList();
        for (int i = 0; i < notes.size(); i++) {
            check(editor.isSelectedNote(notes.get(i)) == (Arrays.binarySearch(indexes, i) >= 0), "Selection at note " + i);
        }
        for (var note : harmony.getMMLNoteEventList()) check(!editor.isSelectedNote(note), "Other part selected");
    }

    private void altDrag(int startTick, int endTick) {
        int y = point(melody.getMMLNoteEventList().get(1)).y;
        int mods = InputEvent.ALT_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;
        editor.mousePressed(new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, 1, mods,
                roll.convertTicktoX(startTick), y, 1, false, MouseEvent.BUTTON3));
        editor.mouseDragged(new MouseEvent(roll, MouseEvent.MOUSE_DRAGGED, 2, mods,
                roll.convertTicktoX(endTick), y, 0, false, MouseEvent.NOBUTTON));
        editor.mouseReleased(new MouseEvent(roll, MouseEvent.MOUSE_RELEASED, 3, 0,
                roll.convertTicktoX(endTick), y, 1, false, MouseEvent.BUTTON3));
    }

    private void run() throws Exception {
        var popupField = MMLEditor.class.getDeclaredField("popupMenu");
        popupField.setAccessible(true);
        var popup = (JPopupMenu) popupField.get(editor);
        check(Arrays.stream(popup.getComponents()).anyMatch(c -> c instanceof JMenuItem m
                && ActionDispatcher.SELECT_ALL_SAME_VOLUME.equals(m.getActionCommand())
                && Arrays.asList(m.getActionListeners()).contains(ActionDispatcher.getInstance())), "Missing menu action");

        var notes = melody.getMMLNoteEventList();
        notes.get(0).setTieToNext(true);
        String before = melody.getInternalMMLString();
        altDrag(288, 384);
        selected();
        check(new MMLEditor.TickRange(288, 384).equals(editor.timeSelection()), "Rest disappeared");
        editor.reset();
        check(editor.timeSelection() == null, "Reset kept loop");
        altDrag(96, 288);
        selected(1, 2);
        rightClick(point(notes.get(1)));
        editor.selectAllSameVolume();
        selected(1);
        check(new MMLEditor.TickRange(96, 288).equals(editor.timeSelection()), "Volume filter changed duration");
        rightClick(point(notes.get(2)));
        editor.selectAllSamePitch();
        selected(1, 2);
        altDrag(480, 192);
        check(new MMLEditor.TickRange(192, 480).equals(editor.timeSelection()), "Reverse direction");
        rightClick(point(notes.get(2)));
        editor.selectAllSamePitch();
        selected(2);
        rightClick(point(notes.get(3)));
        check(editor.rhythmSourceTick() == notes.get(3).getTickOffset(), "Right-click rhythm bar");
        editor.selectAllSameVolume();
        selected(3);
        editor.reset();
        rightClick(point(notes.get(1)));
        editor.selectAllSamePitch();
        selected(1, 2);
        editor.selectAll();
        rightClick(point(notes.get(1))); // V0 receiver in an existing mixed selection; first selected note is V15.
        editor.selectAllSameVolume();
        selected(1, 3);
        rightClick(point(notes.get(2))); // Same pitch as note 1, different volume.
        editor.selectAllSameVolume();
        selected(0, 2);
        rightClick(point(notes.get(4)));
        editor.selectAllSameVolume();
        selected(4);

        Point blank = point(notes.get(0));
        blank.y += 3 * roll.getNoteHeight();
        editor.showPopupMenu(blank);
        editor.selectAllSameVolume();
        selected(4);
        rightClick(point(notes.get(3)));
        current = harmony;
        editor.selectAllSameVolume(); // Popup lost its target after switching parts.
        selected(3);
        current = null;
        editor.selectAllSameVolume();
        selected(3);
        current = melody;
        check(scoreChanges == 0 && before.equals(melody.getInternalMMLString()), "Selection modified score or slur");

        rightClick(point(notes.get(1)));
        editor.selectAllSameVolume();
        editor.notesModifyVelocity(null, true);
        check(notes.stream().map(MMLNoteEvent::getVelocity).toList().equals(List.of(15, 1, 15, 1, 7)),
                "Subsequent batch edit affected the wrong notes");
        check(scoreChanges == 1 && harmony.getMMLNoteEventList().get(0).getVelocity() == 0, "Edit escaped active part");
        System.out.println("SameVolumeSelectionRegression PASS");
    }

    public static void main(String[] args) throws Exception {
        var seq = MabiDLS.class.getDeclaredField("sequencer");
        seq.setAccessible(true);
        seq.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(), new Class<?>[]{Sequencer.class},
                (proxy, method, values) -> {
                    if (method.getReturnType() == boolean.class) return false;
                    throw new AssertionError(method);
                }));
        SwingUtilities.invokeAndWait(() -> {
            try { new SameVolumeSelectionRegression().run(); }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
    }
}
