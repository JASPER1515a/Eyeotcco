"""Rebuild the tested Windows x64 reader with Python 3.12, without installing packages.

From the repo root: python packaging/prepare_reader.py --base <Eyeotcco-1.5.5> --output omr
Use --cache <folder> to retain verified downloads and --offline to require them.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
from http.client import HTTPException
import json
from pathlib import Path
import shutil
import tarfile
from tempfile import TemporaryDirectory
import time
from urllib.request import urlopen
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent


def sha256(file):
    with file.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def fetch(cache, name, pin, offline):
    dest = cache / name
    if dest.exists():
        if sha256(dest) != pin["sha256"]:
            raise ValueError(f"Unexpected SHA-256 for cached input {dest}")
        return
    if offline:
        raise FileNotFoundError(dest)
    print("Downloading", name, flush=True)
    temp = dest.with_suffix(dest.suffix + ".part")
    try:
        for attempt in range(4):
            try:
                with urlopen(pin["url"], timeout=180) as source, temp.open("wb") as out:
                    shutil.copyfileobj(source, out, 1024 * 1024)
                if sha256(temp) != pin["sha256"]:
                    raise OSError(f"Unexpected SHA-256 for {name}")
                temp.replace(dest)
                return
            except (HTTPException, OSError):
                if attempt == 3:
                    raise
                time.sleep(2 ** attempt)
    finally:
        temp.unlink(missing_ok=True)


def python_runtime(cache, base, dest):
    with ZipFile(cache / "pywin.zip") as archive:
        archive.extractall(dest)
    # CPython ships both vcruntime DLLs. Use the editor's tested MSVC C++ library.
    shutil.copyfile(base / "runtime/bin/msvcp140.dll", dest / "msvcp140.dll")
    (dest / "python312._pth").write_bytes(b"Lib\npython312.zip\n.\nsrc\nLib/site-packages\nimport site\n")
    # Torch needs inspect.getsource() even on modules in the embedded standard library.
    with ZipFile(dest / "python312.zip") as archive:
        modules = {p[:-1] for p in archive.namelist() if p.endswith(".pyc")}
    with tarfile.open(cache / "py-src.tar.xz", "r:xz") as sources:
        for item in sources:
            name = item.name.removeprefix("Python-3.12.10/Lib/")
            if name in modules and item.isfile():
                target = dest / "Lib" / name
                target.parent.mkdir(parents=True, exist_ok=True)
                with sources.extractfile(item) as stream:
                    target.write_bytes(stream.read())
                modules.remove(name)
    if modules:
        raise ValueError(f"Missing standard library sources: {sorted(modules)}")


def include(name):
    # These are runtime imports despite their directory names.
    if name == "numpy/_core/tests/_natype.py" or name.startswith(("torch/testing/", "torchgen/packaged/")):
        return True
    if name.startswith(("torch/include/", "torch/bin/", "torch/share/", "torch/test/")):
        return False
    if name.startswith(("numpy/", "scipy/", "networkx/", "sympy/")) and ("/tests/" in name or "/test/" in name):
        return False
    return not name.endswith((".lib", ".pdb", ".a", ".h", ".hpp"))


def copisteria(cache, dest):
    with ZipFile(cache / "copisteria.zip") as archive:
        for item in archive.infolist():
            path = item.filename.partition("/")[2]
            if item.is_dir() or not (path in ("LICENSE", "NOTICE") or path.startswith(("src/", "models/"))):
                continue
            target = dest / path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(item))
    (dest / "models/small").mkdir(exist_ok=True)
    for name in ("LICENSE", "NOTICE", "NOTICE-2m", "evidence-2m.pt",
                 "small/v7_obj-recall-30m_best.pt", "small/v7_obj-recall_best.pt"):
        shutil.copyfile(cache / Path(name).name, dest / "models" / name)


def prepare(args):
    lock = json.loads((HERE / "reader-lock.json").read_text("utf-8"))
    output = args.output.resolve()
    if output.exists():
        raise FileExistsError(f"Choose a new reader directory: {output}")
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix="reader-", dir=output.parent) as folder:
        dest = Path(folder) / "omr"
        cache = args.cache or Path(folder) / "cache"
        cache.mkdir(parents=True, exist_ok=True)
        with ThreadPoolExecutor(max_workers=5) as pool:
            tasks = [pool.submit(fetch, cache, name, pin, args.offline) for name, pin in lock["files"].items()]
            for task in tasks:
                task.result()
        python_runtime(cache, args.base, dest)
        for name in lock["files"]:
            if name.endswith(".whl"):
                with ZipFile(cache / name) as wheel:
                    wheel.extractall(dest / "Lib/site-packages", [p for p in wheel.namelist() if include(p)])
        copisteria(cache, dest)

        # Pin the exact third-party file set too, independently of the editor's Python modules.
        tree = hashlib.sha256()
        paths = sorted(p.relative_to(dest).as_posix() for p in dest.rglob("*") if p.is_file())
        for path in paths:
            tree.update(path.encode("utf-8") + b"\0" + bytes.fromhex(sha256(dest / path)))
        if tree.hexdigest() != lock["tree_sha256"]:
            raise ValueError(f"Unexpected reader tree SHA-256 {tree.hexdigest()}")
        print(f"Verified {len(paths)} runtime files ({tree.hexdigest()})")
        for script in (HERE / "omr").glob("*.py"):
            shutil.copyfile(script, dest / script.name)
        dest.rename(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True, help="Verified Eyeotcco 1.5.5 Windows x64 directory")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--cache", type=Path)
    parser.add_argument("--offline", action="store_true")
    prepare(parser.parse_args())
