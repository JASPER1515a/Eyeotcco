package jp.fourthline.mabiicco.ui.editor;

import java.util.Arrays;
import java.util.List;
import jp.fourthline.mmlTools.BarLineType;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.Marker;
import jp.fourthline.mmlTools.TimeSignature;

public final class SwingTimingRegression {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static MMLScore score(String mml) throws Exception {
        var s = new MMLScore();
        s.addTrack(new MMLTrack().setMML(mml));
        return s.generateAll();
    }

    private static MMLScore reopen(MMLScore s) throws Exception {
        var result = new MMLScore();
        result.putObjectState(s.getObjectState());
        return result.generateAll();
    }

    private static MMLNoteEvent event(MMLScore s, int track, int part, int index, int start, int length) {
        var note = s.getTrack(track).getMMLEventAtIndex(part).getMMLNoteEventList().get(index);
        check(note.getTickOffset() == start && note.getTick() == length,
                "expected " + start + " + " + length + " but got " + note);
        return note;
    }

    private static void allParts() throws Exception {
        var source = score("MML@c8&d8e8&f8,g8a8r8g8,r8e8c4,v0c8d8r8e8;");
        source.setTitle("테스트");
        source.setAuthor("Composer");
        source.setUserViewMeasure(18);
        source.getMarkerList().add(new Marker("A", 48));
        source.setBarLineType(1, BarLineType.DOUBLE);
        source.setScorebookPlan(new MMLScore.ScorebookPlan(true, true, 2, 1000, true, false, List.of(96)));
        source.getTrack(0).setScorebookGroups(List.of(0, 1, 1));
        var second = new MMLTrack().setMML("MML@c8&c8d8e8,r8g8,,;");
        second.setTrackName("Accompaniment");
        second.setProgram(6);
        second.setVisible(false);
        source.addTrack(second);
        var requests = second.getMMLEventAtIndex(0).getMMLNoteEventList();
        requests.get(1).deferTieTo(requests.get(2));
        source.getTempoEventList().add(new MMLTempoEvent(100, 0));
        source.getTempoEventList().add(new MMLTempoEvent(146, 48));
        source.generateAll();
        var saved = source.getObjectState();
        var swung = SwingTiming.apply(source, 8, 2, 1);
        check(Arrays.equals(saved, source.getObjectState()), "source was mutated");
        check(swung.getUserViewMeasure() == 18, "view measure");
        check(swung.getTempoEventList().get(1) != source.getTempoEventList().get(1), "shared tempo");
        for (var s : List.of(swung, reopen(swung))) {
            check(s.getTitle().equals("테스트") && s.getAuthor().equals("Composer"), "title and author");
            check(s.getTempoEventList().equals(source.getTempoEventList()), "tempo map");
            check(s.getMarkerList().get(0).getTickOffset() == 48, "marker");
            check(s.getBarLineTypeMap().equals(source.getBarLineTypeMap()), "bar lines");
            check(s.getScorebookPlan().equals(source.getScorebookPlan())
                    && s.getTrack(0).getScorebookGroups().equals(List.of(0, 1, 1)), "scorebook");
            check(s.getTrack(1).getProgram() == 6 && !s.getTrack(1).isVisible()
                    && s.getTrack(1).getTrackName().equals("Accompaniment"), "track metadata");
            check(event(s, 0, 0, 0, 0, 64).isTieToNext(), "slur");
            event(s, 0, 0, 1, 64, 32);
            event(s, 0, 0, 2, 96, 64);
            event(s, 0, 0, 3, 160, 32);
            event(s, 0, 1, 0, 0, 64);
            event(s, 0, 1, 1, 64, 32);
            event(s, 0, 1, 2, 160, 32);
            event(s, 0, 2, 0, 64, 32);
            event(s, 0, 2, 1, 96, 96);
            check(event(s, 0, 3, 0, 0, 64).getVelocity() == 0, "silent note");
            event(s, 0, 3, 2, 160, 32);
            check(event(s, 1, 0, 0, 0, 96).getPreservedTieOffsets().contains(64), "tied subdivision");
            check(s.getTrack(1).getMMLEventAtIndex(0).deferredTieTicks().equals(List.of(160)), "deferred slur");
            event(s, 1, 1, 0, 64, 32);
        }
    }

    private static void ratios() throws Exception {
        var source = score("MML@l8cdefgab>c,,;");
        var triplet = SwingTiming.apply(source, 8, 2, 1);
        var again = SwingTiming.apply(triplet, 8, 2, 1, 4, 2);
        check(again != triplet && Arrays.equals(again.getObjectState(), triplet.getObjectState()), "same ratio");
        var mild = SwingTiming.apply(reopen(triplet), 8, 2, 1, 3, 2);
        var straight = SwingTiming.apply(reopen(mild), 8, 3, 2, 1, 1);
        var reverse = SwingTiming.apply(source, 8, 1, 2);
        for (int i = 0; i < 8; i += 2) {
            int start = i * 48;
            event(mild, 0, 0, i, start, 58);
            event(mild, 0, 0, i + 1, start + 58, 38);
            event(straight, 0, 0, i, start, 48);
            event(straight, 0, 0, i + 1, start + 48, 48);
            event(reverse, 0, 0, i, start, 32);
            event(reverse, 0, 0, i + 1, start + 32, 64);
        }
        var sixteenths = score("MML@l16cdef,r16e8d16,,;");
        var eighthSwing = SwingTiming.apply(sixteenths, 8, 2, 1);
        var sixteenthSwing = SwingTiming.apply(sixteenths, 16, 2, 1);
        event(eighthSwing, 0, 0, 0, 0, 32);
        event(eighthSwing, 0, 0, 1, 32, 32);
        event(eighthSwing, 0, 0, 2, 64, 16);
        event(eighthSwing, 0, 0, 3, 80, 16);
        event(eighthSwing, 0, 1, 0, 32, 48);
        event(sixteenthSwing, 0, 0, 0, 0, 32);
        event(sixteenthSwing, 0, 0, 1, 32, 16);
        event(sixteenthSwing, 0, 0, 2, 48, 32);
        event(sixteenthSwing, 0, 0, 3, 80, 16);
        var gentle = reopen(SwingTiming.apply(sixteenthSwing, 16, 2, 1, 3, 2));
        event(gentle, 0, 0, 0, 0, 28);
        event(gentle, 0, 0, 1, 28, 20);
        event(gentle, 0, 0, 3, 76, 20);
        var late = new MMLScore();
        late.addTrack(new MMLTrack(96, 0, 0).setMML("MML@r8d8,,;"));
        var shifted = reopen(SwingTiming.apply(late, 8, 2, 1));
        check(shifted.getTrack(0).getCommonStartOffset() == 96, "common offset");
        event(shifted, 0, 0, 0, 160, 32);
    }

    private static void oddMeter() throws Exception {
        var s = score("MML@l8cdefgabcdefg,r8d2,,;");
        s.setBaseTime("5/8");
        s.addTimeSignature(new TimeSignature(s, 240, 3, 8));
        s.addTimeSignature(new TimeSignature(s, 384, 4, 4));
        var result = reopen(SwingTiming.apply(s, 8, 2, 1));
        event(result, 0, 0, 4, 192, 48);
        event(result, 0, 0, 5, 240, 64);
        event(result, 0, 0, 6, 304, 32);
        event(result, 0, 0, 7, 336, 48);
        event(result, 0, 0, 8, 384, 64);
        event(result, 0, 1, 0, 64, 176);
        check(result.getTimeSignatureList().size() == 2 && result.getTotalTickLength() == 576, "bar boundaries");
    }

    private static void reject(MMLScore s, int unit, int first, int second) throws Exception {
        var before = s.getObjectState();
        var notes = s.getTrack(0).getMMLEventAtIndex(0).clone();
        try {
            SwingTiming.apply(s, unit, first, second);
            throw new AssertionError("expected rejection");
        } catch (IllegalArgumentException expected) {
            check(!expected.getMessage().isBlank(), "actionable error");
        }
        check(Arrays.equals(before, s.getObjectState()) && notes.equals(s.getTrack(0).getMMLEventAtIndex(0)),
                "source changed after failure");
    }

    private static void transactional() throws Exception {
        var live = score("MML@c8d8,,;");
        var added = new MMLNoteEvent(55, 48, 96, 0);
        added.setMute(true);
        live.getTrack(0).getMMLEventAtIndex(0).addMMLNoteEvent(added);
        var swung = SwingTiming.apply(live, 8, 2, 1);
        check(event(swung, 0, 0, 2, 96, 64).isMute(), "live event and temporary mute");
        check(added.getTick() == 48 && added.getTickOffset() == 96, "source alias");
        reject(live, 4, 2, 1);
        reject(live, 8, 0, 1);
        reject(live, 8, 1, -1);
        reject(live, 16, Integer.MAX_VALUE, 1);
        reject(score("MML@c8d8,r8c64,,;"), 8, 2, 1);
        reject(score("MML@c8r64d8,,;"), 8, 2, 1);
        reject(score("MML@c8&c64,,;"), 8, 2, 1);
        var offset = new MMLScore();
        offset.addTrack(new MMLTrack(24, 0, 0).setMML("MML@r32d8,,;"));
        reject(offset, 8, 1, 2);
    }

    private static void stable() throws Exception {
        var input = score("MML@t120l8cdefgagf,l8gfedcdef,;");
        new MMLTempoEvent(108, 192).appendToListElement(input.getTempoEventList());
        input.generateAll();
        for (var part : input.getTrack(0).getMMLEventList()) {
            var notes = part.getMMLNoteEventList();
            for (int i = 0; i < notes.size(); i += 2) {
                notes.get(i).setTick(49);
                notes.get(i+1).setTickOffset(48 * (i+1) + 1);
                notes.get(i+1).setTick(47);
            }
        }
        var converted = reopen(SwingDialog.convert(input, 8, 1, 1, 2, 1, 140, true));
        check(converted.getTempoOnTick(0) == 140 && converted.getTempoOnTick(192) == 108, "opening tempo only");
        for (int p=0; p<2; p++) for (int i=0; i<8; i+=2) {
            event(converted, 0, p, i, 48*i, 64);
            event(converted, 0, p, i+1, 48*i+64, 32);
        }
        var inferred = SwingGrid.detect(converted, 8);
        check(Arrays.equals(inferred, new int[]{2,1}), "detect after conversion");
        var twice = SwingTiming.stabilized(converted, 8, inferred[0], inferred[1], 2, 1);
        check(Arrays.equals(twice.getObjectState(), converted.getObjectState()), "double swing");
        var small = reopen(SwingTiming.stabilized(score("MML@l32cdefgab>c,,;"),16,1,1,3,2));
        event(small,0,0,2,28,8);
        event(small,0,0,3,36,12);
        check(small.getTotalTickLength()==96, "split drift");
        var empty = new MMLScore();
        empty.addTrack(new MMLTrack());
        var tempoOnly = SwingDialog.convert(empty, 8, 1, 1, 1, 1, 140, false);
        check(tempoOnly.getTempoOnTick(0) == 140 && tempoOnly.getTotalTickLength() == 0, "empty tempo");
    }

    public static void main(String[] args) throws Exception {
        stable();
        allParts();
        ratios();
        oddMeter();
        transactional();
        System.out.println("PASS swing timing, MMI, slurs, tempo, ratio changes, partial bars and rollback");
    }
}
