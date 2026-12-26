package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandOutcome
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceInputAdapter
import com.example.engine.VoiceRecognitionResult
import com.example.engine.VoiceSessionError
import com.example.ui.components.VoiceCommandDialog
import com.example.ui.theme.GolpokarTheme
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarVoiceRebuildAuditTest {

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
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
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
    }

    private fun fakeVoiceProvider(): Pair<VoiceProvider, AtomicInteger> {
        val stopCalls = AtomicInteger(0)
        val vp = object : VoiceProvider {
            override val status: StateFlow<VoiceStatus> = MutableStateFlow(
                VoiceStatus(true, true, true, "Ready")
            )
            override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
            override fun stop() { stopCalls.incrementAndGet() }
            override suspend fun synthesizeToWav(
                text: String, language: String, speed: Float, pitch: Float, outputFile: File
            ): Result<Float> = Result.failure(IllegalStateException("Unavailable"))
            override fun release() {}
        }
        return vp to stopCalls
    }

    private fun fakeAiProvider(): StoryAiProvider = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = Result.failure(IllegalStateException("Unused"))

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> = Result.failure(IllegalStateException("Unused"))

        override suspend fun suggestDialogue(
            project: CartoonProject,
            scene: CartoonScene,
            hint: String
        ): Result<String> = Result.success("নতুন সংলাপ")

        override suspend fun suggestCharacter(
            project: CartoonProject,
            hint: String
        ): Result<CharacterProfile> = Result.success(CharacterProfile(id = "ch_ai", name = "রহিম"))

        override suspend fun suggestBackgroundId(storyContext: String): Result<String> =
            Result.success("village")

        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> =
            Result.success("meta")
    }

    private fun seededProject(): CartoonProject = CartoonProject(
        id = "voice_rebuild_proj",
        name = "ভয়েস টেস্ট প্রজেক্ট",
        title = "ভয়েস টেস্ট",
        characters = listOf(CharacterProfile(id = "ch1", name = "রাফি")),
        scenes = listOf(
            CartoonScene(
                id = "sc1",
                locationId = "village",
                primarySpeakerId = "ch1",
                dialogues = listOf(DialogueLine(id = "d1", speakerId = "ch1", text = "হ্যালো বন্ধুরা"))
            ),
            CartoonScene(
                id = "sc2",
                locationId = "river",
                primarySpeakerId = "ch1",
                dialogues = listOf(DialogueLine(id = "d2", speakerId = "ch1", text = "নদীর ধারে চলো"))
            ),
            CartoonScene(
                id = "sc3",
                locationId = "school",
                primarySpeakerId = "ch1",
                dialogues = listOf(DialogueLine(id = "d3", speakerId = "ch1", text = "স্কুল শুরু হলো"))
            )
        )
    )

    private fun logTrace(
        spoken: String,
        rec: VoiceRecognitionResult,
        expected: String,
        actual: String
    ) {
        val norm = VoiceCommandParser.normalizeTranscript(rec.topTranscript)
        val lang = VoiceCommandParser.detectLanguage(rec.topTranscript)
        println("VOICE_TRACE | Spoken=$spoken | Recognized=${rec.topTranscript} | Norm=$norm | Lang=$lang | Expected=$expected | Actual=$actual")
    }

    @Test
    fun `natural pauses fillers fast speech self correction and dialogue negation preservation`() {
        val cases = listOf(
            Triple("আচ্ছা, নতুন একটা প্রজেক্ট তৈরি করো", VoiceCommand.NewProject::class, "NewProject"),
            Triple("নতুনপ্রজেক্টতৈরিকরো", VoiceCommand.NewProject::class, "NewProject"),
            Triple("আচ্ছা... উম... নতুন... দৃশ্য যোগ করো", VoiceCommand.AddScene::class, "AddScene"),
            Triple("নতুন প্রজেক্ট... না, নতুন scene তৈরি করো", VoiceCommand.AddScene::class, "AddScene"),
            Triple("um, sorry, show scene two", VoiceCommand.SelectScene::class, "SelectScene"),
            Triple("add dialogue আমি কাল স্কুলে যাবো না", VoiceCommand.AddDialogue::class, "AddDialogue")
        )
        for ((spoken, expectedClass, label) in cases) {
            val rec = VoiceRecognitionResult(matches = listOf(spoken), confidences = floatArrayOf(0.88f))
            val (parsed, trace) = VoiceCommandParser.evaluateRecognition(rec)
            logTrace(spoken, rec, label, "${trace.parsedIntent}/${trace.safetyStatus}")
            assertTrue("Expected success for '$spoken' but got ${parsed.exceptionOrNull()?.message}", parsed.isSuccess)
            val cmd = parsed.getOrThrow()
            assertEquals("Wrong intent for '$spoken'", expectedClass, cmd::class)
            if (cmd is VoiceCommand.AddDialogue) {
                assertTrue("Dialogue negation should be preserved", cmd.text.contains("যাবো না"))
            }
        }
    }

    @Test
    fun `noise only low confidence and cross intent ambiguity are strictly rejected`() {
        val noiseRec = VoiceRecognitionResult(
            matches = listOf("mute"),
            confidences = floatArrayOf(0.75f),
            speechDetected = false,
            peakRmsDb = -1.0f
        )
        val (noiseRes, noiseTrace) = VoiceCommandParser.evaluateRecognition(noiseRec)
        logTrace("(background noise)", noiseRec, "REJECTED_NOISE_ONLY", noiseTrace.safetyStatus)
        assertTrue(noiseRes.isFailure)
        assertEquals("REJECTED_NOISE_ONLY", noiseTrace.safetyStatus)

        val lowConfNormal = VoiceRecognitionResult(matches = listOf("mute"), confidences = floatArrayOf(0.30f))
        val (lowRes, lowTrace) = VoiceCommandParser.evaluateRecognition(lowConfNormal)
        logTrace("mute", lowConfNormal, "REJECTED_LOW_CONFIDENCE", lowTrace.safetyStatus)
        assertTrue(lowRes.isFailure)
        assertEquals("REJECTED_LOW_CONFIDENCE", lowTrace.safetyStatus)

        val lowConfDestructive = VoiceRecognitionResult(matches = listOf("প্রজেক্ট delete করো"), confidences = floatArrayOf(0.55f))
        val (destRes, destTrace) = VoiceCommandParser.evaluateRecognition(lowConfDestructive)
        logTrace("প্রজেক্ট delete করো", lowConfDestructive, "REJECTED_LOW_CONFIDENCE", destTrace.safetyStatus)
        assertTrue(destRes.isFailure)
        assertEquals("REJECTED_LOW_CONFIDENCE", destTrace.safetyStatus)

        val ambiguousCases = listOf(
            VoiceRecognitionResult(matches = listOf("mute করো", "move করো"), confidences = floatArrayOf(0.58f, 0.52f)),
            VoiceRecognitionResult(matches = listOf("scene 2 দেখাও", "screen 2 দেখাও"), confidences = floatArrayOf(0.60f, 0.55f)),
            VoiceRecognitionResult(matches = listOf("save করো", "safe করো"), confidences = floatArrayOf(0.62f, 0.54f)),
            VoiceRecognitionResult(matches = listOf("preview দেখাও", "previous দেখাও"), confidences = floatArrayOf(0.61f, 0.53f)),
            VoiceRecognitionResult(matches = listOf("mute করো", "scene যোগ করো"), confidences = floatArrayOf(0.55f, 0.48f))
        )
        for (rec in ambiguousCases) {
            val (res, trace) = VoiceCommandParser.evaluateRecognition(rec)
            logTrace(rec.matches.joinToString(" / "), rec, "REJECTED_AMBIGUOUS", trace.safetyStatus)
            assertTrue("Expected ambiguity reject for ${rec.matches}", res.isFailure)
            assertEquals("REJECTED_AMBIGUOUS", trace.safetyStatus)
        }

        // High-margin confidence must NOT false-reject
        val clearSave = VoiceRecognitionResult(matches = listOf("save করো", "safe করো"), confidences = floatArrayOf(0.92f, 0.40f))
        val (clearRes, clearTrace) = VoiceCommandParser.evaluateRecognition(clearSave)
        logTrace("save করো", clearSave, "APPROVED", clearTrace.safetyStatus)
        assertTrue(clearRes.isSuccess)
        assertTrue(clearRes.getOrThrow() is VoiceCommand.SaveProject)
    }

    @Test
    fun `negation and conversational future tense false triggers are all rejected`() = runTest {
        val (vp, _) = fakeVoiceProvider()
        val vm = track(StudioViewModel(app, repo, fakeAiProvider(), vp))
        vm.openProject(seededProject())
        advanceUntilIdle()

        val initialScenes = vm.currentProject.value.scenes.size
        val initialVol = vm.currentProject.value.settings.musicFileVolume
        val initialName = vm.currentProject.value.name

        val blockedUtterances = listOf(
            "প্রজেক্ট delete করো না",
            "scene delete করো না",
            "mute করো না",
            "export করো না",
            "এইটা save করো না",
            "আমি আজ প্রজেক্ট নিয়ে কথা বলছি",
            "কাল scene তৈরি করব",
            "mute শব্দটা আমি জানি",
            "export কীভাবে হয়?"
        )
        for (text in blockedUtterances) {
            val rec = VoiceRecognitionResult(matches = listOf(text), confidences = floatArrayOf(0.95f))
            val outcome = vm.executeVoiceCommandResult(rec, confirmed = true)
            logTrace(text, rec, "REJECTED", "${outcome.trace?.safetyStatus} success=${outcome.success}")
            assertFalse("Must reject '$text' even when confirmed=true!", outcome.success)
            assertNotNull(outcome.trace)
            assertFalse(outcome.trace!!.executed)
        }
        assertEquals(initialScenes, vm.currentProject.value.scenes.size)
        assertEquals(initialVol, vm.currentProject.value.settings.musicFileVolume, 0.001f)
        assertEquals(initialName, vm.currentProject.value.name)
    }

    @Test
    fun `multilingual parity matrix executes real state changes and preserves numbered scene attribute commands`() = runTest {
        val (vp, _) = fakeVoiceProvider()
        val vm = track(StudioViewModel(app, repo, fakeAiProvider(), vp))
        vm.openProject(seededProject())
        advanceUntilIdle()

        // Language classification
        assertEquals("Bangla", VoiceCommandParser.detectLanguage("নতুন প্রজেক্ট তৈরি করো"))
        assertEquals("Banglish", VoiceCommandParser.detectLanguage("notun project toiri koro"))
        assertEquals("English", VoiceCommandParser.detectLanguage("create new project"))
        assertEquals("Banglish", VoiceCommandParser.detectLanguage("scene dui dekhao"))
        assertEquals("Bangla", VoiceCommandParser.detectLanguage("সিন দুই দেখাও"))
        assertEquals("English", VoiceCommandParser.detectLanguage("show scene two"))

        // SelectScene across all 3 languages
        val selectCases = listOf("সিন দুই দেখাও", "scene dui dekhao", "show scene two")
        for (cmd in selectCases) {
            vm.selectScene(0)
            val outcome = vm.executeVoiceCommandResult(
                VoiceRecognitionResult(matches = listOf(cmd), confidences = floatArrayOf(0.9f))
            )
            assertTrue("SelectScene failed for '$cmd': ${outcome.message}", outcome.success)
            assertEquals("SelectScene wrong index for '$cmd'", 1, vm.selectedSceneIndex.value)
            assertEquals("EXECUTED", outcome.trace?.safetyStatus)
        }

        // Numbered scene attribute commands MUST NOT misroute to SelectScene
        val camCmd = VoiceCommandParser.parse("scene 2 close up koro").getOrThrow()
        assertTrue("Expected SetCamera, got $camCmd", camCmd is VoiceCommand.SetCamera)
        val weatherCmd = VoiceCommandParser.parse("দৃশ্য ২-এ বৃষ্টি দাও").getOrThrow()
        assertTrue("Expected SetWeather, got $weatherCmd", weatherCmd is VoiceCommand.SetWeather)

        // Lower volume across all 3 languages
        for (cmd in listOf("ভলিউম কমাও", "volume komao", "lower the volume")) {
            vm.executeVoiceCommandOutcome("volume 80")
            val before = vm.currentProject.value.settings.musicFileVolume
            val out = vm.executeVoiceCommandResult(
                VoiceRecognitionResult(matches = listOf(cmd), confidences = floatArrayOf(0.9f))
            )
            assertTrue("Lower volume failed for '$cmd': ${out.message}", out.success)
            assertTrue("Volume should decrease for '$cmd'", vm.currentProject.value.settings.musicFileVolume < before)
        }

        // Mute / Unmute / Undo / Redo / Preview / Export / NewProject
        var lastRoute = ""
        val nav: (String) -> Unit = { lastRoute = it }
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("মিউট করো"), floatArrayOf(0.9f))).success)
        assertEquals(0f, vm.currentProject.value.settings.musicFileVolume, 0.001f)
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("undo"), floatArrayOf(0.9f))).success)
        assertTrue(vm.currentProject.value.settings.musicFileVolume > 0f)
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("redo"), floatArrayOf(0.9f))).success)
        assertEquals(0f, vm.currentProject.value.settings.musicFileVolume, 0.001f)
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("preview দেখাও"), floatArrayOf(0.9f)), onNavigate = nav).success)
        assertEquals("preview", lastRoute)
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("export"), floatArrayOf(0.9f)), onNavigate = nav).success)
        assertEquals("export", lastRoute)
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("show scene 99"), floatArrayOf(0.9f))).success.not())
        assertTrue(vm.executeVoiceCommandResult(VoiceRecognitionResult(listOf("notun project toiri koro"), floatArrayOf(0.9f))).success)
        assertNotNull(vm.lastVoiceTrace.value)
        advanceUntilIdle()
        println("MULTILINGUAL_PARITY_OK | lastTrace=${vm.lastVoiceTrace.value}")
    }

    @Test
    fun `50 cycle continuous voice loop barge in emergency stop and manual retry work cleanly`() {
        var sessionCounter = 0
        var activeStopCalls = 0
        var bargeInCalls = 0
        var ttsSpeaking = true
        var lastOnDetailed: ((VoiceRecognitionResult) -> Unit)? = null
        val executed = mutableListOf<String>()
        val seenSessions = mutableSetOf<Int>()

        val fakeAdapter = object : VoiceInputAdapter {
            override fun isAvailable(): Boolean = true
            override fun startListening(
                languageTag: String,
                onStarting: () -> Unit,
                onListening: () -> Unit,
                onPartialResult: (String) -> Unit,
                onRmsChanged: (Float) -> Unit,
                onLanguageFallback: (String) -> Unit,
                onProcessing: () -> Unit,
                onResult: (String) -> Unit,
                onError: (String) -> Unit
            ) {}

            override fun startListeningDetailed(
                languageTag: String,
                longDictationMode: Boolean,
                onStarting: () -> Unit,
                onListening: () -> Unit,
                onSpeechDetected: () -> Unit,
                onPartialResult: (String) -> Unit,
                onRmsChanged: (Float) -> Unit,
                onLanguageFallback: (String) -> Unit,
                onProcessing: () -> Unit,
                onDetailedResult: (VoiceRecognitionResult) -> Unit,
                onError: (String) -> Unit,
                onStructuredError: ((VoiceSessionError) -> Unit)?
            ) {
                sessionCounter++
                seenSessions.add(sessionCounter)
                onStarting()
                onListening()
                lastOnDetailed = onDetailedResult
            }

            override fun stop() {
                activeStopCalls++
                lastOnDetailed = null
            }
        }

        var showDialog = true
        composeRule.setContent {
            GolpokarTheme {
                if (showDialog) {
                    VoiceCommandDialog(
                        onDismiss = { showDialog = false },
                        onBeforeListen = {
                            bargeInCalls++
                            ttsSpeaking = false
                        },
                        isTtsSpeaking = { ttsSpeaking },
                        voiceInputFactory = { _: Context -> fakeAdapter },
                        onExecuteRecognition = { rec, _ ->
                            val (res, trace) = VoiceCommandParser.evaluateRecognition(rec)
                            val ok = res.isSuccess
                            if (ok) executed.add(rec.topTranscript)
                            VoiceCommandOutcome(
                                success = ok,
                                message = if (ok) "OK:${rec.topTranscript}" else (res.exceptionOrNull()?.message ?: "ERR"),
                                trace = trace.copy(executed = ok, safetyStatus = if (ok) "EXECUTED" else trace.safetyStatus)
                            )
                        }
                    )
                }
            }
        }

        // Enable continuous loop — Automatic Mode MUST auto-start exactly 1 listener immediately
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Auto-enable must start exactly 1 listener", 1, sessionCounter)

        // Run 50 sequential voice cycles alternating commands
        val commands = listOf("নতুন প্রজেক্ট তৈরি করো", "scene dui dekhao", "lower the volume", "preview দেখাও", "undo")

        for (cycle in 1..50) {
            assertNotNull("Cycle $cycle missing active listener callback", lastOnDetailed)
            val cmd = commands[(cycle - 1) % commands.size]
            val cb = lastOnDetailed!!
            val sid = sessionCounter
            composeRule.runOnIdle {
                cb(
                    VoiceRecognitionResult(
                        matches = listOf(cmd),
                        confidences = floatArrayOf(0.91f),
                        speechDetected = true,
                        peakRmsDb = 6.2f,
                        sessionId = sid
                    )
                )
            }
            // Wait past 400ms + 600ms release gap for auto-restart
            composeRule.mainClock.advanceTimeBy(1200L)
            composeRule.waitForIdle()
            if (cycle == 1) {
                composeRule.onNodeWithTag("voice_cmd_trace").performScrollTo().assertIsDisplayed()
            }
        }

        assertEquals("Expected exactly 50 executed commands", 50, executed.size)
        assertTrue("Expected barge-in before every session", bargeInCalls >= 50)
        assertTrue("Expected unique session per cycle", seenSessions.size >= 50)

        // Emergency stop must cancel pending restart job so mic NEVER restarts spontaneously
        val sessionsBeforeStop = sessionCounter
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick() // stop active mic
        composeRule.mainClock.advanceTimeBy(3000L)
        composeRule.waitForIdle()
        assertEquals("Mic restarted after emergency stop!", sessionsBeforeStop, sessionCounter)
        assertTrue("stop() must have been called", activeStopCalls >= 1)

        // Manual retry of the exact same command immediately after MUST succeed (not blocked as duplicate)
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick() // disable auto loop for clean manual test
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            lastOnDetailed?.invoke(VoiceRecognitionResult(listOf("undo"), floatArrayOf(0.92f), true, 6f, sessionId = sessionCounter))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            lastOnDetailed?.invoke(VoiceRecognitionResult(listOf("undo"), floatArrayOf(0.92f), true, 6f, sessionId = sessionCounter))
        }
        composeRule.waitForIdle()
        assertEquals("Manual repeat was wrongly deduplicated!", 52, executed.size)
        println("VOICE_50_CYCLE_OK | cycles=50 executed=${executed.size} sessions=${seenSessions.size} bargeIn=$bargeInCalls stops=$activeStopCalls")
    }
}
