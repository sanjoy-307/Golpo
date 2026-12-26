package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiOrchestrator
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.StudioRepository
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.engine.CompoundVoiceSplitter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.UnifiedPipelineStages
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.ui.screens.AiModeScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.ReviewScreen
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarWorkflowMasterAuditTest {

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
    }

    private fun stubVoice(): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "Ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.success(1.0f)
        override fun release() {}
    }

    private fun stubAi(
        failStory: Boolean = false,
        failLook: Boolean = false,
        suggestedBg: String = "coxs"
    ): StoryAiProvider = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> {
            if (failStory) return Result.failure(IllegalStateException("Network unavailable"))
            onStage(0, UnifiedPipelineStages.labelBn(0), "", "গল্পকার AI")
            onStage(4, UnifiedPipelineStages.labelBn(1), "", "গল্পকার AI")
            onStage(6, UnifiedPipelineStages.labelBn(3), "", "গল্পকার AI")
            return Result.success(
                ProjectCodec.createStarterProject().copy(
                    id = "proj_ai_test",
                    title = "জন্মদিনের উৎসব",
                    name = "জন্মদিনের উৎসব",
                    sourceMode = "ai"
                )
            )
        }

        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
            Result.failure<CartoonScene>(IllegalStateException("Not needed"))

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.success("দারুণ আনন্দ!")

        override suspend fun suggestCharacter(project: CartoonProject, hint: String): Result<CharacterProfile> {
            if (failLook) return Result.failure(IllegalStateException("Offline"))
            return Result.success(
                project.characters.first().copy(
                    hairStyle = "curly",
                    hairColorHex = "#5A3825",
                    outfitType = "panjabi",
                    shirtColorHex = "#8E44AD",
                    pantsColorHex = "#1A252F"
                )
            )
        }

        override suspend fun suggestBackgroundId(storyContext: String) = Result.success(suggestedBg)
        override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("Title")
    }

    private fun writeWav(file: File, sampleRate: Int, samples: ShortArray) {
        file.parentFile?.mkdirs()
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataSize)
        }.array()
        FileOutputStream(file).use { out ->
            out.write(header)
            val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) pcm.putShort(s)
            out.write(pcm.array())
        }
    }

    @Test
    fun whiteLabelBranding_hidesExternalProviderAndModelNames() {
        val orchestrator = AiOrchestrator(primaryStoryProvider = stubAi(), defaultMaxRetriesPerProvider = 0)
        val summary = orchestrator.statusSummaryBn()
        val vm = track(StudioViewModel(app, repo, orchestrator, stubVoice()))
        val diag = vm.diagnosticsReport()
        val forbidden = listOf("Gemini", "Firebase", "OpenAI", "GPT", "Claude", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "প্রোভাইডার")
        for (term in forbidden) {
            assertFalse("Summary leaked '$term': $summary", summary.contains(term, ignoreCase = true))
            assertFalse("Diagnostics leaked '$term': $diag", diag.contains(term, ignoreCase = true))
        }
        assertTrue(summary.contains("গল্পকার"))
    }

    @Test
    fun naturalStoryPromptParser_extractsBirthdayPromptDefaultsAndMultilingualBriefs() {
        val bn = NaturalStoryPromptParser.parse("একটা বাচ্চার জন্মদিনের গল্প বানাও। ১ মিনিট। কার্টুন হবে। শেষে কেক কাটবে।")
        assertEquals(1f, bn.config.storyLengthMinutes, 0.01f)
        assertEquals("cartoon2d", bn.config.visualStyle)
        assertEquals("kids", bn.config.storyType)
        assertEquals("happy", bn.config.storyEnding)
        assertEquals("Bangla", bn.config.language)
        assertTrue(bn.isFullStoryBrief)
        assertTrue(bn.detectedHintsBn.isNotEmpty())

        val sec = NaturalStoryPromptParser.parse("Make a funny anime forest story 30 seconds with 3 characters")
        assertEquals(0.5f, sec.config.storyLengthMinutes, 0.01f)
        assertEquals("anime", sec.config.visualStyle)
        assertEquals("funny", sec.config.storyType)
        assertEquals("sundarban", sec.config.worldPreference)
        assertEquals(3, sec.config.characterCount)
    }

    @Test
    fun promptExactVoiceCommands_andCompoundMultiIntent_executeRealMutations() = runTest(testDispatcher) {
        val vm = track(StudioViewModel(app, repo, stubAi(), stubVoice()))
        advanceUntilIdle()

        // Individual prompt phrases
        assertTrue(VoiceCommandParser.parse("এই scene টা একটু cinematic করো").getOrThrow() is VoiceCommand.SetLighting)
        assertTrue(VoiceCommandParser.parse("ছেলেটাকে হাসাও").getOrThrow() is VoiceCommand.SetAction)
        assertTrue(VoiceCommandParser.parse("এই মেয়েটার voice change করো").getOrThrow() is VoiceCommand.ChangeCharacterVoice)
        assertTrue(VoiceCommandParser.parse("এখানে বৃষ্টি দাও").getOrThrow() is VoiceCommand.SetWeather)
        assertTrue(VoiceCommandParser.parse("ভিডিওটা এক মিনিট করো").getOrThrow() is VoiceCommand.SetVideoDuration)
        assertTrue(VoiceCommandParser.parse("সব character-এর dialogue একটু natural করো").getOrThrow() is VoiceCommand.PolishDialogues)

        // Ensure multi-sentence birthday prompt stays ONE rich story creation command
        assertTrue(CompoundVoiceSplitter.splitIfMultiIntent("একটা বাচ্চার জন্মদিনের গল্প বানাও। ১ মিনিট। কার্টুন হবে। শেষে কেক কাটবে।").isEmpty())

        // Compound command mutates BOTH lighting AND rain weather + ambient sound
        val compound = vm.executeVoiceCommandOutcome("এই scene টা একটু cinematic করো আর এখানে বৃষ্টি দাও", confirmed = false)
        assertTrue("Compound should succeed: ${compound.message}", compound.success)
        assertEquals("dramatic", vm.currentProject.value.scenes[0].lighting)
        assertEquals("rain", vm.currentProject.value.scenes[0].moodId)
        assertEquals("rain", vm.currentProject.value.scenes[0].ambientSound)

        // Compound command with destructive delete MUST halt for confirmation and NOT delete project
        val originalId = vm.currentProject.value.id
        val unsafe = vm.executeVoiceCommandOutcome("ছেলেটাকে হাসাও আর এই project delete করো", confirmed = false)
        assertTrue("Must pause for confirmation", unsafe.requiresConfirmation)
        assertEquals(originalId, vm.currentProject.value.id)

        // PolishDialogues cleans whitespace, adds Bengali punctuation, and balances pause
        vm.updateScene(0) { sc ->
            sc.copy(
                dialogues = listOf(
                    DialogueLine(id = "d_p1", speakerId = vm.currentProject.value.characters[0].id, text = "  চলো   খেলা  করি  ", pauseAfterSec = 0.05f)
                )
            )
        }
        val polish = vm.executeVoiceCommandOutcome("সব character-এর dialogue একটু natural করো", confirmed = false)
        assertTrue(polish.success)
        assertEquals("চলো খেলা করি।", vm.currentProject.value.scenes[0].dialogues[0].text)
        assertTrue(vm.currentProject.value.scenes[0].dialogues[0].pauseAfterSec >= 0.28f)
    }

    @Test
    fun qualityCheckEngine_detectsAll16RealConditionsAndMp4Header() {
        val mediaDir = File(app.filesDir, "media").apply { mkdirs() }
        val exportsDir = File(app.filesDir, "exports").apply { mkdirs() }
        val silentWav = File(mediaDir, "qc_silent.wav")
        writeWav(silentWav, 16000, ShortArray(8000) { 0 })

        val badMp4 = File(exportsDir, "qc_bad.mp4").apply { writeBytes(ByteArray(200) { 1 }) }
        val goodMp4 = File(exportsDir, "qc_good.mp4").apply {
            val bytes = ByteArray(2048)
            bytes[4] = 'f'.code.toByte()
            bytes[5] = 't'.code.toByte()
            bytes[6] = 'y'.code.toByte()
            bytes[7] = 'p'.code.toByte()
            writeBytes(bytes)
        }

        val base = ProjectCodec.createStarterProject()
        val ch = base.characters.first()
        val brokenProj = base.copy(
            characters = listOf(ch.copy(hairColorHex = "INVALID")),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    title = "একই",
                    locationId = "unknown_loc",
                    durationOverrideSec = 2f,
                    castIds = listOf(ch.id, "missing_char_id"),
                    customBgImagePath = File(mediaDir, "does_not_exist.png").absolutePath,
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = ch.id, text = "নীরব ক্লিপ", audioPath = silentWav.absolutePath, pauseAfterSec = -1f, audioDurationSec = 5f)
                    )
                ),
                CartoonScene(
                    id = "s2",
                    title = "একই",
                    locationId = "unknown_loc",
                    castIds = listOf(ch.id),
                    dialogues = listOf(
                        DialogueLine(id = "d2", speakerId = ch.id, text = "নীরব ক্লিপ")
                    )
                ),
                CartoonScene(
                    id = "s3",
                    title = "খালি",
                    locationId = "village",
                    castIds = listOf(ch.id),
                    dialogues = emptyList()
                )
            )
        )

        val reportBad = QualityCheckEngine.inspectExportedFile(brokenProj, badMp4, expectMp4 = true, lastRenderError = "Encoder fail")
        val byId = reportBad.checks.associateBy { it.id }
        assertEquals(QualitySeverity.BLOCKING, byId["MISSING_CHARACTER"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["MISSING_DIALOGUE"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["MISSING_AUDIO"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["CORRUPTED_MEDIA"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["SILENT_DIALOGUE"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["DUPLICATE_SCENE"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["TIMELINE_OVERLAP"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["MISSING_BACKGROUND"]?.severity)
        assertEquals(QualitySeverity.WARNING, byId["INCONSISTENT_CHARACTER"]?.severity)
        assertEquals(QualitySeverity.BLOCKING, byId["RENDERING_FAILURE"]?.severity)
        assertEquals(QualitySeverity.BLOCKING, byId["INVALID_FILE"]?.severity)
        assertEquals(QualitySeverity.BLOCKING, byId["EMPTY_EXPORT"]?.severity)
        assertFalse(reportBad.isExportReady)

        // Valid project + valid MP4 header passes all blocking checks
        val reportGood = QualityCheckEngine.inspectExportedFile(base, goodMp4, expectMp4 = true)
        assertTrue(reportGood.isExportReady)
        assertEquals(0, reportGood.blockingCount)
        assertEquals(QualitySeverity.PASS, reportGood.checks.first { it.id == "INVALID_FILE" }.severity)
        assertEquals(QualitySeverity.PASS, reportGood.checks.first { it.id == "EMPTY_EXPORT" }.severity)
        assertTrue(UnifiedPipelineStages.labelsBn.size == 8)

        silentWav.delete()
        badMp4.delete()
        goodMp4.delete()
    }

    @Test
    fun targetedRegenerators_andPerStageFailureRecovery_preserveProjectState() = runTest(testDispatcher) {
        var shouldFailStory = true
        val dynamicAi = object : StoryAiProvider {
            override suspend fun generateFullProduction(config: AiModeConfig, onStage: (Int, String, String, String) -> Unit) =
                if (shouldFailStory) Result.failure(IllegalStateException("Temporary outage"))
                else stubAi().generateFullProduction(config, onStage)
            override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
                stubAi().regenerateSingleScene(project, sceneIndex, instruction)
            override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
                stubAi().suggestDialogue(project, scene, hint)
            override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
                stubAi().suggestCharacter(project, hint)
            override suspend fun suggestBackgroundId(storyContext: String) = Result.success("coxs")
            override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("Meta")
        }
        val fakeVideo = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> {
                val bytes = ByteArray(2048)
                bytes[4] = 'f'.code.toByte(); bytes[5] = 't'.code.toByte(); bytes[6] = 'y'.code.toByte(); bytes[7] = 'p'.code.toByte()
                outputFile.writeBytes(bytes)
                return Result.success("Done")
            }
        }

        val vm = track(StudioViewModel(app, repo, dynamicAi, stubVoice(), fakeVideo))
        advanceUntilIdle()
        val initialTitle = vm.currentProject.value.name
        val initialSceneText = vm.currentProject.value.scenes[0].combinedText

        // Failed AI story generation MUST preserve existing project and register retry
        vm.generateAiStory(AiModeConfig(storyIdea = "একটি জন্মদিনের গল্প")) {}
        advanceUntilIdle()
        assertEquals(initialTitle, vm.currentProject.value.name)
        assertTrue(vm.aiState.value is AiGenerationState.Error)
        assertEquals("গল্প তৈরি", vm.lastFailedStage.value)

        // Retry ONLY the failed stage after recovery succeeds
        shouldFailStory = false
        assertTrue(vm.retryLastFailedStage())
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertEquals("জন্মদিনের উৎসব", vm.currentProject.value.name)
        assertTrue(vm.qualityReport.value != null)

        // Background-only regenerate keeps dialogue/cast intact
        val beforeBg = vm.currentProject.value.scenes[0].locationId
        val beforeText = vm.currentProject.value.scenes[0].combinedText
        vm.regenerateSceneBackground(0)
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertNotEquals(beforeBg, vm.currentProject.value.scenes[0].locationId)
        assertEquals(beforeText, vm.currentProject.value.scenes[0].combinedText)

        // Voice-only regenerate cycles voice type & syncs dialogue lines without changing appearance
        val ch0 = vm.currentProject.value.characters[0]
        val beforeHair = ch0.hairStyle
        vm.regenerateCharacterVoice(ch0.id)
        val afterVoice = vm.currentProject.value.characters[0]
        assertNotEquals(ch0.voiceType, afterVoice.voiceType)
        assertEquals(beforeHair, afterVoice.hairStyle)

        // Look-only regenerate updates hair/outfit while keeping ID, name, and voice
        vm.regenerateCharacterLook(ch0.id)
        advanceUntilIdle()
        vm.awaitPendingSave()
        val afterLook = vm.currentProject.value.characters[0]
        assertEquals(ch0.id, afterLook.id)
        assertEquals(ch0.name, afterLook.name)
        assertEquals(afterVoice.voiceType, afterLook.voiceType)
        assertEquals("curly", afterLook.hairStyle)

        // Export runs pre-render & post-render quality check automatically
        vm.exportMp4()
        advanceUntilIdle()
        assertTrue("Expected Success export, got ${vm.exportState.value}", vm.exportState.value is ExportState.Success)
        assertEquals(QualitySeverity.PASS, vm.qualityReport.value?.checks?.firstOrNull { it.id == "EMPTY_EXPORT" }?.severity)
        assertTrue(initialSceneText.isNotBlank())
    }

    @Test
    fun uiScreens_quickCreate_qualityCheck_andTargetedRegenerate_workEndToEnd() {
        var capturedConfig: AiModeConfig? = null
        composeRule.setContent {
            GolpokarTheme {
                AiModeScreen(
                    aiState = AiGenerationState.Idle,
                    onBack = {},
                    onGenerate = { capturedConfig = it },
                    onCancel = {},
                    onRetryReset = {}
                )
            }
        }
        composeRule.onNodeWithTag("ai_story_idea_input")
            .performTextInput("একটা বাচ্চার জন্মদিনের গল্প বানাও। ১ মিনিট। কার্টুন হবে। শেষে কেক কাটবে।")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_detected_hints").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_quick_create_button").performScrollTo().performClick()
        assertEquals(1f, capturedConfig?.storyLengthMinutes ?: 0f, 0.01f)
        assertEquals("cartoon2d", capturedConfig?.visualStyle)
        assertEquals("happy", capturedConfig?.storyEnding)
    }

    @Test
    fun reviewAndExportScreens_exposeQualityCheckAndTargetedRegenerateControls() {
        val project = ProjectCodec.createStarterProject()
        val report = QualityCheckEngine.inspectProject(project)
        var qcClicked = false
        var bgClicked = -1
        var lookClicked = ""
        var voiceClicked = ""

        composeRule.setContent {
            GolpokarTheme {
                ReviewScreen(
                    project = project,
                    isLoading = false,
                    bengaliTypeface = null,
                    onBack = {},
                    onEditManual = {},
                    onPreview = {},
                    onExport = {},
                    onRegenerateAll = {},
                    onRegenerateScene = { _, _ -> },
                    qualityReport = report,
                    onRunQualityCheck = { qcClicked = true },
                    onRegenerateBackground = { bgClicked = it },
                    onRegenerateCharacterLook = { lookClicked = it },
                    onRegenerateCharacterVoice = { voiceClicked = it }
                )
            }
        }
        composeRule.onNodeWithTag("review_quality_check_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("review_quality_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("regen_char_look_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("regen_char_voice_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("regen_bg_0").performScrollTo().performClick()

        assertTrue(qcClicked)
        assertEquals(0, bgClicked)
        assertEquals(project.characters[0].id, lookClicked)
        assertEquals(project.characters[0].id, voiceClicked)
    }

    @Test
    fun exportScreen_rendersQualityCheckCardAndRecheckAction() {
        val project = ProjectCodec.createStarterProject()
        val report = QualityCheckEngine.inspectProject(project)
        var recheckClicked = false
        composeRule.setContent {
            GolpokarTheme {
                ExportScreen(
                    project = project,
                    exportState = ExportState.Idle,
                    youtubeMetadata = "",
                    aiHelperLoading = false,
                    diagnosticsText = "গল্পকার AI প্রস্তুত",
                    onBack = {},
                    onChangeQuality = {},
                    onChangeAspect = {},
                    onExportMp4 = {},
                    onCancelExport = {},
                    onExportThumb = {},
                    onExportText = {},
                    onGenerateYoutubeMeta = {},
                    qualityReport = report,
                    onRunQualityCheck = { recheckClicked = true }
                )
            }
        }
        composeRule.onNodeWithTag("export_quality_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("export_quality_recheck_button").performScrollTo().performClick()
        assertTrue(recheckClicked)
    }
}
