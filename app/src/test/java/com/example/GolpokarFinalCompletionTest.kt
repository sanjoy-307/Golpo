package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.ui.components.formatPlaybackMs
import com.example.ui.components.validatePlayableMp4Path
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
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GolpokarFinalCompletionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun teardown() {
        trackedVms.forEach { it.releaseForTest() }
        trackedVms.clear()
        db.close()
        Dispatchers.resetMain()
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

    private fun fakeVoice() = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) = Unit
        override fun stop() = Unit
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File): Result<Float> =
            Result.failure(UnsupportedOperationException("offline test"))
        override fun release() = Unit
    }

    @Test
    fun allStandalonePlaybackNavigationAnd3dVoiceCommandsParseCleanlyWithoutCollisions() {
        val cases = listOf(
            "play" to VoiceCommand.PlayPlayback,
            "Play করো" to VoiceCommand.PlayPlayback,
            "প্লে করো" to VoiceCommand.PlayPlayback,
            "ভিডিও চালাও" to VoiceCommand.PlayPlayback,
            "pause" to VoiceCommand.PausePlayback,
            "Pause করো" to VoiceCommand.PausePlayback,
            "বিরতি দাও" to VoiceCommand.PausePlayback,
            "stop" to VoiceCommand.StopPlayback,
            "Stop করো" to VoiceCommand.StopPlayback,
            "বন্ধ করো" to VoiceCommand.StopPlayback,
            "history" to VoiceCommand.Navigate("history"),
            "History দেখাও" to VoiceCommand.Navigate("history"),
            "ইতিহাস দেখাও" to VoiceCommand.Navigate("history"),
            "settings" to VoiceCommand.Navigate("settings"),
            "Settings খোলো" to VoiceCommand.Navigate("settings"),
            "সেটিংস খোলো" to VoiceCommand.Navigate("settings"),
            "3D style ব্যবহার করো" to VoiceCommand.SetVisualStyle("3d"),
            "থ্রিডি স্টাইল দাও" to VoiceCommand.SetVisualStyle("3d"),
            "3d করো" to VoiceCommand.SetVisualStyle("3d"),
            // Collision guards MUST keep winning:
            "ক্যাপশন বন্ধ করো" to VoiceCommand.ToggleCaption(false),
            "মিউজিক বন্ধ করো" to VoiceCommand.SetBgm("none"),
            "মিউট বন্ধ করো" to VoiceCommand.ToggleMute(false)
        )
        cases.forEach { (input, expected) ->
            val res = VoiceCommandParser.parse(input)
            assertTrue("Expected success for '$input' but got: ${res.exceptionOrNull()?.message}", res.isSuccess)
            assertEquals("Mismatch for '$input'", expected, res.getOrNull())
        }

        // Negation & casual phrase guards MUST still reject
        listOf("don't stop", "stop না", "display brightness", "play ground").forEach { rejected ->
            assertTrue("Must reject '$rejected'", VoiceCommandParser.parse(rejected).isFailure)
        }
    }

    @Test
    fun unknownExplicitVisualStyleFailsHonestlyWithZeroSilentFallbackTo2d() {
        listOf("oilpaint style করো", "pixelart style দাও", "claymation style").forEach { bad ->
            val res = VoiceCommandParser.parse(bad)
            assertTrue("Explicit unknown style '$bad' MUST fail (no silent fallback to cartoon2d)", res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("Error message should list 3D Animation: $msg", msg.contains("3D"))
        }
    }

    @Test
    fun catalogCodecAndWorkflowEnginePreserve3dStyleEndToEnd() {
        assertTrue(Catalogs.visualStyles.any { it.id == "3d" })

        val cfg = NaturalStoryPromptParser.parse(
            rawInput = "একটা বাচ্চার জন্মদিনের 3D কার্টুন গল্প বানাও ১ মিনিট",
            baseConfig = AiModeConfig()
        ).config
        assertEquals("3d", cfg.visualStyle)

        val bnCfg = NaturalStoryPromptParser.parse(
            rawInput = "থ্রিডি অ্যানিমেশন গল্প বানাও গ্রামে",
            baseConfig = AiModeConfig()
        ).config
        assertEquals("3d", bnCfg.visualStyle)

        val project = ProjectCodec.createStarterProject().copy(
            settings = ProjectCodec.createStarterProject().settings.copy(visualStyle = "3d")
        )
        val normalized = ProjectCodec.normalize(project)
        assertEquals("3d", normalized.settings.visualStyle)
    }

    @Test
    fun viewModelExecutesPlayPauseStopHistorySettingsAnd3dVoiceCommands() = runTest {
        val vm = track(StudioViewModel(app, repo, noopAi(), fakeVoice()))
        advanceUntilIdle()

        val navRoutes = mutableListOf<String>()
        val h0 = vm.openHistoryNonce.value
        val s0 = vm.openSettingsNonce.value

        val histOut = vm.executeVoiceCommandOutcome("History দেখাও", onNavigate = { navRoutes += it })
        assertTrue(histOut.success)
        assertTrue(vm.openHistoryNonce.value > h0)
        assertTrue(navRoutes.contains("history"))

        val setOut = vm.executeVoiceCommandOutcome("Settings খোলো", onNavigate = { navRoutes += it })
        assertTrue(setOut.success)
        assertTrue(vm.openSettingsNonce.value > s0)
        assertTrue(navRoutes.contains("settings"))

        val styleOut = vm.executeVoiceCommandOutcome("3D style ব্যবহার করো")
        assertTrue(styleOut.success)
        assertEquals("3d", vm.currentProject.value.settings.visualStyle)

        val playOut = vm.executeVoiceCommandOutcome("Play করো", onNavigate = { navRoutes += it })
        // In Robolectric headless AudioManager, either real focus succeeds (isPlaying=true) or honest denial occurs
        if (playOut.success) {
            assertTrue(vm.isPlaying.value)
            assertTrue(navRoutes.contains("preview"))
        } else {
            assertFalse(vm.isPlaying.value)
        }

        val pauseOut = vm.executeVoiceCommandOutcome("Pause করো")
        assertTrue(pauseOut.success)
        assertFalse(vm.isPlaying.value)

        vm.seekTo(2.5f)
        val stopOut = vm.executeVoiceCommandOutcome("বন্ধ করো")
        assertTrue(stopOut.success)
        assertFalse(vm.isPlaying.value)
        assertEquals(0f, vm.playbackTimeSec.value, 0.001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun real3dRendererProducesDistinctNonBlankFramesAcrossScenarios() {
        val char1 = CharacterProfile(id = "c1", name = "রাজু", shirtColorHex = "#2F7ED8", pantsColorHex = "#2C3E50")
        val char2 = CharacterProfile(id = "c2", name = "ময়না", shirtColorHex = "#E05263", outfitType = "frock")
        val scenarios = listOf(
            CartoonScene(
                id = "s1", locationId = "village", moodId = "morning", lighting = "natural",
                cameraAngle = "wide", castIds = listOf("c1", "c2"), primaryAction = "walk",
                dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = "হ্যালো ময়না!"))
            ),
            CartoonScene(
                id = "s2", locationId = "city", moodId = "night", lighting = "night_glow",
                cameraAngle = "medium", cameraMovement = "orbit", castIds = listOf("c1"),
                primaryAction = "run", props = listOf("lantern")
            ),
            CartoonScene(
                id = "s3", locationId = "room", moodId = "evening", lighting = "golden",
                cameraAngle = "closeup", castIds = listOf("c1", "c2"),
                primaryAction = "clap", props = listOf("cake", "balloon", "gift")
            ),
            CartoonScene(
                id = "s4", locationId = "river", moodId = "rain", lighting = "cool",
                cameraAngle = "establishing", castIds = listOf("c2"), primaryAction = "wave"
            )
        )

        val base = ProjectCodec.createStarterProject().copy(characters = listOf(char1, char2), scenes = scenarios)
        scenarios.forEachIndexed { idx, scene ->
            val p3d = base.copy(settings = base.settings.copy(visualStyle = "3d"))
            val p2d = base.copy(settings = base.settings.copy(visualStyle = "cartoon2d"))

            val b3d = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            val b2d = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            try {
                CartoonCanvasRenderer.renderFrame(Canvas(b3d), 320, 180, p3d, scene, 1.2f, 5.0f)
                CartoonCanvasRenderer.renderFrame(Canvas(b2d), 320, 180, p2d, scene, 1.2f, 5.0f)

                var diffPixels = 0
                val uniqueColors = HashSet<Int>()
                var totalPixels = 0
                for (y in 0 until 180 step 3) {
                    for (x in 0 until 320 step 3) {
                        val c3 = b3d.getPixel(x, y)
                        val c2 = b2d.getPixel(x, y)
                        if (c3 != c2) diffPixels++
                        uniqueColors.add(c3)
                        totalPixels++
                    }
                }
                assertTrue("3D frame $idx must contain rich shaded colors (found ${uniqueColors.size})", uniqueColors.size > 20)
                assertTrue(
                    "3D frame $idx MUST differ substantially from 2D frame (diff=$diffPixels/$totalPixels)",
                    diffPixels > totalPixels * 0.25
                )
            } finally {
                b3d.recycle()
                b2d.recycle()
            }
        }
    }

    @Test
    fun exactEightRequiredVoiceCommandsWithTrailingDandaAllParseCleanly() {
        val storyRes = VoiceCommandParser.parse("একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।")
        assertTrue("Story command failed: ${storyRes.exceptionOrNull()?.message}", storyRes.isSuccess)
        val storyCmd = storyRes.getOrNull() as VoiceCommand.CreateStoryFromPrompt
        assertEquals(5f, storyCmd.durationMinutes, 0.001f)

        val exactPairs = listOf(
            "3D style ব্যবহার করো।" to VoiceCommand.SetVisualStyle("3d"),
            "ভিডিও চালাও।" to VoiceCommand.PlayPlayback,
            "Pause করো।" to VoiceCommand.PausePlayback,
            "আবার চালাও।" to VoiceCommand.PlayPlayback,
            "বন্ধ করো।" to VoiceCommand.StopPlayback,
            "History দেখাও।" to VoiceCommand.Navigate("history"),
            "Settings খোলো।" to VoiceCommand.Navigate("settings")
        )
        exactPairs.forEach { (cmdText, expected) ->
            val res = VoiceCommandParser.parse(cmdText)
            assertTrue("Command '$cmdText' failed: ${res.exceptionOrNull()?.message}", res.isSuccess)
            assertEquals("Mismatch for '$cmdText'", expected, res.getOrNull())
        }

        // Single-word nav commands with trailing danda also work cleanly
        assertEquals(VoiceCommand.Navigate("history"), VoiceCommandParser.parse("History।").getOrNull())
        assertEquals(VoiceCommand.Navigate("settings"), VoiceCommandParser.parse("Settings।").getOrNull())
    }

    @Test
    fun exportedMp4PlayerValidationRejectsUnsafeMissingEmptyAndNonMp4Files() {
        assertTrue(validatePlayableMp4Path("").isFailure)
        assertTrue(validatePlayableMp4Path("/etc/passwd").isFailure)

        val exportsDir = File(app.filesDir, "exports").apply { mkdirs() }
        val missing = File(exportsDir, "missing_test.mp4")
        if (missing.exists()) missing.delete()
        assertTrue(validatePlayableMp4Path(missing.absolutePath).isFailure)

        val emptyMp4 = File(exportsDir, "empty_test.mp4").apply { writeBytes(ByteArray(0)) }
        val txtFile = File(exportsDir, "script_test.txt").apply { writeText("hello") }
        val validMp4 = File(exportsDir, "ok_test.mp4").apply { writeBytes(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())) }
        try {
            assertTrue("0-byte MP4 must be rejected", validatePlayableMp4Path(emptyMp4.absolutePath).isFailure)
            assertTrue("Non-MP4 file must be rejected", validatePlayableMp4Path(txtFile.absolutePath).isFailure)
            assertTrue("Non-empty local MP4 inside exports/ should pass validation", validatePlayableMp4Path(validMp4.absolutePath).isSuccess)
        } finally {
            emptyMp4.delete()
            txtFile.delete()
            validMp4.delete()
        }

        assertEquals("0:00", formatPlaybackMs(-500))
        assertEquals("0:07", formatPlaybackMs(7_200))
        assertEquals("5:03", formatPlaybackMs(303_000))
    }
}
