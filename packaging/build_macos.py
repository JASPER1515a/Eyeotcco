"""Build the Finder app using the same Java editor as the Windows installer."""
import argparse
import json
from pathlib import Path
import platform
import plistlib
import re
import shutil
import stat
import struct
import subprocess
import tempfile
import zipfile

from build import RELEASE_SERIES, ROOT, VERSION, compile_editor, digest
from verify_playback_soundpack import audit as audit_recordings

MAC = ROOT / "packaging/macos"
SOUNDPACK = ROOT / "eyeotcco/soundpack"
SOUNDBANK_SHA256 = "8f0dfe3bcdfe5cdcf1467de4bc9cce60f8718a2a1493bdcead2e33b21b9bd7fc"


def icon():
    # Modern ICNS stores the 256- and 512-pixel representations as PNG chunks.
    chunks = bytearray()
    for kind, size in ((b"ic08", 256), (b"ic09", 512)):
        png = (ROOT / f"eyeotcco/resources/eyeotcco/icon-{size}.png").read_bytes()
        chunks += kind + struct.pack(">I", len(png) + 8) + png
    return b"icns" + struct.pack(">I", len(chunks) + 8) + chunks


def java_options():
    # jpackage's Windows config quotes the sequencer name inside its argument.
    # A Java @argfile quotes the entire argument, including its embedded space.
    options = []
    for line in (ROOT / "packaging/launcher.cfg").read_text("utf-8-sig").splitlines():
        if line.startswith("java-options="):
            option = line.removeprefix("java-options=")
            if not option.startswith("-Dapp.path="):
                options.append(json.dumps(option.replace('"', '').replace("@VERSION@", VERSION)))
    return "\n".join(options) + "\n"


def build_updater(args, resources):
    dest = resources / "updater"
    dest.mkdir()
    sources = [str(MAC / name) for name in ("MacUpdate.java", "MacUpdateArchive.java")]
    options = ["-encoding", "UTF-8", "-d", str(dest), *sources]
    if args.compiler:
        from build import ECJ_SHA256
        if digest(args.compiler) != ECJ_SHA256:
            raise ValueError("Expected Eclipse ECJ 3.42.0")
        compiler = [args.java, "-jar", str(args.compiler), "-17", "-nowarn"]
    else:
        javac = str(args.bundle_jdk / "bin/javac") if args.bundle_jdk else shutil.which("javac")
        if not javac:
            raise ValueError("Compiling the macOS updater requires JDK 17 or --compiler and --java")
        compiler = [javac, "--release", "17"]
    subprocess.run([*compiler, *options], check=True)
    for name in ("exchange.js", "update-public.der"):
        shutil.copyfile(MAC / name, dest / name)


def build(args):
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="eyeotcco-mac-") as temp:
        work = Path(temp)
        stage = work / "stage"
        app = stage / "app"
        hashes = json.loads((ROOT / "packaging/base-files.json").read_text("utf-8"))
        for rel, expected in hashes:
            if rel.startswith("app/"):
                src = args.base / rel
                if digest(src) != expected:
                    raise ValueError(f"Unexpected base file: {rel}")
                (stage / rel).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(src, stage / rel)
        if args.editor_jar:
            with zipfile.ZipFile(args.editor_jar) as jar:
                metadata = jar.read("META-INF/MANIFEST.MF").decode().splitlines()
                if (f"Implementation-Version: {VERSION}" not in metadata
                        or f"Specification-Version: {RELEASE_SERIES}" not in metadata):
                    raise ValueError("The editor JAR must match this build and release series")
            shutil.copyfile(args.editor_jar, app / "Eyeotcco.jar")
        else:
            compile_editor(args, stage, work)

        package = work / f"Eyeotcco-{VERSION}-macOS"
        contents = package / "Eyeotcco.app/Contents"
        resources = contents / "Resources"
        resources.mkdir(parents=True)
        build_updater(args, resources)
        # The only JNA consumer is the upstream Windows command-line workaround.
        shutil.rmtree(app / "lib/jna")
        app.rename(resources / "app")
        pack = resources / "soundpack"
        pack.mkdir()
        for name in ("Eopneunbyeol.dls", "README.md", "provenance.json"):
            shutil.copyfile(SOUNDPACK / name, pack / name)
        for score in sorted(SOUNDPACK.glob("*.mmi")):
            shutil.copyfile(score, pack / score.name)
        if digest(pack / "Eopneunbyeol.dls") != SOUNDBANK_SHA256:
            raise ValueError("Expected the Eopneunbyeol 0.3.0 playback soundbank")
        audit_recordings(pack)
        (resources / "Eyeotcco.icns").write_bytes(icon())
        (resources / "java-options").write_bytes(java_options().encode("utf-8"))
        launcher = contents / "MacOS/Eyeotcco"
        launcher.parent.mkdir()
        launcher.write_bytes((MAC / "Eyeotcco").read_bytes().replace(b"\r\n", b"\n"))
        launcher.chmod(0o755)
        info = {"CFBundleExecutable": "Eyeotcco", "CFBundleName": "Eyeotcco",
                "CFBundleIdentifier": "io.github.jasper1515a.eyeotcco", "CFBundlePackageType": "APPL",
                "CFBundleShortVersionString": RELEASE_SERIES + ".0", "CFBundleVersion": VERSION,
                "CFBundleGetInfoString": "Eyeotcco " + RELEASE_SERIES + " Beta",
                "CFBundleIconFile": "Eyeotcco.icns", "CFBundleDevelopmentRegion": "en",
                "CFBundleLocalizations": ["en", "ko", "ja"], "NSHighResolutionCapable": True}
        (contents / "Info.plist").write_bytes(plistlib.dumps(info))
        for lang, label in (("en", "Beta"), ("ko", "베타"), ("ja", "ベータ")):
            locale_dir = resources / (lang + ".lproj")
            locale_dir.mkdir()
            name = "이엇꼬" if lang == "ko" else "Eyeotcco"
            (locale_dir / "InfoPlist.strings").write_text(
                f'"CFBundleGetInfoString" = "{name} {RELEASE_SERIES} {label}";\n', encoding="utf-16")
        shutil.copyfile(MAC / "README.md", package / "README.md")
        shutil.copytree(ROOT / "docs", package / "Documentation")
        shutil.copyfile(ROOT / "source/NOTICE", package / "Documentation/MabiIcco-NOTICE.txt")

        if args.bundle_jdk:
            if platform.system() != "Darwin":
                raise ValueError("--bundle-jdk must run on the target Mac")
            release = (args.bundle_jdk / "release").read_text("utf-8")
            arch = {"arm64": "aarch64", "x86_64": "x86_64"}[platform.machine()]
            if (not re.search(r'^JAVA_VERSION="17(?:[.+-]|")', release, re.MULTILINE)
                    or f'OS_ARCH="{arch}"' not in release):
                raise ValueError("Select a Java 17 JDK matching this Mac's architecture")
            runtime = contents / "runtime"
            subprocess.run([str(args.bundle_jdk / "bin/jlink"), "--add-modules",
                            "java.desktop,java.logging,java.management,jdk.charsets,jdk.localedata,jdk.unsupported",
                            "--no-header-files", "--no-man-pages", "--compress=2",
                            "--output", str(runtime)], check=True)
            output = args.output / f"Eyeotcco-{VERSION}-macOS-{platform.machine()}.zip"
            launcher.rename(resources / "Eyeotcco-launch.sh")
            subprocess.run(["/usr/bin/xcrun", "clang", "-arch", platform.machine(),
                            "-mmacosx-version-min=11.0", "-O2", "-Werror", str(MAC / "Launcher.c"),
                            "-o", str(launcher)], check=True)
            subprocess.run(["/usr/bin/codesign", "--force", "--deep", "--sign", "-", str(contents.parent)], check=True)
            subprocess.run(["/usr/bin/codesign", "--verify", "--deep", "--strict", str(contents.parent)], check=True)
            subprocess.run(["/usr/bin/ditto", "-c", "-k", "--sequesterRsrc", "--keepParent", str(package), str(output)], check=True)
            extracted = work / "verify-native"
            subprocess.run(["/usr/bin/ditto", "-x", "-k", str(output), str(extracted)], check=True)
            subprocess.run(["/usr/bin/codesign", "--verify", "--deep", "--strict",
                            str(extracted / package.name / "Eyeotcco.app")], check=True)
        else:
            output = args.output / f"Eyeotcco-{VERSION}-macOS.zip"
            with zipfile.ZipFile(output, "w") as out:
                for path in sorted(package.rglob("*")):
                    if path.is_file():
                        entry = zipfile.ZipInfo(path.relative_to(work).as_posix())
                        entry.create_system = 3
                        mode = 0o755 if path == launcher else 0o644
                        entry.external_attr = (stat.S_IFREG | mode) << 16
                        out.writestr(entry, path.read_bytes(), zipfile.ZIP_DEFLATED)
        print(output.resolve())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True, help="Verified base folder containing app/MabiIcco.jar")
    parser.add_argument("--compiler", type=Path, help="ECJ 3.42.0 JAR to compile Java sources")
    parser.add_argument("--editor-jar", type=Path, help="Reuse the editor JAR from this version's Windows build")
    parser.add_argument("--java", default="java")
    parser.add_argument("--bundle-jdk", type=Path, help="Native Mac JDK 17 home for a self-contained ZIP")
    parser.add_argument("--output", type=Path, default=ROOT / "dist")
    args = parser.parse_args()
    if not args.editor_jar and not args.compiler:
        parser.error("supply --compiler or --editor-jar")
    build(args)
