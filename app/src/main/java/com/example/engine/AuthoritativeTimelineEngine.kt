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
                    val spd = if (line.speed.isFinite()) line.speed.coerceIn(0.5f, 2f) else 1f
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

        // Locations
        locationPatterns.forEach { (locId, terms) ->
            val matched = terms.any { term ->
                if (term.all { it in 'a'..'z' || it == ' ' }) {
                    Regex("\\b${Regex.escape(term)}\\b").containsMatchIn(canon)
                } else {
                    canon.contains(term)
                }
            }
            if (matched && locId !in locations) {
                locations += locId
                reasons += "লোকেশন: $locId"
            }
        }
        // Prevent generic "school" matching alongside more specific "classroom"
        if ("classroom" in locations) locations.remove("school")

        // Door opening action
        if ((canon.contains("দরজা") || canon.contains("door")) &&
            (canon.contains("খুল") || canon.contains("খুলে") || canon.contains("open"))
        ) {
            isDoorOpening = true
            action = "point"
            isStrictAction = true
            strictProps += "door_mystery"
            reasons += "দরজা খোলার কাজ"
        }

        when {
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
            canon.contains("বসে আছে") || canon.contains("বসে পড়") || canon.contains("sitting") -> {
                if (action == null) action = "sit"
                reasons += "বসার বর্ণনা"
            }
        }

        when {
            canon.contains("ভয়") || canon.contains("ভীত") || canon.contains("scared") || canon.contains("afraid") || canon.contains("আতঙ্ক") -> {
                emotion = "scared"; reasons += "ভয়ের অনুভূতি"
            }
            canon.contains("রাগ") || canon.contains("angry") || canon.contains("ক্রোধ") -> {
                emotion = "angry"; reasons += "রাগের অনুভূতি"
            }
            canon.contains("কাঁদ") || canon.contains("কান্না") || canon.contains("দুঃখ") || canon.contains("sad") || canon.contains("cry") -> {
                emotion = "sad"; if (action == null) action = "cry"; reasons += "দুঃখ/কান্না"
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

        when {
            canon.contains("বৃষ্টি") || canon.contains("ঝড়") || canon.contains("rain") || canon.contains("storm") -> {
                mood = "rain"; reasons += "বৃষ্টি/ঝড়ের আবহাওয়া"
            }
            canon.contains("কুয়াশা") || canon.contains("fog") -> {
                mood = "fog"; reasons += "কুয়াশাচ্ছন্ন পরিবেশ"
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
