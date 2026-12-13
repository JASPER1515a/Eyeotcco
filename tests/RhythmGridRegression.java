package jp.fourthline.mabiicco.ui.editor;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mabiicco.tie.EyeotccoTheme;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

public final class RhythmGridRegression {
    private int changed;
    private final RhythmGrid grid = new RhythmGrid(() -> changed++);

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    // 72px labels + two pixels per tick at this test size.
    private MouseEvent mouse(int event, int part, int tick, int button) {
        int mods = event == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.getMaskForButton(button);
        return new MouseEvent(grid, event, 0, mods, 72 + tick * 2, 48 + 48 * part, 1, false,
                event == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : button);
    }

    private void gesture(int row, int from, int to, int button) {
        grid.dispatchEvent(mouse(MouseEvent.MOUSE_PRESSED, row, from, button));
        if (from != to) grid.dispatchEvent(mouse(MouseEvent.MOUSE_DRAGGED, row, to, button));
        grid.dispatchEvent(mouse(MouseEvent.MOUSE_RELEASED, row, to, button));
    }

    private static Component find(Component root, String name) {
        if (name.equals(root.getName())) return root;
        if (root instanceof Container container) for (var child : container.getComponents()) {
            var found = find(child, name);
            if (found != null) return found;
        }
        return null;
    }

    private static Component panel(RhythmEditor editor) throws ReflectiveOperationException {
        var field = RhythmEditor.class.getDeclaredField("panel");
        field.setAccessible(true);
        return (Component)field.get(editor);
    }

    private static void click(Component root, String control) {
        var button = (AbstractButton)find(root, "rhythm." + control);
        check(button != null && button.isEnabled(), control + " disabled");
        button.doClick(0);
    }

    private static void draftLength() throws ReflectiveOperationException {
        var score = new MMLScore();
        var track = new MMLTrack();
        score.addTrack(track);
        for (int i = 1; i <= 8; i++) {
            if (i == 3) continue; // an empty bar must not stop the import
            for (int part = 0; part < 2; part++) {
                track.getMMLEventAtIndex(part).getMMLNoteEventList().add(
                        new MMLNoteEvent(48 + 4 * part, 96, i * 384 + part * 96, i + part));
            }
        }
        // A note's context menu loads one bar at first. Increasing the length must
        // fetch the remaining bars from the original starting position.
        var p = panel(new RhythmEditor(score, track, null, 2, 8, null));
        var length = (JComboBox<?>)find(p, "rhythm.length");
        var grid = (RhythmGrid)find(p, "rhythm.grid");
        click(p, "load");
        for (int size : new int[]{4, 8}) {
            length.setSelectedItem(size);
            for (int i = 0; i < size; i++) {
                click(p, "bar" + i);
                check(grid.bar().equals(CustomRhythm.readBar(score, track, 2 + i, null)), "missing source bar " + i);
            }
        }
        click(p, "undo");
        check(length.getSelectedItem().equals(4) && grid.bar().mask() == 3, "undo length or active bar");
        length.setSelectedItem(8);
        click(p, "bar7");
        grid.clearPart(1);
        length.setSelectedItem(4);
        length.setSelectedItem(8);
        click(p, "bar7");
        check(grid.bar().mask() == 1, "resizing overwrote a hand edit");
        click(p, "undo");
        click(p, "undo");
        click(p, "undo");
        check(length.getSelectedItem().equals(8) && grid.bar().mask() == 3, "undo edit in last bar");

        // Replacing a longer import with a clipped interval must not expose
        // outside notes when the user then adds blank draft bars.
        var range = new MMLEditor.TickRange(384 + 24, 5 * 384);
        p = panel(new RhythmEditor(score, track, range, 1, 8, null));
        length = (JComboBox<?>)find(p, "rhythm.length");
        grid = (RhythmGrid)find(p, "rhythm.grid");
        length.setSelectedItem(8);
        click(p, "load");
        click(p, "loadClip");
        check(length.getSelectedItem().equals(4) && grid.bar().parts().get(0).get(0).start() == 24, "Alt clip boundary");
        length.setSelectedItem(8);
        for (int i = 4; i < 8; i++) {
            click(p, "bar" + i);
            check(grid.bar().mask() == 0, "old or out-of-range notes in bar " + i);
        }
        System.out.println("PASS two-part imports expanded to 4 and 8 bars, undo, preserved edits and Alt boundaries");
    }

    private void run() {
        grid.setSize(840, 170);
        grid.setBar(Bar.empty(384));
        grid.setStep(24);
        grid.setVolume(12);
        check(changed == 0, "changing pencil settings saved an edit");
        gesture(0, 0, 0, 1);
        gesture(1, 60, 107, 1);
        grid.setVolume(5);
        gesture(2, 383, 301, 1);
        check(changed == 3 && grid.bar().mask() == 7, "one edit per gesture");
        check(grid.bar().parts().equals(List.of(List.of(new Hit(0, 24, 12)), List.of(new Hit(48, 72, 12)),
                List.of(new Hit(288, 96, 5)))), "click, drag or reverse drag");
        check(grid.getToolTipText(mouse(MouseEvent.MOUSE_MOVED, 2, 318, 1)).contains("V5"), "volume tooltip");
        gesture(0, 25, 25, 1);
        gesture(0, 48, 48, 1);
        gesture(0, 24, 47, 3);
        check(grid.bar().parts().get(0).equals(List.of(new Hit(0, 24, 12), new Hit(48, 24, 5))), "erase boundary");
        gesture(0, 66, 12, 3);
        check(grid.bar().mask() == 6, "erase range");
        grid.clearPart(1);
        check(grid.bar().mask() == 4, "clear part");
        var imported = new Bar(384, List.of(List.of(), List.of(new Hit(0, 32, 7),
                new Hit(32, 32, 8), new Hit(64, 32, 9)), List.of()));
        int baseline = changed;
        grid.setBar(imported);
        grid.setStep(12);
        grid.setStep(96);
        check(grid.bar().equals(imported) && baseline == changed, "view changes quantized notes");
        gesture(1, 33, 33, 3);
        check(grid.bar().parts().get(1).equals(List.of(new Hit(0, 32, 7), new Hit(64, 32, 9))),
                "erase off-grid without removing neighbors");
        grid.setStep(32);
        gesture(1, 32, 34, 1);
        check(grid.bar().parts().get(1).get(1).equals(new Hit(32, 32, 5)), "triplet insertion");
        grid.setStep(24);
        gesture(1, 12, 36, 1);
        check(grid.bar().parts().get(1).equals(List.of(new Hit(0, 48, 5), new Hit(64, 32, 9))),
                "replace only overlaps");
        check(imported.parts().get(1).size() == 3, "source changed");
        grid.setBar(Bar.empty(132));
        grid.setSize(336, 170);
        grid.setStep(32);
        gesture(2, 131, 131, 1);
        check(grid.bar().parts().get(2).equals(List.of(new Hit(96, 36, 5))), "invalid short remainder");
        grid.setBar(imported);
        grid.setStep(6);
        var scroll = new JScrollPane(grid);
        scroll.setSize(660, 200);
        scroll.doLayout();
        scroll.getViewport().doLayout();
        check(scroll.getHorizontalScrollBar().isVisible() && !scroll.getVerticalScrollBar().isVisible(), "fine grid scrolling");
        scroll.getHorizontalScrollBar().setValue(150);
        for (int theme = 0; theme < 3; theme++) {
            EyeotccoTheme.install(theme != 1, theme == 2);
            var surface = new BufferedImage(660, 200, BufferedImage.TYPE_INT_RGB);
            var graphics = surface.createGraphics();
            try { scroll.paint(graphics); } finally { graphics.dispose(); }
            check(surface.getRGB(140, 110) != surface.getRGB(450, 110), "missing note at theme " + theme);
        }
        check(grid.bar().equals(imported), "drawing modified notes");
        System.out.println("PASS rhythm grid drawing, timing, three voices, off-grid editing and theme rendering");
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try { draftLength(); }
            catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            new RhythmGridRegression().run();
        });
    }
}
