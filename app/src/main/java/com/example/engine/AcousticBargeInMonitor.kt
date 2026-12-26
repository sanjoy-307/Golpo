package com.example.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt

data class BargeInCapabilities(
    val hasMicPermission: Boolean,
    val hasAcousticEchoCanceler: Boolean,
    val hasNoiseSuppressor: Boolean
)

/**
 * Pure JVM-testable adaptive energy + sustained-frame speech detector for acoustic barge-in.
 * Tracks ambient noise floor, applies extra echo margin while TTS is playing, and requires
 * consecutive voiced frames so clicks/coughs do not falsely cut off TTS.
 */
class SpeechEnergyDetector(
    private val initialNoiseFloorDb: Float = -52f,
    private val speechMarginDb: Float = 14f,
    private val ttsEchoExtraMarginDb: Float = 8f,
    private val minSustainedFrames: Int = 3,
    private val minAbsoluteSpeechDb: Float = -34f
) {
    private var noiseFloorDb: Float = initialNoiseFloorDb
    private var consecutiveVoicedFrames: Int = 0

    val currentNoiseFloorDb: Float
        get() = noiseFloorDb

    fun reset() {
        noiseFloorDb = initialNoiseFloorDb
        consecutiveVoicedFrames = 0
    }

    /**
     * Returns true once sustained speech energy exceeds adaptive threshold while TTS plays.
     */
    fun processPcm16Frame(samples: ShortArray, count: Int = samples.size, ttsPlaying: Boolean): Boolean {
        val rmsDb = computeRmsDb(samples, count)
        return processDbFrame(rmsDb, ttsPlaying)
    }

    fun processDbFrame(rmsDb: Float, ttsPlaying: Boolean): Boolean {
        if (!rmsDb.isFinite()) return false
        val clamped = rmsDb.coerceIn(-90f, 0f)
        val requiredMargin = speechMarginDb + if (ttsPlaying) ttsEchoExtraMarginDb else 0f
        val thresholdDb = maxOf(minAbsoluteSpeechDb, noiseFloorDb + requiredMargin)

        if (clamped >= thresholdDb) {
            consecutiveVoicedFrames++
            if (consecutiveVoicedFrames >= minSustainedFrames.coerceAtLeast(1)) {
                consecutiveVoicedFrames = 0
                return true
            }
        } else {
            consecutiveVoicedFrames = 0
            // Adapt noise floor smoothly: drop faster toward quiet rooms, rise gently on steady noise
            val alpha = if (clamped < noiseFloorDb) 0.15f else 0.03f
            noiseFloorDb = (noiseFloorDb + (clamped - noiseFloorDb) * alpha).coerceIn(-75f, -18f)
        }
        return false
    }

    companion object {
        fun computeRmsDb(samples: ShortArray, count: Int = samples.size): Float {
            val n = count.coerceIn(0, samples.size)
            if (n <= 0) return -90f
            var sumSq = 0.0
            for (i in 0 until n) {
                val v = samples[i] / 32768.0
                sumSq += v * v
            }
            val rms = sqrt(sumSq / n)
            if (rms <= 1e-6) return -90f
            return (20.0 * log10(rms)).toFloat().coerceIn(-90f, 0f)
        }
    }
}

/**
 * Real Android AudioRecord acoustic barge-in monitor.
 * Captures VOICE_COMMUNICATION audio with AcousticEchoCanceler + NoiseSuppressor (when available),
 * detects sustained user speech above adaptive noise floor while TTS speaks, and stops/releases
 * AudioRecord immediately before handing control back to SpeechRecognizer.
 *
 * NOTE: Acoustic echo cancellation quality depends heavily on physical speaker/mic hardware
 * and cannot be acoustically verified in a headless cloud build container.
 */
class AcousticBargeInMonitor(
    private val context: Context,
    private val sampleRate: Int = 16000
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var workerThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private val detector = SpeechEnergyDetector()

    fun capabilities(): BargeInCapabilities {
        val perm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val hasAec = try {
            AcousticEchoCanceler.isAvailable()
        } catch (_: Throwable) {
            false
        }
        val hasNs = try {
            NoiseSuppressor.isAvailable()
        } catch (_: Throwable) {
            false
        }
        return BargeInCapabilities(perm, hasAec, hasNs)
    }

    @SuppressLint("MissingPermission")
    fun startMonitoring(
        isTtsSpeaking: () -> Boolean,
        onBargeInDetected: () -> Unit,
        onUnavailable: (String) -> Unit = {}
    ): Boolean {
        stop()
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            onUnavailable("মাইক্রোফোন অনুমতি না থাকায় অ্যাকোস্টিক barge-in চালু হয়নি")
            return false
        }

        val minBuf = try {
            AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        } catch (_: Throwable) {
            AudioRecord.ERROR_BAD_VALUE
        }
        if (minBuf <= 0) {
            onUnavailable("এই ডিভাইসে অডিও ইনপুট বাফার তৈরি করা যায়নি")
            return false
        }

        val frameSamples = (sampleRate * 0.04f).toInt().coerceAtLeast(320) // ~40ms frames
        val bufferBytes = maxOf(minBuf, frameSamples * 4)

        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        } catch (_: SecurityException) {
            onUnavailable("মাইক্রোফোন অনুমতি প্রত্যাখ্যাত")
            return false
        } catch (_: Throwable) {
            onUnavailable("AudioRecord চালু করা যায়নি")
            return false
        }

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            try { rec.release() } catch (_: Throwable) {}
            onUnavailable("মাইক্রোফোন হার্ডওয়্যার প্রস্তুত নয়")
            return false
        }

        synchronized(this) {
            audioRecord = rec
            val sessionId = rec.audioSessionId
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                }
            } catch (_: Throwable) {}
            try {
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                }
            } catch (_: Throwable) {}
        }

        detector.reset()
        running.set(true)

        return try {
            rec.startRecording()
            val thread = Thread {
                val frame = ShortArray(frameSamples)
                try {
                    while (running.get()) {
                        val read = rec.read(frame, 0, frame.size)
                        if (read > 0) {
                            val triggered = detector.processPcm16Frame(
                                samples = frame,
                                count = read,
                                ttsPlaying = isTtsSpeaking()
                            )
                            if (triggered && running.compareAndSet(true, false)) {
                                releaseAudioObjects()
                                onBargeInDetected()
                                break
                            }
                        } else if (
                            read == AudioRecord.ERROR_INVALID_OPERATION ||
                            read == AudioRecord.ERROR_BAD_VALUE ||
                            read == AudioRecord.ERROR_DEAD_OBJECT
                        ) {
                            break
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    releaseAudioObjects()
                }
            }.apply {
                name = "GolpokarAcousticBargeIn"
                isDaemon = true
                start()
            }
            workerThread = thread
            true
        } catch (_: Throwable) {
            running.set(false)
            releaseAudioObjects()
            onUnavailable("অ্যাকোস্টিক barge-in রেকর্ডিং শুরু করা যায়নি")
            false
        }
    }

    fun stop() {
        running.set(false)
        val t = workerThread
        workerThread = null
        releaseAudioObjects()
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(400L)
            } catch (_: InterruptedException) {}
        }
    }

    private fun releaseAudioObjects() {
        synchronized(this) {
            try { aec?.release() } catch (_: Throwable) {}
            aec = null
            try { ns?.release() } catch (_: Throwable) {}
            ns = null
            val rec = audioRecord
            audioRecord = null
            if (rec != null) {
                try { rec.stop() } catch (_: Throwable) {}
                try { rec.release() } catch (_: Throwable) {}
            }
        }
    }
}
