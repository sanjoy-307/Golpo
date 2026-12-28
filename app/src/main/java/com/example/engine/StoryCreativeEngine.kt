package com.example.engine

import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.SeriesInfo
import com.example.domain.newId

/**
 * Abstract storytelling & production principles inspired by visual explainer and
 * character-story references. NEVER copies characters, plots, frames, or exact sequences.
 */
object ReferenceProductionPrinciples {
    val coreDirectingPrinciples = listOf(
        "HOOK_FIRST_OPEN: Open with an intriguing visual outcome, mystery question, or dramatic contrast within the first 3 seconds before explaining.",
        "CAUSE_EFFECT_SYNC: Synchronize visible object motion, lighting changes, and directional arrows directly with each narrated or spoken beat.",
        "SHOW_DONT_JUST_TELL: Pair explanations or clues with cutaway views, visual comparison boards, animated flow arrows, or picture-in-picture zoom callouts.",
        "DYNAMIC_PROGRESSION: Shift camera angles, mood/time-of-day (day -> dusk -> night), or weather across scenes so momentum never feels static.",
        "EMOTIONAL_MULTI_CHARACTER: Give every character distinct voice pitch/speed, facial acting, and posture reacting to others in the scene.",
        "MEMORABLE_PAYOFF: End standalone stories with a crisp visual takeaway or analogy; end serialized episodes with an unresolved mystery thread or cliffhanger.",
        "ORIGINALITY_MANDATE: Create 100% original characters, worlds, scripts, analogies, and visual compositions — never replicate any reference example."
    )
}

data class CreativeBlueprint(
    val narrativeStructure: String,
    val storytellerMode: String,
    val suggestedVisualStyle: String,
    val suggestedLocations: List<String>,
    val suggestedMoodArc: List<String>,
    val suggestedBgmMood: String,
    val suggestedEnding: String,
    val suggestedCameraSequence: List<String>,
    val avoidSummary: String
)

data class DiversityReport(
    val score: Int,
    val repeatedDimensions: List<String>,
    val summaryBn: String
)

/**
 * Actively prevents Golpokar stories and episodes from becoming repetitive templates
 * by tracking recent project fingerprints and selecting fresh creative combinations.
 */
object CreativeDiversityDirector {

    private val defaultStructures = listOf(
        "hook_flashback", "mystery_reveal", "problem_solution_chain",
        "parallel", "episodic_cliffhanger", "linear"
    )
    private val defaultStyles = listOf(
        "cartoon2d", "storybook", "anime", "comic", "handdrawn", "kids"
    )
    private val defaultEndings = listOf(
        "surprise", "moral", "happy", "funny", "emotional"
    )
    private val defaultBgms = listOf(
        "thrill", "folk", "calm", "fun", "sad"
    )
    private val cameraPalette = listOf(
        "establishing", "wide", "side_track", "medium", "closeup",
        "action", "front_track", "top", "extreme_closeup"
    )
    private val moodArcs = listOf(
        listOf("morning", "noon", "evening"),
        listOf("evening", "night", "morning"),
        listOf("noon", "rain", "evening"),
        listOf("morning", "fog", "noon"),
        listOf("noon", "evening", "night")
    )

    fun buildBlueprint(
        config: AiModeConfig,
        recentProjects: List<CartoonProject>,
        seed: Long = System.nanoTime()
    ): CreativeBlueprint {
        val recent = recentProjects.take(5)
        val usedStructures = recent.mapNotNull { it.aiConfig?.narrativeStructure?.takeIf { s -> s != "auto" } }.toSet()
        val usedStyles = recent.map { it.settings.visualStyle }.toSet()
        val usedLocations = recent.flatMap { it.scenes.map { sc -> sc.locationId } }.take(12).toSet()
        val usedBgms = recent.map { it.settings.bgmMood }.filter { it != "none" }.toSet()
        val usedEndings = recent.mapNotNull { it.aiConfig?.storyEnding?.takeIf { e -> e != "ai_decide" } }.toSet()
        val seedIdx = ((seed xor (seed ushr 16)) and 0x7FFFFFFFL).toInt()

        val structure = if (config.narrativeStructure != "auto") {
            config.narrativeStructure
        } else {
            val pool = defaultStructures.filterNot { it in usedStructures }.ifEmpty { defaultStructures }
            when {
                config.storyType == "mystery" -> if ("mystery_reveal" in pool) "mystery_reveal" else "episodic_cliffhanger"
                config.storyType == "educational" -> "problem_solution_chain"
                else -> pool[seedIdx % pool.size]
            }
        }

        val storyteller = if (config.storytellerMode != "auto") {
            config.storytellerMode
        } else {
            when (config.storyType) {
                "educational" -> "educational"
                "mystery" -> "mixed"
                else -> if (seedIdx % 3 == 0) "mixed" else "dialogue"
            }
        }

        val style = if (config.visualStyle.isNotBlank() && config.visualStyle != "cartoon2d") {
            config.visualStyle
        } else {
            val pool = defaultStyles.filterNot { it in usedStyles }.ifEmpty { defaultStyles }
            pool[seedIdx % pool.size]
        }

        val allLocs = Catalogs.locations.map { it.id }
        val preferredLoc = config.worldPreference.takeIf { it != "ai_decide" && it in allLocs }
        val freshLocPool = allLocs.filterNot { it in usedLocations }.ifEmpty { allLocs }
        val chosenLocs = buildList {
            if (preferredLoc != null) add(preferredLoc)
            var i = 0
            while (size < 3 && i < freshLocPool.size) {
                val cand = freshLocPool[(seedIdx + i) % freshLocPool.size]
                if (cand !in this) add(cand)
                i++
            }
            if (isEmpty()) add("village")
        }

        val bgmPool = defaultBgms.filterNot { it in usedBgms }.ifEmpty { defaultBgms }
        val bgm = when (config.storyType) {
            "mystery", "action" -> if ("thrill" in bgmPool) "thrill" else bgmPool.first()
            "funny" -> if ("fun" in bgmPool) "fun" else bgmPool.first()
            "emotional" -> if ("sad" in bgmPool) "sad" else bgmPool.first()
            else -> bgmPool[seedIdx % bgmPool.size]
        }

        val endingPool = defaultEndings.filterNot { it in usedEndings }.ifEmpty { defaultEndings }
        val ending = if (config.storyEnding != "ai_decide") {
            config.storyEnding
        } else {
            endingPool[seedIdx % endingPool.size]
        }

        val moodArc = moodArcs[seedIdx % moodArcs.size]
        val camSeq = List(6) { idx -> cameraPalette[(seedIdx + idx * 2) % cameraPalette.size] }
        val avoid = buildString {
            if (usedLocations.isNotEmpty()) append("Avoid repeating locations: ${usedLocations.take(5).joinToString(", ")}. ")
            if (usedStyles.isNotEmpty()) append("Avoid repeating style: ${usedStyles.take(3).joinToString(", ")}. ")
            if (usedBgms.isNotEmpty()) append("Vary music mood away from: ${usedBgms.take(3).joinToString(", ")}.")
        }.trim()

        return CreativeBlueprint(
            narrativeStructure = structure,
            storytellerMode = storyteller,
            suggestedVisualStyle = style,
            suggestedLocations = chosenLocs,
            suggestedMoodArc = moodArc,
            suggestedBgmMood = bgm,
            suggestedEnding = ending,
            suggestedCameraSequence = camSeq,
            avoidSummary = avoid
        )
    }

    fun evaluateDiversity(recentProjects: List<CartoonProject>, candidate: CartoonProject): DiversityReport {
        val prev = recentProjects.filter { it.id != candidate.id }.take(3)
        if (prev.isEmpty()) {
            return DiversityReport(100, emptyList(), "প্রথম প্রজেক্ট — সম্পূর্ণ মৌলিক।")
        }
        val repeated = mutableListOf<String>()
        val candLocs = candidate.scenes.map { it.locationId }.toSet()
        val prevLocs = prev.flatMap { it.scenes.map { sc -> sc.locationId } }.toSet()
        if (candLocs.isNotEmpty() && candLocs.all { it in prevLocs }) {
            repeated += "একই লোকেশন"
        }
        if (prev.any { it.settings.visualStyle == candidate.settings.visualStyle } && candidate.series == null) {
            repeated += "একই ভিজ্যুয়াল স্টাইল"
        }
        if (prev.any { it.settings.bgmMood == candidate.settings.bgmMood && candidate.settings.bgmMood != "none" }) {
            repeated += "একই মিউজিক মুড"
        }
        val candCam = candidate.scenes.map { it.cameraAngle }
        if (prev.any { it.scenes.map { sc -> sc.cameraAngle } == candCam && candCam.size >= 2 }) {
            repeated += "একই ক্যামেরা সিকোয়েন্স"
        }
        if (prev.any { it.aiConfig?.narrativeStructure == candidate.aiConfig?.narrativeStructure && candidate.aiConfig?.narrativeStructure != "auto" && candidate.aiConfig?.narrativeStructure != null }) {
            repeated += "একই গল্প কাঠামো"
        }
        val score = (100 - repeated.size * 18).coerceIn(10, 100)
        val summary = if (repeated.isEmpty()) {
            "সৃজনশীল বৈচিত্র্য চমৎকার ($score/100)।"
        } else {
            "বৈচিত্র্য স্কোর $score/100 — পুনরাবৃত্তি: ${repeated.joinToString(", ")}।"
        }
        return DiversityReport(score, repeated, summary)
    }
}

/**
 * Builds persistent series memory, locked character continuity, world bible, and
 * unresolved story threads so Episode 1 -> Episode 2 -> Episode N stay coherent
 * while welcoming new characters, locations, and escalating conflicts.
 */
object SeriesContinuityBuilder {

    fun initializeEpisode1Series(
        seriesTitle: String,
        worldBible: String,
        unresolvedThreads: List<String>,
        hasCliffhanger: Boolean = unresolvedThreads.isNotEmpty()
    ): SeriesInfo = SeriesInfo(
        seriesId = newId("ser"),
        seriesTitle = seriesTitle.trim().take(80),
        episodeNumber = 1,
        previousEpisodeId = "",
        previousEpisodeSummary = "",
        unresolvedThreads = unresolvedThreads.map { it.trim() }.filter { it.isNotBlank() }.take(8),
        worldBible = worldBible.trim().take(600),
        storyArcStage = if (hasCliffhanger) "cliffhanger" else "intro",
        isStandalone = false
    )

    fun initializeEpisode1Series(project: CartoonProject): SeriesInfo {
        val locs = project.scenes.map { it.locationId }.distinct()
        val props = project.scenes.flatMap { it.props }.distinct().take(16)
        val ending = project.moralOrEnding.ifBlank { project.scenes.lastOrNull()?.combinedText.orEmpty() }.take(220)
        return initializeEpisode1Series(
            seriesTitle = project.title.ifBlank { project.name },
            worldBible = "মূল লোকেশনসমূহ: ${locs.joinToString(", ") { Catalogs.locationLabel(it) }}।",
            unresolvedThreads = if (project.scenes.any { it.sceneRole == "cliffhanger" }) {
                listOf(project.scenes.lastOrNull()?.title?.ifBlank { "অসমাপ্ত রহস্য" } ?: "অসমাপ্ত রহস্য")
            } else emptyList(),
            hasCliffhanger = project.scenes.any { it.sceneRole == "cliffhanger" }
        ).copy(
            lockedCharacterIds = project.characters.map { it.id },
            relationships = inferRelationships(project.characters),
            importantObjects = props,
            locationsVisited = locs,
            previousEndingSummary = ending,
            timelineNote = "পর্ব ১ সম্পন্ন (${project.scenes.size} দৃশ্য, ${project.totalDurationSec.toInt()} সেকেন্ড)"
        )
    }

    private fun inferRelationships(chars: List<CharacterProfile>): List<String> {
        if (chars.size < 2) return emptyList()
        return buildList {
            for (i in 0 until chars.size) {
                for (j in i + 1 until chars.size) {
                    val a = chars[i]
                    val b = chars[j]
                    val pairDesc = when {
                        a.personality.contains("দাদু") || b.personality.contains("দাদু") -> "${a.name} ↔ ${b.name} (পরিবার/প্রবীণ)"
                        a.name.contains("শিক্ষক") || b.name.contains("শিক্ষক") -> "${a.name} ↔ ${b.name} (শিক্ষক-ছাত্র)"
                        a.age < 15 && b.age < 15 -> "${a.name} ↔ ${b.name} (বন্ধু/ভাইবোন)"
                        else -> null
                    }
                    if (pairDesc != null) add(pairDesc)
                    if (size >= 8) return@buildList
                }
            }
        }
    }

    fun buildNextEpisodeInfo(
        previousEpisode: CartoonProject,
        newArcStage: String = "rising",
        resolvedThreads: Set<String> = emptySet(),
        newThreads: List<String> = emptyList()
    ): SeriesInfo {
        val prevSeries = previousEpisode.series
        val seriesId = prevSeries?.seriesId?.takeIf { it.isNotBlank() } ?: newId("ser")
        val seriesTitle = prevSeries?.seriesTitle?.takeIf { it.isNotBlank() }
            ?: previousEpisode.title.ifBlank { previousEpisode.name }
        val nextEpNum = (prevSeries?.episodeNumber ?: 1) + 1
        val prevEnding = previousEpisode.moralOrEnding.ifBlank {
            previousEpisode.scenes.lastOrNull()?.combinedText.orEmpty()
        }.take(240)
        val prevSummary = buildString {
            append("পর্ব ${prevSeries?.episodeNumber ?: 1}: ")
            append(previousEpisode.concept.ifBlank { previousEpisode.title.ifBlank { previousEpisode.name } })
            if (prevEnding.isNotBlank()) {
                append(" | শেষে: ").append(prevEnding.take(180))
            }
        }.trim()
        val combinedLocs = (prevSeries?.locationsVisited.orEmpty() + previousEpisode.scenes.map { it.locationId }).distinct().take(20)
        val combinedProps = (prevSeries?.importantObjects.orEmpty() + previousEpisode.scenes.flatMap { it.props }).distinct().take(16)
        val combinedRels = (prevSeries?.relationships.orEmpty() + inferRelationships(previousEpisode.characters)).distinct().take(12)
        val lockedIds = (prevSeries?.lockedCharacterIds.orEmpty() + previousEpisode.characters.map { it.id }).distinct().take(20)
        val worldBible = prevSeries?.worldBible?.takeIf { it.isNotBlank() }
            ?: "মূল লোকেশনসমূহ: ${combinedLocs.joinToString(", ") { Catalogs.locationLabel(it) }}।"
        val remainingThreads = (prevSeries?.unresolvedThreads.orEmpty()
            .filterNot { it in resolvedThreads } + newThreads)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
        return SeriesInfo(
            seriesId = seriesId,
            seriesTitle = seriesTitle.take(80),
            episodeNumber = nextEpNum,
            previousEpisodeId = previousEpisode.id,
            previousEpisodeSummary = prevSummary.take(600),
            unresolvedThreads = remainingThreads,
            worldBible = worldBible.take(600),
            storyArcStage = newArcStage,
            isStandalone = false,
            lockedCharacterIds = lockedIds,
            relationships = combinedRels,
            importantObjects = combinedProps,
            locationsVisited = combinedLocs,
            previousEndingSummary = prevEnding,
            timelineNote = "পর্ব ${nextEpNum - 1}-এর পরের সরাসরি ঘটনা (মোট পর্ব: $nextEpNum)"
        )
    }

    /** Carries over recurring characters with locked visual identity and voice consistency. */
    fun carryOverCharacters(
        previousEpisode: CartoonProject,
        newCharacters: List<CharacterProfile> = emptyList()
    ): List<CharacterProfile> {
        val locked = previousEpisode.characters.map { it.copy(isReusable = true) }
        val existingNames = locked.map { it.name.trim().lowercase() }.toSet()
        val extras = newCharacters.filter { ch ->
            ch.name.isNotBlank() && ch.name.trim().lowercase() !in existingNames
        }
        return locked + extras
    }

    fun buildNextEpisodeAiConfig(
        previousEpisode: CartoonProject,
        extraHint: String = "",
        baseConfig: AiModeConfig = previousEpisode.aiConfig ?: AiModeConfig()
    ): AiModeConfig {
        val nextInfo = buildNextEpisodeInfo(previousEpisode)
        val idea = buildString {
            append("Continue '${nextInfo.seriesTitle}' as Episode ${nextInfo.episodeNumber}. ")
            append("Previous summary: ${nextInfo.previousEpisodeSummary}. ")
            if (nextInfo.unresolvedThreads.isNotEmpty()) {
                append("Continue unresolved threads: ${nextInfo.unresolvedThreads.joinToString("; ")}. ")
            }
            if (extraHint.isNotBlank()) append("User direction: $extraHint.")
        }.trim()
        return baseConfig.copy(
            storyIdea = idea,
            continueSeriesId = nextInfo.seriesId,
            episodeNumber = nextInfo.episodeNumber,
            narrativeStructure = if (baseConfig.narrativeStructure == "auto") "episodic_cliffhanger" else baseConfig.narrativeStructure,
            referenceNotes = buildString {
                if (baseConfig.referenceNotes.isNotBlank()) append(baseConfig.referenceNotes).append(" | ")
                append("CONTINUITY LOCK: keep existing character colors, outfits, names, and voices exact. Add a fresh location or conflict to escalate.")
            }.take(500)
        )
    }

    /** Renders a compact Bangla/English continuity brief suitable for prompt injection. */
    fun formatContinuityBrief(previousEpisode: CartoonProject): String {
        val info = buildNextEpisodeInfo(previousEpisode)
        val chars = previousEpisode.characters.joinToString("\n") {
            "- ${it.consistencySummary} [id=${it.id}, voiceType=${it.voiceType}, voiceId=${it.voiceId}, pitch=${it.voicePitch}, speed=${it.voiceSpeed}, personality=${it.personality}]"
        }
        return buildString {
            appendLine("SERIES CONTINUITY BIBLE — ${info.seriesTitle} (Episode ${info.episodeNumber})")
            appendLine("Previous Episode (${info.previousEpisodeId}): ${info.previousEpisodeSummary}")
            if (info.previousEndingSummary.isNotBlank()) {
                appendLine("Previous Ending Scene/Situation: ${info.previousEndingSummary}")
            }
            if (info.timelineNote.isNotBlank()) appendLine("Timeline: ${info.timelineNote}")
            appendLine("World Bible: ${info.worldBible}")
            if (info.locationsVisited.isNotEmpty()) {
                appendLine("Locations Already Established: ${info.locationsVisited.joinToString(", ")}")
            }
            if (info.importantObjects.isNotEmpty()) {
                appendLine("Important Objects/Props: ${info.importantObjects.joinToString(", ")}")
            }
            if (info.relationships.isNotEmpty()) {
                appendLine("Relationships: ${info.relationships.joinToString(" | ")}")
            }
            if (info.unresolvedThreads.isNotEmpty()) {
                appendLine("Unresolved Story Threads to Continue:")
                info.unresolvedThreads.forEach { appendLine("  * $it") }
            }
            appendLine("LOCKED RECURRING CHARACTERS (USE EXACT SAME NAMES, APPEARANCE, OUTFIT, COLORS, PERSONALITY & VOICES):")
            appendLine(chars)
        }.trim()
    }

    fun formatContinuityBrief(info: SeriesInfo): String = buildString {
        appendLine("SERIES CONTINUITY BIBLE — ${info.seriesTitle} (Episode ${info.episodeNumber})")
        if (info.previousEpisodeSummary.isNotBlank()) {
            appendLine("Previous Episode (${info.previousEpisodeId}): ${info.previousEpisodeSummary}")
        }
        if (info.worldBible.isNotBlank()) appendLine("World Bible: ${info.worldBible}")
        if (info.unresolvedThreads.isNotEmpty()) {
            appendLine("Unresolved Story Threads to Continue:")
            info.unresolvedThreads.forEach { appendLine("  * $it") }
        }
        appendLine("Arc Stage: ${info.storyArcStage}")
    }.trim()
}
