"""Conservative checks for Copisteria's partwise MusicXML, before editor import.

All times are rational quarter notes. An issue means "review this bar", never
proof that a different reading of an otherwise plausible melody is correct.
"""
from collections import defaultdict
from copy import deepcopy
from dataclasses import dataclass, field
from fractions import Fraction


_WEIGHTS = {"meter": 4, "short": 2, "long": 3, "gap": 1, "duration": 4,
            "pitch": 4, "accidental": 2, "chord": 3, "overlap": 3, "staff": 4, "tie": 2}
_STEPS = dict(zip("CDEFGAB", (0, 2, 4, 5, 7, 9, 11)))
_ACCIDENTALS = {"sharp": 1, "natural-sharp": 1, "double-sharp": 2, "sharp-sharp": 2,
                "natural": 0, "flat": -1, "natural-flat": -1, "flat-flat": -2, "double-flat": -2}
_LENGTHS = {name: Fraction(32, 2**i) for i, name in enumerate(
    ("maxima", "long", "breve", "whole", "half", "quarter", "eighth", "16th",
     "32nd", "64th", "128th", "256th", "512th", "1024th"))}


@dataclass
class Report:
    issues: dict[int, set[str]] = field(default_factory=dict)
    notes: int = 0

    @property
    def penalty(self):
        return sum(_WEIGHTS[code] for codes in self.issues.values() for code in codes)


def _number(text):
    try:
        return Fraction(text)
    except (ValueError, TypeError, ZeroDivisionError):
        return Fraction(0)


def _meter(time, issues):
    if time.find("senza-misura") is not None:
        return None
    beats, units = time.findall("beats"), time.findall("beat-type")
    try:
        if not beats or len(beats) != len(units):
            raise ValueError
        total = Fraction(0)
        for beat, unit in zip(beats, units):
            counts = [int(n) for n in (beat.text or "").split("+")]
            denominator = int(unit.text or "")
            if min(counts) <= 0 or denominator <= 0:
                raise ValueError
            total += Fraction(4 * sum(counts), denominator)
        return total
    except ValueError:
        issues.add("meter")
        return None


def _duration(event, divisions, issues):
    if event.find("grace") is not None:
        return Fraction(0)
    ticks = _number(event.findtext("duration"))
    if ticks <= 0:
        issues.add("duration")
        return Fraction(0)
    # A measure rest can be drawn as a whole rest in any meter.
    length = _LENGTHS.get(event.findtext("type"))
    if length and event.find("rest[@measure='yes']") is None:
        length *= 2 - Fraction(1, 2 ** len(event.findall("dot")))
        tuplet = event.find("time-modification")
        if tuplet is not None:
            actual = _number(tuplet.findtext("actual-notes"))
            normal = _number(tuplet.findtext("normal-notes"))
            if min(actual, normal) <= 0:
                issues.add("duration")
            else:
                length *= normal / actual
        if abs(length * divisions - ticks) > Fraction(1, 2):
            issues.add("duration")
    return ticks / divisions


def _pitch(pitch, accidental, issues):
    try:
        step = pitch.findtext("step")
        octave = int(pitch.findtext("octave", ""))
        alter = Fraction(pitch.findtext("alter", "0"))
        # Copisteria writes concert pitch. Match MusicXmlImport's MML range.
        editor_key = octave * 12 + _STEPS[step] + alter
        if not 0 <= octave <= 9 or not -1 <= editor_key < 108 or abs(alter) > 3:
            raise ValueError
    except (ValueError, KeyError, TypeError, ZeroDivisionError):
        issues.add("pitch")
        return None
    # A missing printed accidental can be correct due to the key, ties or a
    # prior accidental. Only compare explicit signs with the sounding pitch.
    if accidental in _ACCIDENTALS and alter != _ACCIDENTALS[accidental]:
        issues.add("accidental")
    return step, octave, alter


def _signature(element):
    return (element.tag, sorted(element.attrib.items()), (element.text or "").strip(),
            tuple(_signature(child) for child in element))


@dataclass
class _Bar:
    issues: set = field(default_factory=set)
    pitches: dict = field(default_factory=lambda: defaultdict(list))
    context: dict = field(default_factory=dict)
    linked: bool = False
    length: Fraction = Fraction(0)
    meter: Fraction | None = None


def _part_bars(part):
    divisions, staves, meter = Fraction(1), 1, None
    elapsed, pickup = Fraction(0), None
    bars, attributes, ties = [], {}, {}
    measures = part.findall("measure")
    for index, measure in enumerate(measures, 1):
        bar = _Bar()
        bars.append(bar)
        issues = bar.issues
        cursor = Fraction(0)
        ends = defaultdict(Fraction)
        intervals = defaultdict(list)
        root = None
        for event in measure:
            if event.tag == "attributes":
                for attr in event:
                    attributes[attr.tag, attr.get("number")] = _signature(attr)
                    if attr.tag == "divisions":
                        divisions = _number(attr.text)
                        if divisions <= 0:
                            issues.add("duration")
                            divisions = Fraction(1)
                    elif attr.tag == "staves":
                        staves = _number(attr.text)
                        if staves < 1 or staves.denominator != 1:
                            issues.add("staff")
                    elif attr.tag == "time":
                        meter = _meter(attr, issues)
                continue
            if event.tag not in ("note", "backup", "forward"):
                continue
            duration = _duration(event, divisions, issues)
            if event.tag == "backup":
                root = None
                cursor -= duration
                if cursor < 0:
                    issues.add("overlap")
                    cursor = Fraction(0)
                continue
            staff = _number(event.findtext("staff", "1"))
            if not 1 <= staff <= staves or staff.denominator != 1:
                issues.add("staff")
            if event.tag == "forward":
                root = None
                cursor += duration
                ends[staff] = max(ends[staff], cursor)
                continue

            lane = staff, event.findtext("voice", "1")
            pitches = bar.pitches[lane]
            rest = event.find("rest") is not None
            if event.find("chord") is not None:
                if rest or not root or root[0] != lane or duration > root[2]:
                    issues.add("chord")
                start = root[1] if root else cursor
            else:
                start = cursor
                cursor += duration
                root = None if rest else (lane, start, duration)
                if duration:
                    intervals[lane].append((start, cursor))
            ends[staff] = max(ends[staff], start + duration)
            if rest:
                # The writer pads a missing tail in voice 1 with a hidden rest.
                if event.get("print-object") == "no":
                    issues.add("gap")
                continue
            pitch = event.find("pitch")
            if pitch is None:
                # Do not replace percussion or malformed notes as piano music.
                bar.linked = True
                if event.find("unpitched") is None:
                    issues.add("pitch")
                continue
            key = _pitch(pitch, event.findtext("accidental"), issues)
            pitches.append(key)
            links = {t.get("type") for t in event.findall("tie") + event.findall("notations/tied")}
            if links or event.find("notations/slur") is not None:
                bar.linked = True
            tie = lane, key
            if "stop" in links:
                previous = ties.pop(tie, None)
                if previous is None:
                    if index > 1 or start:
                        issues.add("tie")
                elif previous[1] != elapsed + start:
                    previous[0].issues.add("tie")
                    issues.add("tie")
            if "start" in links:
                if tie in ties:
                    ties[tie][0].issues.add("tie")
                ties[tie] = bar, elapsed + start + duration

        for spans in intervals.values():
            spans.sort()
            if any(a[1] > b[0] for a, b in zip(spans, spans[1:])):
                issues.add("overlap")
        end = max(ends.values(), default=Fraction(0))
        bar.length, bar.meter = end, meter
        if meter and ends:
            if end > meter:
                issues.add("long")
            if index == 1 and 0 < end < meter:
                pickup = end
            # Only the longest voice of each staff needs to fill the bar.
            closing = (measure.find("barline/repeat[@direction='backward']") is not None
                       or measure.findtext("barline[@location='right']/bar-style") == "light-heavy"
                       or (index == len(measures) and pickup and end + pickup == meter))
            partial = measure.get("implicit") == "yes" or (end < meter and (index == 1 or closing))
            if not partial and min(ends.values()) < meter:
                issues.add("short")
        elapsed += end
        bar.context = attributes.copy()
    # Each invocation may be just one page. A tie at the page edge can continue.
    for bar, expected in ties.values():
        if bar is not bars[-1] or expected != elapsed:
            bar.issues.add("tie")
    return bars


def _inspect(root):
    report = Report()
    parts = [_part_bars(part) for part in root.findall("part")]
    for bars in parts:
        for index, bar in enumerate(bars, 1):
            report.notes += sum(map(len, bar.pitches.values()))
            if bar.issues:
                report.issues.setdefault(index, set()).update(bar.issues)
    return report, parts


def inspect_score(root):
    """Return warnings indexed by position across all parts, ignoring printed numbers."""
    return _inspect(root)[0]


def _compatible(old, new):
    if old.linked or new.linked or old.context != new.context or old.pitches.keys() != new.pitches.keys():
        return False
    # A legal upbeat or repeat ending is not evidence to shorten the score.
    if new.length != old.length and new.length != new.meter:
        return False
    # Keep the original pitches in order within each voice. A retry may recover
    # a small omission but must not gain points by deleting notes or voices.
    for lane, before in old.pitches.items():
        after = new.pitches[lane]
        if not before and after:
            return False
        if not len(before) <= len(after) <= len(before) + max(1, len(before) // 3):
            return False
        remaining = iter(after)
        for pitch in before:
            if not any(pitch is None or pitch == other for other in remaining):
                return False
    return True


def _structure(measure):
    return (measure.attrib, [_signature(child) for child in measure
                             if child.tag not in ("note", "backup", "forward")])


def _layout(root):
    return [(part.get("id"), [m.get("number") for m in part.findall("measure")])
            for part in root.findall("part")]


def _fills_missing(current, candidate, count):
    """An XML forward may be intentional. Only a second, PDF-backed reading
    can fill it, without changing existing note lengths or explicit rests."""
    if not count or current.find("forward") is None or candidate.find("forward") is not None:
        return False
    if any(m.find(tag) is not None for m in (current, candidate)
           for tag in ("backup", "note/chord", "note/grace")):
        return False
    def events(m):
        return [(n.findtext("staff", "1"), n.findtext("voice", "1"), n.findtext("duration"),
                 n.findtext("pitch/step"), n.findtext("pitch/octave"), n.findtext("pitch/alter", "0"))
                for n in m.findall("note")]
    before, after = events(current), events(candidate)
    if len(after) - len(before) != count or len(current.findall("note/rest")) != len(candidate.findall("note/rest")):
        return False
    it = iter(after)
    return all(event in it for event in before)


def improve(primary, alternative, recovered=None):
    """Copy only independently clean, compatible bars from a second reading."""
    result = deepcopy(primary)
    if _layout(primary) != _layout(alternative):
        return result, []
    original, first = _inspect(primary)
    _, second = _inspect(alternative)
    changed = set()
    if recovered and len(first) == 1:
        # A printed head missing at one resolution was read at the other.
        for index, count in recovered.items():
            if 1 <= index <= len(first[0]):
                old, new = first[0][index - 1], second[0][index - 1]
                if old.length == new.length == old.meter and _fills_missing(
                        primary.findall("part/measure")[index - 1], alternative.findall("part/measure")[index - 1], count):
                    old.issues.add("gap")
                    original.issues.setdefault(index, set()).add("gap")
    for part, other, old_bars, new_bars in zip(result.findall("part"), alternative.findall("part"),
                                                first, second):
        positions = [i for i, node in enumerate(part) if node.tag == "measure"]
        for i, (old, new, pos, candidate) in enumerate(zip(
                old_bars, new_bars, positions, other.findall("measure")), 1):
            if not old.issues or new.issues or not _compatible(old, new):
                continue
            if _structure(part[pos]) != _structure(candidate):
                continue
            part[pos] = deepcopy(candidate)
            changed.add(i)
    if changed:
        checked = inspect_score(result)
        if checked.penalty >= original.penalty or any(
                not codes <= original.issues.get(i, set()) for i, codes in checked.issues.items()):
            return deepcopy(primary), []
    return result, sorted(changed)
