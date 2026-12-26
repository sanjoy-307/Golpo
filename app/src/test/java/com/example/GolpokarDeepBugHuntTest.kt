package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiOrchestrator
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ProjectEntity
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioRecorderHelper
import com.example.engine.CartoonCanvasRenderer
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarDeepBugHuntTest {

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
    }

    private fun stubVoice(): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> =
            MutableStateFlow(VoiceStatus(true, true, true, "Ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(
            text: String, language: String, speed: Float, pitch: Float, outputFile: File
        ): Result<Float> = Result.failure(UnsupportedOperationException("stub"))
        override fun release() {}
    }

    private class FakeStoryAi(
        private val genFn: suspend (AiModeConfig) -> Result<CartoonProject> = {
            Result.failure(IllegalStateException("offline"))
        },
        private val regenFn: suspend (CartoonProject, Int, String) -> Result<CartoonScene> = { p, idx, _ ->
            val sc = p.scenes[idx]
            Result.success(
                sc.copy(
                    title = "রিজেনারেটেড দৃশ্য",
                    dialogues = listOf(
                        DialogueLine(
                            id = "new_dl_${idx}",
                            speakerId = p.characters.first().id,
                            text = "নতুন সংলাপ তৈরি হলো!"
                        )
                    )
                )
            )
        }
    ) : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = genFn(config)

        override suspend fun regenerateSingleScene(
            project: CartoonProject, sceneIndex: Int, instruction: String
        ): Result<CartoonScene> = regenFn(project, sceneIndex, instruction)

        override suspend fun suggestDialogue(
            project: CartoonProject, scene: CartoonScene, hint: String
        ): Result<String> = Result.success("চল, এখনই যাই!")

        override suspend fun suggestCharacter(
            project: CartoonProject, hint: String
        ): Result<CharacterProfile> = Result.failure(IllegalStateException("offline"))

        override suspend fun suggestBackgroundId(storyContext: String): Result<String> =
            Result.failure(IllegalStateException("offline"))

        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> =
            Result.failure(IllegalStateException("offline"))
    }

    private fun writeWavFile(file: File, durationSec: Float, sampleRate: Int = 8000): File {
        val sampleCount = (durationSec * sampleRate).toInt().coerceAtLeast(80)
        val dataSize = sampleCount * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (i in 0 until sampleCount) {
            val v = (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
            bb.putShort(v)
        }
        file.parentFile?.mkdirs()
        file.writeBytes(bb.array())
        return file
    }

    // No busy-wait helper needed with StandardTestDispatcher + advanceUntilIdle()

    // --- BUG-DB-01: ScriptParser re-parse must NOT duplicate preserved.dialogues.drop(1) ---
    @Test
    fun bug_db_01_scriptParserReparseDoesNotDuplicateMultiDialogueScene() {
        val c1 = CharacterProfile(id = "ch1", name = "রাহুল")
        val c2 = CharacterProfile(id = "ch2", name = "মীনা")
        val base = CartoonProject(
            id = "p1",
            name = "টেস্ট",
            characters = listOf(c1, c2),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    sceneNumber = 1,
                    locationId = "village",
                    moodId = "noon",
                    castIds = listOf("ch1", "ch2"),
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "ch1", text = "হ্যালো মীনা", audioPath = "/tmp/old.wav", audioDurationSec = 1.5f),
                        DialogueLine(id = "d2", speakerId = "ch2", text = "কেমন আছো রাহুল?", audioPath = "/tmp/old2.wav", audioDurationSec = 1.8f),
                        DialogueLine(id = "d3", speakerId = "ch1", text = "আমি ভালো আছি!")
                    )
                )
            )
        )
        val script = """
            # গ্রাম | দুপুর
            রাহুল: হ্যালো মীনা
            মীনা: আজকে নতুন কথা বলছি
            রাহুল: আমি ভালো আছি!
        """.trimIndent()
        val parsed = ScriptParser.parseIntoProject(base, script)
        val totalLines = parsed.scenes.sumOf { it.dialogues.size }
        assertEquals("Re-parse must produce strictly 1 dialogue per script line", 3, totalLines)
        // Line 1 unchanged keeps audioPath; line 2 changed clears stale audioPath
        val allDls = parsed.scenes.flatMap { it.dialogues }
        assertEquals("/tmp/old.wav", allDls[0].audioPath)
        assertNull("Changed dialogue text must clear stale audioPath", allDls[1].audioPath)
        assertEquals(0f, allDls[1].audioDurationSec, 0.001f)
    }

    // --- BUG-DB-02: Unknown speaker name preserved even when no Narrator exists ---
    @Test
    fun bug_db_02_scriptParserPreservesUnknownSpeakerWithoutNarrator() {
        val c1 = CharacterProfile(id = "ch1", name = "রাহুল")
        val base = CartoonProject(id = "p2", name = "টেস্ট", characters = listOf(c1))
        val script = """
            # স্কুল | সকাল
            রহস্যময় আগন্তুক: দরজা খোলো!
        """.trimIndent()
        val parsed = ScriptParser.parseIntoProject(base, script)
        val text = parsed.scenes.first().dialogues.first().text
        assertTrue("Unknown speaker label must not be silently dropped: $text", text.contains("রহস্যময় আগন্তুক"))
        assertTrue(text.contains("দরজা খোলো!"))
    }

    // --- BUG-DB-03: ProjectCodec sanitizes enums, ids, aiConfig, and metadata ---
    @Test
    fun bug_db_03_projectCodecSanitizesCorruptEnumsAndFields() {
        val bad = CartoonProject(
            id = "bad_p",
            name = "x".repeat(200),
            characters = listOf(
                CharacterProfile(
                    id = "c1",
                    name = "টেস্ট",
                    gender = "alien_invalid",
                    species = "martian",
                    faceStyle = "broken_face",
                    voiceType = "robot_invalid",
                    accessories = listOf("glasses", "hacked_item", "glasses")
                )
            ),
            scenes = listOf(
                CartoonScene(
                    id = "   ",
                    sceneNumber = 1,
                    props = listOf("tree", "tree", "invalid_prop"),
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "c1", text = "হ্যালো", emotion = "exploding_invalid")
                    )
                )
            )
        )
        val norm = ProjectCodec.normalize(bad)
        val ch = norm.characters.first()
        assertEquals("unspecified", ch.gender)
        assertEquals("human", ch.species)
        assertEquals("friendly", ch.faceStyle)
        assertEquals("male", ch.voiceType)
        assertEquals(listOf("glasses"), ch.accessories)
        val sc = norm.scenes.first()
        assertTrue("Blank scene id must be replaced", sc.id.isNotBlank())
        assertEquals("neutral", sc.dialogues.first().emotion)
        assertFalse("Duplicate props should be deduplicated", sc.props.size != sc.props.distinct().size)
    }

    // --- BUG-DB-04: buildSrt outputs per-dialogue timed cues ---
    @Test
    fun bug_db_04_buildSrtEmitsPerDialogueTimedCues() {
        val c1 = CharacterProfile(id = "c1", name = "রাহুল")
        val c2 = CharacterProfile(id = "c2", name = "মীনা")
        val p = CartoonProject(
            id = "srt_p",
            name = "SRT",
            characters = listOf(c1, c2),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "c1", text = "প্রথম সংলাপ", pauseAfterSec = 0.25f),
                        DialogueLine(id = "d2", speakerId = "c2", text = "দ্বিতীয় সংলাপ", pauseAfterSec = 0.25f)
                    )
                )
            )
        )
        val srt = ProjectCodec.buildSrt(p)
        assertTrue("Cue 1 expected in SRT:\n$srt", srt.contains("1\n"))
        assertTrue("Cue 2 expected in SRT:\n$srt", srt.contains("2\n"))
        assertTrue(srt.contains("রাহুল: প্রথম সংলাপ"))
        assertTrue(srt.contains("মীনা: দ্বিতীয় সংলাপ"))
    }

    // --- BUG-DB-05 & BUG-DB-06: atomic export write + corrupt DB row counter ---
    @Test
    fun bug_db_05_06_atomicExportAndCorruptRowCounter() = runTest(testDispatcher) {
        val out = repo.writeExportText("atomic_test.txt", "বাংলা কনটেন্ট")
        assertTrue(out.exists())
        assertEquals("বাংলা কনটেন্ট", out.readText())
        assertFalse(File(out.parentFile, "atomic_test.txt.tmp").exists())

        db.projectDao().upsert(
            ProjectEntity(
                id = "corrupt_1",
                name = "Corrupt",
                sourceMode = "manual",
                sceneCount = 0,
                totalDurationSec = 0f,
                payloadJson = "{not valid json",
                createdAt = 1L,
                updatedAt = 1L
            )
        )
        val list = repo.projectsFlow.first()
        assertEquals(0, list.size)
        assertEquals(1, repo.corruptedProjectCount.value)
    }

    // --- BUG-AI-01: Normalized & unique partial speaker matching ---
    @Test
    fun bug_ai_01_findCharacterByNameHandlesWhitespaceAndUniquePartial() {
        val c1 = CharacterProfile(id = "c1", name = "রাহুল আহমেদ")
        val c2 = CharacterProfile(id = "c2", name = "মীনা খাতুন")
        val chars = listOf(c1, c2)
        assertEquals("c1", FirebaseAiStoryProvider.findCharacterByName(chars, "  রাহুল   আহমেদ ")?.id)
        assertEquals("c2", FirebaseAiStoryProvider.findCharacterByName(chars, "মীনা")?.id)
        assertNull(FirebaseAiStoryProvider.findCharacterByName(chars, "অজানা কেউ"))
    }

    // --- BUG-AI-06: Non-retryable 400 errors must NOT trip circuit breaker ---
    @Test
    fun bug_ai_06_nonRetryableErrorsDoNotTripCircuitBreaker() = runTest(testDispatcher) {
        val calls = AtomicInteger(0)
        val flaky = FakeStoryAi(
            genFn = {
                if (calls.incrementAndGet() <= 5) {
                    Result.failure(IllegalArgumentException("HTTP 400 bad prompt"))
                } else {
                    Result.success(ProjectCodec.createStarterProject())
                }
            }
        )
        val orch = AiOrchestrator(primaryStoryProvider = flaky, circuitFailureThreshold = 3)
        val cfg = AiModeConfig(storyIdea = "test")
        repeat(5) {
            val r = orch.generateFullProduction(cfg) { _, _, _, _ -> }
            assertTrue(r.isFailure)
        }
        assertEquals(0, orch.healthOf("firebase_gemini").consecutiveFailures)
        assertFalse(orch.healthOf("firebase_gemini").isCircuitOpen(System.currentTimeMillis()))
        val recovered = orch.generateFullProduction(cfg) { _, _, _, _ -> }
        assertTrue("Healthy provider must stay callable after 400 errors", recovered.isSuccess)
    }

    // --- BUG-AUD-01: AudioRecorderHelper.stopRecording double-call must NOT delete saved file ---
    @Test
    fun bug_aud_01_recorderStopDoubleCallDoesNotDeleteFile() {
        val helper = AudioRecorderHelper(app)
        val saved = writeWavFile(File(repo.mediaDir(), "fake_rec.wav"), 0.5f)
        // Simulate active currentFile via reflection (recorder hardware absent in JVM)
        val field = AudioRecorderHelper::class.java.getDeclaredField("currentFile")
        field.isAccessible = true
        field.set(helper, saved)

        val first = helper.stopRecording()
        assertTrue(first.isSuccess)
        assertTrue("Saved file must exist after first stop", saved.exists())
        val second = helper.stopRecording()
        assertTrue("Second stop must return failure", second.isFailure)
        assertTrue("Second stop must NOT delete previously saved recording", saved.exists())
    }

    // --- BUG-AUD-04: AudioMixRenderer uses shared windows and reports missing audio clips ---
    @Test
    fun bug_aud_04_audioMixRendererReportsMissingClipsHonestly() {
        val c1 = CharacterProfile(id = "c1", name = "রাহুল")
        val validWav = writeWavFile(File(repo.mediaDir(), "ok_clip.wav"), 0.8f)
        val missingPath = File(repo.mediaDir(), "does_not_exist.wav").absolutePath
        val p = CartoonProject(
            id = "mix_p",
            name = "Mix",
            characters = listOf(c1),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "c1", text = "ভালো ক্লিপ", audioPath = validWav.absolutePath, audioDurationSec = 0.8f),
                        DialogueLine(id = "d2", speakerId = "c1", text = "হারানো ক্লিপ", audioPath = missingPath, audioDurationSec = 1.0f)
                    )
                )
            )
        )
        val res = AudioMixRenderer.mixProjectToPcm16(p, 8000)
        assertEquals(1, res.dialogueClipsMixed)
        assertEquals(1, res.missingAudioClips)
        assertTrue("Summary must mention missing clip: ${res.summaryBn}", res.summaryBn.contains("1 টি অডিও ক্লিপ"))
    }

    // --- BUG-REN-01 & BUG-REN-02: Shared dialogue window matches across Preview, Renderer, and SRT ---
    @Test
    fun bug_ren_01_02_sharedDialogueWindowsAcrossPreviewAndRenderer() = runTest(testDispatcher) {
        val c1 = CharacterProfile(id = "c1", name = "রাহুল")
        val scene = CartoonScene(
            id = "s1",
            dialogues = listOf(
                DialogueLine(id = "d1", speakerId = "c1", text = "হ্যালো", audioPath = "/tmp/a.wav", audioDurationSec = 2.0f, pauseAfterSec = 0.5f),
                DialogueLine(id = "d2", speakerId = "c1", text = "বিদায়", audioPath = "/tmp/b.wav", audioDurationSec = 1.5f, pauseAfterSec = 0.5f)
            )
        )
        val dur = scene.effectiveDurationSec(0.08f)
        val vm = track(StudioViewModel(app, repo, FakeStoryAi(), stubVoice()))

        // Inside pause window [2.0, 2.5) both Preview and Renderer must agree on null
        assertNull(vm.resolveDialogueAtTime(scene, 2.2f, dur))
        assertNull(CartoonCanvasRenderer.resolveActiveDialogue(scene, 2.2f, dur))
        // Inside second speech [2.5, 4.0) both agree on d2
        assertEquals("d2", vm.resolveDialogueAtTime(scene, 3.0f, dur)?.id)
        assertEquals("d2", CartoonCanvasRenderer.resolveActiveDialogue(scene, 3.0f, dur)?.id)
        // Muted dialogue must return null
        val mutedScene = scene.copy(dialogues = listOf(scene.dialogues.first().copy(volume = 0f)))
        assertNull(vm.resolveDialogueAtTime(mutedScene, 0.5f, dur))
        assertNull(CartoonCanvasRenderer.resolveActiveDialogue(mutedScene, 0.5f, dur))
    }

    // --- BUG-REN-03: bw filter actually desaturates pixels & fade overlay darkens frame 0 ---
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun bug_ren_03_bwFilterAndFadeTransitionActuallyChangePixels() {
        val p = ProjectCodec.createStarterProject()
        val baseScene = p.scenes.first().copy(locationId = "village", moodId = "noon", filter = "none", transition = "none")
        val bmpNormal = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        CartoonCanvasRenderer.renderFrame(Canvas(bmpNormal), 180, 320, p, baseScene, 1.0f, 5.0f, captionOverride = false)

        val bmpBw = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        CartoonCanvasRenderer.renderFrame(Canvas(bmpBw), 180, 320, p, baseScene.copy(filter = "bw"), 1.0f, 5.0f, captionOverride = false)
        // Sample sky pixel: normal sky is bluish (B > R), bw must be grayscale (R ≈ G ≈ B)
        val pxNorm = bmpNormal.getPixel(90, 40)
        val pxBw = bmpBw.getPixel(90, 40)
        assertTrue("Normal sky should be colorful", kotlin.math.abs(Color.blue(pxNorm) - Color.red(pxNorm)) > 20)
        assertTrue("BW filter sky must be desaturated (R≈G≈B): R=${Color.red(pxBw)} G=${Color.green(pxBw)} B=${Color.blue(pxBw)}",
            kotlin.math.abs(Color.blue(pxBw) - Color.red(pxBw)) <= 4)

        val bmpFade = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        CartoonCanvasRenderer.renderFrame(Canvas(bmpFade), 180, 320, p, baseScene.copy(transition = "fade"), 0.0f, 5.0f, captionOverride = false)
        val pxFade = bmpFade.getPixel(90, 40)
        assertTrue("Fade frame at t=0 must be significantly darker than normal frame",
            Color.red(pxFade) + Color.green(pxFade) + Color.blue(pxFade) < 120)

        bmpNormal.recycle()
        bmpBw.recycle()
        bmpFade.recycle()
    }

    // --- BUG-VM-01, BUG-VM-04, BUG-VM-05, BUG-VM-06, BUG-VM-07 ---
    @Test
    fun bug_vm_01_04_05_06_07_viewModelSafetyInvariants() = runTest(testDispatcher) {
        val vm = track(StudioViewModel(app, repo, FakeStoryAi(), stubVoice()))
        // Add scene and select it, then undo -> selectedSceneIndex MUST clamp in bounds
        vm.addScene()
        val addedIdx = vm.currentProject.value.scenes.lastIndex
        vm.selectScene(addedIdx)
        assertEquals(addedIdx, vm.selectedSceneIndex.value)
        vm.undo()
        assertTrue(vm.selectedSceneIndex.value in vm.currentProject.value.scenes.indices)

        // Blank dialogue rejected
        val beforeDl = vm.currentProject.value.scenes.first().dialogues.size
        vm.addDialogue(0, vm.currentProject.value.characters.first().id, "   \n  ")
        assertEquals(beforeDl, vm.currentProject.value.scenes.first().dialogues.size)

        // Voice change dramatic/male pitch + speed via real voice parser pipeline
        val out = vm.executeVoiceCommandOutcome("dramatic voice করো", confirmed = true)
        assertTrue("Expected dramatic voice command success, got: ${out.message}", out.success)
        val spId = vm.currentProject.value.scenes.first().primarySpeakerId.ifBlank { vm.currentProject.value.characters.first().id }
        val ch = vm.currentProject.value.characters.first { it.id == spId }
        assertEquals(0.88f, ch.voicePitch, 0.01f)
        assertEquals(0.92f, ch.voiceSpeed, 0.01f)

        // Split scene must split durationOverrideSec instead of doubling
        val chId = vm.currentProject.value.characters.first().id
        vm.updateScene(0) { sc ->
            sc.copy(
                durationOverrideSec = 10f,
                dialogues = listOf(
                    DialogueLine(id = "sd1", speakerId = chId, text = "এক"),
                    DialogueLine(id = "sd2", speakerId = chId, text = "দুই")
                )
            )
        }
        vm.splitScene(0)
        assertEquals(10f, vm.currentProject.value.scenes[0].durationOverrideSec + vm.currentProject.value.scenes[1].durationOverrideSec, 0.01f)

        // clearDialogueAudio clears stale audio metadata
        vm.updateDialogue(0, "sd1") { it.copy(audioPath = "/tmp/old.wav", audioDurationSec = 2f, trimStartSec = 0.5f, trimEndSec = 1.5f) }
        vm.clearDialogueAudio(0, "sd1")
        val cleared = vm.currentProject.value.scenes[0].dialogues.first { it.id == "sd1" }
        assertNull(cleared.audioPath)
        assertEquals(0f, cleared.audioDurationSec, 0.001f)
        assertEquals(0f, cleared.trimStartSec, 0.001f)
        assertEquals(0f, cleared.trimEndSec, 0.001f)
        advanceUntilIdle()
        vm.awaitPendingSave()
    }

    // --- BUG-AI-02: regenerateScene preserves durationOverrideSec & guards against deleted/reordered scene ---
    @Test
    fun bug_ai_02_regenerateScenePreservesDurationAndGuardsDeletedScene() = runTest(testDispatcher) {
        val ai = FakeStoryAi(
            regenFn = { p, idx, _ ->
                delay(120L)
                Result.success(
                    p.scenes[idx].copy(
                        title = "নতুন সংস্করণ",
                        durationOverrideSec = 0f,
                        dialogues = listOf(DialogueLine(id = "rg1", speakerId = p.characters.first().id, text = "নতুন"))
                    )
                )
            }
        )
        val vm = track(StudioViewModel(app, repo, ai, stubVoice()))
        vm.addScene()
        val targetId = vm.currentProject.value.scenes[0].id
        vm.updateScene(0) { it.copy(durationOverrideSec = 12f, charStartX = mapOf(vm.currentProject.value.characters.first().id to 0.33f)) }
        vm.regenerateScene(0, "মজাদার করো")
        runCurrent()
        // Move scene 0 -> 1 while AI call is in flight
        vm.moveScene(0, 1)
        advanceUntilIdle()
        vm.awaitPendingSave()
        val updated = vm.currentProject.value.scenes.first { it.id == targetId }
        assertEquals("নতুন সংস্করণ", updated.title)
        assertEquals(12f, updated.durationOverrideSec, 0.01f)
        assertEquals(0.33f, updated.charStartX[vm.currentProject.value.characters.first().id] ?: -1f, 0.01f)
    }

    // --- BUG-VM-03: exportMp4 rejects empty output file & serializes concurrent exports ---
    @Test
    fun bug_vm_03_exportRejectsEmptyOutputAndSerializesConcurrentRuns() = runTest(testDispatcher) {
        val emptyEngine = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> = Result.success("fake empty")
        }
        repo.exportsDir().listFiles()?.forEach { it.delete() }
        val vmEmpty = track(StudioViewModel(app, repo, FakeStoryAi(), stubVoice(), emptyEngine))
        vmEmpty.exportMp4()
        advanceUntilIdle()
        assertTrue(vmEmpty.exportState.value is ExportState.Error)

        val concurrentCounter = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val realWritingEngine = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> {
                val c = concurrentCounter.incrementAndGet()
                maxConcurrent.updateAndGet { prev -> maxOf(prev, c) }
                try {
                    delay(80L)
                    if (isCancelled()) return Result.failure(InterruptedException("cancelled"))
                    outputFile.parentFile?.mkdirs()
                    outputFile.writeBytes(ByteArray(2048) { 7 })
                    return Result.success("ok")
                } finally {
                    concurrentCounter.decrementAndGet()
                }
            }
        }
        val vmRace = track(StudioViewModel(app, repo, FakeStoryAi(), stubVoice(), realWritingEngine))
        vmRace.exportMp4()
        advanceTimeBy(10L)
        runCurrent()
        vmRace.exportMp4()
        advanceUntilIdle()
        assertTrue("Expected Success, got ${vmRace.exportState.value}", vmRace.exportState.value is ExportState.Success)
        assertEquals("Concurrent MP4 exports must be serialized", 1, maxConcurrent.get())
    }

    // --- Full mixed adversarial end-to-end chain ---
    @Test
    fun endToEndMixedChain_voiceSceneRegenUndoRedoPreviewSaveExportEditUndoExport() = runTest(testDispatcher) {
        val engine = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(
                project: CartoonProject,
                outputFile: File,
                onProgress: (Float, String) -> Unit,
                isCancelled: () -> Boolean
            ): Result<String> {
                outputFile.parentFile?.mkdirs()
                outputFile.writeBytes(ByteArray(1024) { 1 })
                return Result.success("exported ${project.scenes.size} scenes")
            }
        }
        val vm = track(StudioViewModel(app, repo, FakeStoryAi(), stubVoice(), engine))
        val initialScenes = vm.currentProject.value.scenes.size
        val v1 = vm.executeVoiceCommandOutcome("নতুন দৃশ্য যোগ করো", confirmed = true)
        assertTrue("Expected add scene success: ${v1.message}", v1.success)
        assertEquals(initialScenes + 1, vm.currentProject.value.scenes.size)

        vm.regenerateScene(1, "আরও প্রাণবন্ত করো")
        advanceUntilIdle()
        vm.awaitPendingSave()
        assertEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes[1].title)

        vm.undo()
        assertNotEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes.getOrNull(1)?.title)
        vm.redo()
        assertEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes[1].title)

        // Preview voice pause + resume simulation
        vm.selectScene(1)
        val (_, sc, localSec) = vm.resolveSceneAtTime(vm.playbackTimeSec.value)
        assertEquals(vm.currentProject.value.scenes[1].id, sc.id)
        assertNotNull(vm.resolveDialogueAtTime(sc, localSec + 0.1f, sc.effectiveDurationSec(0.08f)))
        vm.pausePlayback()

        // Save (via voice) -> Export -> Edit -> Undo -> Export
        val vSave = vm.executeVoiceCommandOutcome("প্রজেক্ট সেভ করো", confirmed = true)
        assertTrue("Expected save success: ${vSave.message}", vSave.success)
        advanceUntilIdle()
        vm.awaitPendingSave()
        vm.exportMp4()
        advanceUntilIdle()
        assertTrue(vm.exportState.value is ExportState.Success)

        vm.updateScene(1) { it.copy(title = "সম্পাদিত শিরোনাম") }
        assertEquals("সম্পাদিত শিরোনাম", vm.currentProject.value.scenes[1].title)
        vm.undo()
        assertEquals("রিজেনারেটেড দৃশ্য", vm.currentProject.value.scenes[1].title)

        vm.resetExportState()
        vm.exportMp4()
        advanceUntilIdle()
        assertTrue(vm.exportState.value is ExportState.Success)
        assertTrue(vm.diagnosticsReport().contains("H.264"))
    }
}
