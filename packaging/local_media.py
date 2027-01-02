"""Generate a fixed-hash, uncompressed CAB recipe for verified in-place upgrades."""
import ctypes as c
import hashlib
from pathlib import Path
import struct
import gzip

BLOCK = 32768


def layout(dll, entries):
    sizes = (c.c_uint32 * len(entries))(*(entry[1] for entry in entries))
    keys = b"".join(b"F" + hashlib.sha256(name.casefold().encode()).hexdigest()[:24].encode()
                    for name, _ in entries)
    header = c.create_string_buffer(44 + 42 * len(entries))
    kernel = c.CDLL(str(dll.resolve(strict=True))).eye_cab
    kernel.restype = c.c_uint64
    kernel.argtypes = [c.POINTER(c.c_uint32), c.c_size_t, c.c_char_p, c.c_size_t, c.c_void_p, c.c_size_t]
    length = kernel(sizes, len(entries), keys, len(keys), header, len(header))
    if not length:
        raise ValueError("Blood refused the cabinet layout")
    return length, header.raw


def generate(stage, entries, dll, recipe):
    files = sorted((entry["path"], entry["bytes"]) for entry in entries)
    length, header = layout(dll, files)
    expected = hashlib.sha256(header)
    pending = bytearray()
    reused = 0
    with gzip.open(recipe, "wb", compresslevel=3) as out:
        out.write(struct.pack("<II", len(header), len(files)))
        out.write(header)
        for name, size in files:
            # Inline the application, scripts and documents. Only immutable
            # redistributables are read locally, never settings or user scores.
            local = name.startswith(("soundpack/", "runtime/", "omr/")) and not name.endswith(".py")
            if local:
                reused += size
            encoded = name.encode("utf-8") if local else b""
            out.write(struct.pack("<II", len(encoded), size))
            out.write(encoded)
            with (stage / name).open("rb") as f:
                left = size
                while left:
                    chunk = f.read(min(BLOCK - len(pending), left))
                    if not chunk:
                        raise ValueError("Short stage input")
                    if not local:
                        out.write(chunk)
                    left -= len(chunk)
                    pending.extend(chunk)
                    if len(pending) == BLOCK:
                        expected.update(struct.pack("<IHH", 0, BLOCK, BLOCK))
                        expected.update(pending)
                        pending.clear()
                if f.read(1):
                    raise ValueError("Long stage input")
    if pending:
        expected.update(struct.pack("<IHH", 0, len(pending), len(pending)))
        expected.update(pending)
    if recipe.stat().st_size >= 128 * 1024 * 1024:
        raise ValueError("Unexpectedly large local upgrade recipe")
    return dict(size=length, sha256=expected.hexdigest(), reused=reused, embedded=recipe.stat().st_size)
