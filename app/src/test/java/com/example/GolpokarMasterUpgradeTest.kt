package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProjectCodec
import com.example.domain.AiGenerationState
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.ReferenceAssets
import com.example.domain.ReferenceStyleProfile
import com.example.engine.AudioMixRenderer
import com.example.engine.CartoonCanvasRenderer
import com.example.ui.screens.AiModeScreen
import com.example.ui.theme.GolpokarTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
class GolpokarMasterUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun writeTestWav(file: File, sampleRate: Int = 16000, durationSec: Float = 0.6f, freqHz: Double = 440.0) {
        val sampleCount = (sampleRate * durationSec).toInt()
        val dataBytes = sampleCount * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16) // PCM chunk size
        bb.putShort(1) // PCM format
        bb.putShort(1) // mono
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * 2)
        bb.putShort(2) // block align
        bb.putShort(16) // bits per sample
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        for (i in 0 until sampleCount) {
            val s = sin(2.0 * PI * freqHz * i / sampleRate)
            bb.putShort((s * 24000).toInt().toShort())
        }
        file.writeBytes(bb.array())
    }

    @Test
    fun audioMixRenderer_mixesBgmAndSfxNonSilently() {
        val ch = Catalogs.readyCharacters.first().copy(id = "ch1")
        val proj = CartoonProject(
            name = "অডিও মিক্স টেস্ট",
            characters = listOf(ch),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    durationOverrideSec = 2.0f,
                    sfxId = "chime",
                    dialogues = listOf(DialogueLine(speakerId = "ch1", text = "হ্যালো বন্ধুরা"))
                )
            ),
            settings = ProjectSettings(bgmMood = "fun", bgmVolume = 0.5f, duckBgmOnSpeech = true)
        )

        val mix = AudioMixRenderer.mixProjectToPcm16(proj, sampleRate = 22050)
        assertTrue(mix.hasBgm)
        assertEquals(1, mix.sfxCount)
        assertEquals(0, mix.dialogueClipsMixed)
        assertTrue("Expected non-silent mixed PCM output", mix.samples.any { abs(it.toInt()) > 500 })
        assertTrue("Duration should match ~2.0s", mix.durationSec in 1.95f..2.05f)
    }

    @Test
    fun audioMixRenderer_decodesAndResamplesWavDialogueClip() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val wavFile = File(ctx.cacheDir, "test_voice_${System.nanoTime()}.wav")
        try {
            writeTestWav(wavFile, sampleRate = 16000, durationSec = 0.8f, freqHz = 523.25)
            val ch = Catalogs.readyCharacters.first().copy(id = "ch1")
            val proj = CartoonProject(
                name = "WAV মিক্স টেস্ট",
                characters = listOf(ch),
                scenes = listOf(
                    CartoonScene(
                        sceneNumber = 1,
                        durationOverrideSec = 1.5f,
                        dialogues = listOf(
                            DialogueLine(
                                speakerId = "ch1",
                                text = "পরীক্ষামূলক ভয়েস ক্লিপ",
                                audioPath = wavFile.absolutePath,
                                audioDurationSec = 0.8f,
                                trimStartSec = 0.1f,
                                trimEndSec = 0.6f,
                                volume = 1.5f
                            )
                        )
                    )
                ),
                settings = ProjectSettings(bgmMood = "none")
            )

            val mix = AudioMixRenderer.mixProjectToPcm16(proj, sampleRate = 22050)
            assertEquals(1, mix.dialogueClipsMixed)
            assertFalse(mix.hasBgm)
            assertEquals(0, mix.sfxCount)
            assertTrue("Expected real WAV signal inside mixed output", mix.samples.maxOf { abs(it.toInt()) } > 8000)
        } finally {
            wavFile.delete()
        }
    }

    @Test
    fun audioMixRenderer_handlesEmptyScenesSafely() {
        val emptyProj = CartoonProject(
            name = "খালি প্রজেক্ট",
            scenes = emptyList()
        )
        val mix = AudioMixRenderer.mixProjectToPcm16(emptyProj, sampleRate = 22050)
        assertTrue(mix.samples.isNotEmpty())
        assertEquals(0, mix.dialogueClipsMixed)
        assertEquals(0, mix.sfxCount)
        assertFalse(mix.hasBgm)
    }

    @Test
    fun projectCodec_roundTripsReferencesAndLightingAndNewCameraOptions() {
        val ch = Catalogs.readyCharacters.first().copy(id = "ch_hero")
        val original = CartoonProject(
            name = "মাস্টার রেফারেন্স",
            title = "সাইকেল অভিযান",
            characters = listOf(ch),
            scenes = listOf(
                CartoonScene(
                    sceneNumber = 1,
                    locationId = "vroad",
                    moodId = "morning",
                    lighting = "golden",
                    primaryAction = "ride",
                    cameraAngle = "front_track",
                    cameraMovement = "dolly_in",
                    castIds = listOf("ch_hero"),
                    dialogues = listOf(DialogueLine(speakerId = "ch_hero", text = "চলো এগিয়ে যাই!", emotion = "excited"))
                )
            ),
            references = ReferenceAssets(
                referenceVideoName = "chase_ref.mp4",
                styleImageName = "mood.png",
                customFontName = "my_bangla.ttf",
                styleProfile = ReferenceStyleProfile(
                    summary = "গতিশীল ট্র্যাকিং শট ও উজ্জ্বল আলো",
                    pacing = "fast",
                    lightingStyle = "golden",
                    movementEnergy = "energetic",
                    analyzedFromName = "chase_ref.mp4"
                )
            )
        )

        val json = ProjectCodec.toJson(original)
        val decoded = ProjectCodec.fromJson(json).getOrThrow()
        assertEquals("golden", decoded.scenes.first().lighting)
        assertEquals("ride", decoded.scenes.first().primaryAction)
        assertEquals("front_track", decoded.scenes.first().cameraAngle)
        assertEquals("dolly_in", decoded.scenes.first().cameraMovement)
        assertEquals("chase_ref.mp4", decoded.references.referenceVideoName)
        assertEquals("my_bangla.ttf", decoded.references.customFontName)
        assertEquals("energetic", decoded.references.styleProfile?.movementEnergy)
    }

    @Test
    fun canvasRenderer_rendersRideTrackingLightingAndAllEmotionsWithoutCrash() {
        val ch1 = Catalogs.readyCharacters[0].copy(id = "ch1")
        val ch2 = Catalogs.readyCharacters[1].copy(id = "ch2")
        val aspects = listOf("9:16" to (360 to 640), "16:9" to (640 to 360))

        aspects.forEach { (aspect, dims) ->
            val bmp = Bitmap.createBitmap(dims.first, dims.second, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            Catalogs.lightingOptions.forEachIndexed { idx, light ->
                val emotion = Catalogs.emotions[idx % Catalogs.emotions.size].id
                val camAngle = Catalogs.cameraAngles[idx % Catalogs.cameraAngles.size].id
                val camMove = Catalogs.cameraMovements[idx % Catalogs.cameraMovements.size].id
                val scene = CartoonScene(
                    sceneNumber = idx + 1,
                    locationId = if (idx % 2 == 0) "vroad" else "village",
                    moodId = if (light.id == "night_glow") "night" else "morning",
                    lighting = light.id,
                    castIds = listOf("ch1", "ch2"),
                    primarySpeakerId = "ch1",
                    primaryAction = if (idx % 3 == 0) "ride" else if (idx % 3 == 1) "react" else "duck",
                    cameraAngle = camAngle,
                    cameraMovement = camMove,
                    dialogues = listOf(DialogueLine(speakerId = "ch1", text = "পরীক্ষা চলছে!", emotion = emotion))
                )
                val proj = CartoonProject(
                    characters = listOf(ch1, ch2),
                    scenes = listOf(scene),
                    settings = ProjectSettings(aspectRatio = aspect)
                )
                CartoonCanvasRenderer.renderFrame(canvas, dims.first, dims.second, proj, scene, 0.8f, 3.0f)
            }
            bmp.recycle()
        }
    }

    @Test
    fun aiModeScreen_displaysReferenceInputPickersAndInvokesCallbacks() {
        var videoClicked = false
        var styleClicked = false
        var fontClicked = false

        composeRule.setContent {
            GolpokarTheme {
                AiModeScreen(
                    aiState = AiGenerationState.Idle,
                    onBack = {},
                    onGenerate = {},
                    onCancel = {},
                    onRetryReset = {},
                    referenceAssets = ReferenceAssets(referenceVideoName = "demo_ref.mp4"),
                    onPickReferenceVideo = { videoClicked = true },
                    onPickStyleImage = { styleClicked = true },
                    onPickCustomFont = { fontClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("ai_pick_ref_video_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("ai_pick_style_image_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("ai_pick_font_button").performScrollTo().assertIsDisplayed().performClick()

        assertTrue(videoClicked)
        assertTrue(styleClicked)
        assertTrue(fontClicked)
    }
}
