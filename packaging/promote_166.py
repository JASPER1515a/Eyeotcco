"""Verify and promote the existing 1.6.6 release. Accept public signatures only."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time

from verify_auto_update_feeds import public_key, require, verify_descriptor

REPO = "JASPER1515a/Eyeotcco"
TAG = "v1.6.6"
RELEASE_ID = 506141006
OLD_ID = 505358928
COMMIT = "b06aefbe0c6b872463a6bab9346b7f4d39a37d1d"
ROOT = Path(__file__).resolve().parents[1]
ORIGIN = f"https://github.com/{REPO}/releases"
CHANNELS = {
    "latest.txt": ("win", "x64", "Eyeotcco-1.6.6-x64.msi"),
    "latest-macos-arm64.txt": ("arm", "macos/arm64", "Eyeotcco-1.6.6-macOS-arm64.zip"),
    "latest-macos-x86_64.txt": ("intel", "macos/x86_64", "Eyeotcco-1.6.6-macOS-x86_64.zip"),
}
# Pinned to the eight original public assets. These files are never replaced.
ORIGINAL = {
    "Eyeotcco-1.6.6-Offline-x64.msi": (587751424, "sha256:65b36136a3d59c91e6e62f844f349422bdde268b22986afb6bc3e0a334f9ced5"),
    "Eyeotcco-1.6.6-macOS-arm64.zip": (336647199, "sha256:81144598788bf9c32d04d4feeab7f99008d9618273796c64c9e72dd1762f4764"),
    "Eyeotcco-1.6.6-macOS-x86_64.zip": (341150167, "sha256:000e4c4d0919863c9e7a6dafe05ea02116388fc9dd2a6959e843c7618d94946b"),
    "Eyeotcco-1.6.6-macOS.zip": (293251207, "sha256:1858e80578403d8bf7e8634d2e1d7e6232f1abbcafc3719fc33a465c9b18d27a"),
    "Eyeotcco-1.6.6-payload.cab": (584754092, "sha256:aba6fe311e670be4b9cbde90b712a32172e6275ee69b08ccb1e98f116b123977"),
    "Eyeotcco-1.6.6-x64.msi": (2433024, "sha256:3c6cec442277d625f932b3841f493a60a5dfa1e4abe03f820a0e6618637ca87e"),
    "RELEASE.md": (3744, "sha256:7c6a808294cb60f1cf257f4a857967eb84d874ac1183a448306baea0a626d5ec"),
    "SHA256SUMS.txt": (642, "sha256:7346e2eda55ce80c282de61dc637be1a30489c58a26d4141502d392771218769"),
}


def api(path, *, patch=None):
    args = ["gh", "api", f"repos/{REPO}/{path}"]
    if patch is not None:
        args.extend(["--method", "PATCH", "--input", "-"])
    inp = json.dumps(patch).encode() if patch is not None else None
    return json.loads(subprocess.check_output(args, input=inp))


def validate_release(r):
    require(r["id"] == RELEASE_ID and r["tag_name"] == TAG and not r["draft"]
            and r["target_commitish"] == COMMIT, "Release identity changed")
    assets = {a["name"]: a for a in r["assets"]}
    require(len(assets) == len(r["assets"]) and ORIGINAL.keys() <= assets.keys()
            <= (ORIGINAL.keys() | CHANNELS.keys()), "Unexpected asset list")
    for name, asset in assets.items():
        require(asset["state"] == "uploaded" and asset["browser_download_url"]
                == f"{ORIGIN}/download/{TAG}/{name}", name)
        if name in ORIGINAL:
            require((asset["size"], asset["digest"]) == ORIGINAL[name], name)
    return assets


def verify_previous():
    old = api("releases/latest")
    require(old["id"] == OLD_ID and old["tag_name"] == "v1.6.5", "Update channel moved")
    assets = {a["name"]: a for a in old["assets"]}
    key = public_key()
    for name, (_, channel, target) in CHANNELS.items():
        raw = (ROOT / "packaging/feeds/1.6.5" / name).read_bytes()
        require(assets[name]["digest"] == "sha256:" + hashlib.sha256(raw).hexdigest(), name)
        verify_descriptor(raw, channel, "1.6.5", assets[target.replace("1.6.6", "1.6.5")], key)


def signed_files(assets, directory):
    key = public_key()
    feeds = {}
    for name, (_, channel, target) in CHANNELS.items():
        path = directory / name
        item = assets[target]
        require(item["size"] <= 512 * 1024**2, target)
        require(not path.is_symlink() and path.is_file() and path.stat().st_size <= 4096, name)
        raw = path.read_bytes()
        verify_descriptor(raw, channel, "1.6.6", item, key)
        feeds[name] = raw
    require(feeds.keys() == CHANNELS.keys(), "Incomplete signature set")
    return feeds


def verify_uploaded(assets, feeds, complete):
    for name in CHANNELS:
        if name not in assets:
            require(not complete, "Missing " + name)
            continue
        require(name in feeds, "Verified local signatures required")
        data = feeds[name]
        require(assets[name]["size"] == len(data) and assets[name]["digest"]
                == "sha256:" + hashlib.sha256(data).hexdigest(), name)


def guard():
    require(api("git/ref/heads/main")["object"]["sha"] == os.environ["GITHUB_SHA"], "Main changed")
    require(api("commits/" + TAG)["sha"] == COMMIT, "Tag changed")
    verify_previous()


def verify_urls(feeds, *, latest):
    route = "latest/download" if latest else f"download/{TAG}"
    for _ in range(20):
        if not latest or api("releases/latest")["id"] == RELEASE_ID:
            for name, data in feeds.items():
                cmd = ["curl", "-q", "--proto", "=https", "--proto-redir", "=https", "-fsSL",
                       "--max-time", "10", "--max-filesize", "4096", f"{ORIGIN}/{route}/{name}"]
                p = subprocess.run(cmd, stdout=subprocess.PIPE)
                if p.returncode or p.stdout != data:
                    break
            else:
                return
        time.sleep(4)
    raise RuntimeError("Public feed URLs did not resolve to the verified files")


def publish(release, feeds):
    require(feeds.keys() == CHANNELS.keys(), "Three verified signatures required")
    endpoint = f"releases/{RELEASE_ID}"
    if release["prerelease"]:
        body = release["body"].replace("\r\n", "\n")
        require(body.startswith("**수동 설치용 베타**") and "\n\n" in body, "Check the release notes")
        new_body = ("**1.6.6 베타** · Windows와 Mac 자동 업데이트를 지원합니다. "
                    "설치 전에 편집 중인 악보를 저장해 주세요.\n\n" + body.split("\n\n", 1)[1])
        guard()
        assets = validate_release(release)
        verify_uploaded(assets, feeds, False)
        with tempfile.TemporaryDirectory() as temp:
            for name in sorted(feeds.keys() - assets.keys()):
                path = Path(temp) / name
                path.write_bytes(feeds[name])
                subprocess.run(["gh", "release", "upload", TAG, str(path), "--repo", REPO], check=True)
        current = api(endpoint)
        verify_uploaded(validate_release(current), feeds, True)
        verify_urls(feeds, latest=False)
        guard()
        current = api(endpoint)
        verify_uploaded(validate_release(current), feeds, True)
        require(current["prerelease"] and current["body"] == release["body"], "Release changed")
        release = api(endpoint, patch={"prerelease": False, "make_latest": "true", "body": new_body})
    verify_uploaded(validate_release(release), feeds, True)
    require(not release["prerelease"], "Release still in preview")
    verify_urls(feeds, latest=True)
    print("All three public update URLs verified for 1.6.6")


def run(activate):
    require(os.environ["GITHUB_REPOSITORY"] == REPO and os.environ["GITHUB_REF"] == "refs/heads/main",
            "Only the official main branch can promote this release")
    r = api(f"releases/{RELEASE_ID}")
    assets = validate_release(r)
    if r["prerelease"]:
        guard()
    feeds = signed_files(assets, ROOT / "packaging/feeds/1.6.6")
    verify_uploaded(assets, feeds, not r["prerelease"])
    if activate:
        publish(r, feeds)
        return
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print("ready=true", file=out)
    message = "Verified the three 1.6.6 public signatures."
    print(message)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as out:
        print(message, file=out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--check", action="store_true")
    modes.add_argument("--publish", action="store_true")
    run(parser.parse_args().publish)
