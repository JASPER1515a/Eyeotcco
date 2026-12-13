"""Synthetic MusicXML regressions, independent of the detector and model files."""
import sys
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging" / "omr"))
from score_check import improve, inspect_score


def attributes(beats="4", unit="4", divisions=6, staves=1):
    return (f"<attributes><divisions>{divisions}</divisions><staves>{staves}</staves>"
            f"<time><beats>{beats}</beats><beat-type>{unit}</beat-type></time></attributes>")


def note(ticks=6, step="C", extra="", voice="1", staff=1, octave=4, alter=0):
    pitch = (f"<pitch><step>{step}</step><alter>{alter}</alter><octave>{octave}</octave></pitch>"
             if step else "<rest/>")
    return (f"<note>{pitch}<duration>{ticks}</duration><voice>{voice}</voice>"
            f"<staff>{staff}</staff>{extra}</note>")


def motion(kind, ticks):
    return f"<{kind}><duration>{ticks}</duration></{kind}>"


def score(*measures, attrs=None):
    part = ET.Element("part", id="P1")
    for i, content in enumerate(measures):
        opening = (attributes() if attrs is None else attrs) if i == 0 else ""
        part.append(ET.fromstring(f'<measure number="{10+i}">{opening}{content}</measure>'))
    root = ET.Element("score-partwise")
    root.append(part)
    return root


class ScoreChecks(unittest.TestCase):
    def test_count_and_ordinal_positions(self):
        root = score(note(24), note(18), note(30), note(24, None))
        report = inspect_score(root)
        self.assertEqual(report.notes, 3)
        self.assertEqual(report.issues, {2: {"short"}, 3: {"long"}})
        self.assertGreater(report.penalty, 0)

    def test_pickup_and_complement(self):
        self.assertFalse(inspect_score(score(note(), note(24), note(18))).issues)
        root = score(note(24), note(12), note(24))
        root[0][1].set("implicit", "yes")
        self.assertFalse(inspect_score(root).issues)
        self.assertFalse(inspect_score(score(note(24), note(6) +
            '<barline location="right"><repeat direction="backward"/></barline>')).issues)

    def test_meter_changes_and_additive_meter(self):
        root = score(note(15), note(15), attributes("3") + note(18), note(24),
                     attrs=attributes("2+3", "8"))
        self.assertEqual(inspect_score(root).issues, {4: {"long"}})
        self.assertEqual(inspect_score(score(note(), attrs=attributes("4", "0"))).issues,
                         {1: {"meter"}})
        free = "<attributes><time><senza-misura/></time></attributes>"
        self.assertFalse(inspect_score(score(note(), note(42), attrs=free)).issues)

    def test_chords_grace_voice_and_staff(self):
        grace = "<note><grace/><pitch><step>D</step><octave>5</octave></pitch></note>"
        right = grace + note(24) + note(24, "E", "<chord/>") + note(24, "G", "<chord/>")
        second = motion("backup", 24) + motion("forward", 6) + note(6, voice="2")
        left = motion("backup", 12) + note(24, staff=2, voice="5")
        root = score(right + second + left, right + second + left, attrs=attributes(staves=2))
        report = inspect_score(root)
        self.assertFalse(report.issues)
        self.assertEqual(report.notes, 12)

    def test_voice_and_staff_errors(self):
        root = score(note(24), note(24) + motion("backup", 24) + note(18, staff=2, voice="5"),
                     note(24, staff=3), note(18) + motion("backup", 6) + note(12),
                     motion("backup", 1) + note(24), attrs=attributes(staves=2))
        self.assertEqual(inspect_score(root).issues, {
            2: {"short"}, 3: {"staff"}, 4: {"overlap"}, 5: {"overlap"}})

    def test_bad_pitch_duration_and_chord(self):
        root = score(note(24, "H"), note(24, "B", octave=9), note(0),
                     note(24, extra="<chord/>"), note(24, extra="<type>quarter</type>"),
                     note(24) + motion("forward", -1))
        issues = inspect_score(root).issues
        for i, code in enumerate(("pitch", "pitch", "duration", "chord", "duration", "duration"), 1):
            self.assertIn(code, issues[i])

    def test_importable_pitch_range(self):
        root = score(note(24, "B", octave=8), note(24, "C", octave=9), note(24, octave=0))
        self.assertEqual(inspect_score(root).issues, {2: {"pitch"}})

    def test_tuplets_dots_and_whole_measure_rest(self):
        triplet = ("<type>eighth</type><time-modification><actual-notes>3</actual-notes>"
                   "<normal-notes>2</normal-notes></time-modification>")
        bar = note(2, extra=triplet) * 3 + note(9, extra="<type>quarter</type><dot/>")
        rest = ('<note><rest measure="yes"/><duration>15</duration><type>whole</type></note>')
        self.assertFalse(inspect_score(score(bar, rest, attrs=attributes("5", "8"))).issues)

    def test_hidden_padding_not_forward_or_printed_rest(self):
        rest = note(6, None)
        hidden = rest.replace("<note>", '<note print-object="no">')
        root = score(note(18) + rest, note(18) + hidden, motion("forward", 24))
        self.assertEqual(inspect_score(root).issues, {2: {"gap"}})

    def test_accidentals(self):
        sharp = "<accidental>sharp</accidental>"
        root = score(note(24, extra=sharp, alter=1), note(24, extra=sharp),
                     note(24, alter=1), note(24, extra="<accidental>natural</accidental>"))
        self.assertEqual(inspect_score(root).issues, {2: {"accidental"}})

    def test_ties_and_open_page_edges(self):
        start, stop = '<tie type="start"/>', '<tie type="stop"/>'
        root = score(note(24, extra=stop + start), note(24, extra=stop + start),
                     note(24, "D", extra=stop), note(24, extra=start))
        self.assertEqual(inspect_score(root).issues, {2: {"tie"}, 3: {"tie"}})
        written = '<notations><tied type="start"/></notations>'
        clean = score(note(24, extra=start + written), note(24, extra=stop), note(24, extra=start))
        self.assertFalse(inspect_score(clean).issues)


class CandidateSelection(unittest.TestCase):
    def test_only_better_bars_and_independent_trees(self):
        primary = score(note(24), note(18), note(30), note(24))
        other = score(note(24, "G"), note(18) + note(6, "D"), note(24), note(18))
        originals = ET.tostring(primary), ET.tostring(other)
        improved, changed = improve(primary, other)
        self.assertEqual(changed, [2, 3])
        self.assertFalse(inspect_score(improved).issues)
        self.assertEqual(improved[0][0].findtext("note/pitch/step"), "C")
        improved[0][1].clear()
        improved[0][0].clear()
        self.assertEqual(originals, (ET.tostring(primary), ET.tostring(other)))

    def test_incompatible_readings(self):
        primary = score(note(24), note(30))
        for candidate in (score(note(24)), score(note(24), note(24, "A")),
                          score(note(24), note(24, voice="2")), score(note(24), note(24, None)),
                          score(note(24), note(18)), score(note(24), note(24) + "<direction/>"),
                          score(note(24), note(24), attrs=attributes("2", "2")),
                          score(note(24), note(24, extra='<tie type="start"/>'))):
            with self.subTest(xml=ET.tostring(candidate)):
                self.assertEqual(improve(primary, candidate)[1], [])
        other = score(note(24), note(24))
        other[0][0].set("number", "3")
        self.assertEqual(improve(primary, other)[1], [])
        other[0][0].set("number", "10")
        other[0].set("id", "P2")
        self.assertEqual(improve(primary, other)[1], [])

    def test_no_dropping_notes_or_voice(self):
        other = score(note(24), note(24))
        for bad in (note(24) + note(6), note(30) + motion("backup", 30) + note(6, voice="2")):
            self.assertEqual(improve(score(note(24), bad), other)[1], [])

    def test_no_splicing_a_tie(self):
        start = note(30, extra='<tie type="start"/>')
        stop = note(24, extra='<tie type="stop"/>')
        self.assertEqual(improve(score(start, stop), score(note(24), note(24)))[1], [])

    def test_no_shrinking_to_unmarked_pickup(self):
        self.assertEqual(improve(score(note(30)), score(note(6)))[1], [])

    def test_restore_unread_tail_from_retry(self):
        gap = note(6, None).replace("<note>", '<note print-object="no">')
        old = score(note(24), note(18) + gap)
        new = score(note(24), note(18) + note(6, "F"))
        fixed, changed = improve(old, new)
        self.assertEqual(changed, [2])
        self.assertEqual(ET.tostring(fixed), ET.tostring(new))

    def test_keep_healthy_part_and_bar(self):
        primary, other = score(note(24), note(30)), score(note(24), note(24))
        for target, step in ((primary, "D"), (other, "E")):
            part = score(note(24), note(24, step))[0]
            part.set("id", "P2")
            target.append(part)
        improved, changed = improve(primary, other)
        self.assertEqual(changed, [2])
        self.assertEqual(improved[1][1].findtext("note/pitch/step"), "D")
        self.assertFalse(inspect_score(improved).issues)


if __name__ == "__main__":
    unittest.main()
