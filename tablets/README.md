# Setting up tablets over USB

Written for whoever does the setup, person or AI agent. It is made for Fire tablets with no Play Store.

**Needs Fire OS 7 or newer** (Android 9). George Hall Library needs Android 8, so Fire OS 6 and older can't run it.

## Full setup (one command)

For a brand-new tablet, `provision-tablet.sh` does the core setup on every tablet plugged in:

```
tablets/provision-tablet.sh
```

It, per tablet: keeps the Fire keyboard as the input method, disables the Amazon apps listed in `amazon-disable.txt`, installs the **GHT Learn** launcher (from its latest GitHub release) and turns on its lock (accessibility) service, makes GHT Learn the home screen and opens it. **The app store and catalogue are not installed by default** — add `--store` for that:

```
tablets/provision-tablet.sh --store --key-file <file>
```

- First do the one-time tablet prep in **Steps** below (USB debugging + authorise the cable).
- `--store` also installs the GHT Apps store + catalogue via `setup-tablet.sh`; pair it with `--key-file <file>` so our own-server apps (Microsoft Authenticator etc.) install too. `--no-debloat` skips disabling Amazon apps; `--launcher-apk <file>` uses a local launcher APK instead of downloading one; `--owner` is passed through to `setup-tablet.sh`.
- After it finishes: **change the parent PIN** (long-press the "Let's Learn!" title → Change parent PIN). The default is a placeholder.
- The Home button still drops to the stripped-down Fire home — stock Fire OS won't let a non-device-owner app own the Home key.
- **Signing:** release builds are signed with a stable key (GitHub Actions secrets `GHT_KEYSTORE_*`; backup in the setter's keeping), so a newer launcher installs cleanly over an older one. A tablet still running an old debug-signed build takes a one-time uninstall + reinstall (which resets the PIN) when it moves to a release-signed build; the script does this automatically.

`setup-tablet.sh` below is the store-only step, and is still useful on its own to add or update apps on tablets that are already set up.

## Steps

1. On the tablet: **Settings → Device Options → About**, tap the serial number seven times, then turn on **USB debugging** in Developer Options.
2. Plug it in, accept the prompt on its screen, and check `adb devices` lists it.
3. Run `tablets/setup-tablet.sh`. It installs the store, lets it install apps, and installs every app that anyone may download. Any APKs in `tablets/apks/` (git ignores them) are installed too.
4. For the apps on our own server too (such as Microsoft Authenticator, Word and Reading Eggs), add `--key-file` with the file that holds `MEDIAHUB_DL_KEY`. The script installs them and gives the store the key, so it can fetch updates. Don't commit or print that file. The key can also be typed in, under **Settings → App server key** in the store.

## Updates without tapping Install

Fire OS 7 and 8 are Android 9 and 11. They only allow silent updates from the tablet's **device owner**.

```
tablets/setup-tablet.sh --owner --key-file <file>
```

Before you use it:

- **There can only be one device owner.** If the launcher needs that role for its kiosk lock, the store can't have it. A custom launcher that is the device owner would have to approve or install updates itself.
- Android only allows it when **no accounts** are on the tablet, so sign out of Amazon first. Some Fire OS versions may refuse it anyway. **Try one tablet first.**
- Undoing it means a **factory reset**.

## For the launcher

Allow these packages, or installing and updating will be blocked:

| Package | Why |
| --- | --- |
| `com.georgehalltuition.apps` | The store |
| `com.georgehalltuition.library`, `com.georgehalltuition.browser`, `com.moodle.moodlemobile`, `com.beemdevelopment.aegis`, `com.artifex.mupdf.mini.app`, `io.github.ukpratik.folio`, `org.billthefarmer.print`, `org.fossify.camera`, `org.fossify.gallery`, `com.example.barcodescanner`, `me.zhanghai.android.files`, `com.azure.authenticator`, `com.blake.readingeggs.android`, `com.whiterosemaths.questionstore_pupil`, `com.microsoft.office.word`, `com.microsoft.office.powerpoint`, `org.mopria.printplugin`, `com.hp.android.printservice`, `com.epson.mobilephone.android.epsonprintserviceplugin` | The apps |
| `com.android.packageinstaller` or `com.google.android.packageinstaller` | The Install prompt. Check which one the tablet has |

The store can't be used to add other app sources, but the launcher should still block the browser, Amazon Appstore and Settings.

Tablets need internet access to `ghall702.github.io` and `mediahub-lm-1.georgehalltuition.com`, plus whatever the apps themselves use.

## Sign-in codes

**Microsoft Authenticator** relies on Google Play services for approve/deny prompts, which Fire tablets don't have. Its 6-digit codes may still work. Test one sign-in before relying on it.

**Aegis** makes 6-digit codes without Google. For Microsoft 365, add a sign-in method, choose **Authenticator app**, then **I want to use a different authenticator app**, and scan the QR code. If that choice is missing, an administrator needs to allow third-party software OATH tokens in Microsoft Entra.
