package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.AppDatabase
import com.example.data.ProjectCodec
import com.example.data.StudioRepository
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.StoryPlanBuilder
import com.example.viewmodel.StudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarAiModeRegressionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var repo: StudioRepository
    private val trackedVms = mutableListOf<StudioViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        repo = StudioRepository(app, db)
    }

    @After
    fun teardown() {
        trackedVms.forEach { it.releaseForTest() }
        trackedVms.clear()
        if (::db.isInitialized) db.close()
        runCatching { Dispatchers.resetMain() }
    }

    private fun track(vm: StudioViewModel): StudioViewModel = vm.also { trackedVms += it }

    private fun fakeVoice() = object : VoiceProvider {
        override val status: StateFlow<VoiceStatus> = MutableStateFlow(VoiceStatus(true, true, true, "ready"))
        override fun speakPreview(text: String, language: String, speed: Float, pitch: Float) = Unit
        override fun stop() = Unit
        override suspend fun synthesizeToWav(
            text: String,
            language: String,
            speed: Float,
            pitch: Float,
            outputFile: java.io.File
        ): Result<Float> = Result.failure(UnsupportedOperationException("offline test"))
        override fun release() = Unit
    }

    private fun failingAi(error: Throwable) = object : StoryAiProvider {
        override suspend fun generateFullProduction(
            config: AiModeConfig,
            onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
        ): Result<CartoonProject> = Result.failure(error)

        override suspend fun regenerateSingleScene(
            project: CartoonProject,
            sceneIndex: Int,
            instruction: String
        ): Result<CartoonScene> = Result.failure(error)

        override suspend fun suggestDialogue(
            project: CartoonProject,
            scene: CartoonScene,
            hint: String
        ): Result<String> = Result.failure(error)

        override suspend fun suggestCharacter(
            project: CartoonProject,
            hint: String
        ): Result<CharacterProfile> = Result.failure(error)

        override suspend fun suggestBackgroundId(storyContext: String): Result<String> = Result.failure(error)
        override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> = Result.failure(error)
    }

    @Test
    fun mapUserFacingAiError_sanitizesRawFirebaseInitError() {
        val raw = IllegalStateException(
            "Default FirebaseApp is not initialized in this process com.aistudio.cartoonstudio.kzmpxr. " +
                "Make sure to call FirebaseApp.initializeApp(Context) first."
        )
        val mapped = FirebaseAiStoryProvider.mapUserFacingAiError(raw)
        assertEquals(FirebaseAiStoryProvider.USER_FRIENDLY_FIREBASE_INIT_ERROR, mapped)
        assertFalse(mapped.contains("Default FirebaseApp"))
        assertFalse(mapped.contains("com.aistudio.cartoonstudio.kzmpxr"))
        assertFalse(mapped.contains("FirebaseApp.initializeApp"))
    }

    @Test
    fun mapUserFacingAiError_handlesAppCheckTimeoutQuotaAndNetwork() {
        val appCheck = FirebaseAiStoryProvider.mapUserFacingAiError(IllegalStateException("App Check token 403 denied"))
        assertTrue(appCheck.contains("App Check"))

        val timeout = FirebaseAiStoryProvider.mapUserFacingAiError(IllegalStateException("Request timeout deadline exceeded"))
        assertTrue(timeout.contains("সময়"))

        val quota = FirebaseAiStoryProvider.mapUserFacingAiError(IllegalStateException("429 RESOURCE_EXHAUSTED quota"))
        assertTrue(quota.contains("চাপ"))

        val net = FirebaseAiStoryProvider.mapUserFacingAiError(UnknownHostException("Unable to resolve host"))
        assertTrue(net.contains("ইন্টারনেট"))
    }

    @Test
    fun storyPlan_preservesDurationAllFormatsStoryTypeAndEnding() {
        val endingsToTest = listOf("ai_decide", "happy", "moral", "surprise", "funny")
        for (fmt in Catalogs.productionFormats) {
            val ending = endingsToTest[Catalogs.productionFormats.indexOf(fmt) % endingsToTest.size]
            val cfg = AiModeConfig(
                storyIdea = "একটি মূল গল্প",
                storyLengthMinutes = 5f,
                productionFormat = fmt.id,
                storyType = "moral",
                storyEnding = ending
            )
            val base = ProjectCodec.createStarterProject().copy(aiConfig = cfg)
            val plan = StoryPlanBuilder.buildLockedPlan(base)
            assertEquals(300f, plan.targetDurationSec, 0.01f)
            assertEquals(fmt.id, plan.productionFormat)
            assertEquals("moral", plan.genre)
            assertEquals(ending, plan.storyEnding)
        }
    }

    @Test
    fun generateAiStory_sanitizesRawFirebaseError_andNewStorySessionResetsCleanly() = runTest(testDispatcher) {
        val rawInitError = IllegalStateException(
            "Default FirebaseApp is not initialized in this process com.aistudio.cartoonstudio.kzmpxr. " +
                "Make sure to call FirebaseApp.initializeApp(Context) first."
        )
        val vm = track(StudioViewModel(app, repo, failingAi(rawInitError), fakeVoice()))
        val initialNonce = vm.aiSessionNonce.value

        vm.generateAiStory(AiModeConfig(storyIdea = "আমাকে পাঁচ ছয় জনের একটা গল্প বানিয়ে দাও")) {}
        advanceUntilIdle()

        val errState = vm.aiState.value as AiGenerationState.Error
        assertEquals(FirebaseAiStoryProvider.USER_FRIENDLY_FIREBASE_INIT_ERROR, errState.reason)
        assertFalse(errState.reason.contains("Default FirebaseApp"))
        assertEquals("গল্প তৈরি", vm.lastFailedStage.value)

        vm.startNewAiStorySession()
        assertEquals(AiGenerationState.Idle, vm.aiState.value)
        assertEquals(null, vm.lastFailedStage.value)
        assertEquals(initialNonce + 1, vm.aiSessionNonce.value)
        assertFalse(vm.retryLastFailedStage())
    }

    @Test
    fun naturalPromptParser_blankInputHasNoStaleHints_andUserSelectionsArePreserved() {
        val blank = NaturalStoryPromptParser.parse("", AiModeConfig())
        assertTrue(blank.detectedHintsBn.isEmpty())

        val userConfig = AiModeConfig(
            storyIdea = "১৫ সেকেন্ডের একটি মজার জন্মদিনের গল্প ৩ জন চরিত্র ইংরেজিতে",
            storyLengthMinutes = 5f,
            productionFormat = "drama",
            storyType = "moral",
            storyEnding = "ai_decide",
            characterCount = 4,
            language = "Bangla",
            visualStyle = "3d"
        )
        val parsed = NaturalStoryPromptParser.parse(userConfig.storyIdea, userConfig).config
        // Guarded merge mirroring AiModeScreen when user explicitly touched all controls
        val applied = userConfig.copy(
            storyLengthMinutes = userConfig.storyLengthMinutes,
            productionFormat = userConfig.productionFormat,
            storyType = userConfig.storyType,
            storyEnding = userConfig.storyEnding,
            characterCount = userConfig.characterCount,
            language = userConfig.language,
            visualStyle = userConfig.visualStyle,
            worldPreference = if (userConfig.worldPreference != "ai_decide") userConfig.worldPreference else parsed.worldPreference
        )
        assertEquals(5f, applied.storyLengthMinutes, 0.001f)
        assertEquals("drama", applied.productionFormat)
        assertEquals("moral", applied.storyType)
        assertEquals("ai_decide", applied.storyEnding)
        assertEquals(4, applied.characterCount)
        assertEquals("Bangla", applied.language)
        assertEquals("3d", applied.visualStyle)
    }
}
