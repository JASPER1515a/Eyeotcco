"""Create a native Windows Installer cabinet using lossless LZX21 compression."""
import os
from pathlib import Path
import argparse
import hashlib
import json
import shutil
import subprocess

LEGACY_MSI_LIMIT = 512 * 1024 * 1024


def create_cabinet(destination, files):
    destination = Path(destination).resolve()
    if destination.exists():
        raise ValueError("Cabinet output must be new")
    parent = destination.parent
    names = [name for source, name in files]
    if len(set(names)) != len(names):
        raise ValueError("Duplicate cabinet file keys")
    if sum(Path(source).stat().st_size for source, name in files) >= 2**31:
        raise ValueError("A single cabinet must remain below 2 GiB uncompressed")
    lines = [".OPTION EXPLICIT", ".Set CabinetNameTemplate=" + destination.name,
             ".Set DiskDirectoryTemplate=.", ".Set MaxDiskSize=0", ".Set Cabinet=ON", ".Set Compress=ON",
             ".Set CompressionType=LZX", ".Set CompressionMemory=21", ".Set FolderSizeThreshold=2147483647",
             ".Set MaxCabinetSize=2147483647", ".Set CabinetFileCountThreshold=0", ".Set FolderFileCountThreshold=0",
             ".Set RptFileName=cabinet-report.txt", ".Set InfFileName=cabinet-layout.inf"]
    for source, name in files:
        source = Path(source).resolve(strict=True)
        if source.parent != parent or not source.name.isascii() or not name.isascii():
            raise ValueError("Cabinet inputs must be ASCII staging aliases beside the destination")
        if any(character in source.name + name for character in ('"', '%', '\r', '\n')):
            raise ValueError("Unsupported cabinet staging name")
        lines.append('"' + source.name + '" ' + name)
    directive = parent / "cabinet.ddf"
    directive.write_bytes(("\r\n".join(lines) + "\r\n").encode("ascii"))
    with (parent / "makecab.log").open("wb") as log:
        result = subprocess.run([str(Path(os.environ["WINDIR"]) / "System32/makecab.exe"), "/V1", "/F", str(directive)],
                                cwd=parent, stdout=log, stderr=subprocess.STDOUT)
    if result.returncode or not destination.is_file():
        raise ValueError("Native LZX cabinet creation failed; see " + str(parent / "makecab.log"))
    return destination


def build_from_stage(stage, output, work):
    """Recreate the MSI's stable File ordering from its verified release stage."""
    from build_installer import read_release, file_id
    stage, output, work = stage.resolve(strict=True), output.resolve(), work.resolve()
    if output.exists() or work.exists() or work.is_relative_to(stage) or output.is_relative_to(stage) or output.is_relative_to(work):
        raise ValueError("Use a new output and work directory outside the immutable stage")
    files = read_release(stage)
    work.mkdir(parents=True)
    aliases = []
    for index, (relative, path) in enumerate(sorted(files.items()), 1):
        alias = work / (str(index).zfill(5) + ".bin")
        shutil.copyfile(path, alias)
        aliases.append((str(alias), file_id("F", relative)))
    cabinet = create_cabinet(work / "payload.cab", aliases)
    output.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(cabinet, output)
    with output.open("rb") as incoming:
        sha256 = hashlib.file_digest(incoming, "sha256").hexdigest()
    report = {"stage": str(stage), "output": str(output), "files": len(files),
              "compression": "LZX21", "bytes": output.stat().st_size, "sha256": sha256}
    (work / "cabinet-result.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--work-dir", type=Path, required=True)
    arguments = parser.parse_args()
    build_from_stage(arguments.stage, arguments.output, arguments.work_dir)
