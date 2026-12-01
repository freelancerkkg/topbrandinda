# TopBrand TV — Android TV app

The player that runs on smart TVs / Android TV boxes. It shows a pairing code and QR code,
then plays the playlist assigned in TopBrand Console — images, videos, side panel and news ticker —
and keeps playing from its offline cache if the internet drops.

## 1. Set your console address

Edit `gradle.properties`:

```
TOPBRAND_SERVER_URL=https://console.yourdomain.com
```

(It can also be changed later on the TV: press **MENU** or **BACK** on the remote → Settings.)

## 2. Build the APK — pick one

**A. GitHub (no Android Studio needed)**
1. Create a new GitHub repository and push this `tv-app` folder as its root.
2. Open the repo → **Actions** → *Build TopBrand TV APK* → **Run workflow** (optionally type the console address).
3. When it finishes, download **TopBrand-TV-apk** from the run's *Artifacts*.
   Use `TopBrand-TV-1.0.0-release.apk`.

**B. Android Studio**
Open this folder → wait for Gradle sync → **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
The APK lands in `app/build/outputs/apk/`.

**C. Command line** (Android SDK + JDK 17 installed): `./gradlew assembleRelease`

### Signing for production (optional)
Without a keystore the release APK is signed with the debug key — fine for installing on your own TVs.
For a permanent key: create one with `keytool -genkey -v -keystore topbrand.jks -alias topbrand -keyalg RSA -keysize 2048 -validity 10000`,
then add GitHub secrets `TOPBRAND_KEYSTORE_BASE64` (`base64 -w0 topbrand.jks`), `TOPBRAND_KEYSTORE_PASSWORD`,
`TOPBRAND_KEY_ALIAS`, `TOPBRAND_KEY_PASSWORD`. Keep the same key forever, or TVs can't update the app.

## 3. Install on a TV

* USB: copy the APK to a pen drive → open it with a file manager on the TV.
* Or install **Downloader** (by AFTVnews) on the TV and enter the APK's link.
* Allow "install unknown apps" for that app when asked.
* For auto-start after power cuts on Android 10+: Settings → Apps → TopBrand TV → allow *Display over other apps* (if offered).

## How it works

| Screen | When |
|---|---|
| Pairing (code + QR) | First launch, or after the screen is unpaired in the console. Code refreshes every 10 min. |
| Screen paired / downloading | Right after pairing, while media downloads. |
| Player | Loops the playlist; switches to a new playlist at the end of the current item. |
| Nothing scheduled | Paired but the playlist is empty. |

Every 60 s the app checks the console for changes, sends a heartbeat (Online status), and every
2 min uploads proof-of-play records (Analytics). Media is cached in app storage; files no longer
used are deleted automatically.

Remote: **MENU / BACK** → Settings (console address, start on boot, Re-pair, Exit).

Fonts: Unbounded, DM Sans, JetBrains Mono — SIL Open Font License (see `app/src/main/assets/fonts`).
