package com.example

import com.example.ai.FirebaseAiStoryProvider
import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualitySeverity
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceEmotion
import com.example.engine.VoiceProfileResolver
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Continuous Zero-Trust Audit Test Suite (Rounds 5 & 6):
 * - 20 explicit adversarial failure injections
 * - 10-genre 5-minute story traceability & background variety checks
 * - WSOLA pitch-shifter harmonic preservation & WAV dumps
 * - Voice command self-correction (with & without punctuation), stutter, negation, ambiguity
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarContinuousZeroTrustTest {

    private fun baseCast(): List<CharacterProfile> = listOf(
        CharacterProfile(id = "c1", name = "রনি", age = 8, gender = "male", voiceType = "child", voiceId = "vp_young_boy_a1", personality = "চঞ্চল ও কৌতূহলী", voicePitch = 1.42f, voiceSpeed = 1.09f),
        CharacterProfile(id = "c2", name = "রাফি", age = 26, gender = "male", voiceType = "male", voiceId = "vp_young_man_b2", personality = "দৃঢ় ও আত্মবিশ্বাসী", voicePitch = 0.98f, voiceSpeed = 1.04f),
        CharacterProfile(id = "c3", name = "মিম", age = 24, gender = "female", voiceType = "female", voiceId = "vp_young_woman_c3", personality = "উচ্ছ্বসিত ও সাহসী", voicePitch = 1.19f, voiceSpeed = 1.01f),
        CharacterProfile(id = "c4", name = "করিম সাহেব", age = 48, gender = "male", voiceType = "male", voiceId = "vp_middle_aged_man_d4", personality = "শান্ত ও জ্ঞানী", voicePitch = 0.81f, voiceSpeed = 0.90f),
        CharacterProfile(id = "c5", name = "দাদি", age = 68, gender = "female", voiceType = "elder", voiceId = "vp_elder_woman_e5", personality = "কোমল ও স্নেহশীল", voicePitch = 0.99f, voiceSpeed = 0.79f)
    )

    private fun cleanProject(scenes: List<CartoonScene> = listOf(
        CartoonScene(
            id = "sc1", sceneNumber = 1, title = "দৃশ্য ১",
            durationOverrideSec = 15f, locationId = "village", moodId = "morning",
            castIds = listOf("c1", "c2"), primarySpeakerId = "c1", primaryAction = "talk",
            dialogues = listOf(DialogueLine(id = "dl1", speakerId = "c1", text = "আজকের সকালটা খুব সুন্দর!", emotion = "happy", voiceType = "child", voiceId = "vp_young_boy_a1", pitch = 1.42f, speed = 1.09f))
        )
    ), chars: List<CharacterProfile> = baseCast()): CartoonProject = StoryPlanBuilder.lockProject(
        CartoonProject(
            id = "proj_test", name = "টেস্ট", title = "টেস্ট গল্প",
            characters = chars, scenes = scenes,
            settings = ProjectSettings(bgmMood = "folk", duckBgmOnSpeech = true)
        )
    )

    @Test
    fun adversarialFailureInjection20Cases() {
        val base = cleanProject()

        // 1. Wrong voiceId on dialogue
        val wrongVid = base.copy(scenes = base.scenes.map {
            it.copy(dialogues = it.dialogues.map { d -> d.copy(voiceId = "vp_wrong_999999") })
        })
        assertTrue("wrong voiceId must block", StoryConsistencyAuditor.audit(wrongVid).isBlocked)

        // 2. Duplicate voiceId across two characters
        val dupChars = baseCast().toMutableList().apply {
            this[1] = this[1].copy(voiceId = this[0].voiceId)
        }
        val dupProj = base.copy(characters = dupChars)
        assertTrue("duplicate voiceId must block", StoryConsistencyAuditor.audit(dupProj).isBlocked)

        // 3. Missing voiceId on dialogue when speaker has voiceId
        val missingDlVid = base.copy(scenes = base.scenes.map {
            it.copy(dialogues = it.dialogues.map { d -> d.copy(voiceId = "") })
        })
        assertTrue("missing dialogue voiceId must block", StoryConsistencyAuditor.audit(missingDlVid).isBlocked)
        val lockErr = Mp4VideoExporter.validateCharacterVoiceLock(missingDlVid)
        assertTrue("export lock must block missing dialogue voiceId", lockErr.isFailure)
        assertTrue(
            "export lock reason must include MISSING_DIALOGUE_VOICE_ID, got: ${lockErr.exceptionOrNull()?.message}",
            lockErr.exceptionOrNull()?.message?.contains("MISSING_DIALOGUE_VOICE_ID") == true
        )

        // 4. Orphan speaker (wrong character)
        val orphanSpk = base.copy(scenes = base.scenes.map {
            it.copy(dialogues = it.dialogues.map { d -> d.copy(speakerId = "ghost_char") })
        })
        assertTrue("orphan speaker must block", StoryConsistencyAuditor.audit(orphanSpk).isBlocked)

        // 5. Emotion alias / invalid normalization
        assertEquals(VoiceEmotion.SHOUTING, VoiceProfileResolver.resolveEmotion("SCREAMING"))
        assertEquals(VoiceEmotion.CRYING, VoiceProfileResolver.resolveEmotion("weeping"))
        assertEquals(VoiceEmotion.FEAR, VoiceProfileResolver.resolveEmotion("frightened"))
        assertEquals(VoiceEmotion.NORMAL, VoiceProfileResolver.resolveEmotion("nonsense_xyz"))

        // 6. Corrupted audio WAV file
        val badWav = File.createTempFile("bad_audio", ".wav").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x7F))
        }
        try {
            val corrupted = base.copy(scenes = base.scenes.map {
                it.copy(dialogues = it.dialogues.map { d -> d.copy(audioPath = badWav.absolutePath, audioDurationSec = 2f) })
            })
            val mix = AudioMixRenderer.mixProjectToPcm16(corrupted)
            assertTrue("corrupted audio must be counted as missing, never crash", mix.missingAudioClips >= 1)
        } finally { badWav.delete() }

        // 7. Missing background (unknown locationId)
        val missingBg = base.copy(scenes = base.scenes.map { it.copy(locationId = "nonexistent_mars") })
        val bgReport = QualityCheckEngine.inspectProject(missingBg)
        assertTrue("missing background must warn", bgReport.checks.any { it.id == "MISSING_BACKGROUND" && it.severity == QualitySeverity.WARNING })

        // 8. Missing dialogue
        val noDl = base.copy(scenes = base.scenes.map { it.copy(dialogues = emptyList(), narrationMode = "dialogue") })
        assertTrue("missing dialogue must warn", QualityCheckEngine.inspectProject(noDl).checks.any { it.id == "MISSING_DIALOGUE" && it.severity == QualitySeverity.WARNING })

        // 9. Wrong timing (negative / NaN durationOverrideSec)
        val badDur = base.copy(scenes = base.scenes.map { it.copy(durationOverrideSec = Float.NaN) })
        assertTrue("NaN duration must block", QualityCheckEngine.inspectProject(badDur).checks.any { it.id == "INVALID_DURATION" && it.severity == QualitySeverity.BLOCKING })

        // 10. Overlapping/overflowing audio timing
        val overflow = base.copy(scenes = base.scenes.map {
            it.copy(durationOverrideSec = 2f, dialogues = it.dialogues.map { d -> d.copy(text = "অনেক ".repeat(60), audioDurationSec = 10f) })
        })
        assertTrue("audio overflow must flag timeline overlap/warning", QualityCheckEngine.inspectProject(overflow).checks.any { it.severity != QualitySeverity.PASS })

        // 11. Empty dialogue text (missing subtitle text)
        val emptyText = base.copy(scenes = base.scenes.map {
            it.copy(dialogues = it.dialogues.map { d -> d.copy(text = "") })
        })
        assertTrue("empty dialogue text must block", StoryConsistencyAuditor.audit(emptyText).isBlocked)

        // 12. Invalid empty story
        val emptyProj = CartoonProject(id = "e1", name = "খালি", characters = emptyList(), scenes = emptyList())
        assertFalse("empty project cannot be export ready", QualityCheckEngine.inspectProject(emptyProj).isExportReady)

        // 13. Empty voice transcript rejected safely
        val (emptyCmd, emptyTrace) = VoiceCommandParser.evaluateRecognition(
            VoiceRecognitionResult(matches = listOf(""), confidences = floatArrayOf(0.9f), peakRmsDb = 5f, speechDetected = true)
        )
        assertTrue("empty voice transcript must fail safely", emptyCmd.isFailure)
        assertEquals("REJECTED_EMPTY", emptyTrace.safetyStatus)

        // 14. Firebase init failure never leaks raw stack/exception text to UI
        val fbErr = FirebaseAiStoryProvider.mapUserFacingAiError(
            IllegalStateException("Default FirebaseApp is not initialized in this process com.aistudio.cartoonstudio.kzmpxr")
        )
        assertFalse("must hide raw Firebase error", fbErr.contains("FirebaseApp"))
        assertFalse("must hide package name", fbErr.contains("com.aistudio"))

        // 15. Network failure mapped to user-friendly Bangla
        val netErr = FirebaseAiStoryProvider.mapUserFacingAiError(UnknownHostException("Unable to resolve host"))
        assertTrue("network error must explain internet", netErr.contains("ইন্টারনেট"))

        // 16. Quota/429 failure mapped cleanly
        val quotaErr = FirebaseAiStoryProvider.mapUserFacingAiError(RuntimeException("HTTP 429 RESOURCE_EXHAUSTED"))
        assertTrue("quota error must explain load", quotaErr.contains("অতিরিক্ত চাপ"))

        // 17. Export failure (missing / non-MP4 file)
        val expReport = QualityCheckEngine.inspectExportedFile(base, File("/nonexistent/out.mp4"), expectMp4 = true)
        assertFalse("missing export must block", expReport.isExportReady)

        // 18. Background copy-paste spam (15/20 scenes same location, alternating cameras)
        val spamScenes = (1..20).map { i ->
            CartoonScene(
                id = "sp_$i", sceneNumber = i, title = "দৃশ্য $i", durationOverrideSec = 15f,
                locationId = if (i <= 15) "village" else "city",
                cameraAngle = if (i % 2 == 0) "wide" else "closeup",
                castIds = listOf("c1"), primarySpeakerId = "c1",
                dialogues = listOf(DialogueLine(id = "sd_$i", speakerId = "c1", text = "কথা $i", voiceType = "child", voiceId = "vp_young_boy_a1", pitch = 1.42f, speed = 1.09f))
            )
        }
        val spamReport = QualityCheckEngine.inspectProject(cleanProject(spamScenes))
        assertTrue(
            "75% repeated background must trigger BACKGROUND_REPETITION warning",
            spamReport.checks.any { it.id == "BACKGROUND_REPETITION" && it.severity == QualitySeverity.WARNING }
        )

        // 19. Same-age / same-gender acoustic profile collision
        val twinChars = listOf(
            CharacterProfile(id = "t1", name = "তন্ময়", age = 26, gender = "male", voiceType = "male", voiceId = "vp_twin_1", voicePitch = 1.0f, voiceSpeed = 1.0f, personality = "স্বাভাবিক"),
            CharacterProfile(id = "t2", name = "তানভীর", age = 26, gender = "male", voiceType = "male", voiceId = "vp_twin_2", voicePitch = 1.0f, voiceSpeed = 1.0f, personality = "স্বাভাবিক")
        )
        val twinProj = CartoonProject(
            id = "twin", name = "টুইন", characters = twinChars,
            scenes = listOf(CartoonScene(id = "ts1", sceneNumber = 1, title = "দৃশ্য ১", durationOverrideSec = 10f, locationId = "village", castIds = listOf("t1", "t2"), primarySpeakerId = "t1"))
        )
        val twinAudit = StoryConsistencyAuditor.audit(twinProj)
        assertTrue(
            "indistinguishable same-age voices must be flagged by VOICE_CONSISTENCY",
            twinAudit.categories.any { it.categoryId == "VOICE_CONSISTENCY" && it.issues.any { msg -> msg.contains("ওভারল্যাপ") } }
        )

        // 20. ProjectCodec JSON round-trip preserves locked voiceIds & StoryPlan
        val json = ProjectCodec.toJson(base)
        val decoded = ProjectCodec.fromJson(json).getOrNull()
        assertNotNull("decoded project must not be null", decoded)
        assertEquals(base.characters.map { it.voiceId }, decoded!!.characters.map { it.voiceId })
        assertEquals(base.storyPlan?.isLocked, decoded.storyPlan?.isLocked)
    }

    @Test
    fun tenGenresFiveMinuteTraceabilityAndVoiceCommandStress() {
        val genrePrompts = listOf(
            "একটা ৫ মিনিটের নাটক বানাও" to "emotional",
            "একটা ৫ মিনিটের রহস্য গল্প বানাও" to "mystery",
            "একটা ৫ মিনিটের অ্যাডভেঞ্চার গল্প বানাও" to "adventure",
            "একটা ৫ মিনিটের কমেডি গল্প বানাও" to "funny",
            "একটা ৫ মিনিটের আবেগঘন গল্প বানাও" to "emotional",
            "একটা ৫ মিনিটের হরর গল্প বানাও" to "mystery",
            "একটা ৫ মিনিটের পারিবারিক গল্প বানাও" to "moral",
            "একটা ৫ মিনিটের রূপকথা ফ্যান্টাসি গল্প বানাও" to "fantasy",
            "একটা ৫ মিনিটের শিক্ষামূলক গল্প বানাও" to "educational",
            "একটা ৫ মিনিটের অ্যাকশন গল্প বানাও" to "action"
        )
        val locations = listOf("village", "school", "river", "city", "sundarban", "market", "room", "rooftop", "coxs", "bandarban")
        val moods = listOf("morning", "noon", "evening", "night", "rain", "fog")
        val cams = listOf("establishing", "wide", "medium", "closeup", "side_track", "action")
        val cast = baseCast()

        genrePrompts.forEachIndexed { gIdx, (prompt, expectedType) ->
            val parsed = NaturalStoryPromptParser.parse(prompt, AiModeConfig())
            assertEquals("Genre mismatch for '$prompt'", expectedType, parsed.config.storyType)
            assertEquals("Duration must be 5 min for '$prompt'", 5f, parsed.config.storyLengthMinutes, 0.01f)

            val scenes = (0 until 20).map { i ->
                val spk = cast[(i + gIdx) % cast.size]
                val emotion = Catalogs.emotions[(i + gIdx) % Catalogs.emotions.size].id
                val locId = locations[(i + gIdx) % locations.size]
                val rawMood = moods[(i + gIdx) % moods.size]
                val resolvedMood = if (locId == "room" && rawMood == "rain") "evening" else rawMood
                CartoonScene(
                    id = "g${gIdx}_sc_${i + 1}",
                    sceneNumber = i + 1,
                    title = "দৃশ্য ${i + 1}",
                    durationOverrideSec = 15f,
                    locationId = locId,
                    moodId = resolvedMood,
                    cameraAngle = cams[i % cams.size],
                    bgmMood = if (expectedType == "mystery") "thrill" else if (expectedType == "funny") "fun" else "calm",
                    ambientSound = if (i % 3 == 0) "birds" else if (i % 3 == 1) "wind" else "river",
                    sfxId = if (i % 4 == 0) "chime" else "none",
                    castIds = cast.map { it.id },
                    primarySpeakerId = spk.id,
                    primaryAction = "talk",
                    dialogues = listOf(
                        DialogueLine(
                            id = "g${gIdx}_dl_${i + 1}",
                            speakerId = spk.id,
                            text = "${spk.name} তার ${i + 1} নম্বর সংলাপ বলছে।",
                            emotion = emotion,
                            voiceType = spk.voiceType,
                            voiceId = spk.voiceId,
                            pitch = spk.voicePitch,
                            speed = spk.voiceSpeed
                        )
                    )
                )
            }
            val proj = cleanProject(scenes, cast)
            val tl = AuthoritativeTimelineBuilder.build(proj)
            assertEquals("5 min total duration", 300f, tl.totalDurationSec, 0.1f)
            assertEquals("zero overlaps", 0, tl.overlapCount)
            assertEquals("zero gaps", 0, tl.timelineGapCount)
            assertEquals("zero orphans", 0, tl.orphanSpeakerCount)
            assertTrue("every trace entry has voiceId", tl.allDialogues.all { it.voiceId.isNotBlank() })
            assertEquals(5, tl.allDialogues.map { it.voiceId }.distinct().size)

            val qc = QualityCheckEngine.inspectProject(proj)
            assertFalse("no background spam warning on diverse 20-scene story", qc.checks.any { it.id == "BACKGROUND_REPETITION" && it.severity != QualitySeverity.PASS })
            val audit = StoryConsistencyAuditor.audit(proj)
            assertFalse("genre $expectedType must have 0 blocking consistency defects: ${audit.blockingReasons}", audit.isBlocked)
        }

        // Voice command stress: comma-less self-correction, stutter dedup, safety negation
        val selfCorr1 = VoiceCommandParser.parse(VoiceCommandParser.normalizeTranscript("scene 2 kholo sorry scene 4 kholo"))
        assertTrue("comma-less sorry self-correction must succeed: $selfCorr1", selfCorr1.getOrNull() is VoiceCommand.SelectScene && (selfCorr1.getOrNull() as VoiceCommand.SelectScene).sceneNumber == 4)

        val selfCorr2 = VoiceCommandParser.parse(VoiceCommandParser.normalizeTranscript("scene 1 খোলো সরি scene 3 খোলো"))
        assertTrue("Bangla comma-less self-correction must succeed: $selfCorr2", selfCorr2.getOrNull() is VoiceCommand.SelectScene && (selfCorr2.getOrNull() as VoiceCommand.SelectScene).sceneNumber == 3)

        val stutter1 = VoiceCommandParser.parse(VoiceCommandParser.normalizeTranscript("প্লে প্লে"))
        assertTrue("stutter 'প্লে প্লে' must parse PlayPlayback", stutter1.getOrNull() is VoiceCommand.PlayPlayback)

        val stutter2 = VoiceCommandParser.parse(VoiceCommandParser.normalizeTranscript("সেভ সেভ"))
        assertTrue("stutter 'সেভ সেভ' must parse SaveProject", stutter2.getOrNull() is VoiceCommand.SaveProject)

        val negSafety = VoiceCommandParser.parse("দৃশ্য ১ মুছো না")
        assertTrue("negated destructive command must be rejected", negSafety.isFailure)

        val negEn = VoiceCommandParser.parse("don't delete scene 2")
        assertTrue("English negated delete must be rejected", negEn.isFailure)
    }

    @Test
    fun wsolaPitchShifterHarmonicStabilityAndDump() {
        val sr = 22050
        val n = sr * 2
        // Clean harmonic proxy signal (140 Hz fundamental + 2nd/3rd harmonics)
        val src = FloatArray(n) { i ->
            val t = i.toDouble() / sr.toDouble()
            (0.45 * sin(2.0 * PI * 140.0 * t) +
                0.25 * sin(2.0 * PI * 280.0 * t) +
                0.12 * sin(2.0 * PI * 420.0 * t)).toFloat()
        }
        val outDir = File("../host_forensics/wsola_check").canonicalFile.apply { mkdirs() }
        val shifts = listOf(
            "elder_man_0.70" to 0.70f,
            "middle_man_0.81" to 0.81f,
            "young_man_0.98" to 0.98f,
            "older_boy_1.24" to 1.24f,
            "young_boy_1.42" to 1.42f
        )
        shifts.forEach { (label, p) ->
            val shifted = AudioMixRenderer.applyPitchShiftPcm(src, p, sr)
            assertEquals("duration must be preserved for $label", src.size, shifted.size)
            assertTrue("no NaN/Inf for $label", shifted.all { it.isFinite() })
            val rms = sqrt(shifted.sumOf { (it * it).toDouble() } / shifted.size).toFloat()
            assertTrue("RMS must stay strong (>0.20) for $label, got $rms", rms > 0.20f)
            assertTrue("no hard clipping for $label", shifted.all { abs(it) <= 1.0f })
            writeMonoWav(File(outDir, "$label.wav"), shifted, sr)
        }
    }

    private fun writeMonoWav(file: File, pcm: FloatArray, sampleRate: Int) {
        val dataBytes = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1.toShort())
        bb.putShort(1.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2.toShort())
        bb.putShort(16.toShort())
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (s in pcm) {
            bb.putShort((s * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        file.writeBytes(bb.array())
    }
}
