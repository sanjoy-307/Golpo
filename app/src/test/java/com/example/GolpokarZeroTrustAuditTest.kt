package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.HistoryMediaStatus
import com.example.data.ProjectCodec
import com.example.data.ProjectEntity
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.SeriesInfo
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceRecognitionResult
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarZeroTrustAuditTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var dbFile: File
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository

    private class StubVoiceProvider : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(
            VoiceStatus(isReady = false, hasBanglaVoice = false, hasEnglishVoice = false, messageBn = "Test")
        )
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("Offline"))
        override fun release() {}
    }

    private class StubAiProvider : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = Result.failure(IllegalStateException("Offline"))

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> =
            Result.success(project.scenes[sceneIndex].copy(title = "Edited: ${instruction.take(24)}"))

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.success(hint)

        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.success(CharacterProfile(id = "fc", name = hint.ifBlank { "নতুন" }))

        override suspend fun suggestBackgroundId(storyContext: String) = Result.success("village")

        override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("")
    }

    private class StubVideoEngine : VideoRenderEngine {
        override suspend fun renderProjectToMp4(
            project: CartoonProject,
            outputFile: File,
            onProgress: (Float, String) -> Unit,
            isCancelled: () -> Boolean
        ): Result<String> = Result.failure(IllegalStateException("No HW encoder"))
    }

    private fun makeSeedProject(): CartoonProject {
        val rafi = CharacterProfile(id = "ch_rafi", name = "রাফি", gender = "male", voiceType = "male", voicePitch = 0.96f, voiceSpeed = 1.0f)
        val mina = CharacterProfile(id = "ch_mina", name = "মিনা", gender = "female", voiceType = "female", voicePitch = 1.12f, voiceSpeed = 1.0f)
        val scenes = (1..3).map { num ->
            CartoonScene(
                id = "sc_$num",
                sceneNumber = num,
                title = "দৃশ্য $num",
                locationId = if (num == 2) "school" else "village",
                moodId = "noon",
                castIds = listOf("ch_rafi", "ch_mina"),
                primarySpeakerId = "ch_rafi",
                primaryAction = "talk",
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_$num",
                        speakerId = if (num == 2) "ch_mina" else "ch_rafi",
                        text = "এটি দৃশ্য $num এর সংলাপ।",
                        emotion = "neutral"
                    )
                )
            )
        }
        return ProjectCodec.normalize(
            CartoonProject(
                id = "proj_audit_1",
                name = "রহস্যময় দরজা",
                title = "রহস্যময় দরজা - পর্ব ১",
                language = "Bangla",
                sourceMode = "ai",
                characters = listOf(rafi, mina),
                scenes = scenes,
                series = SeriesInfo(
                    seriesId = "ser_door",
                    seriesTitle = "রহস্যময় দরজা",
                    episodeNumber = 1,
                    isStandalone = false
                )
            )
        )
    }

    private val trackedVms = mutableListOf<StudioViewModel>()

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms.add(it) }

    private fun buildVm(): StudioViewModel {
        val vm = track(
            StudioViewModel(
                application = app,
                repository = repo,
                aiProvider = StubAiProvider(),
                voiceProvider = StubVoiceProvider(),
                videoEngine = StubVideoEngine()
            )
        )
        vm.openProject(makeSeedProject())
        return vm
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        dbFile = File(app.cacheDir, "zero_trust_audit_${System.nanoTime()}.db")
        db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        Dispatchers.resetMain()
        if (db.isOpen) db.close()
        dbFile.delete()
        File("${dbFile.absolutePath}-wal").delete()
        File("${dbFile.absolutePath}-shm").delete()
    }

    @Test
    fun allElevenMandatoryVoiceCommands_parseAndExecuteVisibleStateChange() = runTest {
        val vm = buildVm()
        advanceUntilIdle()

        // 1. "একটা পাঁচ মিনিটের গল্প বানাও"
        var capturedAiConfig: AiModeConfig? = null
        val out1 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("একটা পাঁচ মিনিটের গল্প বানাও")),
            confirmed = true,
            onStartAiStory = { capturedAiConfig = it }
        )
        assertTrue("cmd1 failed: ${out1.message}", out1.success)
        assertEquals(5f, capturedAiConfig?.storyLengthMinutes ?: -1f, 0.01f)

        // 2. "একটা মজার বাংলা cartoon বানাও" (mixed Bangla + Latin!)
        capturedAiConfig = null
        val out2 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("একটা মজার বাংলা cartoon বানাও")),
            confirmed = true,
            onStartAiStory = { capturedAiConfig = it }
        )
        assertTrue("cmd2 failed: ${out2.message}", out2.success)
        assertEquals("funny", capturedAiConfig?.storyType)

        // 3. "একটা educational গল্প বানাও"
        capturedAiConfig = null
        val out3 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("একটা educational গল্প বানাও")),
            confirmed = true,
            onStartAiStory = { capturedAiConfig = it }
        )
        assertTrue("cmd3 failed: ${out3.message}", out3.success)
        assertEquals("educational", capturedAiConfig?.storyType)

        // 4. "গত episode-এর পরের গল্পটা বানাও"
        capturedAiConfig = null
        val out4 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("গত episode-এর পরের গল্পটা বানাও")),
            confirmed = true,
            onStartAiStory = { capturedAiConfig = it }
        )
        assertTrue("cmd4 failed: ${out4.message}", out4.success)
        assertEquals(2, capturedAiConfig?.episodeNumber)
        assertEquals("ser_door", capturedAiConfig?.continueSeriesId)

        // 5. "এই গল্পটা তিন মিনিটের করো"
        val out5 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("এই গল্পটা তিন মিনিটের করো")),
            confirmed = true
        )
        assertTrue("cmd5 failed: ${out5.message}", out5.success)
        assertEquals(180f, vm.currentProject.value.totalDurationSec, 1.0f)

        // 6. "এই character-টা একই রাখো"
        val out6 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("এই character-টা একই রাখো")),
            confirmed = true
        )
        assertTrue("cmd6 failed: ${out6.message}", out6.success)
        assertTrue(vm.currentProject.value.characters.any { it.isReusable })

        // 7. "scene 3 পরিবর্তন করো"
        val p7 = VoiceCommandParser.parse("scene 3 পরিবর্তন করো").getOrThrow()
        assertTrue("Expected RegenerateScene, got $p7", p7 is VoiceCommand.RegenerateScene)
        assertEquals(3, (p7 as VoiceCommand.RegenerateScene).sceneNumber)
        val out7Unconfirmed = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("scene 3 পরিবর্তন করো")),
            confirmed = false
        )
        assertTrue("Destructive scene edit must request confirmation first", out7Unconfirmed.requiresConfirmation)
        val out7 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("scene 3 পরিবর্তন করো")),
            confirmed = true
        )
        assertTrue("cmd7 failed: ${out7.message}", out7.success)
        assertEquals(2, vm.selectedSceneIndex.value)

        // 8. "শেষে happy ending দাও"
        val p8 = VoiceCommandParser.parse("শেষে happy ending দাও").getOrThrow()
        assertTrue("Expected SetStoryEnding, got $p8", p8 is VoiceCommand.SetStoryEnding)
        val out8 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("শেষে happy ending দাও")),
            confirmed = true
        )
        assertTrue("cmd8 failed: ${out8.message}", out8.success)
        assertEquals("happy", vm.currentProject.value.aiConfig?.storyEnding)
        assertEquals("clap", vm.currentProject.value.scenes.last().primaryAction)
        assertEquals("happy", vm.currentProject.value.scenes.last().dialogues.last().emotion)

        // 9. "মেয়েটার voice একটু নরম করো" — must update FEMALE character specifically!
        val beforeMinaPitch = vm.currentProject.value.characters.first { it.id == "ch_mina" }.voicePitch
        val beforeRafiStyle = vm.currentProject.value.characters.first { it.id == "ch_rafi" }.speakingStyle
        val out9 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("মেয়েটার voice একটু নরম করো")),
            confirmed = true
        )
        assertTrue("cmd9 failed: ${out9.message}", out9.success)
        val afterMina = vm.currentProject.value.characters.first { it.id == "ch_mina" }
        val afterRafi = vm.currentProject.value.characters.first { it.id == "ch_rafi" }
        assertTrue("Female voice pitch should soften", afterMina.voicePitch < beforeMinaPitch)
        assertEquals("নরম ও কোমল", afterMina.speakingStyle)
        assertEquals("Male voice should remain untouched", beforeRafiStyle, afterRafi.speakingStyle)

        // 10. "এই scene-এ বৃষ্টি দাও" AND scene-targeted "scene 2-এ বৃষ্টি দাও"
        val out10a = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("scene 2-এ বৃষ্টি দাও")),
            confirmed = true
        )
        assertTrue("cmd10a failed: ${out10a.message}", out10a.success)
        assertEquals("rain", vm.currentProject.value.scenes[1].moodId)
        assertEquals("rain", vm.currentProject.value.scenes[1].ambientSound)

        val out10b = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("এই scene-এ বৃষ্টি দাও")),
            confirmed = true
        )
        assertTrue("cmd10b failed: ${out10b.message}", out10b.success)
        assertEquals("rain", vm.currentProject.value.scenes[vm.selectedSceneIndex.value].moodId)

        // 11. "এই গল্পটা English-এ করো"
        val out11 = vm.executeVoiceCommandResult(
            VoiceRecognitionResult(matches = listOf("এই গল্পটা English-এ করো")),
            confirmed = true
        )
        assertTrue("cmd11 failed: ${out11.message}", out11.success)
        assertEquals("English", vm.currentProject.value.language)
        assertEquals("English", vm.currentProject.value.aiConfig?.language)
    }

    @Test
    fun adversarialVoiceSafety_rejectsNegationNoiseLowConfidenceAndResolvesSelfCorrection() {
        assertTrue(VoiceCommandParser.parse("scene 2 delete করো না").isFailure)
        assertTrue(VoiceCommandParser.parse("don't delete project").isFailure)
        assertTrue(VoiceCommandParser.parse("গল্পটা কীভাবে বানাবো?").isFailure)

        val noiseEval = VoiceCommandParser.evaluateRecognition(
            VoiceRecognitionResult(matches = listOf("নতুন দৃশ্য যোগ করো"), speechDetected = false, peakRmsDb = -1.0f)
        )
        assertTrue(noiseEval.first.isFailure)
        assertEquals("REJECTED_NOISE_ONLY", noiseEval.second.safetyStatus)

        val lowConfDelete = VoiceCommandParser.evaluateRecognition(
            VoiceRecognitionResult(matches = listOf("project delete করো"), confidences = floatArrayOf(0.50f))
        )
        assertTrue(lowConfDelete.first.isFailure)
        assertEquals("REJECTED_LOW_CONFIDENCE", lowConfDelete.second.safetyStatus)

        val corrected = VoiceCommandParser.parse("দৃশ্য 1 নয়, না, দৃশ্য 2 দেখাও").getOrThrow()
        assertEquals(VoiceCommand.SelectScene(2), corrected)

        val hyphenMins = VoiceCommandParser.parse("একটা তিন-মিনিটের গল্প বানাও").getOrThrow()
        assertTrue(hyphenMins is VoiceCommand.CreateStoryFromPrompt)
        assertEquals(3f, (hyphenMins as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.01f)
    }

    @Test
    fun localHistoryPersistence_detectsMissingMediaAndOrphansAndNeverAutoDeletes() = runTest {
        val exportsDir = repo.exportsDir()
        val realMp4 = File(exportsDir, "audit_valid_ep1.mp4").apply {
            writeBytes(ByteArray(2048) { 1 })
        }
        val orphanMp4 = File(exportsDir, "orphan_leftover.mp4").apply {
            writeBytes(ByteArray(1536) { 2 })
        }

        val saved = repo.saveProject(
            makeSeedProject().copy(
                lastExportedVideoPath = realMp4.absolutePath,
                lastExportedAtMs = System.currentTimeMillis(),
                lastQualityScore = 92,
                exportStatus = "exported"
            )
        )

        // Initial integrity scan: READY + detects orphan (WITHOUT deleting it!)
        val report1 = repo.scanHistoryIntegrity(listOf(saved))
        assertEquals(HistoryMediaStatus.READY, report1.statusByProjectId[saved.id])
        assertEquals(1, report1.validExportCount)
        assertEquals(0, report1.missingMediaCount)
        assertTrue("Orphan must be detected", orphanMp4.name in report1.orphanExportFiles)
        assertTrue("Orphan file must NEVER be auto-deleted", orphanMp4.exists())

        // Close and reopen REAL SQLite database file to prove persistence survives restart
        db.close()
        val reopenedDb = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val reopenedRepo = StudioRepository(app, reopenedDb)
            val loaded = reopenedRepo.loadProject(saved.id)
            assertNotNull("Saved project must survive DB reopen", loaded)
            assertEquals(realMp4.absolutePath, loaded!!.lastExportedVideoPath)
            assertEquals(92, loaded.lastQualityScore)
            assertEquals("exported", loaded.exportStatus)

            // Delete MP4 file on disk — scanner must honestly flag MISSING_MEDIA and keep DB row!
            assertTrue(realMp4.delete())
            val reportAfterDelete = reopenedRepo.scanHistoryIntegrity(listOf(loaded))
            assertEquals(HistoryMediaStatus.MISSING_MEDIA, reportAfterDelete.statusByProjectId[loaded.id])
            assertEquals(1, reportAfterDelete.missingMediaCount)
            assertNotNull("Project record must NEVER be auto-deleted when MP4 disappears", reopenedRepo.loadProject(loaded.id))

            // Insert malformed row — valid projects remain readable & corruption count increments
            reopenedDb.projectDao().upsert(
                ProjectEntity(
                    id = "corrupt_row_1",
                    name = "broken",
                    sourceMode = "manual",
                    sceneCount = 0,
                    totalDurationSec = 0f,
                    payloadJson = "{NOT_VALID_JSON",
                    createdAt = 1L,
                    updatedAt = 2L
                )
            )
            val emitted = reopenedRepo.projectsFlow.first()
            assertEquals(1, emitted.size)
            assertEquals(saved.id, emitted.first().id)
            assertEquals(1, reopenedRepo.corruptedProjectCount.value)
        } finally {
            reopenedDb.close()
            orphanMp4.delete()
        }
    }

    @Test
    fun authoritativeTimelineAndNarrationVisualSync_workEndToEnd() {
        val project = makeSeedProject().copy(
            scenes = listOf(
                CartoonScene(
                    id = "sc_a",
                    sceneNumber = 1,
                    locationId = "portal",
                    moodId = "noon",
                    castIds = listOf("ch_rafi", "ch_mina"),
                    primarySpeakerId = "ch_rafi",
                    primaryAction = "talk",
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "ch_rafi", text = "রাফি দরজার দিকে দৌড়ে গেল।", emotion = "neutral"),
                        DialogueLine(id = "d2", speakerId = "ch_mina", text = "আকাশ কালো হয়ে গেল এবং বৃষ্টি শুরু হলো।", emotion = "neutral")
                    )
                ),
                CartoonScene(
                    id = "sc_b",
                    sceneNumber = 2,
                    locationId = "room",
                    moodId = "noon",
                    castIds = listOf("ch_mina"),
                    primarySpeakerId = "ch_mina",
                    primaryAction = "talk",
                    dialogues = listOf(
                        DialogueLine(id = "d3", speakerId = "ch_mina", text = "মেয়েটি ভয় পেয়ে পিছিয়ে গেল।", emotion = "happy")
                    )
                )
            )
        )

        val timeline = AuthoritativeTimelineBuilder.build(project)
        assertEquals(0, timeline.overlapCount)
        assertEquals(0, timeline.timelineGapCount)
        assertEquals(0, timeline.orphanSpeakerCount)
        assertEquals(3, timeline.allDialogues.size)
        assertEquals("sc_a", timeline.findActiveSceneAt(0.2f)?.sceneId)
        assertEquals("d1", timeline.findActiveDialogueAt(0.2f)?.dialogueId)

        // Pre-alignment QualityCheck must BLOCK rain/dark contradictions!
        val beforeReport = QualityCheckEngine.inspectProject(project)
        val beforeAlign = beforeReport.checks.first { it.id == "SCENERY_CONSISTENCY" }
        assertEquals(QualitySeverity.BLOCKING, beforeAlign.severity)
        assertFalse(beforeReport.isExportReady)
        val timelineCheck = beforeReport.checks.first { it.id == "TIMELINE_SYNC" }
        assertEquals(QualitySeverity.PASS, timelineCheck.severity)

        // Semantic cues derive exact actions/moods/emotions/props
        val cueRun = NarrationVisualSyncEngine.deriveCue("রাফি দরজার দিকে দৌড়ে গেল।")
        assertEquals("run", cueRun.suggestedAction)
        assertTrue("door_mystery" in cueRun.suggestedProps)
        val cueStorm = NarrationVisualSyncEngine.deriveCue("আকাশ কালো হয়ে গেল এবং বৃষ্টি শুরু হলো।")
        assertEquals("rain", cueStorm.suggestedMood)
        val cueFear = NarrationVisualSyncEngine.deriveCue("মেয়েটি ভয় পেয়ে পিছিয়ে গেল।")
        assertEquals("scared", cueFear.suggestedEmotion)

        // Aligning scene 1 fixes weather mismatch cleanly
        val aligned = project.copy(scenes = project.scenes.map { NarrationVisualSyncEngine.alignSceneToNarration(it) })
        assertEquals("rain", aligned.scenes[0].moodId)
        assertEquals("run", aligned.scenes[0].primaryAction)
        assertTrue("door_mystery" in aligned.scenes[0].props)
        assertFalse(NarrationVisualSyncEngine.auditProjectAlignment(aligned).any { it.sceneNumber == 1 })
    }
}
