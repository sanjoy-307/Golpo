package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.LocalOfflineKeywordAdapter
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
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.ReferenceStyleProfile
import com.example.domain.StickerItem
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarSelfAuditBreakTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun makeSilentVoice(): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> =
            MutableStateFlow(VoiceStatus(true, false, true, "Test voice"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(
            text: String, language: String, speed: Float, pitch: Float, outputFile: File
        ): Result<Float> = Result.failure(IllegalStateException("Unavailable in test"))
        override fun release() {}
    }

    private fun makeVm(
        ai: StoryAiProvider = LocalOfflineKeywordAdapter(),
        videoEngine: VideoRenderEngine? = null
    ): Pair<StudioViewModel, AppDatabase> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = StudioRepository(app, db)
        val vm = StudioViewModel(app, repo, ai, makeSilentVoice(), videoEngine)
        return vm to db
    }

    private open class StubStoryProvider(
        private val onStory: suspend (AiModeConfig) -> Result<CartoonProject> = {
            Result.failure(IllegalStateException("not implemented"))
        },
        private val onBg: suspend (String) -> Result<String> = {
            Result.failure(IllegalStateException("not implemented"))
        }
    ) : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = onStory(config)

        override suspend fun regenerateSingleScene(
            project: CartoonProject, sceneIndex: Int, instruction: String
        ): Result<CartoonScene> = Result.failure(IllegalStateException("unimplemented"))

        override suspend fun suggestDialogue(
            project: CartoonProject, scene: CartoonScene, hint: String
        ): Result<String> = Result.failure(IllegalStateException("unimplemented"))

        override suspend fun suggestCharacter(
            project: CartoonProject, hint: String
        ): Result<CharacterProfile> = Result.failure(IllegalStateException("unimplemented"))

        override suspend fun suggestBackgroundId(storyContext: String): Result<String> = onBg(storyContext)

        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> =
            Result.failure(IllegalStateException("unimplemented"))
    }

    @Test
    fun multiAiOrchestrator_failsOverOnTransientErrorAndOpensCircuitBreaker() = runTest {
        val primaryCalls = AtomicInteger(0)
        val backupCalls = AtomicInteger(0)

        val failingPrimary = StubStoryProvider(onStory = {
            primaryCalls.incrementAndGet()
            Result.failure(IllegalStateException("503 Service unavailable"))
        })
        val workingBackup = StubStoryProvider(onStory = { cfg ->
            backupCalls.incrementAndGet()
            Result.success(ProjectCodec.createStarterProject().copy(title = "Backup: ${cfg.storyIdea}"))
        })

        val orch = AiOrchestrator(
            primaryStoryProvider = failingPrimary,
            retryDelayMs = 1L,
            circuitFailureThreshold = 2,
            circuitCooldownMs = 60_000L
        )
        orch.registerAdapter(
            AiProviderRegistration(
                id = "backup_cloud",
                displayName = "Backup Cloud AI",
                capabilities = setOf(AiCapability.STORY_GENERATION),
                isLocalOffline = false,
                priority = 20,
                adapter = workingBackup
            )
        )

        val res = orch.generateFullProduction(AiModeConfig(storyIdea = "বন্ধুত্বের গল্প")) { _, _, _, _ -> }
        assertTrue(res.isSuccess)
        assertTrue(res.getOrThrow().title.startsWith("Backup:"))
        assertEquals(2, primaryCalls.get()) // 1 initial + 1 transient retry
        assertEquals(1, backupCalls.get())
        assertTrue(orch.healthOf("firebase_gemini").isCircuitOpen(System.currentTimeMillis()))

        // Next call skips open circuit primary directly
        val res2 = orch.generateFullProduction(AiModeConfig(storyIdea = "দ্বিতীয় গল্প")) { _, _, _, _ -> }
        assertTrue(res2.isSuccess)
        assertEquals(2, primaryCalls.get())
        assertEquals(2, backupCalls.get())
    }

    @Test
    fun multiAiOrchestrator_neverRetriesOrMasksHttp403AppCheckError() = runTest {
        val calls = AtomicInteger(0)
        val authFailPrimary = StubStoryProvider(onStory = {
            calls.incrementAndGet()
            Result.failure(IllegalStateException("HTTP 403 App Check token rejected"))
        })
        val backupCalls = AtomicInteger(0)
        val orch = AiOrchestrator(primaryStoryProvider = authFailPrimary, retryDelayMs = 1L)
        orch.registerAdapter(
            AiProviderRegistration(
                id = "backup",
                displayName = "Backup",
                capabilities = setOf(AiCapability.STORY_GENERATION),
                isLocalOffline = false,
                priority = 20,
                adapter = StubStoryProvider(onStory = {
                    backupCalls.incrementAndGet()
                    Result.success(ProjectCodec.createStarterProject())
                })
            )
        )

        val res = orch.generateFullProduction(AiModeConfig(storyIdea = "টেস্ট")) { _, _, _, _ -> }
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()!!.message!!.contains("403"))
        assertEquals(1, calls.get())
        assertEquals(0, backupCalls.get())
    }

    @Test
    fun localOfflineAdapter_matchesBackgroundsHonestlyAndRefusesFakeStoryGeneration() = runTest {
        val offline = LocalOfflineKeywordAdapter()
        assertEquals("school", offline.suggestBackgroundId("স্কুলে ছাত্ররা ক্লাস করছে").getOrThrow())
        assertEquals("river", offline.suggestBackgroundId("নদীর ঘাটে নৌকা চলছে").getOrThrow())
        assertEquals("sundarban", offline.suggestBackgroundId("গভীর বনে বাঘ").getOrThrow())
        assertTrue(offline.generateFullProduction(AiModeConfig(storyIdea = "টেস্ট")) { _, _, _, _ -> }.isFailure)
        assertTrue(offline.suggestCharacter(ProjectCodec.createStarterProject(), "হিরো").isFailure)
        assertTrue(offline.suggestDialogue(ProjectCodec.createStarterProject(), CartoonScene(), "মজার").isFailure)
    }

    @Test
    fun voiceCommandParser_parsesBanglaBanglishEnglishAndRejectsGarbage() {
        assertTrue(VoiceCommandParser.parse("Background change করো").getOrThrow() is VoiceCommand.ChangeBackground)
        assertEquals(
            "school",
            (VoiceCommandParser.parse("স্কুলের background দাও").getOrThrow() as VoiceCommand.ChangeBackground).locationId
        )
        assertTrue(VoiceCommandParser.parse("Character-এর voice change করো").getOrThrow() is VoiceCommand.ChangeCharacterVoice)
        assertTrue(VoiceCommandParser.parse("এই scene regenerate করো").getOrThrow() is VoiceCommand.RegenerateScene)
        assertEquals(
            30f,
            (VoiceCommandParser.parse("Video 30 seconds করো").getOrThrow() as VoiceCommand.SetVideoDuration).targetTotalSeconds,
            0.01f
        )
        assertEquals(
            "closeup",
            (VoiceCommandParser.parse("Camera close-up করো").getOrThrow() as VoiceCommand.SetCamera).angle
        )
        assertEquals(
            "funny",
            (VoiceCommandParser.parse("Funny emotion দাও").getOrThrow() as VoiceCommand.SetEmotion).emotion
        )
        val createCmd = VoiceCommandParser.parse("এই গল্পটা ১ মিনিটের cartoon বানাও").getOrThrow() as VoiceCommand.CreateStoryFromPrompt
        assertEquals(1f, createCmd.durationMinutes, 0.01f)
        assertTrue(VoiceCommandParser.parse("undo").getOrThrow() is VoiceCommand.Undo)
        assertTrue(VoiceCommandParser.parse("").isFailure)
        assertTrue(VoiceCommandParser.parse("xyzzy random unknown phrase").isFailure)
    }

    @Test
    fun studioViewModel_executesVoiceCommandsWithUndo() {
        val (vm, db) = makeVm()
        try {
            val origLoc = vm.currentProject.value.scenes.first().locationId
            vm.executeVoiceCommand("Background change করো")
            assertNotEquals(origLoc, vm.currentProject.value.scenes.first().locationId)

            vm.executeVoiceCommand("Camera close-up করো")
            assertEquals("closeup", vm.currentProject.value.scenes.first().cameraAngle)

            vm.executeVoiceCommand("Funny emotion দাও")
            assertEquals("funny", vm.currentProject.value.scenes.first().dialogues.first().emotion)

            vm.executeVoiceCommand("Video 30 seconds করো")
            assertEquals(30f, vm.currentProject.value.totalDurationSec, 0.5f)

            // Undo restores duration back cleanly
            vm.executeVoiceCommand("undo")
            assertNotEquals(30f, vm.currentProject.value.totalDurationSec, 0.5f)
        } finally {
            vm.releaseForTest()
            db.close()
        }
    }

    @Test
    fun referenceProfilePostProcess_appliesCinematicCuesAndRespectsExplicitUserStyle() {
        val base = ProjectCodec.createStarterProject().copy(
            scenes = listOf(
                CartoonScene(sceneNumber = 1, cameraAngle = "wide", cameraMovement = "static", lighting = "natural", transition = "none"),
                CartoonScene(sceneNumber = 2, cameraAngle = "wide", cameraMovement = "static", lighting = "natural", transition = "none")
            )
        )
        val ref = ReferenceStyleProfile(
            visualStyleHint = "anime",
            pacing = "fast",
            lightingStyle = "golden",
            movementEnergy = "energetic"
        )

        // When user left default visualStyle, reference hint applies
        val defaultCfg = AiModeConfig(visualStyle = "cartoon2d")
        val directedDefault = FirebaseAiStoryProvider.applyReferenceProfilePostProcess(base, defaultCfg, ref)
        assertEquals("anime", directedDefault.settings.visualStyle)
        assertEquals("golden", directedDefault.scenes[0].lighting)
        assertNotEquals("static", directedDefault.scenes[0].cameraMovement)
        assertEquals("slide", directedDefault.scenes[1].transition)
        assertTrue(directedDefault.settings.secondsPerChar < 0.08f)

        // When user explicitly chose comic style, explicit user choice WINS over reference video!
        val explicitCfg = AiModeConfig(visualStyle = "comic")
        val directedExplicit = FirebaseAiStoryProvider.applyReferenceProfilePostProcess(base, explicitCfg, ref)
        assertEquals("comic", directedExplicit.settings.visualStyle)
    }

    @Test
    fun breakTests_corruptDataDuplicateIdsHugeInputsAndPathTraversal() {
        // 1. Corrupt JSON
        assertTrue(ProjectCodec.fromJson("{not valid json").isFailure)
        assertTrue(ProjectCodec.fromJson("").isFailure)

        // 2. NaN / Infinity / duplicate IDs / extreme sizes
        val chA = CharacterProfile(id = "dup", name = "A", bodyType = Float.NaN, voicePitch = Float.POSITIVE_INFINITY)
        val chB = CharacterProfile(id = "dup", name = "B", heightScale = -99f)
        val normalized = ProjectCodec.normalize(
            CartoonProject(
                name = "খ".repeat(300),
                characters = listOf(chA, chB),
                scenes = listOf(
                    CartoonScene(
                        durationOverrideSec = Float.NaN,
                        cameraZoom = 99f,
                        locationId = "nonexistent_place",
                        stickers = List(80) { StickerItem(emoji = "⭐", x = 5f, y = -2f, size = 999f) },
                        dialogues = listOf(DialogueLine(speakerId = "ghost_id", text = "হ".repeat(5000)))
                    )
                ),
                settings = ProjectSettings(bgmVolume = Float.NaN, secondsPerChar = -5f)
            )
        )
        assertEquals(2, normalized.characters.map { it.id }.distinct().size)
        assertTrue(normalized.name.length <= 60)
        assertEquals("village", normalized.scenes.first().locationId)
        assertEquals(40, normalized.scenes.first().stickers.size)
        assertEquals(2000, normalized.scenes.first().dialogues.first().text.length)
        assertTrue(normalized.settings.bgmVolume.isFinite())

        // 3. Path traversal sanitization
        val evilName = ProjectCodec.safeFileName("../../etc/passwd\u0000:*.mp4", "mp4")
        assertFalse(evilName.contains(".."))
        assertFalse(evilName.contains("/"))
        assertFalse(evilName.contains("\\"))
        assertTrue(evilName.endsWith(".mp4"))

        // 4. Corrupt WAV file handled safely without throwing
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val badWav = File(ctx.cacheDir, "corrupt_${System.nanoTime()}.wav")
        try {
            badWav.writeBytes("RIFFxxxxWAVEfmt garbage".toByteArray())
            assertNull(AudioMixRenderer.decodeWavToMonoFloat(badWav, 22050))
        } finally {
            badWav.delete()
        }
    }

    @Test
    fun stressTest_thirtyScenesTwelveCharactersMixesAndRendersWithoutCrash() {
        val chars = (1..12).map { i ->
            Catalogs.readyCharacters[i % Catalogs.readyCharacters.size].copy(id = "ch_$i", name = "চরিত্র $i")
        }
        val scenes = (1..30).map { i ->
            CartoonScene(
                sceneNumber = i,
                locationId = Catalogs.locations[i % Catalogs.locations.size].id,
                moodId = Catalogs.moods[i % Catalogs.moods.size].id,
                lighting = Catalogs.lightingOptions[i % Catalogs.lightingOptions.size].id,
                cameraAngle = Catalogs.cameraAngles[i % Catalogs.cameraAngles.size].id,
                cameraMovement = Catalogs.cameraMovements[i % Catalogs.cameraMovements.size].id,
                primaryAction = Catalogs.animations[i % Catalogs.animations.size].id,
                castIds = listOf(chars[i % 12].id, chars[(i + 1) % 12].id),
                primarySpeakerId = chars[i % 12].id,
                durationOverrideSec = 2.0f,
                sfxId = if (i % 5 == 0) "pop" else "none",
                dialogues = listOf(DialogueLine(speakerId = chars[i % 12].id, text = "দৃশ্য $i সংলাপ চলছে!"))
            )
        }
        val bigProj = CartoonProject(
            name = "স্ট্রেস টেস্ট প্রজেক্ট",
            characters = chars,
            scenes = scenes,
            settings = ProjectSettings(bgmMood = "calm", bgmVolume = 0.3f)
        )

        val json = ProjectCodec.toJson(bigProj)
        val roundTripped = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(30, roundTripped.scenes.size)
        assertEquals(12, roundTripped.characters.size)

        val mix = AudioMixRenderer.mixProjectToPcm16(roundTripped, sampleRate = 8000)
        assertTrue(mix.samples.isNotEmpty())
        assertTrue(mix.hasBgm)
        assertEquals(6, mix.sfxCount)

        val bmp = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        roundTripped.scenes.forEach { sc ->
            CartoonCanvasRenderer.renderFrame(canvas, 270, 480, roundTripped, sc, 0.5f, 2.0f)
        }
        bmp.recycle()
    }

    @Test
    fun emptyStory_isRejectedHonestlyWithClearMessage() {
        val (vm, db) = makeVm()
        try {
            vm.generateAiStory(AiModeConfig(storyIdea = "   ")) {}
            assertTrue(vm.aiState.value is AiGenerationState.Error)
        } finally {
            vm.releaseForTest()
            db.close()
        }
    }

    @Test
    fun rapidDuplicateExportCalls_cancelPreviousJobCleanly() = runTest {
        val cancelTokens = mutableListOf<() -> Boolean>()
        val fakeEngine = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> {
                cancelTokens.add(isCancelled)
                repeat(10) {
                    if (isCancelled()) return Result.failure(InterruptedException("cancelled"))
                    delay(10L)
                }
                return Result.success("ok")
            }
        }
        val (vm, db) = makeVm(videoEngine = fakeEngine)
        try {
            vm.exportMp4()
            vm.exportMp4()
            vm.cancelExport()
            assertEquals(com.example.domain.ExportState.Idle, vm.exportState.value)
            assertFalse(vm.exportState.value is com.example.domain.ExportState.Error)
        } finally {
            vm.releaseForTest()
            db.close()
        }
    }

    @Test
    fun voiceCommandFabAndDialog_workEndToEndInMainActivity() {
        composeRule.onNodeWithTag("voice_command_fab").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("voice_cmd_input").assertIsDisplayed().performTextInput("Camera close-up করো")
        composeRule.onNodeWithTag("voice_cmd_run_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_cmd_result").assertIsDisplayed()
    }
}
