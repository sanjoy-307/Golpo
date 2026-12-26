package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.speech.SpeechRecognizer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.engine.VoiceCommandOutcome
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceCommandRecognizer
import com.example.engine.VoiceInputAdapter
import com.example.engine.VoiceRecognitionResult
import com.example.engine.VoiceSessionError
import com.example.ui.components.VoiceCommandDialog
import com.example.ui.theme.GolpokarTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarAutoVoiceAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private class FakeLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
        override val lifecycle: Lifecycle get() = registry
    }

    private class SessionHandle(
        val id: Int,
        val languageTag: String,
        val onListening: () -> Unit,
        val onSpeechDetected: () -> Unit,
        val onPartialResult: (String) -> Unit,
        val onProcessing: () -> Unit,
        val onDetailedResult: (VoiceRecognitionResult) -> Unit,
        val onStructuredError: ((VoiceSessionError) -> Unit)?,
        val onError: (String) -> Unit
    )

    private class ScriptableVoiceAdapter : VoiceInputAdapter {
        var available = true
        var startCount = 0
        var stopCount = 0
        var activeSessions = 0
        val history = mutableListOf<SessionHandle>()
        var current: SessionHandle? = null

        override fun isAvailable(): Boolean = available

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
        ) {}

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
            startCount++
            activeSessions = 1
            onStarting()
            val h = SessionHandle(
                id = startCount,
                languageTag = languageTag,
                onListening = onListening,
                onSpeechDetected = onSpeechDetected,
                onPartialResult = onPartialResult,
                onProcessing = onProcessing,
                onDetailedResult = onDetailedResult,
                onStructuredError = onStructuredError,
                onError = onError
            )
            history.add(h)
            current = h
            onListening()
        }

        override fun stop() {
            stopCount++
            activeSessions = 0
            current = null
        }
    }

    @Test
    fun `partial results never execute and stale session callbacks are strictly ignored`() {
        val adapter = ScriptableVoiceAdapter()
        val executed = mutableListOf<String>()
        val lifecycleOwner = FakeLifecycleOwner()

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                GolpokarTheme {
                    VoiceCommandDialog(
                        onDismiss = {},
                        voiceInputFactory = { _: Context -> adapter },
                        onExecuteRecognition = { rec, _ ->
                            val (res, trace) = VoiceCommandParser.evaluateRecognition(rec)
                            val ok = res.isSuccess
                            if (ok) executed.add(rec.topTranscript)
                            VoiceCommandOutcome(
                                success = ok,
                                message = if (ok) "OK" else (res.exceptionOrNull()?.message ?: "ERR"),
                                trace = trace.copy(executed = ok, safetyStatus = if (ok) "EXECUTED" else trace.safetyStatus)
                            )
                        }
                    )
                }
            }
        }

        // Toggle Auto ON -> immediately starts exactly 1 listener
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, adapter.startCount)
        assertEquals(1, adapter.activeSessions)

        val sessionA = adapter.history.first()
        composeRule.runOnIdle {
            sessionA.onSpeechDetected()
            sessionA.onPartialResult("নতুন প্রজেক্ট...")
            sessionA.onPartialResult("mute")
        }
        composeRule.waitForIdle()
        assertTrue("Partial results MUST NEVER execute commands!", executed.isEmpty())
        composeRule.onNodeWithTag("voice_cmd_partial").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voice_cmd_state").performScrollTo().assertTextContains("SPEECH_DETECTED", substring = true)

        // Language switch while active MUST restart recognizer with new language tag
        composeRule.onNodeWithTag("voice_lang_en-US").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(2, adapter.startCount)
        assertEquals("en-US", adapter.current?.languageTag)

        // Stale session A emits final result AFTER session B started -> MUST be ignored!
        val sessionB = adapter.current!!
        composeRule.runOnIdle {
            sessionA.onDetailedResult(VoiceRecognitionResult(listOf("mute করো"), floatArrayOf(0.95f), true, 6f, sessionId = sessionA.id))
        }
        composeRule.waitForIdle()
        assertTrue("Stale session A transcript leaked into session B!", executed.isEmpty())

        // Session B emits valid result twice with same sessionId -> MUST execute strictly ONCE!
        composeRule.runOnIdle {
            sessionB.onDetailedResult(VoiceRecognitionResult(listOf("lower the volume"), floatArrayOf(0.92f), true, 6f, sessionId = sessionB.id))
            sessionB.onDetailedResult(VoiceRecognitionResult(listOf("lower the volume"), floatArrayOf(0.92f), true, 6f, sessionId = sessionB.id))
        }
        composeRule.waitForIdle()
        assertEquals("Duplicate sessionId callback executed twice!", listOf("lower the volume"), executed)
    }

    @Test
    fun `transient errors and noise rejections recover with bounded retries while fatal errors halt immediately`() {
        val adapter = ScriptableVoiceAdapter()
        val executed = mutableListOf<String>()

        composeRule.setContent {
            GolpokarTheme {
                VoiceCommandDialog(
                    onDismiss = {},
                    voiceInputFactory = { _: Context -> adapter },
                    onExecuteRecognition = { rec, _ ->
                        val (res, trace) = VoiceCommandParser.evaluateRecognition(rec)
                        val ok = res.isSuccess
                        if (ok) executed.add(rec.topTranscript)
                        VoiceCommandOutcome(
                            success = ok,
                            message = if (ok) "OK" else (res.exceptionOrNull()?.message ?: "ERR"),
                            trace = trace.copy(executed = ok, safetyStatus = if (ok) "EXECUTED" else trace.safetyStatus)
                        )
                    }
                )
            }
        }

        // Enable Auto
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, adapter.startCount)

        // 1st noise rejection -> auto-loop MUST recover (NOT die!)
        composeRule.runOnIdle {
            adapter.current?.onDetailedResult(
                VoiceRecognitionResult(listOf("mute"), floatArrayOf(0.8f), speechDetected = false, peakRmsDb = -1f, sessionId = 1)
            )
        }
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()
        assertEquals("Auto-loop died on single noise rejection!", 2, adapter.startCount)
        assertTrue(executed.isEmpty())

        // 1st & 2nd transient ERROR_NO_MATCH -> recovers cleanly
        for (i in 1..2) {
            val s = adapter.current!!
            composeRule.runOnIdle {
                s.onStructuredError?.invoke(
                    VoiceSessionError(SpeechRecognizer.ERROR_NO_MATCH, "কথা স্পষ্ট শোনা যায়নি।", isTransientRecoverable = true)
                )
            }
            composeRule.mainClock.advanceTimeBy(1000L)
            composeRule.waitForIdle()
        }
        assertEquals(4, adapter.startCount)

        // 3rd consecutive transient error -> MUST pause honestly (no infinite retry loop!)
        val s3 = adapter.current!!
        composeRule.runOnIdle {
            s3.onStructuredError?.invoke(
                VoiceSessionError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "কোনো কথা শোনা যায়নি।", isTransientRecoverable = true)
            )
        }
        composeRule.mainClock.advanceTimeBy(3000L)
        composeRule.waitForIdle()
        assertEquals("Auto-loop failed to stop after 3 consecutive transient errors!", 4, adapter.startCount)
        composeRule.onNodeWithTag("voice_cmd_state").performScrollTo().assertTextContains("PAUSED", substring = true)

        // Resume -> emit fatal ERROR_AUDIO -> MUST halt immediately with ZERO retry!
        composeRule.onNodeWithTag("voice_cmd_pause_resume_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(5, adapter.startCount)
        val sFatal = adapter.current!!
        composeRule.runOnIdle {
            sFatal.onStructuredError?.invoke(
                VoiceSessionError(SpeechRecognizer.ERROR_AUDIO, "অডিও রেকর্ডিং ত্রুটি।", isTransientRecoverable = false)
            )
        }
        composeRule.mainClock.advanceTimeBy(3000L)
        composeRule.waitForIdle()
        assertEquals("Fatal ERROR_AUDIO must not auto-retry!", 5, adapter.startCount)
        composeRule.onNodeWithTag("voice_cmd_state").performScrollTo().assertTextContains("ERROR", substring = true)
    }

    @Test
    fun `lifecycle pause resumes auto loop stop stays stopped navigation halts loop and revoked permission stops safely`() {
        val adapter = ScriptableVoiceAdapter()
        val lifecycleOwner = FakeLifecycleOwner()

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                GolpokarTheme {
                    VoiceCommandDialog(
                        onDismiss = {},
                        voiceInputFactory = { _: Context -> adapter },
                        onExecuteRecognition = { rec, _ ->
                            val (res, trace) = VoiceCommandParser.evaluateRecognition(rec)
                            val ok = res.isSuccess
                            val stops = ok && rec.topTranscript.contains("export", true)
                            VoiceCommandOutcome(
                                success = ok,
                                message = if (ok) "OK" else "ERR",
                                trace = trace.copy(executed = ok),
                                stopsAutoLoop = stops
                            )
                        }
                    )
                }
            }
        }

        // Enable Auto
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, adapter.startCount)

        // Background -> pauses mic; Foreground -> resumes EXACTLY ONE listener
        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.waitForIdle()
        assertEquals(0, adapter.activeSessions)
        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.waitForIdle()
        assertEquals(2, adapter.startCount)
        assertEquals(1, adapter.activeSessions)

        // Explicit STOP -> background + foreground MUST NOT auto-restart!
        composeRule.onNodeWithTag("voice_cmd_stop_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, adapter.activeSessions)
        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.mainClock.advanceTimeBy(3000L)
        composeRule.waitForIdle()
        assertEquals("Mic restarted after explicit STOP!", 2, adapter.startCount)

        // Re-enable Auto, then command with stopsAutoLoop=true ("export") MUST halt loop immediately
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(3, adapter.startCount)
        composeRule.runOnIdle {
            adapter.current?.onDetailedResult(VoiceRecognitionResult(listOf("export"), floatArrayOf(0.95f), true, 6f, sessionId = 3))
        }
        composeRule.mainClock.advanceTimeBy(3000L)
        composeRule.waitForIdle()
        assertEquals("Navigation/Export command MUST stop auto-loop!", 3, adapter.startCount)
        composeRule.onNodeWithTag("voice_cmd_state").performScrollTo().assertTextContains("STOPPED", substring = true)

        // Revoke permission before ON_RESUME -> must fail cleanly without starting recognizer
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        composeRule.onNodeWithTag("voice_cmd_loop_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Revoked permission must never start SpeechRecognizer!", 3, adapter.startCount)
    }

    @Test
    fun `export import ambiguity and clear reset remove destructive negations are rejected`() {
        val amb = VoiceRecognitionResult(
            matches = listOf("export করো", "import করো"),
            confidences = floatArrayOf(0.60f, 0.54f),
            speechDetected = true,
            peakRmsDb = 5f
        )
        val (ambRes, ambTrace) = VoiceCommandParser.evaluateRecognition(amb)
        assertTrue("export vs import close conf must reject", ambRes.isFailure)
        assertEquals("REJECTED_AMBIGUOUS", ambTrace.safetyStatus)

        val negations = listOf(
            "project delete করো না",
            "scene remove করো না",
            "delete করো না",
            "clear না",
            "no clear",
            "no reset",
            "no overwrite",
            "no replace"
        )
        for (phrase in negations) {
            val (res, trace) = VoiceCommandParser.evaluateRecognition(
                VoiceRecognitionResult(listOf(phrase), floatArrayOf(0.96f))
            )
            assertTrue("Must reject negated phrase '$phrase'", res.isFailure)
            assertEquals("REJECTED_PARSER", trace.safetyStatus)
        }
        assertTrue(VoiceCommandRecognizer.isTransientErrorCode(SpeechRecognizer.ERROR_NO_MATCH))
        assertTrue(VoiceCommandRecognizer.isTransientErrorCode(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertTrue(!VoiceCommandRecognizer.isTransientErrorCode(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        assertTrue(!VoiceCommandRecognizer.isTransientErrorCode(SpeechRecognizer.ERROR_AUDIO))
        assertNotNull(VoiceCommandParser.extractTarget(VoiceCommandParser.parse("show scene two").getOrThrow()))
        println("AUTO_VOICE_SAFETY_OK | export_import=REJECTED_AMBIGUOUS negations=${negations.size}/8")
    }
}
