import io
import json
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

import build_site


def release(tag, **extra):
    return {"tag_name": tag, "draft": False, "prerelease": False,
            "assets": [{"name": "app.apk", "tag": tag}], **extra}


class NewestRelease(unittest.TestCase):
    def newest(self, releases, prefix="v", **options):
        with mock.patch.object(build_site, "get", lambda *_: io.BytesIO(json.dumps(releases).encode())):
            found = build_site.newest_release("a/b", prefix, **options)
        return found and found["tag"]

    def test_compares_numbers_not_text(self):
        self.assertEqual("v1.0.101", self.newest([release("v1.0.9"), release("v1.0.101"), release("v1.0.20")]))

    def test_skips_drafts_prereleases_and_releases_without_an_apk(self):
        self.assertEqual("v1", self.newest([
            release("v1"), release("v2", draft=True), release("v3", prerelease=True), release("v4", assets=[])]))

    def test_only_uses_the_right_tags(self):
        self.assertEqual("store-v1", self.newest([release("v5"), release("store-v1"), release("store-v2-rc1")], "store-v"))
        self.assertIsNone(self.newest([release("other-1")]))

    def test_test_builds_only_when_asked_for(self):
        tests = [release("v2.0-test2", prerelease=True), release("v2.0-test10", prerelease=True), release("v1.9")]
        self.assertEqual("v1.9", self.newest(tests))
        self.assertEqual("v2.0-test10", self.newest(tests, test_builds=True))
        self.assertEqual("v2.0", self.newest([release("v2.0"), *tests], test_builds=True))


class Download(unittest.TestCase):
    def test_gets_the_suggested_version_from_fdroid(self):
        found = {"suggestedVersionCode": 12, "packages": [
            {"versionName": "2-beta", "versionCode": 21}, {"versionName": "1", "versionCode": 12},
            {"versionName": "1", "versionCode": 11}, {"versionName": "0.9", "versionCode": 2}]}

        def codes(**app):
            with mock.patch.object(build_site, "get", lambda _: io.BytesIO(json.dumps(found).encode())):
                return [d["url"] for d in build_site.downloads({"id": "a.b", "fdroid": True, **app})]
        self.assertEqual(["https://f-droid.org/repo/a.b_12.apk"], codes())
        self.assertEqual(["https://f-droid.org/repo/a.b_12.apk", "https://f-droid.org/repo/a.b_11.apk"],
                         codes(per_cpu=True))

    def test_retries_connection_errors_but_not_a_refusal(self):
        down = urllib.error.URLError("refused")
        refused = urllib.error.HTTPError("https://a", 401, "", {}, None)
        with mock.patch("time.sleep"), mock.patch("urllib.request.urlopen") as urlopen:
            urlopen.side_effect = [down, "ok"]
            self.assertEqual("ok", build_site.get("https://a"))
            urlopen.side_effect = [down, down, down]
            self.assertRaises(urllib.error.URLError, build_site.get, "https://a")
            urlopen.side_effect = [refused, "ok"]
            self.assertRaises(urllib.error.HTTPError, build_site.get, "https://a")


class Signers(unittest.TestCase):
    def test_reads_old_and_new_apksigner_but_not_the_play_source_stamp(self):
        for signer, stamp in [("Signer #1", "Source Stamp Signer"),  # build-tools 36
                              ("V2 Signer:", "Source Stamp Signer:"), ("V3.0 Signer:", "Source Stamp Signer:")]:  # 37
            with self.subTest(signer):
                self.assertEqual({"a" * 64}, build_site.parse_signers(
                    f"{signer} certificate SHA-256 digest: {'a' * 64}\n"
                    f"{stamp} certificate SHA-256 digest: {'b' * 64}\n"))

    def test_sees_every_signer(self):
        self.assertEqual({"a" * 64, "b" * 64}, build_site.parse_signers(
            f"V2 Signer: certificate SHA-256 digest: {'a' * 64}\nV3.1 Signer: certificate SHA-256 digest: {'b' * 64}\n"))


class ServerApps(unittest.TestCase):
    def test_the_file_for_checking_keys_is_on_the_server(self):
        here = Path(build_site.__file__).parent
        apps = json.loads((here / "apps.json").read_text())
        client = json.loads((here.parent / "client/app/src/main/assets/server_apps.json").read_text())
        self.assertIn(client["checkFile"], [a.get("server") for a in apps])

    def test_refuses_names_the_store_would_take_for_public_apps(self):
        with mock.patch.dict("os.environ", GHT_SERVER_KEY="k"):
            self.assertRaises(SystemExit, build_site.download, {"id": "a.b", "server": "my-app_12.apk"}, None)

    def test_never_publishes_the_apk(self):
        with tempfile.TemporaryDirectory() as temp:
            repo, site = Path(temp, "repo"), Path(temp, "site")
            repo.mkdir()
            for name in ("microsoft-authenticator.apk", "a.b_1.apk", "com.georgehalltuition.apps_9.apk"):
                (repo / name).write_text(name)
            build_site.publish(repo, site)
            self.assertEqual({"GHTApps.apk", "a.b_1.apk", "com.georgehalltuition.apps_9.apk"},
                             {p.name for p in site.rglob("*.apk")})
            self.assertEqual(f"fdroid/repo/a.b_1.apk\n{build_site.SERVER}/microsoft-authenticator.apk\n",
                             (site / "apps.txt").read_text())


class Check(unittest.TestCase):
    def test_refuses_the_wrong_signer_or_app(self):
        app = {"id": "a.b", "signer": "good"}
        for apk, ok in [(("a.b", 7, {"good"}), True), (("a.b", 7, {"bad"}), False),
                        (("a.b", 7, {"good", "bad"}), False), (("x.y", 7, {"good"}), False)]:
            with self.subTest(apk), mock.patch.object(build_site, "inspect", lambda _, a=apk: a):
                if ok:
                    self.assertEqual(7, build_site.check(app, "x.apk"))
                else:
                    self.assertRaises(SystemExit, build_site.check, app, "x.apk")


if __name__ == "__main__":
    unittest.main()
