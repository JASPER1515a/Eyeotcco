"""Build the public Windows editor from the source tree and verified base runtime."""
import argparse
import ctypes
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = (ROOT / "VERSION").read_text(encoding="ascii").strip()
RELEASE_SERIES = ".".join(VERSION.split(".")[:2])
ECJ_SHA256 = "29f6d3918ee02db4400c103bc25dd90a22491c3a395867d9393070cb96a7dd29"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def compile_editor(args, stage, work):
    if digest(args.compiler) != ECJ_SHA256:
        raise ValueError("Expected Eclipse ECJ 3.42.0")
    source = ROOT / "source"
    changed = []
    with zipfile.ZipFile(ROOT / "original-source.zip") as original:
        originals = set(original.namelist())
        for java in sorted((source / "src").rglob("*.java")):
            rel = java.relative_to(source).as_posix()
            if rel not in originals or original.read(rel).decode("utf-8-sig").splitlines() != java.read_text("utf-8-sig").splitlines():
                changed.append(str(java))
    classes = work / "classes"
    classes.mkdir()
    app = stage / "app"
    cp = os.pathsep.join(map(str, [app / "MabiIcco.jar", *sorted((app / "lib").rglob("*.jar"))]))
    exports = ["--add-exports", "java.desktop/com.sun.media.sound=ALL-UNNAMED",
               "--add-exports", "java.desktop/sun.swing=ALL-UNNAMED"]
    response = work / "sources.txt"
    response.write_text("\n".join('"' + Path(name).as_posix() + '"' for name in changed), encoding="utf-8")
    compiler = [args.java, "-Dfile.encoding=UTF-8", "-jar", str(args.compiler), "-17", "-nowarn", "-encoding", "UTF-8", *exports]
    subprocess.run([*compiler, "-cp", cp, "-d", str(classes), "@" + str(response)], check=True)
    shutil.copytree(ROOT / "eyeotcco/resources", classes, dirs_exist_ok=True)
    # ResourceLoader finds translations under /resources in the first classpath JAR.
    shutil.copytree(source / "properties", classes / "resources", dirs_exist_ok=True)
    shutil.copyfile(ROOT / "RELEASE.md", classes / "eyeotcco/RELEASE.md")
    manifest = classes / "META-INF/MANIFEST.MF"
    manifest.parent.mkdir(exist_ok=True)
    manifest.write_bytes(("Manifest-Version: 1.0\r\nMain-Class: jp.fourthline.mabiicco.tie.TieLauncher\r\n"
                          "MabiIcco-Version: Eyeotcco " + RELEASE_SERIES + " Beta\r\n"
                          "Specification-Version: " + RELEASE_SERIES + "\r\nImplementation-Title: Eyeotcco\r\n"
                          "Implementation-Version: " + VERSION + "\r\nBase-MabiIcco-Version: 1.5.12\r\n\r\n").encode())
    editor = app / "Eyeotcco.jar"
    with zipfile.ZipFile(editor, "w", zipfile.ZIP_DEFLATED) as out:
        for file in sorted(classes.rglob("*")):
            if file.is_file():
                out.write(file, file.relative_to(classes).as_posix())
    tests = work / "tests"
    tests.mkdir()
    test_cp = str(editor) + os.pathsep + cp
    regression_tests = {
        "SameVolumeSelectionRegression.java": "SameVolumeSelectionRegression",
        "TopUiScaleRegression.java": "jp.fourthline.mabiicco.ui.TopUiScaleRegression",
        "TieMultiSelectRegression.java": "TieMultiSelectRegression",
        "MobileFluteGainRegression.java": "MobileFluteGainRegression",
        "SoundpackSelectionRegression.java": "SoundpackSelectionRegression",
        "ChordSymbolRegression.java": "jp.fourthline.mabiicco.ui.editor.ChordSymbolRegression",
        "ChordPickerRegression.java": "jp.fourthline.mabiicco.ui.editor.ChordPickerRegression",
        "ChordPatternRegression.java": "jp.fourthline.mabiicco.ui.editor.ChordPatternRegression",
        "RhythmGridRegression.java": "jp.fourthline.mabiicco.ui.editor.RhythmGridRegression",
        "RhythmStoreRegression.java": "jp.fourthline.mabiicco.ui.editor.RhythmStoreRegression",
        "CustomRhythmRegression.java": "jp.fourthline.mabiicco.ui.editor.CustomRhythmRegression",
        "ChordCountRegression.java": "jp.fourthline.mabiicco.ui.editor.ChordCountRegression",
        "BassLineRegression.java": "jp.fourthline.mabiicco.ui.editor.BassLineRegression",
        "RhythmFormRegression.java": "jp.fourthline.mabiicco.ui.editor.RhythmFormRegression",
        "SwingTimingRegression.java": "jp.fourthline.mabiicco.ui.editor.SwingTimingRegression",
        "RangePlaybackRegression.java": "RangePlaybackRegression",
        "TimbreBoundaryLabelRegression.java": "jp.fourthline.mabiicco.ui.TimbreBoundaryLabelRegression",
        "SwingGridRegression.java": "jp.fourthline.mabiicco.ui.editor.SwingGridRegression",
        "MusicXmlRegression.java": "jp.fourthline.mabiicco.ui.MusicXmlRegression",
        "UpdateRegression.java": "jp.fourthline.mabiicco.ui.UpdateRegression",
        "LanguageRegression.java": "jp.fourthline.mabiicco.ui.LanguageRegression",
    }
    subprocess.run([*compiler, "-cp", test_cp, "-d", str(tests),
                    *(str(ROOT / "tests" / name) for name in regression_tests)], check=True)
    test_home = work / "test-home"
    test_home.mkdir()
    for main_class in regression_tests.values():
        subprocess.run([args.java, "-Duser.home=" + str(test_home), *exports,
                        "-cp", str(tests) + os.pathsep + test_cp, main_class], check=True)
    return editor


def build(args):
    if not args.msi and args.signing_key:
        raise ValueError("Use a signing key only for an approved MSI build.")
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="eyeotcco-") as temp:
        work = Path(temp)
        stage = work / "stage"
        for rel, expected_hash in json.loads((ROOT / "packaging/base-files.json").read_text("utf-8")):
            existing = args.base / rel
            if digest(existing) != expected_hash:
                raise ValueError("Unexpected base file: " + rel)
            dest = stage / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(existing, dest)
        # Reuse the tested, offline Windows reader. Keep its data and native libraries
        # alongside the editor, never inside the class path or a user's settings.
        reader = args.reader
        for required in ("python.exe", "python312._pth", "Lib/site-packages/torch/lib/torch_cpu.dll",
                         "Lib/site-packages/numpy/_core/tests/_natype.py",
                         "src/copisteria/read.py", "models/small/v7_obj-recall-30m_best.pt",
                         "models/small/v7_obj-recall_best.pt", "models/evidence-2m.pt", "models/NOTICE-2m"):
            if not (reader / required).is_file():
                raise ValueError("Missing recognition runtime file: " + required)
        shutil.copytree(reader, stage / "omr", ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
        for module in ("recognize.py", "pdf_symbols.py", "score_check.py", "pdf_tempo.py", "swing_marks.py"):
            shutil.copyfile(ROOT / "packaging/omr" / module, stage / "omr" / module)
        editor = compile_editor(args, stage, work)
        cfg = (ROOT / "packaging/launcher.cfg").read_text("utf-8-sig").replace("@VERSION@", VERSION)
        (stage / "app/Eyeotcco.cfg").write_text(cfg, encoding="utf-8")
        shutil.copyfile(ROOT / "eyeotcco/resources/eyeotcco/icon.ico", stage / "app/Eyeotcco.ico")
        for doc in (ROOT / "docs").iterdir():
            if doc.is_file():
                shutil.copyfile(doc, stage / doc.name)
        if not args.msi:
            # Test builds run in their own folder and must not start the installer or updater.
            shutil.copytree(ROOT / "qa/portable", stage, dirs_exist_ok=True)
            name = f"Eyeotcco-{VERSION}-Windows-x64-Test.zip"
            with zipfile.ZipFile(work / name, "w", zipfile.ZIP_DEFLATED, compresslevel=5) as archive:
                for path in sorted(stage.rglob("*")):
                    if path.is_file():
                        archive.write(path, f"Eyeotcco-{VERSION}-Test/" + path.relative_to(stage).as_posix())
            shutil.copyfile(work / name, args.output / name)
            return

        import build_installer as installer
        shutil.copyfile(ROOT / "README.md", stage / "README.md")
        config = work / "BuildVersion.cs"
        config.write_text('internal static partial class Channel { internal const string Version = "' + VERSION +
                          '"; internal const string ProductCode = "' + installer.guid("product/" + VERSION) + '"; }', encoding="utf-8")
        updater = stage / "Eyeotcco.Update.exe"
        windows = ctypes.create_unicode_buffer(32768)
        if not ctypes.windll.kernel32.GetWindowsDirectoryW(windows, len(windows)):
            raise ctypes.WinError()
        csc = Path(windows.value) / "Microsoft.NET/Framework64/v4.0.30319/csc.exe"
        subprocess.run([str(csc), "/nologo", "/target:winexe", "/optimize+", "/codepage:65001",
                        "/reference:System.Windows.Forms.dll", "/out:" + str(updater), str(config),
                        str(ROOT / "packaging/Channel.cs"), str(ROOT / "packaging/EyeotccoUpdate.cs")], check=True)
        files = [{"path": p.relative_to(stage).as_posix(), "bytes": p.stat().st_size, "sha256": digest(p)}
                 for p in sorted(stage.rglob("*")) if p.is_file()]
        (stage / "파일검증.json").write_text(json.dumps({"product": "Eyeotcco", "version": "Beta-" + VERSION,
                "base": "MabiIcco 1.5.12", "overlaySHA256": digest(editor), "files": files},
                ensure_ascii=False, indent=2), encoding="utf-8")
        name = "Eyeotcco-" + VERSION + "-x64.msi"
        msi = work / name
        installer.build(stage, msi)
        if args.signing_key:
            from publish import describe
            manifest = work / "latest.txt"
            manifest.write_bytes(describe(msi, args.signing_key))
            subprocess.run([str(updater), "--verify", str(manifest), str(msi)], check=True)
        elif (args.output / "latest.txt").exists():
            raise ValueError("Choose a clean output folder for an unsigned build")
        shutil.copyfile(msi, args.output / name)
        if args.signing_key:
            shutil.copyfile(manifest, args.output / manifest.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True)
    parser.add_argument("--compiler", type=Path, required=True, help="Eclipse ECJ 3.42.0 JAR")
    parser.add_argument("--reader", type=Path, default=ROOT / "omr", help="Extracted Windows omr directory")
    parser.add_argument("--java", default="java")
    parser.add_argument("--output", type=Path, default=ROOT / "dist")
    parser.add_argument("--msi", action="store_true", help="Build the installer after approval of the portable ZIP")
    parser.add_argument("--signing-key", type=Path)
    build(parser.parse_args())
