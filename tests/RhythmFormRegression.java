package jp.fourthline.mabiicco.ui.editor;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.*;
import java.util.Comparator;
import java.util.List;
import javax.swing.*;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mmlTools.*;

public final class RhythmFormRegression {
    private static void check(boolean yes, String what) {
        if (!yes) throw new AssertionError(what);
    }
    private static JPanel panel(Object form) throws Exception {
        var f = form.getClass().getDeclaredField("panel");
        f.setAccessible(true);
        return (JPanel)f.get(form);
    }
    private static Component component(Component c, String name) {
        if (name.equals(c.getName())) return c;
        if (c instanceof Container container) for (var child : container.getComponents()) {
            var found = component(child,name);
            if (found != null) return found;
        }
        return null;
    }
    private static MMLTrack render(ChordDialog form) throws Exception {
        var track = new MMLTrack();
        check(form.build(true).insert(track, new boolean[]{true,true,true,false}), "insert");
        return track;
    }
    private static void test(Path dir) throws Exception {
        var score = new MMLScore();
        var track = new MMLTrack().setMML("MML@l8cdefgab>c,,;");
        score.addTrack(track);
        var store = new RhythmStore(dir);
        var initial = new ChordDialog(score, track, 0, null, store, false);
        check(!component(panel(initial), "chord.custom").isEnabled(), "empty rhythm bank");
        var bar = new Bar(384,List.of(
                List.of(new Hit(0,96,12),new Hit(192,48,4)),
                List.of(new Hit(48,48,5)),
                List.of(new Hit(96,48,9))));
        var saved = new CustomRhythm("커스텀 3", List.of(bar));
        store.save(saved, false);
        var form = new ChordDialog(score, track, 0, null, store, false);
        var p = panel(form);
        ((JComboBox<?>)component(p,"chord.length")).setSelectedIndex(3);
        ((JSpinner)component(p,"chord.repeats")).setValue(2);
        ((AbstractButton)component(p,"chord.custom")).doClick(0);
        check(!component(p,"chord.volume").isEnabled(), "custom level");
        var triad = render(form);
        check(triad.getMMLEventAtIndex(0).getMMLNoteEventList().size()==16, "eight bar progression");
        check(triad.getMMLEventAtIndex(1).getMMLNoteEventList().get(0).getVelocity()==5,"preserve velocity");
        ((AbstractButton)component(p,"chord.lane1")).doClick(0);
        ((JComboBox<?>)component(p,"chord.pair")).setSelectedIndex(1);
        var two = render(form);
        check(two.getMMLEventAtIndex(2).isEmpty() && two.getMMLEventAtIndex(1).getMMLNoteEventList().get(0).getNote()==55, "dyad");
        ((AbstractButton)component(p,"chord.lane0")).doClick(0);
        ((AbstractButton)component(p,"chord.uniform")).doClick(0);
        ((JSpinner)component(p,"chord.volume")).setValue(7);
        var single = render(form);
        for (int i=0;i<3;i++) {
            var part = single.getMMLEventAtIndex(i).getMMLNoteEventList();
            check(part.size()==8 && part.get(0).getTickOffset()==96 && part.get(0).getVelocity()==7, "one expands");
        }
        var tabs = (JTabbedPane)component(p,"chord.tabs");
        check(tabs.getTabCount()==2, "two tabs");
        tabs.setSelectedIndex(1);
        check(((JComboBox<?>)component(p,"bass.target")).getSelectedIndex()==1, "bass default new track");
        var oct = (JSpinner)component(p,"bass.octave");
        oct.setValue(1); check(oct.getPreviousValue()==null, "o1 lower limit");
        oct.setValue(3); check(oct.getNextValue()==null, "o3 upper limit");
        ((JComboBox<?>)component(p,"bass.style")).setSelectedItem(BassLine.Style.WALKING);
        var walk=render(form);
        var notes=walk.getMMLEventAtIndex(0).getMMLNoteEventList();
        check(notes.size()==64 && notes.stream().allMatch(n -> n.getNote()>=12 && n.getNote()<=47),"walking");
        ((AbstractButton)component(p,"bass.custom")).doClick(0);
        ((AbstractButton)component(p,"bass.lane1")).doClick(0);
        var solo=render(form);
        var part=solo.getMMLEventAtIndex(0).getMMLNoteEventList();
        check(part.size()==8 && part.get(0).getTickOffset()==48 && part.get(0).getVelocity()==5,
                "bass single source");
        check(solo.getMMLEventAtIndex(1).isEmpty() && solo.getMMLEventAtIndex(2).isEmpty(),"polyphony");
        ((AbstractButton)component(p,"bass.uniform")).doClick(0);
        ((JSpinner)component(p,"bass.volume")).setValue(11);
        check(render(form).getMMLEventAtIndex(0).getMMLNoteEventList().stream().allMatch(n->n.getVelocity()==11),
                "bass uniform");
        tabs.setSelectedIndex(0);
        check(render(form).getMMLEventAtIndex(2).getMMLNoteEventList().get(0).getVelocity()==7, "independent tabs");
        check(store.load().equals(List.of(saved)), "saved pattern unchanged");
        check(track.getMMLEventAtIndex(0).getMMLNoteEventList().size()==8, "score unchanged");
        var draft = new RhythmEditor(score, track, new MMLEditor.TickRange(0, 384), 1, 8, saved);
        var grid = (RhythmGrid)component(panel(draft),"rhythm.grid");
        check(grid.bar().equals(bar), "editor loads saved rhythm");
        grid.clearPart(2);
        check(grid.bar().mask()==3 && saved.mask()==7, "independent draft");
        System.out.println("PASS chord and bass tabs, part choices, 1/2/3 voices, timing, independent volume and editor state");
    }
    /** Exercise the original right-click capture, edit, file reload and insert workflow. */
    private static void savedBars(Path dir, int count) throws Exception {
        var score = new MMLScore();
        var original = new MMLTrack();
        score.addTrack(original);
        for (int i = 0; i < count; i++) {
            int offset = 384 * (i + 1);
            original.getMMLEventAtIndex(0).getMMLNoteEventList().add(new MMLNoteEvent(50, 48, offset + 24*i, 6 + i));
            original.getMMLEventAtIndex(1).getMMLNoteEventList().add(new MMLNoteEvent(57, 48, offset + 192 + 12*i, 14 - i));
        }
        var before = score.generateAll().getObjectState();
        var draft = new RhythmEditor(score, original, null, 2, 8, null);
        var grid = panel(draft);
        ((JTextField)component(grid, "rhythm.name")).setText("저장 " + count);
        ((AbstractButton)component(grid, "rhythm.load")).doClick(0);
        ((JComboBox<?>)component(grid, "rhythm.length")).setSelectedItem(count);
        var build = RhythmEditor.class.getDeclaredMethod("build");
        build.setAccessible(true);
        var saved = (CustomRhythm)build.invoke(draft);
        check(saved.bars().size() == count && saved.mask() == 3, "wrong duration or lanes");
        var store = new RhythmStore(dir);
        store.save(saved, false);
        var bank = new RhythmStore(dir);
        check(bank.load().equals(List.of(saved)), "file round-trip");
        var form = new ChordDialog(score, original, 0, null, bank, false);
        var p = panel(form);
        var length = (JComboBox<?>)component(p, "chord.length");
        check(length.getItemCount() == 8 && length.getSelectedIndex() == 0, "initial progression");
        var clip = (JCheckBox)component(p, "chord.clip");
        ((AbstractButton)component(p, "chord.custom")).doClick(0);
        check(clip.isVisible() && !clip.isSelected(), "accidental clipping");
        check(form.build(false).end == count * 384 && form.build(true).end == count * 384,
                "comparison and insertion must both include the whole rhythm");
        var copy = new MMLScore();
        copy.addTrack(render(form));
        var reopened = new MMLScore();
        reopened.putObjectState(copy.generateAll().getObjectState());
        var track = reopened.generateAll().getTrack(0);
        for (int i = 0; i < count; i++) {
            check(CustomRhythm.readBar(reopened, track, i+1, null).equals(CustomRhythm.readBar(score, original, i+2, null)),
                    "two-part timing or volume changed in bar " + (i+1));
        }
        check(track.getMMLEventAtIndex(2).isEmpty(), "extra part after reload");
        var occupied = new MMLTrack();
        for (int voice = 0; voice < 2; voice++) occupied.getMMLEventAtIndex(voice).getMMLNoteEventList()
                .add(new MMLNoteEvent(48, 24, count * 384 - 48, 9));
        check(!form.build(true).insert(occupied, new boolean[]{true,true,true}) &&
                occupied.getMMLEventAtIndex(2).isEmpty(), "collision in the last auto-filled bar");
        clip.doClick(0);
        check(form.build(true).end == 384 && render(form).getMMLEventAtIndex(0).getMMLNoteEventList().size() == 1,
                "explicit clipping");
        var tabs = (JTabbedPane)component(p,"chord.tabs");
        tabs.setSelectedIndex(1);
        check(form.build(true).end == 384, "preset inherited custom duration");
        ((AbstractButton)component(p, "bass.custom")).doClick(0);
        ((AbstractButton)component(p, "bass.lane1")).doClick(0);
        var bass = render(form);
        var notes = bass.getMMLEventAtIndex(0).getMMLNoteEventList();
        check(notes.size() == count && bass.getMMLEventAtIndex(1).isEmpty() && form.build(true).end == count * 384,
                "bass duration or voice count");
        for (int i = 0; i < count; i++) check(notes.get(i).getTickOffset() == 384*i + 192 + 12*i &&
                notes.get(i).getVelocity() == 14-i, "bass missing part 2 bar " + i);
        ((AbstractButton)component(p, "bass.clip")).doClick(0);
        check(form.build(true).end == 384, "bass clipping");
        tabs.setSelectedIndex(0);
        length.setSelectedItem(3);
        check(!clip.isSelected() && form.build(true).end == count*384, "non-divisor should not round up");
        var cycled = render(form).getMMLEventAtIndex(0).getMMLNoteEventList();
        for (int i = 0; i < count; i++) check(cycled.get(i).getNote() == new int[]{48,55,57}[i % 3], "chord cycling");
        length.setSelectedItem(8);
        ((JComboBox<?>)component(p, "chord.7")).setSelectedItem("Dm");
        ((JSpinner)component(p,"chord.repeats")).setValue(2);
        ((JSpinner)component(p,"chord.start")).setValue(3);
        check(!clip.isVisible() && form.build(true).start == 2*384 && form.build(true).end == 18*384, "16-bar duration");
        var extended = render(form).getMMLEventAtIndex(0).getMMLNoteEventList();
        check(extended.size() == 16 && extended.get(15).getNote() == 50 && extended.get(15).getVelocity() == 6 + count - 1,
                "last repeat lost chord 8 or rhythm");
        check(java.util.Arrays.equals(before, score.getObjectState()), "source changed");
        System.out.println("PASS capture, save, reload, chord and bass insertion, explicit cropping, MMI, " + count + " bars");
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("rhythm-form-");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    test(dir);
                    savedBars(dir.resolve("four"), 4);
                    savedBars(dir.resolve("eight"), 8);
                }
                catch (Exception e) { throw new AssertionError(e); }
            });
        } finally {
            try (var files=Files.walk(dir)) {
                for (var f:files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(f);
            }
        }
    }
}
