package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiOrchestrator
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.LocalOfflineKeywordAdapter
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
import com.example.domain.ProjectSettings
import com.example.engine.AudioFocusState
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioSessionController
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.CallState
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.FocusPurpose
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceRecognitionResult
import com.example.ui.components.VoiceLoopPolicy
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Permanent 4-Layer Zero-Trust Validation & Prevention Suite:
 * 1. 100+ Realistic Bangla / Banglish / English / Mixed / Noisy / Negated Voice Scenarios
 * 2. Real 5-Minute (300s) Multi-Character Cartoon Story End-to-End Pipeline (Real Audio Mix + Real Frames + QC + SRT)
 * 3. Red-Team / Adversarial Breakage & Boundary Tests
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GolpokarZeroTrustPreventionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()
    private val tempFiles = mutableListOf<File>()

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
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        Dispatchers.resetMain()
        db.close()
        CartoonCanvasRenderer.clearImageCache()
    }

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms += it }

    private fun fakeVoice(
        ready: Boolean = true,
        hasBangla: Boolean = true,
        hasEnglish: Boolean = true,
        onSpeak: (String) -> Unit = {}
    ): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(
            VoiceStatus(ready, hasBangla, hasEnglish, if (ready) "Ready" else "Not ready")
        )
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) = onSpeak(text)
        override fun stop() {}
        override suspend fun synthesizeToWav(
            text: String, language: String, speed: Float, pitch: Float, outputFile: File
        ): Result<Float> = Result.failure(IllegalStateException("Unavailable on JVM"))
        override fun release() {}
    }

    private fun stubAiForRegen(targetLocation: String = "coxs"): StoryAiProvider = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = Result.failure(IllegalStateException("Offline"))

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> = Result.success(
            CartoonScene(
                id = project.scenes[sceneIndex].id,
                sceneNumber = sceneIndex + 1,
                locationId = targetLocation,
                castIds = listOf(project.characters.first().id),
                dialogues = listOf(
                    DialogueLine(
                        speakerId = project.characters.first().id,
                        text = "নতুন জেনারেট করা সংলাপ।"
                    )
                )
            )
        )

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.success("নতুন সংলাপ।")
        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.success(CharacterProfile(name = "নতুন চরিত্র"))
        override suspend fun suggestBackgroundId(storyContext: String) = Result.success(targetLocation)
        override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("Title")
    }

    private fun writeSpeechToneWav(file: File, sampleRate: Int = 8000, durationSec: Float = 2.0f, freqHz: Double = 240.0): File {
        val sampleCount = (sampleRate * durationSec).toInt().coerceAtLeast(100)
        val dataBytes = sampleCount * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(1.toShort()) // PCM
        buf.putShort(1.toShort()) // mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2.toShort())
        buf.putShort(16.toShort())
        buf.put("data".toByteArray())
        buf.putInt(dataBytes)
        for (i in 0 until sampleCount) {
            val t = i.toDouble() / sampleRate.toDouble()
            // Modulated speech-like envelope so waveform/lip-sync sees real dynamic energy
            val env = 0.25 + 0.75 * abs(sin(2.0 * PI * 3.0 * t))
            val sample = (sin(2.0 * PI * freqHz * t) * 0.65 * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buf.putShort(sample.toShort())
        }
        file.writeBytes(buf.array())
        tempFiles += file
        return file
    }

    // =========================================================================
    // LAYER 2: 110+ REALISTIC MULTILINGUAL VOICE SCENARIO MATRIX
    // =========================================================================

    @Test
    fun realisticVoiceScenarioMatrix_110PlusUtterances_observedAndVerified() {
        data class Case(val text: String, val expectSuccess: Boolean, val check: (VoiceCommand?) -> Boolean, val label: String)

        val cases = listOf(
            // --- Project lifecycle (Bangla / Banglish / English) ---
            Case("নতুন প্রজেক্ট তৈরি করো", true, { it is VoiceCommand.NewProject }, "bn_new_proj"),
            Case("notun project banao", true, { it is VoiceCommand.NewProject }, "bl_new_proj"),
            Case("create new project", true, { it is VoiceCommand.NewProject }, "en_new_proj"),
            Case("সেভ করো", true, { it is VoiceCommand.SaveProject }, "bn_save"),
            Case("project save koro", true, { it is VoiceCommand.SaveProject }, "bl_save"),
            Case("save this project", true, { it is VoiceCommand.SaveProject }, "en_save"),
            Case("প্রজেক্ট কপি করো", true, { it is VoiceCommand.DuplicateProject }, "bn_dup_proj"),
            Case("duplicate project", true, { it is VoiceCommand.DuplicateProject }, "en_dup_proj"),
            Case("project rename আমার প্রথম গল্প", true, { it is VoiceCommand.RenameProject }, "mix_rename"),
            Case("প্রজেক্ট মুছো", true, { it is VoiceCommand.DeleteProject }, "bn_del_proj"),
            Case("delete project", true, { it is VoiceCommand.DeleteProject }, "en_del_proj"),
            Case("export project", true, { it is VoiceCommand.ExportProject }, "en_export"),
            Case("এক্সপোর্ট করো", true, { it is VoiceCommand.Navigate && it.route == "export" }, "bn_export"),
            Case("import project", true, { it is VoiceCommand.ImportProject }, "en_import"),

            // --- Editing / Undo / Redo ---
            Case("undo", true, { it is VoiceCommand.Undo }, "en_undo"),
            Case("আনডু করো", true, { it is VoiceCommand.Undo }, "bn_undo"),
            Case("আগের অবস্থায় ফিরে যাও", true, { it is VoiceCommand.Undo }, "bn_undo_phrase"),
            Case("redo", true, { it is VoiceCommand.Redo }, "en_redo"),
            Case("রিডু করো", true, { it is VoiceCommand.Redo }, "bn_redo"),

            // --- Scene operations & numbering (digits + words) ---
            Case("নতুন দৃশ্য যোগ করো", true, { it is VoiceCommand.AddScene }, "bn_add_scene"),
            Case("add scene", true, { it is VoiceCommand.AddScene }, "en_add_scene"),
            Case("notun scene dao", true, { it is VoiceCommand.AddScene }, "bl_add_scene"),
            Case("দৃশ্য মুছো", true, { it is VoiceCommand.DeleteScene }, "bn_del_scene"),
            Case("delete scene", true, { it is VoiceCommand.DeleteScene }, "en_del_scene"),
            Case("দৃশ্য কপি করো", true, { it is VoiceCommand.DuplicateScene }, "bn_dup_scene"),
            Case("duplicate scene", true, { it is VoiceCommand.DuplicateScene }, "en_dup_scene"),
            Case("সিন দুই দেখাও", true, { (it as? VoiceCommand.SelectScene)?.sceneNumber == 2 }, "bn_word_sel2"),
            Case("scene dui dekhao", true, { (it as? VoiceCommand.SelectScene)?.sceneNumber == 2 }, "bl_word_sel2"),
            Case("show scene two", true, { (it as? VoiceCommand.SelectScene)?.sceneNumber == 2 }, "en_word_sel2"),
            Case("show scene 3", true, { (it as? VoiceCommand.SelectScene)?.sceneNumber == 3 }, "en_digit_sel3"),
            Case("scene 2", false, { true }, "safety_bare_scene_ref"),
            Case("দৃশ্য ৪ দেখাও", true, { (it as? VoiceCommand.SelectScene)?.sceneNumber == 4 }, "bn_digit_sel4"),
            Case("scene 2 এর দৈর্ঘ্য 5 সেকেন্ড করো", true, { (it as? VoiceCommand.SetSceneDuration)?.seconds == 5f }, "mix_dur_unit"),
            Case("দৃশ্য 2 এর দৈর্ঘ্য 5 করো", true, { (it as? VoiceCommand.SetSceneDuration)?.seconds == 5f }, "bn_dur_unitless"),
            Case("set duration 8 seconds", true, { (it as? VoiceCommand.SetSceneDuration)?.seconds == 8f }, "en_dur_8"),
            Case("ভিডিওটা এক মিনিট করো", true, { (it as? VoiceCommand.SetVideoDuration)?.targetTotalSeconds == 60f }, "bn_vid_1min"),
            Case("ভিডিওটা ৫ মিনিট করো", true, { (it as? VoiceCommand.SetVideoDuration)?.targetTotalSeconds == 300f }, "bn_vid_5min"),
            Case("make video 2 minutes", true, { (it as? VoiceCommand.SetVideoDuration)?.targetTotalSeconds == 120f }, "en_vid_2min"),
            Case("sceneটা ছোট করো", true, { it is VoiceCommand.ShortenScene }, "mix_shorten_scene"),
            Case("পরের দৃশ্য", true, { (it as? VoiceCommand.MoveScene)?.delta == 1 }, "bn_next_scene"),
            Case("আগের দৃশ্য", true, { (it as? VoiceCommand.MoveScene)?.delta == -1 }, "bn_prev_scene"),
            Case("move scene right", true, { (it as? VoiceCommand.MoveScene)?.delta == 1 }, "en_move_right"),
            Case("move scene left", true, { (it as? VoiceCommand.MoveScene)?.delta == -1 }, "en_move_left"),

            // --- Story generation & episode continuation ---
            Case("একটা ৫ মিনিটের বাংলা কার্টুন গল্প বানাও", true, { (it as? VoiceCommand.CreateStoryFromPrompt)?.durationMinutes == 5f }, "bn_5min_story"),
            Case("একটা আধা মিনিটের গল্প বানাও", true, { (it as? VoiceCommand.CreateStoryFromPrompt)?.durationMinutes == 0.5f }, "bn_half_min_story"),
            Case("একটা দেড় মিনিটের গল্প বানাও", true, { (it as? VoiceCommand.CreateStoryFromPrompt)?.durationMinutes == 1.5f }, "bn_1_5_min_story"),
            Case("make a 3 minute funny cartoon story", true, { (it as? VoiceCommand.CreateStoryFromPrompt)?.durationMinutes == 3f }, "en_3min_story"),
            Case("পরের পর্ব বানাও", true, { it is VoiceCommand.ContinueNextEpisode }, "bn_next_ep"),
            Case("continue next episode", true, { it is VoiceCommand.ContinueNextEpisode }, "en_next_ep"),
            Case("পুরো গল্প আবার বানাও", true, { it is VoiceCommand.RegenerateStory }, "bn_regen_story"),
            Case("regenerate scene", true, { it is VoiceCommand.RegenerateScene }, "en_regen_scene"),
            Case("গল্প ছোট করো", true, { it is VoiceCommand.ShortenStory }, "bn_shorten_story"),
            Case("গল্প বড় করো", true, { it is VoiceCommand.ExpandStory }, "bn_expand_story"),

            // --- Character & Voice ---
            Case("character create রফিক", true, { it is VoiceCommand.CreateCharacter }, "mix_char_create"),
            Case("নতুন চরিত্র বানাও মিনা", true, { it is VoiceCommand.CreateCharacter }, "bn_char_create"),
            Case("delete character", true, { it is VoiceCommand.DeleteCharacter }, "en_char_del"),
            Case("এই মেয়েটার voice change করো", true, { it is VoiceCommand.ChangeCharacterVoice }, "mix_girl_voice"),
            Case("বাচ্চার গলা দাও", true, { it is VoiceCommand.ChangeCharacterVoice }, "bn_child_voice"),
            Case("voice preview", true, { it is VoiceCommand.PreviewTts }, "en_tts_preview"),
            Case("ছেলেটাকে হাসাও", true, { it is VoiceCommand.SetAction }, "bn_laugh_action"),
            Case("সব character-এর dialogue একটু natural করো", true, { it is VoiceCommand.PolishDialogues }, "mix_polish_dl"),
            Case("dialogue সবাইকে স্বাগতম", true, { it is VoiceCommand.AddDialogue }, "mix_add_dl"),
            Case("সংলাপ: চলো বাড়ি যাই", true, { it is VoiceCommand.AddDialogue }, "bn_songlap_colon"),

            // --- Background, Mood, Weather, Lighting, Camera, Style ---
            Case("classroom background set koro", true, { (it as? VoiceCommand.ChangeBackground)?.locationId == "classroom" }, "bl_classroom"),
            Case("sokal background set koro", true, { it is VoiceCommand.ChangeBackground }, "bl_sokal"),
            Case("এখানে বৃষ্টি দাও", true, { (it as? VoiceCommand.SetWeather)?.moodId == "rain" }, "bn_rain"),
            Case("দৃশ্য ২-এ বৃষ্টি দাও", true, { (it as? VoiceCommand.SetWeather)?.sceneNumber == 2 }, "bn_scene2_rain"),
            Case("এই scene টা একটু cinematic করো", true, { it is VoiceCommand.SetLighting }, "mix_cinematic"),
            Case("scene 2 close up koro", true, { it is VoiceCommand.SetCamera }, "bl_scene2_closeup"),
            Case("anime style দাও", true, { (it as? VoiceCommand.SetVisualStyle)?.visualStyle == "anime" }, "mix_anime"),
            Case("3d style করো", true, { (it as? VoiceCommand.SetVisualStyle)?.visualStyle == "3d" }, "mix_3d_style"),
            Case("cartoon style", true, { (it as? VoiceCommand.SetVisualStyle)?.visualStyle == "cartoon2d" }, "en_cartoon"),
            Case("transition crossfade", true, { it is VoiceCommand.SetTransition }, "en_transition"),
            Case("subtitle চালু করো", true, { (it as? VoiceCommand.ToggleCaption)?.enabled == true }, "bn_caption_on"),
            Case("caption off", true, { (it as? VoiceCommand.ToggleCaption)?.enabled == false }, "en_caption_off"),
            Case("add prop boat", true, { (it as? VoiceCommand.AddProp)?.propId == "boat" }, "en_prop"),
            Case("add sticker star", true, { it is VoiceCommand.AddSticker }, "en_sticker"),

            // --- Audio, SFX, BGM, Volume, Mute ---
            Case("সাউন্ড এফেক্ট বুম দাও", true, { (it as? VoiceCommand.SetSfx)?.sfxId == "boom" }, "bn_sfx_boom"),
            Case("sfx explosion", true, { (it as? VoiceCommand.SetSfx)?.sfxId == "explosion" }, "en_sfx_exp"),
            Case("সাউন্ড এফেক্ট ডিং", true, { (it as? VoiceCommand.SetSfx)?.sfxId == "ding" }, "bn_sfx_ding"),
            Case("bgm folk দাও", true, { (it as? VoiceCommand.SetBgm)?.bgmMood == "folk" }, "mix_bgm_folk"),
            Case("music off", true, { (it as? VoiceCommand.SetBgm)?.bgmMood == "none" }, "en_bgm_off"),
            Case("ভলিউম বাড়াও", true, { (it as? VoiceCommand.AdjustVolume)?.delta ?: 0f > 0f }, "bn_vol_up"),
            Case("ভলিউম কমাও", true, { (it as? VoiceCommand.AdjustVolume)?.delta ?: 0f < 0f }, "bn_vol_down"),
            Case("volume komao", true, { (it as? VoiceCommand.AdjustVolume)?.delta ?: 0f < 0f }, "bl_vol_down"),
            Case("lower the volume", true, { (it as? VoiceCommand.AdjustVolume)?.delta ?: 0f < 0f }, "en_vol_down"),
            Case("volume 60", true, { (it as? VoiceCommand.AdjustVolume)?.absolute == 0.6f }, "en_vol_60"),
            Case("mute", true, { (it as? VoiceCommand.ToggleMute)?.muted == true }, "en_mute"),
            Case("unmute", true, { (it as? VoiceCommand.ToggleMute)?.muted == false }, "en_unmute"),
            Case("মিউট করো", true, { (it as? VoiceCommand.ToggleMute)?.muted == true }, "bn_mute"),

            // --- Navigation & Playback (all standalone intents implemented end-to-end) ---
            Case("preview দেখাও", true, { it is VoiceCommand.Navigate }, "bn_nav_preview"),
            Case("home", true, { it is VoiceCommand.Navigate }, "en_nav_home"),
            Case("editor", true, { it is VoiceCommand.Navigate }, "en_nav_editor"),
            Case("history", true, { it == VoiceCommand.Navigate("history") }, "en_nav_history"),
            Case("settings", true, { it == VoiceCommand.Navigate("settings") }, "en_nav_settings"),
            Case("হোম পেজে যাও", true, { it is VoiceCommand.Navigate }, "bn_nav_home"),
            Case("প্রিভিউ দেখাও", true, { it is VoiceCommand.Navigate }, "bn_nav_preview2"),
            Case("হিস্ট্রি দেখাও", true, { it == VoiceCommand.Navigate("history") }, "bn_nav_history"),
            Case("play", true, { it == VoiceCommand.PlayPlayback }, "en_voice_play"),
            Case("pause", true, { it == VoiceCommand.PausePlayback }, "en_voice_pause"),
            Case("stop", true, { it == VoiceCommand.StopPlayback }, "en_voice_stop"),
            Case("বন্ধ করো", true, { it == VoiceCommand.StopPlayback }, "bn_voice_stop"),

            // --- Negations, casual prose, substring traps & invalid inputs (MUST reject or protect!) ---
            Case("প্রজেক্ট delete করো না", false, { true }, "neg_del_proj"),
            Case("scene delete করো না", false, { true }, "neg_del_scene"),
            Case("mute করো না", false, { true }, "neg_mute"),
            Case("export করো না", false, { true }, "neg_export"),
            Case("এইটা save করো না", false, { true }, "neg_save"),
            Case("আমি আজ প্রজেক্ট নিয়ে কথা বলছি", false, { true }, "casual_today"),
            Case("কাল scene তৈরি করব", false, { true }, "casual_kal"),
            Case("mute শব্দটা আমি জানি", false, { true }, "casual_meta"),
            Case("export কীভাবে হয়?", false, { true }, "casual_question"),
            Case("golden sunset house", false, { true }, "casual_en_nouns"),
            Case("জীবন background set koro", true, { (it as? VoiceCommand.ChangeBackground)?.locationId != "sundarban" }, "trap_jibon"),
            Case("celebrate mood set koro", false, { true }, "trap_celebrate_no_night"),
            Case("songlap আমি যাবো না", true, { it is VoiceCommand.AddDialogue }, "trap_songlap_safe"),
            Case("ভলিউম -20", false, { true }, "invalid_neg_vol"),
            Case("", false, { true }, "empty_str"),
            Case("   ", false, { true }, "blank_str"),
            Case("...", false, { true }, "punct_only"),
            Case("uhh umm hmm", false, { true }, "filler_noise"),
            Case("আহ উম", false, { true }, "bn_filler_noise")
        )

        assertTrue("Expected at least 100 realistic voice scenarios, got ${cases.size}", cases.size >= 100)

        val failures = mutableListOf<String>()
        var observedPass = 0
        for (c in cases) {
            val res = VoiceCommandParser.parse(c.text)
            val cmd = res.getOrNull()
            val ok = if (c.expectSuccess) {
                res.isSuccess && c.check(cmd)
            } else {
                res.isFailure
            }
            if (ok) {
                observedPass++
            } else {
                failures += "[${c.label}] input='${c.text}' expectSuccess=${c.expectSuccess} actual=$res"
            }
        }
        println("OBSERVED VOICE MATRIX: $observedPass / ${cases.size} passed")
        if (failures.isNotEmpty()) {
            println("VOICE MATRIX FAILURES:\n" + failures.joinToString("\n"))
        }
        assertTrue(
            "Voice matrix had ${failures.size} failures out of ${cases.size}:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }

    @Test
    fun realisticVoiceConfidenceAndNoiseRejections() {
        val lowConf = VoiceRecognitionResult(listOf("delete project"), floatArrayOf(0.25f), speechDetected = true, peakRmsDb = 5f)
        val (resLow, traceLow) = VoiceCommandParser.evaluateRecognition(lowConf)
        assertTrue("Low-confidence destructive command must be rejected", resLow.isFailure)
        assertFalse(traceLow.executed)

        val noSpeech = VoiceRecognitionResult(listOf("mute"), floatArrayOf(0.95f), speechDetected = false, peakRmsDb = -2f)
        val (resNoise, traceNoise) = VoiceCommandParser.evaluateRecognition(noSpeech)
        assertTrue("Background noise without speechDetected must be rejected", resNoise.isFailure)
        assertFalse(traceNoise.executed)
    }

    // =========================================================================
    // LAYER 3: REAL 5-MINUTE (300s) STORY END-TO-END PIPELINE TEST
    // =========================================================================

    @Test
    fun realFiveMinuteBanglaStory_endToEndPipeline_mixFramesTimelineSrtQc() {
        // 1. Parse exact human prompt
        val parsed = NaturalStoryPromptParser.parse("একটা ৫ মিনিটের বাংলা কার্টুন গল্প বানাও। দুইজন বন্ধু গ্রামে ঘুরতে যাবে।")
        assertEquals(5.0f, parsed.config.storyLengthMinutes, 0.05f)
        assertEquals("Bangla", parsed.config.language)
        assertEquals("cartoon2d", parsed.config.visualStyle)
        assertTrue(parsed.isFullStoryBrief)

        // 2. Build realistic 5-minute (15 scenes x 20s = 300s) Bangla production with REAL PCM WAV speech files
        val chars = listOf(
            CharacterProfile(id = "ch_raju", name = "রাজু", voiceType = "child", voicePitch = 1.15f, shirtColorHex = "#2E86DE"),
            CharacterProfile(id = "ch_mina", name = "মিনা", voiceType = "female", voicePitch = 1.05f, shirtColorHex = "#E84393"),
            CharacterProfile(id = "ch_dadu", name = "দাদু", voiceType = "elder", voicePitch = 0.85f, shirtColorHex = "#27AE60")
        )
        val locs = listOf("village", "school", "forest", "river", "market", "home", "classroom", "coxs")
        val moods = listOf("morning", "noon", "evening", "rain", "sunset")
        val cameras = listOf("wide", "medium", "closeup", "establishing", "side_track")
        val moves = listOf("static", "pan_right", "dolly_in", "tracking", "zoom_in")
        val sfxOptions = listOf("none", "birds", "boom", "chime", "whoosh", "pop")
        val ambOptions = listOf("none", "birds", "river", "forest", "nature")

        val sampleRate = 8000
        val scenes = (1..15).map { idx ->
            val sp1 = chars[(idx - 1) % chars.size]
            val sp2 = chars[idx % chars.size]
            val wav1 = writeSpeechToneWav(File.createTempFile("z5_s${idx}_a", ".wav"), sampleRate, durationSec = 4.5f, freqHz = 220.0 + idx * 12)
            val wav2 = writeSpeechToneWav(File.createTempFile("z5_s${idx}_b", ".wav"), sampleRate, durationSec = 4.5f, freqHz = 280.0 + idx * 8)
            CartoonScene(
                id = "sc_$idx",
                sceneNumber = idx,
                title = "দৃশ্য $idx",
                durationOverrideSec = 20f,
                locationId = locs[(idx - 1) % locs.size],
                moodId = moods[(idx - 1) % moods.size],
                lighting = if (idx % 3 == 0) "warm" else "natural",
                castIds = listOf(sp1.id, sp2.id),
                primarySpeakerId = sp1.id,
                primaryAction = if (idx % 2 == 0) "walk" else "talk",
                cameraAngle = cameras[(idx - 1) % cameras.size],
                cameraMovement = moves[(idx - 1) % moves.size],
                transition = if (idx == 1) "none" else "crossfade",
                sfxId = sfxOptions[idx % sfxOptions.size],
                ambientSound = ambOptions[idx % ambOptions.size],
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_${idx}_1",
                        speakerId = sp1.id,
                        text = "চলো ${sp2.name}, আজ আমরা নতুন কিছু শিখি।",
                        emotion = "happy",
                        audioPath = wav1.absolutePath,
                        audioDurationSec = 4.5f,
                        pauseAfterSec = 0.6f
                    ),
                    DialogueLine(
                        id = "dl_${idx}_2",
                        speakerId = sp2.id,
                        text = "দারুণ! আমি খুব খুশি, চলো শুরু করি।",
                        emotion = "happy",
                        audioPath = wav2.absolutePath,
                        audioDurationSec = 4.5f,
                        pauseAfterSec = 0.6f
                    )
                )
            )
        }
        val project = ProjectCodec.normalize(
            CartoonProject(
                id = "five_min_ztrust",
                name = "৫ মিনিটের কার্টুন গল্প",
                title = "গ্রামের নতুন অভিযান",
                concept = "রাজু ও মিনার ৫ মিনিটের শিক্ষামূলক অভিযান",
                characters = chars,
                scenes = scenes,
                settings = ProjectSettings(visualStyle = "cartoon2d", bgmMood = "calm", duckBgmOnSpeech = true, captionOn = true),
                aiConfig = parsed.config
            )
        )

        // 3. Codec round-trip integrity
        val json = ProjectCodec.toJson(project)
        val restored = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(3, restored.characters.size)
        assertEquals(15, restored.scenes.size)
        assertEquals(300f, restored.totalDurationSec, 0.5f)

        // 4. Authoritative Timeline consistency (Voice <-> Scene <-> Total Duration)
        val timeline = AuthoritativeTimelineBuilder.build(restored)
        assertEquals(300f, timeline.totalDurationSec, 0.5f)
        assertEquals("Zero overlaps expected across 5-min timeline", 0, timeline.overlapCount)
        assertEquals("Zero scene gaps expected across 5-min timeline", 0, timeline.timelineGapCount)
        assertEquals("Zero orphan speakers expected", 0, timeline.orphanSpeakerCount)
        assertEquals(30, timeline.allDialogues.size)

        // 5. SRT captions strictly monotonic & non-overlapping across 300s
        val srt = ProjectCodec.buildSrt(restored)
        val srtRanges = Regex("(\\d{2}:\\d{2}:\\d{2},\\d{3}) --> (\\d{2}:\\d{2}:\\d{2},\\d{3})")
            .findAll(srt)
            .map { parseSrtMs(it.groupValues[1]) to parseSrtMs(it.groupValues[2]) }
            .toList()
        assertEquals("Expected 30 SRT subtitle entries", 30, srtRanges.size)
        for (i in 1 until srtRanges.size) {
            assertTrue("SRT cue overlap at #$i: ${srtRanges[i - 1]} vs ${srtRanges[i]}", srtRanges[i - 1].second <= srtRanges[i].first)
        }
        assertTrue("Final SRT cue must finish inside 300s", srtRanges.last().second <= 300_000L)

        // 6. Narration <-> Visual Sync audit
        val syncMismatches = NarrationVisualSyncEngine.auditProjectAlignment(restored)
        println("OBSERVED 5-MIN SYNC MISMATCHES: ${syncMismatches.size}")

        // 7. QualityCheckEngine honest inspection
        val qc = QualityCheckEngine.inspectProject(restored)
        println("OBSERVED 5-MIN QC: score=${qc.score} blocking=${qc.blockingCount} warnings=${qc.warningCount}")
        assertEquals("Zero blocking QC issues expected for valid 5-min project: ${qc.checks}", 0, qc.blockingCount)

        // 8. REAL 5-minute PCM audio mix at 8kHz (2,400,000 samples = 300s real DSP!)
        val mix = AudioMixRenderer.mixProjectToPcm16(restored, sampleRate = sampleRate)
        assertEquals(300f, mix.durationSec, 1.0f)
        assertEquals("All 30 speech clips must be mixed", 30, mix.dialogueClipsMixed)
        assertEquals("Zero missing audio clips expected", 0, mix.missingAudioClips)
        assertTrue("Mix must contain BGM", mix.hasBgm)
        assertTrue("Mix must contain SFX", mix.sfxCount >= 1)
        assertTrue("Mix must contain ambient sound", mix.ambientCount >= 1)
        var sumSq = 0.0
        var peak = 0
        for (s in mix.samples) {
            val a = abs(s.toInt())
            if (a > peak) peak = a
            sumSq += s.toDouble() * s.toDouble()
        }
        val rms = sqrt(sumSq / mix.samples.size) / Short.MAX_VALUE
        println("OBSERVED 5-MIN MIX: samples=${mix.samples.size} peak=$peak rms=${"%.4f".format(rms)} pitchShifted=${mix.pitchShiftedClips}")
        assertTrue("5-min audio mix must not be silent (rms=$rms)", rms > 0.01)
        assertTrue("5-min audio mix must stay finite and non-zero peak", peak > 500)

        // 9. REAL Canvas Frame Rendering for start/mid/end scenes
        val bmp = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            listOf(0, 7, 14).forEach { sIdx ->
                CartoonCanvasRenderer.renderFrame(
                    canvas = canvas,
                    width = 270,
                    height = 480,
                    project = restored,
                    scene = restored.scenes[sIdx],
                    localTimeSec = 2.0f,
                    sceneDurationSec = 20f
                )
            }
        } finally {
            bmp.recycle()
        }
    }

    // =========================================================================
    // LAYER 3 & RED-TEAM: ADVERSARIAL BREAKAGE & 64-BUG REGRESSION LOCKS
    // =========================================================================

    @Test
    fun redTeam_compoundDestructiveCommand_neverPartiallyMutatesBeforeConfirm() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAiForRegen(), fakeVoice()))
        advanceUntilIdle()
        val initialCount = vm.currentProject.value.scenes.size
        val outcome = vm.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো আর দৃশ্য মুছো", confirmed = false)
        assertTrue("Compound destructive command must ask confirmation", outcome.requiresConfirmation)
        assertFalse("Must NOT execute before confirmation", outcome.success)
        assertEquals(
            "Clause 1 (AddScene) must NOT mutate project before confirmation!",
            initialCount,
            vm.currentProject.value.scenes.size
        )
    }

    @Test
    fun redTeam_duplicateProject_stripsRepeatedSuffixAndResetsExportState() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAiForRegen(), fakeVoice()))
        advanceUntilIdle()
        val original = vm.currentProject.value.copy(
            name = "আমার গল্প (কপি) (কপি)",
            lastExportedVideoPath = "/fake/exported.mp4",
            lastExportedAtMs = 123456789L,
            lastThumbnailPath = "/fake/thumb.jpg",
            lastQualityScore = 95,
            exportStatus = "exported"
        )
        repo.saveProject(original)
        vm.duplicateProject(original)
        advanceUntilIdle()
        var copyEntity = db.projectDao().observeAll().first()
            .firstOrNull { it.id != original.id && it.name.startsWith("আমার গল্প") }
        val deadlineMs = System.currentTimeMillis() + 2_000L
        while (copyEntity == null && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(25L)
            advanceUntilIdle()
            copyEntity = db.projectDao().observeAll().first()
                .firstOrNull { it.id != original.id && it.name.startsWith("আমার গল্প") }
        }
        assertNotNull("Duplicated project must be saved", copyEntity)
        val copy = repo.loadProject(copyEntity!!.id)!!
        assertEquals("আমার গল্প (কপি)", copy.name)
        assertEquals("", copy.lastExportedVideoPath)
        assertEquals(0L, copy.lastExportedAtMs)
        assertEquals("", copy.lastThumbnailPath)
        assertEquals(-1, copy.lastQualityScore)
        assertEquals("draft", copy.exportStatus)
    }

    @Test
    fun redTeam_regenerateScene_warnsWhenRecordedAudioIsReplaced() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAiForRegen("coxs"), fakeVoice()))
        advanceUntilIdle()
        val wav = writeSpeechToneWav(File.createTempFile("rec_warn", ".wav"), 8000, 1.0f)
        vm.updateScene(0) { sc ->
            sc.copy(
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_rec",
                        speakerId = vm.currentProject.value.characters.first().id,
                        text = "রেকর্ড করা সংলাপ",
                        audioPath = wav.absolutePath,
                        audioDurationSec = 1.0f
                    )
                )
            )
        }
        vm.regenerateScene(0, "beach")
        advanceUntilIdle()
        val toast = vm.toastMessage.value.orEmpty()
        assertTrue("Expected warning about replaced recorded audio, got: '$toast'", toast.contains("সতর্কতা") || toast.contains("প্রতিস্থাপিত"))
    }

    @Test
    fun redTeam_rapidVoiceBurstAndAudioSessionCallInterruptRecovery() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAiForRegen(), fakeVoice()))
        advanceUntilIdle()
        val startScenes = vm.currentProject.value.scenes.size
        repeat(10) { assertTrue(vm.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো", true).success) }
        assertEquals(startScenes + 10, vm.currentProject.value.scenes.size)
        repeat(5) { assertTrue(vm.executeVoiceCommandOutcome("undo", true).success) }
        assertEquals(startScenes + 5, vm.currentProject.value.scenes.size)
        repeat(3) { assertTrue(vm.executeVoiceCommandOutcome("redo", true).success) }
        assertEquals(startScenes + 8, vm.currentProject.value.scenes.size)

        // AudioSessionController adversarial call + BT + focus thrashing
        val ctrl = AudioSessionController()
        var callStopped = 0
        var resumedAfterCall = 0
        ctrl.onCallInterruptStopAll = { callStopped++ }
        ctrl.onCallEndedRecovery = { if (it) resumedAfterCall++ }

        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, true)
        ctrl.onCallStateChanged(CallState.RINGING)
        assertEquals(1, callStopped)
        assertFalse("Must block new TTS during phone call", ctrl.prepareFocusRequest(FocusPurpose.TTS))
        ctrl.onCallStateChanged(CallState.IN_CALL)
        ctrl.onCallStateChanged(CallState.IDLE)
        assertEquals(1, resumedAfterCall)
        assertEquals(AudioFocusState.NONE, ctrl.snapshot.value.focusState)
    }

    @Test
    fun redTeam_storagePathTraversal_aiCircuitBreaker_andCorruptJsonSafety() = runBlocking {
        // Path traversal neutralized
        val escaped = repo.writeExportText("../../evil", "safe")
        try {
            assertEquals("evil.txt", escaped.name)
            assertTrue("File must stay inside exports dir", escaped.canonicalPath.contains("exports"))
        } finally {
            escaped.delete()
        }

        // Blank trailing extension defaults to .txt
        val blankExt = repo.writeExportText("notes.", "hello")
        try {
            assertEquals("notes.txt", blankExt.name)
        } finally {
            blankExt.delete()
        }

        // Corrupt & truncated JSON rejected honestly
        assertTrue(ProjectCodec.fromJson("{corrupt").isFailure)
        assertTrue(ProjectCodec.fromJson("").isFailure)

        // Firebase AI helper hardening: prose + markdown fence + NaN + ambiguous chars
        val wrapped = "Here is the JSON:\n```json\n{\"title\":\"ফেন্স\"}\n```\nHope this helps!"
        assertEquals("{\"title\":\"ফেন্স\"}", FirebaseAiStoryProvider.stripMarkdownFences(wrapped))
        assertEquals(0.4f, FirebaseAiStoryProvider.finiteIn(Double.NEGATIVE_INFINITY, 0.1f, 0.9f, 0.4f), 0.0001f)
        val dupChars = listOf(
            CharacterProfile(id = "c1", name = "রহিম ভাই"),
            CharacterProfile(id = "c2", name = "রহিম চাচা")
        )
        assertNull(
            "Ambiguous partial name must return null instead of guessing wrong speaker",
            FirebaseAiStoryProvider.findCharacterByName(dupChars, "রহিম")
        )

        // AiOrchestrator error classification
        val orch = AiOrchestrator(LocalOfflineKeywordAdapter())
        assertFalse(orch.isNonRetryableError(IllegalStateException("timeout after 404 ms")))
        assertTrue(orch.isNonRetryableError(IllegalStateException("HTTP 401 unauthorized")))
        assertTrue(orch.isNonRetryableError(IllegalStateException("App Check token invalid")))

        // Lifecycle state machine lock
        val paused = VoiceLoopPolicy.nextLifecyclePausedAuto(Lifecycle.Event.ON_PAUSE, false, true, false, true)
        val stopped = VoiceLoopPolicy.nextLifecyclePausedAuto(Lifecycle.Event.ON_STOP, paused, true, false, false)
        assertTrue(stopped)
        assertFalse(VoiceLoopPolicy.nextLifecyclePausedAuto(Lifecycle.Event.ON_RESUME, stopped, true, false, false))
    }

    private fun parseSrtMs(ts: String): Long {
        val p = ts.split(":", ",")
        return p[0].toLong() * 3_600_000L + p[1].toLong() * 60_000L + p[2].toLong() * 1_000L + p[3].toLong()
    }
}
