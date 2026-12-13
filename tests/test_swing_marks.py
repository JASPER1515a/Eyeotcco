"""Regression cases for completely local tempo and swing mark recognition."""
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace

import cv2
import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging" / "omr"))
from swing_marks import detect


def mark(bpm=None, equation=None, beat="quarter", scale=3):
    """Draw a fresh test score header from elementary geometry."""
    image = Image.new("L", (scale * 170, scale * 65), 255)
    draw = ImageDraw.Draw(image)

    def line(x, y, right, bottom, width=1):
        draw.line(tuple(round(v * scale) for v in (x, y, right, bottom)),
                  fill=0, width=max(1, round(width * scale)))

    def note(x, y, kind="quarter"):
        box = tuple(round(v * scale) for v in (x-6, y-2.5, x, y+2.5))
        draw.ellipse(box, fill=255 if kind == "half" else 0, outline=0, width=scale)
        line(x, y, x, y-16, .65)
        if kind == "eighth":
            line(x, y-16, x+3, y-10, 1.2)
            line(x+3, y-10, x+3, y-7, .65)
        if kind == "dotted":
            draw.ellipse(tuple(round(v * scale) for v in (x+1, y-1, x+3, y+1)), fill=0)

    if bpm is not None:
        note(16, 39, beat)
        line(21, 33, 29, 33)
        line(21, 36, 29, 36)
    if equation:
        if equation != "tuplet":
            note(87, 40)
            note(104, 40)
            line(87, 24, 104, 24, 2.9)
            if equation == "sixteenth":
                line(87, 29, 104, 29, 2.4)
            line(109, 33, 114, 33, .55)
            line(109, 35.25, 114, 35.25, .55)
        note(124, 40)
        note(142, 40, "quarter" if equation == "quarters" else "eighth")
        if equation in ("tuplet", "three"):
            note(133, 40)
        if equation != "no bracket":
            line(116, 19, 129, 19, .5)
            line(116, 19, 116, 22, .5)
            line(136, 19, 148, 19, .5)
            line(148, 19, 148, 22, .5)
    data = np.array(image)
    if bpm is not None:
        cv2.putText(data, str(bpm), (34*scale, 39*scale), cv2.FONT_HERSHEY_SIMPLEX,
                    .5*scale, 0, max(1, round(scale*1.15)), cv2.LINE_AA)
    if equation and equation != "no bracket":
        cv2.putText(data, "3", (130*scale, 22*scale), cv2.FONT_HERSHEY_SIMPLEX,
                    .23*scale, 0, max(1, round(.5*scale)), cv2.LINE_AA)
    return Image.fromarray(data)


class SwingMarksTest(unittest.TestCase):
    def test_independent_marks_and_varied_tempi(self):
        for scale in (1, 2, 4):
            for bpm in (60, 72, 85, 96, 108, 120, 132, 144, 175, 201):
                with self.subTest(scale=scale, bpm=bpm):
                    self.assertEqual(detect(mark(bpm, scale=scale)), (bpm, None))
            self.assertEqual(detect(mark(equation="swing", scale=scale)), (None, 8))
            self.assertEqual(detect(mark(112, "swing", scale=scale)), (112, 8))

    def test_opening_mark_separates_the_header_from_music(self):
        from recognize import opening_mark
        fragment = mark(140, "swing")
        self.assertEqual(opening_mark(fragment), (140, 8, True))
        self.assertEqual(opening_mark(mark(140, "swing", scale=1)), (140, 8, True))
        page = Image.new("L", (1400, 650), 255)
        page.paste(fragment, (35, 10))
        draw = ImageDraw.Draw(page)
        for y in range(310, 400, 18):
            draw.line((40, y, 1350, y), fill=0, width=2)
        draw.ellipse((250, 325, 270, 340), fill=0)
        before = np.asarray(page).copy()
        self.assertEqual(opening_mark(page), (140, 8, False))
        for x0, y0, x1, y1, _ in page.info['mark_boxes']:
            page.paste(255, (x0, y0, x1, y1))
        self.assertTrue(np.all(np.asarray(page)[:205] == 255))
        np.testing.assert_array_equal(np.asarray(page)[260:], before[260:])

    def test_worker_accepts_a_mark_without_loading_a_model(self):
        from recognize import recognize
        import contextlib
        import io
        import tempfile
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as tmp, patch("recognize.load", side_effect=AssertionError):
            name = Path(tmp) / "tempo.png"
            mark(140, "swing").save(name)
            target = name.with_suffix(".xml")
            stream = io.StringIO()
            with contextlib.redirect_stdout(stream):
                self.assertIsNone(recognize(name, target, "28m"))
            self.assertEqual(stream.getvalue().splitlines(), ["PAGE 1 1", "MARK 140 8", "MARK_ONLY"])
            self.assertFalse(target.exists())

    def test_unrelated_tuplets_and_incomplete_equations(self):
        for eq in ("tuplet", "three", "sixteenth", "no bracket", "quarters"):
            with self.subTest(eq=eq):
                self.assertEqual(detect(mark(120, eq)), (120, None))

    def test_other_beat_units_are_not_quarter_tempos(self):
        for beat in ("half", "eighth", "dotted"):
            self.assertEqual(detect(mark(90, beat=beat)), (None, None))

    def test_only_marks_above_first_staff(self):
        page = Image.new("L", (1500, 2000), 255)
        staff_map = SimpleNamespace(staves=[SimpleNamespace(top=400)])
        page.paste(mark(92, "swing"), (360, 600))
        self.assertEqual(detect(page, staff_map), (None, None))
        page.paste(mark(155), (200, 130))
        self.assertEqual(detect(page, staff_map), (155, None))

    def test_blank_and_conflicting_headers(self):
        self.assertEqual(detect(Image.new("L", (1, 1), 255)), (None, None))
        page = Image.new("L", (1200, 260), 255)
        page.paste(mark(72), (25, 10))
        page.paste(mark(132), (580, 10))
        self.assertEqual(detect(page), (None, None))


if __name__ == "__main__":
    unittest.main()
