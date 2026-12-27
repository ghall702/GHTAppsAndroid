#!/usr/bin/env bash
# Sets up every tablet connected by USB: installs GHT Apps, every public app in it, and any APKs in
# tablets/apks.
#
#   tablets/setup-tablet.sh            install or update the apps
#   tablets/setup-tablet.sh --owner    also let the store update apps without anyone tapping Install
#
# Read tablets/README.md before using --owner. Needs adb and curl.
set -euo pipefail
cd "$(dirname "$0")"

site=${GHT_SITE:-https://ghall702.github.io/GHTAppsAndroid}
package=com.georgehalltuition.apps
owner=false
case "${1:-}" in
  --owner) owner=true ;;
  "") ;;
  *) echo "Unknown option: $1" >&2; exit 2 ;;
esac

temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
store=$temp/GHTApps.apk
echo "Downloading the apps"
curl -fsSL -o "$store" "$site/GHTApps.apk"
mkdir "$temp/apps"
curl -fsSL "$site/apps.txt" | while read -r path; do
  curl -fsSL -o "$temp/apps/$(basename "$path")" "$site/$path"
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

  for apk in "$temp"/apps/*.apk apks/*.apk; do
    [ -e "$apk" ] || continue
    echo "Installing $(basename "$apk")"
    # -i makes the store the installer, so it may update the app later.
    on install -r -i "$package" "$apk" || failed=1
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
