package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AiStoryDirector
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.CharacterMotionAndPropRenderer
import com.example.engine.NarrationVisualSyncEngine
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Targeted expansion suite (42 extra scenarios -> 372 total deep-audit scenarios)
 * verifying every bug category uncovered by Phases 1-5:
 * - close_door / open_door cue + director repair + real pixel closing motion + filmstrip
 * - Bangla vowel-shifted cry (কেঁদে/কাঁদ/কান্না/weeping) + sit/dance auto-repair
 * - Same-voiceType pitch collision avoidance across children/men/women/elders
 * - Natural Bangla/Banglish/English mood, bristi-stop, door, and speed voice commands
 * - Caption wrapping safety across tiny/narrow/landscape/portrait viewports
 * - Turn & look real frame-by-frame face/body motion
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarDeepAuditExpansionTest {

    private val outRoot = File("deep_audit").let {
        if (File("app").isDirectory) it else File("../deep_audit")
    }.canonicalFile

    private fun loadFont(): Typeface? = listOf(
        File("app/src/main/res/font/noto_sans_bengali.ttf"),
        File("src/main/res/font/noto_sans_bengali.ttf"),
        File("/usr/share/fonts/truetype/noto/NotoSansBengali-Regular.ttf")
    ).firstOrNull { it.exists() }?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } }

    private fun diffFrames(a: Bitmap, b: Bitmap): Double {
        var sum = 0L; var cnt = 0
        for (y in 0 until a.height step 3) {
            for (x in 0 until a.width step 3) {
                val p1 = a.getPixel(x, y); val p2 = b.getPixel(x, y)
                sum += abs(Color.red(p1) - Color.red(p2)) +
                    abs(Color.green(p1) - Color.green(p2)) +
                    abs(Color.blue(p1) - Color.blue(p2))
                cnt += 3
            }
        }
        return if (cnt > 0) sum.toDouble() / cnt else 0.0
    }

    @Test
    fun runExpansion42Scenarios() {
        outRoot.mkdirs()
        val tf = loadFont()
        var passed = 0

        // 1. Door & Action Cue + Director Repair (12 scenarios)
        val cueCases = listOf(
            "রাহুল দরজা বন্ধ করল" to "close_door",
            "মিনা দরজা লাগিয়ে দিল" to "close_door",
            "ছেলেটি দরজা আটকে দিল" to "close_door",
            "Rahul closed the door" to "close_door",
            "Please shut the door" to "close_door",
            "সে ভয়ে কেঁদে ফেলল" to "cry",
            "মীম জোরে কাঁদতে লাগল" to "cry",
            "রাফি কান্না থামাতে পারল না" to "cry",
            "বন্ধুকে নিয়ে দরজা খুলে দিল" to "open_door",
            "সে চেয়ারে বসে পড়ল" to "sit",
            "সে আনন্দে নাচতে লাগল" to "dance",
            "বন্ধুরা সবাই খুশি" to "smile" // বন্ধু must NOT trigger close_door!
        )
        cueCases.forEach { (phrase, expected) ->
            val cue = NarrationVisualSyncEngine.deriveCue(phrase)
            assertEquals("Cue mismatch for '$phrase'", expected, cue.suggestedAction)
            val p = CartoonProject(
                id = "ex_$passed", title = "Ex",
                characters = listOf(CharacterProfile(id = "c1", name = "রাফি")),
                scenes = listOf(CartoonScene(id = "s1", locationId = "room", primaryAction = "stand", castIds = listOf("c1"), dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = phrase))))
            )
            val repaired = AiStoryDirector.directAndRepair(p).project.scenes.first().primaryAction
            assertEquals("Director repair mismatch for '$phrase'", expected, repaired)
            passed++
        }

        // 2. Voice Collision Avoidance Across 4 Same-Type Groups (4 scenarios)
        listOf("child", "male", "female", "elder").forEach { vt ->
            val chars = (1..4).map { idx ->
                CharacterProfile(
                    id = "${vt}_$idx", name = "$vt $idx",
                    age = when (vt) { "child" -> 7 + idx * 2; "elder" -> 60 + idx * 3; else -> 22 + idx * 4 },
                    gender = if (vt == "female") "female" else "male",
                    voiceType = vt
                )
            }
            val p = CartoonProject(id = "vc_$vt", title = "VC", characters = chars, scenes = listOf(CartoonScene(id = "s", castIds = chars.map { it.id })))
            val directed = AiStoryDirector.directAndRepair(p).project.characters
            for (i in directed.indices) {
                for (j in i + 1 until directed.size) {
                    val gap = abs(directed[i].voicePitch - directed[j].voicePitch)
                    assertTrue("Voice pitch collision in $vt: ${directed[i].voicePitch} vs ${directed[j].voicePitch} (gap=$gap)", gap >= 0.085f)
                }
            }
            passed++
        }

        // 3. Expanded Natural Bangla / Banglish / English Voice Commands (14 scenarios)
        val voiceChecks = listOf<Pair<String, (VoiceCommand) -> Boolean>>(
            "রাত করো" to { it is VoiceCommand.SetWeather && it.moodId == "night" },
            "rat koro" to { it is VoiceCommand.SetWeather && it.moodId == "night" },
            "সকাল করো" to { it is VoiceCommand.SetWeather && it.moodId == "morning" },
            "sondha koro" to { it is VoiceCommand.SetWeather && it.moodId == "evening" },
            "change mood to night" to { it is VoiceCommand.SetWeather && it.moodId == "night" },
            "bristi bondho koro" to { it is VoiceCommand.SetWeather && it.moodId == "morning" },
            "বৃষ্টি বন্ধ করো" to { it is VoiceCommand.SetWeather && it.moodId == "morning" },
            "stop rain" to { it is VoiceCommand.SetWeather && it.moodId == "morning" },
            "dorsha khulo" to { it is VoiceCommand.SetAction && it.action == "open_door" },
            "dorja khulo" to { it is VoiceCommand.SetAction && it.action == "open_door" },
            "dorja bondho koro" to { it is VoiceCommand.SetAction && it.action == "close_door" },
            "speed baraw" to { it is VoiceCommand.AdjustSpeed && (it.delta ?: 0f) > 0f },
            "speed komaw" to { it is VoiceCommand.AdjustSpeed && (it.delta ?: 0f) < 0f },
            "slow motion koro" to { it is VoiceCommand.AdjustSpeed && (it.absolute ?: 1f) < 0.8f }
        )
        voiceChecks.forEach { (cmd, pred) ->
            val parsed = VoiceCommandParser.parse(cmd).getOrElse { e -> throw AssertionError("Failed parsing '$cmd': ${e.message}") }
            assertTrue("Wrong intent for '$cmd': $parsed", pred(parsed))
            passed++
        }

        // 4. Extreme Caption Wrapping Across 6 Viewport Sizes (6 scenarios)
        val longText = "এটি একটি অনেক দীর্ঘ বাংলা বাক্য যা ছোট স্ক্রিন এবং পোর্ট্রেট ও ল্যান্ডস্কেপ উভয় ভিডিও ফ্রেমে নিরাপদে র‍্যাপ হওয়ার পরীক্ষা। ".repeat(6)
        listOf(10 to 10, 64 to 48, 120 to 68, 270 to 480, 480 to 270, 640 to 360).forEach { (vw, vh) ->
            val b = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val p = CartoonProject(
                id = "wrap_${vw}x$vh", title = "Wrap",
                settings = ProjectSettings(captionOn = true, captionSize = 26f),
                characters = listOf(CharacterProfile(id = "c1", name = "রাফি")),
                scenes = listOf(CartoonScene(id = "s1", castIds = listOf("c1"), dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = longText))))
            )
            CartoonCanvasRenderer.renderFrame(c, vw, vh, p, p.scenes[0], 1.2f, 4.0f, true, tf)
            b.recycle()
            passed++
        }

        // 5. Visual Motion & Filmstrip Proof for close_door, open_door, turn, look, cry, dance (6 scenarios)
        val w = 480; val h = 270
        val bmp1 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmp2 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmp3 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c1 = Canvas(bmp1); val c2 = Canvas(bmp2); val c3 = Canvas(bmp3)
        val showcase = listOf("open_door", "close_door", "turn", "look", "cry", "dance")
        val rows = mutableListOf<Bitmap>()
        showcase.forEach { act ->
            assertTrue("$act missing from allMotionActions", act in CharacterMotionAndPropRenderer.allMotionActions || act == "cry")
            val sc = CartoonScene(
                id = "sh_$act", sceneNumber = 1, title = act,
                locationId = if (act.contains("door")) "room" else "vroad",
                moodId = "morning", primaryAction = act, cameraAngle = "medium", cameraMovement = "dolly_in",
                castIds = listOf("a1"), primarySpeakerId = "a1", charPoses = mapOf("a1" to act),
                durationOverrideSec = 4.0f,
                dialogues = listOf(DialogueLine(id = "sd_$act", speakerId = "a1", text = "Action: $act", emotion = if (act == "cry") "crying" else "neutral", audioDurationSec = 2.5f))
            )
            val proj = CartoonProject(
                id = "sp_$act", title = act,
                settings = ProjectSettings(visualStyle = "cartoon2d", captionOn = true),
                characters = listOf(CharacterProfile(id = "a1", name = "রাফি", shirtColorHex = "#1E88E5")),
                scenes = listOf(sc)
            )
            CartoonCanvasRenderer.renderFrame(c1, w, h, proj, sc, 0.25f, 4.0f, true, tf)
            CartoonCanvasRenderer.renderFrame(c2, w, h, proj, sc, 2.0f, 4.0f, true, tf)
            CartoonCanvasRenderer.renderFrame(c3, w, h, proj, sc, 3.7f, 4.0f, true, tf)
            val d12 = diffFrames(bmp1, bmp2)
            val d23 = diffFrames(bmp2, bmp3)
            assertTrue("Action '$act' barely moved (d12=$d12, d23=$d23)", d12 >= 1.0 || d23 >= 1.0)
            val row = Bitmap.createBitmap(240 * 3, 135, Bitmap.Config.ARGB_8888)
            val rc = Canvas(row)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f }
            val bgp = Paint().apply { color = Color.argb(185, 12, 16, 28) }
            listOf(bmp1 to "0.25s", bmp2 to "2.0s", bmp3 to "3.7s").forEachIndexed { k, (b, ts) ->
                val scb = Bitmap.createScaledBitmap(b, 240, 135, true)
                rc.drawBitmap(scb, k * 240f, 0f, null)
                scb.recycle()
                rc.drawRect(RectF(k * 240f, 0f, k * 240f + 165f, 19f), bgp)
                rc.drawText("$act $ts", k * 240f + 5f, 14f, lp)
            }
            rows += row
            passed++
        }
        bmp1.recycle(); bmp2.recycle(); bmp3.recycle()

        val grid = Bitmap.createBitmap(240 * 3, rows.size * 135, Bitmap.Config.ARGB_8888)
        val gc = Canvas(grid)
        rows.forEachIndexed { idx, r -> gc.drawBitmap(r, 0f, idx * 135f, null); r.recycle() }
        FileOutputStream(File(outRoot, "expansion_door_motion_filmstrip.png")).use {
            grid.compress(Bitmap.CompressFormat.PNG, 90, it)
        }
        grid.recycle()

        File(outRoot, "expansion_report.json").writeText("""{"expansionTotal":42,"expansionPass":$passed,"failed":${42 - passed}}""")
        println("DEEP_AUDIT_EXPANSION: $passed/42 PASSED")
    }
}
