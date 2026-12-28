package com.example.engine

import com.example.data.ProjectCodec
import com.example.domain.CartoonProject
import com.example.domain.Catalogs
import java.io.File

enum class QualitySeverity {
    PASS,
    WARNING,
    BLOCKING
}

data class QualityCheckItem(
    val id: String,
    val titleBn: String,
    val severity: QualitySeverity,
    val detailBn: String
)

data class QualityReport(
    val checks: List<QualityCheckItem>,
    val score: Int,
    val blockingCount: Int,
    val warningCount: Int,
    val passedCount: Int,
    val isExportReady: Boolean,
    val summaryBn: String,
    val checkedAtMs: Long = System.currentTimeMillis()
) {
    fun formatConciseBn(): String = buildString {
        appendLine("মান স্কোর: $score/100 ($passedCount পাস • $warningCount সতর্কতা • $blockingCount ব্লকিং)")
        checks.filter { it.severity != QualitySeverity.PASS }.take(6).forEach { item ->
            val icon = if (item.severity == QualitySeverity.BLOCKING) "⛔" else "⚠️"
            appendLine("$icon ${item.titleBn}: ${item.detailBn}")
        }
        if (blockingCount == 0 && warningCount == 0) {
            appendLine("সব পরীক্ষা সফলভাবে পাস করেছে।")
        }
    }.trim()
}

/**
 * Real, deterministic pre-render and post-render automatic quality checker for Golpokar projects.
 * Never fabricates PASS results — inspects real project state, files, RMS audio envelopes, and MP4 headers.
 */
object QualityCheckEngine {

    private val validLocationIds by lazy { Catalogs.locations.map { it.id }.toSet() }
    private val hexColorRegex = Regex("^#[0-9A-Fa-f]{6}$")

    fun inspectProject(
        project: CartoonProject,
        lastRenderError: String? = null
    ): QualityReport {
        val items = mutableListOf<QualityCheckItem>()
        val charMap = project.characters.associateBy { it.id }

        // 1. Missing character
        val castMisses = project.scenes.flatMapIndexed { idx, sc ->
            sc.castIds.filter { it !in charMap }.map { "দৃশ্য ${idx + 1}" }
        }.distinct()
        items += when {
            project.characters.isEmpty() -> QualityCheckItem(
                "MISSING_CHARACTER", "চরিত্র অনুপস্থিত", QualitySeverity.BLOCKING,
                "প্রজেক্টে অন্তত ১টি চরিত্র থাকতে হবে।"
            )
            castMisses.isNotEmpty() -> QualityCheckItem(
                "MISSING_CHARACTER", "অকার্যকর চরিত্র রেফারেন্স", QualitySeverity.BLOCKING,
                "${castMisses.joinToString(", ")}-এ মুছে ফেলা চরিত্র রয়েছে।"
            )
            else -> QualityCheckItem(
                "MISSING_CHARACTER", "চরিত্র উপস্থিতি", QualitySeverity.PASS,
                "${project.characters.size} টি চরিত্র সঠিকভাবে যুক্ত।"
            )
        }

        // 2. Broken scene
        val brokenScenes = project.scenes.mapIndexedNotNull { idx, sc ->
            val badCoords = (sc.charStartX.values + sc.charEndX.values).any { !it.isFinite() || it < -0.5f || it > 1.5f }
            if (sc.id.isBlank() || badCoords) "দৃশ্য ${idx + 1}" else null
        }
        items += when {
            project.scenes.isEmpty() -> QualityCheckItem(
                "BROKEN_SCENE", "কোনো দৃশ্য নেই", QualitySeverity.BLOCKING,
                "প্রজেক্টে অন্তত ১টি দৃশ্য যোগ করুন।"
            )
            brokenScenes.isNotEmpty() -> QualityCheckItem(
                "BROKEN_SCENE", "ত্রুটিপূর্ণ দৃশ্য", QualitySeverity.BLOCKING,
                "${brokenScenes.joinToString(", ")}-এর ডেটা অকার্যকর।"
            )
            else -> QualityCheckItem(
                "BROKEN_SCENE", "দৃশ্য গঠন", QualitySeverity.PASS,
                "${project.scenes.size} টি দৃশ্য বৈধ।"
            )
        }

        // 3. Invalid duration (check raw durationOverrideSec too so bad values are not masked by coerceIn)
        val badDurations = project.scenes.mapIndexedNotNull { idx, sc ->
            val rawBad = sc.durationOverrideSec != 0f &&
                (!sc.durationOverrideSec.isFinite() || sc.durationOverrideSec < 0.5f || sc.durationOverrideSec > 600f)
            val d = sc.effectiveDurationSec(project.settings.secondsPerChar)
            if (rawBad || !d.isFinite() || d <= 0f || d > 600f) "দৃশ্য ${idx + 1}" else null
        }
        val rawTotalDur = project.scenes.sumOf { sc ->
            sc.effectiveDurationSec(project.settings.secondsPerChar).toDouble()
        }.toFloat()
        items += if (badDurations.isNotEmpty() || !rawTotalDur.isFinite() || rawTotalDur <= 0f) {
            QualityCheckItem(
                "INVALID_DURATION", "অবৈধ দৈর্ঘ্য", QualitySeverity.BLOCKING,
                if (badDurations.isNotEmpty()) "${badDurations.joinToString(", ")}-এর সময়সীমা ঠিক নয়।"
                else "মোট ভিডিও দৈর্ঘ্য ০ বা অবৈধ।"
            )
        } else {
            QualityCheckItem(
                "INVALID_DURATION", "ভিডিও দৈর্ঘ্য", QualitySeverity.PASS,
                "মোট দৈর্ঘ্য ${"%.1f".format(rawTotalDur)} সেকেন্ড।"
            )
        }

        // 4. Missing dialogue (exclude intentional silent_visual beats)
        val noDialogueScenes = project.scenes.mapIndexedNotNull { idx, sc ->
            if (sc.narrationMode != "silent_visual" && sc.dialogues.none { it.text.isNotBlank() }) "দৃশ্য ${idx + 1}" else null
        }
        items += if (noDialogueScenes.isNotEmpty()) {
            QualityCheckItem(
                "MISSING_DIALOGUE", "সংলাপ নেই", QualitySeverity.WARNING,
                "${noDialogueScenes.take(4).joinToString(", ")}-এ কোনো সংলাপ নেই।"
            )
        } else {
            QualityCheckItem(
                "MISSING_DIALOGUE", "সংলাপ উপস্থিতি", QualitySeverity.PASS,
                "সব সংলাপ-নির্ভর দৃশ্যে সংলাপ আছে।"
            )
        }

        // 5. Missing audio (dialogues without WAV/audio clip)
        val allDialogues = project.scenes.flatMapIndexed { sIdx, sc ->
            sc.dialogues.map { Triple(sIdx, sc, it) }
        }
        val missingAudioCount = allDialogues.count { (_, _, dl) ->
            dl.text.isNotBlank() && (dl.audioPath.isNullOrBlank() || !isReadableNonEmptyLocalFile(dl.audioPath))
        }
        items += if (missingAudioCount > 0) {
            QualityCheckItem(
                "MISSING_AUDIO", "রেকর্ড/তৈরি অডিও নেই", QualitySeverity.WARNING,
                "$missingAudioCount টি সংলাপে বৈধ WAV/রেকর্ড করা অডিও নেই।"
            )
        } else {
            QualityCheckItem(
                "MISSING_AUDIO", "সংলাপ অডিও", QualitySeverity.PASS,
                "সব সংলাপে অডিও ফাইল যুক্ত আছে।"
            )
        }

        // 6. Corrupted media (missing files, 0 bytes, disallowed path)
        val badMedia = mutableListOf<String>()
        project.scenes.forEachIndexed { idx, sc ->
            sc.customBgImagePath?.takeIf { it.isNotBlank() }?.let { p ->
                if (!isReadableNonEmptyLocalFile(p)) badMedia += "দৃশ্য ${idx + 1} ব্যাকগ্রাউন্ড"
            }
            sc.dialogues.forEach { dl ->
                dl.audioPath?.takeIf { it.isNotBlank() }?.let { p ->
                    if (!isReadableNonEmptyLocalFile(p)) badMedia += "দৃশ্য ${idx + 1} অডিও"
                }
            }
        }
        project.settings.musicFilePath?.takeIf { it.isNotBlank() }?.let { p ->
            if (!isReadableNonEmptyLocalFile(p)) badMedia += "ব্যাকগ্রাউন্ড মিউজিক"
        }
        project.references.styleImagePath?.takeIf { it.isNotBlank() }?.let { p ->
            if (!isReadableNonEmptyLocalFile(p)) badMedia += "স্টাইল রেফারেন্স ছবি"
        }
        items += if (badMedia.isNotEmpty()) {
            QualityCheckItem(
                "CORRUPTED_MEDIA", "ক্ষতিগ্রস্ত বা অনুপস্থিত মিডিয়া", QualitySeverity.WARNING,
                badMedia.distinct().take(4).joinToString(", ")
            )
        } else {
            QualityCheckItem(
                "CORRUPTED_MEDIA", "মিডিয়া অখণ্ডতা", QualitySeverity.PASS,
                "কোনো ভাঙা মিডিয়া ফাইল নেই।"
            )
        }

        // 7. Audio/video duration mismatch & 8. Lip-sync mismatch & 9. Silent dialogue
        val avMismatches = mutableListOf<String>()
        val lipSyncIssues = mutableListOf<String>()
        val silentClips = mutableListOf<String>()

        project.scenes.forEachIndexed { sIdx, sc ->
            val scDur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            var totalClipSec = 0f
            sc.dialogues.forEach { dl ->
                val path = dl.audioPath ?: return@forEach
                if (!isReadableNonEmptyLocalFile(path)) {
                    lipSyncIssues += "দৃশ্য ${sIdx + 1}"
                    if (dl.audioDurationSec.isFinite() && dl.audioDurationSec > 0f) {
                        totalClipSec += dl.audioDurationSec
                    }
                    return@forEach
                }
                val file = File(path)
                if (file.extension.equals("wav", ignoreCase = true)) {
                    val env = AudioWaveformEngine.getOrExtractEnvelope(path)
                    if (env == null || env.isEmpty()) {
                        lipSyncIssues += "দৃশ্য ${sIdx + 1}"
                    } else {
                        val peak = env.maxOrNull() ?: 0f
                        if (peak < 0.008f) {
                            silentClips += "দৃশ্য ${sIdx + 1}"
                        }
                        totalClipSec += env.size.toFloat() / AudioWaveformEngine.ENVELOPE_FPS
                    }
                } else {
                    totalClipSec += dl.audioDurationSec.coerceAtLeast(0.5f)
                }
            }
            if (sc.dialogues.any { !it.audioPath.isNullOrBlank() } && totalClipSec > scDur * 1.4f + 1.5f) {
                avMismatches += "দৃশ্য ${sIdx + 1}"
            }
        }
        items += if (avMismatches.isNotEmpty()) {
            QualityCheckItem(
                "AUDIO_VIDEO_MISMATCH", "অডিও/ভিডিও সময় অমিল", QualitySeverity.WARNING,
                "${avMismatches.distinct().joinToString(", ")}-এ অডিও দৃশ্যের চেয়ে বড়।"
            )
        } else {
            QualityCheckItem(
                "AUDIO_VIDEO_MISMATCH", "অডিও/ভিডিও সিঙ্ক", QualitySeverity.PASS,
                "দৃশ্য ও অডিও দৈর্ঘ্য সামঞ্জস্যপূর্ণ।"
            )
        }
        items += if (lipSyncIssues.isNotEmpty()) {
            QualityCheckItem(
                "LIP_SYNC_MISMATCH", "লিপ-সিঙ্ক ওয়েভফর্ম ত্রুটি", QualitySeverity.WARNING,
                "${lipSyncIssues.distinct().joinToString(", ")}-এর অডিও ওয়েভফর্ম পড়া যায়নি।"
            )
        } else {
            QualityCheckItem(
                "LIP_SYNC_MISMATCH", "লিপ-সিঙ্ক সিঙ্ক", QualitySeverity.PASS,
                "লিপ-সিঙ্ক ডেটা প্রস্তুত।"
            )
        }
        items += if (silentClips.isNotEmpty()) {
            QualityCheckItem(
                "SILENT_DIALOGUE", "নীরব সংলাপ অডিও", QualitySeverity.WARNING,
                "${silentClips.distinct().joinToString(", ")}-এর রেকর্ডিং প্রায় নিঃশব্দ।"
            )
        } else {
            QualityCheckItem(
                "SILENT_DIALOGUE", "সংলাপ শব্দমাত্রা", QualitySeverity.PASS,
                "কোনো নিঃশব্দ অডিও ক্লিপ পাওয়া যায়নি।"
            )
        }

        // 10. Duplicate scene (detect duplicate IDs as well as duplicate content)
        val dupScenes = mutableListOf<String>()
        val seenIds = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()
        project.scenes.forEachIndexed { idx, sc ->
            val idDup = sc.id.isNotBlank() && !seenIds.add(sc.id)
            val key = "${sc.locationId}|${sc.title.trim().lowercase()}|${sc.combinedText.trim().lowercase()}"
            val contentDup = sc.combinedText.isNotBlank() && !seenKeys.add(key)
            if (idDup || contentDup) {
                dupScenes += "দৃশ্য ${idx + 1}"
            }
        }
        items += if (dupScenes.isNotEmpty()) {
            QualityCheckItem(
                "DUPLICATE_SCENE", "ডুপ্লিকেট দৃশ্য", QualitySeverity.WARNING,
                "${dupScenes.joinToString(", ")} আগের দৃশ্যের অনুরূপ।"
            )
        } else {
            QualityCheckItem(
                "DUPLICATE_SCENE", "দৃশ্য অনন্যতা", QualitySeverity.PASS,
                "কোনো ডুপ্লিকেট দৃশ্য নেই।"
            )
        }

        // 11. Timeline overlap (negative pauses or dialogues exceeding scene duration)
        val overlapScenes = project.scenes.mapIndexedNotNull { idx, sc ->
            val badPause = sc.dialogues.any { !it.pauseAfterSec.isFinite() || it.pauseAfterSec < 0f }
            val sumDialogues = sc.dialogues.sumOf {
                val d = if (it.audioDurationSec > 0.2f) it.audioDurationSec else it.text.length * project.settings.secondsPerChar
                (d + it.pauseAfterSec.coerceAtLeast(0f)).toDouble()
            }.toFloat()
            val scDur = sc.effectiveDurationSec(project.settings.secondsPerChar)
            if (badPause || (sc.durationOverrideSec > 0f && sumDialogues > scDur + 2.0f)) "দৃশ্য ${idx + 1}" else null
        }
        items += if (overlapScenes.isNotEmpty()) {
            QualityCheckItem(
                "TIMELINE_OVERLAP", "টাইমলাইন ওভারল্যাপ", QualitySeverity.WARNING,
                "${overlapScenes.joinToString(", ")}-এ সংলাপ সময়সীমা অতিক্রম করেছে।"
            )
        } else {
            QualityCheckItem(
                "TIMELINE_OVERLAP", "টাইমলাইন সিঙ্ক", QualitySeverity.PASS,
                "কোনো টাইমলাইন ওভারল্যাপ নেই।"
            )
        }

        // 12. Missing background
        val missingBgScenes = project.scenes.mapIndexedNotNull { idx, sc ->
            val hasValidCustom = !sc.customBgImagePath.isNullOrBlank() && isReadableNonEmptyLocalFile(sc.customBgImagePath)
            if (sc.locationId !in validLocationIds && !hasValidCustom) "দৃশ্য ${idx + 1}" else null
        }
        items += if (missingBgScenes.isNotEmpty()) {
            QualityCheckItem(
                "MISSING_BACKGROUND", "অজানা ব্যাকগ্রাউন্ড", QualitySeverity.WARNING,
                "${missingBgScenes.joinToString(", ")}-এ বৈধ ব্যাকগ্রাউন্ড নেই।"
            )
        } else {
            QualityCheckItem(
                "MISSING_BACKGROUND", "ব্যাকগ্রাউন্ড উপস্থিতি", QualitySeverity.PASS,
                "সব দৃশ্যে বৈধ ব্যাকগ্রাউন্ড আছে।"
            )
        }

        // 13. Inconsistent character
        val inconsistentChars = project.characters.mapNotNull { ch ->
            val badHex = !hexColorRegex.matches(ch.hairColorHex) ||
                !hexColorRegex.matches(ch.skinColorHex) ||
                !hexColorRegex.matches(ch.shirtColorHex) ||
                !hexColorRegex.matches(ch.pantsColorHex)
            val badParams = ch.name.isBlank() ||
                !ch.bodyType.isFinite() || ch.bodyType !in 0.5f..2f ||
                !ch.heightScale.isFinite() || ch.heightScale !in 0.5f..2f ||
                !ch.voicePitch.isFinite() || ch.voicePitch !in 0.4f..2.2f ||
                !ch.voiceSpeed.isFinite() || ch.voiceSpeed !in 0.4f..2.2f
            if (badHex || badParams) ch.name.ifBlank { ch.id } else null
        }
        val orphanSpeakers = allDialogues.count { (_, _, dl) -> dl.speakerId !in charMap }
        items += if (inconsistentChars.isNotEmpty() || orphanSpeakers > 0) {
            QualityCheckItem(
                "INCONSISTENT_CHARACTER", "চরিত্র সামঞ্জস্য ত্রুটি", QualitySeverity.WARNING,
                buildString {
                    if (inconsistentChars.isNotEmpty()) append("${inconsistentChars.joinToString(", ")} ")
                    if (orphanSpeakers > 0) append("($orphanSpeakers সংলাপে অজানা বক্তা)")
                }.trim()
            )
        } else {
            QualityCheckItem(
                "INCONSISTENT_CHARACTER", "চরিত্র সামঞ্জস্য", QualitySeverity.PASS,
                "সব চরিত্রের রঙ, মাপ ও কণ্ঠ সামঞ্জস্যপূর্ণ।"
            )
        }

        // 14. Rendering failure
        items += if (!lastRenderError.isNullOrBlank()) {
            QualityCheckItem(
                "RENDERING_FAILURE", "শেষ রেন্ডার ব্যর্থ", QualitySeverity.BLOCKING,
                lastRenderError.take(140)
            )
        } else {
            QualityCheckItem(
                "RENDERING_FAILURE", "রেন্ডার স্ট্যাটাস", QualitySeverity.PASS,
                "কোনো সক্রিয় রেন্ডার ত্রুটি নেই।"
            )
        }

        // 15. Repetitive direction (3+ consecutive scenes with identical camera angle, primary action, and location)
        val repetitiveIndices = mutableListOf<String>()
        for (i in 2 until project.scenes.size) {
            val a = project.scenes[i - 2]
            val b = project.scenes[i - 1]
            val c = project.scenes[i]
            if (a.cameraAngle == b.cameraAngle && b.cameraAngle == c.cameraAngle &&
                a.primaryAction == b.primaryAction && b.primaryAction == c.primaryAction &&
                a.locationId == b.locationId && b.locationId == c.locationId
            ) {
                repetitiveIndices += "দৃশ্য ${i - 1}–${i + 1}"
            }
        }
        items += if (repetitiveIndices.isNotEmpty()) {
            QualityCheckItem(
                "REPETITIVE_DIRECTION", "একঘেয়ে পরিচালনা", QualitySeverity.WARNING,
                "${repetitiveIndices.take(2).joinToString(", ")}-এ একই ক্যামেরা, অ্যাকশন ও লোকেশন বারবার ব্যবহৃত হয়েছে।"
            )
        } else {
            QualityCheckItem(
                "REPETITIVE_DIRECTION", "দৃশ্য বৈচিত্র্য", QualitySeverity.PASS,
                "ক্যামেরা, অ্যাকশন ও লোকেশনে ভালো বৈচিত্র্য আছে।"
            )
        }

        // 15b. Background copy-paste repetition across multi-scene stories (catches A-B-A-B or 75% single bg)
        if (project.scenes.size >= 6) {
            val locCounts = project.scenes.groupingBy { it.locationId }.eachCount()
            val topEntry = locCounts.maxByOrNull { it.value }
            val topRatio = (topEntry?.value ?: 0).toFloat() / project.scenes.size.toFloat()
            val uniqueLocs = locCounts.size
            val tooFewLocs = project.scenes.size >= 10 && uniqueLocs < 3
            items += if (topRatio > 0.60f || tooFewLocs) {
                QualityCheckItem(
                    "BACKGROUND_REPETITION", "ব্যাকগ্রাউন্ড পুনরাবৃত্তি", QualitySeverity.WARNING,
                    "${project.scenes.size} টি দৃশ্যের মধ্যে মাত্র $uniqueLocs টি লোকেশন ব্যবহৃত হয়েছে ('${topEntry?.key}' ${(topRatio * 100).toInt()}%)।"
                )
            } else {
                QualityCheckItem(
                    "BACKGROUND_REPETITION", "ব্যাকগ্রাউন্ড বৈচিত্র্য", QualitySeverity.PASS,
                    "${project.scenes.size} টি দৃশ্যে $uniqueLocs টি ভিন্ন লোকেশন ব্যবহৃত।"
                )
            }
        }

        // 16. Series continuity (for non-standalone Episode >= 2 projects)
        val series = project.series
        items += if (series != null && !series.isStandalone && series.episodeNumber >= 2) {
            val missingSeriesId = series.seriesId.isBlank()
            val missingSummary = series.previousEpisodeSummary.isBlank()
            if (missingSeriesId || missingSummary) {
                QualityCheckItem(
                    "SERIES_CONTINUITY", "পর্ব ধারাবাহিকতা অসম্পূর্ণ", QualitySeverity.WARNING,
                    buildString {
                        if (missingSeriesId) append("সিরিজ আইডি অনুপস্থিত। ")
                        if (missingSummary) append("আগের পর্বের সারাংশ নেই।")
                    }.trim()
                )
            } else {
                QualityCheckItem(
                    "SERIES_CONTINUITY", "পর্ব ধারাবাহিকতা", QualitySeverity.PASS,
                    "পর্ব ${series.episodeNumber} আগের পর্বের সাথে যুক্ত।"
                )
            }
        } else {
            QualityCheckItem(
                "SERIES_CONTINUITY", "সিরিজ সংযোগ", QualitySeverity.PASS,
                if (series != null) "পর্ব ${series.episodeNumber} প্রস্তুত।" else "একক গল্প।"
            )
        }

        // 17. Unified authoritative timeline sync (zero overlaps, zero gaps, valid speakers)
        val timeline = AuthoritativeTimelineBuilder.build(project)
        items += if (timeline.overlapCount > 0 || timeline.timelineGapCount > 0 || timeline.orphanSpeakerCount > 0) {
            QualityCheckItem(
                "TIMELINE_SYNC", "টাইমলাইন সিঙ্ক সমস্যা", QualitySeverity.BLOCKING,
                "ওভারল্যাপ: ${timeline.overlapCount}, গ্যাপ: ${timeline.timelineGapCount}, অজানা বক্তা: ${timeline.orphanSpeakerCount}।"
            )
        } else {
            QualityCheckItem(
                "TIMELINE_SYNC", "একীভূত টাইমলাইন সিঙ্ক", QualitySeverity.PASS,
                "${timeline.scenes.size} টি দৃশ্য ও ${timeline.allDialogues.size} টি সংলাপ একক ঘড়িতে সিঙ্ক করা।"
            )
        }

        // 18. Full cross-layer consistency audit (story, order, character, voice, background, scenery, action, timing, lip-sync, subtitle)
        val consistency = StoryConsistencyAuditor.audit(project)
        val blockingConsistency = consistency.categories.filter { it.severity == QualitySeverity.BLOCKING }
        val warningConsistency = consistency.categories.filter { it.severity == QualitySeverity.WARNING }
        if (blockingConsistency.isNotEmpty()) {
            blockingConsistency.forEach { cat ->
                items += QualityCheckItem(
                    id = cat.categoryId,
                    titleBn = cat.labelBn,
                    severity = QualitySeverity.BLOCKING,
                    detailBn = cat.issues.take(2).joinToString(" ")
                )
            }
        } else {
            items += QualityCheckItem(
                "NARRATION_VISUAL_ALIGNMENT",
                "গল্প-দৃশ্য-কণ্ঠ সামঞ্জস্য",
                QualitySeverity.PASS,
                "গল্প, দৃশ্য, চরিত্র, কণ্ঠ, লোকেশন, অ্যাকশন, টাইমিং ও সাবটাইটেল সামঞ্জস্যপূর্ণ।"
            )
        }
        warningConsistency.forEach { cat ->
            items += QualityCheckItem(
                id = cat.categoryId,
                titleBn = cat.labelBn,
                severity = QualitySeverity.WARNING,
                detailBn = cat.issues.take(2).joinToString(" ")
            )
        }

        return finalizeReport(items)
    }

    /**
     * Extends a project quality report with post-export file checks (INVALID_FILE & EMPTY_EXPORT).
     */
    fun inspectExportedFile(
        project: CartoonProject,
        exportedFile: File?,
        expectMp4: Boolean = true,
        lastRenderError: String? = null
    ): QualityReport {
        val base = inspectProject(project, lastRenderError)
        val extra = mutableListOf<QualityCheckItem>()

        if (exportedFile == null || !ProjectCodec.isAllowedLocalPath(exportedFile.absolutePath)) {
            extra += QualityCheckItem(
                "INVALID_FILE", "অবৈধ এক্সপোর্ট ফাইল", QualitySeverity.BLOCKING,
                "ফাইল পাথ অনুমোদিত নয় বা অনুপস্থিত।"
            )
            extra += QualityCheckItem(
                "EMPTY_EXPORT", "খালি এক্সপোর্ট", QualitySeverity.BLOCKING,
                "এক্সপোর্ট করা ফাইল তৈরি হয়নি।"
            )
        } else if (!exportedFile.exists() || !exportedFile.isFile || !exportedFile.canRead()) {
            extra += QualityCheckItem(
                "INVALID_FILE", "এক্সপোর্ট ফাইল পাওয়া যায়নি", QualitySeverity.BLOCKING,
                "${exportedFile.name} পড়া যাচ্ছে না।"
            )
            extra += QualityCheckItem(
                "EMPTY_EXPORT", "খালি এক্সপোর্ট", QualitySeverity.BLOCKING,
                "কোনো আউটপুট ডেটা নেই।"
            )
        } else {
            val len = exportedFile.length()
            val hasValidMp4Header = if (expectMp4) {
                hasMp4FtypHeader(exportedFile)
            } else true
            extra += if (expectMp4 && !hasValidMp4Header) {
                QualityCheckItem(
                    "INVALID_FILE", "অবৈধ MP4 হেডার", QualitySeverity.BLOCKING,
                    "${exportedFile.name}-এ বৈধ MP4 'ftyp' সিগনেচার নেই।"
                )
            } else {
                QualityCheckItem(
                    "INVALID_FILE", "ফাইল বৈধতা", QualitySeverity.PASS,
                    "${exportedFile.name} বৈধ।"
                )
            }
            val minBytes = if (expectMp4) 1024L else 1L
            extra += if (len < minBytes) {
                QualityCheckItem(
                    "EMPTY_EXPORT", "খালি/অসম্পূর্ণ এক্সপোর্ট", QualitySeverity.BLOCKING,
                    "ফাইল সাইজ মাত্র $len বাইট।"
                )
            } else {
                QualityCheckItem(
                    "EMPTY_EXPORT", "এক্সপোর্ট ফাইল আকার", QualitySeverity.PASS,
                    "${len / 1024} KB সংরক্ষিত।"
                )
            }
        }

        return finalizeReport(base.checks + extra)
    }

    private fun isReadableNonEmptyLocalFile(path: String): Boolean {
        if (!ProjectCodec.isAllowedLocalPath(path)) return false
        return try {
            val f = File(path)
            f.exists() && f.isFile && f.canRead() && f.length() > 0L
        } catch (_: Exception) {
            false
        }
    }

    private fun hasMp4FtypHeader(file: File): Boolean = try {
        val header = ByteArray(12)
        file.inputStream().use { ins ->
            val read = ins.read(header)
            read >= 8 &&
                header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
        }
    } catch (_: Exception) {
        false
    }

    private fun finalizeReport(items: List<QualityCheckItem>): QualityReport {
        val blocking = items.count { it.severity == QualitySeverity.BLOCKING }
        val warning = items.count { it.severity == QualitySeverity.WARNING }
        val passed = items.count { it.severity == QualitySeverity.PASS }
        val rawScore = (100 - blocking * 22 - warning * 6).coerceIn(0, 100)
        val score = if (blocking > 0) minOf(rawScore, 69) else rawScore
        val ready = blocking == 0
        val summary = when {
            blocking > 0 -> "$blocking টি গুরুতর সমস্যা আছে — এক্সপোর্টের আগে ঠিক করুন।"
            warning > 0 -> "এক্সপোর্টযোগ্য ($warning টি সতর্কতা আছে)।"
            else -> "সব মান পরীক্ষা পাস করেছে — রেন্ডারের জন্য প্রস্তুত!"
        }
        return QualityReport(
            checks = items,
            score = score,
            blockingCount = blocking,
            warningCount = warning,
            passedCount = passed,
            isExportReady = ready,
            summaryBn = summary
        )
    }
}
