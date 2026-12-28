package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.BoardComparison
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.SeriesInfo
import com.example.domain.VisualCallout
import com.example.engine.AiStoryDirector
import com.example.engine.AudioMixRenderer
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.SeriesContinuityBuilder
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.VoiceAgeBand
import com.example.engine.VoiceContext
import com.example.engine.VoiceEmotion
import com.example.engine.VoiceProfileResolver
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.BufferedOutputStream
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
 * Generates and forensically inspects ALL 8 real playable Demo Videos requested by the user:
 *  1. demo_01_educational_2min       (120s, 12 scenes)
 *  2. demo_02_comedy_family_3min     (180s, 15 scenes)
 *  3. demo_03_drama_4min             (240s, 20 scenes)
 *  4. demo_04_mystery_adventure_5min (300s, 24 scenes)
 *  5. demo_05_series_ep1             (60s,  6 scenes)
 *  6. demo_06_series_ep2             (60s,  6 scenes — driven by "আগের গল্পের Episode 2 বানাও।")
 *  7. demo_07_voice_10_characters    (50s,  10 distinct demographic characters)
 *  8. demo_08_emotions_14            (56s,  14 distinct emotions on the same character)
 *
 * Uses Golpokar's REAL engines: NaturalStoryPromptParser -> AiStoryDirector ->
 * SeriesContinuityBuilder -> VoiceProfileResolver -> AudioMixRenderer ->
 * CartoonCanvasRenderer (NATIVE Skia + bundled noto_sans_bengali.ttf) -> ffmpeg (verified pixel format).
 *
 * Honesty note:
 * - Dialogue WAVs are acoustic formant vocal-tract cadence syntheses (not live Android Bangla TTS).
 * - Story drafts are structured demo scripts passed through real parser/director/repair (not live cloud Gemini).
 * - Container ffmpeg encodes H.264/AAC MP4 (not Android hardware MediaCodec).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarVideoDemoSuiteTest {

    private val outRoot = File(resolveWorkspaceRoot(), "demo_videos")
    private var bnTypeface: Typeface? = null
    private var verifiedPixFmt: String = "bgra"
    private val sampleRate = 22050

    @Before
    fun setUp() {
        outRoot.mkdirs()
        val fontFile = listOf(
            File("src/main/res/font/noto_sans_bengali.ttf"),
            File("app/src/main/res/font/noto_sans_bengali.ttf"),
            File("/app/applet/app/src/main/res/font/noto_sans_bengali.ttf")
        ).firstOrNull { it.exists() && it.length() > 1000L }
        bnTypeface = fontFile?.let { Typeface.createFromFile(it) }
        assertTrue("Bundled noto_sans_bengali.ttf must load", bnTypeface != null)

        // Verify exact copyPixelsToBuffer byte layout so red/skin NEVER swaps to blue!
        val testBmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        Canvas(testBmp).drawColor(Color.rgb(255, 0, 0))
        val buf = ByteBuffer.allocate(4 * 4 * 4)
        testBmp.copyPixelsToBuffer(buf)
        val b0 = buf.get(0).toInt() and 0xFF
        val b1 = buf.get(1).toInt() and 0xFF
        val b2 = buf.get(2).toInt() and 0xFF
        val b3 = buf.get(3).toInt() and 0xFF
        testBmp.recycle()
        verifiedPixFmt = when {
            b0 == 255 && b1 == 0 && b2 == 0 && b3 == 255 -> "rgba"
            b0 == 0 && b1 == 0 && b2 == 255 && b3 == 255 -> "bgra"
            b0 == 255 && b1 == 255 && b2 == 0 && b3 == 0 -> "argb"
            else -> "bgra"
        }
        println("VERIFIED_COPYPIXELS_BYTE_ORDER: [$b0,$b1,$b2,$b3] -> ffmpeg -pix_fmt $verifiedPixFmt")
    }

    @Test
    fun generateAllEightPlayableDemoVideos() {
        val masterIndex = JSONArray()

        // DEMO 1: 2-minute Educational Story
        val p1 = buildEducational2Min()
        masterIndex.put(renderAndSaveDemo("demo_01_educational_2min", p1, null, 640, 360, 8, 4))

        // DEMO 2: 3-minute Comedy/Family Story
        val p2 = buildComedyFamily3Min()
        masterIndex.put(renderAndSaveDemo("demo_02_comedy_family_3min", p2, null, 640, 360, 8, 5))

        // DEMO 3: 4-minute Drama Story
        val p3 = buildDrama4Min()
        masterIndex.put(renderAndSaveDemo("demo_03_drama_4min", p3, null, 640, 360, 8, 5))

        // DEMO 4: 5-minute Mystery/Adventure Story
        val p4 = buildMysteryAdventure5Min()
        masterIndex.put(renderAndSaveDemo("demo_04_mystery_adventure_5min", p4, null, 640, 360, 8, 6))

        // DEMO 5 & 6: Series Continuity Ep1 -> Ep2 via exact natural continuation prompt
        val ep1Result = buildSeriesEp1()
        val ep1Entry = renderAndSaveDemo("demo_05_series_ep1", ep1Result, null, 640, 360, 8, 3)
        masterIndex.put(ep1Entry)

        val ep2Prompt = "আগের গল্পের Episode 2 বানাও।"
        val ep2Parsed = NaturalStoryPromptParser.parse(ep2Prompt, AiModeConfig())
        assertTrue("Episode 2 prompt must trigger continuation", ep2Parsed.isEpisodeContinuationRequest)
        val ep2Result = buildSeriesEp2(ep1Result, ep2Prompt)
        // Strict continuity assertions between Ep1 and Ep2
        ep1Result.characters.forEach { c1 ->
            val c2 = ep2Result.characters.firstOrNull { it.id == c1.id }
            assertTrue("Ep2 must retain Ep1 character ID ${c1.id}", c2 != null)
            assertEquals("Ep2 voiceId lock for ${c1.name}", c1.voiceId, c2!!.voiceId)
            assertEquals("Ep2 outfit lock for ${c1.name}", c1.outfitType, c2.outfitType)
            assertEquals("Ep2 shirt color lock for ${c1.name}", c1.shirtColorHex, c2.shirtColorHex)
        }
        val ep2Entry = renderAndSaveDemo("demo_06_series_ep2", ep2Result, ep1Result, 640, 360, 8, 3)
        masterIndex.put(ep2Entry)

        // DEMO 7: 10 Distinct Demographic Voices Showcase
        val p7 = buildVoice10CharactersDemo()
        masterIndex.put(renderAndSaveDemo("demo_07_voice_10_characters", p7, null, 640, 360, 8, 5))

        // DEMO 8: All 14 Emotions on the Same Character
        val p8 = buildEmotion14Demo()
        masterIndex.put(renderAndSaveDemo("demo_08_emotions_14", p8, null, 640, 360, 8, 5))

        File(outRoot, "demo_manifest.json").writeText(masterIndex.toString(2))
        println("ALL_8_DEMO_VIDEOS_READY at ${outRoot.absolutePath}")
    }

    // -------------------------------------------------------------------------
    // DEMO BUILDERS (all routed through NaturalStoryPromptParser + AiStoryDirector)
    // -------------------------------------------------------------------------

    private fun buildEducational2Min(): CartoonProject {
        val prompt = "২ মিনিটের একটি শিক্ষামূলক গল্প বানাও যেখানে ক্লাসরুমে বিজ্ঞান ও সৌরজগৎ শেখানো হবে।"
        val parsed = NaturalStoryPromptParser.parse(prompt)
        val cast = listOf(
            CharacterProfile(id = "edu_teacher", name = "সালমা ম্যাডাম", age = 34, gender = "female", voiceType = "female", personality = "ধৈর্যশীল শিক্ষিকা", hairStyle = "bun", outfitType = "saree", shirtColorHex = "#2E86AB", pantsColorHex = "#1B4965", skinColorHex = "#E5B48D", accessories = listOf("glasses"), handItem = "book"),
            CharacterProfile(id = "edu_boy", name = "রাফি", age = 10, gender = "male", voiceType = "child", personality = "কৌতূহলী ছাত্র", hairStyle = "short", outfitType = "school", shirtColorHex = "#27AE60", pantsColorHex = "#2C3E50", skinColorHex = "#DFA87E", handItem = "book"),
            CharacterProfile(id = "edu_girl", name = "তানিয়া", age = 11, gender = "female", voiceType = "child", personality = "মেধাবী ছাত্রী", hairStyle = "long", outfitType = "frock", shirtColorHex = "#E05263", pantsColorHex = "#5C374C", skinColorHex = "#E8BA94")
        )
        val script = listOf(
            Triple("classroom", "সৌরজগতের পরিচয়", "আজ আমরা সৌরজগৎ আর সূর্যের চারপাশে পৃথিবীর ঘোরার নিয়ম শিখব।"),
            Triple("classroom", "সূর্য হলো নক্ষত্র", "সূর্য আমাদের সবচেয়ে কাছের নক্ষত্র, এর আলোয় পৃথিবীতে জীবন টিকে থাকে।"),
            Triple("school", "স্কুল প্রাঙ্গণে ছায়া পরীক্ষা", "দেখো রাফি, সকালের রোদে গাছের ছায়া কীভাবে লম্বা হয়ে পশ্চিম দিকে পড়ে!"),
            Triple("classroom", "আটটি গ্রহের তালিকা", "বুধ, শুক্র, পৃথিবী, মঙ্গল, বৃহস্পতি, শনি, ইউরেনাস আর নেপচুন—মোট আটটি গ্রহ।"),
            Triple("lab", "বিজ্ঞান ল্যাবে মডেল", "ল্যাবের এই গোলকটি ঘোরাই—যে অংশে আলো পড়ছে সেখানেই এখন দিন!"),
            Triple("lab", "রাত ও দিনের কারণ", "আর পেছনের অন্ধকার অংশে রাত! পৃথিবী ২৪ ঘণ্টায় একবার নিজ অক্ষে ঘোরে।"),
            Triple("observatory", "মানমন্দিরে টেলিস্কোপ", "এবার টেলিস্কোপ দিয়ে দূরের উজ্জ্বল গ্রহ আর চাঁদের গর্তগুলো দেখো।"),
            Triple("observatory", "চাঁদের আলোর রহস্য", "ম্যাডাম, চাঁদের তো নিজের আলো নেই, তবে ওটা চকচক করে কীভাবে?"),
            Triple("classroom", "চাঁদ সূর্যের আলো প্রতিফলিত করে", "খুব সুন্দর প্রশ্ন! চাঁদ আসলে সূর্যের আলো প্রতিফলিত করে আমাদের কাছে পাঠায়।"),
            Triple("space", "মহাকাশ থেকে পৃথিবী", "মহাকাশ থেকে দেখলে আমাদের পৃথিবী এক অপূর্ব নীল-সবুজ গোলক!"),
            Triple("rooftop", "ছাদে তারার হিসাব", "তাহলে আমরা প্রতিদিন আকাশের দিকে তাকিয়ে বিজ্ঞানকে বুঝতে পারব!"),
            Triple("school", "পাঠের সারসংক্ষেপ", "অভিনন্দন! কৌতূহল আর প্রশ্ন করলেই বিজ্ঞান হয়ে ওঠে সবচেয়ে মজার।")
        )
        val scenes = script.mapIndexed { idx, (loc, title, text) ->
            val spk = cast[idx % cast.size]
            val mood = when (loc) {
                "space", "observatory", "rooftop" -> "night"
                "school" -> if (idx == 2) "morning" else "evening"
                else -> "noon"
            }
            CartoonScene(
                id = "edu_s${idx + 1}", sceneNumber = idx + 1, title = title,
                durationOverrideSec = 10f,
                locationId = loc, moodId = mood,
                cameraAngle = if (idx % 3 == 0) "medium" else if (idx % 3 == 1) "wide" else "closeup",
                cameraMovement = if (idx % 2 == 0) "dolly_in" else "pan_right",
                lighting = if (mood == "night") "night_glow" else "natural",
                bgmMood = "calm", sfxId = if (idx == 0 || idx == 11) "ding" else "none",
                transition = if (idx == 0) "fade" else if (idx % 4 == 0) "slide" else "crossfade",
                castIds = cast.map { it.id }, primarySpeakerId = spk.id,
                primaryAction = if (idx == 2 || idx == 10) "point" else "talk",
                props = if (loc == "observatory") listOf("telescope") else emptyList(),
                board = if (loc == "classroom" && idx == 0) BoardComparison(title = "দিন ও রাত", leftTitle = "দিন", leftDetail = "সূর্যের দিকে আলো", leftOk = true, rightTitle = "রাত", rightDetail = "বিপরীত দিকে ছায়া", rightOk = true) else null,
                visualCallouts = if (idx == 4 || idx == 9) listOf(VisualCallout(kind = "label", fromX = 0.25f, fromY = 0.20f, labelText = "গুরুত্বপূর্ণ তথ্য")) else emptyList(),
                dialogues = listOf(DialogueLine(id = "edu_d${idx + 1}", speakerId = spk.id, text = text, emotion = if (idx == 11) "excited" else if (idx == 7) "surprise" else "happy"))
            )
        }
        val raw = CartoonProject(
            id = "demo_edu_2m", name = "সৌরজগতের মজার পাঠ", title = "সৌরজগতের মজার পাঠ",
            concept = prompt, aiConfig = parsed.config.copy(storyLengthMinutes = 2f),
            characters = cast, scenes = scenes, settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "calm")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    private fun buildComedyFamily3Min(): CartoonProject {
        val prompt = "৩ মিনিটের একটি মজার পারিবারিক কমেডি গল্প বানাও যেখানে বাড়িতে রান্নার ভুলে সবাই হাসবে।"
        val parsed = NaturalStoryPromptParser.parse(prompt)
        val cast = listOf(
            CharacterProfile(id = "com_baba", name = "করিম বাবা", age = 44, gender = "male", voiceType = "male", personality = "মজার ও আত্মবিশ্বাসী", hairStyle = "short", outfitType = "panjabi", shirtColorHex = "#3D7EB8", pantsColorHex = "#2C3E50", skinColorHex = "#D9A077", accessories = listOf("mustache")),
            CharacterProfile(id = "com_ma", name = "নাদিয়া মা", age = 38, gender = "female", voiceType = "female", personality = "চতুর ও হাসিখুশি", hairStyle = "bun", outfitType = "saree", shirtColorHex = "#C0392B", pantsColorHex = "#7B241C", skinColorHex = "#E4B28A"),
            CharacterProfile(id = "com_dadubhai", name = "নানা", age = 70, gender = "male", voiceType = "elder", personality = "রসিক বৃদ্ধ", hairStyle = "cap", hairColorHex = "#DCDCDC", outfitType = "panjabi", shirtColorHex = "#F4F6F7", pantsColorHex = "#5D6D7E", skinColorHex = "#D6A37A", accessories = listOf("glasses", "beard"), handItem = "stick"),
            CharacterProfile(id = "com_khuku", name = "মিম", age = 8, gender = "female", voiceType = "child", personality = "দুষ্টু শিশু", hairStyle = "long", outfitType = "frock", shirtColorHex = "#F39C12", pantsColorHex = "#8E44AD", skinColorHex = "#E9BC95")
        )
        val lines = listOf(
            Triple("room", "বাবার বড় ঘোষণা", "আজ মায়ের ছুটি! আমি নিজেই স্পেশাল খিচুড়ি রান্না করে সবাইকে চমকে দেব!"),
            Triple("market", "বাজারের ভুল", "ভাই, চিনি আর লবণ দেখতে তো একই রকম—আমি দুটোই বড় প্যাকেট নিয়ে গেলাম!"),
            Triple("room", "মিমের সন্দেহ", "বাবা, তুমি কি নিশ্চিত ওই সাদা প্যাকেটটা লবণ, নাকি মায়ের ময়দা?"),
            Triple("porch", "নানার ভবিষ্যদ্বাণী", "হা হা! আজ দুপুরে আমাদের বাড়িতে বোধহয় খিচুড়ির বদলে পিঠা তৈরি হবে!"),
            Triple("room", "হাঁড়িতে অতিরিক্ত পানি", "একটু পানি দিলেই দারুণ হবে—আরে, হাঁড়িটা তো পুকুরের মতো ভরে গেল!"),
            Triple("room", "ফোড়ন দিতে গিয়ে কাণ্ড", "ওরে বাপরে! পেঁয়াজ ভাজতে গিয়ে কড়াইয়ের ধোঁয়ায় আমি কিছুই দেখছি না!"),
            Triple("village", "প্রতিবেশীর উঁকি", "বাইরে থেকে ধোঁয়া দেখে সবাই ভাবছে বাড়িতে বুঝি বড় উৎসব শুরু হয়েছে!"),
            Triple("room", "মায়ের প্রবেশ", "এক মিনিট! চায়ের কাপে মরিচ আর খিচুড়িতে চিনি কে মিশিয়েছে?"),
            Triple("room", "বাবার লাজুক হাসি", "ইয়ে... এটাকে বলে নতুন ফিউশন রেসিপি—মিষ্টি ঝাল ঝোল!"),
            Triple("room", "নানার চামচ পরীক্ষা", "বাহ্, এক চামচ খেলেই দাঁত আর চোখ দুটোই একসাথে নাচতে শুরু করে!"),
            Triple("porch", "মিমের বুদ্ধি", "হা হা! চলো আমরা বরং বিস্কুট আর কলা খেয়ে এই মুহূর্তটা উদযাপন করি!"),
            Triple("market", "দোকান থেকে উদ্ধার", "দোকানদার চাচা হেসে বললেন, আজ গরম সিঙ্গাড়া নিয়ে যান—ফ্রি চাটনি সহ!"),
            Triple("room", "পারিবারিক হাসাহাসি", "ভুল তো হয়েইছে, কিন্তু আজ যত হাসলাম এত আনন্দ অনেকদিন হয়নি!"),
            Triple("village", "সন্ধ্যাবেলার আড্ডা", "বাবা প্রতিজ্ঞা করলেন—এরপর রান্নার আগে অবশ্যই মা-কে জিজ্ঞেস করবেন।"),
            Triple("room", "আনন্দময় সমাপ্তি", "ভালোবাসা আর হাসি থাকলে সামান্য রান্নার ভুলও হয়ে যায় সবচেয়ে সুন্দর স্মৃতি!")
        )
        val scenes = lines.mapIndexed { idx, (loc, title, text) ->
            val spk = cast[idx % cast.size]
            val mood = if (idx >= 13) "evening" else "morning"
            val act = when (idx) {
                3, 9, 10, 12 -> "laugh"
                5 -> "jump"
                7 -> "point"
                else -> "talk"
            }
            val emo = when (idx) {
                3, 9, 10, 12 -> "laughing"
                5 -> "surprise"
                7 -> "funny"
                8 -> "nervous"
                else -> "happy"
            }
            CartoonScene(
                id = "com_s${idx + 1}", sceneNumber = idx + 1, title = title,
                durationOverrideSec = 12f, locationId = loc, moodId = mood,
                cameraAngle = if (idx % 3 == 0) "wide" else if (idx % 3 == 1) "medium" else "closeup",
                cameraMovement = if (idx % 2 == 0) "dolly_in" else "static",
                lighting = "natural", bgmMood = "fun",
                sfxId = if (idx in listOf(4, 5, 9)) "boing" else "none",
                transition = if (idx == 0) "fade" else "crossfade",
                castIds = cast.map { it.id }, primarySpeakerId = spk.id, primaryAction = act,
                dialogues = listOf(DialogueLine(id = "com_d${idx + 1}", speakerId = spk.id, text = text, emotion = emo))
            )
        }
        val raw = CartoonProject(
            id = "demo_com_3m", name = "বাবার ফিউশন খিচুড়ি", title = "বাবার ফিউশন খিচুড়ি",
            concept = prompt, aiConfig = parsed.config.copy(storyLengthMinutes = 3f),
            characters = cast, scenes = scenes, settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "fun")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    private fun buildDrama4Min(): CartoonProject {
        val prompt = "৪ মিনিটের একটি আবেগঘন নাটক বানাও যেখানে বৃষ্টির রাতে হারিয়ে যাওয়া লাল লণ্ঠন খোঁজা হবে।"
        val parsed = NaturalStoryPromptParser.parse(prompt)
        val cast = listOf(
            CharacterProfile(id = "dr_dadu", name = "হাশেম দাদু", age = 72, gender = "male", voiceType = "elder", personality = "মমতাময়ী বৃদ্ধ", hairStyle = "cap", hairColorHex = "#E5E7E9", outfitType = "panjabi", shirtColorHex = "#F7F9F9", pantsColorHex = "#566573", skinColorHex = "#D5A27B", accessories = listOf("glasses", "beard"), handItem = "stick"),
            CharacterProfile(id = "dr_rafik", name = "রফিক", age = 36, gender = "male", voiceType = "male", personality = "দায়িত্বশীল বাবা", hairStyle = "short", outfitType = "casual", shirtColorHex = "#B06D3E", pantsColorHex = "#2C3E50", skinColorHex = "#D49B72", accessories = listOf("mustache")),
            CharacterProfile(id = "dr_salma", name = "সালমা", age = 32, gender = "female", voiceType = "female", personality = "স্নেহময়ী মা", hairStyle = "bun", outfitType = "saree", shirtColorHex = "#8E44AD", pantsColorHex = "#4A235A", skinColorHex = "#E3B28B"),
            CharacterProfile(id = "dr_tamim", name = "তামিম", age = 12, gender = "male", voiceType = "child", personality = "সাহসী কিশোর", hairStyle = "short", outfitType = "hoodie", shirtColorHex = "#2980B9", pantsColorHex = "#2C3E50", skinColorHex = "#E0AC82"),
            CharacterProfile(id = "dr_rini", name = "রিনি", age = 8, gender = "female", voiceType = "child", personality = "সংবেদনশীল শিশু", hairStyle = "long", outfitType = "frock", shirtColorHex = "#E05263", pantsColorHex = "#5C374C", skinColorHex = "#E8BC96")
        )
        val script = listOf(
            Triple("village", "ভোরের শান্ত বারান্দা", "সুপ্রভাত বাচ্চারা, এই লাল লণ্ঠনটা তোমাদের দাদির শেষ স্মৃতি।"),
            Triple("porch", "রিনির কৌতূহল", "দাদু, লণ্ঠনের আলোটা এত উষ্ণ আর সুন্দর লাগছে কেন?"),
            Triple("room", "সন্ধ্যার কালো মেঘ", "বৃষ্টি নামছে বাইরে! তামিম, ঘরের জানালাগুলো তাড়াতাড়ি বন্ধ করে দাও।"),
            Triple("room", "লণ্ঠন নিখোঁজ!", "হায় আল্লাহ! বারান্দায় রাখা দাদুর প্রিয় লাল লণ্ঠনটা কোথাও নেই!"),
            Triple("porch", "দাদুর ভাঙা মন", "ওটা ছাড়া আমি যেন দাদির শেষ স্পর্শটুকুই হারিয়ে ফেললাম..."),
            Triple("vroad", "বৃষ্টির পথে যাত্রা", "চিন্তা করো না দাদু! আমরা ছাতা নিয়ে এখনই খুঁজতে বের হচ্ছি।"),
            Triple("vroad", "বজ্রপাত ও বিপদ", "সাবধান সবাই! সামনে খুব বৃষ্টি ও বজ্রপাত হচ্ছে, ধীরে হাঁটো!"),
            Triple("tree", "বটগাছের নিচে চিহ্ন", "দেখো তামিম, বটতলায় লাল রঙের ফিতা আর কাদার দাগ পড়ে আছে!"),
            Triple("river", "নদীর তীরে আলো", "ওই দেখো, ঘাটের পাশে ঝোপের ভেতর কিছু একটা টিমটিম করে জ্বলছে!"),
            Triple("river", "উত্তাল ঢেউ", "সাবধান রফিক, নদীর পাড় পিচ্ছিল—একদম কাছে যেও না!"),
            Triple("river", "সাহসী চেষ্টা", "লাঠিটা শক্ত করে ধরো তামিম—আমি এক্ষুনি লণ্ঠনটা তুলে আনছি!"),
            Triple("river", "একসাথে উদ্ধার", "ধরতে পেরেছি! দাদির লাল লণ্ঠন একদম অক্ষত আছে!"),
            Triple("room", "ঘরে ফিরে আসা", "বৃষ্টি থামা পর্যন্ত আমরা ঘরে বসেই দাদুকে চমকে দেব।"),
            Triple("room", "আবেগঘন মিলন", "রিনি... তামিম... তোমরা আমার জন্য এত ঝুঁকি নিয়েছ?"),
            Triple("room", "দাদুর চোখের জল", "আমার চোখে আজ দুঃখের নয়, আনন্দের জল এসেছে!"),
            Triple("porch", "বৃষ্টি থেমেছে", "দেখো মা, মেঘ কেটে গিয়ে আকাশে আবার সুন্দর চাঁদ উঠেছে।"),
            Triple("village", "পরিবারের ঐক্য", "একটা লণ্ঠন আমাদের মনে করিয়ে দিল, ভালোবাসা কখনো হারায় না।"),
            Triple("river", "ভোরের প্রতিফলন", "নদীর জলে সকালের সোনালি আলো যেন হাসছে।"),
            Triple("village", "নতুন সকালের অঙ্গীকার", "এখন থেকে আমরা সবাই সবসময় একে অপরের পাশে থাকব।"),
            Triple("porch", "মধুর সমাপ্তি", "একতা, যত্ন আর পরিবারই হলো জীবনের সবচেয়ে বড় আলো।")
        )
        val scenes = script.mapIndexed { idx, (loc, title, text) ->
            val spk = cast[idx % cast.size]
            val isIndoor = loc == "room"
            val mood = when {
                idx in 5..11 && !isIndoor -> "rain"
                idx in 12..15 && !isIndoor -> "night"
                idx in 17..19 -> "morning"
                idx == 2 || idx == 3 || idx == 4 -> "evening"
                else -> "morning"
            }
            val emo = when (idx) {
                4, 14 -> "crying"
                3, 6, 9 -> "fear"
                11, 18, 19 -> "happy"
                13 -> "emotional"
                else -> "serious"
            }
            CartoonScene(
                id = "dr_s${idx + 1}", sceneNumber = idx + 1, title = title,
                durationOverrideSec = 12f, locationId = loc, moodId = mood,
                cameraAngle = if (emo in listOf("crying", "emotional")) "closeup" else if (idx in 5..11) "medium" else "wide",
                cameraMovement = if (idx in 5..11) "tracking" else "dolly_in",
                lighting = if (mood == "rain" || mood == "night") "night_glow" else if (emo == "crying") "soft" else "natural",
                bgmMood = if (idx in 4..14) "sad" else "calm",
                ambientSound = if (mood == "rain" && !isIndoor) "rain" else if (loc == "river") "river" else "birds",
                sfxId = if (idx == 6) "thunder" else "none",
                transition = if (idx == 0) "fade" else if (idx == 5 || idx == 12) "slide" else "crossfade",
                castIds = cast.map { it.id }, primarySpeakerId = spk.id,
                primaryAction = if (idx == 6 || idx == 10) "run" else if (idx == 7 || idx == 8) "point" else "talk",
                props = if (loc in listOf("village", "porch", "river")) listOf("lantern") else emptyList(),
                dialogues = listOf(DialogueLine(id = "dr_d${idx + 1}", speakerId = spk.id, text = text, emotion = emo))
            )
        }
        val raw = CartoonProject(
            id = "demo_dr_4m", name = "হারানো লাল লণ্ঠন", title = "হারানো লাল লণ্ঠন",
            concept = prompt, aiConfig = parsed.config.copy(storyLengthMinutes = 4f),
            characters = cast, scenes = scenes, settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "sad")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    private fun buildMysteryAdventure5Min(): CartoonProject {
        val prompt = "৫ মিনিটের একটি রহস্যময় অ্যাডভেঞ্চার গল্প বানাও যেখানে জঙ্গল, পোর্টাল আর পাতাল গুহা থাকবে।"
        val parsed = NaturalStoryPromptParser.parse(prompt)
        val cast = listOf(
            CharacterProfile(id = "my_akash", name = "আকাশ", age = 15, gender = "male", voiceType = "male", personality = "সাহসী অভিযাত্রী", hairStyle = "short", outfitType = "hoodie", shirtColorHex = "#2471A3", pantsColorHex = "#1B2631", skinColorHex = "#DDA57A", handItem = "book"),
            CharacterProfile(id = "my_tara", name = "তারা", age = 14, gender = "female", voiceType = "female", personality = "রহস্য অনুসন্ধানী", hairStyle = "long", outfitType = "casual", shirtColorHex = "#16A085", pantsColorHex = "#2C3E50", skinColorHex = "#E6B68F", accessories = listOf("glasses")),
            CharacterProfile(id = "my_bot", name = "ইস্পাত-৭", age = 25, gender = "male", voiceType = "dramatic", species = "robot", personality = "বুদ্ধিমান রোবট", shirtColorHex = "#3498DB", pantsColorHex = "#2C3E50"),
            CharacterProfile(id = "my_guide", name = "কবির চাচা", age = 56, gender = "male", voiceType = "elder", personality = "অভিজ্ঞ বনরক্ষক", hairStyle = "short", hairColorHex = "#B2BABB", outfitType = "casual", shirtColorHex = "#7D6608", pantsColorHex = "#424949", skinColorHex = "#C9936B", accessories = listOf("mustache"), handItem = "stick")
        )
        val locs = listOf("sundarban", "sundarban", "river", "portal", "portal", "underground", "underground", "rooftop", "observatory", "lab", "portal", "underground")
        val titles = listOf(
            "কুয়াশাচ্ছন্ন সুন্দরবন", "গাছের গুঁড়িতে প্রাচীন চিহ্ন", "নীরব নদীর ধারে কম্পাস", "অদ্ভুত আলোর পোর্টাল",
            "দরজার ওপারে রহস্যময় শব্দ", "পাতাল গুহায় প্রবেশ", "দেয়ালে অজানা নকশা", "ছাদের ওপর থেকে সংকেত",
            "মানমন্দিরে তারার অবস্থান", "ল্যাবে মানচিত্র বিশ্লেষণ", "দ্বিতীয় পোর্টালের চাবি", "গুহার গভীরে গোপন কক্ষ",
            "ফিসফিস করে সতর্কবার্তা", "কম্পাস ঘুরতে শুরু করল", "হঠাৎ ছায়া নড়ে উঠল!", "রোবটের স্ক্যানার চালু",
            "পানির নিচে সোনালি আলো", "পাথরের সেতু পেরোনো", "পোর্টাল বন্ধ হওয়ার ঝুঁকি", "সঠিক ধাঁধার সমাধান",
            "আলোর রশ্মিতে পথ খোলা", "বনরক্ষকের অভিজ্ঞ পরামর্শ", "নিরাপদ প্রত্যাবর্তন", "পরবর্তী রহস্যের ইঙ্গিত"
        )
        val dialogues = listOf(
            "এই কুয়াশার মধ্যে সুন্দরবনের পথটা একেবারেই অচেনা মনে হচ্ছে, সবাই একসাথে থাকো।",
            "তারা, দেখো! এই পুরোনো গাছের গুঁড়িতে খোদাই করা চিহ্নটা ঠিক আমাদের নকশার মতো।",
            "আমার কম্পাসের কাঁটা উত্তর দিকে না গিয়ে বারবার ওই পাথরের ঘাটের দিকে ঘুরছে।",
            "অবিশ্বাস্য! এই নীল আলোর পোর্টালটা যেন আমাদের ডাকছে—ইস্পাত-৭, স্ক্যান করো!",
            "চুপ করো সবাই... দরজার ওপার থেকে কারা যেন ধীর পায়ে হেঁটে আসছে।",
            "সাবধানে পা ফেলো, এই পাতাল গুহার ভেতরে স্ফটিকের নীল আলো ছড়িয়ে আছে।",
            "স্ক্যান সম্পন্ন! দেয়ালের এই নকশাগুলো কমপক্ষে তিনশো বছর আগের প্রাচীন মানচিত্র।",
            "ছাদের ওপর থেকে নীল সংকেত আসছে—ওটা অবশ্যই কোনো গোপন পথের ইশারা।",
            "মানমন্দিরের এই টেলিস্কোপ দিয়ে দেখো, আজ রাতের তারাগুলো একটি সরলরেখায় দাঁড়িয়েছে।",
            "ল্যাবের কম্পিউটারে মানচিত্রটা মিলিয়ে দেখি—পোর্টালের চাবিটা ঠিক গুহার কেন্দ্রে!",
            "সতর্কতা! দ্বিতীয় পোর্টালের শক্তি দ্রুত বাড়ছে, আমাদের হাতে সময় খুব কম।",
            "দেয়ালের এই পাথরের খাঁজে হাত দিলেই ভেতরের গোপন কক্ষটা খুলে যাবে।",
            "আস্তে কথা বলো... কুয়াশার আড়ালে কোনো ছায়ামূর্তি আমাদের অনুসরণ করছে।",
            "কম্পাসটা পাগলের মতো ঘুরছে! মানে পোর্টালের দরজাটা ঠিক আমাদের সামনেই আছে।",
            "ওই যে ছায়াটা নড়ে উঠল! সবাই পেছনে সরে আসো, আর লণ্ঠনটা উঁচু করো!",
            "স্ক্যানারে ধরা পড়েছে—পাথরের নিচে একটি সোনালি চাবির তীব্র শক্তি জ্বলছে।",
            "দেখো! পানির নিচ থেকে সোনালি আলোটা সরাসরি সেতুর ওপর এসে পড়ছে।",
            "দ্রুত দৌড়াও! পাথরের সেতুটা কাঁপছে, সবাই এক লাফে ওপারে চলে এসো!",
            "পোর্টাল বন্ধ হতে মাত্র দশ সেকেন্ড বাকি—কবির চাচা, চাবিটা তাড়াতাড়ি ঘোরান!",
            "তিনটি তারার চিহ্ন একসাথে মেলালেই এই প্রাচীন ধাঁধার সমাধান হয়ে যাবে।",
            "দারুণ! আলোর রশ্মি পড়তেই আকাশের নীল পথটা আমাদের সামনে স্পষ্ট হয়ে উঠল।",
            "গবেষণাগারের এই তথ্য বলছে, এটাই আমাদের অভিযানের সবচেয়ে বড় আবিষ্কার।",
            "সবাই নিরাপদে ফিরে এসেছি—ইস্পাত-৭, এই পুরো অভিযানের তথ্য সংরক্ষণ করো।",
            "অবাক কাণ্ড! আকাশের কোণে আবার সেই নীল চিহ্ন... আমাদের পরের অভিযান শুরু হবে শিগগিরই!"
        )
        val scenes = (0 until 24).map { idx ->
            val spk = cast[idx % cast.size]
            val loc = locs[idx % locs.size]
            val mood = if (idx % 4 == 0) "fog" else if (loc in listOf("portal", "underground", "observatory")) "night" else "evening"
            CartoonScene(
                id = "my_s${idx + 1}", sceneNumber = idx + 1, title = titles[idx],
                durationOverrideSec = 12.5f, locationId = loc, moodId = mood,
                cameraAngle = if (idx % 4 == 0) "establishing" else if (idx % 4 == 1) "wide" else if (idx % 4 == 2) "closeup" else "action",
                cameraMovement = if (idx % 2 == 0) "dolly_in" else "tracking",
                lighting = if (loc in listOf("portal", "underground")) "night_glow" else "dramatic",
                bgmMood = "thrill", ambientSound = if (loc == "sundarban") "wind" else if (loc == "river") "river" else "night",
                sfxId = if (idx in listOf(3, 14, 18)) "door" else if (idx == 20) "magic" else "none",
                transition = if (idx == 0) "fade" else "crossfade",
                castIds = cast.map { it.id }, primarySpeakerId = spk.id,
                primaryAction = if (idx in listOf(14, 17, 18)) "run" else if (idx in listOf(1, 3, 16)) "point" else "walk",
                props = when (loc) {
                    "portal" -> listOf("door_mystery", "key_glow")
                    "river" -> listOf("compass")
                    "observatory" -> listOf("telescope")
                    else -> listOf("lantern")
                },
                dialogues = listOf(
                    DialogueLine(
                        id = "my_d${idx + 1}",
                        speakerId = spk.id,
                        text = dialogues[idx],
                        emotion = if (idx == 12) "whisper" else if (idx in listOf(14, 18)) "fear" else if (idx == 23) "surprise" else "serious"
                    )
                )
            )
        }
        val raw = CartoonProject(
            id = "demo_my_5m", name = "নীল পোর্টালের রহস্য", title = "নীল পোর্টালের রহস্য",
            concept = prompt, aiConfig = parsed.config.copy(storyLengthMinutes = 5f),
            characters = cast, scenes = scenes, settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "thrill")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    private fun buildSeriesEp1(): CartoonProject {
        val cast = listOf(
            CharacterProfile(id = "ser_dadu", name = "হাশেম দাদু", age = 68, gender = "male", voiceType = "elder", personality = "জ্ঞানী দাদু", hairStyle = "cap", hairColorHex = "#E5E7E9", outfitType = "panjabi", shirtColorHex = "#F7F9F9", pantsColorHex = "#566573", skinColorHex = "#D7A27A", accessories = listOf("glasses", "beard"), handItem = "stick"),
            CharacterProfile(id = "ser_rini", name = "রিনি", age = 9, gender = "female", voiceType = "child", personality = "সাহসী ও কৌতূহলী", hairStyle = "long", outfitType = "frock", shirtColorHex = "#E05263", pantsColorHex = "#5C374C", skinColorHex = "#E8BC96"),
            CharacterProfile(id = "ser_rafi", name = "রাফি", age = 13, gender = "male", voiceType = "male", personality = "বুদ্ধিমান ভাই", hairStyle = "short", outfitType = "hoodie", shirtColorHex = "#2471A3", pantsColorHex = "#2C3E50", skinColorHex = "#DFA87E", handItem = "book")
        )
        val scenes = listOf(
            Triple("village", "পর্ব ১: গোপন মানচিত্র", "দাদু, পুরোনো ট্রাঙ্কের ভেতর এই হলুদ মানচিত্র আর লাল লণ্ঠন পেলাম!"),
            Triple("porch", "দাদুর বিস্ময়", "এই মানচিত্রটি চল্লিশ বছর ধরে হারিয়ে গিয়েছিল, কোথায় পেলে?"),
            Triple("river", "নদীর ঘাটে সূত্র", "নদীর পুরোনো বটগাছের ঠিক পূর্ব দিকে একটি পাথরের দরজা আঁকা আছে।"),
            Triple("sundarban", "বনের ভেতর ছায়া", "সন্ধ্যা হয়ে আসছে, তবু লণ্ঠনের আলোয় পথটা স্পষ্ট দেখা যাচ্ছে।"),
            Triple("portal", "রহস্যময় দরজার আবিষ্কার", "দেখো! মানচিত্রের চিহ্নের সাথে এই পাথরের নকশা হুবহু মিলে যাচ্ছে!"),
            Triple("portal", "পর্ব ১ সমাপ্ত — ক্লিফহ্যাঙ্গার", "দরজাটা কাঁপছে... ভেতরে কী আছে তা জানা যাবে পর্ব ২-এ!")
        ).mapIndexed { idx, (loc, title, text) ->
            val spk = cast[idx % cast.size]
            CartoonScene(
                id = "ep1_s${idx + 1}", sceneNumber = idx + 1, title = title,
                durationOverrideSec = 10f, locationId = loc,
                moodId = if (idx >= 3) "night" else if (idx == 2) "evening" else "morning",
                cameraAngle = if (idx == 5) "closeup" else "medium",
                cameraMovement = "dolly_in", bgmMood = if (idx >= 3) "thrill" else "calm",
                sfxId = if (idx == 4) "magic" else "none",
                sceneRole = if (idx == 5) "cliffhanger" else "",
                castIds = cast.map { it.id }, primarySpeakerId = spk.id,
                primaryAction = if (idx in listOf(2, 4)) "point" else "talk",
                props = listOf("lantern", "compass"),
                dialogues = listOf(DialogueLine(id = "ep1_d${idx + 1}", speakerId = spk.id, text = text, emotion = if (idx == 5) "surprise" else "excited"))
            )
        }
        val base = CartoonProject(
            id = "series_ep1", name = "লাল লণ্ঠন (পর্ব ১)", title = "লাল লণ্ঠন (পর্ব ১)",
            concept = "দাদু, রিনি আর রাফি একটি প্রাচীন মানচিত্র আর লাল লণ্ঠনের রহস্য খুঁজে পায়।",
            moralOrEnding = "তারা বনের ভেতর কাঁপতে থাকা একটি রহস্যময় দরজা আবিষ্কার করে।",
            characters = cast, scenes = scenes,
            settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "thrill")
        )
        val directed = AiStoryDirector.directAndRepair(base).project
        return directed.copy(series = SeriesContinuityBuilder.initializeEpisode1Series(directed))
    }

    private fun buildSeriesEp2(ep1: CartoonProject, prompt: String): CartoonProject {
        val parsed = NaturalStoryPromptParser.parse(prompt)
        // Intentionally simulate AI returning brand-new temp IDs (`ai_new_*`) to PROVE AiStoryDirector remaps them cleanly!
        val genChars = listOf(
            CharacterProfile(id = "ai_new_1", name = "হাশেম দাদু", age = 68, gender = "male", voiceType = "elder", shirtColorHex = "#111111", outfitType = "casual"),
            CharacterProfile(id = "ai_new_2", name = "রিনি", age = 9, gender = "female", voiceType = "child", shirtColorHex = "#00FF00", outfitType = "casual"),
            CharacterProfile(id = "ai_new_3", name = "রাফি", age = 13, gender = "male", voiceType = "male", shirtColorHex = "#FF00FF", outfitType = "casual")
        )
        val ep2Scenes = listOf(
            Triple("portal", "পর্ব ২: দরজা খুলে গেল", "আগের পর্বের পর—রহস্যময় দরজাটা ধীরে ধীরে খুলে গেল!"),
            Triple("underground", "ভেতরে প্রাচীন গুহা", "দাদু, এই গুহার দেয়ালে আমাদের গ্রামের পুরোনো ছবি আঁকা!"),
            Triple("underground", "লাল লণ্ঠনের শক্তি", "লণ্ঠনের আলো পড়তেই কম্পাসের কাঁটা সোজা সিঁড়ির দিকে ঘুরল।"),
            Triple("observatory", "গুহার ওপর গোপন মানমন্দির", "আমরা মাটির নিচে থেকে প্রাচীন তারার মানমন্দিরে উঠে এসেছি!"),
            Triple("river", "নদীর পাড়ে নিরাপদ ফিরে আসা", "পূর্বপুরুষদের এই জ্ঞান আমরা পুরো গ্রামের সবার সাথে ভাগ করে নেব।"),
            Triple("village", "পর্ব ২ সমাপ্তি ও নতুন সূত্র", "সবাই খুশি, কিন্তু আকাশে আরও একটি অজানা চিহ্ন ভেসে উঠল!")
        ).mapIndexed { idx, (loc, title, text) ->
            val spk = genChars[idx % genChars.size]
            CartoonScene(
                id = "ep2_s${idx + 1}", sceneNumber = idx + 1, title = title,
                durationOverrideSec = 10f, locationId = loc,
                moodId = if (idx in 0..3) "night" else "morning",
                cameraAngle = if (idx == 0 || idx == 5) "wide" else "medium",
                cameraMovement = "dolly_in", bgmMood = if (idx in 0..3) "thrill" else "calm",
                sfxId = if (idx == 0) "door" else "none",
                castIds = genChars.map { it.id }, primarySpeakerId = spk.id,
                primaryAction = if (idx in listOf(0, 1, 2)) "point" else "walk",
                props = if (loc == "portal") listOf("door_mystery", "lantern", "compass") else listOf("lantern", "compass"),
                dialogues = listOf(DialogueLine(id = "ep2_d${idx + 1}", speakerId = spk.id, text = text, emotion = if (idx == 4) "happy" else "excited"))
            )
        }
        val rawEp2 = CartoonProject(
            id = "series_ep2", name = "লাল লণ্ঠন (পর্ব ২)", title = "লাল লণ্ঠন (পর্ব ২)",
            concept = prompt,
            aiConfig = parsed.config.copy(storyLengthMinutes = 1f, episodeNumber = 2, continueSeriesId = ep1.series?.seriesId.orEmpty()),
            series = SeriesContinuityBuilder.buildNextEpisodeInfo(ep1),
            characters = genChars, scenes = ep2Scenes,
            settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "thrill")
        )
        return AiStoryDirector.directAndRepair(rawEp2, previousEpisode = ep1).project
    }

    private fun buildVoice10CharactersDemo(): CartoonProject {
        val cast = listOf(
            CharacterProfile(id = "v01", name = "ছোট খোকা (৬)", age = 6, gender = "male", voiceType = "child", outfitType = "casual", shirtColorHex = "#3498DB", skinColorHex = "#E5B48D"),
            CharacterProfile(id = "v02", name = "কিশোর তপু (১৫)", age = 15, gender = "male", voiceType = "male", outfitType = "hoodie", shirtColorHex = "#1ABC9C", skinColorHex = "#DFAA80"),
            CharacterProfile(id = "v03", name = "যুবক সজীব (২৪)", age = 24, gender = "male", voiceType = "male", outfitType = "casual", shirtColorHex = "#2980B9", skinColorHex = "#DA9F74"),
            CharacterProfile(id = "v04", name = "মধ্যবয়স্ক করিম (৪৫)", age = 45, gender = "male", voiceType = "male", outfitType = "panjabi", shirtColorHex = "#5D6D7E", skinColorHex = "#D2986F", accessories = listOf("mustache")),
            CharacterProfile(id = "v05", name = "বৃদ্ধ দাদু (৭৪)", age = 74, gender = "male", voiceType = "elder", hairStyle = "cap", hairColorHex = "#E5E7E9", outfitType = "panjabi", shirtColorHex = "#F4F6F7", skinColorHex = "#D4A07A", accessories = listOf("glasses", "beard"), handItem = "stick"),
            CharacterProfile(id = "v06", name = "ছোট খুকি (৬)", age = 6, gender = "female", voiceType = "child", hairStyle = "long", outfitType = "frock", shirtColorHex = "#FF6B81", skinColorHex = "#EAC09C"),
            CharacterProfile(id = "v07", name = "কিশোরী তিশা (১৫)", age = 15, gender = "female", voiceType = "female", hairStyle = "long", outfitType = "casual", shirtColorHex = "#9B59B6", skinColorHex = "#E7BA94"),
            CharacterProfile(id = "v08", name = "যুবতী রিয়া (২৫)", age = 25, gender = "female", voiceType = "female", hairStyle = "bun", outfitType = "saree", shirtColorHex = "#E67E22", skinColorHex = "#E4B28B"),
            CharacterProfile(id = "v09", name = "মধ্যবয়স্ক মা (৪৪)", age = 44, gender = "female", voiceType = "female", hairStyle = "bun", outfitType = "saree", shirtColorHex = "#C0392B", skinColorHex = "#DEA981"),
            CharacterProfile(id = "v10", name = "বৃদ্ধা দাদি (৭৪)", age = 74, gender = "female", voiceType = "elder", hairStyle = "bun", hairColorHex = "#D7DBDD", outfitType = "saree", shirtColorHex = "#8E44AD", skinColorHex = "#D5A17C", accessories = listOf("glasses"))
        )
        val scenes = cast.mapIndexed { idx, ch ->
            val band = VoiceProfileResolver.resolveAgeBand(ch)
            CartoonScene(
                id = "vc_s${idx + 1}", sceneNumber = idx + 1,
                title = "${idx + 1}. ${ch.name} (${band.labelBn})",
                durationOverrideSec = 5f,
                locationId = if (idx % 2 == 0) "village" else "room",
                moodId = if (idx % 3 == 0) "morning" else "noon",
                cameraAngle = "closeup", cameraMovement = "dolly_in",
                bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf(ch.id), primarySpeakerId = ch.id, primaryAction = "talk",
                dialogues = listOf(
                    DialogueLine(
                        id = "vc_d${idx + 1}", speakerId = ch.id,
                        text = "আমি ${ch.name}—আমার কণ্ঠের ধরন ${band.labelBn}।",
                        emotion = "normal"
                    )
                )
            )
        }
        val raw = CartoonProject(
            id = "demo_voice_10", name = "১০ চরিত্রের আলাদা কণ্ঠ", title = "১০ চরিত্রের আলাদা কণ্ঠ",
            concept = "শিশু থেকে বৃদ্ধ—১০টি আলাদা বয়স ও লিঙ্গের চরিত্রের কণ্ঠ ডেমো।",
            characters = cast, scenes = scenes,
            settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "none")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    private fun buildEmotion14Demo(): CartoonProject {
        val hero = CharacterProfile(
            id = "emo_hero", name = "আরিফ", age = 22, gender = "male", voiceType = "male",
            personality = "অভিনয়দক্ষ তরুণ", hairStyle = "short", outfitType = "hoodie",
            shirtColorHex = "#2E86AB", pantsColorHex = "#2C3E50", skinColorHex = "#E2AE84"
        )
        val samples = listOf(
            "normal" to "স্বাভাবিক অবস্থায় আমি শান্তভাবে কথা বলছি।",
            "happy" to "আজ আমার মনটা দারুণ খুশি, সব কাজ সফল হয়েছে!",
            "sad" to "বন্ধু চলে যাওয়ায় আমার খুব মন খারাপ লাগছে।",
            "angry" to "এভাবে অন্যায় করা আমি একদম সহ্য করব না!",
            "fear" to "অন্ধকারে ওখানে কে দাঁড়িয়ে আছে? আমার ভয় লাগছে!",
            "surprise" to "ওরে বাপরে! আমি তো এমন চমক আশা করিনি!",
            "excited" to "দারুণ! আমরা প্রতিযোগিতায় প্রথম হয়েছি!",
            "nervous" to "ইয়ে... পরীক্ষাটা কেমন হবে ভেবে বুক ধুকপুক করছে।",
            "serious" to "মন দিয়ে শোনো, এই সিদ্ধান্তটা আমাদের সবার জন্য জরুরি।",
            "emotional" to "তোমাদের ভালোবাসার কথা ভেবে আমার চোখ ভিজে আসছে।",
            "whisper" to "চুপ, আস্তে বলো... কেউ যেন আমাদের কথা শুনতে না পায়।",
            "shouting" to "সরে যাও সবাই! সামনে থেকে দ্রুত সরে যাও!",
            "crying" to "আমি আর পারছি না... এত কষ্ট কীভাবে সইব?",
            "laughing" to "হা হা হা! এটা আজকের সবচেয়ে মজার কৌতুক!"
        )
        val scenes = samples.mapIndexed { idx, (emo, text) ->
            val act = when (emo) {
                "laughing" -> "laugh"
                "excited", "happy" -> "jump"
                "angry", "shouting" -> "point"
                "fear", "surprise" -> "react"
                else -> "talk"
            }
            CartoonScene(
                id = "em_s${idx + 1}", sceneNumber = idx + 1, title = "আবেগ: $emo",
                durationOverrideSec = 4f, locationId = "room",
                moodId = if (emo in listOf("fear", "whisper")) "night" else if (emo == "sad" || emo == "crying") "evening" else "morning",
                cameraAngle = "closeup", cameraMovement = "dolly_in",
                lighting = if (emo in listOf("angry", "shouting", "fear")) "dramatic" else if (emo == "emotional" || emo == "crying") "soft" else "natural",
                bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf(hero.id), primarySpeakerId = hero.id, primaryAction = act,
                dialogues = listOf(DialogueLine(id = "em_d${idx + 1}", speakerId = hero.id, text = text, emotion = emo))
            )
        }
        val raw = CartoonProject(
            id = "demo_emotions_14", name = "১৪টি আবেগ ও অভিনয় ডেমো", title = "১৪টি আবেগ ও অভিনয় ডেমো",
            concept = "একই চরিত্রের ১৪টি ভিন্ন আবেগ, মুখভঙ্গি ও কণ্ঠের ডেমো।",
            characters = listOf(hero), scenes = scenes,
            settings = ProjectSettings(aspectRatio = "16:9", captionOn = true, captionWordByWord = true, bgmMood = "none")
        )
        return AiStoryDirector.directAndRepair(raw).project
    }

    // -------------------------------------------------------------------------
    // REAL VIDEO RENDER + AUDIO FORMANT SYNTHESIS + FORENSIC ARTIFACT BUNDLE
    // -------------------------------------------------------------------------

    private fun renderAndSaveDemo(
        demoId: String,
        project: CartoonProject,
        previousEp: CartoonProject?,
        w: Int,
        h: Int,
        fps: Int,
        sheetCols: Int
    ): JSONObject {
        val dir = File(outRoot, demoId).apply { mkdirs() }
        val clipDir = File(dir, "clips").apply { mkdirs() }

        // 1. Generate distinct formant-synthesized vocal-cadence clip for every dialogue line
        val charMap = project.characters.associateBy { it.id }
        val enrichedScenes = project.scenes.map { sc ->
            val dur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            val updatedDialogues = sc.dialogues.map { dl ->
                val spk = charMap[dl.speakerId] ?: project.characters.first()
                val profile = VoiceProfileResolver.resolveProfile(spk)
                val emotion = VoiceProfileResolver.resolveEmotion(dl.emotion)
                val plan = VoiceProfileResolver.buildDeliveryPlan(
                    character = spk,
                    emotionRaw = dl.emotion,
                    locationId = sc.locationId,
                    narrationMode = sc.narrationMode
                )
                val clipDur = (dur * 0.72f * plan.effectiveSpeed.coerceIn(0.6f, 1.4f)).coerceIn(1.5f, dur * 0.85f)
                val wavFile = File(clipDir, "${sc.id}_${dl.id}.wav")
                writeVocalFormantWav(wavFile, dl.text, clipDur, plan.effectivePitch, plan.effectiveResonance, plan.effectiveToneWarmth, plan.effectiveEnergy, plan.effectiveSpeed, emotion, sampleRate)
                dl.copy(audioPath = wavFile.absolutePath, audioDurationSec = clipDur)
            }
            sc.copy(dialogues = updatedDialogues)
        }
        val finalProject = project.copy(scenes = enrichedScenes)
        val totalDurSec = finalProject.totalDurationSec

        // 2. Mix audio via Golpokar's REAL AudioMixRenderer (dialogue + BGM + ambient + SFX + ducking)
        val mixResult = AudioMixRenderer.mixProjectToPcm16(finalProject, sampleRate)
        val mixedWav = File(dir, "${demoId}_mix.wav")
        writePcm16Wav(mixedWav, mixResult.samples, sampleRate)

        // 3. Render real NATIVE Skia frames into ffmpeg -> H.264/AAC MP4
        val mp4File = File(dir, "${demoId}.mp4")
        val ffCmd = listOf(
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", verifiedPixFmt, "-s", "${w}x${h}", "-r", "$fps", "-i", "-",
            "-i", mixedWav.absolutePath,
            "-c:v", "libx264", "-preset", "ultrafast", "-crf", "24", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart",
            "-shortest", mp4File.absolutePath
        )
        val proc = ProcessBuilder(ffCmd).redirectErrorStream(true).start()
        val ffOut = BufferedOutputStream(proc.outputStream, 1024 * 1024)

        val frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBmp)
        val byteBuf = ByteBuffer.allocate(w * h * 4)

        val sceneCount = finalProject.scenes.size
        val rows = ((sceneCount + sheetCols - 1) / sheetCols).coerceAtLeast(1)
        val cellW = 320
        val cellH = 180
        val sheetBmp = Bitmap.createBitmap(sheetCols * cellW, rows * cellH, Bitmap.Config.ARGB_8888)
        val sheetCanvas = Canvas(sheetBmp)
        sheetCanvas.drawColor(Color.rgb(16, 18, 28))
        val tagBg = Paint().apply { color = Color.argb(190, 0, 0, 0) }
        val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 15f
            typeface = Typeface.create(bnTypeface, Typeface.BOLD)
        }

        val frameColors = IntArray(sceneCount)
        val frameMotions = DoubleArray(sceneCount)
        var thumbSaved = false

        try {
            finalProject.scenes.forEachIndexed { idx, sc ->
                val dur = sc.effectiveDurationSec(finalProject.settings.secondsPerChar)
                val frames = (dur * fps).toInt().coerceAtLeast(1)
                val keyF = (frames * 0.42f).toInt().coerceIn(0, frames - 1)
                val motF = (frames * 0.72f).toInt().coerceIn(0, frames - 1)
                var snapA: Bitmap? = null
                var snapB: Bitmap? = null

                for (f in 0 until frames) {
                    val localT = f.toFloat() / fps.toFloat()
                    CartoonCanvasRenderer.renderFrame(
                        frameCanvas, w, h, finalProject, sc, localT, dur,
                        captionOverride = true, bengaliTypeface = bnTypeface
                    )
                    byteBuf.clear()
                    frameBmp.copyPixelsToBuffer(byteBuf)
                    ffOut.write(byteBuf.array())

                    if (f == keyF) {
                        snapA = frameBmp.copy(Bitmap.Config.ARGB_8888, false)
                        val scaled = Bitmap.createScaledBitmap(frameBmp, cellW, cellH, true)
                        val cx = (idx % sheetCols) * cellW.toFloat()
                        val cy = (idx / sheetCols) * cellH.toFloat()
                        sheetCanvas.drawBitmap(scaled, cx, cy, null)
                        sheetCanvas.drawRect(cx + 3f, cy + 3f, cx + 220f, cy + 24f, tagBg)
                        sheetCanvas.drawText("S${sc.sceneNumber} ${sc.locationId}/${sc.moodId}", cx + 8f, cy + 19f, tagText)
                        scaled.recycle()

                        if (!thumbSaved && idx == (sceneCount / 4).coerceAtLeast(0)) {
                            FileOutputStream(File(dir, "thumbnail.png")).use {
                                frameBmp.compress(Bitmap.CompressFormat.PNG, 92, it)
                            }
                            thumbSaved = true
                        }
                    }
                    if (f == motF) {
                        snapB = frameBmp.copy(Bitmap.Config.ARGB_8888, false)
                    }
                }
                val a = snapA!!
                val b = snapB ?: a
                val set = HashSet<Int>()
                for (y in 0 until h step 14) for (x in 0 until w step 14) set.add(a.getPixel(x, y))
                frameColors[idx] = set.size
                frameMotions[idx] = diffFraction(a, b)
                assertTrue("$demoId scene ${sc.sceneNumber} blank (${set.size} colors)", set.size > 12)
                snapB?.recycle()
                a.recycle()
            }
            ffOut.flush()
            ffOut.close()
        } finally {
            frameBmp.recycle()
        }

        val ffLog = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        assertEquals("$demoId ffmpeg failed ($exitCode): $ffLog", 0, exitCode)
        assertTrue("$demoId mp4 missing/empty", mp4File.exists() && mp4File.length() > 10_000L)

        // Save contact sheet
        val sheetFile = File(dir, "contact_sheet.png")
        FileOutputStream(sheetFile).use { sheetBmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        sheetBmp.recycle()

        // 4. Write all companion artifacts
        val scriptMd = buildString {
            appendLine("# ${finalProject.title}")
            appendLine("Duration: ${"%.1f".format(totalDurSec)}s | Scenes: ${finalProject.scenes.size} | Aspect: ${finalProject.settings.aspectRatio}")
            appendLine()
            finalProject.scenes.forEach { sc ->
                appendLine("## Scene ${sc.sceneNumber}: ${sc.title} (${sc.locationId}/${sc.moodId}, cam=${sc.cameraAngle}/${sc.cameraMovement}, bgm=${sc.bgmMood}, amb=${sc.ambientSound}, sfx=${sc.sfxId})")
                sc.dialogues.forEach { dl ->
                    val spk = charMap[dl.speakerId]?.name ?: dl.speakerId
                    appendLine("- **$spk** [${dl.emotion}]: ${dl.text}")
                }
                appendLine()
            }
        }
        File(dir, "story_script.md").writeText(scriptMd)

        val charArr = JSONArray().apply {
            finalProject.characters.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id); put("name", c.name); put("age", c.age)
                    put("gender", c.gender); put("outfit", c.outfitType); put("shirtColor", c.shirtColorHex)
                    put("voiceId", c.voiceId); put("voiceType", c.voiceType)
                    put("voicePitch", c.voicePitch.toDouble()); put("voiceSpeed", c.voiceSpeed.toDouble())
                })
            }
        }
        File(dir, "characters.json").writeText(charArr.toString(2))

        val voiceArr = JSONArray().apply {
            finalProject.characters.forEach { c ->
                val prof = VoiceProfileResolver.resolveProfile(c)
                put(JSONObject().apply {
                    put("characterId", c.id); put("name", c.name); put("voiceId", c.voiceId)
                    put("ageBand", prof.ageBand.id); put("ageBandBn", prof.ageBand.labelBn)
                    put("pitch", prof.pitch.toDouble()); put("speed", prof.speed.toDouble())
                    put("resonance", prof.resonance.toDouble()); put("toneWarmth", prof.toneWarmth.toDouble())
                })
            }
        }
        File(dir, "voice_mapping.json").writeText(voiceArr.toString(2))

        val timeline = AuthoritativeTimelineBuilder.build(finalProject)
        val sceneByNum = finalProject.scenes.associateBy { it.sceneNumber }
        val sceneTl = JSONArray().apply {
            timeline.scenes.forEach { ts ->
                val srcSc = sceneByNum[ts.sceneNumber]
                put(JSONObject().apply {
                    put("sceneNumber", ts.sceneNumber); put("title", srcSc?.title.orEmpty())
                    put("startSec", ts.startSec.toDouble()); put("endSec", ts.endSec.toDouble())
                    put("locationId", srcSc?.locationId.orEmpty()); put("moodId", ts.moodId)
                })
            }
        }
        File(dir, "scene_timeline.json").writeText(sceneTl.toString(2))

        val audioTl = JSONArray().apply {
            timeline.allDialogues.forEach { td ->
                put(JSONObject().apply {
                    put("sceneNumber", td.sceneNumber); put("speaker", td.characterName)
                    put("voiceId", td.voiceId); put("startSec", td.audioStartSec.toDouble()); put("endSec", td.audioEndSec.toDouble())
                    put("emotion", td.emotion)
                })
            }
        }
        File(dir, "audio_timeline.json").writeText(audioTl.toString(2))

        val qc = QualityCheckEngine.inspectProject(finalProject)
        val audit = StoryConsistencyAuditor.audit(finalProject)
        val lockOk = Mp4VideoExporter.validateCharacterVoiceLock(finalProject).isSuccess
        val codecCheck = ProjectCodec.fromJson(ProjectCodec.toJson(finalProject))

        val report = JSONObject().apply {
            put("demoId", demoId)
            put("title", finalProject.title)
            put("mp4Path", mp4File.absolutePath)
            put("mp4Bytes", mp4File.length())
            put("durationSec", totalDurSec.toDouble())
            put("sceneCount", finalProject.scenes.size)
            put("fps", fps)
            put("resolution", "${w}x${h}")
            put("pixelFormatVerified", verifiedPixFmt)
            put("uniqueVoiceIds", finalProject.characters.map { it.voiceId }.distinct().size)
            put("characterCount", finalProject.characters.size)
            put("orphanSpeakers", timeline.orphanSpeakerCount)
            put("timelineOverlaps", timeline.overlapCount)
            put("timelineGaps", timeline.timelineGapCount)
            put("qcScore", qc.score)
            put("consistencyBlocked", audit.isBlocked)
            put("consistencyBlockers", JSONArray(audit.blockingReasons))
            put("voiceLockPassed", lockOk)
            put("projectCodecRoundTripOk", codecCheck != null)
            put("minSceneColors", frameColors.minOrNull() ?: 0)
            put("avgSceneMotionDiff", frameMotions.average())
            put("audioSourceHonesty", "SYNTHETIC_FORMANT_VOCAL_TRACT (not live Android Bangla TTS)")
            put("storySourceHonesty", "STRUCTURED_DEMO_SCRIPT_VIA_REAL_PARSER_AND_DIRECTOR (not live Gemini)")
            put("videoEncoderHonesty", "HOST_FFMPEG_H264_AAC (not Android hardware MediaCodec)")
            if (previousEp != null) {
                put("continuedFromSeriesId", previousEp.series?.seriesId.orEmpty())
                put("episodeNumber", finalProject.series?.episodeNumber ?: 0)
            }
        }
        File(dir, "quality_report.json").writeText(report.toString(2))
        println("SAVED_DEMO: $demoId (${mp4File.length()} bytes, ${totalDurSec}s, blockers=${audit.blockingReasons.size}, qc=${qc.score})")
        return report
    }

    private fun writeVocalFormantWav(
        file: File,
        text: String,
        durSec: Float,
        pitch: Float,
        resonance: Float,
        toneWarmth: Float,
        energy: Float,
        speed: Float,
        emotion: VoiceEmotion,
        sr: Int
    ) {
        val n = (durSec * sr).toInt().coerceAtLeast(sr / 2)
        val pcm = ShortArray(n)
        // Distinct fundamental frequency + formant ratios per age/gender/emotion!
        val baseF0 = (138.0 * pitch.coerceIn(0.60f, 1.85f))
        val f1 = (500.0 / resonance.coerceIn(0.65f, 1.50f))
        val f2 = (1450.0 / resonance.coerceIn(0.65f, 1.50f)) * (1.0 + toneWarmth * 0.14)
        val syllableHz = (3.8 * speed.coerceIn(0.7f, 1.4f))
        val wordCount = text.trim().split(Regex("\\s+")).size.coerceAtLeast(3)
        var phase = 0.0
        var phase2 = 0.0
        var phase3 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val contour = 1.0 + 0.08 * sin(2.0 * PI * 1.15 * t) + (if (emotion == VoiceEmotion.EXCITED || emotion == VoiceEmotion.SURPRISE) 0.12 * (t / durSec) else -0.05 * (t / durSec))
            val vibrato = if (emotion == VoiceEmotion.CRYING || emotion == VoiceEmotion.FEAR) 1.0 + 0.03 * sin(2.0 * PI * 6.0 * t) else 1.0
            val instF0 = baseF0 * contour * vibrato
            phase += 2.0 * PI * instF0 / sr
            phase2 += 2.0 * PI * f1 / sr
            phase3 += 2.0 * PI * f2 / sr
            val sylGate = ((sin(2.0 * PI * syllableHz * t) + 0.35) / 1.35).coerceIn(0.0, 1.0)
            val wordPause = if (((t * wordCount / durSec) % 1.0) > 0.88) 0.08 else 1.0
            val fade = when {
                t < 0.04 -> t / 0.04
                t > durSec - 0.06 -> ((durSec - t) / 0.06).coerceIn(0.0, 1.0)
                else -> 1.0
            }
            val whisperNoise = if (emotion == VoiceEmotion.WHISPER) ((i * 1103515245 + 12345) and 0x7FFF).toDouble() / 16384.0 - 1.0 else 0.0
            val voiced = 0.45 * sin(phase) + 0.32 * sin(phase2) * (0.5 + 0.5 * sin(phase)) + 0.23 * sin(phase3) * (0.5 + 0.5 * sin(phase))
            val sample = if (emotion == VoiceEmotion.WHISPER) {
                (0.35 * voiced + 0.65 * whisperNoise) * sylGate * wordPause * fade * 0.45
            } else {
                voiced * sylGate * wordPause * fade * 0.58 * energy.coerceIn(0.55f, 1.35f) * emotion.gainScale.coerceIn(0.45f, 1.25f)
            }
            pcm[i] = (sample.coerceIn(-0.98, 0.98) * 32767.0).toInt().toShort()
        }
        writePcm16Wav(file, pcm, sr)
    }

    private fun writePcm16Wav(file: File, pcm: ShortArray, sr: Int) {
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sr)
            putInt(sr * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { out ->
            out.write(header)
            val data = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            pcm.forEach { data.putShort(it) }
            out.write(data.array())
        }
    }

    private fun diffFraction(a: Bitmap, b: Bitmap): Double {
        var changed = 0
        var total = 0
        for (y in 0 until a.height step 8) {
            for (x in 0 until a.width step 8) {
                total++
                val pa = a.getPixel(x, y)
                val pb = b.getPixel(x, y)
                val d = abs(Color.red(pa) - Color.red(pb)) + abs(Color.green(pa) - Color.green(pb)) + abs(Color.blue(pa) - Color.blue(pb))
                if (d > 18) changed++
            }
        }
        return if (total == 0) 0.0 else changed.toDouble() / total.toDouble()
    }

    private fun resolveWorkspaceRoot(): File {
        val cands = listOf(File("."), File(".."), File("/app/applet"))
        return (cands.firstOrNull { File(it, "settings.gradle.kts").exists() } ?: File(".")).canonicalFile
    }
}
