package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.ChunkedAudioMixer
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.VoiceProfileResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates and audits 100% ORIGINAL cinematic fantasy/sci-fi/creature capability tests
 * inspired purely by visual/cinematic craft (never copying reference characters, frames, or plots):
 *  - TEST A: Sky Guardian vs Winged/Horned Sky Creature (~24s)
 *  - TEST B: Mountain Colossus Transformation & Crimson Eruption (~24s)
 *  - Full Original 3-Minute Cinematic Drama: "আকাশ-রক্ষী ও মেঘ-দানব" (18 scenes x 10s = 180.0s)
 *  - Pseudo-3D comparison frame via Scene3DRenderer
 *  - Auto Mode & Manual Mode Production Format round-trip verification
 *  - Hard Character ID == Speaker ID == Voice ID export block verification
 *
 * Honesty note:
 * - Frames are rendered by Golpokar's REAL Skia `CartoonCanvasRenderer` (+ bundled Bengali font).
 * - Audio is mixed by Golpokar's REAL `ChunkedAudioMixer` with ambient beds, BGM ducking, and SFX.
 * - Dialogue WAVs are pitch/formant-differentiated syllabic cadence test cues (NOT human Bangla TTS).
 * - MP4 encoding uses host `ffmpeg` (`libx264` + `aac`), NOT Android hardware `MediaCodec`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GolpokarReferenceCapabilityTest {

    private val sampleRate = AudioMixRenderer.DEFAULT_SAMPLE_RATE // 22050 Hz

    private data class CueSpec(val f0Hz: Double, val f1Hz: Double, val f2Hz: Double, val gain: Double)

    private val castSpecs = mapOf(
        "ch_akash" to CueSpec(132.0, 520.0, 1450.0, 0.72),
        "ch_tara" to CueSpec(228.0, 680.0, 2100.0, 0.70),
        "ch_robot" to CueSpec(156.0, 420.0, 1180.0, 0.68),
        "ch_guardian" to CueSpec(108.0, 460.0, 1320.0, 0.76),
        "ch_colossus" to CueSpec(78.0, 310.0, 860.0, 0.80)
    )

    private fun buildCast(): List<CharacterProfile> {
        val raw = listOf(
            CharacterProfile(
                id = "ch_akash", name = "আকাশ", age = 24, gender = "male", species = "human",
                personality = "সাহসী ও দ্রুত সিদ্ধান্ত নিতে পারে", hairStyle = "short", hairColorHex = "#1A1A24",
                skinColorHex = "#D49B6A", outfitType = "casual", shirtColorHex = "#1D4ED8", pantsColorHex = "#1E293B",
                voiceType = "male", voicePitch = 0.96f, voiceSpeed = 1.02f, speakingStyle = "উদ্যমী ও স্পষ্ট",
                description = "তরুণ নক্ষত্র-পর্যবেক্ষক ও প্রধান নায়ক"
            ),
            CharacterProfile(
                id = "ch_tara", name = "তারা", age = 23, gender = "female", species = "human",
                personality = "বুদ্ধিমতী ও সহানুভূতিশীল বিজ্ঞানী", hairStyle = "long", hairColorHex = "#241B1D",
                skinColorHex = "#E0AC82", outfitType = "suit", shirtColorHex = "#0D9488", pantsColorHex = "#1E293B",
                accessories = listOf("glasses"), handItem = "book",
                voiceType = "female", voicePitch = 1.15f, voiceSpeed = 1.00f, speakingStyle = "শান্ত ও বুদ্ধিদীপ্ত",
                description = "তরুণ বিজ্ঞানী ও তরঙ্গ বিশেষজ্ঞ"
            ),
            CharacterProfile(
                id = "ch_robot", name = "ইস্পাত-৭", age = 32, gender = "male", species = "robot",
                personality = "বিশ্বস্ত ও যুক্তিবাদী রোবট সহকারী", hairStyle = "bald", hairColorHex = "#38BDF8",
                skinColorHex = "#CBD5E1", outfitType = "suit", shirtColorHex = "#3B82F6", pantsColorHex = "#0F172A",
                voiceType = "male", voicePitch = 0.89f, voiceSpeed = 0.98f, speakingStyle = "যান্ত্রিক ও স্থির",
                description = "আকাশ-রক্ষী দলের সাঁজোয়া রোবট সহকারী"
            ),
            CharacterProfile(
                id = "ch_guardian", name = "বজ্র-রক্ষী", age = 38, gender = "male", species = "humanoid",
                personality = "গম্ভীর, রক্ষাকর্তা ও বীরোচিত", hairStyle = "bald", hairColorHex = "#38BDF8",
                skinColorHex = "#E2E8F0", outfitType = "suit", shirtColorHex = "#CBD5E1", pantsColorHex = "#1D4ED8",
                voiceType = "dramatic", voicePitch = 0.84f, voiceSpeed = 0.94f, speakingStyle = "গম্ভীর ও নাটকীয়",
                description = "মেঘমন্ডলের রূপালী সাঁজোয়া রক্ষী"
            ),
            CharacterProfile(
                id = "ch_colossus", name = "মেঘ-দানব", age = 64, gender = "male", species = "creature",
                personality = "প্রাচীন, শক্তিশালী ও রাগী কিন্তু ন্যায়পরায়ণ", hairStyle = "bald", hairColorHex = "#FF6B4A",
                skinColorHex = "#334155", outfitType = "casual", shirtColorHex = "#2A303E", pantsColorHex = "#475569",
                voiceType = "elder", voicePitch = 0.72f, voiceSpeed = 0.86f, speakingStyle = "ভারী গর্জনময়",
                description = "পাহাড় ও মেঘের প্রাচীন শিংওয়ালা বিশাল দানব"
            )
        )
        val used = mutableSetOf<String>()
        return raw.map { c ->
            val vId = VoiceProfileResolver.resolveUniqueVoiceId(c, used)
            used.add(vId)
            c.copy(voiceId = vId)
        }
    }

    @Test
    fun verifyProductionFormatsAndHardExportLockAndRenderOriginals() {
        val outDir = File("../reference_capability_test").canonicalFile
        val clipDir = File(outDir, "audio_clips").apply { mkdirs() }
        val keyframeDir = File(outDir, "keyframes").apply { mkdirs() }

        val bnFontFile = File("src/main/res/font/noto_sans_bengali.ttf").canonicalFile
        val bnTypeface = if (bnFontFile.exists()) Typeface.createFromFile(bnFontFile) else Typeface.DEFAULT

        // 1. Verify Production Format Auto Mode parsing & Manual Mode round-trip
        val promptBrief = NaturalStoryPromptParser.parse(
            "একটা cinematic fantasy cartoon বানাও যেখানে একটি বিশাল creature আকাশ থেকে নেমে আসবে, একজন hero তাকে দেখতে পাবে, তারপর dramatic action হবে।"
        )
        assertEquals("cinematic_action", promptBrief.config.productionFormat)
        assertTrue(promptBrief.isFullStoryBrief)

        assertEquals("robotic", NaturalStoryPromptParser.parse("একটা রোবটিক গল্প বানাও।").config.productionFormat)
        assertEquals("serial", NaturalStoryPromptParser.parse("একটা ধারাবাহিক নাটক বানাও।").config.productionFormat)
        assertEquals("drama", NaturalStoryPromptParser.parse("একটা বাংলা নাটক বানাও।").config.productionFormat)
        assertEquals("normal", NaturalStoryPromptParser.parse("একটা সাধারণ গল্প বানাও।").config.productionFormat)
        assertTrue(Catalogs.productionFormats.size >= 10)

        val cast = buildCast()
        val voiceById = cast.associate { it.id to it.voiceId }

        fun makeLine(id: String, speakerId: String, text: String, emotion: String, ctx: String, desiredSec: Float, scTag: String): DialogueLine {
            val ch = cast.first { it.id == speakerId }
            val spec = castSpecs.getValue(speakerId)
            val rawDur = desiredSec * ch.voiceSpeed
            val wavFile = File(clipDir, "${scTag}_${id}_${speakerId}.wav")
            writeCadenceCueWav(
                outFile = wavFile,
                text = text,
                durationSec = rawDur,
                sampleRate = sampleRate,
                f0Hz = spec.f0Hz / ch.voicePitch.toDouble(),
                f1Hz = spec.f1Hz / ch.voicePitch.toDouble(),
                f2Hz = spec.f2Hz / ch.voicePitch.toDouble(),
                gain = spec.gain
            )
            return DialogueLine(
                id = id, speakerId = speakerId, text = text, emotion = emotion,
                voiceType = ch.voiceType, voiceId = voiceById.getValue(speakerId),
                pitch = ch.voicePitch, speed = ch.voiceSpeed,
                pauseAfterSec = 0.25f, volume = 1f,
                audioPath = wavFile.canonicalPath, audioDurationSec = rawDur,
                deliveryContext = ctx
            )
        }

        // 2. Verify HARD EXPORT LOCK catches broken Character↔Speaker↔Voice integrity
        val cleanTestLine = makeLine("dl_chk", "ch_akash", "সব ঠিক আছে।", "normal", "outdoor", 2.0f, "lockchk")
        val validMini = ProjectCodec.normalize(
            CartoonProject(
                id = "proj_lock_ok", name = "লক টেস্ট", title = "লক টেস্ট",
                characters = cast.take(2),
                scenes = listOf(
                    CartoonScene(
                        id = "sc_lock_1", sceneNumber = 1, title = "যাচাই", durationOverrideSec = 4f,
                        locationId = "observatory", moodId = "night", castIds = listOf("ch_akash", "ch_tara"),
                        primarySpeakerId = "ch_akash", dialogues = listOf(cleanTestLine)
                    )
                ),
                settings = ProjectSettings(aspectRatio = "16:9", productionFormat = "robotic")
            )
        )
        assertTrue("Clean project must pass hard export lock", Mp4VideoExporter.validateCharacterVoiceLock(validMini).isSuccess)
        val roundTripped = ProjectCodec.fromJson(ProjectCodec.toJson(validMini)).getOrThrow()
        assertEquals("robotic", roundTripped.settings.productionFormat)

        val brokenVoiceProject = validMini.copy(
            scenes = validMini.scenes.map { sc ->
                sc.copy(dialogues = sc.dialogues.map { it.copy(voiceId = voiceById.getValue("ch_tara")) })
            }
        )
        val brokenLockRes = Mp4VideoExporter.validateCharacterVoiceLock(brokenVoiceProject)
        assertFalse("Mismatched voiceId MUST block export!", brokenLockRes.isSuccess)
        assertTrue(brokenLockRes.exceptionOrNull()?.message.orEmpty().contains("VOICE_ID_MISMATCH"))

        val duplicateVoiceProject = validMini.copy(
            characters = validMini.characters.map { it.copy(voiceId = "shared_dup_voice") }
        )
        assertFalse("Duplicate voiceId MUST block export!", Mp4VideoExporter.validateCharacterVoiceLock(duplicateVoiceProject).isSuccess)

        val orphanSpeakerProject = validMini.copy(
            scenes = validMini.scenes.map { sc ->
                sc.copy(dialogues = sc.dialogues.map { it.copy(speakerId = "ch_ghost_deleted") })
            }
        )
        assertFalse("Orphan speaker MUST block export!", Mp4VideoExporter.validateCharacterVoiceLock(orphanSpeakerProject).isSuccess)

        // 3. Build TEST A (Original Sky Guardian Action — 3 scenes x 8s = 24.0s)
        val testAProject = ProjectCodec.normalize(
            CartoonProject(
                id = "proj_test_a", name = "আকাশ-রক্ষী পরীক্ষা A", title = "আকাশ-রক্ষীর অবতরণ (Test A)",
                concept = "রাতের মেঘে পোর্টাল খুলে নামছে বিশাল প্রাচীন দানব, আর আকাশ-রক্ষী শিল্ড তুলে রক্ষা করছে পাহাড়ি নদী।",
                characters = listOf(cast[0], cast[3], cast[4]),
                scenes = listOf(
                    CartoonScene(
                        id = "ta_1", sceneNumber = 1, title = "আকাশে ঘূর্ণি", durationOverrideSec = 8f,
                        locationId = "bandarban", moodId = "evening", lighting = "dramatic",
                        props = listOf("portal_vortex", "smoke_plume"),
                        castIds = listOf("ch_colossus", "ch_akash"),
                        charStartX = mapOf("ch_colossus" to 0.30f, "ch_akash" to 0.78f),
                        charEndX = mapOf("ch_colossus" to 0.33f, "ch_akash" to 0.75f),
                        charPoses = mapOf("ch_colossus" to "stand", "ch_akash" to "surprise"),
                        primarySpeakerId = "ch_akash", primaryAction = "surprise",
                        cameraAngle = "low_angle", cameraMovement = "zoom_in", transition = "fade",
                        sfxId = "whoosh", bgmMood = "thrill", ambientSound = "wind",
                        dialogues = listOf(
                            makeLine("ta1_d1", "ch_akash", "উপরের মেঘের ভেতর ওটা কী খুলে গেল!", "surprise", "outdoor", 3.2f, "ta1"),
                            makeLine("ta1_d2", "ch_colossus", "বহু যুগ পর আকাশের দ্বার খুলেছে।", "serious", "outdoor", 3.3f, "ta1")
                        )
                    ),
                    CartoonScene(
                        id = "ta_2", sceneNumber = 2, title = "শিল্ড প্রতিরোধ", durationOverrideSec = 8f,
                        locationId = "river", moodId = "evening", lighting = "dramatic",
                        props = listOf("energy_shield", "lightning"),
                        castIds = listOf("ch_colossus", "ch_guardian"),
                        charStartX = mapOf("ch_colossus" to 0.25f, "ch_guardian" to 0.70f),
                        charEndX = mapOf("ch_colossus" to 0.27f, "ch_guardian" to 0.68f),
                        charPoses = mapOf("ch_colossus" to "angry", "ch_guardian" to "point"),
                        primarySpeakerId = "ch_guardian", primaryAction = "point",
                        cameraAngle = "aerial", cameraMovement = "pan_right", transition = "crossfade",
                        sfxId = "zap", bgmMood = "thrill", ambientSound = "river",
                        dialogues = listOf(
                            makeLine("ta2_d1", "ch_guardian", "নদীর মানুষদের ক্ষতি হতে দেব না!", "angry", "outdoor", 3.2f, "ta2"),
                            makeLine("ta2_d2", "ch_colossus", "তবে আমার শক্তির পরীক্ষা নাও।", "angry", "outdoor", 3.2f, "ta2")
                        )
                    ),
                    CartoonScene(
                        id = "ta_3", sceneNumber = 3, title = "আলো ও শকওয়েভ", durationOverrideSec = 8f,
                        locationId = "bandarban", moodId = "night", lighting = "dramatic",
                        props = listOf("energy_beam", "shockwave", "smoke_plume"),
                        castIds = listOf("ch_colossus", "ch_guardian"),
                        charStartX = mapOf("ch_colossus" to 0.25f, "ch_guardian" to 0.78f),
                        charEndX = mapOf("ch_colossus" to 0.24f, "ch_guardian" to 0.76f),
                        charPoses = mapOf("ch_colossus" to "react", "ch_guardian" to "action"),
                        primarySpeakerId = "ch_guardian", primaryAction = "point",
                        cameraAngle = "action", cameraMovement = "dolly_out", transition = "zoom",
                        sfxId = "impact", bgmMood = "thrill", ambientSound = "wind",
                        dialogues = listOf(
                            makeLine("ta3_d1", "ch_guardian", "এই আলোয় পাহাড় শান্ত হবে।", "excited", "outdoor", 3.2f, "ta3"),
                            makeLine("ta3_d2", "ch_colossus", "এত শান্ত শক্তি আমি আগে দেখিনি।", "surprise", "outdoor", 3.2f, "ta3")
                        )
                    )
                ),
                settings = ProjectSettings(
                    aspectRatio = "16:9", visualStyle = "cartoon2d", productionFormat = "cinematic_action",
                    bgmMood = "thrill", bgmVolume = 0.26f, ambientVolume = 0.25f, duckBgmOnSpeech = true,
                    captionOn = true, captionY = 550f, captionSize = 20f
                ),
                sourceMode = "ai"
            )
        ).let { StoryPlanBuilder.lockProject(it) }

        // 4. Build TEST B (Mountain Colossus Crimson Eruption — 3 scenes x 8s = 24.0s)
        val testBProject = ProjectCodec.normalize(
            CartoonProject(
                id = "proj_test_b", name = "পাহাড়ি দানব পরীক্ষা B", title = "কুয়াশার দানব ও লাল শক্তি (Test B)",
                concept = "কুয়াশাচ্ছন্ন পাহাড়ি বনে বিশাল দানবের জেগে ওঠা ও লাল শক্তির উদ্‌গিরণ।",
                characters = listOf(cast[0], cast[2], cast[4]),
                scenes = listOf(
                    CartoonScene(
                        id = "tb_1", sceneNumber = 1, title = "কুয়াশার বনে জাগরণ", durationOverrideSec = 8f,
                        locationId = "sundarban", moodId = "fog", lighting = "cool",
                        props = listOf("smoke_plume"),
                        castIds = listOf("ch_colossus", "ch_akash", "ch_robot"),
                        charStartX = mapOf("ch_colossus" to 0.26f, "ch_akash" to 0.68f, "ch_robot" to 0.84f),
                        charPoses = mapOf("ch_colossus" to "stand", "ch_akash" to "look", "ch_robot" to "point"),
                        primarySpeakerId = "ch_robot", primaryAction = "point",
                        cameraAngle = "low_angle", cameraMovement = "tracking", transition = "fade",
                        sfxId = "footsteps", bgmMood = "thrill", ambientSound = "forest",
                        dialogues = listOf(
                            makeLine("tb1_d1", "ch_robot", "সতর্কতা: সামনে বিশাল শক্তি জেগে উঠেছে।", "serious", "outdoor", 3.3f, "tb1"),
                            makeLine("tb1_d2", "ch_akash", "কুয়াশা সরছে—ওটা পাহাড়ের মতো বড়!", "scared", "outdoor", 3.2f, "tb1")
                        )
                    ),
                    CartoonScene(
                        id = "tb_2", sceneNumber = 2, title = "লাল শক্তির উদ্‌গিরণ", durationOverrideSec = 8f,
                        locationId = "bandarban", moodId = "night", lighting = "dramatic",
                        props = listOf("red_eruption", "smoke_plume", "lightning"),
                        castIds = listOf("ch_colossus", "ch_akash"),
                        charStartX = mapOf("ch_colossus" to 0.34f, "ch_akash" to 0.78f),
                        charPoses = mapOf("ch_colossus" to "angry", "ch_akash" to "duck"),
                        primarySpeakerId = "ch_colossus", primaryAction = "angry",
                        cameraAngle = "low_angle", cameraMovement = "dolly_in", transition = "zoom",
                        sfxId = "explosion", bgmMood = "thrill", ambientSound = "wind",
                        dialogues = listOf(
                            makeLine("tb2_d1", "ch_colossus", "আমার শান্ত বনে কে এসেছে!", "angry", "outdoor", 3.1f, "tb2"),
                            makeLine("tb2_d2", "ch_akash", "পিছিয়ে যাও, লাল আলো আকাশে উঠছে!", "scared", "outdoor", 3.3f, "tb2")
                        )
                    ),
                    CartoonScene(
                        id = "tb_3", sceneNumber = 3, title = "শকওয়েভ ও প্রতিক্রিয়া", durationOverrideSec = 8f,
                        locationId = "bandarban", moodId = "evening", lighting = "dramatic",
                        props = listOf("shockwave", "smoke_plume"),
                        castIds = listOf("ch_colossus", "ch_akash", "ch_robot"),
                        charStartX = mapOf("ch_colossus" to 0.25f, "ch_akash" to 0.64f, "ch_robot" to 0.84f),
                        charPoses = mapOf("ch_colossus" to "stand", "ch_akash" to "react", "ch_robot" to "wave"),
                        primarySpeakerId = "ch_akash", primaryAction = "react",
                        cameraAngle = "high_angle", cameraMovement = "zoom_out", transition = "crossfade",
                        sfxId = "boom", bgmMood = "calm", ambientSound = "wind",
                        dialogues = listOf(
                            makeLine("tb3_d1", "ch_akash", "আমরা যুদ্ধ চাই না, আমরা রক্ষা করতে এসেছি।", "emotional", "outdoor", 3.3f, "tb3"),
                            makeLine("tb3_d2", "ch_robot", "শক্তির চাপ ধীরে ধীরে কমছে।", "calm", "outdoor", 3.1f, "tb3")
                        )
                    )
                ),
                settings = ProjectSettings(
                    aspectRatio = "16:9", visualStyle = "cartoon2d", productionFormat = "fantasy_adventure",
                    bgmMood = "thrill", bgmVolume = 0.26f, ambientVolume = 0.26f, duckBgmOnSpeech = true,
                    captionOn = true, captionY = 550f, captionSize = 20f
                ),
                sourceMode = "ai"
            )
        ).let { StoryPlanBuilder.lockProject(it) }

        // 5. Build Full Original 3-Minute Cinematic Drama (18 scenes x 10s = 180.0s)
        val dramaScenes = listOf(
            // Act 1: Setup & Discovery (Scenes 1–4)
            Triple("মানমন্দিরে সংকেত", "observatory", "night") to Triple(listOf("ch_akash", "ch_tara"), "establishing", listOf("telescope")),
            Triple("আকাশে অদ্ভুত ঘূর্ণি", "rooftop", "night") to Triple(listOf("ch_akash", "ch_tara"), "low_angle", listOf("portal_vortex")),
            Triple("ইস্পাত-৭ সক্রিয়", "lab", "noon") to Triple(listOf("ch_tara", "ch_robot"), "medium", emptyList()),
            Triple("পাহাড়ের পথে যাত্রা", "bandarban", "morning") to Triple(listOf("ch_akash", "ch_robot", "ch_tara"), "aerial", listOf("compass")),
            // Act 2: Rising Mystery & Creature Reveal (Scenes 5–9)
            Triple("কুয়াশায় প্রথম দেখা", "sundarban", "fog") to Triple(listOf("ch_colossus", "ch_akash"), "low_angle", listOf("smoke_plume")),
            Triple("নদীর তীরে সতর্কতা", "river", "evening") to Triple(listOf("ch_tara", "ch_akash"), "wide", listOf("boat")),
            Triple("বিশাল গর্জন", "bandarban", "evening") to Triple(listOf("ch_colossus", "ch_robot"), "low_angle", listOf("smoke_plume", "lightning")),
            Triple("রক্ষীদের সিদ্ধান্ত", "village", "evening") to Triple(listOf("ch_akash", "ch_tara", "ch_robot"), "medium", listOf("lantern")),
            Triple("আকাশ চিরে আলো", "bandarban", "night") to Triple(listOf("ch_colossus", "ch_guardian"), "high_angle", listOf("portal_vortex", "lightning")),
            // Act 3: Climax Action & Transformation (Scenes 10–14)
            Triple("বজ্র-রক্ষীর অবতরণ", "bandarban", "night") to Triple(listOf("ch_guardian", "ch_akash"), "low_angle", listOf("portal_vortex")),
            Triple("হেক্সাগন শিল্ড", "river", "night") to Triple(listOf("ch_colossus", "ch_guardian"), "action", listOf("energy_shield", "lightning")),
            Triple("লাল শক্তির উদ্‌গিরণ", "bandarban", "night") to Triple(listOf("ch_colossus", "ch_guardian", "ch_akash"), "low_angle", listOf("red_eruption", "smoke_plume")),
            Triple("শকওয়েভ সংঘর্ষ", "bandarban", "night") to Triple(listOf("ch_colossus", "ch_guardian"), "aerial", listOf("shockwave", "smoke_plume")),
            Triple("তারার সমাধান", "observatory", "night") to Triple(listOf("ch_tara", "ch_robot"), "closeup", listOf("book_magic")),
            // Act 4: Resolution & Warm Ending (Scenes 15–18)
            Triple("সুরেলা এনার্জি বিম", "bandarban", "evening") to Triple(listOf("ch_guardian", "ch_robot", "ch_colossus"), "action", listOf("energy_beam", "energy_shield")),
            Triple("ভুল বোঝাবুঝির অবসান", "bandarban", "morning") to Triple(listOf("ch_colossus", "ch_guardian", "ch_akash"), "medium", listOf("smoke_plume")),
            Triple("মেঘ-দানবের বিদায়", "sundarban", "morning") to Triple(listOf("ch_colossus", "ch_akash", "ch_tara"), "high_angle", emptyList()),
            Triple("নতুন সকালের অঙ্গীকার", "river", "morning") to Triple(listOf("ch_akash", "ch_tara", "ch_robot", "ch_guardian"), "wide", listOf("boat"))
        )

        val dramaLines = listOf(
            Triple("ch_tara", "আকাশ, টেলিস্কোপে দেখো—পাহাড়ের ওপর অদ্ভুত আলো কাঁপছে!", "surprise") to Triple("ch_akash", "এটা সাধারণ মেঘ নয়, চলো এখনই ছাদে যাই।", "excited"),
            Triple("ch_akash", "আকাশের ঠিক মাঝখানে একটা ঘূর্ণি খুলে যাচ্ছে!", "scared") to Triple("ch_tara", "সব সংকেত বান্দরবানের পাহাড়ের দিকে যাচ্ছে।", "serious"),
            Triple("ch_tara", "ইস্পাত-৭, সুরক্ষা বর্ম আর সেন্সর চালু করো।", "serious") to Triple("ch_robot", "নির্দেশ গৃহীত। সব শক্তি প্রস্তুত।", "calm"),
            Triple("ch_akash", "ভোরের আগেই আমাদের পাহাড়ের কাছে পৌঁছাতে হবে।", "excited") to Triple("ch_robot", "দূরত্ব কমছে, মেঘের ঘনত্ব বাড়ছে।", "serious"),
            Triple("ch_colossus", "আমার ঘুম ভেঙেছে, কে এই পাহাড়ের শান্তি নষ্ট করছে?", "angry") to Triple("ch_akash", "ওই যে—কুয়াশার আড়ালে বিশাল মেঘ-দানব!", "surprise"),
            Triple("ch_tara", "নদীর মানুষদের নিরাপদ স্থানে যেতে খবর দাও।", "scared") to Triple("ch_akash", "আমি ওদের সাবধান করে ফিরে আসছি।", "serious"),
            Triple("ch_robot", "সতর্কতা! দানবের চারপাশে বজ্রপাত বাড়ছে।", "serious") to Triple("ch_colossus", "তোমরা সবাই আমার পথ থেকে সরে যাও!", "angry"),
            Triple("ch_akash", "আমাদের লড়াই নয়, ওর রাগের কারণ বুঝতে হবে।", "emotional") to Triple("ch_tara", "তরঙ্গের কম্পনে বোঝা যাচ্ছে ও খুব ভয়ে আছে।", "calm"),
            Triple("ch_colossus", "আকাশের দ্বার থেকে কেউ নেমে আসছে!", "surprise") to Triple("ch_guardian", "শান্ত হও প্রাচীন বন্ধু, আমি শত্রু নই।", "serious"),
            Triple("ch_akash", "আপনি কে? আকাশ থেকে কীভাবে নেমে এলেন?", "surprise") to Triple("ch_guardian", "আমি বজ্র-রক্ষী। মেঘের ভারসাম্য রক্ষা করতে এসেছি।", "calm"),
            Triple("ch_colossus", "বিশ্বাস করি না—আমার শক্তির জবাব দাও!", "angry") to Triple("ch_guardian", "হেক্সাগন শিল্ড সক্রিয়! সবার নিরাপত্তা নিশ্চিত।", "serious"),
            Triple("ch_colossus", "এই লাল শক্তির ঢেউ থামানো যাবে না!", "angry") to Triple("ch_akash", "চারদিক লাল হয়ে গেছে—বজ্র-রক্ষী, সাবধান!", "scared"),
            Triple("ch_guardian", "শকওয়েভ ছড়িয়ে পড়ছে, শক্ত হয়ে দাঁড়াও!", "serious") to Triple("ch_colossus", "আমার শক্তি ফুরিয়ে আসছে...", "sad"),
            Triple("ch_tara", "আমি সঠিক তরঙ্গ খুঁজে পেয়েছি! ইস্পাত-৭, সিগন্যাল পাঠাও।", "excited") to Triple("ch_robot", "শান্তি-তরঙ্গ প্রস্তুত। এনার্জি বিমে যুক্ত হচ্ছে।", "calm"),
            Triple("ch_guardian", "এই আলোক-রশ্মি ঘূর্ণিকে শান্ত করবে।", "excited") to Triple("ch_robot", "পোর্টালের চাপ এখন নিয়ন্ত্রণে।", "happy"),
            Triple("ch_colossus", "আমি ভেবেছিলাম তোমরা আমার বন ধ্বংস করতে এসেছো।", "emotional") to Triple("ch_akash", "না, আমরা সবাই মিলে এই পৃথিবীকে রক্ষা করব।", "happy"),
            Triple("ch_colossus", "তবে আমি আবার কুয়াশার গভীরে শান্ত হয়ে ফিরে যাচ্ছি।", "calm") to Triple("ch_tara", "বিদায় বন্ধু, প্রয়োজনে আমরা আবার দেখা করব।", "happy"),
            Triple("ch_guardian", "আকাশ আর পাহাড় আজ আবার নিরাপদ।", "happy") to Triple("ch_akash", "ভয় নয়, বোঝাপড়াই আসল শক্তি।", "happy")
        )

        val builtDramaScenes = dramaScenes.mapIndexed { idx, (meta, visual) ->
            val (title, loc, mood) = meta
            val (scCast, angle, props) = visual
            val (d1, d2) = dramaLines[idx]
            val scNum = idx + 1
            val sfx = when (scNum) {
                2, 9 -> "whoosh"
                7, 11 -> "zap"
                12 -> "explosion"
                13 -> "impact"
                15 -> "magic"
                18 -> "chime"
                else -> "none"
            }
            val ambient = when (loc) {
                "river" -> "river"
                "sundarban" -> "forest"
                "observatory", "rooftop", "bandarban" -> "wind"
                "lab" -> "room"
                else -> "birds"
            }
            val bgm = when {
                scNum in 1..4 -> "calm"
                scNum in 5..14 -> "thrill"
                else -> "folk"
            }
            val act = when (scNum) {
                5, 10 -> "surprise"
                7, 12 -> "angry"
                11, 15 -> "point"
                13 -> "react"
                18 -> "wave"
                else -> "talk"
            }
            val lighting = when {
                scNum in listOf(2, 7, 9, 10, 11, 12, 13) -> "dramatic"
                scNum in listOf(1, 14) -> "night_glow"
                scNum in listOf(16, 17, 18) -> "golden"
                else -> "natural"
            }
            CartoonScene(
                id = "dr_%02d".format(scNum),
                sceneNumber = scNum,
                title = title,
                durationOverrideSec = 10f,
                locationId = loc,
                moodId = mood,
                lighting = lighting,
                props = props,
                castIds = scCast,
                charStartX = when (scNum) {
                    15 -> mapOf("ch_robot" to 0.14f, "ch_guardian" to 0.30f, "ch_colossus" to 0.80f)
                    12 -> mapOf("ch_colossus" to 0.28f, "ch_guardian" to 0.62f, "ch_akash" to 0.84f)
                    else -> emptyMap()
                },
                primarySpeakerId = d1.first,
                primaryAction = act,
                cameraAngle = angle,
                cameraMovement = listOf("dolly_in", "pan_right", "tracking", "zoom_out", "orbit")[idx % 5],
                transition = if (idx == 0) "fade" else if (scNum in listOf(10, 12, 15)) "zoom" else "crossfade",
                sfxId = sfx,
                bgmMood = bgm,
                ambientSound = ambient,
                dialogues = listOf(
                    makeLine("dr${scNum}_1", d1.first, d1.second, d1.third, if (loc == "lab") "indoor" else "outdoor", 4.1f, "dr%02d".format(scNum)),
                    makeLine("dr${scNum}_2", d2.first, d2.second, d2.third, if (loc == "lab") "indoor" else "outdoor", 4.1f, "dr%02d".format(scNum))
                )
            )
        }

        val drama3Min = ProjectCodec.normalize(
            CartoonProject(
                id = "proj_3min_sky_guardian",
                name = "আকাশ-রক্ষী ও মেঘ-দানব",
                title = "আকাশ-রক্ষী ও মেঘ-দানব",
                concept = "একটি ১৮-দৃশ্যের মৌলিক সিনেম্যাটিক বাংলা ফ্যান্টাসি নাটক যেখানে তরুণ বিজ্ঞানী, রোবট, বজ্র-রক্ষী ও প্রাচীন মেঘ-দানব ভুল বোঝাবুঝি পেরিয়ে আকাশের ভারসাম্য রক্ষা করে।",
                fullStory = "রাতের মানমন্দির থেকে অদ্ভুত ঘূর্ণি দেখে আকাশ ও তারা বেরিয়ে পড়ে বান্দরবানের পাহাড়ে। ইস্পাত-৭ রোবটের সহায়তায় তারা প্রাচীন মেঘ-দানবের মুখোমুখি হয়। বজ্র-রক্ষী নেমে এসে হেক্সাগন শিল্ড তুলে মানুষদের রক্ষা করে। লাল শক্তির উদ্‌গিরণ ও শকওয়েভের পর তারার শান্তি-তরঙ্গ ও এনার্জি বিমে ঘূর্ণি শান্ত হয়।",
                moralOrEnding = "ভয় নয়, বোঝাপড়াই আসল শক্তি।",
                characters = cast,
                scenes = builtDramaScenes,
                settings = ProjectSettings(
                    aspectRatio = "16:9", visualStyle = "cartoon2d", productionFormat = "cinematic_action",
                    bgmMood = "thrill", bgmVolume = 0.24f, ambientVolume = 0.24f, duckBgmOnSpeech = true,
                    captionOn = true, captionY = 550f, captionSize = 20f
                ),
                sourceMode = "ai"
            )
        ).let { StoryPlanBuilder.lockProject(it) }

        // 6. Audit all 3 projects strictly!
        listOf("TEST_A" to testAProject, "TEST_B" to testBProject, "DRAMA_3MIN" to drama3Min).forEach { (label, proj) ->
            assertTrue("$label must pass hard export lock", Mp4VideoExporter.validateCharacterVoiceLock(proj).isSuccess)
            val rep = StoryConsistencyAuditor.audit(proj)
            val voiceBlockers = rep.blockingReasons.filter {
                it.contains("VOICE_") || it.contains("SPEAKER") || it.contains("ডুপ্লিকেট")
            }
            assertTrue("$label voice blockers: $voiceBlockers", voiceBlockers.isEmpty())
            println("$label audit overallScore=${rep.overallScore} isBlocked=${rep.isBlocked} blockers=${rep.blockingReasons}")
        }

        // 7. Render real MP4s + contact sheets + thumbnails via Skia + ChunkedAudioMixer + host ffmpeg
        val testAReport = renderPackage(testAProject, "test_a_sky_guardian_original", outDir, keyframeDir, bnTypeface, 960, 540, 12, 3)
        val testBReport = renderPackage(testBProject, "test_b_mountain_colossus_original", outDir, keyframeDir, bnTypeface, 960, 540, 12, 3)
        val dramaReport = renderPackage(drama3Min, "original_3min_cinematic_drama", outDir, keyframeDir, bnTypeface, 960, 540, 10, 6)

        // 8. Also render a pseudo-3D comparison frame via Scene3DRenderer (honest 2D vs math-3D Canvas demo)
        val proj3d = testAProject.copy(settings = testAProject.settings.copy(visualStyle = "3d"))
        val bmp3d = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        val c3d = Canvas(bmp3d)
        CartoonCanvasRenderer.renderFrame(
            c3d, 960, 540, proj3d, proj3d.scenes[1], 4.0f, 8.0f, captionOverride = true, bengaliTypeface = bnTypeface
        )
        FileOutputStream(File(outDir, "scene3d_comparison.png")).use { bmp3d.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bmp3d.recycle()

        // 9. Persist JSON manifests & audit summary
        File(outDir, "drama_3min_project.json").writeText(ProjectCodec.toJson(drama3Min))
        File(outDir, "test_a_project.json").writeText(ProjectCodec.toJson(testAProject))
        File(outDir, "test_b_project.json").writeText(ProjectCodec.toJson(testBProject))
        val summary = buildString {
            appendLine("{")
            appendLine("  \"honestyNote\": \"Host-rendered Skia 2D Canvas + ChunkedAudioMixer + ffmpeg (libx264/aac). Cadence cue WAVs are NOT human Bangla TTS. NOT Android hardware MediaCodec or photorealistic 3D CGI.\",")
            appendLine("  \"productionFormatsCount\": ${Catalogs.productionFormats.size},")
            appendLine("  \"autoModePromptDetectedFormat\": \"${promptBrief.config.productionFormat}\",")
            appendLine("  \"testA\": $testAReport,")
            appendLine("  \"testB\": $testBReport,")
            appendLine("  \"drama3Min\": $dramaReport")
            appendLine("}")
        }
        File(outDir, "audit_summary.json").writeText(summary)
        println("=== REFERENCE CAPABILITY SUMMARY ===\n$summary")
    }

    private fun renderPackage(
        project: CartoonProject,
        baseName: String,
        outDir: File,
        keyframeDir: File,
        typeface: Typeface,
        w: Int,
        h: Int,
        fps: Int,
        sheetCols: Int
    ): String {
        val wavFile = File(outDir, "${baseName}_mix.wav")
        val mp4File = File(outDir, "${baseName}.mp4")

        val rawPcmFile = File(outDir, "${baseName}_tmp.pcm")
        rawPcmFile.delete()
        val mixer = ChunkedAudioMixer(project, sampleRate = sampleRate, chunkDurationSec = 2f)
        var totalSamples = 0L
        var peakAbs = 0
        var sumSq = 0.0
        var hardClipped = 0
        BufferedOutputStream(FileOutputStream(rawPcmFile)).use { bos ->
            val buf = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            var cursor = 0
            while (cursor < mixer.totalSamples) {
                val chunk = mixer.renderChunk(cursor, mixer.chunkSizeSamples)
                for (sVal in chunk) {
                    val s = sVal.toInt()
                    val a = abs(s)
                    if (a > peakAbs) peakAbs = a
                    if (a >= 32767) hardClipped++
                    sumSq += s.toDouble() * s.toDouble()
                    totalSamples++
                    if (buf.remaining() < 2) {
                        bos.write(buf.array(), 0, buf.position())
                        buf.clear()
                    }
                    buf.putShort(sVal)
                }
                cursor += chunk.size
            }
            if (buf.position() > 0) bos.write(buf.array(), 0, buf.position())
        }
        writeWavFromRawPcm(rawPcmFile, wavFile, sampleRate, totalSamples * 2L)
        rawPcmFile.delete()

        val peakDbfs = if (peakAbs > 0) 20.0 * kotlin.math.log10(peakAbs / 32767.0) else -99.0
        val rmsDbfs = if (totalSamples > 0 && sumSq > 0.0) 20.0 * kotlin.math.log10(sqrt(sumSq / totalSamples) / 32767.0) else -99.0

        // Render contact sheet keyframes
        val scCount = project.scenes.size
        val rows = (scCount + sheetCols - 1) / sheetCols
        val tileW = 420
        val tileH = 236
        val sheet = Bitmap.createBitmap(sheetCols * tileW, rows * tileH, Bitmap.Config.ARGB_8888)
        val sheetCanvas = Canvas(sheet)
        sheetCanvas.drawColor(Color.parseColor("#0B0F1A"))
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 10, 14, 24)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
        }

        val frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBmp)

        project.scenes.forEachIndexed { idx, sc ->
            val dur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            CartoonCanvasRenderer.renderFrame(
                frameCanvas, w, h, project, sc, dur * 0.34f, dur, captionOverride = true, bengaliTypeface = typeface
            )
            val kf = File(keyframeDir, "${baseName}_sc%02d.png".format(idx + 1))
            FileOutputStream(kf).use { frameBmp.compress(Bitmap.CompressFormat.PNG, 90, it) }

            val col = idx % sheetCols
            val row = idx / sheetCols
            val scaled = Bitmap.createScaledBitmap(frameBmp, tileW, tileH, true)
            sheetCanvas.drawBitmap(scaled, (col * tileW).toFloat(), (row * tileH).toFloat(), null)
            scaled.recycle()

            sheetCanvas.drawRect((col * tileW).toFloat(), (row * tileH).toFloat(), (col * tileW + 175).toFloat(), (row * tileH + 28).toFloat(), badgePaint)
            sheetCanvas.drawText("S${idx + 1}: ${sc.title.take(14)}", col * tileW + 8f, row * tileH + 20f, labelPaint)
        }
        val sheetFile = File(outDir, "${baseName}_contact.png")
        FileOutputStream(sheetFile).use { sheet.compress(Bitmap.CompressFormat.PNG, 92, it) }
        sheet.recycle()

        // Thumbnail
        val thumb = CartoonCanvasRenderer.renderThumbnail(project, min(project.scenes.lastIndex, if (scCount > 11) 11 else 1), typeface)
        val thumbFile = File(outDir, "${baseName}_thumb.png")
        FileOutputStream(thumbFile).use { thumb.compress(Bitmap.CompressFormat.PNG, 92, it) }
        thumb.recycle()

        // Encode raw RGBA frames piped directly into host ffmpeg -> H.264 + AAC MP4!
        val totalDur = project.totalDurationSec
        val totalFrames = kotlin.math.round(totalDur * fps).toInt().coerceAtLeast(fps)
        val ffmpegCmd = listOf(
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "${w}x${h}", "-r", fps.toString(), "-i", "-",
            "-i", wavFile.absolutePath,
            "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-crf", "24",
            "-c:a", "aac", "-b:a", "128k",
            "-shortest", "-movflags", "+faststart",
            mp4File.absolutePath
        )
        val proc = ProcessBuilder(ffmpegCmd).redirectErrorStream(true).start()
        val rgbaBytes = ByteArray(w * h * 4)
        val pixelBuf = ByteBuffer.wrap(rgbaBytes)
        var scIdx = 0
        var scStart = 0f
        BufferedOutputStream(proc.outputStream, 1 shl 18).use { pipe ->
            for (fi in 0 until totalFrames) {
                val sec = fi.toFloat() / fps.toFloat()
                while (scIdx < project.scenes.lastIndex) {
                    val d = project.scenes[scIdx].effectiveDurationSec(project.settings.secondsPerChar)
                    if (sec < scStart + d) break
                    scStart += d
                    scIdx++
                }
                val sc = project.scenes[scIdx]
                val d = sc.effectiveDurationSec(project.settings.secondsPerChar)
                CartoonCanvasRenderer.renderFrame(
                    frameCanvas, w, h, project, sc, (sec - scStart).coerceIn(0f, d), d,
                    captionOverride = project.settings.captionOn, bengaliTypeface = typeface
                )
                pixelBuf.clear()
                frameBmp.copyPixelsToBuffer(pixelBuf)
                pipe.write(rgbaBytes)
            }
        }
        val ffOut = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        frameBmp.recycle()
        assertEquals("ffmpeg failed for $baseName: $ffOut", 0, exitCode)
        assertTrue("MP4 must be non-empty for $baseName", mp4File.exists() && mp4File.length() > 10_000L)

        val sha = sha256(mp4File)
        val consistency = StoryConsistencyAuditor.audit(project)
        return """{"file":"${mp4File.name}","bytes":${mp4File.length()},"durationSec":${round2(totalDur)},"scenes":$scCount,"fps":$fps,"resolution":"${w}x${h}","peakDbfs":${round2(peakDbfs)},"rmsDbfs":${round2(rmsDbfs)},"hardClipped":$hardClipped,"consistencyScore":${consistency.overallScore},"sha256":"$sha"}"""
    }

    private fun appendPcm16(out: File, samples: ShortArray, len: Int) {
        // Unused stub kept clean
    }

    private fun writeWavFromRawPcm(rawPcm: File, wavOut: File, sampleRate: Int, dataBytes: Long) {
        DataOutputStream(BufferedOutputStream(FileOutputStream(wavOut))).use { dos ->
            val byteRate = sampleRate * 2
            dos.writeBytes("RIFF")
            dos.write(intLE((36L + dataBytes).toInt()))
            dos.writeBytes("WAVEfmt ")
            dos.write(intLE(16))
            dos.write(shortLE(1))
            dos.write(shortLE(1))
            dos.write(intLE(sampleRate))
            dos.write(intLE(byteRate))
            dos.write(shortLE(2))
            dos.write(shortLE(16))
            dos.writeBytes("data")
            dos.write(intLE(dataBytes.toInt()))
            rawPcm.inputStream().buffered().use { it.copyTo(dos) }
        }
    }

    private fun writeCadenceCueWav(
        outFile: File,
        text: String,
        durationSec: Float,
        sampleRate: Int,
        f0Hz: Double,
        f1Hz: Double,
        f2Hz: Double,
        gain: Double
    ) {
        val totalSamples = (durationSec * sampleRate).toInt().coerceAtLeast(sampleRate / 2)
        val samples = ShortArray(totalSamples)
        val syllables = max(3, text.split(Regex("\\s+")).size * 2)
        val sylDur = totalSamples.toDouble() / syllables.toDouble()
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate.toDouble()
            val sylIdx = (i / sylDur).toInt()
            val sylPos = (i - sylIdx * sylDur) / sylDur
            // Crisp pauses between words for real RMS lip-sync open/close cycles
            val env = when {
                sylPos < 0.12 -> sylPos / 0.12
                sylPos < 0.68 -> 1.0 - 0.12 * sin(sylPos * PI)
                sylPos < 0.80 -> (0.80 - sylPos) / 0.12
                else -> 0.0
            }
            val contour = f0Hz * (1.0 + 0.08 * sin(2.0 * PI * sylIdx * 0.45) - 0.06 * (i.toDouble() / totalSamples))
            phase += 2.0 * PI * contour / sampleRate
            val tone = 0.55 * sin(phase) +
                0.26 * sin(phase * (f1Hz / contour)) * 0.8 +
                0.15 * sin(phase * (f2Hz / contour)) * 0.5 +
                0.04 * sin(2.0 * PI * t * 3.0)
            val v = (tone * env * gain * 0.72 * 32767.0).toInt().coerceIn(-32767, 32767)
            samples[i] = v.toShort()
        }
        DataOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { dos ->
            val dataBytes = totalSamples * 2
            dos.writeBytes("RIFF")
            dos.write(intLE(36 + dataBytes))
            dos.writeBytes("WAVEfmt ")
            dos.write(intLE(16))
            dos.write(shortLE(1))
            dos.write(shortLE(1))
            dos.write(intLE(sampleRate))
            dos.write(intLE(sampleRate * 2))
            dos.write(shortLE(2))
            dos.write(shortLE(16))
            dos.writeBytes("data")
            dos.write(intLE(dataBytes))
            val bb = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) bb.putShort(s)
            dos.write(bb.array())
        }
    }

    private fun intLE(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun shortLE(v: Int): ByteArray = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()
    private fun round2(v: Number): String = String.format(Locale.US, "%.2f", v.toDouble())
    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
