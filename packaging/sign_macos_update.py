"""Sign one macOS release ZIP for the installed Eyeotcco update channel."""

import argparse
import base64
import hashlib
import os
import plistlib
import re
import struct
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa


CPU_TYPES = {"arm64": 0x0100000C, "x86_64": 0x01000007}
VERSION_PATTERN = r"(?:0|[1-9][0-9]{0,4})(?:\.(?:0|[1-9][0-9]{0,4})){2}"


def check_archive(archive, arch):
    match = re.fullmatch(rf"Eyeotcco-({VERSION_PATTERN})-macOS-{arch}\.zip", archive.name)
    if not match or any(int(part) > 65535 for part in match[1].split(".")):
        raise ValueError("Expected a versioned Eyeotcco macOS release ZIP")
    version = match[1]
    with zipfile.ZipFile(archive) as package:
        bundle_paths = [name for name in package.namelist()
                        if name.endswith("Eyeotcco.app/Contents/Info.plist")]
        if len(bundle_paths) != 1:
            raise ValueError("Expected one Eyeotcco application bundle")
        info = plistlib.loads(package.read(bundle_paths[0]))
        if (info.get("CFBundleVersion") != version or
                info.get("CFBundleIdentifier") != "io.github.jasper1515a.eyeotcco"):
            raise ValueError("Bundle identity or version does not match the release")
        java_path = bundle_paths[0].removesuffix("Info.plist") + "runtime/bin/java"
        with package.open(java_path) as java:
            magic, cpu = struct.unpack("<II", java.read(8))
        if magic != 0xFEEDFACF or cpu != CPU_TYPES[arch]:
            raise ValueError("Java runtime architecture does not match the release ZIP")
    return version


def channel_public_key():
    channel = Path(__file__).with_name("Channel.cs").read_text(encoding="utf-8")
    xml = ET.fromstring(re.search(r"<RSAKeyValue>.*?</RSAKeyValue>", channel)[0])
    exponent = int.from_bytes(base64.b64decode(xml.findtext("Exponent")), "big")
    modulus = int.from_bytes(base64.b64decode(xml.findtext("Modulus")), "big")
    return rsa.RSAPublicNumbers(exponent, modulus)


def sign_release(archive, arch, key_path):
    version = check_archive(archive, arch)
    with archive.open("rb") as stream:
        size = os.fstat(stream.fileno()).st_size
        if not 0 < size <= 512 * 1024 * 1024:
            raise ValueError("ZIP exceeds the macOS updater's download limit")
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    payload = f"Eyeotcco/macos/{arch}/stable/1\n{version}\n{size}\n{digest}\n".encode("ascii")
    key = serialization.load_pem_private_key(key_path.read_bytes(), password=None)
    if not isinstance(key, rsa.RSAPrivateKey) or key.public_key().public_numbers() != channel_public_key():
        raise ValueError("Signing key does not match the Eyeotcco update channel")
    signature = key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
    descriptor = archive.with_name(f"latest-macos-{arch}.txt")
    descriptor.write_bytes(payload + base64.b64encode(signature) + b"\n")
    return descriptor


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("arch", choices=CPU_TYPES)
    parser.add_argument("--signing-key", type=Path, required=True)
    args = parser.parse_args()
    print(sign_release(args.archive, args.arch, args.signing_key))
