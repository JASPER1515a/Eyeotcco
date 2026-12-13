"""Read printed quarter-note tempos and the eighth-note triplet swing equation."""
from functools import lru_cache

import cv2
import numpy as np


def _feature(ink):
    """Unit-length image descriptor with aspect ratio for narrow digits."""
    y, x = np.where(ink > max(25, int(ink.max()) * .4))
    if len(x) == 0:
        return None
    sample = ink[y.min():y.max()+1, x.min():x.max()+1]
    h, w = sample.shape
    resized = cv2.resize(sample.astype(np.float32), (10, 16), interpolation=cv2.INTER_AREA)
    blurred = cv2.GaussianBlur(resized, (3, 3), .7)
    return np.r_[blurred.ravel() / np.linalg.norm(blurred), .36 * w / h]


@lru_cache(maxsize=1)
def _templates():
    # Generate isolated digits once from OpenCV's built-in serif and sans fonts.
    samples = []
    for digit in range(10):
        shapes = []
        for face in (cv2.FONT_HERSHEY_SIMPLEX, cv2.FONT_HERSHEY_COMPLEX,
                     cv2.FONT_HERSHEY_TRIPLEX, cv2.FONT_HERSHEY_DUPLEX):
            for size, stroke in ((.5, 1), (.92, 1), (.92, 2), (1.25, 3)):
                ink = np.zeros((50, 50), np.uint8)
                cv2.putText(ink, str(digit), (3, 38), face, size, 255, stroke, cv2.LINE_AA)
                shapes.append(_feature(ink))
        samples.append(shapes)
    return np.array(samples)


def _runs(mask):
    edges = np.flatnonzero(np.diff(np.pad(mask.astype(np.int8), 1)))
    return list(zip(edges[::2], edges[1::2]))


def _digits(ink):
    """Try two- and three-digit layouts. Antialiasing often joins adjacent digits."""
    y, x = np.where(ink > 95)
    if not len(x):
        return None
    ink = ink[y.min():y.max()+1, x.min():x.max()+1]
    h, w = ink.shape
    if h < 6:
        return None
    projection = ink.mean(axis=0) / 255
    options = []
    for count in (2, 3):
        step = w / count
        if not .35 <= step / h <= 1.08:
            continue
        borders = [0]
        for i in range(1, count):
            target = i * step
            choices = np.arange(round(target - step * .3), round(target + step * .3) + 1)
            penalty = np.minimum(projection[choices - 1], projection[choices]) + .24 * abs(choices - target) / step
            borders.append(int(choices[penalty.argmin()]))
        borders.append(w)
        number, scores = 0, []
        for left, right in zip(borders, borders[1:]):
            sample = ink[:, left:right]
            y, x = np.where(sample > 95)
            if not len(y) or y.max() - y.min() + 1 < .75 * h:
                break
            distances = np.linalg.norm(_templates() - _feature(sample), axis=2).min(axis=1)
            best, other = np.argsort(distances)[:2]
            if distances[best] > .49 or distances[other] - distances[best] < .024:
                break
            scores.append(distances[best])
            number = number * 10 + int(best)
        if len(scores) == count and 20 <= number <= 360 and number >= 10 ** (count - 1):
            options.append((sum(scores) / len(scores), number))
    options.sort()
    if options and options[0][0] < .41 and (len(options) == 1 or options[0][0] + .04 < options[1][0]):
        return options[0][1]
    return None


def _tempo(ink, x, y, size, components):
    # Require one filled head with a plain upright stem and no flag, dot or beam.
    # Limit work to symbols in the small patch before this equality.
    local = ((components[:, 0] >= x - 4 * size) & (components[:, 0] < x - size)
             & (components[:, 1] >= y - 4 * size) & (components[:, 1] < y))
    for left, top, w, h, _ in components[local]:
        if not (.65 * size <= x - left - w <= 1.75 * size and .2 * size <= top + h - y <= 1.35 * size
                and .58 * size <= w <= 1.65 * size and 1.5 * size <= h <= 3.9 * size and h >= 1.75 * w):
            continue
        note = ink[top:top+h, left:left+w]
        stem = note[:h // 2]
        head = note[-max(2, round(.58 * w)):]
        center = note[-max(2, round(.56 * w)):-max(1, round(.25 * w)), w // 3:(2 * w + 2) // 3]
        if (stem[:, -max(1, w // 3):].max(axis=1).mean() < 55
                or stem.mean(axis=0).argmax() < .7 * w or stem[:, :w // 2].mean() > 22
                or head.mean() < 110 or center.mean() < 160):
            continue
        gap = ink[top:top+h, left+w:round(x - size * .6)]
        if gap.size and gap.max() > 100:
            continue
        digits = ink[max(0, round(y - 1.6 * size)):round(y + 1.1 * size),
                     round(x + .6 * size):round(x + 6 * size)]
        if not digits.size:
            continue
        spans = _runs(digits.max(axis=0) > 95)
        if not spans or spans[0][0] > size * 1.5:
            continue
        lo, hi = spans[0]
        for a, b in spans[1:]:
            if a - hi > size * .72:
                break
            hi = b
        value = _digits(digits[:, lo:hi])
        if value is not None:
            return value
    return None


def _swing(ink, x, y, size):
    # Normalize only a small area around '='. All four heads must sit on a
    # common baseline. The straight pair has one beam, the other has a bracket.
    unit = 10
    matrix = np.float32([[size / unit, 0, x - size * 9], [0, size / unit, y - size * 6]])
    patch = cv2.warpAffine(ink, matrix, (180, 100), flags=cv2.INTER_LINEAR | cv2.WARP_INVERSE_MAP)
    solid = cv2.morphologyEx((patch > 125).astype(np.uint8), cv2.MORPH_OPEN, np.ones((5, 5), np.uint8))
    heads = []
    for a, b, w, h, area in cv2.connectedComponentsWithStats(solid)[2][1:]:
        if 6 <= w <= 18 and 5 <= h <= 16 and 59 <= b + h / 2 <= 81:
            heads.append((a + w / 2, b + h / 2))
    left = sorted(p for p in heads if p[0] < 85)[-2:]
    right = sorted(p for p in heads if p[0] > 95)[:2]
    if len(left) < 2 or len(right) < 2:
        return False
    (a, ay), (b, by), (c, cy), (d, dy) = left + right
    if not (12 <= b - a <= 52 and 12 <= d - c <= 52 and b >= 52 and c <= 128
            and max(ay, by, cy, dy) - min(ay, by, cy, dy) <= 5):
        return False
    baseline = round((ay + by + cy + dy) / 4)
    beam = patch[:baseline-11, round(a+8):round(b+2)].mean(axis=1)
    bands = [(lo, hi) for lo, hi in _runs(beam > 125) if hi - lo >= 2]
    if len(bands) != 1:
        return False
    lo, hi = bands[0]
    if not (lo >= 6 and 17 <= baseline - lo <= 53 and 2 <= hi - lo <= 11):
        return False
    for center, _ in left + right:
        stem = patch[hi:baseline-5, round(center + 1):round(center + 10)]
        if not stem.size or (stem.max(axis=1) > 20).mean() < .7:
            return False
    mid = round((c + d) / 2)
    # Two thin horizontal bracket arms and the isolated tuplet number between them.
    roof = patch[max(0, lo - 20):lo-2]
    if (not roof.size or mid - c < 8 or d - mid < 8
            or roof[:, mid-3:mid+4].max() < 55):
        return False
    arms = np.minimum(roof[:, round(c):mid-4].mean(axis=1), roof[:, mid+4:round(d)].mean(axis=1))
    center = roof[:, mid-4:mid+7]
    # The number extends above and below the bracket. A continuous line
    # (including another beam) is not a triplet mark.
    if arms.max() < 32 or np.count_nonzero(center.max(axis=1) > 40) < 4:
        return False
    # A flag on the last stem distinguishes quarter + eighth from two quarters.
    flag = patch[lo:baseline-5, round(d + 8):round(d + 17)]
    return bool(flag.size and np.count_nonzero(flag > 48) >= 5)


def detect(image, staff_map=None, regions=None):
    """Return (quarter BPM, swing subdivision), independently None when uncertain."""
    # A tightly cropped mark may have no staves. Avoid scanning a whole
    # portrait page of prose if no useful line geometry was detected.
    fallback = image.height if image.height <= image.width else max(480, image.height // 3)
    top = min((staff.top for staff in getattr(staff_map, "staves", ())), default=fallback)
    height = min(image.height, round(top))
    if height < 10 or image.width < 14:
        return None, None
    header = image.crop((0, 0, image.width, height))
    if "A" in header.getbands():
        import PIL.Image
        paper = PIL.Image.new("L", header.size, 255)
        paper.paste(header.convert("L"), mask=header.getchannel("A"))
        header = paper
    ink = 255 - np.asarray(header.convert("L"))
    tempos, swing = set(), None
    for threshold in (45, 95, 155):
        components = cv2.connectedComponentsWithStats((ink > threshold).astype(np.uint8))[2][1:]
        left, top, width, height, area = components.T
        bars = ((width >= 3) & (height <= .38 * width) & (area >= .65 * width * height))
        bx, by, bw = (left + width / 2)[bars], (top + height / 2)[bars], width[bars]
        if len(bw) > 1000:  # pages of fine texture do not give reliable candidates
            continue
        for x, y, w in zip(bx, by, bw):
            pair = ((by - y >= .18 * w) & (by - y <= .69 * w) & (abs(bx - x) <= .21 * w)
                    & (bw >= .7 * w) & (bw <= 1.35 * w))
            for index in np.flatnonzero(pair):
                center = ((x + bx[index]) / 2, (y + by[index]) / 2, (w + bw[index]) / 2)
                tempo = _tempo(ink, *center, components)
                if tempo:
                    tempos.add(tempo)
                    if regions is not None:
                        regions.append((*center, "tempo"))
                if not swing and _swing(ink, *center):
                    swing = 8
                    if regions is not None:
                        regions.append((*center, "swing"))
    return (tempos.pop() if len(tempos) == 1 else None), swing
