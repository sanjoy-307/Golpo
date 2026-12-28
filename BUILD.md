# Build Guide — গল্পকার (Golpokar)

This guide covers building both **Debug** and **Release** APKs from a fresh Git checkout.

## Prerequisites
- **JDK:** 21 (Temurin / OpenJDK 21)
- **Android SDK:** `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, `build-tools;37.0.0`
- **Gradle:** Wrapper included (`gradle-9.3.1-bin.zip`) — no global install required
- **Environment Variable:** `ANDROID_SDK_ROOT` (do **not** commit `local.properties`)

## Application Identifiers
| Property | Value |
|---|---|
| `namespace` | `com.example` |
| `applicationId` | `com.aistudio.cartoonstudio.kzmpxr` |
| `app_name` | `গল্পকার` |
| `versionCode` | `1` |
| `versionName` | `1.0` |
| `minSdk` / `targetSdk` / `compileSdk` | `24` / `37` / `37` |

## 1. Prepare Environment (Fresh Checkout)
```bash
# Copy template env (Gemini AI runs via Firebase AI Logic + App Check; no GEMINI_API_KEY needed)
cp -n .env.example .env || true

# Restore public debug keystore if present (used only for Debug signing)
if [ -f debug.keystore.base64 ] && [ ! -f debug.keystore ]; then
  base64 -d debug.keystore.base64 > debug.keystore
fi

chmod +x gradlew
```

## 2. Build Debug APK
```bash
./gradlew :app:assembleDebug --no-daemon --stacktrace
```
Output:
- `app/build/outputs/apk/debug/app-debug.apk`

Stage & verify checksum + signature:
```bash
mkdir -p dist
cp app/build/outputs/apk/debug/app-debug.apk dist/golpokar-v1.0-debug.apk
(cd dist && sha256sum golpokar-v1.0-debug.apk > SHA256SUMS.txt && sha256sum -c SHA256SUMS.txt)

APKSIGNER=$(find "$ANDROID_SDK_ROOT/build-tools" -name apksigner | sort -V | tail -n 1)
"$APKSIGNER" verify --verbose dist/golpokar-v1.0-debug.apk
```

## 3. Build Release APK (Requires Upload Keystore)
> **Important:** Release APKs MUST be signed with your private upload keystore (`my-upload-key.jks`), never committed to Git.

Pass signing credentials via environment variables matching `app/build.gradle.kts` (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`, with fixed alias `upload`) — or via GitHub Actions Secrets `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`:
- Decode `KEYSTORE_BASE64` into `release-upload.jks` at build time (CI handles this automatically in `.github/workflows/release.yml`).
- Local Release build example:
  ```bash
  KEYSTORE_PATH="$(pwd)/my-upload-key.jks" \
  STORE_PASSWORD="<from-secret-manager>" \
  KEY_PASSWORD="<from-secret-manager>" \
    ./gradlew :app:assembleRelease --no-daemon --stacktrace
  ```
- Register your **Release keystore SHA-1 & SHA-256** fingerprints in **Firebase Console → Project Settings → Your Apps (`com.aistudio.cartoonstudio.kzmpxr`)** so Firebase App Check (reCAPTCHA Enterprise) and Google services validate the signed Release APK.
- `app/src/main/res/values/firebase_applet_config.xml` already provides the `recaptcha_site_key` resource referenced by `AppCheckHelper.kt`.

## 4. Firebase & Secrets Hygiene
- **Firebase Config:** `app/google-services.json` is configured for `project_id = com-aistudio-dearassista-16c31` (client package `com.aistudio.cartoonstudio.kzmpxr`).
- **Gemini / AI Mode:** Uses **Firebase AI Logic** (`Firebase.ai`) protected by **Firebase App Check** (`DebugAppCheckProviderFactory` in `DEBUG`, `RecaptchaAppCheckProviderFactory` in `RELEASE`). No raw `GEMINI_API_KEY` is required.
- **Zero Committed Secrets:** `.env`, `*.jks`, `*.keystore`, `*.p12`, `*.pem`, and `local.properties` are excluded via `.gitignore`.
- **Note on `debug.keystore.base64`:** This is the standard non-secret Android debug signing keystore used for reproducible Debug CI builds. Never store a Release keystore in the repository.

## 5. Inspect Signing Fingerprints Locally
```bash
keytool -list -v -keystore debug.keystore -alias androiddebugkey -storepass android -keypass android | grep -E "SHA1:|SHA256:"
```

## 6. Clean Build Notes
- In CI/CD, GitHub Actions runs on a fresh runner with JDK 21 and Gradle cache via `gradle/actions/setup-gradle@v4`.
- To avoid stale build state locally, avoid committing `/build`, `/app/build`, or `/dist/`.
