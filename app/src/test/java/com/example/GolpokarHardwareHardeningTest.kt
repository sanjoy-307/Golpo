package com.example

import android.app.Application
import android.media.AudioManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.engine.AudioFocusState
import com.example.engine.AudioRouteType
import com.example.engine.AudioSessionController
import com.example.engine.AudioSessionManager
import com.example.engine.CallState
import com.example.engine.FocusPurpose
import com.example.engine.TtsVoiceProvider
import com.example.ui.components.VoiceLoopPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * JVM/Robolectric regression tests for the hardened real-hardware integration layer.
 * NOTE: These verify state-machine, timeout, and lifecycle logic only — they do NOT
 * substitute for physical Android device execution of SpeechRecognizer, TTS, Bluetooth,
 * phone-call routing, or hardware MediaCodec.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GolpokarHardwareHardeningTest {

    @Test
    fun ttsSynthesisTimeoutScalesWithNarrationLengthAndCapsAt90s() {
        assertEquals(30_000L, TtsVoiceProvider.computeSynthesisTimeoutMs(0))
        assertEquals(30_000L, TtsVoiceProvider.computeSynthesisTimeoutMs(-50))
        assertEquals(48_000L, TtsVoiceProvider.computeSynthesisTimeoutMs(300))
        assertEquals(60_000L, TtsVoiceProvider.computeSynthesisTimeoutMs(500))
        assertEquals(90_000L, TtsVoiceProvider.computeSynthesisTimeoutMs(2_000))
    }

    @Test
    fun ttsProviderAttachesAudioSessionManagerWithoutCrashingAndCleansUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val sm = AudioSessionManager(app)
        val tts = TtsVoiceProvider(app)
        try {
            tts.attachAudioSessionManager(sm)
            tts.speakPreview("স্বাগতম", "Banglish", 1.0f, 1.0f)
            tts.stop()
            assertFalse(tts.isSpeaking.value)
        } finally {
            tts.release()
            sm.release()
        }
    }

    @Test
    fun lifecyclePausePreservesFlagAcrossPauseAndStopAndRespectsExplicitStop() {
        val pausedOnPause = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_PAUSE,
            previousLifecyclePaused = false,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = true
        )
        assertTrue(pausedOnPause)

        val pausedOnStop = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_STOP,
            previousLifecyclePaused = pausedOnPause,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = false
        )
        assertTrue(pausedOnStop)

        val clearedOnResume = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_RESUME,
            previousLifecyclePaused = pausedOnStop,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = false
        )
        assertFalse(clearedOnResume)

        val explicitStopNeverPauses = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_PAUSE,
            previousLifecyclePaused = false,
            continuousLoop = true,
            userStoppedAuto = true,
            wasAutoCycleActive = true
        )
        assertFalse(explicitStopNeverPauses)
    }

    @Test
    fun callInterruptionAndAudioFocusTransitionsRespectBluetoothAndUserStop() {
        val ctrl = AudioSessionController()
        var stopAllCalled = 0
        var lastRecoveryShouldResume: Boolean? = null
        val duckEvents = mutableListOf<Boolean>()
        var pausePermanent: Boolean? = null

        ctrl.onCallInterruptStopAll = { stopAllCalled++ }
        ctrl.onCallEndedRecovery = { shouldResume -> lastRecoveryShouldResume = shouldResume }
        ctrl.onFocusDuck = { duckEvents += it }
        ctrl.onFocusLostPause = { perm -> pausePermanent = perm }

        ctrl.setHasBluetoothPermission(true)
        ctrl.updateAvailableRoutes(hasBluetooth = true, hasWired = false, btRoutingActive = true)
        assertEquals(AudioRouteType.BLUETOOTH_HEADSET, ctrl.snapshot.value.activeRoute)

        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, granted = true)
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)

        // Microphone/RECORDING must NEVER be ducked by transient duck requests
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(emptyList<Boolean>(), duckEvents)
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)

        // Incoming phone call interrupts active recording
        ctrl.onCallStateChanged(CallState.RINGING)
        assertEquals(1, stopAllCalled)
        assertEquals(null, ctrl.snapshot.value.activePurpose)
        assertTrue(ctrl.snapshot.value.callInterruptedActiveSession)

        // Call ends -> eligible for recovery when user did NOT press Stop
        ctrl.onCallStateChanged(CallState.IDLE)
        assertEquals(true, lastRecoveryShouldResume)

        // PLAYBACK session DOES duck & regain cleanly
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        ctrl.onSystemFocusResult(FocusPurpose.PLAYBACK, granted = true)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(listOf(true), duckEvents)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf(true, false), duckEvents)
        assertEquals(AudioFocusState.HELD, ctrl.snapshot.value.focusState)

        // New session interrupted by permanent focus loss
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.PLAYBACK))
        ctrl.onSystemFocusResult(FocusPurpose.PLAYBACK, granted = true)
        ctrl.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(true, pausePermanent)
        assertEquals(AudioFocusState.LOST_PERMANENT, ctrl.snapshot.value.focusState)
        assertEquals(null, ctrl.snapshot.value.activePurpose)

        // If user explicitly stopped before call ended, NEVER auto-resume
        assertTrue(ctrl.prepareFocusRequest(FocusPurpose.RECORDING))
        ctrl.onSystemFocusResult(FocusPurpose.RECORDING, granted = true)
        ctrl.onCallStateChanged(CallState.IN_CALL)
        ctrl.markUserExplicitStop()
        ctrl.onCallStateChanged(CallState.IDLE)
        assertEquals(false, lastRecoveryShouldResume)
    }
}
