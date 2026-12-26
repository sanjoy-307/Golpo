package com.example.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor

enum class FocusPurpose {
    TTS,
    RECORDING,
    PLAYBACK,
    BARGE_IN
}

enum class AudioFocusState {
    NONE,
    HELD,
    LOST_TRANSIENT,
    LOST_TRANSIENT_DUCK,
    LOST_PERMANENT
}

enum class AudioRouteType(val labelBn: String) {
    SPEAKER("স্পিকার"),
    WIRED_HEADSET("তারযুক্ত হেডসেট"),
    BLUETOOTH_HEADSET("ব্লুটুথ হেডসেট"),
    EARPIECE("ইয়ারপিস")
}

enum class CallState(val labelBn: String) {
    IDLE("স্বাভাবিক"),
    RINGING("কল আসছে"),
    IN_CALL("কল চলছে")
}

data class AudioSessionSnapshot(
    val focusState: AudioFocusState = AudioFocusState.NONE,
    val activePurpose: FocusPurpose? = null,
    val activeRoute: AudioRouteType = AudioRouteType.SPEAKER,
    val hasBluetoothHeadset: Boolean = false,
    val hasWiredHeadset: Boolean = false,
    val callState: CallState = CallState.IDLE,
    val isDucked: Boolean = false,
    val btRoutingActive: Boolean = false,
    val lastEventBn: String = "",
    val hasBluetoothPermission: Boolean = false,
    val callInterruptedActiveSession: Boolean = false
)

/**
 * Pure, JVM-testable state machine for AudioFocus, TTS/recording conflict prevention,
 * Bluetooth/wired headset routing, and phone-call interruption/recovery.
 */
class AudioSessionController {
    private val lock = Any()
    private val _snapshot = MutableStateFlow(AudioSessionSnapshot())
    val snapshot: StateFlow<AudioSessionSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var userExplicitlyStopped: Boolean = false
    @Volatile
    private var interruptedByCall: Boolean = false
    @Volatile
    private var interruptedByFocusLoss: Boolean = false
    @Volatile
    private var activeVoiceSessionBeforeInterrupt: Boolean = false
    @Volatile
    private var activeTtsOrPlaybackBeforeInterrupt: Boolean = false
    @Volatile
    private var playbackActiveUnderTts: Boolean = false

    var onConflictStopTts: () -> Unit = {}
    var onFocusLostPause: (permanent: Boolean) -> Unit = {}
    var onFocusDuck: (ducked: Boolean) -> Unit = {}
    var onFocusRegained: (previousPurpose: FocusPurpose?) -> Unit = {}
    var onCallInterruptStopAll: (CallState) -> Unit = {}
    var onCallEndedRecovery: (shouldResumeVoice: Boolean) -> Unit = {}
    var onRouteChanged: (newRoute: AudioRouteType, duringActiveSession: Boolean) -> Unit = { _, _ -> }

    fun markUserExplicitStop() = synchronized(lock) {
        userExplicitlyStopped = true
        interruptedByCall = false
        interruptedByFocusLoss = false
        activeVoiceSessionBeforeInterrupt = false
        _snapshot.update { it.copy(callInterruptedActiveSession = false) }
    }

    fun clearUserExplicitStop() = synchronized(lock) {
        userExplicitlyStopped = false
    }

    fun setHasBluetoothPermission(granted: Boolean) = synchronized(lock) {
        _snapshot.update { it.copy(hasBluetoothPermission = granted) }
    }

    /**
     * Checks conflict rules and transitions internal focus ownership.
     * Returns false when request MUST be blocked (e.g., active phone call or TTS during recording).
     */
    fun prepareFocusRequest(purpose: FocusPurpose): Boolean {
        var shouldStopTts = false
        val allowed = synchronized(lock) {
            val cur = _snapshot.value
            if (cur.callState != CallState.IDLE) {
                _snapshot.update {
                    it.copy(lastEventBn = "ফোন কল চলায় অডিও চালু করা হয়নি (${cur.callState.labelBn})")
                }
                return@synchronized false
            }
            // Conflict rule: TTS/Playback must NEVER compete while RECORDING or BARGE_IN holds the mic
            if ((purpose == FocusPurpose.TTS || purpose == FocusPurpose.PLAYBACK) &&
                cur.activePurpose == FocusPurpose.RECORDING &&
                cur.focusState == AudioFocusState.HELD
            ) {
                _snapshot.update {
                    it.copy(lastEventBn = "রেকর্ডিং চলার সময় TTS/প্লেব্যাক ব্লক করা হয়েছে")
                }
                return@synchronized false
            }
            // Conflict rule: starting RECORDING or BARGE_IN stops active TTS immediately
            if ((purpose == FocusPurpose.RECORDING || purpose == FocusPurpose.BARGE_IN) &&
                (cur.activePurpose == FocusPurpose.TTS || cur.activePurpose == FocusPurpose.PLAYBACK)
            ) {
                shouldStopTts = true
            }
            if (purpose == FocusPurpose.RECORDING || purpose == FocusPurpose.BARGE_IN) {
                activeVoiceSessionBeforeInterrupt = true
                playbackActiveUnderTts = false
            } else if (purpose == FocusPurpose.TTS && cur.activePurpose == FocusPurpose.PLAYBACK && cur.focusState == AudioFocusState.HELD) {
                // Inline TTS preview running inside active video playback: remember PLAYBACK ownership!
                playbackActiveUnderTts = true
                activeTtsOrPlaybackBeforeInterrupt = true
            } else {
                if (purpose == FocusPurpose.PLAYBACK) playbackActiveUnderTts = false
                activeTtsOrPlaybackBeforeInterrupt = true
            }
            _snapshot.update {
                it.copy(
                    activePurpose = purpose,
                    lastEventBn = "${purpose.name} অডিও ফোকাস অনুরোধ করা হয়েছে"
                )
            }
            true
        }
        if (shouldStopTts) {
            onConflictStopTts()
        }
        return allowed
    }

    fun onSystemFocusResult(purpose: FocusPurpose, granted: Boolean) = synchronized(lock) {
        if (granted) {
            _snapshot.update {
                it.copy(
                    focusState = AudioFocusState.HELD,
                    activePurpose = purpose,
                    isDucked = false,
                    lastEventBn = "${purpose.name} অডিও ফোকাস সক্রিয়"
                )
            }
        } else {
            _snapshot.update {
                it.copy(
                    focusState = AudioFocusState.NONE,
                    activePurpose = if (it.activePurpose == purpose) null else it.activePurpose,
                    lastEventBn = "অন্য অডিও অ্যাপ চালু থাকায় ফোকাস পাওয়া যায়নি"
                )
            }
        }
    }

    fun abandonFocus(purpose: FocusPurpose? = null) = synchronized(lock) {
        val cur = _snapshot.value
        if (purpose == FocusPurpose.TTS && cur.activePurpose == FocusPurpose.TTS && playbackActiveUnderTts) {
            playbackActiveUnderTts = false
            _snapshot.update {
                it.copy(
                    focusState = AudioFocusState.HELD,
                    activePurpose = FocusPurpose.PLAYBACK,
                    isDucked = false,
                    lastEventBn = "TTS শেষে প্লেব্যাক ফোকাস অক্ষুণ্ণ রাখা হয়েছে"
                )
            }
            return@synchronized
        }
        if (purpose == null || cur.activePurpose == purpose) {
            if (purpose == FocusPurpose.RECORDING || purpose == FocusPurpose.BARGE_IN) {
                activeVoiceSessionBeforeInterrupt = false
            } else if (purpose == FocusPurpose.TTS || purpose == FocusPurpose.PLAYBACK) {
                activeTtsOrPlaybackBeforeInterrupt = false
                playbackActiveUnderTts = false
            } else {
                activeVoiceSessionBeforeInterrupt = false
                activeTtsOrPlaybackBeforeInterrupt = false
                playbackActiveUnderTts = false
            }
            _snapshot.update {
                it.copy(
                    focusState = AudioFocusState.NONE,
                    activePurpose = null,
                    isDucked = false
                )
            }
        }
    }

    fun handleAudioFocusChange(focusChange: Int) {
        var permanentLoss = false
        var notifyPause = false
        var notifyDuck: Boolean? = null
        var notifyRegain: FocusPurpose? = null
        var shouldRegain = false

        synchronized(lock) {
            val cur = _snapshot.value
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    interruptedByFocusLoss = true
                    permanentLoss = true
                    notifyPause = true
                    activeVoiceSessionBeforeInterrupt = false
                    activeTtsOrPlaybackBeforeInterrupt = false
                    _snapshot.update {
                        it.copy(
                            focusState = AudioFocusState.LOST_PERMANENT,
                            activePurpose = null,
                            isDucked = false,
                            lastEventBn = "অন্য অ্যাপ অডিও দখল করেছে — অডিও বন্ধ"
                        )
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    interruptedByFocusLoss = true
                    permanentLoss = false
                    notifyPause = true
                    val prevPurpose = cur.activePurpose
                    if (prevPurpose == FocusPurpose.PLAYBACK || prevPurpose == FocusPurpose.TTS) {
                        activeTtsOrPlaybackBeforeInterrupt = true
                    } else if (prevPurpose == FocusPurpose.RECORDING || prevPurpose == FocusPurpose.BARGE_IN) {
                        activeVoiceSessionBeforeInterrupt = true
                    }
                    _snapshot.update {
                        it.copy(
                            focusState = AudioFocusState.LOST_TRANSIENT,
                            isDucked = false,
                            lastEventBn = "অডিও ফোকাস সাময়িক স্থগিত"
                        )
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    // Never duck microphone/recording/barge-in sessions; only duck playback/TTS output.
                    if (cur.activePurpose == FocusPurpose.RECORDING || cur.activePurpose == FocusPurpose.BARGE_IN) {
                        _snapshot.update {
                            it.copy(
                                lastEventBn = "মাইক্রোফোন সক্রিয় থাকায় ডাকিং উপেক্ষা করা হয়েছে"
                            )
                        }
                    } else {
                        notifyDuck = true
                        _snapshot.update {
                            it.copy(
                                focusState = AudioFocusState.LOST_TRANSIENT_DUCK,
                                isDucked = true,
                                lastEventBn = "অন্য নোটিফিকেশনের জন্য ভলিউম কমানো হয়েছে"
                            )
                        }
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    val wasDucked = cur.isDucked
                    val wasInterrupted = interruptedByFocusLoss
                    val wasDuckedOnly = cur.focusState == AudioFocusState.LOST_TRANSIENT_DUCK && !wasInterrupted
                    val wasTransient = cur.focusState == AudioFocusState.LOST_TRANSIENT ||
                        cur.focusState == AudioFocusState.LOST_TRANSIENT_DUCK
                    interruptedByFocusLoss = false
                    notifyRegain = if (wasTransient && !wasDuckedOnly) cur.activePurpose else null
                    shouldRegain = wasInterrupted && wasTransient && !userExplicitlyStopped && cur.callState == CallState.IDLE
                    val keepHeld = (wasDuckedOnly && cur.activePurpose != null) ||
                        (wasTransient && cur.activePurpose != null && shouldRegain)
                    if (wasDucked) notifyDuck = false
                    _snapshot.update {
                        it.copy(
                            focusState = if (keepHeld) AudioFocusState.HELD else AudioFocusState.NONE,
                            activePurpose = if (wasTransient && !keepHeld) null else cur.activePurpose,
                            isDucked = false,
                            lastEventBn = "অডিও ফোকাস ফিরে পাওয়া গেছে"
                        )
                    }
                }
            }
        }

        if (notifyPause) onFocusLostPause(permanentLoss)
        notifyDuck?.let(onFocusDuck)
        if (shouldRegain) onFocusRegained(notifyRegain)
    }

    fun updateAvailableRoutes(hasBluetooth: Boolean, hasWired: Boolean, btRoutingActive: Boolean = false) {
        var changedRoute: AudioRouteType? = null
        var duringActive = false
        synchronized(lock) {
            val prev = _snapshot.value
            val nextRoute = when {
                hasBluetooth && (btRoutingActive || !hasWired) -> AudioRouteType.BLUETOOTH_HEADSET
                hasWired -> AudioRouteType.WIRED_HEADSET
                else -> AudioRouteType.SPEAKER
            }
            duringActive = prev.activePurpose != null
            val note = if (nextRoute != prev.activeRoute) {
                "অডিও রুট পরিবর্তিত: ${nextRoute.labelBn}"
            } else {
                prev.lastEventBn
            }
            _snapshot.update {
                it.copy(
                    hasBluetoothHeadset = hasBluetooth,
                    hasWiredHeadset = hasWired,
                    activeRoute = nextRoute,
                    btRoutingActive = btRoutingActive && hasBluetooth,
                    lastEventBn = note
                )
            }
            if (nextRoute != prev.activeRoute) {
                changedRoute = nextRoute
            }
        }
        changedRoute?.let { onRouteChanged(it, duringActive) }
    }

    fun onCallStateChanged(newState: CallState) {
        var interruptState: CallState? = null
        var recover = false
        var shouldResumeVoice = false

        synchronized(lock) {
            val prev = _snapshot.value
            if (prev.callState == newState) return
            when (newState) {
                CallState.RINGING, CallState.IN_CALL -> {
                    val hadSession = prev.activePurpose != null || activeVoiceSessionBeforeInterrupt || activeTtsOrPlaybackBeforeInterrupt
                    if (hadSession && !userExplicitlyStopped) {
                        interruptedByCall = true
                    }
                    interruptState = newState
                    _snapshot.update {
                        it.copy(
                            callState = newState,
                            focusState = AudioFocusState.LOST_TRANSIENT,
                            activePurpose = null,
                            callInterruptedActiveSession = interruptedByCall,
                            lastEventBn = "ফোন কল (${newState.labelBn}) — ভয়েস/TTS স্থগিত ও মাইক মুক্ত"
                        )
                    }
                }
                CallState.IDLE -> {
                    shouldResumeVoice = interruptedByCall && !userExplicitlyStopped
                    interruptedByCall = false
                    activeVoiceSessionBeforeInterrupt = false
                    activeTtsOrPlaybackBeforeInterrupt = false
                    recover = true
                    _snapshot.update {
                        it.copy(
                            callState = CallState.IDLE,
                            focusState = AudioFocusState.NONE,
                            callInterruptedActiveSession = false,
                            lastEventBn = if (shouldResumeVoice) {
                                "কল শেষ — ভয়েস সেশন নিরাপদে পুনরুদ্ধারযোগ্য"
                            } else {
                                "কল শেষ — ব্যবহারকারীর নির্দেশ না থাকায় স্বয়ংক্রিয়ভাবে চালু হয়নি"
                            }
                        )
                    }
                }
            }
        }

        interruptState?.let(onCallInterruptStopAll)
        if (recover) onCallEndedRecovery(shouldResumeVoice)
    }

    fun setRouteFallbackSpeaker(noteBn: String = "স্পিকার রুটে ফিরে গেছে") {
        var changed = false
        var active = false
        synchronized(lock) {
            val cur = _snapshot.value
            changed = cur.activeRoute != AudioRouteType.SPEAKER || cur.btRoutingActive
            active = cur.activePurpose != null
            _snapshot.update {
                it.copy(
                    activeRoute = AudioRouteType.SPEAKER,
                    btRoutingActive = false,
                    lastEventBn = noteBn
                )
            }
        }
        if (changed) onRouteChanged(AudioRouteType.SPEAKER, active)
    }
}

/**
 * Real Android AudioManager wrapper providing:
 * 1. AudioFocus request/abandon (API 26+ AudioFocusRequest, legacy <26)
 * 2. Bluetooth / wired headset detection + communication routing (API 31+ setCommunicationDevice, legacy SCO <31)
 * 3. Play-policy-safe phone-call interruption detection via AudioManager.OnModeChangedListener
 *    (plus optional TelephonyCallback ONLY when READ_PHONE_STATE is already granted — never forces invasive permission prompts).
 */
class AudioSessionManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val telephonyManager = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { runnable -> mainHandler.post(runnable) }

    val controller = AudioSessionController()
    val snapshot: StateFlow<AudioSessionSnapshot> = controller.snapshot

    private var activeFocusRequest: AudioFocusRequest? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var modeListener: Any? = null
    private var telephonyCallback: Any? = null
    private var legacyScoStarted = false
    private var released = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        controller.handleAudioFocusChange(change)
    }

    init {
        registerRouteMonitor()
        registerCallStateMonitor()
        refreshAudioDevices()
        refreshCallStateNow()
    }

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasReadPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun requestFocus(purpose: FocusPurpose): Boolean {
        if (released) return false
        refreshCallStateNow()
        if (!controller.prepareFocusRequest(purpose)) return false
        val am = audioManager ?: run {
            // Headless JVM / missing AudioManager — report actual state truthfully (no false grant).
            controller.onSystemFocusResult(purpose, false)
            return false
        }
        val usage = when (purpose) {
            FocusPurpose.TTS -> AudioAttributes.USAGE_ASSISTANT
            FocusPurpose.RECORDING, FocusPurpose.BARGE_IN -> AudioAttributes.USAGE_VOICE_COMMUNICATION
            FocusPurpose.PLAYBACK -> AudioAttributes.USAGE_MEDIA
        }
        val contentType = when (purpose) {
            FocusPurpose.TTS, FocusPurpose.RECORDING, FocusPurpose.BARGE_IN -> AudioAttributes.CONTENT_TYPE_SPEECH
            FocusPurpose.PLAYBACK -> AudioAttributes.CONTENT_TYPE_MUSIC
        }
        val focusGain = when (purpose) {
            FocusPurpose.TTS -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            // Use AUDIOFOCUS_GAIN_TRANSIENT (not EXCLUSIVE) so Google RecognitionService doesn't fight our app on Android 12+
            FocusPurpose.RECORDING, FocusPurpose.BARGE_IN -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            FocusPurpose.PLAYBACK -> AudioManager.AUDIOFOCUS_GAIN
        }
        val result = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                activeFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                val attrs = AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(contentType)
                    .build()
                val req = AudioFocusRequest.Builder(focusGain)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                activeFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                val stream = when (purpose) {
                    FocusPurpose.TTS, FocusPurpose.RECORDING, FocusPurpose.BARGE_IN -> AudioManager.STREAM_VOICE_CALL
                    FocusPurpose.PLAYBACK -> AudioManager.STREAM_MUSIC
                }
                am.requestAudioFocus(focusChangeListener, stream, focusGain)
            }
        } catch (_: Exception) {
            AudioManager.AUDIOFOCUS_REQUEST_FAILED
        }
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        controller.onSystemFocusResult(purpose, granted)
        return granted
    }

    @Suppress("DEPRECATION")
    fun abandonFocus(purpose: FocusPurpose? = null) {
        val currentOwner = snapshot.value.activePurpose
        // Guard system AudioFocus abandonment so closing a mic/TTS request never kills another owner's active focus!
        controller.abandonFocus(purpose)
        val ownerAfter = snapshot.value.activePurpose
        if (ownerAfter != null && purpose != null && ownerAfter != purpose) return
        val shouldAbandonSystem = purpose == null || currentOwner == null || currentOwner == purpose
        if (!shouldAbandonSystem) return
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                activeFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                activeFocusRequest = null
            } else {
                am.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Exception) {}
    }

    fun isCallActive(): Boolean {
        refreshCallStateNow()
        return snapshot.value.callState != CallState.IDLE
    }

    private fun mapAudioModeToCallState(mode: Int): CallState {
        val snap = snapshot.value
        val ownCommSession = snap.btRoutingActive ||
            snap.activePurpose == FocusPurpose.RECORDING ||
            snap.activePurpose == FocusPurpose.BARGE_IN
        return when (mode) {
            AudioManager.MODE_RINGTONE -> CallState.RINGING
            AudioManager.MODE_IN_CALL -> CallState.IN_CALL
            AudioManager.MODE_IN_COMMUNICATION -> if (ownCommSession) CallState.IDLE else CallState.IN_CALL
            else -> CallState.IDLE
        }
    }

    private fun handleCallStateObservation(mappedState: CallState) {
        if (mappedState != CallState.IDLE && snapshot.value.btRoutingActive) {
            clearCommunicationRoute()
        }
        controller.onCallStateChanged(mappedState)
    }

    fun refreshCallStateNow() {
        val am = audioManager ?: return
        val modeState = try {
            mapAudioModeToCallState(am.mode)
        } catch (_: Exception) {
            CallState.IDLE
        }
        handleCallStateObservation(modeState)
    }

    fun refreshAudioDevices() {
        val btPerm = hasBluetoothConnectPermission()
        controller.setHasBluetoothPermission(btPerm)
        val am = audioManager ?: return
        try {
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS or AudioManager.GET_DEVICES_INPUTS)
            // Only count mic-capable Bluetooth communication headsets (exclude output-only A2DP / BLE speakers!)
            val hasBt = devices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
            val hasWired = devices.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            val btActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val comm = am.communicationDevice
                comm != null && (
                    comm.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        comm.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    )
            } else {
                legacyScoStarted
            }
            controller.updateAvailableRoutes(hasBt, hasWired, btActive)
        } catch (_: Exception) {
            controller.setRouteFallbackSpeaker("অডিও ডিভাইস শনাক্ত করা যায়নি — স্পিকার ব্যবহার হচ্ছে")
        }
    }

    /**
     * Prefers Bluetooth mic/headset when connected and permitted, otherwise wired headset,
     * falling back safely to built-in speaker.
     */
    @Suppress("DEPRECATION")
    fun activatePreferredCommunicationRoute(): AudioRouteType {
        val am = audioManager ?: return AudioRouteType.SPEAKER
        refreshAudioDevices()
        val snap = snapshot.value
        if (!snap.hasBluetoothHeadset || !hasBluetoothConnectPermission()) {
            return if (snap.hasWiredHeadset) AudioRouteType.WIRED_HEADSET else AudioRouteType.SPEAKER
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val btComm = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (btComm != null && am.setCommunicationDevice(btComm)) {
                    controller.updateAvailableRoutes(true, snap.hasWiredHeadset, btRoutingActive = true)
                    AudioRouteType.BLUETOOTH_HEADSET
                } else {
                    clearCommunicationRoute()
                    if (snap.hasWiredHeadset) AudioRouteType.WIRED_HEADSET else AudioRouteType.SPEAKER
                }
            } else {
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
                legacyScoStarted = true
                controller.updateAvailableRoutes(true, snap.hasWiredHeadset, btRoutingActive = true)
                AudioRouteType.BLUETOOTH_HEADSET
            }
        } catch (_: SecurityException) {
            controller.setRouteFallbackSpeaker("Bluetooth অনুমতি নেই — স্পিকার ব্যবহার হচ্ছে")
            AudioRouteType.SPEAKER
        } catch (_: Exception) {
            controller.setRouteFallbackSpeaker("Bluetooth সংযোগ ব্যর্থ — স্পিকার ব্যবহার হচ্ছে")
            AudioRouteType.SPEAKER
        }
    }

    @Suppress("DEPRECATION")
    fun clearCommunicationRoute() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else if (legacyScoStarted) {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
                legacyScoStarted = false
            }
        } catch (_: Exception) {}
        refreshAudioDevices()
    }

    private fun registerRouteMonitor() {
        val am = audioManager ?: return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                refreshAudioDevices()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val removedBtComm = removedDevices?.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                } == true
                val prevRoute = snapshot.value.activeRoute
                val wasBtRouting = snapshot.value.btRoutingActive
                refreshAudioDevices()
                if (removedBtComm && (prevRoute == AudioRouteType.BLUETOOTH_HEADSET || wasBtRouting)) {
                    clearCommunicationRoute()
                }
            }
        }
        try {
            am.registerAudioDeviceCallback(cb, mainHandler)
            deviceCallback = cb
        } catch (_: Exception) {}
    }

    private fun registerCallStateMonitor() {
        val am = audioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am != null) {
            try {
                val listener = AudioManager.OnModeChangedListener { mode ->
                    handleCallStateObservation(mapAudioModeToCallState(mode))
                }
                am.addOnModeChangedListener(mainExecutor, listener)
                modeListener = listener
            } catch (_: Exception) {}
        }

        // Optional precision enhancement ONLY when READ_PHONE_STATE is already granted (never forced)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyManager != null && hasReadPhoneStatePermission()) {
            try {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        val mapped = when (state) {
                            TelephonyManager.CALL_STATE_RINGING -> CallState.RINGING
                            TelephonyManager.CALL_STATE_OFFHOOK -> CallState.IN_CALL
                            else -> CallState.IDLE
                        }
                        handleCallStateObservation(mapped)
                    }
                }
                telephonyManager.registerTelephonyCallback(mainExecutor, cb)
                telephonyCallback = cb
            } catch (_: SecurityException) {
            } catch (_: Exception) {}
        }
    }

    fun release() {
        if (released) return
        released = true
        abandonFocus()
        clearCommunicationRoute()
        val am = audioManager
        try {
            deviceCallback?.let { am?.unregisterAudioDeviceCallback(it) }
        } catch (_: Exception) {}
        deviceCallback = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am != null) {
            try {
                (modeListener as? AudioManager.OnModeChangedListener)?.let {
                    am.removeOnModeChangedListener(it)
                }
            } catch (_: Exception) {}
        }
        modeListener = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyManager != null) {
            try {
                (telephonyCallback as? TelephonyCallback)?.let {
                    telephonyManager.unregisterTelephonyCallback(it)
                }
            } catch (_: Exception) {}
        }
        telephonyCallback = null
    }
}
