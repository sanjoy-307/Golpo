package com.example

import com.example.domain.BoardComparison
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.VisualCallout
import com.example.engine.AiStoryDirector
import com.example.engine.NaturalStoryPromptParser

data class DemoSpec(
    val id: String,
    val genre: String,
    val language: String,
    val targetDurationSec: Int,
    val visualStyle: String,
    val aspectRatio: String = "16:9",
    val stressTag: String = "",
    val build: () -> CartoonProject,
    val continuedFromId: String? = null
)

internal fun mkScene(
    id: String,
    num: Int,
    title: String,
    dur: Float,
    loc: String,
    mood: String,
    cam: String,
    move: String,
    light: String,
    bgm: String,
    amb: String,
    sfx: String,
    trans: String,
    cast: List<String>,
    spk: String,
    action: String,
    text: String,
    emotion: String,
    props: List<String> = emptyList(),
    narration: String = "",
    role: String = "",
    board: BoardComparison? = null,
    callouts: List<VisualCallout> = emptyList()
): CartoonScene = CartoonScene(
    id = id,
    sceneNumber = num,
    title = title,
    durationOverrideSec = dur,
    locationId = loc,
    moodId = mood,
    cameraAngle = cam,
    cameraMovement = move,
    lighting = light,
    bgmMood = bgm,
    ambientSound = amb,
    sfxId = sfx,
    transition = trans,
    castIds = cast,
    primarySpeakerId = spk,
    primaryAction = action,
    props = props,
    narrationMode = narration,
    sceneRole = role,
    board = board,
    visualCallouts = callouts,
    dialogues = listOf(DialogueLine(id = "${id}_d1", speakerId = spk, text = text, emotion = emotion))
)

internal fun buildDirected(
    id: String,
    title: String,
    concept: String,
    type: String,
    lang: String,
    style: String,
    format: String,
    bgm: String,
    chars: List<CharacterProfile>,
    scenes: List<CartoonScene>,
    aspect: String = "16:9",
    previousEp: CartoonProject? = null,
    duckBgm: Boolean = true,
    bgmVol: Float = 0.55f,
    ambientVol: Float = 0.45f
): CartoonProject {
    val parsed = NaturalStoryPromptParser.parse(concept)
    val raw = CartoonProject(
        id = id,
        name = title,
        title = title,
        concept = concept,
        aiConfig = parsed.config.copy(
            storyType = type,
            language = lang,
            visualStyle = style,
            productionFormat = format,
            storyLengthMinutes = (scenes.sumOf { it.durationOverrideSec.toDouble() }.toFloat() / 60f).coerceAtLeast(0.5f)
        ),
        characters = chars,
        scenes = scenes,
        settings = ProjectSettings(
            aspectRatio = aspect,
            visualStyle = style,
            productionFormat = format,
            captionOn = true,
            captionWordByWord = true,
            bgmMood = bgm,
            bgmVolume = bgmVol,
            ambientVolume = ambientVol,
            duckBgmOnSpeech = duckBgm
        )
    )
    return AiStoryDirector.directAndRepair(raw, previousEpisode = previousEp).project
}

object FiftyTwoVideoCatalogPart1 {
    private val cams = listOf("wide", "medium", "closeup", "establishing", "low_angle", "high_angle", "action")
    private val moves = listOf("dolly_in", "pan_right", "tracking", "zoom_in", "pan_left", "dolly_out", "orbit")
    private val trans = listOf("fade", "crossfade", "slide", "zoom")

    fun buildAll(): List<DemoSpec> = listOf(
        // v01: Educational — Bangla (60s)
        spec("v01_edu_water_cycle_60s", "educational", "Bangla", 60, "cartoon2d", "জলচক্রের বিজ্ঞান", "classroom", "lab", "river",
            listOf(
                ch("e1_t", "নাজমা ম্যাডাম", 35, "female", "female", "saree", "#0E6251", "#1B4F72", "bun", hand = "book"),
                ch("e1_s", "সিয়াম", 11, "male", "child", "casual", "#2E86C1", "#2C3E50", "short")
            ),
            listOf(
                "বাষ্পীভবন" to "পানি সূর্যের তাপে বাষ্প হয়ে আকাশে ওঠে।",
                "মেঘ গঠন" to "উপরে ঠান্ডা বাতাসে বাষ্প জমে সাদা মেঘ তৈরি হয়।",
                "বৃষ্টিপাত" to "মেঘ ভারী হলে আবার ঝরঝর করে মাঠে নেমে আসে।",
                "পানি সংরক্ষণ" to "তাই পরিষ্কার পানি অপচয় না করা আমাদের দায়িত্ব।",
                "ল্যাব পরীক্ষা" to "ল্যাবে গরম পানির ঢাকনায় ঠিক একই ফোঁটা জমে।",
                "উপসংহার" to "প্রকৃতির এই চক্রই আমাদের পৃথিবীকে সবুজ রাখে।"
            ), listOf("morning", "noon", "rain", "evening", "noon", "morning"), "calm", "birds", "edu", "educational",
            boardAt0 = BoardComparison(title = "জলচক্র", leftTitle = "তাপ ↑", leftDetail = "বাষ্প → মেঘ", leftOk = true, rightTitle = "ঠান্ডা ↓", rightDetail = "মেঘ → বৃষ্টি", rightOk = true)),

        // v02: Educational — English (90s)
        spec("v02_edu_coding_logic_90s", "educational", "English", 90, "3d", "How Loops Work", "classroom", "lab", "office",
            listOf(
                ch("e2_m", "Professor Dan", 42, "male", "male", "suit", "#34495E", "#1C2833", "short", acc = listOf("glasses")),
                ch("e2_a", "Maya", 13, "female", "child", "hoodie", "#E67E22", "#2C3E50", "long")
            ),
            listOf(
                "Repeated Tasks" to "Instead of typing ten lines, a loop repeats smartly.",
                "Start Condition" to "Every loop starts with a clear counter set to zero.",
                "Stop Rule" to "Without a stopping rule, programs run forever!",
                "Billing Example" to "Software teams send hundreds of receipts using one loop.",
                "Debug Tip" to "Always trace step one and the final step carefully.",
                "Challenge" to "Now write a loop that counts stars in the sky!"
            ), listOf("morning", "noon", "noon", "morning", "evening", "night"), "calm", "none", "edu", "educational"),

        // v03: Educational — Mixed Bn+En (120s)
        spec("v03_edu_human_heart_2m", "science", "Mixed Bn+En", 120, "cartoon2d", "Heart Beats & Science", "hospital", "lab", "classroom",
            listOf(
                ch("e3_d", "ডা. রাফিয়া", 34, "female", "female", "suit", "#1ABC9C", "#2C3E50", "hijab"),
                ch("e3_k", "Arian", 12, "male", "child", "casual", "#3498DB", "#1B2631", "short"),
                ch("e3_n", "নার্স তমা", 26, "female", "female", "casual", "#E74C3C", "#566573", "bun")
            ),
            listOf(
                "Cardiac Monitor" to "দেখো Arian, মনিটরের green line প্রতিটি heartbeat দেখাচ্ছে।",
                "Pump Power" to "Our heart pumps almost 7,000 liters of blood daily!",
                "Four Chambers" to "এখানে চারটি chamber মিলে oxygen সারা শরীরে পৌঁছায়।",
                "Pump Model" to "এখানের এই pump model দেখে flow speed বুঝতে পারবে।",
                "Exercise Effect" to "দৌড়ালে heart rate বাড়ে কারণ muscles আরও oxygen চায়।",
                "Healthy Habit" to "Daily walk, clean food আর good sleep হার্টকে রাখে strong!"
            ), listOf("morning", "noon", "noon", "morning", "evening", "morning"), "calm", "none", "science", "educational"),

        // v04: Comedy — Bangla Casual (60s)
        spec("v04_comedy_parrot_60s", "comedy", "Bangla", 60, "kids", "পণ্ডিত টিয়া ও দোকানি", "market", "porch", "vroad",
            listOf(
                ch("c1_s", "সেলিম চাচা", 52, "male", "elder", "lungi", "#D35400", "#1F618D", "cap", acc = listOf("mustache")),
                ch("c1_b", "বাবু", 14, "male", "child", "casual", "#27AE60", "#2C3E50", "curly"),
                ch("c1_r", "রীনা", 19, "female", "female", "saree", "#AF7AC5", "#4A235A", "long")
            ),
            listOf(
                "বাজারের হট্টগোল" to "ওহে বাবু, আলু বিশ টাকা—কিন্তু টিয়া বলছে দশ টাকা!",
                "ক্রেতার হাসি" to "আরে ভাই, তোমার পাখি তো আমার থেকেও বড় দরদামকারী!",
                "বারান্দায় পরামর্শ" to "চাচা, টিয়াকে হিসাব শেখালে দোকানটা একাই চালাবে!",
                "উল্টো বিপত্তি" to "ওই তো আবার সবাইকে ফ্রি মরিচ দেওয়ার ঘোষণা দিচ্ছে!",
                "হট্টগোলের শেষ" to "হাহা! দাম না কমুক, আজকের সেরা বিনোদনটা তো পেলাম!"
            ), listOf("morning", "morning", "noon", "evening", "evening"), "fun", "birds", "comedy", "funny"),

        // v05: Comedy — Banglish (90s)
        spec("v05_comedy_wrong_bus_90s", "comedy", "Banglish", 90, "comic", "Bhul Bus Adventure", "croad", "station", "traffic",
            listOf(
                ch("c2_f", "Fahim", 21, "male", "male", "hoodie", "#8E44AD", "#17202A", "short"),
                ch("c2_t", "Tanvir", 22, "male", "male", "casual", "#F39C12", "#2C3E50", "curly"),
                ch("c2_g", "Conductor Kaku", 48, "male", "elder", "casual", "#16A085", "#424949", "cap")
            ),
            listOf(
                "Hurry Morning" to "Bhai tara-tari uth, office er meeting ekhon start hobe!",
                "Wrong Route" to "Wait... eta Dhaka na, ei bus toh station er dike jacche!",
                "Ticket Twist" to "Conductor kaku bollen, bhul route er ticket double cute!",
                "Traffic Jam" to "Jam er moddhe dui bondhu chotpoti khawa start korlo!",
                "Boss Call" to "Boss phone kore bollen meeting postponed—peace at last!",
                "Funny Exit" to "Ebar chai khete khete ei jam er golpo korbo haha!"
            ), listOf("morning", "morning", "noon", "noon", "evening", "sunset"), "fun", "city", "comedy", "funny"),

        // v06: Comedy — English (30s)
        spec("v06_comedy_cake_heist_30s", "comedy", "English", 30, "cartoon2d", "The Missing Frosting", "room", "porch", "room",
            listOf(
                ch("c3_l", "Leo", 8, "male", "child", "casual", "#E74C3C", "#2E4053", "curly"),
                ch("c3_m", "Mom Clara", 36, "female", "female", "frock", "#5DADE2", "#1B4F72", "long")
            ),
            listOf(
                "Suspicious Clue" to "Leo, why is half the birthday frosting on your nose?",
                "Weak Excuse" to "Mom, the cake jumped up and sneezed sugar right on me!",
                "Big Laugh" to "Well, the sneezing cake still deserves ten out of ten laughs!"
            ), listOf("morning", "morning", "noon"), "fun", "none", "comedy", "funny", props = listOf("cake", "balloon")),

        // v07: Family — Bangla Warm (180s)
        spec("v07_family_eid_reunion_3m", "family", "Bangla", 180, "storybook", "ঈদের উঠানে মিলনমেলা", "village", "porch", "room",
            listOf(
                ch("f1_d", "জামাল দাদু", 70, "male", "elder", "panjabi", "#FDFEFE", "#566573", "cap", acc = listOf("beard", "glasses"), hand = "stick"),
                ch("f1_n", "আয়শা দাদি", 66, "female", "elder", "saree", "#A569BD", "#4A235A", "bun", hairColor = "#D5D8DC"),
                ch("f1_p", "রাশেদ", 38, "male", "male", "panjabi", "#1F618D", "#2C3E50", "short"),
                ch("f1_k", "সারা", 7, "female", "child", "frock", "#F1948A", "#641E16", "long")
            ),
            listOf(
                "ভোরের আজান" to "ভোরের আলো ফুটেছে, উঠানে আজ নতুন জামার গন্ধ।",
                "দাদির সেমাই" to "দাদির হাতের গরম সেমাই ছাড়া ঈদ যেন অসম্পূর্ণ।",
                "দূর থেকে ফেরা" to "রাশেদ ফিরে এসেছে, দাদু-দাদির চোখ খুশিতে উজ্জ্বল।",
                "ছোট্ট সারার সালামি" to "দাদু, আমার সালামি দিয়ে সবাইকে আইসক্রিম খাওয়াব!",
                "পুরোনো ছবি" to "ঘরের অ্যালবামে আজ আবার নতুন হাসির ছবি জমল।",
                "সন্ধ্যার আড্ডা" to "পরিবারের সবাই একসাথে থাকাই জীবনের সবচেয়ে বড় উপহার।"
            ), listOf("dawn", "morning", "noon", "noon", "evening", "sunset"), "folk", "birds", "drama", "emotional"),

        // v08: Family — English (60s)
        spec("v08_family_roof_picnic_60s", "family", "English", 60, "handdrawn", "Sunday Rooftop Picnic", "rooftop", "room", "rooftop",
            listOf(
                ch("f2_d", "David", 41, "male", "male", "casual", "#117864", "#1C2833", "short"),
                ch("f2_m", "Hannah", 39, "female", "female", "casual", "#D4AC0D", "#4A235A", "bun"),
                ch("f2_s", "Nora", 10, "female", "child", "frock", "#EC7063", "#2E4053", "long")
            ),
            listOf(
                "City Sunset" to "Look at the sunset colors stretching above the rooftops!",
                "Tea & Stories" to "Warm biscuits taste ten times better under an open sky.",
                "Starry Promise" to "Let's make rooftop Sunday our forever family tradition."
            ), listOf("sunset", "evening", "night"), "calm", "wind", "normal", "emotional"),

        // v09: Drama — Bangla Formal (120s)
        spec("v09_drama_final_train_2m", "drama", "Bangla", 120, "anime", "শেষ ট্রেনের বিদায়", "station", "croad", "station",
            listOf(
                ch("d1_m", "ইমরান", 27, "male", "male", "suit", "#2C3E50", "#17202A", "short", hand = "bag"),
                ch("d1_f", "সালমা খালা", 54, "female", "elder", "saree", "#7B241C", "#424949", "hijab"),
                ch("d1_b", "রাফিন", 16, "male", "male", "hoodie", "#1F618D", "#2C3E50", "short")
            ),
            listOf(
                "প্ল্যাটফর্মে ঘোষণা" to "রাতের শেষ ট্রেনটি এখন তিন নম্বর প্ল্যাটফর্মে ঢুকছে।",
                "খালার আশীর্বাদ" to "শহরে গিয়ে নিজেকে ভুলো না বাবা, সময়মতো ফোন দিও।",
                "ভাইয়ের প্রতিশ্রুতি" to "ভাইয়া, ছুটিতে এসে আমরা আবার একসাথে বসব।",
                "জানালার বিদায়" to "ট্রেনের হুইসেল বাজতেই সবার চোখে জমে উঠল জল।",
                "আশার আলো" to "দূরে গেলে ভালোবাসা কমে না—বরং আরও গভীর হয়।"
            ), listOf("evening", "sunset", "night", "night", "dawn"), "sad", "wind", "drama", "emotional"),

        // v10: Emotional — Bangla (90s)
        spec("v10_emotional_hospital_vigil_90s", "emotional", "Bangla", 90, "storybook", "হাসপাতালে ফিরে আসা হাসি", "hospital", "room", "hospital",
            listOf(
                ch("em1_dr", "ডা. কবির", 46, "male", "male", "suit", "#2E86C1", "#2C3E50", "short", acc = listOf("glasses")),
                ch("em1_d", "তানিয়া", 24, "female", "female", "saree", "#D98880", "#5D6D7E", "long"),
                ch("em1_f", "বাবার কণ্ঠ", 62, "male", "elder", "panjabi", "#AEB6BF", "#424949", "cap")
            ),
            listOf(
                "রাতের প্রার্থনা" to "মনিটরের প্রতিটি শব্দ যেন বাবার সাহস ফিরিয়ে আনছে।",
                "ডাক্তারের আশ্বাস" to "চিন্তা করবেন না, ওনার অবস্থা এখন অনেকটাই স্থিতিশীল।",
                "স্বস্তির কান্না" to "বাবা চোখ খুলেই মৃদু হাসলেন—সব ভয় মুহূর্তেই মিলিয়ে গেল।",
                "নতুন সকাল" to "ভালোবাসা আর সঠিক চিকিৎসা সবসময়ই আশা জাগায়।"
            ), listOf("night", "night", "dawn", "morning"), "sad", "none", "drama", "emotional"),

        // v11: Emotional — Mixed Bn+En (60s)
        spec("v11_emotional_teacher_farewell_60s", "emotional", "Mixed Bn+En", 60, "handdrawn", "Thank You Sir", "school", "classroom", "school",
            listOf(
                ch("em2_t", "আজিজ স্যার", 60, "male", "elder", "panjabi", "#566573", "#1C2833", "bald", acc = listOf("glasses", "mustache")),
                ch("em2_s", "Mehjabin", 16, "female", "female", "frock", "#F5B041", "#2C3E50", "long")
            ),
            listOf(
                "Last Class" to "স্যার, আজ আপনার শেষ ক্লাস—we will miss your lessons forever.",
                "Wisdom Gift" to "বইয়ের চেয়েও বড় শিক্ষা হলো honest আর kind মানুষ হওয়া।",
                "Farewell Bell" to "Thank you Sir! আপনার আলো আমাদের পথ দেখাবে।"
            ), listOf("morning", "noon", "sunset"), "sad", "birds", "drama", "emotional"),

        // v12: Mystery — Bangla (240s)
        spec("v12_mystery_lighthouse_fog_4m", "mystery", "Bangla", 240, "anime", "কুয়াশার বন্দরে নীল সংকেত", "ctg", "coxs", "underground",
            listOf(
                ch("m1_a", "রাহুল", 23, "male", "male", "hoodie", "#1A5276", "#1C2833", "short", hand = "book"),
                ch("m1_b", "মিতা", 21, "female", "female", "casual", "#943126", "#2C3E50", "long", acc = listOf("glasses")),
                ch("m1_c", "জাহাজি চাচা", 58, "male", "elder", "lungi", "#6E2C00", "#34495E", "cap", acc = listOf("beard"))
            ),
            listOf(
                "বন্দর কুয়াশা" to "রাতের ঘন কুয়াশায় পুরোনো জাহাজের মাস্তুল থেকে নীল আলো জ্বলছে।",
                "সৈকতের সূত্র" to "বালির ওপরে ভেজা পায়ের ছাপ সরাসরি পাথরের দিকে চলে গেছে।",
                "রহস্যময় চাবি" to "জাহাজি চাচা বললেন, এই তামার চাবিটি চল্লিশ বছর ধরে নিখোঁজ।",
                "পাথরের সিঁড়ি" to "পাথরের দেয়ালে খোদাই করা মানচিত্রে গোপন কক্ষের দিকনির্দেশ আছে।",
                "অবাক সত্য" to "এখানে কোনো ভূত নয়—ঝড়ের সময় পথ দেখানোর পুরোনো বাতিঘর লুকানো ছিল!",
                "সমাধান" to "বাতিটি আবার জ্বলতেই পুরো বন্দরের আকাশ নিরাপত্তায় ভরে উঠল।"
            ), listOf("fog", "night", "fog", "night", "night", "dawn"), "thrill", "river", "horror_mystery", "mystery"),

        // v13: Mystery — English (60s)
        spec("v13_mystery_desert_seal_60s", "mystery", "English", 60, "3d", "Secret of the Sand Seal", "desert", "underground", "desert",
            listOf(
                ch("m2_e", "Elena", 29, "female", "female", "casual", "#B9770E", "#34495E", "bun"),
                ch("m2_o", "Omar", 32, "male", "male", "casual", "#2874A6", "#2C3E50", "short", acc = listOf("mustache"))
            ),
            listOf(
                "Dune Discovery" to "Half-buried beneath the golden dunes lies an ancient bronze seal.",
                "Hidden Chamber" to "Rotating the sun symbol opened a cool stone chamber below!",
                "Golden Dawn" to "We logged every carving without disturbing the desert monument."
            ), listOf("sunset", "night", "dawn"), "thrill", "wind", "horror_mystery", "mystery"),

        // v14: Adventure — Bangla (180s)
        spec("v14_adventure_blizzard_trek_3m", "adventure", "Bangla", 180, "cartoon2d", "তুষারঝড়ের গিরিপথ", "bandarban", "tree", "bandarban",
            listOf(
                ch("a1_k", "কামাল", 28, "male", "male", "hoodie", "#1F618D", "#17202A", "short"),
                ch("a1_s", "সুবর্ণা", 25, "female", "female", "casual", "#CB4335", "#2C3E50", "long"),
                ch("a1_g", "পাহাড়ি গাইড", 44, "male", "male", "casual", "#5D6D7E", "#1C2833", "cap")
            ),
            listOf(
                "বরফের ডাক" to "আজ পাহাড়ের চূড়ায় ঘন তুষারপাত শুরু হয়েছে, দড়ি শক্ত করো।",
                "বাতাসের গর্জন" to "এই ঠান্ডা হাওয়ায় দিক হারানো যাবে না—কম্পাস দেখে এগোও।",
                "আশ্রয় খোঁজা" to "বড় গাছটির আড়ালে আমাদের তাঁবুটা নিরাপদে বেঁধে ফেলি।",
                "আগুন ও উষ্ণতা" to "সবাই গরম চা খেয়ে শক্তি ফিরে পাও, ঝড় শিগগিরই থামবে।",
                "সোনালি ভোর" to "ভোরের প্রথম রোদে তুষারঢাকা চূড়া হীরার মতো চমকাচ্ছে!",
                "বিজয়" to "একতা আর ধৈর্য থাকলেই কঠিনতম পথ জয় করা সম্ভব।"
            ), listOf("snow", "snow", "fog", "night", "dawn", "morning"), "thrill", "wind", "fantasy_adventure", "adventure"),

        // v15: Adventure — Banglish (60s)
        spec("v15_adventure_sylhet_trail_60s", "travel", "Banglish", 60, "storybook", "Sylhet Tea Garden Trek", "sylhet", "river", "sylhet",
            listOf(
                ch("a2_n", "Nabil", 24, "male", "male", "casual", "#239B56", "#2C3E50", "short"),
                ch("a2_p", "Puja", 22, "female", "female", "frock", "#F4D03F", "#4A235A", "long")
            ),
            listOf(
                "Green Hills" to "Uff! Shokale Sylhet er cha-bagan koto fresh ar peaceful!",
                "River Stop" to "Cholo nodir dharer thanda batash e ektu chobi tuli.",
                "Sunset View" to "Next trip e abar bandarbaner megh dhorbo, deal?"
            ), listOf("morning", "noon", "sunset"), "folk", "birds", "normal", "adventure"),

        // v16: Horror — Bangla (90s)
        spec("v16_horror_haunted_palace_90s", "horror", "Bangla", 90, "comic", "নিশুতি রাজবাড়ির ছায়া", "historical", "underground", "historical",
            listOf(
                ch("h1_t", "তানভীর", 20, "male", "male", "casual", "#2E4053", "#17202A", "short"),
                ch("h1_l", "লাবিবা", 19, "female", "female", "casual", "#7D3C98", "#1C2833", "long")
            ),
            listOf(
                "ভাঙা প্রাসাদ" to "রাত বারোটায় এই প্রাচীন প্রাসাদের ঘণ্টা কে বাজাল?",
                "ফিসফিস শব্দ" to "চুপ করো... পাতাল করিডোর থেকে কারা যেন নাম ধরে ডাকছে।",
                "ছায়ামূর্তির রহস্য" to "ওটা আসলে বাতাসে দোলা পুরোনো পর্দা আর একটা প্যাঁচা!",
                "সকালের স্বস্তি" to "হাহা, ভয়ে প্রায় অজ্ঞান—কিন্তু ভোরের আলোয় সব পরিষ্কার!"
            ), listOf("night", "night", "night", "dawn"), "thrill", "wind", "horror_mystery", "mystery"),

        // v17: Horror — English (30s)
        spec("v17_horror_midnight_station_30s", "horror", "English", 30, "anime", "Platform Zero Echo", "station", "station", "station",
            listOf(
                ch("h2_s", "Sam", 26, "male", "male", "suit", "#1C2833", "#17202A", "short"),
                ch("h2_r", "Rhea", 24, "female", "female", "casual", "#922B21", "#2C3E50", "long")
            ),
            listOf(
                "Empty Clock" to "Why did the station clock jump backward at midnight?",
                "Ghost Train" to "A silent red train just glided past with zero passengers!",
                "Morning Light" to "By dawn, only the faint echo reminded us of platform zero."
            ), listOf("night", "fog", "dawn"), "thrill", "wind", "horror_mystery", "mystery"),

        // v18: Fantasy — Bangla (120s)
        spec("v18_fantasy_cloud_kingdom_2m", "fantasy", "Bangla", 120, "storybook", "মেঘের রাজ্যে নীল চাবি", "fantasy", "portal", "space",
            listOf(
                ch("fn1_p", "পরী রিনি", 12, "female", "child", "frock", "#85C1E9", "#5B2C6F", "long"),
                ch("fn1_b", "অয়ন", 13, "male", "child", "hoodie", "#F5B041", "#2E4053", "curly"),
                ch("fn1_w", "জাদুকর দাদু", 72, "male", "elder", "panjabi", "#5DADE2", "#1B4F72", "cap", acc = listOf("beard"), hand = "stick")
            ),
            listOf(
                "রূপকথার দুর্গ" to "মেঘের ওপরে ঝলমলে এই রাজ্যে সূর্য কখনো ডোবে না।",
                "জাদুর পোর্টাল" to "নীল চাবিটা ঘোরালেই তারার সেতু খুলে যাবে।",
                "মহাকাশের পথ" to "আমাদের সামনে ভাসছে রিং-পরা বেগুনি গ্রহ!",
                "সাহসের পরীক্ষা" to "ভালোবাসা আর সাহস থাকলে কোনো জাদুই অন্ধকার করতে পারে না।",
                "জয়ের উৎসব" to "রাজ্যের সব প্রদীপ আবার সোনালি আলোয় হেসে উঠল।"
            ), listOf("morning", "night", "night", "evening", "dawn"), "folk", "wind", "fantasy_adventure", "fantasy"),

        // v19: Fantasy — English (60s)
        spec("v19_fantasy_time_mirror_60s", "fantasy", "English", 60, "3d", "The Time Mirror", "fantasy", "historical", "futuristic",
            listOf(
                ch("fn2_z", "Zara", 15, "female", "female", "frock", "#AF7AC5", "#1B2631", "long"),
                ch("fn2_k", "Kai-9", 30, "male", "dramatic", "casual", "#00BCD4", "#263238", "short", species = "robot")
            ),
            listOf(
                "Mirror Gate" to "Step through carefully—this mirror bridges centuries!",
                "Old Courtyard" to "We just landed beside glowing sandstone palace domes.",
                "Neon Future" to "One spark forward, and neon skybridges surround us!"
            ), listOf("night", "sunset", "night"), "thrill", "wind", "fantasy_adventure", "fantasy"),

        // v20: Action — Bangla (90s)
        spec("v20_action_metro_rescue_90s", "action", "Bangla", 90, "comic", "ঢাকা মেট্রোতে দ্রুত উদ্ধার", "dhaka", "croad", "rooftop",
            listOf(
                ch("ac1_a", "ইন্সপেক্টর আরমান", 33, "male", "male", "suit", "#1B4F72", "#17202A", "short"),
                ch("ac1_b", "সাবা", 26, "female", "female", "casual", "#E74C3C", "#2C3E50", "bun"),
                ch("ac1_c", "ড্রোন রকি", 20, "male", "dramatic", "casual", "#00ACC1", "#263238", "short", species = "robot")
            ),
            listOf(
                "জরুরি বার্তা" to "দ্রুত এগোও! মেট্রো লাইনে হারানো ব্যাগটি এখনই খুঁজে বের করতে হবে।",
                "রাস্তার দৌড়" to "ট্রাফিক পেরিয়ে ছাদের সিঁড়ির দিকে ছুটছি!",
                "ছাদ থেকে স্ক্যান" to "ড্রোন রকি সংকেত ধরে ফেলেছে—ওই তো নীল ছাউনির নিচে!",
                "নিরাপদ উদ্ধার" to "সবাই নিরাপদ, পুরো শহরকে ধন্যবাদ সময়মতো সাহায্য করার জন্য!"
            ), listOf("noon", "noon", "evening", "sunset"), "thrill", "city", "cinematic_action", "action"),

        // v21: Action — English (60s)
        spec("v21_action_storm_boat_60s", "action", "English", 60, "anime", "River Rescue Squad", "mymen", "river", "mymen",
            listOf(
                ch("ac2_r", "Rayan", 29, "male", "male", "casual", "#117A65", "#1C2833", "short"),
                ch("ac2_t", "Tisha", 27, "female", "female", "casual", "#F39C12", "#2C3E50", "long")
            ),
            listOf(
                "Rising Tide" to "Strong winds hit the bridge—grab the safety rope now!",
                "Boat Sprint" to "Row straight toward the glowing lantern near the bank!",
                "Safe Shore" to "Everyone made it ashore before the lightning cleared!"
            ), listOf("rain", "rain", "dawn"), "thrill", "rain", "cinematic_action", "action"),

        // v22: Kids — Bangla (60s)
        spec("v22_kids_mango_grove_60s", "kids", "Bangla", 60, "kids", "রাজশাহীর মিষ্টি আম", "rajshahi", "tree", "village",
            listOf(
                ch("kd1_a", "টুকটুকি", 6, "female", "child", "frock", "#F1948A", "#641E16", "long"),
                ch("kd1_b", "বিল্টু", 7, "male", "child", "casual", "#58D68D", "#145A32", "curly")
            ),
            listOf(
                "সোনালি আম" to "দেখো বিল্টু, গাছে কত পাকা পাকা মিষ্টি আম ঝুলছে!",
                "ভাগ করে খাওয়া" to "বড় বটগাছের তলায় বসে সবাই মিলে আম খাব।",
                "খুশির ছড়া" to "ভাগ করে খেলে মিষ্টি আম দ্বিগুণ মজার হয়!"
            ), listOf("morning", "noon", "evening"), "fun", "birds", "kids_cartoon", "kids"),

        // v23: Kids — Banglish (30s)
        spec("v23_kids_alphabet_train_30s", "kids", "Banglish", 30, "kids", "Choo Choo Color Train", "station", "rangpur", "station",
            listOf(
                ch("kd2_m", "Mimi", 6, "female", "child", "frock", "#BB8FCE", "#4A235A", "long"),
                ch("kd2_r", "Rumi", 8, "male", "child", "casual", "#5DADE2", "#1B4F72", "short")
            ),
            listOf(
                "Red Train" to "Look Rumi, lal rang er train choo choo kore asche!",
                "Yellow Fields" to "Janala diye dekho, holud dhan khet koto shundor!",
                "Happy Wave" to "Bye bye train, abar asho amader gram e!"
            ), listOf("morning", "noon", "morning"), "fun", "birds", "kids_cartoon", "kids"),

        // v24: Moral — Bangla (90s)
        spec("v24_moral_honest_woodcutter_90s", "moral", "Bangla", 90, "storybook", "সততার সোনালি পুরস্কার", "sundarban", "river", "village",
            listOf(
                ch("mr1_w", "রহিম কাঠুরে", 38, "male", "male", "lungi", "#873600", "#1C2833", "short", acc = listOf("mustache")),
                ch("mr1_e", "নদী রক্ষক", 65, "male", "elder", "panjabi", "#F7F9F9", "#5D6D7E", "cap", acc = listOf("beard"))
            ),
            listOf(
                "কঠিন পরিশ্রম" to "বনের ধারে কাঠ কেটে রহিম সৎভাবে সংসার চালাত।",
                "হারানো কুড়াল" to "হঠাৎ তার লোহার কুড়ালটা নদীর গভীর জলে পড়ে গেল।",
                "লোভ নয়" to "সোনার কুড়াল দেখেও সে বলল, এটি আমার নিজের নয়!",
                "সততার জয়" to "সত্য বলার জন্য সে নিজেরটিসহ দুটিই উপহার পেল।"
            ), listOf("morning", "noon", "evening", "dawn"), "folk", "river", "normal", "moral"),

        // v25: Science — English (120s)
        spec("v25_science_mars_rover_2m", "science", "English", 120, "3d", "Red Planet Rover Log", "space", "observatory", "lab",
            listOf(
                ch("sc1_e", "Dr. Nadia", 36, "female", "female", "suit", "#2E86C1", "#2C3E50", "bun"),
                ch("sc1_b", "Rover Atlas", 10, "male", "dramatic", "casual", "#E67E22", "#34495E", "short", species = "robot"),
                ch("sc1_j", "Jonas", 29, "male", "male", "casual", "#1ABC9C", "#1C2833", "short", acc = listOf("glasses"))
            ),
            listOf(
                "Orbit Entry" to "Atlas is entering orbit beside the giant ringed planet!",
                "Dome Tracking" to "Our observatory dome locked onto the faint radio ping.",
                "Lab Readings" to "Sample tests confirm ancient dried riverbeds under the dust.",
                "Team Cheers" to "Curiosity just unlocked a whole new chapter of science!"
            ), listOf("night", "night", "morning", "noon"), "calm", "none", "educational", "educational"),

        // v26: Moral — Mixed Bn+En (60s)
        spec("v26_moral_patience_seed_60s", "moral", "Mixed Bn+En", 60, "handdrawn", "Patience Grows Trees", "rangpur", "tree", "rangpur",
            listOf(
                ch("mr2_g", "নানাভাই", 67, "male", "elder", "panjabi", "#D4AC0D", "#424949", "cap", acc = listOf("glasses"), hand = "stick"),
                ch("mr2_k", "Aisha", 9, "female", "child", "frock", "#EC7063", "#512E5F", "long")
            ),
            listOf(
                "Tiny Seed" to "নানাভাই, এই small seed কবে big tree হবে?",
                "Daily Care" to "Every day পানি দাও আর patience রাখো—nature takes time.",
                "Green Shade" to "ধৈর্য ধরলে আজকের ছোট স্বপ্নই একদিন big shadow দেবে!"
            ), listOf("morning", "noon", "sunset"), "folk", "birds", "normal", "moral")
    )

    internal fun ch(
        id: String, name: String, age: Int, gender: String, voiceType: String,
        outfit: String, shirt: String, pants: String, hair: String,
        hairColor: String = "#222222", acc: List<String> = emptyList(),
        hand: String = "none", species: String = "human"
    ) = CharacterProfile(
        id = id, name = name, age = age, gender = gender, voiceType = voiceType,
        outfitType = outfit, shirtColorHex = shirt, pantsColorHex = pants,
        hairStyle = hair, hairColorHex = hairColor, accessories = acc,
        handItem = hand, species = species
    )

    internal fun spec(
        id: String, genre: String, lang: String, targetSec: Int, style: String, title: String,
        loc1: String, loc2: String, loc3: String,
        chars: List<CharacterProfile>,
        beats: List<Pair<String, String>>,
        moods: List<String>,
        bgm: String, amb: String, format: String, storyType: String,
        props: List<String> = emptyList(),
        boardAt0: BoardComparison? = null,
        aspect: String = "16:9",
        stressTag: String = ""
    ): DemoSpec = DemoSpec(
        id = id, genre = genre, language = lang, targetDurationSec = targetSec,
        visualStyle = style, aspectRatio = aspect, stressTag = stressTag,
        build = {
            val locs = listOf(loc1, loc2, loc3)
            val perScene = targetSec.toFloat() / beats.size.toFloat()
            val scenes = beats.mapIndexed { idx, (scTitle, text) ->
                val spk = chars[idx % chars.size]
                val loc = locs[idx % locs.size]
                val mood = moods[idx % moods.size]
                mkScene(
                    id = "${id}_s${idx + 1}", num = idx + 1, title = scTitle, dur = perScene,
                    loc = loc, mood = mood,
                    cam = cams[idx % cams.size], move = moves[idx % moves.size],
                    light = when (mood) { "night" -> "night_glow"; "dawn", "sunset" -> "golden"; "rain", "snow" -> "cool"; else -> "natural" },
                    bgm = bgm, amb = if (mood == "rain") "rain" else amb,
                    sfx = if (idx == 0 && format == "cinematic_action") "whoosh" else if (idx == 2 && genre == "horror") "thunder" else "none",
                    trans = trans[idx % trans.size],
                    cast = chars.map { it.id }, spk = spk.id,
                    action = if (genre == "action") "run" else if (idx % 3 == 1) "point" else if (idx % 3 == 2) "wave" else "talk",
                    text = text,
                    emotion = when (genre) {
                        "comedy" -> if (idx % 2 == 0) "laughing" else "happy"
                        "horror" -> "fear"
                        "emotional", "drama" -> when {
                            idx == beats.lastIndex -> "happy"
                            idx == 2 && genre == "drama" -> "crying"
                            else -> "emotional"
                        }
                        "action" -> "excited"
                        "mystery" -> "serious"
                        else -> "happy"
                    },
                    props = if (idx == 0) props else emptyList(),
                    board = if (idx == 0) boardAt0 else null
                )
            }
            buildDirected(id, title, "$title — $genre ($lang)", storyType, lang, style, format, bgm, chars, scenes, aspect = aspect)
        }
    )
}
