package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.FirebaseBootstrap
import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.BoardComparison
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.ReferenceStyleProfile
import com.example.domain.SeriesInfo
import com.example.domain.VisualCallout
import com.example.domain.newId
import com.example.engine.CreativeBlueprint
import com.example.engine.ReferenceProductionPrinciples
import com.example.engine.SeriesContinuityBuilder
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "FirebaseAiStory"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class FirebaseAiStoryProvider(
    private val appContext: Context? = null
) : StoryAiProvider {

    private fun ensureFirebaseReady(): Result<Unit> {
        val ctx = appContext ?: return Result.success(Unit)
        val status = FirebaseBootstrap.ensureFirebaseApp(ctx)
        return if (status.isInitialized) {
            Result.success(Unit)
        } else {
            Log.e(TAG, "FirebaseApp initialization check failed before AI call: ${status.reason}")
            Result.failure(IllegalStateException(USER_FRIENDLY_FIREBASE_INIT_ERROR))
        }
    }

    private val locationIds = Catalogs.locations.map { it.id }
    private val moodIds = Catalogs.moods.map { it.id }
    private val animIds = Catalogs.animations.map { it.id }
    private val camAngleIds = Catalogs.cameraAngles.map { it.id }
    private val camMoveIds = Catalogs.cameraMovements.map { it.id }
    private val transitionIds = Catalogs.transitions.map { it.id }
    private val sfxIds = Catalogs.sfxList.map { it.id }
    private val bgmIds = Catalogs.bgmMoods.map { it.id }
    private val ambientIds = Catalogs.ambientSounds.map { it.id }
    private val hairIds = Catalogs.hairStyles.map { it.id }
    private val outfitIds = Catalogs.outfits.map { it.id }

    private val characterSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string("Character name in the story language"),
            "age" to Schema.integer("Character age"),
            "gender" to Schema.enumeration(listOf("male", "female", "other")),
            "species" to Schema.enumeration(listOf("human", "cartoon", "animal", "fantasy", "robot", "creature", "monster", "humanoid")),
            "personality" to Schema.string("Short personality description"),
            "bodyType" to Schema.double("0.75 to 1.35"),
            "heightScale" to Schema.double("0.65 to 1.25"),
            "hairStyle" to Schema.enumeration(hairIds),
            "hairColorHex" to Schema.string("#RRGGBB hex color"),
            "skinColorHex" to Schema.string("#RRGGBB hex color"),
            "outfitType" to Schema.enumeration(outfitIds),
            "shirtColorHex" to Schema.string("#RRGGBB hex color"),
            "pantsColorHex" to Schema.string("#RRGGBB hex color"),
            "accessories" to Schema.array(Schema.enumeration(listOf("glasses", "mustache", "beard"))),
            "handItem" to Schema.enumeration(Catalogs.handItems.map { it.id }),
            "voiceType" to Schema.enumeration(listOf("male", "female", "child", "elder", "funny", "dramatic")),
            "speakingStyle" to Schema.string("Speaking tone"),
            "description" to Schema.string("Consistent visual appearance sheet description")
        )
    )

    private val lightingIds = Catalogs.lightingOptions.map { it.id }

    private val styleProfileSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string("Short Bangla summary of the reference video's visual & storytelling style (do NOT describe copying characters/story)"),
            "visualStyleHint" to Schema.enumeration(Catalogs.visualStyles.map { it.id }),
            "pacing" to Schema.enumeration(listOf("fast", "balanced", "calm")),
            "cameraLanguage" to Schema.string("Short description of camera shots, tracking, close-ups, establishing rhythm"),
            "lightingStyle" to Schema.enumeration(lightingIds),
            "environmentDepth" to Schema.string("Description of foreground/midground/background parallax and atmosphere"),
            "movementEnergy" to Schema.enumeration(listOf("energetic", "medium", "calm")),
            "transitionRhythm" to Schema.string("How cuts and transitions flow between actions and reactions"),
            "colorMood" to Schema.string("Dominant mood and color palette harmony")
        )
    )

    private val dialogueSchema = Schema.obj(
        properties = mapOf(
            "speakerName" to Schema.string("Exact name of one of the characters"),
            "text" to Schema.string("Natural spoken dialogue line, 1-2 short sentences"),
            "emotion" to Schema.enumeration(Catalogs.emotions.map { it.id }),
            "pauseAfterSec" to Schema.double("0.2 to 0.8")
        )
    )

    private val visualCalloutSchema = Schema.obj(
        properties = mapOf(
            "kind" to Schema.enumeration(listOf("arrow", "label", "pulse", "divider")),
            "fromX" to Schema.double("0.05 to 0.95"),
            "fromY" to Schema.double("0.10 to 0.85"),
            "toX" to Schema.double("0.05 to 0.95"),
            "toY" to Schema.double("0.10 to 0.85"),
            "colorHex" to Schema.string("#RRGGBB hex color"),
            "labelText" to Schema.string("Short crisp label in story language")
        )
    )

    private val boardSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Short board heading"),
            "leftTitle" to Schema.string("Left column heading"),
            "leftDetail" to Schema.string("Left column short point"),
            "leftOk" to Schema.boolean("true if positive/correct"),
            "rightTitle" to Schema.string("Right column heading"),
            "rightDetail" to Schema.string("Right column short point"),
            "rightOk" to Schema.boolean("true if positive/correct"),
            "analogyCaption" to Schema.string("One-line memorable analogy")
        )
    )

    private val sceneSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Short scene title"),
            "durationSec" to Schema.double("6.0 to 16.0"),
            "locationId" to Schema.enumeration(locationIds),
            "moodId" to Schema.enumeration(moodIds),
            "lighting" to Schema.enumeration(lightingIds),
            "castNames" to Schema.array(Schema.string("Exact character names visible in this scene")),
            "primaryAction" to Schema.enumeration(animIds),
            "cameraAngle" to Schema.enumeration(camAngleIds),
            "cameraMovement" to Schema.enumeration(camMoveIds),
            "transition" to Schema.enumeration(transitionIds),
            "sfxId" to Schema.enumeration(sfxIds),
            "bgmMood" to Schema.enumeration(bgmIds),
            "ambientSound" to Schema.enumeration(ambientIds),
            "sceneRole" to Schema.enumeration(Catalogs.sceneRoles.map { it.id }),
            "narrationMode" to Schema.enumeration(listOf("dialogue", "narration", "mixed", "silent_visual")),
            "signboardText" to Schema.string("Optional in-world sign or label text (empty if not needed)"),
            "pipZoomLabel" to Schema.string("Optional inset zoom callout title (empty if not needed)"),
            "pipZoomTarget" to Schema.string("Optional prop/object key for inset zoom"),
            "overlayBadgeText" to Schema.string("Optional top badge text e.g. flashback year or cliffhanger cue"),
            "visualCallouts" to Schema.array(visualCalloutSchema),
            "board" to boardSchema,
            "dialogues" to Schema.array(dialogueSchema)
        )
    )

    private val productionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Story title"),
            "concept" to Schema.string("2-3 sentence story concept"),
            "fullStory" to Schema.string("Complete engaging narrative story"),
            "moralOrEnding" to Schema.string("Ending summary or moral lesson"),
            "bgmMood" to Schema.enumeration(bgmIds),
            "characters" to Schema.array(characterSchema),
            "scenes" to Schema.array(sceneSchema)
        )
    )

    private fun jsonModel(modelName: String, level: ThinkingLevel, schema: Schema, maxTokens: Int): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private fun textModel(modelName: String, level: ThinkingLevel, maxTokens: Int = 2048): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryProdModel by lazy { jsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, productionSchema, 8192) }
    private val fallbackProdModel by lazy { jsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, productionSchema, 8192) }

    private val primarySceneModel by lazy { jsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, sceneSchema, 4096) }
    private val fallbackSceneModel by lazy { jsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, sceneSchema, 4096) }

    private val primaryCharModel by lazy { jsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, characterSchema, 2048) }
    private val fallbackCharModel by lazy { jsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, characterSchema, 2048) }

    private val primaryTextModel by lazy { textModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackTextModel by lazy { textModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }

    private val primaryRefModel by lazy { jsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, styleProfileSchema, 1536) }
    private val fallbackRefModel by lazy { jsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, styleProfileSchema, 1536) }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is java.io.IOException) {
            val msg = e.message.orEmpty().lowercase()
            return "app check" !in msg && !NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)
        }
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun streamWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String,
        onChunk: (modelName: String, accumulated: String) -> Unit = { _, _ -> }
    ): Pair<String, String> {
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        onChunk(PRIMARY_MODEL, sb.toString())
                    }
                }
                sb.toString()
            }
            if (result.isNotBlank()) return result to PRIMARY_MODEL
            Log.w(TAG, "Primary returned blank output; failing over.")
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; falling back", e)
        }

        val fallbackResult = withTimeout(FALLBACK_TIMEOUT_MS) {
            val sb = StringBuilder()
            fallback.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                    onChunk(FALLBACK_MODEL, sb.toString())
                }
            }
            sb.toString()
        }
        return fallbackResult to FALLBACK_MODEL
    }

    private suspend fun streamContentWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        input: Content,
        onChunk: (modelName: String, accumulated: String) -> Unit = { _, _ -> }
    ): Pair<String, String> {
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(input).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        onChunk(PRIMARY_MODEL, sb.toString())
                    }
                }
                sb.toString()
            }
            if (result.isNotBlank()) return result to PRIMARY_MODEL
            Log.w(TAG, "Primary multimodal returned blank output; failing over.")
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary multimodal stream timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary multimodal stream transient error; falling back", e)
        }
        val fb = withTimeout(FALLBACK_TIMEOUT_MS) {
            val sb = StringBuilder()
            fallback.generateContentStream(input).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                    onChunk(FALLBACK_MODEL, sb.toString())
                }
            }
            sb.toString()
        }
        return fb to FALLBACK_MODEL
    }

    private suspend fun generateContentWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        input: Content
    ): Pair<String, String> {
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) {
                primary.generateContent(input).text.orEmpty()
            }
            if (result.isNotBlank()) return result to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary multimodal timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary multimodal transient error; falling back", e)
        }
        val fb = withTimeout(FALLBACK_TIMEOUT_MS) {
            fallback.generateContent(input).text.orEmpty()
        }
        return fb to FALLBACK_MODEL
    }

    override suspend fun analyzeReferenceVideo(
        keyframes: List<Bitmap>,
        videoName: String
    ): Result<ReferenceStyleProfile> {
        if (keyframes.isEmpty()) {
            return Result.failure(IllegalArgumentException("ভিডিও থেকে কোনো ফ্রেম এক্সট্রাক্ট করা যায়নি।"))
        }
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
            val input = content {
                keyframes.take(6).forEach { bmp -> image(bmp) }
                text(
                    """
                    Analyze these sample keyframes from a user-provided reference cartoon video purely for VISUAL LANGUAGE, CINEMATOGRAPHY, LIGHTING, PACING, ENVIRONMENT DEPTH, and CHARACTER ACTING ENERGY.
                    CRITICAL RULE: Do NOT copy exact characters, story plot, or dialogue from this video. Extract only reusable artistic/directing cues in JSON matching the schema.
                    Write summary, cameraLanguage, environmentDepth, transitionRhythm, and colorMood in concise natural Bangla.
                    """.trimIndent()
                )
            }
            val (jsonStr, _) = generateContentWithFallback(primaryRefModel, fallbackRefModel, input)
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("AI ভিডিও বিশ্লেষণের উত্তর দেয়নি।"))
            }
            val o = JSONObject(stripMarkdownFences(jsonStr))
            Result.success(
                ReferenceStyleProfile(
                    summary = o.optString("summary").take(400),
                    visualStyleHint = o.optString("visualStyleHint", "cartoon2d"),
                    pacing = o.optString("pacing", "balanced"),
                    cameraLanguage = o.optString("cameraLanguage").take(260),
                    lightingStyle = o.optString("lightingStyle", "natural"),
                    environmentDepth = o.optString("environmentDepth").take(260),
                    movementEnergy = o.optString("movementEnergy", "medium"),
                    transitionRhythm = o.optString("transitionRhythm").take(220),
                    colorMood = o.optString("colorMood").take(180),
                    analyzedFromName = videoName.take(120)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Reference video analysis failed", e)
            Result.failure(e)
        }
    }

    override suspend fun generateFullProduction(
        config: AiModeConfig,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProductionWithReference(config, null, onStage)

    override suspend fun generateFullProductionWithReference(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProductionWithReferenceAndImage(config, referenceProfile, null, onStage)

    suspend fun generateFullProductionWithReferenceAndImage(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        styleImage: Bitmap?,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> = generateFullProductionWithContext(
        config = config,
        referenceProfile = referenceProfile,
        styleImage = styleImage,
        seriesContext = null,
        diversityBlueprint = null,
        onStage = onStage
    )

    suspend fun generateFullProductionWithContext(
        config: AiModeConfig,
        referenceProfile: ReferenceStyleProfile?,
        styleImage: Bitmap?,
        seriesContext: SeriesInfo? = null,
        diversityBlueprint: CreativeBlueprint? = null,
        previousEpisode: CartoonProject? = null,
        onStage: (stageIndex: Int, labelBn: String, partialText: String, modelName: String) -> Unit
    ): Result<CartoonProject> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
            val targetScenes = when {
                config.storyLengthMinutes <= 0.75f -> 4
                config.storyLengthMinutes <= 1.25f -> 6
                config.storyLengthMinutes <= 2.25f -> 10
                config.storyLengthMinutes <= 3.25f -> 15
                config.storyLengthMinutes <= 4.25f -> 21
                config.storyLengthMinutes <= 5.25f -> 26
                else -> (config.storyLengthMinutes * 5f).toInt().coerceIn(26, 36)
            }
            val charInstruction = if (config.characterCount > 0) {
                "Create exactly ${config.characterCount} distinct characters."
            } else {
                "Create 2 to 4 distinct, memorable characters."
            }
            val mainNameHint = if (config.mainCharacterName.isNotBlank()) {
                "Main character MUST be named: ${config.mainCharacterName}."
            } else ""
            val typeLabel = if (config.storyType == "custom" && config.customStoryType.isNotBlank()) {
                config.customStoryType
            } else config.storyType
            val refSection = buildString {
                if (config.referenceNotes.isNotBlank()) {
                    appendLine("User Style/Direction Notes (HIGH PRIORITY): ${config.referenceNotes}")
                }
                if (referenceProfile != null) {
                    appendLine("Reference Video Style Profile (INSPIRATION ONLY — DO NOT COPY exact story/characters/frames):")
                    appendLine("- Pacing: ${referenceProfile.pacing}, Energy: ${referenceProfile.movementEnergy}, Lighting: ${referenceProfile.lightingStyle}")
                    appendLine("- Camera language: ${referenceProfile.cameraLanguage}")
                    appendLine("- Environment depth: ${referenceProfile.environmentDepth}")
                    appendLine("- Transitions: ${referenceProfile.transitionRhythm}")
                    appendLine("- Color mood: ${referenceProfile.colorMood}")
                }
            }.trim()

            val principlesSection = ReferenceProductionPrinciples.coreDirectingPrinciples.joinToString("\n") { "- $it" }
            val castArchetypeSection = if (config.requestedCastSpecs.isNotEmpty()) {
                val counts = config.requestedCastSpecs.groupingBy { it }.eachCount()
                    .entries.joinToString(", ") { (role, cnt) -> "${cnt}x $role" }
                "MANDATORY CAST ARCHETYPES (strictly fulfill every requested role with distinct age/gender/personality/voice): $counts"
            } else ""
            val continuitySection = when {
                previousEpisode != null ->
                    "SERIES CONTINUITY (MUST continue directly from previous ending, keep exact recurring character names/appearance/voices/relationships):\n${SeriesContinuityBuilder.formatContinuityBrief(previousEpisode)}"
                seriesContext != null ->
                    "SERIES CONTINUITY (MUST preserve locked character identities & advance unresolved threads):\n${SeriesContinuityBuilder.formatContinuityBrief(seriesContext)}"
                else -> ""
            }
            val diversitySection = diversityBlueprint?.let {
                """
                CREATIVE DIVERSITY DIRECTIVE (avoid repeating previous projects):
                - Suggested fresh structure: ${it.narrativeStructure}
                - Suggested storyteller mode: ${it.storytellerMode}
                - Preferred varied worlds: ${it.suggestedLocations.joinToString(", ")}
                - Visual style: ${it.suggestedVisualStyle}, BGM mood: ${it.suggestedBgmMood}, Ending: ${it.suggestedEnding}
                - ${it.avoidSummary}
                """.trimIndent()
            }.orEmpty()

            val prompt = """
                You are an expert cartoon director and scriptwriter.
                Create a complete, ORIGINAL, consistent cartoon story production package in strict JSON.
                ${ReferenceProductionPrinciples.coreDirectingPrinciples.last()}
                PRIORITY ORDER: 1) User story idea & instructions 2) Series continuity & character consistency 3) Visual storytelling & diversity 4) Project settings.
                User Idea: ${config.storyIdea.ifBlank { "An engaging original adventure story with warm friendship" }}
                Language for title, concept, fullStory, moralOrEnding, character names/descriptions, signboards, callouts, board labels, and ALL dialogues: ${config.language} (natural spoken conversational style, NOT bookish!).
                Story Type: $typeLabel
                Production Format: ${config.productionFormat}
                Narrative Structure: ${config.narrativeStructure}
                Storyteller Mode: ${config.storytellerMode}
                Character Type: ${config.characterType}
                $charInstruction
                $castArchetypeSection
                $mainNameHint
                Target Length: ${config.storyLengthMinutes} minutes (~$targetScenes scenes, total duration roughly ${(config.storyLengthMinutes * 60).toInt()} seconds).
                Preferred Ending: ${config.storyEnding} (${if (config.storyEnding == "ai_decide") "Choose the most fitting natural ending for the chosen Story Type and Production Format." else "STRICTLY deliver this requested ending type."})
                Preferred World/Background: ${config.worldPreference}
                Voice Style Preference: ${config.voiceStyle}
                Visual Style: ${config.visualStyle}
                $refSection
                $continuitySection
                $diversitySection

                ABSTRACT STORYTELLING PRINCIPLES (apply creatively, never copy any template):
                $principlesSection

                CRITICAL CONSISTENCY & CINEMATOGRAPHY RULES:
                - Define every character once in `characters` with exact hex colors (#RRGGBB) for hair, skin, shirt, pants, outfitType, hairStyle, and accessories.
                - VOICE DISTINCTNESS (CRITICAL): Give EVERY character a clearly distinct `age`, `gender`, `bodyType`, `personality`, `speakingStyle`, and `voiceType` so no two characters sound alike (differentiate child boy/girl, teen, young man/woman, middle-aged, elder man/woman). Never use "unspecified" gender.
                - Use rich varied `dialogues[].emotion` values across scenes from: neutral, happy, sad, angry, fear, scared, surprise, excited, nervous, serious, emotional, whisper, shouting, crying, laughing.
                - In every scene's `castNames` and `dialogues[].speakerName`, use the EXACT `name` string from `characters`.
                - Vary `cameraAngle`, `cameraMovement`, `lighting`, `primaryAction`, `locationId`, `moodId`, and `sceneRole` (hook, setup, escalation, twist, flashback, explainer, mystery_clue, payoff, cliffhanger, outro) so no 3 consecutive scenes repeat the same setup.
                - Use `visualCallouts` (animated arrows/labels/pulses), `board` (comparison diagram with analogy), `signboardText`, `pipZoomLabel`, or `silent_visual` ONLY when they make the scene clearer or more exciting.
                - Include 1 to 2 natural dialogue lines per scene (or empty for pure `silent_visual` beats).
                - Never copy any reference video's characters, plot, frames, or dialogue; create 100% original content!
            """.trimIndent()

            onStage(0, Catalogs.pipelineSteps[0], "", "গল্পকার AI")

            val (jsonStr, _) = if (styleImage != null && !styleImage.isRecycled) {
                val multimodalInput = content {
                    image(styleImage)
                    text("Use the attached style image purely as visual mood, lighting, and color harmony inspiration (do NOT copy copyrighted characters or exact scenes).\n\n$prompt")
                }
                streamContentWithFallback(
                    primary = primaryProdModel,
                    fallback = fallbackProdModel,
                    input = multimodalInput
                ) { _, accumulated ->
                    val stageIdx = when {
                        accumulated.contains("\"scenes\"") -> 4
                        accumulated.contains("\"characters\"") -> 2
                        accumulated.contains("\"fullStory\"") -> 1
                        else -> 0
                    }
                    onStage(stageIdx, Catalogs.pipelineSteps[stageIdx], accumulated.takeLast(160), "গল্পকার AI")
                }
            } else {
                streamWithFallback(
                    primary = primaryProdModel,
                    fallback = fallbackProdModel,
                    prompt = prompt
                ) { _, accumulated ->
                    val stageIdx = when {
                        accumulated.contains("\"scenes\"") -> 4
                        accumulated.contains("\"characters\"") -> 2
                        accumulated.contains("\"fullStory\"") -> 1
                        else -> 0
                    }
                    onStage(stageIdx, Catalogs.pipelineSteps[stageIdx], accumulated.takeLast(160), "গল্পকার AI")
                }
            }

            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("AI কোনো উত্তর দেয়নি। আবার চেষ্টা করুন।"))
            }

            onStage(6, Catalogs.pipelineSteps[6], "সংলাপ ও ভয়েস যুক্ত হচ্ছে...", "গল্পকার AI")
            val root = JSONObject(stripMarkdownFences(jsonStr))
            val chars = parseCharacters(root.optJSONArray("characters"))
            val scenes = parseScenes(root.optJSONArray("scenes"), chars, preferredLocation = config.worldPreference)
            if (scenes.isEmpty()) {
                return Result.failure(IllegalStateException("AI কোনো সিন তৈরি করতে পারেনি। অনুগ্রহ করে আবার চেষ্টা করুন।"))
            }

            onStage(8, Catalogs.pipelineSteps[8], "সম্পূর্ণ হচ্ছে...", "গল্পকার AI")
            val projectTitle = root.optString("title").trim().ifBlank { "নতুন কার্টুন গল্প" }
            val project = CartoonProject(
                id = newId("proj"),
                name = projectTitle.take(40),
                title = projectTitle,
                concept = root.optString("concept"),
                fullStory = root.optString("fullStory"),
                moralOrEnding = root.optString("moralOrEnding"),
                defaultLocationId = scenes.first().locationId,
                defaultMoodId = scenes.first().moodId,
                characters = chars,
                scenes = scenes,
                settings = ProjectSettings(
                    visualStyle = config.visualStyle,
                    bgmMood = root.optString("bgmMood", "calm"),
                    aspectRatio = if (config.productionFormat in setOf("cinematic_action", "fantasy_adventure", "robotic", "drama")) "16:9" else "9:16",
                    productionFormat = config.productionFormat
                ),
                aiConfig = config,
                rawScript = buildScriptFromScenes(scenes, chars),
                sourceMode = "ai"
            )
            val refDirected = applyReferenceProfilePostProcess(
                project = project,
                config = config,
                referenceProfile = referenceProfile
            )
            val normalizedProject = ProjectCodec.normalize(refDirected)
            val directed = com.example.engine.AiStoryDirector.directAndRepair(
                project = normalizedProject,
                previousEpisode = previousEpisode
            )
            Result.success(directed.project)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Full AI production failed", e)
            Result.failure(e)
        }
    }

    override suspend fun regenerateSingleScene(
        project: CartoonProject,
        sceneIndex: Int,
        instruction: String
    ): Result<CartoonScene> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
            val target = project.scenes.getOrNull(sceneIndex)
                ?: return Result.failure(IllegalArgumentException("নির্বাচিত দৃশ্যটি পাওয়া যায়নি।"))
            val charSummary = project.characters.joinToString("\n") { "- ${it.consistencySummary}" }
            val refNote = project.references.styleProfile?.let {
                "Style/Pacing Inspiration (do NOT copy characters/plot): ${it.cameraLanguage}, lighting=${it.lightingStyle}, energy=${it.movementEnergy}."
            }.orEmpty()
            val prompt = """
                Regenerate ONLY Scene #${sceneIndex + 1} of this cartoon story. Keep all characters 100% consistent.
                Story Title: ${project.title.ifBlank { project.name }}
                Story Concept: ${project.concept}
                Existing Characters (use EXACT names only):
                $charSummary
                Previous Scene Text: ${project.scenes.getOrNull(sceneIndex - 1)?.combinedText.orEmpty()}
                Current Scene Text: ${target.combinedText}
                Next Scene Text: ${project.scenes.getOrNull(sceneIndex + 1)?.combinedText.orEmpty()}
                LOCKED STORY PLAN (DO NOT break location/cast/role unless user instruction explicitly asks): location=${target.locationId}, mood=${target.moodId}, role=${target.sceneRole}, lockedCastIds=${target.castIds.joinToString(",")}.
                $refNote
                User Instruction: ${instruction.ifBlank { "Make this scene more engaging and expressive." }}
                Language: ${project.aiConfig?.language ?: "Bangla"} (natural spoken dialogue).
            """.trimIndent()

            val (jsonStr, _) = streamWithFallback(primarySceneModel, fallbackSceneModel, prompt)
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("AI দৃশ্যটি রিজেনারেট করতে পারেনি।"))
            }
            val obj = JSONObject(stripMarkdownFences(jsonStr))
            val parsed = parseSingleScene(obj, sceneIndex + 1, project.characters, preferredLocation = target.locationId)
                .copy(id = target.id)
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Single scene regeneration failed", e)
            Result.failure(e)
        }
    }

    override suspend fun suggestDialogue(
        project: CartoonProject,
        scene: CartoonScene,
        hint: String
    ): Result<String> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
        val castNames = scene.castIds.mapNotNull { id -> project.characters.firstOrNull { it.id == id }?.name }
        val prompt = """
            Write 1 to 2 short natural spoken Bangla cartoon dialogue lines for this scene.
            Characters in scene: ${castNames.joinToString(", ")}
            Location: ${Catalogs.locationLabel(scene.locationId)} | Mood: ${Catalogs.moodLabel(scene.moodId)}
            Existing dialogue: ${scene.combinedText}
            Hint: ${hint.ifBlank { "Make it lively, warm, and natural" }}
            Output ONLY the dialogue text itself, no extra quotes or labels.
        """.trimIndent()
        val (text, _) = streamWithFallback(primaryTextModel, fallbackTextModel, prompt)
        Result.success(text.trim().ifBlank { return Result.failure(IllegalStateException("খালি উত্তর এসেছে।")) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Dialogue suggestion failed", e)
        Result.failure(e)
    }
    }

    override suspend fun suggestCharacter(
        project: CartoonProject,
        hint: String
    ): Result<CharacterProfile> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
        val existingNames = project.characters.joinToString(", ") { it.name }
        val prompt = """
            Create 1 unique cartoon character profile in strict JSON matching the schema.
            Story Concept: ${project.concept.ifBlank { project.name }}
            Existing character names (pick a DIFFERENT name): $existingNames
            User hint: ${hint.ifBlank { "Friendly memorable character suitable for a Bangla story" }}
            Use natural Bangla for name, personality, speakingStyle, and description.
        """.trimIndent()
        val (jsonStr, _) = streamWithFallback(primaryCharModel, fallbackCharModel, prompt)
        val parsed = parseSingleCharacter(JSONObject(stripMarkdownFences(jsonStr)))
        Result.success(ProjectCodec.normalizeCharacter(parsed))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Character suggestion failed", e)
        Result.failure(e)
    }
    }

    override suspend fun suggestBackgroundId(storyContext: String): Result<String> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
        val options = Catalogs.locations.joinToString(", ") { "${it.id} (${it.labelBn})" }
        val prompt = """
            Choose the single best background id from this list for the scene below.
            Options: $options
            Scene: $storyContext
            Reply with ONLY the exact id token (e.g. village, school, forest). Nothing else.
        """.trimIndent()
        val (text, _) = streamWithFallback(primaryTextModel, fallbackTextModel, prompt)
        val cleaned = text.trim().lowercase().replace(Regex("[^a-z]"), "")
        val match = locationIds.firstOrNull { it == cleaned }
            ?: locationIds.sortedByDescending { it.length }.firstOrNull { cleaned.contains(it) }
        if (match == null) {
            Result.failure(IllegalStateException("AI থেকে পরিচিত কোনো পটভূমি পাওয়া যায়নি।"))
        } else {
            Result.success(match)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Background suggestion failed", e)
        Result.failure(e)
    }
    }

    override suspend fun generateYoutubeMetadata(project: CartoonProject): Result<String> {
        ensureFirebaseReady().onFailure { return Result.failure(it) }
        return try {
        val scriptSnippet = ProjectCodec.buildStoryText(project).take(2000)
        val prompt = """
            এই বাংলা কার্টুন গল্পটির জন্য ইউটিউব ও ফেসবুকের উপযোগী:
            ১) ৩টি আকর্ষণীয় শিরোনাম (ক্লিকবেইট ছাড়া)
            ২) ১টি সংক্ষিপ্ত বর্ণনা
            ৩) ৫টি হ্যাশট্যাগ
            ৪) ১০টি সার্চ ট্যাগ
            সহজ ও স্বাভাবিক বাংলায় লেখো।

            গল্প ও সংলাপ:
            $scriptSnippet
        """.trimIndent()
        val (text, _) = streamWithFallback(primaryTextModel, fallbackTextModel, prompt)
        val trimmed = text.trim()
        if (trimmed.isBlank()) {
            Result.failure(IllegalStateException("AI খালি মেটাডেটা দিয়েছে। আবার চেষ্টা করুন।"))
        } else {
            Result.success(trimmed)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Metadata generation failed", e)
        Result.failure(e)
    }
    }

    private fun parseCharacters(arr: JSONArray?): List<CharacterProfile> {
        if (arr == null || arr.length() == 0) return listOf(Catalogs.readyCharacters[0].copy(id = newId("ch")))
        val parsed = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { parseSingleCharacter(it) }
        }.ifEmpty { listOf(Catalogs.readyCharacters[0].copy(id = newId("ch"))) }
        val usedVoiceIds = mutableSetOf<String>()
        return parsed.map { ch ->
            val uniqueVid = com.example.engine.VoiceProfileResolver.resolveUniqueVoiceId(ch, usedVoiceIds)
            usedVoiceIds += uniqueVid
            if (uniqueVid == ch.voiceId) ch else ch.copy(voiceId = uniqueVid)
        }
    }

    private fun parseSingleCharacter(o: JSONObject): CharacterProfile {
        val rawVoiceType = o.optString("voiceType", "").trim().lowercase()
        val accArr = o.optJSONArray("accessories")
        val accessories = if (accArr != null) {
            (0 until accArr.length()).mapNotNull { accArr.optString(it).takeIf(String::isNotBlank) }
        } else emptyList()
        val draft = CharacterProfile(
            id = newId("ch"),
            name = o.optString("name", "চরিত্র").take(40),
            age = o.optInt("age", 25).coerceIn(1, 110),
            gender = o.optString("gender", "unspecified"),
            species = o.optString("species", "human"),
            personality = o.optString("personality", ""),
            bodyType = o.optDouble("bodyType", 1.0).toFloat().let { if (it.isFinite()) it.coerceIn(0.75f, 1.35f) else 1.0f },
            heightScale = o.optDouble("heightScale", 1.0).toFloat().let { if (it.isFinite()) it.coerceIn(0.6f, 1.25f) else 1.0f },
            hairStyle = o.optString("hairStyle", "short"),
            hairColorHex = o.optString("hairColorHex", "#222222"),
            skinColorHex = o.optString("skinColorHex", "#E0AC82"),
            outfitType = o.optString("outfitType", "casual"),
            shirtColorHex = o.optString("shirtColorHex", "#2E9B5F"),
            pantsColorHex = o.optString("pantsColorHex", "#3B4A6B"),
            accessories = accessories,
            handItem = o.optString("handItem", "none"),
            voiceType = rawVoiceType.ifBlank { "auto" },
            speakingStyle = o.optString("speakingStyle", "স্বাভাবিক"),
            description = o.optString("description", "")
        )
        val band = com.example.engine.VoiceProfileResolver.resolveAgeBand(draft)
        val resolvedVoiceType = when {
            rawVoiceType in setOf("male", "female", "child", "elder", "funny", "dramatic") -> rawVoiceType
            else -> band.baseVoiceType
        }
        val profile = com.example.engine.VoiceProfileResolver.resolveProfile(
            draft.copy(voiceType = resolvedVoiceType)
        )
        return draft.copy(
            voiceType = resolvedVoiceType,
            voiceId = profile.voiceId,
            voicePitch = profile.pitch,
            voiceSpeed = profile.speed
        )
    }

    private fun parseScenes(
        arr: JSONArray?,
        chars: List<CharacterProfile>,
        preferredLocation: String = ""
    ): List<CartoonScene> {
        if (arr == null || arr.length() == 0) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { parseSingleScene(it, i + 1, chars, preferredLocation) }
        }
    }

    private fun resolveValidatedLocationId(rawId: String, preferredLocation: String): String {
        val clean = rawId.trim().lowercase()
        if (clean in locationIds) return clean
        val mapped = when (clean) {
            "forest", "jungle", "woods" -> "sundarban"
            "bedroom", "house", "home", "indoor", "living_room" -> "room"
            "sea", "ocean", "beach", "coast" -> "coxs"
            "mountain", "hill", "hills" -> "bandarban"
            "farm", "field", "paddy" -> "rangpur"
            "shop", "bazaar", "store" -> "market"
            "bridge" -> "mymen"
            "canal" -> "barishal"
            "class", "lecture" -> "classroom"
            "laboratory", "science_lab" -> "lab"
            "roof", "terrace" -> "rooftop"
            "cave", "tunnel" -> "underground"
            "dimension", "magic_door" -> "portal"
            "stars", "telescope" -> "observatory"
            else -> null
        }
        if (mapped != null && mapped in locationIds) return mapped
        val pref = preferredLocation.trim().lowercase()
        if (pref.isNotBlank() && pref != "ai_decide" && pref in locationIds) {
            Log.w(TAG, "Unknown AI locationId '$rawId'; using requested preferred location '$pref'")
            return pref
        }
        Log.w(TAG, "Unknown AI locationId '$rawId' with no valid preference; keeping default 'village' for audit")
        return "village"
    }

    private fun parseSingleScene(
        o: JSONObject,
        number: Int,
        chars: List<CharacterProfile>,
        preferredLocation: String = ""
    ): CartoonScene {
        val dlArr = o.optJSONArray("dialogues")
        val dialogues = if (dlArr != null) {
            (0 until dlArr.length()).mapNotNull { i ->
                val d = dlArr.optJSONObject(i) ?: return@mapNotNull null
                val spName = d.optString("speakerName")
                val matched = findCharacterByName(chars, spName)
                val unmatchedNote = if (matched == null && spName.isNotBlank()) {
                    Log.w(TAG, "Unmatched AI speakerName '$spName' in scene $number; recording mismatch instead of silently hiding it")
                    "AI বক্তা '$spName' কোনো চরিত্রের সাথে মেলেনি"
                } else ""
                val speaker = matched ?: chars.first()
                val text = d.optString("text").trim()
                if (text.isBlank()) return@mapNotNull null
                val rawEmotion = d.optString("emotion", "neutral").trim()
                val normEmotion = com.example.engine.VoiceProfileResolver.resolveEmotion(rawEmotion).let {
                    if (it == com.example.engine.VoiceEmotion.NORMAL) "neutral" else it.id
                }
                DialogueLine(
                    id = newId("dl"),
                    speakerId = speaker.id,
                    text = text,
                    emotion = normEmotion,
                    voiceType = speaker.voiceType,
                    voiceId = speaker.voiceId,
                    speed = speaker.voiceSpeed,
                    pitch = speaker.voicePitch,
                    pauseAfterSec = d.optDouble("pauseAfterSec", 0.25).toFloat().let { if (it.isFinite()) it.coerceIn(0.1f, 2f) else 0.25f },
                    unmatchedSpeakerNote = unmatchedNote
                )
            }
        } else emptyList()

        val castArr = o.optJSONArray("castNames")
        val castIds = mutableListOf<String>()
        if (castArr != null) {
            for (i in 0 until castArr.length()) {
                val nm = castArr.optString(i)
                findCharacterByName(chars, nm)?.id?.let {
                    if (it !in castIds) castIds.add(it)
                }
            }
        }
        dialogues.forEach { if (it.speakerId !in castIds) castIds.add(it.speakerId) }
        if (castIds.isEmpty()) castIds.addAll(chars.take(2).map { it.id })

        val primarySpeakerId = dialogues.firstOrNull()?.speakerId ?: castIds.first()
        val action = o.optString("primaryAction", "talk")
        val startX = mutableMapOf<String, Float>()
        val endX = mutableMapOf<String, Float>()
        if (action == "walk" || action == "run" || action == "ride") {
            startX[primarySpeakerId] = 0.22f
            endX[primarySpeakerId] = 0.78f
        } else {
            castIds.forEachIndexed { idx, id ->
                startX[id] = ((idx + 1f) / (castIds.size + 1f)).coerceIn(0.18f, 0.82f)
            }
        }

        val rawAngle = o.optString("cameraAngle", "wide")
        val rawMove = o.optString("cameraMovement", "")
        val resolvedMove = rawMove.ifBlank {
            when {
                action in setOf("walk", "run", "ride") -> "tracking"
                rawAngle in setOf("closeup", "extreme_closeup") -> "dolly_in"
                else -> "static"
            }
        }
        val calloutArr = o.optJSONArray("visualCallouts")
        val visualCallouts = if (calloutArr != null) {
            (0 until calloutArr.length()).mapNotNull { i ->
                val c = calloutArr.optJSONObject(i) ?: return@mapNotNull null
                VisualCallout(
                    id = newId("vc"),
                    kind = c.optString("kind", "arrow"),
                    fromX = finiteIn(c.optDouble("fromX", 0.25), 0.05f, 0.95f, 0.25f),
                    fromY = finiteIn(c.optDouble("fromY", 0.45), 0.08f, 0.88f, 0.45f),
                    toX = finiteIn(c.optDouble("toX", 0.72), 0.05f, 0.95f, 0.72f),
                    toY = finiteIn(c.optDouble("toY", 0.45), 0.08f, 0.88f, 0.45f),
                    colorHex = c.optString("colorHex", "#FFD54F"),
                    labelText = c.optString("labelText", "").take(48),
                    animated = true
                )
            }.take(6)
        } else emptyList()

        val boardObj = o.optJSONObject("board")
        val board = boardObj?.takeIf {
            it.optString("title").isNotBlank() || it.optString("leftTitle").isNotBlank() || it.optString("rightTitle").isNotBlank()
        }?.let {
            BoardComparison(
                title = it.optString("title", "").take(60),
                leftTitle = it.optString("leftTitle", "").take(36),
                leftDetail = it.optString("leftDetail", "").take(90),
                leftOk = it.optBoolean("leftOk", false),
                rightTitle = it.optString("rightTitle", "").take(36),
                rightDetail = it.optString("rightDetail", "").take(90),
                rightOk = it.optBoolean("rightOk", true),
                analogyCaption = it.optString("analogyCaption", "").take(110)
            )
        }

        val resolvedLoc = resolveValidatedLocationId(o.optString("locationId", ""), preferredLocation)
        val rawMood = o.optString("moodId", "noon").trim().lowercase()
        val resolvedMood = if (rawMood in moodIds) rawMood else "noon"
        val rawLight = o.optString("lighting", "natural").trim().lowercase()
        val resolvedLight = if (rawLight in lightingIds) rawLight else "natural"
        val resolvedAction = if (action in animIds) action else "talk"
        val resolvedAngle = if (rawAngle in camAngleIds) rawAngle else "wide"
        val validatedMove = if (resolvedMove in camMoveIds) resolvedMove else "static"
        val rawTrans = o.optString("transition", "none").trim().lowercase()
        val resolvedTrans = if (rawTrans in transitionIds) rawTrans else "none"
        val rawSfx = o.optString("sfxId", "none").trim().lowercase()
        val resolvedSfx = if (rawSfx in sfxIds) rawSfx else "none"
        val rawBgm = o.optString("bgmMood", "none").trim().lowercase()
        val resolvedBgm = if (rawBgm in bgmIds) rawBgm else "none"
        val rawAmb = o.optString("ambientSound", "none").trim().lowercase()
        val resolvedAmb = if (rawAmb in ambientIds) rawAmb else "none"
        val rawRole = o.optString("sceneRole", "setup").trim().lowercase().ifBlank { "setup" }
        val rawNarMode = o.optString("narrationMode", "dialogue").trim().lowercase().ifBlank { "dialogue" }
        val resolvedNarMode = if (rawNarMode in setOf("dialogue", "narration", "mixed", "silent_visual")) rawNarMode else "dialogue"

        return CartoonScene(
            id = newId("sc"),
            sceneNumber = number,
            title = o.optString("title", "দৃশ্য $number"),
            durationOverrideSec = o.optDouble("durationSec", 0.0).toFloat().let { if (it.isFinite() && it >= 2f) it.coerceAtMost(600f) else 0f },
            locationId = resolvedLoc,
            moodId = resolvedMood,
            lighting = resolvedLight,
            castIds = castIds,
            charStartX = startX,
            charEndX = endX,
            primarySpeakerId = primarySpeakerId,
            primaryAction = resolvedAction,
            dialogues = dialogues,
            cameraAngle = resolvedAngle,
            cameraMovement = validatedMove,
            transition = resolvedTrans,
            sfxId = resolvedSfx,
            bgmMood = resolvedBgm,
            ambientSound = resolvedAmb,
            sceneRole = rawRole,
            narrationMode = resolvedNarMode,
            signboardText = o.optString("signboardText", "").take(64),
            pipZoomLabel = o.optString("pipZoomLabel", "").take(48),
            pipZoomTarget = o.optString("pipZoomTarget", "").take(36),
            overlayBadgeText = o.optString("overlayBadgeText", "").take(48),
            visualCallouts = visualCallouts,
            board = board
        )
    }

    companion object {
        const val USER_FRIENDLY_FIREBASE_INIT_ERROR =
            "AI সার্ভিস চালু হয়নি। অ্যাপটি বন্ধ করে আবার খুলুন এবং ইন্টারনেট সংযোগ পরীক্ষা করুন।"

        fun mapUserFacingAiError(error: Throwable): String {
            val raw = error.message.orEmpty()
            val lower = raw.lowercase()
            return when {
                raw == USER_FRIENDLY_FIREBASE_INIT_ERROR -> USER_FRIENDLY_FIREBASE_INIT_ERROR
                "default firebaseapp is not initialized" in lower ||
                    "firebaseapp.initializeapp" in lower ||
                    "firebaseapp" in lower && "not initialized" in lower -> {
                    Log.e(TAG, "Raw Firebase initialization error suppressed from UI: $raw", error)
                    USER_FRIENDLY_FIREBASE_INIT_ERROR
                }
                "app check" in lower || "403" in lower -> {
                    "AI নিরাপত্তা যাচাই (App Check) সম্পন্ন হয়নি। কিছুক্ষণ পর আবার চেষ্টা করুন অথবা অ্যাপটি আপডেট করুন।"
                }
                error is RequestTimeoutException || error is TimeoutCancellationException || "timeout" in lower || "deadline exceeded" in lower -> {
                    "AI সার্ভার থেকে উত্তর আসতে বেশি সময় লেগেছে। অনুগ্রহ করে আবার চেষ্টা করুন।"
                }
                error is QuotaExceededException || "429" in lower || "quota" in lower || "resource exhausted" in lower || "resource_exhausted" in lower -> {
                    "AI সার্ভিসে এখন অতিরিক্ত চাপ রয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন।"
                }
                error is java.net.UnknownHostException || "unable to resolve host" in lower || "network" in lower -> {
                    "ইন্টারনেট সংযোগ পাওয়া যায়নি। সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।"
                }
                raw.isBlank() || raw.contains("Exception") || raw.contains("com.aistudio.") || raw.contains("com.google.firebase") -> {
                    Log.e(TAG, "Raw internal AI error suppressed from UI: $raw", error)
                    "AI সার্ভিসের সাথে সংযোগ করা যায়নি। অনুগ্রহ করে আবার চেষ্টা করুন।"
                }
                else -> raw.take(220)
            }
        }

        private val MULTI_WS_REGEX = Regex("\\s+")
        private val MARKDOWN_FENCE_REGEX = Regex("^\\s*```(?:json)?\\s*\\n?([\\s\\S]*?)\\n?```\\s*$", RegexOption.IGNORE_CASE)
        private val PAREN_ANNOTATION_REGEX = Regex("\\([^)]*\\)|\\[[^]]*]")
        private val TRAILING_PUNCT_REGEX = Regex("[.,:;!?।]+$")

        internal fun stripMarkdownFences(raw: String): String {
            val trimmed = raw.trim()
            val match = MARKDOWN_FENCE_REGEX.matchEntire(trimmed)
            if (match != null) return match.groupValues[1].trim()
            // Extract outer JSON object slice if surrounded by accidental preamble/epilogue prose
            val firstBrace = trimmed.indexOf('{')
            val lastBrace = trimmed.lastIndexOf('}')
            return if (firstBrace >= 0 && lastBrace > firstBrace) {
                trimmed.substring(firstBrace, lastBrace + 1).trim()
            } else {
                trimmed
            }
        }

        internal fun finiteIn(value: Double, min: Float, max: Float, fallback: Float): Float {
            val f = value.toFloat()
            return if (f.isFinite()) f.coerceIn(min, max) else fallback
        }

        private fun normalizeCharacterKey(raw: String): String {
            val stripped = PAREN_ANNOTATION_REGEX.replace(raw, " ")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace("\u09AF\u09BC", "\u09DF") // য + ় -> য়
                .replace("\u09A1\u09BC", "\u09DC") // ড + ় -> ড়
                .replace("\u09A2\u09BC", "\u09DD") // ঢ + ় -> ঢ়
                .trim()
                .replace(MULTI_WS_REGEX, " ")
                .replace(TRAILING_PUNCT_REGEX, "")
                .lowercase()
            return stripped
        }

        internal fun findCharacterByName(chars: List<CharacterProfile>, rawName: String): CharacterProfile? {
            val clean = normalizeCharacterKey(rawName)
            if (clean.isEmpty()) return null
            chars.firstOrNull { normalizeCharacterKey(it.name) == clean }?.let { return it }
            if (clean.length >= 2) {
                val partial = chars.filter {
                    val cName = normalizeCharacterKey(it.name)
                    cName.isNotEmpty() && (cName.contains(clean) || clean.contains(cName))
                }
                if (partial.size == 1) return partial.first()
            }
            return null
        }

        /**
         * Ensures an analyzed ReferenceStyleProfile genuinely influences camera dynamics,
         * lighting atmosphere, pacing, and transitions while strictly preserving explicit
         * user instructions and style choices.
         */
        fun applyReferenceProfilePostProcess(
            project: CartoonProject,
            config: AiModeConfig,
            referenceProfile: ReferenceStyleProfile?
        ): CartoonProject {
            if (referenceProfile == null) return project

            val validStyles = Catalogs.visualStyles.map { it.id }.toSet()
            val validLighting = Catalogs.lightingOptions.map { it.id }.toSet()
            val resolvedStyle = if (config.visualStyle == "cartoon2d" && referenceProfile.visualStyleHint in validStyles) {
                referenceProfile.visualStyleHint
            } else {
                config.visualStyle
            }
            val speedFactor = when (referenceProfile.pacing) {
                "fast" -> 0.068f
                "calm" -> 0.095f
                else -> project.settings.secondsPerChar
            }
            val refLight = referenceProfile.lightingStyle.takeIf { it in validLighting && it != "natural" }
            val dynamicAngles = listOf("establishing", "front_track", "medium", "side_track", "closeup", "action")
            val dynamicMoves = listOf("tracking", "dolly_in", "follow", "pan_right", "dolly_out", "orbit")

            val upgradedScenes = project.scenes.mapIndexed { idx, sc ->
                val upgradedMove = if (sc.cameraMovement == "static" && referenceProfile.movementEnergy != "calm") {
                    dynamicMoves[idx % dynamicMoves.size]
                } else sc.cameraMovement
                val upgradedAngle = if (sc.cameraAngle == "wide" && referenceProfile.movementEnergy == "energetic" && idx > 0) {
                    dynamicAngles[idx % dynamicAngles.size]
                } else sc.cameraAngle
                val upgradedLight = if (sc.lighting == "natural" && refLight != null) refLight else sc.lighting
                val upgradedTransition = if (sc.transition == "none" && idx > 0) {
                    if (referenceProfile.pacing == "fast") "slide" else "crossfade"
                } else sc.transition
                sc.copy(
                    cameraAngle = upgradedAngle,
                    cameraMovement = upgradedMove,
                    lighting = upgradedLight,
                    transition = upgradedTransition
                )
            }

            return project.copy(
                scenes = upgradedScenes,
                settings = project.settings.copy(
                    visualStyle = resolvedStyle,
                    secondsPerChar = speedFactor
                )
            )
        }
    }

    private fun buildScriptFromScenes(scenes: List<CartoonScene>, chars: List<CharacterProfile>): String {
        val map = chars.associateBy { it.id }
        return buildString {
            scenes.forEach { s ->
                appendLine("# ${Catalogs.locationLabel(s.locationId)} | ${Catalogs.moodLabel(s.moodId)}")
                s.dialogues.forEach { d ->
                    appendLine("${map[d.speakerId]?.name ?: "চরিত্র"} (${d.emotion}): ${d.text}")
                }
            }
        }.trim()
    }
}
