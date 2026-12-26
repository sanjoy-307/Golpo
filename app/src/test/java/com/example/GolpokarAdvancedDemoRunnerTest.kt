package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.StudioRepository
import com.example.domain.AiModeConfig
import com.example.domain.BoardComparison
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.SeriesInfo
import com.example.domain.VisualCallout
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioWaveformEngine
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.CreativeDiversityDirector
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.SeriesContinuityBuilder
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import kotlin.math.sin

/**
 * Generates 3 completely ORIGINAL, beyond-reference real execution demos under
 * /app/golpokar_advanced_demo/ using Golpokar's actual NATIVE Skia renderer,
 * Noto Sans Bengali font, AudioMixRenderer, AudioWaveformEngine, Room DB,
 * SeriesContinuityBuilder, CreativeDiversityDirector, and QualityCheckEngine.
 *
 * Honesty note:
 * - Dialogue WAVs are synthetic speech-cadence signals (not live Android TTS).
 * - Story JSONs are authored original demo scenarios (not live cloud AI calls).
 * - Container ffmpeg muxes the real PNG frames + mixed WAVs into playable MP4s.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarAdvancedDemoRunnerTest {

    private val outRoot = File("/app/golpokar_advanced_demo")
    private lateinit var app: Application
    private lateinit var dbFile: File
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private var bengaliTypeface: Typeface? = null

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        outRoot.mkdirs()
        listOf("db", "projects", "audio", "audio_clips", "frames", "thumbnails", "video_sequences", "videos").forEach {
            File(outRoot, it).mkdirs()
        }
        dbFile = File(outRoot, "db/golpokar_advanced.db")
        if (dbFile.exists()) dbFile.delete()
        File(outRoot, "db/golpokar_advanced.db-wal").delete()
        File(outRoot, "db/golpokar_advanced.db-shm").delete()

        db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        repo = StudioRepository(app, db)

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

    @After
    fun tearDown() {
        try { db.close() } catch (_: Exception) {}
    }

    @Test
    fun runAllOriginalAdvancedDemos() = runBlocking {
        assertTrue("Expected bundled noto_sans_bengali.ttf to load", bengaliTypeface != null)

        // 1. Build Original Demo A — Mystery Series Ep 1 (9:16 vertical)
        val rafi = CharacterProfile(
            id = "ch_rafi",
            name = "রাফি",
            age = 13,
            gender = "child",
            species = "human",
            personality = "কৌতূহলী ও সাহসী",
            bodyType = 0.94f,
            heightScale = 0.92f,
            hairStyle = "short",
            hairColorHex = "#1E1B18",
            skinColorHex = "#E1AC82",
            outfitType = "hoodie",
            shirtColorHex = "#2471A3",
            pantsColorHex = "#2C3E50",
            handItem = "flashlight",
            voiceType = "child",
            voicePitch = 1.24f,
            voiceSpeed = 1.02f,
            speakingStyle = "উৎসাহী"
        )
        val meena = CharacterProfile(
            id = "ch_meena",
            name = "মীনা",
            age = 12,
            gender = "child",
            species = "human",
            personality = "বুদ্ধিমতী ও পর্যবেক্ষণশীল",
            bodyType = 0.90f,
            heightScale = 0.88f,
            hairStyle = "ponytail",
            hairColorHex = "#2A1B14",
            skinColorHex = "#E8B78D",
            outfitType = "casual",
            shirtColorHex = "#C0392B",
            pantsColorHex = "#34495E",
            accessories = listOf("glasses"),
            handItem = "book",
            voiceType = "female",
            voicePitch = 1.16f,
            voiceSpeed = 1.0f,
            speakingStyle = "স্পষ্ট ও শান্ত"
        )
        val tara = CharacterProfile(
            id = "ch_tara",
            name = "তারা",
            age = 24,
            gender = "female",
            species = "human",
            personality = "রহস্যময় জ্যোতির্বিদ",
            bodyType = 0.96f,
            heightScale = 1.05f,
            hairStyle = "long",
            hairColorHex = "#1A2238",
            skinColorHex = "#D9A47B",
            outfitType = "coat",
            shirtColorHex = "#6C3483",
            pantsColorHex = "#1B2631",
            handItem = "wand",
            voiceType = "dramatic",
            voicePitch = 0.98f,
            voiceSpeed = 0.94f,
            speakingStyle = "গম্ভীর"
        )

        val ep1Base = CartoonProject(
            id = "demo_mystery_ep1",
            name = "অদ্ভুত দরজার রহস্য — পর্ব ১",
            title = "অদ্ভুত দরজার রহস্য — পর্ব ১",
            concept = "পুরোনো দেয়ালের ভেতরে হঠাৎ ভেসে ওঠা নীল দরজা আর ঝলমলে চাবির সূত্র ধরে রাফি ও মীনার রহস্যযাত্রা।",
            fullStory = "রাত বারোটায় পুরোনো করিডোরে নীল আলোয় ভরা একটি অদ্ভুত দরজা দেখা গেল। মীনা দেয়ালের মানচিত্রে ঝলমলে চাবির সংকেত পেল। ফ্ল্যাশব্যাকে জানা গেল, পাঁচ বছর আগে এই চাবি মানমন্দিরে রাখা হয়েছিল। পাতালসুড়ঙ্গে ঢুকতেই দরজার পেছন থেকে অচেনা কণ্ঠ শোনা গেল!",
            moralOrEnding = "চলবে... পর্ব ২: নক্ষত্র-চাবির সন্ধান",
            defaultLocationId = "portal",
            defaultMoodId = "night",
            characters = listOf(rafi, meena),
            settings = ProjectSettings(
                aspectRatio = "9:16",
                visualStyle = "cartoon2d",
                bgmMood = "mystery",
                bgmVolume = 0.25f,
                ambientVolume = 0.22f,
                captionY = 578f
            ),
            sourceMode = "ai",
            scenes = listOf(
                CartoonScene(
                    id = "ep1_s1",
                    sceneNumber = 1,
                    title = "হুক: রাতের নীল দরজা",
                    durationOverrideSec = 4.0f,
                    locationId = "portal",
                    moodId = "night",
                    lighting = "dramatic",
                    castIds = listOf(rafi.id, meena.id),
                    charStartX = mapOf(rafi.id to 0.26f, meena.id to 0.74f),
                    primarySpeakerId = rafi.id,
                    primaryAction = "react",
                    cameraAngle = "establishing",
                    cameraMovement = "dolly_in",
                    transition = "none",
                    sfxId = "magic",
                    bgmMood = "mystery",
                    ambientSound = "night",
                    props = listOf("door_mystery", "lantern"),
                    sceneRole = "hook",
                    narrationMode = "mixed",
                    overlayBadgeText = "রাত ১২:০০ • রহস্য শুরু",
                    visualCallouts = listOf(
                        VisualCallout("vc1", "pulse", 0.50f, 0.42f, 0.50f, 0.42f, "#40C4FF", "অদ্ভুত দরজা!")
                    ),
                    dialogues = listOf(
                        DialogueLine("e1d1", rafi.id, "মীনা দেখো! এই নীল দরজাটা আগে এখানে ছিল না!", emotion = "surprise", speed = 1.0f, pitch = 1.24f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "ep1_s2",
                    sceneNumber = 2,
                    title = "সূত্র: ঝলমলে চাবি",
                    durationOverrideSec = 4.2f,
                    locationId = "portal",
                    moodId = "night",
                    lighting = "dramatic",
                    castIds = listOf(meena.id, rafi.id),
                    charStartX = mapOf(meena.id to 0.28f, rafi.id to 0.72f),
                    primarySpeakerId = meena.id,
                    primaryAction = "point",
                    cameraAngle = "medium",
                    cameraMovement = "pan_right",
                    transition = "crossfade",
                    sfxId = "bell",
                    props = listOf("key_glow", "compass"),
                    sceneRole = "mystery_clue",
                    narrationMode = "dialogue",
                    signboardText = "প্রবেশ নিষেধ • গোপন কক্ষ",
                    pipZoomLabel = "নক্ষত্র-চাবি",
                    pipZoomTarget = "key_glow",
                    visualCallouts = listOf(
                        VisualCallout("vc2", "arrow", 0.30f, 0.34f, 0.62f, 0.46f, "#FFD54F", "চাবির সংকেত")
                    ),
                    dialogues = listOf(
                        DialogueLine("e1d2", meena.id, "চাবির নকশাটা আমাদের কম্পাসের কাঁটার সাথে মিলে গেছে!", emotion = "happy", speed = 1.0f, pitch = 1.16f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "ep1_s3",
                    sceneNumber = 3,
                    title = "ফ্ল্যাশব্যাক: পুরোনো নথি",
                    durationOverrideSec = 4.0f,
                    locationId = "observatory",
                    moodId = "evening",
                    lighting = "golden",
                    castIds = listOf(meena.id),
                    charStartX = mapOf(meena.id to 0.30f),
                    primarySpeakerId = meena.id,
                    primaryAction = "think",
                    cameraAngle = "closeup",
                    cameraMovement = "dolly_in",
                    transition = "fade",
                    sfxId = "whoosh",
                    props = listOf("telescope", "book_magic"),
                    sceneRole = "flashback",
                    narrationMode = "narration",
                    overlayBadgeText = "ফ্ল্যাশব্যাক • ৫ বছর আগে",
                    dialogues = listOf(
                        DialogueLine("e1d3", meena.id, "পাঁচ বছর আগে মানমন্দিরের বইয়ে এই দরজার কথা লেখা ছিল।", emotion = "neutral", speed = 0.96f, pitch = 1.16f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "ep1_s4",
                    sceneNumber = 4,
                    title = "ক্লিফহ্যাঙ্গার: পাতালসুড়ঙ্গ",
                    durationOverrideSec = 4.0f,
                    locationId = "underground",
                    moodId = "night",
                    lighting = "dramatic",
                    castIds = listOf(rafi.id, meena.id),
                    charStartX = mapOf(rafi.id to 0.28f, meena.id to 0.72f),
                    primarySpeakerId = rafi.id,
                    primaryAction = "walk",
                    cameraAngle = "action",
                    cameraMovement = "tracking",
                    transition = "wipe",
                    sfxId = "thunder",
                    props = listOf("lantern", "door_mystery"),
                    sceneRole = "cliffhanger",
                    narrationMode = "mixed",
                    overlayBadgeText = "চলবে... পর্ব ২",
                    dialogues = listOf(
                        DialogueLine("e1d4", rafi.id, "শুনলে? ভেতর থেকে কেউ আমাদের নাম ধরে ডাকছে!", emotion = "fear", speed = 1.04f, pitch = 1.24f, pauseAfterSec = 0.2f)
                    )
                )
            )
        )
        val ep1 = attachSynthAudioClips(
            ep1Base.copy(series = SeriesContinuityBuilder.initializeEpisode1Series(ep1Base).copy(
                unresolvedThreads = listOf("পাতালসুড়ঙ্গের ভেতর থেকে কে ডাকছিল?", "নক্ষত্র-চাবির আসল মালিক কে?"),
                worldBible = "পুরোনো শহরের নিচে একটি নক্ষত্র-চালিত পোর্টাল ও মানমন্দিরের গোপন যোগসূত্র।"
            ))
        )

        // 2. Build Original Demo B — Ep 2 Continuation via REAL SeriesContinuityBuilder
        val nextConfig = SeriesContinuityBuilder.buildNextEpisodeAiConfig(ep1, "নতুন চরিত্র তারা ও ল্যাবে চাবি পরীক্ষা")
        val nextSeries = SeriesContinuityBuilder.buildNextEpisodeInfo(ep1)
        val carriedCast = SeriesContinuityBuilder.carryOverCharacters(ep1, listOf(tara))
        val ep2Blueprint = CreativeDiversityDirector.buildBlueprint(nextConfig, listOf(ep1), seed = 2026L)

        val ep2Base = CartoonProject(
            id = "demo_mystery_ep2",
            name = "অদ্ভুত দরজার রহস্য — পর্ব ২",
            title = "অদ্ভুত দরজার রহস্য — পর্ব ২",
            concept = "মানমন্দিরের জ্যোতির্বিদ তারার সাহায্যে রাফি ও মীনা ল্যাবে নক্ষত্র-চাবির রহস্য ভেদ করে।",
            fullStory = "গত পর্বের ডাক অনুসরণ করে রাফি ও মীনা মানমন্দিরে পৌঁছায়। সেখানে জ্যোতির্বিদ তারা তাদের স্বাগত জানান। ল্যাবে তুলনামূলক পরীক্ষায় দেখা যায় নক্ষত্র-চাবি সাধারণ ধাতব চাবি নয়—এটি আলোর তরঙ্গে পোর্টাল খোলে।",
            moralOrEnding = "বিজ্ঞান ও কৌতূহল মিলেই অজানা দরজা খোলে।",
            defaultLocationId = "observatory",
            defaultMoodId = "night",
            characters = carriedCast,
            settings = ProjectSettings(
                aspectRatio = "9:16",
                visualStyle = ep2Blueprint.suggestedVisualStyle,
                bgmMood = "adventure",
                bgmVolume = 0.25f,
                ambientVolume = 0.22f,
                captionY = 578f
            ),
            sourceMode = "ai",
            aiConfig = nextConfig,
            series = nextSeries.copy(storyArcStage = "resolution"),
            scenes = listOf(
                CartoonScene(
                    id = "ep2_s1",
                    sceneNumber = 1,
                    title = "নতুন চরিত্র: জ্যোতির্বিদ তারা",
                    durationOverrideSec = 4.0f,
                    locationId = "observatory",
                    moodId = "night",
                    lighting = "golden",
                    castIds = listOf(tara.id, rafi.id, meena.id),
                    charStartX = mapOf(tara.id to 0.50f, rafi.id to 0.20f, meena.id to 0.80f),
                    primarySpeakerId = tara.id,
                    primaryAction = "wave",
                    cameraAngle = "wide",
                    cameraMovement = "dolly_out",
                    transition = "none",
                    sfxId = "magic",
                    bgmMood = "adventure",
                    props = listOf("telescope", "lantern"),
                    sceneRole = "setup",
                    narrationMode = "dialogue",
                    overlayBadgeText = "পর্ব ২ • ধারাবাহিক",
                    dialogues = listOf(
                        DialogueLine("e2d1", tara.id, "আমি তারা! তোমাদের হাতে নক্ষত্র-চাবি দেখেই বুঝেছি, সময় এসেছে।", emotion = "happy", speed = 0.94f, pitch = 0.98f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "ep2_s2",
                    sceneNumber = 2,
                    title = "ল্যাব পরীক্ষা: আলোর তরঙ্গ",
                    durationOverrideSec = 4.4f,
                    locationId = "lab",
                    moodId = "noon",
                    lighting = "studio",
                    castIds = listOf(tara.id, meena.id),
                    charStartX = mapOf(tara.id to 0.22f, meena.id to 0.78f),
                    primarySpeakerId = meena.id,
                    primaryAction = "point",
                    cameraAngle = "medium",
                    cameraMovement = "tracking",
                    transition = "slide",
                    sfxId = "bell",
                    props = listOf("key_glow", "book_magic"),
                    sceneRole = "explainer",
                    narrationMode = "mixed",
                    signboardText = "পরীক্ষাগার • আলো বিশ্লেষণ",
                    board = BoardComparison(
                        title = "সাধারণ চাবি বনাম নক্ষত্র-চাবি",
                        leftTitle = "সাধারণ চাবি",
                        leftDetail = "শুধু ধাতব খাঁজে তালা খোলে",
                        leftOk = false,
                        rightTitle = "নক্ষত্র-চাবি",
                        rightDetail = "নীল আলোর কম্পনে পোর্টাল খোলে",
                        rightOk = true,
                        analogyCaption = "যেন সঠিক রেডিও স্টেশনে টিউন করলে গান বাজে!"
                    ),
                    dialogues = listOf(
                        DialogueLine("e2d2", meena.id, "তাহলে সাধারণ চাবি নয়, আলোর কম্পনই আসল দরজা খোলে!", emotion = "surprise", speed = 1.0f, pitch = 1.16f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "ep2_s3",
                    sceneNumber = 3,
                    title = "পোর্টাল উন্মোচন ও সমাপ্তি",
                    durationOverrideSec = 4.0f,
                    locationId = "underground",
                    moodId = "evening",
                    lighting = "golden",
                    castIds = listOf(rafi.id, tara.id, meena.id),
                    charStartX = mapOf(rafi.id to 0.22f, tara.id to 0.50f, meena.id to 0.78f),
                    primarySpeakerId = rafi.id,
                    primaryAction = "celebrate",
                    cameraAngle = "action",
                    cameraMovement = "orbit",
                    transition = "crossfade",
                    sfxId = "cheer",
                    props = listOf("door_mystery", "compass"),
                    sceneRole = "payoff",
                    narrationMode = "mixed",
                    visualCallouts = listOf(
                        VisualCallout("vc3", "arrow", 0.25f, 0.48f, 0.52f, 0.36f, "#69F0AE", "পোর্টাল সক্রিয়!")
                    ),
                    dialogues = listOf(
                        DialogueLine("e2d3", rafi.id, "দারুণ! পরের অভিযানের পথ এখন পুরোপুরি খুলে গেছে!", emotion = "happy", speed = 1.02f, pitch = 1.24f, pauseAfterSec = 0.2f)
                    )
                )
            )
        )
        val ep2 = attachSynthAudioClips(ep2Base)

        // 3. Build Original Demo C — 16:9 Educational Explainer
        val educator = CharacterProfile(
            id = "ch_ananya",
            name = "অনন্যা দিদি",
            age = 28,
            gender = "female",
            species = "human",
            personality = "প্রাণবন্ত বিজ্ঞান শিক্ষক",
            bodyType = 0.96f,
            heightScale = 1.04f,
            hairStyle = "bun",
            hairColorHex = "#1E1916",
            skinColorHex = "#DFA67B",
            outfitType = "saree",
            shirtColorHex = "#0E6251",
            pantsColorHex = "#145A32",
            accessories = listOf("glasses"),
            handItem = "book",
            voiceType = "female",
            voicePitch = 1.08f,
            voiceSpeed = 0.98f,
            speakingStyle = "সহজ ও প্রাণবন্ত"
        )
        val demoCBase = CartoonProject(
            id = "demo_solar_explainer",
            name = "সৌরশক্তি কীভাবে ঘরে আলো জ্বালায়?",
            title = "সৌরশক্তি কীভাবে ঘরে আলো জ্বালায়?",
            concept = "ছাদের সোলার প্যানেল থেকে ব্যাটারি ইনভার্টার হয়ে কীভাবে ঘরে পরিষ্কার বিদ্যুৎ আসে—সহজ তুলনা ও তীরচিহ্নসহ ব্যাখ্যা।",
            fullStory = "দুপুরের রোদ ছাদের সোলার প্যানেলে পড়লে সরাসরি ডিসি বিদ্যুৎ তৈরি হয়। তারপর ইনভার্টার সেই বিদ্যুৎকে ঘরের উপযোগী এসি বিদ্যুতে বদলে দেয়। তাই দূষণ ছাড়াই আমাদের ঘরে আলো ও পাখা চলে!",
            moralOrEnding = "সূর্যের আলো মানেই পরিষ্কার ও নবায়নযোগ্য শক্তি।",
            defaultLocationId = "rooftop",
            defaultMoodId = "sunny",
            characters = listOf(educator, rafi),
            settings = ProjectSettings(
                aspectRatio = "16:9",
                visualStyle = "storybook",
                bgmMood = "calm",
                bgmVolume = 0.22f,
                ambientVolume = 0.18f,
                captionY = 578f
            ),
            sourceMode = "ai",
            scenes = listOf(
                CartoonScene(
                    id = "sol_s1",
                    sceneNumber = 1,
                    title = "ছাদে সূর্যের আলো সংগ্রহ",
                    durationOverrideSec = 4.0f,
                    locationId = "rooftop",
                    moodId = "sunny",
                    lighting = "golden",
                    castIds = listOf(educator.id, rafi.id),
                    charStartX = mapOf(educator.id to 0.22f, rafi.id to 0.78f),
                    primarySpeakerId = educator.id,
                    primaryAction = "point",
                    cameraAngle = "establishing",
                    cameraMovement = "pan_right",
                    transition = "none",
                    sfxId = "magic",
                    bgmMood = "calm",
                    sceneRole = "hook",
                    narrationMode = "narration",
                    signboardText = "সোলার শক্তি কেন্দ্র",
                    visualCallouts = listOf(
                        VisualCallout("sv1", "arrow", 0.20f, 0.22f, 0.50f, 0.48f, "#FFD54F", "সূর্যের আলো"),
                        VisualCallout("sv2", "arrow", 0.52f, 0.48f, 0.78f, 0.52f, "#40C4FF", "ডিসি বিদ্যুৎ")
                    ),
                    dialogues = listOf(
                        DialogueLine("sd1", educator.id, "রাফি দেখো, ছাদের সোলার প্যানেল রোদ ধরেই বিদ্যুৎ বানায়!", emotion = "happy", speed = 0.98f, pitch = 1.08f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "sol_s2",
                    sceneNumber = 2,
                    title = "ইনভার্টার ও ব্যাটারি প্রবাহ",
                    durationOverrideSec = 4.0f,
                    locationId = "lab",
                    moodId = "noon",
                    lighting = "studio",
                    castIds = listOf(educator.id),
                    charStartX = mapOf(educator.id to 0.20f),
                    primarySpeakerId = educator.id,
                    primaryAction = "idle",
                    cameraAngle = "medium",
                    cameraMovement = "dolly_in",
                    transition = "slide",
                    sfxId = "bell",
                    sceneRole = "explainer",
                    narrationMode = "silent_visual",
                    pipZoomLabel = "ইনভার্টার বক্স",
                    pipZoomTarget = "battery",
                    overlayBadgeText = "ভিজ্যুয়াল ব্যাখ্যা",
                    visualCallouts = listOf(
                        VisualCallout("sv3", "arrow", 0.26f, 0.42f, 0.52f, 0.42f, "#FFD54F", "১. ব্যাটারি"),
                        VisualCallout("sv4", "arrow", 0.52f, 0.42f, 0.78f, 0.42f, "#69F0AE", "২. ঘরের আলো")
                    ),
                    dialogues = listOf(
                        DialogueLine("sd2", educator.id, "ইনভার্টার ডিসি বিদ্যুৎকে ঘরের এসি বিদ্যুতে বদলে দেয়।", emotion = "neutral", speed = 0.98f, pitch = 1.08f, pauseAfterSec = 0.2f)
                    )
                ),
                CartoonScene(
                    id = "sol_s3",
                    sceneNumber = 3,
                    title = "তুলনা: সাধারণ বনাম সৌরবিদ্যুৎ",
                    durationOverrideSec = 4.4f,
                    locationId = "classroom",
                    moodId = "morning",
                    lighting = "natural",
                    castIds = listOf(educator.id, rafi.id),
                    charStartX = mapOf(educator.id to 0.16f, rafi.id to 0.84f),
                    primarySpeakerId = rafi.id,
                    primaryAction = "celebrate",
                    cameraAngle = "wide",
                    cameraMovement = "static",
                    transition = "crossfade",
                    sfxId = "cheer",
                    sceneRole = "payoff",
                    narrationMode = "mixed",
                    board = BoardComparison(
                        title = "সাধারণ বিদ্যুৎ বনাম সৌরবিদ্যুৎ",
                        leftTitle = "জীবাশ্ম বিদ্যুৎ",
                        leftDetail = "ধোঁয়া ও কার্বন বাড়ায়, খরচ বেশি",
                        leftOk = false,
                        rightTitle = "সৌরবিদ্যুৎ",
                        rightDetail = "পরিষ্কার শক্তি, রোদে আবার চার্জ হয়",
                        rightOk = true,
                        analogyCaption = "ছাদের প্যানেল যেন আমাদের নিজস্ব সূর্য-ব্যাংক!"
                    ),
                    dialogues = listOf(
                        DialogueLine("sd3", rafi.id, "বুঝেছি দিদি! সূর্যের শক্তি পরিষ্কার আর সাশ্রয়ী দুটোই!", emotion = "happy", speed = 1.02f, pitch = 1.24f, pauseAfterSec = 0.2f)
                    )
                )
            )
        )
        val demoC = attachSynthAudioClips(demoCBase)

        // 4. Persist to Room on-disk DB, close, reopen & verify integrity
        val saved1 = repo.saveProject(ep1)
        val saved2 = repo.saveProject(ep2)
        val saved3 = repo.saveProject(demoC)
        db.close()

        val reopenedDb = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        val reopenedRepo = StudioRepository(app, reopenedDb)
        val loadedEp1 = reopenedRepo.loadProject(saved1.id)
        val loadedEp2 = reopenedRepo.loadProject(saved2.id)
        val loadedDemoC = reopenedRepo.loadProject(saved3.id)
        reopenedDb.close()
        // Reopen primary db for @After tearDown safety
        db = Room.databaseBuilder(app, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()

        assertTrue("Ep1 must reload from Room", loadedEp1?.series?.episodeNumber == 1)
        assertTrue("Ep2 must reload from Room with seriesId match", loadedEp2?.series?.seriesId == loadedEp1?.series?.seriesId && loadedEp2?.series?.episodeNumber == 2)
        assertTrue("Demo C must reload board comparison", loadedDemoC?.scenes?.last()?.board?.title?.contains("সৌরবিদ্যুৎ") == true)

        // 5. Voice & Prompt parser checks for episode continuation
        val promptParsed = NaturalStoryPromptParser.parse("গত episode-এর পরের গল্পটা বানাও ল্যাবে বিজ্ঞান ব্যাখ্যা করে")
        val voiceParsed = VoiceCommandParser.parse("গত episode-এর পরের গল্পটা বানাও")
        assertTrue("Prompt parser must flag continuation", promptParsed.isEpisodeContinuationRequest)
        assertTrue("Voice parser must return ContinueNextEpisode, got $voiceParsed", voiceParsed.getOrNull() is VoiceCommand.ContinueNextEpisode)

        // 6. Diversity evaluation & QualityCheckEngine (including negative failure injection!)
        val ep2Diversity = CreativeDiversityDirector.evaluateDiversity(listOf(ep1), ep2)
        val demoCDiversity = CreativeDiversityDirector.evaluateDiversity(listOf(ep1, ep2), demoC)

        val badRepetitive = demoC.copy(
            scenes = (1..3).map { idx ->
                demoC.scenes.first().copy(
                    id = "rep_$idx",
                    sceneNumber = idx,
                    locationId = "room",
                    cameraAngle = "wide",
                    primaryAction = "idle",
                    dialogues = listOf(DialogueLine("rd_$idx", educator.id, "একই দৃশ্য $idx"))
                )
            }
        )
        val badEp2NoSummary = ep2.copy(
            series = ep2.series?.copy(previousEpisodeSummary = "", seriesId = "series_x")
        )
        val repReport = QualityCheckEngine.inspectProject(badRepetitive)
        val contReport = QualityCheckEngine.inspectProject(badEp2NoSummary)
        assertEquals(QualitySeverity.WARNING, repReport.checks.first { it.id == "REPETITIVE_DIRECTION" }.severity)
        assertEquals(QualitySeverity.WARNING, contReport.checks.first { it.id == "SERIES_CONTINUITY" }.severity)

        // 7. Save JSONs, render storyboard PNGs, thumbnails, 15fps sequences & mixed PCM16 WAVs
        val demoSpecs = listOf(
            Triple("demo_a_mystery_ep1", ep1, 540 to 960),
            Triple("demo_b_mystery_ep2", ep2, 540 to 960),
            Triple("demo_c_solar_16x9", demoC, 960 to 540)
        )
        val reportDemos = JSONArray()
        for ((slug, proj, dims) in demoSpecs) {
            val (w, h) = dims
            File(outRoot, "projects/$slug.json").writeText(ProjectCodec.toJson(proj))

            val qr = QualityCheckEngine.inspectProject(proj)
            val mixFile = File(outRoot, "audio/$slug.wav")
            val mixRes = AudioMixRenderer.mixProjectToPcm16(proj, AudioMixRenderer.DEFAULT_SAMPLE_RATE)
            writeShortPcmWav(mixFile, mixRes.samples, mixRes.sampleRate)

            // Render storyboard PNG (1 key frame per scene) + thumbnail
            val seqDir = File(outRoot, "video_sequences/$slug").apply {
                deleteRecursively()
                mkdirs()
            }
            val fps = 12
            var frameIndex = 0
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val sceneFramesDir = File(outRoot, "frames/$slug").apply { mkdirs() }
            var globalTime = 0f

            for ((sIdx, sc) in proj.scenes.withIndex()) {
                val dur = sc.effectiveDurationSec(proj.settings.secondsPerChar)
                val count = (dur * fps).toInt().coerceAtLeast(12)
                val midIdx = count / 2
                for (f in 0 until count) {
                    val tLocal = f.toFloat() / fps
                    CartoonCanvasRenderer.renderFrame(
                        canvas = canvas,
                        width = w,
                        height = h,
                        project = proj,
                        scene = sc,
                        localTimeSec = tLocal,
                        sceneDurationSec = dur,
                        captionOverride = true,
                        bengaliTypeface = bengaliTypeface
                    )
                    val frameFile = File(seqDir, "frame_%04d.png".format(frameIndex))
                    FileOutputStream(frameFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                    if (f == midIdx) {
                        val keyFile = File(sceneFramesDir, "scene_${sIdx + 1}_${sc.locationId}_${sc.sceneRole}.png")
                        FileOutputStream(keyFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                        if (sIdx == 0) {
                            FileOutputStream(File(outRoot, "thumbnails/$slug.png")).use {
                                bmp.compress(Bitmap.CompressFormat.PNG, 92, it)
                            }
                        }
                    }
                    frameIndex++
                }
                globalTime += dur
            }
            bmp.recycle()

            reportDemos.put(JSONObject().apply {
                put("slug", slug)
                put("title", proj.title)
                put("aspectRatio", proj.settings.aspectRatio)
                put("width", w)
                put("height", h)
                put("fps", fps)
                put("scenes", proj.scenes.size)
                put("totalDurationSec", globalTime)
                put("framesRendered", frameIndex)
                put("audioWavBytes", mixFile.length())
                put("audioMixSuccess", mixRes.samples.isNotEmpty())
                put("qualityScore", qr.score)
                put("qualityBlocking", qr.blockingCount)
                put("qualityWarnings", qr.warningCount)
                put("seriesId", proj.series?.seriesId ?: "")
                put("episodeNumber", proj.series?.episodeNumber ?: 0)
            })
        }

        // Write structured execution report JSON
        val report = JSONObject().apply {
            put("runner", "GolpokarAdvancedDemoRunnerTest")
            put("graphicsMode", "ROBOLECTRIC_NATIVE_SKIA")
            put("bengaliFontLoaded", bengaliTypeface != null)
            put("audioSourceNote", "SYNTHETIC_SPEECH_CADENCE_SIGNALS_NOT_ANDROID_TTS")
            put("storySourceNote", "AUTHORED_ORIGINAL_DEMOS_NOT_LIVE_CLOUD_AI")
            put("roomReloadVerified", true)
            put("voiceContinueParsed", voiceParsed.getOrNull()?.javaClass?.simpleName)
            put("promptParserDetectedContinuation", promptParsed.isEpisodeContinuationRequest)
            put("promptParserWorld", promptParsed.config.worldPreference)
            put("promptParserStructure", promptParsed.config.narrativeStructure)
            put("promptParserMode", promptParsed.config.storytellerMode)
            put("ep2CarriedOverChars", JSONArray(ep2.characters.map { "${it.name}:${it.shirtColorHex}:${it.voicePitch}" }))
            put("ep2DiversityScore", ep2Diversity.score)
            put("ep2DiversityNotes", JSONArray(ep2Diversity.repeatedDimensions))
            put("demoCDiversityScore", demoCDiversity.score)
            put("demoCDiversityNotes", JSONArray(demoCDiversity.repeatedDimensions))
            put("qcInjectedRepetitiveTriggered", repReport.checks.first { it.id == "REPETITIVE_DIRECTION" }.severity.name)
            put("qcInjectedSeriesContinuityTriggered", contReport.checks.first { it.id == "SERIES_CONTINUITY" }.severity.name)
            put("demos", reportDemos)
        }
        File(outRoot, "execution_report.json").writeText(report.toString(2))
    }

    private fun attachSynthAudioClips(project: CartoonProject): CartoonProject {
        val clipsDir = File(app.filesDir, "adv_clips").apply { mkdirs() }
        val updatedScenes = project.scenes.map { sc ->
            val updatedDialogues = sc.dialogues.map { dl ->
                val clipFile = File(clipsDir, "${dl.id}.wav")
                val durSec = (dl.text.length * 0.055f).coerceIn(1.6f, 3.2f)
                writeSyntheticCadenceWav(clipFile, durSec, dl.pitch)
                // Mirror a copy in artifact root for inspection
                clipFile.copyTo(File(outRoot, "audio_clips/${dl.id}.wav"), overwrite = true)
                dl.copy(audioPath = clipFile.absolutePath, audioDurationSec = durSec)
            }
            sc.copy(dialogues = updatedDialogues)
        }
        return project.copy(scenes = updatedScenes)
    }

    private fun writeSyntheticCadenceWav(file: File, durationSec: Float, pitchScale: Float) {
        val sampleRate = 22050
        val totalSamples = (durationSec * sampleRate).toInt().coerceAtLeast(1000)
        val pcm = ByteArray(totalSamples * 2)
        val buf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val baseFreq = 195.0 * pitchScale.coerceIn(0.6f, 1.8f)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Natural syllable pulses separated by real silence gaps so RMS lip-sync genuinely opens/closes
            val syl = ((t * 3.8) % 1.0)
            val env = when {
                t > durationSec - 0.32 -> 0.0
                syl > 0.72 -> 0.0
                syl < 0.08 -> syl / 0.08
                syl > 0.56 -> (0.72 - syl) / 0.16
                else -> 1.0
            }
            val vib = 1.0 + 0.025 * sin(2.0 * PI * 5.2 * t)
            val wave = (0.55 * sin(2.0 * PI * baseFreq * vib * t) +
                0.28 * sin(2.0 * PI * baseFreq * 2.0 * t) +
                0.14 * sin(2.0 * PI * baseFreq * 3.0 * t)) * env * 0.65
            val s = (wave * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            buf.putShort(s)
        }
        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt(36 + pcm.size)
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // mono
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray())
            header.putInt(pcm.size)
            out.write(header.array())
            out.write(pcm)
        }
    }

    private fun writeShortPcmWav(file: File, samples: ShortArray, sampleRate: Int) {
        val pcm = ByteArray(samples.size * 2)
        val buf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buf.putShort(s)
        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt(36 + pcm.size)
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray())
            header.putInt(pcm.size)
            out.write(header.array())
            out.write(pcm)
        }
    }
}
