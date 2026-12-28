package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.ai.VideoRenderEngine
import com.example.domain.CartoonProject
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Real native MP4 exporter using:
 * - AudioMixRenderer (dialogue voice clips + offline SFX + BGM with speech ducking) -> AAC-LC track
 * - CartoonCanvasRenderer -> reused Bitmap -> EglSurfaceRenderer (exact eglPresentationTimeANDROID) -> H.264 track
 * - MediaMuxer interleaving BOTH video and audio tracks atomically into a single .mp4 file
 *
 * Strictly honest reporting: reports exact audio/video track composition, resolution, FPS, frame count,
 * and file size. Never claims audio is embedded if AAC encoding fails on a constrained device.
 */
class Mp4VideoExporter(
    private val bengaliTypeface: Typeface? = null
) : VideoRenderEngine {

    override suspend fun renderProjectToMp4(
        project: CartoonProject,
        outputFile: File,
        onProgress: (progress: Float, statusBn: String) -> Unit,
        isCancelled: () -> Boolean
    ): Result<String> {
        val eglExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "golpokar-mp4-egl").apply { isDaemon = true }
        }
        val eglDispatcher = eglExecutor.asCoroutineDispatcher()
        return try {
            withContext(eglDispatcher) {
                if (project.scenes.isEmpty()) {
                    return@withContext Result.failure(IllegalArgumentException("ভিডিও তৈরির জন্য অন্তত ১টি দৃশ্য প্রয়োজন।"))
                }

        // Hard export lock: refuse to export whenever Character ID = Speaker ID = Voice ID integrity is broken.
        val lockCheck = validateCharacterVoiceLock(project)
        if (lockCheck.isFailure) {
            return@withContext Result.failure(
                lockCheck.exceptionOrNull()
                    ?: IllegalStateException("চরিত্র ও কণ্ঠের লক ভেঙে গেছে — এক্সপোর্ট বন্ধ করা হয়েছে।")
            )
        }

        val isLandscape = project.settings.aspectRatio == "16:9"
        val (width, height, fps, bitRate) = when (project.settings.renderQuality) {
            "fast" -> if (isLandscape) Quad(640, 360, 15, 1_200_000) else Quad(360, 640, 15, 1_200_000)
            "hd" -> if (isLandscape) Quad(1280, 720, 24, 3_500_000) else Quad(720, 1280, 24, 3_500_000)
            else -> if (isLandscape) Quad(960, 540, 20, 2_200_000) else Quad(540, 960, 20, 2_200_000)
        }

        val activeTypeface = resolveProjectTypeface(project.references.customFontPath, bengaliTypeface)

        var encoder: MediaCodec? = null
        var eglRenderer: EglSurfaceRenderer? = null
        var rawSurfaceFallback: android.view.Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var audioPacketCursor = 0
        var lastAudioPtsUs = -1L
        var lastVideoPtsUs = -1L
        var frameBitmap: Bitmap? = null

        val tempFile = File(outputFile.parentFile ?: File("."), "${outputFile.name}.tmp")
        try {
            outputFile.parentFile?.mkdirs()
            if (tempFile.exists()) tempFile.delete()

            // Stage 1: Stream-mix audio in 2-second chunks directly into AAC-LC (prevents 5-10 min OOM!)
            onProgress(0.04f, "অডিও ট্র্যাক (স্ট্রিমড ভয়েস, SFX ও BGM) প্রস্তুত হচ্ছে...")
            val (aacRes, mixStats) = if (!isCancelled()) {
                ChunkedAudioMixer.encodeProjectStreamedToAac(
                    project = project,
                    sampleRate = AudioMixRenderer.DEFAULT_SAMPLE_RATE,
                    bitRate = AudioMixRenderer.DEFAULT_AAC_BITRATE,
                    chunkDurationSec = 2f,
                    isCancelled = isCancelled
                )
            } else {
                Result.failure<AudioMixRenderer.EncodedAudioTrack>(InterruptedException("বাতিল")) to null
            }
            val aacErrorReason: String? = aacRes.exceptionOrNull()?.message
            val encodedAudio: AudioMixRenderer.EncodedAudioTrack? = aacRes.getOrNull()

            if (isCancelled()) {
                throw InterruptedException("ব্যবহারকারী ভিডিও এক্সপোর্ট বাতিল করেছেন।")
            }

            // Stage 2: Configure H.264 encoder with EGL14 surface for exact presentation timestamps
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()

            var usedExactEglPts = false
            try {
                eglRenderer = EglSurfaceRenderer(inputSurface, width, height)
                usedExactEglPts = true
            } catch (_: Exception) {
                // Fallback to direct Canvas locking only if EGL14 is unavailable on a weird GPU/device
                rawSurfaceFallback = inputSurface
            }
            encoder.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            val totalDuration = project.totalDurationSec.coerceAtLeast(1f)
            val totalFrames = kotlin.math.round(totalDuration * fps).toInt().coerceAtLeast(fps)
            val maxAudioPtsUs = ((totalFrames.toLong() * 1_000_000L) / fps.toLong()) + (1_000_000L / fps.toLong())

            if (usedExactEglPts) {
                frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            val bitmapCanvas = frameBitmap?.let(::Canvas)

            var frameIndex = 0
            var sceneIdx = 0
            var sceneStartSec = 0f

            for (i in 0 until totalFrames) {
                if (isCancelled()) {
                    throw InterruptedException("ব্যবহারকারী ভিডিও এক্সপোর্ট বাতিল করেছেন।")
                }

                val currentSec = i.toFloat() / fps.toFloat()
                while (sceneIdx < project.scenes.lastIndex) {
                    val curDur = project.scenes[sceneIdx].effectiveDurationSec(project.settings.secondsPerChar)
                    if (currentSec < sceneStartSec + curDur) break
                    sceneStartSec += curDur
                    sceneIdx++
                }
                val scene = project.scenes[sceneIdx]
                val sceneDur = scene.effectiveDurationSec(project.settings.secondsPerChar)
                val localSec = (currentSec - sceneStartSec).coerceIn(0f, sceneDur)
                val ptsNs = (i.toLong() * 1_000_000_000L) / fps.toLong()

                val egl = eglRenderer
                if (egl != null && bitmapCanvas != null && frameBitmap != null) {
                    CartoonCanvasRenderer.renderFrame(
                        canvas = bitmapCanvas,
                        width = width,
                        height = height,
                        project = project,
                        scene = scene,
                        localTimeSec = localSec,
                        sceneDurationSec = sceneDur,
                        captionOverride = project.settings.captionOn,
                        bengaliTypeface = activeTypeface
                    )
                    egl.drawBitmap(frameBitmap, ptsNs)
                } else {
                    val surf = rawSurfaceFallback ?: throw IllegalStateException("ভিডিও ইনপুট সারফেস পাওয়া যায়নি।")
                    val canvas = surf.lockCanvas(null)
                    try {
                        CartoonCanvasRenderer.renderFrame(
                            canvas = canvas,
                            width = width,
                            height = height,
                            project = project,
                            scene = scene,
                            localTimeSec = localSec,
                            sceneDurationSec = sceneDur,
                            captionOverride = project.settings.captionOn,
                            bengaliTypeface = activeTypeface
                        )
                    } finally {
                        surf.unlockCanvasAndPost(canvas)
                    }
                }

                val drainState = drainAndMux(
                    encoder = encoder,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    encodedAudio = encodedAudio,
                    muxerStartedInit = muxerStarted,
                    videoTrackInit = videoTrackIndex,
                    audioTrackInit = audioTrackIndex,
                    audioCursorInit = audioPacketCursor,
                    lastAudioPtsInit = lastAudioPtsUs,
                    lastVideoPtsInit = lastVideoPtsUs,
                    frameDurationUs = 1_000_000L / fps.toLong(),
                    exactEglPts = usedExactEglPts
                )
                muxerStarted = drainState.muxerStarted
                videoTrackIndex = drainState.videoTrack
                audioTrackIndex = drainState.audioTrack
                audioPacketCursor = drainState.audioCursor
                lastAudioPtsUs = drainState.lastAudioPtsUs
                lastVideoPtsUs = drainState.lastVideoPtsUs
                frameIndex++

                if (i % fps == 0 || i == totalFrames - 1) {
                    val progress = 0.12f + 0.84f * ((i + 1).toFloat() / totalFrames.toFloat())
                    val status = "রেন্ডারিং ${width}×${height} • দৃশ্য ${sceneIdx + 1}/${project.scenes.size} (${(progress * 100).toInt()}%)"
                    onProgress(progress, status)
                }
            }

            encoder.signalEndOfInputStream()
            val finalState = drainAndMux(
                encoder = encoder,
                muxer = muxer,
                bufferInfo = bufferInfo,
                endOfStream = true,
                encodedAudio = encodedAudio,
                muxerStartedInit = muxerStarted,
                videoTrackInit = videoTrackIndex,
                audioTrackInit = audioTrackIndex,
                audioCursorInit = audioPacketCursor,
                lastAudioPtsInit = lastAudioPtsUs,
                lastVideoPtsInit = lastVideoPtsUs,
                frameDurationUs = 1_000_000L / fps.toLong(),
                exactEglPts = usedExactEglPts
            )
            muxerStarted = finalState.muxerStarted
            videoTrackIndex = finalState.videoTrack
            audioTrackIndex = finalState.audioTrack
            audioPacketCursor = finalState.audioCursor
            lastAudioPtsUs = finalState.lastAudioPtsUs

            // Flush any remaining audio packets up to video duration (drop AAC trailing padding past video end)
            if (muxerStarted && encodedAudio != null && audioTrackIndex >= 0) {
                val aInfo = MediaCodec.BufferInfo()
                while (audioPacketCursor < encodedAudio.packets.size) {
                    val pkt = encodedAudio.packets[audioPacketCursor++]
                    if (pkt.presentationTimeUs > maxAudioPtsUs) break
                    val safeAudioPts = if (pkt.presentationTimeUs > lastAudioPtsUs) pkt.presentationTimeUs else lastAudioPtsUs + 1L
                    if (safeAudioPts > maxAudioPtsUs) break
                    lastAudioPtsUs = safeAudioPts
                    aInfo.set(0, pkt.data.size, safeAudioPts, pkt.flags)
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(pkt.data), aInfo)
                }
            }

            if (!muxerStarted || !tempFile.exists() || tempFile.length() < 1024L) {
                throw IllegalStateException("ভিডিও ফাইলটি সঠিকভাবে এনকোড হয়নি।")
            }

            try {
                muxer.stop()
            } finally {
                try { muxer.release() } catch (_: Exception) {}
                muxer = null
                muxerStarted = false
            }

            // Validate muxed container tracks BEFORE replacing any existing valid MP4
            val expectAudio = encodedAudio != null && audioTrackIndex >= 0
            val verification = verifyMuxedMp4(tempFile, expectAudio)
            if (verification.isFailure) {
                throw verification.exceptionOrNull()
                    ?: IllegalStateException("এক্সপোর্ট হওয়া MP4 ফাইল যাচাই ব্যর্থ হয়েছে।")
            }

            // Preserve any previously exported valid MP4 via backup file until replacement succeeds
            val backupFile = File(outputFile.parentFile, "${outputFile.name}.bak")
            val hadExisting = outputFile.exists()
            if (hadExisting) {
                if (backupFile.exists()) backupFile.delete()
                outputFile.renameTo(backupFile)
            }
            val replaced = try {
                if (tempFile.renameTo(outputFile)) {
                    true
                } else {
                    tempFile.copyTo(outputFile, overwrite = true)
                    tempFile.delete()
                    true
                }
            } catch (copyErr: Exception) {
                if (outputFile.exists()) outputFile.delete()
                if (hadExisting && backupFile.exists()) backupFile.renameTo(outputFile)
                tempFile.delete()
                throw copyErr
            }
            if (replaced && backupFile.exists()) backupFile.delete()

            val sizeKb = outputFile.length() / 1024L
            val audioNote = if (encodedAudio != null && audioTrackIndex >= 0) {
                "AAC অডিও মাক্সড (${mixStats?.summaryBn ?: "অডিও প্রস্তুত"})"
            } else {
                val reasonSuffix = aacErrorReason?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                "শুধু H.264 ভিডিও (এই ডিভাইসে AAC এনকোডার চালু হয়নি$reasonSuffix)"
            }
            val ptsNote = if (usedExactEglPts) "সঠিক EGL PTS" else "স্ট্যান্ডার্ড সারফেস PTS"
            val note = "সফলভাবে রেন্ডার হয়েছে: ${width}×${height}, $fps fps, $frameIndex ফ্রেম ($sizeKb KB) • $audioNote • $ptsNote।"
            Result.success(note)
        } catch (e: InterruptedException) {
            tempFile.delete()
            Result.failure(e)
        } catch (e: OutOfMemoryError) {
            tempFile.delete()
            Result.failure(
                IllegalStateException(
                    "ভিডিও রেন্ডারের জন্য পর্যাপ্ত মেমরি নেই — ছোট রেজোলিউশন (Fast/Standard) বেছে নিয়ে আবার চেষ্টা করুন।",
                    e
                )
            )
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(
                IllegalStateException(
                    "MP4 এনকোডিং ব্যর্থ হয়েছে: ${e.message ?: "ডিভাইসের H.264/AAC কোডেক পাওয়া যায়নি"}",
                    e
                )
            )
        } finally {
            // Stop/release hardware MediaCodec BEFORE releasing EGL/Surface to avoid vendor SIGSEGV
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            try { eglRenderer?.release() } catch (_: Exception) {}
            try { rawSurfaceFallback?.release() } catch (_: Exception) {}
            try { frameBitmap?.recycle() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
            }
        } finally {
            eglExecutor.shutdown()
        }
    }

    private fun resolveProjectTypeface(customFontPath: String?, fallback: Typeface?): Typeface? {
        if (!customFontPath.isNullOrBlank() && com.example.data.ProjectCodec.isAllowedLocalPath(customFontPath)) {
            val f = File(customFontPath)
            if (f.exists() && f.isFile && f.length() > 100L) {
                try {
                    return Typeface.createFromFile(f)
                } catch (_: Exception) {
                    // Fall back safely to bundled Bangla font
                }
            }
        }
        return fallback
    }

    private data class DrainState(
        val muxerStarted: Boolean,
        val videoTrack: Int,
        val audioTrack: Int,
        val audioCursor: Int,
        val lastAudioPtsUs: Long,
        val lastVideoPtsUs: Long
    )

    private fun drainAndMux(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        encodedAudio: AudioMixRenderer.EncodedAudioTrack?,
        muxerStartedInit: Boolean,
        videoTrackInit: Int,
        audioTrackInit: Int,
        audioCursorInit: Int,
        lastAudioPtsInit: Long,
        lastVideoPtsInit: Long,
        frameDurationUs: Long,
        exactEglPts: Boolean
    ): DrainState {
        var muxerStarted = muxerStartedInit
        var videoTrack = videoTrackInit
        var audioTrack = audioTrackInit
        var audioCursor = audioCursorInit
        var lastAudioPts = lastAudioPtsInit
        var lastVideoPts = lastVideoPtsInit
        var retries = 0
        val audioInfo = MediaCodec.BufferInfo()

        while (true) {
            val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    // Allow up to ~2 seconds of encoder drain retries on low-end devices at EOS
                    if (!endOfStream || ++retries > 200) {
                        return DrainState(muxerStarted, videoTrack, audioTrack, audioCursor, lastAudioPts, lastVideoPts)
                    }
                }

                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        if (encodedAudio != null) {
                            audioTrack = muxer.addTrack(encodedAudio.format)
                        }
                        muxer.start()
                        muxerStarted = true
                    }
                }

                outIdx >= 0 -> {
                    val encodedData: ByteBuffer? = encoder.getOutputBuffer(outIdx)
                    if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val rawPts = bufferInfo.presentationTimeUs
                            val safePts = when {
                                exactEglPts && rawPts > lastVideoPts -> rawPts
                                lastVideoPts < 0L -> 0L
                                else -> lastVideoPts + frameDurationUs
                            }
                            bufferInfo.presentationTimeUs = safePts
                            lastVideoPts = safePts

                            // Interleave all audio packets whose PTS <= current video frame PTS for accurate A/V sync
                            if (encodedAudio != null && audioTrack >= 0) {
                                while (audioCursor < encodedAudio.packets.size &&
                                    encodedAudio.packets[audioCursor].presentationTimeUs <= safePts
                                ) {
                                    val pkt = encodedAudio.packets[audioCursor++]
                                    val safeAudioPts = if (pkt.presentationTimeUs > lastAudioPts) {
                                        pkt.presentationTimeUs
                                    } else {
                                        lastAudioPts + 1L
                                    }
                                    lastAudioPts = safeAudioPts
                                    audioInfo.set(0, pkt.data.size, safeAudioPts, pkt.flags)
                                    muxer.writeSampleData(audioTrack, ByteBuffer.wrap(pkt.data), audioInfo)
                                }
                            }

                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(videoTrack, encodedData, bufferInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        return DrainState(muxerStarted, videoTrack, audioTrack, audioCursor, lastAudioPts, lastVideoPts)
                    }
                }
            }
        }
    }

    private fun verifyMuxedMp4(file: File, expectAudioTrack: Boolean): Result<Unit> {
        if (!file.exists() || file.length() < 1024L) {
            return Result.failure(IllegalStateException("MP4 ফাইল খালি বা অসম্পূর্ণ।"))
        }
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var hasVideo = false
            var hasAudio = false
            var videoDurationUs = -1L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    hasVideo = true
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        videoDurationUs = maxOf(videoDurationUs, fmt.getLong(MediaFormat.KEY_DURATION))
                    }
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                }
            }
            when {
                !hasVideo -> Result.failure(IllegalStateException("MP4 ফাইলে কোনো ভিডিও ট্র্যাক পাওয়া যায়নি।"))
                videoDurationUs == 0L -> Result.failure(IllegalStateException("MP4 ভিডিও ট্র্যাকের দৈর্ঘ্য শূন্য।"))
                expectAudioTrack && !hasAudio -> Result.failure(IllegalStateException("প্রত্যাশিত AAC অডিও ট্র্যাক MP4 ফাইলে সংযুক্ত হয়নি।"))
                else -> Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("MP4 ফাইল পড়া যাচ্ছে না (corrupt container): ${e.message ?: "অজানা ত্রুটি"}", e))
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private data class Quad(val w: Int, val h: Int, val fps: Int, val bitRate: Int)

    companion object {
        private val lockFailureCodes = setOf(
            "UNMATCHED_SPEAKER",
            "ORPHAN_SPEAKER",
            "VOICE_ID_MISMATCH",
            "VOICE_TYPE_MISMATCH",
            "VOICE_PITCH_MISMATCH",
            "VOICE_SPEED_MISMATCH",
            "VOICE_AGE_MISMATCH",
            "VOICE_GENDER_MISMATCH",
            "MISSING_VOICE_ID",
            "MISSING_DIALOGUE_VOICE_ID"
        )

        /**
         * Hard export guard enforcing Character ID == Speaker ID == Voice ID across every scene.
         * Export is blocked whenever a speaker is missing/unmatched, a voiceId is blank, a dialogue
         * voiceId differs from its character's locked voiceId, two characters share the same voiceId,
         * or an age/gender/pitch/speed voice mismatch exists.
         */
        fun validateCharacterVoiceLock(project: CartoonProject): Result<Unit> {
            val report = StoryConsistencyAuditor.audit(project)
            val missingVoiceChars = project.characters.filter { it.voiceId.isBlank() }.map { it.name }
            val charVoiceIds = project.characters.mapNotNull { it.voiceId.takeIf(String::isNotBlank) }
            val duplicateVoiceIds = charVoiceIds.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            val lockedRowFailures = report.sceneRows.filter { row ->
                row.issues.any { it in lockFailureCodes }
            }
            if (missingVoiceChars.isNotEmpty() || duplicateVoiceIds.isNotEmpty() || lockedRowFailures.isNotEmpty()) {
                val reasons = buildList {
                    if (missingVoiceChars.isNotEmpty()) {
                        add("ফাঁকা voiceId পাওয়া গেছে: ${missingVoiceChars.joinToString(", ")}")
                    }
                    if (duplicateVoiceIds.isNotEmpty()) {
                        add("ডুপ্লিকেট voiceId পাওয়া গেছে: ${duplicateVoiceIds.joinToString(", ")}")
                    }
                    lockedRowFailures.forEach { row ->
                        val matched = row.issues.filter { it in lockFailureCodes }.joinToString(", ")
                        add("দৃশ্য ${row.sceneNumber}: $matched")
                    }
                }
                return Result.failure(
                    IllegalStateException(
                        "এক্সপোর্ট বন্ধ করা হয়েছে (Character↔Speaker↔Voice লক ভঙ্গ): ${reasons.joinToString(" | ")}"
                    )
                )
            }
            return Result.success(Unit)
        }
    }
}
