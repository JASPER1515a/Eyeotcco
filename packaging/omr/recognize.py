"""Offline Eyeotcco reader. PDFium is confined to the calling thread."""
import argparse
from contextlib import closing
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from fractions import Fraction
import hashlib
import os
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

from PIL import Image, ImageOps
import pypdfium2 as pdfium

from pdf_symbols import extract, reconcile, missing_boxes
from score_check import improve, inspect_score


def signal(*fields):
    print(*fields, flush=True)


def pages(source):
    """Do not keep PDF handles or views into bitmap memory in the model."""
    if source.suffix.lower() == ".pdf":
        with pdfium.PdfDocument(source) as book:
            if not len(book):
                raise ValueError("Empty PDF")
            for index in range(len(book)):
                with closing(book[index]) as page:
                    scale = min(300 / 72, 4400 / max(page.get_size()))
                    with closing(page.render(scale=scale, grayscale=True)) as bitmap:
                        image = bitmap.to_pil().convert("L")
                    try:
                        glyphs = extract(page, *image.size)
                    except Exception:
                        # Text may be absent, scrambled or unsupported in a valid PDF.
                        glyphs = []
                    if index == 0:
                        try:
                            import pdf_tempo
                            image.info["opening_mark"] = pdf_tempo.detect(page)
                        except Exception as exc:
                            signal("MARK_FALLBACK", type(exc).__name__)
                yield index + 1, len(book), image, glyphs
    else:
        with Image.open(source) as raw:
            image = ImageOps.exif_transpose(raw).convert("RGBA")
            image.thumbnail((4400, 4400), Image.Resampling.LANCZOS)
            paper = Image.new("L", image.size, 255)
            paper.paste(image.convert("L"), mask=image.getchannel("A"))
            yield 1, 1, paper, []


def signatures(root):
    """Compare music, ignoring page-specific division units, stems and engraving."""
    out = {}
    for part in root.findall("part"):
        div = 1
        for number, bar in enumerate(part.findall("measure"), 1):
            pos = start = Fraction(0)
            notes = out.setdefault(number, [])
            for node in bar:
                if node.tag == "attributes":
                    div = max(1, int(node.findtext("divisions", str(div))))
                if node.tag not in ("note", "backup", "forward"):
                    continue
                duration = Fraction(int(node.findtext("duration", "0")), div)
                if node.tag != "note":
                    pos += -duration if node.tag == "backup" else duration
                    continue
                if node.find("chord") is None:
                    start = pos
                    pos += duration
                if (pitch := node.find("pitch")) is not None:
                    notes.append((part.get("id", ""), node.findtext("staff", "1"), start, duration,
                                  pitch.findtext("step", ""), pitch.findtext("alter", "0"),
                                  pitch.findtext("octave", ""), tuple(t.get("type", "") for t in node.findall("tie"))))
    return {i: sorted(notes) for i, notes in out.items()}


def cross_check(first, second, recovered=None):
    """The second read can repair a proven defect, never win just by adding notes."""
    layout = lambda root: [(p.get("id"), len(p.findall("measure"))) for p in root.findall("part")]
    if layout(first) != layout(second):
        return first, [], set(), "layout"
    score, fixes = improve(first, second, recovered)
    try:
        a, b = signatures(score), signatures(second)
        conflict = {i for i in a if a[i] != b.get(i)}
    except (TypeError, ValueError, ArithmeticError):
        return first, [], set(), "compare"
    return score, fixes, conflict, "ok"


def second_size(size):
    # Stay in the detector's training range and move far enough to change the sampling grid.
    return round(size * (1.16 if size <= 3456 else 0.85) / 32) * 32


@dataclass
class Candidate:
    score: ET.Element
    used: int = 0
    fixes: list = field(default_factory=list)
    missing: set = field(default_factory=set)
    located: dict = field(default_factory=dict)


def chord_hints(reading, boxes, overfull):
    """Propose aligned heads in the same voice. Never modify the reference reading."""
    layout = reading.layout
    starts = []
    offset = 1
    for system in layout.systems:
        starts.append(offset)
        offset += 1 + max((max(cols) for cols in system.columns if cols), default=-1)
    groups, located = defaultdict(list), {}
    for sym in layout.syms:
        tok = reading.tok.get(sym.i)
        if (not tok or sym.staff < 0 or sym.bar < 0 or sym.fam != "note"
                or tok["real"]["p"] < .90 or not tok["cls"]["v"].startswith("note_")
                or tok["grace"]["v"] != "none"):
            continue
        staff = layout.staves[sym.staff]
        bar = starts[staff.system] + layout.column(sym.staff, sym.bar)
        key = tuple(sym.box)
        if key in boxes:
            located[key] = bar
        if bar not in overfull:
            continue
        stem = sym.attrs.get("stem_dir")
        if stem not in ("up", "down") or tok.get("tie", 0) > .5:
            continue
        rhythm = tuple(tok[k]["v"] for k in ("voice", "cls", "dots", "tup"))
        groups[sym.staff, sym.bar, stem, rhythm].append(sym)
    hints = {}
    for (staff, _, _, _), heads in groups.items():
        space = layout.staves[staff].sp
        heads.sort(key=lambda s: s.cx)
        for i, head in enumerate(heads):
            if reading.tok[head.i].get("chord", 0) > .5 or head.i in hints:
                continue
            for other in heads[i + 1:]:
                both_printed = tuple(head.box) in boxes and tuple(other.box) in boxes
                if other.cx - head.cx > .12 * space:
                    break
                if not both_printed and (other.cx - head.cx > .065 * space or min(head.p, other.p) < .85):
                    continue
                if not .78 * space < abs(head.cy - other.cy) < 5 * space:
                    continue
                if reading.tok[other.i].get("chord", 0) <= .5:
                    hints[other.i] = dict(reading.tok[other.i], chord=1.)
    return hints, located


def read_page(image, glyphs, model, detector, quick, index, total):
    from copisteria.detect import imgsz_for, measure_space, staff_space
    from copisteria.revise import read_revised
    from copisteria.vision.page.staves import find_staves
    from copisteria.write import write
    from dataclasses import replace

    staff_map = find_staves(image)
    spacing = staff_map.spacing
    size = imgsz_for(spacing, max(image.size))
    symbols = detector.run_array(*detector.prepare(image, size))
    spacing = staff_space(spacing, measure_space(symbols))
    corrected = imgsz_for(spacing, max(image.size))
    if corrected != size:
        size = corrected
        symbols = detector.run_array(*detector.prepare(image, size))

    def convert(items, used):
        reading = read_revised(items, *image.size, model, attention=False, image=image)
        page = ET.fromstring(write(reading, image=image))
        result = Candidate(page, used)
        issues = inspect_score(page).issues
        overfull = {i for i, codes in issues.items() if "long" in codes}
        if used:
            result.missing = missing_boxes(glyphs, items, spacing, staff_map)
        if overfull or used:
            boxes = {g.box for g in glyphs if g.cls.startswith("note_")} if used else set()
            hints, result.located = chord_hints(reading, boxes, overfull)
            if hints:
                proposed = replace(reading, tok=reading.tok | hints)
                other = ET.fromstring(write(proposed, image=image))
                result.score, result.fixes = improve(page, other)
        return result

    def decode(detections):
        if glyphs:
            try:
                refined, used = reconcile(detections, glyphs, spacing, staff_map)
                if used:
                    result = convert(refined, used)
                    if result.score.find(".//note/pitch") is not None:
                        return result
            except Exception as exc:
                signal("VECTOR_FALLBACK", type(exc).__name__)
        return convert(detections, 0)

    try:
        primary = decode(symbols)
    except Exception:
        if quick:
            raise
        signal("CHECK", index, total)
        retry = decode(detector.run_array(*detector.prepare(image, second_size(size))))
        return retry, set(), "retry"
    if quick:
        return primary, set(), "fast"
    signal("CHECK", index, total)
    try:
        alt = decode(detector.run_array(*detector.prepare(image, second_size(size))))
        if alt.score.find(".//note/pitch") is None:
            return primary, set(), "compare"
        if primary.score.find(".//note/pitch") is None:
            return alt, set(), "retry"
        recovered = Counter(alt.located[box] for box in primary.missing if box in alt.located)
        result, fixes, conflict, state = cross_check(primary.score, alt.score, recovered)
        primary.score = result
        primary.fixes = sorted(set(primary.fixes) | set(fixes))
        if state == "ok":
            remaining = {box for box in primary.missing if alt.located.get(box) not in fixes}
            primary.used += len(primary.missing) - len(remaining)
            primary.missing = remaining
        return primary, conflict, state
    except Exception as exc:
        # A failed second read must not discard a usable first read.
        signal("SECONDARY", type(exc).__name__)
        return primary, set(), "compare"


def append_page(score, page, number):
    if page.find(".//note/pitch") is None:
        raise ValueError(f"NO_NOTES {number}")
    if score is None:
        return page
    parts = score.findall("part")
    incoming = page.findall("part")
    if [p.get("id") for p in parts] != [p.get("id") for p in incoming]:
        raise ValueError(f"PARTS {number}")
    for part, new_part in zip(parts, incoming):
        measures = new_part.findall("measure")
        if not measures:
            raise ValueError(f"PARTS {number}")
        # A continuation page often has no printed time signature. Do not let a
        # guessed meter replace the previous page's real meter at a page break.
        attrs = measures[0].find("attributes")
        if attrs is not None:
            time = attrs.find("time")
            if time is not None and time.get("print-object") == "no" and part.find("measure/attributes/time") is not None:
                attrs.remove(time)
        offset = len(part.findall("measure"))
        for n, measure in enumerate(measures, offset + 1):
            measure.set("number", str(n))
            part.append(measure)
    return score


def load(mode):
    import torch
    from copisteria.detect import Detector
    from copisteria.paths import EVIDENCE, DETECTORS
    from copisteria.read import load_model

    torch.set_num_threads(min(4, os.cpu_count() or 1))
    expected = {
        "evidence-2m.pt": "7a3eb0362b44016e941680c5df1e133239576592ab134057c3dbac8e9f3b8838",
        "v7_obj-recall-30m_best.pt": "9f1db282271fb1064461387da4a2e15de14b099c49b619c21429cdc45be85cfe",
        "v7_obj-recall_best.pt": "b6dd1d9e0431e267f088ab5a2201c102920cd3da806f77950c9df6217aeb76e4",
    }
    for path in (EVIDENCE, DETECTORS[mode][0]):
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != expected[path.name]:
                raise ValueError("Model file is damaged: " + path.name)
    return load_model(EVIDENCE), Detector(DETECTORS[mode][0], device="cpu")


def separate_header(image, staff_map, regions):
    """Exclude recognized directions well above the staff from the note detector."""
    if not staff_map.staves or not regions:
        return []
    staff = min(staff_map.staves, key=lambda s: s.top)
    limit = int(staff.top - 2.5 * staff.spacing)
    boxes = []
    for x, y, width, kind in regions:
        left, right = (9, 9) if kind == "swing" else (4, 6)
        bottom = round(y + 2.3 * width)
        if bottom > limit:
            continue
        box = (max(0, round(x - left * width)), max(0, round(y - 5 * width)),
               min(image.width, round(x + right * width)), bottom)
        boxes.append((*box, kind))
    return boxes


def opening_mark(image):
    """Look only above the first staff. A direction is never a pitched note."""
    native = image.info.get("opening_mark", (None, None))
    try:
        import swing_marks
        from copisteria.vision.page.staves import find_staves
        staff_map = find_staves(image)
        regions = []
        raster = swing_marks.detect(image, staff_map, regions)
        image.info["mark_boxes"] = separate_header(image, staff_map, regions)
        # A few horizontal strokes are expected in the equals signs and bracket.
        # Never skip a possible score when the line grouping is uncertain.
        strong = sum((line.x1 - line.x0) >= image.width * .35 for line in staff_map.lines)
        bare = not staff_map.staves and strong < 3 and (regions or len(staff_map.lines) < 5)
        bare = bool(bare)
    except Exception as exc:
        signal("MARK_FALLBACK", type(exc).__name__)
        return (*native, False)
    def combine(a, b):
        if a and b and a != b:
            return None
        return a or b
    return combine(native[0], raster[0]), combine(native[1], raster[1]), bare


def recognize(source, output, mode, models=None):
    score = None
    page_for_bar = {}
    conflicts = set()
    with closing(pages(source)) as stream:
        for index, total, image, glyphs in stream:
            signal("PAGE", index, total)
            with image:
                if index == 1:
                    bpm, unit, bare = opening_mark(image)
                    if bpm or unit:
                        signal("MARK", bpm or 0, unit or 0)
                        # A PDF can use the same notehead glyph for the swing
                        # equation as for a note on a staff.
                        heads = [g for g in glyphs if g.cls.startswith("note_")]
                        if total == 1 and bare and len(heads) <= (5 if unit else 1):
                            signal("MARK_ONLY")
                            return models
                        for left, top, right, bottom, kind in image.info.get("mark_boxes", ()):
                            if (kind == "swing" and not unit) or (kind == "tempo" and not bpm):
                                continue
                            image.paste(255, (left, top, right, bottom))
                            glyphs = [g for g in glyphs if not (left <= g.x < right and top <= g.y < bottom)]
                import torch
                with torch.inference_mode():
                    if models is None:
                        models = load(mode)
                    candidate, disputed, state = read_page(image, glyphs, *models, mode == "2m", index, total)
            page = candidate.score
            offset = len(page_for_bar)
            count = max((len(p.findall("measure")) for p in page.findall("part")), default=0)
            score = append_page(score, page, index)
            page_for_bar.update((offset + n, index) for n in range(1, count + 1))
            conflicts.update(offset + n for n in disputed)
            signal("RESULT", index, candidate.used, state, ",".join(str(offset + n) for n in candidate.fixes) or "-")
            if candidate.missing:
                signal("UNMATCHED", index, len(candidate.missing))
    # Check again as a single score, including ties and meter across page boundaries.
    issues = inspect_score(score).issues
    for bar in sorted(issues.keys() | conflicts):
        codes = set(issues.get(bar, ()))
        if bar in conflicts:
            codes.add("disagree")
        signal("REVIEW", page_for_bar.get(bar, 1), bar, ",".join(sorted(codes)))
    ET.ElementTree(score).write(output, encoding="utf-8", xml_declaration=True)
    return models


def serve(mode):
    # Local pipes only, no server port or score cache. The parent closes the pipe
    # at exit and stops an idle worker. Windows file names cannot contain CR/LF.
    models = None
    for source in sys.stdin:
        output = sys.stdin.readline()
        if not output:
            return
        models = recognize(Path(source.rstrip("\r\n")), Path(output.rstrip("\r\n")), mode, models)
        del source, output
        signal("DONE")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path, nargs="?")
    parser.add_argument("output", type=Path, nargs="?")
    parser.add_argument("mode", choices=("2m", "28m"))
    parser.add_argument("--worker", action="store_true")
    args = parser.parse_args()
    try:
        if args.worker:
            serve(args.mode)
        elif args.source and args.output:
            recognize(args.source, args.output, args.mode)
        else:
            parser.error("source and output are required")
    except Exception as exc:
        signal("ERROR", type(exc).__name__, str(exc).replace("\n", " ")[:240])
        sys.exit(1)
