package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceCommandRecognizer
import com.example.engine.VoiceInputAdapter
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarVoiceHarness200Test {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms.add(it) }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        Dispatchers.resetMain()
        db.close()
    }

    private class FakeMicController(
        var available: Boolean = true
    ) : VoiceInputAdapter {
        var startCount = 0
        var stopCount = 0
        var lastLangTag = ""
        var onStartingCb: (() -> Unit)? = null
        var onListeningCb: (() -> Unit)? = null
        var onPartialCb: ((String) -> Unit)? = null
        var onRmsCb: ((Float) -> Unit)? = null
        var onFallbackCb: ((String) -> Unit)? = null
        var onProcessingCb: (() -> Unit)? = null
        var onResultCb: ((String) -> Unit)? = null
        var onErrorCb: ((String) -> Unit)? = null

        override fun isAvailable(): Boolean = available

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
        ) {
            startCount++
            lastLangTag = languageTag
            onStartingCb = onStarting
            onListeningCb = onListening
            onPartialCb = onPartialResult
            onRmsCb = onRmsChanged
            onFallbackCb = onLanguageFallback
            onProcessingCb = onProcessing
            onResultCb = onResult
            onErrorCb = onError
            if (!available) {
                onError("এই ডিভাইসে Speech Recognition সেবা পাওয়া যায়নি।")
                return
            }
            onStarting()
            onListening()
        }

        override fun stop() {
            stopCount++
        }

        fun emitPartial(text: String) { onPartialCb?.invoke(text) }
        fun emitRms(db: Float) { onRmsCb?.invoke(db) }
        fun emitFallback(lang: String) { onFallbackCb?.invoke(lang) }
        fun emitProcessing() { onProcessingCb?.invoke() }
        fun emitFinal(text: String) { onResultCb?.invoke(text) }
        fun emitError(code: Int) { onErrorCb?.invoke(VoiceCommandRecognizer.mapErrorMessage(code)) }
    }

    private class FakeLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun stubAi() = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ) = Result.failure<CartoonProject>(IllegalStateException("offline"))
        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
            Result.failure<CartoonScene>(IllegalStateException("offline"))
        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException("offline"))
        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException("offline"))
    }

    private fun recordingVoice(
        ready: Boolean = true,
        hasBn: Boolean = true,
        hasEn: Boolean = true
    ): Triple<VoiceProvider, MutableList<Pair<String, String>>, AtomicInteger> {
        val spoken = mutableListOf<Pair<String, String>>()
        val stops = AtomicInteger(0)
        val vp = object : VoiceProvider {
            override val status: StateFlow<VoiceStatus> = MutableStateFlow(
                VoiceStatus(ready, hasBn, hasEn, if (ready) "Ready" else "Not ready")
            )
            override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {
                spoken.add(text to language)
            }
            override fun stop() { stops.incrementAndGet() }
            override suspend fun synthesizeToWav(
                text: String, language: String, speed: Float, pitch: Float, outputFile: File
            ) = Result.failure<Float>(IllegalStateException("JVM"))
            override fun release() {}
        }
        return Triple(vp, spoken, stops)
    }

    @Test
    fun voiceHarness_45PointBanglaBanglishEnglishAndSafetyMatrix_verifiesActualStateMutations() = runTest {
        val (vp, spoken, _) = recordingVoice(ready = true, hasBn = true, hasEn = true)
        val vm = track(StudioViewModel(app, repo, stubAi(), vp))
        val navLog = mutableListOf<String>()
        var passed = 0
        var total = 0

        suspend fun check(label: String, block: suspend () -> Boolean) {
            total++
            assertTrue("Voice case failed: $label", block())
            passed++
        }

        // 1-2: Silence / whitespace / punctuation / noise
        check("empty_silence") { !vm.executeVoiceCommandOutcome("").success }
        check("whitespace_only") { !vm.executeVoiceCommandOutcome("     ").success }
        check("punctuation_noise") { !vm.executeVoiceCommandOutcome("??? ... !!!").success }
        check("hum_noise") { !vm.executeVoiceCommandOutcome("hmm uhh aaa").success }
        check("too_short") { !vm.executeVoiceCommandOutcome("ok").success }

        // 3: Casual speech false-trigger rejection
        check("casual_tv_light") { !vm.executeVoiceCommandOutcome("আজকে খুব আলো পড়ছে").success }
        check("casual_tv_happy") { !vm.executeVoiceCommandOutcome("আমি আজ খুব খুশি").success }
        check("casual_screenshot") { !vm.executeVoiceCommandOutcome("screenshot নাও").success }
        check("casual_scene_ref_not_duration") {
            val beforeDur = vm.currentProject.value.scenes[0].durationOverrideSec
            val out = vm.executeVoiceCommandOutcome("scene 2")
            !out.success && vm.currentProject.value.scenes[0].durationOverrideSec == beforeDur
        }

        // 4: Negation safety gates
        check("negated_save_bn") { !vm.executeVoiceCommandOutcome("প্রজেক্ট সেভ করো না").success }
        check("negated_delete_bn") { !vm.executeVoiceCommandOutcome("project delete করো না", confirmed = true).success }
        check("negated_delete_en") { !vm.executeVoiceCommandOutcome("don't delete project", confirmed = true).success }
        check("negated_camera_banglish") { !vm.executeVoiceCommandOutcome("camera closeup koro na").success }
        check("negated_mute_en") { !vm.executeVoiceCommandOutcome("do not mute").success }

        // 5: Banglish end-to-end state mutations
        check("banglish_notun_project") {
            val oldId = vm.currentProject.value.id
            vm.executeVoiceCommandOutcome("notun project banao", true).success &&
                vm.currentProject.value.id != oldId
        }
        check("banglish_drishyo_jog") {
            val before = vm.currentProject.value.scenes.size
            vm.executeVoiceCommandOutcome("notun drishyo jog koro", true).success &&
                vm.currentProject.value.scenes.size == before + 1
        }
        check("banglish_drishyo_kopy") {
            val before = vm.currentProject.value.scenes.size
            vm.executeVoiceCommandOutcome("drishyo kopy koro", true).success &&
                vm.currentProject.value.scenes.size == before + 1
        }
        check("banglish_caption_bondho") {
            vm.executeVoiceCommandOutcome("caption bondho koro", true).success &&
                !vm.currentProject.value.settings.captionOn
        }
        check("banglish_caption_chalu") {
            vm.executeVoiceCommandOutcome("caption chalu koro", true).success &&
                vm.currentProject.value.settings.captionOn
        }
        check("banglish_lighting_golden") {
            vm.executeVoiceCommandOutcome("lighting golden koro", true).success &&
                vm.currentProject.value.scenes[vm.selectedSceneIndex.value].lighting == "golden"
        }
        check("banglish_style_anime") {
            vm.executeVoiceCommandOutcome("style anime koro", true).success &&
                vm.currentProject.value.settings.visualStyle == "anime"
        }
        check("banglish_weather_brishti") {
            vm.executeVoiceCommandOutcome("weather brishti dao", true).success &&
                vm.currentProject.value.scenes[vm.selectedSceneIndex.value].moodId == "rain"
        }
        check("banglish_bg_gram") {
            vm.executeVoiceCommandOutcome("background gram dao", true).success &&
                vm.currentProject.value.scenes[vm.selectedSceneIndex.value].locationId == "village"
        }
        check("banglish_bg_nodi") {
            vm.executeVoiceCommandOutcome("background nodi dao", true).success &&
                vm.currentProject.value.scenes[vm.selectedSceneIndex.value].locationId == "river"
        }
        check("banglish_volume_85") {
            vm.executeVoiceCommandOutcome("volume 85", true).success &&
                kotlin.math.abs(vm.currentProject.value.settings.musicFileVolume - 0.85f) < 0.01f
        }
        check("banglish_mute_memory_unmute") {
            val m1 = vm.executeVoiceCommandOutcome("shobdo bondho koro", true).success
            val vMuted = vm.currentProject.value.settings.musicFileVolume
            val m2 = vm.executeVoiceCommandOutcome("mute off", true).success
            val vRestored = vm.currentProject.value.settings.musicFileVolume
            m1 && vMuted == 0f && m2 && kotlin.math.abs(vRestored - 0.85f) < 0.01f
        }
        check("banglish_volume_barao_komao") {
            val up = vm.executeVoiceCommandOutcome("volume barao", true).success
            val v1 = vm.currentProject.value.settings.musicFileVolume
            val down = vm.executeVoiceCommandOutcome("volume komao", true).success
            val v2 = vm.currentProject.value.settings.musicFileVolume
            up && down && v1 > v2
        }
        check("negative_volume_rejected") {
            val before = vm.currentProject.value.settings.musicFileVolume
            !vm.executeVoiceCommandOutcome("volume -20", true).success &&
                vm.currentProject.value.settings.musicFileVolume == before
        }

        // 6: Character extraction + word numbers + collisions
        check("bangla_name_character_extract") {
            val ok = vm.executeVoiceCommandOutcome("রাজু নামে নতুন চরিত্র যোগ করো", true).success
            ok && vm.currentProject.value.characters.any { it.name == "রাজু" }
        }
        check("word_number_scene_duration_bn") {
            vm.executeVoiceCommandOutcome("দৃশ্য পাঁচ সেকেন্ড করো", true).success &&
                kotlin.math.abs(vm.currentProject.value.scenes[vm.selectedSceneIndex.value].durationOverrideSec - 5f) < 0.01f
        }
        check("word_number_video_duration_en") {
            val scenes = vm.currentProject.value.scenes.size
            vm.executeVoiceCommandOutcome("video one minute", true).success &&
                kotlin.math.abs(vm.currentProject.value.scenes[0].durationOverrideSec - (60f / scenes)) < 0.5f
        }
        check("voice_preview_maps_to_tts_not_char_voice") {
            VoiceCommandParser.parse("voice preview").getOrNull() == VoiceCommand.PreviewTts
        }
        check("preview_vs_review_collision") {
            val p = vm.executeVoiceCommandOutcome("preview দেখাও", true, onNavigate = { navLog.add(it) })
            val r = vm.executeVoiceCommandOutcome("review দেখাও", true, onNavigate = { navLog.add(it) })
            p.success && r.success && navLog.takeLast(2) == listOf("preview", "review")
        }
        check("banglish_nav_home_preview_export") {
            navLog.clear()
            vm.executeVoiceCommandOutcome("home e jao", true, onNavigate = { navLog.add(it) })
            vm.executeVoiceCommandOutcome("preview dekhao", true, onNavigate = { navLog.add(it) })
            vm.executeVoiceCommandOutcome("export koro", true, onNavigate = { navLog.add(it) })
            navLog == listOf("home", "preview", "export")
        }
        check("long_command_capped_safely") {
            val huge = "camera closeup " + "খুব বড় কমান্ড ".repeat(250)
            val res = vm.executeVoiceCommandOutcome(huge, true)
            res.success && vm.voiceCommandHistory.value.first().rawText.length <= 100
        }
        check("history_and_tts_spoken") {
            vm.voiceCommandHistory.value.size == 20 && spoken.isNotEmpty()
        }

        // 7: Destructive safety gates
        check("destructive_delete_project_requires_confirm") {
            val out = vm.executeVoiceCommandOutcome("project delete", confirmed = false)
            !out.success && out.requiresConfirmation
        }
        check("destructive_delete_scene_requires_confirm") {
            val out = vm.executeVoiceCommandOutcome("scene delete", confirmed = false)
            !out.success && out.requiresConfirmation
        }
        check("destructive_delete_char_requires_confirm") {
            val out = vm.executeVoiceCommandOutcome("character delete", confirmed = false)
            !out.success && out.requiresConfirmation
        }
        check("destructive_regen_scene_requires_confirm") {
            val out = vm.executeVoiceCommandOutcome("scene regenerate", confirmed = false)
            !out.success && out.requiresConfirmation
        }
        check("destructive_regen_story_requires_confirm") {
            val out = vm.executeVoiceCommandOutcome("story regenerate", confirmed = false)
            !out.success && out.requiresConfirmation
        }

        // 8: Mixed Bangla-English + story shorten/expand
        check("mixed_bn_en_story_edit_shorten_expand") {
            val e = vm.executeVoiceCommandOutcome("গল্প পরিবর্তন One day একটি ছেলে বাজারে গেল। সে বই কিনল। তারপর বাড়ি ফিরল। তারপর ঘুমাল।", true).success
            val beforeLen = vm.currentProject.value.fullStory.length
            val s = vm.executeVoiceCommandOutcome("golpo choto koro", true).success
            val midLen = vm.currentProject.value.fullStory.length
            val x = vm.executeVoiceCommandOutcome("golpo boro koro", true).success
            e && s && x && midLen < beforeLen && vm.currentProject.value.fullStory.length >= midLen
        }

        // 9: Verify Room DB persistence after voice save command
        check("room_db_persisted_after_voice_save") {
            vm.executeVoiceCommandOutcome("project rename ভয়েস টেস্ট গল্প", true)
            vm.executeVoiceCommandOutcome("প্রজেক্ট সেভ করো", true)
            advanceUntilIdle()
            val id = vm.currentProject.value.id
            var reloaded: CartoonProject? = null
            repeat(25) {
                reloaded = repo.loadProject(id)
                if (reloaded?.name == "ভয়েস টেস্ট গল্প") return@repeat
                Thread.sleep(20)
            }
            reloaded?.name == "ভয়েস টেস্ট গল্প"
        }

        // 10: Undo / Redo via Banglish voice
        check("banglish_undo_redo") {
            vm.executeVoiceCommandOutcome("caption bondho koro", true)
            val off = !vm.currentProject.value.settings.captionOn
            vm.executeVoiceCommandOutcome("undo koro", true)
            val restored = vm.currentProject.value.settings.captionOn
            vm.executeVoiceCommandOutcome("redo koro", true)
            val redone = !vm.currentProject.value.settings.captionOn
            off && restored && redone
        }

        println("VOICE_HARNESS_MATRIX: $passed/$total PASS (${(passed * 100) / total}%)")
        assertEquals(total, passed)
    }

    @Test
    fun voiceDialog_fakeMicPipeline_handlesPartialRmsFallbackRepeatBargeInBackgroundAndPermissionErrors() = runTest {
        val fakeMic = FakeMicController(available = true)
        val lifecycleOwner = FakeLifecycleOwner().apply {
            registry.currentState = Lifecycle.State.RESUMED
        }
        val (vp, spoken, stopCalls) = recordingVoice(ready = true, hasBn = true, hasEn = true)
        val vm = track(StudioViewModel(app, repo, stubAi(), vp))
        val ttsActive = AtomicBoolean(false)

        // Grant RECORD_AUDIO permission in Robolectric shadow
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                GolpokarTheme {
                    VoiceCommandDialog(
                        onDismiss = {},
                        onBeforeListen = { vm.stopPlaybackForVoiceInput() },
                        commandHistory = vm.voiceCommandHistory.value,
                        ttsResponseEnabled = true,
                        isTtsSpeaking = { ttsActive.get() },
                        voiceInputFactory = { fakeMic },
                        onExecuteCommand = { text, confirmed ->
                            vm.executeVoiceCommandOutcome(text, confirmed)
                        }
                    )
                }
            }
        }

        // Tap mic -> barge-in stops TTS/playback -> listening starts -> RMS bar visible
        composeRule.onNodeWithTag("voice_cmd_mic_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, fakeMic.startCount)
        assertTrue("Barge-in must call voiceProvider.stop()", stopCalls.get() >= 1)
        composeRule.onNodeWithTag("voice_cmd_rms_bar").assertIsDisplayed()

        // Stream partial result & RMS level + language fallback notice
        composeRule.runOnIdle {
            fakeMic.emitRms(7.5f)
            fakeMic.emitFallback("en-US")
            fakeMic.emitPartial("camera close")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_cmd_partial").assertIsDisplayed()
        composeRule.onNodeWithTag("voice_cmd_status").assertIsDisplayed()

        // Final transcript executes real ViewModel mutation (camera -> closeup)
        composeRule.runOnIdle {
            fakeMic.emitProcessing()
            fakeMic.emitFinal("camera closeup koro")
        }
        composeRule.waitForIdle()
        assertEquals("closeup", vm.currentProject.value.scenes[0].cameraAngle)
        assertTrue(spoken.isNotEmpty())
        composeRule.onNodeWithTag("voice_cmd_result").performScrollTo().assertIsDisplayed()

        // Manual retry by clicking mic again MUST succeed (not silently blocked by auto-loop echo guard)
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick()
        composeRule.runOnIdle { fakeMic.emitFinal("camera closeup koro") }
        composeRule.waitForIdle()
        assertEquals("closeup", vm.currentProject.value.scenes[0].cameraAngle)
        composeRule.onNodeWithTag("voice_cmd_result").performScrollTo().assertIsDisplayed()

        // App moving to background (ON_PAUSE) stops the microphone immediately!
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick()
        val stopsBeforePause = fakeMic.stopCount
        composeRule.runOnIdle {
            lifecycleOwner.registry.currentState = Lifecycle.State.STARTED
        }
        composeRule.waitForIdle()
        assertTrue("ON_PAUSE must stop active microphone", fakeMic.stopCount > stopsBeforePause)

        // Recognizer error codes surface distinct non-empty Bangla messages
        composeRule.onNodeWithTag("voice_cmd_mic_button").performScrollTo().performClick()
        composeRule.runOnIdle { fakeMic.emitError(SpeechRecognizer.ERROR_NETWORK) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_cmd_error").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun voiceDialog_recognizerUnavailableAndErrorCodeMapping_reportHonestly() {
        val codes = listOf(
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            12,
            13,
            14,
            999
        )
        codes.forEach { code ->
            val msg = VoiceCommandRecognizer.mapErrorMessage(code)
            assertTrue("Error code $code must produce meaningful message", msg.length >= 10)
        }

        val unavailableMic = FakeMicController(available = false)
        var capturedError = ""
        unavailableMic.startListening(
            onListening = {},
            onResult = {},
            onError = { capturedError = it }
        )
        assertTrue(capturedError.contains("পাওয়া যায়নি"))
    }

    @Test
    fun voiceDialog_missingBanglaTtsPack_refusesBothPreviewTtsAndSpokenConfirmation() = runTest {
        val (vp, spoken, _) = recordingVoice(ready = true, hasBn = false, hasEn = true)
        val vm = track(StudioViewModel(app, repo, stubAi(), vp))
        val previewOut = vm.executeVoiceCommandOutcome("read aloud", true)
        assertFalse("PreviewTts must NOT fake success when Bangla TTS pack is missing", previewOut.success)
        assertTrue(previewOut.message.contains("বাংলা TTS"))
        assertTrue("No Bangla preview audio should be dispatched", spoken.isEmpty())

        val cmdOut = vm.executeVoiceCommandOutcome("ক্যাপশন বন্ধ করো", true)
        assertTrue(cmdOut.success)
        assertTrue("Spoken Bangla confirmation must NOT be sent when Bangla pack is missing", spoken.isEmpty())
    }
}
