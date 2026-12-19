"""Offline release-state tests. All GitHub requests and uploads are simulated."""
import base64
from copy import deepcopy
import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "packaging"))
import publish_macos_161 as pub


class MacPublication(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)

    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.notes = self.folder / "notes.md"
        self.notes.write_text("## 한국어\n## English\n## 日本語\n" + "\n".join(pub.NATIVE.values()), encoding="utf8")
        self.prior = self.folder / "prior.md"
        self.prior.write_text("Prior notice", encoding="utf8")
        self.release = dict(id=pub.RELEASE_ID, tag_name=pub.TAG, draft=False, prerelease=False,
                            name="이엇꼬 1.6.1 Windows 베타", body="Prior notice", assets=[])
        self.uploaded = {}
        self.serial = 0
        for name, pair in (pub.FIXED | pub.PREVIOUS).items():
            self.add(name, pair)
        for name in pub.ZIPS:
            (self.folder / name).write_bytes(name.encode())
        for arch, name in pub.NATIVE.items():
            size, sha = pub.identity(name.encode())
            body = f"Eyeotcco/macos/{arch}/stable/1\n1.6.1\n{size}\n{sha}\n".encode()
            signature = self.key.sign(body, padding.PKCS1v15(), hashes.SHA256())
            (self.folder / f"latest-macos-{arch}.txt").write_bytes(body + base64.b64encode(signature) + b"\n")
        self.enterContext(patch.multiple(pub, api=self.api, upload=self.upload, source_guard=lambda: None,
                                         public_key=self.key.public_key, check_archive=lambda p, a: pub.VERSION))

    def add(self, name, pair):
        self.serial += 1
        self.release["assets"].append(dict(id=self.serial, name=name, size=pair[0], digest="sha256:" + pair[1],
                                           state="uploaded", browser_download_url=pub.ORIGIN + pub.TAG + "/" + name))

    def upload(self, path):
        self.assertNotIn(path.name, {a["name"] for a in self.release["assets"]})
        self.uploaded[path.name] = path.read_bytes()
        self.add(path.name, pub.identity(path.read_bytes()))

    def api(self, path, method="GET", **fields):
        if path == "releases/latest":
            return deepcopy(self.release)
        if path == "releases/" + str(pub.RELEASE_ID):
            self.assertEqual(method, "PATCH")
            self.release.update(fields)
            return deepcopy(self.release)
        self.assertTrue(path.startswith("releases/assets/"))
        item, = [a for a in self.release["assets"] if path.endswith("/" + str(a["id"]))]
        if method == "DELETE":
            self.assertTrue(item["name"].startswith("previous-"))
            self.release["assets"].remove(item)
            return
        self.assertEqual(method, "PATCH")
        self.assertNotIn(fields["name"], {a["name"] for a in self.release["assets"]})
        item.update(fields, browser_download_url=pub.ORIGIN + pub.TAG + "/" + fields["name"])
        return deepcopy(item)

    def enable(self):
        pub.activate(self.folder, self.notes, self.prior)

    def test_stage_preserves_all_assets_and_cannot_replace_zip(self):
        before = deepcopy(self.release)
        pub.stage(self.folder)
        pub.stage(self.folder)
        self.assertEqual(set(self.uploaded), set(pub.ZIPS))
        self.assertEqual(self.release["assets"][:len(before["assets"])], before["assets"])
        (self.folder / pub.ZIPS[0]).write_bytes(b"Changed")
        with self.assertRaisesRegex(ValueError, "different ZIP"):
            pub.stage(self.folder)

    def test_signed_promotion_preserves_windows_and_is_idempotent(self):
        pub.stage(self.folder)
        self.enable()
        activated = deepcopy(self.release)
        self.enable()
        self.assertEqual(self.release, activated)
        self.assertEqual(pub.page(activated), (pub.TITLE, self.notes.read_text(encoding="utf8")))
        assets = {a["name"]: pub.fingerprint(a) for a in activated["assets"]}
        self.assertEqual(set(assets), set(pub.ZIPS) | set(pub.PREVIOUS) | set(pub.FIXED))
        for name, pair in pub.FIXED.items():
            self.assertEqual(assets[name], pair)
        sums, = [v for k, v in self.uploaded.items() if k.endswith("SHA256SUMS.txt")]
        self.assertEqual(hashlib.sha256(sums).hexdigest(), assets.pop("SHA256SUMS.txt")[1])
        self.assertEqual(sums.decode().splitlines(), [f"{v[1]}  {k}" for k, v in sorted(assets.items())])

    def test_wrong_tag_or_windows_change_blocks_stage(self):
        self.release["tag_name"] = "v1.6.2"
        with self.assertRaises(ValueError):
            pub.stage(self.folder)
        self.release["tag_name"] = pub.TAG
        self.release["assets"][0]["size"] += 1
        with self.assertRaisesRegex(ValueError, "Windows asset"):
            pub.stage(self.folder)
        self.assertFalse(self.uploaded)

    def test_unreviewed_body_or_invalid_signatures_leave_previous_feeds_alone(self):
        pub.stage(self.folder)
        with self.assertRaisesRegex(ValueError, "review"):
            pub.activate(self.folder, self.notes)
        before = deepcopy(self.release)
        descriptor = self.folder / "latest-macos-x86_64.txt"
        raw = descriptor.read_bytes().split(b"\n")
        raw[4] = base64.b64encode(bytes(256))
        descriptor.write_bytes(b"\n".join(raw))
        with self.assertRaisesRegex(ValueError, "signature is invalid"):
            self.enable()
        self.assertEqual(before, self.release)

    def test_timeout_after_server_rename_restores_both_feeds(self):
        pub.stage(self.folder)
        original = deepcopy(self.release)
        def fault(path, method="GET", **fields):
            item = self.api(path, method, **fields)
            if fields.get("name") == "latest-macos-x86_64.txt" and item["id"] > len(original["assets"]):
                raise TimeoutError()
            return item
        with patch.object(pub, "api", fault), self.assertRaises(TimeoutError):
            self.enable()
        for item in original["assets"]:
            self.assertIn(item, self.release["assets"])
        self.assertEqual(pub.page(original), pub.page(self.release))


if __name__ == "__main__":
    unittest.main()
