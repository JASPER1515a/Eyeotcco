"""Repackage a validated MSI cabinet without changing application payload files.

Writes a separate candidate with a new PackageCode. It never installs, publishes,
signs, or overwrites the source MSI. Native LZX extraction and every file hash are
verified before the candidate is created.
External-media mode keeps every original file/component row and adds only the
fixed-hash media preparation action required before installation can change files.
"""
import argparse
import ctypes
import hashlib
import json
import os
from pathlib import Path
import struct
import subprocess
import uuid
import warnings

warnings.filterwarnings("ignore", category=DeprecationWarning)
import msilib as m
from cabinet import LEGACY_MSI_LIMIT
from verify_installer import digest, rows, extract_stream


def canonical_idt(path):
    lines = path.read_bytes().split(b"\r\n")
    return b"\r\n".join(lines[:3] + sorted(line for line in lines[3:] if line))


def table_snapshot(msi, directory):
    directory.mkdir()
    database = m.OpenDatabase(str(msi), m.MSIDBOPEN_READONLY)
    tables = sorted(name for (name,) in rows(database, "SELECT `Name` FROM `_Tables`"))
    api = ctypes.windll.msi
    api.MsiOpenDatabaseW.argtypes = [ctypes.c_wchar_p, ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)]
    api.MsiOpenDatabaseW.restype = ctypes.c_uint
    api.MsiDatabaseExportW.argtypes = [ctypes.c_uint, ctypes.c_wchar_p, ctypes.c_wchar_p, ctypes.c_wchar_p]
    api.MsiDatabaseExportW.restype = ctypes.c_uint
    api.MsiCloseHandle.argtypes, api.MsiCloseHandle.restype = [ctypes.c_uint], ctypes.c_uint
    handle = ctypes.c_uint()
    code = api.MsiOpenDatabaseW(str(msi), ctypes.c_void_p(0), ctypes.byref(handle))
    if code:
        raise OSError(code, ctypes.FormatError(code))
    try:
        for table in tables + ["_ForceCodepage"]:
            if table in ("_SummaryInformation", "_Streams", "_Storages"):
                raise ValueError("Unexpected virtual table in persistent table list")
            code = api.MsiDatabaseExportW(handle, table, str(directory), table + ".idt")
            if code:
                raise OSError(code, ctypes.FormatError(code))
    finally:
        api.MsiCloseHandle(handle)
    storage_names = rows(database, "SELECT `Name` FROM `_Storages`")
    if storage_names:
        raise ValueError("Repack does not accept embedded transform substorages")
    streams = sorted(name for (name,) in rows(database, "SELECT `Name` FROM `_Streams`"))
    files = {}
    for path in directory.rglob("*"):
        if path.is_file():
            data = canonical_idt(path) if path.suffix == ".idt" else path.read_bytes()
            files[path.relative_to(directory).as_posix()] = hashlib.sha256(data).hexdigest()
    return {"tables": tables, "streams": streams, "exports": files}


def summary(msi):
    database = m.OpenDatabase(str(msi), m.MSIDBOPEN_READONLY)
    info = database.GetSummaryInformation(0)
    return {index: value for index in range(1, 20) if (value := info.GetProperty(index)) is not None}


def replace_cabinet(source, output, cabinet=None):
    api = ctypes.windll.msi
    specs = {
        "MsiOpenDatabaseW": ([ctypes.c_wchar_p, ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)], ctypes.c_uint),
        "MsiDatabaseOpenViewW": ([ctypes.c_uint, ctypes.c_wchar_p, ctypes.POINTER(ctypes.c_uint)], ctypes.c_uint),
        "MsiViewExecute": ([ctypes.c_uint, ctypes.c_uint], ctypes.c_uint),
        "MsiCreateRecord": ([ctypes.c_uint], ctypes.c_uint),
        "MsiRecordSetStringW": ([ctypes.c_uint, ctypes.c_uint, ctypes.c_wchar_p], ctypes.c_uint),
        "MsiRecordSetStreamW": ([ctypes.c_uint, ctypes.c_uint, ctypes.c_wchar_p], ctypes.c_uint),
        "MsiDatabaseCommit": ([ctypes.c_uint], ctypes.c_uint),
        "MsiCloseHandle": ([ctypes.c_uint], ctypes.c_uint),
    }
    for name, (arguments, result) in specs.items():
        function = getattr(api, name)
        function.argtypes, function.restype = arguments, result

    def check(code):
        if code:
            raise OSError(code, ctypes.FormatError(code))

    database = ctypes.c_uint()
    # The documented output-database mode leaves the source unchanged and
    # writes active data into the new file instead of retaining its old CAB.
    output_name = ctypes.create_unicode_buffer(str(output))
    check(api.MsiOpenDatabaseW(str(source), ctypes.cast(output_name, ctypes.c_void_p), ctypes.byref(database)))

    def execute(query, record=0):
        view = ctypes.c_uint()
        check(api.MsiDatabaseOpenViewW(database, query, ctypes.byref(view)))
        try:
            check(api.MsiViewExecute(view, record))
        finally:
            api.MsiCloseHandle(view)

    try:
        execute("DELETE FROM `_Streams` WHERE `Name`='payload.cab'")
        if cabinet is not None:
            record = api.MsiCreateRecord(2)
            if not record:
                raise OSError("Could not allocate MSI stream record")
            try:
                check(api.MsiRecordSetStringW(record, 1, "payload.cab"))
                check(api.MsiRecordSetStreamW(record, 2, str(cabinet)))
                execute("INSERT INTO `_Streams` (`Name`,`Data`) VALUES (?,?)", record)
            finally:
                api.MsiCloseHandle(record)
        check(api.MsiDatabaseCommit(database))
    finally:
        api.MsiCloseHandle(database)


def build_media_helper(work, cabinet, version, stage=None, entries=None):
    source = Path(__file__).with_name("InstallMedia.cs")
    source_hash = digest(source)
    # MSI's Cabinet data type requires an 8.3 local filename. The public asset
    # may retain its descriptive long name; the downloader saves this local alias.
    stem = "eyeot" + version.replace(".", "")
    if not stem.isascii() or not stem.isalnum() or len(stem) > 8:
        raise ValueError("Version cannot form a valid 8.3 cabinet alias")
    name = stem + ".cab"
    asset_name = "Eyeotcco-" + version + "-payload.cab"
    url = "https://github.com/JASPER1515a/Eyeotcco/releases/download/v" + version + "/" + asset_name
    data = {"fileName": name, "remoteAssetName": asset_name, "url": url, "bytes": cabinet.stat().st_size, "sha256": digest(cabinet)}
    configuration = work / "InstallMediaConfiguration.cs"
    configuration.write_text(
        "internal static class InstallMediaConfiguration {\n"
        + "    internal const string FileName = " + json.dumps(name) + ";\n"
        + "    internal const string Url = " + json.dumps(url) + ";\n"
        + "    internal const long Size = " + str(data["bytes"]) + "L;\n"
        + "    internal const string Sha256 = " + json.dumps(data["sha256"]) + ";\n}\n", encoding="utf-8")
    helper = work / "InstallMedia.exe"
    compiler = Path(os.environ["WINDIR"]) / "Microsoft.NET/Framework64/v4.0.30319/csc.exe"
    command = [str(compiler), "/nologo", "/target:winexe", "/optimize+", "/codepage:65001",
               "/reference:System.Windows.Forms.dll", "/main:InstallMedia", "/out:" + str(helper),
               str(source), str(configuration)]
    if stage and (stage / "app/eyeperf.dll").is_file():
        from local_media import generate
        recipe, metadata = work / "local.gz", work / "local.hash"
        local = generate(stage, entries, stage / "app/eyeperf.dll", recipe)
        metadata.write_bytes(struct.pack("<Q", local["size"]) + bytes.fromhex(local["sha256"]))
        command.extend(["/resource:" + str(recipe) + ",local.recipe",
                        "/resource:" + str(metadata) + ",local.hash"])
        data["local"] = local
    result = subprocess.run(command, capture_output=True)
    (work / "media-helper-compile.log").write_bytes(result.stdout + result.stderr)
    if result.returncode or not helper.is_file() or digest(source) != source_hash:
        raise ValueError("Media helper compilation failed or source changed")
    data.update(helperSha256=digest(helper), sourceSha256=source_hash, configurationSha256=digest(configuration))
    (work / "external-media.json").write_text(json.dumps(data, indent=2), encoding="utf-8")
    return helper, data


def add_external_media(database, helper, name):
    view = database.OpenView("UPDATE `Media` SET `Cabinet`=? WHERE `DiskId`=1")
    record = m.CreateRecord(1)
    record.SetString(1, name)
    view.Execute(record)
    view.Close()
    m.add_data(database, "Binary", [("InstallMedia", m.Binary(str(helper)))])
    m.add_data(database, "CustomAction", [("DownloadMedia", 2, "InstallMedia", '--ensure "[SourceDir]."')])
    # Synchronous/check-return action: failure occurs before the existing app is
    # removed, including silent upgrades. Uninstall must not resolve/download media.
    m.add_data(database, "InstallExecuteSequence", [
        ("ResolveSource", 'NOT REMOVE~="ALL"', 1496),
        ("DownloadMedia", 'NOT REMOVE~="ALL"', 1497),
    ])


def compare_external_tables(before, after, work, media):
    changed = {"Media.idt", "Binary.idt", "CustomAction.idt", "InstallExecuteSequence.idt"}
    added = "Binary/InstallMedia.ibd"
    if before["tables"] != after["tables"]:
        raise ValueError("Persistent table inventory changed")
    if set(after["streams"]) != (set(before["streams"]) - {"payload.cab"}) | {"Binary.InstallMedia"}:
        raise ValueError("Unexpected stream inventory change")
    before_hashes = {k: v for k, v in before["exports"].items() if k not in changed}
    after_hashes = {k: v for k, v in after["exports"].items() if k not in changed and k != added}
    if before_hashes != after_hashes or after["exports"].get(added) != media["helperSha256"]:
        raise ValueError("Unrelated MSI tables or existing binary objects changed")
    expected = {
        "Binary.idt": {b"InstallMedia\tInstallMedia.ibd"},
        "CustomAction.idt": {b'DownloadMedia\t2\tInstallMedia\t--ensure "[SourceDir]."'},
        "InstallExecuteSequence.idt": {b'ResolveSource\tNOT REMOVE~="ALL"\t1496', b'DownloadMedia\tNOT REMOVE~="ALL"\t1497'},
    }
    for filename in changed:
        old = (work / "before-tables" / filename).read_bytes().split(b"\r\n")
        new = (work / "after-tables" / filename).read_bytes().split(b"\r\n")
        if old[:3] != new[:3]:
            raise ValueError("Table schema changed: " + filename)
        old_rows, new_rows = {row for row in old[3:] if row}, {row for row in new[3:] if row}
        if filename == "Media.idt":
            wanted = {row.replace(b"#payload.cab", media["fileName"].encode("ascii")) for row in old_rows}
        else:
            wanted = old_rows | expected[filename]
        if new_rows != wanted:
            raise ValueError("Unexpected table row change: " + filename)


def repack(args):
    source = args.source.resolve(strict=True)
    stage = args.stage.resolve(strict=True)
    cabinet = args.cab.resolve(strict=True)
    output = args.output.resolve()
    work = args.work_dir.resolve()
    if output == source or output.exists() or work.exists():
        raise ValueError("Use a new output MSI and a new, separate work directory")
    if digest(source) != args.source_sha256:
        raise ValueError("Source MSI does not match the expected published artifact")
    if not args.external_media and cabinet.stat().st_size >= LEGACY_MSI_LIMIT:
        raise ValueError("CAB alone exceeds the legacy automatic-update limit")
    work.mkdir(parents=True)
    output.parent.mkdir(parents=True, exist_ok=True)
    original_summary = summary(source)
    before = table_snapshot(source, work / "before-tables")
    database = m.OpenDatabase(str(source), m.MSIDBOPEN_READONLY)
    sequence = rows(database, "SELECT `File`,`FileSize`,`Sequence` FROM `File` ORDER BY `Sequence`", integers=(2, 3))
    properties = dict(rows(database, "SELECT `Property`,`Value` FROM `Property`"))
    if rows(database, "SELECT `Cabinet` FROM `Media`") != [("#payload.cab",)]:
        raise ValueError("Expected one embedded cabinet")
    del database
    with cabinet.open("rb") as incoming:
        header = incoming.read(36)
        signature, _, total, _, file_offset, _, minor, major, folders, count, flags, set_id, index = struct.unpack("<4sIIIII BB HHHHH", header)
        if signature != b"MSCF" or total != cabinet.stat().st_size or flags != 0 or index != 0 or count != len(sequence):
            raise ValueError("Unexpected CAB structure or file count")
        folder_info = [struct.unpack("<IHH", incoming.read(8)) for _ in range(folders)]
        if any(compression != 0x1503 for offset, blocks, compression in folder_info):
            raise ValueError("Expected native LZX compression with a 21-bit window")
        incoming.seek(file_offset)
        members = []
        for _ in range(count):
            size, offset, folder, date, time, attributes = struct.unpack("<IIHHHH", incoming.read(16))
            name = bytearray()
            while (character := incoming.read(1)) != b"\0":
                if not character or len(name) > 200:
                    raise ValueError("Invalid cabinet member name")
                name.extend(character)
            members.append((name.decode("ascii"), size))
    if members != [(name, size) for name, size, number in sequence]:
        raise ValueError("CAB member names, sizes or order differ from the MSI File table")
    print("CAB order and LZX21 structure verified; extracting payload...", flush=True)
    payload = work / "payload"
    payload.mkdir()
    result = subprocess.run([str(Path(os.environ["WINDIR"]) / "System32/expand.exe"), "-F:*", str(cabinet), str(payload)], capture_output=True)
    if result.returncode:
        raise ValueError("Native CAB extraction failed")
    if {p.name for p in payload.iterdir()} != {name for name, size, number in sequence}:
        raise ValueError("Extracted CAB membership differs")
    manifest = stage / "파일검증.json"
    entries = json.loads(manifest.read_text("utf-8-sig"))["files"]
    entries.append({"path": manifest.name, "bytes": manifest.stat().st_size, "sha256": digest(manifest)})
    mapping = {}
    for entry in entries:
        relative = entry["path"]
        fid = "F" + hashlib.sha256(relative.casefold().encode("utf-8")).hexdigest()[:24]
        mapping[fid] = relative
        staged = (stage / relative).resolve(strict=True)
        extracted = payload / fid
        if not staged.is_relative_to(stage) or digest(staged) != entry["sha256"] or extracted.stat().st_size != entry["bytes"] or digest(extracted) != entry["sha256"]:
            raise ValueError("Unchanged payload verification failed: " + relative)
    if set(mapping) != {name for name, size, number in sequence}:
        raise ValueError("Stage manifest differs from MSI members")
    print("All " + str(len(entries)) + " payload hashes preserved; creating separate MSI...", flush=True)
    media = None
    if args.external_media:
        helper, media = build_media_helper(work, cabinet, properties["ProductVersion"], stage, entries)
    replace_cabinet(source, output, None if args.external_media else cabinet)
    # Output-database mode does not persist SummaryInformation. Reopen and
    # restore every property, changing only the PackageCode (Revision Number).
    package_code = "{" + str(uuid.uuid4()).upper() + "}"
    database = m.OpenDatabase(str(output), m.MSIDBOPEN_TRANSACT)
    if args.external_media:
        add_external_media(database, helper, media["fileName"])
    info = database.GetSummaryInformation(20)
    for index, value in original_summary.items():
        if isinstance(value, bytes):
            value = value.decode("ascii")
        info.SetProperty(index, package_code if index == m.PID_REVNUMBER else value)
    info.Persist()
    del info
    database.Commit()
    del database
    new_summary = summary(output)
    if {k: v for k, v in new_summary.items() if k != m.PID_REVNUMBER} != {k: v for k, v in original_summary.items() if k != m.PID_REVNUMBER}:
        raise ValueError("Unexpected SummaryInformation change")
    if new_summary[m.PID_REVNUMBER] == original_summary[m.PID_REVNUMBER]:
        raise ValueError("PackageCode must change")
    after = table_snapshot(output, work / "after-tables")
    if args.external_media:
        compare_external_tables(before, after, work, media)
        embedded_helper = work / "embedded-media-helper.exe"
        extract_stream(output, "SELECT `Data` FROM `Binary` WHERE `Name`='InstallMedia'", embedded_helper)
        if digest(embedded_helper) != media["helperSha256"]:
            raise ValueError("Embedded media helper differs from verified compiled helper")
    elif before != after:
        raise ValueError("MSI table data, binary objects or stream names changed")
    else:
        embedded_cabinet = work / "embedded-cabinet.cab"
        extract_stream(output, "SELECT `Data` FROM `_Streams` WHERE `Name`='payload.cab'", embedded_cabinet)
        if digest(embedded_cabinet) != digest(cabinet):
            raise ValueError("Embedded cabinet differs from the verified input")
    if output.stat().st_size > LEGACY_MSI_LIMIT:
        raise ValueError("Repacked MSI still exceeds 512 MiB")
    if ctypes.windll.msi.MsiVerifyPackageW(str(output)):
        raise ValueError("Windows Installer rejected the candidate package")
    if digest(source) != args.source_sha256:
        raise ValueError("Source MSI changed")
    report = {"source": str(source), "sourceSha256": args.source_sha256, "candidate": str(output),
              "bytes": output.stat().st_size, "sha256": digest(output), "cabinetBytes": cabinet.stat().st_size,
              "cabinetSha256": digest(cabinet), "legacyLimit": LEGACY_MSI_LIMIT,
              "headroomBytes": LEGACY_MSI_LIMIT - output.stat().st_size, "compression": "LZX21",
              "version": properties["ProductVersion"], "productCode": properties["ProductCode"],
              "upgradeCode": properties["UpgradeCode"], "originalPackageCode": original_summary[m.PID_REVNUMBER].decode("ascii"),
              "newPackageCode": package_code, "payloadFiles": len(entries), "payloadHashes": "unchanged",
              "tablesAndBinaryObjects": "only external-media preparation rows and helper added" if media else "unchanged",
              "externalMedia": media, "fileComponentFeatureTables": "unchanged",
              "summaryExceptPackageCode": "unchanged", "sourceUnchanged": True,
              "installed": False, "stage": str(stage), "tableSnapshots": before}
    (work / "repack-verification.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({key: value for key, value in report.items() if key != "tableSnapshots"}), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--source-sha256", required=True)
    parser.add_argument("--stage", type=Path, required=True)
    parser.add_argument("--cab", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--work-dir", type=Path, required=True)
    parser.add_argument("--external-media", action="store_true", help="Use native external CAB and embed fixed-hash media preparation helper")
    repack(parser.parse_args())
