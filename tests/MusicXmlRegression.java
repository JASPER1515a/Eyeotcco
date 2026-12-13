package jp.fourthline.mabiicco.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.TimeSignature;

/** Generated examples only. No OMR models or user scores are needed. */
public final class MusicXmlRegression {
    private static final List<String> warnings = new ArrayList<>();

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static MMLScore parse(String xml) throws Exception {
        var path = Files.createTempFile("musicxml-regression", ".xml");
        try {
            Files.writeString(path, xml);
            warnings.clear();
            return MusicXmlImport.parse(path, warnings);
        } finally {
            Files.deleteIfExists(path);
        }
    }

    private static void reject(String xml) throws Exception {
        try {
            parse(xml);
            throw new AssertionError("expected rejection");
        } catch (IOException expected) {}
    }

    private static String note(String step, int duration, int voice, int staff, String flags) {
        return "<note>" + flags + "<pitch><step>" + step + "</step><octave>4</octave></pitch>"
                + "<duration>" + duration + "</duration><voice>" + voice + "</voice><staff>" + staff
                + "</staff></note>";
    }

    private static void event(MMLScore s, int track, int lane, int index, int key, int onset, int length) {
        var n = s.getTrack(track).getMMLEventAtIndex(lane).getMMLNoteEventList().get(index);
        check(n.getNote() == key && n.getTickOffset() == onset && n.getTick() == length,
                "event " + track + "/" + lane + "/" + index + " " + n);
    }

    private static void polyphony() throws Exception {
        var score = parse("""
                <score-partwise version="4.0">
                  <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
                  <part id="P1"><measure number="1">
                    <attributes><divisions>12</divisions><staves>2</staves></attributes>
                    <direction><direction-type><dynamics><p/></dynamics></direction-type><staff>1</staff></direction>
                """ + note("C", 48, 1, 1, "<tie type='start'/>") + note("E", 48, 1, 1, "<chord/>")
                + "<backup><duration>48</duration></backup><forward><duration>6</duration></forward>"
                + note("C", 12, 2, 1, "") + "<backup><duration>18</duration></backup>"
                + note("C", 12, 1, 2, "") + "</measure><measure number='2'>"
                + note("C", 12, 1, 1, "<tie type='stop'/>") + note("D", 12, 1, 1, "")
                + "</measure></part></score-partwise>");
        check(warnings.isEmpty(), warnings.toString());
        check(score.getTrackCount() == 2 && score.getTrack(0).getTrackName().equals("Piano 1"), "staff names");
        var original = score.getTrack(0).getMMLEventAtIndex(0).getMMLNoteEventList().get(0);
        check(original.getPreservedTieOffsets().equals(List.of(384)), "preserved tie notation");
        check(original.getVelocity() == 5, "dynamics on staff 1");
        check(score.getTrack(1).getMMLEventAtIndex(0).getMMLNoteEventList().get(0).getVelocity() == 8,
                "independent dynamics on staff 2");
        var reopened = new MMLScore();
        reopened.putObjectState(score.getObjectState());
        for (var s : List.of(score, reopened.generateAll())) {
            event(s, 0, 0, 0, 48, 0, 480);
            event(s, 0, 0, 1, 50, 480, 96);
            event(s, 0, 1, 0, 52, 0, 384);
            event(s, 0, 2, 0, 48, 48, 96);
            event(s, 1, 0, 0, 48, 0, 96);
        }
    }

    private static void meterAndTempo() throws Exception {
        var score = parse("""
                <score-partwise><part id="P1">
                  <measure implicit="yes" number="1">
                    <attributes><divisions>3</divisions><time><beats>3</beats><beat-type>4</beat-type></time></attributes>
                    <direction><sound tempo="90"/></direction>
                    <note><pitch><step>F</step><alter>1</alter><octave>4</octave></pitch><duration>3</duration></note>
                  </measure>
                  <measure number="2">
                    <attributes><key><fifths>1</fifths></key></attributes>
                    <direction><direction-type><metronome><beat-unit>eighth</beat-unit><beat-unit-dot/>
                      <per-minute>160</per-minute></metronome></direction-type><offset>3</offset></direction>
                """ + note("F", 1, 1, 1, "") + note("E", 1, 1, 1, "") + note("D", 1, 1, 1, "") + """
                  </measure>
                  <measure number="3">
                    <attributes><divisions>8</divisions><time><beats>5</beats><beat-type>8</beat-type></time>
                       <transpose><chromatic>-2</chromatic></transpose></attributes>
                    <note><rest/><duration>4</duration></note>
                """ + note("D", 8, 1, 1, "") + """
                  </measure>
                </part>
                <part id="P2">
                  <measure number="1"><attributes><divisions>2</divisions></attributes></measure>
                  <measure number="2"><forward><duration>6</duration></forward></measure>
                  <measure number="3"/>
                  <measure number="4">
                """ + note("G", 2, 1, 1, "") + "</measure></part></score-partwise>");
        check(warnings.isEmpty(), warnings.toString());
        check(score.getBaseTime().equals("1/4"), "pickup meter");
        check(TimeSignature.measureToTick(score, 1) == 96 && TimeSignature.measureToTick(score, 2) == 384
                && TimeSignature.measureToTick(score, 3) == 624, "measure mapping");
        check(score.getTempoOnTick(0) == 90 && score.getTempoOnTick(191) == 90
                && score.getTempoOnTick(192) == 120, "tempo and dotted metronome");
        event(score, 0, 0, 0, 54, 0, 96);
        event(score, 0, 0, 1, 53, 96, 32);
        event(score, 0, 0, 2, 52, 128, 32);
        event(score, 0, 0, 3, 50, 160, 32);
        event(score, 0, 0, 4, 48, 432, 96);
        event(score, 1, 0, 0, 55, 624, 96);
    }

    private static void boundaries() throws Exception {
        String head = "<score-partwise><part id='P1'><measure number='1'>";
        String end = "</measure></part></score-partwise>";
        var wide = parse(head + note("C", 1, 1, 1, "") + note("E", 1, 1, 1, "<chord/>")
                + note("G", 1, 1, 1, "<chord/>") + note("B", 1, 1, 1, "<chord/>") + end);
        check(wide.getTrackCount() == 2, "four-note chord spills into a new track");
        event(wide, 1, 0, 0, 59, 0, 96);
        var tiedChord = parse(head + note("C", 1, 1, 1, "<tie type='start'/>")
                + note("E", 1, 1, 1, "") + note("C", 1, 1, 1, "<chord/><tie type='stop'/>") + end);
        event(tiedChord, 0, 0, 0, 48, 0, 192);
        event(tiedChord, 0, 1, 0, 52, 96, 96);
        var quintuplet = parse(head + "<attributes><divisions>5</divisions></attributes>"
                + note("A", 1, 1, 1, "").repeat(5) + end);
        check(!warnings.isEmpty(), "rounding warning");
        event(quintuplet, 0, 0, 2, 57, 38, 20);
        check(quintuplet.getTotalTickLength() == 96, "no accumulated rounding drift");
        var tiny = parse(head + "<attributes><divisions>96</divisions></attributes>"
                + note("E", 1, 1, 1, "") + note("F", 1, 1, 1, "") + end);
        check(!warnings.isEmpty() && tiny.getTrackCount() == 1, "minimum tick warning");
        event(tiny, 0, 0, 0, 52, 0, 6);
        event(tiny, 0, 1, 0, 53, 0, 6);
        reject(head + "<note><rest/><duration>1</duration></note>" + end);
        reject(head + "<attributes><divisions>0</divisions></attributes>" + note("E", 1, 1, 1, "") + end);
        reject("<!DOCTYPE score-partwise>" + head + note("D", 1, 1, 1, "") + end);
        reject(head + note("G", 1, 1, 1, "") + note("B", 1, 1, 1, "<chord/>").repeat(72) + end);
    }

    public static void main(String[] args) throws Exception {
        polyphony();
        meterAndTempo();
        boundaries();
        System.out.println("PASS direct MusicXML conversion, voices, ties, meters, tempo, rounding and MMI round-trip");
    }
}
