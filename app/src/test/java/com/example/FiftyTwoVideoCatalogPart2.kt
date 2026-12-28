package com.example

import com.example.FiftyTwoVideoCatalogPart1.ch
import com.example.FiftyTwoVideoCatalogPart1.spec
import com.example.domain.CartoonProject
import com.example.domain.CharacterProfile
import com.example.domain.ProjectSettings
import com.example.domain.VisualCallout
import com.example.engine.AiStoryDirector
import com.example.engine.SeriesContinuityBuilder

object FiftyTwoVideoCatalogPart2 {

    fun buildAll(epProjectsOut: MutableMap<String, CartoonProject>): List<DemoSpec> = listOf(
        // v27: Historical — Bangla (120s)
        spec("v27_historical_royal_scribe_2m", "historical", "Bangla", 120, "storybook", "রাজদরবারের তরুণ লেখক", "historical", "room", "historical",
            listOf(
                ch("hs1_s", "সাবির", 26, "male", "male", "panjabi", "#7E5109", "#1C2833", "short", hand = "book"),
                ch("hs1_k", "জমিদার করিম", 59, "male", "elder", "panjabi", "#641E16", "#424949", "cap", acc = listOf("mustache")),
                ch("hs1_m", "নূরজাহান", 31, "female", "female", "saree", "#1B4F72", "#4A235A", "bun")
            ),
            listOf(
                "পুরোনো দরবার" to "প্রাসাদের খিলানে সকালের রোদ পড়তেই নথিপত্র খোলা হলো।",
                "গোপন পুঁথি" to "এই প্রাচীন খাতায় শতবর্ষ আগের সেচ ব্যবস্থার নকশা আছে।",
                "রানির সিদ্ধান্ত" to "এই জ্ঞান পুরো রাজ্যের সবার মাঝে ছড়িয়ে দেওয়া হোক।",
                "স্থাপত্যের গর্ব" to "ইতিহাস শুধু গল্প নয়—ভবিষ্যৎ গড়ার সবচেয়ে বড় শিক্ষক।"
            ), listOf("morning", "noon", "evening", "sunset"), "folk", "birds", "drama", "moral"),

        // v28: Historical — English (60s)
        spec("v28_historical_spice_trader_60s", "historical", "English", 60, "handdrawn", "Old Dhaka Spice Route", "historical", "market", "river",
            listOf(
                ch("hs2_m", "Merchant Karim", 47, "male", "elder", "panjabi", "#9A7D0A", "#2C3E50", "cap", acc = listOf("beard")),
                ch("hs2_a", "Farah", 23, "female", "female", "saree", "#C0392B", "#4A235A", "long")
            ),
            listOf(
                "Morning Trade" to "Golden caravans arrived at dawn with cardamom and silk.",
                "Busy Bazaar" to "Every merchant traded fair weights and honest smiles.",
                "River Departure" to "Wooden boats carried friendship downriver at sunset."
            ), listOf("dawn", "noon", "sunset"), "folk", "river", "normal", "adventure"),

        // v29: Problem-Solving — Bangla (90s)
        spec("v29_problem_flood_bridge_90s", "problem_solving", "Bangla", 90, "cartoon2d", "বন্যার পর বাঁশের সেতু", "river", "village", "mymen",
            listOf(
                ch("ps1_t", "তারেক", 31, "male", "male", "casual", "#1F618D", "#2C3E50", "short"),
                ch("ps1_s", "সুমাইয়া", 28, "female", "female", "saree", "#148F77", "#1C2833", "hijab"),
                ch("ps1_k", "খোকন", 14, "male", "child", "casual", "#D35400", "#34495E", "curly")
            ),
            listOf(
                "বিচ্ছিন্ন পথ" to "পানির স্রোতে ছোট সাঁকোটি ভেঙে পড়ার পথ বন্ধ হয়ে গেছে।",
                "নতুন পরিকল্পনা" to "সবাই মিলে মজবুত বাঁশ আর দড়ি জোগাড় করি।",
                "দলগত কাজ" to "একসাথে হাত লাগালে দুই ঘণ্টাতেই নতুন সেতু তৈরি!",
                "সহজ সমাধান" to "সমস্যা যত বড় হোক, বুদ্ধি ও একতা থাকলে সমাধান সহজ।"
            ), listOf("rain", "morning", "noon", "dawn"), "calm", "river", "educational", "educational"),

        // v30: Problem-Solving — Banglish (60s)
        spec("v30_problem_solar_blackout_60s", "problem_solving", "Banglish", 60, "3d", "Solar Backup Fix", "rooftop", "lab", "office",
            listOf(
                ch("ps2_a", "Adnan", 29, "male", "male", "casual", "#2874A6", "#1C2833", "short", acc = listOf("glasses")),
                ch("ps2_n", "Nusrat", 26, "female", "female", "casual", "#239B56", "#2C3E50", "long")
            ),
            listOf(
                "Power Out" to "Oops! Load-shedding e pura office ekhon dark hoye geche.",
                "Battery Check" to "Lab test kore dekhi rooftop solar panel full charged ache!",
                "Lights On" to "Awesome teamwork! Green power diye light abar on!"
            ), listOf("night", "morning", "noon"), "calm", "city", "educational", "educational"),

        // v31: Detective — Bangla (180s)
        spec("v31_detective_stolen_emerald_3m", "detective", "Bangla", 180, "comic", "হারানো পান্নার রহস্য", "historical", "office", "station",
            listOf(
                ch("dt1_i", "গোয়েন্দা শামীম", 37, "male", "male", "suit", "#34495E", "#17202A", "short", acc = listOf("glasses")),
                ch("dt1_a", "নীলা", 25, "female", "female", "suit", "#9B59B6", "#2C3E50", "bun"),
                ch("dt1_s", "সিকিউরিটি চাচা", 56, "male", "elder", "suit", "#566573", "#1C2833", "cap", acc = listOf("mustache"))
            ),
            listOf(
                "চুরি হওয়া রত্ন" to "জাদুঘরের কাচের বাক্স থেকে সবুজ পান্নাটি উধাও!",
                "প্রথম সূত্র" to "ডেস্কের ওপর একটি ছেঁড়া টিকিট পাওয়া গেছে।",
                "সময়ের হিসাব" to "সিসিটিভি অনুযায়ী রাত নয়টায় কেউ পেছনের করিডোর পেরিয়েছিল।",
                "দ্রুত ধাওয়া" to "সাতটা চল্লিশের আগে আমাদের মূল ফটকে পৌঁছাতে হবে।",
                "রত্ন উদ্ধার" to "নীল ব্যাগের ভেতর পান্নাটি অক্ষত অবস্থায় পাওয়া গেল!",
                "বুদ্ধির জয়" to "ছোট সূত্র অবহেলা না করলেই বড় রহস্য সমাধান হয়।"
            ), listOf("night", "morning", "noon", "evening", "sunset", "morning"), "thrill", "city", "horror_mystery", "mystery"),

        // v32: Detective — English (90s)
        spec("v32_detective_forged_map_90s", "detective", "English", 90, "anime", "The Forged Compass Map", "office", "market", "observatory",
            listOf(
                ch("dt2_m", "Detective Mia", 30, "female", "female", "suit", "#1B4F72", "#17202A", "long"),
                ch("dt2_l", "Liam", 31, "male", "male", "casual", "#B03A2E", "#2C3E50", "short")
            ),
            listOf(
                "Ink Clue" to "Notice how the compass ink smudges? This map is a copy!",
                "Market Check" to "The paper seller confirmed someone bought gold ink yesterday.",
                "Star Match" to "Comparing stars at the observatory reveals the true coordinates!",
                "Case Closed" to "Precision beats guesswork on every detective mission."
            ), listOf("noon", "morning", "night", "dawn"), "thrill", "none", "horror_mystery", "mystery"),

        // v33: Survival — Bangla (120s)
        spec("v33_survival_desert_oasis_2m", "survival", "Bangla", 120, "cartoon2d", "মরুভূমিতে পানির খোঁজ", "desert", "desert", "desert",
            listOf(
                ch("sv1_a", "আরিফ", 29, "male", "male", "casual", "#BA4A00", "#34495E", "short"),
                ch("sv1_m", "মীম", 26, "female", "female", "casual", "#1F618D", "#2C3E50", "long"),
                ch("sv1_g", "পথপ্রদর্শক", 51, "male", "elder", "panjabi", "#D5D8DC", "#566573", "cap", acc = listOf("beard"))
            ),
            listOf(
                "তপ্ত দুপুর" to "মরুভূমির বালিতে পানির বোতল প্রায় শেষ হয়ে এসেছে।",
                "বুদ্ধিমান কৌশল" to "ছায়ায় বিশ্রাম নিয়ে সূর্যাস্তের পরে হাঁটা শুরু করি।",
                "পাখির ইশারা" to "ওই দেখো, পাখিগুলো পূর্ব দিকের সবুজ গাছের দিকে উড়ছে!",
                "মরূদ্যান উদ্ধার" to "ঠান্ডা পানির উৎস পেয়ে সবাই স্বস্তির নিঃশ্বাস ফেলল।"
            ), listOf("noon", "sunset", "dawn", "morning"), "thrill", "wind", "fantasy_adventure", "adventure"),

        // v34: Survival — English (60s)
        spec("v34_survival_cyclone_night_60s", "survival", "English", 60, "comic", "Cyclone Shelter Night", "coxs", "school", "coxs",
            listOf(
                ch("sv2_r", "Rifat", 34, "male", "male", "casual", "#2E86C1", "#1C2833", "short"),
                ch("sv2_p", "Priya", 32, "female", "female", "saree", "#C0392B", "#4A235A", "bun")
            ),
            listOf(
                "Storm Alert" to "Dark waves are rising—move everyone to higher shelter!",
                "Safe Inside" to "The school building kept every neighbor dry and safe.",
                "Bright Sunrise" to "By sunrise, calm seas returned and cleanup began together."
            ), listOf("rain", "night", "dawn"), "thrill", "rain", "drama", "adventure"),

        // v35: Travel — Bangla (90s)
        spec("v35_travel_coxs_dawn_90s", "travel", "Bangla", 90, "storybook", "কক্সবাজারের ভোরের ঢেউ", "coxs", "coxs", "market",
            listOf(
                ch("tr1_s", "শাওন", 25, "male", "male", "casual", "#00897B", "#1C2833", "short"),
                ch("tr1_f", "ফারিহা", 23, "female", "female", "frock", "#F48FB1", "#4A235A", "long")
            ),
            listOf(
                "সোনালি ভোর" to "ভোরের প্রথম আলোয় সমুদ্রের পানি ঝিকমিক করছে।",
                "নারিকেল গাছের ছায়া" to "ঢেউয়ের শব্দ শুনলে সব ক্লান্তি মুহূর্তেই দূর হয়ে যায়।",
                "ঝিনুক বাজার" to "পরিবারের সবার জন্য রঙিন ঝিনুকের স্মারক কিনে নিলাম।",
                "বিদায় সূর্যাস্ত" to "সাগরের বুকে সূর্যাস্তের এই দৃশ্য সারাজীবন মনে থাকবে।"
            ), listOf("dawn", "morning", "noon", "sunset"), "calm", "river", "normal", "adventure"),

        // v36: Travel — Banglish (30s)
        spec("v36_travel_bandarban_clouds_30s", "travel", "Banglish", 30, "handdrawn", "Megher Desh Bandarban", "bandarban", "bandarban", "bandarban",
            listOf(
                ch("tr2_i", "Imtiyaz", 26, "male", "male", "hoodie", "#1ABC9C", "#2C3E50", "curly"),
                ch("tr2_r", "Ritu", 24, "female", "female", "casual", "#F39C12", "#34495E", "long")
            ),
            listOf(
                "Above Clouds" to "Bhai dekho, paharer upore megh hater kache bhasche!",
                "Cool Breeze" to "Ei thanda fog e ek cup gorom cha holo pure heaven!",
                "Memory Saved" to "Best weekend escape ever—abar ashbo next winter e!"
            ), listOf("fog", "morning", "sunset"), "folk", "wind", "normal", "adventure"),

        // v37: Friendship — Bangla (60s)
        spec("v37_friendship_new_student_60s", "friendship", "Bangla", 60, "kids", "নতুন বন্ধুর প্রথম দিন", "school", "classroom", "tree",
            listOf(
                ch("fr1_a", "অভি", 10, "male", "child", "casual", "#3498DB", "#2C3E50", "short"),
                ch("fr1_r", "রাইসা", 10, "female", "child", "frock", "#F5B041", "#5D6D7E", "long"),
                ch("fr1_n", "তাহমিদ", 10, "male", "child", "casual", "#2ECC71", "#1B4F72", "curly")
            ),
            listOf(
                "নতুন মুখ" to "রাইসা, আমার পাশে বসো—আজ আমরা তোমাকে স্কুলটা ঘুরিয়ে দেখাব।",
                "একসাথে পড়া" to "বই ভাগ করে পড়লে কঠিন অঙ্কটাও দারুণ সহজ লাগে!",
                "খেলার মাঠ" to "প্রথম দিনেই আমরা তিনজন হয়ে গেলাম সেরা বন্ধু!"
            ), listOf("morning", "noon", "evening"), "fun", "birds", "kids_cartoon", "kids"),

        // v38: Friendship — Mixed Bn+En (90s)
        spec("v38_friendship_cycle_race_90s", "friendship", "Mixed Bn+En", 90, "anime", "Fair Play Race", "vroad", "rangpur", "vroad",
            listOf(
                ch("fr2_s", "Sakib", 15, "male", "male", "casual", "#E74C3C", "#1C2833", "short"),
                ch("fr2_d", "Dipa", 15, "female", "female", "casual", "#8E44AD", "#2C3E50", "long")
            ),
            listOf(
                "Ready Line" to "Three, two, one—আজকের bicycle race শুরু হলো!",
                "Slip Turn" to "ওহ নো! ধানের খেতের মোড়ে Dipa পড়ে গেছে—আমি থামছি!",
                "True Winner" to "Winning trophy নয়, বন্ধুর পাশে দাঁড়ানোই real championship!",
                "Finish Together" to "আমরা দুজন একসাথেই finish line পার করলাম!"
            ), listOf("morning", "noon", "evening", "sunset"), "fun", "birds", "normal", "adventure"),

        // v39: Family — Romance-free Bangla (60s)
        spec("v39_family_grandpa_radio_60s", "family", "Bangla", 60, "storybook", "দাদুর পুরোনো রেডিও", "room", "porch", "room",
            listOf(
                ch("rf1_g", "নুরুল দাদু", 73, "male", "elder", "panjabi", "#BDC3C7", "#424949", "cap", acc = listOf("glasses", "beard"), hand = "stick"),
                ch("rf1_k", "তানহা", 8, "female", "child", "frock", "#5DADE2", "#1B4F72", "long")
            ),
            listOf(
                "পুরোনো সুর" to "দাদু, এই বাক্স থেকে এত মিষ্টি পুরোনো গান আসে কীভাবে?",
                "স্মৃতির গল্প" to "আমি ছোটবেলায় এই রেডিও শুনেই খবরের অপেক্ষা করতাম।",
                "নতুন বন্ধন" to "দাদুর গল্প আর সুর শুনে সন্ধ্যাটা হয়ে গেল জাদুময়।"
            ), listOf("evening", "sunset", "night"), "folk", "none", "normal", "emotional"),

        // v40: Science — Bangla (30s)
        spec("v40_science_quantum_prism_30s", "science", "Bangla", 30, "3d", "রামধনু ও আলোর বিজ্ঞান", "lab", "classroom", "lab",
            listOf(
                ch("qs1_p", "ড. ফয়সাল", 39, "male", "male", "suit", "#1A5276", "#1C2833", "short", acc = listOf("glasses")),
                ch("qs1_s", "সাদিয়া", 14, "female", "female", "casual", "#1ABC9C", "#2C3E50", "long")
            ),
            listOf(
                "সাদা আলো" to "প্রিজমের ভেতর দিয়ে সাদা আলো সাত রঙে ভেঙে যায়!",
                "বৃষ্টির পর" to "আকাশে বৃষ্টির ফোঁটা ঠিক এই প্রিজমের মতোই কাজ করে।",
                "বিজ্ঞানের মজা" to "সবুজ থেকে বেগুনি—পুরো রামধনু তৈরি হয় আলোয়!"
            ), listOf("morning", "noon", "noon"), "calm", "none", "educational", "educational"),

        // v41: City Office Comedy — English (60s)
        spec("v41_comedy_office_printer_60s", "comedy", "English", 60, "cartoon2d", "The Rebel Printer", "office", "office", "croad",
            listOf(
                ch("of1_b", "Boss Kevin", 45, "male", "elder", "suit", "#2C3E50", "#17202A", "bald", acc = listOf("glasses")),
                ch("of1_e", "Tina", 27, "female", "female", "suit", "#EC7063", "#34495E", "bun")
            ),
            listOf(
                "Paper Jam" to "Tina, why did the printer spit out fifty cat memes?",
                "Quick Fix" to "Oops—wrong Wi-Fi button! At least morale just jumped 200%!",
                "Friday Walk" to "Let's grab coffee outside and retry Monday's slides!"
            ), listOf("morning", "noon", "sunset"), "fun", "city", "comedy", "funny"),

        // v42: Continuity Stress G — Episode 1 of 3-Part Trilogy!
        DemoSpec(
            id = "v42_trilogy_ep1", genre = "serial", language = "Bangla", targetDurationSec = 60,
            visualStyle = "anime", stressTag = "G_CONTINUITY_EP1",
            build = {
                val cast = trilogyCast()
                val scenes = listOf(
                    Triple("village", "পর্ব ১: তামার কম্পাস", "দাদু, উঠানের মাটি খুঁড়ে এই উজ্জ্বল তামার কম্পাসটা পেলাম!"),
                    Triple("historical", "প্রাসাদের সূত্র", "কম্পাসের কাঁটা সোজা ওই পুরোনো প্রাসাদের দেয়ালের দিকে ঘুরছে।"),
                    Triple("portal", "রহস্যময় দরজা", "দেখো! দেয়ালে হাত রাখতেই নীল আলোর দরজাটা জেগে উঠল!"),
                    Triple("portal", "ক্লিফহ্যাঙ্গার", "ভেতর থেকে অচেনা শব্দ আসছে—পর্ব ২-এ আমরা ভেতরে ঢুকব!")
                ).mapIndexed { i, (l, t, tx) ->
                    mkScene("ep1_t_${i + 1}", i + 1, t, 15f, l, if (i >= 2) "night" else "sunset",
                        if (i == 3) "closeup" else "medium", "dolly_in", if (i >= 2) "night_glow" else "golden",
                        "thrill", "wind", if (i == 2) "magic" else "none", "crossfade",
                        cast.map { it.id }, cast[i % cast.size].id, if (i == 2) "point" else "talk",
                        tx, if (i == 3) "surprise" else "excited", role = if (i == 3) "cliffhanger" else "",
                        props = if (i == 2) listOf("key_glow") else emptyList())
                }
                val base = buildDirected("v42_trilogy_ep1", "সোনার কম্পাস (পর্ব ১)", "ধারাবাহিক গল্প পর্ব ১", "mystery", "Bangla", "anime", "serial", "thrill", cast, scenes)
                val final = base.copy(series = SeriesContinuityBuilder.initializeEpisode1Series(base))
                epProjectsOut["v42_trilogy_ep1"] = final
                final
            }
        ),

        // v43: Continuity Stress G — Episode 2 (scrambled AI temp IDs & colors!)
        DemoSpec(
            id = "v43_trilogy_ep2", genre = "serial", language = "Bangla", targetDurationSec = 60,
            visualStyle = "anime", stressTag = "G_CONTINUITY_EP2", continuedFromId = "v42_trilogy_ep1",
            build = {
                val ep1 = epProjectsOut["v42_trilogy_ep1"]!!
                val scrambled = listOf(
                    ch("tmp_ep2_1", "কামাল দাদু", 69, "male", "elder", "casual", "#111111", "#222222", "short"),
                    ch("tmp_ep2_2", "মৌরি", 11, "female", "child", "casual", "#00FF00", "#111111", "short"),
                    ch("tmp_ep2_3", "সাঈদ", 14, "male", "male", "casual", "#FF00FF", "#000000", "short")
                )
                val scenes = listOf(
                    Triple("underground", "পর্ব ২: পাতাল গুহা", "দরজা পেরিয়ে আমরা গভীর নীল স্ফটিকের গুহায় ঢুকে পড়েছি!"),
                    Triple("desert", "মরুভূমির পথ", "গুহার অন্য প্রান্ত সোজা প্রাচীন পিরামিডের মরুভূমিতে বের হলো!"),
                    Triple("futuristic", "ভবিষ্যতের শহর", "অবিশ্বাস্য! দ্বিতীয় দরজাটা আমাদের ভবিষ্যতের উজ্জ্বল শহরে আনল!"),
                    Triple("futuristic", "পর্ব ২ সমাপ্তি", "এখন আমাদের বাড়ি ফেরার চাবি খুঁজতে হবে—চলবে পর্ব ৩-এ!")
                ).mapIndexed { i, (l, t, tx) ->
                    mkScene("ep2_t_${i + 1}", i + 1, t, 15f, l, if (i == 1) "sunset" else "night",
                        if (i == 0) "wide" else "medium", "tracking", "night_glow",
                        "thrill", "wind", if (i == 2) "whoosh" else "none", "crossfade",
                        scrambled.map { it.id }, scrambled[i % scrambled.size].id, "point", tx, "excited",
                        role = if (i == 3) "cliffhanger" else "")
                }
                val raw = buildDirected("v43_trilogy_ep2", "সোনার কম্পাস (পর্ব ২)", "আগের গল্পের Episode 2 বানাও", "mystery", "Bangla", "anime", "serial", "thrill", scrambled, scenes, previousEp = ep1)
                val final = raw.copy(series = SeriesContinuityBuilder.buildNextEpisodeInfo(ep1))
                epProjectsOut["v43_trilogy_ep2"] = final
                final
            }
        ),

        // v44: Continuity Stress G — Episode 3 Finale (scrambled AI temp IDs & colors!)
        DemoSpec(
            id = "v44_trilogy_ep3", genre = "serial", language = "Bangla", targetDurationSec = 60,
            visualStyle = "anime", stressTag = "G_CONTINUITY_EP3", continuedFromId = "v43_trilogy_ep2",
            build = {
                val ep2 = epProjectsOut["v43_trilogy_ep2"]!!
                val scrambled = listOf(
                    ch("tmp_ep3_1", "কামাল দাদু", 69, "male", "elder", "casual", "#333333", "#444444", "short"),
                    ch("tmp_ep3_2", "মৌরি", 11, "female", "child", "casual", "#AA0000", "#111111", "short"),
                    ch("tmp_ep3_3", "সাঈদ", 14, "male", "male", "casual", "#0000AA", "#222222", "short")
                )
                val scenes = listOf(
                    Triple("futuristic", "পর্ব ৩: শেষ চাবি", "ভবিষ্যতের টাওয়ারে আমরা হারানো সোনালি চাবিটা খুঁজে পেয়েছি!"),
                    Triple("portal", "ফেরার দরজা", "তিনটি আলো মিলে যেতেই ফেরার পোর্টাল খুলে গেল।"),
                    Triple("village", "নিরাপদ প্রত্যাবর্তন", "দাদু, আমরা সবাই অক্ষত অবস্থায় নিজেদের গ্রামে ফিরে এসেছি!"),
                    Triple("village", "মহা সমাপ্তি", "তিন পর্বের এই অভিযান প্রমাণ করল—সাহস আর ঐক্যই সেরা শক্তি!")
                ).mapIndexed { i, (l, t, tx) ->
                    mkScene("ep3_t_${i + 1}", i + 1, t, 15f, l, if (i <= 1) "night" else "dawn",
                        if (i == 3) "wide" else "medium", "dolly_out", if (i <= 1) "night_glow" else "golden",
                        if (i <= 1) "thrill" else "folk", "birds", if (i == 1) "magic" else "none", "fade",
                        scrambled.map { it.id }, scrambled[i % scrambled.size].id, if (i == 3) "wave" else "point",
                        tx, if (i == 3) "happy" else "excited", props = if (i == 1) listOf("door_mystery", "key_glow") else emptyList())
                }
                val raw = buildDirected("v44_trilogy_ep3", "সোনার কম্পাস (পর্ব ৩)", "আগের গল্পের Episode 3 সমাপ্তি বানাও", "mystery", "Bangla", "anime", "serial", "folk", scrambled, scenes, previousEp = ep2)
                raw.copy(series = SeriesContinuityBuilder.buildNextEpisodeInfo(ep2))
            }
        ),

        // v45: STRESS A — 7-Character Crowd/Group Scene Stress!
        spec("v45_stress_a_7_characters", "family", "Bangla", 90, "cartoon2d", "উৎসবের ৭ জন চরিত্র", "village", "school", "market",
            listOf(
                ch("sa_1", "দাদু", 72, "male", "elder", "panjabi", "#FDFEFE", "#566573", "cap", acc = listOf("beard"), hand = "stick"),
                ch("sa_2", "দাদি", 67, "female", "elder", "saree", "#AF7AC5", "#4A235A", "bun", hairColor = "#D5D8DC"),
                ch("sa_3", "বাবা", 41, "male", "male", "suit", "#1F618D", "#1C2833", "short", acc = listOf("mustache")),
                ch("sa_4", "মা", 37, "female", "female", "saree", "#C0392B", "#512E5F", "long"),
                ch("sa_5", "কিশোর", 16, "male", "male", "hoodie", "#27AE60", "#2C3E50", "curly"),
                ch("sa_6", "কিশোরী", 14, "female", "female", "frock", "#F39C12", "#4A235A", "long"),
                ch("sa_7", "ছোট্ট বাবু", 6, "male", "child", "casual", "#5DADE2", "#1B4F72", "short")
            ),
            listOf(
                "৭ জনের শুভেচ্ছা" to "দাদুর উঠানে আজ পরিবারের সবাই একসাথে জমায়েত হয়েছি!",
                "দাদির গল্প" to "সবাই ভালোভাবে দাঁড়াও, স্কুলের মাঠে বড় ছবি তুলব।",
                "বাজারের আনন্দ" to "কেউ মিষ্টি, কেউ খেলনা—সবার পছন্দ আজ আলাদা!",
                "একসাথে উল্লাস" to "সাত জন একসাথে থাকলেই ছোট উঠানও উৎসব হয়ে ওঠে!"
            ), listOf("morning", "noon", "evening", "sunset"), "fun", "birds", "normal", "funny", stressTag = "A_CHARACTER_STRESS"),

        // v46: STRESS B — 10 Distinct Demographic Voices!
        DemoSpec(
            id = "v46_stress_b_10_voices", genre = "educational", language = "Bangla", targetDurationSec = 60,
            visualStyle = "cartoon2d", stressTag = "B_VOICE_STRESS",
            build = {
                val voices = listOf(
                    ch("vb_01", "শিশু ছেলে (৬)", 6, "male", "child", "casual", "#3498DB", "#2C3E50", "short"),
                    ch("vb_02", "কিশোর (১৫)", 15, "male", "male", "hoodie", "#1ABC9C", "#1C2833", "curly"),
                    ch("vb_03", "যুবক (২৫)", 25, "male", "male", "casual", "#2980B9", "#2C3E50", "short"),
                    ch("vb_04", "মধ্যবয়স্ক (৪৫)", 45, "male", "male", "suit", "#566573", "#17202A", "short", acc = listOf("mustache")),
                    ch("vb_05", "বৃদ্ধ (৭৪)", 74, "male", "elder", "panjabi", "#FDFEFE", "#424949", "cap", acc = listOf("beard", "glasses"), hand = "stick"),
                    ch("vb_06", "শিশু মেয়ে (৬)", 6, "female", "child", "frock", "#F1948A", "#512E5F", "long"),
                    ch("vb_07", "কিশোরী (১৫)", 15, "female", "female", "frock", "#AF7AC5", "#4A235A", "long"),
                    ch("vb_08", "যুবতী (২৫)", 25, "female", "female", "saree", "#F5B041", "#5D6D7E", "bun"),
                    ch("vb_09", "মধ্যবয়স্ক নারী (৪৫)", 45, "female", "female", "saree", "#C0392B", "#4A235A", "bun"),
                    ch("vb_10", "বৃদ্ধা (৭৪)", 74, "female", "elder", "saree", "#9B59B6", "#34495E", "bun", hairColor = "#D5D8DC")
                )
                val scenes = voices.mapIndexed { idx, c ->
                    mkScene("vb_s${idx + 1}", idx + 1, c.name, 6f, if (idx % 2 == 0) "village" else "room",
                        "morning", "medium", "static", "natural", "calm", "none", "none", "fade",
                        listOf(c.id), c.id, "talk", "নমস্কার, আমি ${c.name}—আমার কণ্ঠের স্বর সবার থেকে আলাদা।", "neutral")
                }
                buildDirected("v46_stress_b_10_voices", "১০টি আলাদা কণ্ঠস্বর প্রদর্শনী", "১০টি আলাদা বয়স ও লিঙ্গের ভয়েস টেস্ট", "educational", "Bangla", "cartoon2d", "normal", "calm", voices, scenes)
            }
        ),

        // v47: STRESS C — 14 Emotions on Single Character!
        DemoSpec(
            id = "v47_stress_c_14_emotions", genre = "drama", language = "Bangla", targetDurationSec = 60,
            visualStyle = "cartoon2d", stressTag = "C_EMOTION_STRESS",
            build = {
                val hero = ch("em_hero", "রাফি", 22, "male", "male", "hoodie", "#2980B9", "#1C2833", "short")
                val emos = listOf(
                    "neutral" to "আমি একদম শান্তভাবে কথা বলছি।",
                    "happy" to "আজ আমার মন দারুণ খুশি!",
                    "sad" to "বন্ধু চলে যাওয়ায় মন খারাপ লাগছে।",
                    "angry" to "অন্যায় আমি কখনো মেনে নেব না!",
                    "fear" to "অন্ধকারে ওখানে কে দাঁড়িয়ে আছে?",
                    "surprise" to "ওরে বাপরে! এমন চমক আশা করিনি!",
                    "excited" to "দারুণ! আমরা প্রথম হয়েছি!",
                    "nervous" to "ইয়ে... পরীক্ষার ফল কী হবে কে জানে!",
                    "serious" to "মন দিয়ে শোনো, সিদ্ধান্তটা জরুরি।",
                    "emotional" to "তোমাদের ভালোবাসায় চোখ ভিজে এল।",
                    "whisper" to "চুপ, আস্তে বলো কেউ যেন না শোনে।",
                    "shouting" to "সবাই তাড়াতাড়ি সামনে থেকে সরে যাও!",
                    "crying" to "আমি আর পারছি না... কষ্ট হচ্ছে খুব।",
                    "laughing" to "হাহাহা! এটা আজকের সেরা কৌতুক!"
                )
                val scenes = emos.mapIndexed { idx, (emo, tx) ->
                    mkScene("em_s${idx + 1}", idx + 1, emo, 4.3f, "room", if (emo in listOf("fear", "whisper")) "night" else "morning",
                        "closeup", "dolly_in", "natural", "none", "none", "none", "none",
                        listOf(hero.id), hero.id, if (emo == "crying") "cry" else "talk", tx, emo)
                }
                buildDirected("v47_stress_c_14_emotions", "১৪টি আবেগ প্রদর্শনী", "একই চরিত্রে ১৪টি আলাদা আবেগ", "emotional", "Bangla", "cartoon2d", "drama", "none", listOf(hero), scenes)
            }
        ),

        // v48: STRESS D — Environment Stress (Every New + Classic World!)
        DemoSpec(
            id = "v48_stress_d_all_worlds", genre = "travel", language = "Mixed Bn+En", targetDurationSec = 90,
            visualStyle = "3d", stressTag = "D_ENVIRONMENT_STRESS",
            build = {
                val c1 = ch("wd_1", "Explorer Avi", 28, "male", "male", "casual", "#E67E22", "#1C2833", "short")
                val c2 = ch("wd_2", "Nina", 26, "female", "female", "casual", "#1ABC9C", "#2C3E50", "long")
                val tour = listOf(
                    Triple("desert", "sunset", "Golden desert dunes & pyramids!"),
                    Triple("hospital", "morning", "Clean hospital ward with ECG monitor!"),
                    Triple("station", "evening", "Train passing under the station clock!"),
                    Triple("historical", "dawn", "Ancient heritage palace domes at dawn!"),
                    Triple("futuristic", "night", "Neon cyber city with sky shuttles!"),
                    Triple("underground", "night", "Glowing crystals deep underground!"),
                    Triple("lab", "noon", "Bright science lab workspace!"),
                    Triple("fantasy", "morning", "Fairytale castle above the clouds!"),
                    Triple("bandarban", "snow", "Snowy mountain pass in winter!"),
                    Triple("village", "rain", "Monsoon rain over rural village!")
                )
                val scenes = tour.mapIndexed { i, (l, m, tx) ->
                    mkScene("wd_s${i + 1}", i + 1, "$l/$m", 9f, l, m, "wide", "pan_right",
                        if (m == "night") "night_glow" else if (m == "sunset" || m == "dawn") "golden" else "natural",
                        "calm", if (m == "rain") "rain" else "wind", "whoosh", "slide",
                        listOf(c1.id, c2.id), if (i % 2 == 0) c1.id else c2.id, "point", tx, "excited")
                }
                buildDirected("v48_stress_d_all_worlds", "All Worlds Environment Stress", "Test all indoor/outdoor/weather environments", "adventure", "Mixed Bn+En", "3d", "fantasy_adventure", "calm", listOf(c1, c2), scenes)
            }
        ),

        // v49: STRESS E — Camera Angles, Movements & Transitions!
        DemoSpec(
            id = "v49_stress_e_camera_moves", genre = "action", language = "English", targetDurationSec = 60,
            visualStyle = "cartoon2d", stressTag = "E_CAMERA_STRESS",
            build = {
                val c1 = ch("cm_1", "Alex", 25, "male", "male", "hoodie", "#3498DB", "#1C2833", "short")
                val c2 = ch("cm_2", "Sara", 24, "female", "female", "frock", "#E74C3C", "#2C3E50", "long")
                val shots = listOf(
                    Triple("establishing", "zoom_in", "fade"),
                    Triple("wide", "pan_left", "slide"),
                    Triple("medium", "pan_right", "crossfade"),
                    Triple("closeup", "dolly_in", "zoom"),
                    Triple("low_angle", "tilt_up", "slide"),
                    Triple("high_angle", "tilt_down", "fade"),
                    Triple("action", "tracking", "crossfade"),
                    Triple("aerial", "orbit", "zoom")
                )
                val scenes = shots.mapIndexed { i, (ang, mv, tr) ->
                    mkScene("cm_s${i + 1}", i + 1, "$ang/$mv", 7.5f, if (i % 2 == 0) "city" else "rooftop",
                        if (i % 2 == 0) "sunset" else "morning", ang, mv, "golden", "thrill", "city", "whoosh", tr,
                        listOf(c1.id, c2.id), if (i % 2 == 0) c1.id else c2.id, if (ang == "action") "run" else "walk",
                        "Camera angle $ang with $mv movement and $tr transition!", "excited")
                }
                buildDirected("v49_stress_e_camera_moves", "Camera Movement Stress", "All camera angles, moves and transitions", "action", "English", "cartoon2d", "cinematic_action", "thrill", listOf(c1, c2), scenes)
            }
        ),

        // v50: STRESS F — Full Audio Mix (Dialogue + Narration + BGM + Ambient + SFX + Ducking!)
        DemoSpec(
            id = "v50_stress_f_audio_mix", genre = "adventure", language = "Bangla", targetDurationSec = 90,
            visualStyle = "storybook", stressTag = "F_AUDIO_STRESS",
            build = {
                val c1 = ch("au_1", "কথক", 40, "male", "dramatic", "suit", "#34495E", "#17202A", "short")
                val c2 = ch("au_2", "হিয়া", 19, "female", "female", "casual", "#E91E63", "#2C3E50", "long")
                val scenes = listOf(
                    Triple("river", "rain", "thunder") to "বৃষ্টির শব্দ, নদীর ঢেউ আর থ্রিল মিউজিকের মধ্যে সংলাপ স্পষ্ট থাকছে।",
                    Triple("station", "evening", "door") to "স্টেশনের বাতাস আর মিউজিক ডায়ালগের সময় নিজেই কমে যাচ্ছে।",
                    Triple("portal", "night", "magic") to "জাদুর SFX বাজলেও কণ্ঠস্বর একদম পরিষ্কার শোনা যাচ্ছে।",
                    Triple("village", "dawn", "pop") to "ভোরের পাখি আর হালকা সুরের সাথে অডিও ক্লিপিং শূন্য।"
                ).mapIndexed { i, (t, tx) ->
                    mkScene("au_s${i + 1}", i + 1, "Audio Mix ${i + 1}", 22.5f, t.first, t.second,
                        "medium", "dolly_in", "dramatic", "thrill", if (t.second == "rain") "rain" else "river",
                        t.third, "crossfade", listOf(c1.id, c2.id), if (i % 2 == 0) c1.id else c2.id,
                        "talk", tx, "serious", narration = if (i % 2 == 0) "voiceover" else "",
                        callouts = listOf(VisualCallout("ডাকিং সক্রিয়", "BGM অটো কমেছে", 0.72f, 0.14f)))
                }
                buildDirected("v50_stress_f_audio_mix", "অডিও মিক্স ও ডাকিং স্ট্রেস", "ডায়ালগ + মিউজিক + অ্যাম্বিয়েন্ট + SFX স্ট্রেস", "adventure", "Bangla", "storybook", "drama", "thrill", listOf(c1, c2), scenes, duckBgm = true, bgmVol = 0.75f, ambientVol = 0.65f)
            }
        ),

        // v51: Vertical 9:16 Short (30s) — Banglish
        spec("v51_vertical_short_30s", "kids", "Banglish", 30, "kids", "Choto Bike Ride", "vroad", "river", "vroad",
            listOf(
                ch("vs_1", "Joy", 12, "male", "child", "casual", "#FF7043", "#2C3E50", "curly"),
                ch("vs_2", "Maya", 11, "female", "child", "frock", "#42A5F5", "#4A235A", "long")
            ),
            listOf(
                "Morning Ride" to "Shokaler fresh batash e cycle race darun lagche!",
                "River Break" to "Nodir kache ektu thami ar pani kheye nei!",
                "Sunset Home" to "Bikel er agey bari phire maa ke golpo bolbo!"
            ), listOf("morning", "noon", "sunset"), "fun", "birds", "kids_cartoon", "kids", aspect = "9:16", stressTag = "VERTICAL_9_16"),

        // v52: 5-Minute Futuristic Cyber-Detective Finale (300s) — Comic Style, Mixed Bn+En!
        DemoSpec(
            id = "v52_cyber_finale_5min", genre = "detective", language = "Mixed Bn+En", targetDurationSec = 300,
            visualStyle = "comic", stressTag = "LONG_5MIN_FINALE",
            build = {
                val cast = listOf(
                    ch("cf_1", "Agent Zara", 28, "female", "female", "suit", "#00ACC1", "#1C2833", "long"),
                    ch("cf_2", "Neo-Bot 7", 20, "male", "dramatic", "casual", "#5C6BC0", "#263238", "short", species = "robot"),
                    ch("cf_3", "Inspector Rafi", 44, "male", "male", "suit", "#455A64", "#17202A", "short", acc = listOf("glasses", "mustache")),
                    ch("cf_4", "Dr. Lina", 35, "female", "female", "suit", "#EC407A", "#2C3E50", "bun")
                )
                val locs = listOf("futuristic", "lab", "rooftop", "station", "underground", "observatory")
                val beats = listOf(
                    "Neon Signal" to "রাতের cyber city skyline-এ হঠাৎ unknown blue signal জ্বলে উঠল!",
                    "Lab Decode" to "Dr. Lina confirmed—signal আসছে শহরটার পুরোনো underground grid থেকে।",
                    "Rooftop Watch" to "ছাদের ওপর থেকে moving shuttle-এর পেছনে রহস্যময় আলো দেখা গেল।",
                    "Midnight Train" to "Platform clock-এ ঠিক ১২টা—শেষ train-এ কেউ encrypted box রেখে গেছে!",
                    "Tunnel Entry" to "সাবধানে নামো, এই গুহার glowing crystal আমাদের পথ দেখাচ্ছে।",
                    "Star Coordinates" to "Observatory-এর নকশা বলছে, মূল server উত্তর দিকে লুকানো!",
                    "Second Signal" to "Neo-Bot 7 warning দিল—দ্বিতীয় drone team দ্রুত এদিকে আসছে।",
                    "Power Clue" to "Lab test-এ মিলল, চুরি যাওয়া solar core এখনও অক্ষত আছে।",
                    "Sky Chase" to "দ্রুত rooftop bridge পেরোও, আমাদের হাতে মাত্র তিন মিনিট!",
                    "Ticket Scan" to "Station camera-তে ধরা পড়ল, আসল code ছিল পুরোনো ticket-এর পেছনে।",
                    "Vault Unlock" to "তিনটি neon crystal মেলানোর সাথেই গুহার vault খুলে গেল!",
                    "Skyline Peace" to "সবুজ শক্তি ফিরে আসতেই আকাশের তারাগুলো আবার উজ্জ্বল হয়ে উঠল।",
                    "Team Debrief" to "Agent Zara বলল—tech আর teamwork একসাথে থাকলে কোনো crime টেকে না।",
                    "Morning Check" to "ল্যাবের নতুন sensor এখন ২৪ ঘণ্টা শহর পাহারা দেবে।",
                    "City Dawn" to "সোনালি dawn নেমে এল skybridge-এর ওপর—মানুষ নিশ্চিন্তে হাসছে।",
                    "Train Back" to "সবাই morning train ধরে headquarters-এর দিকে রওনা হলো।",
                    "Deep Archive" to "পুরোনো tunnel-এ পাওয়া সব historical data সংরক্ষণ করা হলো।",
                    "Star Promise" to "Observatory থেকে রাতের তারা দেখে Dr. Lina নতুন mission শুরু করলেন।",
                    "Final Lock" to "Neo-Bot 7 backup lock করল—কোনো তথ্য আর হারাবে না!",
                    "Ending Salute" to "রহস্য শেষ! আমাদের প্রতিটি নাগরিকের জন্য রইল নিরাপদ সকাল।"
                )
                val scenes = beats.mapIndexed { idx, (t, tx) ->
                    val l = locs[idx % locs.size]
                    val m = when { l == "futuristic" || l == "underground" || l == "observatory" -> "night"; idx >= 14 && l !in listOf("lab", "underground", "observatory") -> "dawn"; idx % 4 == 0 -> "sunset"; else -> "evening" }
                    mkScene("cf_s${idx + 1}", idx + 1, t, 15f, l, m,
                        if (idx % 4 == 0) "wide" else if (idx % 4 == 2) "closeup" else "medium",
                        if (idx % 2 == 0) "tracking" else "dolly_in",
                        if (m == "night") "night_glow" else "golden",
                        if (idx < 12) "thrill" else "calm", if (l == "station") "city" else "wind",
                        if (idx == 10) "magic" else if (idx == 8) "whoosh" else "none", "crossfade",
                        cast.map { it.id }, cast[idx % cast.size].id,
                        if (idx in listOf(8, 9)) "run" else if (idx % 3 == 1) "point" else "talk",
                        tx, if (idx >= 14) "happy" else "serious")
                }
                buildDirected("v52_cyber_finale_5min", "নিও-সিটি ২০২৯ (৫ মিনিট ফিনালে)", "৫ মিনিটের ফিউচারিস্টিক সাইবার ডিটেকটিভ গল্প", "mystery", "Mixed Bn+En", "comic", "cinematic_action", "thrill", cast, scenes)
            }
        )
    )

    private fun trilogyCast() = listOf(
        ch("tril_dadu", "কামাল দাদু", 69, "male", "elder", "panjabi", "#FDFEFE", "#424949", "cap", acc = listOf("glasses", "beard"), hand = "stick"),
        ch("tril_mouri", "মৌরি", 11, "female", "child", "frock", "#EC7063", "#512E5F", "long"),
        ch("tril_said", "সাঈদ", 14, "male", "male", "hoodie", "#2E86C1", "#1C2833", "short", hand = "book")
    )
}
