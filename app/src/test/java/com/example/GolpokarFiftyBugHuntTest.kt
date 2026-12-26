package com.example

import android.media.AudioManager
import androidx.lifecycle.Lifecycle
import com.example.ai.AiOrchestrator
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.LocalOfflineKeywordAdapter
import com.example.data.ProjectCodec
import com.example.data.StudioRepository
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.AudioFocusState
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioSessionController
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.FocusPurpose
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.TtsVoiceProvider
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.ui.components.VoiceLoopPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GolpokarFiftyBugHuntTest {

    // ===== VOICE & AUTO-MODE REGRESSION TESTS (V01–V38) =====

    @Test
    fun v04_repeatableCommandsNotBlockedByCriticalDuplicateSuppression() {
        assertTrue(VoiceLoopPolicy.isRepeatableCommand("add scene"))
        assertTrue(VoiceLoopPolicy.isRepeatableCommand("নতুন দৃশ্য"))
        assertTrue(VoiceLoopPolicy.isRepeatableCommand("undo"))
        assertTrue(VoiceLoopPolicy.isRepeatableCommand("redo"))
        assertTrue(VoiceLoopPolicy.isRepeatableCommand("volume up"))
        assertFalse(VoiceLoopPolicy.isCriticalDuplicateWord("undo"))
        assertFalse(VoiceLoopPolicy.isCriticalDuplicateWord("redo"))
        assertTrue(VoiceLoopPolicy.isCriticalDuplicateWord("delete scene"))
        assertTrue(VoiceLoopPolicy.isCriticalDuplicateWord("দৃশ্য মুছো"))
    }

    @Test
    fun v06_lifecyclePausePreservedAcrossOnPauseThenOnStop() {
        val afterPause = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_PAUSE,
            previousLifecyclePaused = false,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = true
        )
        assertTrue("ON_PAUSE must mark lifecyclePausedAuto=true", afterPause)

        // Android always calls ON_STOP right after ON_PAUSE with state already PAUSED
        val afterStop = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_STOP,
            previousLifecyclePaused = afterPause,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = false
        )
        assertTrue("ON_STOP must NOT overwrite lifecyclePausedAuto=true", afterStop)

        val afterResume = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_RESUME,
            previousLifecyclePaused = afterStop,
            continuousLoop = true,
            userStoppedAuto = false,
            wasAutoCycleActive = false
        )
        assertFalse("ON_RESUME clears lifecyclePausedAuto", afterResume)

        val explicitStopPause = VoiceLoopPolicy.nextLifecyclePausedAuto(
            event = Lifecycle.Event.ON_PAUSE,
            previousLifecyclePaused = false,
            continuousLoop = false,
            userStoppedAuto = true,
            wasAutoCycleActive = false
        )
        assertFalse("Explicit user stop must NOT auto-resume", explicitStopPause)
    }

    @Test
    fun v16_audioSessionIgnoresDuckDuringRecordingAndResetsOrRestoresProperly() {
        var duckCalled = false
        val controller = AudioSessionController().apply {
            onFocusDuck = { duckCalled = it }
        }
        assertTrue(controller.prepareFocusRequest(FocusPurpose.RECORDING))
        controller.onSystemFocusResult(FocusPurpose.RECORDING, granted = true)

        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse("Ducking must be ignored during active RECORDING", duckCalled)
        assertEquals(AudioFocusState.HELD, controller.snapshot.value.focusState)
        assertEquals(FocusPurpose.RECORDING, controller.snapshot.value.activePurpose)

        // Transient loss + user explicit stop -> GAIN must clear activePurpose
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        controller.markUserExplicitStop()
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(AudioFocusState.NONE, controller.snapshot.value.focusState)
        assertNull(controller.snapshot.value.activePurpose)

        // Duck-only during PLAYBACK -> GAIN must keep HELD focus
        controller.clearUserExplicitStop()
        assertTrue(controller.prepareFocusRequest(FocusPurpose.PLAYBACK))
        controller.onSystemFocusResult(FocusPurpose.PLAYBACK, granted = true)
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue("Playback should duck on CAN_DUCK", duckCalled)
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse("Playback should unduck on GAIN", duckCalled)
        assertEquals(AudioFocusState.HELD, controller.snapshot.value.focusState)
        assertEquals(FocusPurpose.PLAYBACK, controller.snapshot.value.activePurpose)
    }

    @Test
    fun v25_to_v31_voiceCommandParserHardening() {
        // V28: Banglish "sokal " must not be rejected by "kal" filter
        val sokal = VoiceCommandParser.parse("sokal background set koro")
        assertTrue("Expected morning background command, got $sokal", sokal.isSuccess)

        // V29: "songlap" dialogue prefix must be parsed safely as dialogue or rejected, never misrouted
        val songlap = VoiceCommandParser.parse("songlap আমি যাবো না")
        assertTrue(
            "Expected AddDialogue or failure for songlap, got $songlap",
            songlap.isFailure || songlap.getOrNull() is VoiceCommand.AddDialogue
        )

        // V25: Bangla half minute ("আধা মিনিটের গল্প")
        val halfMin = NaturalStoryPromptParser.parse("একটা বন্ধুত্বের আধা মিনিটের গল্প বানাও")
        assertEquals(0.5f, halfMin.config.storyLengthMinutes, 0.05f)

        // V30: SFX checked before Volume ("সাউন্ড এফেক্ট")
        val sfx = VoiceCommandParser.parse("সাউন্ড এফেক্ট বুম দাও")
        assertTrue("Expected SetSfx, got $sfx", sfx.getOrNull() is VoiceCommand.SetSfx)

        // V26: Unitless scene duration takes target value (5), not scene index (2)
        val dur = VoiceCommandParser.parse("দৃশ্য 2 এর দৈর্ঘ্য 5 করো")
        assertTrue("Expected SetSceneDuration, got $dur", dur.getOrNull() is VoiceCommand.SetSceneDuration)
        assertEquals(5f, (dur.getOrNull() as VoiceCommand.SetSceneDuration).seconds, 0.1f)

        // V31: Longest location match wins & substring false positives avoided
        val classroom = VoiceCommandParser.parse("classroom background set koro")
        assertEquals("classroom", (classroom.getOrNull() as? VoiceCommand.ChangeBackground)?.locationId)

        val jibon = VoiceCommandParser.parse("জীবন background set koro")
        assertTrue(
            "জীবন must not match বন/sundarban, got $jibon",
            (jibon.getOrNull() as? VoiceCommand.ChangeBackground)?.locationId != "sundarban"
        )

        val celebrate = VoiceCommandParser.parse("celebrate mood set koro")
        assertTrue(
            "celebrate must not match rat/night, got $celebrate",
            (celebrate.getOrNull() as? VoiceCommand.ChangeBackground)?.moodId != "night" &&
                (celebrate.getOrNull() as? VoiceCommand.SetWeather)?.moodId != "night"
        )

        // V27: Casual sentence containing substring verbs rejected
        val casual = VoiceCommandParser.parse("golden sunset house")
        assertTrue("Casual nouns without command verb should be rejected, got $casual", casual.isFailure)
    }

    @Test
    fun v32_to_v34_naturalStoryPromptParserFixes() {
        val punctMinutes = NaturalStoryPromptParser.parse("গল্প বানাও,দুই মিনিট")
        assertEquals(2.0f, punctMinutes.config.storyLengthMinutes, 0.1f)

        val classroom = NaturalStoryPromptParser.parse("একটা classroom গল্প বানাও")
        assertEquals("classroom", classroom.config.worldPreference)

        val jibon = NaturalStoryPromptParser.parse("জীবন নিয়ে গল্প বানাও")
        assertTrue(
            "জীবন must not map to sundarban/forest, got ${jibon.config.worldPreference}",
            jibon.config.worldPreference != "sundarban" && jibon.config.worldPreference != "forest"
        )

        val narration = NaturalStoryPromptParser.parse("ন্যারেশন ভিত্তিক গল্প বানাও")
        assertEquals("narration", narration.config.storytellerMode)
    }

    // ===== NON-VOICE REGRESSION TESTS (NV01–NV26) =====

    @Test
    fun nv08_parseWavDurationFromHeaderHandlesStandardPcmFormats() {
        val tts = TtsVoiceProvider(RuntimeEnvironment.getApplication())
        val tmpMono = File.createTempFile("test_mono", ".wav")
        val tmpStereo = File.createTempFile("test_stereo", ".wav")
        try {
            tmpMono.writeBytes(buildMinimalWav(sampleRate = 22050, channels = 1, bitsPerSample = 16, durationSamples = 44100))
            val durMono = tts.parseWavDurationFromHeader(tmpMono)
            assertNotNull(durMono)
            assertEquals(2.0f, durMono!!, 0.05f)

            tmpStereo.writeBytes(buildMinimalWav(sampleRate = 44100, channels = 2, bitsPerSample = 16, durationSamples = 44100))
            val durStereo = tts.parseWavDurationFromHeader(tmpStereo)
            assertNotNull(durStereo)
            assertEquals(1.0f, durStereo!!, 0.05f)
        } finally {
            tts.release()
            tmpMono.delete()
            tmpStereo.delete()
        }
    }

    @Test
    fun nv09_decodeWavRejectsNonPcmFloatFormat() {
        val tmpFloatWav = File.createTempFile("test_float", ".wav")
        try {
            tmpFloatWav.writeBytes(buildMinimalWav(audioFormat = 3, sampleRate = 22050, channels = 1, bitsPerSample = 32, durationSamples = 2205))
            val decoded = AudioMixRenderer.decodeWavToMonoFloat(tmpFloatWav, 22050)
            assertNull("IEEE float WAV (format 3) must not be mis-decoded as 16-bit PCM", decoded)
        } finally {
            tmpFloatWav.delete()
        }
    }

    @Test
    fun nv10_nv11_nv12_audioDspStabilityAndBounds() {
        // NV11: Ambient synthesis at 60s+ offset must remain finite and bounded
        listOf("birds", "river", "forest", "nature").forEach { amb ->
            val samples = AudioMixRenderer.generateAmbientFloatSamples(
                ambientId = amb,
                sampleCount = 4000,
                sampleRate = 22050,
                volume = 0.5f,
                startSampleOffset = 1_500_000L
            )
            assertEquals(4000, samples.size)
            samples.forEach { s ->
                assertTrue("Non-finite ambient sample for $amb", s.isFinite())
                assertTrue("Out-of-bounds ambient sample $s for $amb", abs(s) <= 1.01f)
            }
        }

        // NV12: Pitch-shift preserves length and keeps leading energy centered
        val tone = FloatArray(8000) { i -> kotlin.math.sin(2.0 * Math.PI * 300.0 * i / 22050.0).toFloat() * 0.6f }
        val shifted = AudioMixRenderer.applyPitchShiftPcm(tone, pitch = 1.25f, sampleRate = 22050)
        assertEquals(tone.size, shifted.size)
        val firstChunkPeak = shifted.take(500).maxOf { abs(it) }
        assertTrue("Pitch-shifted signal should not drop to near-silence at start: $firstChunkPeak", firstChunkPeak > 0.1f)

        // NV10: Resample cap fades tail cleanly to zero
        val longInput = FloatArray(22050 * 65) { 0.5f }
        val resampled = AudioMixRenderer.resampleLinear(longInput, srcRate = 22050, dstRate = 22050)
        assertEquals(22050 * 60, resampled.size)
        assertTrue("Tail must fade out near zero, got ${resampled.last()}", abs(resampled.last()) < 0.05f)
    }

    @Test
    fun nv13_nv14_nv15_timelineOverflowAndBanglaSyncBoundaries() {
        val ch = CharacterProfile(id = "ch1", name = "রাতুল")
        val longDl = DialogueLine(
            id = "dl1",
            speakerId = "ch1",
            text = "হ্যালো",
            audioPath = "/tmp/fake.wav",
            audioDurationSec = 10f
        )
        val sc = CartoonScene(
            id = "sc1",
            sceneNumber = 1,
            durationOverrideSec = 4f,
            locationId = "village",
            moodId = "noon",
            castIds = listOf("ch1"),
            dialogues = listOf(longDl)
        )
        val project = CartoonProject(id = "p1", name = "Test", characters = listOf(ch), scenes = listOf(sc))
        val tl = AuthoritativeTimelineBuilder.build(project)
        assertTrue("Overflowing clip must be reported in overlapCount", tl.overlapCount >= 1)

        // NV13: Empty dialogue scene with night mood must NOT produce false "happy/excited" mismatch
        val silentSc = CartoonScene(
            id = "sc2",
            sceneNumber = 2,
            locationId = "forest",
            moodId = "night",
            castIds = listOf("ch1"),
            dialogues = emptyList()
        )
        val silentProj = CartoonProject(id = "p2", name = "Silent", characters = listOf(ch), scenes = listOf(silentSc))
        val silentIssues = NarrationVisualSyncEngine.auditProjectAlignment(silentProj)
        assertTrue(
            "Empty dialogue scene must not warn about happy/excited mismatch: $silentIssues",
            silentIssues.none { it.issueBn.contains("happy", ignoreCase = true) }
        )

        // NV14: Bangla substring traps "ইতিহাস" != happy and "রাতুল" != night
        val trapSc = CartoonScene(
            id = "sc3",
            sceneNumber = 3,
            locationId = "school",
            moodId = "noon",
            castIds = listOf("ch1"),
            dialogues = listOf(DialogueLine(id = "dl3", speakerId = "ch1", text = "রাতুল ইতিহাস পড়ছে", emotion = "neutral"))
        )
        val trapProj = CartoonProject(id = "p3", name = "Trap", characters = listOf(ch), scenes = listOf(trapSc))
        val trapIssues = NarrationVisualSyncEngine.auditProjectAlignment(trapProj)
        assertTrue(
            "রাতুল ইতিহাস must not trigger false night/happy mismatch: $trapIssues",
            trapIssues.isEmpty()
        )
    }

    @Test
    fun nv16_nv18_nv19_firebaseProviderHelpers() {
        // NV16: Markdown fences stripped cleanly
        val fenced = "```json\n{\"title\":\"টেস্ট\"}\n```"
        assertEquals("{\"title\":\"টেস্ট\"}", FirebaseAiStoryProvider.stripMarkdownFences(fenced))

        // NV19: NaN falls back cleanly instead of surviving coerceIn
        assertEquals(0.25f, FirebaseAiStoryProvider.finiteIn(Double.NaN, 0.05f, 0.95f, 0.25f), 0.0001f)
        assertEquals(0.95f, FirebaseAiStoryProvider.finiteIn(5.0, 0.05f, 0.95f, 0.25f), 0.0001f)
        assertEquals(0.25f, FirebaseAiStoryProvider.finiteIn(Double.POSITIVE_INFINITY, 0.05f, 0.95f, 0.25f), 0.0001f)

        // NV18: Parenthetical annotation stripped & Bangla canonicalized
        val chars = listOf(
            CharacterProfile(id = "c1", name = "রহিম"),
            CharacterProfile(id = "c2", name = "সায়মা")
        )
        assertEquals("c1", FirebaseAiStoryProvider.findCharacterByName(chars, "রহিম (ছেলে)")?.id)
        assertEquals("c2", FirebaseAiStoryProvider.findCharacterByName(chars, "সা\u09AF\u09BCমা")?.id)
    }

    @Test
    fun nv20_writeExportTextDefaultsExtensionToTxt() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val repo = StudioRepository(ctx)
        val file = repo.writeExportText("notes", "hello")
        try {
            assertEquals("notes.txt", file.name)
            assertEquals("hello", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun nv21_buildSrtClampsSubtitleEndToAvoidOverlap() {
        val ch = CharacterProfile(id = "ch1", name = "ক")
        val sc = CartoonScene(
            id = "sc1",
            sceneNumber = 1,
            durationOverrideSec = 4f,
            castIds = listOf("ch1"),
            dialogues = listOf(
                DialogueLine(id = "d1", speakerId = "ch1", text = "প্রথম লাইন", audioDurationSec = 3.5f),
                DialogueLine(id = "d2", speakerId = "ch1", text = "দ্বিতীয় লাইন", audioDurationSec = 3.5f)
            )
        )
        val proj = CartoonProject(id = "p1", name = "SRT", characters = listOf(ch), scenes = listOf(sc))
        val srt = ProjectCodec.buildSrt(proj)
        val ranges = Regex("(\\d{2}:\\d{2}:\\d{2},\\d{3}) --> (\\d{2}:\\d{2}:\\d{2},\\d{3})")
            .findAll(srt)
            .map { parseSrtMs(it.groupValues[1]) to parseSrtMs(it.groupValues[2]) }
            .toList()
        assertEquals(2, ranges.size)
        assertTrue("SRT cues must not overlap: $ranges", ranges[0].second <= ranges[1].first)
        assertTrue("SRT cues must not exceed scene duration (4000ms): $ranges", ranges.last().second <= 4000L)
    }

    @Test
    fun nv22_aiOrchestratorDoesNotMisclassifyProse400AsNonRetryable() {
        val orchestrator = AiOrchestrator(LocalOfflineKeywordAdapter())
        assertFalse(
            "Prose mentioning '400 chars' must remain retryable",
            orchestrator.isNonRetryableError(IllegalStateException("prompt exceeds 400 chars timeout"))
        )
        assertTrue(
            "Explicit HTTP 400 must be non-retryable",
            orchestrator.isNonRetryableError(IllegalStateException("HTTP 400 bad request"))
        )
        assertTrue(
            "Explicit status 403 must be non-retryable",
            orchestrator.isNonRetryableError(IllegalStateException("status: 403"))
        )
    }

    private fun parseSrtMs(ts: String): Long {
        val p = ts.split(":", ",")
        return p[0].toLong() * 3_600_000L + p[1].toLong() * 60_000L + p[2].toLong() * 1_000L + p[3].toLong()
    }

    private fun buildMinimalWav(
        audioFormat: Int = 1,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        durationSamples: Int
    ): ByteArray {
        val blockAlign = channels * (bitsPerSample / 8)
        val byteRate = sampleRate * blockAlign
        val dataSize = durationSamples * blockAlign
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(audioFormat.toShort())
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign.toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray())
        buf.putInt(dataSize)
        return buf.array()
    }
}
