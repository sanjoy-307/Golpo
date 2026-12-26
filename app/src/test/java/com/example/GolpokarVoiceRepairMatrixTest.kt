package com.example

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import com.example.engine.CartoonCanvasRenderer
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarVoiceRepairMatrixTest {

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
        if (::db.isInitialized) db.close()
        runCatching { Dispatchers.resetMain() }
        CartoonCanvasRenderer.clearImageCache()
    }

    private fun recordingVoice(
        ready: Boolean = true,
        hasBangla: Boolean = true,
        hasEnglish: Boolean = true
    ): Pair<VoiceProvider, MutableList<Pair<String, String>>> {
        val spoken = mutableListOf<Pair<String, String>>()
        val vp = object : VoiceProvider {
            override val status: StateFlow<VoiceStatus> = MutableStateFlow(
                VoiceStatus(ready, hasBangla, hasEnglish, if (ready) "Ready" else "TTS Not Ready")
            )
            override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {
                spoken.add(text to language)
            }
            override fun stop() {}
            override suspend fun synthesizeToWav(
                text: String, language: String, speed: Float, pitch: Float, outputFile: File
            ): Result<Float> = Result.failure(IllegalStateException("Unavailable on JVM"))
            override fun release() {}
        }
        return vp to spoken
    }

    private fun offlineStubAi() = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ) = Result.failure<CartoonProject>(IllegalStateException("offline"))

        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
            Result.success(
                project.scenes[sceneIndex].copy(
                    title = "Regen Scene ${sceneIndex + 1}",
                    locationId = "coxs",
                    dialogues = listOf(DialogueLine(speakerId = project.characters.first().id, text = "নতুন সংলাপ"))
                )
            )

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException("offline"))

        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException("offline"))

        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException("offline"))

        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException("offline"))
    }

    @Test
    fun manifest_declaresQueriesForSpeechRecognitionAndTtsServices() {
        val manifestFile = File("src/main/AndroidManifest.xml")
        assertTrue("AndroidManifest.xml must exist", manifestFile.exists())
        val xml = manifestFile.readText()
        assertTrue(
            "Android 11+ requires <queries> for RecognitionService",
            xml.contains("android.speech.RecognitionService")
        )
        assertTrue(
            "Android 11+ requires <queries> for TTS_SERVICE",
            xml.contains("android.intent.action.TTS_SERVICE")
        )
        assertTrue("RECORD_AUDIO permission required", xml.contains("android.permission.RECORD_AUDIO"))
        // Verify Intent actions are valid constants
        assertEquals("android.intent.action.TTS_SERVICE", Intent("android.intent.action.TTS_SERVICE").action)
    }

    @Test
    fun voiceCommandMatrix_executesEveryCategoryMutatesStateRecordsHistoryAndSpeaksTts() = runTest {
        val (vp, spoken) = recordingVoice(ready = true, hasBangla = true, hasEnglish = true)
        val vm = track(StudioViewModel(app, repo, offlineStubAi(), vp))
        val navigated = mutableListOf<String>()
        var imported = false
        var exported = false

        // --- Project ---
        assertTrue(vm.executeVoiceCommandOutcome("new project", true).success)
        val initialProjId = vm.currentProject.value.id
        assertTrue(vm.executeVoiceCommandOutcome("project rename আমার স্বপ্নের গল্প", true).success)
        advanceUntilIdle()
        assertEquals("আমার স্বপ্নের গল্প", vm.currentProject.value.name)
        assertTrue(vm.executeVoiceCommandOutcome("প্রজেক্ট সেভ করো", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("project duplicate", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("project import", true, onImportProject = { imported = true }).success)
        assertTrue(imported)
        assertTrue(vm.executeVoiceCommandOutcome("project export", true, onNavigate = { navigated.add(it) }, onExportProject = { exported = true }).success)
        assertTrue(exported)
        assertTrue(navigated.contains("export"))
        // Delete requires confirmation first!
        val delConfirm = vm.executeVoiceCommandOutcome("project delete", confirmed = false)
        assertFalse(delConfirm.success)
        assertTrue(delConfirm.requiresConfirmation)
        assertTrue(vm.executeVoiceCommandOutcome("project delete", confirmed = true).success)
        advanceUntilIdle()
        assertTrue(vm.currentProject.value.id != initialProjId)

        // --- Story ---
        assertTrue(vm.executeVoiceCommandOutcome("গল্প পরিবর্তন এটি প্রথম বাক্য। এটি দ্বিতীয় বাক্য। এটি তৃতীয় বাক্য। এটি চতুর্থ বাক্য।", true).success)
        assertTrue(vm.currentProject.value.fullStory.contains("প্রথম বাক্য"))
        assertTrue(vm.executeVoiceCommandOutcome("story shorten", true).success)
        assertTrue(vm.currentProject.value.fullStory.length < 60)
        assertTrue(vm.executeVoiceCommandOutcome("গল্প বড় করো", true).success)
        val regenStoryGate = vm.executeVoiceCommandOutcome("story regenerate", confirmed = false)
        assertTrue(regenStoryGate.requiresConfirmation)

        // --- Scene ---
        val countBefore = vm.currentProject.value.scenes.size
        assertTrue(vm.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো", true).success)
        assertEquals(countBefore + 1, vm.currentProject.value.scenes.size)
        assertTrue(vm.executeVoiceCommandOutcome("scene duplicate", true).success)
        assertEquals(countBefore + 2, vm.currentProject.value.scenes.size)
        assertTrue(vm.executeVoiceCommandOutcome("scene duration 12 seconds", true).success)
        assertEquals(12f, vm.currentProject.value.scenes[vm.selectedSceneIndex.value].durationOverrideSec, 0.01f)
        assertTrue(vm.executeVoiceCommandOutcome("scene transition fade", true).success)
        assertEquals("fade", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].transition)
        assertTrue(vm.executeVoiceCommandOutcome("scene move left", true).success)
        // Scene delete requires confirmation
        assertTrue(vm.executeVoiceCommandOutcome("scene delete", confirmed = false).requiresConfirmation)
        assertTrue(vm.executeVoiceCommandOutcome("scene delete", confirmed = true).success)

        // --- Character ---
        val charsBefore = vm.currentProject.value.characters.size
        assertTrue(vm.executeVoiceCommandOutcome("character create রাজু", true).success)
        assertEquals(charsBefore + 1, vm.currentProject.value.characters.size)
        assertTrue(vm.executeVoiceCommandOutcome("character rename মিঠু", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("character outfit panjabi red", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("character voice child", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("character delete", confirmed = false).requiresConfirmation)
        assertTrue(vm.executeVoiceCommandOutcome("character delete", confirmed = true).success)

        // --- Visual ---
        assertTrue(vm.executeVoiceCommandOutcome("weather rain দাও", true).success)
        assertEquals("rain", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].moodId)
        assertTrue(vm.executeVoiceCommandOutcome("lighting golden করো", true).success)
        assertEquals("golden", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].lighting)
        assertTrue(vm.executeVoiceCommandOutcome("style anime করো", true).success)
        assertEquals("anime", vm.currentProject.value.settings.visualStyle)
        assertTrue(vm.executeVoiceCommandOutcome("prop boat যোগ করো", true).success)
        assertTrue("boat" in vm.currentProject.value.scenes[vm.selectedSceneIndex.value].props)
        assertTrue(vm.executeVoiceCommandOutcome("sticker star যোগ করো", true).success)
        assertTrue(vm.currentProject.value.scenes[vm.selectedSceneIndex.value].stickers.isNotEmpty())
        assertTrue(vm.executeVoiceCommandOutcome("ক্যাপশন বন্ধ করো", true).success)
        assertFalse(vm.currentProject.value.settings.captionOn)
        assertTrue(vm.executeVoiceCommandOutcome("caption on", true).success)
        assertTrue(vm.currentProject.value.settings.captionOn)

        // --- Audio ---
        assertTrue(vm.executeVoiceCommandOutcome("dialogue hello friends", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("bgm calm দাও", true).success)
        assertEquals("calm", vm.currentProject.value.settings.bgmMood)
        assertTrue(vm.executeVoiceCommandOutcome("sfx chime দাও", true).success)
        assertEquals("chime", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].sfxId)
        assertTrue(vm.executeVoiceCommandOutcome("volume 80", true).success)
        assertEquals(0.8f, vm.currentProject.value.settings.musicFileVolume, 0.01f)
        assertTrue(vm.executeVoiceCommandOutcome("mute", true).success)
        assertEquals(0f, vm.currentProject.value.settings.musicFileVolume, 0.01f)
        assertTrue(vm.executeVoiceCommandOutcome("unmute", true).success)
        assertTrue(vm.currentProject.value.settings.musicFileVolume > 0f)
        assertTrue(vm.executeVoiceCommandOutcome("read aloud", true).success)

        // --- Animation / Camera / Editing ---
        assertTrue(vm.executeVoiceCommandOutcome("action run করো", true).success)
        assertEquals("run", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].primaryAction)
        assertTrue(vm.executeVoiceCommandOutcome("camera closeup", true).success)
        assertEquals("closeup", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].cameraAngle)
        assertTrue(vm.executeVoiceCommandOutcome("undo করো", true).success)
        assertTrue(vm.executeVoiceCommandOutcome("redo করো", true).success)

        // --- Voice history & spoken TTS confirmation proof ---
        assertTrue("Voice history must record executed commands", vm.voiceCommandHistory.value.size >= 15)
        assertTrue("TTS confirmation must speak executed command feedback", spoken.isNotEmpty())
        assertEquals("Bangla", VoiceCommandParser.detectLanguage("প্রজেক্ট সেভ হয়েছে"))
        assertEquals("English", VoiceCommandParser.detectLanguage("Saved successfully"))
    }

    @Test
    fun ttsMissingBanglaPack_doesNotFakeSuccessOrSpeakSilentFailure() = runTest {
        val (vp, spoken) = recordingVoice(ready = true, hasBangla = false, hasEnglish = true)
        val vm = track(StudioViewModel(app, repo, offlineStubAi(), vp))
        vm.previewVoice("হ্যালো বন্ধুরা", 1f, 1f)
        assertTrue("Must not send Bangla preview when Bangla TTS pack is missing", spoken.isEmpty())
        assertTrue(vm.toastMessage.value?.contains("বাংলা TTS") == true)
    }

    @Test
    fun characterConsistency_persistsAcross12ScenesAndSingleSceneRegenLeavesOthersIntact() = runTest {
        val (vp, _) = recordingVoice()
        val vm = track(StudioViewModel(app, repo, offlineStubAi(), vp))
        val hero = vm.currentProject.value.characters.first()
        while (vm.currentProject.value.scenes.size < 12) vm.addScene()
        assertEquals(12, vm.currentProject.value.scenes.size)

        vm.addOrUpdateCharacter(hero.copy(name = "রফিক", shirtColorHex = "#C0392B", hairStyle = "cap"))
        val beforeLocs = vm.currentProject.value.scenes.map { it.locationId }

        vm.regenerateScene(3, "beach")
        advanceUntilIdle()

        val after = vm.currentProject.value
        assertEquals("রফিক", after.characters.first().name)
        assertEquals("#C0392B", after.characters.first().shirtColorHex)
        assertEquals("cap", after.characters.first().hairStyle)
        assertEquals("coxs", after.scenes[3].locationId)
        for (i in after.scenes.indices) {
            if (i != 3) assertEquals("Scene $i must stay unchanged", beforeLocs[i], after.scenes[i].locationId)
        }
    }

    @Test
    fun stress32ScenesAnd14Characters_codecRoundTripAndSrtRemainValid() {
        val chars = (1..14).map { i -> CharacterProfile(id = "ch_$i", name = "চরিত্র $i") }
        val scenes = (1..32).map { i ->
            CartoonScene(
                id = "sc_$i",
                sceneNumber = i,
                locationId = if (i % 2 == 0) "village" else "city",
                castIds = listOf(chars[i % chars.size].id),
                primarySpeakerId = chars[i % chars.size].id,
                dialogues = listOf(DialogueLine(speakerId = chars[i % chars.size].id, text = "সংলাপ নম্বর $i"))
            )
        }
        val big = CartoonProject(id = "stress_1", name = "স্ট্রেস টেস্ট", characters = chars, scenes = scenes)
        val json = ProjectCodec.toJson(big)
        val restored = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(14, restored.characters.size)
        assertEquals(32, restored.scenes.size)
        val srt = ProjectCodec.buildSrt(restored)
        assertTrue(srt.contains("32\n"))
        assertTrue(restored.totalDurationSec > 32f)
    }

    @Test
    fun realUserJourney_createEditVoiceSaveReloadAndExportSrtTxtJson() = runTest {
        val (vp, _) = recordingVoice()
        val vm = track(StudioViewModel(app, repo, offlineStubAi(), vp))
        vm.createNewManualProject()
        vm.executeVoiceCommandOutcome("project rename জার্নি গল্প", true)
        vm.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো", true)
        vm.executeVoiceCommandOutcome("character create টিনা", true)
        vm.executeVoiceCommandOutcome("dialogue সবাইকে স্বাগতম", true)
        vm.executeVoiceCommandOutcome("bgm folk দাও", true)
        vm.saveCurrentProjectNow()
        advanceUntilIdle()

        val savedId = vm.currentProject.value.id
        var reloaded: CartoonProject? = null
        repeat(20) {
            reloaded = repo.loadProject(savedId)
            if (reloaded != null) return@repeat
            Thread.sleep(25)
        }
        val saved = checkNotNull(reloaded) { "Saved project must reload from Room DB" }
        assertEquals("জার্নি গল্প", saved.name)
        assertEquals("folk", saved.settings.bgmMood)
        assertTrue(saved.scenes.any { sc -> sc.dialogues.any { it.text.contains("স্বাগতম") } })

        val srt = ProjectCodec.buildSrt(saved)
        val txt = ProjectCodec.buildStoryText(saved)
        assertTrue(srt.contains("স্বাগতম"))
        assertTrue(txt.contains("জার্নি গল্প"))
    }

    @Test
    fun homeScreen_displaysVoiceThemeHelpAndDiagnosticsControls() {
        composeRule.onNodeWithTag("diagnostics_button").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("home_voice_button"))
        composeRule.onNodeWithTag("home_voice_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_theme_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_help_button").assertIsDisplayed()

        composeRule.onNodeWithTag("home_voice_button").performClick()
        composeRule.onNodeWithTag("voice_cmd_input").assertIsDisplayed()
    }
}
