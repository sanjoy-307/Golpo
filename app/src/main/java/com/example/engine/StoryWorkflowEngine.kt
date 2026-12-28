package com.example.engine

import com.example.domain.AiModeConfig
import com.example.domain.Catalogs
import java.util.Locale

/**
 * Unified user-facing workflow stages for Golpokar AI creation & export.
 * Hides internal model/provider details behind one consistent experience.
 */
object UnifiedPipelineStages {
    val labelsBn = listOf(
        "বোঝা হচ্ছে",
        "তৈরি হচ্ছে",
        "অ্যানিমেট হচ্ছে",
        "ভয়েস যোগ হচ্ছে",
        "অডিও মিক্সিং",
        "রেন্ডার হচ্ছে",
        "মান পরীক্ষা হচ্ছে",
        "প্রস্তুত"
    )

    val labelsEn = listOf(
        "Understanding",
        "Creating",
        "Animating",
        "Adding Voice",
        "Mixing Audio",
        "Rendering",
        "Checking",
        "Ready"
    )

    /** Maps fine-grained 0..8 generator stage index to unified 0..7 user stage index. */
    fun mapGeneratorStage(rawStageIndex: Int): Int = when (rawStageIndex) {
        0 -> 0 // Understanding
        1, 2, 3, 4 -> 1 // Creating story, chars, scenes
        5 -> 2 // Animating / background / environment
        6 -> 3 // Adding voice / dialogue plan
        7 -> 4 // Audio / SFX / music
        else -> 6 // Checking / finalizing
    }.coerceIn(0, labelsBn.lastIndex)

    fun labelBn(index: Int): String = labelsBn[index.coerceIn(0, labelsBn.lastIndex)]
}

data class ParsedStoryBrief(
    val config: AiModeConfig,
    val detectedHintsBn: List<String>,
    val isFullStoryBrief: Boolean,
    val isEpisodeContinuationRequest: Boolean = false
)

/**
 * Offline natural-language parser for Bangla / Banglish / English story briefs.
 * Example: "একটা বাচ্চার জন্মদিনের গল্প বানাও। ১ মিনিট। কার্টুন হবে। শেষে কেক কাটবে।"
 * Extracts reasonable defaults so users never face unnecessary setup questions.
 */
object NaturalStoryPromptParser {

    private val bnDigits = mapOf(
        '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
        '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
    )

    private val wordNumbers = mapOf(
        "এক" to 1f, "দেড়" to 1.5f, "দুই" to 2f, "তিন" to 3f, "চার" to 4f, "পাঁচ" to 5f,
        "ek" to 1f, "dui" to 2f, "tin" to 3f, "char" to 4f, "pach" to 5f,
        "one" to 1f, "two" to 2f, "three" to 3f, "four" to 4f, "five" to 5f,
        "ত্রিশ" to 30f, "trish" to 30f, "thirty" to 30f, "আধা" to 0.5f, "half" to 0.5f
    )

    private fun normalizeDigits(input: String): String =
        buildString(input.length) {
            for (c in input) append(bnDigits[c] ?: c)
        }

    fun parse(rawInput: String, baseConfig: AiModeConfig = AiModeConfig()): ParsedStoryBrief {
        val clean = rawInput.trim().take(2500)
        val lower = normalizeDigits(VoiceCommandParser.canonicalizeBangla(clean).lowercase(Locale.ROOT))
        val hints = mutableListOf<String>()

        // 1. Duration extraction (seconds or minutes)
        var lengthMin = baseConfig.storyLengthMinutes
        val secRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:সেকেন্ড|সে\\.|sec(?:onds?)?|s\\b)")
        val minRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:মিনিটের|মিনিট|miniter|minutes?|mins?|m\\b)")
        val secMatch = secRegex.find(lower)
        val minMatch = minRegex.find(lower)
        when {
            secMatch != null -> {
                val secs = secMatch.groupValues[1].toFloatOrNull() ?: 60f
                lengthMin = (secs / 60f).coerceIn(0.5f, 8f)
                hints += "দৈর্ঘ্য: ${secs.toInt()} সেকেন্ড"
            }
            minMatch != null -> {
                val mins = minMatch.groupValues[1].toFloatOrNull() ?: 1f
                lengthMin = mins.coerceIn(0.5f, 8f)
                hints += "দৈর্ঘ্য: ${if (lengthMin % 1f == 0f) lengthMin.toInt().toString() else "%.1f".format(lengthMin)} মিনিট"
            }
            lower.contains("আধা মিনিট") || lower.contains("half minute") || lower.contains("30 সেকেন্ড") || lower.contains("30 sec") -> {
                lengthMin = 0.5f
                hints += "দৈর্ঘ্য: ৩০ সেকেন্ড"
            }
            else -> {
                val wordMin = wordNumbers.entries.firstOrNull { (word, v) ->
                    v in 0.5f..8f && Regex("(?:^|[\\s,।.!?;:\\-])$word\\s*(?:মিনিটের|মিনিট|miniter|minutes?|mins?)").containsMatchIn(lower)
                }?.value
                if (wordMin != null) {
                    lengthMin = wordMin
                    hints += "দৈর্ঘ্য: ${if (wordMin % 1f == 0f) wordMin.toInt() else wordMin} মিনিট"
                } else {
                    val wordSec = wordNumbers.entries.firstOrNull { (word, _) ->
                        Regex("(?:^|[\\s,।.!?;:\\-])$word\\s*(?:সেকেন্ডের|সেকেন্ড|seconds?|sec)").containsMatchIn(lower)
                    }?.value
                    if (wordSec != null) {
                        lengthMin = (wordSec / 60f).coerceIn(0.5f, 8f)
                        hints += "দৈর্ঘ্য: ${wordSec.toInt()} সেকেন্ড"
                    }
                }
            }
        }

        // 2. Visual style extraction (match explicit 3D before generic cartoon/animation!)
        var style = baseConfig.visualStyle
        when {
            Regex("\\b3d\\b|৩ডি|থ্রিডি|three\\s*d").containsMatchIn(lower) -> {
                style = "3d"; hints += "স্টাইল: ৩D অ্যানিমেশন"
            }
            lower.contains("অ্যানিমে") || lower.contains("anime") -> {
                style = "anime"; hints += "স্টাইল: অ্যানিমে"
            }
            lower.contains("কমিক") || lower.contains("comic") -> {
                style = "comic"; hints += "স্টাইল: কমিক"
            }
            lower.contains("হাতে আঁকা") || lower.contains("handdrawn") || lower.contains("sketch") -> {
                style = "handdrawn"; hints += "স্টাইল: হাতে আঁকা"
            }
            lower.contains("গল্পের বই") || lower.contains("storybook") -> {
                style = "storybook"; hints += "স্টাইল: গল্পের বই"
            }
            lower.contains("কিডস") || lower.contains("cute kids") -> {
                style = "kids"; hints += "স্টাইল: কিউট কিডস"
            }
            lower.contains("কার্টুন") || lower.contains("cartoon") || lower.contains("animation") || lower.contains("অ্যানিমেশন") -> {
                style = "cartoon2d"; hints += "স্টাইল: ২D কার্টুন"
            }
        }

        // 3. Story type extraction (check explicit genre words before occasion words like birthday)
        var storyType = baseConfig.storyType
        when {
            lower.contains("মজার") || lower.contains("কমেডি") || lower.contains("mojar") || lower.contains("hasir") || lower.contains("funny") || lower.contains("comedy") -> {
                storyType = "funny"; hints += "ধরন: মজার"
            }
            lower.contains("হরর") || lower.contains("ভৌতিক") || lower.contains("ভয়ঙ্কর") || lower.contains("horror") || lower.contains("ghost") || lower.contains("ভূত") -> {
                storyType = "mystery"; hints += "ধরন: হরর / রহস্য"
            }
            lower.contains("রহস্য") || lower.contains("mystery") || lower.contains("থ্রিলার") || lower.contains("thriller") -> {
                storyType = "mystery"; hints += "ধরন: রহস্য"
            }
            lower.contains("অ্যাকশন") || lower.contains("action") || lower.contains("লড়াই") || lower.contains("সিনেম্যাটিক") -> {
                storyType = "action"; hints += "ধরন: অ্যাকশন"
            }
            lower.contains("অ্যাডভেঞ্চার") || lower.contains("adventure") -> {
                storyType = "adventure"; hints += "ধরন: অ্যাডভেঞ্চার"
            }
            lower.contains("রূপকথা") || lower.contains("জাদু") || lower.contains("fantasy") || lower.contains("magic") -> {
                storyType = "fantasy"; hints += "ধরন: ফ্যান্টাসি"
            }
            lower.contains("আবেগ") || lower.contains("কান্না") || lower.contains("emotional") || lower.contains("sad") -> {
                storyType = "emotional"; hints += "ধরন: আবেগঘন"
            }
            lower.contains("পারিবারিক") || lower.contains("পরিবার") || lower.contains("family") -> {
                storyType = "moral"; hints += "ধরন: পারিবারিক"
            }
            lower.contains("জন্মদিন") || lower.contains("birthday") || lower.contains("বাচ্চা") || lower.contains("শিশু") || Regex("\\bkids?\\b").containsMatchIn(lower) -> {
                storyType = "kids"; hints += "ধরন: ছোটদের গল্প"
            }
            lower.contains("শিক্ষা") || lower.contains("educational") || Regex("\\bschool\\b").containsMatchIn(lower) ||
                lower.contains("স্কুল") || lower.contains("ক্লাসরুম") || Regex("\\bclassroom\\b").containsMatchIn(lower) ||
                lower.contains("বিজ্ঞান") || Regex("\\bscience\\b").containsMatchIn(lower) || lower.contains("গবেষণাগার") ||
                lower.contains("ব্যাখ্যা") || lower.contains("explainer") ||
                lower.contains("প্রযুক্তি") || lower.contains("technical") || lower.contains("technology") -> {
                storyType = "educational"; hints += "ধরন: শিক্ষামূলক"
            }
            lower.contains("নাটক") || lower.contains("drama") || lower.contains("natok") -> {
                storyType = "emotional"; hints += "ধরন: নাটক"
            }
            lower.contains("নীতিকথা") || lower.contains("moral") -> {
                storyType = "moral"; hints += "ধরন: নীতিকথা"
            }
        }

        // 4. Ending extraction
        var ending = baseConfig.storyEnding
        when {
            lower.contains("কেক কাট") || lower.contains("cake") || lower.contains("হ্যাপি") || lower.contains("সুখের") || lower.contains("happy end") -> {
                ending = "happy"; hints += "সমাপ্তি: আনন্দের"
            }
            lower.contains("অবাক") || lower.contains("twist") || lower.contains("surprise") -> {
                ending = "surprise"; hints += "সমাপ্তি: অবাক করা"
            }
            lower.contains("শিক্ষামূলক শেষ") || lower.contains("moral end") ||
                ((lower.contains("শেষে") || lower.contains("শেষ") || lower.contains("sheshe") || lower.contains("ending")) &&
                    (lower.contains("শিক্ষা") || lower.contains("shikkha") || lower.contains("নীতিকথা") || lower.contains("moral"))) -> {
                ending = "moral"; hints += "সমাপ্তি: শিক্ষামূলক"
            }
            lower.contains("মজার শেষ") || lower.contains("funny end") -> {
                ending = "funny"; hints += "সমাপ্তি: মজার"
            }
        }

        // 5. Character count extraction (digits AND Bangla/Banglish/English word numbers)
        var charCount = baseConfig.characterCount
        val charRegex = Regex("(\\d+)\\s*(?:টা|টি|জন)\\s*(?:চরিত্র|character)")
        val charEnRegex = Regex("(\\d+)\\s*characters?")
        val charWordNumbers = mapOf(
            "একটা" to 1, "একটি" to 1, "একজন" to 1, "এক" to 1,
            "দুইটা" to 2, "দুইটি" to 2, "দুইজন" to 2, "দুটি" to 2, "দুজন" to 2, "দুই" to 2,
            "তিনটা" to 3, "তিনটি" to 3, "তিনজন" to 3, "তিন" to 3,
            "চারটা" to 4, "চারটি" to 4, "চারজন" to 4, "চার" to 4,
            "পাঁচটা" to 5, "পাঁচটি" to 5, "পাঁচজন" to 5, "পাঁচ" to 5,
            "ছয়টা" to 6, "ছয়টি" to 6, "ছয়জন" to 6, "ছয়" to 6,
            "ekta" to 1, "ekjon" to 1, "duita" to 2, "duijon" to 2, "tinta" to 3, "tinjon" to 3,
            "charta" to 4, "charjon" to 4, "pachta" to 5, "pachjon" to 5,
            "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6
        )
        val wordCharCount = charWordNumbers.entries.firstOrNull { (word, _) ->
            Regex("(?:^|[\\s,।.!?;:\\-])${Regex.escape(word)}\\s*(?:টা|টি|জন)?\\s*(?:চরিত্র|character|characters)(?=[\\s,।.!?;:\\-]|$)")
                .containsMatchIn(lower)
        }?.value
        val cc = charRegex.find(lower)?.groupValues?.get(1)?.toIntOrNull()
            ?: charEnRegex.find(lower)?.groupValues?.get(1)?.toIntOrNull()
            ?: wordCharCount
        if (cc != null && cc in 1..6) {
            charCount = cc
            hints += "চরিত্র: $cc জন"
        }

        // 5b. Explicit character archetype roster extraction (e.g. "একটা বৃদ্ধ, একটা শিশু, একজন নারী এবং দুইজন পুরুষ")
        val castSpecs = mutableListOf<String>()
        val castCountWords = mapOf(
            "একটা" to 1, "একটি" to 1, "একজন" to 1, "এক" to 1, "1" to 1, "one" to 1, "a" to 1, "an" to 1,
            "দুইটা" to 2, "দুইটি" to 2, "দুইজন" to 2, "দুটি" to 2, "দুজন" to 2, "দুই" to 2, "2" to 2, "two" to 2,
            "তিনটা" to 3, "তিনটি" to 3, "তিনজন" to 3, "তিন" to 3, "3" to 3, "three" to 3,
            "চারটা" to 4, "চারটি" to 4, "চারজন" to 4, "চার" to 4, "4" to 4, "four" to 4
        )
        val archetypePatterns = listOf(
            "elder" to ("বৃদ্ধ(?:া)?|দাদু|দাদি|নানা|নানি|বয়স্ক|elder|old\\s*man|old\\s*woman|grandfather|grandmother" to "বৃদ্ধ"),
            "child" to ("শিশু|বাচ্চা|ছোট ছেলে|ছোট মেয়ে|খোকা|খুকু|ছেলে|মেয়ে|সন্তান|child|kid|son|daughter|boy|girl" to "শিশু"),
            "teen" to ("কিশোর(?:ী)?|তরুণ(?:ী)?|teen(?:ager)?" to "কিশোর"),
            "teacher" to ("শিক্ষক|শিক্ষিকা|মাস্টার|teacher" to "শিক্ষক"),
            "villain" to ("দুষ্ট(?:ু)?|ভিলেন|খারাপ লোক|villain|naughty" to "দুষ্ট চরিত্র"),
            "innocent" to ("নিরীহ|সরল|innocent" to "নিরীহ চরিত্র"),
            "female" to ("নারী|মহিলা|মা|বোন|woman|female|mother|lady" to "নারী"),
            "male" to ("পুরুষ|লোক|বাবা|ভাই|man\\b|male|father" to "পুরুষ")
        )
        val matchedArchetypeLabels = mutableListOf<String>()
        val castCountPrefix = castCountWords.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        archetypePatterns.forEach { (id, pair) ->
            val (pattern, labelBn) = pair
            val rx = Regex("(?:(?:^|[\\s,।.!?;:\\-])($castCountPrefix)\\s+)?(?:$pattern)(?=[\\s,।.!?;:\\-]|$)")
            val matches = rx.findAll(lower).toList()
            if (matches.isNotEmpty()) {
                val alreadyHasSpecific = (id == "male" && "child" in castSpecs && lower.contains("ছোট ছেলে") && !Regex("পুরুষ|man\\b|father|বাবা|ভাই").containsMatchIn(lower)) ||
                    (id == "female" && "child" in castSpecs && lower.contains("ছোট মেয়ে") && !Regex("নারী|মহিলা|woman|female|mother|lady|মা\\b|বোন").containsMatchIn(lower))
                if (!alreadyHasSpecific) {
                    var totalForId = 0
                    for (m in matches) {
                        val rawQty = m.groupValues[1].trim()
                        val qty = (castCountWords[rawQty] ?: 1).coerceIn(1, 4)
                        val room = (8 - castSpecs.size).coerceAtLeast(0)
                        val takeQty = minOf(qty, room)
                        if (takeQty > 0) {
                            repeat(takeQty) { castSpecs += id }
                            totalForId += takeQty
                        }
                    }
                    if (totalForId > 0) {
                        matchedArchetypeLabels += if (totalForId > 1) "$totalForId $labelBn" else labelBn
                    }
                }
            }
        }
        val finalCastSpecs = if (castSpecs.size >= 2) castSpecs else baseConfig.requestedCastSpecs
        if (castSpecs.size >= 2 && (cc == null || cc < castSpecs.size)) {
            charCount = castSpecs.size.coerceIn(2, 8)
            hints += "চরিত্র বিন্যাস: ${matchedArchetypeLabels.joinToString(", ")}"
        }

        // 6. Language auto-detection (handles explicit 'Bengali'/'Bangla'/'English'/'Banglish' in Latin scripts too!)
        val hasBangla = clean.any { it in '\u0980'..'\u09FF' }
        val lang = when {
            lower.contains("english") || lower.contains("ইংরেজি") || lower.contains("ইংলিশ") -> "English"
            lower.contains("hindi") || lower.contains("হিন্দি") -> "Hindi"
            lower.contains("banglish") || lower.contains("বাংলিশ") -> "Banglish"
            lower.contains("bengali") || lower.contains("bangla") || hasBangla -> "Bangla"
            VoiceCommandParser.detectLanguage(clean) == "Banglish" -> "Banglish"
            else -> baseConfig.language
        }

        // 7. World preference extraction (including 6 new creative worlds)
        var world = baseConfig.worldPreference
        val locationHints = listOf(
            "classroom" to listOf("ক্লাসরুম", "শ্রেণিকক্ষ", "বোর্ড", "classroom", "lecture"),
            "school" to listOf("স্কুল", "বিদ্যালয়", "school"),
            "village" to listOf("গ্রাম", "village"),
            "sundarban" to listOf("জঙ্গল", "বন", "সুন্দরবন", "forest", "jungle"),
            "river" to listOf("নদী", "নৌকা", "river"),
            "city" to listOf("শহর", "city"),
            "room" to listOf("ঘর", "বাসা", "বাড়ি", "রুম", "room", "home"),
            "coxs" to listOf("সমুদ্র", "সৈকত", "beach", "sea"),
            "observatory" to listOf("মানমন্দির", "টেলিস্কোপ", "তারা", "নক্ষত্র", "observatory", "stars", "dome"),
            "space" to listOf("মহাকাশ", "চাঁদ", "space", "moon"),
            "fantasy" to listOf("রূপকথা", "রাজ্য", "kingdom", "fantasy"),
            "lab" to listOf("ল্যাব", "গবেষণাগার", "বিজ্ঞান", "lab", "laboratory", "science"),
            "portal" to listOf("পোর্টাল", "অদ্ভুত দরজা", "রহস্যময় দরজা", "portal", "dimension"),
            "underground" to listOf("পাতাল", "মাটির নিচে", "গুহা", "সুড়ঙ্গ", "underground", "cave", "tunnel"),
            "rooftop" to listOf("ছাদ", "ছাদে", "সোলার", "rooftop", "roof", "terrace")
        )
        fun hasLocationTerm(term: String): Boolean {
            val clean = term.trim().lowercase(Locale.ROOT)
            return if (clean.all { it in 'a'..'z' || it == ' ' }) {
                Regex("\\b${Regex.escape(clean)}\\b").containsMatchIn(lower)
            } else {
                Regex("(?:^|[\\s,।.!?;:\\-])${Regex.escape(clean)}(?:ের|ে|য়|তে|র)?(?=[\\s,।.!?;:\\-]|$)").containsMatchIn(lower)
            }
        }
        locationHints.firstOrNull { (_, terms) -> terms.any { hasLocationTerm(it) } }?.first?.let { locId ->
            world = locId
            hints += "পটভূমি: ${Catalogs.locationLabel(locId)}"
        }

        // 8. Episode continuation detection (Bangla / Banglish / English)
        val epContinuationMarkers = listOf(
            "পরের পর্ব", "পরের গল্প", "গত episode", "আগের episode", "আগের গল্পের", "আগের গল্প",
            "গত পর্ব", "আগের পর্ব", "পর্ব ২", "পর্ব 2", "পর্ব ৩", "পর্ব 3", "পর্ব ৪", "পর্ব 4",
            "নতুন পর্ব", "পরবর্তী পর্ব", "পরের এপিসোড", "গত এপিসোড", "আগের এপিসোড",
            "continue series", "next episode", "continuation", "ধারাবাহিক",
            "episode 2", "episode 3", "episode 4", "sequel", "porer porbo", "porer golpo", "porer episode"
        )
        val isContinuation = epContinuationMarkers.any { lower.contains(it) }
        val explicitEpMatch = Regex("(?:পর্ব|episode|ep|porbo)\\s*(\\d+)").find(lower)
        val epNumber = explicitEpMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 99)
            ?: if (isContinuation) (baseConfig.episodeNumber.coerceAtLeast(1) + 1) else baseConfig.episodeNumber
        if (isContinuation) {
            hints += "সিরিজ: পর্ব $epNumber (ধারাবাহিক)"
        }

        // 9. Narrative structure & storyteller mode (MUST match Catalogs IDs so ProjectCodec preserves them!)
        var narrativeStructure = baseConfig.narrativeStructure
        when {
            lower.contains("ব্যাখ্যা") || lower.contains("কীভাবে") || lower.contains("কেন") || lower.contains("explain") || lower.contains("how ") || lower.contains("why ") -> {
                narrativeStructure = "problem_solution_chain"; hints += "কাঠামো: কারণ ও সমাধান"
            }
            lower.contains("ফ্ল্যাশব্যাক") || lower.contains("অতীত") || lower.contains("flashback") -> {
                narrativeStructure = "hook_flashback"; hints += "কাঠামো: ফ্ল্যাশব্যাক"
            }
            lower.contains("ক্লিফহ্যাঙ্গার") || lower.contains("রহস্য রেখে") || lower.contains("cliffhanger") -> {
                narrativeStructure = "episodic_cliffhanger"; hints += "কাঠামো: রহস্য হুক"
            }
            lower.contains("রহস্য") || lower.contains("twist") || lower.contains("mystery") -> {
                narrativeStructure = "mystery_reveal"; hints += "কাঠামো: রহস্য ও সমাধান"
            }
            lower.contains("দুটো দিক") || lower.contains("পার্থক্য") || lower.contains("বনাম") || lower.contains("vs") || lower.contains("compare") -> {
                narrativeStructure = "problem_solution_chain"; hints += "কাঠামো: সমস্যা→সমাধান"
            }
        }
        var storytellerMode = baseConfig.storytellerMode
        when {
            lower.contains("সাইলেন্ট") || lower.contains("নির্বাক") || lower.contains("silent") -> {
                storytellerMode = "visual_silent"; hints += "বর্ণনা: নীরব ভিজ্যুয়াল"
            }
            lower.contains("তথ্যচিত্র") || lower.contains("বিজ্ঞান") || lower.contains("ব্যাখ্যা") || lower.contains("explainer") || lower.contains("documentary") -> {
                storytellerMode = "educational"; hints += "বর্ণনা: এক্সপ্লেইনার"
            }
            lower.contains("কথোপকথন") || lower.contains("সংলাপনির্ভর") || lower.contains("dialogue") -> {
                storytellerMode = "dialogue"; hints += "বর্ণনা: সংলাপনির্ভর"
            }
            lower.contains("ন্যারেশন") || lower.contains("ন্যাশন") || lower.contains("বর্ণনাকারী") || lower.contains("narration") || lower.contains("voiceover") -> {
                storytellerMode = "narration"; hints += "বর্ণনা: বর্ণনাকারী"
            }
        }

        // 10. Production format extraction (robotic / drama / serial / cinematic_action / fantasy_adventure / etc.)
        var productionFormat = baseConfig.productionFormat
        when {
            lower.contains("রোবটিক") || lower.contains("রোবট") || lower.contains("robotic") || lower.contains("robot") || lower.contains("mech") -> {
                productionFormat = "robotic"; hints += "ফরম্যাট: রোবটিক"
            }
            lower.contains("ধারাবাহিক") || lower.contains("সিরিয়াল") || lower.contains("serial") || lower.contains("episodic") || isContinuation -> {
                productionFormat = "serial"; hints += "ফরম্যাট: ধারাবাহিক"
            }
            lower.contains("সিনেম্যাটিক") || lower.contains("সিনেমাটিক") || lower.contains("cinematic") -> {
                productionFormat = "cinematic_action"; hints += "ফরম্যাট: সিনেম্যাটিক অ্যাকশন"
            }
            lower.contains("দানব") || lower.contains("দৈত্য") || lower.contains("monster") || lower.contains("creature") || lower.contains("kaiju") -> {
                productionFormat = "fantasy_adventure"; hints += "ফরম্যাট: ফ্যান্টাসি অ্যাডভেঞ্চার"
            }
            lower.contains("নাটক") || lower.contains("natok") || lower.contains("drama") -> {
                productionFormat = "drama"; hints += "ফরম্যাট: নাটক"
            }
            lower.contains("হরর") || lower.contains("ভৌতিক") || lower.contains("horror") || lower.contains("thriller") -> {
                productionFormat = "horror_mystery"; hints += "ফরম্যাট: রহস্য / থ্রিলার"
            }
            lower.contains("কমেডি") || lower.contains("funny") || lower.contains("comedy") -> {
                productionFormat = "comedy"; hints += "ফরম্যাট: কমেডি"
            }
            lower.contains("শিক্ষামূলক") || lower.contains("educational") -> {
                productionFormat = "educational"; hints += "ফরম্যাট: শিক্ষামূলক"
            }
            lower.contains("কিডস") || lower.contains("ছোটদের") || lower.contains("kids") -> {
                productionFormat = "kids_cartoon"; hints += "ফরম্যাট: ছোটদের কার্টুন"
            }
            lower.contains("সাধারণ") || lower.contains("normal") -> {
                productionFormat = "normal"; hints += "ফরম্যাট: সাধারণ"
            }
        }

        val isBrief = isContinuation ||
            clean.contains("গল্প") || clean.contains("story") || clean.contains("golpo") || clean.contains("কেক") ||
            clean.contains("নাটক") || lower.contains("natok") || lower.contains("drama") ||
            clean.contains("পর্ব") || clean.contains("episode") || clean.contains("ব্যাখ্যা") ||
            lower.contains("cinematic") || lower.contains("creature") || lower.contains("robotic") ||
            (clean.length >= 24 && (clean.contains("বানাও") || clean.contains("তৈরি") || clean.contains("create") || clean.contains("make")))

        val config = baseConfig.copy(
            storyIdea = clean,
            storyLengthMinutes = lengthMin,
            storyType = storyType,
            visualStyle = style,
            storyEnding = ending,
            characterCount = charCount,
            language = lang,
            worldPreference = world,
            episodeNumber = epNumber,
            narrativeStructure = narrativeStructure,
            storytellerMode = storytellerMode,
            productionFormat = productionFormat,
            requestedCastSpecs = finalCastSpecs
        )
        return ParsedStoryBrief(
            config = config,
            detectedHintsBn = hints.distinct(),
            isFullStoryBrief = isBrief,
            isEpisodeContinuationRequest = isContinuation
        )
    }
}

/**
 * Safely splits multi-intent voice utterances into ordered sub-commands.
 * Preserves dialogue/story bodies and full story prompts intact without breaking them apart.
 */
object CompoundVoiceSplitter {

    private val protectedPrefixes = listOf(
        "dialogue ", "add dialogue ", "সংলাপ ", "edit story ", "গল্প পরিবর্তন "
    )

    private val connectorRegex = Regex(
        "\\s+(?:আর|এবং|তারপর|ও\\s+তারপর|এরপর|সাথে|and\\s+then|and|then)\\s+|\\s*[;।]+\\s*",
        RegexOption.IGNORE_CASE
    )

    /**
     * Returns 2..4 sub-clauses ONLY when splitting produces at least 2 independently valid commands
     * and the utterance is NOT a single full story creation prompt or explicit dialogue body.
     */
    fun splitIfMultiIntent(rawText: String): List<String> {
        val clean = rawText.trim()
        if (clean.length < 8) return emptyList()
        val lower = clean.lowercase(Locale.ROOT)
        if (protectedPrefixes.any { lower.startsWith(it) }) return emptyList()

        // If the utterance as a whole is a rich story creation brief (e.g. "একটা বাচ্চার জন্মদিনের গল্প বানাও। ১ মিনিট। কার্টুন হবে।"),
        // keep it as ONE CreateStoryFromPrompt!
        val wholeParsed = VoiceCommandParser.parse(clean).getOrNull()
        if (wholeParsed is VoiceCommand.CreateStoryFromPrompt) return emptyList()

        val parts = clean.split(connectorRegex)
            .map { it.trim().trim(',', '.', '।', '!', '?') }
            .filter { it.length >= 3 }
        if (parts.size < 2 || parts.size > 4) return emptyList()

        // All clauses must parse cleanly as valid commands (zero partial accidental splits!)
        val valid = parts.all { VoiceCommandParser.parse(it).isSuccess }
        return if (valid) parts else emptyList()
    }
}
