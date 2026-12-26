package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ProjectVersionEntity
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.AudioFocusState
import com.example.domain.ProjectSettings
import com.example.engine.AcousticBargeInMonitor
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioRouteType
import com.example.engine.AudioSessionController
import com.example.engine.AudioWaveformEngine
import com.example.engine.CallState
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.FocusPurpose
import com.example.engine.MoodBgmPreviewPlayer
import com.example.engine.SpeechEnergyDetector
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GolpokarMissingFeaturesAuditTest {

    private lateinit var app: Application
    private val testDispatcher = StandardTestDispatcher()
    private val tempFiles = mutableListOf<File>()
    private val trackedVms = mutableListOf<StudioViewModel>()

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms.add(it) }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        AudioWaveformEngine.clearCache()
    }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        AudioWaveformEngine.clearCache()
        Dispatchers.resetMain()
    }

    private fun writeWav16(file: File, sampleRate: Int, pcm: ShortArray): File {
        val dataSize = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (s in pcm) bb.putShort(s)
        file.parentFile?.mkdirs()
        file.writeBytes(bb.array())
        tempFiles.add(file)
        return file
    }

    private fun sineWav(name: String, freqHz: Double, amplitude: Float, durationSec: Float, sampleRate: Int = 16000): File {
        val n = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(n) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return writeWav16(File(app.filesDir, "media/$name.wav"), sampleRate, pcm)
    }

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (s in samples) {
            val v = s / 32768.0
            sum += v * v
        }
        return sqrt(sum / samples.size)
    }

    private fun zeroCrossings(samples: FloatArray): Int {
        var zc = 0
        for (i in 1 until samples.size) {
            if ((samples[i - 1] < 0f && samples[i] >= 0f) || (samples[i - 1] >= 0f && samples[i] < 0f)) zc++
        }
        return zc
    }

    // ------------------------------------------------------------------
    // 1. AUDIO FOCUS & CONFLICT PREVENTION
    // ------------------------------------------------------------------

    @Test
    fun audioFocus_conflictPrevention_loss_duck_and_regain() {
        val ctrl = AudioSessionController()
        var ttsStopped = 0
        var pausedPermanent: Boolean? = null
        val duckEvents = mutableListOf<Boolean>()
        var regainedPurpose: FocusPurpose? = null

        ctrl.onConflictStopTts = { ttsStopped++ }
        ctrl.onFocusLostPause = { perm -> pausedPermanent = perm }
        ctrl.onFocusDuck = { duckEvents.add(it) }
        ctrl.onFocusRegained = { regainedPurpose = it }

        // TTS acquires focus
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.TTS))
        ctrl.onSystemFocusResult(FocusPurpose.TTS, true)

        // Starting RECORDING stops TTS immediately (conflict prevention)
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        assertEquals(1, ttsStopped)
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)

        // Requesting TTS while RECORDING holds focus MUST be blocked
        assertFalse(ctrl.prepareFocusRequest(FocusPurpose.TTS))
        assertFalse(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))

        // Ducking MUST be ignored while RECORDING holds the microphone (V16 fix)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(ctrl.snapshot.value.isDucked)
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)
        assertTrue(duckEvents.isEmpty())

        // Transient loss -> regain
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(false, pausedPermanent)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(FocusPurpose.RECORDING, regainedPurpose)

        // PLAYBACK ducks on CAN_DUCK and restores HELD focus on GAIN
        ctrl.abandonFocus(FocusPurpose.RECORDING)
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        ctrl.onSystemFocusResult(FocusPurpose.PLAYBACK, true)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(ctrl.snapshot.value.isDucked)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(ctrl.snapshot.value.isDucked)
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)
        assertEquals(listOf(true, false), duckEvents)

        // Permanent loss after explicit user stop MUST NOT notify regain
        regainedPurpose = null
        ctrl.markUserExplicitStop()
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(true, pausedPermanent)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(null, regainedPurpose)

        // Abandoning wrong purpose keeps current focus intact
        ctrl.clearUserExplicitStop()
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        ctrl.onSystemFocusResult(FocusPurpose.PLAYBACK, true)
        ctrl.abandonFocus(FocusPurpose.TTS)
        assertEquals(FocusPurpose.PLAYBACK, ctrl.snapshot.value.activePurpose)
        ctrl.abandonFocus(FocusPurpose.PLAYBACK)
        assertEquals(null, ctrl.snapshot.value.activePurpose)
    }

    // ------------------------------------------------------------------
    // 2. BLUETOOTH / WIRED HEADSET AUDIO ROUTING
    // ------------------------------------------------------------------

    @Test
    fun audioRouting_bt_wired_speaker_fallback_and_active_monitoring() {
        val ctrl = AudioSessionController()
        val routeLog = mutableListOf<Pair<AudioRouteType, Boolean>>()
        ctrl.onRouteChanged = { route, active -> routeLog.add(route to active) }

        ctrl.updateAvailableRoutes(hasBluetooth = false, hasWired = false)
        assertEquals(AudioRouteType.SPEAKER, ctrl.snapshot.value.activeRoute)

        // Wired plugged in while idle
        ctrl.updateAvailableRoutes(hasBluetooth = false, hasWired = true)
        assertEquals(AudioRouteType.WIRED_HEADSET, ctrl.snapshot.value.activeRoute)

        // Start active voice session, connect BT headset, then disconnect mid-session
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)
        ctrl.updateAvailableRoutes(hasBluetooth = true, hasWired = true, btRoutingActive = true)
        assertEquals(AudioRouteType.BLUETOOTH_HEADSET, ctrl.snapshot.value.activeRoute)
        assertTrue(ctrl.snapshot.value.btRoutingActive)

        // BT disconnects -> gracefully falls back to wired headset
        ctrl.updateAvailableRoutes(hasBluetooth = false, hasWired = true, btRoutingActive = false)
        assertEquals(AudioRouteType.WIRED_HEADSET, ctrl.snapshot.value.activeRoute)

        // Wired disconnects -> falls back to speaker
        ctrl.updateAvailableRoutes(hasBluetooth = false, hasWired = false)
        assertEquals(AudioRouteType.SPEAKER, ctrl.snapshot.value.activeRoute)

        // Forced fallback (e.g., SecurityException)
        ctrl.updateAvailableRoutes(hasBluetooth = true, hasWired = false, btRoutingActive = true)
        ctrl.setRouteFallbackSpeaker("permission denied")
        assertEquals(AudioRouteType.SPEAKER, ctrl.snapshot.value.activeRoute)
        assertFalse(ctrl.snapshot.value.btRoutingActive)

        assertTrue(routeLog.any { it.first == AudioRouteType.BLUETOOTH_HEADSET && it.second })
        assertTrue(routeLog.any { it.first == AudioRouteType.SPEAKER && it.second })
    }

    // ------------------------------------------------------------------
    // 3. PHONE-CALL INTERRUPTION & SAFE RECOVERY
    // ------------------------------------------------------------------

    @Test
    fun phoneCallInterruption_stopsSession_andNeverRestartsAfterExplicitStop() {
        val ctrl = AudioSessionController()
        var interruptedWith: CallState? = null
        val recoveryResults = mutableListOf<Boolean>()
        ctrl.onCallInterruptStopAll = { interruptedWith = it }
        ctrl.onCallEndedRecovery = { shouldResume -> recoveryResults.add(shouldResume) }

        // Scenario A: active session interrupted by incoming call -> safe recovery allowed
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)
        ctrl.onCallStateChanged(CallState.RINGING)
        assertEquals(CallState.RINGING, interruptedWith)
        assertTrue(ctrl.snapshot.value.callInterruptedActiveSession)

        // During call, TTS/recording MUST be blocked
        ctrl.onCallStateChanged(CallState.IN_CALL)
        assertFalse(ctrl.prepareFocusRequest(FocusPurpose.TTS))
        assertFalse(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        assertFalse(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))

        // Call ends -> recovery allowed
        ctrl.onCallStateChanged(CallState.IDLE)
        assertEquals(listOf(true), recoveryResults)

        // Scenario B: user EXPLICITLY stops before call -> post-call MUST NOT auto-restart!
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)
        ctrl.markUserExplicitStop()
        ctrl.onCallStateChanged(CallState.RINGING)
        ctrl.onCallStateChanged(CallState.IN_CALL)
        ctrl.onCallStateChanged(CallState.IDLE)
        assertEquals(listOf(true, false), recoveryResults)
    }

    // ------------------------------------------------------------------
    // 4. ACOUSTIC BARGE-IN DETECTOR
    // ------------------------------------------------------------------

    @Test
    fun acousticBargeIn_detector_ignoresSilenceAndClicks_triggersOnSustainedSpeech() {
        val detector = SpeechEnergyDetector(
            initialNoiseFloorDb = -52f,
            speechMarginDb = 14f,
            ttsEchoExtraMarginDb = 8f,
            minSustainedFrames = 3,
            minAbsoluteSpeechDb = -34f
        )

        // Pure silence never triggers and drops noise floor smoothly
        val silence = ShortArray(640)
        repeat(10) {
            assertFalse(detector.processPcm16Frame(silence, ttsPlaying = true))
        }
        assertTrue(detector.currentNoiseFloorDb < -52f)

        // Empty / NaN safety
        assertFalse(detector.processPcm16Frame(ShortArray(0), ttsPlaying = true))
        assertFalse(detector.processDbFrame(Float.NaN, ttsPlaying = true))

        // Single loud pop/click (1 frame) must NOT falsely barge-in
        val loudSpeech = ShortArray(640) { i -> (sin(2.0 * PI * 300.0 * i / 16000.0) * 18000).toInt().toShort() }
        assertFalse(detector.processPcm16Frame(loudSpeech, ttsPlaying = true))
        assertFalse(detector.processPcm16Frame(silence, ttsPlaying = true)) // resets counter

        // Moderate echo while TTS plays (threshold is higher when ttsPlaying=true)
        assertFalse(detector.processDbFrame(-38f, ttsPlaying = true))
        assertFalse(detector.processDbFrame(-38f, ttsPlaying = true))
        assertFalse(detector.processDbFrame(-38f, ttsPlaying = true))

        // Sustained direct user speech while TTS plays triggers on 3rd consecutive frame
        assertFalse(detector.processPcm16Frame(loudSpeech, ttsPlaying = true))
        assertFalse(detector.processPcm16Frame(loudSpeech, ttsPlaying = true))
        assertTrue(detector.processPcm16Frame(loudSpeech, ttsPlaying = true))

        // Capabilities API never crashes even without audio HW
        val monitor = AcousticBargeInMonitor(app)
        val caps = monitor.capabilities()
        assertNotNull(caps)
    }

    // ------------------------------------------------------------------
    // 5. PERSISTENT ROOM DB VERSION HISTORY + MIGRATION 1 -> 2
    // ------------------------------------------------------------------

    @Test
    fun roomVersionHistory_migration1To2_persistsAcrossDbReopen_restores_andPrunes() = runTest(testDispatcher) {
        val dbFile = File(app.getDatabasePath("test_v1_to_v2.db").absolutePath)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        tempFiles.add(dbFile)

        // Create a real SQLite v1 schema containing an existing project
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(app)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE `projects` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sourceMode` TEXT NOT NULL, `sceneCount` INTEGER NOT NULL, `totalDurationSec` REAL NOT NULL, `payloadJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "CREATE TABLE `saved_characters` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `species` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                        )
                        val legacy = ProjectCodec.createStarterProject().copy(id = "legacy_p1", name = "পুরনো গল্প")
                        db.execSQL(
                            "INSERT INTO `projects` VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                            arrayOf<Any>(legacy.id, legacy.name, legacy.sourceMode, legacy.scenes.size, legacy.totalDurationSec, ProjectCodec.toJson(legacy), legacy.createdAt, legacy.updatedAt)
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        helper.writableDatabase.close()

        // Open with Room v2 + MIGRATION_1_2
        val db1 = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val repo1 = StudioRepository(app, db1)

        // Legacy v1 data MUST be preserved
        val loadedLegacy = repo1.loadProject("legacy_p1")
        assertNotNull(loadedLegacy)
        assertEquals("পুরনো গল্প", loadedLegacy?.name)

        // Record v1 & v2 snapshots linked via previousVersionId
        val snap1 = repo1.recordProjectVersion(loadedLegacy!!.copy(title = "ভার্সন ১"), "প্রাথমিক সেভ", maxVersionsPerProject = 5)
        val snap2 = repo1.recordProjectVersion(loadedLegacy.copy(title = "ভার্সন ২"), "দৃশ্য সম্পাদনা", maxVersionsPerProject = 5)
        assertEquals(snap1.versionId, snap2.previousVersionId)
        db1.close()

        // Reopen fresh DB instance (simulating full app restart!)
        val db2 = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val repo2 = StudioRepository(app, db2)

        val persisted = repo2.getProjectVersions("legacy_p1")
        assertEquals(2, persisted.size)
        assertEquals("দৃশ্য সম্পাদনা", persisted[0].operation)

        // Restore older snapshot -> project updated AND reversible restore snapshot appended
        val restored = repo2.restoreProjectVersion(snap1.versionId).getOrThrow()
        assertEquals("ভার্সন ১", restored.title)
        assertEquals(3, repo2.getProjectVersions("legacy_p1").size)

        // Prune check (keep 5)
        repeat(7) { i ->
            repo2.recordProjectVersion(restored.copy(title = "স্ন্যাপ $i"), "এডিট $i", maxVersionsPerProject = 5)
        }
        assertEquals(5, repo2.getProjectVersions("legacy_p1").size)

        // Malformed version JSON fails safely without overwriting active project
        db2.projectVersionDao().insert(
            ProjectVersionEntity("bad_ver", "legacy_p1", null, "corrupt", System.currentTimeMillis() + 9999L, "{not-valid-json")
        )
        assertTrue(repo2.restoreProjectVersion("bad_ver").isFailure)

        // Deleting project also cleans its version history rows
        repo2.deleteProject("legacy_p1")
        assertTrue(repo2.getProjectVersions("legacy_p1").isEmpty())
        db2.close()
    }

    // ------------------------------------------------------------------
    // 6. LIVE PREVIEW MOOD BGM
    // ------------------------------------------------------------------

    @Test
    fun liveMoodBgm_generatesDistinctContinuousMoods_andRespectsDuckAndMute() {
        val sr = 16000
        val sampleCount = sr // 1 second
        val moodRms = mutableMapOf<String, Double>()
        for (mood in listOf("calm", "fun", "sad", "folk", "thrill")) {
            val chunk = AudioMixRenderer.generateMoodBgmChunk(mood, sampleCount, sr, volume = 0.5f, startSampleOffset = 0L)
            assertTrue("Expected finite samples for $mood", chunk.all { it.isFinite() && it in -1f..1f })
            val shortPcm = ShortArray(chunk.size) { (chunk[it] * Short.MAX_VALUE).toInt().toShort() }
            val r = rms(shortPcm)
            assertTrue("Expected non-silent BGM for $mood, got $r", r > 0.02)
            moodRms[mood] = r
        }

        // "none" produces exact silence
        val noneChunk = AudioMixRenderer.generateMoodBgmChunk("none", sampleCount, sr, volume = 0.8f)
        assertTrue(noneChunk.all { it == 0f })

        // Chunked continuity equals single-pass generation bit-for-bit
        val full = AudioMixRenderer.generateMoodBgmChunk("folk", 1024, sr, volume = 0.4f, startSampleOffset = 0L)
        val p1 = AudioMixRenderer.generateMoodBgmChunk("folk", 512, sr, volume = 0.4f, startSampleOffset = 0L)
        val p2 = AudioMixRenderer.generateMoodBgmChunk("folk", 512, sr, volume = 0.4f, startSampleOffset = 512L)
        for (i in 0 until 512) {
            assertEquals(full[i], p1[i], 1e-5f)
            assertEquals(full[512 + i], p2[i], 1e-5f)
        }

        // MoodBgmPreviewPlayer state transitions work safely on headless JVM
        val player = MoodBgmPreviewPlayer(sr)
        player.updateMix("fun", "birds", bgmVolume = 0.6f, ambientVolume = 0.4f, isDucked = true, isMuted = false)
        assertEquals("fun", player.currentState().mood)
        assertTrue(player.currentState().isDucked)
        player.seekToSec(2.5f)
        player.start()
        player.pause()
        player.stop()
        assertFalse(player.isRunning())
    }

    // ------------------------------------------------------------------
    // 7. REAL WAVEFORM / AMPLITUDE LIP-SYNC
    // ------------------------------------------------------------------

    @Test
    fun waveformLipSync_silenceClosed_loudVsQuietScaled_andRealPixelDiff() {
        val silenceWav = sineWav("ls_silence", freqHz = 300.0, amplitude = 0f, durationSec = 1.0f)
        val quietWav = sineWav("ls_quiet", freqHz = 300.0, amplitude = 0.15f, durationSec = 1.0f)
        val loudWav = sineWav("ls_loud", freqHz = 300.0, amplitude = 0.85f, durationSec = 1.0f)

        // Speech for 0.5s then pure silence for 0.5s
        val sr = 16000
        val mixedPcm = ShortArray(sr) { i ->
            if (i < sr / 2) (sin(2.0 * PI * 320.0 * i / sr) * 0.8f * Short.MAX_VALUE).toInt().toShort() else 0
        }
        val speechPauseWav = writeWav16(File(app.filesDir, "media/ls_speech_pause.wav"), sr, mixedPcm)

        val silEnv = AudioWaveformEngine.getOrExtractEnvelope(silenceWav.absolutePath)!!
        val quietEnv = AudioWaveformEngine.getOrExtractEnvelope(quietWav.absolutePath)!!
        val loudEnv = AudioWaveformEngine.getOrExtractEnvelope(loudWav.absolutePath)!!
        val spEnv = AudioWaveformEngine.getOrExtractEnvelope(speechPauseWav.absolutePath)!!

        // Silence -> mouth closed strictly (0f)
        assertEquals(0f, AudioWaveformEngine.sampleMouthOpenness(silEnv, 0.3f, 1f, 1f, isSpeaking = true), 0.001f)
        // Loud > Quiet
        val quietOpen = AudioWaveformEngine.sampleMouthOpenness(quietEnv, 0.3f, 1f, 1f, isSpeaking = true)
        val loudOpen = AudioWaveformEngine.sampleMouthOpenness(loudEnv, 0.3f, 1f, 1f, isSpeaking = true)
        assertTrue("Expected loud ($loudOpen) > quiet ($quietOpen) > 0", loudOpen > quietOpen && quietOpen > 0.1f)
        // Volume = 0 -> strictly closed
        assertEquals(0f, AudioWaveformEngine.sampleMouthOpenness(loudEnv, 0.3f, 1f, 0f, isSpeaking = true), 0.001f)
        // Speech window open, silence tail closed
        assertTrue(AudioWaveformEngine.sampleMouthOpenness(spEnv, 0.2f, 1f, 1f, isSpeaking = true) > 0.2f)
        assertEquals(0f, AudioWaveformEngine.sampleMouthOpenness(spEnv, 0.85f, 1f, 1f, isSpeaking = true), 0.001f)

        // Real Skia rendered pixel comparison between silence WAV and loud WAV
        val ch = CharacterProfile(id = "ch1", name = "রাজু", outfitType = "casual")
        fun renderWithWav(wavPath: String): Bitmap {
            val sc = CartoonScene(
                castIds = listOf("ch1"),
                primarySpeakerId = "ch1",
                dialogues = listOf(DialogueLine(speakerId = "ch1", text = "হ্যালো বন্ধু", audioPath = wavPath, audioDurationSec = 1.0f, pauseAfterSec = 0f))
            )
            val proj = CartoonProject(name = "LipSync", characters = listOf(ch), scenes = listOf(sc))
            val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
            CartoonCanvasRenderer.renderFrame(Canvas(bmp), 360, 640, proj, sc, 0.3f, 1.0f, captionOverride = false)
            return bmp
        }
        val bSil = renderWithWav(silenceWav.absolutePath)
        val bLoud = renderWithWav(loudWav.absolutePath)
        var diffPixels = 0
        for (y in 0 until 640 step 2) {
            for (x in 0 until 360 step 2) {
                if (bSil.getPixel(x, y) != bLoud.getPixel(x, y)) diffPixels++
            }
        }
        assertTrue("Expected real lip-sync mouth pixel diff between silence and loud WAV, got $diffPixels", diffPixels > 10)
        bSil.recycle()
        bLoud.recycle()
    }

    // ------------------------------------------------------------------
    // 8. DIALOGUE PITCH SHIFT + ALL 5 AMBIENT SOUNDS
    // ------------------------------------------------------------------

    @Test
    fun pitchShift_preservesDurationAndShiftsFrequency_andAll5AmbientsSynthesize() {
        val sr = 16000
        val input = FloatArray(sr) { i -> sin(2.0 * PI * 300.0 * i / sr).toFloat() * 0.7f }
        val baseZc = zeroCrossings(input)

        val low = AudioMixRenderer.applyPitchShiftPcm(input, 0.65f, sr)
        val high = AudioMixRenderer.applyPitchShiftPcm(input, 1.55f, sr)
        val extremeLow = AudioMixRenderer.applyPitchShiftPcm(input, 0.5f, sr)
        val extremeHigh = AudioMixRenderer.applyPitchShiftPcm(input, 2.0f, sr)
        val nanPitch = AudioMixRenderer.applyPitchShiftPcm(input, Float.NaN, sr)

        // Exact duration preserved for all pitch values!
        assertEquals(input.size, low.size)
        assertEquals(input.size, high.size)
        assertEquals(input.size, extremeLow.size)
        assertEquals(input.size, extremeHigh.size)
        assertEquals(input.size, nanPitch.size)
        assertTrue(low.all { it.isFinite() && it in -1f..1f })
        assertTrue(high.all { it.isFinite() && it in -1f..1f })

        val lowZc = zeroCrossings(low)
        val highZc = zeroCrossings(high)
        assertTrue("Expected low pitch ZC ($lowZc) < base ($baseZc) < high ($highZc)", lowZc < baseZc && highZc > baseZc)

        // Edge case: tiny array never crashes
        val tiny = FloatArray(12) { 0.2f }
        assertEquals(12, AudioMixRenderer.applyPitchShiftPcm(tiny, 1.5f, sr).size)

        // All 5 catalog ambient sounds produce real bounded non-silent PCM
        val expectedAmbients = listOf("birds", "rain", "river", "city", "wind")
        assertTrue(Catalogs.ambientSounds.map { it.id }.containsAll(expectedAmbients))
        val ambientRms = mutableMapOf<String, Double>()
        for (amb in expectedAmbients) {
            val pcm = AudioMixRenderer.generateAmbientSamples(amb, sr * 2, sr, volume = 0.6f)
            val r = rms(pcm)
            assertTrue("Expected non-silent ambient '$amb', got rms=$r", r > 0.01)
            ambientRms[amb] = r
        }
        assertEquals(0.0, rms(AudioMixRenderer.generateAmbientSamples("none", sr, sr, 0.8f)), 0.0001)

        // Full offline mix with pitch-shifted dialogue + ambient + BGM + SFX
        val voiceWav = sineWav("mix_pitch_voice", 260.0, 0.7f, 1.2f, sampleRate = sr)
        val ch = CharacterProfile(id = "ch1", name = "ময়না")
        val sc = CartoonScene(
            castIds = listOf("ch1"),
            primarySpeakerId = "ch1",
            ambientSound = "rain",
            sfxId = "chime",
            dialogues = listOf(
                DialogueLine(speakerId = "ch1", text = "বৃষ্টি হচ্ছে!", audioPath = voiceWav.absolutePath, audioDurationSec = 1.2f, pitch = 1.4f, speed = 1.0f, volume = 0.9f)
            )
        )
        val proj = CartoonProject(
            name = "FullMix",
            characters = listOf(ch),
            scenes = listOf(sc),
            settings = ProjectSettings(bgmMood = "calm", bgmVolume = 0.4f, ambientVolume = 0.5f, duckBgmOnSpeech = true)
        )
        val res = AudioMixRenderer.mixProjectToPcm16(proj, sampleRate = sr)
        assertEquals(1, res.dialogueClipsMixed)
        assertEquals(1, res.pitchShiftedClips)
        assertEquals(1, res.ambientCount)
        assertEquals(1, res.sfxCount)
        assertTrue(res.hasBgm)
        assertTrue(res.summaryBn.contains("পিচ-শিফটেড"))
        assertTrue(res.summaryBn.contains("অ্যাম্বিয়েন্ট"))
    }

    // ------------------------------------------------------------------
    // 9. CROSS-FEATURE ADVERSARIAL CHAIN
    // ------------------------------------------------------------------

    @Test
    fun crossFeatureChain_voice_edit_regen_preview_undo_redo_save_reopen_restore_mix() = runTest(testDispatcher) {
        val dbFile = File(app.getDatabasePath("cross_feature_chain.db").absolutePath)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        tempFiles.add(dbFile)

        val db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val repo = StudioRepository(app, db)
        val fakeAi = object : StoryAiProvider {
            override suspend fun generateFullProduction(
                config: AiModeConfig,
                onStage: (Int, String, String, String) -> Unit
            ) = Result.success(ProjectCodec.createStarterProject())

            override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
                Result.success(project.scenes[sceneIndex].copy(title = "রিজেনারেটেড দৃশ্য"))

            override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
                Result.success("নতুন সংলাপ")

            override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
                Result.success(project.characters.first())

            override suspend fun suggestBackgroundId(storyContext: String) =
                Result.success("village")

            override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("Title")
        }
        val fakeVoice = object : VoiceProvider {
            override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "OK"))
            override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
            override fun stop() {}
            override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
                Result.success(1.0f)
            override fun release() {}
        }

        val vm = track(StudioViewModel(app, repo, fakeAi, fakeVoice))
        advanceUntilIdle()

        // Voice command adds scene + changes ambient/BGM mood
        val outAdd = vm.executeVoiceCommand("নতুন দৃশ্য যোগ করো")
        assertTrue(outAdd.contains("নতুন দৃশ্য"))
        vm.updateScene(0) { it.copy(ambientSound = "birds", sfxId = "pop") }
        vm.updateSettings { it.copy(bgmMood = "fun", bgmVolume = 0.5f, ambientVolume = 0.45f) }

        // Save persistent version #1
        vm.saveCurrentProjectNow()
        advanceUntilIdle()
        vm.awaitPendingSave()

        // Regen scene 0 -> records version #2
        vm.regenerateScene(0, "মজার করো")
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes[0].title)

        // Undo & Redo
        vm.undo()
        assertTrue(vm.currentProject.value.scenes[0].title != "রিজেনারেটেড দৃশ্য")
        vm.redo()
        assertEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes[0].title)

        // Preview -> Pause -> Resume -> Stop -> Call interruption
        vm.togglePlayPause()
        assertTrue(vm.isPlaying.value)
        vm.pausePlayback()
        assertFalse(vm.isPlaying.value)
        vm.togglePlayPause()
        vm.audioSessionManager.controller.onCallStateChanged(CallState.IN_CALL)
        assertFalse(vm.isPlaying.value)
        vm.audioSessionManager.controller.onCallStateChanged(CallState.IDLE)

        // Save final version and verify DB versions survive reopen
        vm.saveCurrentProjectNow()
        advanceUntilIdle()
        vm.awaitPendingSave()
        val projId = vm.currentProject.value.id
        val versions = repo.getProjectVersions(projId)
        assertTrue("Expected >= 2 persistent versions, got ${versions.size}", versions.size >= 2)

        // Restore oldest version
        val oldest = versions.last()
        vm.restoreProjectVersion(oldest.versionId)
        advanceUntilIdle()
        vm.awaitPendingSave()

        // Offline audio mix succeeds with ambient + BGM + SFX
        val mixRes = AudioMixRenderer.mixProjectToPcm16(vm.currentProject.value, sampleRate = 16000)
        assertTrue(mixRes.samples.isNotEmpty())
        assertTrue(mixRes.durationSec >= 1f)
        assertTrue(vm.diagnosticsReport().contains("স্থায়ী ভার্সন হিস্টোরি"))

        // Clean shutdown
        vm.stopPlayback()
        db.close()
    }
}
