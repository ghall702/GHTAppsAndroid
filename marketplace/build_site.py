#!/usr/bin/env python3
"""Build the website that GHT Apps downloads its catalogue and apps from.

Fetches the newest APK of every app in apps.json, refuses any that isn't the right app signed by the
right developer, then has fdroidserver write and sign the catalogue.

    GHT_KEYSTORE_FILE=... GHT_KEYSTORE_PASSWORD=... marketplace/build_site.py OUTPUT_FOLDER

Apps marked "server" are listed too, but their APK is left out: tablets get it from our own server
(client/app/src/main/assets/server_apps.json) with a key. Reading it here needs that key, GHT_SERVER_KEY.

Needs `fdroid` on the PATH and ANDROID_HOME. GH_TOKEN is optional.
"""
import datetime
import email.utils
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
STORE = "com.georgehalltuition.apps"
SERVER = json.loads((HERE.parent / "client/app/src/main/assets/server_apps.json").read_text())["address"]


def get(url, accept="*/*", key=None):
    request = urllib.request.Request(url, headers={"Accept": accept, "User-Agent": "GHTApps-marketplace"})
    if url.startswith("https://api.github.com/") and os.environ.get("GH_TOKEN"):
        request.add_header("Authorization", f"Bearer {os.environ['GH_TOKEN']}")
    if key:
        # Unredirected, so the key never follows a redirect to another site.
        request.add_unredirected_header("Authorization", f"Bearer {key}")
    for wait in (5, 20, 0):
        try:
            return urllib.request.urlopen(request, timeout=120)
        except urllib.error.HTTPError as error:
            if error.code < 500 or not wait:
                raise
        except urllib.error.URLError:
            if not wait:
                raise
        time.sleep(wait)


def newest_release(repo, tag_prefix, test_builds=False):
    """The release with the highest version, like v1.0.103, that has an APK.

    With test_builds, also pre-releases and tags like v1.0.103-test2. The finished v1.0.103 beats those.
    """
    found = []
    for page in range(1, 11):
        with get(f"https://api.github.com/repos/{repo}/releases?per_page=100&page={page}",
                 "application/vnd.github+json") as response:
            releases = json.load(response)
        for release in releases:
            version = re.fullmatch(re.escape(tag_prefix) + r"(\d+(?:\.\d+)*)(?:-test(\d+))?", release["tag_name"])
            apks = [a for a in release["assets"] if a["name"].endswith(".apk")]
            is_test = release["prerelease"] or (version and version[2])
            if version and apks and not release["draft"] and (test_builds or not is_test):
                number = [int(n) for n in version[1].split(".")]
                found.append(((number, float(version[2] or "inf")), apks[0]))
        if len(releases) < 100:
            break
    return max(found, key=lambda f: f[0])[1] if found else None


def download(app, target):
    """Save the app's APK. Returns when it was published, or None if there isn't one yet."""
    digest = key = None
    if "server" in app:
        key, published = os.environ.get("GHT_SERVER_KEY"), None
        if not key:
            return None
        if not re.fullmatch(r"[a-z0-9-]+\.apk", app["server"]):
            # The store tells these files from the public ones, <app ID>_<version code>.apk, by their name.
            raise SystemExit(f"{app['id']}: name the file on the server like my-app.apk")
        url = f"{SERVER}/{app['server']}"
    elif "github" in app:
        asset = newest_release(app["github"], app["tag"], app.get("test_builds", False))
        if not asset:
            return None
        url, digest = asset["browser_download_url"], asset.get("digest")
        published = datetime.datetime.fromisoformat(asset["updated_at"].replace("Z", "+00:00"))
    else:
        url, published = app["url"], None
    with get(url, key=key) as response, open(target, "wb") as out:
        if not response.url.startswith("https://"):
            raise SystemExit(f"{app['id']}: refusing a download that isn't HTTPS")
        shutil.copyfileobj(response, out)
        published = published or email.utils.parsedate_to_datetime(response.headers["Last-Modified"])
    if digest and digest != "sha256:" + hashlib.sha256(target.read_bytes()).hexdigest():
        raise SystemExit(f"{app['id']}: the download doesn't match GitHub's checksum")
    return published


def downloads(app):
    """What to download for this app: usually itself, but F-Droid can have an APK for each kind of processor."""
    if not app.get("fdroid"):
        return [app]
    with get(f"https://f-droid.org/api/v1/packages/{app['id']}") as response:
        found = json.load(response)
    newest = found["suggestedVersionCode"]
    name = next(p["versionName"] for p in found["packages"] if p["versionCode"] == newest)
    codes = [p["versionCode"] for p in found["packages"]
             if p["versionCode"] == newest or (app.get("per_cpu") and p["versionName"] == name)]
    return [{**app, "url": f"https://f-droid.org/repo/{app['id']}_{code}.apk"} for code in codes]


def tool(name):
    folders = sorted((Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir(),
                     key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])
    return str(folders[-1] / name)


def parse_signers(certs):
    """The app's own signers. Leaves out Google Play's "Source Stamp Signer", which isn't one."""
    return set(re.findall(r"^(?!Source Stamp).*certificate SHA-256 digest: ([0-9a-f]{64})", certs, re.M))


def inspect(apk):
    """The APK's app ID, version code and the keys it is signed with. Stops if it isn't signed."""
    certs = subprocess.run([tool("apksigner"), "verify", "--print-certs", apk],
                           check=True, capture_output=True, text=True).stdout
    signers = parse_signers(certs)
    badging = subprocess.run([tool("aapt2"), "dump", "badging", apk],
                             check=True, capture_output=True, text=True).stdout
    package, code = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", badging, re.M).groups()
    return package, int(code), signers


def check(app, apk):
    """Stop unless this is the right app, signed only by the key we expect. Returns its version code."""
    package, code, signers = inspect(apk)
    if signers != {app["signer"]}:
        raise SystemExit(f"{app['id']}: signed by {signers or 'nobody'}, expected {app['signer']}")
    if package != app["id"]:
        raise SystemExit(f"{app['id']}: the APK is a different app, {package}")
    return code


def add_apps(work):
    shutil.copytree(HERE / "metadata", work / "metadata")
    for app in [d for app in json.loads((HERE / "apps.json").read_text()) for d in downloads(app)]:
        apk = work / "download.apk"
        published = download(app, apk)
        if published is None:
            print(f"::warning::{app['id']} {'needs GHT_SERVER_KEY' if 'server' in app else 'has no release yet'}, so it isn't in the store")
            continue
        code = check(app, apk)
        target = work / "repo" / app.get("server", f"{app['id']}_{code}.apk")
        apk.rename(target)
        # fdroidserver uses the file's date as the update's date.
        os.utime(target, (published.timestamp(),) * 2)
        print(f"{app['id']} {code}, published {published:%Y-%m-%d}")


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    site = Path(sys.argv[1]).resolve()
    if site.exists() and any(site.iterdir()):
        raise SystemExit(f"{site} isn't empty")
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        repo = work / "repo"
        repo.mkdir()
        add_apps(work)
        shutil.copy(HERE / "config.yml", work)
        shutil.copy(HERE / "icon.png", work)
        shutil.copy(os.environ["GHT_KEYSTORE_FILE"], work / "keystore.p12")
        for secret in ("keystore.p12", "config.yml"):
            (work / secret).chmod(0o600)

        subprocess.run(["fdroid", "update", "--pretty", "--use-date-from-apk"], cwd=work, check=True)
        publish(repo, site)


def publish(repo, site):
    """Copy everything tablets need to the site, except the APKs that only our own server hands out."""
    on_server = {app["server"] for app in json.loads((HERE / "apps.json").read_text()) if "server" in app}
    shutil.copytree(HERE / "site", site, dirs_exist_ok=True)
    shutil.copy(HERE / "icon.png", site)
    shutil.copytree(repo, site / "fdroid" / "repo", ignore=lambda *_: on_server)
    # What tablets/setup-tablet.sh installs besides the store.
    apps = []
    for apk in sorted(repo.glob("*.apk")):
        if apk.name in on_server:
            apps.append(f"{SERVER}/{apk.name}")
        elif apk.name.startswith(f"{STORE}_"):
            shutil.copy(apk, site / "GHTApps.apk")
        else:
            apps.append(f"fdroid/repo/{apk.name}")
    (site / "apps.txt").write_text("".join(f"{app}\n" for app in apps))


if __name__ == "__main__":
    main()
