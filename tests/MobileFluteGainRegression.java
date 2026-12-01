import java.util.List;
import javax.sound.midi.*;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Checks one attack and the initial gain for mobile slurs, including the original flute score. */
public final class MobileFluteGainRegression {
    private static Track preview(int program, String source, long resume) throws Exception {
        var scoreTrack = new MMLTrack().setMML("MML@" + source + ",,;");
        var notes = scoreTrack.getMMLEventAtIndex(0).getMMLNoteEventList();
        Track output = new Sequence(Sequence.PPQ, 96).createTrack();
        var instrument = new InstClass("Regression,N", 2, program, null);
        TiePreview.appendPart(output, notes, instrument, 0, 1, 0, resume, (note, volume) -> volume * 8);
        return output;
    }
    private static List<Integer> values(Track track, int channel, int command, int controller) {
        var result = new java.util.ArrayList<Integer>();
        for (int i=0; i<track.size(); i++) {
            if (track.get(i).getMessage() instanceof ShortMessage m && m.getChannel()==channel && m.getCommand()==command
                    && (controller<0 || m.getData1()==controller)) result.add(m.getData2());
        }
        return result;
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        String userMml = "v15cv1l16.&c+v5&c8&c32v1&c+v3&c8&c32v1&c+&c8&c32";
        for (long seek : new long[]{0,120,280}) {
            var actual = preview(1029,userMml,seek);
            check(values(actual,1,ShortMessage.NOTE_ON,-1).equals(List.of(120)), "v15 anchor at " + seek);
            check(values(actual,1,ShortMessage.CONTROL_CHANGE,11).equals(List.of(127)), "fixed gain at " + seek);
        }
        for (int program : GameInstrumentBoundaries.mappedMobilePrograms()) {
            String label = "program " + program;
            var rising = preview(program, "v1c&v10d&v15e", 0);
            check(values(rising, 1, ShortMessage.NOTE_ON, -1).equals(List.of(8)), label + " quiet attack");
            check(values(rising, 1, ShortMessage.NOTE_OFF, -1).size() == 1, label + " one release");
            check(values(rising, 1, ShortMessage.PITCH_BEND, -1).size() == 3, label + " follows both pitch changes");
            check(values(rising, 1, ShortMessage.CONTROL_CHANGE, 11).equals(List.of(127)), label + " one expression");

            var falling = preview(program, "v15c&v1de", 0);
            check(values(falling, 1, ShortMessage.NOTE_ON, -1).equals(List.of(120)), label + " loud attack");
            check(values(falling, 1, ShortMessage.CONTROL_CHANGE, 11).equals(List.of(127)), label + " steady gain");
            check(values(falling, 0, ShortMessage.NOTE_ON, -1).equals(List.of(8)), label + " next detached attack");
            var rested = preview(program, "v10c&v1dr8e", 0);
            check(values(rested, 0, ShortMessage.NOTE_ON, -1).equals(List.of(8)), label + " after rest");

            var silentHead = preview(program, "v0c&v10de", 0);
            check(values(silentHead, 1, ShortMessage.NOTE_ON, -1).isEmpty(), label + " silent attack");
            check(values(silentHead, 0, ShortMessage.NOTE_ON, -1).equals(List.of(80)), label + " after silent slur");
            var zeroJoin = preview(program, "v10c&v0de", 0);
            check(values(zeroJoin, 1, ShortMessage.CONTROL_CHANGE, 11).equals(List.of(127)), label + " sustained head");
            check(values(zeroJoin, 0, ShortMessage.NOTE_ON, -1).isEmpty(), label + " next attack uses v0");
        }
        var pc = preview(5,"v10c&v1d",0);
        check(values(pc,1,ShortMessage.CONTROL_CHANGE,11).equals(List.of(127,13)), "legacy PC flute expression");
        System.out.println("PASS mobile held gain on 13 presets, single attack and release, zero volume, reset, seeking and PC");
    }
}
