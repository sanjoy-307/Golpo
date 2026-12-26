package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.domain.CharacterProfile
import com.example.engine.AudioMixRenderer
import com.example.engine.AudioWaveformEngine
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.ChunkedAudioMixer
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.StoryConsistencyAuditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Full 4-minute (240.0s, 24 scenes) end-to-end quality test runner & deliverable package builder
 * for "হারানো লাল লণ্ঠনের রহস্য".
 *
 * Honesty note:
 * - Visual frames are rendered by Golpokar's REAL `CartoonCanvasRenderer` (Skia native Canvas)
 *   with the bundled `noto_sans_bengali.ttf` font.
 * - Audio track is mixed by Golpokar's REAL `ChunkedAudioMixer` (`< 512 KB` peak buffer) with
 *   real WAV decoding, BGM ducking, ambient beds (`birds`, `wind`, `school`, `rain`, `room`,
 *   `river`, `night`), and event SFX.
 * - Dialogue WAVs are pitch/formant-differentiated syllabic cadence test cues (NOT human Bangla
 *   TTS voices, because Android TextToSpeech is unavailable in headless Linux).
 * - MP4 muxing uses host `ffmpeg` (`libx264` + `aac`), NOT Android hardware `MediaCodec`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GolpokarFourMinDramaQualityTest {

    private val sampleRate = AudioMixRenderer.DEFAULT_SAMPLE_RATE // 22050 Hz

    @Test
    fun buildAndAuditFullFourMinuteDramaPackage() {
        val outDir = File("../quality_test_4min").canonicalFile
        val clipDir = File(outDir, "audio_clips").apply { mkdirs() }
        val keyframeDir = File(outDir, "keyframes").apply { mkdirs() }

        val bnFontFile = File("src/main/res/font/noto_sans_bengali.ttf").canonicalFile
        val bnTypeface = if (bnFontFile.exists()) Typeface.createFromFile(bnFontFile) else Typeface.DEFAULT

        // 1. Synthesize distinct pitch/formant-differentiated syllabic cue WAVs for all 48 lines
        val clipMeta = mutableListOf<Map<String, Any>>()
        val project = FourMinDramaFixture.buildProject { scNum, lineIdx, spkId, text, ch ->
            val spec = FourMinDramaFixture.voiceSpecs.getValue(spkId)
            // Desired played speech length (fits 2 lines cleanly inside 10s scene with pauses!)
            val desiredPlaySec = (if (lineIdx == 0) 4.15f else 4.05f)
            // Compensate raw duration & base pitch so ChunkedAudioMixer's character speed/pitch
            // lands on the exact target voice F0 and natural window length without truncation.
            val rawDurSec = desiredPlaySec * ch.voiceSpeed
            val preShiftF0 = spec.targetF0Hz / ch.voicePitch.toDouble()
            val wavFile = File(clipDir, "sc%02d_dl%d_%s.wav".format(scNum, lineIdx + 1, spkId))
            writeCadenceVoiceCueWav(
                outFile = wavFile,
                text = text,
                durationSec = rawDurSec,
                sampleRate = sampleRate,
                f0Hz = preShiftF0,
                formant1Hz = spec.formant1Hz / ch.voicePitch.toDouble(),
                formant2Hz = spec.formant2Hz / ch.voicePitch.toDouble(),
                gain = spec.warmthGain
            )
            clipMeta += mapOf(
                "sceneNumber" to scNum,
                "lineIndex" to (lineIdx + 1),
                "speakerId" to spkId,
                "speakerName" to ch.name,
                "targetF0Hz" to spec.targetF0Hz,
                "voiceType" to ch.voiceType,
                "voicePitch" to ch.voicePitch,
                "voiceSpeed" to ch.voiceSpeed,
                "rawWavDurationSec" to round3(rawDurSec),
                "playedDurationSec" to round3(desiredPlaySec),
                "wavPath" to wavFile.name,
                "synthesisNote" to "pitch/formant-differentiated cadence cue WAV (not human Bangla TTS)"
            )
            wavFile.canonicalPath to rawDurSec
        }

        // 2. Verify timeline, continuity, demographic voice checks & narration alignment
        val timeline = AuthoritativeTimelineBuilder.build(project)
        assertEquals("Total duration must be 240.0s", 240f, timeline.totalDurationSec, 0.25f)
        assertEquals("Zero dialogue overlaps allowed", 0, timeline.overlapCount)
        assertEquals("Zero orphan speakers allowed", 0, timeline.orphanSpeakerCount)
        assertEquals("Zero timeline gaps allowed", 0, timeline.timelineGapCount)

        val audit = StoryConsistencyAuditor.audit(project)
        val alignmentIssues = NarrationVisualSyncEngine.auditProjectAlignment(project)
        if (audit.blockingReasons.isNotEmpty() || alignmentIssues.isNotEmpty()) {
            val msg = buildString {
                appendLine("=== CONSISTENCY AUDIT BLOCKERS ===")
                audit.blockingReasons.forEach { appendLine(" - $it") }
                appendLine("=== NARRATION ALIGNMENT ISSUES ===")
                alignmentIssues.forEach { appendLine(" - Scene ${it.sceneNumber}: ${it.issueBn}") }
            }
            throw AssertionError(msg)
        }

        // Verify demographic voice mismatch guard actively catches wrong gender/age assignment
        val badCharProject = project.copy(
            characters = project.characters.map { c ->
                if (c.id == "ch_rafik") c.copy(voiceType = "female")
                else if (c.id == "ch_hashem") c.copy(voiceType = "child")
                else c
            }
        )
        val badAudit = StoryConsistencyAuditor.audit(badCharProject)
        assertTrue(
            "StoryConsistencyAuditor must catch male->female and elder->child mismatches!",
            badAudit.blockingReasons.any { it.contains("নারী কণ্ঠ") } &&
                badAudit.blockingReasons.any { it.contains("শিশু কণ্ঠ") }
        )

        // 3. Extract & verify REAL waveform lip-sync envelopes for EVERY dialogue clip
        AudioWaveformEngine.clearCache()
        val lipSyncRecords = mutableListOf<String>()
        var voicedActiveChecks = 0
        var silenceClosedChecks = 0
        timeline.scenes.forEachIndexed { sIdx, st ->
            val sc = project.scenes[sIdx]
            st.dialogues.forEach { entry ->
                val line = sc.dialogues.first { it.id == entry.dialogueId }
                val env = AudioWaveformEngine.getOrExtractEnvelope(line.audioPath)
                    ?: throw AssertionError("Envelope missing for ${line.id}")
                val voicedCount = env.count { it > 0.15f }
                val silenceCount = env.count { it == 0f }
                assertTrue("Clip ${line.id} must have active voiced lip-sync frames", voicedCount > 15)
                assertTrue("Clip ${line.id} must have closed-mouth pause frames", silenceCount > 5)
                voicedActiveChecks += voicedCount
                silenceClosedChecks += silenceCount
                // Sample openness at 10 Hz for compact lip-sync JSON timeline
                val sampled = ArrayList<String>()
                var t = 0f
                val speechDur = entry.speechDurationSec
                while (t <= speechDur + 0.001f) {
                    val o = AudioWaveformEngine.sampleMouthOpenness(
                        envelope = env,
                        localSpeechSec = t,
                        speechDurSec = speechDur,
                        volume = line.volume,
                        isSpeaking = true,
                        speed = line.speed
                    ).coerceAtLeast(0f)
                    sampled += """{"t":${round3(entry.audioStartSec + t)},"open":${round3(o)}}"""
                    t += 0.10f
                }
                lipSyncRecords += """    {"scene":${sc.sceneNumber},"dialogueId":"${line.id}","speakerId":"${line.speakerId}","startSec":${round3(entry.audioStartSec)},"endSec":${round3(entry.audioEndSec)},"envelopeFrames":${env.size},"voicedFrames":$voicedCount,"closedFrames":$silenceCount,"samples":[${sampled.joinToString(",")}]}"""
            }
            // Verify mouth strictly closes during pause after speech ends
            val midPauseLocal = (sc.computeDialogueWindows(st.durationSec).first().speechEndSec + 0.18f)
            val pauseOpen = AudioWaveformEngine.resolveMouthOpennessForScene(sc, midPauseLocal, st.durationSec)
            assertEquals("Mouth must close strictly during inter-line pause in scene ${sc.sceneNumber}", 0f, pauseOpen, 0.001f)
        }

        // 4. Stream-mix full 240.0s audio using REAL ChunkedAudioMixer -> mixed_audio_240s.wav
        val mixer = ChunkedAudioMixer(project, sampleRate = sampleRate, chunkDurationSec = 2f)
        val wavOut = File(outDir, "mixed_audio_240s.wav")
        var peakAbs = 0
        var hardClipped = 0
        var sumSq = 0.0
        var nonZero = 0L
        var cursor = 0
        writePcm16MonoWav(wavOut, sampleRate, mixer.totalSamples) { writeSample ->
            while (cursor < mixer.totalSamples) {
                val chunk = mixer.renderChunk(cursor, mixer.chunkSizeSamples)
                for (s in chunk) {
                    val a = abs(s.toInt())
                    if (a > peakAbs) peakAbs = a
                    if (a >= 32767) hardClipped++
                    if (a > 0) nonZero++
                    val f = s / 32768.0
                    sumSq += f * f
                    writeSample(s)
                }
                cursor += chunk.size
            }
        }
        val audioStats = mixer.stats()
        val rms = sqrt(sumSq / mixer.totalSamples.toDouble())
        val peakDb = 20.0 * kotlin.math.log10((peakAbs / 32768.0).coerceAtLeast(1e-6))
        val rmsDb = 20.0 * kotlin.math.log10(rms.coerceAtLeast(1e-6))
        assertTrue("Peak chunk buffer must remain < 512 KB, got ${audioStats.peakChunkBufferBytes}", audioStats.peakChunkBufferBytes < 512L * 1024L)
        assertEquals("Zero hard-clipped samples allowed!", 0, hardClipped)
        assertEquals("All 48 dialogue clips must be mixed", 48, audioStats.dialogueClipsMixed)
        assertEquals("All 24 scenes must have ambient beds", 24, audioStats.ambientCount)
        assertEquals("All 24 scenes must have SFX", 24, audioStats.sfxCount)
        assertTrue("Missing audio clips must be 0", audioStats.missingAudioClips == 0)

        // 5. Render 1280x720 Thumbnail (Scene 20 golden lantern rescue!)
        val thumbFile = File(outDir, "thumbnail.png")
        val thumbBmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val thumbCanvas = Canvas(thumbBmp)
        val thumbScene = project.scenes[19].copy(cameraAngle = "wide", cameraMovement = "static", cameraZoom = 1.0f)
        CartoonCanvasRenderer.renderFrame(
            thumbCanvas, 1280, 720, project, thumbScene,
            localTimeSec = 2.4f, sceneDurationSec = 10f, captionOverride = false, bengaliTypeface = bnTypeface
        )
        // Add crisp title overlay banner centered clear of the right-side moon
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(188, 16, 15, 32) }
        thumbCanvas.drawRoundRect(160f, 34f, 1020f, 126f, 24f, 24f, bannerPaint)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD93D")
            textSize = 52f
            typeface = Typeface.create(bnTypeface, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 3f, Color.BLACK)
        }
        thumbCanvas.drawText("হারানো লাল লণ্ঠনের রহস্য", 590f, 97f, titlePaint)
        FileOutputStream(thumbFile).use { thumbBmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        thumbBmp.recycle()

        // 6. Render full 240.0s @ 10fps (2,400 frames at 640x360) directly into ffmpeg -> H.264/AAC MP4
        val mp4File = File(outDir, "harano_lal_lonthon_4min_host_render.mp4")
        val w = 640
        val h = 360
        val fps = 10
        val ffCmd = listOf(
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "${w}x${h}", "-r", "$fps", "-i", "-",
            "-i", wavOut.absolutePath,
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "24", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart",
            "-shortest", mp4File.absolutePath
        )
        val proc = ProcessBuilder(ffCmd).redirectErrorStream(true).start()
        val ffOut = BufferedOutputStream(proc.outputStream, 1024 * 1024)
        val frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBmp)
        val byteBuf = ByteBuffer.allocate(w * h * 4)
        val sheetBmp = Bitmap.createBitmap(320 * 6, 180 * 4, Bitmap.Config.ARGB_8888)
        val sheetCanvas = Canvas(sheetBmp)
        val thumbSrc = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val sheetLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 18f; typeface = Typeface.create(bnTypeface, Typeface.BOLD)
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
        }
        val tagBg = Paint().apply { color = Color.argb(175, 0, 0, 0) }
        val perSceneColors = IntArray(project.scenes.size)
        val perSceneMotion = DoubleArray(project.scenes.size)
        val perSceneLum = DoubleArray(project.scenes.size)

        try {
            project.scenes.forEachIndexed { idx, sc ->
                val dur = sc.effectiveDurationSec(project.settings.secondsPerChar)
                val frameCount = (dur * fps).toInt().coerceAtLeast(1)
                var snapA: Bitmap? = null
                var snapB: Bitmap? = null
                for (f in 0 until frameCount) {
                    val localT = f.toFloat() / fps.toFloat()
                    CartoonCanvasRenderer.renderFrame(
                        frameCanvas, w, h, project, sc, localT, dur,
                        captionOverride = true, bengaliTypeface = bnTypeface
                    )
                    byteBuf.clear()
                    frameBmp.copyPixelsToBuffer(byteBuf)
                    ffOut.write(byteBuf.array())

                    if (f == 18) { // 1.8s: mid-first-dialogue with Bengali subtitle & active lip-sync
                        snapA = frameBmp.copy(Bitmap.Config.ARGB_8888, false)
                        val kfFile = File(keyframeDir, "scene_%02d.png".format(sc.sceneNumber))
                        FileOutputStream(kfFile).use { frameBmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                        val scaled = Bitmap.createScaledBitmap(frameBmp, 320, 180, true)
                        val col = idx % 6
                        val row = idx / 6
                        sheetCanvas.drawBitmap(scaled, col * 320f, row * 180f, null)
                        sheetCanvas.drawRect(col * 320f + 4f, row * 180f + 4f, col * 320f + 165f, row * 180f + 28f, tagBg)
                        sheetCanvas.drawText("S${sc.sceneNumber} ${sc.locationId}/${sc.moodId}", col * 320f + 10f, row * 180f + 22f, sheetLabelPaint)
                        scaled.recycle()
                    }
                    if (f == 32) { // 3.2s: verify real animation motion inside every scene
                        snapB = frameBmp.copy(Bitmap.Config.ARGB_8888, false)
                    }
                }
                val a = snapA!!
                val b = snapB!!
                val colors = HashSet<Int>()
                for (y in 0 until h step 12) for (x in 0 until w step 12) colors.add(a.getPixel(x, y))
                perSceneColors[idx] = colors.size
                perSceneMotion[idx] = pixelDiffFraction(a, b)
                perSceneLum[idx] = avgLuminance(a)
                assertTrue("Scene ${sc.sceneNumber} looks blank (${colors.size} colors)", colors.size > 15)
                assertTrue("Scene ${sc.sceneNumber} appears frozen (diff=${perSceneMotion[idx]})", perSceneMotion[idx] > 0.002)
                a.recycle()
                b.recycle()
            }
            ffOut.flush()
            ffOut.close()
        } finally {
            frameBmp.recycle()
            thumbSrc.recycle()
        }
        val ffLog = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        assertEquals("ffmpeg mux failed ($exitCode): $ffLog", 0, exitCode)
        assertTrue("MP4 output must exist and be substantial", mp4File.exists() && mp4File.length() > 200_000L)

        // Save 6x4 contact sheet of ALL 24 scenes for direct visual inspection
        val sheetFile = File(outDir, "contact_sheet_24scenes.png")
        FileOutputStream(sheetFile).use { sheetBmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        sheetBmp.recycle()

        // Sanity-check day/night brightness continuity
        assertTrue(
            "Morning scene 1 (lum=${perSceneLum[0]}) must be brighter than night scene 16 (lum=${perSceneLum[15]})",
            perSceneLum[0] > perSceneLum[15] + 8.0
        )
        assertTrue(
            "Morning finale scene 24 (lum=${perSceneLum[23]}) must be brighter than night scene 19 (lum=${perSceneLum[18]})",
            perSceneLum[23] > perSceneLum[18] + 8.0
        )

        // 7. Write complete consistent 14-item deliverable package
        writeDeliverables(
            outDir, project, timeline, audit, clipMeta, lipSyncRecords,
            audioStats, peakDb, rmsDb, hardClipped,
            perSceneColors, perSceneMotion, perSceneLum,
            voicedActiveChecks, silenceClosedChecks, mp4File, wavOut, thumbFile, sheetFile
        )

        println("FOUR_MIN_DRAMA_DONE mp4Bytes=${mp4File.length()} peakDb=${round2(peakDb)} rmsDb=${round2(rmsDb)} peakBuf=${audioStats.peakChunkBufferBytes} voicedFrames=$voicedActiveChecks closedFrames=$silenceClosedChecks")
    }

    private fun writeDeliverables(
        outDir: File,
        project: CartoonProject,
        timeline: com.example.engine.ProjectTimeline,
        audit: com.example.engine.StoryConsistencyReport,
        clipMeta: List<Map<String, Any>>,
        lipSyncRecords: List<String>,
        audioStats: ChunkedAudioMixer.StreamingMixStats,
        peakDb: Double,
        rmsDb: Double,
        hardClipped: Int,
        perSceneColors: IntArray,
        perSceneMotion: DoubleArray,
        perSceneLum: DoubleArray,
        voicedActiveChecks: Int,
        silenceClosedChecks: Int,
        mp4File: File,
        wavOut: File,
        thumbFile: File,
        sheetFile: File
    ) {
        val charMap = project.characters.associateBy { it.id }

        // 02_story_script.md
        val scriptMd = buildString {
            appendLine("# ${project.title}")
            appendLine()
            appendLine("- **মোট দৈর্ঘ্য:** 4:00 (240.0 সেকেন্ড, 24টি দৃশ্য)")
            appendLine("- **ধারণা:** ${project.concept}")
            appendLine("- **নীতিকথা:** ${project.moralOrEnding}")
            appendLine()
            appendLine("## চরিত্র পরিচিতি")
            project.characters.forEach { c ->
                appendLine("- **${c.name}** (${c.age} বছর, ${c.gender}, `${c.voiceType}`, pitch=${c.voicePitch}, speed=${c.voiceSpeed}): ${c.description}")
            }
            appendLine()
            appendLine("## দৃশ্যভিত্তিক চিত্রনাট্য")
            FourMinDramaFixture.seeds.forEachIndexed { idx, s ->
                val st = timeline.scenes[idx]
                appendLine("### দৃশ্য ${s.number}: ${s.title} [${fmtTime(st.startSec)} – ${fmtTime(st.endSec)}]")
                appendLine("- **পর্ব:** ${s.act} | **অবস্থান:** `${s.locationId}` | **সময়/আবহাওয়া:** `${s.moodId}` | **আলো:** `${s.lighting}`")
                appendLine("- **ক্যামেরা:** `${s.cameraAngle}` / `${s.cameraMovement}` | **ট্রানজিশন:** `${s.transition}`")
                appendLine("- **অডিও:** BGM=`${s.bgmMood}`, Ambient=`${s.ambientSound}`, SFX=`${s.sfxId}`")
                appendLine("- **ধারাবাহিকতা:** ${s.continuityNote}")
                s.lines.forEach { (spkId, emo, text) ->
                    appendLine("  - **${charMap.getValue(spkId).name}** (*$emo*): \"$text\"")
                }
                appendLine()
            }
        }
        File(outDir, "02_story_script.md").writeText(scriptMd)

        // 03_character_definitions.json
        val charsJson = project.characters.joinToString(",\n") { c ->
            """  {"id":"${c.id}","name":"${esc(c.name)}","age":${c.age},"gender":"${c.gender}","species":"${c.species}","heightScale":${c.heightScale},"hairStyle":"${c.hairStyle}","hairColorHex":"${c.hairColorHex}","skinColorHex":"${c.skinColorHex}","outfitType":"${c.outfitType}","shirtColorHex":"${c.shirtColorHex}","pantsColorHex":"${c.pantsColorHex}","accessories":[${c.accessories.joinToString(",") { "\"$it\"" }}],"handItem":"${c.handItem}","personality":"${esc(c.personality)}"}"""
        }
        File(outDir, "03_character_definitions.json").writeText("[\n$charsJson\n]\n")

        // 04_character_voice_mapping.json
        val voiceJson = project.characters.joinToString(",\n") { c ->
            val sp = FourMinDramaFixture.voiceSpecs.getValue(c.id)
            """  {"characterId":"${c.id}","name":"${esc(c.name)}","roleBn":"${esc(sp.roleLabelBn)}","age":${c.age},"gender":"${c.gender}","voiceType":"${c.voiceType}","voicePitch":${c.voicePitch},"voiceSpeed":${c.voiceSpeed},"targetCueF0Hz":${sp.targetF0Hz},"speakingStyle":"${esc(c.speakingStyle)}","emotionStyle":"${esc(c.emotionStyle)}","synthesisNote":"Cadence/formant test cue WAV on headless Linux (not human Bangla TTS)"}"""
        }
        File(outDir, "04_character_voice_mapping.json").writeText("[\n$voiceJson\n]\n")

        // 05_scene_timeline.json
        val scTlJson = timeline.scenes.mapIndexed { idx, st ->
            val sc = project.scenes[idx]
            """  {"sceneNumber":${sc.sceneNumber},"sceneId":"${sc.id}","title":"${esc(sc.title)}","startSec":${round3(st.startSec)},"endSec":${round3(st.endSec)},"durationSec":${round3(st.durationSec)},"locationId":"${sc.locationId}","moodId":"${sc.moodId}","lighting":"${sc.lighting}","cameraAngle":"${sc.cameraAngle}","cameraMovement":"${sc.cameraMovement}","transition":"${sc.transition}","primaryAction":"${sc.primaryAction}","castIds":[${sc.castIds.joinToString(",") { "\"$it\"" }}],"sampledColors":${perSceneColors[idx]},"motionDiff":${round4(perSceneMotion[idx])},"avgLuminance":${round2(perSceneLum[idx])}}"""
        }.joinToString(",\n")
        File(outDir, "05_scene_timeline.json").writeText("[\n$scTlJson\n]\n")

        // 06_dialogue_timeline.json
        val dlTlJson = timeline.allDialogues.joinToString(",\n") { d ->
            """  {"sceneNumber":${d.sceneNumber},"dialogueId":"${d.dialogueId}","characterId":"${d.characterId}","characterName":"${esc(d.characterName)}","emotion":"${d.emotion}","text":"${esc(d.text)}","audioStartSec":${round3(d.audioStartSec)},"audioEndSec":${round3(d.audioEndSec)},"pauseEndSec":${round3(d.pauseEndSec)},"speechDurationSec":${round3(d.speechDurationSec)}}"""
        }
        File(outDir, "06_dialogue_timeline.json").writeText("[\n$dlTlJson\n]\n")

        // 07_audio_timeline.json
        val audioClipsJson = clipMeta.joinToString(",\n") { m ->
            "  {" + m.entries.joinToString(",") { (k, v) ->
                if (v is Number) "\"$k\":$v" else "\"$k\":\"${esc(v.toString())}\""
            } + "}"
        }
        File(outDir, "07_audio_timeline.json").writeText(
            """{
  "sampleRate": ${audioStats.sampleRate},
  "durationSec": ${round3(audioStats.durationSec)},
  "chunkCount": ${audioStats.chunkCount},
  "peakChunkBufferBytes": ${audioStats.peakChunkBufferBytes},
  "dialogueClipsMixed": ${audioStats.dialogueClipsMixed},
  "missingAudioClips": ${audioStats.missingAudioClips},
  "ambientCount": ${audioStats.ambientCount},
  "sfxCount": ${audioStats.sfxCount},
  "hasBgm": ${audioStats.hasBgm},
  "peakDbfs": ${round2(peakDb)},
  "rmsDbfs": ${round2(rmsDb)},
  "hardClippedSamples": $hardClipped,
  "mixedWav": "${wavOut.name}",
  "clips": [
$audioClipsJson
  ]
}
"""
        )

        // 08_subtitles.srt & 08_subtitles.json
        val srt = buildString {
            timeline.allDialogues.forEachIndexed { i, d ->
                appendLine(i + 1)
                appendLine("${fmtSrt(d.audioStartSec)} --> ${fmtSrt(d.audioEndSec)}")
                appendLine("${d.characterName}: ${d.text}")
                appendLine()
            }
        }
        File(outDir, "08_subtitles.srt").writeText(srt)
        val subJson = timeline.allDialogues.mapIndexed { i, d ->
            """  {"index":${i + 1},"sceneNumber":${d.sceneNumber},"dialogueId":"${d.dialogueId}","speaker":"${esc(d.characterName)}","startSec":${round3(d.audioStartSec)},"endSec":${round3(d.audioEndSec)},"text":"${esc(d.text)}"}"""
        }.joinToString(",\n")
        File(outDir, "08_subtitles.json").writeText("[\n$subJson\n]\n")

        // 09_background_location_mapping.json
        val bgJson = project.scenes.joinToString(",\n") { sc ->
            """  {"sceneNumber":${sc.sceneNumber},"locationId":"${sc.locationId}","moodId":"${sc.moodId}","lighting":"${sc.lighting}","filter":"${sc.filter}","props":[${sc.props.joinToString(",") { "\"$it\"" }}]}"""
        }
        File(outDir, "09_background_location_mapping.json").writeText("[\n$bgJson\n]\n")

        // 10_music_sfx_ambient_mapping.json
        val msaJson = project.scenes.mapIndexed { idx, sc ->
            val st = timeline.scenes[idx]
            """  {"sceneNumber":${sc.sceneNumber},"startSec":${round3(st.startSec)},"endSec":${round3(st.endSec)},"bgmMood":"${sc.bgmMood}","duckBgmOnSpeech":${project.settings.duckBgmOnSpeech},"bgmVolume":${project.settings.bgmVolume},"ambientSound":"${sc.ambientSound}","ambientVolume":${project.settings.ambientVolume},"sfxId":"${sc.sfxId}"}"""
        }.joinToString(",\n")
        File(outDir, "10_music_sfx_ambient_mapping.json").writeText("[\n$msaJson\n]\n")

        // 11_lipsync_data.json
        File(outDir, "11_lipsync_data.json").writeText(
            """{
  "envelopeFps": ${AudioWaveformEngine.ENVELOPE_FPS},
  "totalVoicedFrames": $voicedActiveChecks,
  "totalClosedPauseFrames": $silenceClosedChecks,
  "tracks": [
${lipSyncRecords.joinToString(",\n")}
  ]
}
"""
        )

        // 12_project.json (canonical ProjectCodec export)
        File(outDir, "12_project.json").writeText(ProjectCodec.toJson(project))

        // Summary report JSON for easy auditing
        File(outDir, "audit_summary.json").writeText(
            """{
  "title": "${esc(project.title)}",
  "totalDurationSec": ${round3(timeline.totalDurationSec)},
  "sceneCount": ${project.scenes.size},
  "characterCount": ${project.characters.size},
  "dialogueCount": ${timeline.allDialogues.size},
  "timelineOverlapCount": ${timeline.overlapCount},
  "timelineOrphanSpeakers": ${timeline.orphanSpeakerCount},
  "timelineGapCount": ${timeline.timelineGapCount},
  "consistencyScore": ${audit.overallScore},
  "blockingReasons": ${audit.blockingReasons.size},
  "peakChunkBufferBytes": ${audioStats.peakChunkBufferBytes},
  "peakDbfs": ${round2(peakDb)},
  "rmsDbfs": ${round2(rmsDb)},
  "hardClippedSamples": $hardClipped,
  "mp4File": "${mp4File.name}",
  "mp4Bytes": ${mp4File.length()},
  "thumbnailFile": "${thumbFile.name}",
  "contactSheetFile": "${sheetFile.name}"
}
"""
        )
    }

    /**
     * Synthesizes a pitch/formant-differentiated syllabic speech-cadence cue WAV with real
     * inter-word pauses so AudioWaveformEngine & lip-sync are exercised on genuine RMS envelopes.
     */
    private fun writeCadenceVoiceCueWav(
        outFile: File,
        text: String,
        durationSec: Float,
        sampleRate: Int,
        f0Hz: Double,
        formant1Hz: Double,
        formant2Hz: Double,
        gain: Float
    ) {
        val totalSamples = (durationSec * sampleRate).toInt().coerceAtLeast(sampleRate / 4)
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.ifEmpty { listOf("ক") }
        val pauseSamples = (sampleRate * 0.09f).toInt()
        val usableSamples = (totalSamples - pauseSamples * (words.size - 1)).coerceAtLeast(words.size * 80)
        val totalChars = words.sumOf { it.length.coerceAtLeast(1) }.toFloat()

        val pcm = ShortArray(totalSamples)
        var phase0 = 0.0
        var phase1 = 0.0
        var phase2 = 0.0
        var cursor = 0
        words.forEachIndexed { wIdx, w ->
            val wLen = max(80, ((w.length.coerceAtLeast(1) / totalChars) * usableSamples).toInt())
            val end = min(totalSamples, cursor + wLen)
            val syllableCount = max(1, (w.length / 2.2f).toInt())
            val segLen = (end - cursor).coerceAtLeast(1)
            for (k in 0 until segLen) {
                val u = k.toDouble() / segLen.toDouble()
                val syllEnv = 0.35 + 0.65 * abs(sin(u * syllableCount * PI))
                val wordEnv = sin(u * PI).coerceAtLeast(0.0)
                val vibrato = 1.0 + 0.025 * sin(2.0 * PI * (4.5 + wIdx * 0.3) * u)
                val inton = 1.0 + 0.08 * (0.5 - u) // natural falling cadence
                phase0 += 2.0 * PI * f0Hz * vibrato * inton / sampleRate
                phase1 += 2.0 * PI * formant1Hz / sampleRate
                phase2 += 2.0 * PI * formant2Hz / sampleRate
                val s = (sin(phase0) * 0.58 + sin(phase1) * 0.28 + sin(phase2) * 0.14) * syllEnv * wordEnv * gain * 0.58
                pcm[cursor + k] = (s * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            cursor = min(totalSamples, end + pauseSamples)
        }

        writePcm16MonoWav(outFile, sampleRate, pcm.size) { emit ->
            for (s in pcm) emit(s)
        }
    }

    private fun writePcm16MonoWav(file: File, sampleRate: Int, sampleCount: Int, producer: ((Short) -> Unit) -> Unit) {
        val dataBytes = sampleCount * 2
        DataOutputStream(BufferedOutputStream(FileOutputStream(file), 64 * 1024)).use { out ->
            out.writeBytes("RIFF")
            out.writeInt(Integer.reverseBytes(36 + dataBytes))
            out.writeBytes("WAVE")
            out.writeBytes("fmt ")
            out.writeInt(Integer.reverseBytes(16))
            out.writeShort(java.lang.Short.reverseBytes(1).toInt()) // PCM
            out.writeShort(java.lang.Short.reverseBytes(1).toInt()) // Mono
            out.writeInt(Integer.reverseBytes(sampleRate))
            out.writeInt(Integer.reverseBytes(sampleRate * 2))
            out.writeShort(java.lang.Short.reverseBytes(2).toInt())
            out.writeShort(java.lang.Short.reverseBytes(16).toInt())
            out.writeBytes("data")
            out.writeInt(Integer.reverseBytes(dataBytes))
            val pair = ByteArray(2)
            val bb = ByteBuffer.wrap(pair).order(ByteOrder.LITTLE_ENDIAN)
            producer { s ->
                bb.putShort(0, s)
                out.write(pair)
            }
        }
    }

    private fun avgLuminance(bmp: Bitmap): Double {
        var sum = 0.0
        var n = 0
        for (y in 0 until bmp.height step 12) for (x in 0 until bmp.width step 12) {
            val c = bmp.getPixel(x, y)
            sum += 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
            n++
        }
        return if (n > 0) sum / n else 0.0
    }

    private fun pixelDiffFraction(a: Bitmap, b: Bitmap): Double {
        var diff = 0
        var n = 0
        for (y in 0 until a.height step 10) for (x in 0 until a.width step 10) {
            val ca = a.getPixel(x, y)
            val cb = b.getPixel(x, y)
            val d = abs(Color.red(ca) - Color.red(cb)) + abs(Color.green(ca) - Color.green(cb)) + abs(Color.blue(ca) - Color.blue(cb))
            if (d > 18) diff++
            n++
        }
        return if (n > 0) diff.toDouble() / n else 0.0
    }

    private fun fmtTime(sec: Float): String {
        val s = sec.toInt().coerceAtLeast(0)
        return "%d:%02d".format(Locale.US, s / 60, s % 60)
    }

    private fun fmtSrt(sec: Float): String {
        val ms = (sec.coerceAtLeast(0f) * 1000f).toLong()
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1000L
        val rem = ms % 1000L
        return "%02d:%02d:%02d,%03d".format(Locale.US, h, m, s, rem)
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun round2(v: Double): String = "%.2f".format(Locale.US, v)
    private fun round3(v: Float): String = "%.3f".format(Locale.US, v)
    private fun round4(v: Double): String = "%.4f".format(Locale.US, v)
}
