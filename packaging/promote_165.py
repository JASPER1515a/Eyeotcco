"""Verify and promote the existing 1.6.5 release. Accept public signatures only."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time

from verify_auto_update_feeds import public_key, require, verify_descriptor

REPO = "JASPER1515a/Eyeotcco"
TAG = "v1.6.5"
RELEASE_ID = 505358928
OLD_ID = 503455317
COMMIT = "fa955162a3151241de1c510b23f5281ae270dbb5"
ROOT = Path(__file__).resolve().parents[1]
ORIGIN = f"https://github.com/{REPO}/releases"
CHANNELS = {
    "latest.txt": ("win", "x64", "Eyeotcco-1.6.5-x64.msi"),
    "latest-macos-arm64.txt": ("arm", "macos/arm64", "Eyeotcco-1.6.5-macOS-arm64.zip"),
    "latest-macos-x86_64.txt": ("intel", "macos/x86_64", "Eyeotcco-1.6.5-macOS-x86_64.zip"),
}
# Pinned to the eight original public assets. These files are never replaced.
ORIGINAL = {
    "Eyeotcco-1.6.5-Offline-x64.msi": (587808768, "sha256:8309ffb70b8981c12a5d2ad7d46e0bcd3bc0414dc2594813005bbf3e9f93b2cc"),
    "Eyeotcco-1.6.5-macOS-arm64.zip": (336641730, "sha256:206f3b8402fa71668c86582596e25780e45ab83f6e132076098739a03e295486"),
    "Eyeotcco-1.6.5-macOS-x86_64.zip": (341144697, "sha256:0e193d3a7b510a9cdb09b189375be49919e67975ce908421fc678fadf2f5cce0"),
    "Eyeotcco-1.6.5-macOS.zip": (293245742, "sha256:15169d5ecbf048087e98c0dc8b19e8b75523f96a855bdd83b3b21049c0809d05"),
    "Eyeotcco-1.6.5-payload.cab": (584811702, "sha256:a37c09a25495b22f538814a002ab7a485348a6cf1b951e94c7ed893706da905a"),
    "Eyeotcco-1.6.5-x64.msi": (2433024, "sha256:08c3b3d2edec30ff57fb3bb513b49b87e3302e5228ef85ecef0593e0172c4158"),
    "RELEASE.md": (2883, "sha256:eb87e14e7181a6641e98778f121803ab8af883deb233f656b283bac125916ce6"),
    "SHA256SUMS.txt": (642, "sha256:92b6f8dc76d8714d2a30a1cb0158a5d5eb77f48311a085bdf5bcfab9fb48975e"),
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
    require(old["id"] == OLD_ID and old["tag_name"] == "v1.6.4", "Update channel moved")
    assets = {a["name"]: a for a in old["assets"]}
    key = public_key()
    for name, (_, channel, target) in CHANNELS.items():
        raw = (ROOT / "packaging/feeds/1.6.4" / name).read_bytes()
        require(assets[name]["digest"] == "sha256:" + hashlib.sha256(raw).hexdigest(), name)
        verify_descriptor(raw, channel, "1.6.4", assets[target.replace("1.6.5", "1.6.4")], key)


def inputs():
    if os.environ["GITHUB_EVENT_NAME"] == "workflow_dispatch":
        return json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text()).get("inputs") or {}
    return {}


def signed_files(assets, params, directory):
    key = public_key()
    feeds = {}
    manual = any(params.get(k) for k, _, _ in CHANNELS.values())
    for name, (field, channel, target) in CHANNELS.items():
        path = directory / name
        item = assets[target]
        require(item["size"] <= 512 * 1024**2, target)
        if manual:
            signature = params.get(field, "")
            require(isinstance(signature, str) and re.fullmatch(r"[A-Za-z0-9+/]{512}", signature),
                    "Expected three RSA-3072 public signatures")
            raw = (f"Eyeotcco/{channel}/stable/1\n1.6.5\n{item['size']}\n"
                   f"{item['digest'][7:]}\n{signature}\n").encode("ascii")
        elif path.exists():
            require(not path.is_symlink() and path.is_file() and path.stat().st_size <= 4096, name)
            raw = path.read_bytes()
        else:
            continue
        verify_descriptor(raw, channel, "1.6.5", item, key)
        feeds[name] = raw
    require(not feeds or feeds.keys() == CHANNELS.keys(), "Incomplete signature set")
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
        new_body = ("**1.6.5 베타** · Windows와 Mac 자동 업데이트를 지원합니다. "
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
    print("All three public update URLs verified for 1.6.5")


def run(activate):
    require(os.environ["GITHUB_REPOSITORY"] == REPO and os.environ["GITHUB_REF"] == "refs/heads/main",
            "Only the official main branch can promote this release")
    r = api(f"releases/{RELEASE_ID}")
    assets = validate_release(r)
    if r["prerelease"]:
        guard()
    feeds = signed_files(assets, inputs(), ROOT / "packaging/feeds/1.6.5")
    verify_uploaded(assets, feeds, not r["prerelease"])
    if activate:
        publish(r, feeds)
        return
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print("ready=" + ("true" if feeds else "false"), file=out)
    message = ("Verified three 1.6.5 public signatures." if feeds else
               "Verified eight 1.6.5 files and three signed 1.6.4 feeds. "
               "Waiting for Windows, Apple Silicon and Intel public signatures. No release changed.")
    print(message)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as out:
        print(message, file=out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--check", action="store_true")
    modes.add_argument("--publish", action="store_true")
    run(parser.parse_args().publish)
