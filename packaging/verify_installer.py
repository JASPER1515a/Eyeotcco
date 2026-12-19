"""Verify a retained Windows MSI build by reading its database and extracting its CAB.

No installation, registration, network request or updater invocation is performed.
"""
import argparse
import ctypes
import hashlib
import json
import os
from pathlib import Path
import subprocess
import uuid
import warnings

warnings.filterwarnings("ignore", category=DeprecationWarning)
import msilib as m
import build_installer as installer

ROOT = Path(__file__).resolve().parents[1]


def digest(path):
    with path.open("rb") as incoming:
        return hashlib.file_digest(incoming, "sha256").hexdigest()


def rows(database, query, integers=()):
    view = database.OpenView(query)
    view.Execute(None)
    result = []
    while record := view.Fetch():
        result.append(tuple(record.GetInteger(i) if i in integers else record.GetString(i)
                            for i in range(1, record.GetFieldCount() + 1)))
    view.Close()
    return result


def extract_stream(msi, query, destination):
    api = ctypes.windll.msi
    for name, arguments in (
        ("MsiOpenDatabaseW", [ctypes.c_wchar_p, ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)]),
        ("MsiDatabaseOpenViewW", [ctypes.c_uint, ctypes.c_wchar_p, ctypes.POINTER(ctypes.c_uint)]),
        ("MsiViewExecute", [ctypes.c_uint, ctypes.c_uint]),
        ("MsiViewFetch", [ctypes.c_uint, ctypes.POINTER(ctypes.c_uint)]),
        ("MsiRecordReadStream", [ctypes.c_uint, ctypes.c_uint, ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)]),
        ("MsiCloseHandle", [ctypes.c_uint]),
    ):
        function = getattr(api, name)
        function.argtypes, function.restype = arguments, ctypes.c_uint

    def check(code):
        if code:
            raise OSError(code, ctypes.FormatError(code))

    database, view, record = ctypes.c_uint(), ctypes.c_uint(), ctypes.c_uint()
    check(api.MsiOpenDatabaseW(str(msi), ctypes.c_void_p(0), ctypes.byref(database)))
    try:
        check(api.MsiDatabaseOpenViewW(database, query, ctypes.byref(view)))
        check(api.MsiViewExecute(view, 0))
        check(api.MsiViewFetch(view, ctypes.byref(record)))
        buffer = ctypes.create_string_buffer(1024 * 1024)
        with destination.open("wb") as output:
            while True:
                size = ctypes.c_uint(len(buffer))
                check(api.MsiRecordReadStream(record, 1, buffer, ctypes.byref(size)))
                if not size.value:
                    break
                output.write(buffer.raw[:size.value])
    finally:
        for handle in (record, view, database):
            if handle.value:
                api.MsiCloseHandle(handle)


def verify(work):
    work = work.resolve(strict=True)
    build = json.loads((work / "build-result.json").read_text("utf-8"))
    stage, artifact = Path(build["stage"]).resolve(strict=True), Path(build["artifact"]).resolve(strict=True)
    if not stage.is_relative_to(work):
        raise ValueError("Stage is outside retained build directory")
    assert artifact.stat().st_size == build["bytes"] and digest(artifact) == build["sha256"]
    assert ctypes.windll.msi.MsiVerifyPackageW(str(artifact)) == 0
    database = m.OpenDatabase(str(artifact), m.MSIDBOPEN_READONLY)
    properties = dict(rows(database, "SELECT `Property`,`Value` FROM `Property`"))
    assert properties["ProductCode"] == installer.guid("product/" + build["version"])
    assert properties["UpgradeCode"] == installer.UPGRADE
    assert properties["ProductVersion"] == build["version"]
    assert properties["ProductName"] == "Eyeotcco Beta " + build["version"]
    assert properties["Manufacturer"] == "Eyeotcco" and not properties.get("ALLUSERS")
    directories = {name: (parent, folder) for name, parent, folder in rows(database,
        "SELECT `Directory`,`Directory_Parent`,`DefaultDir` FROM `Directory`")}
    assert directories["INSTALLDIR"] == ("ProgramsDir", "Eyeotcco")
    assert directories["ProgramsDir"] == ("LocalAppDataFolder", "Programs")
    registry = rows(database, "SELECT `Root`,`Key` FROM `Registry`", integers=(1,))
    assert registry and all(root == 1 for root, key in registry)
    assert any(key == r"Software\Classes\Eyeotcco.MMI\shell\open\command" for root, key in registry)
    shortcuts = rows(database, "SELECT `Shortcut`,`Target`,`Icon_`,`WkDir` FROM `Shortcut`")
    assert shortcuts == [("StartMenu", "[#" + installer.file_id("F", "Eyeotcco.exe") + "]", "", "INSTALLDIR")]
    actions = {name: (condition, number) for name, condition, number in rows(database,
        "SELECT `Action`,`Condition`,`Sequence` FROM `InstallExecuteSequence`", integers=(3,))}
    assert actions["PreserveSoundpack"][1] < actions["RemoveExistingProducts"][1]
    assert actions["RemoveExistingProducts"][0] == "OLDERPRODUCT"
    custom = {name: (kind, source, target) for name, kind, source, target in rows(database,
        "SELECT `Action`,`Type`,`Source`,`Target` FROM `CustomAction`", integers=(2,))}
    assert custom["PreserveSoundpack"][0:2] == (2, "SoundpackMigration")
    assert custom["OpenDefaultApps"][0] == 18
    assert all(name in ("PreserveSoundpack", "OpenDefaultApps") or name.startswith(("SetKo", "SetJa")) for name in custom)
    features = rows(database, "SELECT `Feature_`,`Component_` FROM `FeatureComponents`")
    assert all(sum(1 for group, item in features if group == feature) <= 1600 for feature in {group for group, item in features})
    files = {name: (size, filename) for name, size, filename in rows(database,
        "SELECT `File`,`FileSize`,`FileName` FROM `File`", integers=(2,))}
    del database

    manifest_file = stage / "파일검증.json"
    manifest = json.loads(manifest_file.read_text("utf-8-sig"))
    assert manifest["product"] == "Eyeotcco" and manifest["version"] == "Beta-" + build["version"]
    expected = {entry["path"]: entry for entry in manifest["files"]}
    expected[manifest_file.name] = {"bytes": manifest_file.stat().st_size, "sha256": digest(manifest_file)}
    assert len(expected) == build["payloadFiles"]
    assert set(files) == {installer.file_id("F", relative) for relative in expected}
    assert not any(relative.lower().startswith("user-data/") for relative in expected)
    for relative, entry in expected.items():
        assert (stage / relative).resolve().is_relative_to(stage)
        assert files[installer.file_id("F", relative)][0] == entry["bytes"]
        assert files[installer.file_id("F", relative)][1].split("|", 1)[-1] == Path(relative).name
    for relative, value in json.loads((ROOT / "packaging/base-files.json").read_text("utf-8")):
        assert expected[relative]["sha256"] == value
    banks = json.loads((ROOT / "packaging/soundbanks.json").read_text("utf-8"))
    assert {name for name in expected if name.lower().endswith(".dls")} == {"soundpack/" + bank["path"] for bank in banks}
    for bank in banks:
        entry = expected["soundpack/" + bank["path"]]
        assert entry["bytes"] == bank["bytes"] and entry["sha256"] == bank["sha256"]
    assert manifest["overlaySHA256"] == build["editorSha256"] == expected["app/Eyeotcco.jar"]["sha256"]

    scratch = work / ("verification-" + uuid.uuid4().hex)
    scratch.mkdir()
    payload = scratch / "payload"
    payload.mkdir()
    cabinet = scratch / "payload.cab"
    print("Reading MSI cabinet...", flush=True)
    extract_stream(artifact, "SELECT `Data` FROM `_Streams` WHERE `Name`='payload.cab'", cabinet)
    expanded = subprocess.run([str(Path(os.environ["WINDIR"]) / "System32/expand.exe"), "-F:*", str(cabinet), str(payload)], capture_output=True)
    if expanded.returncode:
        raise ValueError("CAB extraction failed: " + str(expanded.returncode))
    assert {p.name for p in payload.iterdir()} == set(files)
    for index, (relative, entry) in enumerate(expected.items(), 1):
        file = payload / installer.file_id("F", relative)
        if file.stat().st_size != entry["bytes"] or digest(file) != entry["sha256"]:
            raise ValueError("Payload mismatch: " + relative)
        if index % 1000 == 0:
            print("Verified " + str(index) + "/" + str(len(expected)), flush=True)
    migration = scratch / "migration-helper.exe"
    extract_stream(artifact, "SELECT `Data` FROM `Binary` WHERE `Name`='SoundpackMigration'", migration)
    assert digest(migration) == expected["Eyeotcco.Update.exe"]["sha256"]
    result = {"artifact": str(artifact), "bytes": build["bytes"], "sha256": build["sha256"], "version": build["version"],
              "msiDatabase": "passed", "extractedPayloadHashes": "passed", "payloadFiles": len(expected),
              "soundbankFiles": 6, "userDataIncluded": False, "installed": False,
              "shortcutIcon": "stable embedded launcher icon; no MSI icon cache reference",
              "validationScratchDirectory": str(scratch)}
    (work / "installer-verification.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(json.dumps(result), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("build_dir", type=Path)
    verify(parser.parse_args().build_dir)
