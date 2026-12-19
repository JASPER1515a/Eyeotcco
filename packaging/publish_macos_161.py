"""Add verified macOS packages to v1.6.1, then enable signed updates separately.

Run only on the trusted main branch, after both native CI jobs have passed.
The stage command never overwrites an asset. Activation requires both signed
descriptors. No private key is required or handled here.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import uuid

from sign_macos_update import check_archive
from verify_auto_update_feeds import (
    LEGACY_LIMIT, MAC_TARGETS, ORIGIN, ROOT, WINDOWS_CABINET_BYTES,
    WINDOWS_CABINET_NAME, WINDOWS_CABINET_SHA256, asset, check_release,
    public_key, require, verify_descriptor,
)

REPO = "JASPER1515a/Eyeotcco"
VERSION = "1.6.1"
TAG = "v" + VERSION
TAG_COMMIT = "646a36d9abd200010ebcea3fa091b4f633f48a36"
RELEASE_ID = 489362255
TITLE = "이엇꼬 1.6.1 Windows · macOS 베타"
PREVIOUS_BODY = "c7550038950f60f1e75fcdbe3bbd66b0734f902e8d2e588fdfaa953e8d6fb98f"
PREFIX = f"Eyeotcco-{VERSION}-macOS"
NATIVE = {arch: f"{PREFIX}-{arch}.zip" for arch in MAC_TARGETS}
ZIPS = (*NATIVE.values(), PREFIX + ".zip")
FIXED = {
    "Eyeotcco-1.6.1-x64.msi": (2433024, "2b214f2601712283dcd8d8e0dfd6c028cd4d69f2f1a406b04b01e913b74a7eda"),
    "Eyeotcco-1.6.1-Offline-x64.msi": (660283392, "bb6cc62bf52f9556bc746129e8e666359d5b4a60834ab632051ae93eb08e7cc0"),
    WINDOWS_CABINET_NAME: (WINDOWS_CABINET_BYTES, WINDOWS_CABINET_SHA256),
    "latest.txt": (614, "09d31a76fa8612f017a5a87c5a13043e4212b7db4279ca4bf9c2b1eee2e20bb7"),
    "verification.json": (2396, "156e4c7d55119a13c946081c95ee73e5db0ea2cbe74a07cb3a286ec7cbaae8f8"),
}
PREVIOUS = {
    f"latest-macos-{arch}.txt": (target["feed_bytes"], target["feed_sha256"])
    for arch, target in MAC_TARGETS.items()
}
PREVIOUS.update({
    "RELEASE.md": (9930, "77b50c18fa1b5060b9f9d3fcbe4039e39fcf9e3730f047b308c0f69c2dc40488"),
    "SHA256SUMS.txt": (704, "3e76847463ee783ba1db099faafb4441bf5662f954f8c59859f6cbbdf64cc9c2"),
})


def api(path, method="GET", **values):
    args = ["gh", "api", "--method", method, f"repos/{REPO}/{path}"]
    if values:
        args.extend(["--input", "-"])
    output = subprocess.check_output(args, input=json.dumps(values).encode() if values else None)
    return json.loads(output) if output.strip() else None


def upload(path):
    subprocess.run(["gh", "release", "upload", TAG, str(path), "--repo", REPO], check=True)


def source_guard():
    require(os.getenv("GITHUB_REPOSITORY") == REPO and os.getenv("GITHUB_REF") == "refs/heads/main",
            "Publication is restricted to Eyeotcco main")
    require((ROOT / "VERSION").read_text("ascii").strip() == VERSION, "Wrong source version")
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    require(head == os.environ["GITHUB_SHA"] == api("commits/main")["sha"], "Stale workflow")
    require(api(f"commits/{TAG}")["sha"] == TAG_COMMIT, "The original Windows tag changed")


def fingerprint(entry):
    return entry["size"], entry["digest"].removeprefix("sha256:")


def identity(raw):
    return len(raw), hashlib.sha256(raw).hexdigest()


def snapshot():
    release = api("releases/latest")
    check_release(release, VERSION)
    require(release["id"] == RELEASE_ID and release["prerelease"] is False, "Unexpected latest release")
    by_name = {entry["name"]: entry for entry in release["assets"]}
    require(len(by_name) == len(release["assets"]), "Duplicate release assets")
    for name, (size, sha) in FIXED.items():
        entry = by_name.get(name, {})
        require(entry.get("size") == size and entry.get("digest") == "sha256:" + sha and
                entry.get("state") == "uploaded" and entry.get("browser_download_url") == ORIGIN + TAG + "/" + name,
                "Windows asset changed: " + name)
    return release


def stage(folder):
    release = snapshot()
    for name, expected in PREVIOUS.items():
        require(fingerprint(asset(release, VERSION, name)) == expected, "Unexpected initial asset: " + name)
    expected_zips = {}
    for name in ZIPS:
        path = folder / name
        require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= LEGACY_LIMIT,
                "Invalid macOS ZIP: " + name)
        for arch, native in NATIVE.items():
            if name == native:
                require(check_archive(path, arch) == VERSION, "Wrong native package version")
        with path.open("rb") as data:
            expected_zips[name] = path.stat().st_size, hashlib.file_digest(data, "sha256").hexdigest()
    existing = {a["name"] for a in release["assets"]}
    for name in existing.intersection(ZIPS):
        require(fingerprint(asset(release, VERSION, name)) == expected_zips[name],
                "A different ZIP already exists: " + name)
    for name in ZIPS:
        if name not in existing:
            upload(folder / name)
    live = snapshot()
    for name, expected in expected_zips.items():
        require(fingerprint(asset(live, VERSION, name)) == expected, "ZIP upload mismatch: " + name)
        print(name, *expected)
    for name, expected in PREVIOUS.items():
        require(fingerprint(asset(live, VERSION, name)) == expected, "Unexpected asset change: " + name)


def normalized(text):
    return text.replace("\r", "").strip()


def activation_files(release, folder, notes):
    files = {}
    key = public_key()
    zips = {name: asset(release, VERSION, name) for name in ZIPS}
    for arch, name in NATIVE.items():
        feed = f"latest-macos-{arch}.txt"
        files[feed] = (folder / feed).read_bytes()
        verify_descriptor(files[feed], "macos/" + arch, VERSION, zips[name], key)
    files["RELEASE.md"] = (notes + "\n").encode("utf-8")
    hashes = {name: sha for name, (_, sha) in FIXED.items()}
    hashes.update({name: fingerprint(entry)[1] for name, entry in zips.items()})
    hashes.update({name: identity(raw)[1] for name, raw in files.items()})
    files["SHA256SUMS.txt"] = "".join(f"{sha}  {name}\n" for name, sha in sorted(hashes.items())).encode()
    for name, raw in files.items():
        require(fingerprint(asset(release, VERSION, name)) in (PREVIOUS[name], identity(raw)),
                "Unrecognized publication asset: " + name)
    return files


def rename(entry, name):
    result = api(f"releases/assets/{entry['id']}", "PATCH", name=name)
    require(result["id"] == entry["id"] and result["name"] == name and
            fingerprint(result) == fingerprint(entry), "Rename failed: " + name)


def update_page(title, body):
    api(f"releases/{RELEASE_ID}", "PATCH", name=title, body=body)


def page(release):
    return release["name"], normalized(release["body"])


def restore(original, replacements, backup, desired):
    # Query IDs after each failure. An API timeout can occur after a successful rename.
    current = {entry["id"]: entry for entry in snapshot()["assets"]}
    for name, candidate in reversed(list(replacements.items())):
        old = asset(original, VERSION, name)
        if current[old["id"]]["name"] == backup + name:
            if current[candidate["id"]]["name"] == name:
                rename(candidate, candidate["name"])
            rename(old, name)
    if page(original) != desired and page(snapshot()) == desired:
        update_page(*page(original))


def activate(folder, notes_path, previous_notes=None):
    original = snapshot()
    notes = normalized(notes_path.read_text(encoding="utf-8-sig"))
    require(all(s in notes for s in ("## 한국어", "## English", "## 日本語", *NATIVE.values())),
            "Expected multilingual notes with both Mac downloads")
    desired = TITLE, notes
    allowed = {PREVIOUS_BODY, identity(notes.encode())[1]}
    if previous_notes:
        allowed.add(identity(normalized(previous_notes.read_text(encoding="utf-8-sig")).encode())[1])
    title, body = page(original)
    require(title in ("이엇꼬 1.6.1 Windows 베타", TITLE) and identity(body.encode())[1] in allowed,
            "Release page changed since review")
    files = activation_files(original, folder, notes)
    pending = "pending-" + uuid.uuid4().hex + "-"
    backup = "previous-" + uuid.uuid4().hex + "-"
    replacements = {}
    with tempfile.TemporaryDirectory() as tmp:
        for name, raw in files.items():
            if fingerprint(asset(original, VERSION, name)) == identity(raw):
                continue
            path = Path(tmp) / (pending + name)
            path.write_bytes(raw)
            upload(path)
            entry = asset(snapshot(), VERSION, path.name)
            require(fingerprint(entry) == identity(raw), "Pending upload mismatch: " + name)
            replacements[name] = entry

    source_guard()
    live = snapshot()
    require(page(live) == page(original), "Concurrent release edit")
    for name in (*files, *ZIPS):
        require(asset(live, VERSION, name)["id"] == asset(original, VERSION, name)["id"],
                "Concurrent asset replacement: " + name)
    try:
        for name, candidate in replacements.items():
            rename(asset(original, VERSION, name), backup + name)
            rename(candidate, name)
        if page(original) != desired:
            require(page(snapshot()) == page(original), "Release page changed during activation")
            update_page(*desired)
        live = snapshot()
        require(page(live) == desired, "Release page did not update")
        require(activation_files(live, folder, notes) == files, "ZIP hashes changed during activation")
        for name, raw in files.items():
            require(fingerprint(asset(live, VERSION, name)) == identity(raw), "Asset did not update: " + name)
    except BaseException:
        restore(original, replacements, backup, desired)
        raise
    # Delete only renamed old copies after verifying all public files, never any ZIP or MSI.
    for name in replacements:
        prior = asset(live, VERSION, backup + name)
        require(prior["id"] == asset(original, VERSION, name)["id"] and
                fingerprint(prior) == PREVIOUS[name], "Unexpected backup identity")
        api(f"releases/assets/{prior['id']}", "DELETE")
    print("Verified both signed Mac feeds and all Windows pins for", TAG)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    sub = cli.add_subparsers(dest="mode", required=True)
    sub.add_parser("stage").add_argument("folder", type=Path)
    promote = sub.add_parser("activate")
    promote.add_argument("folder", type=Path)
    promote.add_argument("--notes", type=Path, required=True)
    promote.add_argument("--previous-notes", type=Path)
    args = cli.parse_args()
    source_guard()
    if args.mode == "stage":
        stage(args.folder)
    else:
        activate(args.folder, args.notes, args.previous_notes)
