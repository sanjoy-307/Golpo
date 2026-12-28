package com.example.domain

import com.squareup.moshi.JsonClass
import java.util.UUID

fun newId(prefix: String = "id"): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(8)}"

@JsonClass(generateAdapter = true)
data class CartoonProject(
    val id: String = newId("proj"),
    val name: String = "নতুন কার্টুন গল্প",
    val title: String = "",
    val concept: String = "",
    val fullStory: String = "",
    val rawScript: String = "",
    val moralOrEnding: String = "",
    val defaultLocationId: String = "village",
    val defaultMoodId: String = "noon",
    val characters: List<CharacterProfile> = emptyList(),
    val scenes: List<CartoonScene> = emptyList(),
    val settings: ProjectSettings = ProjectSettings(),
    val aiConfig: AiModeConfig? = null,
    val references: ReferenceAssets = ReferenceAssets(),
    val series: SeriesInfo? = null,
    val storyPlan: StoryPlan? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceMode: String = "manual", // "ai" | "manual"
    val language: String = "Bangla",
    val lastExportedVideoPath: String = "",
    val lastExportedAtMs: Long = 0L,
    val lastThumbnailPath: String = "",
    val lastQualityScore: Int = -1,
    val exportStatus: String = "draft" // "draft" | "exported" | "failed" | "missing_media"
) {
    val totalDurationSec: Float
        get() = scenes.sumOf { it.effectiveDurationSec(settings.secondsPerChar).toDouble() }
            .toFloat()
            .let { if (it.isFinite()) it.coerceAtLeast(1f) else 1f }
}

@JsonClass(generateAdapter = true)
data class CharacterProfile(
    val id: String = newId("ch"),
    val name: String = "চরিত্র ১",
    val age: Int = 25,
    val gender: String = "unspecified", // male | female | child | other | unspecified
    val species: String = "human", // human | cartoon | animal | fantasy
    val personality: String = "",
    val bodyType: Float = 1.0f, // 0.7..1.5
    val heightScale: Float = 1.0f, // 0.55..1.35
    val faceStyle: String = "friendly", // friendly | serious | cute | wise
    val hairStyle: String = "short", // short | long | bald | cap | bun | curly | hijab
    val hairColorHex: String = "#222222",
    val skinColorHex: String = "#E0AC82",
    val outfitType: String = "casual", // casual | saree | lungi | panjabi | burqa | frock | suit
    val shirtColorHex: String = "#2E9B5F",
    val pantsColorHex: String = "#3B4A6B",
    val accessories: List<String> = emptyList(), // glasses | mustache | beard | hat | scarf
    val handItem: String = "none", // none | phone | bag | stick | book | umbrella
    val faceDirection: String = "front", // front | left | right
    val voiceType: String = "male", // male | female | child | elder | funny | dramatic | custom
    val voiceId: String = "",
    val voicePitch: Float = 1.0f,
    val voiceSpeed: Float = 1.0f,
    val speakingStyle: String = "স্বাভাবিক কথ্য",
    val emotionStyle: String = "আন্তরিক",
    val description: String = "",
    val customImagePath: String? = null,
    val isReusable: Boolean = false
) {
    val hasGlasses: Boolean get() = "glasses" in accessories
    val hasMustache: Boolean get() = "mustache" in accessories
    val hasBeard: Boolean get() = "beard" in accessories
    val consistencySummary: String
        get() = buildString {
            append("$name ($age বছর, $species, $gender)")
            append(" | চুল: $hairStyle $hairColorHex, ত্বক: $skinColorHex")
            append(" | পোশাক: $outfitType (জামা $shirtColorHex, নিচ $pantsColorHex)")
            if (accessories.isNotEmpty()) append(" | অনুষঙ্গ: ${accessories.joinToString(", ")}")
            if (description.isNotBlank()) append(" | $description")
        }
}

@JsonClass(generateAdapter = true)
data class DialogueLine(
    val id: String = newId("dl"),
    val speakerId: String,
    val text: String,
    val emotion: String = "neutral", // neutral | happy | sad | angry | surprise | excited | calm
    val voiceType: String = "auto",
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val pauseAfterSec: Float = 0.25f,
    val volume: Float = 1.0f,
    val audioPath: String? = null,
    val audioDurationSec: Float = 0f,
    val trimStartSec: Float = 0f,
    val trimEndSec: Float = 0f,
    val unmatchedSpeakerNote: String = "",
    val voiceId: String = "",
    val deliveryContext: String = "auto",
    val audioHasBakedVoice: Boolean = false
)

@JsonClass(generateAdapter = true)
data class StickerItem(
    val id: String = newId("stk"),
    val emoji: String,
    val x: Float = 0.5f,
    val y: Float = 0.3f,
    val size: Float = 54f
)

@JsonClass(generateAdapter = true)
data class SeriesInfo(
    val seriesId: String = "",
    val seriesTitle: String = "",
    val episodeNumber: Int = 1,
    val previousEpisodeId: String = "",
    val previousEpisodeSummary: String = "",
    val unresolvedThreads: List<String> = emptyList(),
    val worldBible: String = "",
    val storyArcStage: String = "intro", // intro | rising | climax | twist | resolution | cliffhanger
    val isStandalone: Boolean = true,
    val lockedCharacterIds: List<String> = emptyList(),
    val relationships: List<String> = emptyList(),
    val importantObjects: List<String> = emptyList(),
    val locationsVisited: List<String> = emptyList(),
    val previousEndingSummary: String = "",
    val timelineNote: String = ""
)

@JsonClass(generateAdapter = true)
data class LockedCharacterSpec(
    val characterId: String,
    val name: String,
    val age: Int = 25,
    val gender: String = "unspecified",
    val species: String = "human",
    val faceStyle: String = "friendly",
    val bodyType: Float = 1.0f,
    val heightScale: Float = 1.0f,
    val hairStyle: String = "short",
    val hairColorHex: String = "#222222",
    val skinColorHex: String = "#E0AC82",
    val outfitType: String = "casual",
    val shirtColorHex: String = "#2E9B5F",
    val pantsColorHex: String = "#3B4A6B",
    val accessories: List<String> = emptyList(),
    val handItem: String = "none",
    val voiceType: String = "male",
    val voiceId: String = "",
    val voicePitch: Float = 1.0f,
    val voiceSpeed: Float = 1.0f,
    val personality: String = ""
)

@JsonClass(generateAdapter = true)
data class LockedScenePlan(
    val sceneId: String,
    val sceneNumber: Int,
    val purpose: String = "story",
    val isFlashback: Boolean = false,
    val locationId: String = "village",
    val moodId: String = "noon",
    val lighting: String = "natural",
    val requiredProps: List<String> = emptyList(),
    val requiredCastIds: List<String> = emptyList(),
    val primarySpeakerId: String = "",
    val expectedAction: String = "talk",
    val expectedEmotion: String = "neutral",
    val summaryText: String = "",
    val narrationText: String = "",
    val targetDurationSec: Float = 4f,
    val cameraAngle: String = "wide",
    val sfxId: String = "none",
    val bgmMood: String = "none",
    val continuityNote: String = ""
)

@JsonClass(generateAdapter = true)
data class StoryPlan(
    val storyId: String = newId("story"),
    val episodeId: String = "",
    val storyTitle: String = "",
    val genre: String = "moral",
    val language: String = "Bangla",
    val targetDurationSec: Float = 60f,
    val visualStyle: String = "cartoon2d",
    val isLocked: Boolean = true,
    val lockedCharacters: List<LockedCharacterSpec> = emptyList(),
    val requiredLocations: List<String> = emptyList(),
    val requiredProps: List<String> = emptyList(),
    val scenePlans: List<LockedScenePlan> = emptyList(),
    val continuityRules: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val productionFormat: String = "normal",
    val storyEnding: String = "ai_decide"
)

@JsonClass(generateAdapter = true)
data class VisualCallout(
    val id: String = newId("cal"),
    val kind: String = "arrow", // arrow | label | pulse | divider
    val fromX: Float = 0.25f,
    val fromY: Float = 0.45f,
    val toX: Float = 0.75f,
    val toY: Float = 0.45f,
    val colorHex: String = "#FFD93D",
    val labelText: String = "",
    val animated: Boolean = true
)

@JsonClass(generateAdapter = true)
data class BoardComparison(
    val title: String = "",
    val leftTitle: String = "",
    val leftDetail: String = "",
    val leftOk: Boolean = false,
    val rightTitle: String = "",
    val rightDetail: String = "",
    val rightOk: Boolean = true,
    val analogyCaption: String = ""
)

@JsonClass(generateAdapter = true)
data class CartoonScene(
    val id: String = newId("sc"),
    val sceneNumber: Int = 1,
    val title: String = "",
    val durationOverrideSec: Float = 0f, // 0 = auto from dialogue/audio
    val locationId: String = "village",
    val moodId: String = "noon",
    val customBgImagePath: String? = null,
    val props: List<String> = emptyList(),
    val castIds: List<String> = emptyList(),
    val charStartX: Map<String, Float> = emptyMap(),
    val charEndX: Map<String, Float> = emptyMap(),
    val charDepthY: Map<String, Float> = emptyMap(),
    val charPoses: Map<String, String> = emptyMap(),
    val primarySpeakerId: String = "",
    val primaryAction: String = "talk", // talk|stand|walk|run|jump|wave|smile|cry|angry|surprise|sit|look|turn|point|clap
    val dialogues: List<DialogueLine> = emptyList(),
    val cameraAngle: String = "wide", // wide|medium|closeup|extreme_closeup|top|side|front
    val cameraMovement: String = "static", // static|zoom_in|zoom_out|pan_left|pan_right|tracking
    val cameraZoom: Float = 1.0f, // 1.0..2.0
    val cameraPanX: Float = 0f, // -60..60
    val transition: String = "none", // none|fade|slide|zoom|crossfade
    val filter: String = "none", // none|bw|warm|cool|vintage|vivid
    val lighting: String = "natural", // natural|golden|dramatic|cool|night_glow|soft
    val sfxId: String = "none",
    val bgmMood: String = "none",
    val ambientSound: String = "none",
    val stickers: List<StickerItem> = emptyList(),
    val captionOffsetY: Float = 0f, // 0 = default global y
    val captionColorHex: String = "", // "" = inherit global color
    val sceneRole: String = "story", // story | hook | flashback | narration | educational_board | comparison | cutaway | mystery_clue | parallel | cliffhanger
    val narrationMode: String = "dialogue", // dialogue | narration | mixed | silent_visual
    val signboardText: String = "",
    val visualCallouts: List<VisualCallout> = emptyList(),
    val board: BoardComparison? = null,
    val pipZoomLabel: String = "",
    val pipZoomTarget: String = "",
    val overlayBadgeText: String = ""
) {
    val combinedText: String
        get() = dialogues.joinToString(" ") { it.text.trim() }.trim()

    fun effectiveDurationSec(secondsPerChar: Float): Float {
        if (durationOverrideSec.isFinite() && durationOverrideSec >= 0.5f) return durationOverrideSec.coerceAtMost(600f)
        val safeSecPerChar = if (secondsPerChar.isFinite()) secondsPerChar.coerceIn(0.03f, 0.25f) else 0.08f
        val audioTotal = dialogues.sumOf { line ->
            val raw = if (line.audioDurationSec.isFinite()) line.audioDurationSec else 0f
            if (raw > 0f) {
                val tStart = if (line.trimStartSec.isFinite()) line.trimStartSec.coerceAtLeast(0f) else 0f
                val tEnd = if (line.trimEndSec.isFinite() && line.trimEndSec > 0f) line.trimEndSec.coerceAtMost(raw) else raw
                val trimmed = (tEnd - tStart).coerceAtLeast(0.3f)
                val spd = if (line.speed.isFinite()) line.speed.coerceIn(0.5f, 2f) else 1f
                val pause = if (line.pauseAfterSec.isFinite()) line.pauseAfterSec.coerceIn(0f, 5f) else 0.25f
                ((trimmed / spd) + pause).toDouble()
            } else 0.0
        }.toFloat()
        if (audioTotal.isFinite() && audioTotal > 0.3f) return audioTotal.coerceIn(1.2f, 600f)
        val charLen = dialogues.sumOf { it.text.length }
        val pauseSum = dialogues.sumOf {
            (if (it.pauseAfterSec.isFinite()) it.pauseAfterSec.coerceIn(0f, 5f) else 0.25f).toDouble()
        }.toFloat()
        return (charLen * safeSecPerChar + pauseSum).coerceIn(2.2f, 600f)
    }

    /**
     * Single source of truth for per-dialogue timing windows shared by
     * Live Preview, Lip-Sync, Word-by-Word Captions, AudioMixRenderer, and SRT export.
     */
    fun computeDialogueWindows(totalDurSec: Float): List<DialogueWindow> {
        if (dialogues.isEmpty()) return emptyList()
        val raw = dialogues.map { line ->
            val rawAudio = if (line.audioDurationSec.isFinite()) line.audioDurationSec else 0f
            val spd = if (line.speed.isFinite()) line.speed.coerceIn(0.5f, 2f) else 1f
            val pause = if (line.pauseAfterSec.isFinite()) line.pauseAfterSec.coerceIn(0f, 5f) else 0.25f
            val speechSec = if (rawAudio > 0f) {
                val tStart = if (line.trimStartSec.isFinite()) line.trimStartSec.coerceAtLeast(0f) else 0f
                val tEnd = if (line.trimEndSec.isFinite() && line.trimEndSec > 0f) line.trimEndSec.coerceAtMost(rawAudio) else rawAudio
                ((tEnd - tStart).coerceAtLeast(0.3f) / spd)
            } else {
                (line.text.length * 0.08f / spd).coerceAtLeast(0.5f)
            }
            Triple(line, speechSec, pause)
        }
        val rawTotal = raw.sumOf { (it.second + it.third).toDouble() }.toFloat().coerceAtLeast(0.1f)
        val hasExplicitAudio = dialogues.any { it.audioDurationSec.isFinite() && it.audioDurationSec > 0f }
        val scale = if (hasExplicitAudio) 1f else (totalDurSec.coerceAtLeast(0.1f) / rawTotal)
        var cursor = 0f
        return raw.map { (line, speechSec, pauseSec) ->
            val sDur = speechSec * scale
            val pDur = pauseSec * scale
            val w = DialogueWindow(
                line = line,
                startSec = cursor,
                speechEndSec = cursor + sDur,
                windowEndSec = cursor + sDur + pDur
            )
            cursor = w.windowEndSec
            w
        }
    }

    fun resolveActiveDialogueWindow(localTimeSec: Float, totalDurSec: Float): DialogueWindow? {
        if (localTimeSec < 0f) return null
        return computeDialogueWindows(totalDurSec).firstOrNull { w ->
            localTimeSec >= w.startSec && localTimeSec < w.speechEndSec &&
                w.line.volume.isFinite() && w.line.volume > 0f && w.line.text.isNotBlank()
        }
    }
}

data class DialogueWindow(
    val line: DialogueLine,
    val startSec: Float,
    val speechEndSec: Float,
    val windowEndSec: Float
) {
    val speechDurationSec: Float get() = (speechEndSec - startSec).coerceAtLeast(0.05f)
}

@JsonClass(generateAdapter = true)
data class ProjectSettings(
    val aspectRatio: String = "9:16", // "9:16" | "16:9"
    val visualStyle: String = "cartoon2d", // cartoon2d | storybook | handdrawn | comic | anime | kids
    val renderQuality: String = "good", // fast | good | hd
    val secondsPerChar: Float = 0.08f,
    val captionOn: Boolean = true,
    val captionWordByWord: Boolean = true,
    val captionSize: Float = 22f,
    val captionColorHex: String = "#FFD93D",
    val captionBox: Boolean = true,
    val captionY: Float = 578f,
    val bgmMood: String = "none",
    val bgmVolume: Float = 0.28f,
    val ambientVolume: Float = 0.28f,
    val duckBgmOnSpeech: Boolean = true,
    val musicFilePath: String? = null,
    val musicFileVolume: Float = 0.35f,
    val globalVoicePath: String? = null,
    val globalVoiceDurationSec: Float = 0f,
    val globalVoiceVolume: Float = 1.0f,
    val useTtsPreview: Boolean = true,
    val productionFormat: String = "normal"
)

@JsonClass(generateAdapter = true)
data class AiModeConfig(
    val storyIdea: String = "",
    val storyLengthMinutes: Float = 2f,
    val storyType: String = "moral",
    val customStoryType: String = "",
    val characterType: String = "mixed",
    val mainCharacterName: String = "",
    val characterCount: Int = 0, // 0 = AI Decide
    val language: String = "Bangla",
    val voiceStyle: String = "auto",
    val visualStyle: String = "cartoon2d",
    val storyEnding: String = "ai_decide",
    val worldPreference: String = "ai_decide",
    val referenceNotes: String = "",
    val continueSeriesId: String = "",
    val episodeNumber: Int = 1,
    val narrativeStructure: String = "auto", // auto | linear | hook_flashback | mystery_reveal | problem_solution_chain | parallel | episodic_cliffhanger
    val storytellerMode: String = "auto", // auto | dialogue | narration | mixed | visual_silent | educational
    val productionFormat: String = "normal",
    val requestedCastSpecs: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ReferenceStyleProfile(
    val summary: String = "",
    val visualStyleHint: String = "",
    val pacing: String = "balanced", // fast | balanced | calm
    val cameraLanguage: String = "",
    val lightingStyle: String = "natural",
    val environmentDepth: String = "",
    val movementEnergy: String = "medium", // energetic | medium | calm
    val transitionRhythm: String = "",
    val colorMood: String = "",
    val analyzedFromName: String = ""
)

@JsonClass(generateAdapter = true)
data class ReferenceAssets(
    val referenceVideoPath: String? = null,
    val referenceVideoName: String = "",
    val styleImagePath: String? = null,
    val styleImageName: String = "",
    val customFontPath: String? = null,
    val customFontName: String = "",
    val styleProfile: ReferenceStyleProfile? = null
)

data class PipelineStepStatus(
    val stepIndex: Int,
    val labelBn: String,
    val isCompleted: Boolean = false,
    val isCurrent: Boolean = false
)

sealed interface AiGenerationState {
    data object Idle : AiGenerationState
    data class Running(
        val stageIndex: Int,
        val stageLabel: String,
        val partialPreview: String = "",
        val modelUsed: String = ""
    ) : AiGenerationState
    data class Success(val message: String) : AiGenerationState
    data class Error(
        val title: String,
        val reason: String,
        val actionHint: String
    ) : AiGenerationState
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val progress: Float, val statusBn: String) : ExportState
    data class Success(val fileName: String, val filePath: String, val mimeType: String, val note: String) : ExportState
    data class Error(val title: String, val reason: String, val actionHint: String) : ExportState
}
