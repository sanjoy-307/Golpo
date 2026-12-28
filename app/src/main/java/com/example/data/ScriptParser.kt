package com.example.data

import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.DialogueLine
import com.example.domain.newId

/**
 * Upgraded script parser preserving ALL existing scene attributes (charPoses, camera,
 * stickers, caption color/offset, voice trim, speed, pitch) when re-parsing a script.
 * Fixes the HTML prototype bug where `pz`, `cy`, `cc`, `csp`, `vp` were lost on re-parse.
 */
object ScriptParser {
    private val metaPoseRegex = Regex("^([^:：(（]{1,30})[(（]([^)）]*)[)）]\\s*([:：])\\s*(.*)$")
    private val speakerRegex = Regex("^([^:：]{1,30})[:：]\\s*(.*)$")
    private val validEmotions = setOf(
        "neutral", "happy", "sad", "angry", "fear", "surprise", "excited",
        "nervous", "serious", "emotional", "whisper", "shouting", "crying", "laughing", "calm", "funny", "scared"
    )

    fun parseIntoProject(project: CartoonProject, scriptText: String): CartoonProject {
        val chars = project.characters.ifEmpty { listOf(Catalogs.readyCharacters[0].copy(id = newId("ch"))) }
        val narrator = chars.firstOrNull { it.name == "ঘোষক" || it.name == "বর্ণনাকারী" || it.name.equals("Narrator", ignoreCase = true) }
        val oldScenes = project.scenes
        val usedOldIndices = mutableSetOf<Int>()

        var currentLoc = project.defaultLocationId
        var currentMood = project.defaultMoodId
        val builtScenes = mutableListOf<CartoonScene>()

        scriptText.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach

            if (line.startsWith("#")) {
                val tokens = line.removePrefix("#").replace('|', ',').split(',')
                tokens.map { it.trim() }.filter { it.isNotBlank() }.forEach { token ->
                    findLocationId(token)?.let { currentLoc = it }
                    findMoodId(token)?.let { currentMood = it }
                }
                return@forEach
            }

            var detectedPose: String? = null
            var speakerNameCandidate: String? = null
            var dialogueBody = line

            val poseMatch = metaPoseRegex.matchEntire(line)
            if (poseMatch != null) {
                speakerNameCandidate = poseMatch.groupValues[1].trim()
                detectedPose = findAnimationId(poseMatch.groupValues[2].trim())
                dialogueBody = poseMatch.groupValues[4].trim()
            } else {
                val spMatch = speakerRegex.matchEntire(line)
                if (spMatch != null) {
                    speakerNameCandidate = spMatch.groupValues[1].trim()
                    dialogueBody = spMatch.groupValues[2].trim()
                }
            }

            if (dialogueBody.isBlank()) return@forEach

            val matchedChar = speakerNameCandidate?.let { name ->
                val norm = name.trim().replace(Regex("\\s+"), " ")
                chars.firstOrNull { it.name.trim().replace(Regex("\\s+"), " ").equals(norm, ignoreCase = true) }
                    ?: chars.filter {
                        it.name.contains(norm, ignoreCase = true) || norm.contains(it.name, ignoreCase = true)
                    }.singleOrNull()
            }
            val speaker = matchedChar ?: narrator ?: chars.first()
            val finalText = if (matchedChar == null && speakerNameCandidate != null) {
                // Preserve unknown speaker attribution instead of silently dropping it
                "$speakerNameCandidate: $dialogueBody"
            } else {
                dialogueBody
            }

            // Try matching an existing scene to preserve voice, stickers, poses, camera, etc.
            val newIdx = builtScenes.size
            val byExactSingleLine = oldScenes.withIndex().firstOrNull { (idx, s) ->
                idx !in usedOldIndices && s.dialogues.size == 1 && s.dialogues.first().text.trim() == finalText
            }?.index
            val byCombined = oldScenes.withIndex().firstOrNull { (idx, s) ->
                idx !in usedOldIndices && s.combinedText == finalText
            }?.index
            val oldMatchIdx = byExactSingleLine ?: byCombined ?: if (newIdx in oldScenes.indices && newIdx !in usedOldIndices) newIdx else -1

            val preserved = if (oldMatchIdx >= 0) {
                usedOldIndices.add(oldMatchIdx)
                oldScenes[oldMatchIdx]
            } else null

            val existingDl = preserved?.dialogues?.firstOrNull { it.text.trim() == finalText }
                ?: preserved?.dialogues?.firstOrNull()
            val mappedEmotion = detectedPose?.let { pose ->
                when (pose) {
                    "smile" -> "happy"
                    "cry" -> "sad"
                    in validEmotions -> pose
                    else -> null
                }
            }
            val dialogueLine = if (existingDl != null) {
                val textChanged = existingDl.text.trim() != finalText
                existingDl.copy(
                    speakerId = speaker.id,
                    text = finalText,
                    emotion = mappedEmotion ?: existingDl.emotion,
                    // Clear stale audio if dialogue wording changed materially during re-parse
                    audioPath = if (textChanged) null else existingDl.audioPath,
                    audioDurationSec = if (textChanged) 0f else existingDl.audioDurationSec,
                    trimStartSec = if (textChanged) 0f else existingDl.trimStartSec,
                    trimEndSec = if (textChanged) 0f else existingDl.trimEndSec
                )
            } else {
                DialogueLine(
                    speakerId = speaker.id,
                    text = finalText,
                    emotion = mappedEmotion ?: "neutral",
                    voiceType = speaker.voiceType,
                    voiceId = speaker.voiceId,
                    speed = speaker.voiceSpeed,
                    pitch = speaker.voicePitch
                )
            }

            val cast = (preserved?.castIds ?: emptyList())
                .filter { id -> chars.any { it.id == id } }
                .toMutableList()
            if (cast.isEmpty()) {
                cast.add(speaker.id)
                chars.firstOrNull { it.id != speaker.id }?.let { cast.add(it.id) }
            } else if (speaker.id !in cast) {
                cast.add(speaker.id)
            }

            // Emit strictly ONE dialogue per parsed script line so re-parsing never duplicates lines
            val scene = if (preserved != null) {
                ProjectCodec.deepCopyScene(preserved, newIdx + 1).copy(
                    locationId = currentLoc,
                    moodId = currentMood,
                    primarySpeakerId = speaker.id,
                    primaryAction = detectedPose ?: preserved.primaryAction,
                    castIds = cast,
                    dialogues = listOf(dialogueLine)
                )
            } else {
                CartoonScene(
                    sceneNumber = newIdx + 1,
                    locationId = currentLoc,
                    moodId = currentMood,
                    castIds = cast,
                    primarySpeakerId = speaker.id,
                    primaryAction = detectedPose ?: "talk",
                    dialogues = listOf(dialogueLine)
                )
            }
            builtScenes.add(scene)
        }

        // Do not wipe existing scenes if script only contained blank or `# header` lines
        val finalScenes = builtScenes.ifEmpty { oldScenes }
        return ProjectCodec.normalize(
            project.copy(
                rawScript = scriptText,
                characters = chars,
                scenes = finalScenes,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun findLocationId(token: String): String? {
        val t = token.trim()
        return Catalogs.locations.firstOrNull {
            it.id.equals(t, ignoreCase = true) ||
                it.labelBn == t ||
                it.labelEn.equals(t, ignoreCase = true)
        }?.id ?: if (t.length >= 2) {
            Catalogs.locations.firstOrNull {
                it.labelBn.startsWith(t) || it.labelEn.startsWith(t, ignoreCase = true)
            }?.id
        } else null
    }

    private fun findMoodId(token: String): String? {
        val t = token.trim()
        return Catalogs.moods.firstOrNull {
            it.id.equals(t, ignoreCase = true) ||
                it.labelBn == t ||
                it.labelEn.equals(t, ignoreCase = true)
        }?.id
    }

    private fun findAnimationId(token: String): String? {
        val t = token.trim()
        return Catalogs.animations.firstOrNull {
            it.id.equals(t, ignoreCase = true) ||
                it.labelBn == t ||
                it.labelEn.equals(t, ignoreCase = true)
        }?.id
    }
}
