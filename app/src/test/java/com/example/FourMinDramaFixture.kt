package com.example

import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.LockedCharacterSpec
import com.example.domain.LockedScenePlan
import com.example.domain.ProjectSettings
import com.example.domain.StoryPlan

/**
 * Brand-new 4-minute (240.0s, 24 scenes) continuous Bangla cartoon drama:
 * "হারানো লাল লণ্ঠনের রহস্য" (The Mystery of the Lost Red Lantern)
 *
 * Includes 5 distinct demographic characters with unique voice profiles:
 *  - Adult Male: রফিক (38, male, pitch 0.90, speed 0.97)
 *  - Adult Female: সালমা (34, female, pitch 1.14, speed 0.98)
 *  - Young Boy: তামিম (10, child, pitch 1.24, speed 1.04)
 *  - Young Girl: রিনি (8, child, pitch 1.38, speed 1.06)
 *  - Elderly Male: হাশেম দাদু (68, elder, pitch 0.76, speed 0.86)
 */
object FourMinDramaFixture {

    data class VoiceSpec(
        val characterId: String,
        val roleLabelBn: String,
        val targetF0Hz: Double,
        val formant1Hz: Double,
        val formant2Hz: Double,
        val warmthGain: Float
    )

    val voiceSpecs: Map<String, VoiceSpec> = mapOf(
        "ch_rafik" to VoiceSpec("ch_rafik", "প্রাপ্তবয়স্ক পুরুষ (বাবা)", 130.0, 520.0, 1480.0, 0.92f),
        "ch_salma" to VoiceSpec("ch_salma", "প্রাপ্তবয়স্ক নারী (মা)", 218.0, 680.0, 1950.0, 0.90f),
        "ch_tamim" to VoiceSpec("ch_tamim", "ছেলে শিশু", 272.0, 790.0, 2260.0, 0.88f),
        "ch_rini" to VoiceSpec("ch_rini", "মেয়ে শিশু", 336.0, 900.0, 2580.0, 0.86f),
        "ch_hashem" to VoiceSpec("ch_hashem", "বয়স্ক পুরুষ (দাদু)", 104.0, 440.0, 1280.0, 0.94f)
    )

    data class SceneSeed(
        val number: Int,
        val act: String,
        val title: String,
        val targetDurSec: Float,
        val locationId: String,
        val moodId: String,
        val lighting: String,
        val props: List<String>,
        val castIds: List<String>,
        val poses: Map<String, String>,
        val startX: Map<String, Float>,
        val endX: Map<String, Float>,
        val primarySpeakerId: String,
        val primaryAction: String,
        val cameraAngle: String,
        val cameraMovement: String,
        val cameraZoom: Float,
        val transition: String,
        val filter: String,
        val sfxId: String,
        val bgmMood: String,
        val ambientSound: String,
        val sceneRole: String,
        val continuityNote: String,
        val lines: List<Triple<String, String, String>> // speakerId, emotion, text
    )

    fun characters(): List<CharacterProfile> = listOf(
        CharacterProfile(
            id = "ch_rafik",
            name = "রফিক",
            age = 38,
            gender = "male",
            species = "human",
            personality = "সাহসী, দায়িত্বশীল ও শান্ত পিতা",
            bodyType = 1.05f,
            heightScale = 1.02f,
            faceStyle = "serious",
            hairStyle = "short",
            hairColorHex = "#1E1E1E",
            skinColorHex = "#C68642",
            outfitType = "casual",
            shirtColorHex = "#2F5D8A",
            pantsColorHex = "#2D3436",
            accessories = listOf("mustache"),
            handItem = "none",
            voiceType = "male",
            voiceId = "vp_rafik_adult_male",
            voicePitch = 0.90f,
            voiceSpeed = 0.97f,
            speakingStyle = "দৃঢ় ও নির্ভরযোগ্য পুরুষ কণ্ঠ",
            emotionStyle = "দায়িত্বশীল ও আশ্বস্তকারী",
            description = "শিমুলতলী গ্রামের স্কুলশিক্ষক ও পরিবারের অভিভাবক"
        ),
        CharacterProfile(
            id = "ch_salma",
            name = "সালমা",
            age = 34,
            gender = "female",
            species = "human",
            personality = "মমতাময়ী, ধৈর্যশীল ও বুদ্ধিমতী মা",
            bodyType = 0.95f,
            heightScale = 0.95f,
            faceStyle = "friendly",
            hairStyle = "bun",
            hairColorHex = "#1F1B18",
            skinColorHex = "#E0AC82",
            outfitType = "saree",
            shirtColorHex = "#C0392B",
            pantsColorHex = "#922B21",
            accessories = emptyList(),
            handItem = "none",
            voiceType = "female",
            voiceId = "vp_salma_adult_female",
            voicePitch = 1.14f,
            voiceSpeed = 0.98f,
            speakingStyle = "কোমল, স্পষ্ট ও মমতাময়ী নারী কণ্ঠ",
            emotionStyle = "স্নেহশীল ও সান্ত্বনাদায়ী",
            description = "পরিবারের যত্নশীল ও প্রজ্ঞাবান মা"
        ),
        CharacterProfile(
            id = "ch_tamim",
            name = "তামিম",
            age = 10,
            gender = "child",
            species = "cartoon",
            personality = "উদ্যমী, কৌতূহলী ও সাহসী ভাই",
            bodyType = 0.92f,
            heightScale = 0.78f,
            faceStyle = "cute",
            hairStyle = "short",
            hairColorHex = "#1F1F1F",
            skinColorHex = "#D49B6A",
            outfitType = "casual",
            shirtColorHex = "#2E86DE",
            pantsColorHex = "#2C3E50",
            accessories = emptyList(),
            handItem = "book",
            voiceType = "child",
            voiceId = "vp_tamim_young_boy",
            voicePitch = 1.24f,
            voiceSpeed = 1.04f,
            speakingStyle = "চটপটে ও উচ্ছ্বসিত ছেলে শিশুর কণ্ঠ",
            emotionStyle = "উৎসাহী ও সাহসী",
            description = "চতুর্থ শ্রেণির ছাত্র, রিনির বড় ভাই"
        ),
        CharacterProfile(
            id = "ch_rini",
            name = "রিনি",
            age = 8,
            gender = "child",
            species = "cartoon",
            personality = "চঞ্চল, সূক্ষ্মদর্শী ও মিষ্টি বোন",
            bodyType = 0.88f,
            heightScale = 0.72f,
            faceStyle = "cute",
            hairStyle = "long",
            hairColorHex = "#261B15",
            skinColorHex = "#E5B48D",
            outfitType = "frock",
            shirtColorHex = "#E05263",
            pantsColorHex = "#2B3A67",
            accessories = emptyList(),
            handItem = "none",
            voiceType = "child",
            voiceId = "vp_rini_young_girl",
            voicePitch = 1.38f,
            voiceSpeed = 1.06f,
            speakingStyle = "মিষ্টি, উঁচু ও প্রাণবন্ত মেয়ে শিশুর কণ্ঠ",
            emotionStyle = "কৌতূহলী ও আবেগী",
            description = "দ্বিতীয় শ্রেণির ছাত্রী, দারুণ পর্যবেক্ষণশক্তি"
        ),
        CharacterProfile(
            id = "ch_hashem",
            name = "হাশেম দাদু",
            age = 68,
            gender = "male",
            species = "human",
            personality = "জ্ঞানী, আবেগপ্রবণ ও স্নেহময় প্রবীণ",
            bodyType = 0.96f,
            heightScale = 0.94f,
            faceStyle = "wise",
            hairStyle = "cap",
            hairColorHex = "#CCCCCC",
            skinColorHex = "#C68642",
            outfitType = "panjabi",
            shirtColorHex = "#F5F5F5",
            pantsColorHex = "#DCDCDC",
            accessories = listOf("glasses", "mustache", "beard"),
            handItem = "stick",
            voiceType = "elder",
            voiceId = "vp_hashem_elder_male",
            voicePitch = 0.76f,
            voiceSpeed = 0.86f,
            speakingStyle = "ধীর, ভারী ও স্নেহভরা বয়স্ক কণ্ঠ",
            emotionStyle = "অভিজ্ঞ ও হৃদয়স্পর্শী",
            description = "পরিবারের প্রবীণ দাদু, লাল লণ্ঠনের সংরক্ষক"
        )
    )

    // Sum of targetDurSec = EXACTLY 240.0 seconds (4 minutes 0 seconds)!
    val seeds: List<SceneSeed> = listOf(
        // ACT 1: BEGINNING & CHARACTER INTRODUCTION (0s - 30s)
        SceneSeed(
            1, "শুরু", "ভোরের শিমুলতলী গ্রাম", 10f, "village", "morning", "golden",
            listOf("lantern", "plant", "well"), listOf("ch_hashem", "ch_salma", "ch_rafik"),
            mapOf("ch_hashem" to "wave", "ch_salma" to "smile", "ch_rafik" to "stand"),
            mapOf("ch_hashem" to 0.28f, "ch_salma" to 0.56f, "ch_rafik" to 0.78f),
            mapOf("ch_hashem" to 0.30f, "ch_salma" to 0.56f, "ch_rafik" to 0.76f),
            "ch_hashem", "wave", "establishing", "zoom_in", 1.04f, "fade", "warm",
            "chime", "folk", "birds", "hook", "সকালের আলোতে পরিবারের পরিচয় ও লাল লণ্ঠনের প্রতিষ্ঠা।",
            listOf(
                Triple("ch_hashem", "happy", "সুপ্রভাত! আজ আমাদের শিমুলতলী গ্রামে নৌকা উৎসব।"),
                Triple("ch_salma", "happy", "সবাই উঠে পড়ো, উঠান আলো হয়ে গেছে।")
            )
        ),
        SceneSeed(
            2, "শুরু", "লাল লণ্ঠনের গল্প", 10f, "porch", "morning", "soft",
            listOf("lantern", "chair", "plant"), listOf("ch_hashem", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "talk", "ch_tamim" to "look", "ch_rini" to "smile"),
            mapOf("ch_hashem" to 0.28f, "ch_tamim" to 0.56f, "ch_rini" to 0.76f),
            mapOf("ch_hashem" to 0.28f, "ch_tamim" to 0.55f, "ch_rini" to 0.74f),
            "ch_hashem", "talk", "medium", "dolly_in", 1.12f, "crossfade", "warm",
            "ding", "calm", "birds", "story", "দাদু তার ভাইয়ের স্মৃতির লাল লণ্ঠন দুই নাতি-নাতনিকে দেখান।",
            listOf(
                Triple("ch_tamim", "excited", "দাদু, এই লাল লণ্ঠনটা খুব সুন্দর জ্বলে!"),
                Triple("ch_hashem", "calm", "এটা আমার ভাইয়ের স্মৃতি, যত্নে রেখো।")
            )
        ),
        SceneSeed(
            3, "পরিচিতি", "সকালে যাওয়ার প্রস্তুতি", 10f, "village", "morning", "natural",
            listOf("lantern", "plant", "chair"), listOf("ch_rafik", "ch_salma", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "talk", "ch_salma" to "wave", "ch_tamim" to "walk", "ch_rini" to "wave"),
            mapOf("ch_rafik" to 0.20f, "ch_salma" to 0.42f, "ch_tamim" to 0.64f, "ch_rini" to 0.82f),
            mapOf("ch_rafik" to 0.26f, "ch_salma" to 0.42f, "ch_tamim" to 0.70f, "ch_rini" to 0.85f),
            "ch_rafik", "talk", "wide", "pan_right", 1.02f, "slide", "none",
            "footsteps", "fun", "birds", "story", "লণ্ঠন বারান্দায় রেখে বাবা ও দুই সন্তান স্কুলের পথে রওনা হয়।",
            listOf(
                Triple("ch_rafik", "happy", "তামিম, রিনি, তাড়াতাড়ি তৈরি হও, দেরি হচ্ছে।"),
                Triple("ch_rini", "happy", "মা, বিকেলে আমরা লণ্ঠন সাজাবো।")
            )
        ),

        // ACT 2: SCHOOL & MAIN PROBLEM (30s - 60s)
        SceneSeed(
            4, "উন্নয়ন", "গ্রামের রাস্তায় যাত্রা", 10f, "vroad", "morning", "natural",
            listOf("plant"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "walk", "ch_tamim" to "walk", "ch_rini" to "walk"),
            mapOf("ch_rafik" to 0.20f, "ch_tamim" to 0.45f, "ch_rini" to 0.65f),
            mapOf("ch_rafik" to 0.36f, "ch_salma" to 0.50f, "ch_tamim" to 0.60f, "ch_rini" to 0.80f),
            "ch_tamim", "walk", "side_track", "tracking", 1.06f, "crossfade", "none",
            "footsteps", "fun", "wind", "story", "গ্রামের রাস্তা ধরে স্কুলের দিকে হাঁটা।",
            listOf(
                Triple("ch_tamim", "happy", "আজ সবাই মিলে উৎসবের গান শিখবো।"),
                Triple("ch_rafik", "calm", "হ্যাঁ, আর বিকেলে ঘাটে আলো জ্বালাবো।")
            )
        ),
        SceneSeed(
            5, "উন্নয়ন", "স্কুলের শ্রেণিকক্ষে", 10f, "classroom", "noon", "soft",
            listOf("table", "chair", "book_magic"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "point", "ch_tamim" to "clap", "ch_rini" to "smile"),
            mapOf("ch_rafik" to 0.28f, "ch_tamim" to 0.56f, "ch_rini" to 0.78f),
            mapOf("ch_rafik" to 0.28f, "ch_tamim" to 0.56f, "ch_rini" to 0.78f),
            "ch_rafik", "point", "medium", "static", 1.08f, "fade", "none",
            "bell", "calm", "school", "story", "স্কুলের শ্রেণিকক্ষে উৎসবের দায়িত্ব বণ্টন।",
            listOf(
                Triple("ch_rafik", "excited", "আজকের উৎসবে আমাদের লাল লণ্ঠনই পথ দেখাবে।"),
                Triple("ch_rini", "excited", "আমি সবাইকে দাদুর গল্প বলবো!")
            )
        ),
        SceneSeed(
            6, "সমস্যা", "বারান্দা থেকে উধাও লণ্ঠন", 10f, "porch", "evening", "golden",
            listOf("chair", "plant"), listOf("ch_hashem", "ch_salma", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "surprise", "ch_salma" to "surprise", "ch_tamim" to "look", "ch_rini" to "surprise"),
            mapOf("ch_hashem" to 0.24f, "ch_salma" to 0.43f, "ch_tamim" to 0.62f, "ch_rini" to 0.80f),
            mapOf("ch_hashem" to 0.26f, "ch_salma" to 0.44f, "ch_tamim" to 0.61f, "ch_rini" to 0.78f),
            "ch_hashem", "surprise", "medium", "zoom_in", 1.06f, "zoom", "warm",
            "pop", "thrill", "wind", "mystery_clue", "বিকেলে ফিরে এসে দেখা যায় বারান্দার লাল লণ্ঠন নেই!",
            listOf(
                Triple("ch_hashem", "surprise", "হায়! বারান্দায় আমার লাল লণ্ঠনটা নেই কেন?"),
                Triple("ch_salma", "scared", "দরজার পাশেও তো রাখিনি, কোথায় গেল?")
            )
        ),

        // ACT 3: STORY DEVELOPMENT & CLUE HUNT (60s - 110s)
        SceneSeed(
            7, "খোঁজ", "ঘরের ভেতরে তল্লাশি", 10f, "room", "evening", "soft",
            listOf("table", "chair", "door_mystery"), listOf("ch_rafik", "ch_salma", "ch_tamim"),
            mapOf("ch_rafik" to "point", "ch_salma" to "look", "ch_tamim" to "walk"),
            mapOf("ch_rafik" to 0.26f, "ch_salma" to 0.52f, "ch_tamim" to 0.74f),
            mapOf("ch_rafik" to 0.30f, "ch_salma" to 0.52f, "ch_tamim" to 0.70f),
            "ch_rafik", "point", "medium", "pan_left", 1.06f, "slide", "none",
            "door", "thrill", "room", "mystery_clue", "ঘরের ভেতর দরজা ও টেবিলের আশপাশে খুঁজেও লণ্ঠন মেলেনি।",
            listOf(
                Triple("ch_rafik", "serious", "ঘরের ভেতরে কোথাও নেই, দরজা খুলে দেখি।"),
                Triple("ch_tamim", "confused", "তাহলে কি ঝোড়ো বাতাসে পড়ে গেল?")
            )
        ),
        SceneSeed(
            8, "খোঁজ", "রাস্তায় কাদার পায়ের ছাপ", 10f, "vroad", "evening", "cool",
            listOf("plant"), listOf("ch_tamim", "ch_rini", "ch_rafik"),
            mapOf("ch_tamim" to "point", "ch_rini" to "look", "ch_rafik" to "walk"),
            mapOf("ch_tamim" to 0.32f, "ch_rini" to 0.54f, "ch_rafik" to 0.76f),
            mapOf("ch_tamim" to 0.36f, "ch_rini" to 0.58f, "ch_rafik" to 0.72f),
            "ch_rini", "point", "wide", "tracking", 1.05f, "crossfade", "cool",
            "footsteps", "thrill", "wind", "mystery_clue", "রিনি রাস্তায় ছোট কাদার ছাপ ও একটা সূত্র খুঁজে পায়।",
            listOf(
                Triple("ch_rini", "surprise", "দাদাভাই দেখো, রাস্তায় নতুন চাকার দাগ!"),
                Triple("ch_tamim", "serious", "চলো, এই দাগ ধরে বটগাছের দিকে যাই।")
            )
        ),
        SceneSeed(
            9, "খোঁজ", "হঠাৎ নেমে এল বৃষ্টি", 10f, "vroad", "rain", "cool",
            listOf("plant"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "walk", "ch_tamim" to "run", "ch_rini" to "run"),
            mapOf("ch_rafik" to 0.22f, "ch_tamim" to 0.48f, "ch_rini" to 0.68f),
            mapOf("ch_rafik" to 0.34f, "ch_tamim" to 0.62f, "ch_rini" to 0.80f),
            "ch_rafik", "run", "action", "front_track", 1.08f, "crossfade", "cool",
            "whoosh", "thrill", "rain", "story", "আকস্মিক বৃষ্টি ও ঝোড়ো হাওয়া খোঁজকে কঠিন করে তোলে।",
            listOf(
                Triple("ch_rafik", "serious", "বৃষ্টি নামছে! দ্রুত বটগাছের নিচে চলো!"),
                Triple("ch_tamim", "scared", "জল জমে গেলে দাগগুলো মুছে যাবে!")
            )
        ),
        SceneSeed(
            10, "খোঁজ", "বটগাছের তলায় লাল ফিতা", 10f, "tree", "rain", "dramatic",
            listOf("plant"), listOf("ch_rini", "ch_tamim", "ch_rafik"),
            mapOf("ch_rini" to "point", "ch_tamim" to "surprise", "ch_rafik" to "look"),
            mapOf("ch_rini" to 0.30f, "ch_tamim" to 0.56f, "ch_rafik" to 0.78f),
            mapOf("ch_rini" to 0.32f, "ch_tamim" to 0.56f, "ch_rafik" to 0.76f),
            "ch_rini", "point", "closeup", "dolly_in", 1.20f, "zoom", "cool",
            "ding", "thrill", "rain", "mystery_clue", "বটগাছের ডালে আটকে থাকা লণ্ঠনের লাল ফিতা উদ্ধার।",
            listOf(
                Triple("ch_rini", "excited", "এই তো লণ্ঠনের সেই লাল ফিতা এখানে আটকে!"),
                Triple("ch_rafik", "serious", "তার মানে বাতাসে ওটা সামনের পথ দিয়ে উড়ে গেছে।")
            )
        ),
        SceneSeed(
            11, "খোঁজ", "গ্রামে ফিরে খবর দেওয়া", 10f, "village", "rain", "cool",
            listOf("well", "plant"), listOf("ch_rafik", "ch_salma", "ch_hashem", "ch_tamim"),
            mapOf("ch_rafik" to "walk", "ch_salma" to "look", "ch_hashem" to "stand", "ch_tamim" to "walk"),
            mapOf("ch_rafik" to 0.24f, "ch_salma" to 0.48f, "ch_hashem" to 0.72f, "ch_tamim" to 0.86f),
            mapOf("ch_rafik" to 0.30f, "ch_salma" to 0.48f, "ch_hashem" to 0.70f, "ch_tamim" to 0.84f),
            "ch_salma", "walk", "wide", "pan_right", 1.04f, "fade", "cool",
            "footsteps", "calm", "rain", "story", "সবাইকে সূত্র জানিয়ে একটু শ্বাস নেওয়ার জন্য বারান্দায় ফেরা।",
            listOf(
                Triple("ch_salma", "scared", "বৃষ্টিতে ভিজে গেছো! আগে একটু দাঁড়াও।"),
                Triple("ch_hashem", "sad", "আমার সেই লাল লণ্ঠন কি সত্যিই হারিয়ে গেল?")
            )
        ),

        // ACT 4: EMOTIONAL MOMENT (110s - 140s)
        SceneSeed(
            12, "আবেগ", "দাদুর ভেঙে পড়া মন", 10f, "porch", "rain", "cool",
            listOf("chair"), listOf("ch_hashem", "ch_salma"),
            mapOf("ch_hashem" to "cry", "ch_salma" to "look"),
            mapOf("ch_hashem" to 0.36f, "ch_salma" to 0.64f),
            mapOf("ch_hashem" to 0.36f, "ch_salma" to 0.62f),
            "ch_hashem", "cry", "closeup", "dolly_in", 1.22f, "crossfade", "cool",
            "sad", "sad", "rain", "story", "ভাইয়ের শেষ স্মৃতি হারিয়ে যাওয়ার আশঙ্কায় দাদু আবেগাপ্লুত।",
            listOf(
                Triple("ch_hashem", "sad", "ওই লণ্ঠনে আমার ভাইয়ের শেষ ভালোবাসা ছিল।"),
                Triple("ch_salma", "emotional", "মন খারাপ করবেন না বাবা, আমরা ফিরিয়ে আনবো।")
            )
        ),
        SceneSeed(
            13, "আবেগ", "পরিবারের একাত্মতা", 10f, "porch", "rain", "soft",
            listOf("chair"), listOf("ch_hashem", "ch_salma", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "sit", "ch_salma" to "talk", "ch_tamim" to "talk", "ch_rini" to "wave"),
            mapOf("ch_hashem" to 0.24f, "ch_salma" to 0.46f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            mapOf("ch_hashem" to 0.24f, "ch_salma" to 0.46f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            "ch_rini", "talk", "medium", "static", 1.10f, "crossfade", "none",
            "chime", "sad", "rain", "story", "রিনি ও তামিম দাদুকে শক্ত প্রতিশ্রুতি দেয়।",
            listOf(
                Triple("ch_rini", "emotional", "দাদু, তুমি কেঁদো না, আমি খুঁজে আনবো!"),
                Triple("ch_tamim", "serious", "বৃষ্টি থামলেই আমরা সবাই আবার খুঁজতে বেরোবো।")
            )
        ),
        SceneSeed(
            14, "প্রস্তুতি", "মেঘ কেটে রাতের আলো", 10f, "village", "night", "night_glow",
            listOf("well", "plant"), listOf("ch_rafik", "ch_salma", "ch_tamim", "ch_rini", "ch_hashem"),
            mapOf("ch_rafik" to "point", "ch_salma" to "stand", "ch_tamim" to "wave", "ch_rini" to "look", "ch_hashem" to "stand"),
            mapOf("ch_rafik" to 0.20f, "ch_salma" to 0.36f, "ch_tamim" to 0.52f, "ch_rini" to 0.68f, "ch_hashem" to 0.84f),
            mapOf("ch_rafik" to 0.22f, "ch_salma" to 0.36f, "ch_tamim" to 0.54f, "ch_rini" to 0.68f, "ch_hashem" to 0.84f),
            "ch_rafik", "point", "wide", "zoom_out", 1.04f, "fade", "cool",
            "whoosh", "thrill", "night", "story", "বৃষ্টি থামতেই রাতের আকাশে তারা ওঠে, সবাই নদীর ঘাটের পথে প্রস্তুত।",
            listOf(
                Triple("ch_rafik", "serious", "রাত হলেও আকাশ পরিষ্কার, চলো এখন বেরিয়ে পড়ি!"),
                Triple("ch_hashem", "calm", "সাবধানে যাও, তোমাদের ওপর আমার বিশ্বাস আছে।")
            )
        ),

        // ACT 5: CONFLICT / ACTION (140s - 180s)
        SceneSeed(
            15, "অ্যাকশন", "রাতের রাস্তায় দৌড়", 10f, "vroad", "night", "night_glow",
            listOf("plant"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "run", "ch_tamim" to "run", "ch_rini" to "run"),
            mapOf("ch_rafik" to 0.18f, "ch_tamim" to 0.42f, "ch_rini" to 0.62f),
            mapOf("ch_rafik" to 0.40f, "ch_tamim" to 0.64f, "ch_rini" to 0.84f),
            "ch_tamim", "run", "action", "front_track", 1.10f, "slide", "cool",
            "footsteps", "thrill", "night", "story", "রাতের গ্রামের রাস্তা দিয়ে নদীর ঘাটের উদ্দেশ্যে দ্রুত দৌড়।",
            listOf(
                Triple("ch_tamim", "excited", "দূরে ওপার থেকে লাল আলো দেখা যাচ্ছে!"),
                Triple("ch_rafik", "serious", "আর একটু সামনেই ঘাট, দ্রুত চলো!")
            )
        ),
        SceneSeed(
            16, "অ্যাকশন", "নদীর ঘাটে লাল আলো", 10f, "river", "night", "night_glow",
            listOf("boat"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "point", "ch_tamim" to "surprise", "ch_rini" to "look"),
            mapOf("ch_rafik" to 0.28f, "ch_tamim" to 0.52f, "ch_rini" to 0.74f),
            mapOf("ch_rafik" to 0.28f, "ch_tamim" to 0.52f, "ch_rini" to 0.74f),
            "ch_rini", "point", "establishing", "zoom_in", 1.06f, "crossfade", "cool",
            "water", "thrill", "river", "mystery_clue", "নদীর ঘাটে ঢেউয়ে দুলতে থাকা নৌকায় লাল লণ্ঠনটি দেখা যায়!",
            listOf(
                Triple("ch_rini", "surprise", "ওই যে দাদুর লাল লণ্ঠন, নৌকার মাথায়!"),
                Triple("ch_rafik", "scared", "নৌকাটা স্রোতের টানে দূরে সরে যাচ্ছে!")
            )
        ),
        SceneSeed(
            17, "সংঘাত", "দমকা হাওয়ায় বিপদ", 10f, "river", "night", "dramatic",
            listOf("boat"), listOf("ch_rafik", "ch_tamim", "ch_salma"),
            mapOf("ch_rafik" to "run", "ch_tamim" to "point", "ch_salma" to "surprise"),
            mapOf("ch_rafik" to 0.22f, "ch_tamim" to 0.48f, "ch_salma" to 0.74f),
            mapOf("ch_rafik" to 0.34f, "ch_tamim" to 0.52f, "ch_salma" to 0.72f),
            "ch_salma", "surprise", "side", "tracking", 1.12f, "zoom", "cool",
            "boom", "thrill", "river", "story", "প্রবল ঢেউয়ে নৌকা দুলে উঠলে লণ্ঠন পানিতে পড়ার উপক্রম হয়।",
            listOf(
                Triple("ch_salma", "scared", "সাবধান রফিক, পাড়টা খুব পিচ্ছিল!"),
                Triple("ch_tamim", "excited", "আমি দড়িটা শক্ত করে ধরে রাখছি!")
            )
        ),
        SceneSeed(
            18, "সংঘাত", "সঠিক পরিকল্পনার মুহূর্ত", 10f, "river", "night", "dramatic",
            listOf("boat", "lantern"), listOf("ch_rafik", "ch_salma", "ch_tamim", "ch_rini", "ch_hashem"),
            mapOf("ch_hashem" to "point", "ch_rafik" to "talk", "ch_tamim" to "stand", "ch_rini" to "look", "ch_salma" to "stand"),
            mapOf("ch_hashem" to 0.16f, "ch_rafik" to 0.36f, "ch_tamim" to 0.54f, "ch_rini" to 0.70f, "ch_salma" to 0.86f),
            mapOf("ch_hashem" to 0.18f, "ch_rafik" to 0.36f, "ch_tamim" to 0.54f, "ch_rini" to 0.70f, "ch_salma" to 0.86f),
            "ch_hashem", "point", "medium", "dolly_in", 1.14f, "crossfade", "cool",
            "chime", "thrill", "river", "story", "হাশেম দাদু লাঠি এগিয়ে দিয়ে উদ্ধারের কৌশল দেখিয়ে দেন।",
            listOf(
                Triple("ch_hashem", "serious", "রফিক, আমার লাঠিটা দিয়ে নৌকাটা টেনে আনো।"),
                Triple("ch_rafik", "serious", "এক সাথে সবাই চেষ্টা করলে অবশ্যই পারবো!")
            )
        ),

        // ACT 6: CLIMAX (180s - 200s)
        SceneSeed(
            19, "চূড়ান্ত", "উদ্ধারের রুদ্ধশ্বাস মুহূর্ত", 10f, "river", "night", "dramatic",
            listOf("boat", "lantern"), listOf("ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "point", "ch_tamim" to "jump", "ch_rini" to "surprise"),
            mapOf("ch_rafik" to 0.28f, "ch_tamim" to 0.54f, "ch_rini" to 0.76f),
            mapOf("ch_rafik" to 0.38f, "ch_tamim" to 0.58f, "ch_rini" to 0.76f),
            "ch_rafik", "point", "extreme_closeup", "zoom_in", 1.24f, "zoom", "vivid",
            "water", "thrill", "river", "story", "লাঠির মাথায় লণ্ঠনের আংটা ধরে নৌকা পাড়ে টেনে আনা।",
            listOf(
                Triple("ch_rafik", "excited", "ধরতে পেরেছি! তামিম, টান দাও এখনই!"),
                Triple("ch_tamim", "excited", "আরেকটু, লণ্ঠনটা নিরাপদে উঠে আসছে!")
            )
        ),
        SceneSeed(
            20, "চূড়ান্ত", "লাল লণ্ঠন উদ্ধার!", 10f, "river", "night", "night_glow",
            listOf("boat", "lantern"), listOf("ch_rafik", "ch_salma", "ch_tamim", "ch_rini", "ch_hashem"),
            mapOf("ch_rafik" to "wave", "ch_salma" to "clap", "ch_tamim" to "jump", "ch_rini" to "laugh", "ch_hashem" to "smile"),
            mapOf("ch_rafik" to 0.20f, "ch_salma" to 0.36f, "ch_tamim" to 0.51f, "ch_rini" to 0.66f, "ch_hashem" to 0.81f),
            mapOf("ch_rafik" to 0.20f, "ch_salma" to 0.36f, "ch_tamim" to 0.51f, "ch_rini" to 0.66f, "ch_hashem" to 0.81f),
            "ch_rini", "jump", "wide", "zoom_out", 1.02f, "crossfade", "warm",
            "magic", "fun", "river", "story", "অক্ষত অবস্থায় লাল লণ্ঠন ফিরে পেয়ে সবার উল্লাস!",
            listOf(
                Triple("ch_rini", "happy", "আমরা পেরেছি! লাল লণ্ঠন ফিরে পেয়েছি!"),
                Triple("ch_hashem", "happy", "তোমরা আমার প্রাণটা যেন ফিরিয়ে দিলে।")
            )
        ),

        // ACT 7: RESOLUTION & NATURAL ENDING (200s - 240s)
        SceneSeed(
            21, "সমাধান", "ঘাটে আলোর উৎসব", 10f, "river", "night", "golden",
            listOf("boat", "lantern"), listOf("ch_hashem", "ch_salma", "ch_rafik", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "smile", "ch_salma" to "smile", "ch_rafik" to "smile", "ch_tamim" to "clap", "ch_rini" to "wave"),
            mapOf("ch_hashem" to 0.20f, "ch_salma" to 0.36f, "ch_rafik" to 0.52f, "ch_tamim" to 0.68f, "ch_rini" to 0.84f),
            mapOf("ch_hashem" to 0.20f, "ch_salma" to 0.36f, "ch_rafik" to 0.52f, "ch_tamim" to 0.68f, "ch_rini" to 0.84f),
            "ch_salma", "smile", "wide", "pan_left", 1.04f, "fade", "warm",
            "chime", "calm", "river", "story", "রাতে নদীর ঘাটে লাল লণ্ঠনের আলোতে শান্ত উৎসব।",
            listOf(
                Triple("ch_salma", "happy", "দেখো, জলে লাল লণ্ঠনের আলো কী সুন্দর!"),
                Triple("ch_rafik", "calm", "সবাই মিলে কাজ করলে কোনো বিপদই বড় নয়।")
            )
        ),
        SceneSeed(
            22, "সমাধান", "দাদুর কৃতজ্ঞতা", 10f, "porch", "night", "night_glow",
            listOf("lantern", "chair"), listOf("ch_hashem", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "talk", "ch_tamim" to "smile", "ch_rini" to "smile"),
            mapOf("ch_hashem" to 0.28f, "ch_tamim" to 0.56f, "ch_rini" to 0.78f),
            mapOf("ch_hashem" to 0.28f, "ch_tamim" to 0.56f, "ch_rini" to 0.78f),
            "ch_hashem", "talk", "closeup", "dolly_in", 1.18f, "crossfade", "warm",
            "ding", "calm", "night", "story", "দাদু নাতি-নাতনির ধৈর্য ও সাহসের প্রশংসা করেন।",
            listOf(
                Triple("ch_hashem", "happy", "রিনির নজর আর তামিমের সাহস আজ জিতে গেল।"),
                Triple("ch_tamim", "happy", "দাদু, এখন থেকে লণ্ঠনটা আমরাও পাহারা দেবো।")
            )
        ),
        SceneSeed(
            23, "সমাপ্তি", "পরদিন সোনালি সকাল", 10f, "village", "morning", "golden",
            listOf("lantern", "plant", "well"), listOf("ch_rafik", "ch_salma", "ch_hashem", "ch_tamim", "ch_rini"),
            mapOf("ch_rafik" to "smile", "ch_salma" to "wave", "ch_hashem" to "smile", "ch_tamim" to "clap", "ch_rini" to "dance"),
            mapOf("ch_rafik" to 0.18f, "ch_salma" to 0.34f, "ch_hashem" to 0.50f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            mapOf("ch_rafik" to 0.20f, "ch_salma" to 0.35f, "ch_hashem" to 0.50f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            "ch_salma", "clap", "medium", "zoom_out", 1.04f, "fade", "warm",
            "clap", "folk", "birds", "story", "পরদিন সকালে শান্ত উঠানে সবার হাসিখুশি মিলন।",
            listOf(
                Triple("ch_salma", "happy", "নতুন ভোরের এই সকালটা আরও অনেক সুন্দর।"),
                Triple("ch_rini", "happy", "চলো সবাই মিলে নতুন গল্প বানাই!")
            )
        ),
        SceneSeed(
            24, "সমাপ্তি", "একতাই শক্তি — বিদায়", 10f, "village", "morning", "golden",
            listOf("lantern", "plant", "well"), listOf("ch_hashem", "ch_rafik", "ch_salma", "ch_tamim", "ch_rini"),
            mapOf("ch_hashem" to "wave", "ch_rafik" to "wave", "ch_salma" to "wave", "ch_tamim" to "wave", "ch_rini" to "wave"),
            mapOf("ch_hashem" to 0.18f, "ch_rafik" to 0.34f, "ch_salma" to 0.50f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            mapOf("ch_hashem" to 0.18f, "ch_rafik" to 0.34f, "ch_salma" to 0.50f, "ch_tamim" to 0.66f, "ch_rini" to 0.82f),
            "ch_hashem", "wave", "establishing", "zoom_out", 1.00f, "fade", "warm",
            "chime", "folk", "birds", "story", "পরিবারের নৈতিক শিক্ষা ও স্বাভাবিক সমাপ্তি।",
            listOf(
                Triple("ch_hashem", "happy", "একতা আর ভালোবাসা থাকলে সব বাধা দূর হয়।"),
                Triple("ch_rafik", "happy", "ভালো থেকো সবাই, আবার দেখা হবে!")
            )
        )
    )

    fun buildProject(audioPathForLine: (sceneNumber: Int, lineIndex: Int, speakerId: String, text: String, char: CharacterProfile) -> Pair<String?, Float>): CartoonProject {
        val chars = characters()
        val charMap = chars.associateBy { it.id }

        val scenes = seeds.map { seed ->
            val dialogues = seed.lines.mapIndexed { lIdx, (spkId, emotion, text) ->
                val spk = charMap.getValue(spkId)
                val (path, rawDur) = audioPathForLine(seed.number, lIdx, spkId, text, spk)
                DialogueLine(
                    id = "dl_${seed.number}_${lIdx + 1}",
                    speakerId = spkId,
                    text = text,
                    emotion = emotion,
                    voiceType = spk.voiceType,
                    voiceId = spk.voiceId,
                    speed = spk.voiceSpeed,
                    pitch = spk.voicePitch,
                    pauseAfterSec = if (lIdx == seed.lines.lastIndex) 0.45f else 0.35f,
                    volume = 1.0f,
                    audioPath = path,
                    audioDurationSec = rawDur
                )
            }
            CartoonScene(
                id = "sc_%02d".format(seed.number),
                sceneNumber = seed.number,
                title = seed.title,
                durationOverrideSec = seed.targetDurSec,
                locationId = seed.locationId,
                moodId = seed.moodId,
                props = seed.props,
                castIds = seed.castIds,
                charStartX = seed.startX.filterKeys { it in seed.castIds },
                charEndX = seed.endX.filterKeys { it in seed.castIds },
                charPoses = seed.poses.filterKeys { it in seed.castIds },
                primarySpeakerId = seed.primarySpeakerId,
                primaryAction = seed.primaryAction,
                dialogues = dialogues,
                cameraAngle = seed.cameraAngle,
                cameraMovement = seed.cameraMovement,
                cameraZoom = seed.cameraZoom,
                transition = seed.transition,
                filter = seed.filter,
                lighting = seed.lighting,
                sfxId = seed.sfxId,
                bgmMood = seed.bgmMood,
                ambientSound = seed.ambientSound,
                sceneRole = seed.sceneRole,
                narrationMode = "dialogue"
            )
        }

        val lockedChars = chars.map { c ->
            LockedCharacterSpec(
                characterId = c.id, name = c.name, age = c.age, gender = c.gender,
                species = c.species, faceStyle = c.faceStyle, bodyType = c.bodyType,
                heightScale = c.heightScale, hairStyle = c.hairStyle, hairColorHex = c.hairColorHex,
                skinColorHex = c.skinColorHex, outfitType = c.outfitType,
                shirtColorHex = c.shirtColorHex, pantsColorHex = c.pantsColorHex,
                accessories = c.accessories, handItem = c.handItem,
                voiceType = c.voiceType, voiceId = c.voiceId, voicePitch = c.voicePitch, voiceSpeed = c.voiceSpeed,
                personality = c.personality
            )
        }
        val lockedScenes = seeds.mapIndexed { idx, s ->
            LockedScenePlan(
                sceneId = scenes[idx].id, sceneNumber = s.number, purpose = s.sceneRole,
                locationId = s.locationId, moodId = s.moodId, lighting = s.lighting,
                requiredProps = s.props, requiredCastIds = s.castIds,
                primarySpeakerId = s.primarySpeakerId, expectedAction = s.primaryAction,
                expectedEmotion = s.lines.first().second, summaryText = s.title,
                targetDurationSec = s.targetDurSec, cameraAngle = s.cameraAngle,
                sfxId = s.sfxId, bgmMood = s.bgmMood, continuityNote = s.continuityNote
            )
        }

        val fullStory = seeds.joinToString("\n") { s ->
            "দৃশ্য ${s.number} (${s.title}): ${s.continuityNote}"
        }

        return CartoonProject(
            id = "proj_harano_lal_lonthon_4min",
            name = "হারানো লাল লণ্ঠনের রহস্য",
            title = "হারানো লাল লণ্ঠনের রহস্য",
            concept = "শিমুলতলী গ্রামের নৌকা উৎসবের আগে হাশেম দাদুর স্মৃতির লাল লণ্ঠন হারিয়ে যায়; পরিবার একসাথে বৃষ্টি ও রাতের নদী পেরিয়ে সেটি উদ্ধার করে।",
            fullStory = fullStory,
            moralOrEnding = "একতা, ধৈর্য ও ভালোবাসা থাকলে সবচেয়ে কঠিন সমস্যারও সমাধান হয়।",
            defaultLocationId = "village",
            defaultMoodId = "morning",
            characters = chars,
            scenes = scenes,
            settings = ProjectSettings(
                aspectRatio = "16:9",
                visualStyle = "cartoon2d",
                renderQuality = "good",
                captionOn = true,
                captionWordByWord = true,
                captionSize = 22f,
                captionColorHex = "#FFD93D",
                captionBox = true,
                captionY = 568f,
                bgmMood = "calm",
                bgmVolume = 0.24f,
                ambientVolume = 0.28f,
                duckBgmOnSpeech = true,
                useTtsPreview = false
            ),
            aiConfig = AiModeConfig(
                storyIdea = "চার মিনিটের ধারাবাহিক বাংলা কার্টুন নাটক: হারানো লাল লণ্ঠনের রহস্য",
                storyLengthMinutes = 4f,
                storyType = "mystery",
                characterType = "human",
                characterCount = 5,
                language = "Bangla",
                visualStyle = "cartoon2d",
                storyEnding = "emotional"
            ),
            storyPlan = StoryPlan(
                storyId = "plan_harano_lal_lonthon",
                storyTitle = "হারানো লাল লণ্ঠনের রহস্য",
                genre = "mystery",
                language = "Bangla",
                targetDurationSec = 240f,
                visualStyle = "cartoon2d",
                isLocked = true,
                lockedCharacters = lockedChars,
                requiredLocations = listOf("village", "porch", "vroad", "classroom", "room", "tree", "river"),
                requiredProps = listOf("lantern", "boat", "door_mystery"),
                scenePlans = lockedScenes,
                continuityRules = listOf(
                    "সকল চরিত্রের পোশাক, বয়স, চুল ও কণ্ঠ ২৪টি দৃশ্যে অপরিবর্তিত থাকবে।",
                    "সকাল → দুপুর → বিকেল → বৃষ্টি → রাত → পরদিন সকালের সময়-ধারাবাহিকতা বজায় থাকবে।",
                    "প্রতিটি সংলাপের বক্তা পর্দায় উপস্থিত থাকবে এবং তার কণ্ঠ ও লিপ-সিঙ্ক মিলবে।",
                    "ঘরের ভেতরের দৃশ্যে বাইরের বৃষ্টি দেখাবে না; অ্যাম্বিয়েন্ট ও BGM সংলাপ ঢাকবে না।"
                )
            ),
            sourceMode = "manual",
            language = "Bangla"
        )
    }
}
