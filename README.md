<div align="center">

<img src="marketplace/icon.png" width="112" height="112" alt="GHT Apps icon">

# GHT Apps

**The GEORGEHALLTUITION app store for Android and Fire tablets.**<br>
It installs your apps, then keeps them and itself up to date.

**[Install page](https://ghall702.github.io/GHTAppsAndroid/)**

</div>

## What's in it

| App | Where updates come from |
| --- | --- |
| **GHT Apps** (this store) | Built here whenever `client/` changes |
| **George Hall Library** | [GHTLibraryAndroid releases](https://github.com/ghall702/GHTLibraryAndroid/releases) |
| **GHT Learning Browser** | [GHTLearningBrowserAndroid releases](https://github.com/ghall702/GHTLearningBrowserAndroid/releases), test builds included |
| **Moodle** | Moodle's official Android download, signed by Moodle |
| **Aegis Authenticator** | [Aegis releases](https://github.com/beemdevelopment/Aegis/releases). Makes 6-digit sign-in codes without Google services |
| **PDF Reader** (MuPDF mini), **PDF Scanner** (Folio), **Print tools**, **Camera** and **Gallery** (Fossify), **QR Scanner**, **Files** (Material Files) | [F-Droid](https://f-droid.org/) |
| **Microsoft Authenticator**, **Word** and **PowerPoint**, **Reading Eggs**, **White Rose Infinity**, and the **Mopria**, **HP** and **Epson** printer apps | Your own server. Listed here, but only tablets with the key can download them |

## Switch it on (once)

1. **Settings → Pages → Source:** choose **GitHub Actions**.
2. **Settings → Secrets and variables → Actions:** add `GHT_KEYSTORE_BASE64` and `GHT_KEYSTORE_PASSWORD` from your saved copy, and `GHT_SERVER_KEY`, the key for your app server.
3. **Actions → Marketplace → Run workflow.**

The repository must stay public, or tablets can't download from it.

**Back up the signing key and its password.** Without them you can't update the store on tablets that already have it. Never commit them.

## How updates work

- Every two hours, GitHub looks for new versions of each app and republishes the catalogue.
- An app is only published if it is the right app, signed by the key listed in [`marketplace/apps.json`](marketplace/apps.json). If anything doesn't match, nothing changes on the tablets and GitHub emails you.
- Tablets check about every four hours on Wi-Fi. Once a day, while idle, they install what's new.
- **Android 12 and newer** installs updates silently for apps that came from this store. **Older versions, including Fire OS 7 and 8,** ask someone to tap Install, unless the store is the tablet's device owner. See [tablets/](tablets/README.md).

## Add one of your own apps

Add it to `marketplace/apps.json`, with a description in `marketplace/metadata/<app ID>.yml`. Its APK must be on that repository's GitHub releases, tagged with a rising version such as `v1.0.5`.

```json
{ "id": "com.example.app", "github": "ghall702/Example", "tag": "v", "signer": "<SHA-256 from: apksigner verify --print-certs app.apk>" }
```

Add `"test_builds": true` to also accept pre-releases and tags like `v1.0.5-test2`.

If an app's signing key changes, update `signer` here. Android won't update across that change, so the old app has to be uninstalled from each tablet first. **GHT Learning Browser's test builds use a temporary key, so this will happen once.**

This catalogue is public, so only add apps you may share with anyone.

**Apps from F-Droid** use `"fdroid": true` instead of `github` and `tag`. Add `"per_cpu": true` if F-Droid has a separate APK for each kind of processor, or it may not install on 32-bit tablets.

**Apps on your own server** are listed the same way, but GitHub never publishes the APK. Put the APK on the server next to `microsoft-authenticator.apk`, with a name like `my-app.apk`, and use `"server": "<file name>"` instead of `github` and `tag`. To update one, overwrite the file on the server. It must be a single `.apk`.

## For developers

```
client/       The store: a fork of the F-Droid client 2.0.3
marketplace/  App list, descriptions, and the script that builds the signed catalogue
tablets/      Setting up tablets over USB
```

```
cd client && ./gradlew :app:testBasicDefaultDebugUnitTest :app:assembleBasicDefaultDebug
python3 -m unittest discover -s marketplace
```

To bring in a newer F-Droid: `git subtree pull --prefix client https://gitlab.com/fdroid/fdroidclient.git <version> --squash`

Then delete the folders F-Droid keeps in Git LFS (`client/app/src/screenshotTest*Debug` and `client/src/basic/fastlane/metadata/android/en-US/images`), or GitHub refuses the push. They only show F-Droid's own look.

What differs from F-Droid: name, icon and colours; only our own repository, with no way to add others; apps from our own server with a key; and the device owner receiver.

GHT Apps is a modified version of the [F-Droid client](https://gitlab.com/fdroid/fdroidclient), under the [GPL 3.0 or later](client/LICENSE). F-Droid doesn't make, endorse or support it.
