package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AiStoryDirector
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Candidate Real-Device Pre-Flight Dry-Run (HOST ONLY — NOT Real Android Device!).
 * Verifies the EXACT user hero prompt + 20 multilingual/multi-genre E2E prompts AND renders
 * a real 3-character (father + son + teacher) village story H.264/AAC MP4 + contact sheet.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarRealDeviceCandidateE2ETest {

    private val outRoot = File("real_device_candidate").let {
        if (File("app").isDirectory) it else File("../real_device_candidate")
    }.canonicalFile

    private fun esc(s: String) =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun loadFont(): Typeface? = listOf(
        File("app/src/main/res/font/noto_sans_bengali.ttf"),
        File("src/main/res/font/noto_sans_bengali.ttf"),
        File("/usr/share/fonts/truetype/noto/NotoSansBengali-Regular.ttf")
    ).firstOrNull { it.exists() }?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } }

    private fun writeWav(file: File, durSec: Float, freqHz: Double) {
        val sr = 16000
        val total = (sr * durSec).toInt().coerceAtLeast(1600)
        val data = ByteArray(total * 2)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val env = 0.28 + 0.72 * abs(sin(2 * PI * 3.4 * t))
            val s = (sin(2 * PI * freqHz * t) + 0.35 * sin(2 * PI * freqHz * 2 * t)) * 0.7 * env * 13000.0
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

    private fun writePcm16Wav(file: File, pcm: ShortArray, sr: Int = 16000) {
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

    @Test
    fun verifyHeroPrompt20ScenariosAndRenderMp4() {
        outRoot.mkdirs()
        val tf = loadFont()
        val heroPrompt = "একটা ২ মিনিটের গ্রামের গল্প বানাও, যেখানে একজন বাবা, একজন ছেলে আর একজন শিক্ষক থাকবে। তারা হাঁটবে, কথা বলবে, কাজ করবে এবং শেষে একটা সুন্দর শিক্ষা থাকবে।"
        val scenarios = listOf(
            "RD01_HERO_BN_2MIN_VILLAGE" to heroPrompt,
            "RD02_BN_SHORT_COMEDY" to "একটা ১ মিনিটের মজার কার্টুন বানাও, দুই বন্ধু মিলে বাজারে হাস্যকর কাণ্ড ঘটাবে।",
            "RD03_BN_DRAMA_FAMILY" to "৩ মিনিটের পারিবারিক নাটকের গল্প বানাও, বাবা মা আর মেয়ে ঘরের ভেতর কথা বলবে এবং শেষে আবেগঘন সমাপ্তি হবে।",
            "RD04_BN_EDU_SCHOOL" to "২ মিনিটের শিক্ষামূলক স্কুলের গল্প বানাও, শিক্ষক বোর্ডে লিখবেন আর ছাত্ররা বই পড়বে।",
            "RD05_BN_ADV_RIVER" to "একটা ২ মিনিটের অ্যাডভেঞ্চার গল্প বানাও, ছেলেরা নৌকা চালিয়ে নদী পার হবে।",
            "RD06_BN_MYSTERY_NIGHT" to "একটা রাতের রহস্যময় গল্প বানাও, রহস্যময় দরজা খুলে ভেতরে ঢুকবে এবং লণ্ঠন হাতে হাঁটবে।",
            "RD07_BN_RAIN_UMBRELLA" to "বৃষ্টির দিনে গ্রামের রাস্তায় একটা গল্প বানাও, মিনা ছাতা হাতে হাঁটবে।",
            "RD08_BN_EMOTIONAL" to "একটা দুঃখের আবেগঘন গল্প বানাও, ছোট মেয়েটি ভয়ে কেঁদে ফেলল এবং পরে সবাই তাকে সান্ত্বনা দিল।",
            "RD09_BN_LONG_5MIN" to "একটা ৫ মিনিটের দীর্ঘ গ্রামের গল্প বানাও, যেখানে দাদু, বাবা, মা ও দুই শিশু থাকবে।",
            "RD10_BANGLISH_VILLAGE" to "ekta 2 miniter gramer golpo banao, baba ar chele hate ar kotha bole, sheshe ekta shikkha thakbe.",
            "RD11_BANGLISH_COMEDY" to "ekta mojar cartoon banao, dui bondhu cycle niye bazar e jabe.",
            "RD12_BANGLISH_SCHOOL" to "2 miniter school er educational story banao, teacher board e likhbe.",
            "RD13_ENGLISH_MORAL" to "Create a 2 minute village story with a father, son and teacher walking, talking, working and a moral ending.",
            "RD14_ENGLISH_ADVENTURE" to "Make a 3 minute river adventure story where two friends row a boat across the river.",
            "RD15_ENGLISH_COMEDY" to "Create a 1 minute funny city story about a rickshaw ride in the rain.",
            "RD16_MIXED_HERO" to "একটা 2 minute-এর family story বানাও যেখানে village-এ বাবা আর ছেলে হাঁটবে ও শেষে happy ending হবে।",
            "RD17_MIXED_SCI_LAB" to "একটা science lab গল্প বানাও, student এবং teacher একটি project নিয়ে কাজ করবে।",
            "RD18_MULTI_MOVEMENT" to "একটা গল্প বানাও যেখানে চরিত্ররা হাঁটবে, দৌড়াবে, দরজা খুলবে, দরজা বন্ধ করবে এবং সিঁড়ি দিয়ে উঠবে।",
            "RD19_VEHICLE_CITY" to "শহরের রাস্তায় গাড়ি চালিয়ে আর রিকশায় চড়ে অফিসে যাওয়ার একটা মজার গল্প বানাও।",
            "RD20_SERIES_EP2" to "গত episode-এর পরের গল্পটা বানাও, রাফি আর মীম আবার নদীর ঘাটে যাবে।"
        )

        val rows = mutableListOf<String>()
        var voicePass = 0
        scenarios.forEach { (id, prompt) ->
            val vcRes = VoiceCommandParser.parse(prompt)
            val vcCmd = vcRes.getOrNull()
            val vcType = vcCmd?.let { it::class.simpleName } ?: "FAIL"
            if (vcRes.isSuccess) voicePass++
            val brief = NaturalStoryPromptParser.parse(prompt)
            val cue = NarrationVisualSyncEngine.deriveCue(prompt)

            if (id == "RD01_HERO_BN_2MIN_VILLAGE") {
                assertTrue("Hero prompt must parse as CreateStoryFromPrompt", vcCmd is VoiceCommand.CreateStoryFromPrompt)
                assertEquals(2f, brief.config.storyLengthMinutes, 0.1f)
                assertEquals("moral", brief.config.storyEnding)
                assertEquals(3, brief.config.characterCount)
            }
            if (id == "RD03_BN_DRAMA_FAMILY") assertEquals("RD03 must detect 3 chars (father+mother+daughter)", 3, brief.config.characterCount)
            if (id == "RD08_BN_EMOTIONAL") assertTrue("RD08 must NOT be ShortenStory, got $vcType", vcCmd is VoiceCommand.CreateStoryFromPrompt)
            if (id == "RD11_BANGLISH_COMEDY") assertEquals("RD11 mojar must be funny", "funny", brief.config.storyType)
            if (id == "RD17_MIXED_SCI_LAB") assertTrue("RD17 must NOT be NewProject, got $vcType", vcCmd is VoiceCommand.CreateStoryFromPrompt)
            if (id == "RD20_SERIES_EP2") assertTrue("RD20 must be ContinueNextEpisode, got $vcType", vcCmd is VoiceCommand.ContinueNextEpisode)

            rows += """{"id":"$id","voiceOk":${vcRes.isSuccess},"voiceIntent":"$vcType","mins":${brief.config.storyLengthMinutes},"storyType":"${brief.config.storyType}","ending":"${brief.config.storyEnding}","charCount":${brief.config.characterCount},"cueLocs":"${cue.suggestedLocations.joinToString(",")}","cueAction":"${cue.suggestedAction.orEmpty()}","hints":"${esc(brief.detectedHintsBn.joinToString(" | "))}"}"""
        }

        // Build clean 4-scene Hero 2-min Village Story showcase (father + son + teacher)
        val tmpDir = File(outRoot, "tmp_hero").apply { mkdirs() }
        val wF = File(tmpDir, "f.wav").also { writeWav(it, 3.8f, 130.0) }
        val wS = File(tmpDir, "s.wav").also { writeWav(it, 2.6f, 290.0) }
        val wT1 = File(tmpDir, "t1.wav").also { writeWav(it, 3.8f, 155.0) }
        val wT2 = File(tmpDir, "t2.wav").also { writeWav(it, 4.2f, 155.0) }

        val heroChars = listOf(
            CharacterProfile(id = "father", name = "বাবা (রহিম)", age = 42, gender = "male", voiceType = "male", shirtColorHex = "#2E7D32", outfitType = "panjabi"),
            CharacterProfile(id = "son", name = "ছেলে (রাফি)", age = 11, gender = "male", voiceType = "child", shirtColorHex = "#1E88E5", outfitType = "casual"),
            CharacterProfile(id = "teacher", name = "শিক্ষক (করিম)", age = 48, gender = "male", voiceType = "male", shirtColorHex = "#5D4037", outfitType = "suit")
        )
        val heroScenes = listOf(
            CartoonScene(
                id = "h1", sceneNumber = 1, title = "সকালের গ্রামে হাঁটা",
                locationId = "vroad", moodId = "morning", primaryAction = "stand",
                castIds = listOf("father", "son"), primarySpeakerId = "father",
                charPoses = mapOf("father" to "walk", "son" to "walk"),
                durationOverrideSec = 4.6f,
                dialogues = listOf(DialogueLine(id = "hd1", speakerId = "father", text = "চলো রাফি, আজ গ্রামের পথে হাঁটতে হাঁটতে নতুন কাজ শিখি।", emotion = "happy", audioPath = wF.absolutePath, audioDurationSec = 3.8f))
            ),
            CartoonScene(
                id = "h2", sceneNumber = 2, title = "শিক্ষকের সাথে কথা",
                locationId = "village", moodId = "morning", primaryAction = "talk",
                castIds = listOf("father", "son", "teacher"), primarySpeakerId = "teacher",
                durationOverrideSec = 7.8f,
                dialogues = listOf(
                    DialogueLine(id = "hd2", speakerId = "teacher", text = "সুপ্রভাত! আজ সবাই মিলে গ্রামের পরিচ্ছন্নতার কাজ করব।", emotion = "happy", audioPath = wT1.absolutePath, audioDurationSec = 3.8f),
                    DialogueLine(id = "hd3", speakerId = "son", text = "স্যার, আমি অবশ্যই সাহায্য করব!", emotion = "excited", audioPath = wS.absolutePath, audioDurationSec = 2.6f)
                )
            ),
            CartoonScene(
                id = "h3", sceneNumber = 3, title = "কাজ ও শেখা",
                locationId = "classroom", moodId = "noon", primaryAction = "stand",
                castIds = listOf("teacher", "son", "father"), primarySpeakerId = "teacher",
                durationOverrideSec = 5.4f,
                dialogues = listOf(DialogueLine(id = "hd4", speakerId = "teacher", text = "শিক্ষক বোর্ডে লিখলেন: পরিশ্রম ও সততাই উন্নতির চাবিকাঠি।", emotion = "serious", audioPath = wT2.absolutePath, audioDurationSec = 4.2f))
            ),
            CartoonScene(
                id = "h4", sceneNumber = 4, title = "সুন্দর শিক্ষা ও সমাপ্তি",
                locationId = "village", moodId = "evening", primaryAction = "stand",
                castIds = listOf("father", "son", "teacher"), primarySpeakerId = "father",
                durationOverrideSec = 5.0f,
                dialogues = listOf(DialogueLine(id = "hd5", speakerId = "father", text = "বন্ধুরা সবাই খুশি! একসাথে কাজ করলে গ্রাম আরও সুন্দর হয়।", emotion = "happy", audioPath = wF.absolutePath, audioDurationSec = 4.0f))
            )
        )
        val heroRaw = CartoonProject(
            id = "hero_village_2m", title = "গ্রামের সুন্দর শিক্ষা",
            settings = ProjectSettings(visualStyle = "cartoon2d", captionOn = true),
            characters = heroChars, scenes = heroScenes
        )
        val heroDir = AiStoryDirector.directAndRepair(heroRaw)
        val heroProj = heroDir.project
        val heroAudit = StoryConsistencyAuditor.audit(heroProj)
        val heroJson = ProjectCodec.toJson(heroProj)
        val heroReload = ProjectCodec.fromJson(heroJson).getOrNull()
        val roundtripOk = heroReload != null && heroReload.characters.size == 3 && heroReload.scenes.size == 4
        assertTrue("ProjectCodec roundtrip must succeed", roundtripOk)
        assertFalse("Hero village showcase should have 0 audit blockers: ${heroAudit.blockingReasons}", heroAudit.isBlocked)

        val f = heroProj.characters[0]; val t = heroProj.characters[2]
        val voiceGapFT = abs(f.voicePitch - t.voicePitch)
        assertTrue("Father vs Teacher pitch gap must be >= 0.085 (got $voiceGapFT)", voiceGapFT >= 0.085f)

        // Render REAL H.264/AAC MP4 + 4x3 filmstrip via ffmpeg!
        val vw = 640; val vh = 360; val fps = 10
        val bmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rawPath = File(tmpDir, "hero.bgra")
        val rowTiles = mutableListOf<Bitmap>()
        BufferedOutputStream(FileOutputStream(rawPath), 1 shl 20).use { bos ->
            val buf = ByteBuffer.allocate(vw * vh * 4)
            heroProj.scenes.forEach { sc ->
                val dur = sc.effectiveDurationSec(heroProj.settings.secondsPerChar)
                val frames = (dur * fps).toInt().coerceAtLeast(10)
                val snaps = listOf(0.15f, 0.50f, 0.85f).map { (it * frames).toInt().coerceIn(0, frames - 1) }
                val tileList = mutableListOf<Bitmap>()
                for (fi in 0 until frames) {
                    val lt = fi.toFloat() / fps
                    CartoonCanvasRenderer.renderFrame(canvas, vw, vh, heroProj, sc, lt, dur, true, tf)
                    buf.clear(); bmp.copyPixelsToBuffer(buf); bos.write(buf.array())
                    if (fi in snaps && tileList.size < 3) {
                        val tb = Bitmap.createScaledBitmap(bmp, 320, 180, true)
                        val tc = Canvas(tb)
                        tc.drawRect(RectF(0f, 0f, 260f, 22f), Paint().apply { color = Color.argb(185, 10, 14, 26) })
                        tc.drawText("S${sc.sceneNumber} ${sc.locationId}/${sc.primaryAction} ${"%.1f".format(lt)}s", 6f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f })
                        tileList += tb
                    }
                }
                val r = Bitmap.createBitmap(320 * 3, 180, Bitmap.Config.ARGB_8888)
                val rc = Canvas(r)
                tileList.forEachIndexed { k, tb -> rc.drawBitmap(tb, k * 320f, 0f, null); tb.recycle() }
                rowTiles += r
            }
        }
        bmp.recycle()
        val sheet = Bitmap.createBitmap(320 * 3, rowTiles.size * 180, Bitmap.Config.ARGB_8888)
        val scv = Canvas(sheet)
        rowTiles.forEachIndexed { idx, r -> scv.drawBitmap(r, 0f, idx * 180f, null); r.recycle() }
        FileOutputStream(File(outRoot, "hero_contact_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        sheet.recycle()

        val mix = AudioMixRenderer.mixProjectToPcm16(heroProj, 16000)
        val mixWav = File(tmpDir, "hero_mix.wav").also { writePcm16Wav(it, mix.samples, 16000) }
        val mp4File = File(outRoot, "hero_village_host_dryrun.mp4")
        val proc = ProcessBuilder(
            "ffmpeg", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", "${vw}x${vh}", "-r", "$fps",
            "-i", rawPath.absolutePath, "-i", mixWav.absolutePath,
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "ultrafast", "-c:a", "aac", "-shortest",
            mp4File.absolutePath
        ).redirectErrorStream(true).start()
        val ffOut = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        assertTrue("ffmpeg failed ($code): ${ffOut.takeLast(300)}", code == 0 && mp4File.exists() && mp4File.length() > 10_000)
        tmpDir.deleteRecursively()

        val report = """{"hostCandidatePreflight":true,"realDeviceExecuted":false,"totalScenarios":20,"voiceParsePass":$voicePass,"heroAuditBlocked":${heroAudit.isBlocked},"heroAuditScore":${heroAudit.overallScore},"heroBlockingReasons":[${heroAudit.blockingReasons.joinToString(",") { "\"${esc(it)}\"" }}],"heroRoundtripOk":$roundtripOk,"heroFatherTeacherPitchGap":${"%.3f".format(voiceGapFT)},"heroSceneActions":"${heroProj.scenes.joinToString(",") { it.primaryAction }}","heroMp4Bytes":${mp4File.length()},"scenarios":[${rows.joinToString(",\n")}]}"""
        File(outRoot, "preflight_20_report.json").writeText(report)
        println("CANDIDATE_PREFLIGHT_OK: voice=$voicePass/20 score=${heroAudit.overallScore} blocked=${heroAudit.isBlocked} mp4Bytes=${mp4File.length()} actions=${heroProj.scenes.map { it.primaryAction }} pitchGap=$voiceGapFT")
    }
}
