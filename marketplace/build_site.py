#!/usr/bin/env python3
"""Build the website that GHT Apps downloads its catalogue and apps from.

Fetches the newest APK of every app in apps.json, refuses any that isn't the right app signed by the
right developer, then has fdroidserver write and sign the catalogue.

    GHT_KEYSTORE_FILE=... GHT_KEYSTORE_PASSWORD=... marketplace/build_site.py OUTPUT_FOLDER

With --private APK_FOLDER ADDRESS OUTPUT_FOLDER it builds the private catalogue instead, from the APKs in that
folder (see private/README.md). Never publish that one on GitHub.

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
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
STORE = "com.georgehalltuition.apps"


def get(url, accept="*/*"):
    request = urllib.request.Request(url, headers={"Accept": accept, "User-Agent": "GHTApps-marketplace"})
    if url.startswith("https://api.github.com/") and os.environ.get("GH_TOKEN"):
        request.add_header("Authorization", f"Bearer {os.environ['GH_TOKEN']}")
    return urllib.request.urlopen(request, timeout=120)


def newest_release(repo, tag_prefix):
    """The release with the highest version, like v1.0.103, that has an APK."""
    found = []
    for page in range(1, 11):
        with get(f"https://api.github.com/repos/{repo}/releases?per_page=100&page={page}",
                 "application/vnd.github+json") as response:
            releases = json.load(response)
        for release in releases:
            version = re.fullmatch(re.escape(tag_prefix) + r"(\d+(?:\.\d+)*)", release["tag_name"])
            apks = [a for a in release["assets"] if a["name"].endswith(".apk")]
            if version and apks and not release["draft"] and not release["prerelease"]:
                found.append(([int(n) for n in version[1].split(".")], apks[0]))
        if len(releases) < 100:
            break
    return max(found, key=lambda f: f[0])[1] if found else None


def download(app, target):
    """Save the app's APK. Returns when it was published, or None if there isn't one yet."""
    digest = None
    if "github" in app:
        asset = newest_release(app["github"], app["tag"])
        if not asset:
            return None
        url, digest = asset["browser_download_url"], asset.get("digest")
        published = datetime.datetime.fromisoformat(asset["updated_at"].replace("Z", "+00:00"))
    else:
        url, published = app["url"], None
    with get(url) as response, open(target, "wb") as out:
        if not response.url.startswith("https://"):
            raise SystemExit(f"{app['id']}: refusing a download that isn't HTTPS")
        shutil.copyfileobj(response, out)
        published = published or email.utils.parsedate_to_datetime(response.headers["Last-Modified"])
    if digest and digest != "sha256:" + hashlib.sha256(target.read_bytes()).hexdigest():
        raise SystemExit(f"{app['id']}: the download doesn't match GitHub's checksum")
    return published


def tool(name):
    folders = sorted((Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir(),
                     key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])
    return str(folders[-1] / name)


def parse_signers(certs):
    """The app's own signers. Leaves out Google Play's "Source Stamp Signer", which isn't one."""
    return set(re.findall(r"^Signer .*certificate SHA-256 digest: ([0-9a-f]{64})", certs, re.M))


def inspect(apk):
    """The APK's app ID, version code, name and the keys it is signed with. Stops if it isn't signed."""
    certs = subprocess.run([tool("apksigner"), "verify", "--print-certs", apk],
                           check=True, capture_output=True, text=True).stdout
    signers = parse_signers(certs)
    badging = subprocess.run([tool("aapt2"), "dump", "badging", apk],
                             check=True, capture_output=True, text=True).stdout
    package, code = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", badging, re.M).groups()
    label = re.search(r"^application-label:'(.*)'$", badging, re.M)
    return package, int(code), label[1] if label else package, signers


def check(app, apk):
    """Stop unless this is the right app, signed only by the key we expect. Returns its version code."""
    package, code, _, signers = inspect(apk)
    if signers != {app["signer"]}:
        raise SystemExit(f"{app['id']}: signed by {signers or 'nobody'}, expected {app['signer']}")
    if package != app["id"]:
        raise SystemExit(f"{app['id']}: the APK is a different app, {package}")
    return code


def add_public_apps(work):
    shutil.copytree(HERE / "metadata", work / "metadata")
    for app in json.loads((HERE / "apps.json").read_text()):
        apk = work / "download.apk"
        published = download(app, apk)
        if published is None:
            print(f"::warning::{app['id']} has no release yet, so it isn't in the store")
            continue
        code = check(app, apk)
        target = work / "repo" / f"{app['id']}_{code}.apk"
        apk.rename(target)
        # fdroidserver uses the file's date as the update's date.
        os.utime(target, (published.timestamp(),) * 2)
        print(f"{app['id']} {code}, published {published:%Y-%m-%d}")


def add_private_apps(work, folder):
    """Add the newest version of each app in the folder. Remembers who signed each one."""
    known_file = folder / "signers.json"
    known = json.loads(known_file.read_text()) if known_file.exists() else {}
    newest = {}
    for apk in sorted(folder.glob("*.apk")):
        package, code, name, signers = inspect(apk)
        if not signers or signers != set(known.setdefault(package, sorted(signers))):
            raise SystemExit(f"{apk.name}: {package} used to be signed by a different key. Don't trust it.")
        if package not in newest or code > newest[package][0]:
            newest[package] = (code, name, apk)
    if not newest:
        raise SystemExit(f"There are no .apk files in {folder}")
    (work / "metadata").mkdir()
    for package, (code, name, apk) in newest.items():
        shutil.copy2(apk, work / "repo" / f"{package}_{code}.apk")
        # JSON is valid YAML, and quotes the name safely.
        (work / "metadata" / f"{package}.yml").write_text(
            f"Categories: [Education]\nLicense: Proprietary\nName: {json.dumps(name, ensure_ascii=False)}\n")
        print(f"{name}: {package} {code}")
    known_file.write_text(json.dumps(known, indent=2, sort_keys=True) + "\n")


def main():
    args = sys.argv[1:]
    private = args[:1] == ["--private"]
    if len(args) != (4 if private else 1):
        raise SystemExit(__doc__)
    site = Path(args[-1]).resolve()
    if site.exists() and any(site.iterdir()):
        raise SystemExit(f"{site} isn't empty")
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        repo = work / "repo"
        repo.mkdir()
        config = (HERE / "config.yml").read_text()
        if private:
            add_private_apps(work, Path(args[1]).resolve())
            config = re.sub(r"(?m)^repo_url: .*", f"repo_url: {json.dumps(args[2])}", config)
            config = re.sub(r"(?m)^(repo_name|repo_description): .*", r"\1: GEORGEHALLTUITION private apps", config)
        else:
            add_public_apps(work)
        (work / "config.yml").write_text(config)
        shutil.copy(HERE / "icon.png", work)
        shutil.copy(os.environ["GHT_KEYSTORE_FILE"], work / "keystore.p12")
        for secret in ("keystore.p12", "config.yml"):
            (work / secret).chmod(0o600)

        subprocess.run(["fdroid", "update", "--pretty", "--use-date-from-apk"], cwd=work, check=True)

        if not private:
            shutil.copytree(HERE / "site", site, dirs_exist_ok=True)
            shutil.copy(HERE / "icon.png", site)
        shutil.copytree(repo, site / "fdroid" / "repo")
        if not private:
            for store in repo.glob(f"{STORE}_*.apk"):
                shutil.copy(store, site / "GHTApps.apk")
            # What tablets/setup-tablet.sh installs besides the store.
            apps = sorted(p.name for p in repo.glob("*.apk") if not p.name.startswith(f"{STORE}_"))
            (site / "apps.txt").write_text("".join(f"fdroid/repo/{name}\n" for name in apps))


if __name__ == "__main__":
    main()
