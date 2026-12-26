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
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.domain.SeriesInfo
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioWaveformEngine
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.ai.VideoRenderEngine
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceRecognitionResult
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GolpokarForensicAuditTest {

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val testDispatcher = StandardTestDispatcher()
    private val trackedVms = mutableListOf<StudioViewModel>()
    private val tempFiles = mutableListOf<File>()

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms.add(it) }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
        AudioWaveformEngine.clearCache()
        Dispatchers.resetMain()
        db.close()
    }

    private fun writeToneWav(name: String, durationSec: Float, freqHz: Double = 320.0, sampleRate: Int = 16000): File {
        val dir = File(app.filesDir, "media").apply { mkdirs() }
        val file = File(dir, name)
        val n = (durationSec * sampleRate).toInt().coerceAtLeast(1600)
        val pcm = ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate.toDouble()
            val env = if (i % (sampleRate / 3) < sampleRate / 18) 0.0 else 0.45
            (sin(2.0 * PI * freqHz * t) * 28000.0 * env).toInt().toShort()
        }
        val dataSize = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)
        bb.putShort(1)
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (s in pcm) bb.putShort(s)
        file.writeBytes(bb.array())
        tempFiles += file
        return file
    }

    private fun stubAi(): StoryAiProvider = object : StoryAiProvider {
        override suspend fun generateFullProduction(config: AiModeConfig, onStage: (Int, String, String, String) -> Unit) =
            Result.failure<CartoonProject>(IllegalStateException("offline"))
        override suspend fun regenerateSingleScene(project: CartoonProject, sceneIndex: Int, instruction: String) =
            Result.failure<CartoonScene>(IllegalStateException("offline"))
        override suspend fun suggestDialogue(project: CartoonProject, scene: CartoonScene, hint: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun suggestCharacter(project: CartoonProject, hint: String) =
            Result.failure<CharacterProfile>(IllegalStateException("offline"))
        override suspend fun suggestBackgroundId(storyContext: String) =
            Result.failure<String>(IllegalStateException("offline"))
        override suspend fun generateYoutubeMetadata(project: CartoonProject) =
            Result.failure<String>(IllegalStateException("offline"))
    }

    private fun stubVoice(): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "OK"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("JVM"))
        override fun release() {}
    }

    private fun makeCleanCharacters(): Pair<CharacterProfile, CharacterProfile> {
        val rahim = CharacterProfile(
            id = "ch_rahim",
            name = "রাহিম",
            age = 12,
            gender = "child",
            hairStyle = "short",
            hairColorHex = "#1E1E1E",
            skinColorHex = "#E0AC82",
            outfitType = "casual",
            shirtColorHex = "#2E9B5F",
            pantsColorHex = "#2D3B55",
            voiceType = "child",
            voicePitch = 1.3f,
            voiceSpeed = 1.04f,
            personality = "কৌতূহলী ও সাহসী"
        )
        val karim = CharacterProfile(
            id = "ch_karim",
            name = "করিম",
            age = 48,
            gender = "male",
            hairStyle = "cap",
            hairColorHex = "#3A3A3A",
            skinColorHex = "#C99672",
            outfitType = "panjabi",
            shirtColorHex = "#8D4E2A",
            pantsColorHex = "#FFFFFF",
            accessories = listOf("glasses"),
            voiceType = "elder",
            voicePitch = 0.82f,
            voiceSpeed = 0.90f,
            personality = "শান্ত ও জ্ঞানী"
        )
        return rahim to karim
    }

    @Test
    fun voiceForensic_fourMandatoryMultilingualStoryCommands_executeEndToEndWithFullParameterFidelity() = runTest {
        val vm = track(StudioViewModel(app, repo, stubAi(), stubVoice()))
        advanceUntilIdle()

        val cases = listOf(
            "একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।" to "BN",
            "Ekta 5 minute Bangla cartoon story banao." to "BANGLISH",
            "Create a five minute Bengali cartoon story." to "EN",
            "একটা পাঁচ মিনিটের রহস্য গল্প বানাও, দুইটা চরিত্র দাও, গ্রামের background রাখো এবং শেষে একটা twist দাও।" to "COMPOUND"
        )

        cases.forEach { (utterance, tag) ->
            var dispatchedConfig: AiModeConfig? = null
            val out = vm.executeVoiceCommandResult(
                result = VoiceRecognitionResult(
                    matches = listOf(utterance),
                    confidences = floatArrayOf(0.95f),
                    speechDetected = true,
                    peakRmsDb = 7.2f
                ),
                confirmed = true,
                onStartAiStory = { dispatchedConfig = it }
            )
            assertTrue("[$tag] command failed: ${out.message}", out.success)
            assertNotNull("[$tag] trace missing", out.trace)
            assertNotNull("[$tag] AI config was NOT dispatched!", dispatchedConfig)
            val cfg = dispatchedConfig!!
            assertEquals("[$tag] duration must be 5 min", 5f, cfg.storyLengthMinutes, 0.01f)
            assertEquals("[$tag] language must be Bangla", "Bangla", cfg.language)

            // Verify ProjectCodec preserves narrativeStructure & storytellerMode without wiping to 'auto'!
            val roundTripped = ProjectCodec.fromJson(
                ProjectCodec.toJson(CartoonProject(aiConfig = cfg))
            ).getOrThrow()
            assertEquals("[$tag] narrativeStructure wiped by codec!", cfg.narrativeStructure, roundTripped.aiConfig?.narrativeStructure)
            assertEquals("[$tag] storytellerMode wiped by codec!", cfg.storytellerMode, roundTripped.aiConfig?.storytellerMode)

            if (tag == "COMPOUND") {
                assertEquals("COMPOUND storyType must be mystery", "mystery", cfg.storyType)
                assertEquals("COMPOUND characterCount must be 2", 2, cfg.characterCount)
                assertEquals("COMPOUND worldPreference must be village", "village", cfg.worldPreference)
                assertEquals("COMPOUND ending must be surprise", "surprise", cfg.storyEnding)
                assertEquals("COMPOUND narrativeStructure must be mystery_reveal", "mystery_reveal", cfg.narrativeStructure)
            }
            println("VOICE_TRACE [$tag]: lang=${out.trace?.detectedLanguage} intent=${out.trace?.parsedIntent} dur=${cfg.storyLengthMinutes}m char=${cfg.characterCount} world=${cfg.worldPreference} struct=${cfg.narrativeStructure} type=${cfg.storyType} end=${cfg.storyEnding}")
        }
    }

    @Test
    fun forensicMismatchSuite_blocksStoryCharacterVoiceBackgroundSceneryActionAudioLipSyncAndExport() = runTest {
        val (rahim, karim) = makeCleanCharacters()

        // 1. Story says "স্কুলের সামনে", rendered in "room" -> BLOCKING
        val locBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "room",
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "রাহিম স্কুলের সামনে দাঁড়িয়ে অপেক্ষা করছে।", voiceType = "child", pitch = 1.3f, speed = 1.04f))
                )
            )
        )
        val rLoc = StoryConsistencyAuditor.audit(locBad)
        assertTrue("Location mismatch MUST block", rLoc.isBlocked)
        assertTrue(rLoc.blockingReasons.any { it.contains("BACKGROUND_CONSISTENCY") })
        assertFalse(QualityCheckEngine.inspectProject(locBad).isExportReady)
        assertTrue(QualityCheckEngine.inspectProject(locBad).score <= 69)

        // 2. Story says "রাতে গ্রামের নদীর পাশে বৃষ্টি হচ্ছে", rendered daytime city -> catches BG + night + rain!
        val sceneryBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "city",
                    moodId = "noon",
                    lighting = "natural",
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "রাতে গ্রামের নদীর পাশে বৃষ্টি হচ্ছে।", voiceType = "child", pitch = 1.3f, speed = 1.04f))
                )
            )
        )
        val rScen = StoryConsistencyAuditor.audit(sceneryBad)
        assertTrue(rScen.blockingReasons.any { it.contains("BACKGROUND_CONSISTENCY") })
        assertTrue(rScen.blockingReasons.any { it.contains("SCENERY_CONSISTENCY") && it.contains("বৃষ্টি") })
        assertTrue(rScen.blockingReasons.any { it.contains("SCENERY_CONSISTENCY") && it.contains("রাত") })

        // 3. Door-opening dialogue with character just standing and no door prop -> BLOCKING
        val actionBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    primaryAction = "stand",
                    props = emptyList(),
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "আমি দরজাটা খুলছি।", voiceType = "child", pitch = 1.3f, speed = 1.04f))
                )
            )
        )
        val rAct = StoryConsistencyAuditor.audit(actionBad)
        assertTrue(rAct.blockingReasons.any { it.contains("ACTION_CONSISTENCY") })
        assertTrue(rAct.blockingReasons.any { it.contains("SCENERY_CONSISTENCY") })

        // 4. Cake-cutting dialogue without cake prop -> BLOCKING
        val cakeBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "room",
                    props = emptyList(),
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "শেষে সবাই মিলে কেক কাটবে।", voiceType = "child", pitch = 1.3f, speed = 1.04f))
                )
            )
        )
        assertTrue(StoryConsistencyAuditor.audit(cakeBad).blockingReasons.any { it.contains("কেক") || it.contains("cake") })

        // 5. Character ↔ Voice mapping mismatch (Rahim speaking with Karim's elder voice!) -> BLOCKING
        val voiceBad = CartoonProject(
            characters = listOf(rahim, karim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    castIds = listOf(rahim.id, karim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "আমি রাহিম!", voiceType = "elder", pitch = 0.82f, speed = 0.90f))
                )
            )
        )
        val rVoice = StoryConsistencyAuditor.audit(voiceBad)
        assertTrue(rVoice.blockingReasons.any { it.contains("VOICE_CONSISTENCY") })

        // 6. Unmatched AI speakerName preserved and BLOCKED (never silently hidden!)
        val unmatchedBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "হ্যালো", unmatchedSpeakerNote = "AI বক্তা 'অজানা চরিত্র' কোনো চরিত্রের সাথে মেলেনি"))
                )
            )
        )
        assertTrue(StoryConsistencyAuditor.audit(unmatchedBad).blockingReasons.any { it.contains("VOICE_CONSISTENCY") })

        // 7. Off-screen speaker -> LIP_SYNC BLOCKING
        val lipBad = CartoonProject(
            characters = listOf(rahim, karim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    castIds = listOf(karim.id),
                    primarySpeakerId = karim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "আমি কোথায়?"))
                )
            )
        )
        assertTrue(StoryConsistencyAuditor.audit(lipBad).blockingReasons.any { it.contains("LIP_SYNC") })

        // 8. Flashback missing explicit role -> SCENE_ORDER BLOCKING
        val fbBad = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    title = "ফ্ল্যাশব্যাক স্মৃতি",
                    sceneRole = "story",
                    locationId = "village",
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "অতীতের কথা মনে পড়ল।"))
                )
            )
        )
        assertTrue(StoryConsistencyAuditor.audit(fbBad).blockingReasons.any { it.contains("SCENE_ORDER") })

        // 9. Locked StoryPlan drift: AI mutates outfit/hair/location/voice -> BLOCKED!
        val cleanBase = StoryPlanBuilder.lockProject(
            CartoonProject(
                name = "লকড গল্প",
                characters = listOf(rahim, karim),
                scenes = listOf(
                    CartoonScene(id = "sc_1", sceneNumber = 1, locationId = "village", castIds = listOf(rahim.id), primarySpeakerId = rahim.id, dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "শুরু।", voiceType = "child", pitch = 1.3f, speed = 1.04f))),
                    CartoonScene(id = "sc_2", sceneNumber = 2, locationId = "school", castIds = listOf(karim.id), primarySpeakerId = karim.id, dialogues = listOf(DialogueLine(speakerId = karim.id, text = "দ্বিতীয় দৃশ্য।", voiceType = "elder", pitch = 0.82f, speed = 0.90f)))
                )
            )
        )
        assertFalse(StoryConsistencyAuditor.audit(cleanBase).isBlocked)
        val drifted = cleanBase.copy(
            characters = listOf(rahim.copy(shirtColorHex = "#FF0000", voiceType = "elder"), karim),
            scenes = listOf(cleanBase.scenes[0].copy(locationId = "city"), cleanBase.scenes[1].copy(sceneNumber = 1))
        )
        val driftReport = StoryConsistencyAuditor.audit(drifted)
        assertTrue(driftReport.isBlocked)
        assertTrue(driftReport.blockingReasons.any { it.contains("CHARACTER_CONSISTENCY") })
        assertTrue(driftReport.blockingReasons.any { it.contains("VOICE_CONSISTENCY") })
        assertTrue(driftReport.blockingReasons.any { it.contains("BACKGROUND_CONSISTENCY") })
        assertTrue(driftReport.blockingReasons.any { it.contains("SCENE_ORDER") })

        // Single-scene regen validator blocks forbidden changes
        val regenViolations = StoryConsistencyAuditor.validateRegeneratedScene(
            cleanBase.storyPlan, 0, cleanBase.scenes[0].copy(locationId = "city", castIds = listOf(karim.id))
        )
        assertTrue(regenViolations.size >= 2)

        // 10. Real WAV audio longer than window -> AUDIO_TIMING BLOCKING + AudioMixRenderer clippedDialogueClips >= 1!
        val longWav = writeToneWav("forensic_long.wav", 6.0f)
        val truncProj = CartoonProject(
            characters = listOf(rahim),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    durationOverrideSec = 2.0f,
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "দীর্ঘ সংলাপ", audioPath = longWav.absolutePath, audioDurationSec = 0f))
                )
            )
        )
        assertTrue(StoryConsistencyAuditor.audit(truncProj).blockingReasons.any { it.contains("AUDIO_TIMING") })
        val mixTrunc = AudioMixRenderer.mixProjectToPcm16(truncProj, sampleRate = 8000)
        assertTrue("Expected AudioMixRenderer to flag clipped dialogue", mixTrunc.clippedDialogueClips >= 1)

        // 11. Auto voice inheritance in AudioMixRenderer (BUG-FA17 fixed!)
        val autoVoiceWav = writeToneWav("forensic_auto_voice.wav", 1.5f)
        val autoVoiceProj = CartoonProject(
            characters = listOf(rahim), // voicePitch = 1.3f!
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "village",
                    castIds = listOf(rahim.id),
                    primarySpeakerId = rahim.id,
                    dialogues = listOf(DialogueLine(speakerId = rahim.id, text = "স্বাভাবিক কণ্ঠ", audioPath = autoVoiceWav.absolutePath, audioDurationSec = 1.5f))
                )
            )
        )
        val mixAuto = AudioMixRenderer.mixProjectToPcm16(autoVoiceProj, sampleRate = 8000)
        assertEquals("Auto dialogue line MUST inherit speaker voicePitch=1.3f!", 1, mixAuto.pitchShiftedClips)

        // 12. Real StudioViewModel.exportMp4() MUST refuse to render when consistency fails!
        val neverCalled = object : VideoRenderEngine {
            override suspend fun renderProjectToMp4(project: CartoonProject, outputFile: File, onProgress: (Float, String) -> Unit, isCancelled: () -> Boolean): Result<String> =
                error("Exporter must NEVER be called when consistency audit blocks!")
        }
        val vm = track(StudioViewModel(app, repo, stubAi(), stubVoice(), neverCalled))
        advanceUntilIdle()
        vm.openProject(locBad)
        advanceUntilIdle()
        vm.exportMp4()
        advanceUntilIdle()
        assertTrue("Export MUST fail with ExportState.Error on inconsistent scene", vm.exportState.value is ExportState.Error)
        println("FORENSIC_MISMATCH_GATES: 12/12 REAL BUG CLASSES BLOCKED & VERIFIED")
    }

    @Test
    fun fiveMinuteFreshStoryForensicAudit_15ScenesFullPipelineAndTable() {
        val (rahim, karim) = makeCleanCharacters()
        val tina = CharacterProfile(
            id = "ch_tina",
            name = "টিনা",
            age = 11,
            gender = "female",
            hairStyle = "long",
            hairColorHex = "#2A1E17",
            skinColorHex = "#E5B48C",
            outfitType = "frock",
            shirtColorHex = "#D94E7A",
            pantsColorHex = "#FFFFFF",
            voiceType = "female",
            voicePitch = 1.12f,
            voiceSpeed = 1.0f
        )
        val chars = listOf(rahim, karim, tina)

        // 15 fresh scenes = 300s (5 minutes), every location/time/weather/action/prop/speaker matched!
        val specs = listOf(
            Triple("village", "morning", "talk") to Pair("নতুন সকালের গ্রামে রহস্যের শুরু।", emptyList<String>()),
            Triple("school", "morning", "walk") to Pair("স্কুলের সামনে দাঁড়িয়ে সবাই কথা বলছে।", emptyList<String>()),
            Triple("classroom", "noon", "point") to Pair("ক্লাসরুমে একটি পুরোনো মানচিত্র দেখা গেল।", emptyList<String>()),
            Triple("village", "noon", "talk") to Pair("গ্রামের রাস্তায় একটি চাবি পাওয়া গেল।", listOf("key_glow")),
            Triple("river", "evening", "walk") to Pair("সন্ধ্যায় নদীর পাড়ে আলো জ্বলছে।", listOf("lantern")),
            Triple("river", "rain", "run") to Pair("রাতে গ্রামের নদীর পাশে বৃষ্টি হচ্ছে, সবাই দৌড়াচ্ছে!", listOf("lantern")),
            Triple("portal", "night", "point") to Pair("আমি দরজাটা খুলছি!", listOf("door_mystery", "key_glow")),
            Triple("underground", "night", "walk") to Pair("গুহার ভেতরে লণ্ঠন হাতে সাবধানে এগোচ্ছে।", listOf("lantern")),
            Triple("lab", "night", "point") to Pair("বিজ্ঞানাগারে জাদুর বই পরীক্ষা করছে।", listOf("book_magic")),
            Triple("rooftop", "night", "talk") to Pair("ছাদে দাঁড়িয়ে তারা আকাশ দেখছে।", listOf("telescope")),
            Triple("observatory", "night", "point") to Pair("মানমন্দির থেকে রহস্যময় সংকেত ধরা পড়ল।", listOf("telescope")),
            Triple("village", "morning", "smile") to Pair("ফ্ল্যাশব্যাক: অতীতের কথা মনে পড়ে হাসল।", emptyList<String>()),
            Triple("market", "noon", "walk") to Pair("বাজারে সবাই মিলে আনন্দ করছে।", emptyList<String>()),
            Triple("room", "evening", "clap") to Pair("ঘরের ভেতরে সবাই হাততালি দিচ্ছে।", listOf("cake")),
            Triple("room", "evening", "smile") to Pair("শেষে সবাই মিলে কেক কাটবে!", listOf("cake"))
        )

        val scenes = specs.mapIndexed { idx, (triple, pair) ->
            val (loc, mood, act) = triple
            val (text, props) = pair
            val spk = chars[idx % chars.size]
            val wav = writeToneWav("forensic_5m_${idx + 1}.wav", 18.0f, freqHz = 260.0 + idx * 15.0)
            CartoonScene(
                id = "sc_f5_${idx + 1}",
                sceneNumber = idx + 1,
                title = "দৃশ্য ${idx + 1}",
                durationOverrideSec = 20.0f,
                locationId = loc,
                moodId = mood,
                lighting = if (mood == "night" || (idx == 5)) "night_glow" else "natural",
                props = props,
                castIds = listOf(spk.id, chars[(idx + 1) % chars.size].id),
                primarySpeakerId = spk.id,
                primaryAction = act,
                sceneRole = if (idx == 11) "flashback" else "story",
                sfxId = if (idx == 6) "door" else if (idx == 13) "clap" else "none",
                ambientSound = if (mood == "rain") "rain" else "none",
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_f5_${idx + 1}",
                        speakerId = spk.id,
                        text = text,
                        voiceType = spk.voiceType,
                        pitch = spk.voicePitch,
                        speed = spk.voiceSpeed,
                        emotion = if (act == "smile" || act == "clap") "happy" else "neutral",
                        audioPath = wav.absolutePath,
                        audioDurationSec = 18.0f
                    )
                )
            )
        }

        val proj = StoryPlanBuilder.lockProject(
            CartoonProject(
                id = "proj_forensic_5m",
                name = "নদীর ধারের রহস্যময় দরজা",
                title = "নদীর ধারের রহস্যময় দরজা",
                language = "Bangla",
                sourceMode = "ai",
                aiConfig = AiModeConfig(storyLengthMinutes = 5f, storyType = "mystery", characterCount = 3, language = "Bangla", worldPreference = "village"),
                characters = chars,
                scenes = scenes,
                settings = ProjectSettings(bgmMood = "calm", bgmVolume = 0.25f, duckBgmOnSpeech = true)
            )
        )

        assertEquals(300f, proj.totalDurationSec, 0.5f)
        val report = StoryConsistencyAuditor.audit(proj)
        println("Scene|Story|Visual|Character|Voice|Background|Action|Subtitle|Timing|Result")
        report.sceneRows.forEach { row ->
            fun b(ok: Boolean) = if (ok) "PASS" else "FAIL"
            println("${row.sceneNumber}|${b(row.storyOk)}|${b(row.visualOk)}|${b(row.characterOk)}|${b(row.voiceOk)}|${b(row.backgroundOk)}|${b(row.actionOk)}|${b(row.subtitleOk)}|${b(row.timingOk)}|${if (row.passed) "PASS" else "FAIL:" + row.issues.joinToString(",")}")
        }
        assertFalse("5-min forensic story blocked: ${report.blockingReasons}", report.isBlocked)
        assertEquals(15, report.sceneRows.size)
        assertTrue(report.sceneRows.all { it.passed })

        val qc = QualityCheckEngine.inspectProject(proj)
        assertTrue("QC must be export-ready: ${qc.formatConciseBn()}", qc.isExportReady)
        assertEquals(0, qc.blockingCount)

        // Real PCM mix + frame rendering check on scenes 0, 5 (rain/night), 6 (portal), 14 (cake)
        val mix = AudioMixRenderer.mixProjectToPcm16(proj, sampleRate = 8000)
        assertEquals(0, mix.clippedDialogueClips)
        assertEquals(15, mix.dialogueClipsMixed)
        val bmp = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        listOf(0, 5, 6, 14).forEach { i ->
            CartoonCanvasRenderer.renderFrame(canvas, 270, 480, proj, proj.scenes[i], 4.0f, 20.0f)
        }
        bmp.recycle()
        println("FORENSIC_5MIN: scenes=15 dur=${proj.totalDurationSec}s score=${report.overallScore} qc=${qc.score} clipped=${mix.clippedDialogueClips} mixed=${mix.dialogueClipsMixed}")
    }

    @Test
    fun tenDistinctGenreStories_allPassConsistencyLockAndCodecRoundTrip() {
        val (rahim, karim) = makeCleanCharacters()
        val genres = listOf(
            Triple("mystery", "portal", "রহস্যময় দরজার ভেতর নতুন আলো দেখা গেল।"),
            Triple("adventure", "sundarban", "সুন্দরবনের পথে আমরা নতুন অভিযান শুরু করলাম।"),
            Triple("funny", "market", "বাজারে মজার কাণ্ড দেখে সবাই হাসছে।"),
            Triple("educational", "classroom", "ক্লাসরুমে আজ সৌরজগৎ সম্পর্কে শিখব।"),
            Triple("emotional", "river", "নদীর পাড়ে পুরোনো স্মৃতি মনে পড়ল।"),
            Triple("science", "lab", "বিজ্ঞানাগারে নতুন পরীক্ষাটি সফল হলো।"),
            Triple("fantasy", "fantasy", "জাদুর রাজ্যে উড়ন্ত বই দেখা গেল।"),
            Triple("moral", "village", "গ্রামে সবাই মিলে সত্য কথা বলার প্রতিজ্ঞা করল।"),
            Triple("kids", "school", "স্কুলের মাঠে বন্ধুরা একসাথে খেলছে।"),
            Triple("action", "rooftop", "ছাদে দাঁড়িয়ে তারা শহরের নকশা দেখল।")
        )

        var passed = 0
        genres.forEachIndexed { i, (genre, loc, line) ->
            val spk = if (i % 2 == 0) rahim else karim
            val proj = StoryPlanBuilder.lockProject(
                CartoonProject(
                    id = "proj_genre_$i",
                    name = "গল্প ${i + 1} ($genre)",
                    title = "গল্প ${i + 1}",
                    language = "Bangla",
                    aiConfig = AiModeConfig(storyType = genre, storyLengthMinutes = 1f, worldPreference = loc, characterCount = 1, language = "Bangla"),
                    characters = listOf(spk),
                    scenes = listOf(
                        CartoonScene(
                            id = "sc_g_${i}_1",
                            sceneNumber = 1,
                            locationId = loc,
                            moodId = if (genre == "mystery") "night" else "morning",
                            lighting = if (genre == "mystery") "night_glow" else "natural",
                            props = if (genre == "fantasy") listOf("book_magic") else emptyList(),
                            castIds = listOf(spk.id),
                            primarySpeakerId = spk.id,
                            primaryAction = if (genre == "funny") "smile" else "talk",
                            durationOverrideSec = 30f,
                            dialogues = listOf(DialogueLine(speakerId = spk.id, text = line, voiceType = spk.voiceType, pitch = spk.voicePitch, speed = spk.voiceSpeed))
                        ),
                        CartoonScene(
                            id = "sc_g_${i}_2",
                            sceneNumber = 2,
                            locationId = loc,
                            moodId = "noon",
                            castIds = listOf(spk.id),
                            primarySpeakerId = spk.id,
                            primaryAction = "wave",
                            durationOverrideSec = 30f,
                            dialogues = listOf(DialogueLine(speakerId = spk.id, text = "সবাইকে অনেক ধন্যবাদ।", voiceType = spk.voiceType, pitch = spk.voicePitch, speed = spk.voiceSpeed))
                        )
                    )
                )
            )
            val rt = ProjectCodec.fromJson(ProjectCodec.toJson(proj)).getOrThrow()
            val audit = StoryConsistencyAuditor.audit(rt)
            assertFalse("Genre '$genre' blocked: ${audit.blockingReasons}", audit.isBlocked)
            assertEquals("Genre '$genre' storyPlan lock lost!", true, rt.storyPlan?.isLocked)
            passed++
        }
        println("TEN_GENRE_AUDIT: $passed / ${genres.size} PASS")
        assertEquals(10, passed)
    }
}
