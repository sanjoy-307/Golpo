package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.domain.StickerItem
import com.example.engine.CartoonCanvasRenderer
import com.example.ui.screens.PreviewScreen
import com.example.ui.theme.GolpokarTheme
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
class GolpokarRegressionTest {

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

    @Test
    fun `stress test renders all 24 locations, 6 moods, and 15 animations without crashing`() {
        val chars = (1..4).map { idx ->
            CharacterProfile(
                id = "c_$idx",
                name = "চরিত্র $idx",
                outfitType = Catalogs.outfits[idx % Catalogs.outfits.size].id,
                hairStyle = Catalogs.hairStyles[idx % Catalogs.hairStyles.size].id,
                handItem = Catalogs.handItems[idx % Catalogs.handItems.size].id
            )
        }
        val project = CartoonProject(name = "স্ট্রেস টেস্ট", characters = chars)
        val bmp = Bitmap.createBitmap(240, 426, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        var renderedCount = 0
        Catalogs.locations.forEachIndexed { idx, loc ->
            val mood = Catalogs.moods[idx % Catalogs.moods.size].id
            val anim = Catalogs.animations[idx % Catalogs.animations.size].id
            val scene = CartoonScene(
                locationId = loc.id,
                moodId = mood,
                castIds = chars.map { it.id },
                primaryAction = anim,
                cameraAngle = Catalogs.cameraAngles[idx % Catalogs.cameraAngles.size].id,
                cameraMovement = Catalogs.cameraMovements[idx % Catalogs.cameraMovements.size].id,
                transition = Catalogs.transitions[idx % Catalogs.transitions.size].id,
                filter = Catalogs.filters[idx % Catalogs.filters.size].id,
                props = Catalogs.props.take(4).map { it.id },
                stickers = listOf(StickerItem(emoji = "🎉", x = 0.5f, y = 0.2f)),
                dialogues = listOf(DialogueLine(speakerId = chars.first().id, text = "স্ট্রেস টেস্ট ${loc.labelBn}"))
            )
            CartoonCanvasRenderer.renderFrame(canvas, 240, 426, project, scene, 0.25f, 3.0f)
            renderedCount++
        }
        bmp.recycle()
        assertEquals(Catalogs.locations.size, renderedCount)
        assertTrue(renderedCount >= 30)
    }

    @Test
    fun `stress test long project with 10 chars and 25 scenes round-trips JSON identically`() {
        val chars = (1..10).map { CharacterProfile(id = "ch_$it", name = "নাম $it", age = 10 + it) }
        val scenes = (1..25).map { idx ->
            CartoonScene(
                sceneNumber = idx,
                title = "দৃশ্য $idx",
                locationId = Catalogs.locations[idx % Catalogs.locations.size].id,
                moodId = Catalogs.moods[idx % Catalogs.moods.size].id,
                castIds = listOf(chars[idx % 10].id),
                cameraMovement = "zoom_in",
                captionOffsetY = 510f,
                captionColorHex = "#FFD93D",
                stickers = listOf(StickerItem(id = "stk_$idx", emoji = "⭐", x = 0.42f, y = 0.28f, size = 60f)),
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_$idx",
                        speakerId = chars[idx % 10].id,
                        text = "দীর্ঘ গল্পের সংলাপ নম্বর $idx",
                        speed = 1.15f,
                        pitch = 0.92f,
                        audioDurationSec = 4.0f,
                        trimStartSec = 0.5f,
                        trimEndSec = 3.5f
                    )
                )
            )
        }
        val original = CartoonProject(
            id = "stress_proj",
            name = "দীর্ঘ কার্টুন",
            title = "মহা গল্প",
            fullStory = "অনেক বড় গল্প। ".repeat(40),
            characters = chars,
            scenes = scenes,
            settings = ProjectSettings(aspectRatio = "16:9", captionY = 500f, captionColorHex = "#FFFFFF")
        )

        val json = ProjectCodec.toJson(original)
        val restored = ProjectCodec.fromJson(json).getOrThrow()

        assertEquals(original.title, restored.title)
        assertEquals(10, restored.characters.size)
        assertEquals(25, restored.scenes.size)
        assertEquals(0.5f, restored.scenes[0].dialogues[0].trimStartSec)
        assertEquals(3.5f, restored.scenes[0].dialogues[0].trimEndSec)
        assertEquals(0.42f, restored.scenes[5].stickers[0].x)
        assertEquals("zoom_in", restored.scenes[10].cameraMovement)
    }

    @Test
    fun `voice trim speed and pause calculate effective scene duration accurately`() {
        val scene = CartoonScene(
            dialogues = listOf(
                DialogueLine(
                    speakerId = "c1",
                    text = "টেস্ট",
                    audioDurationSec = 10f,
                    trimStartSec = 2f,
                    trimEndSec = 6f, // trimmed = 4s
                    speed = 2.0f,    // 4 / 2 = 2s
                    pauseAfterSec = 0.5f // +0.5 = 2.5s
                )
            )
        )
        assertEquals(2.5f, scene.effectiveDurationSec(0.08f), 0.01f)
    }

    @Test
    fun `viewmodel undo redo, sticker clamping, and single-scene regen preserve other scenes`() = runTest {
        val fakeAi = FakeStoryAiProvider()
        val vm = track(StudioViewModel(app, repo, fakeAi, FakeVoiceProvider(), FakeVideoEngine(shouldFail = false)))

        // Undo/Redo story meta
        val origName = vm.currentProject.value.name
        vm.updateStoryMeta("নতুন নাম", "নতুন টাইটেল", "ধারণা", "গল্প", "শিক্ষা")
        assertEquals("নতুন নাম", vm.currentProject.value.name)
        vm.undo()
        assertEquals(origName, vm.currentProject.value.name)
        vm.redo()
        assertEquals("নতুন নাম", vm.currentProject.value.name)

        // Sticker position clamping
        vm.addSticker(0, "🔥")
        val stkId = vm.currentProject.value.scenes[0].stickers.first().id
        vm.updateStickerPosition(0, stkId, x = 5.0f, y = -2.0f, size = 999f)
        val clamped = vm.currentProject.value.scenes[0].stickers.first()
        assertEquals(0.95f, clamped.x, 0.001f)
        assertEquals(0.05f, clamped.y, 0.001f)
        assertEquals(120f, clamped.size, 0.001f)

        // Single-scene regenerate preserves OTHER scenes + keeps custom stickers & caption style
        val otherSceneBefore = vm.currentProject.value.scenes[1]
        vm.updateScene(0) { it.copy(captionColorHex = "#00FF00", captionOffsetY = 444f, props = listOf("chair")) }
        vm.regenerateScene(0, "আরও মজার করো")
        advanceUntilIdle()
        vm.awaitPendingSave()

        val afterFirst = vm.currentProject.value.scenes[0]
        val afterSecond = vm.currentProject.value.scenes[1]
        assertEquals("পুনর্নির্মিত সংলাপ", afterFirst.combinedText)
        assertEquals("#00FF00", afterFirst.captionColorHex)
        assertEquals(444f, afterFirst.captionOffsetY, 0.01f)
        assertEquals(1, afterFirst.stickers.size)
        assertEquals(listOf("chair"), afterFirst.props)
        assertEquals(otherSceneBefore.id, afterSecond.id)
        assertEquals(otherSceneBefore.combinedText, afterSecond.combinedText)
    }

    @Test
    fun `viewmodel AI error and retry never duplicate scenes or corrupt project`() = runTest {
        val fakeAi = FakeStoryAiProvider(failFirstAttempt = true)
        val vm = track(StudioViewModel(app, repo, fakeAi, FakeVoiceProvider(), FakeVideoEngine(shouldFail = false)))

        var navigated = false
        vm.generateAiStory(AiModeConfig(storyIdea = "সততার গল্প")) { navigated = true }
        advanceUntilIdle()

        assertTrue(vm.aiState.value is AiGenerationState.Error)
        assertTrue(!navigated)

        // Retry succeeds cleanly with exact expected count
        vm.generateAiStory(AiModeConfig(storyIdea = "সততার গল্প")) { navigated = true }
        val deadline = System.currentTimeMillis() + 3000L
        while (!navigated && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            if (!navigated) Thread.sleep(20)
        }

        assertTrue(navigated)
        assertTrue(vm.aiState.value is AiGenerationState.Success)
        assertEquals(2, vm.currentProject.value.scenes.size)
        assertEquals(2, vm.currentProject.value.characters.size)
    }

    @Test
    fun `viewmodel deleteProject cancels pending autosave so project is not resurrected`() = runTest {
        val vm = track(StudioViewModel(app, repo, FakeStoryAiProvider(), FakeVoiceProvider(), FakeVideoEngine(false)))
        vm.createNewManualProject()
        advanceUntilIdle()
        val id = vm.currentProject.value.id

        vm.updateStoryMeta("মুছে ফেলার আগে এডিট", "টাইটেল", "", "", "")
        vm.deleteProject(id)
        val deadline = System.currentTimeMillis() + 3000L
        while (repo.projectsFlow.first().any { it.id == id } && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(20)
        }

        assertTrue(repo.projectsFlow.first().none { it.id == id })
    }

    @Test
    fun `viewmodel export cancel returns to Idle instead of Error`() = runTest {
        val vm = track(StudioViewModel(app, repo, FakeStoryAiProvider(), FakeVoiceProvider(), FakeVideoEngine(shouldFail = false, delayMs = 2000L)))
        vm.exportMp4()
        vm.cancelExport()
        advanceUntilIdle()

        assertEquals(ExportState.Idle, vm.exportState.value)
    }

    @Test
    fun `preview screen displays stage, scrubber, and play button`() {
        val proj = ProjectCodec.createStarterProject()
        composeRule.setContent {
            GolpokarTheme {
                PreviewScreen(
                    project = proj,
                    playbackTimeSec = 0f,
                    isPlaying = false,
                    sceneAtTime = Triple(0, proj.scenes.first(), 0f),
                    bengaliTypeface = null,
                    onTogglePlay = {},
                    onStop = {},
                    onSeek = {},
                    onStepScene = {},
                    onToggleAspectRatio = {},
                    onToggleCaptions = {},
                    onBack = {},
                    onEdit = {},
                    onExport = {}
                )
            }
        }

        composeRule.onNodeWithTag("preview_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("preview_scrubber").assertIsDisplayed()
        composeRule.onNodeWithTag("preview_play_button").assertIsDisplayed()
    }

    // Test-only stubs (never used in production app code)
    private class FakeStoryAiProvider(private var failFirstAttempt: Boolean = false) : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> {
            onStage(0, "test", "", "fake-test")
            if (failFirstAttempt) {
                failFirstAttempt = false
                return Result.failure(IllegalStateException("Network unavailable"))
            }
            val c1 = CharacterProfile(id = "f1", name = "রবি")
            val c2 = CharacterProfile(id = "f2", name = "তুলি")
            return Result.success(
                CartoonProject(
                    id = "gen_1",
                    name = "জেনারেটেড",
                    title = "সততার জয়",
                    characters = listOf(c1, c2),
                    scenes = listOf(
                        CartoonScene(id = "fs1", sceneNumber = 1, dialogues = listOf(DialogueLine(speakerId = "f1", text = "হ্যালো"))),
                        CartoonScene(id = "fs2", sceneNumber = 2, dialogues = listOf(DialogueLine(speakerId = "f2", text = "নমস্কার")))
                    ),
                    sourceMode = "ai"
                )
            )
        }

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> {
            val sp = project.characters.first().id
            return Result.success(
                CartoonScene(
                    id = "new_id_ignored",
                    sceneNumber = sceneIndex + 1,
                    dialogues = listOf(DialogueLine(speakerId = sp, text = "পুনর্নির্মিত সংলাপ"))
                )
            )
        }

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.success("দারুণ!")

        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.success(CharacterProfile(id = "fc", name = "নতুন"))

        override suspend fun suggestBackgroundId(storyContext: String) = Result.success("village")

        override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("meta")
    }

    private class FakeVoiceProvider : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(
            VoiceStatus(isReady = false, hasBanglaVoice = false, hasEnglishVoice = false, messageBn = "Test")
        )
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("Unavailable in unit test"))
        override fun release() {}
    }

    private class FakeVideoEngine(
        private val shouldFail: Boolean,
        private val delayMs: Long = 0L
    ) : VideoRenderEngine {
        override suspend fun renderProjectToMp4(
            project: CartoonProject,
            outputFile: File,
            onProgress: (Float, String) -> Unit,
            isCancelled: () -> Boolean
        ): Result<String> {
            if (delayMs > 0) delay(delayMs)
            if (isCancelled()) return Result.failure(InterruptedException("cancelled"))
            return if (shouldFail) Result.failure(IllegalStateException("fail"))
            else {
                outputFile.parentFile?.mkdirs()
                outputFile.writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
                Result.success("ok")
            }
        }
    }
}
