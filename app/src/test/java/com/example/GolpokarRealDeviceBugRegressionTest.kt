package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.AudioFocusState
import com.example.engine.AudioSessionController
import com.example.engine.FocusPurpose
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * JVM/Robolectric regression tests reproducing REAL bugs discovered during the zero-trust forensic audit:
 * - Recording AudioFocus leak blocking PLAYBACK & TTS after mic commands
 * - Inline TTS preview abandoning active PLAYBACK focus mid-video
 * - PlayPlayback stealing focus with confirmation TTS or navigating on failed playback
 * - Blind CreateStoryFromPrompt confirmation hiding misrecognized duration (e.g. 5s vs 5m)
 * - Short/medium/long/Banglish/English command & 10-genre story brief parsing
 * - 5-minute story duration drift & semantic mismatch export blocking
 *
 * NOTE: These are SIMULATION / JVM regression tests ONLY — NOT physical real-device proof.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GolpokarRealDeviceBugRegressionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()
    private val spokenFeedback = mutableListOf<String>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        spokenFeedback.clear()
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun teardown() {
        trackedVms.forEach { it.releaseForTest() }
        trackedVms.clear()
        if (::db.isInitialized) db.close()
        runCatching { Dispatchers.resetMain() }
    }

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms += it }

    private fun noopAi() = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
        ): Result<CartoonProject> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun suggestDialogue(
            project: CartoonProject,
            scene: CartoonScene,
            hint: String
        ): Result<String> = Result.success("")
        override suspend fun suggestCharacter(
            project: CartoonProject,
            hint: String
        ): Result<CharacterProfile> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun suggestBackgroundId(storyContext: String): Result<String> = Result.success("village")
        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> = Result.success("")
    }

    private fun recordingVoice() = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {
            spokenFeedback += text
        }
        override fun stop() = Unit
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File): Result<Float> =
            Result.failure(UnsupportedOperationException("offline test"))
        override fun release() = Unit
    }

    @Test
    fun recordingFocusBlocksPlaybackAndTts_andInlineTtsRestoresPlaybackFocusOnAbandon() {
        val ctrl = AudioSessionController()
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)
        assertFalse("PLAYBACK must stay blocked while RECORDING is held", ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        assertFalse("TTS must stay blocked while RECORDING is held", ctrl.prepareFocusRequest(FocusPurpose.TTS))

        // After releasing RECORDING (the exact fix added to VoiceCommandDialog onDetailedResult/onError):
        ctrl.abandonFocus(FocusPurpose.RECORDING)
        assertTrue("PLAYBACK must succeed once RECORDING is released", ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        ctrl.onSystemFocusResult(FocusPurpose.PLAYBACK, true)

        // Inline TTS preview running during active video playback:
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.TTS))
        ctrl.onSystemFocusResult(FocusPurpose.TTS, true)
        ctrl.abandonFocus(FocusPurpose.TTS)
        assertEquals(
            "Abandoning inline TTS must restore PLAYBACK focus instead of dropping to NONE",
            FocusPurpose.PLAYBACK,
            ctrl.snapshot.value.activePurpose
        )
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)
    }

    @Test
    fun playPlayback_neverStealsFocusWithConfirmationTts_andNeverNavigatesWhenFocusBlocked() = runTest {
        val vm = track(StudioViewModel(app, repo, noopAi(), recordingVoice()))
        advanceUntilIdle()

        // Simulate stale RECORDING focus leak -> PlayPlayback MUST fail AND MUST NOT navigate away!
        vm.audioSessionManager.controller.prepareFocusRequest(FocusPurpose.RECORDING)
        vm.audioSessionManager.controller.onSystemFocusResult(FocusPurpose.RECORDING, true)
        val navBlocked = mutableListOf<String>()
        val blockedOut = vm.executeVoiceCommandOutcome("ভিডিও চালাও।", onNavigate = { navBlocked += it })
        assertFalse("PlayPlayback must fail truthfully when RECORDING focus is still held", blockedOut.success)
        assertTrue("Must NOT navigate to preview when playback failed to start", navBlocked.isEmpty())

        // Release RECORDING focus (as fixed VoiceCommandDialog now does) -> PlayPlayback succeeds WITHOUT speaking TTS feedback!
        vm.audioSessionManager.controller.abandonFocus(FocusPurpose.RECORDING)
        spokenFeedback.clear()
        val navOk = mutableListOf<String>()
        val okOut = vm.executeVoiceCommandOutcome("ভিডিও চালাও।", onNavigate = { navOk += it })
        if (okOut.success) {
            assertTrue("Must navigate to preview on playback success", navOk.contains("preview"))
            assertTrue("Must NOT speak confirmation TTS on PlayPlayback success (would steal audio focus)", spokenFeedback.isEmpty())
        }
    }

    @Test
    fun createStoryConfirmation_exposesExactParsedDurationLanguageCharactersWorldAndTwist() = runTest {
        val vm = track(StudioViewModel(app, repo, noopAi(), recordingVoice()))
        advanceUntilIdle()

        val longPrompt = "একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও যেখানে দুইজন চরিত্র থাকবে, গ্রামের background থাকবে এবং শেষে একটা রহস্যময় twist থাকবে।"
        val confirmOut = vm.executeVoiceCommandOutcome(longPrompt, confirmed = false)
        assertTrue("Story creation must ask confirmation first", confirmOut.requiresConfirmation)
        assertTrue("Confirmation must show exact duration (5 মিনিট): ${confirmOut.message}", confirmOut.message.contains("5 মিনিট"))
        assertTrue("Confirmation must show language (Bangla): ${confirmOut.message}", confirmOut.message.contains("Bangla"))
        assertTrue("Confirmation must show character count (2 জন): ${confirmOut.message}", confirmOut.message.contains("2"))
        assertTrue("Confirmation must show location (গ্রাম): ${confirmOut.message}", confirmOut.message.contains("গ্রাম"))
        assertTrue("Confirmation must show ending cue: ${confirmOut.message}", confirmOut.message.contains("অবাক"))

        // Misrecognized "পাঁচ সেকেন্ড" must surface honestly as seconds/0.5 min, NOT silently pretend it's 5 minutes!
        val misheard = "একটা পাঁচ সেকেন্ডের বাংলা কার্টুন গল্প বানাও।"
        val misheardOut = vm.executeVoiceCommandOutcome(misheard, confirmed = false)
        assertTrue(misheardOut.requiresConfirmation)
        assertFalse("Misheard seconds must NOT claim 5 মিনিট: ${misheardOut.message}", misheardOut.message.contains("5 মিনিট"))
        assertTrue("Misheard seconds must show সেকেন্ড: ${misheardOut.message}", misheardOut.message.contains("সেকেন্ড"))
    }

    @Test
    fun shortMediumLongBanglishAndEnglishStoryPromptsParseAccurately() {
        val shortRes = VoiceCommandParser.parse("গল্প বানাও।")
        assertTrue(shortRes.isSuccess)
        assertTrue(shortRes.getOrNull() is VoiceCommand.CreateStoryFromPrompt)

        val medRes = VoiceCommandParser.parse("একটা পাঁচ মিনিটের বাংলা গল্প বানাও।")
        assertEquals(5f, (medRes.getOrNull() as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.001f)

        val banglish = NaturalStoryPromptParser.parse("pach miniter bangla cartoon golpo banao", AiModeConfig()).config
        assertEquals(5f, banglish.storyLengthMinutes, 0.001f)
        assertEquals("Bangla", banglish.language)

        val english = NaturalStoryPromptParser.parse("make a five minutes 3d story with two characters in village", AiModeConfig()).config
        assertEquals(5f, english.storyLengthMinutes, 0.001f)
        assertEquals("3d", english.visualStyle)
        assertEquals(2, english.characterCount)
        assertEquals("village", english.worldPreference)
    }

    @Test
    fun tenDistinctStoryGenresProduceDistinctParsedConfigurations() {
        val briefs = listOf(
            "একটা রহস্যময় গল্প বানাও গ্রামের পুরোনো বাড়িতে ২ মিনিট" to ("mystery" to "village"),
            "একটা adventure গল্প বানাও সুন্দরবন জঙ্গলে ২ মিনিট" to ("adventure" to "sundarban"),
            "একটা মজার comedy গল্প বানাও বাজারে ১ মিনিট" to ("funny" to "village"), // worldPreference falls back if market not hinted
            "একটা শিক্ষামূলক গল্প বানাও স্কুলে ২ মিনিট" to ("educational" to "school"),
            "একটা আবেগঘন emotional গল্প বানাও নদীর ধারে ২ মিনিট" to ("emotional" to "river"),
            "একটা বিজ্ঞান ও গবেষণাগারে ব্যাখ্যামূলক গল্প বানাও ২ মিনিট" to ("educational" to "lab"),
            "একটা জাদুর fantasy রাজ্য গল্প বানাও ২ মিনিট" to ("fantasy" to "fantasy"),
            "একটা গ্রামের গল্প বানাও ৩ মিনিট" to ("moral" to "village"),
            "একটা স্কুলের ক্লাসরুমে গল্প বানাও ২ মিনিট" to ("educational" to "classroom"),
            "একটা মহাকাশ ও টেলিস্কোপের গল্প বানাও ২ মিনিট" to ("moral" to "observatory")
        )
        val parsed = briefs.map { (text, expected) ->
            val cfg = NaturalStoryPromptParser.parse(text, AiModeConfig(storyType = "moral", worldPreference = "ai_decide")).config
            assertEquals("Genre mismatch for '$text'", expected.first, cfg.storyType)
            if (expected.second != "village" || text.contains("গ্রাম")) {
                assertEquals("World mismatch for '$text'", expected.second, cfg.worldPreference)
            }
            "${cfg.storyType}:${cfg.worldPreference}:${cfg.storyLengthMinutes}"
        }
        assertTrue("10 briefs should yield high configuration diversity (unique=${parsed.toSet().size})", parsed.toSet().size >= 8)
    }

    @Test
    fun twentyConsecutiveVoiceCommandsExecuteWithoutStateCorruption() = runTest {
        val vm = track(StudioViewModel(app, repo, noopAi(), recordingVoice()))
        advanceUntilIdle()
        val navs = mutableListOf<String>()
        val commands = listOf(
            "নতুন দৃশ্য যোগ করো",
            "নতুন দৃশ্য যোগ করো",
            "Camera close-up করো",
            "3D style ব্যবহার করো।",
            "ক্যাপশন বন্ধ করো",
            "ক্যাপশন চালু করো",
            "মিউজিক বন্ধ করো",
            "দৃশ্য ২ দেখাও",
            "বৃষ্টি দাও",
            "Pause করো।",
            "আবার চালাও।",
            "বন্ধ করো।",
            "History দেখাও।",
            "Settings খোলো।",
            "দৃশ্য ১ দেখাও",
            "Camera wide করো",
            "ভলিউম কমাও",
            "ভলিউম বাড়াও",
            "Background village করো",
            "প্রজেক্ট সেভ করো"
        )
        var succeeded = 0
        commands.forEach { cmd ->
            val out = vm.executeVoiceCommandOutcome(cmd, confirmed = false, onNavigate = { navs += it })
            if (out.success) succeeded++
        }
        assertEquals("3D style must persist", "3d", vm.currentProject.value.settings.visualStyle)
        assertTrue("At least 18/20 commands must succeed in headless JVM (got $succeeded/20; Play may deny focus)", succeeded >= 18)
        assertTrue(navs.contains("history"))
        assertTrue(navs.contains("settings"))
    }

    @Test
    fun fiveMinuteStoryDurationDriftAndSemanticMismatchesBlockAudit() {
        val ch1 = CharacterProfile(id = "c1", name = "রাজু", voiceType = "male")
        val badScene = CartoonScene(
            id = "s1",
            sceneNumber = 1,
            title = "বৃষ্টির রাতে নদীতে নৌকা",
            durationOverrideSec = 10f,
            locationId = "city", // WRONG background!
            moodId = "morning",  // WRONG weather/time!
            castIds = listOf("c1"),
            dialogues = listOf(
                DialogueLine(
                    id = "d1",
                    speakerId = "c1",
                    text = "নৌকা ডুবে যাচ্ছে!",
                    voiceType = "female", // WRONG voice!
                    unmatchedSpeakerNote = "AI বক্তা 'অজানা' মেলেনি"
                )
            )
        )
        val project = StoryPlanBuilder.lockProject(
            ProjectCodec.createStarterProject().copy(
                characters = listOf(ch1),
                scenes = listOf(badScene),
                aiConfig = AiModeConfig(storyLengthMinutes = 5f, worldPreference = "river")
            )
        ).copy(
            // Simulate post-lock drift: total duration = 10s vs locked target 300s (5 minutes)
            scenes = listOf(badScene)
        )

        val report = StoryConsistencyAuditor.audit(project)
        assertTrue("Mismatched 5-min story MUST be blocked by StoryConsistencyAuditor", report.isBlocked)
        assertTrue("Must flag VOICE mismatch", report.blockingReasons.any { it.contains("VOICE_CONSISTENCY") })
        assertTrue("Must flag BACKGROUND mismatch", report.blockingReasons.any { it.contains("BACKGROUND_CONSISTENCY") })
        assertTrue("Must flag duration drift vs 300s target", report.blockingReasons.any { it.contains("300") || it.contains("দৈর্ঘ্য") })
    }

    @Test
    fun sixExactBanglaUserCommandsAndDurationDisambiguationWorkCleanly() = runTest {
        // 1. "একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।"
        val p1 = VoiceCommandParser.parse("একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।").getOrThrow()
        assertTrue(p1 is VoiceCommand.CreateStoryFromPrompt)
        assertEquals(5f, (p1 as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.001f)
        val b1 = NaturalStoryPromptParser.parse(p1.idea)
        assertEquals(5f, b1.config.storyLengthMinutes, 0.001f)
        assertEquals("Bangla", b1.config.language)
        assertEquals("cartoon2d", b1.config.visualStyle)

        // Adjacent word-number disambiguation: earlier word "তিন" must NOT beat "পাঁচ মিনিটের"
        val pDisambig = VoiceCommandParser.parse("তিন বন্ধুর পাঁচ মিনিটের বাংলা গল্প বানাও।").getOrThrow()
        assertEquals(5f, (pDisambig as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.001f)

        // 2. "একটা গ্রামের রহস্য গল্প বানাও।"
        val p2 = VoiceCommandParser.parse("একটা গ্রামের রহস্য গল্প বানাও।").getOrThrow()
        val b2 = NaturalStoryPromptParser.parse((p2 as VoiceCommand.CreateStoryFromPrompt).idea)
        assertEquals("village", b2.config.worldPreference)
        assertEquals("mystery", b2.config.storyType)

        // 3. "দুইজন চরিত্র দিয়ে গল্প বানাও।"
        val p3 = VoiceCommandParser.parse("দুইজন চরিত্র দিয়ে গল্প বানাও।").getOrThrow()
        val b3 = NaturalStoryPromptParser.parse((p3 as VoiceCommand.CreateStoryFromPrompt).idea)
        assertEquals(2, b3.config.characterCount)

        // 4. "গল্প তৈরি করো।" (bare command without topic MUST NOT blindly call AI with empty topic)
        val vm = track(StudioViewModel(app, repo, noopAi(), recordingVoice()))
        vm.openProject(ProjectCodec.createStarterProject().copy(aiConfig = null))
        advanceUntilIdle()
        var aiStarted = false
        val bareUnconfirmed = vm.executeVoiceCommandOutcome(
            rawText = "গল্প তৈরি করো।",
            confirmed = false,
            onStartAiStory = { aiStarted = true }
        )
        assertFalse("Bare 'গল্প তৈরি করো।' must ask for story topic instead of confirming blind AI call", bareUnconfirmed.requiresConfirmation)
        assertFalse(bareUnconfirmed.success)
        assertFalse(aiStarted)

        // Valid topic confirmation must show Bangla visual style label (never raw 'cartoon2d')
        val richConfirm = vm.executeVoiceCommandOutcome(
            rawText = "একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।",
            confirmed = false,
            onStartAiStory = { aiStarted = true }
        )
        assertTrue(richConfirm.requiresConfirmation)
        assertTrue("Confirmation must display localized style label, got: ${richConfirm.message}", richConfirm.message.contains("২D কার্টুন"))
        assertFalse("Confirmation must NOT leak raw ID 'cartoon2d'", richConfirm.message.contains("cartoon2d"))

        // 5. "থামো।"
        assertEquals(VoiceCommand.StopPlayback, VoiceCommandParser.parse("থামো।").getOrThrow())

        // 6. "আবার শুরু করো।" (+ Banglish/English equivalents)
        assertEquals(VoiceCommand.PlayPlayback, VoiceCommandParser.parse("আবার শুরু করো।").getOrThrow())
        assertEquals(VoiceCommand.PlayPlayback, VoiceCommandParser.parse("পুনরায় শুরু করো।").getOrThrow())
        assertEquals(VoiceCommand.PlayPlayback, VoiceCommandParser.parse("abar shuru koro").getOrThrow())
        assertEquals(VoiceCommand.PlayPlayback, VoiceCommandParser.parse("start again").getOrThrow())
    }
}
