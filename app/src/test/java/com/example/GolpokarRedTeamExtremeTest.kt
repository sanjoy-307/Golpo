package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiOrchestrator
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ProjectEntity
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarRedTeamExtremeTest {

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

    private fun stubVoice() = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "Stub"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("no tts in jvm"))
        override fun release() {}
    }

    private fun stubVideo(delayMs: Long = 0L) = object : VideoRenderEngine {
        override suspend fun renderProjectToMp4(
            project: CartoonProject,
            outputFile: File,
            onProgress: (Float, String) -> Unit,
            isCancelled: () -> Boolean
        ): Result<String> {
            if (delayMs > 0) delay(delayMs)
            return if (isCancelled()) Result.failure(InterruptedException("cancelled"))
            else {
                outputFile.parentFile?.mkdirs()
                outputFile.writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
                Result.success("stub ok")
            }
        }
    }

    private fun stubAi(
        errorFactory: ((Int) -> Throwable)? = null,
        sceneText: String = "রেড-টিম সংলাপ"
    ) = object : StoryAiProvider {
        var calls = 0
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> {
            calls++
            errorFactory?.invoke(calls)?.let { return Result.failure(it) }
            return Result.success(
                CartoonProject(
                    name = config.storyIdea.take(30).ifBlank { "AI গল্প" },
                    characters = listOf(CharacterProfile(id = "c1", name = "রবি"), CharacterProfile(id = "c2", name = "মীনা")),
                    scenes = listOf(
                        CartoonScene(
                            id = "s1",
                            sceneNumber = 1,
                            castIds = listOf("c1", "c2"),
                            dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = sceneText))
                        )
                    )
                )
            )
        }
        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String): Result<CartoonScene> {
            calls++
            errorFactory?.invoke(calls)?.let { return Result.failure(it) }
            val orig = project.scenes[sceneIndex]
            return Result.success(orig.copy(dialogues = listOf(DialogueLine(id = "dl_r_$calls", speakerId = orig.primarySpeakerId, text = "$sceneText #$calls"))))
        }
        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException("offline"))
        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException("offline"))
    }

    // =========================================================================
    // PHASE 3: 108 SEMANTIC COLLISION ATTACKS
    // =========================================================================

    @Test
    fun phase3_108SemanticCollisionMatrix_reportsEverySingleFailure() {
        data class Case(val id: String, val input: String, val check: (Result<VoiceCommand>) -> Boolean)

        val cases = listOf(
            // --- preview / review (10) ---
            Case("pr_01_preview_exact", "preview", { it.getOrNull() == VoiceCommand.Navigate("preview") }),
            Case("pr_02_review_exact", "review", { it.getOrNull() == VoiceCommand.Navigate("review") }),
            Case("pr_03_open_preview", "open preview", { it.getOrNull() == VoiceCommand.Navigate("preview") }),
            Case("pr_04_open_review", "open review", { it.getOrNull() == VoiceCommand.Navigate("review") }),
            Case("pr_05_bn_preview", "প্রিভিউ দেখাও", { it.getOrNull() == VoiceCommand.Navigate("preview") }),
            Case("pr_06_bn_review", "রিভিউ দেখাও", { it.getOrNull() == VoiceCommand.Navigate("review") }),
            Case("pr_07_preview_not_review", "preview kholo", { it.getOrNull() == VoiceCommand.Navigate("preview") }),
            Case("pr_08_review_not_preview", "review kholo", { it.getOrNull() == VoiceCommand.Navigate("review") }),
            Case("pr_09_voice_preview_is_tts", "voice preview", { it.getOrNull() is VoiceCommand.PreviewTts }),
            Case("pr_10_dont_open_review", "don't open review", { it.isFailure }),

            // --- mute / unmute (12) ---
            Case("mu_01_mute_exact", "mute", { it.getOrNull() == VoiceCommand.ToggleMute(true) }),
            Case("mu_02_unmute_exact", "unmute", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_03_mute_off", "mute off", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_04_mute_bondho", "mute bondho koro", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_05_mute_kholo", "মিউট খোলো", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_06_mute_bn_bondho", "মিউট বন্ধ করো", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_07_shobdo_bondho", "শব্দ বন্ধ করো", { it.getOrNull() == VoiceCommand.ToggleMute(true) }),
            Case("mu_08_shobdo_chalu", "শব্দ চালু করো", { it.getOrNull() == VoiceCommand.ToggleMute(false) }),
            Case("mu_09_mute_bangla_na", "mute না", { it.isFailure }),
            Case("mu_10_dont_mute", "don't mute", { it.isFailure }),
            Case("mu_11_dual_mute_and_caption_off", "mute video and turn off caption", { it.getOrNull() != VoiceCommand.ToggleMute(false) }),
            Case("mu_12_commute_casual", "i commute daily", { it.isFailure }),

            // --- scene / duration (10) ---
            Case("sc_01_scene_2_not_duration", "open scene 2", { it.getOrNull() !is VoiceCommand.SetSceneDuration }),
            Case("sc_02_drishyo_3_not_duration", "দৃশ্য ৩ দেখাও", { it.getOrNull() !is VoiceCommand.SetSceneDuration }),
            Case("sc_03_scene_5_sec", "scene 5 seconds", { it.getOrNull() == VoiceCommand.SetSceneDuration(5f) }),
            Case("sc_04_scene_bn_duration", "দৃশ্য ৮ সেকেন্ড করো", { it.getOrNull() == VoiceCommand.SetSceneDuration(8f) }),
            Case("sc_05_scene_word_num", "scene ten seconds", { it.getOrNull() == VoiceCommand.SetSceneDuration(10f) }),
            Case("sc_06_video_1_min", "video 1 minute", { it.getOrNull() == VoiceCommand.SetVideoDuration(60f) }),
            Case("sc_07_delete_new_scene", "delete new scene", { it.getOrNull() is VoiceCommand.DeleteScene }),
            Case("sc_08_duplicate_new_scene", "duplicate new scene", { it.getOrNull() is VoiceCommand.DuplicateScene }),
            Case("sc_09_notun_scene_delete_na", "notun scene delete koro na", { it.isFailure }),
            Case("sc_10_bn_notun_scene_mucho_na", "নতুন দৃশ্য মুছবেন না", { it.isFailure }),

            // --- save / save as (8) ---
            Case("sv_01_save_exact", "save", { it.getOrNull() == VoiceCommand.SaveProject }),
            Case("sv_02_save_project", "save project", { it.getOrNull() == VoiceCommand.SaveProject }),
            Case("sv_03_bn_save", "প্রজেক্ট সেভ করো", { it.getOrNull() == VoiceCommand.SaveProject }),
            Case("sv_04_banglish_save", "project save koro", { it.getOrNull() == VoiceCommand.SaveProject }),
            Case("sv_05_dont_save", "don't save", { it.isFailure }),
            Case("sv_06_bn_save_na", "সেভ না", { it.isFailure }),
            Case("sv_07_bn_save_korona", "save করো না", { it.isFailure }),
            Case("sv_08_save_as_distinct", "save as my backup story", { it.getOrNull() is VoiceCommand.RenameProject || it.isFailure }),

            // --- voice / character voice (10) ---
            Case("vc_01_char_voice_child", "character voice child", { (it.getOrNull() as? VoiceCommand.ChangeCharacterVoice)?.voiceType == "child" }),
            Case("vc_02_char_voice_elder", "চরিত্রের কণ্ঠ বয়স্ক করো", { (it.getOrNull() as? VoiceCommand.ChangeCharacterVoice)?.voiceType == "elder" }),
            Case("vc_03_char_voice_female", "character voice female", { (it.getOrNull() as? VoiceCommand.ChangeCharacterVoice)?.voiceType == "female" }),
            Case("vc_04_read_story_is_tts", "read story", { it.getOrNull() is VoiceCommand.PreviewTts }),
            Case("vc_05_shonao_is_tts", "গল্প শোনাও", { it.getOrNull() is VoiceCommand.PreviewTts }),
            Case("vc_06_preview_voice_is_tts", "preview voice", { it.getOrNull() is VoiceCommand.PreviewTts }),
            Case("vc_07_create_char_named_voice", "create character named Voice", { it.getOrNull() is VoiceCommand.CreateCharacter }),
            Case("vc_08_char_bn_name_raju", "রাজু নামে নতুন চরিত্র যোগ করো", { (it.getOrNull() as? VoiceCommand.CreateCharacter)?.name == "রাজু" }),
            Case("vc_09_dont_change_voice", "don't change character voice", { it.isFailure }),
            Case("vc_10_char_delete_not_create", "delete character", { it.getOrNull() is VoiceCommand.DeleteCharacter }),

            // --- delete / don't delete & negation variants (14) ---
            Case("dl_01_delete_project", "delete project", { it.getOrNull() is VoiceCommand.DeleteProject }),
            Case("dl_02_dont_delete_project", "don't delete project", { it.isFailure }),
            Case("dl_03_do_not_delete_scene", "do not delete scene", { it.isFailure }),
            Case("dl_04_never_delete", "never delete character", { it.isFailure }),
            Case("dl_05_bn_delete_na", "প্রজেক্ট ডিলিট না", { it.isFailure }),
            Case("dl_06_bn_muchben_na", "প্রজেক্ট মুছবেন না", { it.isFailure }),
            Case("dl_07_bn_delete_korben_na", "ডিলিট করবেন না", { it.isFailure }),
            Case("dl_08_notun_proj_delete_koro_na", "notun project delete koro na", { it.isFailure }),
            Case("dl_09_no_delete_project", "no delete project", { it.isFailure }),
            Case("dl_10_skip_delete_scene", "skip delete scene", { it.isFailure }),
            Case("dl_11_delete_new_project", "delete new project", { it.getOrNull() is VoiceCommand.DeleteProject }),
            Case("dl_12_duplicate_new_project", "duplicate new project", { it.getOrNull() is VoiceCommand.DuplicateProject }),
            Case("dl_13_rename_project_new_story", "project rename new story", { it.getOrNull() is VoiceCommand.RenameProject }),
            Case("dl_14_open_project_delete_name", "open project delete", { it.getOrNull() is VoiceCommand.OpenProject }),

            // --- redo / undo / don't redo (8) ---
            Case("ur_01_undo_exact", "undo", { it.getOrNull() == VoiceCommand.Undo }),
            Case("ur_02_redo_exact", "redo", { it.getOrNull() == VoiceCommand.Redo }),
            Case("ur_03_undo_koro", "undo koro", { it.getOrNull() == VoiceCommand.Undo }),
            Case("ur_04_redo_koro", "redo koro", { it.getOrNull() == VoiceCommand.Redo }),
            Case("ur_05_dont_redo", "don't redo", { it.isFailure }),
            Case("ur_06_dont_undo", "don't undo", { it.isFailure }),
            Case("ur_07_bn_undo_na", "আনডু না", { it.isFailure }),
            Case("ur_08_bn_redo_korona", "রিডু করো না", { it.isFailure }),

            // --- export / report (8) ---
            Case("ex_01_export_exact", "export", { it.getOrNull() == VoiceCommand.Navigate("export") }),
            Case("ex_02_export_mp4", "export mp4", { it.getOrNull() == VoiceCommand.Navigate("export") }),
            Case("ex_03_export_project", "export project", { it.getOrNull() is VoiceCommand.ExportProject || it.getOrNull() == VoiceCommand.Navigate("export") }),
            Case("ex_04_report_not_export", "show bug report", { it.isFailure }),
            Case("ex_05_bn_report_not_export", "রিপোর্ট দেখাও", { it.isFailure }),
            Case("ex_06_dont_export", "don't export", { it.isFailure }),
            Case("ex_07_import_project", "import project", { it.getOrNull() is VoiceCommand.ImportProject }),
            Case("ex_08_bn_export", "এক্সপোর্ট করো", { it.getOrNull() == VoiceCommand.Navigate("export") }),

            // --- shot / screenshot (6) ---
            Case("sh_01_screenshot_not_camera", "take a screenshot", { it.isFailure }),
            Case("sh_02_snapshot_not_camera", "take a snapshot", { it.isFailure }),
            Case("sh_03_wide_shot", "wide shot", { (it.getOrNull() as? VoiceCommand.SetCamera)?.angle == "wide" }),
            Case("sh_04_closeup_shot", "close-up shot", { (it.getOrNull() as? VoiceCommand.SetCamera)?.angle == "closeup" }),
            Case("sh_05_shot_bn", "ক্যামেরা ক্লোজ শট", { (it.getOrNull() as? VoiceCommand.SetCamera)?.angle == "closeup" }),
            Case("sh_06_troubleshoot_not_shot", "troubleshoot camera issue", { it.isFailure || it.getOrNull() !is VoiceCommand.SetCamera }),

            // --- play / display / new / regenerate / stop / dialogue / volume / sfx (22) ---
            Case("pl_01_display_settings_not_play", "display brightness", { it.isFailure }),
            Case("pl_02_play_not_dialogue", "dialogue mute koro", { it.getOrNull() is VoiceCommand.AddDialogue }),
            Case("pl_03_dialogue_volume_up", "add dialogue volume up", { it.getOrNull() is VoiceCommand.AddDialogue }),
            Case("pl_04_dialogue_with_negation", "dialogue hello don't leave", { it.getOrNull() is VoiceCommand.AddDialogue }),
            Case("pl_05_new_project", "new project", { it.getOrNull() is VoiceCommand.NewProject }),
            Case("pl_06_regenerate_story", "regenerate story", { it.getOrNull() is VoiceCommand.RegenerateStory }),
            Case("pl_07_regenerate_scene", "regenerate scene", { it.getOrNull() is VoiceCommand.RegenerateScene }),
            Case("pl_08_new_vs_regen_bn", "গল্প আবার বানাও", { it.getOrNull() is VoiceCommand.RegenerateStory }),
            Case("pl_09_dont_stop", "don't stop", { it.isFailure }),
            Case("pl_10_bn_stop_na", "stop না", { it.isFailure }),
            Case("pl_11_volume_negative", "volume -20", { it.isFailure }),
            Case("pl_12_volume_over_100", "volume 250", { it.isFailure || (it.getOrNull() as? VoiceCommand.AdjustVolume)?.absolute == 1f }),
            Case("pl_13_volume_50", "volume 50", { (it.getOrNull() as? VoiceCommand.AdjustVolume)?.absolute == 0.5f }),
            Case("pl_14_volume_up_bn", "ভলিউম বাড়াও", { (it.getOrNull() as? VoiceCommand.AdjustVolume)?.delta == 0.2f }),
            Case("pl_15_sfx_unknown_not_fake", "add sfx unknownxyz999", { it.isFailure }),
            Case("pl_16_noise_casual_tv", "hello how are you today", { it.isFailure }),
            Case("pl_17_empty_spaces", "   ", { it.isFailure }),
            Case("pl_18_single_char", "a", { it.isFailure }),
            Case("pl_19_bangla_mixed_bg", "background গ্রাম change করো", { (it.getOrNull() as? VoiceCommand.ChangeBackground)?.locationId == "village" }),
            Case("pl_20_banglish_weather", "weather brishti koro", { (it.getOrNull() as? VoiceCommand.SetWeather)?.moodId == "rain" }),
            Case("pl_21_bangla_caption_off", "ক্যাপশন বন্ধ করো", { it.getOrNull() == VoiceCommand.ToggleCaption(false) }),
            Case("pl_22_oversized_10kb_noise", "blah ".repeat(2000), { it.isFailure })
        )

        val failed = mutableListOf<String>()
        cases.forEach { c ->
            val res = VoiceCommandParser.parse(c.input)
            if (!c.check(res)) {
                failed.add("${c.id} | input=\"${c.input.take(45)}\" | got=${res.getOrNull() ?: "ERR:${res.exceptionOrNull()?.message?.take(40)}"}")
            }
        }
        println("PHASE3_SEMANTIC_COLLISIONS: ${cases.size - failed.size}/${cases.size} PASS, ${failed.size} FAIL")
        failed.forEach { println("  FAIL -> $it") }
        assertEquals("Semantic collision failures (${failed.size}):\n${failed.joinToString("\n")}", 0, failed.size)
    }

    // =========================================================================
    // PHASE 4: DESTRUCTIVE USER ATTACK
    // =========================================================================

    @Test
    fun phase4_destructiveUserAttack_rapidOpsConcurrencyAndDuplicateIsolation() = runTest {
        val ai = stubAi()
        val vm = track(StudioViewModel(app, repo, ai, stubVoice(), stubVideo(delayMs = 500L)))
        vm.createNewManualProject()
        advanceUntilIdle()
        vm.awaitPendingSave()

        val origId = vm.currentProject.value.id
        val origName = vm.currentProject.value.name

        // 1. Delete + Undo fast: deleted project must NOT resurrect on unrelated update or save
        vm.updateStoryMeta("Rename Before Delete", "টাইটেল", "", "", "")
        vm.deleteProject(origId)
        vm.renameProject(origId, "Ghost Resurrection")
        vm.undo() // should not resurrect a deleted project into DB as origId if deleted
        advanceUntilIdle()
        vm.awaitPendingSave()
        val dbAfterDelete = repo.loadProject(origId)
        println("PHASE4_DELETE_THEN_UNDO_DB=${dbAfterDelete != null}")
        assertNull("Deleted project must NOT exist in DB after delete+undo!", dbAfterDelete)

        // 2. Rename + Delete fast
        vm.createNewManualProject()
        advanceUntilIdle()
        vm.awaitPendingSave()
        val p2Id = vm.currentProject.value.id
        vm.updateStoryMeta("Quick Rename", "t", "", "", "")
        vm.deleteProject(p2Id)
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertNull("Renamed then deleted project must stay deleted!", repo.loadProject(p2Id))

        // 3. Save + Export concurrently
        vm.createNewManualProject()
        advanceUntilIdle()
        vm.awaitPendingSave()
        val p3Id = vm.currentProject.value.id
        val j1 = launch { vm.saveCurrentProjectNow() }
        val j2 = launch { vm.exportMp4() }
        j1.join(); j2.join()
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertNotNull("Project must persist during concurrent save+export", repo.loadProject(p3Id))

        // 4. Regenerate + Edit concurrently (edit must not crash)
        vm.updateScene(0) { it.copy(title = "Edited Concurrent") }
        vm.regenerateScene(0, "faster")
        vm.updateScene(0) { it.copy(captionColorHex = "#123456") }
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertTrue(vm.currentProject.value.scenes.isNotEmpty())

        // 5. Scene move + delete rapidly
        vm.addScene()
        vm.addScene()
        val beforeCount = vm.currentProject.value.scenes.size
        vm.moveScene(0, 1)
        vm.deleteScene(0)
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertEquals(beforeCount - 1, vm.currentProject.value.scenes.size)

        // 6. 20 rapid voice commands spam
        val spamCmds = listOf(
            "camera close-up", "camera wide", "mute", "unmute", "volume 40", "volume up",
            "caption off", "caption on", "add scene", "undo", "redo", "background গ্রাম",
            "weather rain", "save", "new character তপু", "undo", "redo", "preview", "review", "export"
        )
        spamCmds.forEach { vm.executeVoiceCommand(it) }
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertTrue("Project must remain valid after 20 rapid voice commands", vm.currentProject.value.scenes.isNotEmpty())
        assertTrue("Characters must remain valid", vm.currentProject.value.characters.isNotEmpty())

        // 7. Duplicate project/scene/character IDs must be strictly isolated
        val src = vm.currentProject.value
        vm.duplicateProject(src)
        advanceUntilIdle()
        vm.awaitPendingSave()
        val allProjects = repo.projectsFlow.first()
        val copy = allProjects.firstOrNull { it.id != src.id }
        assertNotNull("Duplicate project must persist in Room", copy)
        assertNotEquals(src.id, copy!!.id)
        assertNotEquals(src.scenes.first().id, copy.scenes.first().id)

        // Suppress unused warning
        assertTrue(origName.isNotBlank())
    }

    // =========================================================================
    // PHASE 5: AI FAILURE ATTACK
    // =========================================================================

    @Test
    fun phase5_aiFailureAttack_neverCrashesAndNeverFakesSuccess() = runTest {
        val failureCases = listOf(
            "timeout" to java.net.SocketTimeoutException("Request timeout"),
            "empty" to IllegalStateException("Empty AI response"),
            "malformed_json" to IllegalArgumentException("Malformed JSON: {broken"),
            "partial" to IllegalStateException("Incomplete response truncated"),
            "rate_limit_429" to IllegalStateException("HTTP 429 rate limit exceeded"),
            "network_loss" to java.net.UnknownHostException("Unable to resolve host"),
            "auth_401" to IllegalStateException("HTTP 401 unauthorized"),
            "app_check_403" to IllegalStateException("HTTP 403 app check failed"),
            "unavailable_503" to IllegalStateException("HTTP 503 service unavailable"),
            "schema_change" to IllegalStateException("Missing required field: scenes")
        )

        failureCases.forEach { (label, err) ->
            val orch = AiOrchestrator(
                primaryStoryProvider = stubAi(errorFactory = { err }),
                retryDelayMs = 1L,
                circuitFailureThreshold = 20
            )
            val res = orch.generateFullProduction(AiModeConfig(storyIdea = "test $label")) { _, _, _, _ -> }
            assertTrue("AI failure '$label' MUST return failure (no fake success!)", res.isFailure)
        }
    }

    // =========================================================================
    // PHASE 6 & 11: MEDIA DESTRUCTION + SECURITY RED TEAM
    // =========================================================================

    @Test
    fun phase6And11_securityRedTeam_traversalEncodedExecutablesSurrogatesAndCorruptMedia() {
        val mustReject = listOf(
            // Classic traversal
            "../../etc/passwd",
            "/etc/passwd",
            "/ETC/PASSWD",
            "/root/.ssh/id_rsa",
            "/proc/self/environ",
            "/sys/kernel/notes",
            "/dev/urandom",
            // Other app sandbox
            "/data/data/com.other.app/files/photo.png",
            "/data/user/0/com.other.app/files/photo.png",
            // URL schemes
            "file:///etc/passwd",
            "http://evil.example/shell.sh",
            "https://evil.example/a.png",
            "content://com.android.contacts/contacts",
            "javascript:alert(1)",
            // Encoded & backslash traversal
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/%2e%2e/%2e%2e/etc/passwd",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/%2E%2E/secret",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/..\\..\\etc\\passwd",
            // Null byte
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/img.png\u0000.jpg",
            // Sensitive & executable extensions (mixed case)
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/app.DB",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/app.sqlite",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/sign.KeyStore",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/secrets.ENV",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.apk",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.dex",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.jar",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.so",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.sh",
            "/data/data/com.aistudio.cartoonstudio.kzmpxr/files/payload.exe"
        )
        val bypassed = mustReject.filter { ProjectCodec.isAllowedLocalPath(it) }
        println("PHASE11_PATH_BYPASSES: ${bypassed.size}")
        bypassed.forEach { println("  BYPASS -> $it") }
        assertTrue("Security path bypasses found (${bypassed.size}): $bypassed", bypassed.isEmpty())

        // Own-package valid media MUST still pass
        assertTrue(ProjectCodec.isAllowedLocalPath("/data/data/com.aistudio.cartoonstudio.kzmpxr/files/media/bg.png"))
        assertTrue(ProjectCodec.isAllowedLocalPath("/data/data/com.aistudio.cartoonstudio.kzmpxr/files/exports/video.mp4"))

        // Control chars & lone UTF-16 surrogates & unbounded accessories sanitization
        val loneHigh = "\uD800"
        val poison = CartoonProject(
            id = "sec_1",
            name = "evil\u0000\u0007name${loneHigh}",
            title = "<b>title</b>\u0000${loneHigh}",
            characters = listOf(
                CharacterProfile(
                    id = "c1",
                    name = "n\u0000${loneHigh}",
                    accessories = (1..200).map { "acc_$it" },
                    voicePitch = Float.NaN,
                    voiceSpeed = Float.POSITIVE_INFINITY,
                    bodyType = Float.NEGATIVE_INFINITY
                )
            ),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "c1", text = "hi\u0000\u0008${loneHigh}there")
                    ),
                    cameraZoom = Float.NaN,
                    cameraPanX = 999999f,
                    durationOverrideSec = -99f
                )
            )
        )
        val norm = ProjectCodec.normalize(poison)
        assertFalse("Control char \u0000 leaked into name", norm.name.contains('\u0000'))
        assertFalse("Lone surrogate leaked into name", norm.name.any { it.isSurrogate() })
        assertFalse("Control char \u0000 leaked into dialogue", norm.scenes[0].dialogues[0].text.contains('\u0000'))
        assertFalse("Lone surrogate leaked into dialogue", norm.scenes[0].dialogues[0].text.any { it.isSurrogate() })
        assertTrue("Accessories list must be bounded (got ${norm.characters[0].accessories.size})", norm.characters[0].accessories.size <= 20)
        assertTrue(norm.characters[0].voicePitch.isFinite())
        assertTrue(norm.characters[0].voiceSpeed.isFinite())
        assertTrue(norm.scenes[0].cameraZoom.isFinite())

        // Corrupt JSON / fake media
        assertTrue(ProjectCodec.fromJson("{not json").isFailure)
        assertTrue(ProjectCodec.fromJson("").isFailure)
        assertTrue(ProjectCodec.fromJson("null").isFailure)
        assertTrue(ProjectCodec.fromJson("{\"scenes\":\"wrong_type\"}").isFailure)
    }

    // =========================================================================
    // PHASE 8: CHARACTER CONSISTENCY ATTACK (25 SCENES)
    // =========================================================================

    @Test
    fun phase8_characterConsistencyAcross25Scenes_zeroIdentityDrift() {
        val hero = CharacterProfile(
            id = "hero_1",
            name = "রফিক",
            age = 12,
            outfitType = "panjabi",
            hairStyle = "curly",
            shirtColorHex = "#2F7ED8",
            voiceType = "child",
            voicePitch = 1.25f,
            voiceSpeed = 1.05f
        )
        val scenes = (1..25).map { idx ->
            CartoonScene(
                id = "sc_$idx",
                sceneNumber = idx,
                locationId = Catalogs.locations[idx % Catalogs.locations.size].id,
                moodId = Catalogs.moods[idx % Catalogs.moods.size].id,
                lighting = Catalogs.lightingOptions[idx % Catalogs.lightingOptions.size].id,
                cameraAngle = Catalogs.cameraAngles[idx % Catalogs.cameraAngles.size].id,
                primaryAction = Catalogs.animations[idx % Catalogs.animations.size].id,
                castIds = listOf("hero_1"),
                primarySpeakerId = "hero_1",
                dialogues = listOf(DialogueLine(id = "d_$idx", speakerId = "hero_1", text = "দৃশ্য $idx সংলাপ"))
            )
        }
        val orig = CartoonProject(id = "cons_25", name = "কনসিস্টেন্সি", characters = listOf(hero), scenes = scenes)
        val json = ProjectCodec.toJson(orig)
        val reloaded = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(25, reloaded.scenes.size)
        val c = reloaded.characters.single()
        assertEquals(hero.id, c.id)
        assertEquals(hero.outfitType, c.outfitType)
        assertEquals(hero.hairStyle, c.hairStyle)
        assertEquals(hero.shirtColorHex, c.shirtColorHex)
        assertEquals(hero.voiceType, c.voiceType)
        assertEquals(hero.voicePitch, c.voicePitch, 0.001f)
        assertEquals(hero.voiceSpeed, c.voiceSpeed, 0.001f)
        assertTrue(reloaded.scenes.all { it.primarySpeakerId == "hero_1" && it.castIds.contains("hero_1") })
    }

    // =========================================================================
    // PHASE 9: AUDIO / LIP-SYNC ATTACK
    // =========================================================================

    @Test
    fun phase9_audioAndLipSyncAttack_silencePauseMutedAndSpeedAlignment() {
        // 1. Single dialogue with 2s audio + 4s pause => total 6s; at t=4.5s character MUST NOT be speaking!
        val pausedScene = CartoonScene(
            id = "lip_pause",
            dialogues = listOf(
                DialogueLine(
                    id = "dl_p",
                    speakerId = "c1",
                    text = "হ্যালো বন্ধু",
                    audioDurationSec = 2.0f,
                    pauseAfterSec = 4.0f,
                    volume = 1.0f
                )
            )
        )
        val duringVoice = CartoonCanvasRenderer.resolveActiveDialogue(pausedScene, 1.0f, 6.0f)
        val duringPause = CartoonCanvasRenderer.resolveActiveDialogue(pausedScene, 4.5f, 6.0f)
        assertNotNull("Mouth should speak during voice window (t=1.0s)", duringVoice)
        assertNull("Mouth MUST stay closed during trailing pause/silence (t=4.5s)!", duringPause)

        // 2. Muted dialogue (volume = 0f) => character MUST NOT flap mouth!
        val mutedScene = CartoonScene(
            id = "lip_mute",
            dialogues = listOf(DialogueLine(id = "dl_m", speakerId = "c1", text = "নীরব সংলাপ", volume = 0f, audioDurationSec = 3f))
        )
        assertNull("Muted dialogue (volume=0) MUST NOT animate mouth!", CartoonCanvasRenderer.resolveActiveDialogue(mutedScene, 1.0f, 3.0f))

        // 3. Multi-dialogue with mismatched text length vs audio duration:
        //    Line 1: short text ("হ্যাঁ"), 8s audio; Line 2: long text (40 chars), 2s audio.
        //    At t=5.0s, speaker MUST still be Line 1 (c1), NOT Line 2 (c2)!
        val mismatchScene = CartoonScene(
            id = "lip_mismatch",
            dialogues = listOf(
                DialogueLine(id = "dl_1", speakerId = "c1", text = "হ্যাঁ", audioDurationSec = 8.0f, pauseAfterSec = 0f),
                DialogueLine(id = "dl_2", speakerId = "c2", text = "এটি অনেক লম্বা একটা সংলাপ কিন্তু অডিও মাত্র দুই সেকেন্ড", audioDurationSec = 2.0f, pauseAfterSec = 0f)
            )
        )
        val activeAt5s = CartoonCanvasRenderer.resolveActiveDialogue(mismatchScene, 5.0f, 10.0f)
        assertEquals("At t=5s, line 1 (8s audio) must still be active, not weighted by text.length!", "c1", activeAt5s?.speakerId)

        // 4. AudioMixRenderer must NOT bleed long audio clip beyond its slice into next dialogue window
        val tmpWav = File.createTempFile("redteam_long_", ".wav", app.cacheDir)
        try {
            tmpWav.writeBytes(buildSineWav(22050, 5.0f, 440f, 0.8f))
            val proj = CartoonProject(
                name = "audio_bleed",
                characters = listOf(CharacterProfile(id = "c1", name = "ক"), CharacterProfile(id = "c2", name = "খ")),
                scenes = listOf(
                    CartoonScene(
                        id = "s1",
                        durationOverrideSec = 6.0f,
                        dialogues = listOf(
                            DialogueLine(id = "d1", speakerId = "c1", text = "এক", audioPath = tmpWav.absolutePath, audioDurationSec = 2.0f, pauseAfterSec = 1.0f),
                            DialogueLine(id = "d2", speakerId = "c2", text = "দুই", audioDurationSec = 2.0f, pauseAfterSec = 1.0f)
                        )
                    )
                )
            )
            val mix = AudioMixRenderer.mixProjectToPcm16(proj, 22050)
            // After t=2.0s (first dialogue ended, 1s pause then silent second line), sample energy at t=4.2s MUST be ~0 (no bleed!)
            val bleedWindow = mix.samples.sliceArray((4.1 * 22050).toInt() until (4.4 * 22050).toInt())
            val maxBleed = bleedWindow.maxOfOrNull { abs(it.toInt()) } ?: 0
            println("PHASE9_AUDIO_BLEED_MAX_AMP=$maxBleed")
            assertTrue("Audio from line 1 MUST NOT bleed into line 2 window (got amp=$maxBleed)", maxBleed < 50)
        } finally {
            tmpWav.delete()
        }
    }

    // =========================================================================
    // PHASE 10: DB / STATE PARITY & CORRUPTED DB ROW
    // =========================================================================

    @Test
    fun phase10_uiVmRoomReloadParityAndCorruptedDbRowSafety() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAi(), stubVoice(), stubVideo()))
        vm.createNewManualProject()
        vm.updateStoryMeta("প্যারিটি প্রজেক্ট", "প্যারিটি টাইটেল", "ধারণা", "গল্প", "শিক্ষা")
        vm.updateScene(0) { it.copy(locationId = "river", moodId = "rain", cameraAngle = "closeup") }
        vm.saveCurrentProjectNow()
        advanceUntilIdle()
        vm.awaitPendingSave()

        val vmState = vm.currentProject.value
        val roomState = repo.loadProject(vmState.id)
        assertNotNull(roomState)
        assertEquals(vmState.name, roomState!!.name)
        assertEquals(vmState.title, roomState.title)
        assertEquals(vmState.scenes[0].locationId, roomState.scenes[0].locationId)
        assertEquals(vmState.scenes[0].cameraAngle, roomState.scenes[0].cameraAngle)

        // Fresh ViewModel simulates process recreation
        val freshVm = track(StudioViewModel(app, repo, stubAi(), stubVoice(), stubVideo()))
        val reloaded = repo.loadProject(vmState.id)!!
        freshVm.openProject(reloaded)
        assertEquals(vmState.name, freshVm.currentProject.value.name)
        assertEquals(vmState.scenes[0].moodId, freshVm.currentProject.value.scenes[0].moodId)

        // Inject a corrupted DB row directly — projectsFlow MUST skip it cleanly without crashing!
        db.projectDao().upsert(
            ProjectEntity(
                id = "corrupt_row_1",
                name = "Corrupt",
                sourceMode = "manual",
                sceneCount = 1,
                totalDurationSec = 1f,
                payloadJson = "{CORRUPTED!!!",
                createdAt = 1L,
                updatedAt = 2L
            )
        )
        val listAfterCorrupt = repo.projectsFlow.first()
        assertTrue("Valid project must remain readable alongside corrupt row", listAfterCorrupt.any { it.id == vmState.id })
        assertFalse("Corrupt row must be safely skipped", listAfterCorrupt.any { it.id == "corrupt_row_1" })
    }

    // =========================================================================
    // PHASE 12: MEMORY / PERFORMANCE TORTURE (100 SCENES, 500 DIALOGUES, 100 CHARS)
    // =========================================================================

    @Test
    fun phase12_torture_100Scenes_500Dialogues_100Characters() = runTest {
        val t0 = System.currentTimeMillis()
        val chars = (1..100).map { i ->
            CharacterProfile(id = "ch_$i", name = "চরিত্র $i", outfitType = Catalogs.outfits[i % Catalogs.outfits.size].id)
        }
        val scenes = (1..100).map { s ->
            CartoonScene(
                id = "sc_$s",
                sceneNumber = s,
                castIds = listOf("ch_${((s - 1) % 100) + 1}", "ch_${(s % 100) + 1}"),
                primarySpeakerId = "ch_${((s - 1) % 100) + 1}",
                dialogues = (1..5).map { d ->
                    DialogueLine(id = "d_${s}_$d", speakerId = "ch_${((s + d - 2) % 100) + 1}", text = "দৃশ্য $s সংলাপ $d পরীক্ষা")
                }
            )
        }
        val huge = CartoonProject(id = "torture_100", name = "টর্চার টেস্ট", characters = chars, scenes = scenes)
        val json = ProjectCodec.toJson(huge)
        val parsed = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(100, parsed.characters.size)
        assertEquals(100, parsed.scenes.size)
        assertEquals(500, parsed.scenes.sumOf { it.dialogues.size })

        // Render frame #1 and #99 on real Canvas
        val bmp = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        CartoonCanvasRenderer.renderFrame(cv, 180, 320, parsed, parsed.scenes[0], 0.5f, 4f, true, null)
        CartoonCanvasRenderer.renderFrame(cv, 180, 320, parsed, parsed.scenes[99], 0.5f, 4f, true, null)
        bmp.recycle()

        val elapsed = System.currentTimeMillis() - t0
        println("PHASE12_TORTURE_OK: 100sc/500dl/100ch jsonBytes=${json.length} elapsedMs=$elapsed")
        assertTrue("100-scene round-trip + render took too long (${elapsed}ms)", elapsed < 15_000L)
    }

    private fun buildSineWav(sampleRate: Int, durationSec: Float, freq: Float, amp: Float): ByteArray {
        val samples = (sampleRate * durationSec).toInt()
        val dataBytes = samples * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until samples) {
            val v = (sin(2.0 * PI * freq * i / sampleRate) * amp * Short.MAX_VALUE).toInt().toShort()
            buf.putShort(v)
        }
        return buf.array()
    }
}
