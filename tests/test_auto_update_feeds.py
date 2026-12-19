"""Offline checks for mixed-platform feeds; no production private key is used."""
import base64
import copy
import hashlib
import importlib.util
from pathlib import Path
import unittest

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("auto_feeds", ROOT / "packaging/verify_auto_update_feeds.py")
feeds = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(feeds)


def item(version, name, size, digest):
    return {"name": name, "state": "uploaded", "size": size, "digest": "sha256:" + digest,
            "browser_download_url": feeds.ORIGIN + "v" + version + "/" + name}


def release(version, assets):
    return {"tag_name": "v" + version, "draft": False, "assets": assets}


class MixedPlatformFeedTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.channel_key = feeds.public_key()
        cls.test_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        cls.win_package = item("1.6.1", "Eyeotcco-1.6.1-x64.msi", 123, "a" * 64)
        cls.win_cabinet = item("1.6.1", feeds.WINDOWS_CABINET_NAME,
                               feeds.WINDOWS_CABINET_BYTES, feeds.WINDOWS_CABINET_SHA256)
        body = b"Eyeotcco/x64/stable/1\n1.6.1\n123\n" + b"a" * 64 + b"\n"
        signature = cls.test_key.sign(body, padding.PKCS1v15(), hashes.SHA256())
        cls.win_feed = body + base64.b64encode(signature) + b"\n"
        cls.mac_raw = {}
        assets = []
        for arch, expected in feeds.MAC_TARGETS.items():
            name = "latest-macos-" + arch + ".txt"
            # Test-fixture reconstruction only: the verifier itself never repairs
            # checkout line endings. The pinned published digest must still match.
            cls.mac_raw[arch] = (ROOT / "packaging/feeds/1.6.0" / name).read_bytes().replace(b"\r\n", b"\n")
            assets.append(item("1.6.0", name, expected["feed_bytes"], expected["feed_sha256"]))
            assets.append(item("1.6.0", "Eyeotcco-1.6.0-macOS-" + arch + ".zip",
                               expected["bytes"], expected["sha256"]))
        cls.mac_release = release("1.6.0", assets)

    def test_designated_versions(self):
        self.assertEqual((feeds.WINDOWS_VERSION, feeds.MAC_VERSION), ("1.6.1", "1.6.0"))

    def test_existing_public_keys_and_mac_signatures(self):
        for arch, raw in self.mac_raw.items():
            with self.subTest(arch=arch):
                package = feeds.verify_previous_mac_feed(raw, arch, self.mac_release, self.channel_key)
                self.assertIn("/v1.6.0/", package["browser_download_url"])

    def test_windows_descriptor_signature(self):
        feeds.verify_descriptor(self.win_feed, "x64", "1.6.1", self.win_package, self.test_key.public_key())

    def test_invalid_signature_rejected(self):
        fields = self.win_feed.split(b"\n")
        signature = bytearray(base64.b64decode(fields[4]))
        signature[0] ^= 1
        fields[4] = base64.b64encode(signature)
        with self.assertRaisesRegex(ValueError, "signature is invalid"):
            feeds.verify_descriptor(b"\n".join(fields), "x64", "1.6.1", self.win_package, self.test_key.public_key())

    def test_descriptor_platform_version_and_payload_are_bound(self):
        for channel, version, package in (
                ("macos/arm64", "1.6.1", self.win_package),
                ("x64", "1.6.2", self.win_package),
                ("x64", "1.6.1", dict(self.win_package, size=124)),
                ("x64", "1.6.1", dict(self.win_package, digest="sha256:" + "b" * 64))):
            with self.subTest(channel=channel, version=version, package=package), self.assertRaises(ValueError):
                feeds.verify_descriptor(self.win_feed, channel, version, package, self.test_key.public_key())

    def test_crlf_and_extra_lines_rejected(self):
        for raw in (self.win_feed.replace(b"\n", b"\r\n"), self.win_feed + b"\n", self.win_feed.rstrip(b"\n")):
            with self.subTest(raw_length=len(raw)), self.assertRaises(ValueError):
                feeds.verify_descriptor(raw, "x64", "1.6.1", self.win_package, self.test_key.public_key())

    def test_legacy_size_boundary(self):
        for size in (0, -1, True, feeds.LEGACY_LIMIT + 1):
            data = release("1.6.1", [dict(self.win_package, size=size)])
            with self.subTest(size=size), self.assertRaises(ValueError):
                feeds.asset(data, "1.6.1", self.win_package["name"])
        data = release("1.6.1", [dict(self.win_package, size=feeds.LEGACY_LIMIT)])
        self.assertEqual(feeds.asset(data, "1.6.1", self.win_package["name"])["size"], feeds.LEGACY_LIMIT)

    def test_release_and_asset_urls_must_match(self):
        wrong_url = self.win_package["browser_download_url"].replace("v1.6.1", "v1.6.0")
        for data in (release("1.6.2", [self.win_package]),
                     dict(release("1.6.1", [self.win_package]), draft=True),
                     release("1.6.1", [dict(self.win_package, browser_download_url=wrong_url)]),
                     release("1.6.1", [dict(self.win_package, state="new")]),
                     release("1.6.1", [self.win_package, self.win_package])):
            with self.subTest(data=data), self.assertRaises(ValueError):
                feeds.asset(data, "1.6.1", self.win_package["name"])

    def test_exact_external_cabinet_is_accepted_separately(self):
        data = release("1.6.1", [self.win_package, self.win_cabinet])
        self.assertGreater(feeds.WINDOWS_CABINET_BYTES, feeds.LEGACY_LIMIT)
        self.assertEqual(feeds.external_cabinet(data), self.win_cabinet)
        # The special CAB check must not relax the shared MSI/descriptor limit.
        with self.assertRaisesRegex(ValueError, "legacy 512MiB"):
            feeds.asset(data, "1.6.1", feeds.WINDOWS_CABINET_NAME)

    def test_missing_and_duplicate_external_cabinet_rejected(self):
        for assets in ([self.win_package], [self.win_package, self.win_cabinet, self.win_cabinet]):
            with self.subTest(assets=len(assets)), self.assertRaisesRegex(ValueError, "one external cabinet"):
                feeds.external_cabinet(release("1.6.1", assets))

    def test_external_cabinet_metadata_must_match_pins(self):
        for key, value in (("name", "other.cab"), ("state", "new"),
                           ("browser_download_url", self.win_cabinet["browser_download_url"].replace("https:", "http:")),
                           ("browser_download_url", self.win_cabinet["browser_download_url"].replace("v1.6.1/", "v1.6.0/")),
                           ("size", feeds.WINDOWS_CABINET_BYTES - 1),
                           ("size", feeds.WINDOWS_CABINET_BYTES + 1),
                           ("size", str(feeds.WINDOWS_CABINET_BYTES)),
                           ("digest", "sha256:" + "0" * 64)):
            data = release("1.6.1", [self.win_package, dict(self.win_cabinet, **{key: value})])
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                feeds.external_cabinet(data)

    def test_full_verifier_requires_external_cabinet(self):
        with self.assertRaisesRegex(ValueError, "one external cabinet"):
            feeds.verify(release("1.6.1", [self.win_package]), self.mac_release, Path("not-read"))

    def test_mac_feeds_can_be_hosted_on_new_windows_release(self):
        for arch, raw in self.mac_raw.items():
            name = "latest-macos-" + arch + ".txt"
            target = release("1.6.1", [item("1.6.1", name, len(raw), hashlib.sha256(raw).hexdigest())])
            with self.subTest(arch=arch):
                feeds.verify_uploaded(raw, target, "1.6.1", name)
                feeds.verify_previous_mac_feed(raw, arch, self.mac_release, self.channel_key)

    def test_crlf_mac_checkout_is_not_publishable(self):
        for arch, raw in self.mac_raw.items():
            with self.subTest(arch=arch), self.assertRaisesRegex(ValueError, "byte-identical"):
                feeds.verify_previous_mac_feed(raw.replace(b"\n", b"\r\n"), arch, self.mac_release, self.channel_key)

    def test_existing_mac_descriptor_metadata_must_match(self):
        changed = copy.deepcopy(self.mac_release)
        changed["assets"][0]["digest"] = "sha256:" + "0" * 64
        with self.assertRaises(ValueError):
            feeds.verify_previous_mac_feed(self.mac_raw["arm64"], "arm64", changed, self.channel_key)

    def test_existing_mac_payload_cannot_be_moved_or_changed(self):
        for key, value in (("size", 123), ("digest", "sha256:" + "0" * 64),
                           ("browser_download_url", feeds.ORIGIN + "v1.6.1/Eyeotcco-1.6.0-macOS-arm64.zip")):
            changed = copy.deepcopy(self.mac_release)
            changed["assets"][1][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                feeds.verify_previous_mac_feed(self.mac_raw["arm64"], "arm64", changed, self.channel_key)

    def test_copied_mac_feed_must_match_target_asset_bytes(self):
        raw = self.mac_raw["arm64"]
        name = "latest-macos-arm64.txt"
        wrong = raw.replace(b"\n", b"\r\n")
        target = release("1.6.1", [item("1.6.1", name, len(wrong), hashlib.sha256(wrong).hexdigest())])
        with self.assertRaisesRegex(ValueError, "bytes differ"):
            feeds.verify_uploaded(raw, target, "1.6.1", name)


if __name__ == "__main__":
    unittest.main()
