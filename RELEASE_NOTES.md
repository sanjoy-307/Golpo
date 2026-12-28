# Release Notes — Golpokar v1.0 (Debug Candidate)

- **Version:** `1.0` (`versionCode = 1`, `versionName = 1.0`)
- **Package (`applicationId`):** `com.aistudio.cartoonstudio.kzmpxr`
- **Build Type:** **Debug APK** (Play Store Release-signed নয়)
- **Verified APK:** `golpokar-v1.0-debug.apk`
- **Size:** `26,705,959 bytes` (`25.47 MiB`)
- **SHA-256:** `4efa613f981d2e55a9461210d71756736f4602f5f8dfaebae77b9dccc5076102`
- **Signature:** Verified (`APK Signature Scheme v2 = true`, 1 signer, Android Debug keystore)
- **Timestamp (UTC):** `2026-12-28T15:51:55Z`
- **Real Device Verified:** `NO`

## Highlights & Fixes Included in v1.0
- **14 Animated Vehicles & Vertical Locomotion:** Added `ExtendedVehicleRenderer` supporting motorcycle, bus, truck, train, launch/steamer, ship, speedboat, airplane, and helicopter alongside existing bicycle, rickshaw, CNG, car, and boat, plus stairs up/down animations.
- **Bangla Story & Character Extraction Hardening:** Improved Bangla NFC/NFD normalization and multi-character parsing (`StoryWorkflowEngine`), plus accurate location disambiguation (`কক্সবাজার ≠ বাজার`, `চট্টগ্রাম ≠ গ্রাম`).
- **Indoor/Weather & Scene Continuity Fixes:** Unified `indoorLocationIds` (including `kitchen`, `library`, `shop_in`), automatic indoor weather clearing, `rainStopped` reset, shared door/board/stairs deduplication, and bystander suppression in vehicle scenes.
- **Distinct Multi-Character Voices & Series Continuity:** Avoided voice profile collisions across episodes (Ep2+ pitch separation & sentinel handling).
- **CI Regression Fix:** Updated `GolpokarRegressionTest` location stress test assertion to dynamically verify every entry in `Catalogs.locations` (`>= 30`), preventing false CI failures when new locations are added.
- **720-Video Host Validation Campaign:** `720/720` MP4s encoded, `83/83` `ffprobe` H.264/AAC checked, `720/720` audit/roundtrip/motion passed, `108` series chains verified, `0` remaining root causes (`docs/DEMO_VIDEO_INDEX.md`).
- **GitHub & CI/CD Readiness:** Added `BUILD.md`, `TESTING.md`, `ARCHITECTURE.md`, `KNOWN_LIMITATIONS.md`, updated `.gitignore`, lightweight 720-video manifest (`docs/demo_720_manifest.json`), and upgraded GitHub Actions workflows (`build-apk.yml`, `test-and-lint.yml`, `release.yml`).

## Important Notes / Known Blockers
- **AI Studio Preview Error:** `"dda.omnidevicelab.google's server IP address could not be found"` is an external DNS/network issue in AI Studio's streaming emulator proxy — not an app bug. Golpokar's native `PreviewScreen` works offline on device.
- **Release Signing:** Requires `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` secrets (`keyAlias = "upload"`) plus Firebase Console SHA-1/SHA-256 registration.
- **Real Device Verification:** Still pending on a physical Android phone (`API 24+`).
