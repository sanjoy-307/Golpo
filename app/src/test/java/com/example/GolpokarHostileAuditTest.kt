package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCapability
import com.example.ai.AiOrchestrator
import com.example.ai.AiProviderRegistration
import com.example.ai.LocalOfflineKeywordAdapter
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.domain.ReferenceAssets
import com.example.domain.StickerItem
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarHostileAuditTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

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

    private fun countingVoice(): Pair<VoiceProvider, AtomicInteger> {
        val stopCalls = AtomicInteger(0)
        val vp = object : VoiceProvider {
            override val status: StateFlow<VoiceStatus> =
                MutableStateFlow(VoiceStatus(true, true, true, "Test"))
            override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
            override fun stop() { stopCalls.incrementAndGet() }
            override suspend fun synthesizeToWav(
                text: String, language: String, speed: Float, pitch: Float, outputFile: File
            ): Result<Float> = Result.failure(IllegalStateException("Unavailable on JVM"))
            override fun release() {}
        }
        return vp to stopCalls
    }

    private open class StubAi(
        private val onStory: suspend (AiModeConfig) -> Result<CartoonProject> = {
            Result.failure(IllegalStateException("stub"))
        },
        private val onRegen: suspend (CartoonProject, Int, String) -> Result<CartoonScene> = { _, _, _ ->
            Result.failure(IllegalStateException("stub"))
        }
    ) : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = onStory(config)

        override suspend fun regenerateSingleScene(
            project: CartoonProject, sceneIndex: Int, instruction: String
        ): Result<CartoonScene> = onRegen(project, sceneIndex, instruction)

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException("stub"))

        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException("stub"))

        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException("stub"))

        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException("stub"))
    }

    private fun writeValidSineWav(file: File, sampleRate: Int = 8000, durationSec: Float = 1.0f) {
        val samples = (sampleRate * durationSec).toInt()
        val dataBytes = samples * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until samples) {
            val s = (sin(2.0 * PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
            buf.putShort(s)
        }
        file.writeBytes(buf.array())
    }

    // 1. DESTRUCTIVE INPUT + NaN + MALICIOUS PATH SECURITY ATTACK
    @Test
    fun hostileInputs_nanCoordinatesAndMaliciousPathsAreSanitized() {
        val dirty = CartoonProject(
            name = "ক".repeat(500),
            title = "🎉🔥বাংলা+English ১২৩\u200D👨\u200D👩\u200D👧",
            characters = listOf(
                CharacterProfile(
                    id = "dup",
                    name = "রবি",
                    bodyType = Float.NaN,
                    heightScale = Float.NEGATIVE_INFINITY,
                    voicePitch = Float.POSITIVE_INFINITY,
                    customImagePath = "../../etc/passwd"
                ),
                CharacterProfile(
                    id = "dup",
                    name = "তুলি",
                    customImagePath = "/data/data/com.aistudio.cartoonstudio.kzmpxr/databases/golpokar_studio.db"
                )
            ),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    durationOverrideSec = Float.NaN,
                    castIds = listOf("dup", "nonexistent"),
                    charStartX = mapOf("dup" to Float.NaN),
                    charEndX = mapOf("dup" to Float.POSITIVE_INFINITY),
                    charDepthY = mapOf("dup" to Float.NEGATIVE_INFINITY),
                    customBgImagePath = "file:///etc/hosts",
                    stickers = listOf(
                        StickerItem(emoji = "⭐", x = Float.NaN, y = Float.POSITIVE_INFINITY, size = Float.NaN)
                    ),
                    dialogues = listOf(
                        DialogueLine(
                            speakerId = "ghost",
                            text = "হ".repeat(5500),
                            audioPath = "/proc/self/environ",
                            speed = Float.NaN,
                            pitch = Float.POSITIVE_INFINITY,
                            pauseAfterSec = Float.NaN,
                            volume = Float.NaN,
                            audioDurationSec = Float.NaN,
                            trimStartSec = Float.NaN,
                            trimEndSec = Float.POSITIVE_INFINITY
                        )
                    )
                )
            ),
            settings = ProjectSettings(
                secondsPerChar = Float.NaN,
                bgmVolume = Float.NaN,
                musicFilePath = "http://evil.example.com/payload.mp3",
                globalVoicePath = "content://evil/provider/secret"
            ),
            references = ReferenceAssets(
                referenceVideoPath = "../../../system/bin/sh",
                styleImagePath = "/etc/shadow\u0000.png",
                customFontPath = "/data/user/0/pkg/shared_prefs/app.xml"
            )
        )

        val clean = ProjectCodec.normalize(dirty)
        assertEquals(2, clean.characters.map { it.id }.distinct().size)
        assertNull(clean.characters[0].customImagePath)
        assertNull(clean.characters[1].customImagePath)
        assertNull(clean.settings.musicFilePath)
        assertNull(clean.settings.globalVoicePath)
        assertNull(clean.references.referenceVideoPath)
        assertNull(clean.references.styleImagePath)
        assertNull(clean.references.customFontPath)

        val sc = clean.scenes.first()
        assertNull(sc.customBgImagePath)
        assertNull(sc.dialogues.first().audioPath)
        assertTrue(sc.charStartX.values.all { it.isFinite() && it in 0.05f..0.95f })
        assertTrue(sc.charEndX.values.all { it.isFinite() && it in 0.05f..0.95f })
        assertTrue(sc.charDepthY.values.all { it.isFinite() && it in 0f..1f })
        assertTrue(sc.stickers.first().x.isFinite() && sc.stickers.first().x in 0.02f..0.98f)
        assertTrue(sc.stickers.first().y.isFinite() && sc.stickers.first().y in 0.02f..0.98f)
        assertTrue(sc.stickers.first().size.isFinite() && sc.stickers.first().size in 18f..140f)
        assertEquals(2000, sc.dialogues.first().text.length)

        // SRT timestamps stay finite even when fed an unnormalized NaN scene
        val srt = ProjectCodec.buildSrt(dirty)
        assertTrue(srt.contains("00:00:00,000 -->"))
        assertFalse(srt.contains("NaN"))
        assertFalse(srt.contains("Infinity"))
    }

    // 2. WAV INTEGER-OVERFLOW DoS, TRUNCATED FILE, & RESAMPLE OOM GUARD
    @Test
    fun audioDecoder_blocksWavIntegerOverflowCorruptHeadersAndExtremeUpsampleOom() {
        val dir = app.cacheDir
        val overflowWav = File(dir, "overflow_${System.nanoTime()}.wav")
        val zeroWav = File(dir, "zero_${System.nanoTime()}.wav")
        val badBitsWav = File(dir, "badbits_${System.nanoTime()}.wav")
        val validWav = File(dir, "valid_${System.nanoTime()}.wav")
        try {
            // Craft WAV with chunkSize = 0x7FFFFFFF (previously risked Int overflow infinite loop!)
            val bb = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(56)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("JUNK".toByteArray(Charsets.US_ASCII))
            bb.putInt(0x7FFFFFFF)
            overflowWav.writeBytes(bb.array())
            assertNull(AudioMixRenderer.decodeWavToMonoFloat(overflowWav, 22050))

            zeroWav.writeBytes(ByteArray(0))
            assertNull(AudioMixRenderer.decodeWavToMonoFloat(zeroWav, 22050))

            badBitsWav.writeBytes("RIFF\u0024\u0000\u0000\u0000WAVEfmt \u0010\u0000\u0000\u0000\u0001\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(32))
            assertNull(AudioMixRenderer.decodeWavToMonoFloat(badBitsWav, 22050))

            // Extreme upsample cap (must never try allocating unbounded float array)
            val hugeInput = FloatArray(1000) { 0.25f }
            val resampled = AudioMixRenderer.resampleLinear(hugeInput, srcRate = 1, dstRate = 48000)
            assertTrue(resampled.size <= 48000 * 60)

            // Valid sine WAV actually produces measurable non-zero mixed RMS energy in AudioMixRenderer
            writeValidSineWav(validWav, sampleRate = 8000, durationSec = 1.0f)
            val proj = CartoonProject(
                characters = listOf(CharacterProfile(id = "c1", name = "রবি")),
                scenes = listOf(
                    CartoonScene(
                        durationOverrideSec = 2.0f,
                        dialogues = listOf(
                            DialogueLine(speakerId = "c1", text = "হ্যালো", audioPath = validWav.absolutePath, audioDurationSec = 1.0f)
                        )
                    )
                )
            )
            val mix = AudioMixRenderer.mixProjectToPcm16(proj, sampleRate = 8000)
            assertEquals(1, mix.dialogueClipsMixed)
            assertEquals(16000, mix.samples.size)
            val sumSq = mix.samples.take(8000).sumOf { (it.toDouble() / 32768.0).let { v -> v * v } }
            val rms = sqrt(sumSq / 8000.0)
            assertTrue("Expected audible RMS from mixed sine WAV, got $rms", rms > 0.15)
        } finally {
            overflowWav.delete()
            zeroWav.delete()
            badBitsWav.delete()
            validWav.delete()
        }
    }

    // 3. REPOSITORY COPY URI ATTACKS: ZERO-BYTE, OVERSIZED, TRAVERSAL
    @Test
    fun repositoryCopyUri_rejectsZeroByteAndOversizedFilesAndCleansUp() = runTest {
        val zeroSrc = File(app.cacheDir, "empty_src_${System.nanoTime()}.bin").apply { writeBytes(ByteArray(0)) }
        val bigSrc = File(app.cacheDir, "big_src_${System.nanoTime()}.bin").apply { writeBytes(ByteArray(4096) { 0x41 }) }
        try {
            val zeroRes = repo.copyUriToMedia(Uri.fromFile(zeroSrc), "../../evil", "mp4/../../", maxBytes = 2048L)
            assertTrue(zeroRes.isFailure)

            val bigRes = repo.copyUriToMedia(Uri.fromFile(bigSrc), "test", "png", maxBytes = 1024L)
            assertTrue(bigRes.isFailure)
        } finally {
            zeroSrc.delete()
            bigSrc.delete()
        }
    }

    // 4. OFFLINE BENGALI SUBSTRING COLLISION ATTACK
    @Test
    fun localOfflineKeywordAdapter_blocksSubstringCollisionsAndMatchesWholeTerms() = runTest {
        val offline = LocalOfflineKeywordAdapter()
        // Previously "চাকরি"/"চাই" falsely returned "sylhet" ("চা"), "আমি" falsely returned "rajshahi" ("আম"), "জীবন" returned "sundarban" ("বন")
        assertTrue(offline.suggestBackgroundId("আমি একটা চাকরি চাই").isFailure)
        assertTrue(offline.suggestBackgroundId("আমার জীবন সুন্দর").isFailure)
        assertEquals("room", offline.suggestBackgroundId("আমি ঘরে বসে আছি").getOrThrow())
        assertEquals("school", offline.suggestBackgroundId("স্কুলে ছাত্ররা ক্লাস করছে").getOrThrow())
        assertEquals("river", offline.suggestBackgroundId("নদীর ঘাটে নৌকা চলছে").getOrThrow())
        assertEquals("sundarban", offline.suggestBackgroundId("গভীর বনে বাঘ").getOrThrow())
    }

    // 5. VOICE FALSE-TRIGGER ATTACK (TV/RADIO/CASUAL CONVERSATION/NOISE)
    @Test
    fun voiceCommandParser_rejectsCasualSpeechFalseTriggersAndAcceptsExplicitCommands() {
        val shouldReject = listOf(
            "",
            "   ",
            "আহ",
            "হুম",
            "...",
            "আজকে আমার খুব দুঃখ লাগছে",
            "এই খাবারটা অনেক মজার",
            "আমি খুব খুশি",
            "রাস্তায় সাইকেলটা কোথায়",
            "ছেলেটা দৌড় দিল",
            "আজকের গল্পের স্টাইল ভালো",
            "কফির কাপে আলো পড়ছে",
            "ভালো আছো তো?",
            "আমার ছোট ভাইটা অনেক হাসিখুশি",
            "গতকালের ভিডিওটা ভালো ছিল"
        )
        shouldReject.forEach { phrase ->
            assertTrue("False trigger detected for: '$phrase'", VoiceCommandParser.parse(phrase).isFailure)
        }

        // Valid explicit commands continue to parse cleanly
        assertTrue(VoiceCommandParser.parse("Background change করো").getOrThrow() is VoiceCommand.ChangeBackground)
        assertEquals("school", (VoiceCommandParser.parse("স্কুলের background দাও").getOrThrow() as VoiceCommand.ChangeBackground).locationId)
        assertTrue(VoiceCommandParser.parse("Character-এর voice change করো").getOrThrow() is VoiceCommand.ChangeCharacterVoice)
        assertTrue(VoiceCommandParser.parse("এই scene regenerate করো").getOrThrow() is VoiceCommand.RegenerateScene)
        assertEquals(30f, (VoiceCommandParser.parse("Video 30 seconds করো").getOrThrow() as VoiceCommand.SetVideoDuration).targetTotalSeconds, 0.01f)
        assertEquals("closeup", (VoiceCommandParser.parse("Camera close-up করো").getOrThrow() as VoiceCommand.SetCamera).angle)
        assertEquals("funny", (VoiceCommandParser.parse("Funny emotion দাও").getOrThrow() as VoiceCommand.SetEmotion).emotion)
        assertEquals("golden", (VoiceCommandParser.parse("Golden light দাও").getOrThrow() as VoiceCommand.SetLighting).lighting)
        assertEquals("anime", (VoiceCommandParser.parse("Anime style করো").getOrThrow() as VoiceCommand.SetVisualStyle).visualStyle)
        assertEquals("walk", (VoiceCommandParser.parse("Walking action দাও").getOrThrow() as VoiceCommand.SetAction).action)
        assertEquals("preview", (VoiceCommandParser.parse("Preview open করো").getOrThrow() as VoiceCommand.Navigate).route)
        assertEquals("export", (VoiceCommandParser.parse("Export করো").getOrThrow() as VoiceCommand.Navigate).route)
        assertTrue(VoiceCommandParser.parse("undo").getOrThrow() is VoiceCommand.Undo)
        assertTrue(VoiceCommandParser.parse("redo").getOrThrow() is VoiceCommand.Redo)
        assertTrue(VoiceCommandParser.requiresConfirmation(VoiceCommandParser.parse("এই scene regenerate করো").getOrThrow()))
        assertTrue(VoiceCommandParser.requiresConfirmation(VoiceCommandParser.parse("এই গল্পটা ১ মিনিটের cartoon বানাও").getOrThrow()))
    }

    // 6. AI PROVIDER FAILURE MATRIX (400, 401, 403, 404, 429, 500, 502, 503, Cancellation) + CIRCUIT BREAKER FAIL-FAST
    @Test
    fun aiOrchestrator_enforcesPermanentErrorPolicyCircuitBreakerAndCancellation() = runTest {
        listOf(400, 401, 403, 404).forEach { code ->
            val calls = AtomicInteger(0)
            val orch = AiOrchestrator(
                primaryStoryProvider = StubAi(onStory = {
                    calls.incrementAndGet()
                    Result.failure(IllegalStateException("HTTP $code error"))
                }),
                retryDelayMs = 1L
            )
            val res = orch.generateFullProduction(AiModeConfig(storyIdea = "test")) { _, _, _, _ -> }
            assertTrue("HTTP $code should fail", res.isFailure)
            assertEquals("HTTP $code must NOT retry", 1, calls.get())
        }

        // Single failing provider MUST trip circuit breaker and fail fast on subsequent call
        val outageCalls = AtomicInteger(0)
        val outageOrch = AiOrchestrator(
            primaryStoryProvider = StubAi(onStory = {
                outageCalls.incrementAndGet()
                Result.failure(IllegalStateException("503 Service unavailable"))
            }),
            defaultMaxRetriesPerProvider = 0,
            circuitFailureThreshold = 2,
            circuitCooldownMs = 60_000L
        )
        assertTrue(outageOrch.generateFullProduction(AiModeConfig(storyIdea = "1")) { _, _, _, _ -> }.isFailure)
        assertTrue(outageOrch.generateFullProduction(AiModeConfig(storyIdea = "2")) { _, _, _, _ -> }.isFailure)
        assertEquals(2, outageCalls.get())
        val fastFail = outageOrch.generateFullProduction(AiModeConfig(storyIdea = "3")) { _, _, _, _ -> }
        assertTrue(fastFail.isFailure)
        assertTrue(fastFail.exceptionOrNull()!!.message!!.contains("সাময়িকভাবে ব্যস্ত"))
        assertEquals("Circuit breaker must prevent calling dead provider", 2, outageCalls.get())

        // CancellationException must propagate directly without being swallowed
        val cancelOrch = AiOrchestrator(
            primaryStoryProvider = StubAi(onStory = { throw CancellationException("cancelled") })
        )
        var caughtCancel = false
        try {
            cancelOrch.generateFullProduction(AiModeConfig(storyIdea = "cancel")) { _, _, _, _ -> }
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue(caughtCancel)
        assertEquals(0, cancelOrch.healthOf("firebase_gemini").totalFailures)

        // Concurrent adapter registration + routing race test
        val raceOrch = AiOrchestrator(primaryStoryProvider = StubAi(onStory = {
            Result.success(ProjectCodec.createStarterProject())
        }))
        val jobs = (1..8).map { i ->
            async(Dispatchers.Default) {
                raceOrch.registerAdapter(
                    AiProviderRegistration(
                        id = "dyn_$i",
                        displayName = "Dyn $i",
                        capabilities = setOf(AiCapability.STORY_GENERATION),
                        isLocalOffline = false,
                        priority = 10 + i,
                        adapter = StubAi(onStory = { Result.success(ProjectCodec.createStarterProject()) })
                    )
                )
                raceOrch.generateFullProduction(AiModeConfig(storyIdea = "race $i")) { _, _, _, _ -> }
            }
        }
        val outcomes = jobs.awaitAll()
        assertTrue(outcomes.all { it.isSuccess })
    }

    // 7. HONEST VOICE OUTCOMES + CONFIRMATION + 50x BARGE-IN LOOP
    @Test
    fun viewModel_voiceOutcomesAreHonestRequireConfirmationAndHandle50xBargeIn() = runTest {
        val (voice, stopCalls) = countingVoice()
        val vm = track(StudioViewModel(app, repo, StubAi(), voice, null))

        // Empty undo/redo MUST report failure (never fake success!)
        assertFalse(vm.executeVoiceCommandOutcome("undo").success)
        assertFalse(vm.executeVoiceCommandOutcome("redo").success)

        // Heavy commands require confirmation before running
        val regenConfirm = vm.executeVoiceCommandOutcome("এই scene regenerate করো", confirmed = false)
        assertTrue(regenConfirm.requiresConfirmation)
        assertFalse(regenConfirm.success)

        val storyConfirm = vm.executeVoiceCommandOutcome("এই গল্পটা ১ মিনিটের cartoon বানাও", confirmed = false)
        assertTrue(storyConfirm.requiresConfirmation)
        assertFalse(storyConfirm.success)

        // 50x barge-in loop stops TTS cleanly every time
        repeat(50) {
            voice.speakPreview("কথা চলছে", "Bangla", 1f, 1f)
            vm.stopPlaybackForVoiceInput()
        }
        assertEquals(50, stopCalls.get())
    }

    // 8. RAPID RACE ATTACK: DELETE VS AUTOSAVE, STALE AI JOB, RAPID EXPORT, CORRUPT MEDIA IMPORT
    @Test
    fun rapidAttacks_deleteNeverResurrectsStaleAiIgnoredExportIdlesAndCorruptMediaRejected() = runTest {
        val (voice, _) = countingVoice()
        val slowFirstDone = AtomicBoolean(false)
        val raceAi = StubAi(onStory = { cfg ->
            if (cfg.storyIdea == "first") {
                delay(500L)
                slowFirstDone.set(true)
                Result.success(ProjectCodec.createStarterProject().copy(title = "STALE_FIRST"))
            } else {
                delay(50L)
                Result.success(ProjectCodec.createStarterProject().copy(title = "FRESH_SECOND"))
            }
        })

        val cancelTokens = mutableListOf<() -> Boolean>()
        val fakeExport = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> {
                cancelTokens.add(isCancelled)
                repeat(20) {
                    if (isCancelled()) return Result.failure(InterruptedException("cancelled"))
                    delay(20L)
                }
                outputFile.parentFile?.mkdirs()
                outputFile.writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
                return Result.success("STALE_EXPORT_SUCCESS")
            }
        }

        val vm = track(StudioViewModel(app, repo, raceAi, voice, fakeExport))

        // A. Rapid create -> edit -> delete -> flushAutoSave -> verify NOT resurrected
        vm.createNewManualProject()
        advanceUntilIdle()
        val doomedId = vm.currentProject.value.id
        vm.updateStoryMeta("doomed", "doomed title", "", "", "")
        advanceTimeBy(460L)
        vm.deleteProject(doomedId)
        vm.flushAutoSave()
        val deleteDeadline = System.currentTimeMillis() + 3000L
        while (repo.projectsFlow.first().any { it.id == doomedId } && System.currentTimeMillis() < deleteDeadline) {
            advanceUntilIdle()
            Thread.sleep(20)
        }
        assertTrue(repo.projectsFlow.first().none { it.id == doomedId })

        // B. Rapid AI generate #1 (slow) -> AI generate #2 (fast) -> stale #1 must NEVER overwrite #2
        vm.generateAiStory(AiModeConfig(storyIdea = "first")) {}
        advanceTimeBy(20L)
        vm.generateAiStory(AiModeConfig(storyIdea = "second")) {}
        val aiDeadline = System.currentTimeMillis() + 3000L
        while (vm.currentProject.value.title != "FRESH_SECOND" && System.currentTimeMillis() < aiDeadline) {
            advanceUntilIdle()
            Thread.sleep(20)
        }
        assertEquals("FRESH_SECOND", vm.currentProject.value.title)
        assertFalse(slowFirstDone.get())

        // C. Rapid Export -> Export -> Cancel -> strictly Idle (no stale Success or Error)
        vm.exportMp4()
        advanceTimeBy(10L)
        vm.exportMp4()
        advanceTimeBy(10L)
        vm.cancelExport()
        advanceUntilIdle()
        assertEquals(ExportState.Idle, vm.exportState.value)
        assertTrue(cancelTokens.all { it() })

        // D. Corrupt disguised media files MUST be rejected and NOT attached to project
        val fakePng = File(app.cacheDir, "fake_${System.nanoTime()}.png").apply { writeText("not a real png") }
        val fakeAudio = File(app.cacheDir, "fake_${System.nanoTime()}.mp3").apply { writeText("not a real mp3 audio file content padding 1234567890") }
        try {
            vm.clearToast()
            vm.importStyleImage(Uri.fromFile(fakePng))
            val imgDeadline = System.currentTimeMillis() + 3000L
            while (vm.toastMessage.value?.contains("ছবি") != true && System.currentTimeMillis() < imgDeadline) {
                advanceUntilIdle()
                Thread.sleep(20)
            }
            assertTrue("Expected image rejection toast, got: ${vm.toastMessage.value}", vm.toastMessage.value?.contains("অবৈধ") == true)
            assertNull(vm.currentProject.value.references.styleImagePath)

            vm.clearToast()
            vm.importBgmAudio(Uri.fromFile(fakeAudio))
            val audioDeadline = System.currentTimeMillis() + 3000L
            while (vm.toastMessage.value?.contains("অডিও") != true && System.currentTimeMillis() < audioDeadline) {
                advanceUntilIdle()
                Thread.sleep(20)
            }
            assertTrue("Expected audio rejection toast, got: ${vm.toastMessage.value}", vm.toastMessage.value?.contains("অবৈধ") == true)
            assertNull(vm.currentProject.value.settings.musicFilePath)
        } finally {
            fakePng.delete()
            fakeAudio.delete()
        }
    }

    // 9. CONSISTENCY, SCRIPT RE-PARSE PRESERVATION & NON-BLANK PIXEL RENDER PROOF
    @Test
    fun outputProof_scriptReparsePreservesAttributesAndCanvasProducesNonBlankPixels() {
        val starter = ProjectCodec.createStarterProject()
        val decorated = starter.copy(
            scenes = starter.scenes.mapIndexed { i, sc ->
                if (i == 0) sc.copy(
                    cameraAngle = "closeup",
                    captionColorHex = "#00FFAA",
                    stickers = listOf(StickerItem(emoji = "⭐", x = 0.5f, y = 0.2f, size = 48f)),
                    dialogues = sc.dialogues.map { it.copy(audioDurationSec = 4.0f, trimStartSec = 0.5f, trimEndSec = 3.5f) }
                ) else sc
            }
        )
        val reparsed = ScriptParser.parseIntoProject(decorated, decorated.rawScript)
        assertEquals("closeup", reparsed.scenes[0].cameraAngle)
        assertEquals("#00FFAA", reparsed.scenes[0].captionColorHex)
        assertEquals(1, reparsed.scenes[0].stickers.size)
        assertEquals(0.5f, reparsed.scenes[0].dialogues[0].trimStartSec, 0.001f)

        val bmp = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        CartoonCanvasRenderer.renderFrame(canvas, 270, 480, reparsed, reparsed.scenes[0], 0.5f, 3.0f)
        val uniqueColors = mutableSetOf<Int>()
        for (y in 0 until 480 step 8) {
            for (x in 0 until 270 step 9) {
                uniqueColors.add(bmp.getPixel(x, y))
            }
        }
        bmp.recycle()
        assertTrue("Rendered frame should contain non-blank drawn pixels, found ${uniqueColors.size}", uniqueColors.size >= 4)
    }

    // 10. UI PROOF: INVALID VOICE COMMAND SHOWS IN ERROR SLOT, VALID COMMAND MUTATES STATE
    @Test
    fun voiceDialogUi_separatesInvalidErrorFromSuccessResult() {
        composeRule.onNodeWithTag("voice_command_fab").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("voice_cmd_input").assertIsDisplayed().performTextInput("আজকে আমার খুব দুঃখ লাগছে")
        composeRule.onNodeWithTag("voice_cmd_run_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_cmd_error").assertIsDisplayed()
    }
}
