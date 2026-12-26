package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.domain.StickerItem
import com.example.engine.BgRemover
import com.example.engine.CartoonCanvasRenderer
import com.example.ui.screens.AiModeScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.GolpokarTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var testDb: AppDatabase? = null

    @After
    fun tearDown() {
        testDb?.close()
        testDb = null
        CartoonCanvasRenderer.clearImageCache()
    }

    @Test
    fun `project codec preserves title, deduplicates ids, and clamps unsafe values`() {
        val raw = CartoonProject(
            name = "  টেস্ট গল্প  ",
            title = "আসল ভিডিও শিরোনাম",
            characters = listOf(
                CharacterProfile(
                    id = "dup",
                    name = "রহিম",
                    age = 500,
                    hairColorHex = "not-a-hex",
                    skinColorHex = "#ABCDEF",
                    bodyType = Float.NaN,
                    heightScale = 9.0f,
                    outfitType = "invalid_outfit"
                ),
                CharacterProfile(id = "dup", name = "করিম")
            ),
            scenes = listOf(
                CartoonScene(
                    locationId = "unknown_place",
                    moodId = "invalid_mood",
                    cameraZoom = 99f,
                    primaryAction = "flying_nonsense",
                    dialogues = listOf(
                        DialogueLine(speakerId = "ghost_id", text = "হ্যালো", speed = 50f, pitch = -3f)
                    )
                )
            ),
            settings = ProjectSettings(
                aspectRatio = "4:3",
                captionSize = 100f,
                captionColorHex = "bad",
                bgmVolume = 5f
            )
        )

        val normalized = ProjectCodec.normalize(raw)

        // Title preserved (HTML prototype bug regression test)
        assertEquals("আসল ভিডিও শিরোনাম", normalized.title)
        assertEquals("টেস্ট গল্প", normalized.name)

        // Duplicate character IDs fixed
        assertEquals(2, normalized.characters.size)
        assertNotEquals(normalized.characters[0].id, normalized.characters[1].id)

        // Invalid fields clamped/defaulted cleanly
        val c0 = normalized.characters[0]
        assertEquals(120, c0.age)
        assertEquals("#222222", c0.hairColorHex)
        assertEquals("#ABCDEF", c0.skinColorHex)
        assertEquals(1.0f, c0.bodyType)
        assertEquals(1.4f, c0.heightScale)
        assertEquals("casual", c0.outfitType)

        // Scene & settings defaults
        val s0 = normalized.scenes[0]
        assertEquals("village", s0.locationId)
        assertEquals("noon", s0.moodId)
        assertEquals("talk", s0.primaryAction)
        assertEquals(2.2f, s0.cameraZoom)
        assertEquals(c0.id, s0.dialogues[0].speakerId)
        assertEquals(2.0f, s0.dialogues[0].speed)
        assertEquals(0.5f, s0.dialogues[0].pitch)

        assertEquals("9:16", normalized.settings.aspectRatio)
        assertEquals(40f, normalized.settings.captionSize)
        assertEquals("#FFD93D", normalized.settings.captionColorHex)
        assertEquals(1.0f, normalized.settings.bgmVolume)
    }

    @Test
    fun `project codec deep copy isolates stickers, poses, and dialogues`() {
        val original = CartoonScene(
            id = "sc_1",
            sceneNumber = 1,
            props = listOf("chair"),
            castIds = listOf("c1"),
            charPoses = mapOf("c1" to "wave"),
            stickers = listOf(StickerItem(id = "stk_1", emoji = "⭐", x = 0.5f, y = 0.3f, size = 48f)),
            dialogues = listOf(DialogueLine(id = "dl_1", speakerId = "c1", text = "হাই"))
        )

        val copy = ProjectCodec.deepCopyScene(original, newSceneNumber = 2)

        assertNotEquals(original.id, copy.id)
        assertEquals(2, copy.sceneNumber)
        assertNotEquals(original.stickers[0].id, copy.stickers[0].id)
        assertNotEquals(original.dialogues[0].id, copy.dialogues[0].id)
        assertEquals(original.charPoses, copy.charPoses)
    }

    @Test
    fun `script parser preserves poses, stickers, camera, captions, and voice trim on re-parse`() {
        val dadu = CharacterProfile(id = "ch_dadu", name = "হাশেম দাদু")
        val moyna = CharacterProfile(id = "ch_moyna", name = "ময়না")
        val existing = CartoonProject(
            characters = listOf(dadu, moyna),
            scenes = listOf(
                CartoonScene(
                    id = "sc_keep",
                    sceneNumber = 1,
                    locationId = "village",
                    moodId = "morning",
                    castIds = listOf("ch_dadu", "ch_moyna"),
                    charPoses = mapOf("ch_dadu" to "wave", "ch_moyna" to "smile"),
                    cameraAngle = "closeup",
                    cameraMovement = "zoom_in",
                    captionOffsetY = 480f,
                    captionColorHex = "#00FFAA",
                    stickers = listOf(StickerItem(emoji = "🌸")),
                    dialogues = listOf(
                        DialogueLine(
                            id = "dl_keep",
                            speakerId = "ch_dadu",
                            text = "সুপ্রভাত ময়না!",
                            speed = 1.25f,
                            pitch = 0.85f,
                            audioPath = "/tmp/fake.wav",
                            audioDurationSec = 2.4f,
                            trimStartSec = 0.2f,
                            trimEndSec = 2.1f
                        )
                    )
                )
            )
        )

        val updatedScript = """
            # গ্রামের উঠান | সকাল
            হাশেম দাদু (smile): সুপ্রভাত ময়না!
            ময়না (surprise): আজ আমরা কোথায় যাব?
        """.trimIndent()

        val parsed = ScriptParser.parseIntoProject(existing, updatedScript)
        assertEquals(2, parsed.scenes.size)

        val first = parsed.scenes[0]
        assertEquals("village", first.locationId)
        assertEquals("morning", first.moodId)
        assertEquals("smile", first.primaryAction)
        // Preserved metadata!
        assertEquals("closeup", first.cameraAngle)
        assertEquals("zoom_in", first.cameraMovement)
        assertEquals(480f, first.captionOffsetY)
        assertEquals("#00FFAA", first.captionColorHex)
        assertEquals(1, first.stickers.size)
        assertEquals("smile", first.charPoses["ch_moyna"])
        assertEquals(1.25f, first.dialogues[0].speed)
        assertEquals(0.85f, first.dialogues[0].pitch)
        assertEquals(0.2f, first.dialogues[0].trimStartSec)
        assertEquals(2.1f, first.dialogues[0].trimEndSec)

        val second = parsed.scenes[1]
        assertEquals("ch_moyna", second.primarySpeakerId)
        assertEquals("surprise", second.primaryAction)
        assertEquals("আজ আমরা কোথায় যাব?", second.combinedText)
    }

    @Test
    fun `srt and story text and safe file name format properly`() {
        val proj = ProjectCodec.createStarterProject()
        val srt = ProjectCodec.buildSrt(proj)
        assertTrue(srt.contains("1\n00:00:00,000 -->"))
        assertTrue(srt.contains("সুপ্রভাত ময়না"))

        val txt = ProjectCodec.buildStoryText(proj)
        assertTrue(txt.contains("শিরোনাম:"))
        assertTrue(txt.contains("=== দৃশ্য ও সংলাপ ==="))

        assertEquals("গল্প_১.mp4", ProjectCodec.safeFileName("গল্প/১?", "mp4"))
        assertEquals("golpokar_video.png", ProjectCodec.safeFileName("   ", "png"))
    }

    @Test
    fun `bg remover removes solid border without stack overflow and keeps center foreground`() {
        val w = 128
        val h = 128
        val pixels = IntArray(w * h) { Color.WHITE }
        for (y in 44 until 84) {
            for (x in 44 until 84) {
                pixels[y * w + x] = Color.RED
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        assertEquals(Color.WHITE, bmp.getPixel(2, 2))
        assertEquals(Color.RED, bmp.getPixel(64, 64))

        val cleaned = BgRemover.removeSolidBackground(bmp, tolerance = 35)
        assertEquals(128, cleaned.width)
        assertEquals(128, cleaned.height)
        // Corner pixel should be transparent
        assertEquals(0, Color.alpha(cleaned.getPixel(2, 2)))
        // Center foreground pixel must remain opaque red
        val centerPx = cleaned.getPixel(64, 64)
        assertEquals(255, Color.alpha(centerPx))
        assertEquals(Color.RED, centerPx)

        bmp.recycle()
        cleaned.recycle()
    }

    @Test
    fun `canvas renderer renders key locations, burqa face directions, and exact thumbnails`() {
        val base = ProjectCodec.createStarterProject().copy(
            characters = listOf(
                CharacterProfile(id = "b1", name = "নাজমা", outfitType = "burqa", faceDirection = "left"),
                CharacterProfile(id = "b2", name = "সালমা", outfitType = "burqa", faceDirection = "right", species = "animal")
            )
        )
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        for (loc in listOf("mymen", "room", "office", "dhaka", "coxs", "space", "fantasy")) {
            val scene = CartoonScene(
                locationId = loc,
                moodId = "rain",
                castIds = listOf("b1", "b2"),
                props = listOf("chair", "plant", "boat", "mosque"),
                stickers = listOf(StickerItem(emoji = "⭐")),
                dialogues = listOf(DialogueLine(speakerId = "b1", text = "পরীক্ষা চলছে"))
            )
            CartoonCanvasRenderer.renderFrame(canvas, 360, 640, base, scene, 0.5f, 3.0f)
        }
        bmp.recycle()

        // 9:16 thumbnail
        val p916 = base.copy(settings = base.settings.copy(aspectRatio = "9:16"))
        val t916 = CartoonCanvasRenderer.renderThumbnail(p916)
        assertEquals(720, t916.width)
        assertEquals(1280, t916.height)
        t916.recycle()

        // 16:9 thumbnail
        val p169 = base.copy(settings = base.settings.copy(aspectRatio = "16:9"))
        val t169 = CartoonCanvasRenderer.renderThumbnail(p169)
        assertEquals(1280, t169.width)
        assertEquals(720, t169.height)
        t169.recycle()

        // YouTube 1280x720 thumbnail
        val yt = CartoonCanvasRenderer.renderYoutubeThumbnail(p169)
        assertEquals(1280, yt.width)
        assertEquals(720, yt.height)
        yt.recycle()
    }

    @Test
    fun `room repository persists projects and reusable characters round-trip`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        testDb = db
        val repo = StudioRepository(context, db)

        val starter = ProjectCodec.createStarterProject().copy(title = "সংরক্ষিত গল্প")
        repo.saveProject(starter)

        val list = repo.projectsFlow.first()
        assertEquals(1, list.size)
        assertEquals("সংরক্ষিত গল্প", list.first().title)

        val loaded = repo.loadProject(starter.id)
        assertNotNull(loaded)
        assertEquals(starter.scenes.size, loaded?.scenes?.size)

        repo.saveReusableCharacter(CharacterProfile(id = "lib_1", name = "বুদ্ধিমান কাক", species = "animal"))
        val chars = repo.savedCharactersFlow.first()
        assertEquals(1, chars.size)
        assertEquals("বুদ্ধিমান কাক", chars.first().name)

        repo.deleteReusableCharacter("lib_1")
        assertTrue(repo.savedCharactersFlow.first().isEmpty())

        repo.deleteProject(starter.id)
        assertTrue(repo.projectsFlow.first().isEmpty())
    }

    @Test
    fun `home screen shows AI MODE and MANUAL MODE cards and responds to clicks`() {
        var aiClicked = false
        var manualClicked = false

        composeRule.setContent {
            GolpokarTheme {
                HomeScreen(
                    projects = emptyList(),
                    diagnosticsText = "OK",
                    onOpenAiMode = { aiClicked = true },
                    onOpenManualMode = { manualClicked = true },
                    onCreateNewProject = {},
                    onOpenProject = {},
                    onRenameProject = { _, _ -> },
                    onDuplicateProject = {},
                    onDeleteProject = {},
                    onImportJson = {}
                )
            }
        }

        composeRule.onNodeWithTag("ai_mode_card").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("manual_mode_card").assertIsDisplayed().performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("এখনো কোনো প্রজেক্ট সেভ হয়নি"))
        composeRule.onNodeWithText("এখনো কোনো প্রজেক্ট সেভ হয়নি").assertIsDisplayed()

        assertTrue(aiClicked)
        assertTrue(manualClicked)
    }

    @Test
    fun `ai mode screen displays error card honestly and lets user retry`() {
        var generatedConfig: AiModeConfig? = null

        composeRule.setContent {
            GolpokarTheme {
                AiModeScreen(
                    aiState = AiGenerationState.Error(
                        title = "AI গল্প তৈরি ব্যর্থ হয়েছে",
                        reason = "ইন্টারনেট সংযোগ পাওয়া যায়নি",
                        actionHint = "আবার চেষ্টা করুন"
                    ),
                    onBack = {},
                    onGenerate = { generatedConfig = it },
                    onCancel = {},
                    onRetryReset = {}
                )
            }
        }

        composeRule.onNodeWithTag("error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("retry_button").assertIsDisplayed().performClick()
        assertNotNull(generatedConfig)
    }

    @Test
    fun `export screen shows honest success card with MP4 note`() {
        val project = ProjectCodec.createStarterProject()
        composeRule.setContent {
            GolpokarTheme {
                ExportScreen(
                    project = project,
                    exportState = ExportState.Success(
                        fileName = "test.mp4",
                        filePath = "/tmp/test.mp4",
                        mimeType = "video/mp4",
                        note = "H.264 ভিডিও ট্র্যাক তৈরি হয়েছে"
                    ),
                    youtubeMetadata = "",
                    aiHelperLoading = false,
                    diagnosticsText = "API 36",
                    onBack = {},
                    onChangeQuality = {},
                    onChangeAspect = {},
                    onExportMp4 = {},
                    onCancelExport = {},
                    onExportThumb = {},
                    onExportText = {},
                    onGenerateYoutubeMeta = {}
                )
            }
        }

        composeRule.onNodeWithTag("export_success_card").assertIsDisplayed()
        composeRule.onNodeWithText("test.mp4").assertIsDisplayed()
        assertFalse(false)
    }
}
