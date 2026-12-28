# Architecture — গল্পকার (Golpokar)

Golpokar is a Kotlin + Jetpack Compose Android cartoon studio built around MVVM, Room local storage, Firebase AI Logic, and a deterministic procedural rendering & audio-video export pipeline.

## High-Level Flow
```text
User Prompt / Bangla Voice Command
        │
        ▼
AiOrchestrator / FirebaseAiStoryProvider (Firebase AI Logic + App Check)
        │
        ▼
StoryWorkflowEngine ──► AiStoryDirector ──► AuthoritativeTimelineEngine
        │                      │                       │
        │              StoryConsistencyEngine   VoiceProfileEngine
        ▼                      ▼                       ▼
  Room (AppDatabase)   CartoonCanvasRenderer   ChunkedAudioMixer / AudioEngine
                               │                       │
                    ExtendedVehicleRenderer    SynthSfxPlayer + TTS/Voice
                    CharacterMotionAndPropRenderer
                    AdvancedStoryRenderer / CinematicVfxRenderer
                               │                       │
                               └──────────┬────────────┘
                                          ▼
                          PreviewScreen (Native Compose Canvas)
                                          &
                           Mp4VideoExporter (H.264 / AAC MP4)
```

## Module Breakdown (`app/src/main/java/com/example/`)
### App Entry & Security
- `GolpokarApplication.kt` — Application class
- `MainActivity.kt` — Edge-to-edge host, `NavHost` (`home`, `ai_mode`, `review`, `manual_editor`, `preview`, `export`), file pickers (`OpenDocument`, `PickVisualMedia`), `VoiceCommandDialog` FAB, calls `configureAppCheck()` before UI/ViewModels
- `AppCheckHelper.kt` — `FirebaseBootstrap` + `configureAppCheck()` (`DebugAppCheckProviderFactory` for `DEBUG`, `RecaptchaAppCheckProviderFactory` for `RELEASE`)

### UI Layer (`ui/`)
- `screens/HomeScreen.kt` — Project library, history, settings, quick actions
- `screens/AiModeScreen.kt` — Natural-language & reference-assisted story creation
- `screens/ReviewScreen.kt` — Story, character, scene, and quality audit review
- `screens/ManualEditorScreen.kt` — Scene/dialogue/prop/camera editing with undo/redo
- `screens/PreviewScreen.kt` — **100% native Jetpack Compose stage preview** (no `WebView`, no external preview server) with scrubber, play/pause, aspect toggle, captions, fullscreen
- `screens/ExportScreen.kt` — Quality/aspect selection, MP4/thumbnail/text export, YouTube metadata helper
- `components/` — `CartoonPreviewSurface`, `VoiceCommandDialog`, `ExportedMp4PlayerDialog`, `StudioComponents`
- `theme/` — Material 3 colors, typography, and theme

### State & Persistence (`viewmodel/`, `data/`, `domain/`)
- `viewmodel/StudioViewModel.kt` — Coordinates AI workflow, playback clock, audio session, Room persistence, undo/redo, exports
- `data/AppDatabase.kt`, `StudioRepository.kt`, `ProjectCodec.kt`, `ScriptParser.kt` — Local persistence and JSON serialization
- `domain/Models.kt`, `Catalogs.kt` — Shared project/character/scene models, unified `indoorLocationIds`, location/style/action catalogs

### AI & Story Direction (`ai/`, `engine/`)
- `ai/AiOrchestrator.kt`, `FirebaseAiStoryProvider.kt`, `Providers.kt` — Structured story generation via Firebase AI Logic
- `engine/StoryWorkflowEngine.kt` — End-to-end orchestration, Bangla NFC/NFD normalization, multi-character extraction
- `engine/AiStoryDirector.kt` — Scene staging, weather/indoor rules, Episode 2+ continuity, voice collision avoidance, group spacing
- `engine/AuthoritativeTimelineEngine.kt` — Canonical timing, action & vehicle intent detection (`14` animated vehicles + stairs up/down), location disambiguation
- `engine/StoryConsistencyEngine.kt` & `QualityCheckEngine.kt` — Consistency auditing & automated repair rules
- `engine/VoiceCommandEngine.kt` & `VoiceProfileEngine.kt` — Bangla voice command parsing & distinct character voice profiles

### Rendering & Media Export (`engine/`)
- `CartoonCanvasRenderer.kt`, `AdvancedStoryRenderer.kt`, `CharacterMotionAndPropRenderer.kt`, `CinematicVfxRenderer.kt`, `Scene3DRenderer.kt`, `EglSurfaceRenderer.kt`
- `ExtendedVehicleRenderer.kt` — Dedicated renderer for animated vehicles (bicycle, rickshaw, CNG, car, boat, motorcycle, bus, truck, train, launch/steamer, ship, speedboat, airplane, helicopter)
- `AudioEngine.kt`, `AudioMixRenderer.kt`, `ChunkedAudioMixer.kt`, `AudioSessionManager.kt`, `AudioWaveformEngine.kt`, `AcousticBargeInMonitor.kt`
- `Mp4VideoExporter.kt` — Hardware/platform `MediaCodec` H.264/AAC MP4 muxing

## Preview Architecture Note
Golpokar's **in-app** `PreviewScreen` renders frames locally using `CartoonPreviewSurface` (Android `Canvas` in Compose). It does **not** use `WebView` or depend on `dda.omnidevicelab.google`. Any error mentioning `dda.omnidevicelab.google` comes from Google AI Studio's external Streaming Android Emulator proxy, not from this app.
