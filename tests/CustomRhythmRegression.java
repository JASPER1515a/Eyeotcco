package jp.fourthline.mabiicco.ui.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.TimeSignature;

public final class CustomRhythmRegression {
    private static final boolean[] ENABLED = {true, true, true, false};
    private static final List<String> CHORDS = List.of("C", "G", "Am", "F");
    private static final int[][] NOTES = {{48,52,55}, {55,59,62}, {57,60,64}, {53,57,60}};
    private static final Bar BAR = new Bar(384, List.of(
            List.of(new Hit(0,96,13), new Hit(96,48,5), new Hit(192,192,9)),
            List.of(new Hit(48,144,8), new Hit(288,96,14)),
            List.of(new Hit(0,48,10), new Hit(144,48,6), new Hit(240,96,12))));
    private static final CustomRhythm ALL = new CustomRhythm("Three parts", List.of(BAR));

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void reject(Runnable invalid) {
        try {
            invalid.run();
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException expected) {}
    }

    private static MMLScore generate(CustomRhythm pattern, int mask, int volume, boolean uniform) throws Exception {
        var s = new MMLScore();
        var track = new MMLTrack();
        s.addTrack(track);
        var plan = new ChordPattern(s, CHORDS, 4, volume, 1, 2, pattern, mask, uniform);
        check(plan.start == 0 && plan.end == 8 * 384 && plan.insert(track, ENABLED), "eight bars");
        var reopened = new MMLScore();
        reopened.putObjectState(s.generateAll().getObjectState());
        return reopened.generateAll();
    }

    private static List<MMLNoteEvent> notes(MMLScore score, int part) {
        return score.getTrack(0).getMMLEventAtIndex(part).getMMLNoteEventList();
    }

    private static void event(MMLNoteEvent n, int pitch, int start, int ticks, int volume) {
        check(n.getNote() == pitch && n.getTickOffset() == start && n.getTick() == ticks &&
                n.getVelocity() == volume, "unexpected note " + n + " expected " + pitch + "/" + start + "/" + ticks + "/" + volume);
    }

    private static void verifyParts(MMLScore score, int[] sources, int[] tones, int override) {
        for (int voice = 0; voice < 3; voice++) {
            var events = notes(score, voice);
            int index = 0;
            if (voice < sources.length) {
                for (int bar = 0; bar < 8; bar++) {
                    for (var hit : BAR.parts().get(sources[voice])) {
                        event(events.get(index++), NOTES[bar % 4][tones[voice]], 384 * bar + hit.start(),
                                hit.length(), override >= 0 ? override : hit.volume());
                    }
                }
            }
            check(events.size() == index, "extra notes in part " + voice);
        }
        check(notes(score, 3).isEmpty(), "song part modified");
    }

    private static int mobileLength(MMLScore score) {
        var result = ScoreValidation.validate(score);
        check(!result.hasErrors(), "validation " + result.issues());
        var out = ScoreValidation.validateMobileExport(score, score.getTrack(0).getMMLEventList().subList(0, 3), false);
        check(!out.hasErrors() && !out.text().isBlank(), "mobile " + out.issues());
        return out.text().length();
    }

    private static void mappings() throws Exception {
        int[] all = {0,1,2};
        for (int lane = 0; lane < 3; lane++) {
            var one = ALL.selected(1 << lane);
            check(one.voiceCount() == 3, "single part expansion");
            verifyParts(generate(one, 0, 10, false), new int[]{lane,lane,lane}, all, -1);
        }
        var pair = ALL.selected(5);
        check(pair.voiceCount() == 2, "two parts");
        for (int mask : new int[]{3,5,6}) {
            int[] tones = switch (mask) {
                case 3 -> new int[]{0,1};
                case 5 -> new int[]{0,2};
                default -> new int[]{1,2};
            };
            verifyParts(generate(pair, mask, 9, false), new int[]{0,2}, tones, -1);
        }
        var dynamic = generate(ALL, 0, 10, false);
        verifyParts(dynamic, all, all, -1);
        int normal = mobileLength(dynamic);
        for (int v : new int[]{0,1,10,15}) {
            var uniform = generate(ALL, 0, v, true);
            verifyParts(uniform, all, all, v);
            if (v == 10) {
                int flat = mobileLength(uniform);
                check(flat < normal, "uniform failed to reduce MML");
                System.out.println("Custom rhythm C G Am F twice, " + normal + " -> " + flat + " mobile MML characters");
            }
        }
        verifyParts(dynamic, all, all, -1);
        check(ALL.mask() == 7 && ALL.bars().get(0).equals(BAR), "source changed");
    }

    private static void capture() throws Exception {
        var s = new MMLScore();
        var track = new MMLTrack().setMML("MML@v9c1&c4v0d4,v4r4e4g4,v12r2f4,o4c4;");
        s.addTrack(track);
        s.generateAll();
        var muted = notes(s,1).get(1);
        muted.setMute(true);
        var before = s.getObjectState();
        var span = new MMLEditor.TickRange(48,576);
        var head = CustomRhythm.readBar(s, track, 1, span);
        var tail = CustomRhythm.readBar(s, track, 2, span);
        check(head.parts().equals(List.of(List.of(new Hit(48,336,9)), List.of(new Hit(96,96,4)),
                List.of(new Hit(192,96,12)))), "leading rest, mute, song exclusion and bar clipping " + head);
        check(tail.parts().equals(List.of(List.of(new Hit(0,96,9)), List.of(), List.of())), "held note and v0 rest");
        check(CustomRhythm.readBar(s, track, 1, new MMLEditor.TickRange(96,144))
                .parts().get(0).equals(List.of(new Hit(96,48,9))), "both clip edges");
        reject(() -> CustomRhythm.readBar(s, track, 1, new MMLEditor.TickRange(380,390)));
        check(Arrays.equals(before, s.getObjectState()) && muted.isMute(), "capture changed score");
        notes(s,0).get(0).setVelocity(2);
        check(head.parts().get(0).get(0).volume() == 9, "captured live event reference");
    }

    private static void sparse() throws Exception {
        var rhythm = new CustomRhythm("Alternating", List.of(BAR.selected(1), Bar.empty(384), BAR.selected(4)));
        var s = generate(rhythm, 5, 10, false);
        check(notes(s,0).size() == 9 && notes(s,1).size() == 6 && notes(s,2).isEmpty(), "sparse voices");
        event(notes(s,0).get(3), 53, 3*384, 96, 13);
        event(notes(s,1).get(0), 64, 2*384, 48, 10);
        event(notes(s,1).get(3), 62, 5*384, 48, 10);
        var meters = new MMLScore();
        var t = new MMLTrack();
        meters.addTrack(t);
        meters.addTimeSignature(new TimeSignature(meters, 384, 3, 4));
        check(new ChordPattern(meters, List.of("C","G"),4,8,1,1,ALL,0,false).insert(t,ENABLED), "meter");
        meters.generateAll();
        event(notes(meters,0).get(3), 55, 384, 72, 13);
        event(notes(meters,0).get(5), 55, 528, 144, 9);
        check(meters.getTotalTickLength() == 672, "meter drift");
    }

    private static void twoPartCycles() throws Exception {
        var source = new MMLScore();
        var track = new MMLTrack();
        source.addTrack(track);
        for (int i = 0; i < 8; i++) {
            int length = 48 * (i + 1);
            notes(source,0).add(new MMLNoteEvent(48, length, i * 384, 5 + i));
            notes(source,1).add(new MMLNoteEvent(52, length, (i + 1) * 384 - length, 15 - i));
        }
        source.generateAll();
        for (int count : new int[]{4,8}) {
            var span = new MMLEditor.TickRange(0, count * 384);
            var bars = new ArrayList<Bar>();
            for (int i = 1; i <= count; i++) bars.add(CustomRhythm.readBar(source, track, i, span));
            var rhythm = new CustomRhythm("Pair", bars);
            check(rhythm.mask() == 3 && rhythm.voiceCount() == 2, "pair capture");
            var score = generate(rhythm, 3, 8, false);
            check(notes(score,0).size() == 8 && notes(score,1).size() == 8 && notes(score,2).isEmpty(),
                    "two voices through eight bars");
            for (int i = 0; i < 8; i++) {
                int phase = i % count;
                int length = 48 * (phase + 1);
                event(notes(score,0).get(i), NOTES[i % 4][0], i * 384, length, 5 + phase);
                event(notes(score,1).get(i), NOTES[i % 4][1], (i + 1) * 384 - length, length, 15 - phase);
            }
            mobileLength(score);
        }
    }

    private static void boundaries() throws Exception {
        var score = new MMLScore();
        var occupied = new MMLTrack().setMML("MML@r1r1r1r1r1r1r1c4,,;");
        score.addTrack(occupied);
        byte[] before = score.generateAll().getObjectState();
        var plan = new ChordPattern(score, CHORDS,4,10,1,2,ALL,0,true);
        check(!plan.insert(occupied, ENABLED), "last-bar collision");
        check(Arrays.equals(before, score.generateAll().getObjectState()), "partial write");
        var free = new MMLTrack();
        check(!plan.insert(free, new boolean[]{true,true,false}) && free.getMaxTickLength() == 0, "limited instrument");
        reject(() -> ALL.selected(0));
        reject(() -> new CustomRhythm("Empty", List.of()));
        reject(() -> new CustomRhythm("Nine", Collections.nCopies(9, BAR)));
        reject(() -> new ChordPattern(score, CHORDS,4,9,1,1,ALL.selected(3),7,false));
        reject(() -> new Hit(0,5,1));
        reject(() -> new Bar(384, List.of(List.of(new Hit(380,6,1)), List.of(), List.of())));
        reject(() -> new Bar(384, List.of(List.of(new Hit(0,48,1), new Hit(47,48,1)), List.of(), List.of())));
        var shortRest = new CustomRhythm("Rest", List.of(new Bar(384, List.of(
                List.of(new Hit(0,48,8), new Hit(50,96,9)),List.of(),List.of()))));
        reject(() -> new ChordPattern(score, CHORDS,4,8,1,1,shortRest,0,false));
        reject(() -> new ChordPattern(score, List.of("C5"),8,8,1,1,ALL,0,false));
    }

    public static void main(String[] args) throws Exception {
        MabiDLS.getInstance().getAllInst().add(new InstClass("Test,N",0,0,null));
        mappings();
        capture();
        twoPartCycles();
        sparse();
        boundaries();
        System.out.println("PASS custom 1-to-3, 2-to-2, 3-to-3, 4/8-bar pairs, capture, dynamics, MMI, export and collision safety");
    }
}
