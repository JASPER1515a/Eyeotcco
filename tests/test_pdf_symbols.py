"""Offline PDF glyph reader regression tests. The generated PDF uses no external fonts."""
import copy
import sys
import unittest
from contextlib import closing
from pathlib import Path
from types import SimpleNamespace

import pypdfium2 as pdfium

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging" / "omr"))
from pdf_symbols import Glyph, extract, reconcile, uncovered_heads


def synthetic_pdf(font="Leland", mode=0):
    """One rectangle mapped to U+E0A4 with a subset name and a cropped page."""
    def stream(data):
        return f"<< /Length {len(data)} >>\nstream\n{data}\nendstream"

    objects = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] /CropBox [10 20 190 180] "
        "/Resources << /Font << /F 5 0 R >> >> /Contents 4 0 R >>",
        stream(f"BT /F 20 Tf {mode} Tr 60 100 Td (A) Tj ET"),
        f"<< /Type /Font /Subtype /Type3 /BaseFont /ABCXYZ+{font} /Name /{font} "
        "/FontBBox [0 -125 300 125] /FontMatrix [0.001 0 0 0.001 0 0] "
        "/FirstChar 65 /LastChar 65 /Widths [300] /CharProcs << /A 6 0 R >> "
        "/Encoding << /Type /Encoding /Differences [65 /A] >> /ToUnicode 7 0 R >>",
        stream("300 0 0 -125 300 125 d1 0 -125 300 250 re f"),
        stream("/CIDInit /ProcSet findresource begin 12 dict begin begincmap "
               "1 begincodespacerange <00> <FF> endcodespacerange "
               "1 beginbfchar <41> <E0A4> endbfchar endcmap end end"),
    ]
    data = "%PDF-1.7\n"
    offsets = []
    for i, obj in enumerate(objects, 1):
        offsets.append(len(data))
        data += f"{i} 0 obj\n{obj}\nendobj\n"
    start = len(data)
    data += f"xref\n0 {len(objects)+1}\n0000000000 65535 f \n"
    data += "".join(f"{offset:010d} 00000 n \n" for offset in offsets)
    return (data + f"trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{start}\n%%EOF\n").encode()


def glyph(x, y, cls="note_black"):
    return Glyph(cls, (x - 6, y - 5, x + 6, y + 5))


def detection(x, y, cls="note_quarter"):
    return {"cls": cls, "xyxy": list(glyph(x, y).box), "conf": 0.92,
            "attrs": {"stem_dir": "up", "voice_slot": "2", "staff_position": "0"},
            "attr_p": {"staff_position": 0.8}, "attr_dist": {"dots": {"1": 0.7}}}


class PdfSymbolsTest(unittest.TestCase):
    def setUp(self):
        self.symbols = [{"cls": "measure", "xyxy": [0, 80, 200, 120], "conf": 0.99},
                        detection(20, 105, "note_eighth"), detection(50, 90), detection(80, 100)]
        self.glyphs = [glyph(20, 105), glyph(50, 90), glyph(80, 100, "note_half")]

    def test_pdfium_crop_rotation_subset_and_visibility(self):
        for font in ("Leland", "Bravura"):
            with pdfium.PdfDocument(synthetic_pdf(font)) as doc, closing(doc[0]) as page:
                self.assertEqual(extract(page, 360, 320), [glyph(106, 160)])
                page.set_rotation(90)
                self.assertEqual(extract(page, 320, 360), [Glyph("note_black", (155, 100, 165, 112))])
        for args in (("OtherFont", 0), ("Leland", 3)):
            with pdfium.PdfDocument(synthetic_pdf(*args)) as doc, closing(doc[0]) as page:
                self.assertEqual(extract(page, 360, 320), [])

    def test_original_records_preserved_and_classes_corrected(self):
        symbols = self.symbols + [detection(110, 100, "rest_eighth"), detection(140, 100, "accid_flat")]
        saved = copy.deepcopy(symbols)
        glyphs = self.glyphs + [glyph(110, 100, "rest_quarter"), glyph(140, 100, "accid_sharp")]
        result, count = reconcile(symbols, glyphs, 10)
        self.assertEqual(count, 5)
        self.assertEqual([d["cls"] for d in result], ["measure", "note_eighth", "note_quarter",
                                                      "note_half", "rest_quarter", "accid_sharp"])
        self.assertEqual(result[1]["attrs"]["staff_position"], "-1")
        self.assertEqual(result[2]["attrs"]["staff_position"], "2")
        self.assertEqual(result[1]["attr_dist"], symbols[1]["attr_dist"])
        self.assertEqual(symbols, saved)

    def test_recover_only_corroborated_heads(self):
        for added, expected in ((glyph(20, 95), "note_eighth"), (glyph(130, 95, "note_whole"), "note_whole")):
            glyphs = self.glyphs + [added, added]
            result, count = reconcile(self.symbols, glyphs, 10)
            self.assertEqual((len(result), count), (5, 4))
            self.assertEqual(result[-1]["cls"], expected)
            self.assertEqual(result[-1]["attrs"]["staff_position"], "1")
            self.assertEqual(result[-1]["bbox"], [added.x - 6, added.y - 5, 12, 10])
            self.assertEqual(uncovered_heads(glyphs, result, 10), 0)
        glyphs = self.glyphs + [glyph(130, 95)]
        result, count = reconcile(self.symbols, glyphs, 10)
        self.assertEqual((len(result), count), (4, 3))
        self.assertEqual(uncovered_heads(glyphs, result, 10), 1)

    def test_partial_conflicting_or_unaligned_staves_are_unchanged(self):
        for glyphs in ([], self.glyphs[:2], self.glyphs + [glyph(50, 90, "note_half")],
                       [glyph(120, 100), glyph(150, 100), glyph(180, 100)]):
            result, count = reconcile(self.symbols, glyphs, 10)
            self.assertIs(result, self.symbols)
            self.assertEqual(count, 0)
            self.assertEqual(uncovered_heads(glyphs, result, 10), 0)
        for spacing in (0, None, float("nan")):
            self.assertEqual(reconcile(self.symbols, self.glyphs, spacing), (self.symbols, 0))

    def test_local_staff_coverage_does_not_leak(self):
        staff_map = SimpleNamespace(staves=[
            SimpleNamespace(x0=0, x1=200, top=y - 20, bottom=y + 20, spacing=10) for y in (100, 180)
        ])
        symbols = self.symbols + [detection(20, 175), detection(50, 175), detection(110, 175)]
        glyphs = self.glyphs + [glyph(20, 175), glyph(50, 175), glyph(80, 175, "note_half")]
        result, count = reconcile(symbols, glyphs, 10, staff_map)
        self.assertEqual(count, 3)
        self.assertEqual(result[4:], symbols[4:])
        self.assertEqual(uncovered_heads(glyphs, result, 10, staff_map), 0)


if __name__ == "__main__":
    unittest.main()
