package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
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
import com.example.domain.ProjectSettings
import com.example.domain.ReferenceStyleProfile
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioWaveformEngine
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.SynthSfxPlayer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * REAL EXECUTION RUNNER (NOT a mock-PASS test suite).
 *
 * Generates genuine artifacts under /app/golpokar_real_artifacts/ using Golpokar's actual:
 * - CartoonCanvasRenderer (Robolectric NATIVE Skia graphics + real noto_sans_bengali.ttf)
 * - AudioMixRenderer (real PCM16 mixing, pitch-shift, ducking, 9 ambient beds, 19 SFX)
 * - AudioWaveformEngine (real 30 Hz RMS lip-sync envelope extraction)
 * - QualityCheckEngine (all 16 real integrity checks + extreme failure injection)
 * - Room on-disk SQLite DB + StudioRepository + StudioViewModel + VoiceCommandParser
 *
 * HONESTY BOUNDARIES:
 * - Live cloud AI (Firebase AI Logic) is NOT reachable from headless container execution.
 *   Story scripts here are explicitly authored local test scenarios.
 * - Android TextToSpeech / espeak-ng is NOT available here. Dialogue WAVs are explicitly
 *   labeled synthetic speech-cadence test signals (formant-modulated tones with real silence gaps)
 *   used to genuinely exercise WAV decoding, pitch-shifting, ducking, and RMS lip-sync.
 * - Container ffmpeg later muxes these real rendered PNG frames + real mixed WAVs into MP4s;
 *   that is clearly distinct from Android hardware MediaCodec/MediaMuxer export.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarRealExecutionRunnerTest {

    private val outRoot = File("/app/golpokar_real_artifacts")
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var dbFile: File
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private var bengaliTypeface: Typeface? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        outRoot.mkdirs()
        File(outRoot, "db").mkdirs()
        File(outRoot, "projects").mkdirs()
        File(outRoot, "audio").mkdirs()
        File(outRoot, "audio_clips").mkdirs()
        File(outRoot, "sfx").mkdirs()
        File(outRoot, "ambients").mkdirs()
        File(outRoot, "frames").mkdirs()
        File(outRoot, "thumbnails").mkdirs()
        File(outRoot, "proofs").mkdirs()
        File(outRoot, "video_sequences").mkdirs()

        // Ensure ProjectCodec allows our artifact audio/media paths by keeping clips inside app.filesDir as well
        dbFile = File(outRoot, "db/golpokar_real.db")
        if (dbFile.exists()) dbFile.delete()
        File(outRoot, "db/golpokar_real.db-wal").delete()
        File(outRoot, "db/golpokar_real.db-shm").delete()

        db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)

        // Load REAL bundled Noto Sans Bengali font!
        val fontCandidates = listOf(
            File("src/main/res/font/noto_sans_bengali.ttf"),
            File("app/src/main/res/font/noto_sans_bengali.ttf"),
            File("/app/applet/app/src/main/res/font/noto_sans_bengali.ttf"),
            File("/app/app/src/main/res/font/noto_sans_bengali.ttf")
        )
        val fontFile = fontCandidates.firstOrNull { it.exists() && it.length() > 1000L }
        bengaliTypeface = fontFile?.let {
            try { Typeface.createFromFile(it) } catch (_: Exception) { null }
        }
    }

    private val trackedVms = mutableListOf<StudioViewModel>()

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms.add(it) }

    @After
    fun tearDown() {
        trackedVms.forEach { runCatching { it.releaseForTest() } }
        trackedVms.clear()
        Dispatchers.resetMain()
        try { db.close() } catch (_: Exception) {}
    }

    private fun unavailableCloudAiProvider(): StoryAiProvider = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (Int, String, String, String) -> Unit
        ): Result<CartoonProject> =
            Result.failure(IllegalStateException("BLOCKED: Live cloud AI requires Android/Firebase runtime."))

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> =
            Result.failure(IllegalStateException("BLOCKED: Live cloud AI unavailable in headless runner."))

        override suspend fun suggestDialogue(
            project: CartoonProject,
            scene: CartoonScene,
            hint: String
        ): Result<String> =
            Result.failure(IllegalStateException("BLOCKED: Live cloud AI unavailable in headless runner."))

        override suspend fun suggestCharacter(
            project: CartoonProject,
            hint: String
        ): Result<CharacterProfile> =
            Result.failure(IllegalStateException("BLOCKED: Live cloud AI unavailable in headless runner."))

        override suspend fun suggestBackgroundId(storyContext: String): Result<String> =
            Result.success("sylhet")

        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> =
            Result.failure(IllegalStateException("BLOCKED: Live cloud AI unavailable in headless runner."))
    }

    private fun unavailableVoiceProvider(): VoiceProvider = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> =
            MutableStateFlow(VoiceStatus(false, false, false, "BLOCKED: Headless container has no Android TTS."))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {}
        override fun stop() {}
        override suspend fun synthesizeToWav(text: String, language: String, speed: Float, pitch: Float, outputFile: File) =
            Result.failure<Float>(IllegalStateException("BLOCKED: No Android TTS in headless runner."))
        override fun release() {}
    }

    private fun stubDisabledExporter(): VideoRenderEngine = object : VideoRenderEngine {
        override suspend fun renderProjectToMp4(
            project: CartoonProject,
            outputFile: File,
            onProgress: (Float, String) -> Unit,
            isCancelled: () -> Boolean
        ): Result<String> =
            Result.failure(IllegalStateException("BLOCKED: Android hardware MediaCodec/MediaMuxer requires device/emulator."))
    }

    /**
     * Generates a synthetic speech-cadence WAV signal (NOT real TTS!) containing clear voiced bursts
     * separated by genuine silence so we can verify WAV decode, Hann pitch-shift, BGM ducking, and
     * real 30 Hz RMS lip-sync (mouth OPEN during bursts, CLOSED 0.0 during silence).
     */
    private fun writeSyntheticSpeechCadenceWav(
        file: File,
        durationSec: Float,
        baseHz: Double,
        sampleRate: Int = AudioMixRenderer.DEFAULT_SAMPLE_RATE
    ): Float {
        file.parentFile?.mkdirs()
        val count = (durationSec * sampleRate).toInt().coerceAtLeast(sampleRate / 2)
        val samples = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            // Alternate ~0.48s voiced syllable bursts with ~0.22s genuine silence gaps
            val cycle = t % 0.70
            val amp = when {
                cycle < 0.04 -> (cycle / 0.04) * 0.72
                cycle < 0.44 -> 0.58 + 0.18 * sin(2.0 * PI * 6.5 * t)
                cycle < 0.48 -> ((0.48 - cycle) / 0.04) * 0.58
                else -> 0.0 // TRUE SILENCE -> mouth must close!
            }
            val vibrato = baseHz * (1.0 + 0.06 * sin(2.0 * PI * 4.2 * t) + 0.12 * sin(2.0 * PI * 1.6 * t))
            phase += 2.0 * PI * vibrato / sampleRate
            val wave = sin(phase) * 0.58 + sin(phase * 2.0) * 0.28 + sin(phase * 3.0) * 0.14
            samples[i] = (wave * amp * Short.MAX_VALUE * 0.85)
                .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writePcm16Wav(file, samples, sampleRate)
        return count.toFloat() / sampleRate.toFloat()
    }

    private fun writePcm16Wav(file: File, samples: ShortArray, sampleRate: Int) {
        file.parentFile?.mkdirs()
        val dataBytes = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }
        FileOutputStream(file).use { out ->
            out.write(header.array())
            val buf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) buf.putShort(s)
            out.write(buf.array())
        }
    }

    private data class AudioStats(val peak: Float, val rms: Float, val clippedSamples: Int, val nonZeroRatio: Float, val durationSec: Float)

    private fun computeAudioStats(samples: ShortArray, sampleRate: Int): AudioStats {
        if (samples.isEmpty()) return AudioStats(0f, 0f, 0, 0f, 0f)
        var peak = 0f
        var sumSq = 0.0
        var clipped = 0
        var nonZero = 0
        for (s in samples) {
            val f = abs(s.toInt()) / 32768f
            if (f > peak) peak = f
            sumSq += f * f
            if (abs(s.toInt()) >= 32760) clipped++
            if (s.toInt() != 0) nonZero++
        }
        val rms = sqrt(sumSq / samples.size).toFloat()
        return AudioStats(peak, rms, clipped, nonZero.toFloat() / samples.size, samples.size.toFloat() / sampleRate)
    }

    private fun saveBitmapPng(bmp: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
    }

    private fun bitmapDiffRatio(a: Bitmap, b: Bitmap, left: Int = 0, top: Int = 0, right: Int = a.width, bottom: Int = a.height): Float {
        var changed = 0
        var total = 0
        val rEnd = right.coerceAtMost(minOf(a.width, b.width))
        val bEnd = bottom.coerceAtMost(minOf(a.height, b.height))
        for (y in top.coerceAtLeast(0) until bEnd) {
            for (x in left.coerceAtLeast(0) until rEnd) {
                val p1 = a.getPixel(x, y)
                val p2 = b.getPixel(x, y)
                val diff = abs(Color.red(p1) - Color.red(p2)) +
                    abs(Color.green(p1) - Color.green(p2)) +
                    abs(Color.blue(p1) - Color.blue(p2))
                if (diff > 18) changed++
                total++
            }
        }
        return if (total == 0) 0f else changed.toFloat() / total
    }

    private fun pixelColorVariance(bmp: Bitmap): Double {
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        val stepX = (bmp.width / 48).coerceAtLeast(1)
        val stepY = (bmp.height / 48).coerceAtLeast(1)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                val lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)
                sum += lum
                sumSq += lum * lum
                n++
                x += stepX
            }
            y += stepY
        }
        if (n == 0) return 0.0
        val mean = sum / n
        return (sumSq / n) - (mean * mean)
    }

    /** Creates a clip inside app.filesDir so ProjectCodec.isAllowedLocalPath() genuinely permits it! */
    private fun makeAllowedClip(name: String, durationSec: Float, baseHz: Double): Pair<File, Float> {
        val dir = File(app.filesDir, "real_exec_clips").apply { mkdirs() }
        val file = File(dir, name)
        val dur = writeSyntheticSpeechCadenceWav(file, durationSec, baseHz)
        // Also mirror a copy in /app/golpokar_real_artifacts/audio_clips for easy inspection
        file.copyTo(File(outRoot, "audio_clips/$name"), overwrite = true)
        return file to dur
    }

    private fun buildTenRealStories(): List<Pair<String, CartoonProject>> {
        val rafiq = CharacterProfile(
            id = "ch_raju", name = "রাজু", age = 10, gender = "male", species = "cartoon",
            hairStyle = "short", hairColorHex = "#222222", skinColorHex = "#E0AC82",
            outfitType = "casual", shirtColorHex = "#2F7ED8", pantsColorHex = "#2C3E50",
            heightScale = 0.86f, voiceType = "child", voicePitch = 1.18f, voiceSpeed = 1.0f
        )
        val moyna = CharacterProfile(
            id = "ch_moyna", name = "ময়না", age = 9, gender = "female", species = "cartoon",
            hairStyle = "long", hairColorHex = "#1E1E24", skinColorHex = "#E5B48E",
            outfitType = "frock", shirtColorHex = "#E05263", pantsColorHex = "#2B3A67",
            heightScale = 0.82f, voiceType = "female", voicePitch = 1.15f, voiceSpeed = 1.0f
        )
        val maa = CharacterProfile(
            id = "ch_maa", name = "মা", age = 35, gender = "female", species = "human",
            hairStyle = "bun", hairColorHex = "#1F1F26", skinColorHex = "#D9A479",
            outfitType = "saree", shirtColorHex = "#C0392B", pantsColorHex = "#922B21",
            heightScale = 1.0f, voiceType = "female", voicePitch = 1.08f, voiceSpeed = 0.96f
        )
        val baba = CharacterProfile(
            id = "ch_baba", name = "বাবা", age = 40, gender = "male", species = "human",
            hairStyle = "short", hairColorHex = "#2C2C34", skinColorHex = "#C68642",
            outfitType = "panjabi", shirtColorHex = "#2E9B5F", pantsColorHex = "#2D3436",
            accessories = listOf("mustache"), heightScale = 1.04f, voiceType = "male", voicePitch = 0.92f, voiceSpeed = 0.98f
        )
        val dadu = Catalogs.readyCharacters.first { it.id == "preset_hashem" }.copy(id = "ch_dadu")
        val teacher = Catalogs.readyCharacters.first { it.id == "preset_shikkhok" }.copy(id = "ch_teacher")
        val fox = Catalogs.readyCharacters.first { it.id == "preset_fox" }.copy(id = "ch_fox")
        val bunny = Catalogs.readyCharacters.first { it.id == "preset_bunny" }.copy(id = "ch_bunny")
        val wizard = Catalogs.readyCharacters.first { it.id == "preset_wizard" }.copy(id = "ch_wizard")

        fun line(id: String, spk: String, text: String, emotion: String, dur: Float, hz: Double, pitch: Float = 1f, speed: Float = 1f): DialogueLine {
            val (clip, actualDur) = makeAllowedClip("${id}.wav", dur, hz)
            return DialogueLine(
                id = id, speakerId = spk, text = text, emotion = emotion,
                speed = speed, pitch = pitch, pauseAfterSec = 0.30f, volume = 1.0f,
                audioPath = clip.absolutePath, audioDurationSec = actualDur
            )
        }

        // 1. শিশুর birthday + cake cutting (Flagship video!)
        val s1 = CartoonProject(
            id = "story_01_birthday", name = "রাজুর জন্মদিন ও কেক কাটা", title = "রাজুর জন্মদিন",
            concept = "একটি শিশুর জন্মদিনের মজার পার্টি, শেষে সবাই মিলে কেক কাটে।",
            defaultLocationId = "room", defaultMoodId = "evening",
            characters = listOf(rafiq, moyna, maa),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "cartoon2d", bgmMood = "fun", bgmVolume = 0.30f, ambientVolume = 0.25f),
            scenes = listOf(
                CartoonScene(
                    id = "s1_1", sceneNumber = 1, title = "পার্টির শুরু", locationId = "room", moodId = "evening",
                    props = listOf("balloon", "gift", "table"), castIds = listOf(rafiq.id, moyna.id),
                    charStartX = mapOf(rafiq.id to 0.30f, moyna.id to 0.72f), primarySpeakerId = rafiq.id,
                    primaryAction = "wave", cameraAngle = "establishing", cameraMovement = "zoom_in",
                    lighting = "golden", sfxId = "bell", ambientSound = "room", transition = "fade",
                    dialogues = listOf(line("s1_d1", rafiq.id, "স্বাগতম! আজ আমার জন্মদিন, সবাই আসো!", "excited", 2.8f, 260.0, pitch = 1.08f))
                ),
                CartoonScene(
                    id = "s1_2", sceneNumber = 2, title = "উপহার ও নাচ", locationId = "room", moodId = "noon",
                    props = listOf("balloon", "gift"), castIds = listOf(rafiq.id, moyna.id),
                    charStartX = mapOf(rafiq.id to 0.32f, moyna.id to 0.68f),
                    charPoses = mapOf(rafiq.id to "dance", moyna.id to "laugh"), primarySpeakerId = moyna.id,
                    primaryAction = "dance", cameraAngle = "medium", cameraMovement = "pan_right",
                    lighting = "soft", sfxId = "magic", ambientSound = "crowd", transition = "slide",
                    dialogues = listOf(line("s1_d2", moyna.id, "শুভ জন্মদিন রাজু! এই নাও তোমার উপহার!", "happy", 2.6f, 300.0, pitch = 1.05f, speed = 0.96f))
                ),
                CartoonScene(
                    id = "s1_3", sceneNumber = 3, title = "কেক কাটা", locationId = "room", moodId = "evening",
                    props = listOf("cake", "balloon", "gift"), castIds = listOf(rafiq.id, maa.id, moyna.id),
                    charStartX = mapOf(rafiq.id to 0.28f, maa.id to 0.50f, moyna.id to 0.74f),
                    charPoses = mapOf(rafiq.id to "clap", maa.id to "smile", moyna.id to "dance"), primarySpeakerId = maa.id,
                    primaryAction = "clap", cameraAngle = "wide", cameraMovement = "dolly_in",
                    lighting = "golden", sfxId = "clap", bgmMood = "fun", ambientSound = "crowd", transition = "crossfade",
                    dialogues = listOf(line("s1_d3", maa.id, "সবাই মিলে তালি দাও, এখন কেক কাটা হবে!", "happy", 3.0f, 235.0, pitch = 1.0f))
                )
            )
        )

        // 2. Family adventure
        val s2 = CartoonProject(
            id = "story_02_family", name = "পরিবারের পাহাড় ভ্রমণ", title = "পরিবারের অ্যাডভেঞ্চার",
            concept = "বাবা, মা ও রাজু মিলে সিলেটের পাহাড় ও নদী ঘুরতে যায়।",
            defaultLocationId = "sylhet", defaultMoodId = "morning",
            characters = listOf(baba, maa, rafiq),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "storybook", bgmMood = "folk", ambientVolume = 0.34f),
            scenes = listOf(
                CartoonScene(
                    id = "s2_1", sceneNumber = 1, title = "সকালের যাত্রা", locationId = "sylhet", moodId = "morning",
                    props = listOf("plant"), castIds = listOf(baba.id, maa.id, rafiq.id),
                    charStartX = mapOf(baba.id to 0.20f, maa.id to 0.42f, rafiq.id to 0.64f),
                    charEndX = mapOf(baba.id to 0.32f, maa.id to 0.54f, rafiq.id to 0.76f),
                    primarySpeakerId = baba.id, primaryAction = "walk", cameraAngle = "wide", cameraMovement = "tracking",
                    lighting = "golden", sfxId = "footsteps", ambientSound = "birds",
                    dialogues = listOf(line("s2_d1", baba.id, "দেখো, চা-বাগানের সকালটা কত সুন্দর!", "happy", 2.6f, 155.0))
                ),
                CartoonScene(
                    id = "s2_2", sceneNumber = 2, title = "নদীর ধারে", locationId = "river", moodId = "noon",
                    props = listOf("boat"), castIds = listOf(rafiq.id, maa.id),
                    charStartX = mapOf(rafiq.id to 0.36f, maa.id to 0.68f), primarySpeakerId = rafiq.id,
                    primaryAction = "point", cameraAngle = "medium", cameraMovement = "pan_left",
                    sfxId = "water", ambientSound = "river",
                    dialogues = listOf(line("s2_d2", rafiq.id, "মা, ওই দেখো নদীতে নৌকা ভাসছে!", "excited", 2.5f, 255.0))
                )
            )
        )

        // 3. School story
        val s3 = CartoonProject(
            id = "story_03_school", name = "স্কুলের মজার দিন", title = "স্কুলের গল্প",
            concept = "স্কুলের ঘণ্টা বাজার পর শিক্ষক ও ছাত্রদের আনন্দময় পাঠ।",
            defaultLocationId = "school", defaultMoodId = "morning",
            characters = listOf(teacher, rafiq, moyna),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "cartoon2d", bgmMood = "fun", ambientVolume = 0.22f),
            scenes = listOf(
                CartoonScene(
                    id = "s3_1", sceneNumber = 1, title = "স্কুলের ঘণ্টা", locationId = "school", moodId = "morning",
                    props = listOf("football"), castIds = listOf(teacher.id, rafiq.id, moyna.id),
                    charStartX = mapOf(teacher.id to 0.24f, rafiq.id to 0.56f, moyna.id to 0.78f),
                    primarySpeakerId = teacher.id, primaryAction = "talk", cameraAngle = "wide",
                    sfxId = "bell", ambientSound = "crowd",
                    dialogues = listOf(line("s3_d1", teacher.id, "সবাই ক্লাসে এসো, আজ নতুন গল্প পড়ব।", "happy", 2.6f, 165.0))
                ),
                CartoonScene(
                    id = "s3_2", sceneNumber = 2, title = "খেলার মাঠ", locationId = "school", moodId = "noon",
                    props = listOf("football"), castIds = listOf(rafiq.id, moyna.id),
                    charPoses = mapOf(rafiq.id to "jump", moyna.id to "laugh"),
                    primarySpeakerId = rafiq.id, primaryAction = "jump", cameraAngle = "action",
                    sfxId = "whoosh", ambientSound = "birds",
                    dialogues = listOf(line("s3_d2", rafiq.id, "দারুণ গোল! আজ দারুণ মজা হচ্ছে!", "excited", 2.4f, 265.0))
                )
            )
        )

        // 4. Funny animal story
        val s4 = CartoonProject(
            id = "story_04_animals", name = "শিয়াল ও খরগোশের নাচ", title = "মজার প্রাণীর গল্প",
            concept = "বনের ভেতর চালাক শিয়াল ও খরগোশ ছানার মজার খেলা।",
            defaultLocationId = "sundarban", defaultMoodId = "noon",
            characters = listOf(fox, bunny),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "kids", bgmMood = "fun", ambientVolume = 0.35f),
            scenes = listOf(
                CartoonScene(
                    id = "s4_1", sceneNumber = 1, title = "বনের খেলা", locationId = "sundarban", moodId = "noon",
                    castIds = listOf(fox.id, bunny.id),
                    charPoses = mapOf(fox.id to "dance", bunny.id to "laugh"),
                    primarySpeakerId = fox.id, primaryAction = "dance", cameraAngle = "medium", cameraMovement = "orbit",
                    sfxId = "boing", ambientSound = "forest",
                    dialogues = listOf(line("s4_d1", fox.id, "হা হা! খরগোশ ভাই, আমার মতো নাচো!", "funny", 2.5f, 220.0, pitch = 1.15f))
                ),
                CartoonScene(
                    id = "s4_2", sceneNumber = 2, title = "খরগোশের লাফ", locationId = "sundarban", moodId = "evening",
                    castIds = listOf(fox.id, bunny.id), primarySpeakerId = bunny.id, primaryAction = "jump",
                    cameraAngle = "closeup", cameraMovement = "dolly_in", sfxId = "pop", ambientSound = "nature",
                    dialogues = listOf(line("s4_d2", bunny.id, "আমি তো তোমার চেয়েও উঁচু লাফ দিতে পারি!", "excited", 2.5f, 320.0, pitch = 1.22f))
                )
            )
        )

        // 5. Emotional friendship
        val s5 = CartoonProject(
            id = "story_05_friendship", name = "বন্ধুত্বের আলো", title = "প্রকৃত বন্ধু",
            concept = "বিকেলে নদীর ধারে মন খারাপ বন্ধু রাজুকে সান্ত্বনা দেয় ময়না।",
            defaultLocationId = "river", defaultMoodId = "evening",
            characters = listOf(rafiq, moyna),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "storybook", bgmMood = "sad", ambientVolume = 0.28f),
            scenes = listOf(
                CartoonScene(
                    id = "s5_1", sceneNumber = 1, title = "মন খারাপ বিকেল", locationId = "river", moodId = "evening",
                    castIds = listOf(rafiq.id, moyna.id),
                    charPoses = mapOf(rafiq.id to "cry", moyna.id to "stand"),
                    primarySpeakerId = rafiq.id, primaryAction = "cry", cameraAngle = "medium", lighting = "dramatic",
                    sfxId = "sad", ambientSound = "river",
                    dialogues = listOf(line("s5_d1", rafiq.id, "আমার খেলনাটা হারিয়ে গেছে, খুব মন খারাপ।", "sad", 2.7f, 235.0, speed = 0.92f))
                ),
                CartoonScene(
                    id = "s5_2", sceneNumber = 2, title = "বন্ধুর হাসি", locationId = "river", moodId = "evening",
                    castIds = listOf(rafiq.id, moyna.id),
                    charPoses = mapOf(rafiq.id to "smile", moyna.id to "wave"),
                    primarySpeakerId = moyna.id, primaryAction = "smile", cameraAngle = "closeup", lighting = "golden",
                    bgmMood = "calm", sfxId = "chime", ambientSound = "birds",
                    dialogues = listOf(line("s5_d2", moyna.id, "মন খারাপ করো না, আমি সবসময় তোমার পাশে আছি।", "calm", 2.8f, 290.0, speed = 0.94f))
                )
            )
        )

        // 6. Village adventure (Flagship video!)
        val s6 = CartoonProject(
            id = "story_06_village", name = "গ্রামের সাইকেল অভিযান", title = "গ্রামের অ্যাডভেঞ্চার",
            concept = "রাজু গ্রামের মেঠো পথ দিয়ে সাইকেল চালিয়ে দাদুর বাড়িতে যায়।",
            defaultLocationId = "village", defaultMoodId = "morning",
            characters = listOf(rafiq, dadu),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "cartoon2d", bgmMood = "folk", ambientVolume = 0.32f),
            scenes = listOf(
                CartoonScene(
                    id = "s6_1", sceneNumber = 1, title = "সাইকেলে যাত্রা", locationId = "vroad", moodId = "morning",
                    props = listOf("cow", "goat"), castIds = listOf(rafiq.id),
                    charStartX = mapOf(rafiq.id to 0.25f), charEndX = mapOf(rafiq.id to 0.72f),
                    primarySpeakerId = rafiq.id, primaryAction = "ride", cameraAngle = "side_track", cameraMovement = "tracking",
                    lighting = "golden", sfxId = "horn", ambientSound = "birds", transition = "fade",
                    dialogues = listOf(line("s6_d1", rafiq.id, "দারুণ বাতাস! আজ দাদুর বাড়ি ঘুরে আসব।", "excited", 2.8f, 260.0))
                ),
                CartoonScene(
                    id = "s6_2", sceneNumber = 2, title = "দাদুর উঠান", locationId = "village", moodId = "noon",
                    props = listOf("chair", "hen", "goat"), castIds = listOf(dadu.id, rafiq.id),
                    charStartX = mapOf(dadu.id to 0.34f, rafiq.id to 0.68f),
                    charPoses = mapOf(dadu.id to "wave", rafiq.id to "smile"),
                    primarySpeakerId = dadu.id, primaryAction = "wave", cameraAngle = "wide", cameraMovement = "zoom_in",
                    sfxId = "door", ambientSound = "nature", transition = "crossfade",
                    dialogues = listOf(line("s6_d2", dadu.id, "আয় দাদুভাই, আজ তোর জন্য তাজা আম আছে!", "happy", 2.8f, 130.0, pitch = 0.88f))
                )
            )
        )

        // 7. City adventure
        val s7 = CartoonProject(
            id = "story_07_city", name = "ঢাকা মেট্রোর দিন", title = "শহরের অ্যাডভেঞ্চার",
            concept = "শহরের রাস্তায় ও মেট্রোরেলের নিচে বাবা ও রাজুর ব্যস্ত দিন।",
            defaultLocationId = "dhaka", defaultMoodId = "noon",
            characters = listOf(baba, rafiq),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "comic", bgmMood = "thrill", ambientVolume = 0.30f),
            scenes = listOf(
                CartoonScene(
                    id = "s7_1", sceneNumber = 1, title = "মেট্রোরেল", locationId = "dhaka", moodId = "noon",
                    props = listOf("rickshaw"), castIds = listOf(baba.id, rafiq.id),
                    charStartX = mapOf(baba.id to 0.30f, rafiq.id to 0.62f), primarySpeakerId = rafiq.id,
                    primaryAction = "point", cameraAngle = "wide", cameraMovement = "pan_right",
                    sfxId = "vehicle", ambientSound = "city",
                    dialogues = listOf(line("s7_d1", rafiq.id, "বাবা দেখো, উপর দিয়ে মেট্রোরেল যাচ্ছে!", "surprise", 2.6f, 260.0))
                ),
                CartoonScene(
                    id = "s7_2", sceneNumber = 2, title = "ফোনের কল", locationId = "city", moodId = "evening",
                    castIds = listOf(baba.id, rafiq.id), primarySpeakerId = baba.id, primaryAction = "talk",
                    cameraAngle = "medium", sfxId = "phone", ambientSound = "city",
                    dialogues = listOf(line("s7_d2", baba.id, "হ্যালো, আমরা নিরাপদে শহরে পৌঁছে গেছি।", "calm", 2.5f, 155.0))
                )
            )
        )

        // 8. Fantasy world
        val s8 = CartoonProject(
            id = "story_08_fantasy", name = "রূপকথার জাদু দুর্গ", title = "জাদুর রাজ্য",
            concept = "দয়ালু জাদুকর ময়নাকে রূপকথার আকাশে জাদুর ঝংকার দেখায়।",
            defaultLocationId = "fantasy", defaultMoodId = "evening",
            characters = listOf(wizard, moyna),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "anime", bgmMood = "calm", ambientVolume = 0.25f),
            scenes = listOf(
                CartoonScene(
                    id = "s8_1", sceneNumber = 1, title = "জাদুর দুর্গ", locationId = "fantasy", moodId = "evening",
                    castIds = listOf(wizard.id, moyna.id),
                    charStartX = mapOf(wizard.id to 0.32f, moyna.id to 0.68f),
                    primarySpeakerId = wizard.id, primaryAction = "point", cameraAngle = "establishing", cameraMovement = "orbit",
                    lighting = "night_glow", sfxId = "magic", ambientSound = "wind",
                    dialogues = listOf(line("s8_d1", wizard.id, "স্বাগতম রূপকথার জাদু রাজ্যে, ছোট্ট বন্ধু!", "excited", 2.8f, 125.0, pitch = 0.85f))
                )
            )
        )

        // 9. Rainy-day story (Flagship video — contrasts OUTDOOR rain vs INDOOR room with NO rain!)
        val s9 = CartoonProject(
            id = "story_09_rainy", name = "বৃষ্টির দিনের গল্প", title = "বৃষ্টিভেজা বিকেল",
            concept = "বাইরে ঝুম বৃষ্টি, আর ঘরের ভেতরে উষ্ণ গল্প।",
            defaultLocationId = "village", defaultMoodId = "rain",
            characters = listOf(rafiq.copy(handItem = "umbrella"), moyna),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "storybook", bgmMood = "calm", ambientVolume = 0.42f),
            scenes = listOf(
                CartoonScene(
                    id = "s9_1", sceneNumber = 1, title = "বাইরে ঝুম বৃষ্টি", locationId = "village", moodId = "rain",
                    castIds = listOf(rafiq.id, moyna.id),
                    charStartX = mapOf(rafiq.id to 0.34f, moyna.id to 0.66f),
                    primarySpeakerId = rafiq.id, primaryAction = "walk", cameraAngle = "wide", cameraMovement = "zoom_in",
                    lighting = "cool", sfxId = "water", ambientSound = "rain", transition = "fade",
                    dialogues = listOf(line("s9_d1", rafiq.id, "ওরে বাবা! বাইরে খুব বৃষ্টি হচ্ছে, চলো ঘরে যাই!", "surprise", 2.8f, 255.0))
                ),
                CartoonScene(
                    id = "s9_2", sceneNumber = 2, title = "ঘরের ভেতর নিরাপদ", locationId = "room", moodId = "rain",
                    props = listOf("chair", "table", "plant"), castIds = listOf(rafiq.id, moyna.id),
                    charStartX = mapOf(rafiq.id to 0.34f, moyna.id to 0.68f),
                    charPoses = mapOf(rafiq.id to "sit", moyna.id to "smile"),
                    primarySpeakerId = moyna.id, primaryAction = "sit", cameraAngle = "medium",
                    lighting = "soft", sfxId = "chime", ambientSound = "rain", transition = "crossfade",
                    dialogues = listOf(line("s9_d2", moyna.id, "ঘরের ভেতর কত আরাম, জানালা দিয়ে বৃষ্টি দেখি।", "calm", 2.8f, 295.0))
                )
            )
        )

        // 10. Action/adventure story (Flagship video!)
        val s10 = CartoonProject(
            id = "story_10_action", name = "পাহাড়ি দৌড় অভিযান", title = "অ্যাকশন অ্যাডভেঞ্চার",
            concept = "পাথরের শব্দ শুনে রাজু দ্রুত দৌড়ে নিরাপদ জায়গায় ঝাঁপ দেয়।",
            defaultLocationId = "bandarban", defaultMoodId = "evening",
            characters = listOf(rafiq, baba),
            settings = ProjectSettings(aspectRatio = "16:9", visualStyle = "comic", bgmMood = "thrill", ambientVolume = 0.35f),
            scenes = listOf(
                CartoonScene(
                    id = "s10_1", sceneNumber = 1, title = "হঠাৎ শব্দ", locationId = "bandarban", moodId = "evening",
                    castIds = listOf(rafiq.id, baba.id),
                    charStartX = mapOf(rafiq.id to 0.25f, baba.id to 0.62f),
                    charEndX = mapOf(rafiq.id to 0.45f, baba.id to 0.78f),
                    charPoses = mapOf(rafiq.id to "run", baba.id to "duck"),
                    primarySpeakerId = baba.id, primaryAction = "run", cameraAngle = "action", cameraMovement = "follow",
                    lighting = "dramatic", sfxId = "explosion", ambientSound = "wind", transition = "zoom",
                    dialogues = listOf(line("s10_d1", baba.id, "সাবধান রাজু! মাথা নিচু করে দ্রুত দৌড়াও!", "scared", 2.5f, 150.0, speed = 1.08f))
                ),
                CartoonScene(
                    id = "s10_2", sceneNumber = 2, title = "সফল রক্ষা", locationId = "bandarban", moodId = "morning",
                    castIds = listOf(rafiq.id, baba.id),
                    charStartX = mapOf(rafiq.id to 0.36f, baba.id to 0.66f),
                    charPoses = mapOf(rafiq.id to "jump", baba.id to "clap"),
                    primarySpeakerId = rafiq.id, primaryAction = "jump", cameraAngle = "medium", cameraMovement = "dolly_out",
                    lighting = "golden", sfxId = "impact", ambientSound = "birds", transition = "fade",
                    dialogues = listOf(line("s10_d2", rafiq.id, "ইয়েস! আমরা নিরাপদে পার হয়ে গেলাম!", "excited", 2.5f, 265.0))
                )
            )
        )

        return listOf(
            "01_birthday_cake" to s1,
            "02_family_adventure" to s2,
            "03_school_story" to s3,
            "04_funny_animal" to s4,
            "05_emotional_friendship" to s5,
            "06_village_adventure" to s6,
            "07_city_adventure" to s7,
            "08_fantasy_world" to s8,
            "09_rainy_day" to s9,
            "10_action_adventure" to s10
        )
    }

    @Test
    fun executeAllRealArtifacts() = runTest(testDispatcher) {
        val report = JSONObject()
        val startTime = System.currentTimeMillis()
        report.put("fontLoaded", bengaliTypeface != null)
        report.put("graphicsMode", "ROBOLECTRIC_NATIVE_SKIA")

        // 1. Standalone SFX verification (ALL 19 real SFX)
        val sfxArray = JSONArray()
        for (item in Catalogs.sfxList) {
            if (item.id == "none") continue
            val samples = SynthSfxPlayer.generateSfxSamples(item.id, volume = 0.7f, sampleRate = 22050)
            val stats = computeAudioStats(samples, 22050)
            val f = File(outRoot, "sfx/${item.id}.wav")
            writePcm16Wav(f, samples, 22050)
            sfxArray.put(
                JSONObject()
                    .put("id", item.id)
                    .put("file", f.name)
                    .put("bytes", f.length())
                    .put("durationSec", stats.durationSec)
                    .put("peak", stats.peak)
                    .put("rms", stats.rms)
                    .put("clipped", stats.clippedSamples)
                    .put("nonSilent", stats.rms > 0.01f)
            )
        }
        report.put("sfxGenerated", sfxArray)

        // 2. Standalone Ambient verification (ALL 9 real ambient beds)
        val ambArray = JSONArray()
        for (item in Catalogs.ambientSounds) {
            if (item.id == "none") continue
            val samples = AudioMixRenderer.generateAmbientSamples(item.id, sampleCount = 22050 * 3, sampleRate = 22050, volume = 0.6f)
            val stats = computeAudioStats(samples, 22050)
            val f = File(outRoot, "ambients/${item.id}.wav")
            writePcm16Wav(f, samples, 22050)
            ambArray.put(
                JSONObject()
                    .put("id", item.id)
                    .put("file", f.name)
                    .put("bytes", f.length())
                    .put("durationSec", stats.durationSec)
                    .put("peak", stats.peak)
                    .put("rms", stats.rms)
                    .put("clipped", stats.clippedSamples)
                    .put("nonSilent", stats.rms > 0.005f)
            )
        }
        report.put("ambientsGenerated", ambArray)

        // 3. Execute all 10 real stories (JSON + Room save + WAV mix + Storyboard PNGs + Thumbnails + QualityCheck)
        val stories = buildTenRealStories()
        val storyResults = JSONArray()
        val videoSeqKeys = setOf("01_birthday_cake", "06_village_adventure", "09_rainy_day", "10_action_adventure")

        for ((key, proj) in stories) {
            // Save project JSON
            val json = ProjectCodec.toJson(proj)
            val jsonFile = File(outRoot, "projects/$key.json")
            jsonFile.writeText(json)
            // Verify round-trip decode
            val decoded = ProjectCodec.fromJson(json).getOrNull()

            // Save into real on-disk Room DB
            repo.saveProject(proj)
            repo.recordProjectVersion(proj, "Initial real run: $key")

            // Mix real PCM16 WAV via Golpokar's AudioMixRenderer
            val mixRes = AudioMixRenderer.mixProjectToPcm16(proj, AudioMixRenderer.DEFAULT_SAMPLE_RATE)
            val audioStats = computeAudioStats(mixRes.samples, mixRes.sampleRate)
            val wavFile = File(outRoot, "audio/$key.wav")
            writePcm16Wav(wavFile, mixRes.samples, mixRes.sampleRate)

            // Render real storyboard PNG per scene
            val sceneFramesJson = JSONArray()
            proj.scenes.forEachIndexed { idx, scene ->
                val dur = scene.effectiveDurationSec(proj.settings.secondsPerChar)
                val bmp = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                CartoonCanvasRenderer.renderFrame(
                    canvas = canvas, width = 960, height = 540,
                    project = proj, scene = scene, localTimeSec = dur * 0.42f, sceneDurationSec = dur,
                    captionOverride = true, bengaliTypeface = bengaliTypeface
                )
                val png = File(outRoot, "frames/${key}_scene${idx + 1}.png")
                saveBitmapPng(bmp, png)
                val lumVar = pixelColorVariance(bmp)
                bmp.recycle()
                sceneFramesJson.put(
                    JSONObject()
                        .put("scene", idx + 1)
                        .put("file", png.name)
                        .put("bytes", png.length())
                        .put("lumVariance", lumVar)
                )
            }

            // Render real YouTube thumbnail
            val thumbBmp = CartoonCanvasRenderer.renderYoutubeThumbnail(proj, 0, bengaliTypeface)
            val thumbFile = File(outRoot, "thumbnails/${key}_yt.png")
            saveBitmapPng(thumbBmp, thumbFile)
            thumbBmp.recycle()

            // Run real QualityCheckEngine
            val qc = QualityCheckEngine.inspectProject(proj)

            // Render full video frame sequence (12 fps, 640x360) for 4 flagship stories
            var seqFrameCount = 0
            val fps = 12
            if (key in videoSeqKeys) {
                val seqDir = File(outRoot, "video_sequences/$key").apply { deleteRecursively(); mkdirs() }
                val totalDur = proj.totalDurationSec
                val totalFrames = (totalDur * fps).toInt().coerceAtLeast(fps)
                val vW = 640
                val vH = 360
                val frameBmp = Bitmap.createBitmap(vW, vH, Bitmap.Config.ARGB_8888)
                val frameCanvas = Canvas(frameBmp)
                var sceneIdx = 0
                var sceneStart = 0f
                for (fi in 0 until totalFrames) {
                    val curSec = fi.toFloat() / fps.toFloat()
                    while (sceneIdx < proj.scenes.lastIndex) {
                        val sd = proj.scenes[sceneIdx].effectiveDurationSec(proj.settings.secondsPerChar)
                        if (curSec < sceneStart + sd) break
                        sceneStart += sd
                        sceneIdx++
                    }
                    val sc = proj.scenes[sceneIdx]
                    val sd = sc.effectiveDurationSec(proj.settings.secondsPerChar)
                    val localT = (curSec - sceneStart).coerceIn(0f, sd)
                    CartoonCanvasRenderer.renderFrame(
                        canvas = frameCanvas, width = vW, height = vH,
                        project = proj, scene = sc, localTimeSec = localT, sceneDurationSec = sd,
                        captionOverride = true, bengaliTypeface = bengaliTypeface
                    )
                    val fName = "frame_%04d.png".format(fi)
                    saveBitmapPng(frameBmp, File(seqDir, fName))
                    seqFrameCount++
                }
                frameBmp.recycle()
            }

            storyResults.put(
                JSONObject()
                    .put("key", key)
                    .put("title", proj.title)
                    .put("scenes", proj.scenes.size)
                    .put("durationSec", proj.totalDurationSec)
                    .put("jsonBytes", jsonFile.length())
                    .put("roundTripOk", decoded != null && decoded.id == proj.id && decoded.scenes.size == proj.scenes.size)
                    .put("audioFile", wavFile.name)
                    .put("audioBytes", wavFile.length())
                    .put("audioDurationSec", audioStats.durationSec)
                    .put("audioPeak", audioStats.peak)
                    .put("audioRms", audioStats.rms)
                    .put("audioClipped", audioStats.clippedSamples)
                    .put("dialogueClipsMixed", mixRes.dialogueClipsMixed)
                    .put("missingAudioClips", mixRes.missingAudioClips)
                    .put("pitchShiftedClips", mixRes.pitchShiftedClips)
                    .put("sfxMixed", mixRes.sfxCount)
                    .put("ambientMixed", mixRes.ambientCount)
                    .put("hasBgm", mixRes.hasBgm)
                    .put("audioSummaryBn", mixRes.summaryBn)
                    .put("thumbnailBytes", thumbFile.length())
                    .put("qualityExportReady", qc.isExportReady)
                    .put("qualityScore", qc.score)
                    .put("qualityBlocking", qc.blockingCount)
                    .put("qualityWarnings", qc.warningCount)
                    .put("videoSeqFrames", seqFrameCount)
                    .put("videoSeqFps", if (seqFrameCount > 0) fps else 0)
                    .put("frames", sceneFramesJson)
            )
        }
        report.put("stories", storyResults)

        // 4. Visual Proof Pairs (lip-sync speech vs silence, indoor vs outdoor rain, dance vs laugh vs stand)
        val bday = stories.first().second
        val lipsyncClipPath = bday.scenes[0].dialogues[0].audioPath
        val env = AudioWaveformEngine.getOrExtractEnvelope(lipsyncClipPath)
        val openSampleT = 0.22f // middle of first voiced syllable burst (0.04..0.44s)
        val silentSampleT = 0.60f // middle of genuine silence gap (0.48..0.70s)
        val openMouthVal = AudioWaveformEngine.resolveMouthOpennessForScene(bday.scenes[0], openSampleT, bday.scenes[0].effectiveDurationSec(0.08f))
        val silentMouthVal = AudioWaveformEngine.resolveMouthOpennessForScene(bday.scenes[0], silentSampleT, bday.scenes[0].effectiveDurationSec(0.08f))

        val lipOpenBmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val lipSilentBmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val closeScene = bday.scenes[0].copy(cameraAngle = "closeup", cameraMovement = "static", transition = "cut")
        val closeDur = closeScene.effectiveDurationSec(0.08f)
        CartoonCanvasRenderer.renderFrame(Canvas(lipOpenBmp), 640, 360, bday, closeScene, openSampleT, closeDur, false, bengaliTypeface)
        CartoonCanvasRenderer.renderFrame(Canvas(lipSilentBmp), 640, 360, bday, closeScene, silentSampleT, closeDur, false, bengaliTypeface)
        saveBitmapPng(lipOpenBmp, File(outRoot, "proofs/lipsync_open.png"))
        saveBitmapPng(lipSilentBmp, File(outRoot, "proofs/lipsync_silent.png"))
        val lipDiff = bitmapDiffRatio(lipOpenBmp, lipSilentBmp)
        lipOpenBmp.recycle()
        lipSilentBmp.recycle()

        // Action animation proof: verify stand vs dance vs laugh vs smile differ genuinely in pixels!
        val actionBaseScene = bday.scenes[1].copy(props = emptyList(), dialogues = emptyList(), cameraAngle = "medium", cameraMovement = "static", castIds = listOf(bday.characters[0].id), charStartX = mapOf(bday.characters[0].id to 0.5f))
        fun renderAction(act: String): Bitmap {
            val bmp = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
            val sc = actionBaseScene.copy(primaryAction = act, charPoses = mapOf(bday.characters[0].id to act))
            CartoonCanvasRenderer.renderFrame(Canvas(bmp), 480, 360, bday, sc, 0.5f, 3f, false, bengaliTypeface)
            saveBitmapPng(bmp, File(outRoot, "proofs/action_${act}.png"))
            return bmp
        }
        val standBmp = renderAction("stand")
        val danceBmp = renderAction("dance")
        val laughBmp = renderAction("laugh")
        val smileBmp = renderAction("smile")
        val rideBmp = renderAction("ride")
        val actionDiffs = JSONObject()
            .put("stand_vs_dance", bitmapDiffRatio(standBmp, danceBmp))
            .put("stand_vs_laugh", bitmapDiffRatio(standBmp, laughBmp))
            .put("stand_vs_smile", bitmapDiffRatio(standBmp, smileBmp))
            .put("stand_vs_ride", bitmapDiffRatio(standBmp, rideBmp))
        standBmp.recycle(); danceBmp.recycle(); laughBmp.recycle(); smileBmp.recycle(); rideBmp.recycle()

        // Indoor NO-rain vs Outdoor rain proof
        val rainyStory = stories.first { it.first == "09_rainy_day" }.second
        val rainOut = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val rainIn = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        CartoonCanvasRenderer.renderFrame(Canvas(rainOut), 640, 360, rainyStory, rainyStory.scenes[0], 1.0f, 3f, false, bengaliTypeface)
        CartoonCanvasRenderer.renderFrame(Canvas(rainIn), 640, 360, rainyStory, rainyStory.scenes[1], 1.0f, 3f, false, bengaliTypeface)
        saveBitmapPng(rainOut, File(outRoot, "proofs/rain_outdoor.png"))
        saveBitmapPng(rainIn, File(outRoot, "proofs/rain_indoor_no_rain.png"))
        rainOut.recycle(); rainIn.recycle()

        report.put(
            "proofs",
            JSONObject()
                .put("lipSyncEnvelopeLen", env?.size ?: 0)
                .put("lipSyncOpenMouthVal", openMouthVal)
                .put("lipSyncSilentMouthVal", silentMouthVal)
                .put("lipSyncFrameDiffRatio", lipDiff)
                .put("lipSyncSilenceClosed", silentMouthVal == 0f)
                .put("lipSyncSpeechOpen", openMouthVal > 0.1f)
                .put("actionPixelDiffs", actionDiffs)
        )

        // 5. Execute all 10 required natural-language commands against REAL StudioViewModel state!
        val vm = track(
            StudioViewModel(
                application = app,
                repository = repo,
                aiProvider = unavailableCloudAiProvider(),
                voiceProvider = unavailableVoiceProvider(),
                videoEngine = stubDisabledExporter()
            )
        )
        advanceUntilIdle()
        vm.openProject(bday)
        advanceUntilIdle()

        val nlCommands = listOf(
            "একটা ১ মিনিটের birthday cartoon বানাও।",
            "শেষে সবাই মিলে cake কাটবে।",
            "ছেলেটাকে হাসাও।",
            "এই scene-টা cinematic করো।",
            "এখানে বৃষ্টি দাও।",
            "মেয়েটার voice একটু নরম করো।", // Note precomposed U+09DF য়!
            "scene ৩ ছোট করো।",
            "সব dialogue natural করো।",
            "শেষে happy music দাও।",
            "এই character-টা একই রাখো।"
        )
        val cmdResults = JSONArray()
        var startedAiConfig: AiModeConfig? = null
        for (rawCmd in nlCommands) {
            val beforeProj = vm.currentProject.value
            val beforeScene = beforeProj.scenes.getOrNull(vm.selectedSceneIndex.value)
            val beforeDur3 = beforeProj.scenes.getOrNull(2)?.effectiveDurationSec(beforeProj.settings.secondsPerChar) ?: 0f
            val beforeFemale = beforeProj.characters.firstOrNull { it.gender == "female" }
            val parsed = VoiceCommandParser.parse(rawCmd)
            startedAiConfig = null
            val outcome = vm.executeVoiceCommandOutcome(
                rawText = rawCmd,
                confirmed = true,
                onStartAiStory = { cfg -> startedAiConfig = cfg }
            )
            advanceUntilIdle()
            val afterProj = vm.currentProject.value
            val afterScene = afterProj.scenes.getOrNull(vm.selectedSceneIndex.value)
            val afterDur3 = afterProj.scenes.getOrNull(2)?.effectiveDurationSec(afterProj.settings.secondsPerChar) ?: 0f
            val afterFemale = afterProj.characters.firstOrNull { it.gender == "female" }
            val stateDelta = buildString {
                if (startedAiConfig != null) append("aiBrief(len=${startedAiConfig?.storyLengthMinutes}m,type=${startedAiConfig?.storyType},style=${startedAiConfig?.visualStyle}) ")
                if (beforeProj.moralOrEnding != afterProj.moralOrEnding) append("endingUpdated ")
                if (beforeScene?.primaryAction != afterScene?.primaryAction) append("action:${beforeScene?.primaryAction}->${afterScene?.primaryAction} ")
                if (beforeScene?.lighting != afterScene?.lighting) append("lighting:${beforeScene?.lighting}->${afterScene?.lighting} ")
                if (beforeScene?.moodId != afterScene?.moodId) append("mood:${beforeScene?.moodId}->${afterScene?.moodId} ")
                if (beforeScene?.ambientSound != afterScene?.ambientSound) append("ambient:${beforeScene?.ambientSound}->${afterScene?.ambientSound} ")
                if (beforeFemale?.voiceSpeed != afterFemale?.voiceSpeed || beforeFemale?.speakingStyle != afterFemale?.speakingStyle) {
                    append("femaleVoice(speed:${beforeFemale?.voiceSpeed}->${afterFemale?.voiceSpeed},style:${afterFemale?.speakingStyle}) ")
                }
                if (abs(beforeDur3 - afterDur3) > 0.05f) append("scene3Dur:${"%.2f".format(beforeDur3)}->${"%.2f".format(afterDur3)} ")
                if (beforeProj.scenes.lastOrNull()?.bgmMood != afterProj.scenes.lastOrNull()?.bgmMood || beforeProj.settings.bgmMood != afterProj.settings.bgmMood) {
                    append("lastBgm:${afterProj.scenes.lastOrNull()?.bgmMood} ")
                }
                if (beforeProj.characters.map { it.isReusable } != afterProj.characters.map { it.isReusable }) {
                    append("charConsistencyLocked:${afterProj.characters.count { it.isReusable }} ")
                }
                if (beforeProj.scenes.flatMap { it.dialogues }.map { it.pauseAfterSec } != afterProj.scenes.flatMap { it.dialogues }.map { it.pauseAfterSec } ||
                    beforeProj.scenes.flatMap { it.dialogues }.map { it.text } != afterProj.scenes.flatMap { it.dialogues }.map { it.text }
                ) {
                    append("dialoguesPolished ")
                }
            }.trim()
            cmdResults.put(
                JSONObject()
                    .put("command", rawCmd)
                    .put("parsedIntent", parsed.getOrNull()?.let { it::class.simpleName } ?: "PARSE_FAIL")
                    .put("success", outcome.success)
                    .put("message", outcome.message)
                    .put("stateDelta", stateDelta)
            )
        }
        report.put("naturalLanguageCommands", cmdResults)

        // 6. Full Multi-Feature Stress Workflow on ON-DISK Room SQLite DB (Create → Edit → Regen → Undo → Redo → Version Restore → Reopen DB)
        val stressSteps = JSONArray()
        val stressProj = s6ProjectCopy(bday)
        vm.openProject(stressProj)
        advanceUntilIdle()
        val origScene2Loc = vm.currentProject.value.scenes[1].locationId
        val origScene2Dl = vm.currentProject.value.scenes[1].dialogues[0].text
        vm.saveCurrentProjectNow()
        vm.awaitPendingSave()

        // Scene edit + targeted BG regen (must NOT touch scene 2!)
        vm.regenerateSceneBackground(0)
        advanceUntilIdle()
        val afterBgRegenLoc1 = vm.currentProject.value.scenes[0].locationId
        val afterBgRegenLoc2 = vm.currentProject.value.scenes[1].locationId
        stressSteps.put(
            JSONObject()
                .put("step", "targeted_bg_regen")
                .put("loc1", afterBgRegenLoc1)
                .put("ok", afterBgRegenLoc1 == "sylhet" && afterBgRegenLoc2 == origScene2Loc && vm.currentProject.value.scenes[1].dialogues[0].text == origScene2Dl)
        )

        // Targeted character voice regen (must NOT touch character look!)
        val origShirt = vm.currentProject.value.characters[0].shirtColorHex
        val origVoiceType = vm.currentProject.value.characters[0].voiceType
        vm.regenerateCharacterVoice(vm.currentProject.value.characters[0].id)
        advanceUntilIdle()
        val afterVoiceType = vm.currentProject.value.characters[0].voiceType
        stressSteps.put(
            JSONObject()
                .put("step", "targeted_voice_regen")
                .put("voiceChange", "$origVoiceType->$afterVoiceType")
                .put("ok", vm.currentProject.value.characters[0].shirtColorHex == origShirt)
        )

        // Undo + Redo (2 steps: voice elder->child, then location sylhet->room; then redo both!)
        vm.undo()
        advanceUntilIdle()
        val afterUndo1Voice = vm.currentProject.value.characters[0].voiceType
        vm.undo()
        advanceUntilIdle()
        val afterUndo2Loc1 = vm.currentProject.value.scenes[0].locationId
        vm.redo()
        advanceUntilIdle()
        val afterRedo1Loc1 = vm.currentProject.value.scenes[0].locationId
        vm.redo()
        advanceUntilIdle()
        val afterRedo2Voice = vm.currentProject.value.characters[0].voiceType
        stressSteps.put(
            JSONObject()
                .put("step", "undo_redo")
                .put("afterUndo1Voice", afterUndo1Voice)
                .put("afterUndo2Loc1", afterUndo2Loc1)
                .put("afterRedo1Loc1", afterRedo1Loc1)
                .put("afterRedo2Voice", afterRedo2Voice)
                .put("ok", afterUndo1Voice == origVoiceType && afterUndo2Loc1 == "room" && afterRedo1Loc1 == "sylhet" && afterRedo2Voice == afterVoiceType)
        )

        // Explicit version snapshot & restore via real Room DB
        repo.recordProjectVersion(vm.currentProject.value, "Before restore test")
        val preVersions = repo.getProjectVersions(stressProj.id)
        vm.updateScene(0) { it.copy(locationId = "space") }
        vm.saveCurrentProjectNow()
        vm.awaitPendingSave()
        val restored = if (preVersions.isNotEmpty()) repo.restoreProjectVersion(preVersions.first().versionId).getOrNull() else null
        stressSteps.put(
            JSONObject()
                .put("step", "version_snapshot_restore")
                .put("versionsFound", preVersions.size)
                .put("restoredLoc1", restored?.scenes?.getOrNull(0)?.locationId ?: "null")
                .put("ok", restored != null && restored.scenes[0].locationId == "sylhet")
        )

        // Re-save space state so reopen verifies latest write persisted to disk
        vm.updateScene(0) { it.copy(locationId = "space") }
        vm.saveCurrentProjectNow()
        vm.awaitPendingSave()

        // Real DB close & REOPEN from disk file!
        db.close()
        val reopenedDb = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        val reopenedRepo = StudioRepository(app, reopenedDb)
        val reopenedProjects = reopenedRepo.projectsFlow.first()
        val reloadedStory = reopenedRepo.loadProject(stressProj.id)
        val reloadedVersions = reopenedRepo.getProjectVersions(stressProj.id)
        stressSteps.put(
            JSONObject()
                .put("step", "sqlite_disk_reopen")
                .put("totalProjectsPersisted", reopenedProjects.size)
                .put("reloadedFound", reloadedStory != null)
                .put("reloadedVersions", reloadedVersions.size)
                .put("reloadedLoc1", reloadedStory?.scenes?.getOrNull(0)?.locationId ?: "null")
                .put("ok", reopenedProjects.size >= 10 && reloadedStory != null && reloadedStory.scenes[0].locationId == "space")
        )
        reopenedDb.close()
        db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath).allowMainThreadQueries().build()
        report.put("stressWorkflow", stressSteps)

        // 7. Extreme Failure Injection (real QualityCheckEngine + AudioMixRenderer checks)
        val failures = JSONArray()
        val brokenProj = CartoonProject(
            id = "broken_test", name = "Broken Test",
            characters = listOf(CharacterProfile(id = "c1", name = "Test", shirtColorHex = "")),
            scenes = listOf(
                CartoonScene(
                    id = "dup1", sceneNumber = 1, durationOverrideSec = 0.1f, locationId = "",
                    castIds = listOf("missing_char"),
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = "missing_char", text = "", audioPath = "/nonexistent/audio.wav", audioDurationSec = 2f)
                    )
                ),
                CartoonScene(
                    id = "dup1", sceneNumber = 2, durationOverrideSec = 2f, locationId = "village",
                    castIds = listOf("c1"),
                    dialogues = listOf(
                        DialogueLine(id = "d2", speakerId = "c1", text = "Hello", audioPath = "/nonexistent/missing.wav", audioDurationSec = 5f)
                    )
                )
            )
        )
        val brokenQc = QualityCheckEngine.inspectProject(brokenProj, lastRenderError = "Simulated encoder crash")
        val detectedCodes = brokenQc.checks.filter { it.severity != com.example.engine.QualitySeverity.PASS }.map { it.id }.toSet()
        for (expected in listOf("MISSING_CHARACTER", "INVALID_DURATION", "MISSING_DIALOGUE", "MISSING_AUDIO", "AUDIO_VIDEO_MISMATCH", "DUPLICATE_SCENE", "MISSING_BACKGROUND", "RENDERING_FAILURE")) {
            failures.put(JSONObject().put("check", expected).put("detected", expected in detectedCodes))
        }
        val emptyFile = File(outRoot, "proofs/empty_fake.mp4").apply { writeBytes(ByteArray(0)) }
        val badHeaderFile = File(outRoot, "proofs/corrupt_fake.mp4").apply { writeBytes("NOT_AN_MP4_FILE_JUST_GARBAGE".toByteArray()) }
        val emptyQc = QualityCheckEngine.inspectExportedFile(bday, emptyFile, expectMp4 = true)
        val corruptQc = QualityCheckEngine.inspectExportedFile(bday, badHeaderFile, expectMp4 = true)
        failures.put(JSONObject().put("check", "EMPTY_EXPORT").put("detected", emptyQc.checks.any { it.id == "EMPTY_EXPORT" && it.severity != com.example.engine.QualitySeverity.PASS }))
        failures.put(JSONObject().put("check", "INVALID_FILE").put("detected", corruptQc.checks.any { it.id == "INVALID_FILE" && it.severity != com.example.engine.QualitySeverity.PASS }))
        emptyFile.delete()
        badHeaderFile.delete()

        // Malformed WAV mix resilience (must NOT crash, must report missingAudioClips >= 1)
        val badWav = File(app.filesDir, "real_exec_clips/corrupt.wav").apply { writeBytes("GARBAGE_NOT_WAV_1234567890_1234567890_1234567890_12345".toByteArray()) }
        val badMixProj = bday.copy(
            scenes = listOf(
                bday.scenes[0].copy(
                    dialogues = listOf(DialogueLine(id = "bad", speakerId = bday.characters[0].id, text = "Test", audioPath = badWav.absolutePath, audioDurationSec = 1.5f))
                )
            )
        )
        val badMixRes = AudioMixRenderer.mixProjectToPcm16(badMixProj)
        failures.put(JSONObject().put("check", "CORRUPTED_WAV_SAFE_FALLBACK").put("detected", badMixRes.missingAudioClips >= 1 && badMixRes.samples.isNotEmpty()))
        report.put("failureInjection", failures)

        // 8. Check live NaturalStoryPromptParser on Bengali brief
        val brief = NaturalStoryPromptParser.parse("একটা ১ মিনিটের birthday cartoon বানাও। শেষে সবাই মিলে cake কাটবে।")
        report.put(
            "promptParserCheck",
            JSONObject()
                .put("lengthMin", brief.config.storyLengthMinutes)
                .put("storyType", brief.config.storyType)
                .put("visualStyle", brief.config.visualStyle)
                .put("ending", brief.config.storyEnding)
                .put("hints", JSONArray(brief.detectedHintsBn))
        )

        report.put("elapsedMs", System.currentTimeMillis() - startTime)
        val reportFile = File(outRoot, "execution_report.json")
        reportFile.writeText(report.toString(2))
        println("GOLPOKAR_REAL_EXEC_DONE: ${reportFile.absolutePath} (${reportFile.length()} bytes)")
    }

    private fun s6ProjectCopy(base: CartoonProject): CartoonProject =
        base.copy(id = "stress_persist_proj", name = "Stress Workflow Project")
}
