import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.sound.midi.Sequencer;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import jp.fourthline.mabiicco.IEditStateObserver;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.GameTieVerification;
import jp.fourthline.mabiicco.midi.IPlayNote;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.AbstractMMLManager;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mabiicco.ui.editor.EditTool;
import jp.fourthline.mabiicco.ui.editor.MMLEditor;
import jp.fourthline.mabiicco.ui.editor.MMLScoreUndoEdit;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

/** Real editor gestures and real score undo, without user windows or clipboard. */
public final class TieMultiSelectRegression {
    private static int assertions, passed;
    private static boolean running;
    private static final List<String> failures = new ArrayList<>();
    private interface Test { void run() throws Exception; }
    private static void check(boolean ok, String reason) {
        assertions++;
        if (!ok) throw new AssertionError(reason);
    }
    private static void test(String name, Test test) {
        try { test.run(); passed++; System.out.println("PASS " + name); }
        catch (Throwable e) { failures.add(name + ": " + e); e.printStackTrace(System.out); }
    }

    private static final class Manager extends AbstractMMLManager {
        final MMLScoreUndoEdit undo = new MMLScoreUndoEdit(this);
        int generated;
        int activePart;
        Manager(String mml) {
            mmlScore.addTrack(new MMLTrack().setMML(mml, "", "", ""));
            generate();
            undo.initState();
        }
        private void generate() {
            try { mmlScore.generateAll(); }
            catch (Exception e) { throw new AssertionError("Score generation failed", e); }
        }
        public void setMMLScore(MMLScore score) { mmlScore = score; }
        public int getActiveTrackIndex() { return 0; }
        public int getActiveMMLPartIndex() { return activePart; }
        public MMLEventList getActiveMMLPart() { return getActiveTrack().getMMLEventAtIndex(activePart); }
        public void updateActivePart(boolean generate) { if (generate) generateActiveTrack(); else undo.saveState(); }
        public void generateActiveTrack() { generated++; generate(); undo.saveState(); }
        public void updateActiveTrackProgram(int i, int program, int songProgram) { }
        public int getActivePartProgram() { return 0; }
        public boolean selectTrackOnExistNote(int note, int tick) { return false; }
        public void setMMLselectedTrack(MMLTrack track) { }
        public void addMMLTrack(MMLTrack track) { mmlScore.addTrack(track); }
        public void moveTrack(int index) { }
        public void updatePianoRollView() { }
        public void updatePianoRollView(int note) { }
        public long getSequencePosition() { return 0; }
    }

    private static final class Fixture {
        final Manager manager;
        final PianoRollView roll = new PianoRollView();
        final MMLEditor editor;
        int plays;
        Fixture(String mml) {
            manager = new Manager(mml);
            JViewport viewport = new JViewport();
            viewport.setSize(720, roll.getTotalHeight());
            viewport.setView(roll);
            roll.setSize(720, roll.getTotalHeight());
            roll.setViewportAndParent(viewport, manager);
            roll.setRelativeInst(new InstClass("Test", 0, 0, null));
            editor = new MMLEditor(null, new IPlayNote() {
                public void playNote(int note, int velocity) { plays++; }
                public void playNote(int[] notes, int velocity) { plays++; }
                public void offNote() { }
            }, roll, manager);
            editor.setEditStateObserver(new IEditStateObserver() {
                public void notifyUpdateEditState() { }
            });
        }
        MMLNoteEvent note(int i) { return manager.getActiveMMLPart().getMMLNoteEventList().get(i); }
        Point point(int i) {
            MMLNoteEvent n = note(i);
            return new Point(roll.convertTicktoX(n.getTickOffset()) + 3,
                    roll.convertNote2Y(n.getNote()) + roll.getNoteHeight() / 2);
        }
        @SuppressWarnings("unchecked")
        List<MMLNoteEvent> selected() throws Exception {
            Field field = MMLEditor.class.getDeclaredField("selectedNote");
            field.setAccessible(true);
            return (List<MMLNoteEvent>) field.get(editor);
        }
        void select(int... indexes) throws Exception {
            List<MMLNoteEvent> selected = selected();
            selected.clear();
            for (int i : indexes) selected.add(note(i));
        }
        MouseEvent event(int id, Point p, boolean alt, int clicks) {
            int modifiers = alt ? InputEvent.ALT_DOWN_MASK : 0;
            if (id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_DRAGGED) modifiers |= InputEvent.BUTTON1_DOWN_MASK;
            return new MouseEvent(roll, id, System.currentTimeMillis(), modifiers, p.x, p.y,
                    clicks, false, MouseEvent.BUTTON1);
        }
        void click(int i) {
            Point p = point(i);
            editor.mousePressed(event(MouseEvent.MOUSE_PRESSED, p, true, 1));
            editor.mouseReleased(event(MouseEvent.MOUSE_RELEASED, p, true, 1));
            editor.mouseClicked(event(MouseEvent.MOUSE_CLICKED, p, true, 1));
        }
        String musicalData() { return manager.getActiveMMLPart().getMMLNoteEventList().toString(); }
        String flags() {
            StringBuilder b = new StringBuilder();
            for (MMLNoteEvent n : manager.getActiveMMLPart().getMMLNoteEventList()) b.append(n.isTieToNext() ? '1' : '0');
            return b.toString();
        }
    }

    private static void run() throws Exception {
        test("flute boundary starts at o4c and preserves the original report data", () -> {
            var flute = GameInstrumentBoundaries.forProgram(1029);
            check(Arrays.equals(flute.mmlBoundaries(), new int[]{48, 63, 75}),
                    "piano-roll boundaries must include o4c and both reported flute boundaries");
            check(Arrays.equals(flute.reportMidiBoundaries(), new int[]{75, 87}),
                    "the additional in-game observation must not alter the original report");
            check(flute.isUserConfirmedBoundary(48) && !flute.isUserConfirmedBoundary(63) &&
                    !flute.isUserConfirmedBoundary(75), "only o4c is attributed to the user's in-game confirmation");
            check(flute.crosses(47, 48) && flute.crosses(48, 47), "o3b to o4c crosses in either direction");
            check(flute.crosses(46, 49) && flute.crosses(49, 46), "a wider interval spans the same boundary");
            check(!flute.crosses(46, 47) && !flute.crosses(47, 46), "both notes stay in the lower zone");
            check(!flute.crosses(48, 49) && !flute.crosses(49, 48), "o4c belongs to the upper zone");
            check(!flute.crosses(48, 48), "a tie on the boundary note remains legal");
            check(!GameInstrumentBoundaries.forProgram(1045).crosses(47, 48),
                    "piano must not inherit the flute correction");
            var violin = GameInstrumentBoundaries.forProgram(1046);
            check(violin.crosses(47, 48) && !violin.isUserConfirmedBoundary(48),
                    "violin retains its independently reported boundary at o4c");
            check(GameTieVerification.loadBundled().observations().stream().noneMatch(observation ->
                    observation.logicalProgram() == 1029 && Math.min(observation.fromMml(), observation.toMml()) == 47
                    && Math.max(observation.fromMml(), observation.toMml()) == 48),
                    "no measured octave-shift observation was supplied for this timbre boundary");
        });
        test("flute octave edits defer and restore only the requested o3b/o4c slurs", () -> {
            Fixture f = new Fixture("o3a+4b4>c4c+4c4<b4a+4a4");
            f.manager.getActiveTrack().setProgram(1029);
            f.roll.setRelativeInst(new InstClass("Flute", 0, 1029, null));
            f.select(0, 1, 2, 3, 4, 5, 6);
            f.click(0);
            check(f.flags().equals("10110100"), "only the ascending and descending crossings are skipped");
            check(f.note(1).hasDeferredTieTo(f.note(2)) && f.note(4).hasDeferredTieTo(f.note(5)),
                    "both blocked gestures retain their exact targets");
            f.editor.octaveUp();
            check(f.flags().equals("11111100"), "both requested crossings restore at o4b/o5c");
            f.editor.octaveDown();
            check(f.flags().equals("10110100"), "returning to the original octave defers the crossings again");
            check(!f.note(6).hasDeferredTieTo(f.note(7)), "the unselected outgoing edge was never requested");
        });
        test("pasting into a flute filters o3b/o4c slurs without changing the clipboard", () -> {
            var clipboard = new MMLEventList("o3a+4&o3b4&o4c4&o4c+4&o4c4&o3b4&o3a+4");
            String source = clipboard.getInternalMMLString();
            Fixture destination = new Fixture("");
            destination.manager.getActiveTrack().setProgram(1029);
            Method paste = MMLEditor.class.getDeclaredMethod("pasteNotes", MMLEventList.class, long.class);
            paste.setAccessible(true);
            paste.invoke(destination.editor, clipboard, 0L);
            check(destination.flags().equals("1011010"), "both crossing directions are removed; neighboring slurs survive");
            check(!destination.note(1).hasDeferredTieTo(destination.note(2)) &&
                    !destination.note(4).hasDeferredTieTo(destination.note(5)), "filtered paste edges stay removed");
            check(source.equals(clipboard.getInternalMMLString()), "copying between instruments leaves the source intact");
        });
        test("scrolling redraws pinned timbre labels for the new view", () -> {
            Fixture f = new Fixture("o4c4d4e4");
            JViewport viewport = (JViewport) f.roll.getParent();
            check(viewport.getScrollMode() == JViewport.SIMPLE_SCROLL_MODE,
                    "A piano roll with viewport-relative labels must not copy scrolled pixels");
        });
        test("paste checks only new edges against the current instrument, with one undo and redo", () -> {
            Fixture destination = new Fixture("o3d4&o3e4");
            destination.manager.getActiveTrack().setProgram(1045);
            destination.manager.undo.initState();
            MMLEventList clipboard = new MMLEventList("o4c4&o4d4&o4e4&o4f4");
            String originalText = clipboard.getInternalMMLString();
            Method paste = MMLEditor.class.getDeclaredMethod("pasteNotes", MMLEventList.class, long.class);
            paste.setAccessible(true);
            paste.invoke(destination.editor, clipboard, 384L);
            check(destination.flags().equals("101010"), "only the newly pasted D-E edge crosses the piano boundary");
            check(!destination.note(3).hasDeferredTieTo(destination.note(4)), "removed edge cannot return on a pitch edit");
            check(destination.selected().size()==4 && destination.note(2).getTickOffset()==384, "selection and paste offset preserved");
            check(originalText.equals(clipboard.getInternalMMLString()), "source clipboard remains intact for a later destination");
            String pasted = destination.manager.getActiveMMLPart().getInternalMMLString();
            destination.manager.undo.undo();
            check(destination.flags().equals("10") && !destination.manager.undo.canUndo(), "one undo restores original data, including its existing cross-boundary tie");
            destination.manager.undo.redo();
            check(destination.manager.getActiveMMLPart().getInternalMMLString().equals(pasted), "redo restores filtered notation");

            Fixture flute = new Fixture("");
            flute.manager.getActiveTrack().setProgram(1029);
            paste.invoke(flute.editor, clipboard, 0L);
            check(flute.flags().equals("1110"), "same clipboard keeps every tie on flute");

            Fixture unknown = new Fixture("");
            unknown.manager.getActiveTrack().setProgram(19);
            paste.invoke(unknown.editor, clipboard, 0L);
            check(unknown.flags().equals("1110"), "an unknown profile preserves original ties");

            Fixture song = new Fixture("");
            song.manager.activePart = 3;
            song.manager.getActiveTrack().setProgram(1029);
            song.manager.getActiveTrack().setSongProgram(1045);
            paste.invoke(song.editor, clipboard, 0L);
            check(song.flags().equals("1010"), "song part uses the selected song instrument");

            Fixture descending = new Fixture("");
            descending.manager.getActiveTrack().setProgram(1045);
            paste.invoke(descending.editor, new MMLEventList("o4f4&o4e4&o4d4&o4c4"), 0L);
            check(descending.flags().equals("1010"), "descending crossings filtered in the same way");
        });
        test("whole score transpose uses each track instrument", () -> {
            Fixture f = new Fixture("o4e4&o4f4");
            var other = new MMLTrack().setMML("o4e4&o4f4","","","");other.setProgram(1046);
            f.manager.getActiveTrack().setProgram(1045);f.manager.addMMLTrack(other);f.manager.generateActiveTrack();
            Field instruments=MabiDLS.class.getDeclaredField("insts");instruments.setAccessible(true);
            @SuppressWarnings("unchecked") var profiles=(List<InstClass>)instruments.get(MabiDLS.getInstance());
            profiles.add(new InstClass("Piano",0,1045,null));profiles.add(new InstClass("Violin",0,1046,null));
            var dialog=new jp.fourthline.mabiicco.ui.editor.MMLTranspose(null,f.manager);
            dialog.apply(12);
            check(f.flags().equals("00") && f.note(0).hasDeferredTieTo(f.note(1)),"piano crosses into its new zone");
            check(other.getMMLEventAtIndex(0).getMMLNoteEventList().get(0).isTieToNext(),"violin stays within its own zone");
            dialog.apply(-12);check(f.flags().equals("10"),"reverse transpose restores piano");
        });
        test("octave keys reevaluate both endpoint directions and preserve user intent", () -> {
            Fixture f=new Fixture("o4c4d4e4f4"); f.roll.setRelativeInst(new InstClass("Piano",0,1045,null));
            f.select(0,1,2,3); f.click(0); check(f.flags().equals("1010"),"initial zones");
            f.editor.octaveUp();
            check(f.flags().equals("1100") && f.note(2).hasDeferredTieTo(f.note(3)),"new zone allows d-e, blocks e-f");
            f.editor.octaveDown();check(f.flags().equals("1010"),"reverse octave restores requested edges");
            f.manager.undo.undo();check(f.flags().equals("1100") && f.note(2).hasDeferredTieTo(f.note(3)) && f.note(0).getNote()==60,"undo is atomic");
            f.manager.undo.redo();check(f.flags().equals("1010")&&f.note(0).getNote()==48,"redo is atomic");
            byte[] file=f.manager.getMMLScore().getObjectState();var fresh=new MMLScore();fresh.putObjectState(file);
            f.manager.setMMLScore(fresh);f.select(0,1,2,3);f.editor.octaveUp();
            check(f.flags().equals("1100"),"silent requests survive save/reload");
            f.select(2,3);
            Method menu=MMLEditor.class.getDeclaredMethod("editSelectedTiesFromMenu",boolean.class);menu.setAccessible(true);
            menu.invoke(f.editor,false); f.select(0,1,2,3);f.editor.octaveDown();
            check(f.flags().equals("1000"),"explicit cancellation prevents reconnection");
            Fixture g=new Fixture("o4c4d4e4");g.roll.setRelativeInst(new InstClass("Piano",0,1045,null));
            g.select(0);g.click(0);g.select(1);g.editor.octaveUp();
            check(g.flags().equals("000")&&g.note(0).hasDeferredTieTo(g.note(1)),"changing only the receiving note blocks incoming edge");
            g.editor.octaveDown();check(g.flags().equals("100"),"never connects untouched d-e");
            g.select(1); g.editor.detachSelectedMMLNote(); g.note(1).setNote(g.note(1).getNote()+12);g.editor.applyEditNote(true);
            check(g.flags().equals("000")&&g.note(0).hasDeferredTieTo(g.note(1)),"drag commit rechecks links");
            g.editor.detachSelectedMMLNote();g.note(1).setNote(g.note(1).getNote()-12);g.editor.applyEditNote(true);
            check(g.flags().equals("100"),"reverse drag restores requested pair only");
        });
        test("mixed boundary batch, single clicks, menu and legacy removal", () -> {
            Fixture f = new Fixture("o4c4d4e4f4");
            f.roll.setRelativeInst(new InstClass("Piano",0,1045,null));
            f.select(0,1,2,3); f.click(3);
            check(f.flags().equals("1010"), "connect same-zone neighbors on both sides of o4e");
            check(f.manager.generated == 1, "one mixed transaction");
            f.manager.undo.undo(); check(f.flags().equals("0000"), "single undo removes only both applied links");
            f.manager.undo.redo(); check(f.flags().equals("1010"), "redo both legal links");
            f.select(1); f.click(1);
            check(f.flags().equals("1010") && f.manager.generated==1, "blocked single has no history");
            Fixture g = new Fixture("o4e4d4"); g.roll.setRelativeInst(new InstClass("Piano",0,1045,null));
            g.select(0,1);
            Method menu=MMLEditor.class.getDeclaredMethod("editSelectedTiesFromMenu",boolean.class);
            menu.setAccessible(true);menu.invoke(g.editor,true);
            check(g.flags().equals("00")&&g.note(0).hasDeferredTieTo(g.note(1)),"entirely blocked descending selection is a no-op");
            g.note(0).setTieToNext(true);menu.invoke(g.editor,false);
            check(g.flags().equals("00"),"pre-existing boundary tie remains removable");
            Fixture h = new Fixture("o4e4f4d4c4"); h.roll.setRelativeInst(new InstClass("Piano",0,1045,null));
            h.select(0,1,2,3);menu.invoke(h.editor,true);
            check(h.flags().equals("1010"),"menu skips descending crossing and connects following pair");
        });
        test("selected last note connects the whole selected run once", () -> {
            Fixture f = new Fixture("c4d4e4f4");
            f.select(0, 1, 2, 3);
            String before = f.musicalData();
            f.click(3);
            check(f.flags().equals("1110"), "All three internal edges must be tied");
            check(f.selected().size() == 4, "Keep the whole selection");
            check(f.manager.generated == 1, "Generate and commit only once");
            check(f.plays == 0, "Do not start note audition");
            check(before.equals(f.musicalData()), "Batch connection cannot change musical data");
            f.click(1);
            check(f.flags().equals("1110"), "Batch Alt-click adds; it must not remove existing edges");
            check(f.selected().size() == 4, "Repeated batch click keeps selection");
            check(f.manager.generated == 1, "An already connected batch is a no-op");
        });
        test("mixed ties and shuffled selection fill only missing edges", () -> {
            Fixture f = new Fixture("c4&o4d4e4&o4f4");
            f.select(3, 0, 2, 1);
            check(f.flags().equals("1010"), "Fixture has alternating links");
            f.click(2);
            check(f.flags().equals("1110"), "Selection order cannot affect adjacency");
            check(f.selected().size() == 4, "Selection retained after unordered batch");
            check(f.manager.generated == 1, "Only one generation for missing edges");
        });
        test("gaps and unselected notes are never bridged", () -> {
            Fixture f = new Fixture("c4d4e4f4r4g4a4b4");
            f.select(0, 1, 3, 4, 5);
            String before = f.musicalData();
            f.click(4);
            check(f.flags().equals("1000100"), "Only c-d and g-a selected contiguous edges may connect");
            check(before.equals(f.musicalData()), "Do not extend a note over a rest");
            check(f.selected().size() == 5, "Keep noncontiguous selected notes");
        });
        test("selection boundary does not grow outgoing ties", () -> {
            Fixture f = new Fixture("c4d4e4f4");
            f.select(0, 1, 2);
            f.click(0);
            check(f.flags().equals("1100"), "The last selected note cannot link to an unselected successor");
            Fixture g = new Fixture("c4d4e4&o4f4");
            g.select(0, 1, 2);
            g.click(1);
            check(g.flags().equals("1110"), "An existing outgoing link outside the selection must not be deleted");
        });
        test("single note retains toggle and unselected click targets one note", () -> {
            Fixture f = new Fixture("c4d4e4f4");
            f.select(0);
            f.click(0);
            check(f.flags().equals("1000"), "Single Alt-click adds one link");
            f.click(0);
            check(f.flags().equals("0000"), "Single Alt-click removes one link");
            f.select(0, 1);
            f.click(2);
            check(f.flags().equals("0010"), "Click outside the selected group uses single-note behavior");
            check(f.selected().size() == 1 && f.editor.isSelectedNote(f.note(2)), "Single-click behavior selects its target");
        });
        test("one undo and redo cover all batch edges", () -> {
            Fixture f = new Fixture("c4&o4d4e4f4");
            f.select(0, 1, 2, 3);
            f.click(3);
            check(f.flags().equals("1110"), "Batch added edges");
            check(f.manager.undo.canUndo(), "Batch operation is undoable");
            f.manager.undo.undo();
            check(f.flags().equals("1000"), "One undo restores original existing link only");
            check(!f.manager.undo.canUndo(), "No extra undo entry per linked pair");
            f.manager.undo.redo();
            check(f.flags().equals("1110"), "One redo restores every batch link");
        });
        test("Alt drag and follow-up double click cannot resize or drop selection", () -> {
            Fixture f = new Fixture("c4d4e4f4");
            f.select(0, 1, 2, 3);
            String before = f.musicalData();
            Point p = f.point(1);
            MouseEvent press = f.event(MouseEvent.MOUSE_PRESSED, p, true, 1);
            f.editor.mousePressed(press);
            MouseEvent drag = f.event(MouseEvent.MOUSE_DRAGGED, new Point(p.x + 100, p.y - 100), false, 1);
            f.editor.mouseDragged(drag);
            MouseEvent release = f.event(MouseEvent.MOUSE_RELEASED, p, false, 1);
            f.editor.mouseReleased(release);
            MouseEvent click = f.event(MouseEvent.MOUSE_CLICKED, p, false, 2);
            f.editor.mouseClicked(click);
            check(press.isConsumed() && drag.isConsumed() && release.isConsumed() && click.isConsumed(), "Consume entire Alt gesture");
            check(before.equals(f.musicalData()), "Alt gesture cannot modify timing/pitch");
            check(f.flags().equals("1110"), "Batch links survive the complete gesture");
            check(f.selected().size() == 4 && f.manager.generated == 1, "Selection and one commit survive release");
        });
        test("playback and groups without any eligible pair are no-ops", () -> {
            Fixture f = new Fixture("c4d4e4");
            f.select(0, 1, 2);
            try { running = true; f.click(1); } finally { running = false; }
            check(f.flags().equals("000") && f.manager.generated == 0, "Playback must prevent batch edits");
            check(f.selected().size() == 3, "Playback guard keeps selection");
            Fixture g = new Fixture("c4d4e4f4");
            g.select(0, 2);
            g.click(0);
            check(g.flags().equals("0000") && g.manager.generated == 0, "A sparse group cannot link through unselected notes");
            check(g.selected().size() == 2, "No-op group keeps selection");
        });
        test("split and glue modes still perform only batch connection", () -> {
            for (EditTool tool : new EditTool[]{EditTool.SPLIT, EditTool.GLUE}) {
                Fixture f = new Fixture("c4c4d4e4");
                f.editor.changeEditTool(tool);
                f.select(0, 1, 2, 3);
                String before = f.musicalData();
                f.click(1);
                check(f.flags().equals("1110"), tool + " must allow the batch tie gesture");
                check(before.equals(f.musicalData()), tool + " must neither split nor merge notes");
            }
        });
        test("batch links survive serialized clipboard paste and one-step undo", () -> {
            Fixture f = new Fixture("c4c4d4");
            f.select(0, 1, 2);
            f.click(2);
            Method snapshot = MMLEditor.class.getDeclaredMethod("snapshotSelectedNotes");
            snapshot.setAccessible(true);
            MMLEventList copied = (MMLEventList) snapshot.invoke(f.editor);
            String clipboardMml = copied.getInternalMMLString();
            MMLEventList parsed = new MMLEventList(clipboardMml);
            check(parsed.getMMLNoteEventList().size() == 3, "Same-pitch manual endpoints remain separate in clipboard text");
            Method paste = MMLEditor.class.getDeclaredMethod("pasteNotes", MMLEventList.class, long.class);
            paste.setAccessible(true);
            paste.invoke(f.editor, parsed, 384L);
            check(f.flags().equals("110110"), "Original and pasted chains both retain their exact internal ties");
            check(f.note(3).getTickOffset() == 384 && f.note(4).getTickOffset() == 480 && f.note(5).getTickOffset() == 576,
                    "Clipboard paste applies only the requested offset");
            check(f.selected().size() == 3 && f.editor.isSelectedNote(f.note(3)), "Pasted chain remains selected");
            f.manager.undo.undo();
            check(f.flags().equals("110"), "One undo removes pasted notes without removing source ties");
            f.manager.undo.redo();
            check(f.flags().equals("110110"), "Redo restores the complete pasted chain");
        });
        System.out.println("TieMultiSelectRegression: " + passed + " passed, " + failures.size() + " failed; " + assertions + " assertions");
        for (String failure : failures) System.out.println(failure);
        if (!failures.isEmpty()) throw new AssertionError("Batch gesture failures=" + failures.size());
    }

    public static void main(String[] args) throws Exception {
        Field field = MabiDLS.class.getDeclaredField("sequencer");
        field.setAccessible(true);
        field.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(),
            new Class<?>[]{Sequencer.class}, (proxy, method, values) -> {
                if (method.getName().equals("isRunning")) return running;
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class) return 0;
                if (method.getReturnType() == long.class) return 0L;
                if (method.getReturnType() == float.class) return 0f;
                return null;
            }));
        SwingUtilities.invokeAndWait(() -> {
            try { run(); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
    }
}
