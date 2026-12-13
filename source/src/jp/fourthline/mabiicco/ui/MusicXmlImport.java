package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.TimeSignature;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTicks;

/** Reads the portable recognizer's uncompressed, partwise MusicXML, before any MIDI rendering. */
final class MusicXmlImport {
    private static final int QUARTER = MMLTickTable.TPQN;
    private static final int MIN = MMLTicks.minimumTick();
    private final MMLScore score = new MMLScore();
    private final List<String> warnings;
    private final Map<Integer, Integer> tempos = new TreeMap<>();
    private Meter meter = new Meter(4, 4);
    private Meter displayed;
    private double barStart;

    private record Meter(int beats, int base) {
        int ticks() { return beats * (4 * QUARTER / base); }
        boolean valid() {
            return beats > 0 && (beats <= 32 || beats == 64) && base > 0 && base <= 64
                    && Integer.bitCount(base) == 1;
        }
    }
    private record Note(int pitch, int start, int end, boolean tieIn, boolean tieOut) {}
    private record Tie(int pitch, int tick) {}

    private static final class Staff {
        final Map<String, List<Note>> voices = new LinkedHashMap<>();
        final TreeMap<Integer, Integer> volumes = new TreeMap<>();
    }

    private static final class Part {
        final String name;
        final List<Element> measures;
        final Map<Integer, Staff> staves = new TreeMap<>();
        int divisions = 1;
        int transpose;

        Part(Element part, String name) {
            this.name = name;
            measures = children(part, "measure");
        }

        Staff staff(Element e) {
            return staves.computeIfAbsent(number(e, "staff", 1), k -> new Staff());
        }
    }

    private MusicXmlImport(List<String> warnings) { this.warnings = warnings; }

    static MMLScore parse(Path path, List<String> warnings) throws Exception {
        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
        try (var input = Files.newInputStream(path)) {
            var root = builder.parse(input).getDocumentElement();
            if (!root.getTagName().equals("score-partwise")) throw invalidScore();
            return new MusicXmlImport(warnings).read(root);
        } catch (NumberFormatException | org.xml.sax.SAXException ex) {
            throw invalidScore();
        }
    }

    private static IOException invalidScore() {
        return new IOException(text("Invalid recognized score.", "인식된 악보 데이터가 올바르지 않습니다.",
                "認識された楽譜データが正しくありません。"));
    }

    private void warn(String message) {
        if (!warnings.contains(message)) warnings.add(message);
    }

    private static List<Element> children(Element parent, String tag) {
        var result = new ArrayList<Element>();
        if (parent != null) {
            for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element e && (tag == null || tag.equals(e.getTagName()))) result.add(e);
            }
        }
        return result;
    }

    private static Element child(Element parent, String tag) {
        if (parent == null) return null;
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element e && tag.equals(e.getTagName())) return e;
        }
        return null;
    }

    private static String value(Element parent, String tag, String fallback) {
        var e = child(parent, tag);
        return e == null ? fallback : e.getTextContent().strip();
    }

    private static int number(Element parent, String tag, int fallback) {
        var e = child(parent, tag);
        return e == null ? fallback : Integer.parseInt(e.getTextContent().strip());
    }

    private MMLScore read(Element root) throws Exception {
        var names = new HashMap<String, String>();
        for (var p : children(child(root, "part-list"), "score-part")) {
            names.put(p.getAttribute("id"), value(p, "part-name", p.getAttribute("id")));
        }
        var parts = new ArrayList<Part>();
        int count = 0;
        for (var p : children(root, "part")) {
            String id = p.getAttribute("id");
            var part = new Part(p, names.getOrDefault(id, id));
            count = Math.max(count, part.measures.size());
            parts.add(part);
        }
        // Align by column, including empty measures and parts that enter late.
        for (int i = 0; i < count; i++) {
            var bars = new ArrayList<Element>();
            for (var part : parts) if (i < part.measures.size()) bars.add(part.measures.get(i));
            readMeter(bars);
            boolean shortBar = false;
            double extent = 0;
            for (var part : parts) {
                if (i >= part.measures.size()) continue;
                var bar = part.measures.get(i);
                shortBar |= "yes".equals(bar.getAttribute("implicit"))
                        || (i == 0 && "0".equals(bar.getAttribute("number")));
                for (var line : children(bar, "barline")) {
                    if (child(line, "repeat") != null) {
                        warn(text("Repeats were imported as written, once.", "도돌이표 구간은 한 번만 가져왔습니다.",
                                "反復部分は楽譜どおりに1回だけ取り込みました。"));
                        shortBar |= "right".equals(line.getAttribute("location"));
                    }
                }
                extent = Math.max(extent, readMeasure(part, bar));
            }
            double span = shortBar && extent > 0 ? extent : Math.max(meter.ticks(), extent);
            int start = tick(barStart);
            barStart += span;
            setMeter(start, tick(barStart) - start);
        }
        for (var part : parts) {
            for (var entry : part.staves.entrySet()) {
                String name = part.name + (part.staves.size() > 1 ? " " + entry.getKey() : "");
                addTracks(name, entry.getValue());
            }
        }
        if (score.getTrackCount() == 0) {
            throw new IOException(text("No playable notes found.", "연주할 수 있는 노트가 없습니다.",
                    "演奏可能な音符がありません。"));
        }
        for (var tempo : tempos.entrySet()) {
            new MMLTempoEvent(tempo.getValue(), tempo.getKey()).appendToListElement(score.getTempoEventList());
        }
        return score.generateAll();
    }

    private void readMeter(List<Element> bars) {
        for (var bar : bars) {
            var time = child(child(bar, "attributes"), "time");
            if (time == null) continue;
            var next = new Meter(number(time, "beats", 0), number(time, "beat-type", 0));
            if (next.valid()) {
                meter = next;
                return;
            }
            warn(text("An unsupported time signature was ignored.", "지원하지 않는 박자표는 건너뛰었습니다.",
                    "対応していない拍子記号を省略しました。"));
        }
    }

    // MML only changes meter at a bar line. Give a pickup its own exact meter, then restore the printed one.
    private void setMeter(int start, int span) throws Exception {
        var next = meter;
        if (span != meter.ticks()) {
            for (int base = 1; base <= 64; base *= 2) {
                int unit = 4 * QUARTER / base;
                var candidate = new Meter(span / unit, base);
                if (candidate.valid() && candidate.ticks() == span) {
                    next = candidate;
                    break;
                }
            }
        }
        if (span != next.ticks()) {
            warn(text("Some bar lines cannot be shown exactly.", "일부 마디선은 정확한 위치에 표시할 수 없습니다.",
                    "一部の小節線を正しい位置に表示できません。"));
        }
        if (start == 0) score.setBaseTime(next.beats + "/" + next.base);
        else if (!next.equals(displayed)) {
            var change = new TimeSignature(score, start, next.beats, next.base);
            if (TimeSignature.measureToTick(score, change.getMeasureOffset()) != start) return;
            score.addTimeSignature(change);
        }
        displayed = next;
    }

    private int tick(double position) throws IOException {
        if (!Double.isFinite(position) || position < -0.001 || position >= MMLEvent.MAX_TICK - MIN) {
            throw invalidScore();
        }
        int result = (int) Math.round(position);
        if (Math.abs(position - result) > 0.0001) timingWarning();
        return result;
    }

    private void timingWarning() {
        warn(text("Some timing was rounded to fit MML.", "일부 음표와 쉼표 길이를 MML에서 표현할 수 있게 조정했습니다.",
                "一部の音符や休符の長さをMMLで表現できる値に調整しました。"));
    }

    private double readMeasure(Part part, Element bar) throws IOException {
        double cursor = 0, chordStart = 0, extent = 0;
        for (var item : children(bar, null)) {
            double unit = (double) QUARTER / part.divisions;
            double duration = number(item, "duration", 0) * unit;
            if (duration < 0) throw invalidScore();
            switch (item.getTagName()) {
                case "attributes" -> {
                    part.divisions = number(item, "divisions", part.divisions);
                    if (part.divisions <= 0) throw invalidScore();
                    var transpose = child(item, "transpose");
                    if (transpose != null) part.transpose = number(transpose, "chromatic", 0)
                            + 12 * number(transpose, "octave-change", 0);
                }
                case "backup" -> {
                    if (cursor < duration - 0.001) timingWarning();
                    cursor = Math.max(0, cursor - duration);
                }
                case "forward" -> cursor += duration;
                case "direction", "sound" -> direction(part, item, barStart + cursor
                        + unit * number(item, "offset", 0));
                case "note" -> {
                    if (child(item, "grace") != null) {
                        warn(text("Grace notes without a duration were omitted.", "길이가 없는 꾸밈음은 생략했습니다.",
                                "長さのない装飾音符を省略しました。"));
                        continue;
                    }
                    if (child(item, "chord") == null) {
                        chordStart = cursor;
                        cursor += duration;
                    }
                    extent = Math.max(extent, chordStart + duration);
                    if (child(item, "rest") == null) note(part, item, barStart + chordStart, duration);
                }
            }
            extent = Math.max(extent, cursor);
        }
        return extent;
    }

    private void direction(Part part, Element item, double position) throws IOException {
        var sound = "sound".equals(item.getTagName()) ? item : child(item, "sound");
        var type = child(item, "direction-type");
        var metronome = child(type, "metronome");
        boolean explicitTempo = sound != null && sound.hasAttribute("tempo");
        if (explicitTempo || metronome != null) {
            double bpm;
            if (explicitTempo) bpm = Double.parseDouble(sound.getAttribute("tempo"));
            else {
                double unit = switch (value(metronome, "beat-unit", "quarter")) {
                    case "whole" -> 4;
                    case "half" -> 2;
                    case "eighth" -> 0.5;
                    case "16th" -> 0.25;
                    default -> 1;
                };
                if (child(metronome, "beat-unit-dot") != null) unit *= 1.5;
                bpm = unit * Double.parseDouble(value(metronome, "per-minute", "0"));
            }
            if (bpm >= 1 && bpm <= 1000) tempos.put(tick(Math.max(0, position)), (int) Math.round(bpm));
            else warn(text("An unsupported tempo was omitted.", "지원하지 않는 템포는 생략했습니다.",
                    "対応していないテンポを省略しました。"));
        }
        for (var mark : children(child(type, "dynamics"), null)) {
            int volume = switch (mark.getTagName()) {
                case "ppp" -> 2;
                case "pp" -> 4;
                case "p" -> 5;
                case "mp" -> 7;
                case "mf" -> 9;
                case "f" -> 11;
                case "ff" -> 13;
                case "fff" -> 15;
                default -> -1;
            };
            if (volume >= 0) part.staff(item).volumes.put(tick(Math.max(0, position)), volume);
        }
    }

    private void note(Part part, Element item, double position, double duration) throws IOException {
        var pitch = child(item, "pitch");
        // Copisteria already applies key signatures, accidentals and octave lines to the pitch.
        String step = value(pitch, "step", "?");
        int semitone = step.length() == 1 ? "C D EF G A B".indexOf(step) : -1;
        int octave = number(pitch, "octave", -99);
        int key = octave * 12 + semitone + number(pitch, "alter", 0) + part.transpose;
        if (pitch == null || semitone < 0 || key < -1 || key >= 108 || duration <= 0) {
            warn(text("Unpitched, out-of-range or zero-length notes were omitted.",
                    "음높이 또는 길이가 없거나 음역을 벗어난 노트는 생략했습니다.",
                    "音高や長さがない音符、音域外の音符を省略しました。"));
            return;
        }
        int start = tick(position), end = tick(position + duration);
        if (start > 0 && start < MIN) {
            start = start * 2 < MIN ? 0 : MIN;
            timingWarning();
        }
        if (end < start + MIN) {
            end = start + MIN;
            timingWarning();
        }
        var ties = children(item, "tie");
        if (ties.isEmpty()) ties = children(child(item, "notations"), "tied");
        boolean in = false, out = false;
        for (var tie : ties) {
            String type = tie.getAttribute("type");
            in |= type.equals("stop") || type.equals("continue");
            out |= type.equals("start") || type.equals("continue");
        }
        var voice = part.staff(item).voices.computeIfAbsent(value(item, "voice", "1"), k -> new ArrayList<>());
        voice.add(new Note(key, start, end, in, out));
    }

    // Resolve ties before allocating lanes. A chord's tied member may follow its new root in the XML.
    private List<MMLNoteEvent> resolveTies(Staff staff, List<Note> notes) {
        notes.sort(Comparator.comparingInt(Note::start));
        var events = new ArrayList<MMLNoteEvent>();
        var pending = new HashMap<Tie, ArrayDeque<MMLNoteEvent>>();
        for (var n : notes) {
            var starts = pending.get(new Tie(n.pitch, n.start));
            var event = n.tieIn && starts != null ? starts.poll() : null;
            if (event != null) {
                event.addTieOffset(event.getTick());
                event.setTick(n.end - event.getTickOffset());
            } else {
                if (n.tieIn) tieWarning();
                var volume = staff.volumes.floorEntry(n.start);
                event = new MMLNoteEvent(n.pitch, n.end - n.start, n.start,
                        volume == null ? MMLNoteEvent.INIT_VOL : volume.getValue());
                events.add(event);
            }
            if (n.tieOut) pending.computeIfAbsent(new Tie(n.pitch, n.end), k -> new ArrayDeque<>()).add(event);
        }
        if (pending.values().stream().anyMatch(q -> !q.isEmpty())) tieWarning();
        return events;
    }

    private void addTracks(String name, Staff staff) throws IOException {
        // A lane is monophonic. Keep MusicXML voices distinct even when two attack the same pitch.
        var lanes = new ArrayList<List<MMLNoteEvent>>();
        for (var notes : staff.voices.values()) {
            int first = lanes.size();
            for (var event : resolveTies(staff, notes)) {
                int lane = first;
                while (lane < lanes.size()) {
                    var line = lanes.get(lane);
                    int gap = event.getTickOffset() - line.get(line.size() - 1).getEndTick();
                    if (gap == 0 || gap >= MIN) break;
                    lane++;
                }
                if (lane >= (MMLScore.MAX_TRACK - score.getTrackCount()) * 3) {
                    throw new IOException(text("The score needs more than 24 tracks.", "악보에 24개를 초과하는 트랙이 필요합니다.",
                            "楽譜に必要なトラック数が上限の24を超えています。"));
                }
                if (lane == lanes.size()) lanes.add(new ArrayList<>());
                lanes.get(lane).add(event);
            }
        }
        for (int i = 0; i < lanes.size(); i += 3) {
            var track = new MMLTrack();
            track.setTrackName(name + (lanes.size() > 3 ? " (" + (i / 3 + 1) + ")" : ""));
            for (int j = 0; j < 3 && i + j < lanes.size(); j++) {
                track.getMMLEventAtIndex(j).getMMLNoteEventList().addAll(lanes.get(i + j));
            }
            score.addTrack(track);
        }
    }

    private void tieWarning() {
        warn(text("Unmatched ties were left as separate notes.", "짝이 맞지 않는 붙임줄은 연결하지 않았습니다.",
                "対応する音符のないタイは接続していません。"));
    }
}
