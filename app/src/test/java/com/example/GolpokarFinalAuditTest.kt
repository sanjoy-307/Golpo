package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.StickerItem
import com.example.engine.CartoonCanvasRenderer
import com.example.ui.screens.ExportScreen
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarFinalAuditTest {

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
    fun `safeFileName blocks traversal, strips control chars, and caps Bangla byte length`() {
        val traversal = ProjectCodec.safeFileName("../../etc/passwd", "mp4")
        assertFalse(traversal.contains(".."))
        assertFalse(traversal.contains("/"))
        assertFalse(traversal.contains("\\"))
        assertTrue(traversal.endsWith(".mp4"))

        val longBangla = "গল্পের_অনেক_বড়_শিরোনাম_".repeat(20)
        val safeLong = ProjectCodec.safeFileName(longBangla, "json")
        assertTrue(safeLong.endsWith(".json"))
        val stemBytes = safeLong.removeSuffix(".json").toByteArray(Charsets.UTF_8).size
        assertTrue("Expected stem bytes <= 120, got $stemBytes", stemBytes <= 120)

        val dupExt = ProjectCodec.safeFileName("cartoon.mp4", "mp4")
        assertEquals("cartoon.mp4", dupExt)
    }

    @Test
    fun `repository writeExportText stays strictly confined inside exportsDir`() = runTest {
        val file = repo.writeExportText("../../escape_attempt.txt", "hello")
        val baseDir = repo.exportsDir().canonicalFile
        assertTrue(file.canonicalPath.startsWith(baseDir.path + File.separator))
        assertTrue(file.exists())
        file.delete()
    }

    @Test
    fun `project codec clamps malformed voice trim values and rejects NaN`() {
        val proj = CartoonProject(
            characters = listOf(CharacterProfile(id = "c1", name = "রবি")),
            scenes = listOf(
                CartoonScene(
                    dialogues = listOf(
                        DialogueLine(
                            speakerId = "c1",
                            text = "টেস্ট",
                            audioDurationSec = 4.0f,
                            trimStartSec = 9.0f,
                            trimEndSec = 25.0f
                        ),
                        DialogueLine(
                            speakerId = "c1",
                            text = "নান টেস্ট",
                            audioDurationSec = Float.NaN,
                            trimStartSec = Float.NEGATIVE_INFINITY,
                            trimEndSec = Float.POSITIVE_INFINITY
                        )
                    )
                )
            )
        )

        val normalized = ProjectCodec.normalize(proj)
        val d0 = normalized.scenes[0].dialogues[0]
        assertEquals(3.9f, d0.trimStartSec, 0.01f)
        assertEquals(4.0f, d0.trimEndSec, 0.01f)

        val d1 = normalized.scenes[0].dialogues[1]
        assertEquals(0f, d1.audioDurationSec, 0.01f)
        assertEquals(0f, d1.trimStartSec, 0.01f)
        assertEquals(0f, d1.trimEndSec, 0.01f)
    }

    @Test
    fun `script parser never wipes existing scenes on header-only input and maps emotions validly`() {
        val starter = ProjectCodec.createStarterProject()
        val origCount = starter.scenes.size

        val headerOnly = ScriptParser.parseIntoProject(starter, "# গ্রামের উঠান | সকাল\n   \n")
        assertEquals(origCount, headerOnly.scenes.size)

        val withWalkAndSmile = """
            # বাজার | বিকাল
            হাশেম দাদু (walk): আমি বাজারে যাচ্ছি।
            ময়না (smile): ঠিক আছে দাদু!
            ময়না (cry): বৃষ্টি শুরু হলো!
        """.trimIndent()
        val parsed = ScriptParser.parseIntoProject(starter, withWalkAndSmile)
        assertEquals(3, parsed.scenes.size)
        // Walk animation must NOT leak into dialogue.emotion; preserves existing valid emotion ("happy")
        assertEquals("walk", parsed.scenes[0].primaryAction)
        assertEquals("happy", parsed.scenes[0].dialogues[0].emotion)
        assertEquals("smile", parsed.scenes[1].primaryAction)
        assertEquals("happy", parsed.scenes[1].dialogues[0].emotion)
        assertEquals("cry", parsed.scenes[2].primaryAction)
        assertEquals("sad", parsed.scenes[2].dialogues[0].emotion)
    }

    @Test
    fun `single scene regeneration on 5-scene project keeps scenes 1 2 4 5 completely intact`() = runTest {
        val vm = track(StudioViewModel(app, repo, StubSceneRegenAi(), StubVoice(), StubVideo(delayMs = 0L)))
        val c1 = CharacterProfile(id = "c1", name = "রবি")
        val c2 = CharacterProfile(id = "c2", name = "তুলি")
        val fiveScenes = (1..5).map { idx ->
            CartoonScene(
                id = "scene_$idx",
                sceneNumber = idx,
                title = "দৃশ্য $idx",
                props = if (idx == 3) listOf("boat") else listOf("chair"),
                stickers = if (idx == 3) listOf(StickerItem(id = "stk_3", emoji = "🎉", x = 0.3f, y = 0.2f)) else emptyList(),
                captionColorHex = if (idx == 3) "#00FFCC" else "",
                captionOffsetY = if (idx == 3) 450f else 0f,
                castIds = listOf("c1", "c2"),
                dialogues = listOf(DialogueLine(id = "dl_$idx", speakerId = "c1", text = "মূল সংলাপ $idx"))
            )
        }
        val fiveSceneProject = CartoonProject(
            id = "p5",
            name = "পাঁচ দৃশ্য",
            characters = listOf(c1, c2),
            scenes = fiveScenes
        )
        vm.openProject(fiveSceneProject)
        val before = vm.currentProject.value.scenes

        // Regenerate ONLY scene 3 (index 2)
        vm.regenerateScene(2, "আরও নাটকীয় করো")
        advanceUntilIdle()
        vm.awaitPendingSave()

        val after = vm.currentProject.value.scenes
        assertEquals(5, after.size)
        for (i in listOf(0, 1, 3, 4)) {
            assertEquals("Scene ${i + 1} ID changed", before[i].id, after[i].id)
            assertEquals("Scene ${i + 1} text changed", before[i].combinedText, after[i].combinedText)
            assertEquals("Scene ${i + 1} props changed", before[i].props, after[i].props)
        }
        // Scene 3 text regenerated, custom props/stickers/captions preserved!
        assertEquals("scene_3", after[2].id)
        assertEquals("নতুন দৃশ্য 3 সংলাপ", after[2].combinedText)
        assertEquals(listOf("boat"), after[2].props)
        assertEquals(1, after[2].stickers.size)
        assertEquals("#00FFCC", after[2].captionColorHex)
        assertEquals(450f, after[2].captionOffsetY, 0.01f)
    }

    @Test
    fun `deleting character removes dangling references and duplicating project isolates IDs`() = runTest {
        val vm = track(StudioViewModel(app, repo, StubSceneRegenAi(), StubVoice(), StubVideo(delayMs = 0L)))
        val c1 = CharacterProfile(id = "ch_a", name = "আলি")
        val c2 = CharacterProfile(id = "ch_b", name = "বিনা")
        val orig = CartoonProject(
            id = "proj_iso",
            name = "মূল প্রজেক্ট",
            characters = listOf(c1, c2),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    castIds = listOf("ch_a", "ch_b"),
                    primarySpeakerId = "ch_b",
                    charStartX = mapOf("ch_b" to 0.7f),
                    dialogues = listOf(DialogueLine(id = "d1", speakerId = "ch_b", text = "হ্যালো"))
                )
            )
        )
        vm.openProject(orig)
        vm.deleteCharacter("ch_b")

        val afterDelete = vm.currentProject.value
        assertEquals(1, afterDelete.characters.size)
        assertEquals("ch_a", afterDelete.scenes[0].primarySpeakerId)
        assertEquals("ch_a", afterDelete.scenes[0].dialogues[0].speakerId)
        assertFalse(afterDelete.scenes[0].charStartX.containsKey("ch_b"))

        // Duplicate project produces isolated unique IDs
        vm.duplicateProject(orig)
        val deadline = System.currentTimeMillis() + 3000L
        while (repo.projectsFlow.first().none { it.id != orig.id } && System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            Thread.sleep(20)
        }
        val copy = repo.projectsFlow.first().first { it.id != orig.id }
        assertNotEquals(orig.id, copy.id)
        assertNotEquals(orig.scenes[0].id, copy.scenes[0].id)
        assertNotEquals(orig.scenes[0].dialogues[0].id, copy.scenes[0].dialogues[0].id)
    }

    @Test
    fun `cancelling first export does not cancel restarted second export`() = runTest {
        val vm = track(StudioViewModel(app, repo, StubSceneRegenAi(), StubVoice(), StubVideo(delayMs = 500L)))
        vm.exportMp4()
        vm.cancelExport()
        assertEquals(ExportState.Idle, vm.exportState.value)

        // Start a second export immediately — its own AtomicBoolean token must NOT be cancelled
        vm.exportMp4()
        advanceUntilIdle()
        assertTrue(
            "Expected Success on second export, got ${vm.exportState.value}",
            vm.exportState.value is ExportState.Success
        )
    }

    @Test
    fun `export screen top back arrow shows cancel confirmation while export is running`() {
        var backCalled = false
        val proj = ProjectCodec.createStarterProject()
        composeRule.setContent {
            GolpokarTheme {
                ExportScreen(
                    project = proj,
                    exportState = ExportState.Running(0.45f, "রেন্ডারিং চলছে..."),
                    youtubeMetadata = "",
                    aiHelperLoading = false,
                    diagnosticsText = "API 36",
                    onBack = { backCalled = true },
                    onChangeQuality = {},
                    onChangeAspect = {},
                    onExportMp4 = {},
                    onCancelExport = {},
                    onExportThumb = {},
                    onExportText = {},
                    onGenerateYoutubeMeta = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("পিছনে").performClick()
        composeRule.onNodeWithText("এক্সপোর্ট বাতিল করবেন?").assertIsDisplayed()
        assertFalse(backCalled)
    }

    private class StubSceneRegenAi : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = Result.failure(UnsupportedOperationException())

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> = Result.success(
            CartoonScene(
                id = "ignored_id",
                sceneNumber = sceneIndex + 1,
                dialogues = listOf(DialogueLine(speakerId = project.characters.first().id, text = "নতুন দৃশ্য ${sceneIndex + 1} সংলাপ"))
            )
        )

        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.success("সংলাপ")

        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.success(CharacterProfile(name = "নতুন"))

        override suspend fun suggestBackgroundId(storyContext: String) = Result.success("village")
        override suspend fun generateYoutubeMetadata(project: CartoonProject) = Result.success("meta")
    }

    private class StubVoice : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(
            VoiceStatus(false, false, false, "Test")
        )
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("Test"))
        override fun release() {}
    }

    private class StubVideo(private val delayMs: Long) : VideoRenderEngine {
        override suspend fun renderProjectToMp4(
            project: CartoonProject,
            outputFile: File,
            onProgress: (Float, String) -> Unit,
            isCancelled: () -> Boolean
        ): Result<String> {
            if (delayMs > 0) delay(delayMs)
            if (isCancelled()) return Result.failure(InterruptedException("cancelled"))
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
            return Result.success("ok")
        }
    }
}
