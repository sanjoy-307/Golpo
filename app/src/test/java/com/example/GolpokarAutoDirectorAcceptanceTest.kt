package com.example

import com.example.data.ProjectCodec
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AiStoryDirector
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.SeriesContinuityBuilder
import com.example.engine.StoryConsistencyAuditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end verification of the 10 user-specified AI Mode acceptance workflows
 * across prompt parsing, Story Director decisions, Series Bible Episode 1->2->3 continuity,
 * orphan-speaker elimination, and persistence round-trip.
 *
 * NOTE: Live Gemini network calls, real mic capture, human Bangla TTS listening,
 * GPU Skia rendering, and hardware MediaCodec playback are NOT exercised here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GolpokarAutoDirectorAcceptanceTest {

    @Test
    fun allTenUserAcceptancePromptsParseAccurately() {
        // 1. ২ মিনিটের একটা শিক্ষামূলক গল্প বানাও।
        val p1 = NaturalStoryPromptParser.parse("২ মিনিটের একটা শিক্ষামূলক গল্প বানাও।")
        assertEquals(2f, p1.config.storyLengthMinutes, 0.01f)
        assertEquals("educational", p1.config.storyType)
        assertTrue(p1.isFullStoryBrief)

        // 2. ৩ মিনিটের একটা বাংলা comedy cartoon বানাও।
        val p2 = NaturalStoryPromptParser.parse("৩ মিনিটের একটা বাংলা comedy cartoon বানাও।")
        assertEquals(3f, p2.config.storyLengthMinutes, 0.01f)
        assertEquals("funny", p2.config.storyType)
        assertEquals("Bangla", p2.config.language)
        assertEquals("cartoon2d", p2.config.visualStyle)

        // 3. ৪ মিনিটের একটা adventure story বানাও।
        val p3 = NaturalStoryPromptParser.parse("৪ মিনিটের একটা adventure story বানাও।")
        assertEquals(4f, p3.config.storyLengthMinutes, 0.01f)
        assertEquals("adventure", p3.config.storyType)

        // 4. ৫ মিনিটের একটা emotional family story বানাও।
        val p4 = NaturalStoryPromptParser.parse("৫ মিনিটের একটা emotional family story বানাও।")
        assertEquals(5f, p4.config.storyLengthMinutes, 0.01f)
        assertEquals("emotional", p4.config.storyType)

        // 5. একটা mystery story বানাও যেখানে ৫টা character থাকবে।
        val p5 = NaturalStoryPromptParser.parse("একটা mystery story বানাও যেখানে ৫টা character থাকবে।")
        assertEquals("mystery", p5.config.storyType)
        assertEquals(5, p5.config.characterCount)

        // 6. আগের গল্পের Episode 2 বানাও।
        val p6 = NaturalStoryPromptParser.parse("আগের গল্পের Episode 2 বানাও।")
        assertTrue("Must detect Episode 2 continuation", p6.isEpisodeContinuationRequest)
        assertEquals(2, p6.config.episodeNumber)

        // 7. Episode 2-তে আগের character এবং voice একই রাখো।
        val p7 = NaturalStoryPromptParser.parse("Episode 2-তে আগের character এবং voice একই রাখো।")
        assertTrue("Must detect continuation for Episode 2 lock instruction", p7.isEpisodeContinuationRequest)
        assertEquals(2, p7.config.episodeNumber)

        // 8. একটা বৃদ্ধ, একটা শিশু, একজন নারী এবং দুইজন পুরুষ character দিয়ে গল্প বানাও।
        val p8 = NaturalStoryPromptParser.parse("একটা বৃদ্ধ, একটা শিশু, একজন নারী এবং দুইজন পুরুষ character দিয়ে গল্প বানাও।")
        assertEquals("Must infer total 5 requested characters: ${p8.config.requestedCastSpecs}", 5, p8.config.characterCount)
        assertEquals(1, p8.config.requestedCastSpecs.count { it == "elder" })
        assertEquals(1, p8.config.requestedCastSpecs.count { it == "child" })
        assertEquals(1, p8.config.requestedCastSpecs.count { it == "female" })
        assertEquals(2, p8.config.requestedCastSpecs.count { it == "male" })

        // 9. গল্পটা নিজে সুন্দর করে direct করো, যেখানে প্রয়োজন সেখানে music, SFX, camera movement এবং background ব্যবহার করো।
        val p9 = NaturalStoryPromptParser.parse("গল্পটা নিজে সুন্দর করে direct করো, যেখানে প্রয়োজন সেখানে music, SFX, camera movement এবং background ব্যবহার করো।")
        assertTrue(p9.isFullStoryBrief)

        // 10. আমি শুধু idea দিচ্ছি, বাকি সব তুমি নিজে তৈরি করো।
        val p10 = NaturalStoryPromptParser.parse("আমি শুধু idea দিচ্ছি, বাকি সব তুমি নিজে তৈরি করো। একটা গ্রামের ছেলে স্কুলে গিয়ে সমস্যা সমাধান করল।")
        assertEquals("educational", p10.config.storyType)
        assertEquals("school", p10.config.worldPreference)
        assertTrue(p10.isFullStoryBrief)
    }

    @Test
    fun storyDirectorMakesContextualDecisionsAndRepairsMismatches() {
        val chars = listOf(
            CharacterProfile(id = "c1", name = "দাদু", age = 68, gender = "male", voiceType = "elder", personality = "জ্ঞানী দাদু"),
            CharacterProfile(id = "c2", name = "রিনি", age = 8, gender = "child", voiceType = "child", personality = "কৌতূহলী"),
            CharacterProfile(id = "c3", name = "মা", age = 34, gender = "female", voiceType = "female", personality = "মমতাময়ী"),
            CharacterProfile(id = "c4", name = "রফিক", age = 38, gender = "male", voiceType = "male", personality = "সাহসী"),
            CharacterProfile(id = "c5", name = "সজীব", age = 26, gender = "male", voiceType = "male", personality = "মজার")
        )
        val rawScenes = listOf(
            // Outdoor rain + thunder cue with wrong noon/static/none defaults
            CartoonScene(
                id = "s1", sceneNumber = 1, title = "ঝড়ের শুরু",
                locationId = "village", moodId = "noon", lighting = "natural",
                cameraAngle = "wide", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c1", "c2"), primarySpeakerId = "c1", primaryAction = "stand",
                dialogues = listOf(DialogueLine(id = "d1", speakerId = "c1", text = "বাইরে খুব বৃষ্টি ও বজ্রপাত হচ্ছে!", emotion = "neutral"))
            ),
            // Indoor room mentioning rain -> MUST NOT get rain mood or rain ambient indoors!
            CartoonScene(
                id = "s2", sceneNumber = 2, title = "ঘরের ভেতরে কথা",
                locationId = "room", moodId = "noon", lighting = "natural",
                cameraAngle = "wide", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c3", "c2"), primarySpeakerId = "c3", primaryAction = "talk",
                dialogues = listOf(DialogueLine(id = "d2", speakerId = "c3", text = "বৃষ্টি থামা পর্যন্ত আমরা ঘরে বসেই গল্প করব।", emotion = "calm"))
            ),
            // Emotional dialogue -> closeup + soft + sad BGM + dolly_in
            CartoonScene(
                id = "s3", sceneNumber = 3, title = "ক্ষমার মুহূর্ত",
                locationId = "porch", moodId = "evening", lighting = "natural",
                cameraAngle = "wide", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c2", "c3"), primarySpeakerId = "c2", primaryAction = "talk",
                dialogues = listOf(DialogueLine(id = "d3", speakerId = "c2", text = "আমাকে ক্ষমা করো, আমার খুব মন খারাপ।", emotion = "emotional"))
            ),
            // Action mismatch: says "দৌড়াও" while sitting!
            CartoonScene(
                id = "s4", sceneNumber = 4, title = "বিপদের তাড়া",
                locationId = "vroad", moodId = "noon", lighting = "natural",
                cameraAngle = "wide", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c4", "c5"), primarySpeakerId = "c4", primaryAction = "sit",
                dialogues = listOf(DialogueLine(id = "d4", speakerId = "c4", text = "সাবধান, বিপদ আসছে! তাড়াতাড়ি দৌড়াও!", emotion = "scared"))
            ),
            // Comedy cue
            CartoonScene(
                id = "s5", sceneNumber = 5, title = "মজার ভুল",
                locationId = "market", moodId = "morning", lighting = "natural",
                cameraAngle = "wide", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c5", "c2"), primarySpeakerId = "c5", primaryAction = "talk",
                dialogues = listOf(DialogueLine(id = "d5", speakerId = "c5", text = "হা হা! আমি তো ভুল করে জুতো উল্টো পরেছি!", emotion = "laughing"))
            ),
            // Educational cue
            CartoonScene(
                id = "s6", sceneNumber = 6, title = "ক্লাসরুম ব্যাখ্যা",
                locationId = "classroom", moodId = "morning", lighting = "dramatic",
                cameraAngle = "extreme_closeup", cameraMovement = "static", bgmMood = "none", ambientSound = "none", sfxId = "none",
                castIds = listOf("c1", "c2"), primarySpeakerId = "c1", primaryAction = "talk",
                dialogues = listOf(DialogueLine(id = "d6", speakerId = "c1", text = "কীভাবে বিদ্যুৎ তৈরি হয় তার নিয়ম ব্যাখ্যা করি।", emotion = "neutral"))
            )
        )
        val rawProject = CartoonProject(
            id = "proj_dir", name = "ডিরেক্টর টেস্ট", title = "ডিরেক্টর টেস্ট",
            characters = chars, scenes = rawScenes, settings = ProjectSettings(bgmMood = "none")
        )

        val result = AiStoryDirector.directAndRepair(rawProject)
        val directed = result.project
        val s1 = directed.scenes[0]
        val s2 = directed.scenes[1]
        val s3 = directed.scenes[2]
        val s4 = directed.scenes[3]
        val s5 = directed.scenes[4]
        val s6 = directed.scenes[5]

        assertEquals("Outdoor rain scene gets rain mood", "rain", s1.moodId)
        assertEquals("Outdoor rain scene gets rain ambient", "rain", s1.ambientSound)
        assertEquals("Outdoor thunder scene gets thunder sfx", "thunder", s1.sfxId)

        assertTrue("Indoor room must NEVER get rain mood", s2.moodId != "rain")
        assertTrue("Indoor room must NEVER get rain ambient", s2.ambientSound != "rain")

        assertEquals("Emotional scene gets closeup", "closeup", s3.cameraAngle)
        assertEquals("Emotional scene gets soft lighting", "soft", s3.lighting)
        assertEquals("Emotional scene gets sad BGM", "sad", s3.bgmMood)

        assertEquals("Danger scene gets dramatic lighting", "dramatic", s4.lighting)
        assertEquals("Danger scene gets thrill BGM", "thrill", s4.bgmMood)
        assertEquals("Action mismatch 'sit' must auto-repair to 'run'", "run", s4.primaryAction)

        assertEquals("Comedy scene gets fun BGM", "fun", s5.bgmMood)
        assertEquals("Comedy scene gets boing SFX", "boing", s5.sfxId)

        assertEquals("Educational scene gets medium framing", "medium", s6.cameraAngle)
        assertEquals("Educational scene gets ding SFX", "ding", s6.sfxId)
        assertEquals("Educational scene resets dramatic to natural", "natural", s6.lighting)

        assertEquals("All 5 characters must have unique voiceIds", 5, directed.characters.map { it.voiceId }.distinct().size)
        assertFalse("Consistency audit must have 0 blockers: ${StoryConsistencyAuditor.audit(directed).blockingReasons}", StoryConsistencyAuditor.audit(directed).isBlocked)
        assertTrue("Hard export lock must pass", Mp4VideoExporter.validateCharacterVoiceLock(directed).isSuccess)
        assertTrue("Summary must be non-blank", AiStoryDirector.summarizeDecisionsBn(result.decisions).isNotBlank())
    }

    @Test
    fun seriesBibleEpisode1ToEpisode2ToEpisode3RemapsWithoutOrphans() {
        // Episode 1
        val ep1Raw = CartoonProject(
            id = "ep1", name = "লাল লণ্ঠন", title = "লাল লণ্ঠন",
            concept = "দাদু ও রিনি লাল লণ্ঠনের রহস্য খুঁজছে।",
            moralOrEnding = "তারা নদীর ঘাটে একটি গোপন মানচিত্র পেল।",
            characters = listOf(
                CharacterProfile(id = "orig_dadu", name = "হাশেম দাদু", age = 68, gender = "male", voiceType = "elder", personality = "জ্ঞানী দাদু", shirtColorHex = "#FFFFFF", outfitType = "panjabi"),
                CharacterProfile(id = "orig_rini", name = "রিনি", age = 8, gender = "child", voiceType = "child", personality = "কৌতূহলী", shirtColorHex = "#E05263", outfitType = "frock")
            ),
            scenes = listOf(
                CartoonScene(
                    id = "ep1_s1", sceneNumber = 1, title = "রহস্যময় মানচিত্র",
                    locationId = "river", moodId = "evening", props = listOf("lantern", "compass"),
                    castIds = listOf("orig_dadu", "orig_rini"), primarySpeakerId = "orig_dadu", sceneRole = "cliffhanger",
                    dialogues = listOf(DialogueLine(id = "ep1_d1", speakerId = "orig_dadu", text = "এই মানচিত্র আমাদের গুহায় নিয়ে যাবে।", emotion = "serious"))
                )
            ),
            aiConfig = AiModeConfig(storyIdea = "লাল লণ্ঠনের রহস্য", requestedCastSpecs = listOf("elder", "child"))
        )
        val ep1 = AiStoryDirector.directAndRepair(ep1Raw).project.let {
            it.copy(series = SeriesContinuityBuilder.initializeEpisode1Series(it))
        }
        val ep1Dadu = ep1.characters.first { it.id == "orig_dadu" }
        val ep1Rini = ep1.characters.first { it.id == "orig_rini" }

        // Simulate Episode 2 generated by cloud AI with brand-new random IDs & slightly drifted colors/voices!
        val ep2AiOutput = CartoonProject(
            id = "ep2", name = "লাল লণ্ঠন পর্ব ২", title = "লাল লণ্ঠন পর্ব ২",
            concept = "গুহার ভেতরে নতুন দরজার খোঁজ।",
            characters = listOf(
                CharacterProfile(id = "new_ai_1", name = "হাশেম দাদু", age = 68, gender = "male", voiceType = "elder", voiceId = "vp_drifted_1", shirtColorHex = "#000000"),
                CharacterProfile(id = "new_ai_2", name = "রিনি", age = 8, gender = "child", voiceType = "child", voiceId = "vp_drifted_2", shirtColorHex = "#00FF00"),
                CharacterProfile(id = "new_ai_3", name = "মাস্টার করিম", age = 44, gender = "male", voiceType = "male", personality = "শিক্ষক")
            ),
            scenes = listOf(
                CartoonScene(
                    id = "ep2_s1", sceneNumber = 1, title = "গুহার মুখ",
                    locationId = "underground", moodId = "night", props = listOf("key_glow"),
                    castIds = listOf("new_ai_1", "new_ai_2", "new_ai_3"), primarySpeakerId = "new_ai_2",
                    dialogues = listOf(
                        DialogueLine(id = "ep2_d1", speakerId = "new_ai_1", text = "সাবধানে পা ফেলো, ভেতরে খুব অন্ধকার।", emotion = "serious"),
                        DialogueLine(id = "ep2_d2", speakerId = "new_ai_2", text = "দাদু, দেখো চাবিটা জ্বলছে!", emotion = "excited"),
                        DialogueLine(id = "ep2_d3", speakerId = "new_ai_3", text = "এটা খুব পুরোনো ইতিহাস।", emotion = "calm")
                    )
                )
            )
        )

        val ep2Direct = AiStoryDirector.directAndRepair(ep2AiOutput, previousEpisode = ep1)
        val ep2Series = SeriesContinuityBuilder.buildNextEpisodeInfo(ep1).copy(
            lockedCharacterIds = ep2Direct.project.characters.map { it.id }
        )
        val ep2 = ep2Direct.project.copy(series = ep2Series)

        // Verify ZERO orphan speakers, IDENTICAL character IDs, IDENTICAL outfits/colors/voices!
        val ep2Dadu = ep2.characters.first { it.name == "হাশেম দাদু" }
        val ep2Rini = ep2.characters.first { it.name == "রিনি" }
        assertEquals("orig_dadu", ep2Dadu.id)
        assertEquals(ep1Dadu.voiceId, ep2Dadu.voiceId)
        assertEquals(ep1Dadu.voicePitch, ep2Dadu.voicePitch, 0.001f)
        assertEquals(ep1Dadu.shirtColorHex, ep2Dadu.shirtColorHex)
        assertEquals("orig_rini", ep2Rini.id)
        assertEquals(ep1Rini.voiceId, ep2Rini.voiceId)
        assertEquals(ep1Rini.shirtColorHex, ep2Rini.shirtColorHex)
        assertEquals(3, ep2.characters.size)
        assertEquals(3, ep2.characters.map { it.voiceId }.distinct().size)
        assertEquals(listOf("orig_dadu", "orig_rini", "new_ai_3"), ep2.scenes.first().dialogues.map { it.speakerId })
        assertEquals("Episode 2 series number", 2, ep2.series!!.episodeNumber)
        assertTrue("Important objects carried from Ep1", "lantern" in ep2.series!!.importantObjects)
        assertTrue("Previous ending preserved", ep2.series!!.previousEndingSummary.contains("মানচিত্র"))

        // Brief must contain exact voiceId & appearance for Episode 3 prompt!
        val ep3Brief = SeriesContinuityBuilder.formatContinuityBrief(ep2)
        assertTrue(ep3Brief.contains(ep1Dadu.voiceId))
        assertTrue(ep3Brief.contains("lantern"))
        assertTrue(ep3Brief.contains("মানচিত্র"))

        // Verify full ProjectCodec JSON round-trip preserves Series Bible & requestedCastSpecs
        val encoded = ProjectCodec.toJson(ep2.copy(aiConfig = ep1.aiConfig))
        val decoded = ProjectCodec.fromJson(encoded).getOrNull()
        assertNotNull(decoded)
        assertEquals(listOf("elder", "child"), decoded!!.aiConfig!!.requestedCastSpecs)
        assertEquals(listOf("orig_dadu", "orig_rini", "new_ai_3"), decoded.series!!.lockedCharacterIds)
        assertTrue(decoded.series!!.importantObjects.contains("lantern"))

        assertFalse("Episode 2 must have 0 blocking consistency defects: ${StoryConsistencyAuditor.audit(ep2).blockingReasons}", StoryConsistencyAuditor.audit(ep2).isBlocked)
        assertTrue("Episode 2 export lock must pass", Mp4VideoExporter.validateCharacterVoiceLock(ep2).isSuccess)
        assertTrue("Quality check must pass with no blocking defects", QualityCheckEngine.inspectProject(ep2).isExportReady)
    }
}
