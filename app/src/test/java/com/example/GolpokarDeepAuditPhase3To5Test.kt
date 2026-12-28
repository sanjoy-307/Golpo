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
import com.example.engine.AudioWaveformEngine
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.StoryConsistencyAuditor
import com.example.engine.VoiceCommandParser
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * PHASE 3 (50 Voice & Audio Tests) + PHASE 4 (50 Visual/Camera/Environment Tests)
 * + PHASE 5 (30 Failure & Recovery Tests).
 * Logs every genuine bug found to deep_audit/phase3_5_report.json.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GolpokarDeepAuditPhase3To5Test {

    private val outRoot = File("deep_audit").let {
        if (File("app").isDirectory) it else File("../deep_audit")
    }.canonicalFile

    private fun jsonEsc(s: String) =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun loadFont(): Typeface? = listOf(
        File("app/src/main/res/font/noto_sans_bengali.ttf"),
        File("src/main/res/font/noto_sans_bengali.ttf"),
        File("/usr/share/fonts/truetype/noto/NotoSansBengali-Regular.ttf")
    ).firstOrNull { it.exists() }?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } }

    private fun writeWav(file: File, durSec: Float, freqHz: Double, amp: Double = 14000.0) {
        val sr = 16000
        val total = (sr * durSec).toInt().coerceAtLeast(1600)
        val data = ByteArray(total * 2)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val env = 0.25 + 0.75 * abs(sin(2 * PI * 3.5 * t))
            val s = sin(2 * PI * freqHz * t) * env * amp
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

    private fun uniqueColorsSampled(bmp: Bitmap): Int {
        val set = HashSet<Int>(512)
        for (y in 0 until bmp.height step 12) {
            for (x in 0 until bmp.width step 12) {
                val p = bmp.getPixel(x, y)
                set += ((Color.red(p) / 16) shl 8) or ((Color.green(p) / 16) shl 4) or (Color.blue(p) / 16)
            }
        }
        return set.size
    }

    private fun pcmRms(pcm: ShortArray): Double {
        if (pcm.isEmpty()) return 0.0
        var sum = 0.0
        for (s in pcm) { val f = s / 32768.0; sum += f * f }
        return sqrt(sum / pcm.size)
    }

    @Test
    fun runPhase3To5_130Scenarios() {
        outRoot.mkdirs()
        val tmpDir = File(outRoot, "tmp_audio").apply { mkdirs() }
        val tf = loadFont()
        val bugs = mutableListOf<String>()
        var p3Pass = 0; var p4Pass = 0; var p5Pass = 0

        // ---------------- PHASE 3: 50 Voice & Audio Scenarios ----------------
        val voiceCommands = listOf(
            "বৃষ্টি দাও", "রাত করো", "ক্যামেরা জুম ইন", "নতুন চরিত্র যোগ করো",
            "dorsha khulo", "bristi bondho koro", "scene 2 e jao", "rat koro",
            "add rain", "change mood to night", "zoom in camera", "play video",
            "বৃষ্টি দাও আর ক্যামেরা প্যান ডানে করো", "একটা নতুন মজার দৃশ্য যোগ করো",
            "speed baraw", "speed komaw", "slow motion koro", "caption chalu koro"
        )
        val wav1 = File(tmpDir, "v1.wav").also { writeWav(it, 2.0f, 180.0) }
        val wav2 = File(tmpDir, "v2.wav").also { writeWav(it, 2.0f, 320.0) }
        val wavQuiet = File(tmpDir, "vq.wav").also { writeWav(it, 1.5f, 220.0, 2000.0) }
        val wavLoud = File(tmpDir, "vl.wav").also { writeWav(it, 1.5f, 240.0, 26000.0) }
        val ageVoiceProfiles = listOf(
            Triple("child", 1.38f, 1.10f), Triple("teen", 1.16f, 1.05f),
            Triple("young", 1.00f, 1.00f), Triple("middle", 0.90f, 0.95f),
            Triple("elder", 0.78f, 0.82f), Triple("male", 0.88f, 0.98f),
            Triple("female", 1.24f, 1.02f)
        )
        val bgmMoods = listOf("calm", "fun", "thrill", "sad", "folk", "happy")
        val ambients = listOf("birds", "rain", "wind", "river", "city", "forest", "crowd", "night")

        for (i in 0 until 50) {
            try {
                var ok = true
                when {
                    i < 18 -> {
                        val cmd = voiceCommands[i]
                        val res = VoiceCommandParser.parse(cmd)
                        if (res.isFailure) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"VOICE_CMD_PARSE","detail":"Failed to parse valid command '${jsonEsc(cmd)}': ${jsonEsc(res.exceptionOrNull()?.message.orEmpty())}"}"""
                            ok = false
                        }
                    }
                    i < 25 -> {
                        val (vt, pitch, spd) = ageVoiceProfiles[i - 18]
                        val inPcm = FloatArray(16000) { k -> sin(2.0 * PI * 220.0 * k / 16000.0).toFloat() * 0.5f }
                        val shifted = AudioMixRenderer.applyPitchShiftPcm(inPcm, pitch, 16000)
                        if (shifted.isEmpty() || shifted.any { it.isNaN() || it.isInfinite() }) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"PITCH_SHIFT_NAN","detail":"Pitch shift broken for $vt pitch=$pitch spd=$spd"}"""
                            ok = false
                        }
                    }
                    i < 31 -> {
                        val bm = bgmMoods[i - 25]
                        val chunk = AudioMixRenderer.generateMoodBgmChunk(bm, 16000, 16000, 0.24f, 0L)
                        val rms = sqrt(chunk.map { it.toDouble() * it.toDouble() }.average())
                        if (rms < 0.005) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"SILENT_BGM","detail":"BGM mood '$bm' silent rms=$rms"}"""
                            ok = false
                        }
                    }
                    i < 39 -> {
                        val amb = ambients[i - 31]
                        val samples = AudioMixRenderer.generateAmbientFloatSamples(amb, 16000, 16000)
                        val rms = sqrt(samples.map { it * it }.average())
                        if (rms < 0.002 || samples.any { it.isNaN() }) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"SILENT_AMBIENT","detail":"Ambient '$amb' bad rms=$rms"}"""
                            ok = false
                        }
                    }
                    else -> {
                        // Full real PCM mix + ducking + clipping + lip-sync envelope + subtitle window check!
                        val idx = i - 39
                        val d1 = DialogueLine(
                            id = "ld1", speakerId = "c1", text = "হ্যালো বন্ধু, কেমন আছো?",
                            audioPath = if (idx % 2 == 0) wav1.absolutePath else wavLoud.absolutePath,
                            audioDurationSec = 2.0f, speed = if (idx == 1) 1.35f else if (idx == 2) 0.78f else 1.0f
                        )
                        val d2 = DialogueLine(
                            id = "ld2", speakerId = "c2", text = "আমি ভালো আছি!",
                            audioPath = if (idx % 3 == 0) wav2.absolutePath else wavQuiet.absolutePath,
                            audioDurationSec = 1.5f
                        )
                        val sc = CartoonScene(
                            id = "aud_s", sceneNumber = 1, title = "Audio $idx",
                            locationId = "village", moodId = if (idx == 3) "rain" else "morning",
                            bgmMood = bgmMoods[idx % bgmMoods.size],
                            ambientSound = ambients[idx % ambients.size],
                            sfxId = if (idx % 2 == 0) "pop" else "none",
                            durationOverrideSec = 6.5f,
                            castIds = listOf("c1", "c2"), primarySpeakerId = "c1",
                            dialogues = listOf(d1, d2)
                        )
                        val proj = CartoonProject(
                            id = "pa_$idx", title = "AudioMix $idx",
                            characters = listOf(
                                CharacterProfile(id = "c1", name = "A", voiceType = "male"),
                                CharacterProfile(id = "c2", name = "B", voiceType = "female")
                            ),
                            scenes = listOf(sc)
                        )
                        val mixRes = AudioMixRenderer.mixProjectToPcm16(proj, 16000)
                        val mixed = mixRes.samples
                        val rms = pcmRms(mixed)
                        val clipped = mixed.count { it == Short.MAX_VALUE || it == Short.MIN_VALUE }
                        val clipRatio = clipped.toDouble() / mixed.size.coerceAtLeast(1)
                        val windows = sc.computeDialogueWindows(sc.effectiveDurationSec(proj.settings.secondsPerChar))
                        val env = AudioWaveformEngine.getOrExtractEnvelope(d1.audioPath)
                        val mouth = AudioWaveformEngine.resolveMouthOpennessForScene(sc, 0.7f, 6.5f)
                        if (mixed.isEmpty() || rms < 0.01) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"MIX_SILENT","detail":"Mixed PCM silent rms=$rms idx=$idx"}"""
                            ok = false
                        }
                        if (clipRatio > 0.01) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"AUDIO_CLIPPING","detail":"Clipped ratio=${"%.3f".format(clipRatio)} idx=$idx"}"""
                            ok = false
                        }
                        if (windows.size == 2 && windows[1].startSec < windows[0].speechEndSec - 0.05f) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"DIALOGUE_OVERLAP","detail":"w0.end=${windows[0].speechEndSec} > w1.start=${windows[1].startSec}"}"""
                            ok = false
                        }
                        if (env == null || env.isEmpty() || mouth < 0f) {
                            bugs += """{"phase":3,"id":"P3_${i + 1}","category":"LIPSYNC_ENV","detail":"Invalid lip-sync envelope or mouth=$mouth"}"""
                            ok = false
                        }
                    }
                }
                if (ok) p3Pass++
            } catch (e: Throwable) {
                bugs += """{"phase":3,"id":"P3_${i + 1}","category":"AUDIO_CRASH","detail":"${jsonEsc(e.message ?: e.javaClass.simpleName)}"}"""
            }
        }

        // ---------------- PHASE 4: 50 Visual / Camera / Environment Stress Scenarios ----------------
        val camAngles = listOf("closeup", "extreme_closeup", "wide", "establishing", "medium", "low_angle", "high_angle", "side_track", "front_track", "aerial")
        val camMoves = listOf("pan_left", "pan_right", "zoom_in", "zoom_out", "dolly_in", "dolly_out", "tracking", "follow", "orbit", "tilt_up", "tilt_down")
        val worlds = listOf(
            "underground", "bandarban", "river", "city", "village", "school",
            "hospital", "lab", "station", "fantasy", "historical", "futuristic",
            "desert", "classroom", "room", "office", "portal", "rooftop", "observatory", "space"
        )
        val allMoods = listOf("morning", "noon", "evening", "night", "dawn", "sunset", "rain", "snow", "fog")
        val w = 480; val h = 270
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val sampleTiles = mutableListOf<Bitmap>()

        for (i in 0 until 50) {
            val angle = camAngles[i % camAngles.size]
            val move = camMoves[(i * 3) % camMoves.size]
            val loc = worlds[(i * 2 + i / 20) % worlds.size]
            val mood = allMoods[(i * 4) % allMoods.size]
            val style = listOf("cartoon2d", "3d", "anime", "storybook", "comic")[i % 5]
            val isGroup = i % 4 == 0
            val chs = if (isGroup) listOf(
                CharacterProfile(id = "c1", name = "A", shirtColorHex = "#E53935"),
                CharacterProfile(id = "c2", name = "B", shirtColorHex = "#1E88E5"),
                CharacterProfile(id = "c3", name = "C", shirtColorHex = "#43A047"),
                CharacterProfile(id = "c4", name = "D", shirtColorHex = "#FB8C00")
            ) else listOf(
                CharacterProfile(id = "c1", name = "A", shirtColorHex = "#1E88E5"),
                CharacterProfile(id = "c2", name = "B", shirtColorHex = "#E91E63")
            )
            val sc = CartoonScene(
                id = "p4_$i", sceneNumber = i + 1, title = "$loc/$mood",
                locationId = loc, moodId = mood,
                cameraAngle = angle, cameraMovement = move,
                primaryAction = if (i % 3 == 0) "walk" else "talk",
                castIds = chs.map { it.id }, primarySpeakerId = "c1",
                durationOverrideSec = 4.0f,
                dialogues = listOf(DialogueLine(id = "p4d_$i", speakerId = "c1", text = "Scene $loc $mood", audioDurationSec = 2.0f))
            )
            val proj = CartoonProject(
                id = "p4p_$i", title = "V$i",
                settings = ProjectSettings(visualStyle = style, captionOn = true),
                characters = chs, scenes = listOf(sc)
            )
            try {
                CartoonCanvasRenderer.renderFrame(canvas, w, h, proj, sc, 2.0f, 4.0f, true, tf)
                val colors = uniqueColorsSampled(bmp)
                val edgeInset = if (style == "comic") 6 else 1
                val bDark = borderDarkFraction(bmp, edgeInset)
                var ok = true
                if (colors < 8) {
                    bugs += """{"phase":4,"id":"P4_${i + 1}","category":"LOW_DETAIL_RENDER","detail":"$loc/$mood/$style/$angle/$move uniqueColors=$colors"}"""
                    ok = false
                }
                val isDarkWorld = mood == "night" || loc in setOf("underground", "portal", "space", "observatory", "futuristic")
                if (bDark > 0.35 && !isDarkWorld) {
                    bugs += """{"phase":4,"id":"P4_${i + 1}","category":"BLACK_BORDER","detail":"$loc/$mood/$angle/$move borderDark=${"%.2f".format(bDark)}"}"""
                    ok = false
                }
                if (ok) p4Pass++
                if (sampleTiles.size < 16 && (i % 3 == 0)) {
                    val t = Bitmap.createScaledBitmap(bmp, 240, 135, true)
                    val tc = Canvas(t)
                    tc.drawRect(RectF(0f, 0f, 240f, 18f), Paint().apply { color = Color.argb(180, 10, 10, 20) })
                    tc.drawText("$loc/$mood $angle/$move", 4f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11f })
                    sampleTiles += t
                }
            } catch (e: Throwable) {
                bugs += """{"phase":4,"id":"P4_${i + 1}","category":"RENDER_CRASH","detail":"$loc/$mood: ${jsonEsc(e.message ?: e.javaClass.simpleName)}"}"""
            }
        }
        bmp.recycle()

        if (sampleTiles.isNotEmpty()) {
            val cols = 4; val rows = (sampleTiles.size + cols - 1) / cols
            val grid = Bitmap.createBitmap(cols * 240, rows * 135, Bitmap.Config.ARGB_8888)
            val gc = Canvas(grid)
            sampleTiles.forEachIndexed { idx, t ->
                gc.drawBitmap(t, (idx % cols) * 240f, (idx / cols) * 135f, null)
                t.recycle()
            }
            FileOutputStream(File(outRoot, "phase4_stress_grid.png")).use {
                grid.compress(Bitmap.CompressFormat.PNG, 90, it)
            }
            grid.recycle()
        }

        // ---------------- PHASE 5: 30 Failure & Recovery Scenarios ----------------
        val badBmpCanvas = Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
        val corruptWav = File(tmpDir, "corrupt.wav").also { it.writeText("NOT_A_WAV_FILE") }
        val emptyWav = File(tmpDir, "empty.wav").also { it.writeBytes(ByteArray(0)) }
        val testsP5 = listOf<Pair<String, () -> Boolean>>(
            "empty_command" to { VoiceCommandParser.parse("").isFailure },
            "whitespace_command" to { VoiceCommandParser.parse("   \n\t ").isFailure },
            "incomplete_command" to { VoiceCommandParser.parse("বদল").let { true } }, // must never crash
            "nonsense_command" to { VoiceCommandParser.parse("xyzzy12345!!!@@@").isFailure },
            "repeated_commands_10x" to { (1..10).all { VoiceCommandParser.parse("বৃষ্টি দাও").isSuccess } },
            "rapid_mixed_commands" to { listOf("বৃষ্টি দাও", "রাত করো", "জুম ইন", "morning").all { VoiceCommandParser.parse(it).isSuccess } },
            "corrupted_json_project" to { ProjectCodec.fromJson("{broken json!!!").isFailure },
            "empty_json_project" to { ProjectCodec.fromJson("").isFailure },
            "wrong_type_json_project" to { ProjectCodec.fromJson("{\"scenes\":\"not_a_list\"}").isFailure },
            "missing_custom_bg_path" to {
                val p = CartoonProject(id = "f1", title = "F1", scenes = listOf(CartoonScene(id = "s", customBgImagePath = "/no/such/file.png")))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], 0.5f, 3f, true, tf); true
            },
            "missing_custom_font_path" to {
                val p = CartoonProject(id = "f2", title = "F2", scenes = listOf(CartoonScene(id = "s")))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], 0.5f, 3f, true, tf); true
            },
            "missing_character_voice" to {
                val p = CartoonProject(id = "f3", title = "F3", characters = listOf(CharacterProfile(id = "c", name = "A", voiceId = "", voiceType = "")), scenes = listOf(CartoonScene(id = "s", castIds = listOf("c"))))
                val d = AiStoryDirector.directAndRepair(p).project
                d.characters[0].voiceId.isNotBlank()
            },
            "orphan_speaker_repair" to {
                val p = CartoonProject(id = "f4", title = "F4", characters = listOf(CharacterProfile(id = "real", name = "Real")), scenes = listOf(CartoonScene(id = "s", dialogues = listOf(DialogueLine(id = "d", speakerId = "ghost_id", text = "Hi")))))
                val d = AiStoryDirector.directAndRepair(p).project
                d.scenes[0].dialogues[0].speakerId == "real"
            },
            "zero_canvas_render" to {
                val p = CartoonProject(id = "f5", title = "F5", scenes = listOf(CartoonScene(id = "s")))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 0, 0, p, p.scenes[0], 0f, 3f, true, tf); true
            },
            "negative_duration_scene" to {
                val p = CartoonProject(id = "f6", title = "F6", scenes = listOf(CartoonScene(id = "s", durationOverrideSec = -5f)))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], -1f, -5f, true, tf); true
            },
            "invalid_hex_colors" to {
                val p = CartoonProject(id = "f7", title = "F7", characters = listOf(CharacterProfile(id = "c", skinColorHex = "NOT_HEX", shirtColorHex = "ZZZ", hairColorHex = "#12")), scenes = listOf(CartoonScene(id = "s", castIds = listOf("c"))))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], 0.5f, 3f, true, tf); true
            },
            "corrupt_wav_audio_mix" to {
                val p = CartoonProject(id = "f8", title = "F8", scenes = listOf(CartoonScene(id = "s", dialogues = listOf(DialogueLine(id = "d", speakerId = "c", text = "Hi", audioPath = corruptWav.absolutePath, audioDurationSec = 1f)))))
                AudioMixRenderer.mixProjectToPcm16(p, 16000).samples.isNotEmpty()
            },
            "empty_wav_audio_mix" to {
                val p = CartoonProject(id = "f9", title = "F9", scenes = listOf(CartoonScene(id = "s", dialogues = listOf(DialogueLine(id = "d", speakerId = "c", text = "Hi", audioPath = emptyWav.absolutePath, audioDurationSec = 1f)))))
                AudioMixRenderer.mixProjectToPcm16(p, 16000).samples.isNotEmpty()
            },
            "missing_wav_audio_path" to {
                val p = CartoonProject(id = "f10", title = "F10", scenes = listOf(CartoonScene(id = "s", dialogues = listOf(DialogueLine(id = "d", speakerId = "c", text = "Hi", audioPath = "/tmp/does_not_exist_12345.wav", audioDurationSec = 1f)))))
                AudioMixRenderer.mixProjectToPcm16(p, 16000).samples.isNotEmpty()
            },
            "corrupt_wav_envelope" to {
                AudioWaveformEngine.getOrExtractEnvelope(corruptWav.absolutePath) == null
            },
            "empty_project_scenes" to {
                val p = CartoonProject(id = "f11", title = "Empty", scenes = emptyList())
                AiStoryDirector.directAndRepair(p).project.scenes.isEmpty()
            },
            "long_story_30_scenes" to {
                val scs = (1..30).map { CartoonScene(id = "ls$it", sceneNumber = it, title = "S$it", locationId = "village", durationOverrideSec = 3f, dialogues = listOf(DialogueLine(id = "ld$it", speakerId = "c1", text = "Line $it", audioDurationSec = 1.5f))) }
                val p = CartoonProject(id = "f12", title = "Long", characters = listOf(CharacterProfile(id = "c1", name = "A")), scenes = scs)
                AiStoryDirector.directAndRepair(p).project.scenes.size == 30
            },
            "codec_roundtrip_history_reload" to {
                val p = CartoonProject(id = "f13", title = "History", characters = listOf(CharacterProfile(id = "c1", name = "রাফি")), scenes = listOf(CartoonScene(id = "s1", locationId = "school", primaryAction = "write", castIds = listOf("c1"))))
                val json = ProjectCodec.toJson(p)
                val back = ProjectCodec.fromJson(json).getOrNull()
                back != null && back.id == "f13" && back.scenes[0].primaryAction == "write"
            },
            "episode_continuation_lock" to {
                val p1 = CartoonProject(id = "ep1", title = "Ep1", characters = listOf(CharacterProfile(id = "hero", name = "রাফি", voiceId = "v_hero", shirtColorHex = "#112233")))
                val p2 = CartoonProject(id = "ep2", title = "Ep2", characters = listOf(CharacterProfile(id = "wrong_id", name = "রাফি", voiceId = "wrong_v", shirtColorHex = "#FF0000")))
                val locked = AiStoryDirector.directAndRepair(p2, previousEpisode = p1).project
                locked.characters[0].shirtColorHex == "#112233" && locked.characters[0].voiceId == "v_hero"
            },
            "auditor_flags_indoor_rain" to {
                val p = CartoonProject(id = "f14", title = "IndoorRain", scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, locationId = "hospital", moodId = "rain")))
                StoryConsistencyAuditor.audit(p).isBlocked
            },
            "auditor_flags_cry_vs_dance" to {
                val p = CartoonProject(id = "f15", title = "Contra", characters = listOf(CharacterProfile(id = "c1", name = "A")), scenes = listOf(CartoonScene(id = "s1", sceneNumber = 1, locationId = "room", primaryAction = "dance", castIds = listOf("c1"), dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = "সে ভয়ে কেঁদে ফেলল", emotion = "crying")))))
                StoryConsistencyAuditor.audit(p).isBlocked
            },
            "idempotent_regeneration_twice" to {
                val p = CartoonProject(id = "f16", title = "Regen", characters = listOf(CharacterProfile(id = "c1", name = "A")), scenes = listOf(CartoonScene(id = "s1", locationId = "vroad", primaryAction = "stand", dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = "ছেলেটি হাঁটতে লাগল")))))
                val d1 = AiStoryDirector.directAndRepair(p).project
                val d2 = AiStoryDirector.directAndRepair(d1).project
                d1.scenes[0].primaryAction == d2.scenes[0].primaryAction && d1.characters[0].voiceId == d2.characters[0].voiceId
            },
            "extreme_long_dialogue_wrapping" to {
                val longTxt = "এই একটি অনেক দীর্ঘ বাংলা বাক্য যা সাবটাইটেল র‍্যাপিং ও বাউন্ডারি চেকের জন্য তৈরি করা হয়েছে ".repeat(8)
                val p = CartoonProject(id = "f17", title = "Wrap", characters = listOf(CharacterProfile(id = "c1", name = "A")), scenes = listOf(CartoonScene(id = "s1", castIds = listOf("c1"), dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = longTxt)))))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], 1f, 5f, true, tf); true
            },
            "empty_dialogue_text_caption" to {
                val p = CartoonProject(id = "f18", title = "NoText", characters = listOf(CharacterProfile(id = "c1", name = "A")), scenes = listOf(CartoonScene(id = "s1", castIds = listOf("c1"), dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = "   ")))))
                CartoonCanvasRenderer.renderFrame(badBmpCanvas, 10, 10, p, p.scenes[0], 1f, 3f, true, tf); true
            },
            "duplicate_character_ids_safety" to {
                val p = CartoonProject(id = "f19", title = "Dup", characters = listOf(CharacterProfile(id = "dup", name = "A"), CharacterProfile(id = "dup", name = "B")), scenes = listOf(CartoonScene(id = "s1", castIds = listOf("dup", "dup"))))
                AiStoryDirector.directAndRepair(p).project.characters.isNotEmpty()
            }
        )

        testsP5.forEachIndexed { idx, (label, block) ->
            try {
                val passed = block()
                if (passed) p5Pass++ else {
                    bugs += """{"phase":5,"id":"P5_${idx + 1}","category":"RECOVERY_FAIL","detail":"$label returned false"}"""
                }
            } catch (e: Throwable) {
                bugs += """{"phase":5,"id":"P5_${idx + 1}","category":"RECOVERY_CRASH","detail":"$label threw: ${jsonEsc(e.message ?: e.javaClass.simpleName)}"}"""
            }
        }

        tmpDir.deleteRecursively()
        val json = """{"phase3Total":50,"phase3Pass":$p3Pass,"phase4Total":50,"phase4Pass":$p4Pass,"phase5Total":${testsP5.size},"phase5Pass":$p5Pass,"bugCount":${bugs.size},"bugs":[${bugs.joinToString(",\n")}]}"""
        File(outRoot, "phase3_5_report.json").writeText(json)
        println("DEEP_AUDIT_P3_P5: p3=$p3Pass/50 p4=$p4Pass/50 p5=$p5Pass/${testsP5.size} bugs=${bugs.size}")
    }
}
