package com.example.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Real Android TextToSpeech provider with honest language availability checks.
 * Never fabricates fake voice audio when a language pack is unavailable.
 */
class TtsVoiceProvider(
    private val context: Context,
    audioSessionManager: AudioSessionManager? = null
) : VoiceProvider {
    @Volatile
    private var sessionManager: AudioSessionManager? = audioSessionManager

    internal fun attachAudioSessionManager(manager: AudioSessionManager) {
        sessionManager = manager
    }

    private val _status = MutableStateFlow(
        VoiceStatus(
            isReady = false,
            hasBanglaVoice = false,
            hasEnglishVoice = false,
            messageBn = "ভয়েস ইঞ্জিন চালু হচ্ছে..."
        )
    )
    override val status: StateFlow<VoiceStatus> = _status.asStateFlow()

    @Volatile
    private var released = false
    private var tts: TextToSpeech? = null
    private val pendingCallbacks = ConcurrentHashMap<String, (Boolean) -> Unit>()
    @Volatile
    private var activeUtteranceId: String? = null
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    init {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (!released) initTts()
        }
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(context.applicationContext) { code ->
                if (released) return@TextToSpeech
                if (code == TextToSpeech.SUCCESS) {
                    val engine = tts
                    val bnResult = engine?.isLanguageAvailable(Locale("bn", "BD")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    val bnInResult = engine?.isLanguageAvailable(Locale("bn", "IN")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    val hasBn = bnResult >= TextToSpeech.LANG_AVAILABLE || bnInResult >= TextToSpeech.LANG_AVAILABLE
                    val hasEn = (engine?.isLanguageAvailable(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE

                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId == null || utteranceId == activeUtteranceId) {
                                _isSpeaking.value = true
                            }
                        }
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == null || utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _isSpeaking.value = false
                                sessionManager?.abandonFocus(FocusPurpose.TTS)
                            }
                            utteranceId?.let { id -> pendingCallbacks.remove(id)?.invoke(true) }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == null || utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _isSpeaking.value = false
                                sessionManager?.abandonFocus(FocusPurpose.TTS)
                            }
                            utteranceId?.let { id -> pendingCallbacks.remove(id)?.invoke(false) }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId == null || utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _isSpeaking.value = false
                                sessionManager?.abandonFocus(FocusPurpose.TTS)
                            }
                            utteranceId?.let { id -> pendingCallbacks.remove(id)?.invoke(false) }
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (utteranceId == null || utteranceId == activeUtteranceId) {
                                activeUtteranceId = null
                                _isSpeaking.value = false
                                sessionManager?.abandonFocus(FocusPurpose.TTS)
                            }
                            utteranceId?.let { id -> pendingCallbacks.remove(id)?.invoke(false) }
                        }
                    })

                    val installedCount = try {
                        engine?.voices?.count { !it.isNetworkConnectionRequired } ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    val engineName = try {
                        engine?.defaultEngine.orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val msg = when {
                        hasBn && installedCount >= 2 -> "বাংলা ও ইংরেজি TTS প্রস্তুত ($installedCount টি অফলাইন ভয়েস)"
                        hasBn -> "বাংলা ও ইংরেজি TTS প্রস্তুত (ডিভাইসে মাত্র $installedCount টি ভয়েস প্যাক)"
                        hasEn -> "ইংরেজি TTS প্রস্তুত (ডিভাইসে বাংলা ভয়েস প্যাক নেই — রেকর্ড বা অডিও আপলোড করুন)"
                        else -> "ডিভাইসে TTS ভয়েস প্যাক পাওয়া যায়নি"
                    }
                    _status.value = VoiceStatus(
                        isReady = true,
                        hasBanglaVoice = hasBn,
                        hasEnglishVoice = hasEn,
                        messageBn = msg,
                        availableVoicesCount = installedCount,
                        voiceEngineName = engineName
                    )
                } else {
                    _status.value = VoiceStatus(
                        isReady = false,
                        hasBanglaVoice = false,
                        hasEnglishVoice = false,
                        messageBn = "এই ডিভাইসে Text-to-Speech চালু করা যায়নি। নিজের ভয়েস রেকর্ড বা অডিও আমদানি করুন।"
                    )
                }
            }
        } catch (e: Exception) {
            _status.value = VoiceStatus(
                isReady = false,
                hasBanglaVoice = false,
                hasEnglishVoice = false,
                messageBn = "TTS ত্রুটি: ${e.message ?: "অজানা সমস্যা"}"
            )
        }
    }

    private fun pickLocale(language: String): Locale {
        val norm = language.trim().lowercase(Locale.ROOT)
        return when {
            norm == "english" || norm.startsWith("en") -> Locale.US
            norm == "hindi" || norm.startsWith("hi") -> Locale("hi", "IN")
            else -> {
                val engine = tts
                if (engine != null && engine.isLanguageAvailable(Locale("bn", "BD")) >= TextToSpeech.LANG_AVAILABLE) {
                    Locale("bn", "BD")
                } else {
                    Locale("bn", "IN")
                }
            }
        }
    }

    /**
     * Selects a distinct installed Android TTS Voice matching the character's profile when
     * the device provides multiple voices for the target locale. Never fakes missing voices.
     */
    fun selectVoiceForCharacter(locale: Locale, profile: CharacterVoiceProfile): String? {
        val engine = tts ?: return null
        return try {
            val matching = engine.voices
                ?.filter { v ->
                    v.locale.language.equals(locale.language, ignoreCase = true) && !v.isNetworkConnectionRequired
                }
                .orEmpty()
            val pickedName = VoiceProfileResolver.pickDistinctAndroidVoice(
                matching.map { it.name },
                profile
            ) ?: return null
            val target = matching.firstOrNull { it.name == pickedName } ?: return null
            engine.voice = target
            target.name
        } catch (_: Exception) {
            null
        }
    }

    override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) {
        speakPreviewInternal(text = text, language = language, speed = speed, pitch = pitch, plan = null)
    }

    override fun speakPreviewForPlan(text: String, language: String, plan: VoiceDeliveryPlan) {
        speakPreviewInternal(
            text = text,
            language = language,
            speed = plan.effectiveSpeed,
            pitch = plan.effectivePitch,
            plan = plan
        )
    }

    private fun speakPreviewInternal(
        text: String,
        language: String,
        speed: Float,
        pitch: Float,
        plan: VoiceDeliveryPlan?
    ) {
        val engine = tts ?: return
        if (!_status.value.isReady || text.isBlank()) return
        if (sessionManager?.isCallActive() == true) {
            _status.value = _status.value.copy(
                messageBn = "ফোন কল চলাকালীন TTS প্রিভিউ স্থগিত রাখা হয়েছে।"
            )
            return
        }
        var acquiredFocus = false
        try {
            val locale = pickLocale(language)
            val avail = engine.isLanguageAvailable(locale)
            if (avail < TextToSpeech.LANG_AVAILABLE) {
                // Report honest status instead of silently dropping speech request
                _status.value = _status.value.copy(
                    messageBn = "এই ভাষার (${language}) TTS ভয়েস প্যাক ডিভাইসে নেই — রেকর্ড বা অডিও আপলোড করুন।"
                )
                return
            }
            val sm = sessionManager
            if (sm != null) {
                if (!sm.requestFocus(FocusPurpose.TTS)) return
                acquiredFocus = true
            }
            engine.language = locale
            if (plan != null) {
                selectVoiceForCharacter(locale, plan.profile)
            }
            val normalizedText = VoiceTextNormalizer.normalizeForTts(
                raw = text,
                language = language,
                emotion = plan?.emotion ?: VoiceEmotion.NORMAL
            ).ifBlank { text }
            val appliedRate = if (plan != null) speed.coerceIn(0.76f, 1.30f) else speed.coerceIn(0.5f, 2.0f)
            val appliedPitch = if (plan != null) pitch.coerceIn(0.80f, 1.32f) else pitch.coerceIn(0.5f, 2.0f)
            engine.setSpeechRate(appliedRate)
            engine.setPitch(appliedPitch)
            val uttId = "preview_${UUID.randomUUID()}"
            activeUtteranceId = uttId
            // Mark speaking synchronously BEFORE async binder call to prevent mic echo window
            _isSpeaking.value = true
            val res = engine.speak(normalizedText, TextToSpeech.QUEUE_FLUSH, null, uttId)
            if (res == TextToSpeech.ERROR) {
                if (activeUtteranceId == uttId) {
                    activeUtteranceId = null
                    _isSpeaking.value = false
                    if (acquiredFocus) sessionManager?.abandonFocus(FocusPurpose.TTS)
                }
                _status.value = _status.value.copy(messageBn = "TTS ভয়েস চালু করতে ব্যর্থ হয়েছে।")
            }
        } catch (_: Exception) {
            activeUtteranceId = null
            _isSpeaking.value = false
            if (acquiredFocus) sessionManager?.abandonFocus(FocusPurpose.TTS)
            // Device TTS service disconnected; do not crash
        }
    }

    override fun stop() {
        activeUtteranceId = null
        _isSpeaking.value = false
        sessionManager?.abandonFocus(FocusPurpose.TTS)
        val callbacks = pendingCallbacks.values.toList()
        pendingCallbacks.clear()
        callbacks.forEach { cb ->
            try { cb(false) } catch (_: Exception) {}
        }
        try {
            tts?.stop()
        } catch (_: Exception) {}
    }

    override suspend fun synthesizeToWav(
        text: String,
        language: String,
        speed: Float,
        pitch: Float,
        outputFile: File
    ): Result<Float> = synthesizeToWavInternal(text, language, speed, pitch, outputFile, plan = null)

    override suspend fun synthesizeToWavForPlan(
        text: String,
        language: String,
        plan: VoiceDeliveryPlan,
        outputFile: File
    ): Result<Float> = synthesizeToWavInternal(
        text = text,
        language = language,
        speed = plan.effectiveSpeed,
        pitch = plan.effectivePitch,
        outputFile = outputFile,
        plan = plan
    )

    private suspend fun synthesizeToWavInternal(
        text: String,
        language: String,
        speed: Float,
        pitch: Float,
        outputFile: File,
        plan: VoiceDeliveryPlan?
    ): Result<Float> {
        val engine = tts
        if (engine == null || !_status.value.isReady) {
            return Result.failure(IllegalStateException("ডিভাইসের TTS ইঞ্জিন প্রস্তুত নয়।"))
        }
        if (text.isBlank()) {
            return Result.failure(IllegalArgumentException("সংলাপ খালি।"))
        }
        return try {
            val locale = pickLocale(language)
            val avail = engine.isLanguageAvailable(locale)
            if (avail < TextToSpeech.LANG_AVAILABLE) {
                val langLabel = when (language.lowercase(Locale.ROOT)) {
                    "english" -> "ইংরেজি"
                    "hindi" -> "হিন্দি"
                    else -> "বাংলা"
                }
                return Result.failure(
                    IllegalStateException("ডিভাইসে $langLabel TTS ভয়েস প্যাক ইনস্টল নেই। Settings → Text-to-Speech থেকে ভাষা ডাউনলোড করুন অথবা নিজে রেকর্ড করুন।")
                )
            }
            // Stop any colliding speakPreview before synthesizing offline WAV and abandon TTS focus cleanly
            if (_isSpeaking.value) {
                try { engine.stop() } catch (_: Exception) {}
                activeUtteranceId = null
                _isSpeaking.value = false
                sessionManager?.abandonFocus(FocusPurpose.TTS)
            }
            engine.language = locale
            if (plan != null) {
                selectVoiceForCharacter(locale, plan.profile)
            }
            val normalizedText = VoiceTextNormalizer.normalizeForTts(
                raw = text,
                language = language,
                emotion = plan?.emotion ?: VoiceEmotion.NORMAL
            ).ifBlank { text }
            val appliedRate = if (plan != null) speed.coerceIn(0.76f, 1.30f) else speed.coerceIn(0.5f, 2.0f)
            val appliedPitch = if (plan != null) pitch.coerceIn(0.80f, 1.32f) else pitch.coerceIn(0.5f, 2.0f)
            engine.setSpeechRate(appliedRate)
            engine.setPitch(appliedPitch)

            val utteranceId = "synth_${UUID.randomUUID()}"
            val timeoutMs = computeSynthesisTimeoutMs(normalizedText.length)
            val ok = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    pendingCallbacks[utteranceId] = { success ->
                        if (cont.isActive) cont.resume(success)
                    }
                    cont.invokeOnCancellation { pendingCallbacks.remove(utteranceId) }
                    val params = Bundle()
                    val statusCode = engine.synthesizeToFile(normalizedText, params, outputFile, utteranceId)
                    if (statusCode != TextToSpeech.SUCCESS) {
                        pendingCallbacks.remove(utteranceId)
                        if (cont.isActive) cont.resume(false)
                    }
                }
            } ?: false
            if (ok && outputFile.exists() && outputFile.length() > 44L) {
                val dspDur = if (plan != null) {
                    VoiceDspProcessor.applyDeliveryDspToWavFile(outputFile, plan).getOrNull()
                } else null
                val durSec = dspDur ?: estimateWavDurationSec(outputFile)
                Result.success(durSec.coerceAtLeast(0.5f))
            } else {
                pendingCallbacks.remove(utteranceId)
                if (outputFile.exists()) outputFile.delete()
                Result.failure(IllegalStateException("ভয়েস WAV ফাইল তৈরি করা যায়নি (টাইমআউট বা ভয়েস প্যাক ত্রুটি)।"))
            }
        } catch (e: Exception) {
            if (outputFile.exists()) outputFile.delete()
            Result.failure(IllegalStateException("TTS ত্রুটি: ${e.message ?: "অজানা সমস্যা"}", e))
        }
    }

    internal fun parseWavDurationFromHeader(file: File): Float? = try {
        if (!file.exists() || file.length() < 44L) return null
        val header = ByteArray(minOf(file.length(), 65536L).toInt())
        file.inputStream().use { it.read(header) }
        if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(header, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) return null
        val bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var byteRate = 0
        var dataSize = -1L
        while (pos + 8 <= header.size) {
            val id = String(header, pos, 4, Charsets.US_ASCII)
            val sz = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val body = pos + 8
            if (id == "fmt " && body + 12 <= header.size) {
                byteRate = bb.getInt(body + 8)
            } else if (id == "data") {
                dataSize = if (sz > 0L) sz else (file.length() - body).coerceAtLeast(0L)
                break
            }
            val next = body + sz + (sz and 1L)
            if (next <= pos || next > Int.MAX_VALUE) break
            pos = next.toInt()
        }
        if (byteRate > 0 && dataSize > 0L) dataSize.toFloat() / byteRate.toFloat() else null
    } catch (_: Exception) {
        null
    }

    private fun estimateWavDurationSec(file: File): Float {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (ms > 0L) ms / 1000f else (parseWavDurationFromHeader(file) ?: ((file.length() - 44L) / 32000f).coerceAtLeast(0.5f))
        } catch (_: Exception) {
            (parseWavDurationFromHeader(file) ?: ((file.length() - 44L) / 32000f)).coerceAtLeast(0.5f)
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {}
        }
    }

    override fun release() {
        released = true
        activeUtteranceId = null
        _isSpeaking.value = false
        sessionManager?.abandonFocus(FocusPurpose.TTS)
        val callbacks = pendingCallbacks.values.toList()
        pendingCallbacks.clear()
        callbacks.forEach { cb ->
            try { cb(false) } catch (_: Exception) {}
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }

    companion object {
        internal fun computeSynthesisTimeoutMs(textLength: Int): Long =
            (30_000L + textLength.coerceAtLeast(0).toLong() * 60L).coerceIn(30_000L, 90_000L)
    }
}

/**
 * Real MediaRecorder wrapper for voice recording (M4A/AAC).
 * Guarantees stop/release cleanup even if start or stop throws.
 */
class AudioRecorderHelper(
    private val context: Context,
    private val audioSessionManager: AudioSessionManager? = null
) {
    private var recorder: MediaRecorder? = null
    var currentFile: File? = null
        private set
    private var startTimeMs: Long = 0L

    fun startRecording(outputFile: File): Result<Unit> = runCatching {
        stopAndReleaseQuietly()
        if (audioSessionManager != null) {
            if (audioSessionManager.isCallActive()) {
                throw IllegalStateException("ফোন কল চলাকালীন রেকর্ডিং শুরু করা যাবে না।")
            }
            if (!audioSessionManager.requestFocus(FocusPurpose.RECORDING)) {
                throw IllegalStateException("অন্য অ্যাপ অডিও ফোকাস ধরে রাখায় রেকর্ডিং শুরু করা যায়নি।")
            }
            audioSessionManager.activatePreferredCommunicationRoute()
        }
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mr.setAudioSamplingRate(44100)
        mr.setAudioEncodingBitRate(96000)
        mr.setOutputFile(outputFile.absolutePath)
        mr.prepare()
        mr.start()
        recorder = mr
        currentFile = outputFile
        startTimeMs = System.currentTimeMillis()
    }.onFailure {
        stopAndReleaseQuietly()
        try {
            if (outputFile.exists()) outputFile.delete()
        } catch (_: Exception) {}
        currentFile = null
    }

    fun cancelRecording() {
        val file = currentFile
        stopAndReleaseQuietly()
        currentFile = null
        try {
            if (file != null && file.exists()) file.delete()
        } catch (_: Exception) {}
    }

    fun stopRecording(): Result<Pair<File, Float>> {
        val file = currentFile
            ?: return Result.failure(IllegalStateException("কোনো রেকর্ডিং চালু নেই।"))
        currentFile = null
        val elapsedSec = ((System.currentTimeMillis() - startTimeMs) / 1000f).coerceAtLeast(0.3f)
        return runCatching {
            recorder?.stop()
            stopAndReleaseQuietly()
            if (!file.exists() || file.length() < 100L) {
                throw IllegalStateException("রেকর্ড করা অডিও ফাইলটি খালি।")
            }
            file to elapsedSec
        }.onFailure {
            stopAndReleaseQuietly()
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {}
        }
    }

    fun maxAmplitude(): Int = try {
        recorder?.maxAmplitude ?: 0
    } catch (_: Exception) {
        0
    }

    fun stopAndReleaseQuietly() {
        try {
            recorder?.reset()
        } catch (_: Exception) {}
        try {
            recorder?.release()
        } catch (_: Exception) {}
        recorder = null
        audioSessionManager?.clearCommunicationRoute()
        audioSessionManager?.abandonFocus(FocusPurpose.RECORDING)
    }
}

/**
 * Real MediaPlayer wrapper preserving position across Pause/Resume
 * and resetting cleanly when switching audio sources.
 */
class AudioTimelinePlayer {
    private var player: MediaPlayer? = null
    private var loadedPath: String? = null

    fun play(path: String, volume: Float, loop: Boolean = false, seekMs: Int = 0) {
        if (!com.example.data.ProjectCodec.isAllowedLocalPath(path)) return
        val file = File(path)
        if (!file.exists()) return
        try {
            if (loadedPath != path || player == null) {
                stop()
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    isLooping = loop
                    prepare()
                    setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))
                    if (seekMs > 0) {
                        val dur = duration.coerceAtLeast(0)
                        val target = when {
                            dur > 0 && loop -> seekMs % dur
                            dur > 0 -> seekMs.coerceAtMost(dur)
                            else -> seekMs
                        }
                        seekTo(target)
                    }
                    start()
                }
                loadedPath = path
            } else {
                player?.let { mp ->
                    mp.isLooping = loop
                    mp.setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))
                    if (!mp.isPlaying) {
                        if (seekMs > 0) {
                            val dur = mp.duration.coerceAtLeast(0)
                            val target = when {
                                dur > 0 && loop -> seekMs % dur
                                dur > 0 -> seekMs.coerceAtMost(dur)
                                else -> seekMs
                            }
                            mp.seekTo(target)
                        }
                        mp.start()
                    }
                }
            }
        } catch (_: Exception) {
            stop()
        }
    }

    fun resume() {
        try {
            player?.let { mp ->
                if (!mp.isPlaying) mp.start()
            }
        } catch (_: Exception) {}
    }

    fun pause() {
        try {
            if (player?.isPlaying == true) player?.pause()
        } catch (_: Exception) {}
    }

    fun seekTo(positionMs: Int) {
        try {
            player?.let { mp ->
                val dur = mp.duration.coerceAtLeast(0)
                val target = if (dur > 0) positionMs.coerceIn(0, dur) else positionMs.coerceAtLeast(0)
                mp.seekTo(target)
            }
        } catch (_: Exception) {}
    }

    fun currentPositionMs(): Int = try {
        player?.currentPosition ?: 0
    } catch (_: Exception) {
        0
    }

    fun setVolume(volume: Float) {
        try {
            val v = volume.coerceIn(0f, 1f)
            player?.setVolume(v, v)
        } catch (_: Exception) {}
    }

    fun stop() {
        try {
            player?.stop()
        } catch (_: Exception) {}
        try {
            player?.release()
        } catch (_: Exception) {}
        player = null
        loadedPath = null
    }
}

/**
 * Synthesizes real PCM audio effects (boing, chime, boom, pop, ding, horn, zap, sad, whoosh)
 * using Android's native AudioTrack so SFX work completely offline with zero external assets.
 */
object SynthSfxPlayer {
    private const val SAMPLE_RATE = 22050

    suspend fun playSfx(sfxId: String, volume: Float = 0.6f) {
        if (sfxId == "none" || volume <= 0.01f) return
        withContext(Dispatchers.IO) {
            val samples = generateSfxSamples(sfxId, volume.coerceIn(0f, 1f))
            if (samples.isEmpty()) return@withContext
            val byteSize = samples.size * 2
            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(byteSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep((samples.size * 1000L / SAMPLE_RATE) + 80L)
            } catch (_: Exception) {
                // Device audio mixer unavailable (e.g. headless unit test JVM) or cancelled
            } finally {
                try { track?.stop() } catch (_: Exception) {}
                try { track?.release() } catch (_: Exception) {}
            }
        }
    }

    fun generateSfxSamples(sfxId: String, volume: Float, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val sr = sampleRate.coerceIn(8000, 48000)
        val durationSec = when (sfxId) {
            "pop", "ding", "impact" -> 0.25f
            "sad", "chime", "bell", "magic" -> 0.65f
            "footsteps", "clap", "phone", "explosion", "vehicle", "door" -> 0.72f
            "water" -> 0.55f
            "creature_roar" -> 1.15f
            "energy_vfx" -> 0.90f
            "thunder" -> 1.35f
            else -> 0.42f
        }
        val count = (sr * durationSec).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        var lp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / sr
            val p = i.toFloat() / count
            var h = (i.toLong() * 1103515245L + 12345L)
            h = h xor (h ushr 16)
            val noise = (((h and 0xFFFFL).toFloat() / 32767.5f) - 1f).coerceIn(-1f, 1f)

            val raw = when (sfxId) {
                "door" -> {
                    val knockPos = when {
                        t in 0.00f..0.14f -> t
                        t in 0.22f..0.36f -> t - 0.22f
                        t in 0.44f..0.58f -> t - 0.44f
                        else -> -1f
                    }
                    if (knockPos >= 0f) {
                        val env = exp((-knockPos * 28.0)).toFloat()
                        (sin(2.0 * PI * 145.0 * knockPos) * 0.75 + sin(2.0 * PI * 290.0 * knockPos) * 0.25).toFloat() * env
                    } else 0f
                }
                "footsteps" -> {
                    val stepPos = when {
                        t in 0.00f..0.18f -> t
                        t in 0.25f..0.43f -> t - 0.25f
                        t in 0.50f..0.68f -> t - 0.50f
                        else -> -1f
                    }
                    if (stepPos >= 0f) {
                        lp += (noise - lp) * 0.16f
                        val env = exp((-stepPos * 24.0)).toFloat()
                        (sin(2.0 * PI * 92.0 * stepPos).toFloat() * 0.55f + lp * 0.65f) * env
                    } else 0f
                }
                "clap" -> {
                    val cPos = when {
                        t in 0.00f..0.18f -> t
                        t in 0.24f..0.42f -> t - 0.24f
                        t in 0.48f..0.66f -> t - 0.48f
                        else -> -1f
                    }
                    if (cPos >= 0f) {
                        lp += (noise - lp) * 0.45f
                        val bp = noise - lp * 0.55f
                        val env = exp((-cPos * 32.0)).toFloat()
                        bp * env * 1.1f
                    } else 0f
                }
                "explosion" -> {
                    lp += (noise - lp) * (0.28f - p * 0.20f).coerceIn(0.05f, 0.3f)
                    val boomFreq = 95.0 * (1.0 - p * 0.68)
                    phase += 2.0 * PI * boomFreq / sr
                    val env = exp((-p * 3.1)).toFloat()
                    (lp * 0.78f + sin(phase).toFloat() * 0.52f) * env
                }
                "bell" -> {
                    val env = exp((-p * 2.8)).toFloat()
                    ((sin(2.0 * PI * 587.3 * t) * 0.55) +
                        (sin(2.0 * PI * 1174.6 * t) * 0.25) +
                        (sin(2.0 * PI * 1760.0 * t) * 0.20)).toFloat() * env
                }
                "phone" -> {
                    val ringOn = (t in 0.0f..0.28f) || (t in 0.38f..0.66f)
                    if (ringOn) {
                        val mod = 0.7f + 0.3f * sin(2.0 * PI * 18.0 * t).toFloat()
                        ((sin(2.0 * PI * 440.0 * t) * 0.5 + sin(2.0 * PI * 480.0 * t) * 0.5)).toFloat() * mod * 0.85f
                    } else 0f
                }
                "vehicle" -> {
                    val engineFreq = 68.0 + sin(p * PI) * 44.0
                    phase += 2.0 * PI * engineFreq / sr
                    val env = sin(p * PI).toFloat().coerceAtLeast(0.15f)
                    lp += (noise - lp) * 0.08f
                    (sin(phase).toFloat() * 0.55f + sin(phase * 2.0).toFloat() * 0.25f + lp * 0.35f) * env
                }
                "water" -> {
                    lp += (noise - lp) * 0.22f
                    val dropFreq = 360.0 + sin(t * 24.0) * 180.0
                    phase += 2.0 * PI * dropFreq / sr
                    val drop = sin(phase).toFloat() * 0.35f
                    val env = exp((-p * 3.4)).toFloat()
                    (lp * 0.65f + drop) * env
                }
                "magic" -> {
                    val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 1318.51)
                    val idx = (p * notes.size).toInt().coerceIn(0, notes.lastIndex)
                    val localP = (p * notes.size) - idx
                    val env = exp((-localP * 4.2)).toFloat() * (1f - p * 0.3f)
                    (sin(2.0 * PI * notes[idx] * t) * 0.65 + sin(2.0 * PI * notes[idx] * 2.0 * t) * 0.25).toFloat() * env
                }
                "impact" -> {
                    lp += (noise - lp) * 0.35f
                    val f = 140.0 * (1.0 - p * 0.78)
                    phase += 2.0 * PI * f / sr
                    val env = exp((-p * 7.5)).toFloat()
                    (sin(phase).toFloat() * 0.72f + lp * 0.55f) * env
                }
                "creature_roar" -> {
                    // Low growling FM carrier + resonant filtered breath noise + organic swell/decay
                    val env = (sin(p * PI).toFloat() * exp((-p * 1.1)).toFloat() * 1.35f).coerceIn(0f, 1f)
                    val growlRate = 34.0 + 18.0 * sin(2.0 * PI * 3.8 * t)
                    val baseFreq = 92.0 + 36.0 * sin(p * PI) - 24.0 * p + sin(2.0 * PI * growlRate * t) * 18.0
                    phase += 2.0 * PI * baseFreq.coerceIn(45.0, 180.0) / sr
                    lp += (noise - lp) * (0.14f + 0.12f * sin(p * PI).toFloat())
                    val sub = sin(phase).toFloat() * 0.55f + sin(phase * 1.5).toFloat() * 0.25f
                    (sub + lp * 0.62f) * env
                }
                "energy_vfx" -> {
                    // Harmonic sci-fi charge sweep + shimmer modulation
                    val env = (minOf(1f, p * 8f) * exp((-p * 1.8)).toFloat()).coerceIn(0f, 1f)
                    val sweepFreq = 260.0 + 920.0 * (p * p)
                    phase += 2.0 * PI * sweepFreq / sr
                    val shimmer = 0.72f + 0.28f * sin(2.0 * PI * 32.0 * t).toFloat()
                    lp += (noise - lp) * (0.10f + 0.25f * p)
                    (sin(phase).toFloat() * 0.48f + sin(phase * 2.01).toFloat() * 0.30f + lp * 0.28f) * shimmer * env
                }
                "thunder" -> {
                    // Sharp initial lightning crack + long rolling low-pass rumble
                    val crack = if (p < 0.08f) noise * exp((-p * 42.0)).toFloat() * 0.95f else 0f
                    val rumbleMod = 0.62f + 0.38f * sin(2.0 * PI * 4.5 * t).toFloat() * sin(2.0 * PI * 1.9 * t).toFloat()
                    lp += (noise - lp) * (0.045f + 0.06f * (1f - p))
                    val rumbleEnv = exp((-p * 1.9)).toFloat()
                    crack + (lp * 1.15f * rumbleMod * rumbleEnv)
                }
                else -> {
                    val freq = when (sfxId) {
                        "boing" -> 220.0 + sin(t * 28.0) * 90.0 + p * 180.0
                        "chime" -> if (p < 0.5f) 660.0 else 990.0
                        "boom" -> 110.0 * (1.0 - p * 0.72)
                        "whoosh" -> 380.0 + sin(p * PI) * 540.0
                        "pop" -> 520.0 - p * 340.0
                        "ding" -> 1046.0
                        "horn" -> 330.0
                        "zap" -> 920.0 * (1.0 - p * 0.8)
                        "sad" -> 392.0 - p * 140.0
                        else -> 440.0
                    }
                    phase += 2.0 * PI * freq / sr
                    val env = exp((-p * 3.8)).toFloat()
                    sin(phase).toFloat() * env
                }
            }
            out[i] = (raw * volume * Short.MAX_VALUE * 0.7).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }
}
