package jp.fourthline.mabiicco.ui.editor;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import javax.swing.*;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mmlTools.*;

public final class ChordPickerRegression {
    private static final boolean[] ENABLED = {true, true, true, false};
    private static final List<String> SONG = List.of("G","B7","Em","Dm","G");
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static Component find(Component parent, String id) {
        if (id.equals(parent.getName())) return parent;
        if (parent instanceof Container c) for (var child : c.getComponents()) {
            var result = find(child, id);
            if (result != null) return result;
        }
        return null;
    }

    private static void click(Component panel, String id) {
        var button = (AbstractButton)find(panel,id);
        check(button != null && button.isEnabled(), "unavailable option " + id);
        button.doClick(0);
    }

    private static void picker() {
        var panel = new ChordPicker("G");
        click(panel, "picker.root.B");
        click(panel, "picker.quality.0.7");
        check(panel.symbol().equals("B7"), "select B7 from G");
        check(((JLabel)find(panel, "picker.tones")).getText().endsWith("B  ·  D#  ·  F#  ·  A"), "B7 full");
        check(((JLabel)find(panel, "picker.voiced")).getText().endsWith("B  ·  D#  ·  A"), "B7 reduced");
        click(panel, "picker.sign.b");
        var groups = (JTabbedPane)find(panel,"picker.groups");
        for (int i = 0; i < ChordSymbol.GROUPS.size(); i++) {
            groups.setSelectedIndex(i + 1);
            for (String q : ChordSymbol.GROUPS.get(i)) {
                click(panel,"picker.quality." + (i + 1) + "." + q);
                check(panel.symbol().equals("Bb" + q), "missing Bb" + q);
            }
        }
        groups.setSelectedIndex(2);
        click(panel, "picker.quality.2.6/9");
        ((JComboBox<?>)find(panel,"picker.bass")).setSelectedItem("D");
        check(panel.symbol().equals("Bb6/9/D"), "slash selection");
        check(new ChordPicker(panel.symbol()).symbol().equals(panel.symbol()), "reopen slash");
        var manual = new ChordPicker("C");
        ((JTabbedPane)find(manual,"picker.groups")).setSelectedIndex(groups.getTabCount()-1);
        click(manual,"picker.interval.10");
        click(manual,"picker.interval.14");
        check(manual.symbol().equals("C[0,4,7,10,14]"), "custom selection");
        check(Arrays.equals(ChordPattern.pitches(manual.symbol(),4), ChordPattern.pitches("C9",4)), "custom notes");
        check(new ChordPicker(manual.symbol()).symbol().equals(manual.symbol()), "custom reopen");
        var c7 = new ChordPicker("C7");
        check(((JLabel)find(c7, "picker.tones")).getText().endsWith("C  ·  E  ·  G  ·  Bb"), "C7 spelling");
    }

    private static void screen() throws Exception {
        var score = new MMLScore();
        var source = new MMLTrack();
        score.addTrack(source);
        var dialog = new ChordDialog(score,source,0,null,new RhythmStore(Path.of(System.getProperty("user.home"),"empty")),false);
        var f = ChordDialog.class.getDeclaredField("panel");
        f.setAccessible(true);
        var p = (JPanel)f.get(dialog);
        check(!find(p,"chord.picker.1").isEnabled(), "disabled bar");
        ((JComboBox<?>)find(p,"chord.length")).setSelectedItem(5);
        for (int i = 0; i < SONG.size(); i++) {
            var combo = (JComboBox<?>)find(p,"chord."+i);
            var items = new HashSet<Object>();
            int selected = -1;
            for (int j=0; j<combo.getItemCount(); j++) {
                var item = combo.getItemAt(j);
                check(items.add(item),"duplicate " + item);
                if (SONG.get(i).equals(item)) selected = j;
            }
            for (String root : ChordSymbol.ROOTS) for (String suffix : ChordSymbol.QUALITIES)
                check(items.contains(root + suffix), "missing from menu " + root + suffix);
            check(selected >= 0 && selected < combo.getMaximumRowCount(), "select " + SONG.get(i));
            check(find(p,"chord.picker."+i).isEnabled(), "chart disabled");
            combo.setSelectedIndex(selected);
        }
        var result = new MMLScore();
        for (int layer = 0; layer < 3; layer++) {
            if (layer == 1) ((JComboBox<?>)find(p,"chord.presets")).setSelectedItem(ChordPattern.Rhythm.UP);
            if (layer == 2) {
                ((JTabbedPane)find(p,"chord.tabs")).setSelectedIndex(1);
                ((JComboBox<?>)find(p,"bass.presets")).setSelectedItem(BassLine.Pulse.HOLD);
            }
            var track = new MMLTrack();
            check(dialog.build(true).insert(track, ENABLED), "insert");
            result.addTrack(track);
        }
        var copy = new MMLScore();
        copy.putObjectState(result.generateAll().getObjectState());
        check(!ScoreValidation.validate(copy.generateAll()).hasErrors() && copy.getTotalTickLength()==1920, "MMI");
        var expected = new int[][]{{55,59,62},{59,63,69},{52,55,59},{50,53,57},{55,59,62}};
        for (int i=0; i<5; i++) {
            for (int part=0; part<3; part++) {
                var note = copy.getTrack(0).getMMLEventAtIndex(part).getMMLNoteEventList().get(i);
                check(note.getNote()==expected[i][part] && note.getTickOffset()==i*384, "block chord " + i);
            }
            check(copy.getTrack(2).getMMLEventAtIndex(0).getMMLNoteEventList().get(i).getNote()==expected[i][0]-24, "bass");
        }
        var notes=copy.getTrack(1).getMMLEventAtIndex(0).getMMLNoteEventList();
        for (int i=0;i<8;i++) check(notes.get(8+i).getNote()==new int[]{59,63,66,69}[i%4], "B7 arpeggio");
        System.out.println("PASS mouse chart, drop-down G B7 Em Dm G, voiced chords, arpeggio, bass and MMI");
    }

    private static void coverage() throws Exception {
        var score = new MMLScore();
        int count=0;
        for (String root : ChordSymbol.ROOTS) for (String suffix : ChordSymbol.QUALITIES) {
            String symbol = root + suffix;
            var track = new MMLTrack();
            var all = ChordPattern.pitches(symbol,4);
            var voiced = ChordPattern.chordVoicing(all);
            check(voiced[0]==all[0] && voiced.length==Math.min(3,all.length),symbol);
            check(new ChordPattern(score, symbol, 4, 8, 1, 1, ChordPattern.Rhythm.HOLD).insert(track, ENABLED), symbol);
            for (int i = 0; i < voiced.length; i++)
                check(track.getMMLEventAtIndex(i).getMMLNoteEventList().get(0).getNote() == voiced[i],symbol);
            var bass = new MMLTrack();
            check(ChordPattern.bass(score, List.of(symbol), 2, 8, 1, 1, BassLine.Style.ROOT,
                    BassLine.Pulse.QUARTERS, null, false).insert(bass, ENABLED),symbol);
            check(bass.getMMLEventAtIndex(0).getMMLNoteEventList().get(0).getNote()==all[0]-24,symbol+" bass");
            count++;
        }
        for (var rhythm : ChordPattern.Rhythm.values()) {
            var track = new MMLTrack();
            check(new ChordPattern(score,List.of("B7","Cmaj13#11","G7alt","Dm11","Eb9/Bb","F#7b9","A13","C5"),
                    4,8,1,1,rhythm).insert(track,ENABLED),rhythm.name());
            track.generate();
        }
        System.out.println("PASS " + count + " selectable symbols inserted for chord and bass, all accompaniment patterns");
    }

    public static void main(String[] args) throws Exception {
        MabiDLS.getInstance().getAllInst().add(new InstClass("Test,N",0,0,null));
        SwingUtilities.invokeAndWait(() -> {
            try { picker(); screen(); }
            catch (Exception e) { throw new AssertionError(e); }
        });
        coverage();
    }
}
