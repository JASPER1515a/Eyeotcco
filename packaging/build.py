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
WINDOWS_152_COMPONENTS = {
    "app/Eyeotcco.jar": "63ce5af22fda79675f2e400c1835f05b8d17ab1096e577c86cf5bac7276cbc81",
    "Eyeotcco.Update.exe": "c1ba232947cf0f1666bdab36feb12aeaf094b647d3adef184059b6f13e773f7e",
}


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
    compiler = [args.java, "-jar", str(args.compiler), "-17", "-nowarn", "-encoding", "UTF-8", *exports]
    subprocess.run([*compiler, "-cp", cp, "-d", str(classes), "@" + str(response)], check=True)
    shutil.copytree(ROOT / "eyeotcco/resources", classes, dirs_exist_ok=True)
    # ResourceLoader finds translations under /resources in the first classpath JAR.
    shutil.copytree(source / "properties", classes / "resources", dirs_exist_ok=True)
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
        "TieMultiSelectRegression.java": "TieMultiSelectRegression",
        "MobileFluteGainRegression.java": "MobileFluteGainRegression",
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
    import build_installer as installer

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
        editor = stage / "app/Eyeotcco.jar"
        if args.release_components:
            if VERSION != "1.5.2":
                raise ValueError("The reference Windows components belong to 1.5.2")
            for name, expected in WINDOWS_152_COMPONENTS.items():
                source = args.release_components / name
                if digest(source) != expected:
                    raise ValueError("Unexpected reference component: " + name)
                shutil.copyfile(source, stage / name)
        else:
            compile_editor(args, stage, work)
        from verify_playback_soundpack import audit
        bank = stage / "soundpack"
        shutil.copytree(ROOT / "eyeotcco/soundpack", bank)
        audit(bank)
        cfg = (ROOT / "packaging/launcher.cfg").read_text("utf-8-sig").replace("@VERSION@", VERSION)
        cfg = cfg.rstrip() + "\n" + r"java-options=-Deyeotcco.bundledSoundbank=$APPDIR\..\soundpack\Eopneunbyeol.dls" + "\n"
        (stage / "app/Eyeotcco.cfg").write_text(cfg, encoding="utf-8")
        shutil.copyfile(ROOT / "eyeotcco/resources/eyeotcco/icon.ico", stage / "app/Eyeotcco.ico")
        for doc in (ROOT / "docs").iterdir():
            if doc.is_file():
                shutil.copyfile(doc, stage / doc.name)
        shutil.copyfile(ROOT / "README.md", stage / "README.md")
        config = work / "BuildVersion.cs"
        config.write_text('internal static partial class Channel { internal const string Version = "' + VERSION +
                          '"; internal const string ProductCode = "' + installer.guid("product/" + VERSION) + '"; }', encoding="utf-8")
        updater = stage / "Eyeotcco.Update.exe"
        if not args.release_components:
            windows = ctypes.create_unicode_buffer(32768)
            if not ctypes.windll.kernel32.GetWindowsDirectoryW(windows, len(windows)):
                raise ctypes.WinError()
            csc = Path(windows.value) / "Microsoft.NET/Framework64/v4.0.30319/csc.exe"
            subprocess.run([str(csc), "/nologo", "/target:winexe", "/optimize+", "/codepage:65001",
                            "/reference:System.Windows.Forms.dll", "/out:" + str(updater), str(config),
                            str(ROOT / "packaging/Channel.cs"), str(ROOT / "packaging/EyeotccoUpdate.cs")], check=True)
        else:
            # A Windows checkout and a GitHub source ZIP may have different line endings.
            # Restore the release representation only after checking the text is identical.
            for path in stage.rglob("*"):
                if path.suffix.lower() not in {".cfg", ".json", ".md", ".mmi", ".txt"}:
                    continue
                original = (args.release_components / path.relative_to(stage)).read_bytes()
                generated = path.read_bytes()
                if original != generated:
                    if original.replace(b"\r\n", b"\n") != generated.replace(b"\r\n", b"\n"):
                        raise ValueError("Release text differs: " + str(path.relative_to(stage)))
                    path.write_bytes(original)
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
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--compiler", type=Path, help="Compile the editor using Eclipse ECJ 3.42.0")
    source.add_argument("--release-components", type=Path,
                        help="Use the byte-identical editor and updater from the extracted 1.5.2 release")
    parser.add_argument("--java", default="java")
    parser.add_argument("--output", type=Path, default=ROOT / "dist")
    parser.add_argument("--signing-key", type=Path)
    build(parser.parse_args())
