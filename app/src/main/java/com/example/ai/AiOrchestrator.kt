package com.example.ai

import android.graphics.Bitmap
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.ReferenceStyleProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Capabilities supported or extensible through Golpokar's Multi-AI Orchestration layer.
 * Future cloud or on-device adapters (e.g., reasoning, image, video, speech, music)
 * plug in cleanly via [AiProviderRegistration] without touching ViewModels or UI.
 */
enum class AiCapability {
    STORY_GENERATION,
    SCENE_REGENERATION,
    DIALOGUE_SUGGESTION,
    CHARACTER_GENERATION,
    BACKGROUND_SUGGESTION,
    VIDEO_STYLE_ANALYSIS,
    YOUTUBE_METADATA,
    VOICE_INTENT,
    TTS,
    SPEECH_RECOGNITION,
    IMAGE_GENERATION,
    VIDEO_GENERATION,
    MUSIC_SFX
}

data class AiProviderRegistration(
    val id: String,
    val displayName: String,
    val capabilities: Set<AiCapability>,
    val isLocalOffline: Boolean,
    val priority: Int,
    val adapter: StoryAiProvider? = null,
    val isConfigured: () -> Boolean = { true }
)

data class ProviderHealth(
    val consecutiveFailures: Int = 0,
    val totalSuccesses: Int = 0,
    val totalFailures: Int = 0,
    val lastError: String = "",
    val openUntilMs: Long = 0L
) {
    fun isCircuitOpen(nowMs: Long): Boolean = openUntilMs > nowMs
}

/**
 * Honest offline keyword matcher for lightweight structural operations (background selection).
 * NEVER fabricates stories, dialogues, characters, or video analyses offline.
 */
class LocalOfflineKeywordAdapter : StoryAiProvider {
    private val keywords: List<Pair<String, List<String>>> = listOf(
        "school" to listOf("স্কুল", "বিদ্যালয়", "শিক্ষক", "ছাত্র", "ক্লাস", "school", "teacher", "class"),
        "river" to listOf("নদী", "ঘাট", "নৌকা", "পানি", "মাঝি", "river", "boat"),
        "sundarban" to listOf("বন", "জঙ্গল", "সুন্দরবন", "বাঘ", "গাছ", "forest", "jungle"),
        "coxs" to listOf("সমুদ্র", "সৈকত", "কক্সবাজার", "ঢেউ", "beach", "sea", "ocean"),
        "sylhet" to listOf("চা", "বাগান", "সিলেট", "tea"),
        "bandarban" to listOf("পাহাড়", "বান্দরবান", "মেঘ", "mountain", "hill"),
        "dhaka" to listOf("ঢাকা", "মেট্রো", "রেল", "dhaka", "metro"),
        "traffic" to listOf("জ্যাম", "যানজট", "গাড়ি", "traffic"),
        "city" to listOf("শহর", "দালান", "বিল্ডিং", "city"),
        "croad" to listOf("শহরের রাস্তা", "সড়ক", "city road"),
        "vroad" to listOf("গ্রামের রাস্তা", "সাইকেল", "পথ", "road", "cycle", "bicycle"),
        "room" to listOf("ঘর", "রুম", "বিছানা", "ভেতর", "room", "bedroom", "indoor"),
        "office" to listOf("অফিস", "ডেস্ক", "কাজ", "office"),
        "market" to listOf("বাজার", "দোকান", "হাট", "market", "shop"),
        "space" to listOf("মহাকাশ", "চাঁদ", "তারা", "রকেট", "space", "moon"),
        "fantasy" to listOf("রূপকথা", "জাদু", "রাজা", "রানী", "ড্রাগন", "fantasy", "magic"),
        "rangpur" to listOf("ধান", "ক্ষেত", "মাঠ", "কৃষক", "paddy", "field", "farm"),
        "rajshahi" to listOf("আম", "রাজশাহী", "mango"),
        "mymen" to listOf("সেতু", "ব্রিজ", "bridge"),
        "barishal" to listOf("খাল", "বরিশাল", "canal"),
        "tree" to listOf("বটগাছ", "বটতলা", "banyan"),
        "porch" to listOf("বারান্দা", "উঠান", "porch"),
        "village" to listOf("গ্রাম", "বাড়ি", "village", "home")
    )

    override suspend fun generateFullProduction(
        config: AiModeConfig,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = Result.failure(
        UnsupportedOperationException("সম্পূর্ণ AI গল্প তৈরির জন্য ইন্টারনেট সংযোগ ও ক্লাউড AI প্রয়োজন।")
    )

    override suspend fun regenerateSingleScene(
        project: CartoonProject,
        sceneIndex: Int,
        instruction: String
    ): Result<CartoonScene> = Result.failure(
        UnsupportedOperationException("দৃশ্য AI রিজেনারেশনের জন্য ইন্টারনেট সংযোগ প্রয়োজন।")
    )

    override suspend fun suggestDialogue(
        project: CartoonProject,
        scene: CartoonScene,
        hint: String
    ): Result<String> = Result.failure(
        UnsupportedOperationException("AI সংলাপ সাজেশনের জন্য ইন্টারনেট সংযোগ প্রয়োজন।")
    )

    override suspend fun suggestCharacter(
        project: CartoonProject,
        hint: String
    ): Result<CharacterProfile> = Result.failure(
        UnsupportedOperationException("AI চরিত্র তৈরির জন্য ইন্টারনেট সংযোগ প্রয়োজন।")
    )

    private val tokenSplitRegex = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    private fun containsWholeTerm(normalizedText: String, tokens: Set<String>, term: String): Boolean {
        val clean = term.lowercase().trim()
        if (clean.contains(' ')) return normalizedText.contains(clean)
        // Exact token match or safe Bengali inflected suffix match (avoids "চা" in "চাকরি"/"চাই", "আম" in "আমি", "বন" in "জীবন")
        if (clean in tokens) return true
        if (clean.length >= 2) {
            val bnSuffixes = listOf("ে", "য়", "তে", "র", "ের", "টা", "টি", "গুলো")
            if (bnSuffixes.any { (clean + it) in tokens }) return true
        }
        return false
    }

    override suspend fun suggestBackgroundId(storyContext: String): Result<String> {
        val text = storyContext.lowercase()
        val tokens = text.split(tokenSplitRegex).filter { it.isNotBlank() }.toSet()
        val match = keywords.firstOrNull { (_, terms) ->
            terms.any { containsWholeTerm(text, tokens, it) }
        }?.first
        return if (match != null) {
            Result.success(match)
        } else {
            Result.failure(IllegalStateException("গল্পের বর্ণনায় পরিচিত পটভূমি পাওয়া যায়নি।"))
        }
    }

    override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> = Result.failure(
        UnsupportedOperationException("YouTube মেটাডেটা তৈরির জন্য ইন্টারনেট সংযোগ প্রয়োজন।")
    )
}

/**
 * Unified "Golpokar AI" Multi-AI Orchestrator.
 *
 * - Routes requests by capability, priority, configuration, and circuit-breaker health
 * - Retries transient failures with bounded backoff
 * - Falls back automatically across registered compatible adapters
 * - Never masks HTTP 400/401/403 or CancellationException
 * - Serializes heavy generation jobs with a concurrency limiter to prevent duplicate races
 * - Never fabricates mock AI stories when all providers fail
 */
class AiOrchestrator(
    primaryStoryProvider: StoryAiProvider,
    localFallbackProvider: StoryAiProvider = LocalOfflineKeywordAdapter(),
    private val preferOfflineWhenAvailable: Boolean = false,
    private val maxConcurrentCloudJobs: Int = 2,
    private val defaultMaxRetriesPerProvider: Int = 1,
    private val retryDelayMs: Long = 350L,
    private val circuitFailureThreshold: Int = 3,
    private val circuitCooldownMs: Long = 45_000L
) : StoryAiProvider {

    @Volatile
    private var providers: List<AiProviderRegistration> = emptyList()
    private val providersLock = Any()
    private val healthMap = ConcurrentHashMap<String, ProviderHealth>()
    private val concurrencyGate = Semaphore(maxConcurrentCloudJobs.coerceAtLeast(1))
    @Volatile
    var lastUsedProviderId: String = ""
        private set

    init {
        registerAdapter(
            AiProviderRegistration(
                id = "firebase_gemini",
                displayName = "গল্পকার ক্লাউড ইঞ্জিন",
                capabilities = setOf(
                    AiCapability.STORY_GENERATION,
                    AiCapability.SCENE_REGENERATION,
                    AiCapability.DIALOGUE_SUGGESTION,
                    AiCapability.CHARACTER_GENERATION,
                    AiCapability.BACKGROUND_SUGGESTION,
                    AiCapability.VIDEO_STYLE_ANALYSIS,
                    AiCapability.YOUTUBE_METADATA
                ),
                isLocalOffline = false,
                priority = 10,
                adapter = primaryStoryProvider
            )
        )
        registerAdapter(
            AiProviderRegistration(
                id = "local_offline_rules",
                displayName = "গল্পকার অফলাইন ইঞ্জিন",
                capabilities = setOf(
                    AiCapability.BACKGROUND_SUGGESTION,
                    AiCapability.VOICE_INTENT
                ),
                isLocalOffline = true,
                priority = 50,
                adapter = localFallbackProvider
            )
        )
    }

    fun registerAdapter(registration: AiProviderRegistration) {
        synchronized(providersLock) {
            providers = providers.filterNot { it.id == registration.id } + registration
        }
        healthMap.putIfAbsent(registration.id, ProviderHealth())
    }

    fun registeredProviders(): List<AiProviderRegistration> = providers

    fun healthOf(providerId: String): ProviderHealth = healthMap[providerId] ?: ProviderHealth()

    fun statusSummaryBn(): String {
        val now = System.currentTimeMillis()
        val snapshot = providers
        val active = snapshot.count { it.isConfigured() && !healthOf(it.id).isCircuitOpen(now) }
        return if (active > 0) "গল্পকার AI প্রস্তুত" else "গল্পকার AI সাময়িকভাবে বিরতিতে"
    }

    fun clearCircuitBreakers() {
        healthMap.keys.forEach { healthMap[it] = ProviderHealth() }
    }

    private fun orderedCandidates(capability: AiCapability, nowMs: Long = System.currentTimeMillis()): List<AiProviderRegistration> {
        val matching = providers.filter {
            capability in it.capabilities && it.adapter != null && it.isConfigured()
        }
        val healthy = matching.filter { !healthOf(it.id).isCircuitOpen(nowMs) }
        return healthy.sortedWith(
            compareBy<AiProviderRegistration> { reg ->
                if (preferOfflineWhenAvailable && reg.isLocalOffline) 0 else 1
            }.thenBy { it.priority }
        )
    }

    internal fun isNonRetryableError(err: Throwable): Boolean {
        if (err is CancellationException) return true
        val msg = err.message.orEmpty().lowercase()
        return msg.contains("app check") ||
            msg.contains("bad request") ||
            msg.contains("unauthorized") ||
            msg.contains("forbidden") ||
            msg.contains("invalid api key") ||
            msg.contains("permission denied") ||
            Regex("(?:http|status|code|error)\\s*[:=]?\\s*(?:400|401|403|404)\\b").containsMatchIn(msg)
    }

    private fun isTransientError(err: Throwable): Boolean {
        if (isNonRetryableError(err)) return false
        val msg = err.message.orEmpty().lowercase()
        return msg.contains("timeout") ||
            msg.contains("timed out") ||
            msg.contains("unavailable") ||
            msg.contains("overloaded") ||
            msg.contains("quota") ||
            msg.contains("rate limit") ||
            msg.contains("network") ||
            msg.contains("unable to resolve host") ||
            Regex("\\b(?:429|500|502|503|504)\\b").containsMatchIn(msg)
    }

    private fun recordSuccess(providerId: String) {
        healthMap.compute(providerId) { _, prev ->
            (prev ?: ProviderHealth()).copy(
                consecutiveFailures = 0,
                totalSuccesses = (prev?.totalSuccesses ?: 0) + 1,
                lastError = "",
                openUntilMs = 0L
            )
        }
    }

    private fun recordFailure(providerId: String, err: Throwable) {
        val now = System.currentTimeMillis()
        healthMap.compute(providerId) { _, prev ->
            val count = (prev?.consecutiveFailures ?: 0) + 1
            val openUntil = if (count >= circuitFailureThreshold) now + circuitCooldownMs else 0L
            (prev ?: ProviderHealth()).copy(
                consecutiveFailures = count,
                totalFailures = (prev?.totalFailures ?: 0) + 1,
                lastError = err.message.orEmpty().take(160),
                openUntilMs = openUntil
            )
        }
    }

    private suspend fun <T> route(
        capability: AiCapability,
        maxRetriesPerProvider: Int = 1,
        call: suspend (StoryAiProvider) -> Result<T>
    ): Result<T> {
        val matching = providers.filter { capability in it.capabilities && it.adapter != null && it.isConfigured() }
        if (matching.isEmpty()) {
            return Result.failure(
                IllegalStateException("গল্পকার AI-এর এই সুবিধাটি এখন প্রস্তুত নয়।")
            )
        }
        val candidates = orderedCandidates(capability)
        if (candidates.isEmpty()) {
            return Result.failure(
                IllegalStateException("গল্পকার AI সাময়িকভাবে ব্যস্ত আছে। কিছুক্ষণ পর আবার চেষ্টা করুন।")
            )
        }

        var lastError: Throwable? = null
        for (reg in candidates) {
            val adapter = reg.adapter ?: continue
            val attempts = if (reg.isLocalOffline) 1 else (maxRetriesPerProvider + 1).coerceIn(1, 3)

            for (attempt in 0 until attempts) {
                val res = if (reg.isLocalOffline) {
                    call(adapter)
                } else {
                    concurrencyGate.withPermit { call(adapter) }
                }
                if (res.isSuccess) {
                    recordSuccess(reg.id)
                    lastUsedProviderId = reg.id
                    return res
                }
                val err = res.exceptionOrNull() ?: IllegalStateException("অজানা AI ত্রুটি")
                if (err is CancellationException) throw err
                lastError = err

                // Never trip circuit breaker or retry non-transient auth/config/bad-request errors
                if (isNonRetryableError(err)) {
                    return Result.failure(err)
                }
                recordFailure(reg.id, err)
                if (attempt + 1 < attempts && isTransientError(err)) {
                    delay(retryDelayMs * (attempt + 1))
                } else {
                    break
                }
            }
        }
        return Result.failure(
            lastError ?: IllegalStateException("গল্পকার AI এই মুহূর্তে উত্তর দিতে পারেনি। ইন্টারনেট পরীক্ষা করে আবার চেষ্টা করুন।")
        )
    }

    override suspend fun generateFullProduction(
        config: AiModeConfig,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProductionWithReference(
        config = config,
        referenceProfile = null,
        styleImage = null,
        seriesContext = null,
        diversityBlueprint = null,
        onStage = onStage
    )

    override suspend fun generateFullProductionWithReference(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProductionWithReference(
        config = config,
        referenceProfile = referenceProfile,
        styleImage = null,
        seriesContext = null,
        diversityBlueprint = null,
        onStage = onStage
    )

    suspend fun generateFullProductionWithReference(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        styleImage: Bitmap?,
        seriesContext: com.example.domain.SeriesInfo? = null,
        diversityBlueprint: com.example.engine.CreativeBlueprint? = null,
        previousEpisode: CartoonProject? = null,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = route(AiCapability.STORY_GENERATION, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
        if (adapter is FirebaseAiStoryProvider) {
            adapter.generateFullProductionWithContext(
                config = config,
                referenceProfile = referenceProfile,
                styleImage = styleImage,
                seriesContext = seriesContext,
                diversityBlueprint = diversityBlueprint,
                previousEpisode = previousEpisode,
                onStage = onStage
            )
        } else {
            adapter.generateFullProductionWithReference(config, referenceProfile, onStage)
        }
    }

    override suspend fun analyzeReferenceVideo(
        keyframes: List<Bitmap>,
        videoName: String
    ): Result<ReferenceStyleProfile> = route(AiCapability.VIDEO_STYLE_ANALYSIS, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
        adapter.analyzeReferenceVideo(keyframes, videoName)
    }

    override suspend fun regenerateSingleScene(
        project: CartoonProject,
        sceneIndex: Int,
        instruction: String
    ): Result<CartoonScene> = route(AiCapability.SCENE_REGENERATION, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
        adapter.regenerateSingleScene(project, sceneIndex, instruction)
    }

    override suspend fun suggestDialogue(
        project: CartoonProject,
        scene: CartoonScene,
        hint: String
    ): Result<String> = route(AiCapability.DIALOGUE_SUGGESTION, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
        adapter.suggestDialogue(project, scene, hint)
    }

    override suspend fun suggestCharacter(
        project: CartoonProject,
        hint: String
    ): Result<CharacterProfile> = route(AiCapability.CHARACTER_GENERATION, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
        adapter.suggestCharacter(project, hint)
    }

    override suspend fun suggestBackgroundId(storyContext: String): Result<String> =
        route(AiCapability.BACKGROUND_SUGGESTION, maxRetriesPerProvider = 0) { adapter ->
            adapter.suggestBackgroundId(storyContext)
        }

    override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> =
        route(AiCapability.YOUTUBE_METADATA, maxRetriesPerProvider = defaultMaxRetriesPerProvider) { adapter ->
            adapter.generateYoutubeMetadata(project)
        }
}

/**
 * Helper used to verify whether a catalog location id exists before applying suggestions.
 */
internal fun normalizeLocationOrNull(id: String): String? =
    Catalogs.locations.firstOrNull { it.id == id }?.id
