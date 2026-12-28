package com.example.engine

import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.DialogueLine
import java.util.Locale

/**
 * Unified authoritative timeline linking Scene ID, Character ID, Dialogue ID,
 * audio windows, animation windows, camera windows, and visual-event windows
 * on ONE deterministic project clock.
 */
data class DialogueTimelineEntry(
    val sceneId: String,
    val sceneNumber: Int,
    val dialogueId: String,
    val characterId: String,
    val characterName: String,
    val narrationMode: String,
    val text: String,
    val emotion: String,
    val voiceId: String = "",
    val audioStartSec: Float,
    val audioEndSec: Float,
    val pauseEndSec: Float,
    val animStartSec: Float,
    val animEndSec: Float,
    val camStartSec: Float,
    val camEndSec: Float,
    val visualEventStartSec: Float,
    val visualEventEndSec: Float,
    val hasRecordedAudio: Boolean
) {
    val speechDurationSec: Float get() = (audioEndSec - audioStartSec).coerceAtLeast(0f)
}

data class SceneTimeline(
    val sceneId: String,
    val sceneNumber: Int,
    val startSec: Float,
    val endSec: Float,
    val narrationMode: String,
    val primaryCharacterId: String,
    val primaryAction: String,
    val cameraAngle: String,
    val cameraMovement: String,
    val moodId: String,
    val dialogues: List<DialogueTimelineEntry>
) {
    val durationSec: Float get() = (endSec - startSec).coerceAtLeast(0f)
}

data class ProjectTimeline(
    val projectId: String,
    val totalDurationSec: Float,
    val scenes: List<SceneTimeline>,
    val allDialogues: List<DialogueTimelineEntry>,
    val overlapCount: Int,
    val orphanSpeakerCount: Int,
    val timelineGapCount: Int
) {
    fun findActiveSceneAt(timeSec: Float): SceneTimeline? {
        if (scenes.isEmpty() || !timeSec.isFinite()) return null
        val t = timeSec.coerceIn(0f, totalDurationSec)
        return scenes.firstOrNull { t >= it.startSec && t < it.endSec } ?: scenes.last()
    }

    fun findActiveDialogueAt(timeSec: Float): DialogueTimelineEntry? {
        if (!timeSec.isFinite() || timeSec < 0f) return null
        return allDialogues.firstOrNull { timeSec >= it.audioStartSec && timeSec < it.audioEndSec }
    }
}

object AuthoritativeTimelineBuilder {

    private const val EPS = 0.002f

    fun build(project: CartoonProject): ProjectTimeline {
        val charMap = project.characters.associateBy { it.id }
        val sceneTimelines = mutableListOf<SceneTimeline>()
        val flatDialogues = mutableListOf<DialogueTimelineEntry>()
        var cursor = 0f
        var orphanSpeakers = 0

        project.scenes.forEach { scene ->
            val dur = scene.effectiveDurationSec(project.settings.secondsPerChar).coerceAtLeast(0.5f)
            val sceneStart = cursor
            val sceneEnd = cursor + dur
            val windows = scene.computeDialogueWindows(dur)
            val sceneEntries = mutableListOf<DialogueTimelineEntry>()

            windows.forEach { w ->
                val line = w.line
                val charProfile = charMap[line.speakerId]
                if (charProfile == null) orphanSpeakers++
                val rawClipEnd = if (line.audioDurationSec.isFinite() && line.audioDurationSec > 0f) {
                    val tStart = if (line.trimStartSec.isFinite()) line.trimStartSec.coerceAtLeast(0f) else 0f
                    val tEnd = if (line.trimEndSec.isFinite() && line.trimEndSec > 0f) {
                        line.trimEndSec.coerceAtMost(line.audioDurationSec)
                    } else line.audioDurationSec
                    val rawSpd = when {
                        line.audioHasBakedVoice -> 1f
                        line.voiceType == "auto" && kotlin.math.abs(line.speed - 1f) < 0.001f && charProfile != null ->
                            charProfile.voiceSpeed
                        else -> line.speed
                    }
                    val spd = if (rawSpd.isFinite()) rawSpd.coerceIn(0.5f, 2f) else 1f
                    sceneStart + w.startSec + ((tEnd - tStart).coerceAtLeast(0.3f) / spd)
                } else {
                    sceneStart + w.speechEndSec
                }
                val aStart = (sceneStart + w.startSec).coerceIn(sceneStart, sceneEnd)
                val aEnd = if (rawClipEnd > sceneEnd + EPS) rawClipEnd else rawClipEnd.coerceIn(aStart, sceneEnd)
                val pEnd = (sceneStart + w.windowEndSec).coerceIn(aStart, maxOf(sceneEnd, aEnd))
                val hasAudio = line.audioDurationSec.isFinite() && line.audioDurationSec > 0f && !line.audioPath.isNullOrBlank()
                sceneEntries += DialogueTimelineEntry(
                    sceneId = scene.id,
                    sceneNumber = scene.sceneNumber,
                    dialogueId = line.id,
                    characterId = line.speakerId,
                    characterName = charProfile?.name ?: "Unknown",
                    narrationMode = scene.narrationMode,
                    text = line.text,
                    emotion = line.emotion,
                    voiceId = line.voiceId.ifBlank { charProfile?.voiceId.orEmpty() },
                    audioStartSec = aStart,
                    audioEndSec = aEnd,
                    pauseEndSec = pEnd,
                    animStartSec = aStart,
                    animEndSec = pEnd,
                    camStartSec = sceneStart,
                    camEndSec = sceneEnd,
                    visualEventStartSec = aStart,
                    visualEventEndSec = aEnd,
                    hasRecordedAudio = hasAudio
                )
            }

            flatDialogues += sceneEntries
            sceneTimelines += SceneTimeline(
                sceneId = scene.id,
                sceneNumber = scene.sceneNumber,
                startSec = sceneStart,
                endSec = sceneEnd,
                narrationMode = scene.narrationMode,
                primaryCharacterId = scene.primarySpeakerId,
                primaryAction = scene.primaryAction,
                cameraAngle = scene.cameraAngle,
                cameraMovement = scene.cameraMovement,
                moodId = scene.moodId,
                dialogues = sceneEntries
            )
            cursor = sceneEnd
        }

        // Verify zero dialogue overlaps, zero scene-boundary overflows & zero gaps between consecutive scenes
        var overlapCount = 0
        for (sc in sceneTimelines) {
            for (dl in sc.dialogues) {
                if (dl.audioEndSec > sc.endSec + EPS) {
                    overlapCount++
                }
            }
        }
        for (i in 1 until flatDialogues.size) {
            if (flatDialogues[i].audioStartSec + EPS < flatDialogues[i - 1].audioEndSec) {
                overlapCount++
            }
        }
        var gapCount = 0
        for (i in 1 until sceneTimelines.size) {
            val delta = kotlin.math.abs(sceneTimelines[i].startSec - sceneTimelines[i - 1].endSec)
            if (delta > EPS) gapCount++
        }

        return ProjectTimeline(
            projectId = project.id,
            totalDurationSec = cursor,
            scenes = sceneTimelines,
            allDialogues = flatDialogues,
            overlapCount = overlapCount,
            orphanSpeakerCount = orphanSpeakers,
            timelineGapCount = gapCount
        )
    }
}

data class NarrationVisualCue(
    val suggestedAction: String? = null,
    val suggestedEmotion: String? = null,
    val suggestedMood: String? = null,
    val suggestedTimeOfDay: String? = null,
    val suggestedLocations: List<String> = emptyList(),
    val suggestedProps: List<String> = emptyList(),
    val requiredStrictProps: List<String> = emptyList(),
    val mentionsFlashback: Boolean = false,
    val isDoorOpening: Boolean = false,
    val isStrictAction: Boolean = false,
    val matchedReasonBn: String = ""
)

data class SceneSyncMismatch(
    val sceneNumber: Int,
    val sceneId: String,
    val issueBn: String
)

/**
 * Deterministic semantic analyzer ensuring narration/dialogue drives congruent
 * locations, time-of-day, weather, character actions, facial emotions, and scene props.
 */
object NarrationVisualSyncEngine {

    private val locationPatterns = listOf(
        "school" to listOf("স্কুলের সামনে", "স্কুলে", "বিদ্যালয়", "school gate", "school"),
        "classroom" to listOf("ক্লাসরুম", "শ্রেণিকক্ষ", "classroom"),
        "river" to listOf("নদীর পাড়", "নদীর পাড়ে", "নদীর পাশে", "নদীর ঘাট", "নদী", "river bank", "river"),
        "village" to listOf("গ্রামের", "গ্রামে", "গ্রাম", "village"),
        "city" to listOf("শহরের", "শহরে", "শহর", "city road", "city"),
        "sundarban" to listOf("সুন্দরবন", "গভীর বন", "জঙ্গল", "forest", "jungle"),
        "coxs" to listOf("সমুদ্র সৈকত", "সমুদ্রের", "সৈকত", "beach", "sea"),
        "market" to listOf("বাজারে", "বাজার", "market"),
        "office" to listOf("অফিসে", "অফিস", "office"),
        "lab" to listOf("বিজ্ঞানাগার", "ল্যাব", "laboratory", "lab"),
        "underground" to listOf("গুহায়", "গুহা", "সুড়ঙ্গ", "পাতাল", "cave", "tunnel", "underground"),
        "rooftop" to listOf("ছাদে", "ছাদ", "rooftop"),
        "observatory" to listOf("মানমন্দির", "টেলিস্কোপ", "observatory"),
        "space" to listOf("মহাকাশে", "মহাকাশ", "চাঁদে", "space", "moon"),
        "desert" to listOf("মরুভূমি", "মরুভুমি", "পিরামিড", "desert", "dune", "oasis", "pyramid"),
        "hospital" to listOf("হাসপাতাল", "ক্লিনিক", "রোগী", "hospital", "clinic", "ward"),
        "station" to listOf("স্টেশন", "রেলস্টেশন", "রেলওয়ে", "প্ল্যাটফর্ম", "station", "railway", "platform"),
        "historical" to listOf("প্রাসাদ", "রাজবাড়ি", "জমিদার", "palace", "historical", "kingdom"),
        "futuristic" to listOf("ভবিষ্যত", "সাইবার", "ফিউচারিস্টিক", "futuristic", "cyber", "neo city"),
        "room" to listOf("ঘরের ভিতরে", "ঘরের ভেতরে", "ঘরের ভেতর", "রুমের ভেতর", "inside room", "bedroom")
    )

    fun deriveCue(text: String): NarrationVisualCue {
        val canon = VoiceCommandParser.canonicalizeBangla(text).lowercase(Locale.ROOT)
        var action: String? = null
        var isStrictAction = false
        var emotion: String? = null
        var mood: String? = null
        var timeOfDay: String? = null
        var isDoorOpening = false
        val props = mutableListOf<String>()
        val strictProps = mutableListOf<String>()
        val locations = mutableListOf<String>()
        val reasons = mutableListOf<String>()

        // Flashback detection
        val mentionsFlashback = canon.contains("ফ্ল্যাশব্যাক") || canon.contains("অতীতের কথা") ||
            canon.contains("অতীতে ফিরে") || canon.contains("flashback")

        // Locations (guard Bangla compound city names so কক্সবাজার≠বাজার and চট্টগ্রাম≠গ্রাম!)
        val locText = canon
            .replace("কক্সবাজার", "কক্স_সৈকত")
            .replace("চট্টগ্রাম", "বন্দর_নগর")
        locationPatterns.forEach { (locId, terms) ->
            val matched = terms.any { term ->
                if (term.all { it in 'a'..'z' || it == ' ' }) {
                    Regex("\\b${Regex.escape(term)}\\b").containsMatchIn(locText)
                } else {
                    locText.contains(term)
                }
            }
            if (matched && locId !in locations) {
                locations += locId
                reasons += "লোকেশন: $locId"
            }
        }
        // Prevent generic "school" matching alongside more specific "classroom"
        if ("classroom" in locations) locations.remove("school")

        // Door opening / closing action -> real hinged open_door / close_door animation!
        val hasDoorWord = canon.contains("দরজা") || canon.contains("door")
        val hasCloseVerb = Regex("বন্ধ(?!ু)|লাগা|লাগি|লাগিয়|আটকা|আটকে|ভেজা|ভেজিয়|\\bclose\\b|\\bclosed\\b|\\bshut\\b").containsMatchIn(canon)
        if (hasDoorWord && (canon.contains("খুল") || canon.contains("খুলে") || canon.contains("open"))) {
            isDoorOpening = true
            action = "open_door"
            isStrictAction = true
            reasons += "দরজা খোলার কাজ"
        } else if (hasDoorWord && hasCloseVerb) {
            action = "close_door"
            isStrictAction = true
            reasons += "দরজা বন্ধ করার কাজ"
        }

        when {
            canon.contains("সাইকেল") && !canon.contains("মোটর") || canon.contains("bicycle") || Regex("\\bcycle\\b").containsMatchIn(canon) -> {
                action = "ride"; isStrictAction = true; reasons += "সাইকেল চালানোর বর্ণনা"
            }
            canon.contains("মোটরসাইকেল") || canon.contains("বাইক") || canon.contains("motorcycle") || Regex("\\bbike\\b").containsMatchIn(canon) -> {
                action = "ride_motorcycle"; isStrictAction = true; reasons += "মোটরসাইকেল চালানোর বর্ণনা"
            }
            canon.contains("রিকশা") || canon.contains("rickshaw") -> {
                action = "ride_rickshaw"; isStrictAction = true; reasons += "রিকশায় যাওয়ার বর্ণনা"
            }
            canon.contains("হেলিকপ্টার") || canon.contains("helicopter") -> {
                action = "fly_helicopter"; isStrictAction = true; reasons += "হেলিকপ্টারে উড়ার বর্ণনা"
            }
            canon.contains("বিমান") || canon.contains("প্লেন") || canon.contains("উড়োজাহাজ") || canon.contains("airplane") || Regex("\\bplane\\b").containsMatchIn(canon) -> {
                action = "fly_airplane"; isStrictAction = true; reasons += "বিমানে উড়ার বর্ণনা"
            }
            canon.contains("স্পিডবোট") || canon.contains("speedboat") -> {
                action = "ride_speedboat"; isStrictAction = true; reasons += "স্পিডবোটে যাওয়ার বর্ণনা"
            }
            canon.contains("লঞ্চ") || canon.contains("স্টিমার") || canon.contains("launch") || canon.contains("steamer") -> {
                action = "ride_launch"; isStrictAction = true; reasons += "লঞ্চ/স্টিমারে যাওয়ার বর্ণনা"
            }
            (canon.contains("জাহাজ") || Regex("\\bship\\b").containsMatchIn(canon)) &&
                (canon.contains("চালা") || canon.contains("চড়") || canon.contains("যাচ্ছ") || canon.contains("যায়") || canon.contains("যাব") || canon.contains("ভাস") || canon.contains("সফর") || canon.contains("sail") || canon.contains("ride") || canon.contains("board")) -> {
                action = "ride_ship"; isStrictAction = true; reasons += "জাহাজে যাওয়ার বর্ণনা"
            }
            (canon.contains("ট্রেন") || canon.contains("রেল") || Regex("\\btrain\\b").containsMatchIn(canon)) && !canon.contains("স্টেশন") -> {
                action = "ride_train"; isStrictAction = true; reasons += "ট্রেনে যাওয়ার বর্ণনা"
            }
            canon.contains("ট্রাক") || Regex("\\btruck\\b").containsMatchIn(canon) -> {
                action = "ride_truck"; isStrictAction = true; reasons += "ট্রাকে যাওয়ার বর্ণনা"
            }
            canon.contains("বাসে") || canon.contains("বাস ") || Regex("\\bbus\\b").containsMatchIn(canon) -> {
                action = "ride_bus"; isStrictAction = true; reasons += "বাসে যাওয়ার বর্ণনা"
            }
            (canon.contains("নৌকা") || canon.contains("boat")) &&
                (canon.contains("চালা") || canon.contains("চালি") || canon.contains("চড়") || canon.contains("বেয়ে") || canon.contains("বাই") || canon.contains("পার") || canon.contains("rowing") || canon.contains("sailing") || canon.contains("যায়") || canon.contains("যাচ্ছে") || canon.contains("গেল")) -> {
                action = "ride_boat"; isStrictAction = true; reasons += "নৌকা চালানোর বর্ণনা"
            }
            (canon.contains("গাড়ি") || Regex("\\b(?:car|drive|driving)\\b").containsMatchIn(canon)) &&
                (canon.contains("চালা") || canon.contains("চালি") || canon.contains("চড়") || canon.contains("যাচ্ছে") || canon.contains("গেল") || canon.contains("drive") || canon.contains("driving") || canon.contains("riding")) -> {
                action = "drive_car"; isStrictAction = true; reasons += "গাড়ি চালানোর বর্ণনা"
            }
            (canon.contains("সিঁড়ি") || canon.contains("stairs") || canon.contains("staircase")) &&
                (canon.contains("নাম") || canon.contains("নিচে") || canon.contains("down")) -> {
                action = "climb_stairs_down"; isStrictAction = true; reasons += "সিঁড়ি দিয়ে নামার বর্ণনা"
            }
            canon.contains("সিঁড়ি") || canon.contains("stairs") || canon.contains("staircase") -> {
                action = "climb_stairs"; isStrictAction = true; reasons += "সিঁড়ি দিয়ে ওঠার বর্ণনা"
            }
            (canon.contains("বোর্ড") || canon.contains("চক") || canon.contains("board") || canon.contains("chalk")) &&
                (canon.contains("লিখ") || canon.contains("write") || canon.contains("writing") || canon.contains("wrote")) -> {
                action = "write"; isStrictAction = true; reasons += "বোর্ডে লেখার বর্ণনা"
            }
            (canon.contains("বই") || canon.contains("book")) &&
                (canon.contains("পড়") || canon.contains("read") || canon.contains("reading")) -> {
                action = "read"; isStrictAction = true; reasons += "বই পড়ার বর্ণনা"
            }
            canon.contains("তুলে নিল") || canon.contains("তুলল") || canon.contains("pick up") || canon.contains("picked up") || canon.contains("তুলে ধর") -> {
                action = "pickup"; isStrictAction = true; reasons += "জিনিস তোলার বর্ণনা"
            }
            canon.contains("নামিয়ে রাখ") || canon.contains("রেখে দিল") || canon.contains("put down") || canon.contains("placed down") -> {
                action = "putdown"; isStrictAction = true; reasons += "জিনিস নামানোর বর্ণনা"
            }
            canon.contains("খাচ্ছে") || canon.contains("খেতে") || canon.contains("খাবার খা") || Regex("\\b(?:eat|eating)\\b").containsMatchIn(canon) -> {
                action = "eat"; reasons += "খাওয়ার বর্ণনা"
            }
            canon.contains("উঠে দাঁড়") || canon.contains("stand up") || canon.contains("stood up") -> {
                action = "stand_up"; reasons += "উঠে দাঁড়ানোর বর্ণনা"
            }
            canon.contains("ছাতা") || canon.contains("umbrella") -> {
                if (action == null) action = "hold_umbrella"
                reasons += "ছাতা ধরার বর্ণনা"
            }
            (canon.contains("লণ্ঠন") || canon.contains("হারিকেন") || canon.contains("lantern")) &&
                (canon.contains("হাতে") || canon.contains("ধরে") || canon.contains("জ্বালা") || canon.contains("hold") || canon.contains("lit") || canon.contains("carry")) -> {
                if (action == null) action = "hold_lantern"
                reasons += "লণ্ঠন ধরার বর্ণনা"
            }
            canon.contains("দৌড়") || canon.contains("run") || canon.contains("ছুটে") || canon.contains("পালিয়ে") -> {
                action = "run"; isStrictAction = canon.contains("দৌড়াচ্ছে") || canon.contains("running")
                reasons += "দৌড়ানোর বর্ণনা"
            }
            canon.contains("হাঁট") || canon.contains("walk") || canon.contains("এগিয়ে গেল") -> {
                action = "walk"; reasons += "হাঁটার বর্ণনা"
            }
            canon.contains("পিছিয়ে") || canon.contains("সরে গেল") -> {
                action = "walk"; reasons += "পিছিয়ে যাওয়ার বর্ণনা"
            }
            canon.contains("লাফা") || canon.contains("jump") -> {
                action = "jump"; reasons += "লাফানোর বর্ণনা"
            }
            canon.contains("নাচ") || canon.contains("dance") -> {
                action = "dance"; reasons += "নাচের বর্ণনা"
            }
            canon.contains("হাত নাড়") || canon.contains("wave") || canon.contains("বিদায়") -> {
                action = "wave"; reasons += "হাত নাড়ার বর্ণনা"
            }
            canon.contains("বসে আছে") || canon.contains("বসে পড়") || canon.contains("বসল") || canon.contains("sitting") || canon.contains("sat down") -> {
                if (action == null) action = "sit"
                reasons += "বসার বর্ণনা"
            }
        }

        val mentionsCry = canon.contains("কাঁদ") || canon.contains("কেঁদে") || canon.contains("কান্না") ||
            canon.contains("দুঃখ") || Regex("\\b(?:sad|cry|crying|cried|weep|tears)\\b").containsMatchIn(canon)
        when {
            mentionsCry -> {
                emotion = if (canon.contains("ভয়") || canon.contains("ভীত") || canon.contains("scared")) "crying" else "sad"
                if (action == null) action = "cry"
                reasons += "দুঃখ/কান্না"
            }
            canon.contains("ভয়") || canon.contains("ভীত") || canon.contains("scared") || canon.contains("afraid") || canon.contains("আতঙ্ক") -> {
                emotion = "scared"; reasons += "ভয়ের অনুভূতি"
            }
            canon.contains("রাগ") || canon.contains("angry") || canon.contains("ক্রোধ") -> {
                emotion = "angry"; reasons += "রাগের অনুভূতি"
            }
            canon.contains("অবাক") || canon.contains("চমকে") || canon.contains("surprise") || canon.contains("বিস্মিত") -> {
                emotion = "surprise"; if (action == null) action = "surprise"; reasons += "বিস্ময়"
            }
            canon.contains("খুশি") || canon.contains("হেসে") ||
                Regex("(?:^|[\\s,।.!?;:\\-])হাস(?:ি|ছে|লো|তে|ে|া)?(?=[\\s,।.!?;:\\-]|$)").containsMatchIn(canon) ||
                Regex("\\b(?:happy|smile|smiling|laugh(?:ed|ing)?)\\b").containsMatchIn(canon) || canon.contains("আনন্দ") -> {
                emotion = "happy"; if (action == null) action = "smile"; reasons += "আনন্দ/হাসি"
            }
        }

        // Time of day tracked independently from weather so "রাতে বৃষ্টি" validates BOTH!
        when {
            canon.contains("আকাশ কালো") || canon.contains("অন্ধকার") ||
                Regex("(?:^|[\\s,।.!?;:\\-])রাত(?:ের|ে|টা|টি)?(?=[\\s,।.!?;:\\-]|$)").containsMatchIn(canon) ||
                Regex("\\bnight\\b").containsMatchIn(canon) || canon.contains("dark sky") -> {
                timeOfDay = "night"; reasons += "রাতের সময়"
            }
            canon.contains("সকাল") || Regex("\\bmorning\\b").containsMatchIn(canon) -> {
                timeOfDay = "morning"; reasons += "সকালের সময়"
            }
            canon.contains("সন্ধ্যা") || canon.contains("সূর্যাস্ত") || Regex("\\bevening\\b").containsMatchIn(canon) -> {
                timeOfDay = "evening"; reasons += "সন্ধ্যার সময়"
            }
        }

        val rainStopped = listOf("বৃষ্টি থেমে", "বৃষ্টি শেষে", "বৃষ্টি কমে", "বৃষ্টি নেই", "মেঘ কেটে", "rain stopped", "after rain", "rain cleared").any { canon.contains(it) }
        val rainMatchEn = Regex("\\b(?:rain(?:y|ing|ed|fall)?|storm(?:y|s)?|thunder)\\b").containsMatchIn(canon)
        val snowActive = canon.contains("তুষারপাত") || canon.contains("তুষার পড়") || canon.contains("বরফ পড়") ||
            Regex("\\bsnow(?:ing|fall)\\b").containsMatchIn(canon)
        when {
            !rainStopped && (canon.contains("বৃষ্টি") || canon.contains("ঝড়") || rainMatchEn) -> {
                mood = "rain"; reasons += "বৃষ্টি/ঝড়ের আবহাওয়া"
            }
            snowActive -> {
                mood = "snow"; reasons += "তুষারপাতের আবহাওয়া"
            }
            canon.contains("কুয়াশা") || canon.contains("fog") -> {
                mood = "fog"; reasons += "কুয়াশাচ্ছন্ন পরিবেশ"
            }
            canon.contains("সূর্যাস্ত") || Regex("\\bsunset\\b").containsMatchIn(canon) -> {
                mood = "sunset"; reasons += "সূর্যাস্তের আলো"
            }
            canon.contains("ভোর") || Regex("\\bdawn|sunrise\\b").containsMatchIn(canon) -> {
                mood = "dawn"; reasons += "ভোরের আলো"
            }
            timeOfDay != null -> {
                mood = timeOfDay
            }
        }

        if (canon.contains("দরজা") || canon.contains("door")) props += "door_mystery"
        if (canon.contains("চাবি") || canon.contains("key")) props += "key_glow"
        if (canon.contains("বই") || canon.contains("book")) props += "book_magic"
        if (canon.contains("কেক") || canon.contains("cake")) {
            props += "cake"
            if (canon.contains("কাট") || canon.contains("cut")) strictProps += "cake"
        }
        if (canon.contains("লণ্ঠন") || canon.contains("হারিকেন") || canon.contains("lantern")) props += "lantern"

        return NarrationVisualCue(
            suggestedAction = action,
            suggestedEmotion = emotion,
            suggestedMood = mood,
            suggestedTimeOfDay = timeOfDay,
            suggestedLocations = locations.distinct(),
            suggestedProps = (props + strictProps).distinct(),
            requiredStrictProps = strictProps.distinct(),
            mentionsFlashback = mentionsFlashback,
            isDoorOpening = isDoorOpening,
            isStrictAction = isStrictAction,
            matchedReasonBn = reasons.joinToString(", ")
        )
    }

    /** Applies detected visual cues directly onto a scene so narration and visuals stay aligned. */
    fun alignSceneToNarration(scene: CartoonScene): CartoonScene {
        val cue = deriveCue(scene.combinedText)
        val mergedProps = (scene.props + cue.suggestedProps).distinct().take(12)
        val nextAction = cue.suggestedAction ?: scene.primaryAction
        val nextMood = cue.suggestedMood ?: scene.moodId
        val nextLighting = if (cue.suggestedTimeOfDay == "night" && scene.lighting == "natural") {
            "night_glow"
        } else scene.lighting
        val nextDialogues = if (cue.suggestedEmotion != null) {
            scene.dialogues.map { dl ->
                if (dl.emotion == "neutral") dl.copy(emotion = cue.suggestedEmotion) else dl
            }
        } else scene.dialogues
        return scene.copy(
            primaryAction = nextAction,
            moodId = nextMood,
            lighting = nextLighting,
            props = mergedProps,
            dialogues = nextDialogues
        )
    }

    /** Audits a project for obvious narration-to-visual contradictions (read-only). */
    fun auditProjectAlignment(project: CartoonProject): List<SceneSyncMismatch> {
        val mismatches = mutableListOf<SceneSyncMismatch>()
        project.scenes.forEach { sc ->
            val cue = deriveCue("${sc.title} ${sc.combinedText}")
            if (cue.suggestedMood == "rain" && sc.moodId != "rain") {
                mismatches += SceneSyncMismatch(
                    sc.sceneNumber,
                    sc.id,
                    "বর্ণনায় বৃষ্টির কথা আছে, কিন্তু দৃশ্যের আবহাওয়া '${sc.moodId}'।"
                )
            }
            if (cue.suggestedTimeOfDay == "night" && sc.moodId in setOf("noon", "morning") &&
                sc.lighting !in setOf("night_glow", "dramatic")
            ) {
                mismatches += SceneSyncMismatch(
                    sc.sceneNumber,
                    sc.id,
                    "বর্ণনায় রাত/অন্ধকার আকাশ আছে, কিন্তু দৃশ্য '${sc.moodId}'।"
                )
            }
            if (cue.suggestedEmotion == "scared" && sc.dialogues.isNotEmpty() &&
                sc.dialogues.all { it.emotion == "happy" || it.emotion == "excited" }
            ) {
                mismatches += SceneSyncMismatch(
                    sc.sceneNumber,
                    sc.id,
                    "বর্ণনায় ভয়ের কথা আছে, কিন্তু চরিত্রের ভাব 'happy/excited'।"
                )
            }
            if (cue.suggestedLocations.isNotEmpty() && sc.locationId !in cue.suggestedLocations) {
                val riverStrict = "river" in cue.suggestedLocations && sc.locationId !in setOf("river", "barishal", "mymen")
                val schoolStrict = "school" in cue.suggestedLocations && sc.locationId !in setOf("school", "classroom")
                val villageStrict = "village" in cue.suggestedLocations && sc.locationId !in setOf("village", "vroad", "river", "tree", "rangpur", "porch")
                if (riverStrict || schoolStrict || villageStrict) {
                    mismatches += SceneSyncMismatch(
                        sc.sceneNumber,
                        sc.id,
                        "বর্ণনায় '${cue.suggestedLocations.joinToString("/")}' কিন্তু background '${sc.locationId}'।"
                    )
                }
            }
        }
        return mismatches
    }
}
