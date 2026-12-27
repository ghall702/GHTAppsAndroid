# Setting up tablets over USB

Written for whoever does the setup, person or AI agent. It is made for Fire tablets with no Play Store.

**Needs Fire OS 7 or newer** (Android 9). George Hall Library needs Android 8, so Fire OS 6 and older can't run it.

## Steps

1. On the tablet: **Settings → Device Options → About**, tap the serial number seven times, then turn on **USB debugging** in Developer Options.
2. Plug it in, accept the prompt on its screen, and check `adb devices` lists it.
3. Run `tablets/setup-tablet.sh`. It installs the store, lets it install apps, and installs every public app. Any APKs in `tablets/apks/` (git ignores them) are installed too.
4. For private apps, open **GHT Apps** and enter the access code under **Settings → Private apps**.

## Updates without tapping Install

Fire OS 7 and 8 are Android 9 and 11. They only allow silent updates from the tablet's **device owner**.

```
tablets/setup-tablet.sh --owner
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
| `com.georgehalltuition.library`, `com.moodle.moodlemobile`, `com.beemdevelopment.aegis` | The public apps |
| `com.android.packageinstaller` or `com.google.android.packageinstaller` | The Install prompt. Check which one the tablet has |

The store can't be used to add other app sources, but the launcher should still block the browser, Amazon Appstore and Settings.

Tablets need internet access to `ghall702.github.io` and the private server, plus whatever the apps themselves use.

## Sign-in codes

Use **Aegis**. For Microsoft 365, add a sign-in method, choose **Authenticator app**, then **I want to use a different authenticator app**, and scan the QR code with Aegis. If that choice is missing, an administrator needs to allow third-party software OATH tokens in Microsoft Entra.

Microsoft Authenticator relies on Google Play services for approve/deny prompts, which Fire tablets don't have.
