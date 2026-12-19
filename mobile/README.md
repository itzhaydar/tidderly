# Tidderly for Android

Tidderly is a native Kotlin and Jetpack Compose app for Android 8 and later. It shares accounts, profiles, communities, suggestions, posts, and replies with the website through the existing Cloudflare API. Mingle uses native WebRTC for audio and the same Cloudflare matchmaking and signaling as the web app.

## Build and install

From `mobile/`, use JDK 17 or 21 and Android SDK Platform 36.

```sh
./gradlew :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Use `gradlew.bat` on Windows. The app supports ARM64, ARMv7, and x86-64. Open the app after installation and sign in with your Tidderly account.

## Sign the homepage APK

Set the following environment variables with the distribution signing key. Keep the keystore and credentials outside the repository.

- `TIDDERLY_UPLOAD_KEYSTORE`
- `TIDDERLY_UPLOAD_STORE_PASSWORD`
- `TIDDERLY_UPLOAD_KEY_ALIAS`
- `TIDDERLY_UPLOAD_KEY_PASSWORD`

```sh
./gradlew :app:assembleRelease
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

Use the existing distribution certificate for an in-place update. Increment `versionCode`, verify the signed release on Android, then replace the repository-root `Tidderly.apk` and update the download version in `index.html`.

## Play Store

Use the Play upload key with the same environment variables and run `./gradlew :app:bundleRelease`. Upload `app/build/outputs/bundle/release/app-release.aab` through Play Console. For verified App Links, run `node scripts/set-app-links.mjs FINGERPRINT` with the Play **app signing certificate** fingerprint, then deploy the updated `web/public/android-assetlinks.json`. The public account deletion page is `https://tidderly-web.vercel.app/#delete-account`.
