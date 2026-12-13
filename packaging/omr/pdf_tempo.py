"""Opening tempo and swing instructions from visible, positioned PDF text."""
import ctypes
import re
from contextlib import closing
from typing import NamedTuple

import pypdfium2.raw as pdf


# SMuFL individual notes, metronome marks and Unicode musical symbols. An
# isolated black notehead does not tell us the beat unit.
_NOTES = {c: unit for unit, chars in (
    (1, "\ueca2\ue1d2𝅝"), (2, "\ueca3\ueca4\ue1d3\ue1d4𝅗𝅥"),
    (4, "\ueca5\ueca6\ue1d5\ue1d6𝅘𝅥♩"), (8, "\ueca7\ueca8\ue1d7\ue1d8𝅘𝅥𝅮♪"),
    (16, "\ueca9\uecaa\ue1d9\ue1da𝅘𝅥𝅯")) for c in chars}
_DOTS = ".·\uecb7\ue1e7\ue1fc𝅭"
_PAIRS = {"♫": 8, "♬": 16}
_HEADS = "\ue0a4\ue1f0\ue1f1"
_FLAGS = {"\ue240": 8, "\ue241": 8, "\ue242": 16, "\ue243": 16}
_THREES = "3\ue883\ue1ff\ue202"
_EQUALS = "=＝\ue08f"
_FONTS = {b"bravura", b"bravuratext", b"leland", b"lelandtext", b"petaluma",
          b"petalumatext", b"musejazz", b"musejazztext", b"sebastian"}
_MUSIC = set(_NOTES) | set(_PAIRS) | set(_HEADS + _DOTS + _THREES + _EQUALS) | set(_FLAGS)


class _Glyph(NamedTuple):
    char: str
    x: float
    y: float
    width: float
    height: float
    baseline: float


def _visible(text, i, private):
    if pdf.FPDFText_HasUnicodeMapError(text, i):
        return False
    if private:
        name = ctypes.create_string_buffer(256)
        size = pdf.FPDFText_GetFontInfo(text, i, name, len(name), None)
        font = name.value.rsplit(b"+", 1)[-1].lower().removesuffix(b"-regular")
        if not 0 < size <= len(name) or font not in _FONTS:
            return False
    obj = pdf.FPDFText_GetTextObject(text, i)
    if not obj or pdf.FPDFTextObj_GetTextRenderMode(obj) not in (
            pdf.FPDF_TEXTRENDERMODE_FILL, pdf.FPDF_TEXTRENDERMODE_FILL_STROKE):
        return False
    rgba = [ctypes.c_uint() for _ in range(4)]
    return (pdf.FPDFText_GetFillColor(text, i, *rgba)
            and rgba[3].value >= 128 and min(v.value for v in rgba[:3]) < 192)


def _header(page, text):
    width, height = page.get_size()

    def point(x, y):
        a, b = ctypes.c_int(), ctypes.c_int()
        if not pdf.FPDF_PageToDevice(page, 0, 0, round(width * 16), round(height * 16),
                                     0, x, y, a, b):
            raise ValueError("PDF coordinates unavailable")
        return a.value / 16, b.value / 16

    count = text.count_chars()
    if count > 50000:
        return []
    result = {}
    for i in range(count):
        code = pdf.FPDFText_GetUnicode(text, i)
        char = chr(code)
        private = 0xE000 <= code <= 0xF8FF
        if code <= 32 or (private and char not in _MUSIC):
            continue
        left, bottom, right, top = text.get_charbox(i)
        x, y = point((left + right) / 2, (bottom + top) / 2)
        if not (0 < y < height * 0.35 and 0 < x < width and right > left and top > bottom):
            continue
        if not _visible(text, i, private):
            continue
        a, b = ctypes.c_double(), ctypes.c_double()
        if not pdf.FPDFText_GetCharOrigin(text, i, a, b):
            continue
        baseline = point(a.value, b.value)[1]
        result[_Glyph(char, x, y, right - left, top - bottom, baseline)] = None
        if len(result) > 3000:
            return []
    return sorted(result, key=lambda g: g.x)


def _phrases(glyphs):
    """Join text fragments spatially, since PDF object order need not be reading order."""
    line = []
    for g in sorted(glyphs, key=lambda c: c.baseline):
        if g.char in _MUSIC and g.char not in "=3.":
            continue
        if line and g.baseline - line[0].baseline > 0.25 * max(line[0].height, g.height):
            yield from _split(line)
            line = []
        line.append(g)
    yield from _split(line)


def _split(line):
    phrase = []
    for g in sorted(line, key=lambda c: c.x):
        if phrase:
            last = phrase[-1]
            if g.x - last.x - (g.width + last.width) / 2 > 1.6 * max(last.height, g.height):
                yield phrase
                phrase = []
        phrase.append(g)
    if phrase:
        yield phrase


def _tempo(left, right, scale):
    if not left or not right or not right[0].char.isdecimal():
        return None
    dotted = left[0].char in _DOTS
    note = left[1:] if dotted else left
    if not note or note[0].char not in _NOTES:
        return None
    digits = ""
    previous = None
    for g in right:
        if previous and g.x - previous.x > 1.35 * scale:
            break
        if g.char in "-–—~/":
            return None  # printed range
        if not g.char.isdecimal():
            if g.char in ".," and len(right) > len(digits) + 1 and right[len(digits) + 1].char.isdecimal():
                return None
            break
        digits += g.char
        previous = g
    if len(digits) in (2, 3) and digits[0] != "0":
        bpm = int(digits) * (6 if dotted else 4) / _NOTES[note[0].char]
        return int(bpm + 0.5)
    return None


def _swing(left, right, scale, glyphs):
    def is_note(g):
        return g.char in _NOTES or g.char in _HEADS or g.char in _PAIRS

    if not is_note(left[0]) or not is_note(right[0]):
        return None
    before = [g for g in left if is_note(g)]
    after = [g for g in right if is_note(g)]
    if not before or len(after) < 2:
        return None
    a, b = after[:2]
    # Require a triplet numeral over the right-hand pair, not a stray 3 in a
    # tempo, fingering, time signature or ordinary run of triplets.
    if not any(g.char in _THREES and a.x - 0.3 * scale <= g.x <= b.x + 0.3 * scale
               and 0.4 * scale < min(a.y, b.y) - g.y < 4 * scale for g in glyphs):
        return None
    unit = _NOTES.get(b.char)
    if a.char in _HEADS and b.char in _HEADS:
        flags = {_FLAGS[g.char] for g in glyphs if g.char in _FLAGS
                 and abs(g.x - b.x) < 1.2 * scale and abs(g.y - b.y) < 3 * scale}
        if len(flags) != 1:
            return None
        unit = flags.pop()
    elif unit not in (8, 16) or _NOTES.get(a.char) != unit // 2:
        return None
    if _PAIRS.get(before[0].char) == unit:
        return unit
    if len(before) >= 2 and (all(_NOTES.get(g.char) == unit for g in before[:2])
                             or all(g.char in _HEADS for g in before[:2])):
        return unit
    return None


def _detect(glyphs, width):
    tempos, swings = set(), set()
    for phrase in _phrases(glyphs):
        label = "".join(g.char for g in phrase).casefold().strip("()[]")
        if match := re.fullmatch(r"(?:bpm|tempo)[:=]?([1-9][0-9]{1,2})|([1-9][0-9]{1,2})bpm", label):
            tempos.add(int(match[1] or match[2]))
        if re.search(r"straight|(?:no|non|without|don['’]?t)(?:-|/)?(?:swing|shuffle)", label):
            swings.add(0)
        # Avoid interpreting a centred song title as a performance instruction.
        if 0.41 < (phrase[0].x + phrase[-1].x) / (2 * width) < 0.59:
            continue
        # A tempo and a style may share one text run, e.g. “♩ = 140 Swing”.
        label = re.sub(r"^=[0-9]{2,3}(?:bpm)?|=[0-9]{2,3}(?:bpm)?$", "", label)
        style = r"(?:swing|shuffle|스윙|셔플)"
        unit = r"(?:8(?:ths?)?|16(?:ths?)?|eighths?|sixteenths?)"
        if re.fullmatch(rf"(?:{unit})?{style}(?:{unit})?", label):
            swings.add(16 if "16" in label or "sixteenth" in label else 8)

    for eq in (g for g in glyphs if g.char in _EQUALS):
        scale = max(eq.width * 1.4, eq.height * 2)
        line = [g for g in glyphs if abs(g.y - eq.y) <= 0.85 * scale
                and 0 < abs(g.x - eq.x) < 6 * scale]
        left = [g for g in reversed(line) if g.x < eq.x]
        right = [g for g in line if g.x > eq.x]
        if not left or not right or max(eq.x - left[0].x, right[0].x - eq.x) > 2.8 * scale:
            continue
        if bpm := _tempo(left, right, scale):
            tempos.add(bpm)
        elif swing := _swing(left, right, scale, glyphs):
            swings.add(swing)
    bpm = tempos.pop() if len(tempos) == 1 else None
    swing = swings.pop() if len(swings) == 1 else None
    return (bpm if bpm and 20 <= bpm <= 360 else None, swing or None)


def detect(page) -> tuple[int | None, int | None]:
    """Return quarter notes per minute and swing unit (8 or 16) when unambiguous."""
    try:
        with closing(page.get_textpage()) as text:
            return _detect(_header(page, text), page.get_size()[0])
    except Exception:
        # Text layers are optional. Leave image recognition available.
        return None, None
