package com.example.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.data.ProjectCodec
import com.example.domain.CartoonScene
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

/**
 * Extracts real RMS amplitude envelopes from dialogue audio files (WAV PCM directly +
 * MediaExtractor/MediaCodec fallback via AudioMixRenderer) for amplitude-driven lip-sync.
 */
object AudioWaveformEngine {
    const val ENVELOPE_FPS = 30
    private const val EXTRACT_SAMPLE_RATE = 16000
    private const val NOISE_FLOOR_RMS = 0.015f

    private val envelopeCache = object : LinkedHashMap<String, FloatArray>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
            size > 24
    }

    fun clearCache() {
        synchronized(envelopeCache) {
            envelopeCache.clear()
        }
    }

    /**
     * Pure JVM-testable RMS amplitude envelope extraction from mono float PCM [-1, 1].
     * Silence frames below NOISE_FLOOR_RMS strictly output 0f so mouths stay closed during pauses.
     */
    fun computeEnvelopeFromPcm(
        pcm: FloatArray,
        sampleRate: Int = EXTRACT_SAMPLE_RATE,
        fps: Int = ENVELOPE_FPS
    ): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0 || fps <= 0) return FloatArray(0)
        val hop = (sampleRate / fps).coerceAtLeast(1)
        val frameCount = ((pcm.size + hop - 1) / hop).coerceAtLeast(1)
        val rawRms = FloatArray(frameCount)
        var peakRms = 0f

        for (f in 0 until frameCount) {
            val start = f * hop
            val end = (start + hop).coerceAtMost(pcm.size)
            val len = (end - start).coerceAtLeast(1)
            var sumSq = 0.0
            for (i in start until end) {
                val s = pcm[i]
                if (s.isFinite()) sumSq += (s * s)
            }
            val rms = sqrt(sumSq / len).toFloat()
            rawRms[f] = rms
            if (rms > peakRms) peakRms = rms
        }

        if (peakRms < NOISE_FLOOR_RMS) {
            return FloatArray(frameCount) // Entire clip is silence -> mouth remains closed
        }

        // Normalize gently against realistic ceiling so soft whispers stay softer than loud speech
        val normRef = maxOf(peakRms, 0.25f)
        val out = FloatArray(frameCount)
        var prev = 0f
        for (f in 0 until frameCount) {
            val r = rawRms[f]
            val target = if (r < NOISE_FLOOR_RMS) 0f else ((r - NOISE_FLOOR_RMS) / (normRef - NOISE_FLOOR_RMS)).coerceIn(0f, 1f)
            // Fast attack, crisp silence release so mouths fully close during pauses
            val alpha = when {
                target == 0f -> 0.78f
                target > prev -> 0.76f
                else -> 0.48f
            }
            val smoothed = prev + (target - prev) * alpha
            out[f] = if (target == 0f && smoothed < 0.08f) 0f else smoothed.coerceIn(0f, 1f)
            prev = out[f]
        }
        return out
    }

    /**
     * Loads or retrieves cached real waveform envelope for a local audio file.
     * Returns null when no file exists or decoding fails.
     */
    fun getOrExtractEnvelope(audioPath: String?): FloatArray? {
        if (audioPath.isNullOrBlank() || !ProjectCodec.isAllowedLocalPath(audioPath)) return null
        val file = File(audioPath)
        if (!file.exists() || !file.isFile || file.length() <= 44L) return null
        val key = "${file.canonicalPath}:${file.lastModified()}:${file.length()}"
        synchronized(envelopeCache) {
            envelopeCache[key]?.let { return it }
        }
        val pcm = AudioMixRenderer.decodeAudioToMonoFloat(file, EXTRACT_SAMPLE_RATE) ?: return null
        val env = computeEnvelopeFromPcm(pcm, EXTRACT_SAMPLE_RATE, ENVELOPE_FPS)
        synchronized(envelopeCache) {
            envelopeCache[key] = env
        }
        return env
    }

    /**
     * Maps envelope amplitude at playback time to mouth openness [0f..1f].
     * - Returns 0f for silence / muted / non-speaking windows.
     * - Scales openness smoothly by dialogue `volume`.
     */
    fun sampleMouthOpenness(
        envelope: FloatArray?,
        localSpeechSec: Float,
        speechDurSec: Float,
        volume: Float,
        isSpeaking: Boolean,
        speed: Float = 1f,
        trimStartSec: Float = 0f,
        trimEndSec: Float = 0f
    ): Float {
        if (!isSpeaking || volume <= 0.01f) return 0f
        if (envelope == null || envelope.isEmpty()) return -1f
        val safeSpeed = if (speed.isFinite()) speed.coerceIn(0.5f, 2f) else 1f
        val safeTrimStart = if (trimStartSec.isFinite()) trimStartSec.coerceAtLeast(0f) else 0f
        val sourceTimeSec = safeTrimStart + localSpeechSec.coerceAtLeast(0f) * safeSpeed
        if (trimEndSec.isFinite() && trimEndSec > safeTrimStart && sourceTimeSec > trimEndSec) {
            return 0f
        }
        val frameIdx = (sourceTimeSec * ENVELOPE_FPS).toInt()
        if (frameIdx !in envelope.indices) return 0f
        val amp = envelope[frameIdx].coerceIn(0f, 1f)
        if (amp < 0.04f) return 0f
        val scaled = (0.12f + amp * 0.88f) * volume.coerceIn(0f, 1.4f)
        return scaled.coerceIn(0f, 1f)
    }

    fun resolveMouthOpennessForScene(
        scene: CartoonScene,
        localTimeSec: Float,
        sceneDurationSec: Float
    ): Float {
        val window = scene.resolveActiveDialogueWindow(localTimeSec, sceneDurationSec) ?: return 0f
        val line = window.line
        if (line.audioPath.isNullOrBlank()) return -1f
        val env = getOrExtractEnvelope(line.audioPath) ?: return -1f
        return sampleMouthOpenness(
            envelope = env,
            localSpeechSec = (localTimeSec - window.startSec).coerceAtLeast(0f),
            speechDurSec = window.speechDurationSec,
            volume = line.volume,
            isSpeaking = true,
            speed = line.speed,
            trimStartSec = line.trimStartSec,
            trimEndSec = line.trimEndSec
        )
    }
}

data class PreviewBgmMixState(
    val mood: String = "none",
    val ambientId: String = "none",
    val bgmVolume: Float = 0.35f,
    val ambientVolume: Float = 0.35f,
    val isDucked: Boolean = false,
    val isMuted: Boolean = false
)

/**
 * Live Preview procedural Mood BGM + Ambient AudioTrack streamer.
 * Reuses AudioMixRenderer's exact waveform generators so live Preview audio matches MP4 export.
 */
class MoodBgmPreviewPlayer(
    private val sampleRate: Int = AudioMixRenderer.DEFAULT_SAMPLE_RATE
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var state = PreviewBgmMixState()
    @Volatile
    private var running = false
    @Volatile
    private var sampleCursor: Long = 0L
    private var streamJob: Job? = null
    private var track: AudioTrack? = null

    fun currentState(): PreviewBgmMixState = state

    fun isRunning(): Boolean = running

    fun updateMix(
        mood: String,
        ambientId: String,
        bgmVolume: Float,
        ambientVolume: Float,
        isDucked: Boolean,
        isMuted: Boolean
    ) {
        state = PreviewBgmMixState(
            mood = mood.ifBlank { "none" },
            ambientId = ambientId.ifBlank { "none" },
            bgmVolume = if (bgmVolume.isFinite()) bgmVolume.coerceIn(0f, 1f) else 0f,
            ambientVolume = if (ambientVolume.isFinite()) ambientVolume.coerceIn(0f, 1f) else 0f,
            isDucked = isDucked,
            isMuted = isMuted
        )
    }

    fun seekToSec(sec: Float) {
        sampleCursor = (sec.coerceAtLeast(0f) * sampleRate).toLong()
    }

    fun start() {
        if (running) return
        running = true
        streamJob?.cancel()
        streamJob = scope.launch {
            val chunkSamples = (sampleRate / 10).coerceAtLeast(512) // 100ms chunks
            val pcm16 = ShortArray(chunkSamples)
            var currentGain = 1f
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(chunkSamples * 2)
                val built = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, chunkSamples * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track = built
                built.play()

                val ambientDspState = AudioMixRenderer.AmbientDspState()
                var lastAmbientId = ""
                while (isActive && running) {
                    val s = state
                    if (s.ambientId != lastAmbientId) {
                        ambientDspState.lp = 0f
                        ambientDspState.lp2 = 0f
                        ambientDspState.oscPhase = 0.0
                        lastAmbientId = s.ambientId
                    }
                    val targetGain = when {
                        s.isMuted -> 0f
                        s.isDucked -> 0.34f
                        else -> 1f
                    }
                    val bgmChunk = AudioMixRenderer.generateMoodBgmChunk(
                        mood = s.mood,
                        sampleCount = chunkSamples,
                        sampleRate = sampleRate,
                        volume = s.bgmVolume * 0.24f,
                        startSampleOffset = sampleCursor
                    )
                    val ambChunk = AudioMixRenderer.generateAmbientFloatSamples(
                        ambientId = s.ambientId,
                        sampleCount = chunkSamples,
                        sampleRate = sampleRate,
                        volume = s.ambientVolume * 0.26f,
                        startSampleOffset = sampleCursor,
                        dspState = ambientDspState
                    )
                    for (i in 0 until chunkSamples) {
                        currentGain += (targetGain - currentGain) * 0.015f
                        val mixed = ((bgmChunk[i] + ambChunk[i]) * currentGain).coerceIn(-1f, 1f)
                        pcm16[i] = (mixed * Short.MAX_VALUE).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                    }
                    val written = built.write(pcm16, 0, chunkSamples)
                    if (written < 0) break
                    sampleCursor += chunkSamples
                }
            } catch (_: Throwable) {
                // Headless JVM or unavailable audio output mixer
            } finally {
                releaseTrack()
            }
        }
    }

    fun pause() {
        running = false
        streamJob?.cancel()
        streamJob = null
        releaseTrack()
    }

    fun stop() {
        pause()
        sampleCursor = 0L
    }

    private fun releaseTrack() {
        val t = track
        track = null
        if (t != null) {
            try { t.pause() } catch (_: Throwable) {}
            try { t.flush() } catch (_: Throwable) {}
            try { t.release() } catch (_: Throwable) {}
        }
    }
}
