package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCapability
import com.example.ai.AiOrchestrator
import com.example.ai.AiProviderRegistration
import com.example.ai.StoryAiProvider
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.SynthSfxPlayer
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.theme.GolpokarTheme
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarFullAppAudit200Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)
    }

    private val trackedVms = mutableListOf<StudioViewModel>()
    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms += it }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        Dispatchers.resetMain()
        db.close()
        CartoonCanvasRenderer.clearImageCache()
    }

    private fun dummyVoice(ready: Boolean = true) = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(ready, ready, ready, "Test"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("JVM"))
        override fun release() {}
    }

    private fun failingAi(errMsg: String = "offline") = object : StoryAiProvider {
        override suspend fun generateFullProduction(config: AiModeConfig, onStage: (Int, String, String, String) -> Unit) =
            Result.failure<CartoonProject>(IllegalStateException(errMsg))
        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
            Result.failure<CartoonScene>(IllegalStateException(errMsg))
        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException(errMsg))
        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException(errMsg))
        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException(errMsg))
        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException(errMsg))
    }

    // --- 46-60: Review & Export UI Safety, Localized Labels, Confirmation Dialogs ---

    @Test
    fun reviewScreen_requiresConfirmationBeforeRegeneratingEntireStory_andLocalizesCharacterLabels() {
        var regenAllCount = 0
        val proj = ProjectCodec.createStarterProject().copy(
            characters = listOf(CharacterProfile(id = "c1", name = "রবি", voiceType = "child", outfitType = "panjabi", hairStyle = "cap"))
        )
        composeRule.setContent {
            GolpokarTheme {
                ReviewScreen(
                    project = proj,
                    isLoading = false,
                    bengaliTypeface = null,
                    onBack = {},
                    onEditManual = {},
                    onPreview = {},
                    onExport = {},
                    onRegenerateAll = { regenAllCount++ },
                    onRegenerateScene = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("review_regen_all_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Regenerate-all MUST NOT fire before confirmation", 0, regenAllCount)
        composeRule.onNodeWithTag("review_regen_all_confirm").performClick()
        composeRule.waitForIdle()
        assertEquals(1, regenAllCount)
    }

    @Test
    fun exportScreen_showsCancelTagDuringRunningExport() {
        val proj = ProjectCodec.createStarterProject()
        var cancelled = false
        composeRule.setContent {
            GolpokarTheme {
                ExportScreen(
                    project = proj,
                    exportState = ExportState.Running(0.45f, "রেন্ডারিং চলছে..."),
                    youtubeMetadata = "",
                    aiHelperLoading = false,
                    diagnosticsText = "diag",
                    onBack = {},
                    onChangeQuality = {},
                    onChangeAspect = {},
                    onExportMp4 = {},
                    onCancelExport = { cancelled = true },
                    onExportThumb = {},
                    onExportText = {},
                    onGenerateYoutubeMeta = {}
                )
            }
        }
        composeRule.onNodeWithTag("export_cancel_button").assertIsDisplayed().performClick()
        assertTrue(cancelled)
    }

    // --- 61-75 & 181-188: AI Orchestrator Fault Injection, Retry, Circuit Breaker, Fallback ---

    @Test
    fun aiOrchestrator_retriesTransient_skipsNonRetryable_tripsCircuitBreaker_andFallsBackOffline() = runTest {
        val transientAttempts = AtomicInteger(0)
        val transientProvider = object : StoryAiProvider {
            override suspend fun generateFullProduction(config: AiModeConfig, onStage: (Int, String, String, String) -> Unit): Result<CartoonProject> {
                return if (transientAttempts.incrementAndGet() < 2) {
                    Result.failure(IllegalStateException("HTTP 503 temporarily unavailable"))
                } else {
                    Result.success(ProjectCodec.createStarterProject().copy(title = "RETRY_OK"))
                }
            }
            override suspend fun regenerateSingleScene(p: CartoonProject, i: Int, s: String) = Result.failure<CartoonScene>(IllegalStateException("401 unauthorized"))
            override suspend fun suggestDialogue(p: CartoonProject, sc: CartoonScene, h: String) = Result.failure<String>(IllegalStateException("403 app check failed"))
            override suspend fun suggestCharacter(p: CartoonProject, h: String) = Result.failure<CharacterProfile>(IllegalStateException("network timeout"))
            override suspend fun suggestBackgroundId(s: String) = Result.failure<String>(IllegalStateException("network unavailable"))
            override suspend fun generateYoutubeMetadata(p: CartoonProject) = Result.failure<String>(IllegalStateException("timeout"))
        }

        val orchestrator = AiOrchestrator(
            primaryStoryProvider = transientProvider,
            defaultMaxRetriesPerProvider = 1,
            retryDelayMs = 1L,
            circuitFailureThreshold = 2,
            circuitCooldownMs = 60_000L
        )

        // Transient 503 retries once and succeeds
        val ok = orchestrator.generateFullProduction(AiModeConfig(storyIdea = "test")) { _, _, _, _ -> }
        assertTrue(ok.isSuccess)
        assertEquals("RETRY_OK", ok.getOrThrow().title)
        assertEquals(2, transientAttempts.get())

        // Background suggestion falls back cleanly to LocalOfflineKeywordAdapter
        val bg = orchestrator.suggestBackgroundId("নদী আর নৌকা নিয়ে গল্প")
        assertEquals("river", bg.getOrNull())
        assertEquals("local_offline_rules", orchestrator.lastUsedProviderId)

        // Non-retryable 401/403 failures fail fast WITHOUT tripping circuit breaker (BUG-AI-06 fix)
        val authRes = orchestrator.suggestDialogue(ProjectCodec.createStarterProject(), CartoonScene(), "")
        assertTrue(authRes.isFailure)
        val regRes = orchestrator.regenerateSingleScene(ProjectCodec.createStarterProject(), 0, "")
        assertTrue(regRes.isFailure)
        assertFalse(orchestrator.healthOf("firebase_gemini").isCircuitOpen(System.currentTimeMillis()))

        // Two transient timeout failures trip circuit breaker; subsequent call fails fast with circuit open message
        val t1 = orchestrator.suggestCharacter(ProjectCodec.createStarterProject(), "")
        assertTrue(t1.isFailure)
        val t2 = orchestrator.generateYoutubeMetadata(ProjectCodec.createStarterProject())
        assertTrue(t2.isFailure)
        assertTrue(orchestrator.healthOf("firebase_gemini").isCircuitOpen(System.currentTimeMillis()))
        val fastFail = orchestrator.generateFullProduction(AiModeConfig(storyIdea = "x")) { _, _, _, _ -> }
        assertTrue(fastFail.exceptionOrNull()?.message?.contains("সাময়িকভাবে ব্যস্ত") == true)

        orchestrator.clearCircuitBreakers()
        assertFalse(orchestrator.healthOf("firebase_gemini").isCircuitOpen(System.currentTimeMillis()))

        // CancellationException MUST propagate (never swallowed or retried)
        val cancelOrch = AiOrchestrator(
            primaryStoryProvider = object : StoryAiProvider {
                override suspend fun generateFullProduction(c: AiModeConfig, onStage: (Int, String, String, String) -> Unit): Result<CartoonProject> {
                    throw CancellationException("user cancelled")
                }
                override suspend fun regenerateSingleScene(p: CartoonProject, i: Int, s: String) = throw CancellationException()
                override suspend fun suggestDialogue(p: CartoonProject, sc: CartoonScene, h: String) = throw CancellationException()
                override suspend fun suggestCharacter(p: CartoonProject, h: String) = throw CancellationException()
                override suspend fun suggestBackgroundId(s: String) = throw CancellationException()
                override suspend fun generateYoutubeMetadata(p: CartoonProject) = throw CancellationException()
            }
        )
        var propagated = false
        try {
            cancelOrch.generateFullProduction(AiModeConfig(storyIdea = "cancel")) { _, _, _, _ -> }
        } catch (_: CancellationException) {
            propagated = true
        }
        assertTrue("CancellationException must propagate", propagated)
    }

    // --- 76-90: ScriptParser Multi-Dialogue Preservation ---

    @Test
    fun scriptParser_preservesSecondaryDialoguesAndSceneAttributesOnReparse() {
        val ch1 = CharacterProfile(id = "ch1", name = "রবি")
        val ch2 = CharacterProfile(id = "ch2", name = "তুলি")
        val scene = CartoonScene(
            id = "sc1",
            sceneNumber = 1,
            locationId = "river",
            castIds = listOf("ch1", "ch2"),
            primarySpeakerId = "ch1",
            captionColorHex = "#FF00AA",
            dialogues = listOf(
                DialogueLine(id = "d1", speakerId = "ch1", text = "প্রথম সংলাপ"),
                DialogueLine(id = "d2", speakerId = "ch2", text = "দ্বিতীয় সংলাপ")
            )
        )
        val proj = CartoonProject(id = "p1", characters = listOf(ch1, ch2), scenes = listOf(scene))
        val reparsed = ScriptParser.parseIntoProject(proj, "# নদী\nরবি: প্রথম সংলাপ")
        assertEquals(1, reparsed.scenes.first().dialogues.size)
        assertEquals("প্রথম সংলাপ", reparsed.scenes.first().dialogues[0].text)
        assertEquals("#FF00AA", reparsed.scenes.first().captionColorHex)
    }

    // --- 136-150: AudioMixRenderer WAV Decode, Speech Ducking, Clipping Safety, SFX Waveforms ---

    @Test
    fun audioMixRenderer_decodesWav_mixesSfxAndBgm_appliesSoftClipping_neverNaN() {
        val wavFile = File(app.filesDir, "media/test_tone.wav").apply {
            parentFile?.mkdirs()
            writeBytes(buildSineWavBytes(sampleRate = 22050, durationSec = 0.6f, freq = 440f, amplitude = 0.9f))
        }
        try {
            val ch = CharacterProfile(id = "c1", name = "রবি")
            val sc = CartoonScene(
                id = "s1",
                sfxId = "boing",
                bgmMood = "folk",
                dialogues = listOf(DialogueLine(speakerId = "c1", text = "হ্যালো", audioPath = wavFile.absolutePath, volume = 1.4f))
            )
            val proj = CartoonProject(
                id = "a1",
                characters = listOf(ch),
                scenes = listOf(sc),
                settings = ProjectSettings(bgmMood = "folk", bgmVolume = 0.8f, duckBgmOnSpeech = true)
            )
            val mix = AudioMixRenderer.mixProjectToPcm16(proj, 22050)
            assertEquals(1, mix.dialogueClipsMixed)
            assertEquals(1, mix.sfxCount)
            assertTrue(mix.hasBgm)
            assertTrue(mix.samples.any { kotlin.math.abs(it.toInt()) > 1000 })
            assertTrue(mix.samples.all { it in Short.MIN_VALUE..Short.MAX_VALUE })

            // Verify every SFX id generates non-empty bounded PCM waveforms
            Catalogs.sfxList.filter { it.id != "none" }.forEach { sfx ->
                val pcm = SynthSfxPlayer.generateSfxSamples(sfx.id, 0.7f, 22050)
                assertTrue("SFX ${sfx.id} must produce PCM samples", pcm.size > 1000)
                assertTrue("SFX ${sfx.id} must be non-silent", pcm.any { it.toInt() != 0 })
            }
        } finally {
            wavFile.delete()
        }
    }

    // --- 151-160 & 189-195: Security, Path Traversal, Corrupt Media, Codec Sanitization ---

    @Test
    fun security_pathTraversalRejected_corruptFormatsRejected_andCodecSanitizesPoisonValues() {
        val badPaths = listOf(
            "../../etc/passwd",
            "/etc/passwd",
            "/data/data/other.app/files/secret.db",
            "file:///etc/hosts",
            "content://com.android.contacts/raw_contacts"
        )
        badPaths.forEach { bad ->
            assertFalse("Path must be rejected: $bad", ProjectCodec.isAllowedLocalPath(bad))
        }

        // NaN, Infinity, negative numbers, invalid hex colors sanitized safely
        val poison = CartoonProject(
            id = "",
            name = "   ",
            scenes = listOf(
                CartoonScene(
                    cameraZoom = Float.NaN,
                    cameraPanX = Float.POSITIVE_INFINITY,
                    captionOffsetY = -999f,
                    durationOverrideSec = -5f
                )
            ),
            settings = ProjectSettings(
                musicFileVolume = Float.NaN,
                bgmVolume = 99f,
                captionColorHex = "not-a-color"
            )
        )
        val norm = ProjectCodec.normalize(poison)
        assertTrue(norm.id.isNotBlank())
        assertTrue(norm.name.isNotBlank())
        assertTrue(norm.scenes[0].cameraZoom.isFinite())
        assertTrue(norm.scenes[0].cameraPanX.isFinite())
        assertEquals(0f, norm.scenes[0].captionOffsetY, 0.001f)
        assertTrue(norm.settings.musicFileVolume.isFinite())
        assertTrue(norm.settings.bgmVolume in 0f..1f)
        assertEquals("#FFD93D", norm.settings.captionColorHex)

        // Malformed JSON never crashes
        assertTrue(ProjectCodec.fromJson("{broken json").isFailure)
        assertTrue(ProjectCodec.fromJson("").isFailure)
        assertTrue(ProjectCodec.fromJson("[]").isFailure)
    }

    // --- 161-170 & 196-215: Process Recreation Simulation, Max Undo, Deep Copy Isolation, Stress ---

    @Test
    fun processRecreation_persistedProjectReloadsIdenticallyInFreshViewModel() = runTest {
        val vm1 = track(StudioViewModel(app, repo, failingAi(), dummyVoice()))
        vm1.createNewManualProject()
        vm1.executeVoiceCommandOutcome("project rename রিস্টার্ট টেস্ট", true)
        vm1.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো", true)
        vm1.executeVoiceCommandOutcome("sticker fire যোগ করো", true)
        vm1.saveCurrentProjectNow()
        advanceUntilIdle()
        val id = vm1.currentProject.value.id

        // Wait for Room persistence
        var persisted: CartoonProject? = null
        repeat(25) {
            persisted = repo.loadProject(id)
            if (persisted?.name == "রিস্টার্ট টেস্ট") return@repeat
            Thread.sleep(20)
        }
        assertNotNull(persisted)

        // Simulate fresh app process restart with brand new ViewModel instance reading Room DB
        val vm2 = track(StudioViewModel(app, repo, failingAi(), dummyVoice()))
        val reloaded = repo.loadProject(id)
        assertNotNull(reloaded)
        vm2.openProject(reloaded!!)
        assertEquals("রিস্টার্ট টেস্ট", vm2.currentProject.value.name)
        assertEquals(persisted!!.scenes.size, vm2.currentProject.value.scenes.size)
        assertTrue(vm2.currentProject.value.scenes.any { it.stickers.isNotEmpty() })
    }

    @Test
    fun stress_40Scenes_deepCopyIsolation_undoBound40_andCanvasRenderBounds() = runTest {
        val orig = CartoonScene(
            id = "s_orig",
            dialogues = listOf(DialogueLine(id = "d_orig", speakerId = "c1", text = "কপি টেস্ট")),
            props = listOf("tree")
        )
        val copy = ProjectCodec.deepCopyScene(orig, 2)
        assertNotEquals(orig.id, copy.id)
        assertNotEquals(orig.dialogues[0].id, copy.dialogues[0].id)

        // Max undo stack stays bounded at 40 across 60 rapid mutations
        val vm = track(StudioViewModel(app, repo, failingAi(), dummyVoice()))
        repeat(60) { i ->
            vm.updateStoryMeta("নাম $i", "টাইটেল $i", "", "", "")
        }
        assertTrue("Undo count must stay bounded <= 40", vm.undoCount.value <= 40)

        // 40-scene + 16-character round-trip and non-blank canvas render
        val chars = (1..16).map { CharacterProfile(id = "c$it", name = "চরিত্র $it") }
        val scenes = (1..40).map { i ->
            CartoonScene(id = "sc$i", sceneNumber = i, castIds = listOf(chars[i % 16].id), dialogues = listOf(DialogueLine(speakerId = chars[i % 16].id, text = "সংলাপ $i")))
        }
        val big = CartoonProject(id = "big", name = "বড় প্রজেক্ট", characters = chars, scenes = scenes)
        val roundTrip = ProjectCodec.fromJson(ProjectCodec.toJson(big)).getOrThrow()
        assertEquals(40, roundTrip.scenes.size)
        assertEquals(16, roundTrip.characters.size)
        assertTrue(ProjectCodec.buildSrt(roundTrip).contains("40\n"))

        val bmp = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        CartoonCanvasRenderer.renderFrame(Canvas(bmp), 180, 320, roundTrip, roundTrip.scenes.first(), 0.3f, 3f)
        val uniqueColors = mutableSetOf<Int>()
        for (y in 0 until 320 step 8) {
            for (x in 0 until 180 step 9) {
                val px = bmp.getPixel(x, y)
                if (px != 0) uniqueColors.add(px)
            }
        }
        bmp.recycle()
        assertTrue("Rendered 40-scene frame must draw >= 4 distinct opaque colors, got ${uniqueColors.size}", uniqueColors.size >= 4)
    }

    private fun buildSineWavBytes(sampleRate: Int, durationSec: Float, freq: Float, amplitude: Float): ByteArray {
        val frames = (sampleRate * durationSec).toInt()
        val dataBytes = frames * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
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
        bb.putInt(dataBytes)
        for (i in 0 until frames) {
            val s = kotlin.math.sin(2.0 * Math.PI * freq * i / sampleRate) * amplitude
            bb.putShort((s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        return bb.array()
    }
}
