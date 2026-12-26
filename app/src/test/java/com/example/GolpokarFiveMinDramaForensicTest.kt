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
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.ChunkedAudioMixer
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GolpokarFiveMinDramaForensicTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()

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

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        if (::db.isInitialized) db.close()
        runCatching { Dispatchers.resetMain() }
        CartoonCanvasRenderer.clearImageCache()
    }

    private fun stubVoice() = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "Ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) = Unit
        override fun stop() = Unit
        override suspend fun synthesizeToWav(
            text: String, language: String, speed: Float, pitch: Float, outputFile: File
        ): Result<Float> = Result.failure(UnsupportedOperationException("offline test"))
        override fun release() = Unit
    }

    private fun stubAi() = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun regenerateSingleScene(
            project: CartoonProject, sceneIndex: Int, instruction: String
        ): Result<CartoonScene> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun suggestDialogue(
            project: CartoonProject, scene: CartoonScene, hint: String
        ): Result<String> = Result.success("")
        override suspend fun suggestCharacter(
            project: CartoonProject, hint: String
        ): Result<CharacterProfile> = Result.failure(UnsupportedOperationException("offline test"))
        override suspend fun suggestBackgroundId(storyContext: String): Result<String> = Result.success("village")
        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> = Result.success("")
    }

    private fun buildFreshFiveMinuteDrama(): CartoonProject {
        val rafi = CharacterProfile(
            id = "ch_rafi",
            name = "রাফি",
            age = 11,
            gender = "child",
            hairStyle = "short",
            hairColorHex = "#1E1E1E",
            skinColorHex = "#E5B48A",
            outfitType = "casual",
            shirtColorHex = "#2E86AB",
            pantsColorHex = "#2B3A42",
            voiceType = "child",
            voicePitch = 1.24f,
            voiceSpeed = 1.04f
        )
        val mina = CharacterProfile(
            id = "ch_mina",
            name = "মীনা",
            age = 13,
            gender = "female",
            hairStyle = "long",
            hairColorHex = "#2C1D1A",
            skinColorHex = "#E8BA92",
            outfitType = "salwar",
            shirtColorHex = "#D94E72",
            pantsColorHex = "#F4E4C1",
            voiceType = "female",
            voicePitch = 1.12f,
            voiceSpeed = 1.0f
        )
        val dadu = CharacterProfile(
            id = "ch_dadu",
            name = "দাদু",
            age = 68,
            gender = "male",
            hairStyle = "bald",
            hairColorHex = "#CFCFCF",
            skinColorHex = "#CFA07B",
            outfitType = "panjabi",
            shirtColorHex = "#F5EFE0",
            pantsColorHex = "#7A6A58",
            accessories = listOf("glasses", "beard"),
            voiceType = "elder",
            voicePitch = 0.82f,
            voiceSpeed = 0.88f
        )
        val chars = listOf(rafi, mina, dadu)

        // 30-scene continuous 5-minute drama: Hook -> Setup -> Mystery -> Escalation -> Climax -> Resolution
        val roles = listOf(
            "hook", "setup", "setup", "setup", "setup",
            "mystery_clue", "mystery_clue", "escalation", "escalation", "escalation",
            "mystery_clue", "escalation", "flashback", "escalation", "escalation",
            "twist", "escalation", "escalation", "escalation", "escalation",
            "twist", "payoff", "payoff", "payoff", "payoff",
            "payoff", "payoff", "outro", "outro", "outro"
        )
        val locs = listOf(
            "village", "village", "village", "river", "river",
            "river", "village", "village", "room", "room",
            "lab", "lab", "village", "river", "river",
            "observatory", "observatory", "village", "village", "river",
            "river", "river", "village", "village", "room",
            "village", "village", "village", "village", "village"
        )
        val moods = listOf(
            "morning", "morning", "morning", "morning", "noon",
            "noon", "noon", "evening", "evening", "evening",
            "evening", "night", "night", "night", "night",
            "night", "night", "night", "night", "rain",
            "rain", "rain", "morning", "morning", "morning",
            "morning", "morning", "evening", "evening", "evening"
        )
        val actions = listOf(
            "wave", "walk", "talk", "talk", "walk",
            "think", "talk", "walk", "think", "talk",
            "think", "talk", "walk", "walk", "run",
            "surprise", "talk", "run", "talk", "walk",
            "surprise", "clap", "smile", "talk", "smile",
            "clap", "laugh", "wave", "smile", "wave"
        )
        val cameras = listOf("wide", "medium", "closeup", "wide", "medium", "closeup")
        val moves = listOf("static", "pan_right", "zoom_in", "pan_left", "zoom_out")
        val transitions = listOf("fade", "crossfade", "slide", "none")

        val scenes = (0 until 30).map { i ->
            val spk = chars[i % chars.size]
            val listener = chars[(i + 1) % chars.size]
            val lighting = when (moods[i]) {
                "night" -> "night_glow"
                "evening" -> "golden"
                "rain" -> "dramatic"
                else -> "natural"
            }
            val ambient = when (locs[i]) {
                "river" -> if (moods[i] == "rain") "rain" else "river"
                "room", "lab" -> "room"
                else -> if (moods[i] == "rain") "rain" else "birds"
            }
            val lineText = when (roles[i]) {
                "hook" -> "শোনো সবাই, আজ গ্রামের নদীর ধারে অদ্ভুত আলো দেখা গেছে!"
                "flashback" -> "অনেক বছর আগে দাদু এখানে একটি পুরনো নকশা লুকিয়ে রেখেছিলেন।"
                "twist" -> "অবাক কাণ্ড! এই আলোর পেছনে ছিল হারানো মানচিত্রের সংকেত!"
                "outro" -> "সবাই মিলে কাজ করলে যেকোনো রহস্যের সমাধান করা যায়।"
                else -> "দৃশ্য ${i + 1}: চলো আমরা সাবধানে এগিয়ে গিয়ে আসল সত্যিটা খুঁজে বের করি।"
            }
            CartoonScene(
                id = "drama_sc_${i + 1}",
                sceneNumber = i + 1,
                title = "পর্ব অংশ ${i + 1}",
                durationOverrideSec = 10f, // 30 * 10s = 300s (5 minutes exact)
                locationId = locs[i],
                moodId = moods[i],
                lighting = lighting,
                castIds = listOf(spk.id, listener.id),
                primarySpeakerId = spk.id,
                primaryAction = actions[i],
                cameraAngle = cameras[i % cameras.size],
                cameraMovement = moves[i % moves.size],
                transition = transitions[i % transitions.size],
                sfxId = if (i % 5 == 0) "pop" else "none",
                ambientSound = ambient,
                bgmMood = if (moods[i] in setOf("night", "rain")) "thrill" else "calm",
                sceneRole = roles[i],
                narrationMode = if (i == 0 || i == 12 || i == 29) "mixed" else "dialogue",
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_${i + 1}",
                        speakerId = spk.id,
                        text = lineText,
                        emotion = if (roles[i] == "twist") "surprise" else if (roles[i] == "outro") "happy" else "neutral",
                        voiceType = spk.voiceType,
                        speed = spk.voiceSpeed,
                        pitch = spk.voicePitch
                    )
                )
            )
        }

        val raw = CartoonProject(
            id = "five_min_natok_01",
            name = "নদীর ধারের রহস্য নাটক",
            title = "নদীর ধারের রহস্য নাটক",
            sourceMode = "ai",
            language = "Bangla",
            settings = ProjectSettings(
                aspectRatio = "16:9",
                visualStyle = "cartoon2d",
                captionOn = true,
                bgmMood = "calm",
                bgmVolume = 0.4f,
                ambientVolume = 0.3f,
                duckBgmOnSpeech = true
            ),
            characters = chars,
            scenes = scenes,
            aiConfig = AiModeConfig(
                storyIdea = "একটা পাঁচ মিনিটের বাংলা cartoon নাটক বানাও।",
                storyLengthMinutes = 5f,
                characterCount = 3,
                language = "Bangla",
                visualStyle = "cartoon2d",
                worldPreference = "village"
            )
        )
        return StoryPlanBuilder.lockProject(ProjectCodec.normalize(raw))
    }

    private fun avgLuminance(bmp: Bitmap): Double {
        var sum = 0.0
        var count = 0
        for (y in 0 until bmp.height step 8) {
            for (x in 0 until bmp.width step 8) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                sum += 0.299 * r + 0.587 * g + 0.114 * b
                count++
            }
        }
        return if (count > 0) sum / count else 0.0
    }

    private fun pixelDiffFraction(a: Bitmap, b: Bitmap): Double {
        var diff = 0
        var total = 0
        for (y in 0 until a.height step 6) {
            for (x in 0 until a.width step 6) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
                total++
            }
        }
        return if (total > 0) diff.toDouble() / total.toDouble() else 0.0
    }

    @Test
    fun natokAndCartoonNatokCommandsParseAndExtractFiveMinutes() {
        val prompts = listOf(
            "একটা পাঁচ মিনিটের বাংলা cartoon নাটক বানাও।",
            "একটা পাঁচ মিনিটের বাংলা নাটক বানাও।",
            "5 min er bangla natok banao",
            "make a 5 minute cartoon drama"
        )
        prompts.forEach { prompt ->
            val cmd = VoiceCommandParser.parse(prompt).getOrThrow()
            assertTrue("Expected CreateStoryFromPrompt for '$prompt', got $cmd", cmd is VoiceCommand.CreateStoryFromPrompt)
            assertEquals("Wrong duration for '$prompt'", 5f, (cmd as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.001f)
            val brief = NaturalStoryPromptParser.parse(cmd.idea)
            assertTrue("Expected isFullStoryBrief=true for '$prompt'", brief.isFullStoryBrief)
            assertEquals(5f, brief.config.storyLengthMinutes, 0.001f)
        }
    }

    @Test
    fun freshFiveMinuteDrama_passesForensicAuditStreamingAudioAndVisualFrameInspection() {
        val drama = buildFreshFiveMinuteDrama()
        assertEquals(30, drama.scenes.size)
        assertEquals(300f, drama.totalDurationSec, 0.1f)

        // 1. Forensic Story/Character/Voice/Background/Continuity Audit
        val audit = StoryConsistencyAuditor.audit(drama)
        assertFalse(
            "5-min drama MUST have 0 blocking issues, got: ${audit.blockingReasons.joinToString()}",
            audit.isBlocked
        )
        val qc = QualityCheckEngine.inspectProject(drama)
        assertNotNull(qc)
        assertTrue("Expected valid scenes in QC report", qc.score >= 50)

        // 2. Full 5-minute Chunked Streaming Audio Verification
        val mixer = ChunkedAudioMixer(drama, sampleRate = 22050, chunkDurationSec = 2f)
        var cursor = 0
        var activeSamples = 0L
        while (cursor < mixer.totalSamples) {
            val chunk = mixer.renderChunk(cursor)
            for (s in chunk) if (s.toInt() != 0) activeSamples++
            cursor += chunk.size
        }
        val audioStats = mixer.stats()
        assertEquals(300f, audioStats.durationSec, 0.2f)
        assertEquals(150, audioStats.chunkCount)
        assertTrue("Peak chunk buffer must stay < 512 KB, was ${audioStats.peakChunkBufferBytes}", audioStats.peakChunkBufferBytes < 512L * 1024L)
        assertTrue("Audio track must be active across the 5-min drama", activeSamples > mixer.totalSamples / 2)
        assertEquals(30, audioStats.ambientCount)
        assertTrue(audioStats.hasBgm)

        // 3. Real Frame-by-Frame Visual Inspection across ALL 30 scenes (2D Canvas)
        val bmpA = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val bmpB = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val cA = Canvas(bmpA)
        val cB = Canvas(bmpB)
        var morningLum = 0.0
        var nightLum = 0.0
        var villageFrame: Bitmap? = null
        var riverFrame: Bitmap? = null
        try {
            drama.scenes.forEachIndexed { idx, sc ->
                CartoonCanvasRenderer.renderFrame(cA, 320, 180, drama, sc, localTimeSec = 1.2f, sceneDurationSec = 10f, captionOverride = true)
                CartoonCanvasRenderer.renderFrame(cB, 320, 180, drama, sc, localTimeSec = 2.6f, sceneDurationSec = 10f, captionOverride = true)

                val colors = HashSet<Int>()
                for (y in 0 until 180 step 10) for (x in 0 until 320 step 10) colors.add(bmpA.getPixel(x, y))
                assertTrue("Scene ${idx + 1} frame looks blank/flat (${colors.size} colors)", colors.size > 15)

                val motion = pixelDiffFraction(bmpA, bmpB)
                assertTrue("Scene ${idx + 1} appears frozen between t=1.2s and t=2.6s (diff=$motion)", motion > 0.002)

                if (idx == 0) morningLum = avgLuminance(bmpA)
                if (idx == 14) nightLum = avgLuminance(bmpA)
                if (idx == 1 && villageFrame == null) villageFrame = bmpA.copy(Bitmap.Config.ARGB_8888, false)
                if (idx == 4 && riverFrame == null) riverFrame = bmpA.copy(Bitmap.Config.ARGB_8888, false)
            }
            assertTrue("Morning scene (lum=$morningLum) should be brighter than night scene (lum=$nightLum)", morningLum > nightLum + 8.0)
            assertNotNull(villageFrame)
            assertNotNull(riverFrame)
            val locDiff = pixelDiffFraction(villageFrame!!, riverFrame!!)
            assertTrue("Village and river scenes must render visually distinct backgrounds (diff=$locDiff)", locDiff > 0.15)
        } finally {
            bmpA.recycle()
            bmpB.recycle()
            villageFrame?.recycle()
            riverFrame?.recycle()
        }
    }

    @Test
    fun manualModeLifecycle_andOrphanedSpeakerProtectionWorkEndToEnd() = runTest {
        val vm = StudioViewModel(app, repo, stubAi(), stubVoice()).also { trackedVms += it }
        vm.createNewManualProject()
        advanceUntilIdle()
        vm.awaitPendingSave()

        // Add 2nd character & assign voice
        val secondChar = CharacterProfile(id = "ch_manual_b", name = "তানিয়া", voiceType = "female", voicePitch = 1.15f, voiceSpeed = 1.0f)
        vm.addOrUpdateCharacter(secondChar)
        vm.addScene()
        val scIdx = vm.selectedSceneIndex.value
        vm.updateScene(scIdx) { sc ->
            sc.copy(
                title = "রাতের নদী",
                locationId = "river",
                moodId = "night",
                lighting = "night_glow",
                castIds = (sc.castIds + secondChar.id).distinct(),
                primarySpeakerId = secondChar.id,
                dialogues = listOf(
                    DialogueLine(id = "dl_man_1", speakerId = secondChar.id, text = "নৌকায় বাতি জ্বালো!", voiceType = "female", pitch = 1.15f)
                )
            )
        }
        vm.duplicateScene(scIdx)
        val afterDup = vm.currentProject.value.scenes.size
        assertTrue(afterDup >= 3)
        vm.moveScene(scIdx, 0)
        assertEquals("রাতের নদী", vm.currentProject.value.scenes.first().title)
        vm.saveCurrentProjectNow()
        advanceUntilIdle()
        vm.awaitPendingSave()

        // Reload from Room DB & verify persistence
        val projId = vm.currentProject.value.id
        val reloaded = repo.loadProject(projId)
        assertNotNull(reloaded)
        assertEquals(afterDup, reloaded!!.scenes.size)
        assertEquals("রাতের নদী", reloaded.scenes.first().title)

        // Delete character who owns dialogue lines -> ProjectCodec MUST record unmatchedSpeakerNote (NO silent mix-up!)
        vm.deleteCharacter(secondChar.id)
        advanceUntilIdle()
        vm.awaitPendingSave()
        val flaggedLines = vm.currentProject.value.scenes.flatMap { it.dialogues }.filter { it.unmatchedSpeakerNote.isNotBlank() }
        assertTrue("Deleting a character with dialogues MUST flag unmatchedSpeakerNote instead of silently reassigning!", flaggedLines.isNotEmpty())
        val audit = StoryConsistencyAuditor.audit(vm.currentProject.value)
        assertTrue("StoryConsistencyAuditor MUST catch deleted speaker mismatch!", audit.blockingReasons.any { it.contains("VOICE_CONSISTENCY") || it.contains("বক্তা") })

        // Undo restores the deleted character & clean voice mapping
        vm.undo()
        assertTrue(vm.currentProject.value.characters.any { it.id == secondChar.id })
        assertTrue(vm.currentProject.value.scenes.flatMap { it.dialogues }.all { it.unmatchedSpeakerNote.isBlank() })
        // Delete extra duplicated scene
        val countBeforeDel = vm.currentProject.value.scenes.size
        vm.deleteScene(countBeforeDel - 1)
        assertEquals(countBeforeDel - 1, vm.currentProject.value.scenes.size)
        // Re-check JSON round-trip integrity
        val json = ProjectCodec.toJson(vm.currentProject.value)
        val parsed = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals(vm.currentProject.value.scenes.size, parsed.scenes.size)
        assertEquals(vm.currentProject.value.characters.size, parsed.characters.size)
        assertTrue(abs(vm.currentProject.value.totalDurationSec - parsed.totalDurationSec) < 0.01f)
    }
}
