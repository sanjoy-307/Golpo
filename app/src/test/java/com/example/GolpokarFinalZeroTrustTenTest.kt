package com.example

import com.example.ai.LocalOfflineKeywordAdapter
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.ChunkedAudioMixer
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.SynthSfxPlayer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceEmotion
import com.example.engine.VoiceProfileResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Host-JVM verification covering ONLY deterministic offline logic for Tests 1-10.
 * Explicitly NOT real-device, real-microphone, real-TTS, or Android hardware MediaCodec proof.
 */
class GolpokarFinalZeroTrustTenTest {

    @Test
    fun test1_fiftyBanglaBanglishEnglishCommandsOfflineParser() {
        val commands = listOf(
            // Short Bangla
            "নতুন প্রজেক্ট", "সেভ করো", "নতুন দৃশ্য যোগ করো", "দৃশ্য মুছো", "ক্যাপশন বন্ধ করো",
            "ক্যাপশন চালু করো", "মিউট করো", "আনমিউট করো", "প্লে করো", "থামাও",
            // Bengali numbers
            "দৃশ্য ২ দেখাও", "দৃশ্য ৩ দেখাও", "দৃশ্য ৫ দেখাও", "ভলিউম ৭৫ করো", "ভলিউম ২০ বাড়াও",
            // Mixed Bangla-English
            "Camera close-up করো", "Background change করো", "Emotion happy করো", "Action run করো",
            "Lighting night করো", "Transition fade করো", "Weather rain করো", "Bgm thrill দাও",
            // Banglish
            "notun drishyo jog koro", "save koro", "caption bondho koro", "play koro", "volume komao",
            "undo koro", "redo koro", "scene 4 dekhao", "camera wide koro", "background gram koro",
            // English
            "add scene", "delete scene", "duplicate scene", "undo", "redo",
            "pause", "stop", "save project", "export project", "polish dialogues",
            // Self-correction
            "ক্যাপশন বন্ধ করো ... না, ক্যাপশন চালু করো",
            "background city ... না, background village দাও",
            // New TEST 8 SFX aliases
            "সাউন্ড এফেক্ট গর্জন দাও", "সাউন্ড এফেক্ট এনার্জি দাও", "সাউন্ড এফেক্ট বজ্রপাত দাও",
            // Long story prompt
            "একটা ৫ মিনিটের বাংলা mystery cartoon drama বানাও।",
            "একটা ৩ মিনিটের রোবটিক সিনেম্যাটিক অ্যাডভেঞ্চার গল্প বানাও।"
        )
        assertTrue("Expected at least 50 test commands, got ${commands.size}", commands.size >= 50)
        var parsedOk = 0
        val failures = mutableListOf<String>()
        commands.forEachIndexed { idx, cmd ->
            val res = VoiceCommandParser.parse(cmd)
            if (res.isSuccess) {
                parsedOk++
            } else {
                failures += "#${idx + 1} '$cmd' -> ${res.exceptionOrNull()?.message}"
            }
        }
        println("TEST1_OFFLINE_PARSER: $parsedOk/${commands.size} parsed OK; failures=${failures.size}")
        failures.forEach { println("  FAIL: $it") }
        // Print exact check for self-correction
        val corr = VoiceCommandParser.parse("ক্যাপশন বন্ধ করো ... না, ক্যাপশন চালু করো").getOrNull()
        assertEquals(VoiceCommand.ToggleCaption(true), corr)
        // Print exact check for new SFX aliases
        assertEquals(VoiceCommand.SetSfx("creature_roar"), VoiceCommandParser.parse("সাউন্ড এফেক্ট গর্জন দাও").getOrNull())
        assertEquals(VoiceCommand.SetSfx("energy_vfx"), VoiceCommandParser.parse("সাউন্ড এফেক্ট এনার্জি দাও").getOrNull())
        assertEquals(VoiceCommand.SetSfx("thunder"), VoiceCommandParser.parse("সাউন্ড এফেক্ট বজ্রপাত দাও").getOrNull())
        // Print exact check for the 5-min mystery drama prompt
        val parsed5m = VoiceCommandParser.parse("একটা ৫ মিনিটের বাংলা mystery cartoon drama বানাও।").getOrNull()
        assertTrue("5-min prompt must parse to CreateStoryFromPrompt, got $parsed5m", parsed5m is VoiceCommand.CreateStoryFromPrompt)
        assertEquals(5f, (parsed5m as VoiceCommand.CreateStoryFromPrompt).durationMinutes, 0.01f)
        assertTrue("Expected >= 45/50 offline commands to parse, got $parsedOk/${commands.size}", parsedOk >= 45)
    }

    @Test
    fun test2_and_test3_eightArchetypesAndFourteenEmotionsDspIdentity() {
        val archetypes = listOf(
            CharacterProfile(id = "c_child_m", name = "রাহুল", gender = "male", age = 8, bodyType = 0.85f, personality = "চঞ্চল ও সাহসী", voiceType = "child", voiceId = "v_child_m"),
            CharacterProfile(id = "c_child_f", name = "রিনি", gender = "female", age = 8, bodyType = 0.82f, personality = "খুশি ও কৌতূহলী", voiceType = "child", voiceId = "v_child_f"),
            CharacterProfile(id = "c_young_m", name = "আরিফ", gender = "male", age = 24, bodyType = 1.05f, personality = "সাহসী ও দৃঢ়", voiceType = "male", voiceId = "v_young_m"),
            CharacterProfile(id = "c_young_f", name = "নাদিয়া", gender = "female", age = 23, bodyType = 0.96f, personality = "বুদ্ধিমতী ও স্পষ্ট", voiceType = "female", voiceId = "v_young_f"),
            CharacterProfile(id = "c_mid_m", name = "কবির", gender = "male", age = 46, bodyType = 1.18f, personality = "গম্ভীর ও শান্ত", voiceType = "male", voiceId = "v_mid_m"),
            CharacterProfile(id = "c_mid_f", name = "সালমা", gender = "female", age = 44, bodyType = 1.04f, personality = "মমতাময়ী ও ধীর", voiceType = "female", voiceId = "v_mid_f"),
            CharacterProfile(id = "c_elder_m", name = "দাদু", gender = "male", age = 72, bodyType = 0.92f, personality = "জ্ঞানী ও শান্ত", voiceType = "elder", voiceId = "v_elder_m"),
            CharacterProfile(id = "c_elder_f", name = "দাদি", gender = "female", age = 70, bodyType = 0.90f, personality = "স্নেহশীল ও কোমল", voiceType = "elder", voiceId = "v_elder_f")
        )
        val profiles = archetypes.map { VoiceProfileResolver.resolveProfile(it) }
        assertEquals("All 8 voiceIds must be unique", 8, profiles.map { it.voiceId }.toSet().size)
        assertEquals("All 8 pitch values must be distinct", 8, profiles.map { "%.4f".format(it.pitch) }.toSet().size)
        assertEquals("All 8 resonance values must be distinct", 8, profiles.map { "%.4f".format(it.resonance) }.toSet().size)

        // All 14 requested emotions must preserve characterId + voiceId while altering delivery params
        val emotions = listOf(
            "normal", "happy", "sad", "angry", "fear", "surprise", "excited",
            "nervous", "serious", "emotional", "whisper", "shouting", "crying", "laughing"
        )
        assertEquals(14, VoiceEmotion.entries.size)
        archetypes.forEach { ch ->
            val plans = emotions.map { emo ->
                VoiceProfileResolver.buildDeliveryPlan(
                    character = ch,
                    emotionRaw = emo,
                    locationId = "room",
                    narrationMode = "dialogue",
                    deliveryContextRaw = "dialogue"
                )
            }
            assertTrue("All 14 emotions must keep exact characterId", plans.all { it.profile.characterId == ch.id })
            assertTrue("All 14 emotions must keep exact voiceId", plans.all { it.profile.voiceId == ch.voiceId })
            assertTrue("Whisper gain must be quieter than shouting", plans[10].gainScale < plans[11].gainScale)
            assertTrue("Sad speed must be slower than excited", plans[2].effectiveSpeed < plans[6].effectiveSpeed)
        }
        println("TEST2_TEST3_DSP_MATRIX: 8 archetypes x 14 emotions = 112 delivery plans verified (NOT real human TTS).")
    }

    @Test
    fun test4_noSilentFallbackOnOfflineFullStoryGeneration() = runBlocking {
        val brief = NaturalStoryPromptParser.parse("একটা ৫ মিনিটের বাংলা mystery cartoon drama বানাও।", AiModeConfig())
        assertEquals(5f, brief.config.storyLengthMinutes, 0.01f)
        assertEquals("Bangla", brief.config.language)
        assertEquals("mystery", brief.config.storyType)
        assertEquals("cartoon2d", brief.config.visualStyle)
        assertEquals("drama", brief.config.productionFormat)
        assertEquals("mystery_reveal", brief.config.narrativeStructure)
        assertTrue(brief.isFullStoryBrief)

        val offline = LocalOfflineKeywordAdapter()
        val genRes = offline.generateFullProduction(brief.config) { _, _, _, _ -> }
        assertTrue("Offline adapter MUST fail honestly instead of silently fabricating a mock story!", genRes.isFailure)
        println("TEST4_NO_SILENT_FALLBACK: verified parser + honest offline failure.")
    }

    @Test
    fun test5_test6_test8_fiveMinMysteryDramaHardLockAndNewSfxWaveforms() {
        // Verify new TEST 8 SFX waveforms are genuinely distinct & non-silent vs generic beep
        val genericBeep = SynthSfxPlayer.generateSfxSamples("unknown_beep_xyz", 0.7f, 22050)
        val roar = SynthSfxPlayer.generateSfxSamples("creature_roar", 0.7f, 22050)
        val energy = SynthSfxPlayer.generateSfxSamples("energy_vfx", 0.7f, 22050)
        val thunder = SynthSfxPlayer.generateSfxSamples("thunder", 0.7f, 22050)
        assertTrue("creature_roar must be in Catalogs.sfxList", Catalogs.sfxList.any { it.id == "creature_roar" })
        assertTrue("energy_vfx must be in Catalogs.sfxList", Catalogs.sfxList.any { it.id == "energy_vfx" })
        assertTrue("thunder must be in Catalogs.sfxList", Catalogs.sfxList.any { it.id == "thunder" })
        fun rms(arr: ShortArray): Double = sqrt(arr.map { (it / 32768.0) * (it / 32768.0) }.average())
        fun zcr(arr: ShortArray): Double {
            var c = 0
            for (i in 1 until arr.size) if ((arr[i] >= 0) != (arr[i - 1] >= 0)) c++
            return c.toDouble() / arr.size.coerceAtLeast(1)
        }
        assertTrue("roar must be audible", rms(roar) > 0.05)
        assertTrue("energy_vfx must be audible", rms(energy) > 0.05)
        assertTrue("thunder must be audible", rms(thunder) > 0.02)
        assertNotEquals("roar duration must differ from generic beep", genericBeep.size, roar.size)
        assertNotEquals("energy_vfx duration must differ from generic beep", genericBeep.size, energy.size)
        assertNotEquals("thunder duration must differ from generic beep", genericBeep.size, thunder.size)
        assertTrue("roar and energy_vfx spectral ZCR must differ", abs(zcr(roar) - zcr(energy)) > 0.005)

        // Build 18-scene, 300s (5-minute) original Bangla mystery drama: "কুয়াশা-ঘরের নীল প্রদীপ"
        val chars = listOf(
            CharacterProfile(id = "ch_tara", name = "তারা", gender = "female", age = 22, voiceType = "female", voiceId = "v_tara_01", voicePitch = 1.15f, voiceSpeed = 1.00f),
            CharacterProfile(id = "ch_rafiq", name = "রফিক", gender = "male", age = 26, voiceType = "male", voiceId = "v_rafiq_02", voicePitch = 0.96f, voiceSpeed = 1.00f),
            CharacterProfile(id = "ch_dadu", name = "মাস্টার দাদু", gender = "male", age = 68, voiceType = "elder", voiceId = "v_dadu_03", voicePitch = 0.78f, voiceSpeed = 0.86f),
            CharacterProfile(id = "ch_shadow", name = "মেঘ-রক্ষী", species = "creature", gender = "male", age = 40, voiceType = "male", voiceId = "v_shadow_04", voicePitch = 0.82f, voiceSpeed = 0.88f)
        )
        val sfxCycle = listOf("wind", "footsteps", "door", "thunder", "creature_roar", "energy_vfx", "impact", "explosion")
        val ambCycle = listOf("night", "rain", "wind", "forest", "room")
        val locs = listOf("village", "observatory", "sundarban", "underground", "portal", "rooftop")
        val scenes = (1..18).map { i ->
            val spk = chars[(i - 1) % chars.size]
            val sfxId = when (val s = sfxCycle[(i - 1) % sfxCycle.size]) {
                "wind" -> "whoosh"
                else -> s
            }
            val mood = if (i in listOf(4, 10, 14)) "rain" else if (i % 3 == 0) "fog" else "night"
            val dur = if (i == 18) 20f else if (i % 2 == 0) 17f else 16f
            CartoonScene(
                id = "sc_$i",
                sceneNumber = i,
                title = "দৃশ্য $i",
                locationId = locs[(i - 1) % locs.size],
                moodId = mood,
                sfxId = sfxId,
                ambientSound = ambCycle[(i - 1) % ambCycle.size],
                bgmMood = "thrill",
                castIds = listOf(spk.id),
                primarySpeakerId = spk.id,
                narrationMode = "dialogue",
                durationOverrideSec = dur,
                dialogues = listOf(
                    DialogueLine(
                        id = "dl_$i",
                        speakerId = spk.id,
                        voiceId = spk.voiceId,
                        voiceType = spk.voiceType,
                        pitch = spk.voicePitch,
                        speed = spk.voiceSpeed,
                        emotion = if (i in 12..15) "fear" else if (i == 16) "surprise" else "serious",
                        text = "দৃশ্য $i: কুয়াশার ওপারে নীল প্রদীপের রহস্য ধীরে ধীরে স্পষ্ট হচ্ছে।"
                    )
                )
            )
        }
        val baseProject = CartoonProject(
            id = "mystery_5min_01",
            title = "কুয়াশা-ঘরের নীল প্রদীপ",
            language = "Bangla",
            settings = ProjectSettings(
                aspectRatio = "16:9",
                productionFormat = "drama",
                duckBgmOnSpeech = true,
                bgmMood = "thrill",
                bgmVolume = 0.28f,
                ambientVolume = 0.24f
            ),
            characters = chars,
            scenes = scenes
        )
        val totalDur = baseProject.totalDurationSec
        assertTrue("Expected >= 300s (5-min drama), got $totalDur", totalDur >= 295f)
        val project = baseProject.copy(storyPlan = StoryPlanBuilder.buildLockedPlan(baseProject))

        val timeline = AuthoritativeTimelineBuilder.build(project)
        assertEquals(0, timeline.overlapCount)
        assertEquals(0, timeline.orphanSpeakerCount)
        assertEquals(0, timeline.timelineGapCount)

        val audit = StoryConsistencyAuditor.audit(project)
        assertFalse("5-min mystery drama must have zero blockers: ${audit.blockingReasons}", audit.isBlocked)
        assertTrue("Valid 5-min drama must pass hard export lock", Mp4VideoExporter.validateCharacterVoiceLock(project).isSuccess)

        // Verify audio mixer runs cleanly across 5 minutes in bounded chunks
        val mixer = ChunkedAudioMixer(project, sampleRate = 22050, chunkDurationSec = 2f)
        val firstChunk = mixer.renderChunk(0)
        assertTrue("Mixed chunk must contain audible audio", firstChunk.any { abs(it.toInt()) > 50 })

        // TEST 6 negative lock assertions: wrong voiceId, duplicate voiceId, orphan speaker, unmatched speaker
        val wrongVoice = project.copy(
            scenes = project.scenes.mapIndexed { idx, s ->
                if (idx == 0) s.copy(dialogues = s.dialogues.map { it.copy(voiceId = "v_rafiq_02") }) else s
            }
        )
        assertTrue("Wrong voiceId MUST block export", Mp4VideoExporter.validateCharacterVoiceLock(wrongVoice).isFailure)

        val dupVoice = project.copy(
            characters = project.characters.mapIndexed { idx, c -> if (idx == 1) c.copy(voiceId = "v_tara_01") else c }
        )
        assertTrue("Duplicate voiceId MUST block export", Mp4VideoExporter.validateCharacterVoiceLock(dupVoice).isFailure)

        val orphanSpeaker = project.copy(
            scenes = project.scenes.mapIndexed { idx, s ->
                if (idx == 0) s.copy(dialogues = s.dialogues.map { it.copy(speakerId = "ghost_id") }) else s
            }
        )
        assertTrue("Orphan speaker MUST block export", Mp4VideoExporter.validateCharacterVoiceLock(orphanSpeaker).isFailure)

        val unmatched = project.copy(
            scenes = project.scenes.mapIndexed { idx, s ->
                if (idx == 0) s.copy(dialogues = s.dialogues.map { it.copy(unmatchedSpeakerNote = "বক্তা মেলেনি") }) else s
            }
        )
        assertTrue("Unmatched speaker MUST block export", Mp4VideoExporter.validateCharacterVoiceLock(unmatched).isFailure)

        println("TEST5_TEST6_TEST8_OK: 18 scenes, ${totalDur}s, score=${audit.overallScore}, all 4 lock violations BLOCKED, 3 new SFX waveforms verified.")
    }
}
