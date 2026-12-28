package com.example.ai

import android.graphics.Bitmap
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.ReferenceStyleProfile
import java.io.File

/**
 * Clean abstraction layers so AI, voice, image, and rendering providers can be swapped
 * without modifying ViewModels or UI screens.
 */
interface StoryAiProvider {
    suspend fun generateFullProduction(
        config: AiModeConfig,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject>

    suspend fun generateFullProductionWithReference(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProduction(config, onStage)

    suspend fun analyzeReferenceVideo(
        keyframes: List<Bitmap>,
        videoName: String
    ): Result<ReferenceStyleProfile> = Result.failure(
        UnsupportedOperationException("রেফারেন্স ভিডিও বিশ্লেষণ এই প্রোভাইডারে সমর্থিত নয়।")
    )

    suspend fun regenerateSingleScene(
        project: CartoonProject,
        sceneIndex: Int,
        instruction: String
    ): Result<CartoonScene>

    suspend fun suggestDialogue(
        project: CartoonProject,
        scene: CartoonScene,
        hint: String
    ): Result<String>

    suspend fun suggestCharacter(
        project: CartoonProject,
        hint: String
    ): Result<CharacterProfile>

    suspend fun suggestBackgroundId(
        storyContext: String
    ): Result<String>

    suspend fun generateYoutubeMetadata(
        project: CartoonProject
    ): Result<String>
}

data class VoiceStatus(
    val isReady: Boolean,
    val hasBanglaVoice: Boolean,
    val hasEnglishVoice: Boolean,
    val messageBn: String,
    val availableVoicesCount: Int = 0,
    val voiceEngineName: String = ""
)

interface VoiceProvider {
    val status: kotlinx.coroutines.flow.StateFlow<VoiceStatus>
    fun speakPreview(text: String, language: String, speed: Float, pitch: Float)
    fun speakPreviewForPlan(
        text: String,
        language: String,
        plan: com.example.engine.VoiceDeliveryPlan
    ) = speakPreview(text, language, plan.effectiveSpeed, plan.effectivePitch)
    fun stop()
    suspend fun synthesizeToWav(
        text: String,
        language: String,
        speed: Float,
        pitch: Float,
        outputFile: File
    ): Result<Float>
    suspend fun synthesizeToWavForPlan(
        text: String,
        language: String,
        plan: com.example.engine.VoiceDeliveryPlan,
        outputFile: File
    ): Result<Float> = synthesizeToWav(text, language, plan.effectiveSpeed, plan.effectivePitch, outputFile)
    fun release()
}

interface ImageProvider {
    val isAvailable: Boolean
    val unavailableReasonBn: String
}

interface VideoRenderEngine {
    suspend fun renderProjectToMp4(
        project: CartoonProject,
        outputFile: File,
        onProgress: (progress: Float, statusBn: String) -> Unit,
        isCancelled: () -> Boolean
    ): Result<String>
}
