# Tidderly for Android

Android uses a Trusted Web Activity to launch the production Tidderly app at `https://tidderly-web.vercel.app/`. It shares the responsive web UI, Cloudflare Worker, D1 accounts and posts, and Mingle WebRTC signaling and audio. It needs an internet connection and a current browser that supports Trusted Web Activities. Microphone access is requested by the web app only when you start Mingle.

The application ID is `com.itzhaydar.tidderly`. The app targets Android 16 (API 36) and supports Android 8 and later.

## Install a debug APK

Install JDK 17 or 21 and Android SDK Platform 36 with Build Tools 36.0.0. Set `ANDROID_HOME` to your SDK location or create a local `local.properties` with `sdk.dir` set to that location.

From `mobile/`:

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `gradlew.bat` where the examples say `./gradlew`. The debug APK opens a secure browser tab with a toolbar until its signing certificate is explicitly linked. Leave debug certificates out of the production association.

## Build the Play Store AAB

Google Play uses an Android App Bundle (`.aab`). Create a private upload keystore once and back it up securely. You can create it in Android Studio with **Build → Generate Signed Bundle / APK → Android App Bundle → Create new**, then use the IDE to build, or configure the Gradle build using these environment variables:

- `TIDDERLY_UPLOAD_KEYSTORE` — absolute path to the keystore.
- `TIDDERLY_UPLOAD_STORE_PASSWORD` — keystore password.
- `TIDDERLY_UPLOAD_KEY_ALIAS` — upload key alias.
- `TIDDERLY_UPLOAD_KEY_PASSWORD` — key password.

Set them in your shell or CI secret store. Keep keystores and passwords out of Git. Then run:

```sh
./gradlew :app:bundleRelease
```

Upload `app/build/outputs/bundle/release/app-release.aab` to Play Console’s internal testing track. A release built without the signing variables is unsigned and cannot be uploaded. Increase `versionCode` in `app/build.gradle` for each new Play upload.

## Link the Android app to the website

Enable Play App Signing and copy the **SHA-256 fingerprint of the app signing certificate** from Play Console’s App integrity page. This is distinct from the upload certificate. From `mobile/`:

```sh
node scripts/set-app-links.mjs 'PASTE:THE:PLAY:APP:SIGNING:SHA256:FINGERPRINT:HERE'
```

Commit the updated `web/public/android-assetlinks.json` and wait for the web deployment. Verify `https://tidderly-web.vercel.app/.well-known/assetlinks.json` serves the matching package and fingerprint. The app can then launch fullscreen after the browser verifies the association. Until then, it uses the browser’s Custom Tab. If using a separate distribution signing certificate outside Play, add its fingerprint as a second argument only if you intend to trust that distribution on the same domain.

For Play Console, the public account deletion instructions are at `https://tidderly-web.vercel.app/#delete-account`. Complete the Data safety form and provide a public privacy policy for the actual app before submitting. For device testing, try account creation, recovery, deleting a test account, and a two-person Mingle call across Wi-Fi and mobile data.
