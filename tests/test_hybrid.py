"""Integration checks for the hand-off between PDF, candidate selection and the editor."""
from pathlib import Path
import sys
from types import SimpleNamespace as NS
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging" / "omr"))
from recognize import append_page, chord_hints, cross_check, second_size, signatures
from score_check import inspect_score


def fixture(content="CDEF", div=1):
    root = ET.fromstring(f"""<score-partwise><part id="P1"><measure number="1"><attributes>
        <divisions>{div}</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
        </attributes></measure></part></score-partwise>""")
    for pitch in content:
        note = ET.SubElement(root[0][0], "forward" if pitch == "-" else "note")
        if pitch != "-":
            if pitch.islower():
                ET.SubElement(note, "chord")
            node = ET.SubElement(note, "pitch")
            ET.SubElement(node, "step").text = pitch.upper()
            ET.SubElement(node, "octave").text = "4"
        ET.SubElement(note, "duration").text = str(div)
    return root


class HybridTests(unittest.TestCase):
    def test_normalized_comparison(self):
        a = fixture()
        self.assertEqual(signatures(a), signatures(fixture(div=12)))
        self.assertEqual(cross_check(a, fixture("CDEG"))[1:], ([], {1}, "ok"))
        self.assertEqual(signatures(a), signatures(fixture()))

    def test_coverage_requires_printed_note_and_forward(self):
        a, b = fixture("-CEF"), fixture("CDEF")
        self.assertEqual(cross_check(a, b)[1:], ([], {1}, "ok"))
        self.assertEqual(cross_check(a, b, {1: 1})[1:], ([1], set(), "ok"))
        self.assertEqual(cross_check(a, b, {1: 2})[1:], ([], {1}, "ok"))
        self.assertEqual(cross_check(a, fixture("CDEG"), {1: 1})[1], [])
        self.assertEqual(cross_check(fixture("CEF"), b, {1: 1})[1], [])

    def test_alignment_is_only_a_proposal(self):
        heads = [NS(i=i, staff=0, bar=0, fam="note", cx=50, cy=i * 10, box=(45, i*10-5, 55, i*10+5),
                    attrs={"stem_dir": "up"}, p=.99) for i in range(2)]
        tok = {i: {"real": {"p": .99}, "chord": .1, "cls": {"v": "note_quarter"},
                   "grace": {"v": "none"}, "dots": {"v": 0}, "voice": {"v": 1}, "tup": {"v": "none"}}
               for i in range(2)}
        reading = NS(tok=tok, layout=NS(staves=[NS(system=0, sp=10)], syms=heads,
                      systems=[NS(columns=[[0]])], column=lambda *_: 0))
        self.assertFalse(chord_hints(reading, set(), set())[0])
        self.assertEqual(chord_hints(reading, set(), {1})[0][1]["chord"], 1)
        self.assertEqual(tok[1]["chord"], .1)
        heads[1].attrs["stem_dir"] = "down"
        self.assertFalse(chord_hints(reading, set(), {1})[0])
        heads[1].attrs["stem_dir"] = "up"
        tok[1]["voice"]["v"] = 2
        self.assertFalse(chord_hints(reading, set(), {1})[0])
        self.assertEqual(cross_check(fixture("CDEFG"), fixture("CdEFG"))[1:], ([1], set(), "ok"))
        self.assertEqual(cross_check(fixture("CDEFG"), fixture("CdEfG"))[1], [])

    def test_conflicting_other_part(self):
        a, b = fixture("CDEFG"), fixture("CdEFG")
        for page, notes in ((a, "CDEF"), (b, "CDEG")):
            part = fixture(notes)[0]
            part.set("id", "P2")
            page.append(part)
        self.assertEqual(cross_check(a, b)[1:], ([1], {1}, "ok"))

    def test_unprinted_continuation_does_not_reset_meter(self):
        a, b = fixture(), fixture()
        meter = b.find(".//time")
        meter.set("print-object", "no")
        meter.find("beats").text = "3"
        combined = append_page(a, b, 2)
        self.assertFalse(inspect_score(combined).issues)
        self.assertEqual(combined[0][1].get("number"), "2")
        self.assertIsNone(combined[0][1].find("attributes/time"))
        other = fixture()
        other[0].set("id", "P2")
        self.assertEqual(cross_check(a, other)[3], "layout")
        with self.assertRaisesRegex(ValueError, "PARTS 3"):
            append_page(combined, other, 3)
        with self.assertRaisesRegex(ValueError, "NO_NOTES 3"):
            append_page(combined, fixture("----"), 3)

    def test_distinct_safe_resolutions(self):
        for size in range(640, 4097, 32):
            other = second_size(size)
            self.assertTrue(640 <= other <= 4096 and other % 32 == 0 and size != other)


if __name__ == "__main__":
    unittest.main()
