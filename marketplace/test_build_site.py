import io
import json
import unittest
from unittest import mock

import build_site


def release(tag, **extra):
    return {"tag_name": tag, "draft": False, "prerelease": False,
            "assets": [{"name": "app.apk", "tag": tag}], **extra}


class NewestRelease(unittest.TestCase):
    def newest(self, releases, prefix="v"):
        with mock.patch.object(build_site, "get", lambda *_: io.BytesIO(json.dumps(releases).encode())):
            found = build_site.newest_release("a/b", prefix)
        return found and found["tag"]

    def test_compares_numbers_not_text(self):
        self.assertEqual("v1.0.101", self.newest([release("v1.0.9"), release("v1.0.101"), release("v1.0.20")]))

    def test_skips_drafts_prereleases_and_releases_without_an_apk(self):
        self.assertEqual("v1", self.newest([
            release("v1"), release("v2", draft=True), release("v3", prerelease=True), release("v4", assets=[])]))

    def test_only_uses_the_right_tags(self):
        self.assertEqual("store-v1", self.newest([release("v5"), release("store-v1"), release("store-v2-rc1")], "store-v"))
        self.assertIsNone(self.newest([release("other-1")]))


class Signers(unittest.TestCase):
    def test_leaves_out_the_play_source_stamp(self):
        self.assertEqual({"a" * 64}, build_site.parse_signers(
            f"Signer #1 certificate SHA-256 digest: {'a' * 64}\n"
            f"Source Stamp Signer certificate SHA-256 digest: {'b' * 64}\n"))


class Check(unittest.TestCase):
    def test_refuses_the_wrong_signer_or_app(self):
        app = {"id": "a.b", "signer": "good"}
        for apk, ok in [(("a.b", 7, "A", {"good"}), True), (("a.b", 7, "A", {"bad"}), False),
                        (("a.b", 7, "A", {"good", "bad"}), False), (("x.y", 7, "A", {"good"}), False)]:
            with self.subTest(apk), mock.patch.object(build_site, "inspect", lambda _, a=apk: a):
                if ok:
                    self.assertEqual(7, build_site.check(app, "x.apk"))
                else:
                    self.assertRaises(SystemExit, build_site.check, app, "x.apk")


if __name__ == "__main__":
    unittest.main()
