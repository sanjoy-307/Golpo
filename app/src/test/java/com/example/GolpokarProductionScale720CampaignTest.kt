package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.engine.AiStoryDirector
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.ExtendedVehicleRenderer
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import com.example.domain.Catalogs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 720-Video Production-Scale Validation Campaign (HOST ONLY — NOT Real Android Device!).
 * Generates real MP4 + PNG thumbnail + full metadata JSON for ALL 720 scenarios,
 * performs real pixel motion checks, continuity checks across 108 series (incl. 8x 10-ep),
 * Manual-vs-Auto regression, Hero 5-min Acceptance Scenario, ffprobe decode sampling,
 * and emits forensic contact sheets + master report + honest bug registry.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarProductionScale720CampaignTest {

    private val outRoot = File("campaign_720").let {
        if (File("app").isDirectory) it else File("../campaign_720")
    }.canonicalFile

    private fun esc(s: String) =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun loadFont(): Typeface? = listOf(
        File("app/src/main/res/font/noto_sans_bengali.ttf"),
        File("src/main/res/font/noto_sans_bengali.ttf"),
        File("/usr/share/fonts/truetype/noto/NotoSansBengali-Regular.ttf")
    ).firstOrNull { it.exists() }?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } }

    private fun writeWav(file: File, durSec: Float, freqHz: Double) {
        val sr = 8000
        val total = (sr * durSec).toInt().coerceAtLeast(800)
        val data = ByteArray(total * 2)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val env = 0.28 + 0.72 * abs(sin(2 * PI * 3.5 * t))
            val s = (sin(2 * PI * freqHz * t) + 0.3 * sin(2 * PI * freqHz * 2 * t)) * 0.7 * env * 12500.0
            bb.putShort(s.toInt().coerceIn(-32767, 32767).toShort())
        }
        FileOutputStream(file).use { out ->
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray()); hdr.putInt(36 + data.size)
            hdr.put("WAVEfmt ".toByteArray()); hdr.putInt(16)
            hdr.putShort(1); hdr.putShort(1); hdr.putInt(sr); hdr.putInt(sr * 2)
            hdr.putShort(2); hdr.putShort(16)
            hdr.put("data".toByteArray()); hdr.putInt(data.size)
            out.write(hdr.array()); out.write(data)
        }
    }

    private fun writePcm16Wav(file: File, pcm: ShortArray, sr: Int = 8000) {
        val data = ByteArray(pcm.size * 2)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) bb.putShort(s)
        FileOutputStream(file).use { out ->
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray()); hdr.putInt(36 + data.size)
            hdr.put("WAVEfmt ".toByteArray()); hdr.putInt(16)
            hdr.putShort(1); hdr.putShort(1); hdr.putInt(sr); hdr.putInt(sr * 2)
            hdr.putShort(2); hdr.putShort(16)
            hdr.put("data".toByteArray()); hdr.putInt(data.size)
            out.write(hdr.array()); out.write(data)
        }
    }

    private fun frameDiffPercent(a: Bitmap, b: Bitmap): Float {
        val w = a.width; val h = a.height
        val pa = IntArray(w * h); val pb = IntArray(w * h)
        a.getPixels(pa, 0, w, 0, 0, w, h); b.getPixels(pb, 0, w, 0, 0, w, h)
        var changed = 0
        val step = 4
        var sampled = 0
        var i = 0
        while (i < pa.size) {
            val dr = abs(((pa[i] shr 16) and 0xFF) - ((pb[i] shr 16) and 0xFF))
            val dg = abs(((pa[i] shr 8) and 0xFF) - ((pb[i] shr 8) and 0xFF))
            val db = abs((pa[i] and 0xFF) - (pb[i] and 0xFF))
            if (dr + dg + db > 18) changed++
            sampled++
            i += step
        }
        return if (sampled == 0) 0f else (changed * 100f) / sampled
    }

    private fun saveContactSheet(rows: List<Bitmap>, outFile: File) {
        if (rows.isEmpty()) return
        val w = rows[0].width; val h = rows[0].height
        val sheet = Bitmap.createBitmap(w, h * rows.size, Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        rows.forEachIndexed { idx, rb -> sc.drawBitmap(rb, 0f, idx * h.toFloat(), null); rb.recycle() }
        FileOutputStream(outFile).use { sheet.compress(Bitmap.CompressFormat.PNG, 86, it) }
        sheet.recycle()
    }

    @Test
    fun run720VideoProductionScaleCampaign() {
        val startMs = System.currentTimeMillis()
        val videosDir = File(outRoot, "videos").apply { mkdirs() }
        val thumbsDir = File(outRoot, "thumbs").apply { mkdirs() }
        val metaDir = File(outRoot, "meta").apply { mkdirs() }
        val tmpDir = File(outRoot, "tmp").apply { mkdirs() }
        val tf = loadFont()

        val wavs = listOf(1.1f, 1.3f, 1.8f, 2.0f, 2.2f).mapIndexed { i, d ->
            File(tmpDir, "w_$i.wav").also { writeWav(it, d, 130.0 + i * 42.0) }
        }.map { it.absolutePath }

        val scenarios = Production720Catalog.buildAll720Scenarios()
        assertTrue("Campaign must have >= 700 scenarios (got ${scenarios.size})", scenarios.size >= 700)

        // Exact Hero 5-min Acceptance Prompt parser check!
        val heroBrief = NaturalStoryPromptParser.parse(scenarios.first { it.index == 716 }.prompt)
        val heroVoice = VoiceCommandParser.parse(scenarios.first { it.index == 716 }.prompt).getOrNull()
        val bugRecords = mutableListOf<String>()
        val catCounts = mutableMapOf<String, Int>()
        fun hitBug(cat: String, videoId: String, rootId: String, detail: String) {
            catCounts[cat] = (catCounts[cat] ?: 0) + 1
            bugRecords += """{"videoId":"$videoId","category":"$cat","rootId":"$rootId","detail":"${esc(detail)}"}"""
        }

        if (heroBrief.config.characterCount != 5) {
            hitBug("Story/Continuity", "V716", "HERO_CHAR_COUNT", "Expected 5 chars (father+2girls+2boys), got ${heroBrief.config.characterCount}")
        }
        if (heroVoice !is VoiceCommand.CreateStoryFromPrompt) {
            hitBug("Automatic Mode", "V716", "HERO_VOICE_INTENT", "Expected CreateStoryFromPrompt, got ${heroVoice?.let { it::class.simpleName }}")
        }

        val seriesLastEp = mutableMapOf<String, CartoonProject>()
        val pool = Executors.newFixedThreadPool(4)
        val ffOkCount = AtomicInteger(0)
        val ffFailCount = AtomicInteger(0)
        val codecOkCount = AtomicInteger(0)
        val auditPassCount = AtomicInteger(0)
        val motionPassCount = AtomicInteger(0)
        val ffprobeChecked = AtomicInteger(0)
        val ffprobePass = AtomicInteger(0)

        val vehicleSheetRows = mutableListOf<Bitmap>()
        val movementSheetRows = mutableListOf<Bitmap>()
        val weatherSheetRows = mutableListOf<Bitmap>()
        val heroSheetRows = mutableListOf<Bitmap>()
        val ser10SheetRows = mutableListOf<Bitmap>()

        val vw = 320; val vh = 180; val fps = 4
        val bmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val labelBg = Paint().apply { color = Color.argb(185, 10, 14, 24) }
        val labelTx = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11f }

        // Render & audit ALL 720 scenarios!
        val activeVehiclesSeen = mutableSetOf<String>()
        val activeActionsSeen = mutableSetOf<String>()
        val seriesChainsChecked = mutableSetOf<String>()
        val rawJobs = mutableListOf<Triple<String, File, Pair<File, File>>>()

        scenarios.forEach { spec ->
            val prevEp = spec.seriesKey?.let { seriesLastEp[it] }
            val rawProj = Production720Catalog.buildRawProject(spec, wavs, prevEp)
            val directed = AiStoryDirector.directAndRepair(rawProj, prevEp)
            var proj = directed.project

            // Manual-vs-Auto regression check!
            var manualRegressionOk = true
            if (spec.manualEditMode) {
                val origFirstVoiceId = proj.characters[0].voiceId
                val origSecondShirt = proj.characters[1].shirtColorHex
                val editedScene = proj.scenes[0].copy(
                    locationId = "market",
                    moodId = "evening",
                    lighting = "golden",
                    cameraAngle = "closeup",
                    dialogues = proj.scenes[0].dialogues.map { it.copy(text = "ম্যানুয়াল এডিট: বাজারে সবাই খুশি!") }
                )
                val reDirected = AiStoryDirector.directAndRepair(proj.copy(scenes = listOf(editedScene) + proj.scenes.drop(1)))
                val mSc = reDirected.project.scenes[0]
                if (mSc.locationId != "market" || mSc.moodId != "evening" || mSc.dialogues[0].text != "ম্যানুয়াল এডিট: বাজারে সবাই খুশি!") {
                    hitBug("Manual Mode", spec.id, "MANUAL_EDIT_LOST", "Manual edit lost after re-direct")
                    manualRegressionOk = false
                }
                if (reDirected.project.characters[0].voiceId != origFirstVoiceId || reDirected.project.characters[1].shirtColorHex != origSecondShirt) {
                    hitBug("Manual Mode", spec.id, "MANUAL_COLLATERAL_DRIFT", "Unrelated char voice/outfit changed on manual edit")
                    manualRegressionOk = false
                }
                proj = reDirected.project
            }

            if (spec.seriesKey != null) {
                seriesChainsChecked += spec.seriesKey
                if (prevEp != null) {
                    val ep1Ids = prevEp.characters.map { it.id }.toSet()
                    val epNowById = proj.characters.associateBy { it.id }
                    val lost = ep1Ids.filter { it !in epNowById }
                    if (lost.isNotEmpty()) hitBug("Story/Continuity", spec.id, "SERIES_CHAR_LOST", "Lost chars from prev ep: $lost")
                    prevEp.characters.forEach { oldC ->
                        val nw = epNowById[oldC.id]
                        if (nw != null && (nw.voiceId != oldC.voiceId || nw.outfitType != oldC.outfitType || nw.shirtColorHex != oldC.shirtColorHex || nw.hairStyle != oldC.hairStyle)) {
                            hitBug("Character", spec.id, "SERIES_CHAR_DRIFT", "${oldC.name} drifted across episodes")
                        }
                    }
                }
                seriesLastEp[spec.seriesKey] = proj
            }

            // Weather & indoor leak checks
            if (spec.expectRainCleared && proj.scenes[0].moodId == "rain") {
                hitBug("Scene/Background", spec.id, "RAIN_NOT_CLEARED", "rainStopped still has moodId=rain")
            }
            if (spec.expectIndoorNoWeather && proj.scenes[0].moodId in setOf("rain", "snow")) {
                hitBug("Scene/Background", spec.id, "INDOOR_WEATHER_LEAK", "Indoor ${spec.locationId} still has ${proj.scenes[0].moodId}")
            }

            // Multi-char unique voiceId + acoustic gap checks
            val seenVids = mutableSetOf<String>()
            proj.characters.forEach { ch ->
                if (ch.voiceId.isBlank() || !seenVids.add(ch.voiceId)) {
                    hitBug("Voice", spec.id, "DUPLICATE_OR_BLANK_VOICEID", "${ch.name} voiceId=${ch.voiceId}")
                }
            }
            for (i in proj.characters.indices) {
                for (j in i + 1 until proj.characters.size) {
                    val a = proj.characters[i]; val b = proj.characters[j]
                    if (a.voiceType == b.voiceType && abs(a.voicePitch - b.voicePitch) < 0.08f) {
                        hitBug("Voice", spec.id, "SAME_VOICETYPE_PITCH_COLLISION", "${a.name} vs ${b.name} gap=${abs(a.voicePitch - b.voicePitch)}")
                    }
                }
            }

            // StoryConsistencyAuditor + ProjectCodec roundtrip
            val audit = StoryConsistencyAuditor.audit(proj)
            if (audit.isBlocked) {
                audit.blockingReasons.forEach { r ->
                    val bCat = when {
                        r.contains("VOICE") -> "Voice"
                        r.contains("CHARACTER") -> "Character"
                        r.contains("ACTION") -> "Movement"
                        r.contains("BACKGROUND") || r.contains("SCENERY") -> "Scene/Background"
                        r.contains("SUBTITLE") -> "Subtitle"
                        r.contains("LIP_SYNC") -> "Lip-sync"
                        r.contains("AUDIO_TIMING") -> "Audio"
                        else -> "Story/Continuity"
                    }
                    hitBug(bCat, spec.id, "AUDIT_${r.substringBefore("]").removePrefix("[")}", r)
                }
            } else {
                auditPassCount.incrementAndGet()
            }

            val roundtripOk = ProjectCodec.fromJson(ProjectCodec.toJson(proj)).getOrNull()?.let { it.scenes.size == proj.scenes.size && it.characters.size == proj.characters.size } == true
            if (roundtripOk) codecOkCount.incrementAndGet() else hitBug("Story/Continuity", spec.id, "CODEC_ROUNDTRIP_FAIL", "Codec failed")

            // Real Skia frame rendering + real motion pixel-diff check!
            val sc0 = proj.scenes[0]
            val renderScenes = if (spec.index == 716) proj.scenes else listOf(sc0)
            val rawFrameFile = File(tmpDir, "${spec.id}.rgba")
            var motionDiff = 0f
            var thumbSaved = false

            BufferedOutputStream(FileOutputStream(rawFrameFile), 1 shl 16).use { bos ->
                val buf = ByteBuffer.allocate(vw * vh * 4)
                renderScenes.forEach { sc ->
                    val dur = 2.0f
                    val totalF = if (spec.index == 716) 10 else 6
                    var snapStart: Bitmap? = null
                    var snapEnd: Bitmap? = null
                    val tiles = mutableListOf<Bitmap>()
                    for (fi in 0 until totalF) {
                        val lt = (fi.toFloat() / (totalF - 1).coerceAtLeast(1)) * (dur - 0.15f)
                        CartoonCanvasRenderer.renderFrame(canvas, vw, vh, proj, sc, lt, dur, true, tf)
                        buf.clear(); bmp.copyPixelsToBuffer(buf); bos.write(buf.array())
                        if (fi == 0) snapStart = bmp.copy(Bitmap.Config.ARGB_8888, false)
                        if (fi == totalF - 1) snapEnd = bmp.copy(Bitmap.Config.ARGB_8888, false)
                        if (!thumbSaved && fi == totalF / 2) {
                            FileOutputStream(File(thumbsDir, "${spec.id}.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 82, it) }
                            thumbSaved = true
                        }
                        val needTile = (spec.category == "vehicle_stress" && spec.id.endsWith("1") || spec.id in setOf("V521","V526","V531","V536","V541","V546","V551","V556","V561","V566","V571","V576","V581","V586")) ||
                            (spec.index in listOf(602, 603, 633, 634, 637, 638, 697)) ||
                            (spec.index in listOf(653, 657, 667, 670)) ||
                            (spec.index == 716) ||
                            (spec.seriesKey == "SER10_01" && spec.episodeNum in listOf(1, 5, 10))
                        if (needTile && fi in listOf(0, totalF / 2, totalF - 1) && tiles.size < 3) {
                            val tb = bmp.copy(Bitmap.Config.ARGB_8888, true)
                            val tc = Canvas(tb)
                            tc.drawRect(RectF(0f, 0f, 240f, 18f), labelBg)
                            tc.drawText("${spec.id} ${sc.locationId}/${sc.primaryAction}/${sc.moodId}", 4f, 13f, labelTx)
                            tiles += tb
                        }
                    }
                    if (snapStart != null && snapEnd != null) {
                        val d = frameDiffPercent(snapStart, snapEnd)
                        if (d > motionDiff) motionDiff = d
                        snapStart.recycle(); snapEnd.recycle()
                    }
                    if (tiles.size == 3) {
                        val row = Bitmap.createBitmap(vw * 3, vh, Bitmap.Config.ARGB_8888)
                        val rc = Canvas(row)
                        tiles.forEachIndexed { ti, tb -> rc.drawBitmap(tb, ti * vw.toFloat(), 0f, null); tb.recycle() }
                        when {
                            spec.index == 716 -> heroSheetRows += row
                            spec.seriesKey == "SER10_01" -> ser10SheetRows += row
                            spec.category == "vehicle_stress" && activeVehiclesSeen.add("${spec.action}_${spec.locationId}") -> vehicleSheetRows += row
                            spec.category == "movement_stress" && activeActionsSeen.add(spec.action) -> movementSheetRows += row
                            spec.category.startsWith("weather_") -> weatherSheetRows += row
                            else -> row.recycle()
                        }
                    } else {
                        tiles.forEach { it.recycle() }
                    }
                }
            }

            if (motionDiff < 0.8f && (spec.category == "vehicle_stress" || spec.category == "movement_stress")) {
                hitBug(if (spec.category == "vehicle_stress") "Vehicle" else "Movement", spec.id, "STATIC_MOTION_FRAME", "diff=${"%.2f".format(motionDiff)}%")
            } else {
                motionPassCount.incrementAndGet()
            }

            // Real mixed PCM16 audio clip via AudioMixRenderer (trimmed to video clip length)
            val mixWav = File(tmpDir, "${spec.id}.wav")
            val mixPcm = AudioMixRenderer.mixProjectToPcm16(proj.copy(scenes = renderScenes), 8000)
            val wantSamples = (renderScenes.size * (if (spec.index == 716) 2.5f else 1.5f) * 8000).toInt().coerceAtMost(mixPcm.samples.size)
            writePcm16Wav(mixWav, mixPcm.samples.copyOf(wantSamples.coerceAtLeast(1600)), 8000)

            val mp4Out = File(videosDir, "${spec.id}.mp4")
            rawJobs += Triple(spec.id, mp4Out, rawFrameFile to mixWav)

            // Save rich per-video deliverable JSON
            val metaJson = """{"id":"${spec.id}","category":"${spec.category}","seriesKey":"${spec.seriesKey.orEmpty()}","episode":${spec.episodeNum},"language":"${spec.language}","genre":"${spec.genre}","targetMinutes":${spec.targetMinutes},"visualStyle":"${spec.visualStyle}","location":"${sc0.locationId}","mood":"${sc0.moodId}","action":"${sc0.primaryAction}","cameraAngle":"${sc0.cameraAngle}","cameraMovement":"${sc0.cameraMovement}","charCount":${proj.characters.size},"voiceIds":[${proj.characters.joinToString(",") { "\"${it.voiceId}\"" }}],"auditScore":${audit.overallScore},"auditBlocked":${audit.isBlocked},"roundtripOk":$roundtripOk,"manualRegressionOk":$manualRegressionOk,"motionDiffPct":${"%.2f".format(motionDiff)},"repairs":${directed.repairedIssuesBn.size},"mp4":"videos/${spec.id}.mp4","thumb":"thumbs/${spec.id}.png","script":"${esc(sc0.combinedText)}"}"""
            File(metaDir, "${spec.id}.json").writeText(metaJson)

            // Encode in batches of 40 so temp raw frames stay tiny on disk!
            if (rawJobs.size >= 40 || spec.index == scenarios.size) {
                val batch = rawJobs.toList()
                rawJobs.clear()
                val futures = batch.map { (vid, mp4, files) ->
                    pool.submit {
                        val (rf, aw) = files
                        val pb = ProcessBuilder(
                            "ffmpeg", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "${vw}x${vh}", "-r", "$fps",
                            "-i", rf.absolutePath, "-i", aw.absolutePath,
                            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "ultrafast", "-crf", "32",
                            "-c:a", "aac", "-b:a", "32k", "-shortest", mp4.absolutePath
                        ).redirectErrorStream(true).start()
                        pb.inputStream.readBytes()
                        val code = pb.waitFor()
                        rf.delete(); aw.delete()
                        if (code == 0 && mp4.exists() && mp4.length() > 1500) {
                            ffOkCount.incrementAndGet()
                            // Real ffprobe decode verification on every 12th video + hero + vehicle samples!
                            if (vid.endsWith("0") || vid.endsWith("1") && vid.startsWith("V5") || vid == "V716" || vid == "V720") {
                                ffprobeChecked.incrementAndGet()
                                val fp = ProcessBuilder(
                                    "ffprobe", "-v", "error", "-show_entries", "stream=codec_name,codec_type",
                                    "-of", "csv=p=0", mp4.absolutePath
                                ).redirectErrorStream(true).start()
                                val out = fp.inputStream.bufferedReader().readText()
                                if (fp.waitFor() == 0 && out.contains("h264") && out.contains("aac")) ffprobePass.incrementAndGet()
                            }
                        } else {
                            ffFailCount.incrementAndGet()
                        }
                    }
                }
                futures.forEach { it.get() }
            }
        }
        bmp.recycle()
        pool.shutdown()
        pool.awaitTermination(5, TimeUnit.MINUTES)
        tmpDir.deleteRecursively()

        saveContactSheet(vehicleSheetRows, File(outRoot, "contact_vehicles_14.png"))
        saveContactSheet(movementSheetRows, File(outRoot, "contact_movements_actions.png"))
        saveContactSheet(weatherSheetRows, File(outRoot, "contact_weather_indoor.png"))
        saveContactSheet(heroSheetRows, File(outRoot, "contact_hero_5min_acceptance.png"))
        saveContactSheet(ser10SheetRows, File(outRoot, "contact_series_10ep_continuity.png"))

        val elapsedSec = (System.currentTimeMillis() - startMs) / 1000.0
        val rootCauses = bugRecords.map { Regex("\"rootId\":\"([^\"]+)\"").find(it)?.groupValues?.get(1).orEmpty() }.distinct()
        val bugReport = """{"totalRawHits":${bugRecords.size},"uniqueRootCauses":${rootCauses.size},"rootIds":[${rootCauses.joinToString(",") { "\"$it\"" }}],"byCategory":{${catCounts.entries.joinToString(",") { "\"${it.key}\":${it.value}" }}},"hits":[${bugRecords.joinToString(",\n")}]}"""
        File(outRoot, "bug_registry.json").writeText(bugReport)

        val master = """{"totalVideos":${scenarios.size},"mp4EncodedOk":${ffOkCount.get()},"mp4Failed":${ffFailCount.get()},"ffprobeChecked":${ffprobeChecked.get()},"ffprobePassed":${ffprobePass.get()},"auditPassed":${auditPassCount.get()},"codecRoundtripPassed":${codecOkCount.get()},"motionPassed":${motionPassCount.get()},"seriesChainsTested":${seriesChainsChecked.size},"heroPromptCharCount":${heroBrief.config.characterCount},"heroPromptVoiceIntent":"${heroVoice?.let { it::class.simpleName }}","rawBugHits":${bugRecords.size},"uniqueRootCauses":${rootCauses.size},"elapsedSec":${"%.1f".format(elapsedSec)},"realDeviceVerified":false,"finalComplete":false}"""
        File(outRoot, "master_report.json").writeText(master)
        println("CAMPAIGN_720_DONE: $master")

        assertEquals("All 720 MP4s must encode cleanly", scenarios.size, ffOkCount.get())
        assertEquals("Zero ffprobe failures in decoded sample", ffprobeChecked.get(), ffprobePass.get())
    }
}
