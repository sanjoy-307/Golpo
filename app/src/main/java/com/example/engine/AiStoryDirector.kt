package com.example.engine

import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import java.util.Locale

data class DirectorSceneDecision(
    val sceneNumber: Int,
    val dominantCue: String,
    val locationId: String,
    val moodId: String,
    val lighting: String,
    val cameraAngle: String,
    val cameraMovement: String,
    val primaryAction: String,
    val bgmMood: String,
    val ambientSound: String,
    val sfxId: String,
    val reasonBn: String
)

data class DirectProjectResult(
    val project: CartoonProject,
    val decisions: List<DirectorSceneDecision>,
    val repairedIssuesBn: List<String>
)

/**
 * Authoritative AI Story Director & Auto-Repair Engine.
 *
 * Operates on real generated or edited projects so the user never has to manually micromanage
 * zoom, lighting, rain, music, SFX, camera movement, repeated backgrounds, or Episode 2 ID remapping.
 */
object AiStoryDirector {

    private val indoorLocations = Catalogs.indoorLocationIds + setOf("observatory")
    private val validLocations = Catalogs.locations.map { it.id }.toSet()
    private val alternateOutdoorLocations = listOf("vroad", "river", "tree", "village", "porch", "market", "rangpur")

    private val rainTermsBn = listOf("বৃষ্টি", "ঝড়", "বজ্র", "ভিজ", "ছাতা")
    private val rainTermsEnRegex = Regex("\\b(?:rain(?:y|ing|ed|fall)?|storm(?:y|s)?|thunder|drizzle)\\b")
    private val thunderTerms = listOf("বজ্র", "ঝড়", "thunder", "lightning", "storm")
    private val nightTerms = listOf("রাত", "অন্ধকার", "চাঁদ", "তারা", "ঘুমা", "night", "dark", "moon", "midnight")
    private val morningTerms = listOf("সকাল", "ভোর", "সূর্য উঠ", "সুপ্রভাত", "morning", "sunrise", "dawn")
    private val eveningTerms = listOf("বিকেল", "সন্ধ্যা", "সূর্যাস্ত", "evening", "dusk", "sunset")
    private val mysteryTerms = listOf("রহস্য", "গোপন", "খোঁজ", "সূত্র", "সন্দেহ", "mystery", "secret", "clue", "shadow", "portal")
    private val dangerTerms = listOf("বিপদ", "ভয়", "সাবধান", "দানব", "বাঘ", "আক্রমণ", "পালাও", "danger", "monster", "attack", "scared", "threat")
    private val emotionTerms = listOf("কান্না", "দুঃখ", "মন খারাপ", "ক্ষমা", "স্মৃতি", "ভালোবাসা", "মিস কর", "cry", "sad", "sorry", "tears", "love")
    private val comedyTerms = listOf("হাসি", "মজা", "দুষ্টু", "বোকা", "হো হো", "জোক", "laugh", "funny", "joke", "silly", "haha")
    private val eduTerms = listOf("শিক্ষা", "ব্যাখ্যা", "কেন", "কীভাবে", "নিয়ম", "বিজ্ঞান", "সমাধান", "শেখ", "explain", "learn", "science", "rule", "solution")
    private val actionRunTerms = listOf("দৌড়", "তাড়া", "পালাও", "ছোটো", "run", "chase", "sprint", "escape")
    private val actionSitTerms = listOf("বসে পড়", "বসো", "বসে আছে", "sit down", "sitting")
    private val actionPointTerms = listOf("ওই দেখো", "দেখো তো", "ইশারা", "look there", "point")
    private val actionWalkTerms = listOf("চলো যাই", "হাঁট", "রওনা", "let's go", "walk")
    private val actionWaveTerms = listOf("বিদায়", "সুপ্রভাত", "হ্যালো", "নমস্কার", "আসসালাম", "wave", "hello", "bye")
    private val actionLaughTerms = listOf("হা হা", "হো হো", "মজা পেলাম", "haha", "laugh")

    private val defaultAmbientByLocation = mapOf(
        "village" to "birds",
        "vroad" to "birds",
        "porch" to "birds",
        "tree" to "wind",
        "river" to "river",
        "barishal" to "river",
        "mymen" to "river",
        "coxs" to "wind",
        "sundarban" to "forest",
        "sylhet" to "nature",
        "bandarban" to "wind",
        "rangpur" to "nature",
        "rajshahi" to "birds",
        "city" to "city",
        "croad" to "city",
        "dhaka" to "city",
        "traffic" to "city",
        "market" to "crowd",
        "school" to "school",
        "classroom" to "school",
        "room" to "room",
        "office" to "room",
        "lab" to "room",
        "rooftop" to "wind",
        "underground" to "wind",
        "observatory" to "night",
        "space" to "none",
        "fantasy" to "nature",
        "portal" to "wind"
    )

    private val camVarietyCycle = listOf("establishing", "wide", "medium", "side_track", "closeup", "front_track")
    private val moveVarietyCycle = listOf("dolly_in", "pan_right", "tracking", "zoom_in", "pan_left", "follow")

    /**
     * Remaps Episode 2+ AI-generated characters onto locked characters from [previousEpisode]
     * so character IDs, appearance, outfit, personality, and voiceId/pitch/speed stay IDENTICAL
     * across episodes AND zero orphan speakerIds ever remain in Episode 2+ scenes.
     */
    fun remapEpisodeCharacters(
        previousEpisode: CartoonProject,
        generatedCharacters: List<CharacterProfile>,
        generatedScenes: List<CartoonScene>
    ): Triple<List<CharacterProfile>, List<CartoonScene>, List<String>> {
        val repairs = mutableListOf<String>()
        val lockedPrev = previousEpisode.characters.map { it.copy(isReusable = true) }
        val idRemap = mutableMapOf<String, String>()
        val usedPrevIds = mutableSetOf<String>()
        val extras = mutableListOf<CharacterProfile>()

        fun norm(s: String): String = s.trim().lowercase(Locale.ROOT)
            .replace("\u200C", "").replace("\u200D", "")
            .replace("\u09AF\u09BC", "\u09DF")
            .replace("\u09A1\u09BC", "\u09DC")
            .replace("\u09A2\u09BC", "\u09DD")

        // Pass 1: exact or normalized name match
        for (gen in generatedCharacters) {
            val gKey = norm(gen.name)
            val matched = lockedPrev.firstOrNull { prev ->
                prev.id !in usedPrevIds && (norm(prev.name) == gKey || prev.id == gen.id)
            }
            if (matched != null) {
                idRemap[gen.id] = matched.id
                usedPrevIds += matched.id
                if (gen.id != matched.id) {
                    repairs += "পর্ব ধারাবাহিকতা: '${matched.name}'-এর মূল ID ও কণ্ঠ (${matched.voiceId}) লক রাখা হয়েছে।"
                }
            }
        }

        // Pass 2: for unmatched generated characters, match by identical ageBand+gender only if slot still free & same role-like voiceType
        for (gen in generatedCharacters) {
            if (gen.id in idRemap) continue
            val gBand = VoiceProfileResolver.resolveAgeBand(gen)
            val roleMatched = lockedPrev.firstOrNull { prev ->
                prev.id !in usedPrevIds &&
                    norm(prev.name).contains(norm(gen.name)).not() &&
                    gen.name.length >= 2 &&
                    VoiceProfileResolver.resolveAgeBand(prev) == gBand &&
                    prev.voiceType == gen.voiceType &&
                    generatedCharacters.size <= lockedPrev.size
            }
            if (roleMatched != null && (norm(roleMatched.name).take(2) == norm(gen.name).take(2))) {
                idRemap[gen.id] = roleMatched.id
                usedPrevIds += roleMatched.id
                repairs += "পর্ব ধারাবাহিকতা: '${gen.name}' কে পূর্বের '${roleMatched.name}' চরিত্রের সাথে যুক্ত করা হয়েছে।"
            } else {
                extras += gen
            }
        }

        val usedVoiceIds = lockedPrev.mapNotNull { it.voiceId.takeIf(String::isNotBlank) }.toMutableSet()
        val normalizedExtras = extras.map { ch ->
            val uniqueVid = VoiceProfileResolver.resolveUniqueVoiceId(ch, usedVoiceIds)
            usedVoiceIds += uniqueVid
            val profile = VoiceProfileResolver.resolveProfile(ch.copy(voiceId = uniqueVid))
            ch.copy(
                voiceId = uniqueVid,
                voiceType = profile.baseVoiceType,
                voicePitch = profile.pitch,
                voiceSpeed = profile.speed
            )
        }
        val combinedChars = lockedPrev + normalizedExtras
        val charById = combinedChars.associateBy { it.id }

        val remappedScenes = generatedScenes.map { sc ->
            val newCast = sc.castIds.map { oldId -> idRemap[oldId] ?: oldId }.filter { it in charById }.distinct().toMutableList()
            val newDialogues = sc.dialogues.map { dl ->
                val targetId = idRemap[dl.speakerId] ?: dl.speakerId
                val spk = charById[targetId] ?: combinedChars.firstOrNull()
                if (spk != null) {
                    if (spk.id !in newCast) newCast += spk.id
                    dl.copy(
                        speakerId = spk.id,
                        voiceType = spk.voiceType,
                        voiceId = spk.voiceId,
                        pitch = spk.voicePitch,
                        speed = spk.voiceSpeed,
                        unmatchedSpeakerNote = if (targetId in charById) "" else dl.unmatchedSpeakerNote
                    )
                } else dl
            }
            val finalCast = newCast.ifEmpty { combinedChars.take(2).map { it.id } }
            val newPrimary = (idRemap[sc.primarySpeakerId] ?: sc.primarySpeakerId).let { pid ->
                if (pid in finalCast) pid else newDialogues.firstOrNull()?.speakerId ?: finalCast.firstOrNull().orEmpty()
            }
            sc.copy(
                castIds = finalCast,
                primarySpeakerId = newPrimary,
                charStartX = sc.charStartX.entries.associate { (k, v) -> (idRemap[k] ?: k) to v }.filterKeys { it in finalCast },
                charEndX = sc.charEndX.entries.associate { (k, v) -> (idRemap[k] ?: k) to v }.filterKeys { it in finalCast },
                charDepthY = sc.charDepthY.entries.associate { (k, v) -> (idRemap[k] ?: k) to v }.filterKeys { it in finalCast },
                charPoses = sc.charPoses.entries.associate { (k, v) -> (idRemap[k] ?: k) to v }.filterKeys { it in finalCast },
                dialogues = newDialogues
            )
        }
        return Triple(combinedChars, remappedScenes, repairs)
    }

    /**
     * Runs full Story Director intelligence, mismatch auto-repair, anti-repetition variety,
     * voice identity locking, and authoritative StoryPlan creation.
     */
    fun directAndRepair(
        project: CartoonProject,
        previousEpisode: CartoonProject? = null
    ): DirectProjectResult {
        val repairs = mutableListOf<String>()

        // 1. Episode Continuity Remap OR Unique Character Voice Locking
        val (baseChars, baseScenes) = if (previousEpisode != null && previousEpisode.characters.isNotEmpty()) {
            val (c, s, epRepairs) = remapEpisodeCharacters(previousEpisode, project.characters, project.scenes)
            repairs += epRepairs
            // Guarantee new extra characters added in Ep2+ also keep >= 0.09 pitch gap without touching locked Ep1 voices!
            val lockedIds = previousEpisode.characters.map { it.id }.toSet()
            val separated = c.toMutableList()
            for (i in separated.indices) {
                if (separated[i].id in lockedIds) continue
                var pitch = separated[i].voicePitch
                var speed = separated[i].voiceSpeed
                var tries = 0
                while (tries < 12 && (0 until i).any { j ->
                        separated[j].voiceType == separated[i].voiceType && kotlin.math.abs(separated[j].voicePitch - pitch) < 0.09f
                    }
                ) {
                    val delta = if (tries % 2 == 0) 0.11f * ((tries / 2) + 1) else -0.11f * ((tries / 2) + 1)
                    pitch = (separated[i].voicePitch + delta).coerceIn(0.62f, 1.78f)
                    speed = (separated[i].voiceSpeed + (if (delta > 0f) 0.04f else -0.04f)).coerceIn(0.72f, 1.38f)
                    tries++
                }
                separated[i] = separated[i].copy(voicePitch = pitch, voiceSpeed = speed)
            }
            separated to s
        } else {
            val usedVoiceIds = mutableSetOf<String>()
            val bandCounts = mutableMapOf<VoiceAgeBand, Int>()
            val lockedChars = project.characters.map { ch ->
                val band = VoiceProfileResolver.resolveAgeBand(ch)
                val vType = if (ch.voiceType in setOf("male", "female", "child", "elder", "funny", "dramatic")) {
                    ch.voiceType
                } else {
                    band.baseVoiceType
                }
                val uniqueVid = VoiceProfileResolver.resolveUniqueVoiceId(ch.copy(voiceType = vType), usedVoiceIds)
                usedVoiceIds += uniqueVid
                val profile = VoiceProfileResolver.resolveProfile(ch.copy(voiceType = vType, voiceId = uniqueVid))
                // Spread same-band speakers deterministically so two men/women/kids/robots NEVER collide in voice profile!
                val bandSlot = bandCounts.getOrDefault(band, 0)
                bandCounts[band] = bandSlot + 1
                val pitchOffsets = floatArrayOf(0f, 0.11f, -0.10f, 0.18f, -0.17f, 0.07f, -0.07f)
                val speedOffsets = floatArrayOf(0f, 0.08f, -0.07f, 0.13f, -0.11f, 0.06f, -0.06f)
                val isRobot = ch.species.equals("robot", ignoreCase = true)
                val pOff = pitchOffsets[bandSlot % pitchOffsets.size] + (if (isRobot && bandSlot > 0) -0.08f else 0f)
                val sOff = speedOffsets[bandSlot % speedOffsets.size] + (if (isRobot && bandSlot > 0) 0.07f else 0f)
                val distinctPitch = (profile.pitch + pOff).coerceIn(0.62f, 1.78f)
                val distinctSpeed = (profile.speed + sOff).coerceIn(0.72f, 1.38f)
                ch.copy(
                    gender = if (ch.gender == "unspecified" || ch.gender.isBlank()) {
                        val isFemaleBand = band.id.endsWith("girl") || band.id.endsWith("woman")
                        if (isFemaleBand) "female" else if (vType == "child") "child" else "male"
                    } else ch.gender,
                    voiceType = vType,
                    voiceId = uniqueVid,
                    voicePitch = if (ch.voiceId.isBlank() || bandSlot > 0) distinctPitch else ch.voicePitch,
                    voiceSpeed = if (ch.voiceId.isBlank() || bandSlot > 0) distinctSpeed else ch.voiceSpeed
                )
            }
            // Collision-avoidance pass: compare RESOLVED VoiceProfile directly and avoid 1.0f sentinel!
            val separated = lockedChars.toMutableList()
            for (i in separated.indices) {
                val bandI = VoiceProfileResolver.resolveAgeBand(separated[i])
                var pitch = separated[i].voicePitch
                if (kotlin.math.abs(pitch - 1.0f) <= 0.015f) pitch = 1.04f
                var speed = separated[i].voiceSpeed
                if (kotlin.math.abs(speed - 1.0f) <= 0.015f) speed = 1.04f
                var tries = 0
                while (tries < 16) {
                    val candProf = VoiceProfileResolver.resolveProfile(separated[i].copy(voicePitch = pitch, voiceSpeed = speed))
                    val collides = (0 until i).any { j ->
                        val bandJ = VoiceProfileResolver.resolveAgeBand(separated[j])
                        val otherProf = VoiceProfileResolver.resolveProfile(separated[j])
                        val sameGroup = separated[j].voiceType == separated[i].voiceType || bandJ == bandI
                        sameGroup && (kotlin.math.abs(otherProf.pitch - candProf.pitch) < 0.09f ||
                            (bandJ == bandI && kotlin.math.abs(otherProf.pitch - candProf.pitch) < 0.07f && kotlin.math.abs(otherProf.speed - candProf.speed) < 0.07f))
                    }
                    if (!collides) break
                    val delta = if (tries % 2 == 0) 0.11f * ((tries / 2) + 1) else -0.11f * ((tries / 2) + 1)
                    pitch = (separated[i].voicePitch + delta).coerceIn(0.65f, 1.65f)
                    if (kotlin.math.abs(pitch - 1.0f) <= 0.015f) pitch = if (delta >= 0f) 1.05f else 0.95f
                    speed = (separated[i].voiceSpeed + (if (delta > 0f) 0.07f else -0.07f)).coerceIn(0.72f, 1.38f)
                    if (kotlin.math.abs(speed - 1.0f) <= 0.015f) speed = if (delta >= 0f) 1.05f else 0.95f
                    tries++
                }
                separated[i] = separated[i].copy(voicePitch = pitch, voiceSpeed = speed)
            }
            separated to project.scenes
        }

        val charById = baseChars.associateBy { it.id }
        val decisions = mutableListOf<DirectorSceneDecision>()
        val storyType = project.aiConfig?.storyType ?: "moral"
        var prevLoc = ""
        var sameLocStreak = 0
        var prevAngle = ""
        var sameAngleStreak = 0

        val directedScenes = baseScenes.mapIndexed { idx, rawScene ->
            val scNum = idx + 1
            val combinedText = (rawScene.title + " " + rawScene.combinedText).lowercase(Locale.ROOT)
            val emotions = rawScene.dialogues.map { it.emotion.lowercase(Locale.ROOT) }.toSet()
            val reasonParts = mutableListOf<String>()

            // Fix invalid location & prevent excessive static copy-paste backgrounds
            var loc = if (rawScene.locationId in validLocations) rawScene.locationId else {
                repairs += "দৃশ্য $scNum: অজানা লোকেশন '${rawScene.locationId}' → 'village' ঠিক করা হয়েছে।"
                "village"
            }
            if (loc == prevLoc) sameLocStreak++ else sameLocStreak = 1
            if (sameLocStreak >= 4 && loc !in indoorLocations) {
                val alt = alternateOutdoorLocations.firstOrNull { it != loc && it != prevLoc } ?: loc
                if (alt != loc) {
                    repairs += "দৃশ্য $scNum: একটানা একই ব্যাকগ্রাউন্ড ($loc) এড়াতে '$alt' ব্যবহার করা হয়েছে।"
                    loc = alt
                    sameLocStreak = 1
                }
            }
            prevLoc = loc
            val isIndoor = loc in indoorLocations

            var mood = rawScene.moodId
            var lighting = rawScene.lighting
            var camAngle = rawScene.cameraAngle
            var camMove = rawScene.cameraMovement
            var action = rawScene.primaryAction
            var bgm = rawScene.bgmMood
            var ambient = rawScene.ambientSound
            var sfx = rawScene.sfxId
            var transition = rawScene.transition
            var role = rawScene.sceneRole
            var cue = "story"

            // Detect dominant directing context from real scene dialogue + emotions + genre
            val rainStopped = listOf("বৃষ্টি থেমে", "বৃষ্টি শেষে", "বৃষ্টি কমে", "বৃষ্টি নেই", "মেঘ কেটে", "rain stopped", "after rain", "rain cleared").any { it in combinedText }
            val hasRain = !rainStopped && (rainTermsBn.any { it in combinedText } || rainTermsEnRegex.containsMatchIn(combinedText))
            val hasThunder = thunderTerms.any { it in combinedText }
            val hasNight = nightTerms.any { it in combinedText }
            val hasMorning = morningTerms.any { it in combinedText }
            val hasEvening = eveningTerms.any { it in combinedText }
            val hasMystery = storyType == "mystery" || role == "mystery_clue" || mysteryTerms.any { it in combinedText }
            val hasDanger = dangerTerms.any { it in combinedText } || emotions.any { it in setOf("fear", "scared", "angry") }
            val hasEmotion = emotions.any { it in setOf("emotional", "sad", "crying") } || emotionTerms.any { it in combinedText }
            val hasComedy = storyType == "funny" || emotions.any { it in setOf("laughing", "funny") } || comedyTerms.any { it in combinedText }
            val hasEdu = storyType == "educational" || role in setOf("educational_board", "comparison") || loc in setOf("classroom", "lab") || eduTerms.any { it in combinedText }
            val hasAction = storyType == "action" || action in setOf("run", "jump", "ride") || actionRunTerms.any { it in combinedText }

            // Weather / Time-of-day alignment (never leak rain/snow inside rooms, and clear rain when stopped!)
            if (isIndoor && (mood == "rain" || mood == "snow")) {
                mood = if (hasNight) "night" else if (hasEvening) "evening" else "morning"
                if (ambient == "rain") ambient = defaultAmbientByLocation[loc] ?: "room"
                repairs += "দৃশ্য $scNum: ঘরের ভেতর ('$loc') আবহাওয়া (${rawScene.moodId}) পরিষ্কার করে '$mood' করা হয়েছে।"
                reasonParts += "ইনডোর দৃশ্যে বাইরের আবহাওয়া বন্ধ"
            } else if (rainStopped && mood == "rain") {
                mood = if (hasNight) "night" else if (hasEvening) "evening" else "morning"
                if (ambient == "rain") ambient = defaultAmbientByLocation[loc] ?: "nature"
                if (lighting == "cool") lighting = "natural"
                repairs += "দৃশ্য $scNum: বৃষ্টি থেমে যাওয়ায় আকাশ পরিষ্কার ('$mood') করা হয়েছে।"
                reasonParts += "বৃষ্টি থেমেছে: পরিষ্কার আকাশ"
            } else if (hasRain && !isIndoor) {
                mood = "rain"
                ambient = "rain"
                lighting = "cool"
                if (hasThunder && sfx == "none") sfx = "thunder"
                cue = "rain"
                reasonParts += "বৃষ্টির পরিবেশ + রেন অ্যাম্বিয়েন্ট + শীতল আলো"
            } else if (hasNight) {
                mood = "night"
                lighting = if (lighting == "natural") "night_glow" else lighting
                if (ambient == "none" || ambient == "birds") ambient = "night"
                if (cue == "story") cue = "night"
                reasonParts += "রাতের পরিবেশ ও আলো"
            } else if (hasMorning && mood == "noon") {
                mood = "morning"
                if (lighting == "natural") lighting = "golden"
                reasonParts += "সকালের সোনালি আলো"
            } else if (hasEvening && mood == "noon") {
                mood = "evening"
                if (lighting == "natural") lighting = "golden"
                reasonParts += "বিকেলের উষ্ণ আলো"
            }

            // Story Director shot, lighting, music & SFX decisions
            when {
                hasDanger -> {
                    if (camMove == "static") camMove = "zoom_in"
                    lighting = "dramatic"
                    if (bgm == "none" || bgm == "calm") bgm = "thrill"
                    if (sfx == "none") sfx = if (hasThunder) "thunder" else "impact"
                    if (cue == "story") cue = "danger"
                    reasonParts += "বিপদের দৃশ্য: নাটকীয় আলো + জুম ইন + থ্রিল মিউজিক/SFX"
                }
                hasEmotion -> {
                    camAngle = "closeup"
                    camMove = "dolly_in"
                    lighting = "soft"
                    if (bgm == "none" || bgm == "fun") bgm = "sad"
                    if (cue == "story") cue = "emotional"
                    reasonParts += "আবেগঘন সংলাপ: ক্লোজ-আপ + কোমল আলো + আবেগী মিউজিক"
                }
                hasMystery -> {
                    if (!isIndoor && mood == "noon") mood = "fog"
                    lighting = if (mood == "night") "night_glow" else "dramatic"
                    if (camMove == "static") camMove = "dolly_in"
                    if (bgm == "none") bgm = "thrill"
                    if (sfx == "none") sfx = "door"
                    if (cue == "story") cue = "mystery"
                    reasonParts += "রহস্যময় আবহ: নিয়ন্ত্রিত ডলি-ইন + সাসপেন্স মিউজিক"
                }
                hasComedy -> {
                    if (bgm == "none") bgm = "fun"
                    if (camAngle == "wide" && idx > 0) camAngle = "closeup"
                    if (sfx == "none") sfx = "boing"
                    if (cue == "story") cue = "comedy"
                    reasonParts += "কমেডি রিঅ্যাকশন: মজার মিউজিক + টাইমিং SFX"
                }
                hasEdu -> {
                    if (camAngle !in setOf("medium", "wide")) camAngle = "medium"
                    if (lighting == "dramatic") lighting = "natural"
                    if (bgm == "none") bgm = "calm"
                    if (sfx == "none") sfx = "ding"
                    if (role == "story" && (rawScene.board != null || rawScene.visualCallouts.isNotEmpty())) {
                        role = "educational_board"
                    }
                    if (cue == "story") cue = "educational"
                    reasonParts += "শিক্ষামূলক ব্যাখ্যা: পরিষ্কার মিডিয়াম ফ্রেমিং + ডিং SFX"
                }
                hasAction -> {
                    camAngle = "action"
                    camMove = "tracking"
                    if (bgm == "none") bgm = "thrill"
                    if (sfx == "none") sfx = "whoosh"
                    if (cue == "story") cue = "action"
                    reasonParts += "অ্যাকশন দৃশ্য: ট্র্যাকিং ক্যামেরা + হুশ SFX"
                }
            }

            // Dialogue <-> Action mismatch detection & auto-repair (including vehicles & object interactions)
            val prevAction = action
            val cueAction = NarrationVisualSyncEngine.deriveCue(combinedText).suggestedAction
            when {
                cueAction in setOf(
                    "open_door", "close_door", "drive_car", "ride_boat", "ride_rickshaw",
                    "ride_motorcycle", "ride_bus", "ride_truck", "ride_train",
                    "ride_launch", "ride_ship", "ride_speedboat", "fly_airplane", "fly_helicopter",
                    "climb_stairs", "climb_stairs_down", "write", "read", "pickup", "putdown", "eat",
                    "stand_up", "hold_lantern", "hold_umbrella",
                    "sit", "dance", "cry", "jump", "wave", "turn", "look", "angry", "surprise", "laugh"
                ) &&
                    action in setOf("stand", "talk", "point", "look", "smile") -> action = cueAction!!
                cueAction == "smile" && action in setOf("stand", "talk") -> action = "smile"
                cueAction == "ride" && action in setOf("stand", "talk", "walk") -> action = "ride"
                cueAction == "walk" && action in setOf("stand", "talk", "look", "sit") -> action = "walk"
                cueAction == "run" && action in setOf("stand", "talk", "look", "sit") -> action = "run"
                actionRunTerms.any { it in combinedText } && action in setOf("sit", "stand") -> action = "run"
                actionSitTerms.any { it in combinedText } && action in setOf("run", "jump") -> action = "sit"
                actionPointTerms.any { it in combinedText } && action == "stand" -> action = "point"
                actionWalkTerms.any { it in combinedText } && action in setOf("sit", "stand", "talk") -> action = "walk"
                actionWaveTerms.any { it in combinedText } && action == "stand" -> action = "wave"
                actionLaughTerms.any { it in combinedText } && action in setOf("cry", "angry") -> action = "laugh"
            }
            if (action in CharacterMotionAndPropRenderer.locomotionActions && camMove == "static") {
                camMove = if (action in CharacterMotionAndPropRenderer.vehicleActions) "tracking" else "follow"
            }
            if (action != prevAction) {
                repairs += "দৃশ্য $scNum: সংলাপের সাথে অ্যাকশন মেলানো হয়েছে ($prevAction → $action)।"
            }

            // Guarantee ambient sound for realistic world depth & no dead-air silence
            if (ambient == "none") {
                ambient = defaultAmbientByLocation[loc] ?: "nature"
            }
            if (bgm == "none") {
                bgm = when (storyType) {
                    "funny" -> "fun"
                    "mystery", "action" -> "thrill"
                    "emotional" -> "sad"
                    "adventure", "fantasy" -> "folk"
                    else -> "calm"
                }
            }
            // Anti-repetition camera angle & motion
            if (camAngle == prevAngle) sameAngleStreak++ else sameAngleStreak = 1
            if (sameAngleStreak >= 3) {
                camAngle = camVarietyCycle[(idx + 1) % camVarietyCycle.size]
                sameAngleStreak = 1
                reasonParts += "একটানা একই অ্যাঙ্গেল এড়িয়ে বৈচিত্র্যময় শট"
            }
            prevAngle = camAngle
            if (camMove == "static" && idx > 0) {
                camMove = moveVarietyCycle[idx % moveVarietyCycle.size]
            }
            if (transition == "none" && idx > 0) {
                transition = if (loc != baseScenes[idx - 1].locationId) "fade" else "crossfade"
            }

            // Repair speaker attribution & voice lock on every line
            val repairedCast = rawScene.castIds.filter { it in charById }.distinct().toMutableList()
            val repairedDialogues = rawScene.dialogues.map { dl ->
                val spk = charById[dl.speakerId] ?: baseChars.firstOrNull()
                if (spk != null) {
                    if (spk.id !in repairedCast) repairedCast += spk.id
                    if (dl.speakerId != spk.id) {
                        repairs += "দৃশ্য $scNum: অনাথ বক্তা ID মেরামত করে '${spk.name}' করা হয়েছে।"
                    }
                    dl.copy(
                        speakerId = spk.id,
                        voiceType = spk.voiceType,
                        voiceId = spk.voiceId,
                        pitch = spk.voicePitch,
                        speed = spk.voiceSpeed
                    )
                } else dl
            }
            if (repairedCast.isEmpty() && baseChars.isNotEmpty()) {
                repairedCast += baseChars.take(2).map { it.id }
            }
            val repairedPrimarySpeaker = if (rawScene.primarySpeakerId in repairedCast) {
                rawScene.primarySpeakerId
            } else {
                repairedDialogues.firstOrNull()?.speakerId ?: repairedCast.firstOrNull().orEmpty()
            }

            // Smooth entry positioning without colliding through standing neighbors in group scenes
            val startX = rawScene.charStartX.toMutableMap()
            val endX = rawScene.charEndX.toMutableMap()
            if (action in CharacterMotionAndPropRenderer.locomotionActions && repairedPrimarySpeaker.isNotBlank()) {
                if (action == "climb_stairs") {
                    startX.putIfAbsent(repairedPrimarySpeaker, 0.24f)
                    endX.putIfAbsent(repairedPrimarySpeaker, 0.72f)
                } else if (action == "climb_stairs_down") {
                    startX.putIfAbsent(repairedPrimarySpeaker, 0.72f)
                    endX.putIfAbsent(repairedPrimarySpeaker, 0.24f)
                } else if (action in CharacterMotionAndPropRenderer.vehicleActions) {
                    startX.putIfAbsent(repairedPrimarySpeaker, 0.18f)
                    endX.putIfAbsent(repairedPrimarySpeaker, 0.82f)
                } else if (repairedCast.size <= 2) {
                    startX.putIfAbsent(repairedPrimarySpeaker, 0.18f)
                    endX.putIfAbsent(repairedPrimarySpeaker, 0.72f)
                    repairedCast.filter { it != repairedPrimarySpeaker }.forEachIndexed { cIdx, cid ->
                        val peerAct = rawScene.charPoses[cid] ?: action
                        if (peerAct in CharacterMotionAndPropRenderer.locomotionActions) {
                            startX.putIfAbsent(cid, (0.36f + cIdx * 0.12f).coerceAtMost(0.48f))
                            endX.putIfAbsent(cid, (0.88f - cIdx * 0.08f).coerceAtLeast(0.76f))
                        }
                    }
                } else {
                    // Coordinated group locomotion so 3-5+ walkers spread cleanly without overlapping!
                    val movingCast = repairedCast.filter { cid ->
                        (rawScene.charPoses[cid] ?: action) in CharacterMotionAndPropRenderer.locomotionActions
                    }
                    val step = if (movingCast.size > 1) (0.42f / (movingCast.size - 1)).coerceAtLeast(0.11f) else 0f
                    movingCast.forEachIndexed { mIdx, cid ->
                        val sPos = (0.12f + mIdx * step).coerceIn(0.10f, 0.54f)
                        val ePos = (sPos + 0.34f).coerceIn(0.42f, 0.90f)
                        startX.putIfAbsent(cid, sPos)
                        endX.putIfAbsent(cid, ePos)
                    }
                }
            }
            repairedCast.forEachIndexed { cIdx, cid ->
                startX.putIfAbsent(cid, ((cIdx + 1f) / (repairedCast.size + 1f)).coerceIn(0.16f, 0.84f))
            }

            // Ensure explicit durationOverrideSec is never shorter than dialogue speech (adjusted for voiceSpeed) so audio/subtitle never overflow
            val minNeededSec = (repairedDialogues.sumOf { d ->
                val rawEst = if (d.audioDurationSec > 0.4f) d.audioDurationSec.toDouble()
                else ((d.text.trim().length * project.settings.secondsPerChar).coerceAtLeast(1.8f)).toDouble()
                val spd = (if (d.speed > 0f && kotlin.math.abs(d.speed - 1f) > 0.01f) d.speed else (charById[d.speakerId]?.voiceSpeed ?: 1f)).coerceIn(0.5f, 2f)
                (rawEst / spd.toDouble()) + 0.95
            } + 0.8).toFloat()
            val safeDurationOverride = if (rawScene.durationOverrideSec > 0f) {
                maxOf(rawScene.durationOverrideSec, minNeededSec)
            } else {
                rawScene.durationOverrideSec
            }

            decisions += DirectorSceneDecision(
                sceneNumber = scNum,
                dominantCue = cue,
                locationId = loc,
                moodId = mood,
                lighting = lighting,
                cameraAngle = camAngle,
                cameraMovement = camMove,
                primaryAction = action,
                bgmMood = bgm,
                ambientSound = ambient,
                sfxId = sfx,
                reasonBn = reasonParts.distinct().joinToString(" • ").ifBlank { "স্বাভাবিক গল্প প্রবাহ ও বৈচিত্র্যময় ক্যামেরা" }
            )

            rawScene.copy(
                sceneNumber = scNum,
                durationOverrideSec = safeDurationOverride,
                locationId = loc,
                moodId = mood,
                lighting = lighting,
                cameraAngle = camAngle,
                cameraMovement = camMove,
                primaryAction = action,
                bgmMood = bgm,
                ambientSound = ambient,
                sfxId = sfx,
                transition = transition,
                sceneRole = role,
                castIds = repairedCast,
                primarySpeakerId = repairedPrimarySpeaker,
                charStartX = startX.filterKeys { it in repairedCast },
                charEndX = endX.filterKeys { it in repairedCast },
                dialogues = repairedDialogues
            )
        }

        val defaultBgm = if (project.settings.bgmMood == "none") {
            directedScenes.firstOrNull()?.bgmMood ?: "calm"
        } else project.settings.bgmMood

        val updatedProject = project.copy(
            characters = baseChars,
            scenes = directedScenes,
            defaultLocationId = directedScenes.firstOrNull()?.locationId ?: project.defaultLocationId,
            defaultMoodId = directedScenes.firstOrNull()?.moodId ?: project.defaultMoodId,
            settings = project.settings.copy(
                bgmMood = defaultBgm,
                duckBgmOnSpeech = true,
                captionOn = true
            )
        )
        val lockedProject = StoryPlanBuilder.lockProject(updatedProject)
        return DirectProjectResult(
            project = lockedProject,
            decisions = decisions,
            repairedIssuesBn = repairs.distinct()
        )
    }

    /** Formats a compact Bangla summary of what the Story Director decided for ReviewScreen. */
    fun summarizeDecisionsBn(decisions: List<DirectorSceneDecision>): String {
        if (decisions.isEmpty()) return ""
        val rainScenes = decisions.count { it.moodId == "rain" }
        val nightScenes = decisions.count { it.moodId == "night" }
        val sfxScenes = decisions.count { it.sfxId != "none" }
        val movingCam = decisions.count { it.cameraMovement != "static" }
        val bgmSet = decisions.map { it.bgmMood }.filter { it != "none" }.distinct().size
        return buildString {
            append("${decisions.size} দৃশ্য ডিরেক্টেড")
            append(" • $movingCam মুভিং ক্যামেরা")
            append(" • $sfxScenes SFX")
            append(" • $bgmSet মিউজিক মুড")
            if (rainScenes > 0) append(" • $rainScenes বৃষ্টি")
            if (nightScenes > 0) append(" • $nightScenes রাত")
        }
    }
}
