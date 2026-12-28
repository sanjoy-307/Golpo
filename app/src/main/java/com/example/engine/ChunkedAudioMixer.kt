package com.example.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Memory-bounded streaming PCM mixer and AAC-LC encoder for MP4 exports.
 *
 * Unlike full-duration in-memory mixing (which allocates ~46 MB for 5 min or ~93 MB for 10 min
 * at 22.05 kHz), this mixer processes fixed-duration chunks (default 2 seconds = ~308 KB peak
 * working buffers) regardless of total video length, lazily decoding and immediately evicting
 * dialogue clips and SFX arrays as the timeline advances.
 */
class ChunkedAudioMixer(
    private val project: CartoonProject,
    sampleRate: Int = AudioMixRenderer.DEFAULT_SAMPLE_RATE,
    chunkDurationSec: Float = 2f
) {
    val sampleRate: Int = sampleRate.coerceIn(8000, 48000)
    val totalDurationSec: Float = project.totalDurationSec.coerceIn(1f, MAX_MIX_DURATION_SEC)
    val totalSamples: Int = (totalDurationSec * this.sampleRate).toInt().coerceAtLeast(this.sampleRate)
    val chunkSizeSamples: Int = (chunkDurationSec.coerceIn(0.25f, 4f) * this.sampleRate).toInt().coerceAtLeast(1024)

    data class StreamingMixStats(
        val sampleRate: Int,
        val totalSamples: Int,
        val durationSec: Float,
        val chunkCount: Int,
        val chunkSizeSamples: Int,
        val peakChunkBufferBytes: Long,
        val dialogueClipsMixed: Int,
        val missingAudioClips: Int,
        val pitchShiftedClips: Int,
        val clippedDialogueClips: Int,
        val sfxCount: Int,
        val ambientCount: Int,
        val hasBgm: Boolean,
        val summaryBn: String
    )

    private data class DialoguePlan(
        val id: Int,
        val startSample: Int,
        val speechEndSample: Int,
        val path: String,
        val trimStartSec: Float,
        val trimEndSec: Float,
        val speed: Float,
        val pitch: Float,
        val volume: Float,
        val deliveryPlan: VoiceDeliveryPlan? = null,
        val hasBakedVoice: Boolean = false,
        var loaded: Boolean = false,
        var pcm: FloatArray? = null,
        var clipFadeSamples: Int = 0
    )

    private data class ScenePlan(
        val startSample: Int,
        val endSample: Int,
        val sfxId: String,
        val ambientId: String,
        val bgmMood: String,
        val dialogues: List<DialoguePlan>,
        var sfxLoaded: Boolean = false,
        var sfxPcm: ShortArray? = null,
        var sfxCounted: Boolean = false,
        var ambientCounted: Boolean = false,
        var ambGain: Float = 1f,
        val ambDspState: AudioMixRenderer.AmbientDspState = AudioMixRenderer.AmbientDspState()
    )

    private val scenePlans: List<ScenePlan>
    private val customBgmPcm: FloatArray?
    private val globalMood: String = project.settings.bgmMood
    private val duckOnSpeech: Boolean = project.settings.duckBgmOnSpeech
    private val fadeSamples: Int = min(totalSamples / 4, (this.sampleRate * 0.04f).toInt())

    // Reusable fixed-size chunk working buffers (never reallocated proportional to totalDurationSec)
    private val mixBuf = FloatArray(chunkSizeSamples)
    private val speechBuf = BooleanArray(chunkSizeSamples)

    // Continuous DSP state across chunk boundaries
    private var curCustomBgmGain: Float = project.settings.musicFileVolume.coerceIn(0f, 1f) * 0.6f
    private var curMoodBgmGain: Float = project.settings.bgmVolume.coerceIn(0f, 1f) * 0.24f
    private var bgmPhase1: Double = 0.0
    private var bgmPhase2: Double = 0.0

    // Running counters
    private var dialogueClipsMixed = 0
    private var missingAudioClips = 0
    private var pitchShiftedClips = 0
    private var clippedDialogueClips = 0
    private var sfxCount = 0
    private var ambientCount = 0
    private var hasBgm = false
    private var chunkCount = 0
    private var peakChunkBufferBytes =
        (mixBuf.size.toLong() * 4L) + speechBuf.size.toLong() + (chunkSizeSamples.toLong() * 2L)

    init {
        val charMap = project.characters.associateBy { it.id }
        var nextDlId = 0
        var sceneStartSec = 0f
        scenePlans = project.scenes.map { scene ->
            val sceneDur = scene.effectiveDurationSec(project.settings.secondsPerChar)
            val sStart = (sceneStartSec * this.sampleRate).toInt().coerceIn(0, totalSamples)
            val sEnd = ((sceneStartSec + sceneDur) * this.sampleRate).toInt().coerceIn(sStart, totalSamples)
            val dlPlans = scene.computeDialogueWindows(sceneDur).mapNotNull { window ->
                val line = window.line
                val isAudible = line.volume.isFinite() && line.volume > 0f
                val path = line.audioPath
                if (!isAudible || path.isNullOrBlank()) return@mapNotNull null
                val dlStart = ((sceneStartSec + window.startSec) * this.sampleRate).toInt().coerceIn(0, totalSamples)
                val dlEnd = ((sceneStartSec + window.speechEndSec) * this.sampleRate).toInt().coerceIn(dlStart, totalSamples)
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
                val deliveryPlan = speakerProfile?.let {
                    VoiceProfileResolver.buildDeliveryPlan(
                        character = it,
                        emotionRaw = line.emotion,
                        locationId = scene.locationId,
                        narrationMode = scene.narrationMode,
                        deliveryContextRaw = line.deliveryContext
                    )
                }
                DialoguePlan(
                    id = nextDlId++,
                    startSample = dlStart,
                    speechEndSample = dlEnd,
                    path = path,
                    trimStartSec = if (line.trimStartSec.isFinite()) line.trimStartSec.coerceAtLeast(0f) else 0f,
                    trimEndSec = if (line.trimEndSec.isFinite()) line.trimEndSec else 0f,
                    speed = if (rawSpd.isFinite()) rawSpd.coerceIn(0.5f, 2f) else 1f,
                    pitch = if (rawPitch.isFinite()) rawPitch.coerceIn(0.5f, 2f) else 1f,
                    volume = line.volume.coerceIn(0f, 1.5f),
                    deliveryPlan = deliveryPlan,
                    hasBakedVoice = line.audioHasBakedVoice
                )
            }
            sceneStartSec += sceneDur
            ScenePlan(
                startSample = sStart,
                endSample = sEnd,
                sfxId = scene.sfxId,
                ambientId = scene.ambientSound.trim().lowercase(),
                bgmMood = if (scene.bgmMood != "none") scene.bgmMood else globalMood,
                dialogues = dlPlans
            )
        }

        val customBgmFile = project.settings.musicFilePath
            ?.takeIf { ProjectCodec.isAllowedLocalPath(it) }
            ?.let(::File)
            ?.takeIf { it.exists() && it.length() > 44L }
        customBgmPcm = if (customBgmFile != null) {
            AudioMixRenderer.decodeAudioToMonoFloat(customBgmFile, this.sampleRate)?.takeIf { it.isNotEmpty() }
        } else null
    }

    private fun ensureDialogueLoaded(plan: DialoguePlan): FloatArray? {
        if (plan.loaded) return plan.pcm
        plan.loaded = true
        if (!ProjectCodec.isAllowedLocalPath(plan.path)) {
            missingAudioClips++
            return null
        }
        val file = File(plan.path)
        if (!file.exists() || file.length() <= 44L) {
            missingAudioClips++
            return null
        }
        val decoded = AudioMixRenderer.decodeAudioToMonoFloat(file, sampleRate)
        if (decoded == null || decoded.isEmpty()) {
            missingAudioClips++
            return null
        }
        val startIdx = (plan.trimStartSec * sampleRate).toInt().coerceIn(0, decoded.lastIndex)
        val rawEndIdx = if (plan.trimEndSec > plan.trimStartSec) {
            (plan.trimEndSec * sampleRate).toInt().coerceIn(startIdx + 1, decoded.size)
        } else decoded.size
        val srcLen = (rawEndIdx - startIdx).coerceAtLeast(1)
        val resampledLen = (srcLen / plan.speed).toInt().coerceAtLeast(1)
        val maxLen = min(resampledLen, min(plan.speechEndSample - plan.startSample, totalSamples - plan.startSample))
            .coerceAtLeast(0)
        if (maxLen <= 0) {
            missingAudioClips++
            return null
        }
        val speedAdjusted = FloatArray(maxLen)
        for (k in 0 until maxLen) {
            val srcPos = startIdx + (k * plan.speed)
            val i0 = srcPos.toInt().coerceIn(0, decoded.lastIndex)
            val i1 = (i0 + 1).coerceIn(0, decoded.lastIndex)
            val frac = (srcPos - i0).coerceIn(0f, 1f)
            speedAdjusted[k] = decoded[i0] * (1f - frac) + decoded[i1] * frac
        }
        val pitchAdjusted = if (abs(plan.pitch - 1f) >= 0.02f && speedAdjusted.size > 64) {
            pitchShiftedClips++
            AudioMixRenderer.applyPitchShiftPcm(speedAdjusted, plan.pitch, sampleRate)
        } else speedAdjusted
        val processed = if (plan.deliveryPlan != null && pitchAdjusted.size > 64 && !plan.hasBakedVoice) {
            VoiceDspProcessor.applyDeliveryDsp(pitchAdjusted, sampleRate, plan.deliveryPlan)
        } else pitchAdjusted
        val wasClipped = maxLen < resampledLen
        if (wasClipped && (resampledLen - maxLen) > (sampleRate * 0.25f).toInt()) {
            clippedDialogueClips++
        }
        plan.clipFadeSamples = if (wasClipped) min(processed.size / 3, (sampleRate * 0.025f).toInt()) else 0
        plan.pcm = processed
        dialogueClipsMixed++
        return processed
    }

    /**
     * Mixes `[chunkStart, chunkStart + length)` into a newly allocated mono 16-bit PCM chunk
     * and evicts any dialogue clips / SFX whose timeline window has finished.
     */
    fun renderChunk(chunkStart: Int, requestedLength: Int = chunkSizeSamples): ShortArray {
        val safeStart = chunkStart.coerceIn(0, totalSamples)
        val len = min(requestedLength.coerceIn(0, chunkSizeSamples), totalSamples - safeStart)
        if (len <= 0) return ShortArray(0)

        val chunkEnd = safeStart + len
        for (i in 0 until len) {
            mixBuf[i] = 0f
            speechBuf[i] = false
        }

        // Pass 1: Overlapping dialogue clips
        for (sp in scenePlans) {
            for (dp in sp.dialogues) {
                if (dp.speechEndSample <= safeStart) {
                    dp.pcm = null // Immediate memory eviction after speech window finishes
                    continue
                }
                if (dp.startSample >= chunkEnd) continue
                val pcm = ensureDialogueLoaded(dp) ?: continue
                val clipEnd = dp.startSample + pcm.size
                val oStart = max(safeStart, dp.startSample)
                val oEnd = min(chunkEnd, clipEnd)
                for (g in oStart until oEnd) {
                    val k = g - dp.startSample
                    var sample = pcm[k]
                    if (dp.clipFadeSamples > 0 && k >= pcm.size - dp.clipFadeSamples) {
                        sample *= (pcm.size - 1 - k).toFloat() / dp.clipFadeSamples.toFloat()
                    }
                    mixBuf[g - safeStart] += sample * dp.volume
                    speechBuf[g - safeStart] = true
                }
                if (clipEnd <= chunkEnd) dp.pcm = null
            }
        }

        // Pass 2: Overlapping scene SFX & ambient beds
        for (sp in scenePlans) {
            if (sp.endSample <= safeStart) {
                sp.sfxPcm = null
                continue
            }
            if (sp.startSample >= chunkEnd) continue

            if (sp.sfxId != "none" && sp.sfxId.isNotBlank()) {
                if (!sp.sfxLoaded) {
                    sp.sfxLoaded = true
                    sp.sfxPcm = SynthSfxPlayer.generateSfxSamples(sp.sfxId, volume = 0.55f, sampleRate = sampleRate)
                }
                val sfx = sp.sfxPcm
                if (sfx != null && sfx.isNotEmpty()) {
                    val sfxEnd = min(totalSamples, sp.startSample + sfx.size)
                    val oStart = max(safeStart, sp.startSample)
                    val oEnd = min(chunkEnd, sfxEnd)
                    if (oEnd > oStart) {
                        if (!sp.sfxCounted) {
                            sp.sfxCounted = true
                            sfxCount++
                        }
                        for (g in oStart until oEnd) {
                            val local = g - safeStart
                            val duckScale = if (duckOnSpeech && speechBuf[local]) 0.55f else 1f
                            mixBuf[local] += (sfx[g - sp.startSample] / 32768f) * 0.75f * duckScale
                        }
                    }
                    if (sfxEnd <= chunkEnd) sp.sfxPcm = null
                }
            }

            if (sp.ambientId != "none" && sp.ambientId.isNotBlank()) {
                val ambLen = sp.endSample - sp.startSample
                val ambVol = project.settings.ambientVolume.coerceIn(0f, 1f) * 0.28f
                val oStart = max(safeStart, sp.startSample)
                val oEnd = min(chunkEnd, sp.endSample)
                if (ambLen > 0 && ambVol > 0.001f && oEnd > oStart) {
                    if (!sp.ambientCounted) {
                        sp.ambientCounted = true
                        ambientCount++
                    }
                    val segLen = oEnd - oStart
                    val ambPcm = AudioMixRenderer.generateAmbientFloatSamples(
                        ambientId = sp.ambientId,
                        sampleCount = segLen,
                        sampleRate = sampleRate,
                        volume = ambVol,
                        startSampleOffset = oStart.toLong(),
                        dspState = sp.ambDspState
                    )
                    val edgeFade = min(ambLen / 4, (sampleRate * 0.08f).toInt())
                    for (i in 0 until segLen) {
                        val g = oStart + i
                        val local = g - safeStart
                        val targetGain = if (duckOnSpeech && speechBuf[local]) 0.45f else 1f
                        sp.ambGain += (targetGain - sp.ambGain) * 0.002f
                        val kInScene = g - sp.startSample
                        var edge = 1f
                        if (edgeFade > 0) {
                            if (kInScene < edgeFade) edge = kInScene.toFloat() / edgeFade
                            else if (kInScene >= ambLen - edgeFade) edge = (ambLen - 1 - kInScene).toFloat() / edgeFade
                        }
                        mixBuf[local] += ambPcm[i] * sp.ambGain * edge
                    }
                }
            }
        }

        // Pass 3: Custom BGM (looped with crossfade seam) OR procedural mood BGM
        val bgm = customBgmPcm
        if (bgm != null && bgm.isNotEmpty()) {
            hasBgm = true
            val baseVol = project.settings.musicFileVolume.coerceIn(0f, 1f) * 0.6f
            val loopLen = bgm.size
            val seamFade = min(loopLen / 8, (sampleRate * 0.06f).toInt())
            for (i in 0 until len) {
                val g = safeStart + i
                val targetGain = if (duckOnSpeech && speechBuf[i]) baseVol * 0.35f else baseVol
                curCustomBgmGain += (targetGain - curCustomBgmGain) * 0.002f
                val posInLoop = g % loopLen
                var bgmSample = bgm[posInLoop]
                if (seamFade > 0 && g >= loopLen && posInLoop < seamFade) {
                    val alpha = posInLoop.toFloat() / seamFade.toFloat()
                    val tailSample = bgm[loopLen - seamFade + posInLoop]
                    bgmSample = tailSample * (1f - alpha) + bgmSample * alpha
                }
                mixBuf[i] += bgmSample * curCustomBgmGain
            }
        } else {
            val baseVol = project.settings.bgmVolume.coerceIn(0f, 1f) * 0.24f
            if (baseVol > 0.001f) {
                for (sp in scenePlans) {
                    if (sp.endSample <= safeStart || sp.startSample >= chunkEnd) continue
                    val mood = sp.bgmMood
                    if (mood == "none") continue
                    hasBgm = true
                    val notes = AudioMixRenderer.bgmScaleForMood(mood)
                    val noteStepSamples = max(1, (sampleRate * AudioMixRenderer.bgmNoteDurationSec(mood)).toInt())
                    val oStart = max(safeStart, sp.startSample)
                    val oEnd = min(chunkEnd, sp.endSample)
                    for (g in oStart until oEnd) {
                        val step = ((g - sp.startSample) / noteStepSamples) % notes.size
                        val f1 = notes[step]
                        val f2 = f1 * if (mood == "sad") 1.1892 else 1.4983
                        bgmPhase1 += 2.0 * PI * f1 / sampleRate
                        bgmPhase2 += 2.0 * PI * f2 / sampleRate
                        val posInNote = ((g - sp.startSample) % noteStepSamples).toFloat() / noteStepSamples.toFloat()
                        val env = sin(posInNote * PI).toFloat().coerceAtLeast(0f)
                        val wave = (sin(bgmPhase1) * 0.65 + sin(bgmPhase2) * 0.35).toFloat() * env
                        val local = g - safeStart
                        val targetGain = if (duckOnSpeech && speechBuf[local]) baseVol * 0.32f else baseVol
                        curMoodBgmGain += (targetGain - curMoodBgmGain) * 0.002f
                        mixBuf[local] += wave * curMoodBgmGain
                    }
                    if (bgmPhase1 > 1e6) bgmPhase1 %= (2.0 * PI)
                    if (bgmPhase2 > 1e6) bgmPhase2 %= (2.0 * PI)
                }
            }
        }

        // Global fade-in / fade-out (40 ms) + soft saturation limiter -> 16-bit PCM
        val out = ShortArray(len)
        for (i in 0 until len) {
            val g = safeStart + i
            var s = mixBuf[i]
            if (!s.isFinite()) s = 0f
            if (fadeSamples > 0) {
                if (g < fadeSamples) s *= g.toFloat() / fadeSamples
                else if (g >= totalSamples - fadeSamples) s *= (totalSamples - 1 - g).toFloat() / fadeSamples
            }
            val clamped = when {
                s > 0.95f -> 0.95f + 0.04f * ((s - 0.95f) / (1f + abs(s - 0.95f)))
                s < -0.95f -> -0.95f + 0.04f * ((s + 0.95f) / (1f + abs(s + 0.95f)))
                else -> s
            }.coerceIn(-1f, 1f)
            out[i] = (clamped * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        chunkCount++
        return out
    }

    fun stats(): StreamingMixStats {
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
            "স্ট্রিমড অডিও মিক্স: ${summaryParts.joinToString(", ")}"
        }
        return StreamingMixStats(
            sampleRate = sampleRate,
            totalSamples = totalSamples,
            durationSec = totalSamples.toFloat() / sampleRate.toFloat(),
            chunkCount = chunkCount,
            chunkSizeSamples = chunkSizeSamples,
            peakChunkBufferBytes = peakChunkBufferBytes,
            dialogueClipsMixed = dialogueClipsMixed,
            missingAudioClips = missingAudioClips,
            pitchShiftedClips = pitchShiftedClips,
            clippedDialogueClips = clippedDialogueClips,
            sfxCount = sfxCount,
            ambientCount = ambientCount,
            hasBgm = hasBgm,
            summaryBn = summaryBn
        )
    }

    companion object {
        private const val MAX_MIX_DURATION_SEC = 600f

        /**
         * Streams chunked mono 16-bit PCM directly into an AAC-LC MediaCodec encoder without ever
         * allocating a full-duration PCM array in RAM.
         */
        fun encodeProjectStreamedToAac(
            project: CartoonProject,
            sampleRate: Int = AudioMixRenderer.DEFAULT_SAMPLE_RATE,
            bitRate: Int = AudioMixRenderer.DEFAULT_AAC_BITRATE,
            chunkDurationSec: Float = 2f,
            isCancelled: () -> Boolean = { false }
        ): Pair<Result<AudioMixRenderer.EncodedAudioTrack>, StreamingMixStats> {
            val mixer = ChunkedAudioMixer(project, sampleRate, chunkDurationSec)
            val encResult = runCatching {
                var encoder: MediaCodec? = null
                try {
                    val format = MediaFormat.createAudioFormat(
                        MediaFormat.MIMETYPE_AUDIO_AAC,
                        mixer.sampleRate,
                        1
                    ).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                    }
                    encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                    encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    encoder.start()

                    val packets = ArrayList<AudioMixRenderer.EncodedAudioPacket>()
                    var outputFormat: MediaFormat? = null
                    val info = MediaCodec.BufferInfo()

                    var globalCursor = 0
                    var activeChunk = ShortArray(0)
                    var chunkOffset = 0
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
                                    if (chunkOffset >= activeChunk.size && globalCursor < mixer.totalSamples) {
                                        activeChunk = mixer.renderChunk(globalCursor, mixer.chunkSizeSamples)
                                        chunkOffset = 0
                                    }
                                    if (globalCursor >= mixer.totalSamples && chunkOffset >= activeChunk.size) {
                                        val eosPts = (globalCursor.toLong() * 1_000_000L) / mixer.sampleRate.toLong()
                                        encoder.queueInputBuffer(inIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputDone = true
                                    } else {
                                        val maxSamples = inBuf.remaining() / 2
                                        val count = min(maxSamples, activeChunk.size - chunkOffset)
                                        val ptsUs = (globalCursor.toLong() * 1_000_000L) / mixer.sampleRate.toLong()
                                        inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                        for (k in 0 until count) {
                                            inBuf.putShort(activeChunk[chunkOffset + k])
                                        }
                                        encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                                        chunkOffset += count
                                        globalCursor += count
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
                                    packets.add(AudioMixRenderer.EncodedAudioPacket(data, pts, cleanFlags))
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
                    val durationUs = (mixer.totalSamples.toLong() * 1_000_000L) / mixer.sampleRate.toLong()
                    AudioMixRenderer.EncodedAudioTrack(finalFmt, packets, mixer.sampleRate, durationUs)
                } finally {
                    try { encoder?.stop() } catch (_: Exception) {}
                    try { encoder?.release() } catch (_: Exception) {}
                }
            }
            return encResult to mixer.stats()
        }
    }
}
