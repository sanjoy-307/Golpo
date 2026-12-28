# Testing Guide — গল্পকার (Golpokar)

This document summarizes automated host tests, the 720-video production campaign, and the **remaining manual real-device checklist**.

> **Honesty Rule:** Host JVM/Robolectric tests and rendered host MP4s do **not** replace physical Android device testing.
> Current status: **`Real Device Verified = NO`**.

## 1. Quick CI Regression Suite
Run the core regression suite (executes cleanly on JDK 21 without an Android emulator):
```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.example.GolpokarAiModeRegressionTest" \
  --tests "com.example.GolpokarRegressionTest" \
  --tests "com.example.ExampleUnitTest" \
  --no-daemon
```

## 2. Other Major Test Suites in `app/src/test/java/com/example/`
- **AI Mode & Story Workflow:** `GolpokarAiModeRegressionTest`, `GolpokarAutoDirectorAcceptanceTest`, `GolpokarWorkflowMasterAuditTest`
- **Voice Identity & Audio:** `GolpokarAutoVoiceAuditTest`, `GolpokarVoiceIdentityMatrixTest`, `GolpokarVoiceRepairMatrixTest`, `GolpokarVoiceHarness200Test`
- **Motion & Video Rendering:** `GolpokarMotionValidationSuiteTest`, `GolpokarFiftyTwoVideoSuiteTest`, `GolpokarFourMinDramaQualityTest`
- **Consistency & Continuity:** `GolpokarDeepAuditPhase1And2Test`, `GolpokarDeepAuditPhase3To5Test`, `GolpokarContinuousZeroTrustTest`
- **Production-Scale 720-Video Campaign:** `GolpokarProductionScale720CampaignTest` (catalog in `Production720Catalog.kt`)
- **Robolectric UI / Activity Launch:** `MainActivityLaunchTest`, `GolpokarRobolectricTest`, `ExampleRobolectricTest`

To run the 720-video campaign locally (generates ignored MP4 outputs under `campaign_720/`):
```bash
./gradlew :app:testDebugUnitTest --tests "com.example.GolpokarProductionScale720CampaignTest" --no-daemon
```
See full breakdown and sample index in [`docs/DEMO_VIDEO_INDEX.md`](docs/DEMO_VIDEO_INDEX.md) and [`docs/demo_720_manifest.json`](docs/demo_720_manifest.json).

## 3. Verified 720-Video Campaign Results (`campaign_720/master_report.json`)
- **Total Videos:** `720` (`mp4EncodedOk = 720`, `mp4Failed = 0`)
- **`ffprobe` H.264/AAC Verified:** `83 / 83`
- **Consistency Audit Passed:** `720 / 720`
- **Codec Roundtrip Passed:** `720 / 720`
- **Motion Diff Passed:** `720 / 720`
- **Series Chains Tested:** `108` (including 10-ep, 5-ep, and 3-ep arcs)
- **Bug Hits / Unique Root Causes:** `0 / 0`
- **Real Device Verified:** `false`

## 4. Mandatory Real Android Device Checklist (Pending)
Install `golpokar-v1.0-debug.apk` on a physical Android phone (`API 24+`) and verify end-to-end:
- [ ] Cold launch → Home screen loads without crash
- [ ] In-app native **Preview** (`PreviewScreen`) plays sample/generated story offline with scrubber, play/pause, aspect ratio, captions, fullscreen
- [ ] AI Mode → Microphone permission → **Bangla Voice Command** (`SpeechRecognizer`)
- [ ] Natural-language Bangla prompt → **Firebase AI Logic** story generation (with active internet & App Check)
- [ ] Multi-character voices distinct & clear (`AudioTrack` / device TTS output)
- [ ] Character movement, props, doors/stairs, and animated vehicles render smoothly on real GPU/Canvas
- [ ] Real `MediaCodec` H.264/AAC **MP4 Export** completes, saves to gallery/storage, and plays in `ExportedMp4PlayerDialog` & system video player
- [ ] Series continuity (Episode 1 → Episode 2+) preserves characters, voices, and visual identity after app restart
- [ ] Manual Editor undo/redo, scene edits, project rename/duplicate/delete, JSON import/export
- [ ] Background/foreground lifecycle (`onStop` autosave + audio pause) and low-memory stability
