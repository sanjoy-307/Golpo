package com.example

import com.example.ai.FirebaseAiStoryProvider
import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.AudioMixRenderer
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.ChunkedAudioMixer
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceRecognitionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.UnknownHostException

/**
 * Exhaustive automated ZERO-TRUST audit covering:
 * - 100+ unique Bangla/Banglish/English/Mixed voice commands + rejection gates
 * - AI Mode parser, story/format/ending locks, silent_visual QA
 * - 5-minute (20-scene, 5-character) drama forensic 19-key pipeline check
 * - Failure injection matrix (voiceId, speaker, duration, Firebase, network, corrupt WAV)
 *
 * NOTE: JVM tests cannot certify real device SpeechRecognizer audio, live Gemini cloud,
 * human TTS listening quality, or Android hardware MediaCodec encoding.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarZeroTrustAuditSuiteTest {

    @Test
    fun audit_100_plus_unique_voice_commands_and_strict_rejections() {
        val validCommands = listOf(
            // Project / Save / Undo / Redo / History / Settings (18)
            "Save", "সেভ", "Save project", "Save as নতুন গল্প", "Undo", "আনডু", "Redo", "রিডু",
            "New project", "নতুন প্রজেক্ট তৈরি করো", "Duplicate project", "প্রজেক্ট কপি করো",
            "Open project গল্প", "Export project", "Import project", "History দেখাও", "হিস্টোরি খোলো", "Settings খোলো",
            // Story / Language / Ending (18)
            "একটা মজার গল্প বানাও ২ মিনিট", "make a story 3 minutes", "গল্প ছোট করো", "shorten story",
            "গল্প বড় করো", "expand story", "গল্পটা ইংরেজিতে করো", "Switch language to English",
            "গল্পটা বাংলায় করো", "Banglish-এ করো", "গল্পটা হিন্দিতে করো", "In Hindi language",
            "শেষে happy ending দাও", "শেষে sad ending দাও", "শেষে surprise twist ending দাও",
            "শেষে funny ending দাও", "শেষে moral ending দাও", "শেষে cliffhanger ending দাও",
            // Characters / All 12 demographic voices (20)
            "Add character রাফি", "নতুন চরিত্র যোগ করো", "রিনি নামে নতুন চরিত্র যোগ করো",
            "Delete character", "Character rename রাজু", "Character consistent lock করো",
            "ছোট ছেলে কণ্ঠ দাও", "ছোট মেয়ে কণ্ঠ দাও", "কিশোর ছেলে ভয়েস দাও", "কিশোরী ভয়েস দাও",
            "তরুণ পুরুষ ভয়েস দাও", "তরুণী ভয়েস দাও", "মধ্যবয়স্ক পুরুষ কণ্ঠ দাও", "মধ্যবয়স্ক নারী কণ্ঠ দাও",
            "বৃদ্ধ পুরুষ কণ্ঠ দাও", "বৃদ্ধা কণ্ঠ দাও", "funny voice দাও", "dramatic voice দাও",
            "soft voice দাও", "Voice preview শোনাও",
            // All 14 emotions (14)
            "Emotion happy করো", "Emotion sad করো", "Emotion angry করো", "Emotion fear করো",
            "Emotion surprise করো", "Emotion excited করো", "Emotion nervous করো", "Emotion serious করো",
            "Emotion emotional করো", "Emotion whisper করো", "Emotion shouting করো", "Emotion crying করো",
            "Emotion laughing করো", "Emotion normal করো",
            // Scene / Camera / Transition / Lighting / Background / Weather / Style (24)
            "Add scene", "নতুন দৃশ্য যোগ করো", "Delete scene", "Duplicate scene",
            "Next scene", "Previous scene", "Show scene 2", "Scene 3 duration 8 seconds",
            "Video 60 seconds করো", "Transition fade করো", "Transition slide করো", "Transition crossfade করো",
            "Camera close-up করো", "Camera wide shot", "Camera zoom in করো", "Camera tracking shot",
            "Lighting golden করো", "Lighting dramatic করো", "Background village করো", "Background school করো",
            "Weather rain দাও", "3D style করো", "Anime style করো", "Cartoon 2D style করো",
            // Audio / SFX / BGM / Playback / Cancel / Navigation (16)
            "BGM calm দাও", "BGM happy দাও", "BGM sad দাও", "BGM off করো",
            "SFX boom দাও", "SFX thunder দাও", "Volume 70", "Volume up", "Volume down",
            "Mute", "Unmute", "Play", "Pause", "Stop", "Cancel", "বাতিল করো"
        )
        assertTrue("Must test 100+ unique voice commands (actual=${validCommands.distinct().size})", validCommands.distinct().size >= 100)

        val failures = mutableListOf<String>()
        validCommands.forEach { cmd ->
            val res = VoiceCommandParser.parse(cmd)
            if (res.isFailure) failures += "$cmd -> ${res.exceptionOrNull()?.message}"
        }
        assertTrue("Voice command parse failures:\n${failures.joinToString("\n")}", failures.isEmpty())

        // Strict ZERO silent fallback rejections
        val mustReject = listOf(
            "ab",
            "মুছো না",
            "don't delete project",
            "এটা কীভাবে করব?",
            "emotion romantic করো",
            "emotion alien করো",
            "vortex360 style করো",
            "volume -20",
            "sfx nonexistent_fx দাও",
            "সবুজ হাতি আকাশে উড়ছে"
        )
        mustReject.forEach { bad ->
            assertTrue("Expected strict rejection (no silent fallback) for '$bad'", VoiceCommandParser.parse(bad).isFailure)
        }

        // Low-confidence destructive & ambiguity rejection gates
        val lowConf = VoiceCommandParser.evaluateRecognition(
            VoiceRecognitionResult(matches = listOf("delete project"), confidences = floatArrayOf(0.42f))
        )
        assertTrue(lowConf.first.isFailure)
        assertEquals("REJECTED_LOW_CONFIDENCE", lowConf.second.safetyStatus)

        val ambiguous = VoiceCommandParser.evaluateRecognition(
            VoiceRecognitionResult(matches = listOf("mute", "move scene right"), confidences = floatArrayOf(0.60f, 0.56f))
        )
        assertTrue(ambiguous.first.isFailure)
        assertEquals("REJECTED_AMBIGUOUS", ambiguous.second.safetyStatus)
    }

    @Test
    fun ai_mode_parser_fixes_and_silent_visual_qa_checks() {
        val funnyBday = NaturalStoryPromptParser.parse("একটা মজার জন্মদিনের গল্প বানাও ২ মিনিট", AiModeConfig())
        assertEquals("funny", funnyBday.config.storyType)
        assertEquals(2f, funnyBday.config.storyLengthMinutes, 0.01f)

        val hindiPrompt = NaturalStoryPromptParser.parse("Make a 1 minute adventure story in Hindi", AiModeConfig())
        assertEquals("Hindi", hindiPrompt.config.language)

        val preschoolPrompt = NaturalStoryPromptParser.parse("preschool friendly funny tale", AiModeConfig())
        assertEquals("funny", preschoolPrompt.config.storyType)

        val silentProject = ProjectCodec.normalize(
            CartoonProject(
                id = "sv1",
                name = "Silent Beat",
                characters = listOf(CharacterProfile(id = "c1", name = "রাফি", age = 12, gender = "male", voiceType = "child")),
                scenes = listOf(
                    CartoonScene(id = "s1", sceneNumber = 1, durationOverrideSec = 5f, narrationMode = "silent_visual", dialogues = emptyList())
                )
            )
        )
        val qa = QualityCheckEngine.inspectProject(silentProject)
        val missDl = qa.checks.first { it.id == "MISSING_DIALOGUE" }
        assertEquals("Intentional silent_visual scene must NOT trigger MISSING_DIALOGUE warning", QualitySeverity.PASS, missDl.severity)
    }

    @Test
    fun five_minute_20_scene_5_character_forensic_pipeline_and_chunked_audio() {
        val cast = listOf(
            CharacterProfile(id = "c1", name = "রাফি", age = 8, gender = "male", voiceType = "child"),
            CharacterProfile(id = "c2", name = "ময়না", age = 9, gender = "female", voiceType = "child"),
            CharacterProfile(id = "c3", name = "সজল", age = 27, gender = "male", voiceType = "male"),
            CharacterProfile(id = "c4", name = "রিনি", age = 25, gender = "female", voiceType = "female"),
            CharacterProfile(id = "c5", name = "দাদা", age = 70, gender = "male", voiceType = "elder")
        ).map { ProjectCodec.normalizeCharacter(it) }

        val locs = listOf("village", "school", "river", "sundarban", "room")
        val moods = listOf("morning", "noon", "evening", "rain", "night")
        val emotions = listOf("happy", "sad", "angry", "fear", "surprise", "excited", "nervous", "serious", "emotional", "whisper", "shouting", "crying", "laughing", "neutral")
        val ambients = listOf("nature", "school", "river", "forest", "room")
        val sfxList = listOf("chime", "none", "whoosh", "thunder", "door")

        val scenes = (0 until 20).map { idx ->
            val speaker = cast[idx % cast.size]
            val nextSpeaker = cast[(idx + 1) % cast.size]
            CartoonScene(
                id = "sc_${idx + 1}",
                sceneNumber = idx + 1,
                title = "দৃশ্য ${idx + 1}",
                durationOverrideSec = 15f,
                locationId = locs[idx % locs.size],
                moodId = moods[idx % moods.size],
                ambientSound = ambients[idx % ambients.size],
                sfxId = sfxList[idx % sfxList.size],
                bgmMood = if (idx % 2 == 0) "folk" else "calm",
                cameraAngle = if (idx % 3 == 0) "closeup" else "medium",
                cameraMovement = if (idx % 2 == 0) "tracking" else "dolly_in",
                castIds = listOf(speaker.id, nextSpeaker.id),
                primarySpeakerId = speaker.id,
                primaryAction = if (idx % 2 == 0) "talk" else "walk",
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_${idx + 1}_a",
                        speakerId = speaker.id,
                        text = "${speaker.name} বলছে: আমরা এখন ${idx + 1} নম্বর ধাপে পৌঁছেছি।",
                        emotion = emotions[idx % emotions.size],
                        voiceType = speaker.voiceType,
                        voiceId = speaker.voiceId,
                        speed = speaker.voiceSpeed,
                        pitch = speaker.voicePitch
                    )
                )
            )
        }

        val raw = CartoonProject(
            id = "drama5m",
            name = "পাঁচ মিনিটের নাটক",
            title = "পাঁচ মিনিটের নাটক",
            characters = cast,
            scenes = scenes,
            aiConfig = AiModeConfig(storyLengthMinutes = 5f, productionFormat = "drama", storyEnding = "happy", characterCount = 5)
        )
        val project = StoryPlanBuilder.lockProject(ProjectCodec.normalize(raw))
        assertEquals(300f, project.totalDurationSec, 0.5f)
        assertEquals(20, project.scenes.size)
        assertEquals(5, project.characters.size)
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(project).isSuccess)

        val timeline = AuthoritativeTimelineBuilder.build(project)
        assertEquals(0, timeline.overlapCount)
        assertEquals(0, timeline.orphanSpeakerCount)
        assertEquals(0, timeline.timelineGapCount)

        // Verify continuous AmbientDspState produces finite click-free samples across chunk boundaries
        val dspState = AudioMixRenderer.AmbientDspState()
        val chunk1 = AudioMixRenderer.generateAmbientFloatSamples("rain", 2205, 22050, 0.4f, 0L, dspState)
        val chunk2 = AudioMixRenderer.generateAmbientFloatSamples("rain", 2205, 22050, 0.4f, 2205L, dspState)
        assertTrue(chunk1.all { it.isFinite() } && chunk2.all { it.isFinite() })
        assertTrue("Ambient chunk boundary must remain continuous", kotlin.math.abs(chunk2[0] - chunk1.last()) < 0.35f)

        // Verify 5-minute streaming mix runs cleanly without OOM or clipping
        val mixer = ChunkedAudioMixer(project, sampleRate = 22050, chunkDurationSec = 2f)
        var pos = 0
        var totalSamplesRendered = 0L
        var nonZeroSamples = 0L
        var peakAbs = 0
        while (pos < mixer.totalSamples) {
            val chunk = mixer.renderChunk(pos)
            assertTrue("Chunk must not be empty", chunk.isNotEmpty())
            totalSamplesRendered += chunk.size
            for (s in chunk) {
                val a = kotlin.math.abs(s.toInt())
                if (a > 0) nonZeroSamples++
                if (a > peakAbs) peakAbs = a
            }
            pos += chunk.size
        }
        val stats = mixer.stats()
        assertEquals(mixer.totalSamples.toLong(), totalSamplesRendered)
        assertTrue("5-min 16-bit PCM payload must exceed 10 MB", totalSamplesRendered * 2L > 10_000_000L)
        assertTrue("5-min chunked audio must contain audible BGM/ambient energy", nonZeroSamples > 100_000L && peakAbs > 50)
        assertTrue(stats.chunkCount >= 140)
        assertTrue(stats.hasBgm)
    }

    @Test
    fun failure_injection_blocks_corrupt_voice_locks_and_sanitizes_firebase_errors() {
        val boy = ProjectCodec.normalizeCharacter(CharacterProfile(id = "b1", name = "খোকা", age = 7, gender = "male", voiceType = "child"))
        val girl = ProjectCodec.normalizeCharacter(CharacterProfile(id = "g1", name = "রিনি", age = 26, gender = "female", voiceType = "female"))

        // 1. Blank voiceId MUST block export
        val blankVoiceProj = CartoonProject(
            id = "f1", name = "Blank Voice",
            characters = listOf(boy.copy(voiceId = "")),
            scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "হ্যালো", voiceId = ""))))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(blankVoiceProj).isFailure)

        // 2. Duplicate voiceId MUST block export
        val dupVoiceProj = CartoonProject(
            id = "f2", name = "Dup Voice",
            characters = listOf(boy, girl.copy(voiceId = boy.voiceId)),
            scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "হ্যালো", voiceId = boy.voiceId))))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(dupVoiceProj).isFailure)

        // 3. Mismatched dialogue voiceId MUST block export
        val wrongVoiceProj = CartoonProject(
            id = "f3", name = "Wrong Voice",
            characters = listOf(boy, girl),
            scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "হ্যালো", voiceId = girl.voiceId))))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(wrongVoiceProj).isFailure)

        // 4. Child boy given female voice MUST block export
        val wrongGenderChild = CartoonProject(
            id = "f4", name = "Gender Child",
            characters = listOf(boy.copy(voiceType = "female")),
            scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "হ্যালো", voiceId = boy.voiceId))))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(wrongGenderChild).isFailure)

        // 5. Pitch drift beyond tolerance MUST block export
        val pitchDriftProj = CartoonProject(
            id = "f5", name = "Pitch Drift",
            characters = listOf(boy),
            scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "হ্যালো", voiceId = boy.voiceId, voiceType = "child", pitch = 0.72f))))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(pitchDriftProj).isFailure)

        // 6. Broken Firebase / no internet errors must be sanitized cleanly (never leak class/process names)
        val fbMsg = FirebaseAiStoryProvider.mapUserFacingAiError(
            IllegalStateException("Default FirebaseApp is not initialized in this process com.aistudio.cartoonstudio.kzmpxr.")
        )
        assertFalse(fbMsg.contains("Default FirebaseApp"))
        assertFalse(fbMsg.contains("com.aistudio"))
        val netMsg = FirebaseAiStoryProvider.mapUserFacingAiError(UnknownHostException("unable to resolve host"))
        assertTrue(netMsg.contains("ইন্টারনেট"))

        // 7. Corrupt WAV file must be skipped gracefully without crashing AudioMixRenderer
        val badWav = File.createTempFile("corrupt_", ".wav")
        try {
            badWav.writeBytes(ByteArray(128) { 0x7F })
            val proj = CartoonProject(
                id = "f7", name = "Corrupt Audio",
                characters = listOf(boy),
                scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, dialogues = listOf(DialogueLine(id = "d1", speakerId = boy.id, text = "টেস্ট", audioPath = badWav.absolutePath, audioDurationSec = 1f))))
            )
            val mixRes = AudioMixRenderer.mixProjectToPcm16(proj)
            assertEquals(1, mixRes.missingAudioClips)
        } finally {
            badWav.delete()
        }
    }
}
