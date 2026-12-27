#!/usr/bin/env bash
# Rebuilds the private catalogue in private/www from the APKs in private/apps.
# Needs fdroidserver, ANDROID_HOME (with build-tools), GHT_KEYSTORE_FILE and GHT_KEYSTORE_PASSWORD.
set -euo pipefail
cd "$(dirname "$0")"
host=$(sed -n 's/^PRIVATE_HOST=//p' .env)
new=$(mktemp -d ./new.XXXXXX)
trap 'rm -rf "$new"' EXIT
../marketplace/build_site.py --private apps "https://$host/fdroid/repo" "$new"
chmod -R a+rX "$new"
# Into the same folder, because the web server has it mounted. entry.jar goes last: tablets read it
# first, and it says which catalogue to fetch.
mkdir -p www/fdroid/repo
mv "$new/fdroid/repo/entry.jar" "$new/entry.jar"
cp -R "$new/fdroid/repo/." www/fdroid/repo/
cp "$new/entry.jar" www/fdroid/repo/entry.jar
for old in www/fdroid/repo/*.apk; do
  [ -e "$new/fdroid/repo/$(basename "$old")" ] || rm "$old"
done
echo "Done. Tablets pick this up at their next update check."
