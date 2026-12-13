"""Use visible SMuFL glyphs in a digital PDF as evidence for the printed-score reader."""
import ctypes
import math
from collections import defaultdict
from typing import NamedTuple

import pypdfium2.raw as pdf


# Only single glyphs with an unambiguous visual meaning. A black notehead does
# not encode a duration. Whole rests can mean a full measure, so skip them.
_SYMBOLS = {
    0xE0A2: "note_whole", 0xE0A3: "note_half", 0xE0A4: "note_black",
    0xE260: "accid_flat", 0xE261: "accid_natural", 0xE262: "accid_sharp",
    0xE263: "accid_dsharp", 0xE264: "accid_dflat",
    0xE4E4: "rest_half", 0xE4E5: "rest_quarter", 0xE4E6: "rest_eighth",
    0xE4E7: "rest_16th", 0xE4E8: "rest_32nd", 0xE4E9: "rest_64th", 0xE4EA: "rest_128th",
}
_FILLED = {"note_quarter", "note_eighth", "note_16th", "note_32nd", "note_64th",
           "note_128th", "note_256", "note_512"}


class Glyph(NamedTuple):
    cls: str
    box: tuple

    @property
    def x(self):
        return (self.box[0] + self.box[2]) / 2

    @property
    def y(self):
        return (self.box[1] + self.box[3]) / 2


def _visible_music(text, i):
    # Private-use code points are also used by icon fonts. Validate the font
    # separately and ignore invisible text layers common on scanned pages.
    name = ctypes.create_string_buffer(256)
    n = pdf.FPDFText_GetFontInfo(text, i, name, len(name), None)
    if not 0 < n <= len(name) or pdf.FPDFText_HasUnicodeMapError(text, i):
        return False
    font = name.value.rsplit(b"+", 1)[-1].lower().removesuffix(b"-regular")
    if font not in (b"leland", b"bravura"):
        return False
    obj = pdf.FPDFText_GetTextObject(text, i)
    if not obj or pdf.FPDFTextObj_GetTextRenderMode(obj) not in (
            pdf.FPDF_TEXTRENDERMODE_FILL, pdf.FPDF_TEXTRENDERMODE_FILL_STROKE):
        return False
    rgba = [ctypes.c_uint() for _ in range(4)]
    return (pdf.FPDFText_GetFillColor(text, i, *rgba)
            and rgba[3].value >= 128 and min(c.value for c in rgba[:3]) < 192)


def extract(page, width, height):
    """Read supported symbols in rendered pixel coordinates. No text layer is required."""
    def pixel(x, y):
        # Use the same crop box, origin and intrinsic rotation as page.render().
        # Map at subpixel resolution to retain half-space pitch placement.
        a, b = ctypes.c_int(), ctypes.c_int()
        if not pdf.FPDF_PageToDevice(page, 0, 0, width * 16, height * 16, 0, x, y, a, b):
            raise ValueError("Invalid PDF coordinates")
        return a.value / 16, b.value / 16

    try:
        text = page.get_textpage()
        try:
            count = text.count_chars()
            if count > 50000:
                return []
            glyphs = {}
            for i in range(count):
                cls = _SYMBOLS.get(pdf.FPDFText_GetUnicode(text, i))
                if not cls or not _visible_music(text, i):
                    continue
                left, bottom, right, top = text.get_charbox(i)
                x0, y0 = pixel(left, top)
                x1, y1 = pixel(right, bottom)
                x0, x1 = sorted((x0, x1))
                y0, y1 = sorted((y0, y1))
                if 0 <= x0 < x1 <= width and 0 <= y0 < y1 <= height:
                    glyphs[Glyph(cls, (x0, y0, x1, y1))] = None
            return list(glyphs)
        finally:
            text.close()
    except Exception:
        # Malformed ToUnicode maps and unsupported PDFium versions must not
        # prevent the usual image recognition path.
        return []


def _rows(symbols, spacing, staff_map):
    if staff_map is not None:
        return [(s.x0, s.x1, (s.top + s.bottom) / 2, s.spacing) for s in staff_map.staves
                if 0.8 * spacing <= s.spacing <= 1.2 * spacing]
    # A measure box spans four spaces. If precise lines are unavailable,
    # require detector agreement and validate each measure independently.
    rows = []
    for d in symbols:
        if d["cls"] == "measure" and d["conf"] >= 0.7:
            x0, y0, x1, y1 = d["xyxy"]
            if abs(y1 - y0 - 4 * spacing) <= 0.32 * spacing:
                rows.append((x0, x1, (y0 + y1) / 2, spacing))
    return rows


def _locate(glyph, rows):
    near = sorted((abs(glyph.y - mid) / sp, i) for i, (left, right, mid, sp) in enumerate(rows)
                  if left <= glyph.x <= right and abs(glyph.y - mid) <= 4.5 * sp)
    if not near or (len(near) > 1 and near[1][0] - near[0][0] < 1):
        return None
    return near[0][1]


def _chord_partner(head, matched, symbols, sp):
    """A missing black head may inherit rhythm only from a clear aligned chord."""
    partners = []
    for other, indexes in matched.items():
        if (other.cls != "note_black" or not indexes or abs(other.x - head.x) > 0.14 * sp
                or not 0.85 * sp <= abs(other.y - head.y) <= 4 * sp):
            continue
        d = max((symbols[i] for i in indexes), key=lambda d: d["conf"])
        attrs = d.get("attrs") or {}
        if (d["cls"] not in _FILLED or d["conf"] < 0.85 or attrs.get("stem_dir") not in ("up", "down")
                or attrs.get("grace", "<na>") != "<na>"):
            return None
        partners.append(d)
    if len({(d["cls"], d["attrs"]["stem_dir"], d["attrs"].get("voice_slot"),
             d["attrs"].get("dots")) for d in partners}) == 1:
        return partners[0]
    return None


def _record(head, source, cls, pos, confidence):
    x0, y0, x1, y1 = head.box
    d = dict(source, cls=cls, conf=confidence, xyxy=list(head.box), bbox=[x0, y0, x1 - x0, y1 - y0])
    if pos is not None:
        d["attrs"] = dict(source.get("attrs") or {}, staff_position=str(pos))
        d["attr_p"] = dict(source.get("attr_p") or {}, staff_position=0.999)
        d["attr_dist"] = source.get("attr_dist") or {}
    return d


def _aligned(symbols, glyphs, spacing, staff_map):
    """Yield one set of glyph matches per independently verified staff."""
    if not symbols or not glyphs or not spacing or spacing < 3 or not math.isfinite(spacing):
        return
    rows = _rows(symbols, spacing, staff_map)
    if not rows:
        return
    by_row, boxes = defaultdict(list), defaultdict(list)
    for g in dict.fromkeys(glyphs):
        row = _locate(g, rows)
        if row is not None:
            by_row[row].append(g)
    for i, d in enumerate(symbols):
        family = d["cls"].partition("_")[0]
        if family in ("note", "rest", "accid"):
            box = Glyph(d["cls"], tuple(d["xyxy"]))
            row = _locate(box, rows)
            if row in by_row:
                boxes[row, family].append((i, box))

    for row, group in by_row.items():
        _, _, mid, sp = rows[row]
        matched, positions = {}, {}
        for head in group:
            family = head.cls.partition("_")[0]
            if family == "note":
                # Reject cue-sized notes and centers off the line/space grid.
                pos = (mid - head.y) * 2 / sp
                w, h = head.box[2] - head.box[0], head.box[3] - head.box[1]
                if not (0.85 * sp <= h <= 1.22 * sp and sp <= w <= 2 * sp and abs(pos - round(pos)) < 0.28):
                    continue
                positions[head] = round(pos)
            matched[head] = [i for i, box in boxes[row, family]
                             if abs(box.x - head.x) <= 0.4 * sp and abs(box.y - head.y) <= 0.23 * sp]

        # Evidence must agree in both directions. Never insert isolated symbols
        # from headers, damaged font maps or a different version of the page.
        anchors = [head for head in positions if any(symbols[i]["conf"] >= 0.5 for i in matched[head])]
        strong = [i for i, _ in boxes[row, "note"] if symbols[i]["conf"] >= 0.5]
        covered = {i for head in anchors for i in matched[head]}
        if (len(anchors) < 2 or len(anchors) < 0.6 * len(positions)
                or sum(i in covered for i in strong) < 0.8 * len(strong)):
            continue
        all_hits = [i for indexes in matched.values() for i in indexes]
        if len(all_hits) != len(set(all_hits)):
            continue  # one detector candidate overlaps conflicting glyphs
        missing = set()
        for head in positions:
            if matched[head]:
                continue
            def close(g):
                return abs(g.x - head.x) < 0.65 * sp and abs(g.y - head.y) < 0.45 * sp
            if (not any(close(g) for _, g in boxes[row, "note"])
                    and not any(close(g) for g in positions if g != head)):
                missing.add(head)
        yield sp, matched, positions, missing


def missing_boxes(glyphs, refined, spacing, staff_map=None):
    return {tuple(head.box) for _, _, _, missing in _aligned(refined, glyphs, spacing, staff_map)
            for head in missing}


def uncovered_heads(glyphs, refined, spacing, staff_map=None):
    """Count clear unsupported noteheads, without inferring missing durations."""
    return len(missing_boxes(glyphs, refined, spacing, staff_map))


def reconcile(symbols, glyphs, spacing, staff_map=None):
    """Return detector-format records and the number of distinct PDF glyphs used.

    Validate alignment and coverage per staff. Scans, partial text layers and
    ambiguous staves retain the original detections. Input records are immutable.
    """
    changes, new, used = {}, [], 0
    for sp, matched, positions, missing in _aligned(symbols, glyphs, spacing, staff_map):
        for head, indexes in matched.items():
            pos = positions.get(head)
            if not indexes:
                if head not in missing:
                    continue
                source = {}
                cls = head.cls
                if cls == "note_black":
                    source = _chord_partner(head, matched, symbols, sp)
                    if not source:
                        continue
                    cls = source["cls"]
                new.append(_record(head, source, cls, pos, 0.995))
            else:
                # Preserve duration alternatives for beamed and flagged notes.
                keep = indexes
                if head.cls == "note_black":
                    keep = [i for i in indexes if symbols[i]["cls"] in _FILLED]
                    if not keep:
                        continue
                best = max(keep, key=lambda i: symbols[i]["conf"])
                for i in indexes:
                    changes[i] = None
                if head.cls == "note_black" and len(keep) > 1:
                    for i in keep:
                        d = symbols[i]
                        changes[i] = _record(head, d, d["cls"], pos, d["conf"])
                else:
                    cls = symbols[best]["cls"] if head.cls == "note_black" else head.cls
                    changes[best] = _record(head, symbols[best], cls, pos, 0.999)
            used += 1
    if not used:
        return symbols, 0
    return [changes.get(i, d) for i, d in enumerate(symbols) if changes.get(i, d) is not None] + new, used
