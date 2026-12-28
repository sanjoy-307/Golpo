package com.example.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.domain.Catalogs
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

sealed interface VoiceCommand {
    // Project
    data object NewProject : VoiceCommand
    data object SaveProject : VoiceCommand
    data class RenameProject(val newName: String) : VoiceCommand
    data object DuplicateProject : VoiceCommand
    data object DeleteProject : VoiceCommand
    data class OpenProject(val query: String) : VoiceCommand
    data object ImportProject : VoiceCommand
    data object ExportProject : VoiceCommand

    // Story
    data class CreateStoryFromPrompt(val idea: String, val durationMinutes: Float) : VoiceCommand
    data class ContinueNextEpisode(val extraHint: String = "") : VoiceCommand
    data class EditStory(val text: String) : VoiceCommand
    data object ShortenStory : VoiceCommand
    data object ExpandStory : VoiceCommand
    data object RegenerateStory : VoiceCommand

    // Scene
    data object AddScene : VoiceCommand
    data object DeleteScene : VoiceCommand
    data object DuplicateScene : VoiceCommand
    data class MoveScene(val delta: Int) : VoiceCommand
    data class RegenerateScene(val instruction: String, val sceneNumber: Int? = null) : VoiceCommand
    data class SelectScene(val sceneNumber: Int) : VoiceCommand
    data class SetSceneDuration(val seconds: Float) : VoiceCommand
    data class SetVideoDuration(val targetTotalSeconds: Float) : VoiceCommand
    data class SetTransition(val transition: String) : VoiceCommand
    data class SetLanguage(val language: String) : VoiceCommand
    data class SetStoryEnding(val ending: String, val note: String = "") : VoiceCommand

    // Character
    data class CreateCharacter(val name: String) : VoiceCommand
    data class RenameCharacter(val newName: String) : VoiceCommand
    data object DeleteCharacter : VoiceCommand
    data class ChangeCharacterAppearance(val outfitType: String? = null, val hairStyle: String? = null, val colorHex: String? = null) : VoiceCommand
    data class ChangeCharacterVoice(
        val voiceType: String?,
        val pitch: Float? = null,
        val speed: Float? = null,
        val cycleNext: Boolean = false,
        val softTone: Boolean = false,
        val targetGender: String? = null
    ) : VoiceCommand
    data class LockCharacterConsistency(val keepSame: Boolean = true) : VoiceCommand
    data class ShortenScene(val sceneNumber: Int? = null, val scale: Float = 0.7f) : VoiceCommand
    data class AddEndingAction(val text: String) : VoiceCommand

    // Animation & Camera
    data class SetCamera(val angle: String? = null, val movement: String? = null) : VoiceCommand
    data class SetEmotion(val emotion: String) : VoiceCommand
    data class SetAction(val action: String) : VoiceCommand

    // Visual
    data class ChangeBackground(val locationId: String?, val moodId: String? = null, val cycleNext: Boolean = false) : VoiceCommand
    data class SetWeather(val moodId: String, val sceneNumber: Int? = null) : VoiceCommand
    data class SetLighting(val lighting: String) : VoiceCommand
    data class SetVisualStyle(val visualStyle: String) : VoiceCommand
    data class AddProp(val propId: String) : VoiceCommand
    data class AddSticker(val emoji: String) : VoiceCommand
    data class ToggleCaption(val enabled: Boolean?) : VoiceCommand

    // Audio
    data class AddDialogue(val text: String) : VoiceCommand
    data object PolishDialogues : VoiceCommand
    data object PreviewTts : VoiceCommand
    data class SetBgm(val bgmMood: String, val targetLastScene: Boolean = false) : VoiceCommand
    data class SetSfx(val sfxId: String) : VoiceCommand
    data class AdjustVolume(val delta: Float? = null, val absolute: Float? = null) : VoiceCommand
    data class AdjustSpeed(val delta: Float? = null, val absolute: Float? = null) : VoiceCommand
    data class ToggleMute(val muted: Boolean?) : VoiceCommand

    // Playback Control
    data object PlayPlayback : VoiceCommand
    data object PausePlayback : VoiceCommand
    data object StopPlayback : VoiceCommand

    // Navigation & Editing
    data class Navigate(val route: String) : VoiceCommand
    data object Undo : VoiceCommand
    data object Redo : VoiceCommand
}

data class VoiceRecognitionResult(
    val matches: List<String>,
    val confidences: FloatArray? = null,
    val speechDetected: Boolean = true,
    val peakRmsDb: Float = 4f,
    val languageTag: String = "bn-BD",
    val sessionId: Int = 0,
    val readyForSpeechAtMs: Long = 0L,
    val firstSpeechAtMs: Long = 0L,
    val endOfSpeechAtMs: Long = 0L,
    val finalResultAtMs: Long = 0L,
    val partialAtEnd: String = "",
    val cutoffSuspected: Boolean = false
) {
    val topTranscript: String get() = matches.firstOrNull()?.trim().orEmpty()
    val topConfidence: Float? get() = confidences?.getOrNull(0)?.takeIf { it.isFinite() && it >= 0f }
}

enum class VoiceSessionState {
    IDLE,
    INITIALIZING,
    LISTENING,
    SPEECH_DETECTED,
    RECOGNIZING,
    VALIDATING,
    EXECUTING,
    RESPONDING,
    TTS_PLAYING,
    RESTART_DELAY,
    PAUSED,
    STOPPED,
    ERROR
}

data class VoiceSessionError(
    val code: Int,
    val message: String,
    val isTransientRecoverable: Boolean
)

data class VoicePipelineTrace(
    val rawTranscript: String,
    val alternates: List<String> = emptyList(),
    val confidence: Float? = null,
    val peakRmsDb: Float? = null,
    val speechDetected: Boolean = true,
    val normalizedText: String = "",
    val detectedLanguage: String = "",
    val parsedIntent: String = "NONE",
    val safetyStatus: String = "PENDING",
    val executed: Boolean = false,
    val outcomeMessage: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    val sessionId: Int = 0,
    val voiceState: VoiceSessionState = VoiceSessionState.IDLE,
    val partialTranscript: String = "",
    val target: String = "",
    val restartReason: String = "",
    val errorDetail: String = ""
)

data class VoiceCommandOutcome(
    val success: Boolean,
    val message: String,
    val requiresConfirmation: Boolean = false,
    val trace: VoicePipelineTrace? = null,
    val stopsAutoLoop: Boolean = false
)

data class VoiceHistoryEntry(
    val rawText: String,
    val success: Boolean,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

interface VoiceInputAdapter {
    fun isAvailable(): Boolean
    fun startListening(
        languageTag: String = "bn-BD",
        onStarting: () -> Unit = {},
        onListening: () -> Unit,
        onPartialResult: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
        onLanguageFallback: (String) -> Unit = {},
        onProcessing: () -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    )
    /** Rich result callback preserving alternate hypotheses, confidence scores, speech-activity telemetry, and typed errors. */
    fun startListeningDetailed(
        languageTag: String = "bn-BD",
        longDictationMode: Boolean = false,
        onStarting: () -> Unit = {},
        onListening: () -> Unit,
        onSpeechDetected: () -> Unit = {},
        onPartialResult: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
        onLanguageFallback: (String) -> Unit = {},
        onProcessing: () -> Unit = {},
        onDetailedResult: (VoiceRecognitionResult) -> Unit,
        onError: (String) -> Unit,
        onStructuredError: ((VoiceSessionError) -> Unit)? = null
    ) {
        startListening(
            languageTag = languageTag,
            onStarting = onStarting,
            onListening = onListening,
            onPartialResult = onPartialResult,
            onRmsChanged = onRmsChanged,
            onLanguageFallback = onLanguageFallback,
            onProcessing = onProcessing,
            onResult = { top ->
                onDetailedResult(VoiceRecognitionResult(matches = listOf(top), languageTag = languageTag))
            },
            onError = { msg ->
                if (onStructuredError != null) {
                    onStructuredError(VoiceSessionError(code = -1, message = msg, isTransientRecoverable = false))
                } else {
                    onError(msg)
                }
            }
        )
    }
    fun stop()
}

/**
 * Deterministic Bangla + Banglish + English voice command intent parser.
 * Works 100% offline with zero external API calls.
 */
object VoiceCommandParser {

    private const val MAX_INPUT_CHARS = 1500

    private val commandVerbHints = listOf(
        // Bangla
        "করো", "কর", "তৈরি", "দাও", "দিন", "বদলাও", "পরিবর্তন", "বানাও", "বানা", "খোলো", "খুলো",
        "যাও", "দেখাও", "চালু", "বন্ধ", "রাখো", "যোগ", "মুছো", "মুছে", "ডিলিট", "সেভ",
        "কপি", "বাড়াও", "কমাও", "শোনাও", "পড়ো", "সরাও", "নাও",
        "হাসাও", "কাঁদাও", "নাচাও", "দৌড়াও", "হাঁটাও", "বসাও",
        // Banglish
        "koro", "kor", "toiri", "dao", "din", "bodlao", "poriborton", "banao", "bana", "kholo", "khulo",
        "jao", "dekhao", "chalu", "bondho", "bondu", "rakho", "jog", "mucho", "muchho", "mucha",
        "kopy", "barao", "baraw", "komao", "komaw", "shonao", "poro", "sarao", "sorao", "lagao", "hasao", "kadao", "nachao",
        // English
        "change", "set", "make", "switch", "open", "show", "go", "apply", "turn",
        "give", "update", "use", "add", "create", "delete", "remove", "save",
        "duplicate", "copy", "move", "rename", "play", "read", "mute", "unmute",
        "increase", "decrease", "lower", "raise", "shorten", "expand", "toggle", "import", "export"
    )

    private val banglishMarkers = setOf(
        "koro", "toiri", "dao", "bodlao", "poriborton", "banao", "kholo", "khulo",
        "jao", "dekhao", "chalu", "bondho", "rakho", "jog", "mucho", "barao", "komao",
        "shonao", "poro", "sarao", "notun", "golpo", "drishyo", "drissho", "charitro",
        "shobdo", "brishti", "gram", "nodi", "ek", "dui", "tin", "char", "pach",
        "poshak", "kontho", "rong", "songlap"
    )

    private val leadingFillerRegex = Regex(
        "^(?:(?:আচ্ছা|ইয়ে|উম|হুম|শোনো|দয়া\\s+করে|একটু|ভাই|অ্যাঁ|um+|uh+|hmm+|ah+|ok(?:ay)?|hey|well|please|acha|accha|shono|ektu)[,\\s।.!…-]+)+",
        RegexOption.IGNORE_CASE
    )

    // Matches natural self-correction with OR without punctuation: "... সরি/মানে/i mean/na <new command>"
    private val selfCorrectionRegex = Regex(
        "(?:\\.\\.\\.|…|,|—|-|\\s)\\s*(?:সরি|না|নয়|na|no|sorry|i\\s+mean|মানে)\\s*[,।\\s]+(.{3,})$",
        RegexOption.IGNORE_CASE
    )
    private val stutterRepeatRegex = Regex("(^|\\s)(\\S{2,})(?:\\s+\\2)+(?=\\s|$)", RegexOption.IGNORE_CASE)

    private val negationRegex = Regex(
        "(?:^|\\s)(?:don't|dont|do\\s+not|never|not|na)(?:\\s|$|[।,!?])|" +
            "(?:^|\\s)no\\s+(?:delete|remove|clear|reset|overwrite|replace|mute|save|undo|redo|export|import|stop|change|open)\\b|" +
            "(?:^|\\s)skip\\s+(?:delete|remove|clear|reset|save|export|import|undo|redo)\\b|" +
            "(?:^|\\s)না(?:\\s|$|[।,!?])|" +
            "করো\\s*না|করবে\\s*না|করবেন\\s*না|দিও\\s*না|দাও\\s*না|মুছো\\s*না|মুছবেন\\s*না|কোরো\\s*না|" +
            "ডিলিট\\s*না|রিমুভ\\s*না|রিসেট\\s*না|ক্লিয়ার\\s*না|সেভ\\s*না|বন্ধ\\s*না|" +
            "koro\\s*na|korba\\s*na|korben\\s*na|dio\\s*na|dao\\s*na|remove\\s*na|clear\\s*na|reset\\s*na",
        RegexOption.IGNORE_CASE
    )

    // Reject conversational/question/future-tense remarks so casual speech never triggers actions!
    private val nonCommandConversationRegex = Regex(
        "কীভাবে|কিভাবে|how\\s+to|what\\s+is|why\\s+|কেন\\s+|শব্দটা|শব্দটি|নিয়ে\\s+কথা|কথা\\s+বলছি|" +
            "করব(?:\\s|$|[।,.!?])|করবো(?:\\s|$|[।,.!?])|ভাবছি|জানি(?:\\s|$|[।,.!?])|শিখছি|" +
            "mean\\s+by|talk(?:ing)?\\s+about|(?:^|\\s)(?:kal|কাল)(?=\\s|$|[।,.!?])",
        RegexOption.IGNORE_CASE
    )

    const val MIN_CONFIDENCE_NORMAL = 0.45f
    const val MIN_CONFIDENCE_DESTRUCTIVE = 0.65f
    const val AMBIGUITY_GAP_THRESHOLD = 0.14f
    const val LOW_RMS_NOISE_CEILING_DB = 0.5f

    private val bnWordNumbers = mapOf(
        "আধা" to 0.5f, "অর্ধেক" to 0.5f, "half" to 0.5f, "দেড়" to 1.5f,
        "এক" to 1f, "দুই" to 2f, "তিন" to 3f, "চার" to 4f, "পাঁচ" to 5f,
        "ছয়" to 6f, "সাত" to 7f, "আট" to 8f, "নয়" to 9f, "দশ" to 10f,
        "বারো" to 12f, "পনেরো" to 15f, "বিশ" to 20f, "ত্রিশ" to 30f, "পঁয়তাল্লিশ" to 45f,
        "ek" to 1f, "dui" to 2f, "tin" to 3f, "char" to 4f, "pach" to 5f,
        "chhoy" to 6f, "saat" to 7f, "aat" to 8f, "noy" to 9f,
        "dos" to 10f, "ponero" to 15f, "bish" to 20f, "trish" to 30f,
        "one" to 1f, "two" to 2f, "three" to 3f, "four" to 4f, "five" to 5f,
        "six" to 6f, "seven" to 7f, "eight" to 8f, "nine" to 9f,
        "ten" to 10f, "fifteen" to 15f, "twenty" to 20f, "thirty" to 30f
    )

    private val commandVerbRegex = Regex(
        commandVerbHints.joinToString("|") { hint ->
            val escaped = Regex.escape(hint)
            if (hint.all { it in 'a'..'z' }) "\\b$escaped\\b" else "(?:^|[\\s,।.!?;:\\-])$escaped(?=[\\s,।.!?;:\\-]|$)"
        },
        RegexOption.IGNORE_CASE
    )

    private fun hasCommandVerb(lower: String): Boolean =
        commandVerbRegex.containsMatchIn(lower) ||
            listOf("করো", "দাও", "দিন", "বদলাও", "বানাও", "খোলো", "খুলো", "যাও", "দেখাও", "চালু", "বন্ধ", "যোগ", "মুছো", "মুছে", "ডিলিট", "সেভ", "বাড়াও", "কমাও", "শোনাও", "সরাও", "হাসাও", "কাঁদাও", "নাচাও", "দৌড়াও", "হাঁটাও", "বসাও")
                .any { lower.contains(it) }

    private fun isNegatedCommand(lower: String): Boolean =
        negationRegex.containsMatchIn(lower)

    fun isDestructiveOrHeavy(command: VoiceCommand): Boolean = when (command) {
        is VoiceCommand.DeleteProject,
        is VoiceCommand.DeleteScene,
        is VoiceCommand.DeleteCharacter,
        is VoiceCommand.RegenerateStory,
        is VoiceCommand.RegenerateScene,
        is VoiceCommand.CreateStoryFromPrompt,
        is VoiceCommand.ContinueNextEpisode,
        is VoiceCommand.ImportProject,
        is VoiceCommand.ExportProject -> true
        else -> false
    }

    fun extractTarget(command: VoiceCommand): String = when (command) {
        is VoiceCommand.SelectScene -> "scene:${command.sceneNumber}"
        is VoiceCommand.RegenerateScene -> command.sceneNumber?.let { "scene:$it" } ?: "scene:current"
        is VoiceCommand.SetLanguage -> "lang:${command.language}"
        is VoiceCommand.SetStoryEnding -> "ending:${command.ending}"
        is VoiceCommand.OpenProject -> "project:${command.query.ifBlank { "list" }}"
        is VoiceCommand.RenameProject -> "project:${command.newName}"
        is VoiceCommand.Navigate -> "route:${command.route}"
        is VoiceCommand.PlayPlayback -> "playback:play"
        is VoiceCommand.PausePlayback -> "playback:pause"
        is VoiceCommand.StopPlayback -> "playback:stop"
        is VoiceCommand.SetVisualStyle -> "style:${command.visualStyle}"
        is VoiceCommand.AdjustVolume -> command.absolute?.let { "vol:${(it * 100).toInt()}%" } ?: "vol:${if ((command.delta ?: 0f) >= 0f) "+" else "-"}"
        is VoiceCommand.AdjustSpeed -> command.absolute?.let { "speed:$it" } ?: "speed:${if ((command.delta ?: 0f) >= 0f) "+" else "-"}"
        is VoiceCommand.ToggleMute -> "mute:${command.muted ?: "toggle"}"
        is VoiceCommand.SetCamera -> "cam:${command.angle ?: command.movement ?: "default"}"
        is VoiceCommand.SetWeather -> command.sceneNumber?.let { "scene:$it:mood:${command.moodId}" } ?: "mood:${command.moodId}"
        is VoiceCommand.SetLighting -> "light:${command.lighting}"
        is VoiceCommand.ChangeBackground -> "bg:${command.locationId ?: command.moodId ?: "next"}"
        is VoiceCommand.SetSfx -> "sfx:${command.sfxId}"
        is VoiceCommand.SetBgm -> "bgm:${command.bgmMood}"
        else -> ""
    }

    /** Normalizes precomposed Bangla nukta forms (য়/ড়/ঢ়) to decomposed forms matching Kotlin source literals. */
    fun canonicalizeBangla(s: String): String = s
        .replace("\u09DF", "\u09AF\u09BC")
        .replace("\u09DC", "\u09A1\u09BC")
        .replace("\u09DD", "\u09A2\u09BC")

    /** Strips leading filler words and resolves explicit mid-sentence self-correction ("... না, <new cmd>"). */
    fun normalizeTranscript(rawInput: String): String {
        val capped = canonicalizeBangla(rawInput.trim().take(MAX_INPUT_CHARS))
        val noLeadingFiller = capped.replace(leadingFillerRegex, "").trim()
        val working = noLeadingFiller.ifBlank { capped }
        val lowerWorking = working.lowercase(Locale.ROOT)
        // Never touch explicit dialogue/story bodies
        if (lowerWorking.startsWith("dialogue ") || lowerWorking.startsWith("add dialogue ") ||
            lowerWorking.startsWith("সংলাপ ") || lowerWorking.startsWith("edit story ") ||
            lowerWorking.startsWith("গল্প পরিবর্তন ")
        ) return working

        // Only treat "... সরি/মানে/i mean/না <replacement>" as self-correction when <replacement> is a genuine positive command!
        selfCorrectionRegex.find(working)?.let { m ->
            val corrected = m.groupValues[1].trim().replace(leadingFillerRegex, "").trim()
            if (corrected.length >= 3 && !isNegatedCommand(corrected.lowercase(Locale.ROOT))) {
                val dedup = stutterRepeatRegex.replace(corrected, "$1$2").trim()
                if (parse(dedup).isSuccess) return dedup
            }
        }
        return stutterRepeatRegex.replace(working, "$1$2").trim()
    }

    fun detectLanguage(text: String): String {
        val hasBangla = text.any { it in '\u0980'..'\u09FF' }
        val hasLatin = text.any { it in 'a'..'z' || it in 'A'..'Z' }
        if (hasBangla) return if (hasLatin) "Bangla+EN" else "Bangla"
        val tokens = text.lowercase(Locale.ROOT).split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        return if (tokens.any { it in banglishMarkers }) "Banglish" else "English"
    }

    fun requiresConfirmation(command: VoiceCommand): Boolean = when (command) {
        is VoiceCommand.RegenerateScene,
        is VoiceCommand.RegenerateStory,
        is VoiceCommand.CreateStoryFromPrompt,
        is VoiceCommand.ContinueNextEpisode,
        is VoiceCommand.DeleteProject,
        is VoiceCommand.DeleteScene,
        is VoiceCommand.DeleteCharacter -> true
        else -> false
    }

    /**
     * Full zero-trust evaluation of a SpeechRecognizer bundle:
     * 1. Rejects empty / low-RMS noise-only captures (when speechDetected == false)
     * 2. Normalizes fillers & explicit self-corrections (while preserving standalone negation!)
     * 3. Checks confidence threshold (stricter for destructive commands)
     * 4. Rejects cross-intent ambiguity (e.g. top-2 close matches mapping to "mute" vs "move")
     */
    fun evaluateRecognition(result: VoiceRecognitionResult): Pair<Result<VoiceCommand>, VoicePipelineTrace> {
        val raw = result.topTranscript
        val lang = detectLanguage(raw)
        if (raw.isBlank()) {
            val trace = VoicePipelineTrace(
                rawTranscript = raw,
                alternates = result.matches.drop(1),
                confidence = result.topConfidence,
                peakRmsDb = result.peakRmsDb,
                speechDetected = result.speechDetected,
                detectedLanguage = lang,
                safetyStatus = "REJECTED_EMPTY",
                outcomeMessage = "কোনো স্পষ্ট কথা শোনা যায়নি। আবার বলবেন?"
            )
            return Result.failure<VoiceCommand>(IllegalArgumentException(trace.outcomeMessage)) to trace
        }
        if (!result.speechDetected && result.peakRmsDb < LOW_RMS_NOISE_CEILING_DB) {
            val trace = VoicePipelineTrace(
                rawTranscript = raw,
                alternates = result.matches.drop(1),
                confidence = result.topConfidence,
                peakRmsDb = result.peakRmsDb,
                speechDetected = false,
                detectedLanguage = lang,
                safetyStatus = "REJECTED_NOISE_ONLY",
                outcomeMessage = "শুধু ব্যাকগ্রাউন্ড শব্দ শনাক্ত হয়েছে — কোনো কমান্ড চালানো হয়নি।"
            )
            return Result.failure<VoiceCommand>(IllegalArgumentException(trace.outcomeMessage)) to trace
        }

        val normalizedText = normalizeTranscript(raw)
        val primaryParsed = parse(normalizedText)
        val primaryCmd = primaryParsed.getOrNull()
        val conf = result.topConfidence

        if (primaryCmd == null) {
            val msg = primaryParsed.exceptionOrNull()?.message ?: "আমি ঠিক বুঝতে পারিনি। আবার বলবেন?"
            val trace = VoicePipelineTrace(
                rawTranscript = raw,
                alternates = result.matches.drop(1),
                confidence = conf,
                peakRmsDb = result.peakRmsDb,
                speechDetected = result.speechDetected,
                normalizedText = normalizedText,
                detectedLanguage = lang,
                parsedIntent = "UNKNOWN_OR_REJECTED",
                safetyStatus = "REJECTED_PARSER",
                outcomeMessage = msg
            )
            return primaryParsed to trace
        }

        // Confidence gate: stricter for destructive/heavy commands; never guess from uncertain audio!
        val minRequired = if (isDestructiveOrHeavy(primaryCmd)) MIN_CONFIDENCE_DESTRUCTIVE else MIN_CONFIDENCE_NORMAL
        if (conf != null && conf < minRequired) {
            val pct = (conf * 100f).toInt()
            val msg = "আমি ঠিক বুঝতে পারিনি (নিশ্চয়তা $pct%)। আবার স্পষ্টভাবে বলবেন?"
            val trace = VoicePipelineTrace(
                rawTranscript = raw,
                alternates = result.matches.drop(1),
                confidence = conf,
                peakRmsDb = result.peakRmsDb,
                speechDetected = result.speechDetected,
                normalizedText = normalizedText,
                detectedLanguage = lang,
                parsedIntent = primaryCmd::class.simpleName.orEmpty(),
                safetyStatus = "REJECTED_LOW_CONFIDENCE",
                outcomeMessage = msg
            )
            return Result.failure<VoiceCommand>(IllegalArgumentException(msg)) to trace
        }

        // Cross-intent ambiguity gate across top alternate hypotheses (mute↔move, scene↔screen, save↔safe, preview↔previous, export↔import)
        if (result.matches.size > 1) {
            val altRaw = result.matches[1].trim()
            val altConf = result.confidences?.getOrNull(1)?.takeIf { it.isFinite() && it >= 0f }
            val isClose = conf == null || altConf == null || (conf - altConf) <= AMBIGUITY_GAP_THRESHOLD
            if (isClose && altRaw.isNotBlank() && !altRaw.equals(raw, ignoreCase = true)) {
                val altCmd = parse(normalizeTranscript(altRaw)).getOrNull()
                val rawLower = raw.lowercase(Locale.ROOT)
                val altLower = altRaw.lowercase(Locale.ROOT)
                val isConfusableFoil = listOf(
                    "mute" to "move",
                    "move" to "mute",
                    "scene" to "screen",
                    "screen" to "scene",
                    "save" to "safe",
                    "safe" to "save",
                    "preview" to "previous",
                    "previous" to "preview",
                    "export" to "import",
                    "import" to "export"
                ).any { (a, b) ->
                    Regex("\\b$a\\b").containsMatchIn(rawLower) && Regex("\\b$b\\b").containsMatchIn(altLower)
                }
                if ((altCmd != null && altCmd::class != primaryCmd::class) || isConfusableFoil) {
                    val altLabel = altCmd?.let { it::class.simpleName } ?: "OTHER_WORD"
                    val msg = "কমান্ডটি অস্পষ্ট (\"$raw\" বনাম \"$altRaw\") — ভুল অ্যাকশন এড়াতে কিছু করা হয়নি। আবার বলবেন?"
                    val trace = VoicePipelineTrace(
                        rawTranscript = raw,
                        alternates = result.matches.drop(1),
                        confidence = conf,
                        peakRmsDb = result.peakRmsDb,
                        speechDetected = result.speechDetected,
                        normalizedText = normalizedText,
                        detectedLanguage = lang,
                        parsedIntent = "AMBIGUOUS(${primaryCmd::class.simpleName}/$altLabel)",
                        safetyStatus = "REJECTED_AMBIGUOUS",
                        outcomeMessage = msg,
                        sessionId = result.sessionId,
                        voiceState = VoiceSessionState.VALIDATING,
                        target = extractTarget(primaryCmd)
                    )
                    return Result.failure<VoiceCommand>(IllegalArgumentException(msg)) to trace
                }
            }
        }

        val trace = VoicePipelineTrace(
            rawTranscript = raw,
            alternates = result.matches.drop(1),
            confidence = conf,
            peakRmsDb = result.peakRmsDb,
            speechDetected = result.speechDetected,
            normalizedText = normalizedText,
            detectedLanguage = lang,
            parsedIntent = primaryCmd::class.simpleName.orEmpty(),
            safetyStatus = if (requiresConfirmation(primaryCmd)) "NEEDS_CONFIRMATION" else "APPROVED",
            sessionId = result.sessionId,
            voiceState = VoiceSessionState.VALIDATING,
            target = extractTarget(primaryCmd)
        )
        return primaryParsed to trace
    }

    fun parse(rawInput: String): Result<VoiceCommand> {
        val text = normalizeTranscript(rawInput)
        if (text.length < 3) {
            return Result.failure(IllegalArgumentException("কোনো স্পষ্ট কমান্ড পাওয়া যায়নি। আবার বলুন বা লিখুন।"))
        }
        val lower = text.lowercase(Locale.ROOT)
        val normalized = convertBanglaDigits(lower)
        val hasVerb = hasCommandVerb(lower)

        // 0. Negation safety gate — never execute destructive/mutating commands when negated
        // Also exclude "dialogue "/"edit story " where negation might be actual story content.
        val isDialogueOrStoryBody = lower.startsWith("dialogue ") || lower.startsWith("add dialogue ") ||
            lower.startsWith("সংলাপ ") || lower.startsWith("সংলাপ:") || lower.startsWith("songlap ") ||
            lower.startsWith("edit story ") || lower.startsWith("গল্প পরিবর্তন ")
        // Priority 0a: explicit dialogue prefix MUST NOT be hijacked by mute/volume/delete keywords inside the line!
        if (lower.startsWith("add dialogue ") || lower.startsWith("dialogue ") ||
            lower.startsWith("সংলাপ ") || lower.startsWith("সংলাপ:") || lower.startsWith("songlap ")
        ) {
            val body = extractAfterMarker(text, listOf("add dialogue", "dialogue", "সংলাপ যোগ", "সংলাপ লেখ", "সংলাপ লিখ", "সংলাপ", "songlap jog", "songlap"))
            if (body.isNotBlank()) return Result.success(VoiceCommand.AddDialogue(body.take(400)))
        }
        if (!isDialogueOrStoryBody && isNegatedCommand(lower)) {
            return Result.failure(
                IllegalArgumentException("নেতিবাচক নির্দেশ শনাক্ত হয়েছে (যেমন 'করো না'/'don't') — নিরাপত্তার কারণে কোনো পরিবর্তন করা হয়নি।")
            )
        }
        // Reject conversational questions, future-tense statements, and meta talk about command words
        if (!isDialogueOrStoryBody && (text.trimEnd().endsWith("?") || nonCommandConversationRegex.containsMatchIn(lower))) {
            return Result.failure(
                IllegalArgumentException("এটি সাধারণ কথা বা প্রশ্ন মনে হচ্ছে — নিরাপত্তার কারণে কোনো কমান্ড চালানো হয়নি।")
            )
        }

        // 1. Undo / Redo (require exact token or explicit command phrase to prevent casual speech hits)
        if (lower == "undo" || lower.contains("undo করো") || lower.contains("undo koro") || lower.contains("আনডু") ||
            lower.contains("আন্ডু") ||
            lower.contains("আগের অবস্থায় যাও") || lower.contains("আগের অবস্থায় ফিরে যাও") ||
            lower.contains("আগের অবস্থায় ফেরত") || lower == "পিছনে যাও"
        ) {
            return Result.success(VoiceCommand.Undo)
        }
        if (lower == "redo" || lower.contains("redo করো") || lower.contains("redo koro") || lower.contains("রিডু") || lower.contains("আবার প্রয়োগ করো")) {
            return Result.success(VoiceCommand.Redo)
        }

        // 2. Save command (explicit — handle "save as ..." distinctly so it doesn't silently overwrite)
        if (lower.startsWith("save as ") || lower.contains(" save as ")) {
            val targetName = extractAfterMarker(text, listOf("save as"))
            return if (targetName.isNotBlank()) {
                Result.success(VoiceCommand.RenameProject(targetName.take(60)))
            } else {
                Result.failure(IllegalArgumentException("'Save as' এর পরে প্রজেক্টের নতুন নাম বলুন।"))
            }
        }
        if (lower == "save" || lower == "সেভ" ||
            ((lower.contains("save") || lower.contains("সেভ") || lower.contains("সংরক্ষণ")) &&
                (lower.contains("project") || lower.contains("প্রজেক্ট") || hasVerb))
        ) {
            return Result.success(VoiceCommand.SaveProject)
        }

        // 3. Project management commands (check open/rename/duplicate/delete BEFORE new so "delete new project" never creates!)
        val mentionsProject = lower.contains("project") || lower.contains("প্রজেক্ট")
        if (mentionsProject) {
            when {
                lower.contains("import") || lower.contains("ইমপোর্ট") ->
                    return Result.success(VoiceCommand.ImportProject)
                lower.contains("export") || lower.contains("এক্সপোর্ট") ->
                    return Result.success(VoiceCommand.ExportProject)
                lower.startsWith("open project") || lower.startsWith("project open") || lower.startsWith("প্রজেক্ট খোল") || lower.startsWith("প্রজেক্ট খুল") -> {
                    val query = extractAfterMarker(text, listOf("open project", "project open", "open", "প্রজেক্ট খোলো", "প্রজেক্ট খুলো", "project kholo", "খোলো", "খুলো", "kholo"))
                    return Result.success(VoiceCommand.OpenProject(query.take(60)))
                }
                lower.contains("rename") || lower.contains("নাম বদল") || lower.contains("নাম পরিবর্তন") ||
                    lower.contains("নাম রাখো") || lower.contains("nam bodl") || lower.contains("nam poriborton") -> {
                    val newName = extractAfterMarker(text, listOf("rename to", "rename", "নাম বদলে", "নাম পরিবর্তন", "নাম রাখো", "nam bodlao", "nam poriborton", "নাম"))
                    return if (newName.isNotBlank()) {
                        Result.success(VoiceCommand.RenameProject(newName.take(60)))
                    } else {
                        Result.failure(IllegalArgumentException("প্রজেক্টের নতুন নাম বলুন। যেমন: 'Project rename আমার গল্প'।"))
                    }
                }
                lower.contains("duplicate") || lower.contains("copy") || lower.contains("kopy") ||
                    lower.contains("কপি") || lower.contains("ডুপ্লিকেট") ->
                    return Result.success(VoiceCommand.DuplicateProject)
                lower.contains("delete") || lower.contains("remove") || lower.contains("মুছ") ||
                    lower.contains("ডিলিট") || lower.contains("much") ->
                    return Result.success(VoiceCommand.DeleteProject)
                lower.contains("open") || lower.contains("খোল") || lower.contains("খুল") || lower.contains("kholo") -> {
                    val query = extractAfterMarker(text, listOf("open project", "project open", "open", "প্রজেক্ট খোলো", "প্রজেক্ট খুলো", "project kholo", "খোলো", "খুলো", "kholo"))
                    return Result.success(VoiceCommand.OpenProject(query.take(60)))
                }
                (lower.contains("new") || lower.contains("নতুন") || lower.contains("notun") ||
                    lower.contains("create") || lower.contains("বানা") || lower.contains("তৈরি") ||
                    lower.contains("banao") || lower.contains("toiri")) &&
                    !(lower.contains("গল্প") || lower.contains("story") || lower.contains("golpo") || lower.contains("কার্টুন") || lower.contains("cartoon")) ->
                    return Result.success(VoiceCommand.NewProject)
            }
        }

        // 3b. Series episode continuation ("গত episode-এর পরের গল্পটা বানাও", "পরের পর্ব", "next episode", etc.)
        val mentionsScene = lower.contains("scene") || lower.contains("দৃশ্য") || lower.contains("সিন") || lower.contains("drishyo") || lower.contains("drissho")
        val isEpisodeContinuation = listOf(
            "পরের পর্ব", "পরের গল্প", "গত episode", "আগের episode", "গত পর্ব", "আগের পর্ব",
            "পরবর্তী পর্ব", "পরের এপিসোড", "গত এপিসোড", "next episode", "continue series",
            "porer porbo", "porer golpo", "porer episode", "episode 2", "পর্ব ২", "পর্ব 2", "sequel"
        ).any { lower.contains(it) }
        if (isEpisodeContinuation && !mentionsScene) {
            return Result.success(VoiceCommand.ContinueNextEpisode(text))
        }

        // 4. Story commands (shorten / expand / edit / regenerate / create / language)
        val mentionsStory = lower.contains("গল্প") || lower.contains("story") || lower.contains("golpo") ||
            lower.contains("নাটক") || lower.contains("natok") || lower.contains("drama")
        val mentionsCreateVerb = lower.contains("বানা") || lower.contains("তৈরি") || lower.contains("banao") || lower.contains("make") || lower.contains("create")
        val mentionsCartoonWord = lower.contains("কার্টুন") || lower.contains("cartoon")
        if (mentionsStory && !mentionsScene) {
            val explicitShorten = lower.contains("সংক্ষিপ্ত") || lower.contains("shorten") || lower.contains("shorter") ||
                Regex("(?:গল্প(?:টা|টি)?|story|golpo)\\s*(?:ছোট|choto|chhoto)|(?:ছোট|choto|chhoto)\\s*(?:করে|করো|koro)").containsMatchIn(lower)
            val explicitExpand = lower.contains("expand") || lower.contains("longer") || lower.contains("বিস্তারিত") ||
                Regex("(?:গল্প(?:টা|টি)?|story|golpo)\\s*(?:বড়|boro)|(?:বড়|boro)\\s*(?:করে|করো|koro)").containsMatchIn(lower)
            when {
                explicitShorten && !mentionsCreateVerb ->
                    return Result.success(VoiceCommand.ShortenStory)
                explicitExpand && !mentionsCreateVerb ->
                    return Result.success(VoiceCommand.ExpandStory)
                lower.contains("regenerate") || lower.contains("আবার বানা") || lower.contains("নতুন করে বানা") || lower.contains("রিজেনারেট") ->
                    return Result.success(VoiceCommand.RegenerateStory)
                lower.contains("পরিবর্তন") || lower.contains("poriborton") || lower.contains("edit story") ||
                    lower.contains("গল্প লিখ") || lower.contains("গল্প আপডেট") -> {
                    val body = extractAfterMarker(text, listOf("edit story", "গল্প পরিবর্তন", "গল্প লিখো", "গল্প লেখ", "গল্প আপডেট", "golpo poriborton"))
                    if (body.isNotBlank()) return Result.success(VoiceCommand.EditStory(body.take(1200)))
                }
                mentionsCreateVerb -> {
                    val mins = extractMinutes(normalized) ?: 1f
                    return Result.success(VoiceCommand.CreateStoryFromPrompt(text, mins.coerceIn(0.5f, 8f)))
                }
            }
        }
        // Mixed-language cartoon creation ("একটা মজার বাংলা cartoon বানাও", "কার্টুন বানাও", "make a cartoon")
        if (mentionsCartoonWord && mentionsCreateVerb && !mentionsScene) {
            val mins = extractMinutes(normalized) ?: 1f
            return Result.success(VoiceCommand.CreateStoryFromPrompt(text, mins.coerceIn(0.5f, 8f)))
        }
        // 4b. Language switch ("এই গল্পটা English-এ করো", "গল্পটা বাংলায় করো", "Banglish-এ করো", "Hindi-তে করো")
        val mentionsLanguageTarget = lower.contains("english") || lower.contains("ইংরেজি") || lower.contains("ইংলিশ") ||
            lower.contains("banglish") || lower.contains("বাংলিশ") ||
            lower.contains("hindi") || lower.contains("হিন্দি") ||
            lower.contains("bangla") || lower.contains("bengali") || lower.contains("বাংলা")
        val hasLanguageCue = lower.contains("language") || lower.contains("ভাষা") ||
            lower.contains("english-এ") || lower.contains("english এ") || lower.contains("in english") ||
            lower.contains("banglish-এ") || lower.contains("banglish এ") || lower.contains("in banglish") ||
            lower.contains("hindi-তে") || lower.contains("hindi তে") || lower.contains("in hindi") || lower.contains("হিন্দিতে") ||
            lower.contains("বাংলায়") || lower.contains("বাংলা-এ") || lower.contains("বাংলা এ") || lower.contains("in bangla") ||
            lower.contains("in bengali") || (mentionsStory && mentionsLanguageTarget && hasVerb)
        if (hasLanguageCue && mentionsLanguageTarget && !mentionsCreateVerb) {
            val targetLang = when {
                lower.contains("english") || lower.contains("ইংরেজি") || lower.contains("ইংলিশ") -> "English"
                lower.contains("hindi") || lower.contains("হিন্দি") -> "Hindi"
                lower.contains("banglish") || lower.contains("বাংলিশ") -> "Banglish"
                else -> "Bangla"
            }
            return Result.success(VoiceCommand.SetLanguage(targetLang))
        }

        // 5. Scene commands (new / delete / duplicate / reorder / regenerate / modify / duration / transition)
        if (mentionsScene) {
            val sceneAttributeCueRegex = Regex("camera|ক্যামেরা|zoom|জুম|rain|বৃষ্টি|weather|আবহাওয়া|mood|background|ব্যাকগ্রাউন্ড|পটভূমি|caption|ক্যাপশন|light|আলো|emotion|ইমোশন|action|অ্যাকশন|sfx|bgm|music|মিউজিক|brishti|fog|কুয়াশা")
            val hasSceneAttrCue = sceneAttributeCueRegex.containsMatchIn(lower)
            when {
                lower.contains("regenerate") || lower.contains("আবার বানা") || lower.contains("নতুন করে বানা") || lower.contains("রিজেনারেট") -> {
                    val sceneNum = extractSceneNumber(normalized)
                    return Result.success(VoiceCommand.RegenerateScene(text, sceneNumber = sceneNum))
                }
                !hasSceneAttrCue && (
                    lower.contains("পরিবর্তন") || lower.contains("poriborton") ||
                        lower.contains("বদলাও") || lower.contains("বদলে") || lower.contains("bodlao") ||
                        Regex("\\b(?:change|edit|modify|update|replace)\\b").containsMatchIn(lower)
                    ) -> {
                    val sceneNum = extractSceneNumber(normalized)
                    return Result.success(VoiceCommand.RegenerateScene(text, sceneNumber = sceneNum))
                }
                lower.contains("duplicate") || lower.contains("copy") || lower.contains("kopy") ||
                    lower.contains("কপি") || lower.contains("ডুপ্লিকেট") ->
                    return Result.success(VoiceCommand.DuplicateScene)
                lower.contains("delete") || lower.contains("remove") || lower.contains("মুছ") ||
                    lower.contains("ডিলিট") || lower.contains("much") ->
                    return Result.success(VoiceCommand.DeleteScene)
                lower.contains("new") || lower.contains("add") || lower.contains("নতুন") || lower.contains("notun") ||
                    lower.contains("যোগ") || lower.contains("jog") || lower.contains("তৈরি") || lower.contains("banao") ->
                    return Result.success(VoiceCommand.AddScene)
                lower.contains("move left") || lower.contains("move scene left") || lower.contains("bame sarao") || lower.contains("বামে সরা") ||
                    lower.contains("আগে নাও") || lower.contains("পিছনে নাও") ||
                    lower.contains("আগের দৃশ্য") || lower.contains("previous scene") ->
                    return Result.success(VoiceCommand.MoveScene(-1))
                lower.contains("move right") || lower.contains("move scene right") || lower.contains("dane sarao") || lower.contains("ডানে সরা") ||
                    lower.contains("পরে নাও") || lower.contains("সামনে নাও") ||
                    lower.contains("পরের দৃশ্য") || lower.contains("next scene") ->
                    return Result.success(VoiceCommand.MoveScene(1))
                lower.contains("transition") || lower.contains("ট্রানজিশন") -> {
                    val tr = parseTransition(lower)
                    return Result.success(VoiceCommand.SetTransition(tr))
                }
                lower.contains("ছোট") || lower.contains("সংক্ষিপ্ত") || lower.contains("shorten") ||
                    lower.contains("shorter") || lower.contains("choto") || lower.contains("chhoto") -> {
                    val sceneNum = Regex("\\b(\\d{1,3})\\b").find(normalized)?.groupValues?.get(1)?.toIntOrNull()
                        ?: parseWordNumber(normalized)?.toInt()
                    return Result.success(VoiceCommand.ShortenScene(sceneNumber = sceneNum, scale = 0.65f))
                }
                else -> {
                    // Only treat number as duration when an explicit time unit or duration keyword is present!
                    val hasDurationCue = lower.contains("second") || lower.contains("sec") ||
                        lower.contains("সেকেন্ড") || lower.contains("মিনিট") || lower.contains("minute") ||
                        lower.contains("min") || lower.contains("duration") || lower.contains("দৈর্ঘ্য")
                    if (hasDurationCue) {
                        val sec = extractSeconds(normalized, preferLastUnitless = true)
                        if (sec != null && sec >= 1.5f) {
                            return Result.success(VoiceCommand.SetSceneDuration(sec.coerceIn(1.5f, 60f)))
                        }
                    } else {
                        // SelectScene ("সিন দুই দেখাও", "scene dui dekhao", "show scene two", "open scene 2")
                        val hasSelectVerb = Regex("দেখাও|দেখান|dekhao|show|open|select|go\\s+to|খোলো|খুলো|kholo|khulo|যাও|jao|সিলেক্ট|নির্বাচন")
                            .containsMatchIn(lower)
                        val hasAttributeCue = Regex("close|camera|ক্যামেরা|zoom|জুম|rain|বৃষ্টি|weather|আবহাওয়া|mood|background|ব্যাকগ্রাউন্ড|পটভূমি|caption|ক্যাপশন|light|আলো|emotion|ইমোশন|action|অ্যাকশন|sfx|bgm|music|মিউজিক")
                            .containsMatchIn(lower)
                        if (hasSelectVerb && !hasAttributeCue) {
                            val sceneNum = Regex("\\b(\\d{1,3})\\b").find(normalized)?.groupValues?.get(1)?.toIntOrNull()
                                ?: parseWordNumber(normalized)?.toInt()
                            if (sceneNum != null && sceneNum >= 1) {
                                return Result.success(VoiceCommand.SelectScene(sceneNum))
                            }
                        }
                    }
                }
            }
        }
        if ((lower.contains("regenerate") || lower.contains("রিজেনারেট")) && lower.contains("এই")) {
            return Result.success(VoiceCommand.RegenerateScene(text))
        }
        if ((hasVerb || lower.startsWith("transition") || lower.startsWith("ট্রানজিশন")) && (lower.contains("transition") || lower.contains("ট্রানজিশন"))) {
            return Result.success(VoiceCommand.SetTransition(parseTransition(lower)))
        }

        // 6. Character commands (create / rename / delete / voice / appearance)
        val mentionsChar = lower.contains("character") || lower.contains("চরিত্র") || lower.contains("charitro") || lower.contains("choritro")
        if (mentionsChar) {
            val isExplicitNamedCreation = (lower.contains("named ") || lower.contains("নামে")) &&
                (lower.contains("create") || lower.contains("new") || lower.contains("add") || lower.contains("নতুন") || lower.contains("যোগ") || lower.contains("বানা") || lower.contains("তৈরি"))
            when {
                isExplicitNamedCreation -> {
                    val name = extractCharacterName(text)
                    return Result.success(VoiceCommand.CreateCharacter(name.take(40)))
                }
                lower.contains("একই") || lower.contains("same") || lower.contains("consistent") || lower.contains("lock") || lower.contains("লক") -> {
                    return Result.success(VoiceCommand.LockCharacterConsistency(true))
                }
                lower.contains("voice") || lower.contains("ভয়েস") || lower.contains("কণ্ঠ") || lower.contains("kontho") -> {
                    return Result.success(parseVoiceChange(lower))
                }
                lower.contains("delete") || lower.contains("remove") || lower.contains("মুছ") || lower.contains("ডিলিট") || lower.contains("much") ->
                    return Result.success(VoiceCommand.DeleteCharacter)
                lower.contains("rename") || lower.contains("নাম বদল") || lower.contains("নাম পরিবর্তন") || lower.contains("nam bodl") -> {
                    val newName = extractAfterMarker(text, listOf("rename to", "rename", "নাম বদলে", "নাম পরিবর্তন", "নাম রাখো", "nam bodlao"))
                    return if (newName.isNotBlank()) {
                        Result.success(VoiceCommand.RenameCharacter(newName.take(40)))
                    } else {
                        Result.failure(IllegalArgumentException("চরিত্রের নতুন নাম বলুন।"))
                    }
                }
                lower.contains("create") || lower.contains("new") || lower.contains("add") ||
                    lower.contains("নতুন") || lower.contains("notun") || lower.contains("যোগ") ||
                    lower.contains("jog") || lower.contains("বানা") || lower.contains("banao") || lower.contains("তৈরি") -> {
                    val name = extractCharacterName(text)
                    return Result.success(VoiceCommand.CreateCharacter(name.take(40)))
                }
                lower.contains("outfit") || lower.contains("পোশাক") || lower.contains("poshak") || lower.contains("জামা") ||
                    lower.contains("hair") || lower.contains("চুল") || lower.contains("রং") || lower.contains("color") || lower.contains("rong") -> {
                    val outfit = when {
                        lower.contains("saree") || lower.contains("শাড়ি") -> "saree"
                        lower.contains("lungi") || lower.contains("লুঙ্গি") -> "lungi"
                        lower.contains("panjabi") || lower.contains("পাঞ্জাবি") -> "panjabi"
                        lower.contains("burqa") || lower.contains("বোরকা") -> "burqa"
                        lower.contains("frock") || lower.contains("ফ্রক") -> "frock"
                        lower.contains("suit") || lower.contains("সুট") -> "suit"
                        lower.contains("casual") || lower.contains("সাধারণ") -> "casual"
                        else -> null
                    }
                    val hair = when {
                        lower.contains("long") || lower.contains("লম্বা") -> "long"
                        lower.contains("curly") || lower.contains("কোঁকড়া") -> "curly"
                        lower.contains("cap") || lower.contains("টুপি") -> "cap"
                        lower.contains("hijab") || lower.contains("হিজাব") -> "hijab"
                        lower.contains("bald") || lower.contains("টাক") -> "bald"
                        lower.contains("bun") || lower.contains("খোঁপা") -> "bun"
                        lower.contains("short") || lower.contains("ছোট চুল") -> "short"
                        else -> null
                    }
                    val color = when {
                        lower.contains("red") || lower.contains("লাল") || lower.contains("lal") -> "#C0392B"
                        lower.contains("blue") || lower.contains("নীল") || lower.contains("nil") -> "#2F7ED8"
                        lower.contains("green") || lower.contains("সবুজ") || lower.contains("sobuj") -> "#2E9B5F"
                        lower.contains("yellow") || lower.contains("হলুদ") || lower.contains("holud") -> "#F1C40F"
                        lower.contains("purple") || lower.contains("বেগুনি") -> "#8E44AD"
                        lower.contains("white") || lower.contains("সাদা") || lower.contains("sada") -> "#FFFFFF"
                        lower.contains("black") || lower.contains("কালো") || lower.contains("kalo") -> "#2C3E50"
                        else -> null
                    }
                    if (outfit != null || hair != null || color != null) {
                        return Result.success(VoiceCommand.ChangeCharacterAppearance(outfit, hair, color))
                    }
                }
            }
        }

        // 7. Audio: Unmute / Mute / Volume / BGM / SFX / TTS read aloud / Dialogue
        // Unmute MUST be checked with contiguous phrases BEFORE mute so "mute video and turn off caption" never inverts!
        val unmutePhraseRegex = Regex("\\bunmute\\b|\\bmute\\s+(?:off|bondho|kholo|বন্ধ|খোলো|খোল)|মিউট\\s*(?:বন্ধ|খোলো|খোল)|shobdo\\s+chalu|শব্দ\\s*চালু")
        val muteWordRegex = Regex("\\bmute\\b|মিউট|শব্দ\\s*বন্ধ|shobdo\\s+bondho")
        if (unmutePhraseRegex.containsMatchIn(lower)) {
            return Result.success(VoiceCommand.ToggleMute(false))
        }
        if (muteWordRegex.containsMatchIn(lower)) {
            return Result.success(VoiceCommand.ToggleMute(true))
        }
        // Check SFX BEFORE Volume so "সাউন্ড এফেক্ট বুম দাও" is never hijacked by lower.contains("সাউন্ড")!
        if (lower.contains("sfx") || lower.contains("sound effect") || lower.contains("সাউন্ড এফেক্ট") || lower.contains("এফেক্ট")) {
            val sfxAliases = mapOf(
                "বুম" to "boom", "ধুম" to "boom", "ধামাকা" to "boom", "বোমা" to "explosion",
                "বিস্ফোরণ" to "explosion", "হুশ" to "whoosh", "পপ" to "pop", "ডিং" to "ding",
                "হর্ন" to "horn", "জ্যাপ" to "zap", "ঘণ্টা" to "chime", "বেল" to "bell",
                "বয়ং" to "boing", "হাততালি" to "clap", "তালি" to "clap", "দরজা" to "door",
                "গর্জন" to "creature_roar", "দানব" to "creature_roar", "roar" to "creature_roar",
                "creature" to "creature_roar", "এনার্জি" to "energy_vfx", "energy" to "energy_vfx",
                "বিম" to "energy_vfx", "beam" to "energy_vfx", "vfx" to "energy_vfx",
                "বজ্র" to "thunder", "বজ্রপাত" to "thunder", "thunder" to "thunder"
            )
            val sfx = sfxAliases.entries.firstOrNull { lower.contains(it.key) }?.value
                ?: Catalogs.sfxList.firstOrNull {
                    it.id != "none" && (
                        lower.contains(it.id.lowercase(Locale.ROOT)) ||
                            lower.contains(it.labelBn.lowercase(Locale.ROOT)) ||
                            lower.contains(it.labelEn.lowercase(Locale.ROOT))
                        )
                }?.id
            return if (sfx != null) {
                Result.success(VoiceCommand.SetSfx(sfx))
            } else {
                Result.failure(IllegalArgumentException("অজানা SFX। উপলব্ধ সাউন্ড এফেক্টের নাম বলুন।"))
            }
        }
        if (lower.contains("volume") || lower.contains("ভলিউম") || lower.contains("সাউন্ড")) {
            val negNum = Regex("-\\s*(\\d{1,3})").find(normalized)
            val num = Regex("(\\d{1,3})").find(normalized)?.groupValues?.get(1)?.toFloatOrNull()
            return when {
                lower.contains("up") || lower.contains("increase") || lower.contains("raise") || lower.contains("বাড়া") ||
                    lower.contains("বেশি") || lower.contains("barao") || lower.contains("beshi") ->
                    Result.success(VoiceCommand.AdjustVolume(delta = 0.2f))
                lower.contains("down") || lower.contains("decrease") || lower.contains("lower") || lower.contains("কমা") ||
                    lower.contains("কম") || lower.contains("komao") || lower.contains("kom") ->
                    Result.success(VoiceCommand.AdjustVolume(delta = -0.2f))
                negNum != null ->
                    Result.failure(IllegalArgumentException("ভলিউম ঋণাত্মক হতে পারে না (০ থেকে ১০০ এর মধ্যে বলুন)।"))
                num != null ->
                    Result.success(VoiceCommand.AdjustVolume(absolute = (num / 100f).coerceIn(0f, 1f)))
                else ->
                    Result.failure(IllegalArgumentException("ভলিউম কত শতাংশ বা বাড়াতে/কমাতে চান বলুন।"))
            }
        }
        if (lower.contains("bgm") || lower.contains("music") || lower.contains("মিউজিক") || lower.contains("গান")) {
            val bgm = when {
                lower.contains("off") || lower.contains("none") || lower.contains("বন্ধ") || lower.contains("bondho") || lower.contains("নেই") -> "none"
                lower.contains("calm") || lower.contains("শান্ত") || lower.contains("shanto") -> "calm"
                lower.contains("happy") || lower.contains("fun") || lower.contains("মজার") || lower.contains("খুশি") || lower.contains("আনন্দ") || lower.contains("mojar") -> "fun"
                lower.contains("sad") || lower.contains("দুঃখ") || lower.contains("dukkho") -> "sad"
                lower.contains("folk") || lower.contains("লোক") || lower.contains("গ্রাম") || lower.contains("gram") -> "folk"
                lower.contains("thrill") || lower.contains("রহস্য") || lower.contains("অ্যাকশন") -> "thrill"
                else -> null
            }
            val atEnd = lower.contains("শেষে") || lower.contains("last scene") || lower.contains("ending") || lower.contains("at the end")
            return if (bgm != null) {
                Result.success(VoiceCommand.SetBgm(bgm, targetLastScene = atEnd))
            } else {
                Result.failure(IllegalArgumentException("অজানা BGM মুড। উপলব্ধ: calm, fun, sad, folk, thrill, none।"))
            }
        }
        // Check TTS preview BEFORE ChangeCharacterVoice so "voice preview" never collides!
        if (lower.contains("tts") || lower.contains("read aloud") || lower.contains("read story") ||
            lower.contains("voice preview") || lower.contains("preview voice") ||
            lower.contains("শোনাও") || lower.contains("পড়ে শোনা") || lower.contains("shonao")
        ) {
            return Result.success(VoiceCommand.PreviewTts)
        }
        if ((lower.contains("dialogue") || lower.contains("সংলাপ") || lower.contains("songlap")) &&
            (lower.contains("natural") || lower.contains("স্বাভাবিক") || lower.contains("polish") || lower.contains("improve") || lower.contains("সুন্দর"))
        ) {
            return Result.success(VoiceCommand.PolishDialogues)
        }
        if (lower.contains("dialogue") || lower.contains("সংলাপ") || lower.contains("songlap")) {
            val body = extractAfterMarker(text, listOf("add dialogue", "dialogue", "সংলাপ যোগ", "সংলাপ লেখ", "সংলাপ লিখ", "সংলাপ", "songlap jog", "songlap"))
            if (body.isNotBlank()) return Result.success(VoiceCommand.AddDialogue(body.take(400)))
        }

        // 8. Visual: Caption / Props / Stickers / Weather
        if (lower.contains("caption") || lower.contains("subtitle") || lower.contains("ক্যাপশন") || lower.contains("সাবটাইটেল")) {
            val enabled = when {
                lower.contains("off") || lower.contains("hide") || lower.contains("বন্ধ") || lower.contains("bondho") || lower.contains("লুকাও") -> false
                lower.contains("on") || lower.contains("show") || lower.contains("চালু") || lower.contains("chalu") || lower.contains("দেখাও") || lower.contains("dekhao") -> true
                else -> null
            }
            return Result.success(VoiceCommand.ToggleCaption(enabled))
        }
        if ((hasVerb || lower.startsWith("add ")) && (lower.contains("prop") || lower.contains("প্রপস") || lower.contains("বস্তু"))) {
            val prop = Catalogs.props.firstOrNull {
                lower.contains(it.id.lowercase(Locale.ROOT)) ||
                    lower.contains(it.labelBn.lowercase(Locale.ROOT)) ||
                    lower.contains(it.labelEn.lowercase(Locale.ROOT))
            }?.id
            if (prop != null) return Result.success(VoiceCommand.AddProp(prop))
        }
        if (hasVerb && (lower.contains("sticker") || lower.contains("স্টিকার"))) {
            val emoji = Catalogs.stickerChoices.firstOrNull { text.contains(it) } ?: when {
                lower.contains("star") || lower.contains("তারা") -> "⭐"
                lower.contains("heart") || lower.contains("ভালোবাসা") -> "❤️"
                lower.contains("laugh") || lower.contains("হাসি") -> "😂"
                lower.contains("fire") || lower.contains("আগুন") -> "🔥"
                else -> Catalogs.stickerChoices.firstOrNull() ?: "⭐"
            }
            return Result.success(VoiceCommand.AddSticker(emoji))
        }
        // Stop rain / clear weather ("bristi bondho koro", "বৃষ্টি বন্ধ করো", "stop rain")
        val hasRainWord = lower.contains("বৃষ্টি") || lower.contains("rain") || lower.contains("brishti") || lower.contains("bristi")
        val hasStopWeatherVerb = lower.contains("bondho") || lower.contains("বন্ধ") || lower.contains("stop") || lower.contains("off") || lower.contains("থেমে") || lower.contains("সরাও") || lower.contains("remove")
        if (hasRainWord && hasStopWeatherVerb) {
            val targetSceneNum = if (mentionsScene) extractSceneNumber(normalized) else null
            return Result.success(VoiceCommand.SetWeather("morning", sceneNumber = targetSceneNum))
        }
        val hasMoodWord = matchMoodId(lower) != null
        val cleanMoodCandidate = lower.trim(' ', '.', '!', '।', ',', '?', ';', ':')
        val isExactStandaloneMood = cleanMoodCandidate in setOf(
            "morning", "dawn", "noon", "evening", "sunset", "night", "rain", "fog", "snow",
            "সকাল", "ভোর", "দুপুর", "বিকেল", "সূর্যাস্ত", "রাত", "বৃষ্টি", "কুয়াশা", "তুষারপাত",
            "sokal", "rat", "sondha", "bristi", "brishti", "kuasha"
        )
        if ((hasVerb || isExactStandaloneMood) && (hasRainWord || lower.contains("weather") || lower.contains("আবহাওয়া") || lower.contains("mood") || lower.contains("মুড") || lower.contains("কুয়াশা") || lower.contains("fog") || hasMoodWord)) {
            val mood = matchMoodId(lower)
            val targetSceneNum = if (mentionsScene) extractSceneNumber(normalized) else null
            return if (mood != null) {
                Result.success(VoiceCommand.SetWeather(mood, sceneNumber = targetSceneNum))
            } else {
                Result.failure(IllegalArgumentException("অজানা আবহাওয়া। উপলব্ধ: morning, noon, evening, night, rain, fog।"))
            }
        }
        // Speed controls ("speed baraw", "speed komaw", "slow motion koro", "দ্রুত করো", "ধীরে করো")
        if (lower.contains("speed") || lower.contains("স্পিড") || lower.contains("গতি") || lower.contains("slow motion") || lower.contains("স্লো মোশন")) {
            return when {
                lower.contains("slow motion") || lower.contains("স্লো মোশন") ->
                    Result.success(VoiceCommand.AdjustSpeed(absolute = 0.65f))
                lower.contains("barao") || lower.contains("baraw") || lower.contains("বাড়া") || lower.contains("বেশি") || lower.contains("fast") || lower.contains("up") || lower.contains("increase") ->
                    Result.success(VoiceCommand.AdjustSpeed(delta = 0.2f))
                lower.contains("komao") || lower.contains("komaw") || lower.contains("কমা") || lower.contains("কম") || lower.contains("slow") || lower.contains("down") || lower.contains("decrease") ->
                    Result.success(VoiceCommand.AdjustSpeed(delta = -0.2f))
                else -> Result.failure(IllegalArgumentException("গতি বাড়াতে বা কমাতে বলুন। যেমন: 'speed baraw' বা 'slow motion koro'।"))
            }
        }

        // 9. Video duration vs Scene duration ("Video 30 seconds করো" vs "set duration 8 seconds" — never shrink whole video accidentally!)
        val mentionsVideoScope = lower.contains("video") || lower.contains("ভিডিও") || lower.contains("পুরো") || lower.contains("total") || lower.contains("full")
        if (mentionsVideoScope || lower.contains("duration") || lower.contains("দৈর্ঘ্য") ||
            lower.contains("second") || lower.contains("সেকেন্ড") || lower.contains("মিনিট") || lower.contains("minute")
        ) {
            val sec = extractSeconds(normalized)
            if (sec != null && sec >= 1.5f) {
                return if (!mentionsVideoScope && (lower.contains("duration") || lower.contains("দৈর্ঘ্য")) && sec <= 60f) {
                    Result.success(VoiceCommand.SetSceneDuration(sec.coerceIn(1.5f, 60f)))
                } else if (mentionsVideoScope || lower.contains("মিনিট") || lower.contains("minute") || sec >= 20f) {
                    Result.success(VoiceCommand.SetVideoDuration(sec.coerceIn(2f, 600f)))
                } else {
                    Result.success(VoiceCommand.SetSceneDuration(sec.coerceIn(1.5f, 60f)))
                }
            }
        }

        // 10. Character voice change (guard "ভয়েস বন্ধ করো" / "voice stop" -> StopPlayback instead of mutating voice!)
        if (lower.contains("voice") || lower.contains("ভয়েস") || lower.contains("কণ্ঠ") || lower.contains("গলা")) {
            val isStopVoice = lower.contains("বন্ধ") || lower.contains("bondho") || lower.contains("stop") || lower.contains("থামা") || lower.contains("thama")
            if (isStopVoice) {
                return Result.success(VoiceCommand.StopPlayback)
            }
            return Result.success(parseVoiceChange(lower))
        }

        // 11. Camera commands (guard against "screenshot" / "snapshot" / troubleshooting phrases)
        val isTroubleshooting = lower.contains("troubleshoot") || lower.contains("issue") ||
            lower.contains("problem") || lower.contains("error") || lower.contains("bug") || lower.contains("report")
        val hasShotWord = Regex("\\bshot\\b").containsMatchIn(lower) || lower.contains("শট")
        if (!isTroubleshooting && (lower.contains("camera") || lower.contains("ক্যামেরা") || hasShotWord ||
            lower.contains("close-up") || lower.contains("closeup") || lower.contains("close up") || lower.contains("ক্লোজ") ||
            lower.contains("dolly in") || lower.contains("dolly out") || lower.contains("ডলি ইন") || lower.contains("ডলি আউট") ||
            lower.contains("zoom") || lower.contains("জুম") || lower.contains("tracking") || lower.contains("ট্র্যাকিং"))
        ) {
            val angle = when {
                lower.contains("extreme") || lower.contains("এক্সট্রিম") -> "extreme_closeup"
                lower.contains("close-up") || lower.contains("closeup") || lower.contains("close up") || lower.contains("ক্লোজ") -> "closeup"
                lower.contains("establishing") || lower.contains("এস্টাবলিশিং") -> "establishing"
                lower.contains("front track") || lower.contains("front_track") -> "front_track"
                lower.contains("rear track") || lower.contains("rear_track") -> "rear_track"
                lower.contains("side track") || lower.contains("side_track") -> "side_track"
                lower.contains("action") || lower.contains("অ্যাকশন") -> "action"
                lower.contains("medium") || lower.contains("মিডিয়াম") -> "medium"
                lower.contains("wide") || lower.contains("ওয়াইড") -> "wide"
                else -> null
            }
            val move = when {
                lower.contains("dolly in") || lower.contains("ডলি ইন") -> "dolly_in"
                lower.contains("dolly out") || lower.contains("ডলি আউট") -> "dolly_out"
                lower.contains("zoom in") || lower.contains("জুম ইন") -> "zoom_in"
                lower.contains("zoom out") || lower.contains("জুম আউট") -> "zoom_out"
                lower.contains("tracking") || lower.contains("ট্র্যাকিং") -> "tracking"
                lower.contains("follow") || lower.contains("ফলো") -> "follow"
                lower.contains("orbit") || lower.contains("অরবিট") -> "orbit"
                lower.contains("pan left") || lower.contains("বামে প্যান") -> "pan_left"
                lower.contains("pan right") || lower.contains("ডানে প্যান") -> "pan_right"
                lower.contains("tilt up") -> "tilt_up"
                lower.contains("tilt down") -> "tilt_down"
                angle == "closeup" || angle == "extreme_closeup" -> "dolly_in"
                else -> null
            }
            return Result.success(VoiceCommand.SetCamera(angle = angle ?: if (move == null) "closeup" else null, movement = move))
        }

        // 11b. Story ending commands BEFORE emotion block so "শেষে happy ending দাও" never misparses as SetEmotion!
        val hasEndingPhrase = lower.contains("ending") || lower.contains("এন্ডিং") || lower.contains("সমাপ্তি") ||
            lower.startsWith("শেষে") || lower.contains("শেষটা") || lower.contains("at the end") || lower.contains("in the end")
        if (hasEndingPhrase) {
            if (lower.contains("কেক") || lower.contains("cake") || lower.contains("কাট") || lower.contains("celebrate")) {
                return Result.success(VoiceCommand.AddEndingAction(text.take(300)))
            }
            val endingType = when {
                lower.contains("happy") || lower.contains("হ্যাপি") || lower.contains("সুখের") || lower.contains("আনন্দের") -> "happy"
                lower.contains("sad") || lower.contains("দুঃখের") || lower.contains("দুঃখ") || lower.contains("emotional") -> "sad"
                lower.contains("surprise") || lower.contains("অবাক") || lower.contains("twist") || lower.contains("টুইস্ট") -> "surprise"
                lower.contains("funny") || lower.contains("মজার") || lower.contains("comedy") -> "funny"
                lower.contains("moral") || lower.contains("শিক্ষামূলক") || lower.contains("শিক্ষা") -> "moral"
                lower.contains("cliffhanger") || lower.contains("রহস্য") -> "cliffhanger"
                else -> null
            }
            if (endingType != null) {
                return Result.success(VoiceCommand.SetStoryEnding(ending = endingType, note = text.take(240)))
            }
        }

        // 12. Emotion (all 14 emotions; reject unknown emotion instead of silently defaulting to "happy"!)
        val hasEmotionNoun = lower.contains("emotion") || lower.contains("ইমোশন") || lower.contains("আবেগ")
        val hasExplicitEmotionWord = lower.contains("whisper") || lower.contains("ফিসফিস") ||
            lower.contains("shouting") || lower.contains("shout") || lower.contains("চিৎকার") ||
            lower.contains("crying") || lower.contains("কান্না") ||
            lower.contains("laughing") || lower.contains("হাসিরত") ||
            lower.contains("nervous") || lower.contains("নার্ভাস") ||
            lower.contains("fear") || lower.contains("scared") || lower.contains("ভয়") || lower.contains("ভীত") ||
            lower.contains("emotional") || lower.contains("আবেগঘন") ||
            lower.contains("serious") || lower.contains("গম্ভীর") ||
            lower.contains("excited") || lower.contains("উচ্ছ্বসিত") ||
            lower.contains("funny") || lower.contains("মজার") || lower.contains("mojar") || lower.contains("হাসি") ||
            lower.contains("sad") || lower.contains("দুঃখ") || lower.contains("dukkho") ||
            lower.contains("angry") || lower.contains("রাগ") ||
            lower.contains("happy") || lower.contains("খুশি") || lower.contains("khushi") ||
            lower.contains("surprise") || lower.contains("অবাক") ||
            lower.contains("normal") || lower.contains("স্বাভাবিক") ||
            lower.contains("calm") || lower.contains("শান্ত")
        if (hasEmotionNoun || (hasVerb && hasExplicitEmotionWord)) {
            val emotion = when {
                lower.contains("whisper") || lower.contains("ফিসফিস") || lower.contains("quiet") -> "whisper"
                lower.contains("shouting") || lower.contains("shout") || lower.contains("scream") || lower.contains("চিৎকার") -> "shouting"
                lower.contains("crying") || lower.contains("কান্না") -> "crying"
                lower.contains("laughing") || lower.contains("হাসিরত") || lower.contains("হাসি") -> "laughing"
                lower.contains("nervous") || lower.contains("নার্ভাস") -> "nervous"
                lower.contains("funny") || lower.contains("মজার") || lower.contains("mojar") || lower.contains("কমেডি") -> "funny"
                lower.contains("sad") || lower.contains("দুঃখ") || lower.contains("dukkho") -> "sad"
                lower.contains("angry") || lower.contains("রাগ") -> "angry"
                lower.contains("surprise") || lower.contains("অবাক") -> "surprise"
                lower.contains("fear") || lower.contains("scared") || lower.contains("frightened") || lower.contains("ভয়") || lower.contains("ভীত") -> "fear"
                lower.contains("excited") || lower.contains("উচ্ছ্বসিত") -> "excited"
                lower.contains("emotional") || lower.contains("আবেগঘন") -> "emotional"
                lower.contains("calm") || lower.contains("শান্ত") -> "calm"
                lower.contains("serious") || lower.contains("গম্ভীর") -> "serious"
                lower.contains("normal") || lower.contains("স্বাভাবিক") || lower.contains("neutral") -> "neutral"
                lower.contains("happy") || lower.contains("খুশি") || lower.contains("khushi") -> "happy"
                else -> return Result.failure(
                    IllegalArgumentException("অজানা ইমোশন। উপলব্ধ: happy, sad, angry, fear, surprise, excited, nervous, serious, emotional, whisper, shouting, crying, laughing, normal।")
                )
            }
            return Result.success(VoiceCommand.SetEmotion(emotion))
        }

        // 13. Lighting (requires explicit command verb so casual remarks about light don't trigger)
        if (hasVerb && (lower.contains("light") || lower.contains("আলো") || lower.contains("alo ") || lower.contains("সোনালি") || lower.contains("golden") || lower.contains("dramatic") || lower.contains("নাটকীয়") || lower.contains("cinematic") || lower.contains("সিনেমাটিক"))) {
            val lighting = when {
                lower.contains("cinematic") || lower.contains("সিনেমাটিক") || lower.contains("dramatic") || lower.contains("নাটকীয়") -> "dramatic"
                lower.contains("golden") || lower.contains("সোনালি") || lower.contains("sunset") -> "golden"
                lower.contains("night") || lower.contains("রাত") || lower.contains("rat") -> "night_glow"
                lower.contains("cool") || lower.contains("শীতল") -> "cool"
                lower.contains("soft") || lower.contains("কোমল") -> "soft"
                else -> "natural"
            }
            return Result.success(VoiceCommand.SetLighting(lighting))
        }

        // 14. Background / Mood change
        val hasBgNoun = lower.contains("background") || lower.contains("ব্যাকগ্রাউন্ড") || lower.contains("পটভূমি")
        if (hasBgNoun || (hasVerb && (lower.contains("জায়গা") || lower.contains("jayga")))) {
            val loc = matchLocationId(lower)
            val mood = matchMoodId(lower)
            return Result.success(VoiceCommand.ChangeBackground(locationId = loc, moodId = mood, cycleNext = loc == null && mood == null))
        }

        // 15. Visual style (real 3D supported; reject unknown explicit styles instead of silently falling back to cartoon2d!)
        val has3dToken = Regex("\\b3d\\b|৩ডি|থ্রিডি|three\\s*d").containsMatchIn(lower)
        val isStylePhrase = has3dToken || lower.contains("style") || lower.contains("স্টাইল") ||
            lower.contains("anime") || lower.contains("অ্যানিমে") ||
            lower.contains("comic") || lower.contains("কমিক") ||
            lower.contains("storybook") || lower.contains("গল্পের বই")
        if ((hasVerb || has3dToken || lower.endsWith("style") || lower.endsWith("স্টাইল")) && isStylePhrase) {
            val style = when {
                has3dToken -> "3d"
                lower.contains("anime") || lower.contains("অ্যানিমে") -> "anime"
                lower.contains("comic") || lower.contains("কমিক") -> "comic"
                lower.contains("storybook") || lower.contains("গল্পের বই") -> "storybook"
                lower.contains("hand") || lower.contains("হাতে আঁকা") || lower.contains("sketch") -> "handdrawn"
                lower.contains("kid") || lower.contains("কিউট") -> "kids"
                lower.contains("cartoon") || lower.contains("কার্টুন") || Regex("\\b2d\\b|২ডি|টুডি").containsMatchIn(lower) -> "cartoon2d"
                else -> return Result.failure(
                    IllegalArgumentException("অনুরোধকৃত ভিজ্যুয়াল স্টাইলটি সমর্থিত নয়। উপলব্ধ: 2D Cartoon, 3D Animation, Storybook, Anime, Kids, Hand-drawn, Comic।")
                )
            }
            return Result.success(VoiceCommand.SetVisualStyle(style))
        }

        // 16. Action (requires command verb or "action"/"অ্যাকশন" so TV dialogue doesn't fire)
        val hasDoorToken = lower.contains("দরজা") || lower.contains("door") || lower.contains("dorja") || lower.contains("dorsha")
        if (hasVerb && hasDoorToken) {
            val isClose = lower.contains("বন্ধ") || lower.contains("bondho") || lower.contains("close") || lower.contains("shut") || lower.contains("লাগা")
            return Result.success(VoiceCommand.SetAction(if (isClose) "close_door" else "open_door"))
        }
        val hasActionNoun = lower.contains("action") || lower.contains("অ্যাকশন")
        if ((hasVerb || hasActionNoun) && (
                lower.contains("walk") || lower.contains("হাঁট") || lower.contains("run") || lower.contains("দৌড়") ||
                    lower.contains("ride") || lower.contains("সাইকেল") || lower.contains("jump") || lower.contains("লাফা") ||
                    lower.contains("wave") || lower.contains("হাত নাড়") || lower.contains("talk") || lower.contains("কথা") ||
                    lower.contains("হাসাও") || lower.contains("hasao") || lower.contains("smile") || lower.contains("laugh") ||
                    lower.contains("নাচাও") || lower.contains("nachao") || lower.contains("dance") ||
                    lower.contains("কাঁদাও") || lower.contains("cry") || lower.contains("বসাও") || lower.contains("sit")
                )
        ) {
            val action = when {
                lower.contains("নাচাও") || lower.contains("nachao") || lower.contains("dance") -> "dance"
                lower.contains("laugh") || lower.contains("হো হো") -> "laugh"
                lower.contains("হাসাও") || lower.contains("hasao") || lower.contains("smile") -> "smile"
                lower.contains("কাঁদাও") || lower.contains("cry") -> "cry"
                lower.contains("বসাও") || lower.contains("sit") -> "sit"
                lower.contains("ride") || lower.contains("সাইকেল") -> "ride"
                lower.contains("run") || lower.contains("দৌড়") -> "run"
                lower.contains("walk") || lower.contains("হাঁট") -> "walk"
                lower.contains("jump") || lower.contains("লাফা") -> "jump"
                lower.contains("wave") || lower.contains("হাত নাড়") -> "wave"
                else -> "talk"
            }
            return Result.success(VoiceCommand.SetAction(action))
        }

        // 16b. Ending instruction (e.g. "শেষে সবাই মিলে cake কাটবে।")
        if ((lower.startsWith("শেষে") || lower.contains("at the end") || lower.contains("in the end")) &&
            (lower.contains("কেক") || lower.contains("cake") || lower.contains("কাট") || lower.contains("celebrate") ||
                lower.contains("আনন্দ") || lower.contains("খুশি") || lower.contains("সবাই"))
        ) {
            return Result.success(VoiceCommand.AddEndingAction(text.take(300)))
        }

        // 17. Direct Navigation (preview MUST stay before review to prevent substring collision!)
        val cleanCmd = lower.trim(' ', '.', '!', '।', ',', '?', ';', ':')
        if ((hasVerb || cleanCmd == "home" || cleanCmd == "হোম") && (lower.contains("home") || lower.contains("হোম"))) {
            return Result.success(VoiceCommand.Navigate("home"))
        }
        if ((hasVerb || cleanCmd == "history" || cleanCmd == "হিস্টোরি" || cleanCmd == "হিস্টরি" || cleanCmd == "হিস্ট্রি" || cleanCmd == "ইতিহাস") &&
            (lower.contains("history") || lower.contains("হিস্টোরি") || lower.contains("হিস্টরি") || lower.contains("হিস্ট্রি") ||
                lower.contains("ইতিহাস") || lower.contains("পুরনো প্রজেক্ট") || lower.contains("আগের গল্প"))
        ) {
            return Result.success(VoiceCommand.Navigate("history"))
        }
        if ((hasVerb || cleanCmd == "settings" || cleanCmd == "setting" || cleanCmd == "সেটিংস" || cleanCmd == "সেটিং" || cleanCmd == "diagnostics") &&
            (lower.contains("setting") || lower.contains("সেটিং") || lower.contains("ডায়াগনস্টিকস") || lower.contains("diagnostic"))
        ) {
            return Result.success(VoiceCommand.Navigate("settings"))
        }
        if ((hasVerb || cleanCmd == "ai mode") && (lower.contains("ai mode") || lower.contains("এআই মোড"))) {
            return Result.success(VoiceCommand.Navigate("ai_mode"))
        }
        if ((hasVerb || cleanCmd == "manual" || cleanCmd == "editor") && (lower.contains("manual") || lower.contains("editor") || lower.contains("ম্যানুয়াল") || lower.contains("এডিটর"))) {
            return Result.success(VoiceCommand.Navigate("manual_editor"))
        }
        if ((hasVerb || cleanCmd == "preview" || cleanCmd == "প্রিভিউ") && (lower.contains("preview") || lower.contains("প্রিভিউ"))) {
            return Result.success(VoiceCommand.Navigate("preview"))
        }
        if ((hasVerb || cleanCmd == "review" || cleanCmd == "রিভিউ") && (lower.contains("review") || lower.contains("রিভিউ"))) {
            return Result.success(VoiceCommand.Navigate("review"))
        }
        if ((hasVerb || cleanCmd == "export" || cleanCmd == "এক্সপোর্ট") && (lower.contains("export") || lower.contains("এক্সপোর্ট") || lower.contains("mp4"))) {
            return Result.success(VoiceCommand.Navigate("export"))
        }

        // 17b. Standalone Playback Controls (strict anchored match avoids collisions with casual phrases like 'display brightness' or 'play ground')
        val playRegex = Regex("^(?:play|play\\s+(?:koro|করো|now|video)|প্লে|প্লে\\s*(?:করো|কোরো)|ভিডিও\\s*(?:play|প্লে|চালাও|চালু\\s*করো|শুরু\\s*করো)|প্রিভিউ\\s*(?:play|প্লে|চালাও|চালু\\s*করো)|চালু\\s*করো|চালাও|chala[oy]|resume|resume\\s*(?:koro|করো)|আবার\\s*(?:চালাও|শুরু\\s*করো|স্টার্ট\\s*করো)|পুনরায়\\s*শুরু\\s*করো|abar\\s*(?:shuru\\s*koro|chalao)|start\\s*again|শুরু\\s*করো)$")
        val pauseRegex = Regex("^(?:pause|pause\\s+(?:koro|করো|video)|পজ|পজ\\s*(?:করো|কোরো)|ভিডিও\\s*(?:pause|পজ|থামাও|বিরতি\\s*দাও)|বিরতি|বিরতি\\s*দাও|থামাও|একটু\\s*থামাও|thamao)$")
        val stopRegex = Regex("^(?:stop|stop\\s+(?:koro|করো|video|playback)|cancel|cancel\\s+(?:koro|করো)|বাতিল|বাতিল\\s*(?:করো|কোরো)|স্টপ|স্টপ\\s*(?:করো|কোরো)|বন্ধ\\s*(?:করো|কোরো)|bondho\\s*koro|ভিডিও\\s*(?:stop|স্টপ|বন্ধ\\s*করো)|প্লেব্যাক\\s*(?:stop|স্টপ|বন্ধ\\s*করো)|সব\\s*বন্ধ\\s*করো|থামো|thamo)$")
        if (playRegex.matches(cleanCmd)) {
            return Result.success(VoiceCommand.PlayPlayback)
        }
        if (pauseRegex.matches(cleanCmd)) {
            return Result.success(VoiceCommand.PausePlayback)
        }
        if (stopRegex.matches(cleanCmd)) {
            return Result.success(VoiceCommand.StopPlayback)
        }

        return Result.failure(
            IllegalArgumentException("কমান্ডটি বোঝা যায়নি: \"$text\"। উদাহরণ: 'Play করো', 'Pause করো', 'বন্ধ করো', 'History দেখাও', 'Settings খোলো', '3D style করো', অথবা 'Camera close-up করো'।")
        )
    }

    private fun parseTransition(lower: String): String = when {
        lower.contains("crossfade") || lower.contains("ক্রসফেড") -> "crossfade"
        lower.contains("fade") || lower.contains("ফেড") -> "fade"
        lower.contains("slide") || lower.contains("স্লাইড") -> "slide"
        lower.contains("zoom") || lower.contains("জুম") -> "zoom"
        lower.contains("none") || lower.contains("নেই") || lower.contains("বন্ধ") || lower.contains("bondho") -> "none"
        else -> "fade"
    }

    private fun extractCharacterName(text: String): String {
        // Handle "<name> নামে নতুন চরিত্র যোগ করো" pattern first
        Regex("^(.{1,30}?)\\s+নামে\\s+", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val candidate = m.groupValues[1].trim(' ', ':', '-', '—', '"', '\'')
            if (candidate.isNotBlank()) return candidate
        }
        return extractAfterMarker(text, listOf("character", "চরিত্র", "charitro", "choritro", "নাম "))
            .replace(Regex("(তৈরি|বানাও|যোগ|করো|create|new|add|banao|jog|koro|notun)", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun parseVoiceChange(lower: String): VoiceCommand.ChangeCharacterVoice {
        val canon = canonicalizeBangla(lower)
        val soft = canon.contains("নরম") || canon.contains("soft") || canon.contains("gentle") || canon.contains("মৃদু") || canon.contains("কোমল")
        val isChildCue = canon.contains("শিশু") || canon.contains("বাচ্চা") || canon.contains("ছোট") || canon.contains("child") || canon.contains("kid")
        val isTeenCue = canon.contains("কিশোরী") || canon.contains("কিশোর") || canon.contains("teen")
        val isMiddleCue = canon.contains("মধ্যবয়স্ক") || canon.contains("middle")
        val isElderCue = canon.contains("বৃদ্ধা") || canon.contains("বৃদ্ধ") || canon.contains("বয়স্ক") || canon.contains("দাদু") || canon.contains("দাদি") || canon.contains("elder") || canon.contains("old")
        val isFemaleCue = canon.contains("নারী") || canon.contains("মেয়ে") || canon.contains("মহিলা") || canon.contains("বৃদ্ধা") || canon.contains("কিশোরী") || canon.contains("তরুণী") || canon.contains("female") || canon.contains("girl") || canon.contains("woman")
        val isMaleCue = canon.contains("পুরুষ") || canon.contains("ছেলে") || canon.contains("তরুণ") || canon.contains("male") || canon.contains("boy") || canon.contains("man")

        val bandHint: VoiceAgeBand? = when {
            isElderCue && isFemaleCue -> VoiceAgeBand.ELDER_WOMAN
            isElderCue -> VoiceAgeBand.ELDER_MAN
            isChildCue && isFemaleCue -> VoiceAgeBand.YOUNG_GIRL
            isChildCue && isMaleCue -> VoiceAgeBand.YOUNG_BOY
            isChildCue -> VoiceAgeBand.OLDER_BOY
            isTeenCue && isFemaleCue -> VoiceAgeBand.TEEN_GIRL
            isTeenCue -> VoiceAgeBand.TEEN_BOY
            isMiddleCue && isFemaleCue -> VoiceAgeBand.MIDDLE_AGED_WOMAN
            isMiddleCue -> VoiceAgeBand.MIDDLE_AGED_MAN
            isFemaleCue -> VoiceAgeBand.YOUNG_WOMAN
            isMaleCue -> VoiceAgeBand.YOUNG_MAN
            else -> null
        }

        val pickedVoice = when {
            canon.contains("মজার") || canon.contains("funny") || canon.contains("comedy") -> "funny"
            canon.contains("নাটকীয়") || canon.contains("dramatic") -> "dramatic"
            bandHint != null -> bandHint.baseVoiceType
            else -> null
        }
        val targetGender = when {
            isFemaleCue -> "female"
            isMaleCue -> "male"
            isChildCue -> "child"
            else -> null
        }
        val (basePitch, baseSpeed) = when {
            pickedVoice == "funny" -> 1.24f to 1.08f
            pickedVoice == "dramatic" -> 0.88f to 0.92f
            bandHint != null -> bandHint.defaultPitch to bandHint.defaultSpeed
            else -> null to null
        }
        val finalPitch = if (soft) ((basePitch ?: 1.0f) * 0.96f).coerceIn(0.6f, 1.8f) else basePitch
        val finalSpeed = if (soft) ((baseSpeed ?: 1.0f) * 0.90f).coerceIn(0.6f, 1.8f) else baseSpeed
        return VoiceCommand.ChangeCharacterVoice(
            voiceType = pickedVoice,
            pitch = finalPitch,
            speed = finalSpeed,
            cycleNext = pickedVoice == null && !soft,
            softTone = soft,
            targetGender = targetGender
        )
    }

    private fun extractAfterMarker(original: String, markers: List<String>): String {
        val lower = original.lowercase(Locale.ROOT)
        for (marker in markers) {
            val idx = lower.indexOf(marker.lowercase(Locale.ROOT))
            if (idx >= 0) {
                val tail = original.substring(idx + marker.length).trim(' ', ':', '-', '—', '"', '\'')
                if (tail.isNotBlank()) return tail
            }
        }
        return ""
    }

    private fun containsTermSafe(text: String, term: String): Boolean {
        val clean = term.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return false
        return if (clean.all { it in 'a'..'z' || it == ' ' }) {
            Regex("\\b${Regex.escape(clean)}\\b").containsMatchIn(text)
        } else {
            Regex("(?:^|[\\s,।.!?;:\\-])${Regex.escape(clean)}(?:ের|ে|য়|তে|র|টা|টি)?(?=[\\s,।.!?;:\\-]|$)").containsMatchIn(text)
        }
    }

    private fun matchLocationId(lower: String): String? =
        Catalogs.locations
            .sortedByDescending { it.id.length }
            .firstOrNull { loc ->
                containsTermSafe(lower, loc.id) ||
                    containsTermSafe(lower, loc.labelBn) ||
                    containsTermSafe(lower, loc.labelEn)
            }?.id ?: when {
            containsTermSafe(lower, "classroom") || lower.contains("ক্লাসরুম") -> "classroom"
            containsTermSafe(lower, "গ্রাম") || containsTermSafe(lower, "gram") || containsTermSafe(lower, "village") -> "village"
            lower.contains("স্কুল") || containsTermSafe(lower, "school") -> "school"
            containsTermSafe(lower, "নদী") || containsTermSafe(lower, "nodi") || containsTermSafe(lower, "river") -> "river"
            containsTermSafe(lower, "বন") || containsTermSafe(lower, "bon") || containsTermSafe(lower, "forest") -> "sundarban"
            containsTermSafe(lower, "শহর") || containsTermSafe(lower, "shohor") || containsTermSafe(lower, "city") -> "city"
            containsTermSafe(lower, "ঘর") || containsTermSafe(lower, "ghor") || containsTermSafe(lower, "room") -> "room"
            lower.contains("সমুদ্র") || containsTermSafe(lower, "somudro") || containsTermSafe(lower, "beach") -> "coxs"
            else -> null
        }

    private fun matchMoodId(lower: String): String? =
        Catalogs.moods
            .sortedByDescending { it.id.length }
            .firstOrNull { m ->
                containsTermSafe(lower, m.id) ||
                    containsTermSafe(lower, m.labelBn) ||
                    containsTermSafe(lower, m.labelEn)
            }?.id ?: when {
            containsTermSafe(lower, "brishti") || containsTermSafe(lower, "bristi") || containsTermSafe(lower, "rain") -> "rain"
            containsTermSafe(lower, "fog") || containsTermSafe(lower, "kuasha") -> "fog"
            containsTermSafe(lower, "night") || containsTermSafe(lower, "rat") || containsTermSafe(lower, "raat") -> "night"
            containsTermSafe(lower, "evening") || containsTermSafe(lower, "sondha") || containsTermSafe(lower, "bikel") -> "evening"
            containsTermSafe(lower, "morning") || containsTermSafe(lower, "sokal") || containsTermSafe(lower, "shokal") -> "morning"
            else -> null
        }

    private fun convertBanglaDigits(s: String): String {
        val bn = "০১২৩৪৫৬৭৮৯"
        return buildString(s.length) {
            for (ch in s) {
                val idx = bn.indexOf(ch)
                append(if (idx >= 0) ('0' + idx) else ch)
            }
        }
    }

    private fun extractSceneNumber(normalized: String): Int? =
        Regex("\\b(\\d{1,3})\\b").find(normalized)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it >= 1 }
            ?: parseWordNumber(normalized)?.toInt()?.takeIf { it >= 1 }

    private fun parseWordNumber(text: String): Float? {
        val tokens = text.split(Regex("[\\s,।.!?\\-–—]+"))
        return tokens.firstNotNullOfOrNull { bnWordNumbers[it] }
    }

    private fun extractMinutes(text: String): Float? {
        Regex("(\\d+(?:\\.\\d+)?)\\s*(?:মিনিটের|মিনিট|miniter|minute|min)").find(text)?.let {
            return it.groupValues[1].toFloatOrNull()
        }
        Regex("(\\d+(?:\\.\\d+)?)\\s*(?:সেকেন্ডের|সেকেন্ড|second|sec)").find(text)?.let {
            return (it.groupValues[1].toFloatOrNull() ?: 60f) / 60f
        }
        val adjMinWord = bnWordNumbers.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (word, _) ->
                Regex("(?:^|[\\s,।.!?;:\\-])${Regex.escape(word)}\\s*(?:মিনিটের|মিনিট|miniter|minutes?|mins?)")
                    .containsMatchIn(text)
            }?.value
        if (adjMinWord != null) return adjMinWord
        val adjSecWord = bnWordNumbers.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (word, _) ->
                Regex("(?:^|[\\s,।.!?;:\\-])${Regex.escape(word)}\\s*(?:সেকেন্ডের|সেকেন্ড|seconds?|sec)")
                    .containsMatchIn(text)
            }?.value
        if (adjSecWord != null) return adjSecWord / 60f
        if (text.contains("মিনিট") || text.contains("minute") || text.contains("min")) {
            return parseWordNumber(text)
        }
        return null
    }

    private fun extractSeconds(text: String, preferLastUnitless: Boolean = false): Float? {
        Regex("(\\d+(?:\\.\\d+)?)\\s*(?:মিনিট|minute|min)").find(text)?.let {
            return it.groupValues[1].toFloatOrNull()?.times(60f)
        }
        Regex("(\\d+(?:\\.\\d+)?)\\s*(?:সেকেন্ড|second|sec|s\\b)").find(text)?.let {
            return it.groupValues[1].toFloatOrNull()
        }
        if (text.contains("মিনিট") || text.contains("minute") || text.contains("min")) {
            parseWordNumber(text)?.let { return it * 60f }
        }
        if (text.contains("সেকেন্ড") || text.contains("second") || text.contains("sec")) {
            parseWordNumber(text)?.let { return it }
        }
        val allNums = Regex("\\b(\\d{1,3})\\b").findAll(text).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()
        if (allNums.isNotEmpty()) {
            return if (preferLastUnitless) allNums.last() else allNums.first()
        }
        return null
    }
}

/**
 * Real Android SpeechRecognizer wrapper for Voice-First command input.
 * - Requires <queries> for RecognitionService on Android 11+ (added in AndroidManifest.xml)
 * - Streams live partial transcripts & RMS level so users see what the mic is hearing
 * - Automatically falls back across Bangla -> English -> device default if a language pack is unavailable
 * - Defers destroy() outside RecognitionListener callbacks to prevent OEM binder crashes/dropped results
 */
class VoiceCommandRecognizer(private val context: Context) : VoiceInputAdapter {
    private var recognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionGen = AtomicInteger(0)
    private var lastStopTimestampMs: Long = 0L
    private var pendingStartRunnable: Runnable? = null
    private var pendingRetryRunnable: Runnable? = null
    private var pendingWatchdogRunnable: Runnable? = null
    private var activeWatchdogMs: Long = 16_000L
    private val maxSessionWatchdogCapMs: Long = 60_000L

    override fun isAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
        false
    }

    override fun startListening(
        languageTag: String,
        onStarting: () -> Unit,
        onListening: () -> Unit,
        onPartialResult: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        onLanguageFallback: (String) -> Unit,
        onProcessing: () -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        startListeningDetailed(
            languageTag = languageTag,
            onStarting = onStarting,
            onListening = onListening,
            onPartialResult = onPartialResult,
            onRmsChanged = onRmsChanged,
            onLanguageFallback = onLanguageFallback,
            onProcessing = onProcessing,
            onDetailedResult = { res -> onResult(res.topTranscript) },
            onError = onError
        )
    }

    override fun startListeningDetailed(
        languageTag: String,
        longDictationMode: Boolean,
        onStarting: () -> Unit,
        onListening: () -> Unit,
        onSpeechDetected: () -> Unit,
        onPartialResult: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        onLanguageFallback: (String) -> Unit,
        onProcessing: () -> Unit,
        onDetailedResult: (VoiceRecognitionResult) -> Unit,
        onError: (String) -> Unit,
        onStructuredError: ((VoiceSessionError) -> Unit)?
    ) {
        val deviceTag = Locale.getDefault().toLanguageTag().ifBlank { "bn-BD" }
        val fallbackChain = when (languageTag) {
            "bn-BD" -> listOf("bn-BD", "bn-IN", "en-US")
            "bn-IN" -> listOf("bn-IN", "en-US")
            "auto" -> buildList {
                // Keep Bangla prioritized unless the device locale is already Bangla or English
                if (deviceTag.startsWith("bn", true) || deviceTag.startsWith("en", true)) add(deviceTag)
                add("bn-BD")
                add("en-US")
            }.distinct()
            else -> listOf(languageTag)
        }
        startListeningWithFallback(
            languages = fallbackChain,
            attemptIndex = 0,
            busyRetryCount = 0,
            longDictationMode = longDictationMode,
            onStarting = onStarting,
            onListening = onListening,
            onSpeechDetected = onSpeechDetected,
            onPartialResult = onPartialResult,
            onRmsChanged = onRmsChanged,
            onLanguageFallback = onLanguageFallback,
            onProcessing = onProcessing,
            onDetailedResult = onDetailedResult,
            onError = onError,
            onStructuredError = onStructuredError
        )
    }

    private fun dispatchError(
        code: Int,
        message: String,
        onError: (String) -> Unit,
        onStructuredError: ((VoiceSessionError) -> Unit)?
    ) {
        if (onStructuredError != null) {
            onStructuredError(VoiceSessionError(code = code, message = message, isTransientRecoverable = isTransientErrorCode(code)))
        } else {
            onError(message)
        }
    }

    private fun startListeningWithFallback(
        languages: List<String>,
        attemptIndex: Int,
        busyRetryCount: Int,
        longDictationMode: Boolean,
        onStarting: () -> Unit,
        onListening: () -> Unit,
        onSpeechDetected: () -> Unit,
        onPartialResult: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        onLanguageFallback: (String) -> Unit,
        onProcessing: () -> Unit,
        onDetailedResult: (VoiceRecognitionResult) -> Unit,
        onError: (String) -> Unit,
        onStructuredError: ((VoiceSessionError) -> Unit)?
    ) {
        if (!isAvailable()) {
            dispatchError(
                code = -100,
                message = "এই ডিভাইসে Speech Recognition সেবা পাওয়া যায়নি (Google app বা Voice Input সক্রিয় আছে কিনা দেখুন)। নিচের ঘরে লিখে কমান্ড দিন।",
                onError = onError,
                onStructuredError = onStructuredError
            )
            return
        }
        stop()
        val myGen = sessionGen.incrementAndGet()
        val activeLang = languages.getOrElse(attemptIndex) { "bn-BD" }
        if (attemptIndex == 0) onStarting() else onLanguageFallback(activeLang)

        // Allow RecognitionService + AudioRecord hardware 400ms cooldown to avoid ERROR_AUDIO / ERROR_RECOGNIZER_BUSY on Samsung/Xiaomi
        val elapsedSinceStop = System.currentTimeMillis() - lastStopTimestampMs
        val releaseGapMs = if (lastStopTimestampMs > 0L && elapsedSinceStop < 400L) 400L - elapsedSinceStop else 0L

        val startRunnable = Runnable {
            pendingStartRunnable = null
            if (sessionGen.get() != myGen) return@Runnable
            try {
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                var speechStarted = false
                var speechCallbackFired = false
                var endOfSpeechFired = false
                var peakRmsDb = -2f
                var readyForSpeechAtMs = 0L
                var firstSpeechAtMs = 0L
                var endOfSpeechAtMs = 0L
                var lastPartial = ""
                val sessionStartMs = System.currentTimeMillis()
                var lastWatchdogResetMs = sessionStartMs

                val watchdog = Runnable {
                    pendingWatchdogRunnable = null
                    if (sessionGen.get() == myGen) {
                        sessionGen.incrementAndGet()
                        releaseDeferred(sr)
                        dispatchError(
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            "ভয়েস সেবা সাড়া দেয়নি — পুনরায় চেষ্টা করা হচ্ছে।",
                            onError,
                            onStructuredError
                        )
                    }
                }

                fun scheduleWatchdog(force: Boolean) {
                    if (sessionGen.get() != myGen) return
                    val now = System.currentTimeMillis()
                    if (!force && now - lastWatchdogResetMs < 1_000L) return
                    val remainingCap = (sessionStartMs + maxSessionWatchdogCapMs) - now
                    if (remainingCap <= 0L) return
                    val nextDelay = minOf(activeWatchdogMs, remainingCap)
                    lastWatchdogResetMs = now
                    pendingWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingWatchdogRunnable = watchdog
                    mainHandler.postDelayed(watchdog, nextDelay)
                }

                fun markSpeechDetected() {
                    speechStarted = true
                    if (firstSpeechAtMs == 0L) firstSpeechAtMs = System.currentTimeMillis()
                    if (!speechCallbackFired && sessionGen.get() == myGen) {
                        speechCallbackFired = true
                        onSpeechDetected()
                    }
                }

                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (sessionGen.get() == myGen) {
                            readyForSpeechAtMs = System.currentTimeMillis()
                            scheduleWatchdog(force = true)
                            onListening()
                        }
                    }
                    override fun onBeginningOfSpeech() {
                        if (sessionGen.get() == myGen) {
                            markSpeechDetected()
                            scheduleWatchdog(force = true)
                        }
                    }
                    override fun onRmsChanged(rmsdB: Float) {
                        if (sessionGen.get() != myGen) return
                        if (rmsdB > peakRmsDb) peakRmsDb = rmsdB
                        if (rmsdB >= 2.0f) {
                            markSpeechDetected()
                            scheduleWatchdog(force = false)
                        }
                        onRmsChanged(rmsdB)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if (sessionGen.get() == myGen) {
                            endOfSpeechFired = true
                            endOfSpeechAtMs = System.currentTimeMillis()
                            scheduleWatchdog(force = true)
                            onProcessing()
                        }
                    }
                    override fun onError(error: Int) {
                        if (sessionGen.get() != myGen) return
                        // Error 12 = LANGUAGE_NOT_SUPPORTED, 13 = LANGUAGE_UNAVAILABLE
                        if ((error == 12 || error == 13) && attemptIndex + 1 < languages.size) {
                            releaseDeferred(sr)
                            val fallbackRunnable = Runnable {
                                pendingRetryRunnable = null
                                if (sessionGen.get() == myGen) {
                                    startListeningWithFallback(
                                        languages = languages,
                                        attemptIndex = attemptIndex + 1,
                                        busyRetryCount = busyRetryCount,
                                        longDictationMode = longDictationMode,
                                        onStarting = onStarting,
                                        onListening = onListening,
                                        onSpeechDetected = onSpeechDetected,
                                        onPartialResult = onPartialResult,
                                        onRmsChanged = onRmsChanged,
                                        onLanguageFallback = onLanguageFallback,
                                        onProcessing = onProcessing,
                                        onDetailedResult = onDetailedResult,
                                        onError = onError,
                                        onStructuredError = onStructuredError
                                    )
                                }
                            }
                            pendingRetryRunnable = fallbackRunnable
                            mainHandler.postDelayed(fallbackRunnable, 220L)
                            return
                        }
                        // Bounded retry for transient ERROR_RECOGNIZER_BUSY (2-step) and ERROR_AUDIO (1-step) during mic/TTS handoffs
                        val shouldRetryBusy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && busyRetryCount < 2
                        val shouldRetryAudio = error == SpeechRecognizer.ERROR_AUDIO && busyRetryCount < 1
                        if (shouldRetryBusy || shouldRetryAudio) {
                            releaseDeferred(sr)
                            val backoffMs = if (busyRetryCount == 0) 450L else 900L
                            val retryRunnable = Runnable {
                                pendingRetryRunnable = null
                                if (sessionGen.get() == myGen) {
                                    startListeningWithFallback(
                                        languages = languages,
                                        attemptIndex = attemptIndex,
                                        busyRetryCount = busyRetryCount + 1,
                                        longDictationMode = longDictationMode,
                                        onStarting = onStarting,
                                        onListening = onListening,
                                        onSpeechDetected = onSpeechDetected,
                                        onPartialResult = onPartialResult,
                                        onRmsChanged = onRmsChanged,
                                        onLanguageFallback = onLanguageFallback,
                                        onProcessing = onProcessing,
                                        onDetailedResult = onDetailedResult,
                                        onError = onError,
                                        onStructuredError = onStructuredError
                                    )
                                }
                            }
                            pendingRetryRunnable = retryRunnable
                            mainHandler.postDelayed(retryRunnable, backoffMs)
                            return
                        }
                        val baseMsg = mapErrorMessage(error)
                        val msg = if (error == SpeechRecognizer.ERROR_NO_MATCH && lastPartial.isNotBlank()) {
                            "$baseMsg (আংশিক শোনা গিয়েছিল: \"${lastPartial.take(60)}\")"
                        } else baseMsg
                        sessionGen.incrementAndGet()
                        releaseDeferred(sr)
                        dispatchError(error, msg, onError, onStructuredError)
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (sessionGen.get() != myGen) return
                        val top = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (top.isNotBlank()) {
                            lastPartial = top
                            markSpeechDetected()
                            scheduleWatchdog(force = false)
                            onPartialResult(top)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (sessionGen.get() != myGen) return
                        val finalAtMs = System.currentTimeMillis()
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.map { it.trim() }
                            ?.filter { it.isNotBlank() }
                            .orEmpty()
                        val confs = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        sessionGen.incrementAndGet()
                        releaseDeferred(sr)
                        if (matches.isNotEmpty()) {
                            val top = matches.first()
                            val cutoffSuspected = (speechStarted && !endOfSpeechFired) ||
                                (lastPartial.length > top.length + 4)
                            onDetailedResult(
                                VoiceRecognitionResult(
                                    matches = matches,
                                    confidences = confs,
                                    speechDetected = speechStarted,
                                    peakRmsDb = peakRmsDb,
                                    languageTag = activeLang,
                                    sessionId = myGen,
                                    readyForSpeechAtMs = readyForSpeechAtMs,
                                    firstSpeechAtMs = firstSpeechAtMs,
                                    endOfSpeechAtMs = endOfSpeechAtMs,
                                    finalResultAtMs = finalAtMs,
                                    partialAtEnd = lastPartial,
                                    cutoffSuspected = cutoffSuspected
                                )
                            )
                        } else {
                            val baseMsg = "কোনো লেখা শনাক্ত হয়নি। আবার বলুন।"
                            val msg = if (lastPartial.isNotBlank()) {
                                "$baseMsg (আংশিক শোনা গিয়েছিল: \"${lastPartial.take(60)}\")"
                            } else baseMsg
                            dispatchError(
                                SpeechRecognizer.ERROR_NO_MATCH,
                                msg,
                                onError,
                                onStructuredError
                            )
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLang)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLang)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    if (longDictationMode) {
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4000L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4200L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 6000L)
                    } else {
                        // Snappy minimum window so short commands ("Play", "Pause", "বন্ধ করো") don't stall for 6 seconds!
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3800L)
                    }
                }
                sr.startListening(intent)
                // Watchdog prevents permanent INITIALIZING/LISTENING hang when OEM RecognitionService stalls
                scheduleWatchdog(force = true)
            } catch (e: Exception) {
                if (sessionGen.get() == myGen) {
                    stop()
                    dispatchError(
                        SpeechRecognizer.ERROR_CLIENT,
                        "ভয়েস ইনপুট চালু করা যায়নি: ${e.message ?: "অজানা ত্রুটি"}",
                        onError,
                        onStructuredError
                    )
                }
            }
        }
        pendingStartRunnable = startRunnable
        mainHandler.postDelayed(startRunnable, releaseGapMs)
    }

    private fun releaseDeferred(target: SpeechRecognizer) {
        pendingWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingWatchdogRunnable = null
        if (recognizer === target) recognizer = null
        lastStopTimestampMs = System.currentTimeMillis()
        mainHandler.post {
            try {
                target.destroy()
            } catch (_: Exception) {}
        }
    }

    override fun stop() {
        sessionGen.incrementAndGet()
        lastStopTimestampMs = System.currentTimeMillis()
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
        pendingWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingWatchdogRunnable = null
        val old = recognizer
        recognizer = null
        if (old != null) {
            // Cancel ONLY (do NOT call stopListening() which can emit a stale partial result on emergency stop!)
            try {
                old.cancel()
            } catch (_: Exception) {}
            mainHandler.post {
                try {
                    old.destroy()
                } catch (_: Exception) {}
            }
        }
    }

    companion object {
        fun isTransientErrorCode(error: Int): Boolean =
            error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT

        fun mapErrorMessage(error: Int): String = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "অডিও রেকর্ডিং ত্রুটি। অন্য অ্যাপ মাইক্রোফোন ব্যবহার করছে কিনা দেখুন।"
            SpeechRecognizer.ERROR_CLIENT -> "ভয়েস ক্লায়েন্ট ত্রুটি। আবার চেষ্টা করুন।"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন অনুমতি দেওয়া হয়নি। Settings থেকে অনুমোদন দিন।"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "নেটওয়ার্ক সমস্যার কারণে কথা বোঝা যায়নি। নিচে লিখে কমান্ড দিতে পারেন।"
            SpeechRecognizer.ERROR_SERVER -> "সার্ভার সাময়িকভাবে ব্যস্ত। একটু পর আবার চেষ্টা করুন।"
            SpeechRecognizer.ERROR_NO_MATCH -> "কথা স্পষ্ট শোনা যায়নি। মাইকের কাছে স্পষ্টভাবে বলুন।"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "কোনো কথা শোনা যায়নি। আবার চেষ্টা করুন।"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ভয়েস সেবা ব্যস্ত। এক মুহূর্ত পর চেষ্টা করুন।"
            12, 13 -> "ডিভাইসে বাংলা/নির্বাচিত ভয়েস প্যাক নেই। Google Speech Services থেকে ভাষা ডাউনলোড করুন বা লিখে দিন।"
            14 -> "অনেকবার অনুরোধ হয়েছে। কিছুক্ষণ পর চেষ্টা করুন।"
            else -> "ভয়েস কমান্ড শনাক্ত করা যায়নি (ত্রুটি #$error)।"
        }
    }
}
