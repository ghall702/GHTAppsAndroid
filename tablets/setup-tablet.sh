#!/usr/bin/env bash
# Sets up every tablet connected by USB: installs GHT Apps, every public app in it, and any APKs in
# tablets/apks.
#
#   tablets/setup-tablet.sh            install or update the apps
#   tablets/setup-tablet.sh --owner    also let the store update apps without anyone tapping Install
#
# Add --key-file FILE to include the apps on our own server. The file has a line MEDIAHUB_DL_KEY=...
# The store on each tablet gets the key too, so it can update them.
#
# Read tablets/README.md before using --owner. Needs adb and curl.
set -euo pipefail
site=${GHT_SITE:-https://ghall702.github.io/GHTAppsAndroid}
package=com.georgehalltuition.apps
owner=false
key=
while [ $# -gt 0 ]; do
  case "$1" in
    --owner) owner=true ;;
    --key-file)
      key=$(sed -nE 's/^(export )?MEDIAHUB_DL_KEY=//p' "${2:?--key-file needs a file}" | tr -d "\"'\r")
      [[ $key =~ ^[A-Za-z0-9._~+/=-]+$ ]] || { echo "No usable MEDIAHUB_DL_KEY in $2" >&2; exit 2; }
      shift ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
  shift
done

cd "$(dirname "$0")"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
store=$temp/GHTApps.apk
echo "Downloading the apps"
curl -fsSL -o "$store" "$site/GHTApps.apk"
mkdir "$temp/apps"
curl -fsSL "$site/apps.txt" | while read -r path; do
  file=$temp/apps/$(basename "$path")
  case "$path" in
    https://*)
      if [ -z "$key" ]; then
        echo "Skipping $(basename "$path"): it needs --key-file"
      else
        # From stdin, so the key doesn't show in the process list. No -L: it must not go elsewhere.
        printf 'header = "Authorization: Bearer %s"\n' "$key" | curl -fsS -K - -o "$file" "$path"
      fi ;;
    *) curl -fsSL -o "$file" "$site/$path" ;;
  esac
done

tablets=$(adb devices | awk '$2 == "device" { print $1 }')
if [ -z "$tablets" ]; then
  echo "No tablets found. Turn on USB debugging, plug one in and accept the prompt on its screen." >&2
  exit 1
fi

failed=0
for tablet in $tablets; do
  # </dev/null everywhere: adb would otherwise swallow the loop's input.
  on() { adb -s "$tablet" "$@" </dev/null; }
  echo "== $tablet: $(on shell getprop ro.product.model | tr -d '\r'), Android $(on shell getprop ro.build.version.release | tr -d '\r')"
  on install -r "$store" || { failed=1; continue; }

  # Lets the store install apps, so nobody has to find that setting.
  on shell appops set "$package" REQUEST_INSTALL_PACKAGES allow || failed=1
  # Keeps update checks running when the tablet is idle.
  on shell dumpsys deviceidle whitelist "+$package" >/dev/null || failed=1

  if [ -n "$key" ]; then
    on shell am broadcast --include-stopped-packages -n "$package/org.fdroid.download.ServerKeyReceiver" --es key "$key" |
      grep -q 'data="saved"' || { echo "The store didn't accept the key"; failed=1; }
  fi

  for apk in "$temp"/apps/*.apk apks/*.apk; do
    [ -e "$apk" ] || continue
    echo "Installing $(basename "$apk")"
    # -i makes the store the installer, so it may update the app later.
    if ! result=$(on install -r -i "$package" "$apk" 2>&1); then
      case "$result" in
        *NO_MATCHING_ABIS*|*OLDER_SDK*|*VERSION_DOWNGRADE*) echo "Skipped: not for this tablet, or it has a newer one" ;;
        *) echo "$result"; failed=1 ;;
      esac
    fi
  done

  if $owner; then
    if on shell dumpsys device_policy | grep -q "admin=ComponentInfo{$package/"; then
      echo "The store is already the device owner."
    else
      on shell dpm set-device-owner "$package/org.fdroid.StoreDeviceAdmin" || failed=1
    fi
  fi
done
exit $failed
