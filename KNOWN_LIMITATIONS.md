# Known Limitations & Blockers — গল্পকার (Golpokar)

This file tracks real, verified limitations honestly so releases are never overstated.

## 1. Google AI Studio Preview Error (`dda.omnidevicelab.google`)
- **Status:** `PREVIEW BLOCKED — EXTERNAL INFRASTRUCTURE`
- **Symptom:** `"dda.omnidevicelab.google's server IP address could not be found."`
- **Root Cause (Forensically Verified):**
  - Zero references to `omnidevicelab`, `dda.*`, `WebView`, or `loadUrl` exist anywhere in Golpokar's source code, manifest, Gradle files, or Firebase config.
  - Inside the cloud build container, `dda.omnidevicelab.google` resolves cleanly to `www3.l.google.com` on both IPv4 and IPv6.
  - Therefore, the DNS failure happens externally between the **user's browser / ISP / DNS / VPN / corporate firewall** and Google AI Studio's **OmniDeviceLab** streaming Android emulator host — it cannot be fixed by modifying Android app code.
- **App Impact:** None on the APK itself. Golpokar's own `PreviewScreen` is 100% native Jetpack Compose (`CartoonPreviewSurface`) and works offline on a real Android device.
- **Workarounds for User:**
  1. Download and install `golpokar-v1.0-debug.apk` directly on an Android phone (recommended).
  2. Switch browser DNS (e.g., `8.8.8.8` / `1.1.1.1`), disable VPN/ad-blocker blocking `*.omnidevicelab.google`, or try an incognito window / different network for AI Studio's browser preview.

## 2. Physical Android Device Verification Pending
- **Status:** `Real Device Verified = NO`
- The cloud build environment has no KVM (`/dev/kvm` absent) and no attached Android device (`adb`).
- While 720 host-rendered MP4s and unit/regression suites pass, real-device verification of microphone `SpeechRecognizer`, Firebase AI Logic network/App Check handshake, device TTS voice timbre, hardware `MediaCodec` H.264/AAC export, and frame pacing on real phones is still required.

## 3. Release Signing & Production App Check Setup
- Only the **Debug APK** is currently built and verified.
- Shipping a **Release APK / AAB** requires:
  1. An upload keystore (`my-upload-key.jks`, alias `upload`) stored in **GitHub Actions Secrets** (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) — never in Git.
  2. Registering the Release keystore's **SHA-1** and **SHA-256** fingerprints in **Firebase Console → Project Settings**.
- `app/src/main/res/values/firebase_applet_config.xml` already defines `recaptcha_site_key` for `RecaptchaAppCheckProviderFactory` in `RELEASE` builds; verify the site key's package/domain configuration in Google Cloud Console before Play release.

## 4. `google-services.json` Extra Template Client Entry
- `app/google-services.json` belongs to project `com-aistudio-dearassista-16c31` and correctly includes `com.aistudio.cartoonstudio.kzmpxr`.
- It also contains a leftover secondary client entry (`com.aistudio.dearassistant.kxrmvp`) from the workspace template. It does not break `com.aistudio.cartoonstudio.kzmpxr` Debug builds, but should be reviewed/cleaned in Firebase Console if distributing commercially.

## 5. GitHub Repository Connection & Cloud CI Runs
- This AI Studio workspace snapshot is not initialized as a live Git remote; use the AI Studio **GitHub** action button to connect/push to your repository.
- GitHub Actions workflow YAMLs are validated locally, and a fresh-checkout local smoke build/test is executed — actual cloud workflow runs trigger once pushed to GitHub.

## 6. Generated 720 Demo Videos Excluded from Git
- The raw MP4 outputs across local campaigns (~480 MiB total; `campaign_720/` is ~45 MiB) are intentionally excluded via `.gitignore` to keep the repository lightweight.
- Full metadata is preserved in `docs/demo_720_manifest.json` and `docs/DEMO_VIDEO_INDEX.md`.
