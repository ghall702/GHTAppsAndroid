#!/usr/bin/env bash
# One-shot provisioning for a George Hall Tuition learning tablet (Fire HD 8 2020, Fire OS 7).
#
# On every tablet connected by USB it, in order:
#   1. keeps the Fire keyboard working and sets it as the input method,
#   2. disables the Amazon apps listed in tablets/amazon-disable.txt,
#   3. installs the GHT Learn launcher and turns on its lock (accessibility) service,
#   4. (only with --store) installs the GHT Apps store + catalogue apps (via setup-tablet.sh),
#   5. makes GHT Learn the home screen and opens it.
#
# The store/catalogue step is OFF by default. Add --store (with --key-file for Microsoft
# Authenticator) to include it.
#
# Usage:
#   tablets/provision-tablet.sh                                 # keyboard + debloat + launcher (no store)
#   tablets/provision-tablet.sh --store --key-file FILE         # ALSO install the GHT Apps store + catalogue
#   tablets/provision-tablet.sh --launcher-apk /path/GHTLauncher.apk
#   tablets/provision-tablet.sh --no-debloat                    # skip disabling Amazon apps
#
# Each tablet first: factory reset, Wi-Fi connected, USB debugging on, USB cable authorised.
# Needs: adb, curl (and gh if you want it to fetch the launcher from GitHub releases).
# Read tablets/README.md. This does NOT register the tablet with Amazon and never should.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
launcher_repo=ghall702/GHTLauncherAndroid
launcher_pkg=com.georgehalltuition.launcher
lock_service="$launcher_pkg/$launcher_pkg.LockService"
keyboard=com.amazon.redstone                 # Fire Keyboard — the ONLY input method; never disable it
ime="$keyboard/.FireKeyboardService"

launcher_apk=
do_store=false   # store/catalogue is opt-in; enable with --store
do_debloat=true
pass_args=()   # options forwarded to setup-tablet.sh (e.g. --key-file, --owner)

while [ $# -gt 0 ]; do
  case "$1" in
    --key-file)     pass_args+=(--key-file "${2:?--key-file needs a file}"); shift ;;
    --owner)        pass_args+=(--owner) ;;
    --launcher-apk) launcher_apk=${2:?--launcher-apk needs a file}; shift ;;
    --store)        do_store=true ;;
    --no-store)     do_store=false ;;   # accepted for compatibility; this is the default
    --no-debloat)   do_debloat=false ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
  shift
done

command -v adb >/dev/null || { echo "adb not found. Install the Android platform-tools." >&2; exit 1; }

tablets=$(adb devices | awk '$2 == "device" { print $1 }')
[ -n "$tablets" ] || { echo "No tablets found. Turn on USB debugging, plug one in and accept the prompt." >&2; exit 1; }

temp=$(mktemp -d); trap 'rm -rf "$temp"' EXIT

# --- get the launcher APK (download the latest release unless one was given) ---
if [ -z "$launcher_apk" ]; then
  echo "Fetching the latest GHT Learn launcher release…"
  if command -v gh >/dev/null; then
    gh release download --repo "$launcher_repo" --pattern '*.apk' -D "$temp" >/dev/null
    launcher_apk=$(find "$temp" -name '*.apk' | head -1)
  else
    url=$(curl -fsSL "https://api.github.com/repos/$launcher_repo/releases/latest" \
          | sed -nE 's/.*"browser_download_url": *"([^"]+\.apk)".*/\1/p' | head -1)
    [ -n "$url" ] || { echo "Couldn't find a launcher .apk in the latest release." >&2; exit 1; }
    launcher_apk=$temp/GHTLauncher.apk
    curl -fsSL -o "$launcher_apk" "$url"
  fi
fi
[ -e "$launcher_apk" ] || { echo "Launcher APK not found: $launcher_apk" >&2; exit 1; }
echo "Launcher APK: $launcher_apk"

fail=0
for t in $tablets; do
  on() { adb -s "$t" "$@" </dev/null; }   # </dev/null so adb never eats the loop's input
  echo "== $t: $(on shell getprop ro.product.model | tr -d '\r'), Fire OS $(on shell getprop ro.build.version.name | tr -d '\r')"

  # 1. Keyboard first, so text entry (PIN, Wi-Fi password) can never be left broken.
  on shell pm enable "$keyboard" >/dev/null 2>&1 || true
  on shell ime enable "$ime" >/dev/null 2>&1 || true
  on shell ime set "$ime" >/dev/null 2>&1 || true
  on shell settings put secure default_input_method "$ime" >/dev/null 2>&1 || true

  # 2. Disable Amazon bloat. Protected or absent packages fail harmlessly and are skipped.
  if $do_debloat; then
    n=0
    while IFS= read -r p; do
      case "$p" in ''|\#*) continue ;; esac
      p=${p%%[[:space:]]#*}; p=$(echo "$p" | tr -d '[:space:]')
      [ -n "$p" ] || continue
      if on shell pm disable-user --user 0 "$p" >/dev/null 2>&1; then n=$((n+1)); fi
    done < "$here/amazon-disable.txt"
    echo "  disabled $n Amazon package(s)"
  fi

  # 3. Launcher + lock (accessibility) service.
  if ! on install -r "$launcher_apk" >/dev/null 2>&1; then
    # A launcher built with a different signing key is already installed (e.g. an older
    # build). Remove it and install fresh. NOTE: this resets the launcher's saved PIN to
    # the default. On a factory-fresh tablet there is nothing to remove, so this is skipped.
    echo "  existing launcher has a different signature; reinstalling fresh (PIN resets to default)"
    on uninstall "$launcher_pkg" >/dev/null 2>&1 || true
    on install "$launcher_apk" || { echo "  launcher install FAILED" >&2; fail=1; continue; }
  fi
  # Toggle accessibility off->on so the lock service actually (re)binds after a fresh
  # install. Just setting it to 1 when it is already 1 does not start the service.
  on shell settings put secure accessibility_enabled 0 >/dev/null 2>&1 || true
  sleep 1
  on shell settings put secure enabled_accessibility_services "$lock_service"
  on shell settings put secure accessibility_enabled 1
  sleep 2
  # Best effort; stock Fire OS ignores this, so the lock service enforces home instead.
  on shell cmd package set-home-activity "$launcher_pkg/.HomeActivity" >/dev/null 2>&1 || true
  if on shell dumpsys accessibility | grep -q 'label=GHT'; then
    echo "  launcher installed, lock service running"
  else
    echo "  launcher installed, lock service enabled (starting shortly)"
  fi
done

# 4. Store + catalogue apps (setup-tablet.sh iterates all connected tablets itself).
if $do_store; then
  echo "== Installing the GHT Apps store and catalogue…"
  "$here/setup-tablet.sh" ${pass_args[@]+"${pass_args[@]}"} || fail=1
fi

# 5. Open GHT Learn on each tablet.
for t in $tablets; do
  adb -s "$t" shell am start -n "$launcher_pkg/.HomeActivity" </dev/null >/dev/null 2>&1 || true
done

echo
echo "Provisioning finished (exit $fail). Before handing a tablet over:"
echo "  • Change the parent PIN: long-press the \"Let's Learn!\" title -> Change parent PIN."
echo "  • The Home button still drops to the stripped-down Fire home (stock Fire OS limitation)."
exit $fail
