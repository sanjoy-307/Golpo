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
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryConsistencyAuditor
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * PHASE 1 (100 Story Diversity Tests) + PHASE 2 (100 Character & Animation Tests).
 * Writes all real discovered bugs to deep_audit/phase1_2_report.json WITHOUT faking passes!
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarDeepAuditPhase1And2Test {

    private val outRoot = File("deep_audit").let {
        if (File("app").isDirectory) it else File("../deep_audit")
    }

    private fun jsonEsc(s: String) =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun loadFont(): Typeface? = listOf(
        File("app/src/main/res/font/noto_sans_bengali.ttf"),
        File("src/main/res/font/noto_sans_bengali.ttf"),
        File("/usr/share/fonts/truetype/noto/NotoSansBengali-Regular.ttf")
    ).firstOrNull { it.exists() }?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } }

    private fun diffFrames(a: Bitmap, b: Bitmap): Double {
        var sum = 0L; var cnt = 0
        for (y in 0 until a.height step 4) {
            for (x in 0 until a.width step 4) {
                val p1 = a.getPixel(x, y); val p2 = b.getPixel(x, y)
                sum += abs(Color.red(p1) - Color.red(p2)) +
                    abs(Color.green(p1) - Color.green(p2)) +
                    abs(Color.blue(p1) - Color.blue(p2))
                cnt += 3
            }
        }
        return if (cnt > 0) sum.toDouble() / cnt else 0.0
    }

    private fun borderDarkFraction(bmp: Bitmap, inset: Int = 1): Double {
        val w = bmp.width; val h = bmp.height
        val ins = inset.coerceIn(1, 12)
        var dark = 0; var total = 0
        fun isDark(px: Int): Boolean =
            Color.red(px) <= 22 && Color.green(px) <= 22 && Color.blue(px) <= 32
        for (x in ins until (w - ins) step 4) {
            if (isDark(bmp.getPixel(x, ins))) dark++
            if (isDark(bmp.getPixel(x, h - 1 - ins))) dark++
            total += 2
        }
        for (y in ins until (h - ins) step 4) {
            if (isDark(bmp.getPixel(ins, y))) dark++
            if (isDark(bmp.getPixel(w - 1 - ins, y))) dark++
            total += 2
        }
        return if (total > 0) dark.toDouble() / total else 0.0
    }

    @Test
    fun runPhase1AndPhase2_200Scenarios() {
        outRoot.mkdirs()
        val tf = loadFont()
        val bugs = mutableListOf<String>()
        var phase1Pass = 0
        var phase2Pass = 0

        // ---------------- PHASE 1: 100 Distinct Story Diversity Tests ----------------
        val genres = listOf(
            "educational", "comedy", "family", "drama", "emotional",
            "mystery", "adventure", "horror", "fantasy", "action",
            "kids", "moral", "science", "historical", "problem_solving",
            "detective", "survival", "travel", "friendship", "serial"
        )
        val locs = listOf(
            "village", "vroad", "river", "school", "city",
            "dhaka", "sylhet", "coxs", "sundarban", "bandarban",
            "room", "office", "market", "lab", "classroom",
            "portal", "underground", "desert", "hospital", "station"
        )
        val moods = listOf("morning", "noon", "evening", "night", "dawn", "sunset", "rain", "fog", "snow")
        val endings = listOf("happy", "emotional", "funny", "moral", "surprise")
        val actionPhrases = listOf(
            "ছেলেটি স্কুলের দিকে হাঁটতে লাগল" to "walk",
            "দুজন বন্ধু দৌড়ে নদীর দিকে গেল" to "run",
            "বাবা সাইকেল চালিয়ে বাজারে গেল" to "ride",
            "সে গাড়ি চালিয়ে শহরে যাচ্ছে" to "drive_car",
            "তারা নৌকা চালিয়ে নদী পার হলো" to "ride_boat",
            "রফিক রিকশায় বাজারে যাচ্ছে" to "ride_rickshaw",
            "মিনা দরজা খুলে ভেতরে ঢুকল" to "open_door",
            "রাহুল দরজা বন্ধ করল" to "close_door",
            "নাদিয়া সিঁড়ি দিয়ে উপরে উঠল" to "climb_stairs",
            "শিক্ষক বোর্ডে লিখলেন" to "write",
            "অয়ন বই পড়ছে" to "read",
            "তিথি খাবার খাচ্ছে" to "eat",
            "সে বাক্সটি তুলে নিল" to "pickup",
            "সে বাক্সটি নামিয়ে রাখল" to "putdown",
            "বৃষ্টিতে ছাতা খুলল" to "hold_umbrella",
            "লণ্ঠন হাতে হাঁটল" to "hold_lantern",
            "সে চেয়ারে বসে পড়ল" to "sit",
            "সে উঠে দাঁড়াল" to "stand_up",
            "সে আনন্দে নাচতে লাগল" to "dance",
            "সে ভয়ে কেঁদে ফেলল" to "cry"
        )
        val storyNames = listOf(
            "রাফি", "মীম", "করিম", "নাদিয়া", "সজল", "তিথি", "অভি", "নীলা", "রাহুল", "জয়া",
            "তানভীর", "সুমি", "ফাহিম", "রুমা", "ইমরান", "লামিয়া", "রাকিব", "শান্তা", "আরিফ", "প্রিয়া"
        )
        val languages = listOf("Bangla", "English", "Banglish", "Mixed")
        val relations = listOf("brother-sister", "teacher-student", "parent-child", "best-friends", "neighbors", "detective-partner")

        for (i in 0 until 100) {
            val genre = genres[i % genres.size]
            val loc = locs[(i * 3 + i / 20) % locs.size]
            val mood = moods[(i * 5 + i / 10) % moods.size]
            val ending = endings[i % endings.size]
            val (phrase, expectedAct) = actionPhrases[i % actionPhrases.size]
            val lang = languages[i % languages.size]
            val rel = relations[i % relations.size]
            val n1 = storyNames[i % storyNames.size]
            val n2 = storyNames[(i + 7) % storyNames.size]
            val age1 = 8 + (i * 7) % 62
            val age2 = 10 + (i * 5) % 58
            val prompt = when (lang) {
                "English" -> "Story #${i + 1}: $genre tale about $n1 ($age1) and $n2 ($age2) as $rel in $loc during $mood. $phrase. Ending: $ending."
                "Banglish" -> "Golpo ${i + 1}: $n1 o $n2 er $genre story, $loc e $mood somoy. $phrase. Shesh: $ending."
                "Mixed" -> "Story ${i + 1} ($genre): $n1 আর $n2 ($rel) $loc-এ $mood সময়ে। $phrase।"
                else -> "গল্প ${i + 1}: $n1 ($age1) ও $n2 ($age2) $rel হিসেবে। $phrase। সমাপ্তি: $ending।"
            }
            try {
                // 1) Parse natural prompt
                val brief = NaturalStoryPromptParser.parse(prompt)
                // 2) Derive visual action cue directly from sentence
                val cue = NarrationVisualSyncEngine.deriveCue(phrase)
                var storyOk = true
                if (cue.suggestedAction != expectedAct) {
                    bugs += """{"phase":1,"id":"P1_${i + 1}","category":"CUE_PARSER","detail":"Expected action='$expectedAct' for '${jsonEsc(phrase)}' but got '${cue.suggestedAction}'"}"""
                    storyOk = false
                }
                // 3) Build & direct distinct project
                val c1 = CharacterProfile(
                    id = "c1_$i", name = n1, age = age1,
                    gender = if (i % 2 == 0) "male" else "female",
                    voiceType = when { age1 < 14 -> "child"; age1 >= 55 -> "elder"; i % 2 == 0 -> "male"; else -> "female" },
                    shirtColorHex = String.format("#%06X", (0x224466 + i * 1999) and 0xFFFFFF),
                    hairStyle = listOf("short", "long", "bun", "curly", "cap", "hijab")[i % 6],
                    outfitType = listOf("casual", "panjabi", "saree", "lungi", "suit", "frock")[i % 6]
                )
                val c2 = CharacterProfile(
                    id = "c2_$i", name = n2, age = age2,
                    gender = if (i % 2 == 0) "female" else "male",
                    voiceType = when { age2 < 14 -> "child"; age2 >= 55 -> "elder"; i % 2 == 0 -> "female"; else -> "male" },
                    shirtColorHex = String.format("#%06X", (0x883344 + i * 3111) and 0xFFFFFF),
                    hairStyle = listOf("long", "short", "curly", "cap", "hijab", "bun")[i % 6],
                    outfitType = listOf("suit", "casual", "frock", "saree", "panjabi", "lungi")[i % 6]
                )
                val safeMood = if (loc in setOf("room", "office", "lab", "classroom", "portal", "underground", "hospital") && mood in setOf("rain", "snow")) "evening" else mood
                val proj = CartoonProject(
                    id = "p1_$i", title = "Story #${i + 1} $genre",
                    settings = ProjectSettings(
                        visualStyle = listOf("cartoon2d", "3d", "anime", "storybook", "comic", "kids", "handdrawn")[i % 7],
                        captionOn = true
                    ),
                    characters = listOf(c1, c2),
                    scenes = listOf(
                        CartoonScene(
                            id = "s1_$i", sceneNumber = 1, title = "S1 $genre",
                            locationId = loc, moodId = safeMood, primaryAction = "stand",
                            cameraAngle = "wide", cameraMovement = "static",
                            primarySpeakerId = c1.id, castIds = listOf(c1.id, c2.id),
                            durationOverrideSec = 4.5f,
                            dialogues = listOf(DialogueLine(id = "d1_$i", speakerId = c1.id, text = phrase, audioDurationSec = 2.6f))
                        ),
                        CartoonScene(
                            id = "s2_$i", sceneNumber = 2, title = "S2 End",
                            locationId = loc, moodId = "morning", primaryAction = "smile",
                            cameraAngle = "medium", cameraMovement = "zoom_in",
                            primarySpeakerId = c2.id, castIds = listOf(c1.id, c2.id),
                            durationOverrideSec = 4.0f,
                            dialogues = listOf(DialogueLine(id = "d2_$i", speakerId = c2.id, text = "সব ঠিক হয়ে গেল!", emotion = "happy", audioDurationSec = 2.2f))
                        )
                    )
                )
                val directed = AiStoryDirector.directAndRepair(proj).project
                val dSc1 = directed.scenes.first()
                // Check action auto-repair matched expected action!
                if (dSc1.primaryAction != expectedAct) {
                    bugs += """{"phase":1,"id":"P1_${i + 1}","category":"DIRECTOR_ACTION_REPAIR","detail":"Script '${jsonEsc(phrase)}' expected '$expectedAct' after directAndRepair, got '${dSc1.primaryAction}' (loc=$loc, mood=$safeMood)"}"""
                    storyOk = false
                }
                // Check distinct voice identity across the 2 characters
                val dc1 = directed.characters[0]; val dc2 = directed.characters[1]
                if (dc1.voiceId == dc2.voiceId || (dc1.voiceType == dc2.voiceType && abs(dc1.voicePitch - dc2.voicePitch) < 0.05f)) {
                    bugs += """{"phase":1,"id":"P1_${i + 1}","category":"VOICE_COLLISION","detail":"Two chars collided: ${dc1.voiceType}/${dc1.voicePitch} vs ${dc2.voiceType}/${dc2.voicePitch}"}"""
                    storyOk = false
                }
                // Check brief parser never returned empty story type/config
                if (brief.config.storyType.isBlank()) {
                    bugs += """{"phase":1,"id":"P1_${i + 1}","category":"PROMPT_PARSER","detail":"storyType was blank"}"""
                    storyOk = false
                }
                // Check orphan speaker
                val validIds = directed.characters.map { it.id }.toSet()
                if (directed.scenes.any { sc -> sc.dialogues.any { it.speakerId !in validIds } }) {
                    bugs += """{"phase":1,"id":"P1_${i + 1}","category":"ORPHAN_SPEAKER","detail":"Orphan speaker found"}"""
                    storyOk = false
                }
                if (storyOk) phase1Pass++
            } catch (e: Throwable) {
                bugs += """{"phase":1,"id":"P1_${i + 1}","category":"CRASH","detail":"${jsonEsc(e.message ?: e.javaClass.simpleName)}"}"""
            }
        }

        // ---------------- PHASE 2: 100 Character & Animation Scenarios ----------------
        val allActions = listOf(
            "walk", "run", "sit", "stand", "stand_up", "jump", "dance", "wave", "turn", "look",
            "cry", "laugh", "angry", "surprise", "write", "read", "eat", "pickup", "putdown",
            "open_door", "close_door", "climb_stairs", "ride", "drive_car", "ride_boat",
            "ride_rickshaw", "hold_umbrella", "hold_lantern", "react", "duck", "point", "clap"
        )
        val styles = listOf("cartoon2d", "3d", "anime", "storybook", "comic", "kids", "handdrawn")
        val outfits = listOf("casual", "saree", "lungi", "panjabi", "burqa", "frock", "suit")
        val dirs = listOf("right", "left", "front")

        val w = 480; val h = 270
        val bmp1 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmp2 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmp3 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c1 = Canvas(bmp1); val c2 = Canvas(bmp2); val c3 = Canvas(bmp3)

        val filmRows = mutableListOf<Bitmap>()
        val highlightActions = setOf("close_door", "open_door", "turn", "look", "angry", "surprise", "enter_scene", "exit_scene", "walk", "run", "ride_boat", "drive_car")

        for (i in 0 until 100) {
            val scenarioKind = when (i) {
                92, 93 -> "enter_scene"
                94, 95 -> "exit_scene"
                96, 97 -> "group_move"
                98, 99 -> "follow_pair"
                else -> allActions[i % allActions.size]
            }
            val act = when (scenarioKind) {
                "enter_scene", "exit_scene", "group_move", "follow_pair" -> "walk"
                else -> scenarioKind
            }
            val style = styles[i % styles.size]
            val outfit = outfits[i % outfits.size]
            val dir = dirs[i % dirs.size]
            val isGroup = scenarioKind in setOf("group_move", "follow_pair") || i % 5 == 0
            val loc = when (act) {
                "ride_boat" -> "river"
                "write", "read" -> "classroom"
                "open_door", "close_door", "sit", "stand_up", "climb_stairs", "eat", "pickup", "putdown" -> "room"
                "drive_car", "ride_rickshaw" -> "croad"
                "hold_lantern" -> "village"
                "hold_umbrella" -> "vroad"
                else -> "vroad"
            }
            val mood = when (act) {
                "hold_lantern" -> "night"
                "hold_umbrella" -> "rain"
                "ride_boat" -> "sunset"
                else -> "morning"
            }
            val ch1 = CharacterProfile(
                id = "a1", name = "রাফি", age = 22, gender = "male",
                shirtColorHex = "#1E88E5", outfitType = outfit, faceDirection = dir
            )
            val ch2 = CharacterProfile(
                id = "a2", name = "মীম", age = 20, gender = "female",
                shirtColorHex = "#E91E63", outfitType = "casual", hairStyle = "long", faceDirection = dir
            )
            val sX: Map<String, Float>
            val eX: Map<String, Float>
            when (scenarioKind) {
                "enter_scene" -> { sX = mapOf("a1" to 0.04f); eX = mapOf("a1" to 0.48f) }
                "exit_scene" -> { sX = mapOf("a1" to 0.50f); eX = mapOf("a1" to 0.96f) }
                "group_move" -> { sX = mapOf("a1" to 0.16f, "a2" to 0.30f); eX = mapOf("a1" to 0.72f, "a2" to 0.86f) }
                "follow_pair" -> { sX = mapOf("a1" to 0.28f, "a2" to 0.14f); eX = mapOf("a1" to 0.82f, "a2" to 0.68f) }
                else -> {
                    val isLoco = act in CharacterMotionAndPropRenderer.locomotionActions
                    sX = if (isGroup) mapOf("a1" to (if (isLoco) 0.18f else 0.34f), "a2" to (if (isLoco) 0.34f else 0.66f))
                         else mapOf("a1" to (if (isLoco) 0.20f else 0.48f))
                    eX = if (isGroup) mapOf("a1" to (if (isLoco) 0.72f else 0.34f), "a2" to (if (isLoco) 0.86f else 0.66f))
                         else mapOf("a1" to (if (isLoco) 0.80f else 0.48f))
                }
            }
            val sc = CartoonScene(
                id = "p2_$i", sceneNumber = i + 1, title = scenarioKind,
                locationId = loc, moodId = mood,
                primaryAction = act, cameraAngle = if (isGroup) "wide" else "medium",
                cameraMovement = if (act in CharacterMotionAndPropRenderer.locomotionActions) "follow" else "dolly_in",
                castIds = if (isGroup) listOf("a1", "a2") else listOf("a1"),
                primarySpeakerId = "a1",
                charPoses = if (isGroup) mapOf("a1" to act, "a2" to act) else mapOf("a1" to act),
                charStartX = sX, charEndX = eX,
                durationOverrideSec = 4.0f,
                dialogues = listOf(DialogueLine(id = "pd_$i", speakerId = "a1", text = "Test $scenarioKind", emotion = when (act) {
                    "cry" -> "crying"; "angry" -> "angry"; "duck" -> "scared"; "surprise" -> "surprise"; "laugh" -> "happy"; else -> "neutral"
                }, audioDurationSec = 2.5f))
            )
            val proj = CartoonProject(
                id = "proj_p2_$i", title = "P2 $scenarioKind",
                settings = ProjectSettings(visualStyle = style, captionOn = true),
                characters = if (isGroup) listOf(ch1, ch2) else listOf(ch1),
                scenes = listOf(sc)
            )
            try {
                CartoonCanvasRenderer.renderFrame(c1, w, h, proj, sc, 0.3f, 4.0f, true, tf)
                CartoonCanvasRenderer.renderFrame(c2, w, h, proj, sc, 2.0f, 4.0f, true, tf)
                CartoonCanvasRenderer.renderFrame(c3, w, h, proj, sc, 3.6f, 4.0f, true, tf)
                val d12 = diffFrames(bmp1, bmp2)
                val d23 = diffFrames(bmp2, bmp3)
                val edgeInset = if (style == "comic") 6 else 1
                val bDark = maxOf(
                    borderDarkFraction(bmp1, edgeInset),
                    borderDarkFraction(bmp2, edgeInset),
                    borderDarkFraction(bmp3, edgeInset)
                )
                var ok = true
                // Verify action is actually implemented (not silently falling through to static stand!)
                if (act == "close_door" && act !in CharacterMotionAndPropRenderer.allMotionActions) {
                    bugs += """{"phase":2,"id":"P2_${i + 1}","category":"MISSING_ACTION_IMPL","detail":"Action 'close_door' has NO animation implementation in CharacterMotionAndPropRenderer!"}"""
                    ok = false
                }
                if (d12 < 0.8 && d23 < 0.8) {
                    bugs += """{"phase":2,"id":"P2_${i + 1}","category":"FROZEN_ANIMATION","detail":"$scenarioKind ($style/$outfit) d12=${"%.2f".format(d12)} d23=${"%.2f".format(d23)}"}"""
                    ok = false
                }
                if (bDark > 0.30 && mood != "night" && loc !in setOf("underground", "portal")) {
                    bugs += """{"phase":2,"id":"P2_${i + 1}","category":"BLACK_BORDER","detail":"$scenarioKind ($style/$loc) borderDark=${"%.2f".format(bDark)}"}"""
                    ok = false
                }
                if (ok) phase2Pass++
                if (scenarioKind in highlightActions && filmRows.size < 10) {
                    val row = Bitmap.createBitmap(240 * 3, 135, Bitmap.Config.ARGB_8888)
                    val rc = Canvas(row)
                    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f }
                    val bgp = Paint().apply { color = Color.argb(180, 15, 15, 25) }
                    listOf(bmp1 to "0.3s", bmp2 to "2.0s", bmp3 to "3.6s").forEachIndexed { k, (b, ts) ->
                        val scb = Bitmap.createScaledBitmap(b, 240, 135, true)
                        rc.drawBitmap(scb, k * 240f, 0f, null)
                        scb.recycle()
                        rc.drawRect(RectF(k * 240f, 0f, k * 240f + 190f, 19f), bgp)
                        rc.drawText("$scenarioKind ($style) $ts", k * 240f + 5f, 14f, lp)
                    }
                    filmRows += row
                }
            } catch (e: Throwable) {
                bugs += """{"phase":2,"id":"P2_${i + 1}","category":"RENDER_CRASH","detail":"$scenarioKind: ${jsonEsc(e.message ?: e.javaClass.simpleName)}"}"""
            }
        }
        bmp1.recycle(); bmp2.recycle(); bmp3.recycle()

        if (filmRows.isNotEmpty()) {
            val grid = Bitmap.createBitmap(240 * 3, filmRows.size * 135, Bitmap.Config.ARGB_8888)
            val gc = Canvas(grid)
            filmRows.forEachIndexed { idx, r -> gc.drawBitmap(r, 0f, idx * 135f, null); r.recycle() }
            FileOutputStream(File(outRoot, "phase2_filmstrip.png")).use {
                grid.compress(Bitmap.CompressFormat.PNG, 90, it)
            }
            grid.recycle()
        }

        val json = """{"phase1Total":100,"phase1Pass":$phase1Pass,"phase2Total":100,"phase2Pass":$phase2Pass,"bugCount":${bugs.size},"bugs":[${bugs.joinToString(",\n")}]}"""
        File(outRoot, "phase1_2_report.json").writeText(json)
        println("DEEP_AUDIT_P1_P2: p1=$phase1Pass/100 p2=$phase2Pass/100 bugs=${bugs.size}")
    }
}
