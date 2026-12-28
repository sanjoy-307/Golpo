package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.engine.AudioMixRenderer
import com.example.engine.AuthoritativeTimelineBuilder
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.Mp4VideoExporter
import com.example.engine.QualityCheckEngine
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.VoiceEmotion
import com.example.engine.VoiceProfileResolver
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates, audits, and inspects ALL 52 completely distinct Demo Videos under `demo_videos_52/`.
 *
 * Covers:
 * - 20+ genres (educational, comedy, family, drama, emotional, mystery, adventure, horror,
 *   fantasy, action, kids, moral, science, historical, problem_solving, detective, survival,
 *   travel, friendship, serial trilogy Ep1->Ep2->Ep3)
 * - 4 languages (Bangla, Banglish, English, Mixed Bn+En)
 * - 7 durations (30s, 60s, 90s, 120s, 180s, 240s, 300s)
 * - All 35+ environments (including desert, hospital, station, historical, futuristic)
 * - All 9 moods (dawn, morning, noon, evening, sunset, night, rain, fog, snow)
 * - All 7 visual styles + 16:9 and 9:16 vertical aspect ratios
 * - Stress suites A (7-char group), B (10 voices), C (14 emotions), D (all worlds),
 *   E (camera/transitions), F (audio mix/ducking/clipping), G (Ep1->Ep2->Ep3 continuity)
 *
 * Honesty note:
 * - Dialogue WAVs are synthetic vocal-tract formant cadence (not live Android Bangla TTS).
 * - Story scripts are structured demo drafts routed through real parser/director/repair (not live Gemini).
 * - MP4 muxing uses host ffmpeg H.264/AAC (not Android hardware MediaCodec).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarFiftyTwoVideoSuiteTest {

    private val outRoot = File(resolveWorkspaceRoot(), "demo_videos_52")
    private var bnTypeface: Typeface? = null
    private var verifiedPixFmt = "bgra"
    private val sampleRate = 22050
    private val fps = 4

    @Before
    fun setUp() {
        outRoot.mkdirs()
        val fontFile = listOf(
            File("src/main/res/font/noto_sans_bengali.ttf"),
            File("app/src/main/res/font/noto_sans_bengali.ttf"),
            File("/app/applet/app/src/main/res/font/noto_sans_bengali.ttf")
        ).firstOrNull { it.exists() && it.length() > 1000L }
        bnTypeface = fontFile?.let { Typeface.createFromFile(it) }
        assertTrue("Bundled noto_sans_bengali.ttf must load", bnTypeface != null)

        val testBmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        Canvas(testBmp).drawColor(Color.rgb(255, 0, 0))
        val buf = ByteBuffer.allocate(4 * 4 * 4)
        testBmp.copyPixelsToBuffer(buf)
        val b0 = buf.get(0).toInt() and 0xFF
        val b2 = buf.get(2).toInt() and 0xFF
        testBmp.recycle()
        verifiedPixFmt = if (b0 == 255 && b2 == 0) "rgba" else "bgra"
    }

    @Test
    fun generateAndAuditFiftyTwoDistinctDemoVideos() {
        val epMap = mutableMapOf<String, CartoonProject>()
        val specs = FiftyTwoVideoCatalogPart1.buildAll() + FiftyTwoVideoCatalogPart2.buildAll(epMap)
        assertTrue("Must have at least 50 distinct demo videos (got ${specs.size})", specs.size >= 50)

        // Verify uniqueness before rendering
        val uniqueIds = specs.map { it.id }.toSet()
        assertEquals("Every demo ID must be unique", specs.size, uniqueIds.size)

        val filterSet = System.getProperty("demo.onlyIds")
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()

        val master = JSONArray()
        val bugsFound = JSONArray()
        val seenTitles = mutableSetOf<String>()
        val seenScripts = mutableSetOf<String>()

        specs.forEachIndexed { idx, spec ->
            val project = spec.build()
            if (filterSet != null && spec.id !in filterSet) return@forEachIndexed
            val w = if (spec.aspectRatio == "9:16") 270 else 480
            val h = if (spec.aspectRatio == "9:16") 480 else 270
            val prevEp = spec.continuedFromId?.let { epMap[it] }

            val titleUnique = seenTitles.add(project.title)
            val scriptFp = project.scenes.joinToString("|") { sc -> sc.dialogues.joinToString("/") { it.text } }
            val scriptUnique = seenScripts.add(scriptFp)
            if (!titleUnique) bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "DUPLICATE_TITLE").put("detail", project.title))
            if (!scriptUnique) bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "DUPLICATE_SCRIPT").put("detail", spec.id))

            val report = renderAndAuditOne(spec, project, prevEp, w, h)
            master.put(report)

            val blockers = report.getJSONArray("consistencyBlockers")
            for (bi in 0 until blockers.length()) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "CONSISTENCY_BLOCKER").put("detail", blockers.getString(bi)))
            }
            if (report.getInt("clippedSamples") > 20) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "AUDIO_CLIPPING").put("detail", "clippedSamples=${report.getInt("clippedSamples")}"))
            }
            if (!report.getBoolean("ffprobeOk")) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "MP4_UNPLAYABLE").put("detail", report.optString("ffprobeError")))
            }
            if (report.getInt("minSceneColors") < 12) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "LOW_COLOR_FRAME").put("detail", "minSceneColors=${report.getInt("minSceneColors")}"))
            }
            if (report.getDouble("audioMaskRatio") < 1.25 && report.getBoolean("hasBgm")) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "BGM_MASKING_RISK").put("detail", "ratio=${report.getDouble("audioMaskRatio")}"))
            }
            if (report.getBoolean("continuityBroken")) {
                bugsFound.put(JSONObject().put("demoId", spec.id).put("type", "CONTINUITY_BROKEN").put("detail", report.optString("continuityDetail")))
            }
            if ((idx + 1) % 5 == 0 || idx == specs.lastIndex) {
                println("PROGRESS ${idx + 1}/${specs.size}: ${spec.id} qc=${report.getInt("qcScore")} blk=${report.getBoolean("consistencyBlocked")} clip=${report.getInt("clippedSamples")} mask=${"%.2f".format(report.getDouble("audioMaskRatio"))} dur=${"%.1f".format(report.getDouble("mp4DurationSec"))}s")
            }
        }

        if (filterSet == null) {
            File(outRoot, "master_index.json").writeText(master.toString(2))
            File(outRoot, "bug_report.json").writeText(bugsFound.toString(2))
            println("ALL_52_COMPLETE: total=${master.length()}, bugsLogged=${bugsFound.length()}")
        }
    }

    private fun renderAndAuditOne(
        spec: DemoSpec,
        project: CartoonProject,
        prevEp: CartoonProject?,
        w: Int,
        h: Int
    ): JSONObject {
        val dir = File(outRoot, spec.id).apply { mkdirs() }
        val clipDir = File(dir, "clips").apply { mkdirs() }
        val charMap = project.characters.associateBy { it.id }

        // 1. Synthesize speed-safe distinct vocal-tract WAV clip per dialogue line
        val enrichedScenes = project.scenes.map { sc ->
            val dur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            val newDls = sc.dialogues.map { dl ->
                val spk = charMap[dl.speakerId] ?: project.characters.first()
                val emotion = VoiceProfileResolver.resolveEmotion(dl.emotion)
                val plan = VoiceProfileResolver.buildDeliveryPlan(spk, dl.emotion, sc.locationId, sc.narrationMode)
                val clipDur = (dur * 0.68f * plan.effectiveSpeed.coerceIn(0.6f, 1.4f)).coerceIn(1.2f, (dur * 0.84f).coerceAtLeast(1.2f))
                val wav = File(clipDir, "${sc.id}_${dl.id}.wav")
                writeVocalFormantWav(wav, dl.text, clipDur, plan.effectivePitch, plan.effectiveResonance, plan.effectiveToneWarmth, plan.effectiveEnergy, plan.effectiveSpeed, emotion)
                dl.copy(audioPath = wav.absolutePath, audioDurationSec = clipDur)
            }
            sc.copy(dialogues = newDls)
        }
        val finalProject = project.copy(scenes = enrichedScenes)
        val totalDurSec = finalProject.totalDurationSec

        // 2. Real AudioMixRenderer mix + forensic clipping & speech-to-BGM masking audit
        val mix = AudioMixRenderer.mixProjectToPcm16(finalProject, sampleRate)
        val mixedWav = File(dir, "${spec.id}_mix.wav")
        writePcm16Wav(mixedWav, mix.samples, sampleRate)
        val audioStats = analyzeAudio(finalProject, mix.samples, sampleRate)

        // 3. Render real NATIVE Skia frames into ffmpeg H.264/AAC MP4
        val mp4 = File(dir, "${spec.id}.mp4")
        val ffCmd = listOf(
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", verifiedPixFmt, "-s", "${w}x${h}", "-r", "$fps", "-i", "-",
            "-i", mixedWav.absolutePath,
            "-c:v", "libx264", "-preset", "ultrafast", "-crf", "26", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "64k", "-movflags", "+faststart",
            "-shortest", mp4.absolutePath
        )
        val proc = ProcessBuilder(ffCmd).redirectErrorStream(true).start()
        val ffOut = BufferedOutputStream(proc.outputStream, 512 * 1024)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val byteBuf = ByteBuffer.allocate(w * h * 4)

        val tileCount = finalProject.scenes.size.coerceAtMost(12)
        val cols = if (spec.aspectRatio == "9:16") 4 else 4
        val rows = (tileCount + cols - 1) / cols
        val tw = if (spec.aspectRatio == "9:16") 180 else 240
        val th = if (spec.aspectRatio == "9:16") 320 else 135
        val sheet = Bitmap.createBitmap(cols * tw, rows * th, Bitmap.Config.ARGB_8888)
        val sheetCanvas = Canvas(sheet).apply { drawColor(Color.rgb(18, 18, 28)) }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(bnTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
        }
        val bgBadge = Paint().apply { color = Color.argb(185, 10, 14, 24) }

        val frameColors = mutableListOf<Int>()
        var thumbSaved = false
        var globalFrame = 0
        var prevSamplePx: IntArray? = null
        var motionSum = 0.0
        var motionCnt = 0
        var tileIdx = 0

        finalProject.scenes.forEachIndexed { sIdx, sc ->
            val scDur = sc.effectiveDurationSec(finalProject.settings.secondsPerChar)
            val nFrames = (scDur * fps).toInt().coerceAtLeast(1)
            val midF = nFrames / 2
            val saveTile = sIdx < 12 && tileIdx < tileCount
            for (fi in 0 until nFrames) {
                val lt = fi.toFloat() / fps.toFloat()
                CartoonCanvasRenderer.renderFrame(
                    canvas = canvas, width = w, height = h, project = finalProject,
                    scene = sc, localTimeSec = lt, sceneDurationSec = scDur,
                    captionOverride = true, bengaliTypeface = bnTypeface
                )
                byteBuf.clear()
                bmp.copyPixelsToBuffer(byteBuf)
                ffOut.write(byteBuf.array())

                if (fi == midF) {
                    val cSet = mutableSetOf<Int>()
                    for (py in 0 until h step 24) for (px in 0 until w step 24) {
                        val c = bmp.getPixel(px, py)
                        cSet.add((Color.red(c) / 16) * 256 + (Color.green(c) / 16) * 16 + (Color.blue(c) / 16))
                    }
                    frameColors += cSet.size
                    if (saveTile) {
                        val cx = (tileIdx % cols) * tw
                        val cy = (tileIdx / cols) * th
                        val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
                        sheetCanvas.drawBitmap(scaled, cx.toFloat(), cy.toFloat(), null)
                        scaled.recycle()
                        sheetCanvas.drawRect(cx.toFloat(), cy.toFloat(), cx + tw * 0.85f, cy + 20f, bgBadge)
                        sheetCanvas.drawText("S${sc.sceneNumber} ${sc.locationId}/${sc.moodId}", cx + 4f, cy + 15f, labelPaint)
                        tileIdx++
                    }
                    if (!thumbSaved && (sIdx == 0 && finalProject.scenes.size == 1 || sIdx == 0)) {
                        FileOutputStream(File(dir, "thumbnail.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                        thumbSaved = true
                    }
                }
                if (fi == 1 || fi == nFrames - 1) {
                    val cur = IntArray(16) { i -> bmp.getPixel((w * (i % 4 + 0.5f) / 4f).toInt(), (h * (i / 4 + 0.5f) / 4f).toInt()) }
                    prevSamplePx?.let { p ->
                        var d = 0.0
                        for (k in 0..15) d += abs(Color.red(cur[k]) - Color.red(p[k])) + abs(Color.green(cur[k]) - Color.green(p[k])) + abs(Color.blue(cur[k]) - Color.blue(p[k]))
                        motionSum += d / 48.0
                        motionCnt++
                    }
                    prevSamplePx = cur
                }
                globalFrame++
            }
        }
        ffOut.flush()
        ffOut.close()
        proc.waitFor()
        bmp.recycle()

        FileOutputStream(File(dir, "contact_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        sheet.recycle()
        // Delete large raw intermediate mix WAV to keep disk tidy after muxing (keep clips tiny!)
        mixedWav.delete()

        // 4. Verify playability of encoded MP4 with ffprobe
        val probeOut = runCatching {
            val p = ProcessBuilder(
                "ffprobe", "-v", "error", "-show_entries", "format=duration",
                "-show_entries", "stream=codec_name", "-of", "compact=p=0:nk=1", mp4.absolutePath
            ).redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText().trim()
            p.waitFor()
            text
        }.getOrDefault("")
        val lines = probeOut.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val hasH264 = lines.any { it.contains("h264") }
        val hasAac = lines.any { it.contains("aac") }
        val mp4Dur = lines.lastOrNull()?.toDoubleOrNull() ?: 0.0
        val ffprobeOk = mp4.exists() && mp4.length() > 10_000L && hasH264 && hasAac && abs(mp4Dur - totalDurSec) <= 2.5

        // 5. Save script, characters, voice mapping, scene timeline, audio timeline
        File(dir, "story_script.md").writeText(buildString {
            appendLine("# ${finalProject.title}")
            appendLine("- **Genre:** ${spec.genre} | **Language:** ${spec.language} | **Style:** ${spec.visualStyle} | **Aspect:** ${spec.aspectRatio}")
            if (spec.stressTag.isNotBlank()) appendLine("- **Stress Tag:** ${spec.stressTag}")
            appendLine()
            finalProject.scenes.forEach { sc ->
                appendLine("## Scene ${sc.sceneNumber}: ${sc.title} (${sc.locationId}/${sc.moodId}, ${sc.cameraAngle}/${sc.cameraMovement})")
                sc.dialogues.forEach { d -> appendLine("- **${charMap[d.speakerId]?.name ?: d.speakerId}** [${d.emotion}]: ${d.text}") }
            }
        })
        File(dir, "characters.json").writeText(JSONArray().apply {
            finalProject.characters.forEach { c ->
                put(JSONObject().put("id", c.id).put("name", c.name).put("age", c.age).put("gender", c.gender).put("outfit", c.outfitType).put("shirtColor", c.shirtColorHex).put("voiceId", c.voiceId).put("voiceType", c.voiceType).put("pitch", c.voicePitch.toDouble()).put("speed", c.voiceSpeed.toDouble()))
            }
        }.toString(2))
        File(dir, "voice_mapping.json").writeText(JSONArray().apply {
            finalProject.characters.forEach { c ->
                val p = VoiceProfileResolver.resolveProfile(c)
                put(JSONObject().put("characterId", c.id).put("name", c.name).put("voiceId", c.voiceId).put("ageBand", p.ageBand.id).put("pitch", p.pitch.toDouble()).put("speed", p.speed.toDouble()).put("resonance", p.resonance.toDouble()))
            }
        }.toString(2))
        val tl = AuthoritativeTimelineBuilder.build(finalProject)
        File(dir, "scene_timeline.json").writeText(JSONArray().apply {
            tl.scenes.forEach { ts -> put(JSONObject().put("sceneNumber", ts.sceneNumber).put("startSec", ts.startSec.toDouble()).put("endSec", ts.endSec.toDouble()).put("moodId", ts.moodId)) }
        }.toString(2))
        File(dir, "audio_timeline.json").writeText(JSONArray().apply {
            tl.allDialogues.forEach { td -> put(JSONObject().put("sceneNumber", td.sceneNumber).put("speaker", td.characterName).put("voiceId", td.voiceId).put("startSec", td.audioStartSec.toDouble()).put("endSec", td.audioEndSec.toDouble()).put("emotion", td.emotion)) }
        }.toString(2))

        // 6. Continuity verification for Episode 2 & Episode 3
        var continuityBroken = false
        var continuityDetail = ""
        if (prevEp != null) {
            val prevByName = prevEp.characters.associateBy { it.name }
            finalProject.characters.forEach { c ->
                val old = prevByName[c.name]
                if (old != null && (old.voiceId != c.voiceId || old.shirtColorHex != c.shirtColorHex)) {
                    continuityBroken = true
                    continuityDetail += "${c.name}: voice ${old.voiceId}->${c.voiceId}, shirt ${old.shirtColorHex}->${c.shirtColorHex}; "
                }
            }
        }

        val qc = QualityCheckEngine.inspectProject(finalProject)
        val audit = StoryConsistencyAuditor.audit(finalProject)
        val lockOk = Mp4VideoExporter.validateCharacterVoiceLock(finalProject).isSuccess
        val codecOk = ProjectCodec.fromJson(ProjectCodec.toJson(finalProject)).getOrNull()?.id == finalProject.id

        val report = JSONObject().apply {
            put("demoId", spec.id)
            put("title", finalProject.title)
            put("genre", spec.genre)
            put("language", spec.language)
            put("visualStyle", spec.visualStyle)
            put("aspectRatio", spec.aspectRatio)
            put("stressTag", spec.stressTag)
            put("targetDurationSec", spec.targetDurationSec)
            put("durationSec", totalDurSec.toDouble())
            put("mp4DurationSec", mp4Dur)
            put("mp4Bytes", mp4.length())
            put("ffprobeOk", ffprobeOk)
            put("ffprobeError", if (ffprobeOk) "" else probeOut)
            put("sceneCount", finalProject.scenes.size)
            put("uniqueLocations", finalProject.scenes.map { it.locationId }.distinct().size)
            put("uniqueMoods", finalProject.scenes.map { it.moodId }.distinct().size)
            put("uniqueVoiceIds", finalProject.characters.map { it.voiceId }.distinct().size)
            put("characterCount", finalProject.characters.size)
            put("orphanSpeakers", tl.orphanSpeakerCount)
            put("timelineOverlaps", tl.overlapCount)
            put("timelineGaps", tl.timelineGapCount)
            put("qcScore", qc.score)
            put("consistencyBlocked", audit.isBlocked)
            put("consistencyBlockers", JSONArray(audit.blockingReasons))
            put("voiceLockPassed", lockOk)
            put("projectCodecRoundTripOk", codecOk)
            put("minSceneColors", frameColors.minOrNull() ?: 0)
            put("avgMotionDiff", if (motionCnt > 0) motionSum / motionCnt else 0.0)
            put("hasBgm", mix.hasBgm)
            put("sfxCount", mix.sfxCount)
            put("ambientCount", mix.ambientCount)
            put("peakAmp", audioStats.peakAmp)
            put("clippedSamples", audioStats.clippedSamples)
            put("audioMaskRatio", audioStats.speechToBgRatio)
            put("continuityBroken", continuityBroken)
            put("continuityDetail", continuityDetail)
            put("pipelineStatus", "GENERATED -> INSPECTED")
            put("honestyNote", "Synthetic formant vocal-tract audio + structured demo script + host ffmpeg H.264/AAC")
        }
        File(dir, "quality_report.json").writeText(report.toString(2))
        // Clean intermediate raw clip WAVs only? Keep them? Keep small folder clean: leave MP4, PNG, JSON, MD!
        clipDir.deleteRecursively()
        return report
    }

    private data class AudioStats(val peakAmp: Double, val clippedSamples: Int, val speechToBgRatio: Double)

    private fun analyzeAudio(project: CartoonProject, pcm: ShortArray, sr: Int): AudioStats {
        var peak = 0
        var clipped = 0
        val speechMask = BooleanArray(pcm.size)
        var cursor = 0f
        project.scenes.forEach { sc ->
            val d = sc.effectiveDurationSec(project.settings.secondsPerChar)
            sc.computeDialogueWindows(d).forEach { w ->
                val a = ((cursor + w.startSec) * sr).toInt().coerceIn(0, pcm.size)
                val b = ((cursor + w.speechEndSec) * sr).toInt().coerceIn(a, pcm.size)
                for (i in a until b) speechMask[i] = true
            }
            cursor += d
        }
        var spSq = 0.0; var spN = 0L
        var bgSq = 0.0; var bgN = 0L
        for (i in pcm.indices) {
            val v = abs(pcm[i].toInt())
            if (v > peak) peak = v
            if (v >= 32700) clipped++
            val f = v / 32768.0
            if (speechMask[i]) { spSq += f * f; spN++ } else { bgSq += f * f; bgN++ }
        }
        val spRms = if (spN > 0) sqrt(spSq / spN) else 0.0
        val bgRms = if (bgN > 0) sqrt(bgSq / bgN) else 0.0001
        return AudioStats(peak / 32768.0, clipped, spRms / bgRms.coerceAtLeast(0.001))
    }

    private fun writeVocalFormantWav(
        file: File, text: String, durSec: Float, pitch: Float, resonance: Float,
        toneWarmth: Float, energy: Float, speed: Float, emotion: VoiceEmotion
    ) {
        val n = (durSec * sampleRate).toInt().coerceAtLeast(sampleRate / 2)
        val pcm = ShortArray(n)
        val baseF0 = 138.0 * pitch.coerceIn(0.60f, 1.85f)
        val f1 = 500.0 / resonance.coerceIn(0.65f, 1.50f)
        val f2 = (1450.0 / resonance.coerceIn(0.65f, 1.50f)) * (1.0 + toneWarmth * 0.14)
        val sylHz = 3.8 * speed.coerceIn(0.7f, 1.4f)
        val words = text.trim().split(Regex("\\s+")).size.coerceAtLeast(3)
        var p1 = 0.0; var p2 = 0.0; var p3 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val instF0 = baseF0 * (1.0 + 0.08 * sin(2.0 * PI * 1.15 * t))
            p1 += 2.0 * PI * instF0 / sampleRate
            p2 += 2.0 * PI * f1 / sampleRate
            p3 += 2.0 * PI * f2 / sampleRate
            val gate = ((sin(2.0 * PI * sylHz * t) + 0.35) / 1.35).coerceIn(0.0, 1.0)
            val pause = if (((t * words / durSec) % 1.0) > 0.88) 0.08 else 1.0
            val fade = when { t < 0.03 -> t / 0.03; t > durSec - 0.05 -> ((durSec - t) / 0.05).coerceIn(0.0, 1.0); else -> 1.0 }
            val voiced = 0.45 * sin(p1) + 0.32 * sin(p2) * (0.5 + 0.5 * sin(p1)) + 0.23 * sin(p3) * (0.5 + 0.5 * sin(p1))
            val s = voiced * gate * pause * fade * 0.56 * energy.coerceIn(0.55f, 1.35f) * emotion.gainScale.coerceIn(0.45f, 1.25f)
            pcm[i] = (s.coerceIn(-0.96, 0.96) * 32767.0).toInt().toShort()
        }
        writePcm16Wav(file, pcm, sampleRate)
    }

    private fun writePcm16Wav(file: File, pcm: ShortArray, sr: Int) {
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataBytes); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(sr); putInt(sr * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { out ->
            out.write(header)
            val buf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            pcm.forEach { buf.putShort(it) }
            out.write(buf.array())
        }
    }

    private fun resolveWorkspaceRoot(): File {
        val cur = File(".").canonicalFile
        return if (cur.name == "app") cur.parentFile ?: cur else cur
    }
}
