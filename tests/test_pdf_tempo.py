"""Synthetic native PDF headers. No score, font file or detector required."""
import sys
import unittest
from contextlib import closing
from pathlib import Path

import pypdfium2 as pdfium

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging" / "omr"))
from pdf_tempo import _detect, _Glyph, detect


def make_pdf(stream):
    def body(data):
        return f"<< /Length {len(data)} >>\nstream\n{data}\nendstream"
    mapping = """/CIDInit /ProcSet findresource begin
12 dict begin
begincmap
/CIDSystemInfo << /Registry (Test) /Ordering (UTF16) /Supplement 0 >> def
/CMapName /Test def
/CMapType 2 def
1 begincodespacerange
<00> <FF>
endcodespacerange
4 beginbfchar
<51> <2669>
<58> <266A>
<5A> <266B>
<4B> <ECA5>
endbfchar
endcmap
CMapName currentdict /CMap defineresource pop
end
end"""
    objects = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Resources << /Font << /F 4 0 R >> >> /Contents 5 0 R >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /ToUnicode 6 0 R >>",
        body(stream), body(mapping)]
    output = "%PDF-1.5\n"
    offsets = []
    for i, obj in enumerate(objects, 1):
        offsets.append(len(output))
        output += f"{i} 0 obj\n{obj}\nendobj\n"
    offset = len(output)
    output += f"xref\n0 {len(objects)+1}\n0000000000 65535 f \n"
    for pos in offsets:
        output += f"{pos:010d} 00000 n \n"
    output += f"trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{offset}\n%%EOF"
    return output.encode("ascii")


def line(text, x=55, y=730, size=14, mode=""):
    return f"BT /F {size} Tf {x} {y} Td {mode} ({text}) Tj ET\n"


def read(stream):
    with pdfium.PdfDocument(make_pdf(stream)) as doc, closing(doc[0]) as page:
        return detect(page)


class NativeHeader(unittest.TestCase):
    # Test font maps Q, X, Z onto Unicode quarter, eighth and beamed eighths.
    def test_quarter_and_swing_equation(self):
        marking = line("Q=140   Z = QX")
        triplet = line("3", x=142, y=742, size=10)
        self.assertEqual(read(marking + triplet), (140, 8))
        self.assertEqual(read(triplet + marking), (140, 8))
        self.assertEqual(read(marking), (140, None))

    def test_wrong_side_or_unrelated_triplet(self):
        for text, x in (("Z = QX", 61), ("Z = XQ", 85), ("Q = QX", 85)):
            self.assertEqual(read(line(text) + line("3", x=x, y=742, size=10)), (None, None))

    def test_text_instructions(self):
        for text, expected in (("Q=140  Swing", (140, 8)), ("Shuffle", (None, 8)),
                               ("SWING 16ths", (None, 16)), ("16th Swing", (None, 16)),
                               ("Tempo: 92", (92, None)), ("125 BPM", (125, None)),
                               ("BPM = 150", (150, None)), ("No Swing", (None, None)),
                               ("Swing Low", (None, None)), ("140", (None, None))):
            with self.subTest(text=text):
                self.assertEqual(read(line(text)), expected)

    def test_dotted_and_non_quarter_beat(self):
        for text, bpm in (("Q.=80", 120), ("X = 140", 70), ("X.=120", 90)):
            self.assertEqual(read(line(text)), (bpm, None))

    def test_invisible_or_untrusted_marks(self):
        for stream in ("", line("Q=140", mode="3 Tr"), line("Swing", mode="1 g"),
                       line("K=120"), line("Q=120", y=250), line("Swing", x=280)):
            with self.subTest(stream=stream):
                self.assertEqual(read(stream), (None, None))

    def test_ambiguous_or_out_of_range(self):
        for stream in (line("Q=120") + line("Q=130", y=690), line("Q=80-100"),
                       line("Q=140.5"), line("Q=1400"), line("Q=900"), line("Q=10"), line("Q=090"),
                       line("Shuffle") + line("Straight", y=690)):
            self.assertEqual(read(stream), (None, None))

    def test_malformed_pdf_fallback(self):
        self.assertEqual(detect(object()), (None, None))


class MusicFontGeometry(unittest.TestCase):
    def glyph(self, symbol, x, y=60):
        return _Glyph(symbol, x, y, 7, 9, y + 4)

    def test_smufl_notes(self):
        for symbol, bpm in (("\ueca5", 140), ("\ue1d5", 140), ("\ueca3", 280),
                            ("\ueca7", 70), ("\ue0a4", None)):
            marks = [self.glyph(c, 50 + i * 10) for i, c in enumerate(symbol + "=140")]
            self.assertEqual(_detect(marks, 600), (bpm, None))

    def test_beamed_sixteenths(self):
        marks = [self.glyph(c, 50 + i * 10) for i, c in enumerate("♬=\ueca7\ueca9")]
        marks.append(self.glyph("\ue883", 75, 45))
        self.assertEqual(_detect(marks, 600), (None, 16))

    def test_separate_heads_need_a_flag_and_triplet(self):
        marks = [self.glyph(c, 50 + i * 12) for i, c in enumerate("\ue0a4\ue0a4=\ue0a4\ue0a4")]
        marks.append(self.glyph("3", 92, 36))
        self.assertEqual(_detect(marks, 600), (None, None))
        marks.append(self.glyph("\ue240", 103, 48))
        self.assertEqual(_detect(marks, 600), (None, 8))


if __name__ == "__main__":
    unittest.main()
