package com.example.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.domain.CartoonProject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure PCM 16-bit audio mixer + AAC encoder for native MP4 audio muxing.
 *
 * Combines:
 * 1. Recorded / imported / TTS-synthesized dialogue audio clips (WAV PCM parser + MediaExtractor/MediaCodec decoder for M4A/MP3)
 * 2. Scene SFX synthesized offline via SynthSfxPlayer.generateSfxSamples()
 * 3. Custom BGM file OR procedural mood BGM bed (calm, fun, sad, folk, thrill) with dynamic speech ducking
 *
 * `mixProjectToPcm16(...)` runs cleanly on the JVM without Android codecs so timing, ducking,
 * clipping safety, and WAV decoding are unit-testable.
 */
object AudioMixRenderer {
    const val DEFAULT_SAMPLE_RATE = 22050
    const val DEFAULT_AAC_BITRATE = 64_000
    private const val MAX_MIX_DURATION_SEC = 600f

    data class AudioMixResult(
        val samples: ShortArray,
        val sampleRate: Int,
        val durationSec: Float,
        val dialogueClipsMixed: Int,
        val hasBgm: Boolean,
        val sfxCount: Int,
        val summaryBn: String,
        val missingAudioClips: Int = 0,
        val ambientCount: Int = 0,
        val pitchShiftedClips: Int = 0,
        val clippedDialogueClips: Int = 0
    )

    data class EncodedAudioPacket(
        val data: ByteArray,
        val presentationTimeUs: Long,
        val flags: Int
    )

    data class EncodedAudioTrack(
        val format: MediaFormat,
        val packets: List<EncodedAudioPacket>,
        val sampleRate: Int,
        val durationUs: Long
    )

    fun mixProjectToPcm16(
        project: CartoonProject,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): AudioMixResult {
        val sr = sampleRate.coerceIn(8000, 48000)
        val totalDuration = project.totalDurationSec.coerceIn(1f, MAX_MIX_DURATION_SEC)
        val totalSamples = (totalDuration * sr).toInt().coerceAtLeast(sr)
        val mix = FloatArray(totalSamples)
        val speechActive = BooleanArray(totalSamples)

        var dialogueClipsMixed = 0
        var missingAudioClips = 0
        var pitchShiftedClips = 0
        var clippedDialogueClips = 0
        var sfxCount = 0
        var ambientCount = 0
        val charMap = project.characters.associateBy { it.id }

        // Pass 1: Mix dialogue voice clips & mark active speech windows for BGM ducking
        var sceneStartSec = 0f
        project.scenes.forEach { scene ->
            val sceneDur = scene.effectiveDurationSec(project.settings.secondsPerChar)
            val sceneStartSample = (sceneStartSec * sr).toInt().coerceIn(0, totalSamples)

            // Shared dialogue timing window with Preview, Lip-Sync, Captions, and SRT export
            val windows = scene.computeDialogueWindows(sceneDur)
            windows.forEach { window ->
                val line = window.line
                val dlStartSample = ((sceneStartSec + window.startSec) * sr).toInt().coerceIn(0, totalSamples)
                val speechEndSample = ((sceneStartSec + window.speechEndSec) * sr).toInt().coerceIn(dlStartSample, totalSamples)
                val isAudible = line.volume.isFinite() && line.volume > 0f

                val path = line.audioPath
                if (isAudible && !path.isNullOrBlank()) {
                    if (!com.example.data.ProjectCodec.isAllowedLocalPath(path)) {
                        missingAudioClips++
                    } else {
                        val file = File(path)
                        if (file.exists() && file.length() > 44L) {
                            val decoded = decodeAudioToMonoFloat(file, sr)
                            if (decoded != null && decoded.isNotEmpty()) {
                                val tStart = if (line.trimStartSec.isFinite()) line.trimStartSec.coerceAtLeast(0f) else 0f
                                val tEnd = if (line.trimEndSec.isFinite()) line.trimEndSec else 0f
                                val startIdx = (tStart * sr).toInt().coerceIn(0, decoded.lastIndex)
                                val rawEndIdx = if (tEnd > tStart) {
                                    (tEnd * sr).toInt().coerceIn(startIdx + 1, decoded.size)
                                } else {
                                    decoded.size
                                }
                                val speakerProfile = charMap[line.speakerId]
                                val rawSpd = when {
                                    line.audioHasBakedVoice -> 1f
                                    line.voiceType == "auto" && abs(line.speed - 1f) < 0.001f && speakerProfile != null ->
                                        speakerProfile.voiceSpeed
                                    else -> line.speed
                                }
                                val rawPitch = when {
                                    line.audioHasBakedVoice -> 1f
                                    line.voiceType == "auto" && abs(line.pitch - 1f) < 0.001f && speakerProfile != null ->
                                        speakerProfile.voicePitch
                                    else -> line.pitch
                                }
                                val spd = if (rawSpd.isFinite()) rawSpd.coerceIn(0.5f, 2f) else 1f
                                val pitch = if (rawPitch.isFinite()) rawPitch.coerceIn(0.5f, 2f) else 1f
                                val srcLen = (rawEndIdx - startIdx).coerceAtLeast(1)
                                val resampledLen = (srcLen / spd).toInt().coerceAtLeast(1)
                                val gain = line.volume.coerceIn(0f, 1.5f)
                                val maxLen = min(resampledLen, min(speechEndSample - dlStartSample, totalSamples - dlStartSample))
                                val speedAdjusted = FloatArray(maxLen)
                                for (k in 0 until maxLen) {
                                    val srcPos = startIdx + (k * spd)
                                    val i0 = srcPos.toInt().coerceIn(0, decoded.lastIndex)
                                    val i1 = (i0 + 1).coerceIn(0, decoded.lastIndex)
                                    val frac = (srcPos - i0).coerceIn(0f, 1f)
                                    speedAdjusted[k] = decoded[i0] * (1f - frac) + decoded[i1] * frac
                                }
                                val pitchAdjusted = if (abs(pitch - 1f) >= 0.02f && speedAdjusted.size > 64) {
                                    pitchShiftedClips++
                                    applyPitchShiftPcm(speedAdjusted, pitch, sr)
                                } else {
                                    speedAdjusted
                                }
                                val deliveryPlan = speakerProfile?.let {
                                    VoiceProfileResolver.buildDeliveryPlan(
                                        character = it,
                                        emotionRaw = line.emotion,
                                        locationId = scene.locationId,
                                        narrationMode = scene.narrationMode,
                                        deliveryContextRaw = line.deliveryContext
                                    )
                                }
                                val processed = if (!line.audioHasBakedVoice && deliveryPlan != null && pitchAdjusted.size > 64) {
                                    VoiceDspProcessor.applyDeliveryDsp(pitchAdjusted, sr, deliveryPlan)
                                } else {
                                    pitchAdjusted
                                }
                                // Apply smooth edge fade-out if resampled audio was clipped to fit the scene window (no click/pop!)
                                val wasClipped = maxLen < resampledLen
                                if (wasClipped && (resampledLen - maxLen) > (sr * 0.25f).toInt()) {
                                    clippedDialogueClips++
                                }
                                val clipFadeSamples = if (wasClipped) min(processed.size / 3, (sr * 0.025f).toInt()) else 0
                                for (k in processed.indices) {
                                    var sample = processed[k]
                                    if (clipFadeSamples > 0 && k >= processed.size - clipFadeSamples) {
                                        sample *= (processed.size - 1 - k).toFloat() / clipFadeSamples.toFloat()
                                    }
                                    mix[dlStartSample + k] += sample * gain
                                    speechActive[dlStartSample + k] = true
                                }
                                if (processed.isNotEmpty()) dialogueClipsMixed++ else missingAudioClips++
                            } else {
                                missingAudioClips++
                            }
                        } else {
                            missingAudioClips++
                        }
                    }
                }
            }

            // Pass 2: Scene SFX at exact scene start timestamp with gentle ducking if speech starts immediately
            if (scene.sfxId != "none") {
                val sfxSamples = SynthSfxPlayer.generateSfxSamples(scene.sfxId, volume = 0.55f, sampleRate = sr)
                val maxLen = min(sfxSamples.size, totalSamples - sceneStartSample)
                for (k in 0 until maxLen) {
                    val idx = sceneStartSample + k
                    val duckScale = if (project.settings.duckBgmOnSpeech && speechActive[idx]) 0.55f else 1f
                    mix[idx] += (sfxSamples[k] / 32768f) * 0.75f * duckScale
                }
                if (maxLen > 0) sfxCount++
            }

            // Pass 2b: Procedural ambient sound bed synced to scene window with gentle speech ducking
            val ambientId = scene.ambientSound.trim().lowercase()
            if (ambientId != "none" && ambientId.isNotBlank()) {
                val sceneEndSample = ((sceneStartSec + sceneDur) * sr).toInt().coerceIn(sceneStartSample, totalSamples)
                val ambLen = sceneEndSample - sceneStartSample
                if (ambLen > 0) {
                    val ambVol = project.settings.ambientVolume.coerceIn(0f, 1f) * 0.28f
                    if (ambVol > 0.001f) {
                        val ambPcm = generateAmbientFloatSamples(ambientId, ambLen, sr, ambVol, sceneStartSample.toLong())
                        val duck = project.settings.duckBgmOnSpeech
                        var curAmbGain = 1f
                        val edgeFade = min(ambLen / 4, (sr * 0.08f).toInt())
                        for (k in 0 until ambLen) {
                            val idx = sceneStartSample + k
                            val targetGain = if (duck && speechActive[idx]) 0.45f else 1f
                            curAmbGain += (targetGain - curAmbGain) * 0.002f
                            var edge = 1f
                            if (edgeFade > 0) {
                                if (k < edgeFade) edge = k.toFloat() / edgeFade
                                else if (k >= ambLen - edgeFade) edge = (ambLen - 1 - k).toFloat() / edgeFade
                            }
                            mix[idx] += ambPcm[k] * curAmbGain * edge
                        }
                        ambientCount++
                    }
                }
            }

            sceneStartSec += sceneDur
        }

        // Pass 3: Custom music file OR procedural mood BGM with dynamic speech ducking
        var hasBgm = false
        val customBgmFile = project.settings.musicFilePath
            ?.takeIf { com.example.data.ProjectCodec.isAllowedLocalPath(it) }
            ?.let(::File)
            ?.takeIf { it.exists() && it.length() > 44L }
        val customBgmPcm = if (customBgmFile != null) decodeAudioToMonoFloat(customBgmFile, sr) else null

        if (customBgmPcm != null && customBgmPcm.isNotEmpty()) {
            hasBgm = true
            val baseVol = project.settings.musicFileVolume.coerceIn(0f, 1f) * 0.6f
            val duck = project.settings.duckBgmOnSpeech
            var curGain = baseVol
            val loopLen = customBgmPcm.size
            // Equal-power micro crossfade across loop seam prevents hard splice clicks on short BGM tracks
            val seamFade = min(loopLen / 8, (sr * 0.06f).toInt())
            for (i in 0 until totalSamples) {
                val targetGain = if (duck && speechActive[i]) baseVol * 0.35f else baseVol
                curGain += (targetGain - curGain) * 0.002f
                val posInLoop = i % loopLen
                var bgmSample = customBgmPcm[posInLoop]
                if (seamFade > 0 && i >= loopLen && posInLoop < seamFade) {
                    val alpha = posInLoop.toFloat() / seamFade.toFloat()
                    val tailSample = customBgmPcm[loopLen - seamFade + posInLoop]
                    bgmSample = tailSample * (1f - alpha) + bgmSample * alpha
                }
                mix[i] += bgmSample * curGain
            }
        } else {
            // Check project global BGM or per-scene BGM mood
            var cursorSec = 0f
            val globalMood = project.settings.bgmMood
            val baseVol = project.settings.bgmVolume.coerceIn(0f, 1f) * 0.24f
            val duck = project.settings.duckBgmOnSpeech
            var curGain = baseVol
            var phase1 = 0.0
            var phase2 = 0.0
            project.scenes.forEach { scene ->
                val sceneDur = scene.effectiveDurationSec(project.settings.secondsPerChar)
                val mood = if (scene.bgmMood != "none") scene.bgmMood else globalMood
                val startIdx = (cursorSec * sr).toInt().coerceIn(0, totalSamples)
                val endIdx = ((cursorSec + sceneDur) * sr).toInt().coerceIn(startIdx, totalSamples)
                if (mood != "none" && baseVol > 0.001f && endIdx > startIdx) {
                    hasBgm = true
                    val notes = bgmScaleForMood(mood)
                    val noteStepSamples = max(1, (sr * bgmNoteDurationSec(mood)).toInt())
                    for (i in startIdx until endIdx) {
                        val step = ((i - startIdx) / noteStepSamples) % notes.size
                        val f1 = notes[step]
                        val f2 = f1 * if (mood == "sad") 1.1892 else 1.4983 // minor 3rd or 5th
                        phase1 += 2.0 * PI * f1 / sr
                        phase2 += 2.0 * PI * f2 / sr
                        val posInNote = ((i - startIdx) % noteStepSamples).toFloat() / noteStepSamples.toFloat()
                        val env = sin(posInNote * PI).toFloat().coerceAtLeast(0f)
                        val wave = (sin(phase1) * 0.65 + sin(phase2) * 0.35).toFloat() * env
                        val targetGain = if (duck && speechActive[i]) baseVol * 0.32f else baseVol
                        curGain += (targetGain - curGain) * 0.002f
                        mix[i] += wave * curGain
                    }
                }
                cursorSec += sceneDur
            }
        }

        // Gentle fade-in / fade-out (40 ms) and safe clipping guard
        val fadeSamples = min(totalSamples / 4, (sr * 0.04f).toInt())
        val out = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            var s = mix[i]
            if (fadeSamples > 0) {
                if (i < fadeSamples) s *= i.toFloat() / fadeSamples
                else if (i >= totalSamples - fadeSamples) s *= (totalSamples - 1 - i).toFloat() / fadeSamples
            }
            // Soft saturation to avoid harsh digital clipping
            val clamped = when {
                s > 0.95f -> 0.95f + 0.04f * ((s - 0.95f) / (1f + abs(s - 0.95f)))
                s < -0.95f -> -0.95f + 0.04f * ((s + 0.95f) / (1f + abs(s + 0.95f)))
                else -> s
            }.coerceIn(-1f, 1f)
            out[i] = (clamped * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val summaryParts = buildList {
            if (dialogueClipsMixed > 0) add("$dialogueClipsMixed টি সংলাপ ক্লিপ")
            if (pitchShiftedClips > 0) add("$pitchShiftedClips টি পিচ-শিফটেড ভয়েস")
            if (missingAudioClips > 0) add("$missingAudioClips টি অডিও ক্লিপ অনুপস্থিত/ত্রুটিপূর্ণ")
            if (sfxCount > 0) add("$sfxCount টি SFX")
            if (ambientCount > 0) add("$ambientCount টি অ্যাম্বিয়েন্ট সাউন্ড")
            if (hasBgm) add(if (customBgmPcm != null) "কাস্টম BGM" else "সিন্থেসাইজড BGM")
        }
        val summaryBn = if (summaryParts.isEmpty()) {
            "নীরব অডিও ট্র্যাক (ভয়েস ক্লিপ বা BGM যুক্ত নেই)"
        } else {
            "অডিও মিক্স: ${summaryParts.joinToString(", ")}"
        }

        return AudioMixResult(
            samples = out,
            sampleRate = sr,
            durationSec = totalSamples.toFloat() / sr.toFloat(),
            dialogueClipsMixed = dialogueClipsMixed,
            hasBgm = hasBgm,
            sfxCount = sfxCount,
            summaryBn = summaryBn,
            missingAudioClips = missingAudioClips,
            ambientCount = ambientCount,
            pitchShiftedClips = pitchShiftedClips,
            clippedDialogueClips = clippedDialogueClips
        )
    }

    /**
     * Duration-preserving WSOLA (Waveform Similarity Overlap-Add) pitch shifter.
     * Aligns each resampled Hann grain by normalized cross-correlation against the
     * previous grain tail (±one glottal period) so harmonic speech keeps coherent phase
     * without grain-rate subharmonic buzz or formant cancellation.
     */
    fun applyPitchShiftPcm(input: FloatArray, pitch: Float, sampleRate: Int = DEFAULT_SAMPLE_RATE): FloatArray {
        val p = if (pitch.isFinite()) pitch.coerceIn(0.5f, 2.0f) else 1f
        if (input.size < 64 || abs(p - 1f) < 0.02f) return input.copyOf()

        val sr = sampleRate.coerceIn(8000, 48000)
        // Grain ~34ms (covers 2-3 glottal periods even for deep adult male voices ~80Hz)
        val rawWin = (sr * 0.034f).toInt().coerceIn(64, 2048)
        val winSize = min(rawWin, (input.size / 2) * 2).coerceAtLeast(32)
        val hop = (winSize / 2).coerceAtLeast(16)
        // Search tolerance ±12ms around nominal center to lock onto nearest pitch period
        val maxSearch = ((sr * 0.012f).toInt()).coerceIn(8, hop)
        val corrLen = min(hop, 160)
        val out = FloatArray(input.size)
        val norm = FloatArray(input.size)
        val window = FloatArray(winSize) { i ->
            (0.5 * (1.0 - kotlin.math.cos(2.0 * PI * i / (winSize - 1).coerceAtLeast(1)))).toFloat()
        }

        fun readResampled(center: Float, j: Int, halfWin: Float): Float {
            val srcPos = (center + (j - halfWin) * p).coerceIn(0f, input.lastIndex.toFloat())
            val i0 = srcPos.toInt()
            val frac = srcPos - i0
            val s0 = input[i0]
            val s1 = if (i0 + 1 in input.indices) input[i0 + 1] else s0
            return s0 * (1f - frac) + s1 * frac
        }

        var pos = 0
        val halfWin = winSize * 0.5f
        while (pos < input.size) {
            val nominalCenter = pos.toFloat() + halfWin
            var bestOffset = 0
            if (pos > 0 && corrLen > 16) {
                var bestScore = -1e9f
                // Reference tail energy from already-accumulated output overlap
                val refEnd = min(pos + corrLen, input.size)
                val avail = refEnd - pos
                if (avail > 16) {
                    var refEnergy = 1e-6f
                    for (k in 0 until avail) {
                        val rv = if (norm[pos + k] > 1e-4f) out[pos + k] / norm[pos + k] else 0f
                        refEnergy += rv * rv
                    }
                    // Coarse-to-fine search step keeps CPU fast on long 5-min drama renders
                    val step = if (maxSearch > 96) 2 else 1
                    var off = -maxSearch
                    while (off <= maxSearch) {
                        val candCenter = (nominalCenter + off).coerceIn(0f, input.lastIndex.toFloat())
                        var dot = 0f
                        var candEnergy = 1e-6f
                        var k = 0
                        while (k < avail) {
                            val rv = if (norm[pos + k] > 1e-4f) out[pos + k] / norm[pos + k] else 0f
                            val cv = readResampled(candCenter, k, halfWin)
                            dot += rv * cv
                            candEnergy += cv * cv
                            k += 2
                        }
                        val score = dot / kotlin.math.sqrt(refEnergy * candEnergy)
                        if (score > bestScore) {
                            bestScore = score
                            bestOffset = off
                        }
                        off += step
                    }
                }
            }
            val grainCenter = (nominalCenter + bestOffset).coerceIn(0f, input.lastIndex.toFloat())
            for (j in 0 until winSize) {
                val dstIdx = pos + j
                if (dstIdx >= input.size) break
                val sample = readResampled(grainCenter, j, halfWin)
                val w = window[j]
                out[dstIdx] += sample * w
                norm[dstIdx] += w
            }
            pos += hop
        }

        for (i in out.indices) {
            if (norm[i] > 1e-4f) {
                out[i] = (out[i] / norm[i]).coerceIn(-1f, 1f)
            } else {
                out[i] = input[i]
            }
        }
        return out
    }

    /**
     * Generates continuous procedural mood BGM PCM16 samples shared between live Preview
     * (AudioTrack) and offline MP4 audio mixing.
     */
    fun generateMoodBgmChunk(
        mood: String,
        sampleCount: Int,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        volume: Float = 0.24f,
        startSampleOffset: Long = 0L
    ): FloatArray {
        val count = sampleCount.coerceAtLeast(0)
        if (count == 0 || mood == "none" || volume <= 0.001f) return FloatArray(count)
        val sr = sampleRate.coerceIn(8000, 48000)
        val notes = bgmScaleForMood(mood)
        val noteStepSamples = max(1, (sr * bgmNoteDurationSec(mood)).toInt())
        val out = FloatArray(count)
        val baseVol = volume.coerceIn(0f, 1f)
        for (i in 0 until count) {
            val gIdx = startSampleOffset + i
            val step = ((gIdx / noteStepSamples) % notes.size).toInt().let { if (it < 0) it + notes.size else it }
            val f1 = notes[step]
            val f2 = f1 * if (mood == "sad") 1.1892 else 1.4983
            val t = gIdx.toDouble() / sr.toDouble()
            val posInNote = ((gIdx % noteStepSamples).toFloat() / noteStepSamples.toFloat()).coerceIn(0f, 1f)
            val env = sin(posInNote * PI).toFloat().coerceAtLeast(0f)
            val wave = (sin(2.0 * PI * f1 * t) * 0.65 + sin(2.0 * PI * f2 * t) * 0.35).toFloat() * env
            out[i] = (wave * baseVol).coerceIn(-1f, 1f)
        }
        return out
    }

    /**
     * Generates offline/live procedural ambient sound PCM samples for all Catalogs.ambientSounds:
     * birds, rain, river, city, wind.
     */
    fun generateAmbientSamples(
        ambientId: String,
        sampleCount: Int,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        volume: Float = 0.3f,
        startSampleOffset: Long = 0L
    ): ShortArray {
        val floats = generateAmbientFloatSamples(ambientId, sampleCount, sampleRate, volume, startSampleOffset)
        return ShortArray(floats.size) { i ->
            (floats[i] * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    class AmbientDspState(
        var lp: Float = 0f,
        var lp2: Float = 0f,
        var oscPhase: Double = 0.0
    )

    fun generateAmbientFloatSamples(
        ambientId: String,
        sampleCount: Int,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        volume: Float = 0.3f,
        startSampleOffset: Long = 0L,
        dspState: AmbientDspState? = null
    ): FloatArray {
        val count = sampleCount.coerceAtLeast(0)
        val key = ambientId.trim().lowercase()
        if (count == 0 || key == "none" || key.isBlank() || volume <= 0.001f) return FloatArray(count)
        val sr = sampleRate.coerceIn(8000, 48000)
        val gain = volume.coerceIn(0f, 1f)
        val out = FloatArray(count)
        var lp = dspState?.lp ?: 0f
        var lp2 = dspState?.lp2 ?: 0f
        var oscPhase = dspState?.oscPhase ?: 0.0

        for (i in 0 until count) {
            val gIdx = startSampleOffset + i
            val t = gIdx.toDouble() / sr.toDouble()
            // Deterministic hash white noise in [-1, 1] for reproducible offline/live audio
            var h = (gIdx * 1103515245L + 12345L)
            h = (h xor (h ushr 16))
            val white = (((h and 0xFFFFL).toFloat() / 32767.5f) - 1f).coerceIn(-1f, 1f)

            val raw = when (key) {
                "rain" -> {
                    lp += (white - lp) * 0.22f
                    val dropPhase = (gIdx % (sr / 5 + 37)).toFloat() / (sr / 5f)
                    val drop = if (dropPhase < 0.03f && ((gIdx / (sr / 5 + 37)) % 3L == 0L)) {
                        sin(dropPhase * 820.0).toFloat() * (1f - dropPhase / 0.03f) * 0.45f
                    } else 0f
                    lp * 0.65f + drop
                }
                "wind" -> {
                    val gust = 0.35f + 0.65f * ((sin(2.0 * PI * 0.18 * t) * 0.5 + 0.5) * (0.7 + 0.3 * sin(2.0 * PI * 0.07 * t))).toFloat()
                    val cutoff = (0.04f + 0.09f * gust).coerceIn(0.02f, 0.2f)
                    lp += (white - lp) * cutoff
                    lp2 += (lp - lp2) * 0.08f
                    (lp - lp2 * 0.35f) * (0.65f + gust * 0.7f)
                }
                "river" -> {
                    val swell = 0.72f + 0.28f * sin(2.0 * PI * 0.35 * t).toFloat()
                    lp += (white - lp) * 0.14f
                    val bubbleFreq = 180.0 + 90.0 * sin(2.0 * PI * 1.4 * t)
                    oscPhase += 2.0 * PI * bubbleFreq / sr
                    val bubble = sin(oscPhase).toFloat() *
                        ((sin(2.0 * PI * 2.1 * t).toFloat().coerceAtLeast(0f)) * 0.12f)
                    (lp * 0.62f + bubble) * swell
                }
                "city" -> {
                    lp += (white - lp) * 0.035f
                    val hum = (sin(2.0 * PI * 60.0 * t) * 0.22 + sin(2.0 * PI * 118.0 * t) * 0.10).toFloat()
                    val traffic = 0.6f + 0.4f * sin(2.0 * PI * 0.12 * t).toFloat()
                    val hornPeriod = t % 7.5
                    val distantHorn = if (hornPeriod in 3.2..3.55) {
                        sin(2.0 * PI * 380.0 * t).toFloat() * 0.09f
                    } else 0f
                    (lp * 0.7f + hum) * traffic + distantHorn
                }
                "birds" -> {
                    val cycle = t % 2.6
                    val chirp = when {
                        cycle in 0.15..0.34 -> {
                            val local = ((cycle - 0.15) / 0.19).toFloat()
                            val env = sin(local * PI).toFloat()
                            val freq = 2200.0 + 950.0 * sin(local * 2.0 * PI)
                            oscPhase += 2.0 * PI * freq / sr
                            sin(oscPhase).toFloat() * env * 0.65f
                        }
                        cycle in 0.42..0.58 -> {
                            val local = ((cycle - 0.42) / 0.16).toFloat()
                            val env = sin(local * PI).toFloat()
                            val freq = 2750.0 + 650.0 * local
                            oscPhase += 2.0 * PI * freq / sr
                            sin(oscPhase).toFloat() * env * 0.55f
                        }
                        cycle in 1.45..1.66 -> {
                            val local = ((cycle - 1.45) / 0.21).toFloat()
                            val env = sin(local * PI).toFloat()
                            val freq = 1950.0 + 820.0 * sin(local * 3.0 * PI)
                            oscPhase += 2.0 * PI * freq / sr
                            sin(oscPhase).toFloat() * env * 0.50f
                        }
                        else -> 0f
                    }
                    // Faint breeze bed beneath chirps so ambient feels alive
                    lp += (white - lp) * 0.05f
                    chirp + lp * 0.08f
                }
                "forest" -> {
                    val rustleMod = 0.5f + 0.5f * sin(2.0 * PI * 0.22 * t).toFloat()
                    lp += (white - lp) * (0.06f + 0.06f * rustleMod)
                    val cricketCycle = t % 1.4
                    val cricket = if (cricketCycle in 0.05..0.28) {
                        val pulse = (sin(2.0 * PI * 28.0 * t).toFloat().coerceAtLeast(0f))
                        sin(2.0 * PI * 4100.0 * t).toFloat() * pulse * 0.14f
                    } else 0f
                    val birdCycle = t % 3.8
                    val farBird = if (birdCycle in 1.2..1.38) {
                        val local = ((birdCycle - 1.2) / 0.18).toFloat()
                        oscPhase += 2.0 * PI * (2400.0 + 500.0 * local) / sr
                        sin(oscPhase).toFloat() * sin(local * PI).toFloat() * 0.28f
                    } else 0f
                    lp * 0.45f * (0.6f + 0.4f * rustleMod) + cricket + farBird
                }
                "crowd" -> {
                    lp += (white - lp) * 0.11f
                    lp2 += (lp - lp2) * 0.03f
                    val murmur = (lp - lp2) * 1.45f
                    val env1 = 0.65f + 0.35f * sin(2.0 * PI * 0.45 * t).toFloat()
                    val env2 = 0.72f + 0.28f * sin(2.0 * PI * 1.15 * t + 1.2).toFloat()
                    val voiceFormant = (sin(2.0 * PI * 175.0 * t) * 0.08 + sin(2.0 * PI * 320.0 * t + 0.7) * 0.06).toFloat()
                    (murmur * env1 * env2) + voiceFormant * env1
                }
                "room" -> {
                    lp += (white - lp) * 0.025f
                    val tickPos = t % 1.0
                    val tick = if (tickPos < 0.015) {
                        sin(2.0 * PI * 1200.0 * tickPos).toFloat() * (1f - (tickPos / 0.015).toFloat()) * 0.08f
                    } else 0f
                    lp * 0.35f + tick
                }
                "school" -> {
                    lp += (white - lp) * 0.08f
                    lp2 += (lp - lp2) * 0.025f
                    val murmur = (lp - lp2) * 0.85f
                    val env = 0.55f + 0.45f * sin(2.0 * PI * 0.35 * t).toFloat()
                    val hallTone = sin(2.0 * PI * 145.0 * t).toFloat() * 0.04f
                    val pagePos = t % 4.5
                    val pageRustle = if (pagePos in 1.1..1.28) {
                        white * 0.08f * sin(((pagePos - 1.1) / 0.18) * PI).toFloat()
                    } else 0f
                    murmur * env + hallTone + pageRustle
                }
                "night" -> {
                    val breeze = 0.5f + 0.5f * sin(2.0 * PI * 0.14 * t).toFloat()
                    lp += (white - lp) * 0.045f
                    val cricketCycle = t % 1.15
                    val cricket = if (cricketCycle in 0.04..0.34) {
                        val pulse = sin(2.0 * PI * 24.0 * t).toFloat().coerceAtLeast(0f)
                        sin(2.0 * PI * 3850.0 * t).toFloat() * pulse * 0.22f
                    } else 0f
                    val cricket2Cycle = (t + 0.52) % 1.65
                    val cricket2 = if (cricket2Cycle in 0.06..0.28) {
                        val pulse = sin(2.0 * PI * 20.0 * t).toFloat().coerceAtLeast(0f)
                        sin(2.0 * PI * 4320.0 * t).toFloat() * pulse * 0.13f
                    } else 0f
                    lp * 0.28f * breeze + cricket + cricket2
                }
                "nature" -> {
                    val breeze = 0.55f + 0.45f * sin(2.0 * PI * 0.16 * t).toFloat()
                    lp += (white - lp) * 0.09f
                    oscPhase += 2.0 * PI * (240.0 + 70.0 * sin(2.0 * PI * 1.1 * t)) / sr
                    val trickle = sin(oscPhase).toFloat() * 0.06f
                    val c = t % 3.1
                    val chirp = if (c in 0.4..0.58) {
                        val local = ((c - 0.4) / 0.18).toFloat()
                        val f = 2150.0 + 650.0 * sin(local * PI)
                        sin(2.0 * PI * f * (c - 0.4)).toFloat() * sin(local * PI).toFloat() * 0.32f
                    } else 0f
                    lp * 0.32f * breeze + trickle + chirp
                }
                else -> 0f
            }
            if (oscPhase > 1e6) oscPhase %= (2.0 * PI)
            out[i] = (raw * gain).coerceIn(-1f, 1f)
        }
        dspState?.let {
            it.lp = lp
            it.lp2 = lp2
            it.oscPhase = oscPhase
        }
        return out
    }

    internal fun bgmScaleForMood(mood: String): DoubleArray = when (mood) {
        "fun" -> doubleArrayOf(261.63, 329.63, 392.00, 440.00, 392.00, 329.63, 293.66, 392.00)
        "sad" -> doubleArrayOf(220.00, 196.00, 174.61, 164.81, 174.61, 196.00)
        "folk" -> doubleArrayOf(261.63, 293.66, 329.63, 392.00, 440.00, 392.00, 329.63, 293.66)
        "thrill" -> doubleArrayOf(196.00, 207.65, 220.00, 185.00, 196.00, 164.81)
        else -> doubleArrayOf(261.63, 293.66, 329.63, 392.00, 329.63, 293.66) // calm
    }

    internal fun bgmNoteDurationSec(mood: String): Float = when (mood) {
        "fun" -> 0.42f
        "thrill" -> 0.52f
        "sad" -> 0.95f
        "folk" -> 0.55f
        else -> 0.85f
    }

    /**
     * Decodes a WAV PCM file directly (works on both Android & pure JVM tests),
     * or falls back to Android MediaExtractor + MediaCodec for M4A/AAC/MP3 clips.
     */
    internal fun decodeAudioToMonoFloat(file: File, targetSampleRate: Int): FloatArray? {
        if (file.extension.equals("wav", ignoreCase = true) || looksLikeWav(file)) {
            val wav = decodeWavToMonoFloat(file, targetSampleRate)
            if (wav != null) return wav
        }
        return decodeCompressedAudioWithCodec(file, targetSampleRate)
    }

    private fun looksLikeWav(file: File): Boolean = try {
        file.inputStream().use { ins ->
            val hdr = ByteArray(12)
            if (ins.read(hdr) < 12) return false
            String(hdr, 0, 4, Charsets.US_ASCII) == "RIFF" && String(hdr, 8, 4, Charsets.US_ASCII) == "WAVE"
        }
    } catch (_: Exception) {
        false
    }

    internal fun decodeWavToMonoFloat(file: File, targetSampleRate: Int): FloatArray? {
        return try {
            val maxWavBytes = 24L * 1024L * 1024L
            if (!file.exists() || file.length() < 44L || file.length() > maxWavBytes) return null
            val bytes = file.readBytes()
            if (bytes.size < 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
            if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null

            var pos = 12
            var audioFormat = 1
            var channels = 1
            var srcRate = targetSampleRate
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            while (pos + 8 <= bytes.size) {
                val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val bodyPos = pos + 8
                when (chunkId) {
                    "fmt " -> if (bodyPos + 16 <= bytes.size) {
                        audioFormat = bb.getShort(bodyPos).toInt() and 0xFFFF
                        channels = bb.getShort(bodyPos + 2).toInt().coerceIn(1, 8)
                        srcRate = bb.getInt(bodyPos + 4).coerceIn(8000, 96000)
                        bitsPerSample = bb.getShort(bodyPos + 14).toInt()
                    }
                    "data" -> {
                        dataOffset = bodyPos
                        dataSize = min(chunkSize, (bytes.size - bodyPos).toLong()).toInt()
                        break
                    }
                }
                val nextPos = bodyPos.toLong() + chunkSize + (chunkSize and 1L)
                if (nextPos <= pos.toLong() || nextPos > bytes.size.toLong()) break
                pos = nextPos.toInt()
            }

            // Only decode linear PCM 16-bit here; fall back to MediaCodec for float/ADPCM/24-bit WAV
            if (audioFormat != 1 || dataOffset < 0 || dataSize <= 0 || bitsPerSample != 16) return null
            val frameCount = dataSize / (2 * channels)
            if (frameCount <= 0) return null

            val mono = FloatArray(frameCount)
            for (f in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    val sampleIdx = dataOffset + (f * channels + c) * 2
                    if (sampleIdx + 2 <= bytes.size) {
                        sum += bb.getShort(sampleIdx) / 32768f
                    }
                }
                mono[f] = sum / channels
            }
            resampleLinear(mono, srcRate, targetSampleRate)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeCompressedAudioWithCodec(file: File, targetSampleRate: Int): FloatArray? {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        return try {
            extractor = MediaExtractor()
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetSampleRate
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idleCount = 0

            // Cap decoded bytes to prevent OOM on giant audio files (~60 sec stereo 48kHz PCM)
            val maxPcmBytes = 12 * 1024 * 1024
            while (!outputDone && pcmOut.size() < maxPcmBytes && idleCount < 80) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx) ?: continue
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        idleCount = 0
                        val buf = decoder.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            val chunk = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                    else -> idleCount++
                }
            }

            val rawBytes = pcmOut.toByteArray()
            if (rawBytes.size < 4) return null
            val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
            val frames = rawBytes.size / (2 * channels)
            val mono = FloatArray(frames)
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) {
                    val idx = (f * channels + c) * 2
                    if (idx + 2 <= rawBytes.size) {
                        sum += bb.getShort(idx) / 32768f
                    }
                }
                mono[f] = sum / channels
            }
            resampleLinear(mono, srcRate, targetSampleRate)
        } catch (_: Exception) {
            null
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { extractor?.release() } catch (_: Exception) {}
        }
    }

    internal fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || dstRate <= 0) return input
        val maxSamples = (dstRate.coerceIn(8000, 48000) * 60L).toInt()
        if (srcRate == dstRate) {
            if (input.size <= maxSamples) return input
            val out = input.copyOfRange(0, maxSamples)
            val tailFade = min(out.size / 8, (dstRate * 0.04f).toInt())
            for (i in (out.size - tailFade) until out.size) {
                out[i] *= (out.size - 1 - i).toFloat() / tailFade.toFloat()
            }
            return out
        }
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val rawOutLen = (input.size / ratio).toLong().coerceIn(1L, maxSamples.toLong()).toInt()
        val capped = (input.size / ratio).toLong() > maxSamples.toLong()
        val out = FloatArray(rawOutLen)
        val outLen = rawOutLen
        val tailFade = if (capped) min(outLen / 8, (dstRate * 0.04f).toInt()) else 0
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = min(idx0 + 1, input.lastIndex)
            val frac = (srcPos - idx0).toFloat()
            var s = input[idx0] * (1f - frac) + input[idx1] * frac
            if (tailFade > 0 && i >= outLen - tailFade) {
                s *= (outLen - 1 - i).toFloat() / tailFade.toFloat()
            }
            out[i] = s
        }
        return out
    }

    /**
     * Encodes mono 16-bit PCM into an AAC-LC packet stream ready for MediaMuxer.
     * Uses exact sample-based monotonic presentation timestamps.
     */
    fun encodePcmToAac(
        samples: ShortArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        bitRate: Int = DEFAULT_AAC_BITRATE,
        isCancelled: () -> Boolean = { false }
    ): Result<EncodedAudioTrack> = runCatching {
        if (samples.isEmpty()) throw IllegalArgumentException("অডিও ডেটা খালি।")
        var encoder: MediaCodec? = null
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val packets = ArrayList<EncodedAudioPacket>()
            var outputFormat: MediaFormat? = null
            val info = MediaCodec.BufferInfo()

            var sampleCursor = 0
            var inputDone = false
            var outputDone = false
            var lastPtsUs = -1L
            var drainIdle = 0

            while (!outputDone && drainIdle < 80) {
                if (isCancelled()) throw InterruptedException("অডিও এনকোডিং বাতিল হয়েছে।")

                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (sampleCursor >= samples.size) {
                                val eosPts = (sampleCursor.toLong() * 1_000_000L) / sampleRate.toLong()
                                encoder.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val maxSamples = inBuf.remaining() / 2
                                val count = min(maxSamples, samples.size - sampleCursor)
                                val ptsUs = (sampleCursor.toLong() * 1_000_000L) / sampleRate.toLong()
                                inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                for (k in 0 until count) {
                                    inBuf.putShort(samples[sampleCursor + k])
                                }
                                encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                                sampleCursor += count
                            }
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = encoder.outputFormat
                        drainIdle = 0
                    }
                    outIdx >= 0 -> {
                        drainIdle = 0
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val data = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.get(data)
                            val pts = if (info.presentationTimeUs > lastPtsUs) info.presentationTimeUs else lastPtsUs + 1L
                            lastPtsUs = pts
                            val cleanFlags = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                            packets.add(EncodedAudioPacket(data, pts, cleanFlags))
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                    else -> if (inputDone) drainIdle++
                }
            }

            val finalFmt = outputFormat ?: throw IllegalStateException("AAC আউটপুট ফরম্যাট পাওয়া যায়নি।")
            if (packets.isEmpty()) throw IllegalStateException("AAC অডিও প্যাকেট তৈরি হয়নি।")
            val durationUs = (samples.size.toLong() * 1_000_000L) / sampleRate.toLong()
            EncodedAudioTrack(finalFmt, packets, sampleRate, durationUs)
        } finally {
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
        }
    }
}
