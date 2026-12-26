package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.AcousticBargeInMonitor
import com.example.engine.AudioFocusState
import com.example.engine.AudioSessionManager
import com.example.engine.AudioSessionSnapshot
import com.example.engine.CallState
import com.example.engine.FocusPurpose
import com.example.engine.VoiceCommandOutcome
import com.example.engine.VoiceCommandRecognizer
import com.example.engine.VoiceHistoryEntry
import com.example.engine.VoiceInputAdapter
import com.example.engine.VoicePipelineTrace
import com.example.engine.VoiceRecognitionResult
import com.example.engine.VoiceSessionError
import com.example.engine.VoiceSessionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_CONSECUTIVE_TRANSIENT_ERRORS = 3
private const val MAX_CONSECUTIVE_VALIDATION_REJECTS = 3
private const val AUTO_ECHO_WINDOW_GENERAL_MS = 900L
private const val AUTO_ECHO_WINDOW_CRITICAL_MS = 1500L
private const val TTS_START_GRACE_MS = 350L
private const val TTS_TAIL_DECAY_MS = 450L

internal object VoiceLoopPolicy {
    /** Commands that users legitimately repeat rapidly in Auto Mode. */
    private val repeatablePhrases = listOf(
        "add scene", "new scene", "নতুন দৃশ্য", "দৃশ্য যোগ",
        "volume up", "volume down", "ভলিউম বাড়া", "ভলিউম কমা",
        "undo", "আনডু", "redo", "রিডু", "move left", "move right", "বামে সরা", "ডানে সরা"
    )

    fun isRepeatableCommand(normalized: String): Boolean =
        repeatablePhrases.any { normalized.contains(it) }

    fun isCriticalDuplicateWord(normalized: String): Boolean =
        !isRepeatableCommand(normalized) &&
            listOf("save", "সেভ", "delete", "মুছ", "ডিলিট", "export", "এক্সপোর্ট", "mute", "মিউট")
                .any { normalized.contains(it) }

    /**
     * Preserves lifecycle pause intent across Android's ON_PAUSE -> ON_STOP sequence
     * so ON_STOP never overwrites lifecyclePausedAuto=true set during ON_PAUSE.
     */
    fun nextLifecyclePausedAuto(
        event: Lifecycle.Event,
        previousLifecyclePaused: Boolean,
        continuousLoop: Boolean,
        userStoppedAuto: Boolean,
        wasAutoCycleActive: Boolean
    ): Boolean = when (event) {
        Lifecycle.Event.ON_PAUSE -> previousLifecyclePaused || (continuousLoop && !userStoppedAuto && wasAutoCycleActive)
        Lifecycle.Event.ON_STOP -> previousLifecyclePaused || (continuousLoop && !userStoppedAuto && wasAutoCycleActive)
        Lifecycle.Event.ON_RESUME -> false
        else -> previousLifecyclePaused
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceCommandDialog(
    onDismiss: () -> Unit,
    onBeforeListen: () -> Unit = {},
    commandHistory: List<VoiceHistoryEntry> = emptyList(),
    lastTrace: VoicePipelineTrace? = null,
    ttsResponseEnabled: Boolean = true,
    onToggleTtsResponse: (Boolean) -> Unit = {},
    isTtsSpeaking: () -> Boolean = { false },
    audioSessionManager: AudioSessionManager? = null,
    voiceInputFactory: (Context) -> VoiceInputAdapter = { VoiceCommandRecognizer(it) },
    onExecuteRecognition: ((VoiceRecognitionResult, Boolean) -> VoiceCommandOutcome)? = null,
    onExecuteCommand: (String, Boolean) -> VoiceCommandOutcome = { _, _ ->
        VoiceCommandOutcome(false, "কমান্ড হ্যান্ডলার যুক্ত নেই।")
    }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val recognizer = remember(context) { voiceInputFactory(context) }
    val bargeInMonitor = remember(context) { AcousticBargeInMonitor(context) }
    val bargeInCaps = remember(context) { bargeInMonitor.capabilities() }
    val audioSnap by (audioSessionManager?.snapshot?.collectAsState() ?: remember { mutableStateOf(AudioSessionSnapshot()) })

    var commandText by rememberSaveable { mutableStateOf("") }
    var selectedLangTag by rememberSaveable { mutableStateOf("bn-BD") }
    var continuousLoop by rememberSaveable { mutableStateOf(false) }
    var longDictationMode by rememberSaveable { mutableStateOf(false) }

    var sessionState by remember { mutableStateOf(VoiceSessionState.IDLE) }
    var partialText by remember { mutableStateOf("") }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var rmsNormalized by remember { mutableFloatStateOf(0f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var resultMsg by remember { mutableStateOf<String?>(null) }
    var pendingConfirmText by remember { mutableStateOf<String?>(null) }
    var pendingConfirmRec by remember { mutableStateOf<VoiceRecognitionResult?>(null) }
    var pendingConfirmFromMic by remember { mutableStateOf(false) }
    var alternateCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeTrace by remember { mutableStateOf<VoicePipelineTrace?>(null) }

    var lastSpokenText by remember { mutableStateOf("") }
    var lastSpokenMs by remember { mutableLongStateOf(0L) }
    var lastHandledSessionId by remember { mutableIntStateOf(-1) }
    var uiSessionCounter by remember { mutableIntStateOf(0) }
    var lastRestartReason by remember { mutableStateOf("") }
    var consecutiveTransientErrors by remember { mutableIntStateOf(0) }
    var consecutiveValidationRejects by remember { mutableIntStateOf(0) }

    var userStoppedAuto by rememberSaveable { mutableStateOf(false) }
    var lifecyclePausedAuto by remember { mutableStateOf(false) }
    var dialogOpen by remember { mutableStateOf(true) }
    var restartJob by remember { mutableStateOf<Job?>(null) }

    val quickExamples = remember {
        listOf(
            "Camera close-up করো",
            "নতুন দৃশ্য যোগ করো",
            "Background change করো",
            "প্রজেক্ট সেভ করো",
            "ক্যাপশন বন্ধ করো"
        )
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isMicBusyState(state: VoiceSessionState): Boolean =
        state == VoiceSessionState.INITIALIZING ||
            state == VoiceSessionState.LISTENING ||
            state == VoiceSessionState.SPEECH_DETECTED ||
            state == VoiceSessionState.RECOGNIZING

    fun isAutoCycleActive(state: VoiceSessionState): Boolean =
        isMicBusyState(state) ||
            state == VoiceSessionState.VALIDATING ||
            state == VoiceSessionState.EXECUTING ||
            state == VoiceSessionState.RESPONDING ||
            state == VoiceSessionState.TTS_PLAYING ||
            state == VoiceSessionState.RESTART_DELAY

    fun isCriticalDuplicateWord(normalized: String): Boolean =
        VoiceLoopPolicy.isCriticalDuplicateWord(normalized)

    lateinit var beginListening: (manualTap: Boolean, restartReason: String) -> Unit
    lateinit var scheduleAutoRestart: (reason: String, waitForTts: Boolean, delayMs: Long) -> Unit

    fun stopMicSession(targetState: VoiceSessionState, explicitUserStop: Boolean) {
        restartJob?.cancel()
        restartJob = null
        bargeInMonitor.stop()
        recognizer.stop()
        audioSessionManager?.clearCommunicationRoute()
        audioSessionManager?.abandonFocus(FocusPurpose.RECORDING)
        audioSessionManager?.abandonFocus(FocusPurpose.BARGE_IN)
        if (explicitUserStop) {
            userStoppedAuto = true
            lifecyclePausedAuto = false
            pendingConfirmText = null
            pendingConfirmRec = null
            pendingConfirmFromMic = false
            consecutiveTransientErrors = 0
            consecutiveValidationRejects = 0
            audioSessionManager?.controller?.markUserExplicitStop()
        }
        sessionState = targetState
        partialText = ""
        rmsNormalized = 0f
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            userStoppedAuto = false
            lifecyclePausedAuto = false
            beginListening(true, "PERMISSION_GRANTED")
        } else {
            userStoppedAuto = true
            sessionState = VoiceSessionState.ERROR
            errorMsg = "মাইক্রোফোন অনুমতি দেওয়া হয়নি। আপনি নিচের ঘরে কমান্ড লিখেও চালাতে পারেন।"
        }
    }

    fun requestMicAndListen(manualTap: Boolean, reason: String) {
        if (hasMicPermission()) {
            beginListening(manualTap, reason)
        } else {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    scheduleAutoRestart = { reason, waitForTts, delayMs ->
        if (dialogOpen && continuousLoop && !userStoppedAuto && pendingConfirmText == null) {
            restartJob?.cancel()
            lastRestartReason = reason
            sessionState = if (waitForTts && ttsResponseEnabled) {
                VoiceSessionState.TTS_PLAYING
            } else {
                VoiceSessionState.RESTART_DELAY
            }
            restartJob = scope.launch {
                if (waitForTts && ttsResponseEnabled) {
                    // Grace window lets async Android TTS binder start before polling completion.
                    var startupWaitedMs = 0L
                    var ttsActuallySpoke = isTtsSpeaking()
                    while (!ttsActuallySpoke && startupWaitedMs < TTS_START_GRACE_MS && dialogOpen && continuousLoop && !userStoppedAuto) {
                        delay(50L)
                        startupWaitedMs += 50L
                        ttsActuallySpoke = isTtsSpeaking()
                    }
                    var waitedMs = 0L
                    while (isTtsSpeaking() && waitedMs < 6000L && dialogOpen && continuousLoop && !userStoppedAuto) {
                        ttsActuallySpoke = true
                        sessionState = VoiceSessionState.TTS_PLAYING
                        delay(150L)
                        waitedMs += 150L
                    }
                    // Acoustic speaker/Bluetooth tail decay ONLY when TTS actually played (zero wasted lag otherwise!)
                    if (ttsActuallySpoke && dialogOpen && continuousLoop && !userStoppedAuto) {
                        delay(TTS_TAIL_DECAY_MS)
                    }
                }
                if (!dialogOpen || !continuousLoop || userStoppedAuto || pendingConfirmText != null) {
                    restartJob = null
                    return@launch
                }
                sessionState = VoiceSessionState.RESTART_DELAY
                delay(delayMs)
                if (dialogOpen && continuousLoop && !userStoppedAuto && pendingConfirmText == null && sessionState == VoiceSessionState.RESTART_DELAY) {
                    if (hasMicPermission()) {
                        beginListening(false, reason)
                    } else {
                        userStoppedAuto = true
                        sessionState = VoiceSessionState.ERROR
                        errorMsg = "মাইক্রোফোন অনুমতি বাতিল হয়েছে। আবার চালু করতে অনুমতি দিন।"
                    }
                }
            }
        }
    }

    fun handleStructuredError(err: VoiceSessionError, currentPartial: String, sessionNum: Int) {
        // CRITICAL: Always release RECORDING focus on error so TTS/Playback are never permanently blocked!
        audioSessionManager?.clearCommunicationRoute()
        audioSessionManager?.abandonFocus(FocusPurpose.RECORDING)
        partialText = ""
        rmsNormalized = 0f
        // Preserve spoken partial text if recognizer cut off mid-sentence so user never loses what they said!
        if (currentPartial.isNotBlank()) {
            commandText = currentPartial
            statusNote = "আংশিক কথা সংরক্ষিত হয়েছে — নিচের টেক্সট দেখে ঠিক করে 'চালান' চাপুন।"
        }
        activeTrace = VoicePipelineTrace(
            rawTranscript = "",
            partialTranscript = currentPartial,
            speechDetected = currentPartial.isNotBlank(),
            safetyStatus = if (err.isTransientRecoverable) "TRANSIENT_ERROR" else "FATAL_ERROR",
            executed = false,
            outcomeMessage = err.message,
            sessionId = sessionNum,
            voiceState = VoiceSessionState.ERROR,
            errorDetail = "code=${err.code}: ${err.message}",
            restartReason = lastRestartReason
        )
        errorMsg = err.message
        if (continuousLoop && !userStoppedAuto && dialogOpen && err.isTransientRecoverable) {
            consecutiveTransientErrors++
            if (consecutiveTransientErrors < MAX_CONSECUTIVE_TRANSIENT_ERRORS) {
                statusNote = "পুনরায় শোনার চেষ্টা (${consecutiveTransientErrors}/${MAX_CONSECUTIVE_TRANSIENT_ERRORS})..."
                scheduleAutoRestart("TRANSIENT_RECOVERY", false, 800L)
                return
            }
            sessionState = VoiceSessionState.PAUSED
            lifecyclePausedAuto = false
            userStoppedAuto = true
            continuousLoop = false
            statusNote = "পরপর $MAX_CONSECUTIVE_TRANSIENT_ERRORS বার স্পষ্ট কথা শোনা যায়নি — অটো লুপ বন্ধ করা হয়েছে।"
            return
        }
        sessionState = VoiceSessionState.ERROR
        if (!err.isTransientRecoverable && continuousLoop) {
            continuousLoop = false
            userStoppedAuto = true
            lifecyclePausedAuto = false
        }
    }

    fun applyRecognitionOutcome(
        rec: VoiceRecognitionResult,
        confirmed: Boolean,
        fromMic: Boolean = false,
        capturedPartial: String = "",
        sessionNum: Int = 0
    ) {
        sessionState = VoiceSessionState.VALIDATING
        val outcome = onExecuteRecognition?.invoke(rec, confirmed)
            ?: onExecuteCommand(rec.topTranscript, confirmed)

        val baseTrace = outcome.trace ?: lastTrace
        activeTrace = baseTrace?.copy(
            sessionId = if (baseTrace.sessionId > 0) baseTrace.sessionId else sessionNum,
            partialTranscript = capturedPartial,
            restartReason = lastRestartReason,
            voiceState = when {
                outcome.requiresConfirmation -> VoiceSessionState.PAUSED
                outcome.success -> VoiceSessionState.RESPONDING
                else -> VoiceSessionState.ERROR
            }
        )

        if (outcome.requiresConfirmation) {
            pendingConfirmText = rec.topTranscript
            pendingConfirmRec = rec
            pendingConfirmFromMic = fromMic
            alternateCandidates = rec.matches.distinct().take(4).takeIf { it.size > 1 }.orEmpty()
            errorMsg = null
            resultMsg = outcome.message
            sessionState = VoiceSessionState.PAUSED
            consecutiveTransientErrors = 0
            consecutiveValidationRejects = 0
        } else if (outcome.success) {
            pendingConfirmText = null
            pendingConfirmRec = null
            pendingConfirmFromMic = false
            alternateCandidates = emptyList()
            errorMsg = null
            resultMsg = outcome.message
            // Record duplicate-suppression timestamp ONLY after confirmed successful execution!
            if (fromMic) {
                lastSpokenText = rec.topTranscript.trim().lowercase()
                lastSpokenMs = System.currentTimeMillis()
            }
            consecutiveTransientErrors = 0
            consecutiveValidationRejects = 0
            sessionState = VoiceSessionState.RESPONDING
            if (outcome.stopsAutoLoop) {
                // Navigation / Export / Import / AI Story leaves this dialog; never restart mic on another screen
                continuousLoop = false
                userStoppedAuto = true
                restartJob?.cancel()
                restartJob = null
                recognizer.stop()
                sessionState = VoiceSessionState.STOPPED
                return
            }
            if (fromMic && continuousLoop && !userStoppedAuto && dialogOpen) {
                scheduleAutoRestart("COMMAND_COMPLETE", true, 650L)
            } else {
                sessionState = VoiceSessionState.IDLE
            }
        } else {
            pendingConfirmText = null
            pendingConfirmRec = null
            pendingConfirmFromMic = false
            alternateCandidates = rec.matches.distinct().take(4).takeIf { it.size > 1 }.orEmpty()
            resultMsg = null
            errorMsg = outcome.message
            consecutiveTransientErrors = 0
            val safety = baseTrace?.safetyStatus.orEmpty()
            val recoverableValidation = fromMic && continuousLoop && !userStoppedAuto && dialogOpen &&
                safety in setOf("REJECTED_NOISE_ONLY", "REJECTED_LOW_CONFIDENCE", "REJECTED_AMBIGUOUS", "REJECTED_PARSER")
            if (recoverableValidation) {
                consecutiveValidationRejects++
                if (consecutiveValidationRejects < MAX_CONSECUTIVE_VALIDATION_REJECTS) {
                    statusNote = "কমান্ড নিশ্চিত হয়নি — আবার শুনছে (${consecutiveValidationRejects}/${MAX_CONSECUTIVE_VALIDATION_REJECTS})..."
                    scheduleAutoRestart("VALIDATION_RETRY", false, 700L)
                    return
                }
                continuousLoop = false
                userStoppedAuto = true
                sessionState = VoiceSessionState.PAUSED
                statusNote = "পরপর $MAX_CONSECUTIVE_VALIDATION_REJECTS বার অস্পষ্ট কথা এসেছে — ভুল অ্যাকশন এড়াতে অটো লুপ বন্ধ করা হয়েছে।"
            } else {
                if (continuousLoop && fromMic) {
                    continuousLoop = false
                    userStoppedAuto = true
                }
                sessionState = VoiceSessionState.ERROR
            }
        }
    }

    fun applyOutcome(raw: String, confirmed: Boolean, fromMic: Boolean = false) {
        applyRecognitionOutcome(
            rec = VoiceRecognitionResult(
                matches = listOf(raw),
                confidences = null,
                speechDetected = true,
                peakRmsDb = 4f,
                languageTag = selectedLangTag
            ),
            confirmed = confirmed,
            fromMic = fromMic
        )
    }

    beginListening = listening@{ manualTap, reason ->
        restartJob?.cancel()
        restartJob = null
        if (audioSessionManager?.isCallActive() == true) {
            sessionState = VoiceSessionState.PAUSED
            statusNote = "ফোন কল (${audioSnap.callState.labelBn}) চলছে — কল শেষ হলে আবার চেষ্টা করুন।"
            return@listening
        }
        if (manualTap) {
            userStoppedAuto = false
            lifecyclePausedAuto = false
            consecutiveTransientErrors = 0
            consecutiveValidationRejects = 0
            audioSessionManager?.controller?.clearUserExplicitStop()
            // Manual retry by user MUST always run even if the same command was just tried
            lastSpokenText = ""
            lastSpokenMs = 0L
        }
        // Release acoustic barge-in AudioRecord BEFORE starting SpeechRecognizer (zero mic contention)
        bargeInMonitor.stop()
        // Barge-in: stop active TTS/playback BEFORE activating microphone
        onBeforeListen()
        if (audioSessionManager != null && !audioSessionManager.requestFocus(FocusPurpose.RECORDING)) {
            sessionState = VoiceSessionState.PAUSED
            errorMsg = "অন্য অ্যাপ অডিও ফোকাস ধরে রেখেছে — মাইক চালু করা হয়নি।"
            return@listening
        }
        audioSessionManager?.activatePreferredCommunicationRoute()
        lastRestartReason = reason
        val localSessionId = ++uiSessionCounter
        errorMsg = null
        resultMsg = null
        statusNote = null
        partialText = ""
        rmsNormalized = 0f
        pendingConfirmText = null
        pendingConfirmRec = null
        pendingConfirmFromMic = false
        alternateCandidates = emptyList()
        sessionState = VoiceSessionState.INITIALIZING

        recognizer.startListeningDetailed(
            languageTag = selectedLangTag,
            longDictationMode = longDictationMode,
            onStarting = {
                if (localSessionId == uiSessionCounter) sessionState = VoiceSessionState.INITIALIZING
            },
            onListening = {
                if (localSessionId == uiSessionCounter) sessionState = VoiceSessionState.LISTENING
            },
            onSpeechDetected = {
                if (localSessionId == uiSessionCounter) sessionState = VoiceSessionState.SPEECH_DETECTED
            },
            onPartialResult = { partial ->
                // STRICT ISOLATION: Partial results NEVER execute commands!
                if (localSessionId == uiSessionCounter) {
                    partialText = partial
                    if (sessionState == VoiceSessionState.LISTENING) {
                        sessionState = VoiceSessionState.SPEECH_DETECTED
                    }
                }
            },
            onRmsChanged = { rmsDb ->
                if (localSessionId == uiSessionCounter) {
                    rmsNormalized = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
                }
            },
            onLanguageFallback = { nextLang ->
                if (localSessionId == uiSessionCounter) {
                    statusNote = "ভাষা প্যাক নেই — $nextLang দিয়ে চেষ্টা হচ্ছে..."
                }
            },
            onProcessing = {
                if (localSessionId == uiSessionCounter) sessionState = VoiceSessionState.RECOGNIZING
            },
            onDetailedResult = { rec ->
                if (localSessionId != uiSessionCounter) return@startListeningDetailed
                // CRITICAL FIX: Release RECORDING focus BEFORE executing command so PLAYBACK ("ভিডিও চালাও") & TTS feedback are NEVER blocked!
                audioSessionManager?.clearCommunicationRoute()
                audioSessionManager?.abandonFocus(FocusPurpose.RECORDING)
                val effectiveSid = if (rec.sessionId > 0) rec.sessionId else localSessionId
                if (effectiveSid == lastHandledSessionId && lastHandledSessionId >= 0) {
                    return@startListeningDetailed
                }
                val capturedPartial = partialText.ifBlank { rec.partialAtEnd }
                partialText = ""
                rmsNormalized = 0f
                val spoken = rec.topTranscript
                // Long Dictation Mode: append spoken segments cleanly without cutting off or prematurely executing!
                if (longDictationMode) {
                    val combined = if (commandText.isBlank()) spoken else "${commandText.trim()} $spoken"
                    commandText = combined
                    alternateCandidates = rec.matches.distinct().take(4).takeIf { it.size > 1 }.orEmpty()
                    statusNote = if (rec.cutoffSuspected) {
                        "কথা মাঝপথে থেমেছে মনে হচ্ছে — আরও বলতে মাইকে চাপুন অথবা শেষ হলে 'চালান' চাপুন।"
                    } else {
                        "ডিক্টেশন যোগ হয়েছে — আরও বলতে মাইকে চাপুন অথবা শেষ হলে 'চালান' চাপুন।"
                    }
                    sessionState = VoiceSessionState.IDLE
                    lastHandledSessionId = effectiveSid
                    return@startListeningDetailed
                }
                // Cutoff safety gate: if SpeechRecognizer cut off while partial had longer content, preserve & let user verify instead of executing truncated command!
                if (rec.cutoffSuspected && rec.partialAtEnd.length > spoken.length + 4) {
                    commandText = rec.partialAtEnd
                    alternateCandidates = (listOf(rec.partialAtEnd) + rec.matches).distinct().take(4)
                    errorMsg = "কথা মাঝপথে কেটে গেছে মনে হচ্ছে — নিচের টেক্সট যাচাই করে 'চালান' চাপুন।"
                    statusNote = "আসল partial: \"${rec.partialAtEnd}\""
                    sessionState = VoiceSessionState.PAUSED
                    lastHandledSessionId = effectiveSid
                    return@startListeningDetailed
                }
                val now = System.currentTimeMillis()
                val normalized = spoken.trim().lowercase()
                val echoWindowMs = if (isCriticalDuplicateWord(normalized)) AUTO_ECHO_WINDOW_CRITICAL_MS else AUTO_ECHO_WINDOW_GENERAL_MS
                val isRepeatable = VoiceLoopPolicy.isRepeatableCommand(normalized)
                if (!manualTap && !isRepeatable && normalized.isNotEmpty() && normalized == lastSpokenText && now - lastSpokenMs < echoWindowMs) {
                    activeTrace = VoicePipelineTrace(
                        rawTranscript = spoken,
                        partialTranscript = capturedPartial,
                        confidence = rec.topConfidence,
                        peakRmsDb = rec.peakRmsDb,
                        speechDetected = rec.speechDetected,
                        detectedLanguage = "",
                        safetyStatus = "SUPPRESSED_DUPLICATE",
                        executed = false,
                        outcomeMessage = "একই কমান্ড বারবার শোনা গেছে — পুনরাবৃত্তি এড়ানো হয়েছে।",
                        sessionId = effectiveSid,
                        voiceState = VoiceSessionState.RESTART_DELAY,
                        restartReason = lastRestartReason
                    )
                    errorMsg = "একই কমান্ড বারবার শোনা গেছে — পুনরাবৃত্তি এড়ানো হয়েছে।"
                    if (continuousLoop && !userStoppedAuto && dialogOpen) {
                        scheduleAutoRestart("DUPLICATE_SUPPRESSED", false, 700L)
                    } else {
                        sessionState = VoiceSessionState.IDLE
                    }
                    return@startListeningDetailed
                }
                lastHandledSessionId = effectiveSid
                commandText = spoken
                applyRecognitionOutcome(
                    rec = rec,
                    confirmed = false,
                    fromMic = true,
                    capturedPartial = capturedPartial,
                    sessionNum = effectiveSid
                )
            },
            onError = { msg ->
                if (localSessionId == uiSessionCounter) {
                    handleStructuredError(
                        VoiceSessionError(code = -1, message = msg, isTransientRecoverable = false),
                        currentPartial = partialText,
                        sessionNum = localSessionId
                    )
                }
            },
            onStructuredError = { err ->
                if (localSessionId == uiSessionCounter) {
                    handleStructuredError(
                        err = err,
                        currentPartial = partialText,
                        sessionNum = localSessionId
                    )
                }
            }
        )
    }

    // Lifecycle safety: pause on background, resume ONLY if paused by lifecycle (never after explicit STOP!)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    val wasAutoActive = isAutoCycleActive(sessionState)
                    val shouldPause = VoiceLoopPolicy.nextLifecyclePausedAuto(
                        event = event,
                        previousLifecyclePaused = lifecyclePausedAuto,
                        continuousLoop = continuousLoop,
                        userStoppedAuto = userStoppedAuto,
                        wasAutoCycleActive = wasAutoActive
                    )
                    lifecyclePausedAuto = shouldPause
                    stopMicSession(
                        targetState = if (shouldPause) VoiceSessionState.PAUSED else VoiceSessionState.IDLE,
                        explicitUserStop = false
                    )
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (lifecyclePausedAuto && continuousLoop && !userStoppedAuto && dialogOpen && pendingConfirmText == null) {
                        if (audioSessionManager?.isCallActive() == true) {
                            statusNote = "ফোন কল চলছে — কল শেষ হলে অটো ভয়েস পুনরায় চালু হবে।"
                        } else {
                            lifecyclePausedAuto = false
                            if (hasMicPermission()) {
                                beginListening(false, "LIFECYCLE_RESUME")
                            } else {
                                userStoppedAuto = true
                                sessionState = VoiceSessionState.ERROR
                                errorMsg = "মাইক্রোফোন অনুমতি বাতিল করা হয়েছে।"
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Phone-call interruption: pause listening immediately on RINGING/IN_CALL; never auto-restart if user stopped.
    LaunchedEffect(audioSnap.callState) {
        if (audioSnap.callState != CallState.IDLE) {
            if (isMicBusyState(sessionState) || isAutoCycleActive(sessionState)) {
                lifecyclePausedAuto = continuousLoop && !userStoppedAuto
                stopMicSession(VoiceSessionState.PAUSED, explicitUserStop = false)
                statusNote = "ফোন কল (${audioSnap.callState.labelBn}) — মাইক ও TTS নিরাপদে স্থগিত করা হয়েছে।"
            }
        } else if (lifecyclePausedAuto && continuousLoop && !userStoppedAuto && dialogOpen && pendingConfirmText == null) {
            lifecyclePausedAuto = false
            if (hasMicPermission()) {
                beginListening(false, "CALL_ENDED_RECOVERY")
            }
        }
    }

    // Honest UI state sync: if another app permanently steals AudioFocus mid-listen, never keep displaying "LISTENING"!
    LaunchedEffect(audioSnap.focusState) {
        if (audioSnap.focusState == AudioFocusState.LOST_PERMANENT && isMicBusyState(sessionState)) {
            stopMicSession(VoiceSessionState.PAUSED, explicitUserStop = false)
            statusNote = "অন্য অ্যাপ অডিও দখল করেছে — মাইক্রোফোন স্থগিত করা হয়েছে।"
        }
    }

    // Real Acoustic Barge-In: monitor mic energy with AEC/NS while TTS speaks during Auto Loop
    LaunchedEffect(sessionState, continuousLoop, ttsResponseEnabled, userStoppedAuto, audioSnap.callState) {
        if (sessionState == VoiceSessionState.TTS_PLAYING &&
            continuousLoop &&
            ttsResponseEnabled &&
            !userStoppedAuto &&
            audioSnap.callState == CallState.IDLE &&
            hasMicPermission()
        ) {
            val focusOk = audioSessionManager == null || audioSessionManager.requestFocus(FocusPurpose.BARGE_IN)
            if (!focusOk) {
                bargeInMonitor.stop()
                return@LaunchedEffect
            }
            bargeInMonitor.startMonitoring(
                isTtsSpeaking = isTtsSpeaking,
                onBargeInDetected = {
                    scope.launch {
                        if (dialogOpen && continuousLoop && !userStoppedAuto && sessionState == VoiceSessionState.TTS_PLAYING) {
                            statusNote = "আপনার কথা শোনা গেছে — TTS থামিয়ে শোনা হচ্ছে..."
                            audioSessionManager?.abandonFocus(FocusPurpose.BARGE_IN)
                            onBeforeListen()
                            beginListening(false, "ACOUSTIC_BARGE_IN")
                        }
                    }
                },
                onUnavailable = {
                    audioSessionManager?.abandonFocus(FocusPurpose.BARGE_IN)
                }
            )
        } else {
            bargeInMonitor.stop()
            audioSessionManager?.abandonFocus(FocusPurpose.BARGE_IN)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            dialogOpen = false
            restartJob?.cancel()
            restartJob = null
            bargeInMonitor.stop()
            recognizer.stop()
            audioSessionManager?.clearCommunicationRoute()
            audioSessionManager?.abandonFocus(FocusPurpose.RECORDING)
            audioSessionManager?.abandonFocus(FocusPurpose.BARGE_IN)
        }
    }

    val isMicBusy = isMicBusyState(sessionState)
    val isAutoWaiting = sessionState == VoiceSessionState.TTS_PLAYING || sessionState == VoiceSessionState.RESTART_DELAY
    val showAutoControls = (continuousLoop && isAutoCycleActive(sessionState)) || sessionState == VoiceSessionState.PAUSED

    val stateLabel = when (sessionState) {
        VoiceSessionState.IDLE -> "প্রস্তুত"
        VoiceSessionState.INITIALIZING -> "মাইক চালু হচ্ছে..."
        VoiceSessionState.LISTENING -> "শুনছে..."
        VoiceSessionState.SPEECH_DETECTED -> "কথা শনাক্ত হয়েছে..."
        VoiceSessionState.RECOGNIZING -> "বিশ্লেষণ হচ্ছে..."
        VoiceSessionState.VALIDATING -> "যাচাই হচ্ছে..."
        VoiceSessionState.EXECUTING -> "কমান্ড চলছে..."
        VoiceSessionState.RESPONDING -> "সম্পন্ন"
        VoiceSessionState.TTS_PLAYING -> "উত্তর শোনানো হচ্ছে..."
        VoiceSessionState.RESTART_DELAY -> "আবার শোনার অপেক্ষা..."
        VoiceSessionState.PAUSED -> "বিরতি"
        VoiceSessionState.STOPPED -> "বন্ধ"
        VoiceSessionState.ERROR -> "ত্রুটি"
    }

    val micButtonLabel = when {
        sessionState == VoiceSessionState.INITIALIZING -> "মাইক প্রস্তুত হচ্ছে... (বাতিল)"
        sessionState == VoiceSessionState.LISTENING -> "শুনছে... কথা বলুন (থামান)"
        sessionState == VoiceSessionState.SPEECH_DETECTED -> "কথা রেকর্ড হচ্ছে... (থামান)"
        sessionState == VoiceSessionState.RECOGNIZING -> "বিশ্লেষণ হচ্ছে... (বাতিল)"
        isAutoWaiting -> "এখনই বলুন (Barge-in)"
        longDictationMode -> "কথা যোগ করুন (Dictate)"
        else -> "মাইকে কথা বলুন"
    }

    AlertDialog(
        onDismissRequest = {
            dialogOpen = false
            stopMicSession(VoiceSessionState.STOPPED, explicitUserStop = true)
            onDismiss()
        },
        title = { Text("ভয়েস কমান্ড (Voice-First)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "বাংলা, Banglish বা English-এ বলুন বা লিখুন।",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "অবস্থা: $stateLabel (${sessionState.name})",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("voice_cmd_state")
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("bn-BD" to "বাংলা", "en-US" to "English", "auto" to "Auto").forEach { (tag, label) ->
                        FilterChip(
                            selected = selectedLangTag == tag,
                            onClick = {
                                val changed = selectedLangTag != tag
                                selectedLangTag = tag
                                // Synchronize active recognizer immediately when user switches language
                                if (changed && (isMicBusy || isAutoWaiting) && !userStoppedAuto && audioSessionManager?.isCallActive() != true) {
                                    requestMicAndListen(manualTap = false, reason = "LANGUAGE_SWITCH")
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("voice_lang_$tag")
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isMicBusy) {
                            stopMicSession(VoiceSessionState.STOPPED, explicitUserStop = true)
                        } else {
                            requestMicAndListen(manualTap = true, reason = if (isAutoWaiting) "BARGE_IN" else "MANUAL_TAP")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("voice_cmd_mic_button")
                ) {
                    Icon(if (isMicBusy) Icons.Filled.MicOff else Icons.Filled.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(micButtonLabel)
                }

                if (showAutoControls) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isPaused = sessionState == VoiceSessionState.PAUSED
                        OutlinedButton(
                            onClick = {
                                if (isPaused) {
                                    continuousLoop = true
                                    userStoppedAuto = false
                                    lifecyclePausedAuto = false
                                    requestMicAndListen(manualTap = true, reason = "USER_RESUME")
                                } else {
                                    stopMicSession(VoiceSessionState.PAUSED, explicitUserStop = true)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("voice_cmd_pause_resume_button")
                        ) {
                            Icon(
                                if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = if (isPaused) "পুনরায় চালু" else "বিরতি"
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPaused) "চালু" else "বিরতি")
                        }
                        OutlinedButton(
                            onClick = {
                                continuousLoop = false
                                stopMicSession(VoiceSessionState.STOPPED, explicitUserStop = true)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("voice_cmd_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "বন্ধ")
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }

                if (sessionState == VoiceSessionState.LISTENING || sessionState == VoiceSessionState.SPEECH_DETECTED) {
                    LinearProgressIndicator(
                        progress = { rmsNormalized.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .testTag("voice_cmd_rms_bar")
                    )
                }

                statusNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.testTag("voice_cmd_status")
                    )
                }

                if (partialText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_cmd_partial")
                    ) {
                        Text(
                            text = "শোনা যাচ্ছে (Partial): $partialText",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                errorMsg?.let { err ->
                    Text(
                        text = "ত্রুটি: $err",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("voice_cmd_error")
                    )
                }

                resultMsg?.let { res ->
                    Text(
                        text = res,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("voice_cmd_result")
                    )
                }

                // Place confirmation button immediately above the fold so users ALWAYS see parsed details & confirm CTA without scrolling!
                pendingConfirmText?.let { pending ->
                    Button(
                        onClick = {
                            val savedRec = pendingConfirmRec
                            val savedFromMic = pendingConfirmFromMic
                            if (savedRec != null) {
                                applyRecognitionOutcome(savedRec, confirmed = true, fromMic = savedFromMic)
                            } else {
                                applyOutcome(pending, confirmed = true, fromMic = savedFromMic)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("voice_cmd_confirm_button")
                    ) {
                        Text("হ্যাঁ, নিশ্চিত করুন ও চালান")
                    }
                }

                // One-tap alternate hypotheses when SpeechRecognizer returned multiple guesses
                if (alternateCandidates.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "আপনি কি এগুলোর কোনোটি বলেছেন?",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            alternateCandidates.forEach { alt ->
                                AssistChip(
                                    onClick = {
                                        commandText = alt
                                        errorMsg = null
                                        alternateCandidates = emptyList()
                                    },
                                    label = { Text(alt, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "রুট: ${audioSnap.activeRoute.labelBn} • কল: ${audioSnap.callState.labelBn} • AEC:${if (bargeInCaps.hasAcousticEchoCanceler) "✓" else "—"} NS:${if (bargeInCaps.hasNoiseSuppressor) "✓" else "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("voice_cmd_audio_route")
                )

                OutlinedTextField(
                    value = commandText,
                    onValueChange = {
                        commandText = it
                        pendingConfirmText = null
                        errorMsg = null
                    },
                    label = { Text("কমান্ড টেক্সট") },
                    placeholder = { Text("Camera close-up করো") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_cmd_input")
                )

                val displayTrace = activeTrace ?: lastTrace
                if (displayTrace != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_cmd_trace")
                    ) {
                        val confText = displayTrace.confidence?.let { "${(it * 100f).toInt()}%" } ?: "N/A"
                        val targetText = if (displayTrace.target.isNotBlank()) " • Target: ${displayTrace.target}" else ""
                        val restartText = if (displayTrace.restartReason.isNotBlank()) " • Loop: ${displayTrace.restartReason}" else ""
                        Text(
                            text = "#${displayTrace.sessionId} • ${displayTrace.detectedLanguage.ifBlank { "—" }} • নিশ্চয়তা: $confText • Intent: ${displayTrace.parsedIntent}$targetText • ${displayTrace.safetyStatus}$restartText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickExamples.forEach { sample ->
                        AssistChip(
                            onClick = {
                                commandText = sample
                                errorMsg = null
                                pendingConfirmText = null
                            },
                            label = { Text(sample, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("লম্বা গল্প ডিক্টেশন (থেমে বলুন)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = longDictationMode,
                        onCheckedChange = { enabled ->
                            longDictationMode = enabled
                            if (enabled) {
                                continuousLoop = false
                                statusNote = "লম্বা ডিক্টেশন চালু: কথা থেমে থেমে যোগ করুন, শেষে 'চালান' চাপুন।"
                            }
                        },
                        modifier = Modifier.testTag("voice_cmd_dictation_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("TTS উত্তর শোনাও", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = ttsResponseEnabled,
                        onCheckedChange = onToggleTtsResponse,
                        modifier = Modifier.testTag("voice_cmd_tts_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("কমান্ড শেষে আবার শুনুন (Auto)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = continuousLoop,
                        onCheckedChange = { enabled ->
                            continuousLoop = enabled
                            if (enabled) {
                                userStoppedAuto = false
                                lifecyclePausedAuto = false
                                consecutiveTransientErrors = 0
                                consecutiveValidationRejects = 0
                                if (!isMicBusy && !isAutoWaiting && pendingConfirmText == null) {
                                    requestMicAndListen(manualTap = true, reason = "AUTO_ENABLED")
                                }
                            } else {
                                stopMicSession(VoiceSessionState.STOPPED, explicitUserStop = true)
                            }
                        },
                        modifier = Modifier.testTag("voice_cmd_loop_switch")
                    )
                }

                if (commandHistory.isNotEmpty()) {
                    Text(
                        text = "সাম্প্রতিক কমান্ড (${commandHistory.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_cmd_history"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        commandHistory.take(4).forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (entry.success) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                    contentDescription = if (entry.success) "সফল" else "ব্যর্থ",
                                    tint = if (entry.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${entry.rawText} → ${entry.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { applyOutcome(commandText, confirmed = false, fromMic = false) },
                    enabled = commandText.isNotBlank(),
                    modifier = Modifier.testTag("voice_cmd_run_button")
                ) {
                    Text("চালান")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                dialogOpen = false
                stopMicSession(VoiceSessionState.STOPPED, explicitUserStop = true)
                onDismiss()
            }) {
                Text("বন্ধ করুন")
            }
        }
    )
}
