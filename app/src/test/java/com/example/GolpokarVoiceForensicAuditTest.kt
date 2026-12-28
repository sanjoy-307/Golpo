package com.example

import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.engine.AudioMixRenderer
import com.example.engine.ChunkedAudioMixer
import com.example.engine.Mp4VideoExporter
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.StoryPlanBuilder
import com.example.engine.VoiceAgeBand
import com.example.engine.VoiceDspProcessor
import com.example.engine.VoiceEmotion
import com.example.engine.VoiceProfileResolver
import com.example.engine.VoiceTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Automated JVM/DSP/Lock forensic audit for the P0 Voice System.
 * NOTE: These verify deterministic profile separation, codec preservation, DSP math,
 * and hard export locks — they do NOT prove real human-ear Bangla TTS quality on hardware.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarVoiceForensicAuditTest {

    private val twelveClassCast = listOf(
        CharacterProfile(id = "c01", name = "খোকা", age = 6, gender = "male", voiceType = "child"),
        CharacterProfile(id = "c02", name = "রাফি", age = 11, gender = "male", voiceType = "child"),
        CharacterProfile(id = "c03", name = "তপু", age = 15, gender = "male", voiceType = "male"),
        CharacterProfile(id = "c04", name = "সজল", age = 25, gender = "male", voiceType = "male"),
        CharacterProfile(id = "c05", name = "রহিম", age = 45, gender = "male", voiceType = "male"),
        CharacterProfile(id = "c06", name = "দাদা", age = 72, gender = "male", voiceType = "elder"),
        CharacterProfile(id = "c07", name = "খুকি", age = 6, gender = "female", voiceType = "child"),
        CharacterProfile(id = "c08", name = "মিম", age = 11, gender = "female", voiceType = "child"),
        CharacterProfile(id = "c09", name = "তিশা", age = 15, gender = "female", voiceType = "female"),
        CharacterProfile(id = "c10", name = "রিনি", age = 25, gender = "female", voiceType = "female"),
        CharacterProfile(id = "c11", name = "সালমা", age = 45, gender = "female", voiceType = "female"),
        CharacterProfile(id = "c12", name = "দাদি", age = 72, gender = "female", voiceType = "elder")
    )

    private fun testTonePcm(sampleRate: Int = 22050, durationSec: Float = 0.6f, freqHz: Double = 240.0): FloatArray {
        val n = (sampleRate * durationSec).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() / sampleRate.toDouble()
            (0.42 * sin(2.0 * PI * freqHz * t) + 0.16 * sin(2.0 * PI * freqHz * 3.0 * t) + 0.08 * sin(2.0 * PI * freqHz * 7.0 * t)).toFloat()
        }
    }

    private fun rms(x: FloatArray): Float {
        if (x.isEmpty()) return 0f
        var sum = 0.0
        for (v in x) sum += (v * v).toDouble()
        return sqrt(sum / x.size).toFloat()
    }

    private fun highFreqRatio(x: FloatArray): Float {
        if (x.size < 2) return 0f
        var diffSum = 0.0
        var totalSum = 0.0
        for (i in 1 until x.size) {
            val d = x[i] - x[i - 1]
            diffSum += (d * d).toDouble()
            totalSum += (x[i] * x[i]).toDouble()
        }
        return if (totalSum > 1e-9) (diffSum / totalSum).toFloat() else 0f
    }

    private fun writeWav(file: File, sampleRate: Int, pcm: ShortArray) {
        val dataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        pcm.forEach { header.putShort(it) }
        file.writeBytes(header.array())
    }

    @Test
    fun all_12_character_classes_map_uniquely_and_differ_acoustically() {
        val profiles = twelveClassCast.map { VoiceProfileResolver.resolveProfile(it) }
        assertEquals("All 12 demographic classes must be distinct", 12, profiles.map { it.ageBand }.toSet().size)
        assertEquals("All 12 voiceIds must be unique", 12, profiles.map { it.voiceId }.toSet().size)

        val byBand = profiles.associateBy { it.ageBand }
        assertTrue(byBand[VoiceAgeBand.YOUNG_BOY]!!.pitch > byBand[VoiceAgeBand.YOUNG_MAN]!!.pitch + 0.25f)
        assertTrue(byBand[VoiceAgeBand.YOUNG_MAN]!!.pitch > byBand[VoiceAgeBand.ELDER_MAN]!!.pitch + 0.10f)
        assertTrue(byBand[VoiceAgeBand.YOUNG_GIRL]!!.pitch > byBand[VoiceAgeBand.ELDER_WOMAN]!!.pitch + 0.30f)
        assertTrue(byBand[VoiceAgeBand.YOUNG_WOMAN]!!.pitch > byBand[VoiceAgeBand.YOUNG_MAN]!!.pitch + 0.10f)
        assertTrue(byBand[VoiceAgeBand.ELDER_MAN]!!.breathPauseMs > byBand[VoiceAgeBand.YOUNG_BOY]!!.breathPauseMs + 100)
        assertTrue(byBand[VoiceAgeBand.ELDER_WOMAN]!!.resonance > byBand[VoiceAgeBand.YOUNG_GIRL]!!.resonance + 0.18f)

        // Unknown child girl with generic casual outfit & gender='child' must be recognized from description/name
        val genericGirl = CharacterProfile(id = "cg", name = "নতুন মেয়ে", age = 7, gender = "child", outfitType = "casual", voiceType = "auto")
        assertEquals(VoiceAgeBand.YOUNG_GIRL, VoiceProfileResolver.resolveAgeBand(genericGirl))
        val normalizedGirl = ProjectCodec.normalizeCharacter(genericGirl)
        assertEquals("child", normalizedGirl.voiceType)

        // Auto voiceType for young woman must NEVER collapse to "male"
        val autoWoman = CharacterProfile(id = "aw", name = "আয়েশা", age = 24, gender = "female", voiceType = "auto")
        assertEquals("female", ProjectCodec.normalizeCharacter(autoWoman).voiceType)

        // DSP must genuinely realize resonance + articulation + texture (not dead parameters!)
        val tone = testTonePcm()
        val boyDsp = VoiceDspProcessor.applyDeliveryDsp(tone, 22050, VoiceProfileResolver.buildDeliveryPlan(twelveClassCast[0], "normal"))
        val elderDsp = VoiceDspProcessor.applyDeliveryDsp(tone, 22050, VoiceProfileResolver.buildDeliveryPlan(twelveClassCast[5], "normal"))
        assertTrue("Child voice must stay brighter/less low-heavy than elder", highFreqRatio(boyDsp) > highFreqRatio(elderDsp))
        assertTrue("DSP output must remain finite and non-clipping", elderDsp.all { it.isFinite() && abs(it) <= 0.99f })
    }

    @Test
    fun same_age_personality_and_body_type_create_distinct_voices() {
        val calm = CharacterProfile(id = "p1", name = "আরিফ", age = 25, gender = "male", personality = "শান্ত ও জ্ঞানী", bodyType = 0.85f)
        val fiery = CharacterProfile(id = "p2", name = "কবির", age = 25, gender = "male", personality = "উদ্যমী ও রাগী", bodyType = 1.25f)
        val shy = CharacterProfile(id = "p3", name = "রনি", age = 25, gender = "male", personality = "লাজুক ও নার্ভাস", bodyType = 0.90f)
        val robot = CharacterProfile(id = "p4", name = "বট-৭", age = 25, gender = "male", species = "robot", personality = "রোবট স্পষ্ট")

        val pCalm = VoiceProfileResolver.resolveProfile(calm)
        val pFiery = VoiceProfileResolver.resolveProfile(fiery)
        val pShy = VoiceProfileResolver.resolveProfile(shy)
        val pRobot = VoiceProfileResolver.resolveProfile(robot)

        assertTrue(pFiery.energy > pCalm.energy + 0.08f)
        assertTrue(pFiery.speed > pCalm.speed + 0.05f)
        assertTrue(pFiery.resonance > pCalm.resonance)
        assertTrue(pShy.breathPauseMs > pFiery.breathPauseMs)
        assertTrue(pRobot.articulation >= pCalm.articulation)
        assertNotEquals(pCalm.voiceId, pFiery.voiceId)
    }

    @Test
    fun all_14_emotions_survive_catalog_codec_and_shape_dsp_output() {
        val core14 = listOf(
            "neutral", "happy", "sad", "angry", "fear", "surprise", "excited",
            "nervous", "serious", "emotional", "whisper", "shouting", "crying", "laughing"
        )
        val catalogIds = Catalogs.emotions.map { it.id }.toSet()
        core14.forEach { emo ->
            assertTrue("Emotion '$emo' missing from Catalogs.emotions", emo in catalogIds)
        }

        val ch = twelveClassCast[3]
        val proj = CartoonProject(
            id = "emo_test",
            name = "Emotion Audit",
            characters = listOf(ch),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    sceneNumber = 1,
                    dialogues = core14.mapIndexed { i, emo ->
                        DialogueLine(id = "d$i", speakerId = ch.id, text = "পরীক্ষা সংলাপ $i।", emotion = emo)
                    }
                )
            )
        )
        val normalized = ProjectCodec.normalize(proj)
        val keptEmotions = normalized.scenes.first().dialogues.map { it.emotion }
        assertEquals("ProjectCodec.normalize must preserve all 14 emotions without wiping to neutral", core14, keptEmotions)

        // Verify DSP energy separation: whisper < normal < shouting
        val tone = testTonePcm()
        val whisperPcm = VoiceDspProcessor.applyDeliveryDsp(tone, 22050, VoiceProfileResolver.buildDeliveryPlan(ch, "whisper"))
        val normalPcm = VoiceDspProcessor.applyDeliveryDsp(tone, 22050, VoiceProfileResolver.buildDeliveryPlan(ch, "normal"))
        val shoutPcm = VoiceDspProcessor.applyDeliveryDsp(tone, 22050, VoiceProfileResolver.buildDeliveryPlan(ch, "shouting"))
        assertTrue("Whisper RMS must be softer than Normal", rms(whisperPcm) < rms(normalPcm) * 0.72f)
        assertTrue("Shouting RMS must be louder than Normal", rms(shoutPcm) > rms(normalPcm) * 1.10f)
    }

    @Test
    fun character_voice_identity_locked_across_20_scenes_with_varying_emotions() {
        val ch = ProjectCodec.normalizeCharacter(twelveClassCast[11]) // Elder woman দাদি
        val emotions = VoiceEmotion.entries.map { it.id }
        val scenes = (0 until 20).map { i ->
            val emo = emotions[i % emotions.size]
            CartoonScene(
                id = "s_${i + 1}",
                sceneNumber = i + 1,
                castIds = listOf(ch.id),
                primarySpeakerId = ch.id,
                dialogues = listOf(
                    DialogueLine(
                        id = "d_${i + 1}",
                        speakerId = ch.id,
                        text = "দৃশ্য ${i + 1}-এ দাদির কথা।",
                        emotion = emo,
                        voiceType = ch.voiceType,
                        voiceId = ch.voiceId,
                        speed = ch.voiceSpeed,
                        pitch = ch.voicePitch
                    )
                )
            )
        }
        val project = StoryPlanBuilder.lockProject(
            ProjectCodec.normalize(CartoonProject(id = "lock20", name = "20 Scene Lock", characters = listOf(ch), scenes = scenes))
        )
        assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(project).isSuccess)
        assertTrue(StoryConsistencyAuditor.checkPlanDrift(project).isEmpty())

        // All 20 scenes must resolve to the exact same base voiceId & ageBand
        val basePlans = project.scenes.map { sc ->
            VoiceProfileResolver.buildDeliveryPlan(ch, sc.dialogues.first().emotion, sc.locationId)
        }
        assertEquals(1, basePlans.map { it.profile.voiceId }.toSet().size)
        assertEquals(1, basePlans.map { it.profile.ageBand }.toSet().size)

        // Mutating voiceId in StoryPlan drift check MUST be caught!
        val drifted = project.copy(characters = listOf(ch.copy(voiceId = "vp_fake_000000")))
        assertTrue(StoryConsistencyAuditor.checkPlanDrift(drifted).any { it.contains("vp_fake_000000") })
    }

    @Test
    fun text_normalizer_and_token_based_android_voice_selection_behave_cleanly() {
        val bnNums = VoiceTextNormalizer.normalizeForTts("আমার কাছে ৩টি বই এবং 5 জন বন্ধু আছে", "Bangla")
        assertTrue("Bengali/ASCII small digits normalized cleanly: $bnNums", bnNums.contains("তিন") || bnNums.contains("পাঁচ"))
        assertTrue("Sentence punctuation added", bnNums.endsWith("।"))

        val mixed = VoiceTextNormalizer.normalizeForTts("আমিschoolযাচ্ছি", "Bangla+EN")
        assertTrue("Mixed script boundary spaced: $mixed", mixed.contains("আমি school যাচ্ছি"))

        val banglish = VoiceTextNormalizer.normalizeForTts("ami bhalo achi bhai", "Banglish")
        assertTrue("Banglish high-frequency words normalized: $banglish", banglish.contains("আমি") && banglish.contains("ভালো"))

        // Token-based gender matching avoids substring false positives like "bn-bd-x-bnm-local" / "en-us-x-sfg-local"
        val mockVoices = listOf("bn-bd-x-bnf-local", "bn-bd-x-bnm-local", "en-us-x-sfg-local", "en-us-x-iom-local")
        val fiveChars = listOf(twelveClassCast[0], twelveClassCast[3], twelveClassCast[5], twelveClassCast[9], twelveClassCast[11])
            .map { VoiceProfileResolver.resolveProfile(it) }
        val assigned = VoiceProfileResolver.assignDistinctAndroidVoices(mockVoices, fiveChars)
        assertEquals(5, assigned.size)
        // At least all 4 distinct installed voices must be utilized across 5 characters
        assertEquals(4, assigned.values.toSet().size)
    }

    @Test
    fun five_character_25_line_cast_isolation_and_no_double_shift_in_mixers() {
        val cast = listOf(twelveClassCast[0], twelveClassCast[3], twelveClassCast[5], twelveClassCast[9], twelveClassCast[11])
            .map { ProjectCodec.normalizeCharacter(it) }
        assertEquals(5, cast.map { it.voiceId }.toSet().size)

        val tempWav = File.createTempFile("baked_tts_", ".wav")
        try {
            val sr = 22050
            val pcm = ShortArray(sr / 2) { i -> (sin(2.0 * PI * 300.0 * i / sr) * 12000).toInt().toShort() }
            writeWav(tempWav, sr, pcm)

            val scenes = (0 until 5).map { sIdx ->
                CartoonScene(
                    id = "sc_$sIdx",
                    sceneNumber = sIdx + 1,
                    durationOverrideSec = 10f,
                    castIds = cast.map { it.id },
                    primarySpeakerId = cast[sIdx].id,
                    dialogues = cast.mapIndexed { cIdx, ch ->
                        DialogueLine(
                            id = "dl_${sIdx}_$cIdx",
                            speakerId = ch.id,
                            text = "${ch.name} বলছে সংলাপ ${sIdx + 1}।",
                            emotion = if (cIdx % 2 == 0) "happy" else "serious",
                            voiceType = ch.voiceType,
                            voiceId = ch.voiceId,
                            speed = ch.voiceSpeed,
                            pitch = ch.voicePitch,
                            audioPath = tempWav.absolutePath,
                            audioDurationSec = 0.5f,
                            audioHasBakedVoice = true
                        )
                    }
                )
            }
            val proj = ProjectCodec.normalize(CartoonProject(id = "cast5", name = "5x5 Test", characters = cast, scenes = scenes))
            assertEquals(25, proj.scenes.sumOf { it.dialogues.size })
            assertTrue(Mp4VideoExporter.validateCharacterVoiceLock(proj).isSuccess)

            // Neither AudioMixRenderer nor ChunkedAudioMixer should pitch-shift already-baked TTS clips!
            val mixRes = AudioMixRenderer.mixProjectToPcm16(proj)
            assertEquals("AudioMixRenderer must NOT double pitch-shift baked TTS WAVs", 0, mixRes.pitchShiftedClips)

            val chunked = ChunkedAudioMixer(proj, chunkDurationSec = 2f)
            var pos = 0
            var totalSamplesOut = 0
            while (pos < chunked.totalSamples) {
                val c = chunked.renderChunk(pos)
                assertTrue("Chunk must be non-empty", c.isNotEmpty())
                totalSamplesOut += c.size
                pos += c.size
            }
            val streamStats = chunked.stats()
            assertEquals(chunked.totalSamples, totalSamplesOut)
            assertEquals("ChunkedAudioMixer must NOT double pitch-shift baked TTS WAVs", 0, streamStats.pitchShiftedClips)
        } finally {
            tempWav.delete()
        }
    }
}
