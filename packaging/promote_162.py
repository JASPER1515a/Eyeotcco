"""Publish only the approved v1.6.2 draft, then test its public update paths."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time

from verify_auto_update_feeds import public_key, require, verify_descriptor

REPO = "JASPER1515a/Eyeotcco"
VERSION = "1.6.2"
TAG = "v" + VERSION
PREFIX = "Eyeotcco-" + VERSION
FEEDS = Path(__file__).parent / "feeds" / VERSION
CHANNELS = {"latest.txt": ("x64", PREFIX + "-x64.msi")}
for arch in ("arm64", "x86_64"):
    CHANNELS[f"latest-macos-{arch}.txt"] = ("macos/" + arch, f"{PREFIX}-macOS-{arch}.zip")
BINARIES = {package for _, package in CHANNELS.values()} | {
    PREFIX + suffix for suffix in ("-payload.cab", "-Offline-x64.msi", "-macOS.zip")}
EXTRAS = {*CHANNELS, "RELEASE.md", "SHA256SUMS.txt"}


def api(path, data=None):
    args = ["gh", "api", f"repos/{REPO}/{path}"]
    if data is not None:
        args.extend(["-X", "PATCH", "--input", "-"])
    return json.loads(subprocess.check_output(
        args, input=json.dumps(data).encode() if data is not None else None))


def approved():
    table = FEEDS / "SHA256SUMS.txt"
    result = {}
    for line in table.read_text("ascii").splitlines():
        digest, name = line.split("  ")
        require(name not in result and len(bytes.fromhex(digest)) == 32, name)
        result[name] = "sha256:" + digest
    result[table.name] = "sha256:" + hashlib.sha256(table.read_bytes()).hexdigest()
    require(result.keys() == BINARIES | EXTRAS, "Unexpected set of approved files")
    for name in EXTRAS:
        require(result[name] == "sha256:" + hashlib.sha256((FEEDS / name).read_bytes()).hexdigest(), name)
    return result


def check(release, hashes, complete):
    items = {a["name"]: a for a in release["assets"]}
    require(release["tag_name"] == TAG and len(items) == len(release["assets"]), "Wrong release")
    require(BINARIES <= items.keys() <= hashes.keys(), "Missing or unexpected assets")
    if complete:
        require(items.keys() == hashes.keys(), "Incomplete release")
    for name, item in items.items():
        require(item["state"] == "uploaded" and item["size"] > 0, name)
        digest = item.get("digest")
        if not digest:
            url = f"repos/{REPO}/releases/assets/{item['id']}"
            with subprocess.Popen(["gh", "api", "-H", "Accept: application/octet-stream", url],
                                  stdout=subprocess.PIPE) as download:
                digest = "sha256:" + hashlib.file_digest(download.stdout, "sha256").hexdigest()
                require(download.wait() == 0, name)
        require(digest == hashes[name], f"Digest mismatch for {name}")
        item["digest"] = digest
    key = public_key()
    for filename, (channel, target) in CHANNELS.items():
        require(items[target]["size"] <= 512 * 1024**2, target)
        verify_descriptor((FEEDS / filename).read_bytes(), channel, VERSION, items[target], key)
    return items


def publish():
    require(os.environ["GITHUB_REPOSITORY"] == REPO and os.environ["GITHUB_REF"] == "refs/heads/main", REPO)
    head = os.environ["GITHUB_SHA"]
    hashes = approved()
    release, = [r for r in api("releases?per_page=100") if r["tag_name"] == TAG]
    url = f"releases/{release['id']}"
    existing = check(release, hashes, complete=False)
    if release["draft"]:
        for name in sorted(EXTRAS - existing.keys()):
            subprocess.run(["gh", "release", "upload", TAG, str(FEEDS / name), "--repo", REPO], check=True)
        current = api(url)
        check(current, hashes, complete=True)
        require(current["draft"] and api("releases/latest")["tag_name"] == "v1.6.1", "Channel changed")
        require(api("git/ref/heads/main")["object"]["sha"] == head, "Branch changed")
        require(not api("git/matching-refs/tags/" + TAG), "Tag already exists")
        release = api(url, dict(tag_name=TAG, target_commitish=head, draft=False,
                                prerelease=False, make_latest="true",
                                name="이엇꼬 1.6.2 베타 2 · Windows · macOS",
                                body=(FEEDS / "RELEASE.md").read_text("utf8")))
    check(release, hashes, complete=True)
    require(not release["draft"] and not release["prerelease"], "Release not published")
    print(release["html_url"], flush=True)
    for attempt in range(24):
        if api("releases/latest")["id"] == release["id"]:
            for name in CHANNELS:
                download = subprocess.run(["curl", "-fsSL", "--max-time", "15",
                    f"https://github.com/{REPO}/releases/latest/download/{name}"], stdout=subprocess.PIPE)
                if download.returncode or download.stdout != (FEEDS / name).read_bytes():
                    break
            else:
                require(api("commits/" + TAG)["sha"] == head, "Unexpected tag target")
                print(f"Verified {len(hashes)} assets and {len(CHANNELS)} public automatic update feeds")
                return
        time.sleep(5)
    raise RuntimeError("Public latest links have not propagated yet")


if __name__ == "__main__":
    publish()
