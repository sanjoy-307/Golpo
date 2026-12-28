package com.example.engine

import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.LockedCharacterSpec
import com.example.domain.LockedScenePlan
import com.example.domain.StoryPlan
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Builds the locked authoritative StoryPlan single-source-of-truth for a project.
 */
object StoryPlanBuilder {

    fun buildLockedPlan(project: CartoonProject, isLocked: Boolean = true): StoryPlan {
        val lockedChars = project.characters.map { ch ->
            LockedCharacterSpec(
                characterId = ch.id,
                name = ch.name,
                age = ch.age,
                gender = ch.gender,
                species = ch.species,
                faceStyle = ch.faceStyle,
                bodyType = ch.bodyType,
                heightScale = ch.heightScale,
                hairStyle = ch.hairStyle,
                hairColorHex = ch.hairColorHex,
                skinColorHex = ch.skinColorHex,
                outfitType = ch.outfitType,
                shirtColorHex = ch.shirtColorHex,
                pantsColorHex = ch.pantsColorHex,
                accessories = ch.accessories,
                handItem = ch.handItem,
                voiceType = ch.voiceType,
                voiceId = ch.voiceId,
                voicePitch = ch.voicePitch,
                voiceSpeed = ch.voiceSpeed,
                personality = ch.personality
            )
        }

        val scenePlans = project.scenes.mapIndexed { idx, sc ->
            val prevLoc = project.scenes.getOrNull(idx - 1)?.locationId
            val contNote = when {
                idx == 0 -> "opening"
                sc.sceneRole == "flashback" -> "explicit_flashback"
                prevLoc == sc.locationId -> "same_location"
                else -> "location_shift:$prevLoc->${sc.locationId}"
            }
            val expectedEmotion = sc.dialogues.firstOrNull()?.emotion ?: "neutral"
            val narration = if (sc.narrationMode == "narration" || sc.narrationMode == "mixed") sc.combinedText else ""
            LockedScenePlan(
                sceneId = sc.id,
                sceneNumber = idx + 1,
                purpose = sc.sceneRole,
                isFlashback = sc.sceneRole == "flashback",
                locationId = sc.locationId,
                moodId = sc.moodId,
                lighting = sc.lighting,
                requiredProps = sc.props.distinct(),
                requiredCastIds = sc.castIds.distinct(),
                primarySpeakerId = sc.primarySpeakerId,
                expectedAction = sc.primaryAction,
                expectedEmotion = expectedEmotion,
                summaryText = sc.title.ifBlank { sc.combinedText.take(80) },
                narrationText = narration,
                targetDurationSec = sc.effectiveDurationSec(project.settings.secondsPerChar),
                cameraAngle = sc.cameraAngle,
                sfxId = sc.sfxId,
                bgmMood = if (sc.bgmMood != "none") sc.bgmMood else project.settings.bgmMood,
                continuityNote = contNote
            )
        }

        val reqLocations = scenePlans.map { it.locationId }.distinct()
        val reqProps = scenePlans.flatMap { it.requiredProps }.distinct()
        val targetDur = project.aiConfig?.storyLengthMinutes?.let { it * 60f }
            ?: project.totalDurationSec

        return StoryPlan(
            storyId = project.id,
            episodeId = if (project.series != null) "${project.series.seriesId}_ep${project.series.episodeNumber}" else "${project.id}_ep1",
            storyTitle = project.title.ifBlank { project.name },
            genre = project.aiConfig?.storyType ?: "moral",
            language = project.aiConfig?.language ?: project.language,
            targetDurationSec = targetDur,
            visualStyle = project.settings.visualStyle,
            isLocked = isLocked,
            lockedCharacters = lockedChars,
            requiredLocations = reqLocations,
            requiredProps = reqProps,
            scenePlans = scenePlans,
            continuityRules = listOf(
                "CHARACTER_ID_IMMUTABLE",
                "VOICE_IDENTITY_LOCKED",
                "SCENE_ORDER_MONOTONIC",
                "FLASHBACK_EXPLICIT_ROLE",
                "LOCATION_BACKGROUND_MATCH"
            ),
            productionFormat = project.settings.productionFormat.takeIf { it != "normal" && it.isNotBlank() }
                ?: project.aiConfig?.productionFormat?.takeIf { it.isNotBlank() }
                ?: "normal",
            storyEnding = project.aiConfig?.storyEnding ?: "ai_decide"
        )
    }

    fun lockProject(project: CartoonProject): CartoonProject {
        val usedVoiceIds = mutableSetOf<String>()
        val normalizedChars = project.characters.map { ch ->
            val vid = VoiceProfileResolver.resolveUniqueVoiceId(ch, usedVoiceIds)
            usedVoiceIds += vid
            if (ch.voiceId.isBlank()) ch.copy(voiceId = vid) else ch
        }
        val charById = normalizedChars.associateBy { it.id }
        val normalizedScenes = project.scenes.map { sc ->
            sc.copy(
                dialogues = sc.dialogues.map { dl ->
                    val spk = charById[dl.speakerId]
                    if (dl.voiceId.isBlank() && spk != null) {
                        dl.copy(voiceId = spk.voiceId)
                    } else dl
                }
            )
        }
        val normalized = project.copy(characters = normalizedChars, scenes = normalizedScenes)
        return normalized.copy(storyPlan = buildLockedPlan(normalized, isLocked = true))
    }
}

data class ConsistencyCategoryScore(
    val categoryId: String,
    val labelBn: String,
    val score: Int,
    val severity: QualitySeverity,
    val issues: List<String>
)

data class ForensicSceneAuditRow(
    val sceneNumber: Int,
    val sceneId: String,
    val storyOk: Boolean,
    val visualOk: Boolean,
    val characterOk: Boolean,
    val voiceOk: Boolean,
    val backgroundOk: Boolean,
    val actionOk: Boolean,
    val subtitleOk: Boolean,
    val timingOk: Boolean,
    val issues: List<String>
) {
    val passed: Boolean
        get() = storyOk && visualOk && characterOk && voiceOk && backgroundOk && actionOk && subtitleOk && timingOk
}

data class StoryConsistencyReport(
    val categories: List<ConsistencyCategoryScore>,
    val sceneRows: List<ForensicSceneAuditRow>,
    val overallScore: Int,
    val isBlocked: Boolean,
    val blockingReasons: List<String>
)

/**
 * Semantic cross-layer auditor enforcing:
 * WHAT IS SAID == WHAT IS SHOWN == WHAT IS HEARD == WHAT THE CHARACTER DOES.
 */
object StoryConsistencyAuditor {

    private val calmSfxDenied = setOf("explosion", "horn", "vehicle", "zap", "impact", "creature_roar", "energy_vfx", "thunder")
    private val sadDeniedActions = setOf("laugh", "dance", "clap")
    private val runWalkDeniedActions = setOf("sit", "cry")

    /**
     * Checks character-appearance and voice-identity drift against the locked StoryPlan.
     */
    fun checkPlanDrift(project: CartoonProject): List<String> {
        val plan = project.storyPlan ?: return emptyList()
        if (!plan.isLocked) return emptyList()
        val issues = mutableListOf<String>()
        val charMap = project.characters.associateBy { it.id }

        // Character identity / appearance / voice locks
        plan.lockedCharacters.forEach { spec ->
            val actual = charMap[spec.characterId]
            if (actual == null) {
                issues += "চরিত্র '${spec.name}' (${spec.characterId}) লকড StoryPlan থেকে বাদ পড়েছে।"
                return@forEach
            }
            if (!actual.hairStyle.equals(spec.hairStyle, ignoreCase = true) ||
                !actual.hairColorHex.equals(spec.hairColorHex, ignoreCase = true)
            ) {
                issues += "চরিত্র '${spec.name}'-এর চুল StoryPlan থেকে বদলে গেছে (${spec.hairStyle}/${spec.hairColorHex} → ${actual.hairStyle}/${actual.hairColorHex})।"
            }
            if (!actual.outfitType.equals(spec.outfitType, ignoreCase = true) ||
                !actual.shirtColorHex.equals(spec.shirtColorHex, ignoreCase = true) ||
                !actual.pantsColorHex.equals(spec.pantsColorHex, ignoreCase = true)
            ) {
                issues += "চরিত্র '${spec.name}'-এর পোশাক StoryPlan থেকে বদলে গেছে।"
            }
            if (actual.accessories.toSet() != spec.accessories.toSet()) {
                issues += "চরিত্র '${spec.name}'-এর অনুষঙ্গ (accessories) বদলে গেছে।"
            }
            if (actual.voiceId.isBlank()) {
                issues += "চরিত্র '${spec.name}'-এর কণ্ঠের voiceId ফাঁকা।"
            } else if (actual.voiceType != spec.voiceType ||
                (spec.voiceId.isNotBlank() && actual.voiceId != spec.voiceId) ||
                abs(actual.voicePitch - spec.voicePitch) > 0.12f ||
                abs(actual.voiceSpeed - spec.voiceSpeed) > 0.15f
            ) {
                issues += "চরিত্র '${spec.name}'-এর কণ্ঠ (${spec.voiceType}/${spec.voiceId}) StoryPlan থেকে বদলে গেছে (${actual.voiceType}/${actual.voiceId})।"
            }
        }

        // Scene order & location lock checks
        val actualById = project.scenes.associateBy { it.id }
        plan.scenePlans.forEach { sp ->
            val sc = actualById[sp.sceneId]
            if (sc == null) {
                issues += "দৃশ্য ${sp.sceneNumber} (${sp.sceneId}) লকড StoryPlan থেকে বাদ পড়েছে।"
                return@forEach
            }
            if (sc.sceneNumber != sp.sceneNumber) {
                issues += "দৃশ্য '${sp.sceneId}'-এর ক্রম বদলে গেছে (${sp.sceneNumber} → ${sc.sceneNumber})।"
            }
            if (sc.locationId != sp.locationId) {
                issues += "দৃশ্য ${sc.sceneNumber}-এর location StoryPlan থেকে বদলে গেছে (${sp.locationId} → ${sc.locationId})।"
            }
            if (sp.isFlashback && sc.sceneRole != "flashback") {
                issues += "দৃশ্য ${sc.sceneNumber} ফ্ল্যাশব্যাক হলেও sceneRole='flashback' নেই।"
            }
        }

        // Target duration distortion check (if locked targetDurationSec > 0)
        if (plan.targetDurationSec >= 10f) {
            val actualTotal = project.totalDurationSec
            val ratio = actualTotal / plan.targetDurationSec
            if (ratio < 0.65f || ratio > 1.50f) {
                issues += "ভিডিও দৈর্ঘ্য StoryPlan থেকে অনেক সরে গেছে (পরিকল্পনা ${plan.targetDurationSec.toInt()}s, বাস্তব ${actualTotal.toInt()}s)।"
            }
        }

        return issues
    }

    /**
     * Enforces locked StoryPlan invariants when regenerating a single scene unless explicitly unlocked.
     */
    fun validateRegeneratedScene(
        plan: StoryPlan?,
        sceneIndex: Int,
        candidate: CartoonScene
    ): List<String> {
        if (plan == null || !plan.isLocked) return emptyList()
        val sp = plan.scenePlans.getOrNull(sceneIndex) ?: return emptyList()
        val issues = mutableListOf<String>()
        if (candidate.locationId != sp.locationId) {
            issues += "Location বদলানো নিষিদ্ধ (${sp.locationId} → ${candidate.locationId})"
        }
        val lockedCast = sp.requiredCastIds.toSet()
        if (lockedCast.isNotEmpty() && !candidate.castIds.toSet().containsAll(lockedCast)) {
            issues += "লকড চরিত্র বাদ পড়েছে (${lockedCast - candidate.castIds.toSet()})"
        }
        if (candidate.dialogues.any { it.unmatchedSpeakerNote.isNotBlank() }) {
            issues += "অমিল বক্তার নাম পাওয়া গেছে"
        }
        if (sp.isFlashback && candidate.sceneRole != "flashback") {
            issues += "ফ্ল্যাশব্যাক চিহ্ন মুছে গেছে"
        }
        return issues
    }

    fun audit(project: CartoonProject): StoryConsistencyReport {
        val charMap = project.characters.associateBy { it.id }
        val timeline = AuthoritativeTimelineBuilder.build(project)
        val planDrift = checkPlanDrift(project)

        val storyIssues = mutableListOf<String>()
        val orderIssues = mutableListOf<String>()
        val charIssues = mutableListOf<String>()
        val voiceIssues = mutableListOf<String>()
        val dialogueIssues = mutableListOf<String>()
        val bgIssues = mutableListOf<String>()
        val sceneryIssues = mutableListOf<String>()
        val actionIssues = mutableListOf<String>()
        val timingIssues = mutableListOf<String>()
        val lipIssues = mutableListOf<String>()
        val subtitleIssues = mutableListOf<String>()
        val sfxIssues = mutableListOf<String>()
        val epIssues = mutableListOf<String>()

        if (project.storyPlan != null) {
            storyIssues += planDrift.filter { it.contains("দৈর্ঘ্য") || it.contains("বাদ পড়েছে") && it.contains("দৃশ্য") }
            orderIssues += planDrift.filter { it.contains("ক্রম") || it.contains("ফ্ল্যাশব্যাক") }
            charIssues += planDrift.filter { it.contains("চুল") || it.contains("পোশাক") || it.contains("অনুষঙ্গ") || (it.contains("চরিত্র") && it.contains("বাদ পড়েছে")) }
            voiceIssues += planDrift.filter { it.contains("কণ্ঠ") }
            bgIssues += planDrift.filter { it.contains("location") }
        }

        // Check expected AI prompt constraints (character count / world / duration) if aiConfig present
        project.aiConfig?.let { cfg ->
            if (cfg.characterCount in 1..6 && project.characters.size != cfg.characterCount) {
                storyIssues += "চাওয়া চরিত্র সংখ্যা ${cfg.characterCount}, কিন্তু আছে ${project.characters.size}।"
            }
            if (cfg.worldPreference != "ai_decide" && cfg.worldPreference.isNotBlank() &&
                project.scenes.isNotEmpty() && project.scenes.none { it.locationId == cfg.worldPreference }
            ) {
                bgIssues += "চাওয়া লোকেশন '${cfg.worldPreference}' কোনো দৃশ্যেই ব্যবহৃত হয়নি।"
            }
        }

        // Enforce unique per-character voiceId AND detectable acoustic separation across cast
        val seenVoiceIds = mutableMapOf<String, String>()
        val resolvedProfiles = project.characters.map { VoiceProfileResolver.resolveProfile(it) }
        project.characters.forEach { ch ->
            if (ch.voiceId.isNotBlank()) {
                val prevName = seenVoiceIds.put(ch.voiceId, ch.name)
                if (prevName != null) {
                    voiceIssues += "ডুপ্লিকেট voiceId '${ch.voiceId}' ($prevName এবং ${ch.name}) — প্রতিটি চরিত্রের আলাদা কণ্ঠ ID থাকতে হবে।"
                }
            }
        }
        for (i in resolvedProfiles.indices) {
            for (j in i + 1 until resolvedProfiles.size) {
                val a = resolvedProfiles[i]
                val b = resolvedProfiles[j]
                if (a.ageBand == b.ageBand &&
                    abs(a.pitch - b.pitch) < 0.05f &&
                    abs(a.speed - b.speed) < 0.05f &&
                    abs(a.toneWarmth - b.toneWarmth) < 0.18f
                ) {
                    voiceIssues += "কণ্ঠ ওভারল্যাপ: '${a.characterName}' ও '${b.characterName}' একই বয়স/লিঙ্গ ও প্রায় অভিন্ন কণ্ঠ প্রোফাইল শেয়ার করছে।"
                }
            }
        }

        val sceneRows = mutableListOf<ForensicSceneAuditRow>()
        val seenSceneIds = mutableSetOf<String>()

        project.scenes.forEachIndexed { idx, sc ->
            val scIssues = mutableListOf<String>()
            var sOk = true
            var vOk = true
            var cOk = true
            var voOk = true
            var bgOk = true
            var actOk = true
            var subOk = true
            var tOk = true

            // Scene order & flashback rules
            if (sc.sceneNumber != idx + 1) {
                orderIssues += "দৃশ্য ক্রম অসঙ্গত: index=${idx + 1}, sceneNumber=${sc.sceneNumber}।"
                sOk = false; scIssues += "SCENE_ORDER"
            }
            if (sc.id.isNotBlank() && !seenSceneIds.add(sc.id)) {
                orderIssues += "ডুপ্লিকেট দৃশ্য ID: ${sc.id}।"
                sOk = false; scIssues += "DUPLICATE_ID"
            }
            val cue = NarrationVisualSyncEngine.deriveCue("${sc.title} ${sc.combinedText}")
            if (cue.mentionsFlashback && sc.sceneRole != "flashback") {
                orderIssues += "দৃশ্য ${sc.sceneNumber}: ফ্ল্যাশব্যাক ঘটনার উল্লেখ আছে কিন্তু sceneRole='flashback' নয়।"
                sOk = false; scIssues += "FLASHBACK_ROLE_MISSING"
            }

            // Character & cast checks
            val missingCast = sc.castIds.filter { it !in charMap }
            if (missingCast.isNotEmpty()) {
                charIssues += "দৃশ্য ${sc.sceneNumber}: অজানা চরিত্র ID ${missingCast.joinToString()}।"
                cOk = false; scIssues += "ORPHAN_CAST"
            }

            // Voice ↔ Character ↔ Dialogue mapping
            sc.dialogues.forEach { dl ->
                if (dl.unmatchedSpeakerNote.isNotBlank()) {
                    voiceIssues += "দৃশ্য ${sc.sceneNumber}: ${dl.unmatchedSpeakerNote}।"
                    dialogueIssues += "দৃশ্য ${sc.sceneNumber}: বক্তা শনাক্ত হয়নি।"
                    voOk = false; cOk = false; scIssues += "UNMATCHED_SPEAKER"
                }
                val spk = charMap[dl.speakerId]
                if (spk == null) {
                    voiceIssues += "দৃশ্য ${sc.sceneNumber}: সংলাপে অজানা speakerId '${dl.speakerId}'।"
                    dialogueIssues += "দৃশ্য ${sc.sceneNumber}: অজানা বক্তা।"
                    voOk = false; cOk = false; scIssues += "ORPHAN_SPEAKER"
                } else {
                    if (dl.speakerId !in sc.castIds) {
                        lipIssues += "দৃশ্য ${sc.sceneNumber}: বক্তা '${spk.name}' পর্দায় (castIds) উপস্থিত নেই।"
                        voOk = false; vOk = false; scIssues += "SPEAKER_OFFSCREEN"
                    }
                    // Voice mismatch check: catch explicitly wrong voiceType or pitch/speed drift
                    if (dl.voiceType != "auto" && dl.voiceType.isNotBlank() && dl.voiceType != spk.voiceType) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: '${spk.name}'-এর কণ্ঠ (${spk.voiceType}) ≠ সংলাপের কণ্ঠ (${dl.voiceType})।"
                        voOk = false; scIssues += "VOICE_TYPE_MISMATCH"
                    }
                    val pitchOverridden = abs(dl.pitch - 1.0f) > 0.01f || dl.voiceType != "auto"
                    if (pitchOverridden && abs(dl.pitch - spk.voicePitch) > 0.18f) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: '${spk.name}'-এর pitch (${spk.voicePitch}) ≠ সংলাপের pitch (${dl.pitch})।"
                        voOk = false; scIssues += "VOICE_PITCH_MISMATCH"
                    }
                    val speedOverridden = abs(dl.speed - 1.0f) > 0.01f || dl.voiceType != "auto"
                    if (speedOverridden && abs(dl.speed - spk.voiceSpeed) > 0.25f) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: '${spk.name}'-এর speed (${spk.voiceSpeed}) ≠ সংলাপের speed (${dl.speed})।"
                        voOk = false; scIssues += "VOICE_SPEED_MISMATCH"
                    }
                    if (dl.voiceId.isNotBlank() && spk.voiceId.isNotBlank() && dl.voiceId != spk.voiceId) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: '${spk.name}'-এর লক করা কণ্ঠ (${spk.voiceId}) ≠ সংলাপের voiceId (${dl.voiceId})।"
                        voOk = false; scIssues += "VOICE_ID_MISMATCH"
                    }
                    if (dl.voiceId.isBlank() && spk.voiceId.isNotBlank()) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: সংলাপে '${spk.name}'-এর voiceId যুক্ত নেই।"
                        voOk = false; scIssues += "MISSING_DIALOGUE_VOICE_ID"
                    }
                    // Demographic ↔ voice identity accuracy across all 12 age/gender bands
                    val band = VoiceProfileResolver.resolveAgeBand(spk)
                    val isChildBand = band in setOf(
                        VoiceAgeBand.YOUNG_BOY, VoiceAgeBand.OLDER_BOY,
                        VoiceAgeBand.YOUNG_GIRL, VoiceAgeBand.OLDER_GIRL
                    )
                    val isElderBand = band in setOf(VoiceAgeBand.ELDER_MAN, VoiceAgeBand.ELDER_WOMAN)
                    val isMaleBand = band in setOf(
                        VoiceAgeBand.YOUNG_BOY, VoiceAgeBand.OLDER_BOY,
                        VoiceAgeBand.TEEN_BOY, VoiceAgeBand.YOUNG_MAN, VoiceAgeBand.MIDDLE_AGED_MAN,
                        VoiceAgeBand.ELDER_MAN
                    )
                    val isFemaleBand = band in setOf(
                        VoiceAgeBand.YOUNG_GIRL, VoiceAgeBand.OLDER_GIRL,
                        VoiceAgeBand.TEEN_GIRL, VoiceAgeBand.YOUNG_WOMAN, VoiceAgeBand.MIDDLE_AGED_WOMAN,
                        VoiceAgeBand.ELDER_WOMAN
                    )
                    if (isChildBand && spk.voiceType == "elder") {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: শিশু চরিত্র '${spk.name}' (${band.labelBn})-এ বয়স্ক কণ্ঠ (elder) ব্যবহার করা হয়েছে।"
                        voOk = false; scIssues += "VOICE_AGE_MISMATCH"
                    }
                    if (isElderBand && spk.voiceType == "child") {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: বয়স্ক চরিত্র '${spk.name}' (${band.labelBn})-এ শিশু কণ্ঠ (child) ব্যবহার করা হয়েছে।"
                        voOk = false; scIssues += "VOICE_AGE_MISMATCH"
                    }
                    if (isMaleBand && spk.voiceType == "female") {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: পুরুষ/ছেলে চরিত্র '${spk.name}' (${band.labelBn})-এ নারী কণ্ঠ (female) ব্যবহার করা হয়েছে।"
                        voOk = false; scIssues += "VOICE_GENDER_MISMATCH"
                    }
                    if (isFemaleBand && spk.voiceType == "male") {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: নারী/মেয়ে চরিত্র '${spk.name}' (${band.labelBn})-এ পুরুষ কণ্ঠ (male) ব্যবহার করা হয়েছে।"
                        voOk = false; scIssues += "VOICE_GENDER_MISMATCH"
                    }
                    if (spk.voiceId.isBlank()) {
                        voiceIssues += "দৃশ্য ${sc.sceneNumber}: চরিত্র '${spk.name}'-এর voiceId ফাঁকা।"
                        voOk = false; scIssues += "MISSING_VOICE_ID"
                    }
                }
                if (dl.text.isBlank() && sc.narrationMode != "silent_visual") {
                    dialogueIssues += "দৃশ্য ${sc.sceneNumber}: খালি সংলাপ লাইন।"
                    scIssues += "EMPTY_DIALOGUE"
                }
            }

            // Semantic narration/story ↔ location/background/scenery/props/action checks
            if (cue.suggestedLocations.isNotEmpty() && sc.locationId !in cue.suggestedLocations) {
                // Allow compatible location groups (e.g. village/vroad/river/tree/rangpur, school/classroom)
                val compatible = areLocationsCompatible(sc.locationId, cue.suggestedLocations)
                if (!compatible) {
                    bgIssues += "দৃশ্য ${sc.sceneNumber}: গল্পে '${cue.suggestedLocations.joinToString("/")}' কিন্তু background='${sc.locationId}'।"
                    bgOk = false; vOk = false; scIssues += "LOCATION_MISMATCH"
                }
            }
            val isIndoorLoc = sc.locationId in com.example.domain.Catalogs.indoorLocationIds
            if (!isIndoorLoc && cue.suggestedMood == "rain" && sc.moodId != "rain") {
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনায় বৃষ্টি আছে কিন্তু moodId='${sc.moodId}'।"
                bgOk = false; vOk = false; scIssues += "WEATHER_MISMATCH"
            }
            if (!isIndoorLoc && cue.suggestedMood == "snow" && sc.moodId != "snow") {
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনায় তুষারপাত আছে কিন্তু moodId='${sc.moodId}'।"
                bgOk = false; vOk = false; scIssues += "WEATHER_MISMATCH"
            }
            if (cue.suggestedTimeOfDay == "night" && sc.moodId in setOf("morning", "noon") && sc.lighting !in setOf("night_glow", "dramatic")) {
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনায় রাত আছে কিন্তু দৃশ্য '${sc.moodId}/${sc.lighting}'।"
                bgOk = false; vOk = false; scIssues += "TIME_MISMATCH"
            }
            if (cue.suggestedTimeOfDay == "morning" && sc.moodId == "night") {
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনায় সকাল আছে কিন্তু দৃশ্য 'night'।"
                bgOk = false; vOk = false; scIssues += "TIME_MISMATCH"
            }
            if ((sc.moodId == "rain" || sc.moodId == "snow") && isIndoorLoc) {
                // Renderer suppresses weather indoors; flag if rain/snow mood is wrongly placed inside
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বাইরের আবহাওয়া ('${sc.moodId}') ঘরের ভেতর ('${sc.locationId}') রেন্ডার হচ্ছে।"
                bgOk = false; vOk = false; scIssues += "INDOOR_WEATHER_CONTRADICTION"
            }
            // Required visible props (e.g., cake, door_mystery)
            val missingProps = cue.requiredStrictProps.filter { it !in sc.props }
            if (missingProps.isNotEmpty()) {
                sceneryIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনায় উল্লেখিত বস্তু অনুপস্থিত (${missingProps.joinToString()})।"
                vOk = false; scIssues += "MISSING_PROP"
            }

            // Action ↔ Visual contradiction
            if (cue.suggestedAction != null) {
                val primaryAct = sc.primaryAction
                val anyPoseMatches = sc.charPoses.values.any { it == cue.suggestedAction } || primaryAct == cue.suggestedAction
                val directContradiction = when (cue.suggestedAction) {
                    "run", "walk" -> primaryAct in runWalkDeniedActions
                    "cry" -> primaryAct in sadDeniedActions
                    "laugh", "smile", "dance" -> primaryAct == "cry" || primaryAct == "angry"
                    else -> false
                }
                val hasOpenDoorAnim = primaryAct == "open_door" || sc.charPoses.values.any { it == "open_door" }
                val doorOpeningMismatch = cue.isDoorOpening && !hasOpenDoorAnim && "door_mystery" !in sc.props && sc.locationId !in setOf("portal", "room")
                if (directContradiction || doorOpeningMismatch || (!anyPoseMatches && cue.isStrictAction)) {
                    actionIssues += "দৃশ্য ${sc.sceneNumber}: বর্ণনার কাজ '${cue.suggestedAction}' কিন্তু দৃশ্যের action='$primaryAct'।"
                    actOk = false; vOk = false; scIssues += "ACTION_MISMATCH"
                }
            }

            // Audio timing & real WAV truncation checks
            val scDur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            val windows = sc.computeDialogueWindows(scDur)
            windows.forEach { w ->
                val dl = w.line
                if (!dl.audioPath.isNullOrBlank()) {
                    val f = File(dl.audioPath)
                    if (f.exists() && f.length() > 44L && f.extension.equals("wav", ignoreCase = true)) {
                        val env = AudioWaveformEngine.getOrExtractEnvelope(dl.audioPath)
                        if (env == null || env.isEmpty()) {
                            lipIssues += "দৃশ্য ${sc.sceneNumber}: '${dl.id}' ওয়েভফর্ম পড়া যায়নি।"
                            tOk = false; scIssues += "WAVEFORM_FAIL"
                        } else {
                            val realSec = env.size.toFloat() / AudioWaveformEngine.ENVELOPE_FPS
                            val spd = dl.speed.coerceIn(0.5f, 2f)
                            val expectedPlaySec = realSec / spd
                            if (expectedPlaySec > (w.speechDurationSec + 0.6f)) {
                                timingIssues += "দৃশ্য ${sc.sceneNumber}: অডিও দৈর্ঘ্য (${"%.1f".format(expectedPlaySec)}s) টাইমলাইন উইন্ডোর (${"%.1f".format(w.speechDurationSec)}s) চেয়ে বড় — সংলাপ কেটে যাবে।"
                                tOk = false; scIssues += "AUDIO_TRUNCATED"
                            }
                            if ((env.maxOrNull() ?: 0f) < 0.008f) {
                                lipIssues += "দৃশ্য ${sc.sceneNumber}: অডিও ক্লিপ সম্পূর্ণ নিঃশব্দ।"
                                scIssues += "SILENT_AUDIO"
                            }
                        }
                    }
                }
                if (w.speechEndSec > scDur + 0.15f) {
                    timingIssues += "দৃশ্য ${sc.sceneNumber}: সংলাপ দৃশ্য শেষ হওয়ার (${"%.1f".format(scDur)}s) পরে (${"%.1f".format(w.speechEndSec)}s) চলে গেছে।"
                    tOk = false; scIssues += "DIALOGUE_OVERFLOW"
                }
            }

            // Music / SFX semantic fit
            val hasSadOrCalm = sc.dialogues.any { it.emotion in setOf("sad", "calm", "emotional") }
            if (hasSadOrCalm && sc.sfxId in calmSfxDenied) {
                sfxIssues += "দৃশ্য ${sc.sceneNumber}: শান্ত/দুঃখজনক দৃশ্যে বেমানান SFX '${sc.sfxId}'।"
                scIssues += "SFX_MISMATCH"
            }
            if ((sc.bgmMood != "none" || project.settings.bgmMood != "none" || !project.settings.musicFilePath.isNullOrBlank()) &&
                sc.dialogues.isNotEmpty() && !project.settings.duckBgmOnSpeech
            ) {
                sfxIssues += "দৃশ্য ${sc.sceneNumber}: BGM ducking বন্ধ থাকায় সংলাপ ঢেকে যেতে পারে।"
                scIssues += "BGM_DUCK_OFF"
            }

            // Subtitle 1:1 verification via authoritative timeline
            val st = timeline.scenes.getOrNull(idx)
            if (st != null) {
                if (st.dialogues.size != sc.dialogues.size) {
                    subtitleIssues += "দৃশ্য ${sc.sceneNumber}: সাবটাইটেল লাইন সংখ্যা সংলাপের সাথে মিলছে না।"
                    subOk = false; scIssues += "SUBTITLE_COUNT"
                } else {
                    st.dialogues.forEachIndexed { dIdx, entry ->
                        val orig = sc.dialogues[dIdx]
                        if (entry.text != orig.text || entry.characterId != orig.speakerId) {
                            subtitleIssues += "দৃশ্য ${sc.sceneNumber}: সাবটাইটেল টেক্সট/বক্তা সংলাপের সাথে মিলছে না।"
                            subOk = false; scIssues += "SUBTITLE_TEXT_MISMATCH"
                        }
                        if (entry.audioEndSec < entry.audioStartSec || entry.audioEndSec > st.endSec + 0.05f) {
                            subtitleIssues += "দৃশ্য ${sc.sceneNumber}: সাবটাইটেল টাইমিং দৃশ্যের বাইরে।"
                            subOk = false; tOk = false; scIssues += "SUBTITLE_TIMING"
                        }
                    }
                }
            }

            sceneRows += ForensicSceneAuditRow(
                sceneNumber = sc.sceneNumber,
                sceneId = sc.id,
                storyOk = sOk,
                visualOk = vOk,
                characterOk = cOk,
                voiceOk = voOk,
                backgroundOk = bgOk,
                actionOk = actOk,
                subtitleOk = subOk,
                timingOk = tOk,
                issues = scIssues.distinct()
            )
        }

        // Global timeline overlap/gap checks
        if (timeline.overlapCount > 0 || timeline.timelineGapCount > 0) {
            timingIssues += "টাইমলাইনে ওভারল্যাপ (${timeline.overlapCount}) বা গ্যাপ (${timeline.timelineGapCount}) পাওয়া গেছে।"
        }

        // Episode continuity
        val ser = project.series
        if (ser != null && !ser.isStandalone && ser.episodeNumber >= 2) {
            if (ser.seriesId.isBlank() || ser.previousEpisodeSummary.isBlank()) {
                epIssues += "পর্ব ${ser.episodeNumber}-এর seriesId বা previousEpisodeSummary অনুপস্থিত।"
            }
        }

        fun cat(id: String, label: String, issues: List<String>, critical: Boolean): ConsistencyCategoryScore {
            val sev = when {
                issues.isEmpty() -> QualitySeverity.PASS
                critical -> QualitySeverity.BLOCKING
                else -> QualitySeverity.WARNING
            }
            val score = when (sev) {
                QualitySeverity.PASS -> 100
                QualitySeverity.WARNING -> (100 - issues.size * 15).coerceAtLeast(40)
                QualitySeverity.BLOCKING -> (100 - issues.size * 35).coerceAtLeast(0)
            }
            return ConsistencyCategoryScore(id, label, score, sev, issues)
        }

        val categories = listOf(
            cat("STORY_CONSISTENCY", "গল্প সামঞ্জস্য", storyIssues, critical = true),
            cat("SCENE_ORDER", "দৃশ্য ক্রম ও ধারাবাহিকতা", orderIssues, critical = true),
            cat("CHARACTER_CONSISTENCY", "চরিত্র সামঞ্জস্য", charIssues, critical = true),
            cat("VOICE_CONSISTENCY", "কণ্ঠ ও বক্তা ম্যাপিং", voiceIssues, critical = true),
            cat("DIALOGUE_CONSISTENCY", "সংলাপ সামঞ্জস্য", dialogueIssues, critical = true),
            cat("BACKGROUND_CONSISTENCY", "লোকেশন ও ব্যাকগ্রাউন্ড", bgIssues, critical = true),
            cat("SCENERY_CONSISTENCY", "দৃশ্যপট, সময় ও আবহাওয়া", sceneryIssues, critical = true),
            cat("ACTION_CONSISTENCY", "অ্যাকশন ও ভিজ্যুয়াল", actionIssues, critical = true),
            cat("AUDIO_TIMING", "অডিও টাইমিং", timingIssues, critical = true),
            cat("LIP_SYNC", "লিপ-সিঙ্ক সিঙ্ক", lipIssues, critical = true),
            cat("SUBTITLE_CONSISTENCY", "সাবটাইটেল সিঙ্ক", subtitleIssues, critical = true),
            cat("MUSIC_SFX", "মিউজিক ও SFX", sfxIssues, critical = false),
            cat("EPISODE_CONTINUITY", "পর্ব ধারাবাহিকতা", epIssues, critical = false)
        )

        val blockingCats = categories.filter { it.severity == QualitySeverity.BLOCKING }
        val rawAvg = if (categories.isEmpty()) 100 else categories.sumOf { it.score } / categories.size
        val overall = if (blockingCats.isNotEmpty()) minOf(rawAvg, 69) else rawAvg
        val reasons = blockingCats.flatMap { c -> c.issues.map { "[${c.categoryId}] $it" } }

        return StoryConsistencyReport(
            categories = categories,
            sceneRows = sceneRows,
            overallScore = overall,
            isBlocked = blockingCats.isNotEmpty(),
            blockingReasons = reasons
        )
    }

    private fun areLocationsCompatible(actual: String, expected: List<String>): Boolean {
        val groups = listOf(
            setOf("village", "vroad", "river", "tree", "rangpur", "barishal", "rajshahi", "sylhet", "porch", "mymen"),
            setOf("school", "classroom"),
            setOf("city", "croad", "dhaka", "traffic", "rooftop", "office", "market"),
            setOf("room", "porch") + com.example.domain.Catalogs.indoorLocationIds,
            setOf("sundarban", "bandarban", "tree", "ctg"),
            setOf("space", "observatory"),
            setOf("lab", "classroom"),
            setOf("coxs", "river", "barishal"),
            setOf("portal", "fantasy", "underground", "room")
        )
        // Strict: if user explicitly mentioned river, city/room/school are NOT compatible; require exact OR tight subgroup
        if ("river" in expected) return actual in setOf("river", "barishal", "mymen")
        if ("school" in expected) return actual in setOf("school", "classroom")
        if ("village" in expected) return actual in setOf("village", "vroad", "river", "tree", "rangpur", "porch")
        return groups.any { g -> actual in g && expected.any { it in g } }
    }
}
