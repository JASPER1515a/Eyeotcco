"""Verify the Windows 1.6.1 / macOS 1.6.0 automatic-update handoff.

Inputs are release JSON snapshots from GitHub and exact descriptor files. This
does not fetch, sign, upload, install, or change a release. In particular, do not
use CRLF-converted checkout copies of the existing signed macOS descriptors.
The Windows MSI retains its legacy size limit; its separately pinned external
CAB must also be fully published before the channel can be activated.
"""
import argparse
import base64
import binascii
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

ROOT = Path(__file__).resolve().parents[1]
ORIGIN = "https://github.com/JASPER1515a/Eyeotcco/releases/download/"
WINDOWS_VERSION = "1.6.1"
MAC_VERSION = "1.6.0"
LEGACY_LIMIT = 512 * 1024**2
WINDOWS_CABINET_NAME = "Eyeotcco-1.6.1-payload.cab"
WINDOWS_CABINET_BYTES = 584648416
WINDOWS_CABINET_SHA256 = "7e8a501f25e5a3069d0e24be106398df5824c1d805868c2aab280618338bafc6"
PUBLIC_KEY_SHA256 = "de97a09586732ab600fab3d0db57c2df784618cb85187eb46920a7aeee24c1dd"
# Verified against the existing public v1.6.0 assets. These descriptors must be
# copied byte-for-byte; their payloads continue to live under the v1.6.0 tag.
MAC_TARGETS = {
    "arm64": {
        "feed_bytes": 623,
        "feed_sha256": "70d23bb304ae5a4bf2ba13d836fdbdc011928b66f77d4fd1bbd2de5110d903ba",
        "bytes": 58166264,
        "sha256": "f2ae2dcddf6bf30df9bd2fd48342871b6f80e5bd93c5de63fd907ad03f735199",
    },
    "x86_64": {
        "feed_bytes": 624,
        "feed_sha256": "fd645f623bfc63e70f2536ea59511fd9f3f9a761932198fcae0c1e51d58f358b",
        "bytes": 62669234,
        "sha256": "fac173bd8765b890a6fbc4fd82a514e7f88d98b648c683c76e8829cbd5aa53ed",
    },
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def public_key(root=ROOT):
    encoded = (root / "packaging/macos/update-public.der").read_bytes()
    require(hashlib.sha256(encoded).hexdigest() == PUBLIC_KEY_SHA256,
            "The installed channel public key changed")
    key = serialization.load_der_public_key(encoded)
    require(isinstance(key, rsa.RSAPublicKey), "Expected the existing RSA public key")
    source = (root / "packaging/Channel.cs").read_text(encoding="utf-8-sig")
    matches = re.findall(r"<RSAKeyValue>.*?</RSAKeyValue>", source, re.S)
    require(len(matches) == 1, "Expected exactly one Windows channel public key")
    xml = ET.fromstring(matches[0])
    require([node.tag for node in xml] == ["Modulus", "Exponent"], "Unexpected public-key fields")
    modulus = int.from_bytes(base64.b64decode(xml.findtext("Modulus"), validate=True), "big")
    exponent = int.from_bytes(base64.b64decode(xml.findtext("Exponent"), validate=True), "big")
    require(key.public_numbers() == rsa.RSAPublicNumbers(exponent, modulus),
            "Windows and macOS channel public keys differ")
    return key


def check_release(data, version):
    require(isinstance(data, dict) and data.get("tag_name") == "v" + version,
            "Unexpected source release tag: " + version)
    require(data.get("draft") is False, "Release must be public before channel activation")
    require(isinstance(data.get("assets"), list), "Release assets are missing")


def asset(data, version, name):
    check_release(data, version)
    found = [item for item in data["assets"] if item.get("name") == name]
    require(len(found) == 1, "Expected one asset: " + name)
    item = found[0]
    require(item.get("state") == "uploaded", "Asset is not fully uploaded: " + name)
    require(item.get("browser_download_url") == ORIGIN + "v" + version + "/" + name,
            "Unexpected asset URL: " + name)
    require(type(item.get("size")) is int and 0 < item["size"] <= LEGACY_LIMIT,
            "Asset exceeds the legacy 512MiB limit or has invalid size: " + name)
    require(isinstance(item.get("digest"), str)
            and re.fullmatch(r"sha256:[0-9a-f]{64}", item["digest"]) is not None,
            "Missing SHA-256 asset digest: " + name)
    return item


def external_cabinet(data):
    """Validate only this exact CAB, without changing the ordinary asset cap."""
    check_release(data, WINDOWS_VERSION)
    found = [item for item in data["assets"] if item.get("name") == WINDOWS_CABINET_NAME]
    require(len(found) == 1, "Expected one external cabinet: " + WINDOWS_CABINET_NAME)
    item = found[0]
    require(item.get("state") == "uploaded", "External cabinet is not fully uploaded")
    require(item.get("browser_download_url") == ORIGIN + "v" + WINDOWS_VERSION + "/" + WINDOWS_CABINET_NAME,
            "Unexpected external cabinet URL")
    require(type(item.get("size")) is int and item["size"] == WINDOWS_CABINET_BYTES,
            "External cabinet size differs from the pinned payload")
    require(item.get("digest") == "sha256:" + WINDOWS_CABINET_SHA256,
            "External cabinet digest differs from the pinned payload")
    return item


def verify_descriptor(raw, channel, version, package, key):
    require(0 < len(raw) <= 4096 and b"\r" not in raw,
            "Descriptor must contain exact signed LF bytes, not a CRLF checkout copy")
    fields = raw.split(b"\n")
    require(len(fields) == 6 and fields[-1] == b"", "Malformed signed descriptor")
    body = (f"Eyeotcco/{channel}/stable/1\n{version}\n{package['size']}\n"
            f"{package['digest'][7:]}\n").encode("ascii")
    require(b"\n".join(fields[:4]) + b"\n" == body,
            "Descriptor channel/version/size/digest does not match its platform payload")
    try:
        signature = base64.b64decode(fields[4], validate=True)
    except (ValueError, binascii.Error) as error:
        raise ValueError("Malformed descriptor signature") from error
    require(base64.b64encode(signature) == fields[4], "Noncanonical descriptor signature")
    try:
        key.verify(signature, body, padding.PKCS1v15(), hashes.SHA256())
    except InvalidSignature as error:
        raise ValueError("Descriptor signature is invalid") from error


def verify_uploaded(raw, data, version, name):
    uploaded = asset(data, version, name)
    require(uploaded["size"] == len(raw)
            and uploaded["digest"] == "sha256:" + hashlib.sha256(raw).hexdigest(),
            "Uploaded descriptor bytes differ: " + name)


def verify_previous_mac_feed(raw, arch, mac_release, key):
    expected = MAC_TARGETS[arch]
    name = "latest-macos-" + arch + ".txt"
    require(len(raw) == expected["feed_bytes"]
            and hashlib.sha256(raw).hexdigest() == expected["feed_sha256"],
            "macOS descriptor must be byte-identical to the published v1.6.0 asset: " + name)
    verify_uploaded(raw, mac_release, MAC_VERSION, name)
    package = asset(mac_release, MAC_VERSION, f"Eyeotcco-{MAC_VERSION}-macOS-{arch}.zip")
    require(package["size"] == expected["bytes"]
            and package["digest"] == "sha256:" + expected["sha256"],
            "The existing macOS v1.6.0 package changed: " + arch)
    verify_descriptor(raw, "macos/" + arch, MAC_VERSION, package, key)
    return package


def verify(windows_release, mac_release, folder, uploaded=False, notes=None):
    check_release(windows_release, WINDOWS_VERSION)
    check_release(mac_release, MAC_VERSION)
    cabinet = external_cabinet(windows_release)
    if notes is not None:
        # Compare to the explicitly supplied publication notes, not the old tag's
        # source notes: 1.6.1 is being repackaged without changing its editor JAR.
        expected = notes.read_text(encoding="utf-8-sig").replace("\r", "").strip()
        require(windows_release.get("body", "").replace("\r", "").strip() == expected,
                "Published release notes do not match the supplied notes")
    key = public_key()
    package = asset(windows_release, WINDOWS_VERSION, f"Eyeotcco-{WINDOWS_VERSION}-x64.msi")
    raw = (folder / "latest.txt").read_bytes()
    verify_descriptor(raw, "x64", WINDOWS_VERSION, package, key)
    if uploaded:
        verify_uploaded(raw, windows_release, WINDOWS_VERSION, "latest.txt")
    verified = [{"channel": "Windows x64", "version": WINDOWS_VERSION,
                 "package": package["browser_download_url"], "bytes": package["size"],
                 "digest": package["digest"]}]
    for arch in MAC_TARGETS:
        name = "latest-macos-" + arch + ".txt"
        raw = (folder / name).read_bytes()
        package = verify_previous_mac_feed(raw, arch, mac_release, key)
        if uploaded:
            verify_uploaded(raw, windows_release, WINDOWS_VERSION, name)
        verified.append({"channel": "macOS " + arch, "version": MAC_VERSION,
                         "package": package["browser_download_url"], "bytes": package["size"],
                         "digest": package["digest"]})
    return {"feedHostRelease": "v" + WINDOWS_VERSION, "uploadedDescriptorsVerified": uploaded,
            "legacyLimitBytes": LEGACY_LIMIT, "targets": verified,
            "externalCabinet": {"name": cabinet["name"], "url": cabinet["browser_download_url"],
                                "bytes": cabinet["size"], "digest": cabinet["digest"]}}


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("windows_release_json", type=Path)
    cli.add_argument("macos_release_json", type=Path)
    cli.add_argument("feed_directory", type=Path)
    cli.add_argument("--uploaded", action="store_true")
    cli.add_argument("--notes", type=Path, help="Explicit current publication notes, not the original tag's notes")
    args = cli.parse_args()
    result = verify(json.loads(args.windows_release_json.read_text(encoding="utf-8-sig")),
                    json.loads(args.macos_release_json.read_text(encoding="utf-8-sig")),
                    args.feed_directory, args.uploaded, args.notes)
    print(json.dumps(result, ensure_ascii=False, indent=2))
