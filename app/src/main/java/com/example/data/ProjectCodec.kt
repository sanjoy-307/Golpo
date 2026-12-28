package com.example.data

import com.example.domain.BoardComparison
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.domain.SeriesInfo
import com.example.domain.StickerItem
import com.example.domain.VisualCallout
import com.example.domain.newId
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.Locale

object ProjectCodec {
    private val hexRegex = Regex("^#[0-9A-Fa-f]{6}$")
    private val validLocations = Catalogs.locations.map { it.id }.toSet()
    private val validMoods = Catalogs.moods.map { it.id }.toSet()
    private val validAnimations = Catalogs.animations.map { it.id }.toSet()
    private val validCameraAngles = Catalogs.cameraAngles.map { it.id }.toSet()
    private val validCameraMoves = Catalogs.cameraMovements.map { it.id }.toSet()
    private val validTransitions = Catalogs.transitions.map { it.id }.toSet()
    private val validFilters = Catalogs.filters.map { it.id }.toSet()
    private val validLighting = Catalogs.lightingOptions.map { it.id }.toSet()
    private val validHairStyles = Catalogs.hairStyles.map { it.id }.toSet()
    private val validOutfits = Catalogs.outfits.map { it.id }.toSet()
    private val validItems = Catalogs.handItems.map { it.id }.toSet()
    private val validSfx = Catalogs.sfxList.map { it.id }.toSet()
    private val validBgm = Catalogs.bgmMoods.map { it.id }.toSet()
    private val validAmbient = Catalogs.ambientSounds.map { it.id }.toSet()
    private val validStyles = Catalogs.visualStyles.map { it.id }.toSet()
    private val validProductionFormats = Catalogs.productionFormats.map { it.id }.toSet()
    private val validEmotions = Catalogs.emotions.map { it.id }.toSet()
    private val validVoices = Catalogs.voiceStyles.map { it.id }.toSet()
    private val validGenders = setOf("male", "female", "child", "other", "unspecified")
    private val validSpecies = setOf("human", "cartoon", "animal", "fantasy", "robot", "creature", "monster", "humanoid")
    private val validProps = Catalogs.props.map { it.id }.toSet()
    private val validAccessories = setOf("glasses", "mustache", "beard", "hat", "scarf")
    private val validSceneRoles = Catalogs.sceneRoles.map { it.id }.toSet()
    private val validNarrationModes = setOf("dialogue", "narration", "mixed", "silent_visual")
    private val validCalloutKinds = setOf("arrow", "label", "pulse", "divider")
    private val validStructures = Catalogs.narrativeStructures.map { it.id }.toSet()
    private val validStorytellerModes = Catalogs.storytellerModes.map { it.id }.toSet()
    private val validArcStages = setOf("intro", "rising", "climax", "twist", "resolution", "cliffhanger")

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val projectAdapter by lazy { moshi.adapter(CartoonProject::class.java).indent("  ") }
    private val characterAdapter by lazy { moshi.adapter(CharacterProfile::class.java).indent("  ") }
    private val characterListAdapter by lazy {
        val type = com.squareup.moshi.Types.newParameterizedType(List::class.java, CharacterProfile::class.java)
        moshi.adapter<List<CharacterProfile>>(type).indent("  ")
    }
    private val sceneListAdapter by lazy {
        val type = com.squareup.moshi.Types.newParameterizedType(List::class.java, CartoonScene::class.java)
        moshi.adapter<List<CartoonScene>>(type).indent("  ")
    }

    fun toJson(project: CartoonProject): String = projectAdapter.toJson(normalize(project))

    fun fromJson(raw: String): Result<CartoonProject> = runCatching {
        val parsed = projectAdapter.fromJson(raw)
            ?: throw IllegalArgumentException("প্রজেক্ট ফাইলটি খালি বা সঠিক ফরম্যাটে নেই।")
        normalize(parsed)
    }

    fun characterToJson(character: CharacterProfile): String = characterAdapter.toJson(normalizeCharacter(character))

    fun characterFromJson(raw: String): Result<CharacterProfile> = runCatching {
        val parsed = characterAdapter.fromJson(raw)
            ?: throw IllegalArgumentException("চরিত্র ডেটা সঠিক নয়।")
        normalizeCharacter(parsed)
    }

    fun charactersSheetJson(project: CartoonProject): String =
        characterListAdapter.toJson(project.characters)

    fun scenesPlanJson(project: CartoonProject): String =
        sceneListAdapter.toJson(project.scenes)

    private fun safeHex(value: String?, fallback: String): String =
        if (value != null && hexRegex.matches(value.trim())) value.trim().uppercase(Locale.ROOT) else fallback

    private fun Float.finiteIn(min: Float, max: Float, fallback: Float): Float =
        if (isFinite()) coerceIn(min, max) else fallback

    fun sanitizeText(value: String, maxLen: Int): String = buildString {
        var i = 0
        val trimmed = value.trim()
        while (i < trimmed.length && length < maxLen) {
            val ch = trimmed[i]
            val code = ch.code
            val isBadControl = (code in 0..8) || code == 11 || code == 12 || (code in 14..31) || code == 127
            when {
                isBadControl -> { /* drop control character */ }
                ch.isHighSurrogate() -> {
                    if (i + 1 < trimmed.length && trimmed[i + 1].isLowSurrogate() && length + 2 <= maxLen) {
                        append(ch)
                        append(trimmed[i + 1])
                        i++
                    }
                    // drop lone high surrogate
                }
                ch.isLowSurrogate() -> { /* drop lone low surrogate */ }
                else -> append(ch)
            }
            i++
        }
    }.trim()

    fun isAllowedLocalPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val raw = path.trim()
        if (!raw.startsWith("/") || raw.contains('\u0000') || raw.contains("..") || raw.contains('\\')) return false
        val lower = raw.lowercase(Locale.ROOT)
        if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c") || lower.contains("%00")) return false
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("javascript:") || lower.startsWith("content://") ||
            lower.startsWith("file://")
        ) return false
        if (lower.contains("/databases/") || lower.contains("/shared_prefs/") ||
            lower.startsWith("/etc/") || lower.startsWith("/proc/") ||
            lower.startsWith("/sys/") || lower.startsWith("/system/") ||
            lower.startsWith("/root/") || lower.startsWith("/dev/") ||
            lower.startsWith("/vendor/")
        ) return false
        // Reject paths pointing inside another app's private data sandbox
        if (lower.startsWith("/data/data/") || lower.startsWith("/data/user/")) {
            val ownPkg = "com.aistudio.cartoonstudio.kzmpxr"
            if (!lower.contains("/$ownPkg/")) return false
        }
        val sensitiveExts = listOf(
            ".db", ".db-wal", ".db-shm", ".sqlite", ".keystore", ".jks", ".pem", ".key", ".env",
            ".apk", ".dex", ".jar", ".so", ".sh", ".exe", ".bat", ".ps1"
        )
        if (sensitiveExts.any { lower.endsWith(it) }) return false
        return true
    }

    fun sanitizeMediaPath(path: String?): String? =
        path?.trim()?.takeIf { it.isNotEmpty() && isAllowedLocalPath(it) }

    fun normalizeCharacter(c: CharacterProfile): CharacterProfile = c.copy(
        id = sanitizeText(c.id, 64).ifBlank { newId("ch") },
        name = sanitizeText(c.name, 40).ifBlank { "চরিত্র" },
        age = c.age.coerceIn(1, 120),
        gender = if (c.gender in validGenders) c.gender else "unspecified",
        species = if (c.species in validSpecies) c.species else "human",
        personality = sanitizeText(c.personality, 240),
        bodyType = c.bodyType.takeIf { it.isFinite() }?.coerceIn(0.65f, 1.55f) ?: 1.0f,
        heightScale = c.heightScale.takeIf { it.isFinite() }?.coerceIn(0.5f, 1.4f) ?: 1.0f,
        faceStyle = if (c.faceStyle in setOf("friendly", "serious", "cute", "wise")) c.faceStyle else "friendly",
        hairStyle = if (c.hairStyle in validHairStyles) c.hairStyle else "short",
        hairColorHex = safeHex(c.hairColorHex, "#222222"),
        skinColorHex = safeHex(c.skinColorHex, "#E0AC82"),
        outfitType = if (c.outfitType in validOutfits) c.outfitType else "casual",
        shirtColorHex = safeHex(c.shirtColorHex, "#2E9B5F"),
        pantsColorHex = safeHex(c.pantsColorHex, "#3B4A6B"),
        handItem = if (c.handItem in validItems) c.handItem else "none",
        faceDirection = if (c.faceDirection in setOf("front", "left", "right")) c.faceDirection else "front",
        voiceType = if (c.voiceType in validVoices && c.voiceType != "auto") {
            c.voiceType
        } else {
            com.example.engine.VoiceProfileResolver.resolveAgeBand(c).baseVoiceType
        },
        voiceId = sanitizeText(c.voiceId, 64).ifBlank { com.example.engine.VoiceProfileResolver.buildDeterministicVoiceId(c) },
        voicePitch = c.voicePitch.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f,
        voiceSpeed = c.voiceSpeed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f,
        speakingStyle = sanitizeText(c.speakingStyle, 80).ifBlank { "স্বাভাবিক কথ্য" },
        emotionStyle = sanitizeText(c.emotionStyle, 80).ifBlank { "আন্তরিক" },
        description = sanitizeText(c.description, 400),
        accessories = c.accessories.map { sanitizeText(it, 32).lowercase(Locale.ROOT) }.filter { it in validAccessories }.distinct().take(20),
        customImagePath = sanitizeMediaPath(c.customImagePath)
    )

    /**
     * Fixes the HTML prototype bug where `P.title` was silently dropped,
     * duplicate character IDs were unchecked, and unsafe numeric ranges leaked through.
     */
    fun normalize(project: CartoonProject): CartoonProject {
        val seenCharIds = mutableSetOf<String>()
        val usedVoiceIds = mutableSetOf<String>()
        val rawChars = project.characters.map { normalizeCharacter(it) }.map { c ->
            val uniqueIdChar = if (seenCharIds.add(c.id)) c else c.copy(id = newId("ch")).also { seenCharIds.add(it.id) }
            val uniqueVoiceId = com.example.engine.VoiceProfileResolver.resolveUniqueVoiceId(uniqueIdChar, usedVoiceIds)
            usedVoiceIds.add(uniqueVoiceId)
            if (uniqueIdChar.voiceId == uniqueVoiceId) uniqueIdChar else uniqueIdChar.copy(voiceId = uniqueVoiceId)
        }
        val chars = rawChars.ifEmpty {
            listOf(Catalogs.readyCharacters[0].copy(id = newId("ch")).let { c ->
                c.copy(voiceId = com.example.engine.VoiceProfileResolver.buildDeterministicVoiceId(c))
            })
        }
        val charIds = chars.map { it.id }.toSet()
        val charVoiceById = chars.associate { it.id to it.voiceId }
        val firstId = chars.first().id

        val settings = project.settings.let { s ->
            ProjectSettings(
                aspectRatio = if (s.aspectRatio == "16:9") "16:9" else "9:16",
                visualStyle = if (s.visualStyle in validStyles) s.visualStyle else "cartoon2d",
                renderQuality = if (s.renderQuality in setOf("fast", "good", "hd")) s.renderQuality else "good",
                secondsPerChar = s.secondsPerChar.takeIf { it.isFinite() }?.coerceIn(0.03f, 0.25f) ?: 0.08f,
                captionOn = s.captionOn,
                captionWordByWord = s.captionWordByWord,
                captionSize = s.captionSize.takeIf { it.isFinite() }?.coerceIn(14f, 40f) ?: 22f,
                captionColorHex = safeHex(s.captionColorHex, "#FFD93D"),
                captionBox = s.captionBox,
                captionY = s.captionY.takeIf { it.isFinite() }?.coerceIn(280f, 610f) ?: 578f,
                bgmMood = if (s.bgmMood in validBgm) s.bgmMood else "none",
                bgmVolume = s.bgmVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.28f,
                ambientVolume = s.ambientVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.28f,
                duckBgmOnSpeech = s.duckBgmOnSpeech,
                musicFilePath = sanitizeMediaPath(s.musicFilePath),
                musicFileVolume = s.musicFileVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.35f,
                globalVoicePath = sanitizeMediaPath(s.globalVoicePath),
                globalVoiceDurationSec = s.globalVoiceDurationSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f,
                globalVoiceVolume = s.globalVoiceVolume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
                useTtsPreview = s.useTtsPreview,
                productionFormat = if (s.productionFormat in validProductionFormats) s.productionFormat else "normal"
            )
        }

        val normalizedScenes = project.scenes.mapIndexed { idx, sc ->
            val cleanDialogues = sc.dialogues.map { dl ->
                val safeDur = dl.audioDurationSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
                val rawStart = dl.trimStartSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
                val rawEnd = dl.trimEndSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
                val safeStart = if (safeDur > 0f) rawStart.coerceAtMost((safeDur - 0.1f).coerceAtLeast(0f)) else rawStart
                val safeEnd = when {
                    rawEnd <= 0f -> 0f
                    safeDur > 0f -> rawEnd.coerceIn((safeStart + 0.1f).coerceAtMost(safeDur), safeDur)
                    else -> rawEnd.coerceAtLeast(safeStart)
                }
                val speakerMissing = dl.speakerId !in charIds
                val safeSpeakerId = if (speakerMissing) firstId else dl.speakerId
                val expectedVoiceId = charVoiceById[dl.speakerId].orEmpty()
                val rawDlVoiceId = sanitizeText(dl.voiceId, 64)
                val voiceIdMismatch = !speakerMissing && rawDlVoiceId.isNotBlank() && expectedVoiceId.isNotBlank() && rawDlVoiceId != expectedVoiceId
                val safeVoiceId = when {
                    speakerMissing -> rawDlVoiceId // Preserve original voiceId; NEVER transfer to another character!
                    rawDlVoiceId.isBlank() -> expectedVoiceId
                    else -> rawDlVoiceId
                }
                val existingNote = sanitizeText(dl.unmatchedSpeakerNote, 160)
                val finalUnmatchedNote = when {
                    existingNote.isNotBlank() -> existingNote
                    speakerMissing -> sanitizeText("বক্তা '${dl.speakerId}' প্রজেক্টে নেই — যাচাই করুন", 160)
                    voiceIdMismatch -> sanitizeText("কণ্ঠ ID '$rawDlVoiceId' বক্তা '${dl.speakerId}'-এর লক করা কণ্ঠ '$expectedVoiceId'-এর সাথে মিলছে না", 160)
                    else -> ""
                }
                val safeContext = sanitizeText(dl.deliveryContext, 24).ifBlank { "auto" }
                dl.copy(
                    id = sanitizeText(dl.id, 64).ifBlank { newId("dl") },
                    speakerId = safeSpeakerId,
                    text = sanitizeText(dl.text, 2000),
                    emotion = if (dl.emotion in validEmotions) dl.emotion else "neutral",
                    voiceType = if (speakerMissing) "auto" else dl.voiceType,
                    speed = dl.speed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f,
                    pitch = dl.pitch.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f,
                    pauseAfterSec = dl.pauseAfterSec.takeIf { it.isFinite() }?.coerceIn(0f, 5f) ?: 0.25f,
                    volume = dl.volume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1.0f,
                    audioPath = sanitizeMediaPath(dl.audioPath),
                    audioDurationSec = safeDur,
                    trimStartSec = safeStart,
                    trimEndSec = safeEnd,
                    unmatchedSpeakerNote = finalUnmatchedNote,
                    voiceId = safeVoiceId,
                    deliveryContext = safeContext
                )
            }
            val primarySpeaker = when {
                sc.primarySpeakerId in charIds -> sc.primarySpeakerId
                cleanDialogues.isNotEmpty() -> cleanDialogues.first().speakerId
                else -> firstId
            }
            val cleanCast = sc.castIds.filter { it in charIds }.distinct().toMutableList().apply {
                if (isEmpty()) addAll(chars.take(2).map { it.id })
                if (primarySpeaker !in this) add(primarySpeaker)
                cleanDialogues.forEach { if (it.speakerId !in this) add(it.speakerId) }
            }
            sc.copy(
                id = sanitizeText(sc.id, 64).ifBlank { newId("sc") },
                sceneNumber = idx + 1,
                title = sanitizeText(sc.title, 100),
                durationOverrideSec = sc.durationOverrideSec.takeIf { it.isFinite() }?.coerceIn(0f, 600f) ?: 0f,
                locationId = if (sc.locationId in validLocations) sc.locationId else "village",
                moodId = if (sc.moodId in validMoods) sc.moodId else "noon",
                customBgImagePath = sanitizeMediaPath(sc.customBgImagePath),
                props = sc.props.map { it.trim().lowercase(Locale.ROOT) }.filter { it in validProps }.distinct().take(12),
                castIds = cleanCast,
                charStartX = sc.charStartX.filterKeys { it in charIds }.mapValues { it.value.finiteIn(0.05f, 0.95f, 0.5f) },
                charEndX = sc.charEndX.filterKeys { it in charIds }.mapValues { it.value.finiteIn(0.05f, 0.95f, 0.5f) },
                charDepthY = sc.charDepthY.filterKeys { it in charIds }.mapValues { it.value.finiteIn(0f, 1f, 0.5f) },
                charPoses = sc.charPoses.filterKeys { it in charIds }.filterValues { it in validAnimations },
                primarySpeakerId = primarySpeaker,
                primaryAction = if (sc.primaryAction in validAnimations) sc.primaryAction else "talk",
                dialogues = cleanDialogues,
                cameraAngle = if (sc.cameraAngle in validCameraAngles) sc.cameraAngle else "wide",
                cameraMovement = if (sc.cameraMovement in validCameraMoves) sc.cameraMovement else "static",
                cameraZoom = sc.cameraZoom.takeIf { it.isFinite() }?.coerceIn(1.0f, 2.2f) ?: 1.0f,
                cameraPanX = sc.cameraPanX.takeIf { it.isFinite() }?.coerceIn(-80f, 80f) ?: 0f,
                transition = if (sc.transition in validTransitions) sc.transition else "none",
                filter = if (sc.filter in validFilters) sc.filter else "none",
                lighting = if (sc.lighting in validLighting) sc.lighting else "natural",
                sfxId = if (sc.sfxId in validSfx) sc.sfxId else "none",
                bgmMood = if (sc.bgmMood in validBgm) sc.bgmMood else "none",
                ambientSound = if (sc.ambientSound in validAmbient) sc.ambientSound else "none",
                captionColorHex = if (sc.captionColorHex.isNotBlank()) safeHex(sc.captionColorHex, "") else "",
                captionOffsetY = sc.captionOffsetY.takeIf { it.isFinite() }?.coerceIn(0f, 620f) ?: 0f,
                stickers = sc.stickers.take(40).map { st ->
                    StickerItem(
                        id = sanitizeText(st.id, 64).ifBlank { newId("stk") },
                        emoji = sanitizeText(st.emoji, 8),
                        x = st.x.finiteIn(0.02f, 0.98f, 0.5f),
                        y = st.y.finiteIn(0.02f, 0.98f, 0.3f),
                        size = st.size.finiteIn(18f, 140f, 54f)
                    )
                },
                sceneRole = if (sc.sceneRole in validSceneRoles) sc.sceneRole else "story",
                narrationMode = if (sc.narrationMode in validNarrationModes) sc.narrationMode else "dialogue",
                signboardText = sanitizeText(sc.signboardText, 60),
                visualCallouts = sc.visualCallouts.take(8).map { cal ->
                    VisualCallout(
                        id = sanitizeText(cal.id, 64).ifBlank { newId("cal") },
                        kind = if (cal.kind in validCalloutKinds) cal.kind else "arrow",
                        fromX = cal.fromX.finiteIn(0.02f, 0.98f, 0.25f),
                        fromY = cal.fromY.finiteIn(0.05f, 0.95f, 0.45f),
                        toX = cal.toX.finiteIn(0.02f, 0.98f, 0.75f),
                        toY = cal.toY.finiteIn(0.05f, 0.95f, 0.45f),
                        colorHex = safeHex(cal.colorHex, "#FFD93D"),
                        labelText = sanitizeText(cal.labelText, 48),
                        animated = cal.animated
                    )
                },
                board = sc.board?.let { b ->
                    BoardComparison(
                        title = sanitizeText(b.title, 80),
                        leftTitle = sanitizeText(b.leftTitle, 40),
                        leftDetail = sanitizeText(b.leftDetail, 140),
                        leftOk = b.leftOk,
                        rightTitle = sanitizeText(b.rightTitle, 40),
                        rightDetail = sanitizeText(b.rightDetail, 140),
                        rightOk = b.rightOk,
                        analogyCaption = sanitizeText(b.analogyCaption, 100)
                    )
                },
                pipZoomLabel = sanitizeText(sc.pipZoomLabel, 48),
                pipZoomTarget = sanitizeText(sc.pipZoomTarget, 40),
                overlayBadgeText = sanitizeText(sc.overlayBadgeText, 48)
            )
        }

        val safeAiConfig = project.aiConfig?.let { ac ->
            ac.copy(
                storyIdea = sanitizeText(ac.storyIdea, 3000),
                storyLengthMinutes = ac.storyLengthMinutes.finiteIn(0.5f, 15f, 2f),
                customStoryType = sanitizeText(ac.customStoryType, 80),
                mainCharacterName = sanitizeText(ac.mainCharacterName, 60),
                characterCount = ac.characterCount.coerceIn(0, 10),
                referenceNotes = sanitizeText(ac.referenceNotes, 500),
                continueSeriesId = sanitizeText(ac.continueSeriesId, 64),
                episodeNumber = ac.episodeNumber.coerceIn(1, 999),
                narrativeStructure = if (ac.narrativeStructure in validStructures) ac.narrativeStructure else "auto",
                storytellerMode = if (ac.storytellerMode in validStorytellerModes) ac.storytellerMode else "auto",
                productionFormat = if (ac.productionFormat in validProductionFormats) ac.productionFormat else "normal",
                requestedCastSpecs = ac.requestedCastSpecs.map { sanitizeText(it, 32) }.filter { it.isNotBlank() }.take(10)
            )
        }

        val safeSeries = project.series?.let { sr ->
            SeriesInfo(
                seriesId = sanitizeText(sr.seriesId, 64),
                seriesTitle = sanitizeText(sr.seriesTitle, 100),
                episodeNumber = sr.episodeNumber.coerceIn(1, 999),
                previousEpisodeId = sanitizeText(sr.previousEpisodeId, 64),
                previousEpisodeSummary = sanitizeText(sr.previousEpisodeSummary, 600),
                unresolvedThreads = sr.unresolvedThreads.map { sanitizeText(it, 160) }.filter { it.isNotBlank() }.distinct().take(10),
                worldBible = sanitizeText(sr.worldBible, 800),
                storyArcStage = if (sr.storyArcStage in validArcStages) sr.storyArcStage else "intro",
                isStandalone = sr.isStandalone,
                lockedCharacterIds = sr.lockedCharacterIds.map { sanitizeText(it, 64) }.filter { it.isNotBlank() }.distinct().take(20),
                relationships = sr.relationships.map { sanitizeText(it, 160) }.filter { it.isNotBlank() }.distinct().take(16),
                importantObjects = sr.importantObjects.map { sanitizeText(it, 80) }.filter { it.isNotBlank() }.distinct().take(20),
                locationsVisited = sr.locationsVisited.map { sanitizeText(it, 64) }.filter { it.isNotBlank() }.distinct().take(24),
                previousEndingSummary = sanitizeText(sr.previousEndingSummary, 300),
                timelineNote = sanitizeText(sr.timelineNote, 240)
            )
        }

        return project.copy(
            id = sanitizeText(project.id, 64).ifBlank { newId("proj") },
            name = sanitizeText(project.name, 60).ifBlank { "নতুন কার্টুন গল্প" },
            title = sanitizeText(project.title, 100), // Preserved! (Fixes HTML prototype bug)
            concept = sanitizeText(project.concept, 1000),
            fullStory = sanitizeText(project.fullStory, 12000),
            moralOrEnding = sanitizeText(project.moralOrEnding, 500),
            defaultLocationId = if (project.defaultLocationId in validLocations) project.defaultLocationId else "village",
            defaultMoodId = if (project.defaultMoodId in validMoods) project.defaultMoodId else "noon",
            characters = chars,
            scenes = normalizedScenes,
            settings = settings,
            aiConfig = safeAiConfig,
            references = project.references.copy(
                referenceVideoPath = sanitizeMediaPath(project.references.referenceVideoPath),
                referenceVideoName = sanitizeText(project.references.referenceVideoName, 120),
                styleImagePath = sanitizeMediaPath(project.references.styleImagePath),
                styleImageName = sanitizeText(project.references.styleImageName, 120),
                customFontPath = sanitizeMediaPath(project.references.customFontPath),
                customFontName = sanitizeText(project.references.customFontName, 120)
            ),
            series = safeSeries,
            sourceMode = if (project.sourceMode == "ai") "ai" else "manual",
            language = project.language.trim().ifBlank { "Bangla" }.take(24),
            lastExportedVideoPath = sanitizeMediaPath(project.lastExportedVideoPath).orEmpty(),
            lastExportedAtMs = project.lastExportedAtMs.coerceAtLeast(0L),
            lastThumbnailPath = sanitizeMediaPath(project.lastThumbnailPath).orEmpty(),
            lastQualityScore = if (project.lastQualityScore in -1..100) project.lastQualityScore else -1,
            exportStatus = if (project.exportStatus in setOf("draft", "exported", "failed", "missing_media")) project.exportStatus else "draft"
        )
    }

    /** Deep-copies a scene cleanly so stickers, poses, dialogues never share references. */
    fun deepCopyScene(scene: CartoonScene, newSceneNumber: Int = scene.sceneNumber): CartoonScene =
        scene.copy(
            id = newId("sc"),
            sceneNumber = newSceneNumber,
            props = scene.props.toList(),
            castIds = scene.castIds.toList(),
            charStartX = scene.charStartX.toMap(),
            charEndX = scene.charEndX.toMap(),
            charDepthY = scene.charDepthY.toMap(),
            charPoses = scene.charPoses.toMap(),
            dialogues = scene.dialogues.map { it.copy(id = newId("dl")) },
            stickers = scene.stickers.map { it.copy(id = newId("stk")) },
            visualCallouts = scene.visualCallouts.map { it.copy(id = newId("cal")) },
            board = scene.board?.copy()
        )

    fun buildSrt(project: CartoonProject): String {
        val charMap = project.characters.associateBy { it.id }
        val sb = StringBuilder()
        var cursor = 0f
        var index = 1
        project.scenes.forEach { scene ->
            val dur = scene.effectiveDurationSec(project.settings.secondsPerChar)
            val windows = scene.computeDialogueWindows(dur)
            if (windows.isNotEmpty()) {
                val sceneEnd = cursor + dur
                windows.forEachIndexed { wi, w ->
                    val text = w.line.text.trim()
                    if (text.isNotBlank()) {
                        val spk = charMap[w.line.speakerId]?.name
                        val start = (cursor + w.startSec).coerceIn(cursor, (sceneEnd - 0.05f).coerceAtLeast(cursor))
                        val nextStart = windows.getOrNull(wi + 1)?.let { (cursor + it.startSec - 0.02f) } ?: sceneEnd
                        val maxEnd = minOf(sceneEnd, nextStart).coerceAtLeast(start + 0.05f)
                        val end = (cursor + w.speechEndSec).coerceIn(start + 0.05f, maxEnd)
                        sb.append(index++).append('\n')
                        sb.append(formatSrtTime(start)).append(" --> ").append(formatSrtTime(end)).append('\n')
                        if (!spk.isNullOrBlank()) sb.append(spk).append(": ")
                        sb.append(text).append("\n\n")
                    }
                }
            }
            cursor += dur
        }
        return sb.toString()
    }

    fun buildStoryText(project: CartoonProject): String {
        val charMap = project.characters.associateBy { it.id }
        return buildString {
            val heading = project.title.ifBlank { project.name }
            appendLine("শিরোনাম: $heading")
            if (project.name.isNotBlank() && project.name != heading) {
                appendLine("প্রজেক্ট: ${project.name}")
            }
            if (project.concept.isNotBlank()) {
                appendLine()
                appendLine("ধারণা: ${project.concept}")
            }
            if (project.fullStory.isNotBlank()) {
                appendLine()
                appendLine("সম্পূর্ণ গল্প:")
                appendLine(project.fullStory)
            }
            appendLine()
            appendLine("=== দৃশ্য ও সংলাপ ===")
            project.scenes.forEach { scene ->
                appendLine()
                appendLine("# দৃশ্য ${scene.sceneNumber}: ${Catalogs.locationLabel(scene.locationId)} | ${Catalogs.moodLabel(scene.moodId)} | ${Catalogs.cameraAngleLabel(scene.cameraAngle)}")
                scene.dialogues.forEach { dl ->
                    val name = charMap[dl.speakerId]?.name ?: "চরিত্র"
                    appendLine("$name (${dl.emotion}): ${dl.text}")
                }
            }
            if (project.moralOrEnding.isNotBlank()) {
                appendLine()
                appendLine("শিক্ষা/সমাপ্তি: ${project.moralOrEnding}")
            }
        }
    }

    private fun formatSrtTime(seconds: Float): String {
        val safeSec = if (seconds.isFinite() && seconds >= 0f) seconds else 0f
        val totalMs = (safeSec * 1000f).toLong().coerceAtLeast(0L)
        val h = totalMs / 3_600_000L
        val m = (totalMs % 3_600_000L) / 60_000L
        val s = (totalMs % 60_000L) / 1_000L
        val ms = totalMs % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    fun safeFileName(raw: String, extension: String): String {
        val safeExt = extension.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").ifBlank { "txt" }
        var cleaned = raw.trim()
            .replace(Regex("[/:*?\"<>|\\\\\\u0000-\\u001F]"), "_")
            .replace("..", "_")
            .trim('.', ' ', '_')
        if (cleaned.endsWith(".$safeExt", ignoreCase = true)) {
            cleaned = cleaned.dropLast(safeExt.length + 1).trim('.', ' ', '_')
        }
        if (cleaned.isBlank()) cleaned = "golpokar_video"
        // Cap stem to <= 120 UTF-8 bytes so Bangla filenames never hit 255-byte FS limits
        val maxBytes = 120
        val sb = StringBuilder()
        var bytesUsed = 0
        var i = 0
        while (i < cleaned.length) {
            val cp = cleaned.codePointAt(i)
            val charStr = String(Character.toChars(cp))
            val len = charStr.toByteArray(Charsets.UTF_8).size
            if (bytesUsed + len > maxBytes) break
            sb.append(charStr)
            bytesUsed += len
            i += Character.charCount(cp)
        }
        val stem = sb.toString().trim('.', ' ', '_').ifBlank { "golpokar_video" }
        return "$stem.$safeExt"
    }

    fun createStarterProject(): CartoonProject {
        val dadu = Catalogs.readyCharacters[0].copy(id = "ch_dadu")
        val moyna = Catalogs.readyCharacters[1].copy(id = "ch_moyna")
        val script = """
            # গ্রামের উঠান | সকাল
            হাশেম দাদু (smile): সুপ্রভাত ময়না! আজ তোমাকে সময়ের মূল্যের একটা দারুণ গল্প বলব।
            ময়না (surprise): সত্যি দাদু? গল্পটা কিসের?
            হাশেম দাদু (talk): শোনো, যে সময়কে ভালোবাসে, সময় তাকে বড় করে তোলে।
        """.trimIndent()
        val base = CartoonProject(
            id = newId("proj"),
            name = "সময়ের মূল্য",
            title = "সময়ের মূল্যের গল্প",
            concept = "গ্রামের দাদু আর ছোট্ট ময়নার সকালবেলার কথোপকথন ও সময়ের গুরুত্ব।",
            defaultLocationId = "village",
            defaultMoodId = "morning",
            characters = listOf(dadu, moyna),
            rawScript = script,
            sourceMode = "manual"
        )
        return ScriptParser.parseIntoProject(base, script)
    }
}
