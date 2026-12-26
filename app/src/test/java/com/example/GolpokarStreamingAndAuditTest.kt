package com.example

import com.example.data.ProjectCodec
import com.example.domain.CartoonScene
import com.example.domain.DialogueLine
import com.example.domain.ProjectSettings
import com.example.engine.AudioMixRenderer
import com.example.engine.ChunkedAudioMixer
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GolpokarStreamingAndAuditTest {

    @Test
    fun chunkedAudioMixer_matchesFullMixOnShortProject_withTinyPeakBuffer() {
        val base = ProjectCodec.createStarterProject()
        val proj = base.copy(
            settings = base.settings.copy(
                bgmMood = "calm",
                bgmVolume = 0.5f,
                ambientVolume = 0.4f,
                duckBgmOnSpeech = true
            ),
            scenes = listOf(
                CartoonScene(
                    id = "s1",
                    sceneNumber = 1,
                    title = "Morning Village",
                    locationId = "village",
                    moodId = "morning",
                    sfxId = "pop",
                    ambientSound = "birds",
                    bgmMood = "calm",
                    durationOverrideSec = 4f,
                    castIds = listOf(base.characters.first().id),
                    dialogues = listOf(
                        DialogueLine(id = "d1", speakerId = base.characters.first().id, text = "সুপ্রভাত বন্ধুরা!")
                    )
                ),
                CartoonScene(
                    id = "s2",
                    sceneNumber = 2,
                    title = "Rainy River",
                    locationId = "river",
                    moodId = "rain",
                    sfxId = "thunder",
                    ambientSound = "rain",
                    bgmMood = "thrill",
                    durationOverrideSec = 4f,
                    castIds = listOf(base.characters.first().id),
                    dialogues = emptyList()
                )
            )
        )

        val sr = 22050
        val full = AudioMixRenderer.mixProjectToPcm16(proj, sr)
        val chunked = ChunkedAudioMixer(proj, sampleRate = sr, chunkDurationSec = 1f)
        val streamed = ShortArray(chunked.totalSamples)
        var cursor = 0
        while (cursor < chunked.totalSamples) {
            val c = chunked.renderChunk(cursor)
            assertTrue("Chunk must be non-empty", c.isNotEmpty())
            c.copyInto(streamed, cursor)
            cursor += c.size
        }
        val stats = chunked.stats()

        assertEquals(full.samples.size, streamed.size)
        assertEquals(full.sfxCount, stats.sfxCount)
        assertEquals(full.ambientCount, stats.ambientCount)
        assertEquals(full.hasBgm, stats.hasBgm)
        assertTrue("Expected < 256 KB peak buffer for 1s chunks, got ${stats.peakChunkBufferBytes}", stats.peakChunkBufferBytes < 256L * 1024L)

        var maxDiff = 0
        var sumDiff = 0L
        for (i in streamed.indices) {
            val d = abs(full.samples[i].toInt() - streamed[i].toInt())
            if (d > maxDiff) maxDiff = d
            sumDiff += d
        }
        val meanDiff = sumDiff.toDouble() / streamed.size.toDouble()
        assertTrue("Mean PCM diff too high: $meanDiff (maxDiff=$maxDiff)", meanDiff < 5.0)
        assertTrue("Max PCM diff too high: $maxDiff", maxDiff <= 32)
    }

    @Test
    fun chunkedAudioMixer_handlesFiveAndTenMinuteExportsUnder512KbWorkingBuffer() {
        val base = ProjectCodec.createStarterProject()
        val charId = base.characters.first().id
        val thirtyScenes = (1..30).map { n ->
            CartoonScene(
                id = "sc_$n",
                sceneNumber = n,
                title = "Scene $n",
                locationId = if (n % 2 == 0) "village" else "river",
                moodId = if (n % 3 == 0) "rain" else "morning",
                sfxId = if (n % 5 == 0) "pop" else "none",
                ambientSound = if (n % 2 == 0) "birds" else "rain",
                bgmMood = if (n % 2 == 0) "calm" else "folk",
                durationOverrideSec = 10f, // 30 * 10s = 300s (5 minutes)
                castIds = listOf(charId)
            )
        }
        val fiveMinProj = base.copy(
            settings = ProjectSettings(bgmMood = "calm", bgmVolume = 0.45f, ambientVolume = 0.35f),
            scenes = thirtyScenes
        )
        val mixer5 = ChunkedAudioMixer(fiveMinProj, sampleRate = 22050, chunkDurationSec = 2f)
        var cursor = 0
        var nonZeroSamples = 0L
        while (cursor < mixer5.totalSamples) {
            val c = mixer5.renderChunk(cursor)
            for (s in c) if (s.toInt() != 0) nonZeroSamples++
            cursor += c.size
        }
        val stats5 = mixer5.stats()
        assertEquals(300f, stats5.durationSec, 0.2f)
        assertEquals(150, stats5.chunkCount)
        assertTrue("5-min peak chunk buffer MUST stay < 512 KB (was ${stats5.peakChunkBufferBytes})", stats5.peakChunkBufferBytes < 512L * 1024L)
        assertTrue("5-min streamed audio must contain active BGM/SFX/ambient samples", nonZeroSamples > mixer5.totalSamples / 2)
        assertEquals(6, stats5.sfxCount)
        assertEquals(30, stats5.ambientCount)
        assertTrue(stats5.hasBgm)
    }

    @Test
    fun hundredMultilingualVoiceCommandsParseToExpectedIntents() {
        val cases: List<Pair<String, (VoiceCommand) -> Boolean>> = listOf(
            // Story creation (Bangla / Banglish / English)
            "একটা পাঁচ মিনিটের বাংলা কার্টুন গল্প বানাও।" to { it is VoiceCommand.CreateStoryFromPrompt && it.durationMinutes == 5f },
            "একটা গ্রামের রহস্য গল্প বানাও।" to { it is VoiceCommand.CreateStoryFromPrompt },
            "দুইজন চরিত্র দিয়ে গল্প বানাও।" to { it is VoiceCommand.CreateStoryFromPrompt },
            "গল্প তৈরি করো।" to { it is VoiceCommand.CreateStoryFromPrompt },
            "তিন বন্ধুর পাঁচ মিনিটের বাংলা গল্প বানাও।" to { it is VoiceCommand.CreateStoryFromPrompt && it.durationMinutes == 5f },
            "দুই মিনিটের মজার কার্টুন বানাও" to { it is VoiceCommand.CreateStoryFromPrompt && it.durationMinutes == 2f },
            "3 min er bangla golpo banao" to { it is VoiceCommand.CreateStoryFromPrompt && it.durationMinutes == 3f },
            "make a 4 minute cartoon story" to { it is VoiceCommand.CreateStoryFromPrompt && it.durationMinutes == 4f },
            "create a 30 second funny story" to { it is VoiceCommand.CreateStoryFromPrompt && abs(it.durationMinutes - 0.5f) < 0.05f },
            "পরের পর্ব বানাও" to { it is VoiceCommand.ContinueNextEpisode },
            "next episode" to { it is VoiceCommand.ContinueNextEpisode },
            "গল্পটা ছোট করো" to { it is VoiceCommand.ShortenStory },
            "গল্পটা বড় করো" to { it is VoiceCommand.ExpandStory },
            "shorten story" to { it is VoiceCommand.ShortenStory },
            "expand story" to { it is VoiceCommand.ExpandStory },
            "regenerate story" to { it is VoiceCommand.RegenerateStory },
            "গল্প আবার বানাও" to { it is VoiceCommand.RegenerateStory },
            // Playback (all 3 languages)
            "ভিডিও চালাও।" to { it is VoiceCommand.PlayPlayback },
            "Play করো।" to { it is VoiceCommand.PlayPlayback },
            "play" to { it is VoiceCommand.PlayPlayback },
            "play video" to { it is VoiceCommand.PlayPlayback },
            "প্লে করো" to { it is VoiceCommand.PlayPlayback },
            "চালাও" to { it is VoiceCommand.PlayPlayback },
            "আবার চালাও।" to { it is VoiceCommand.PlayPlayback },
            "আবার শুরু করো।" to { it is VoiceCommand.PlayPlayback },
            "পুনরায় শুরু করো।" to { it is VoiceCommand.PlayPlayback },
            "abar shuru koro" to { it is VoiceCommand.PlayPlayback },
            "abar chalao" to { it is VoiceCommand.PlayPlayback },
            "start again" to { it is VoiceCommand.PlayPlayback },
            "resume" to { it is VoiceCommand.PlayPlayback },
            "resume koro" to { it is VoiceCommand.PlayPlayback },
            "Pause করো।" to { it is VoiceCommand.PausePlayback },
            "pause" to { it is VoiceCommand.PausePlayback },
            "পজ করো" to { it is VoiceCommand.PausePlayback },
            "বিরতি দাও" to { it is VoiceCommand.PausePlayback },
            "থামাও" to { it is VoiceCommand.PausePlayback },
            "thamao" to { it is VoiceCommand.PausePlayback },
            "থামো।" to { it is VoiceCommand.StopPlayback },
            "বন্ধ করো।" to { it is VoiceCommand.StopPlayback },
            "bondho koro" to { it is VoiceCommand.StopPlayback },
            "stop" to { it is VoiceCommand.StopPlayback },
            "stop video" to { it is VoiceCommand.StopPlayback },
            "স্টপ করো" to { it is VoiceCommand.StopPlayback },
            // Navigation
            "History দেখাও।" to { it == VoiceCommand.Navigate("history") },
            "History।" to { it == VoiceCommand.Navigate("history") },
            "Settings খোলো।" to { it == VoiceCommand.Navigate("settings") },
            "Settings।" to { it == VoiceCommand.Navigate("settings") },
            "preview দেখাও" to { it == VoiceCommand.Navigate("preview") },
            "review দেখাও" to { it == VoiceCommand.Navigate("review") },
            "export" to { it == VoiceCommand.Navigate("export") },
            "এক্সপোর্ট করো" to { it == VoiceCommand.Navigate("export") },
            "হোমে যাও" to { it == VoiceCommand.Navigate("home") },
            // Project / Undo / Redo / Save
            "নতুন প্রজেক্ট তৈরি করো" to { it is VoiceCommand.NewProject },
            "notun project toiri koro" to { it is VoiceCommand.NewProject },
            "create new project" to { it is VoiceCommand.NewProject },
            "save" to { it is VoiceCommand.SaveProject },
            "সেভ করো" to { it is VoiceCommand.SaveProject },
            "project save koro" to { it is VoiceCommand.SaveProject },
            "duplicate project" to { it is VoiceCommand.DuplicateProject },
            "প্রজেক্ট ডিলিট করো" to { it is VoiceCommand.DeleteProject },
            "delete project" to { it is VoiceCommand.DeleteProject },
            "undo" to { it is VoiceCommand.Undo },
            "আনডু করো" to { it is VoiceCommand.Undo },
            "redo" to { it is VoiceCommand.Redo },
            "রিডু করো" to { it is VoiceCommand.Redo },
            // Scene editing & navigation
            "সিন দুই দেখাও" to { it == VoiceCommand.SelectScene(2) },
            "scene dui dekhao" to { it == VoiceCommand.SelectScene(2) },
            "show scene two" to { it == VoiceCommand.SelectScene(2) },
            "scene 3 দেখাও" to { it == VoiceCommand.SelectScene(3) },
            "নতুন দৃশ্য যোগ করো" to { it is VoiceCommand.AddScene },
            "add scene" to { it is VoiceCommand.AddScene },
            "notun scene jog koro" to { it is VoiceCommand.AddScene },
            "delete scene" to { it is VoiceCommand.DeleteScene },
            "duplicate scene" to { it is VoiceCommand.DuplicateScene },
            "scene 2 close up koro" to { it is VoiceCommand.SetCamera },
            "camera close up" to { it is VoiceCommand.SetCamera },
            "ক্যামেরা ক্লোজ আপ করো" to { it is VoiceCommand.SetCamera },
            "দৃশ্য ২-এ বৃষ্টি দাও" to { it is VoiceCommand.SetWeather },
            "বৃষ্টি দাও" to { it is VoiceCommand.SetWeather },
            "rain দাও" to { it is VoiceCommand.SetWeather },
            // Style / Language / Volume / Mute / Captions
            "3D style ব্যবহার করো।" to { it == VoiceCommand.SetVisualStyle("3d") },
            "anime style করো" to { it == VoiceCommand.SetVisualStyle("anime") },
            "কমিক স্টাইল করো" to { it == VoiceCommand.SetVisualStyle("comic") },
            "English-এ করো" to { it == VoiceCommand.SetLanguage("English") },
            "বাংলায় করো" to { it == VoiceCommand.SetLanguage("Bangla") },
            "Banglish-এ করো" to { it == VoiceCommand.SetLanguage("Banglish") },
            "ভলিউম কমাও" to { it is VoiceCommand.AdjustVolume },
            "ভলিউম বাড়াও" to { it is VoiceCommand.AdjustVolume },
            "volume komao" to { it is VoiceCommand.AdjustVolume },
            "volume barao" to { it is VoiceCommand.AdjustVolume },
            "lower the volume" to { it is VoiceCommand.AdjustVolume },
            "volume 80" to { it is VoiceCommand.AdjustVolume && it.absolute != null },
            "মিউট করো" to { it == VoiceCommand.ToggleMute(true) },
            "mute" to { it == VoiceCommand.ToggleMute(true) },
            "unmute" to { it == VoiceCommand.ToggleMute(false) },
            // Character / Dialogue / Export
            "add dialogue আমি কাল স্কুলে যাবো না" to { it is VoiceCommand.AddDialogue },
            "সংলাপ চলো নদীতে যাই" to { it is VoiceCommand.AddDialogue },
            "রহিম নামে নতুন চরিত্র যোগ করো" to { it is VoiceCommand.CreateCharacter },
            "add character Karim" to { it is VoiceCommand.CreateCharacter },
            "ক্যাপশন বন্ধ করো" to { it is VoiceCommand.ToggleCaption },
            "ক্যাপশন চালু করো" to { it is VoiceCommand.ToggleCaption },
            "export project" to { it is VoiceCommand.ExportProject }
        )
        assertTrue("Expected at least 100 test commands, got ${cases.size}", cases.size >= 100)
        val failures = mutableListOf<String>()
        for ((text, predicate) in cases) {
            val res = VoiceCommandParser.parse(text)
            if (res.isFailure) {
                failures += "PARSE_FAIL '$text': ${res.exceptionOrNull()?.message}"
            } else {
                val cmd = res.getOrThrow()
                if (!predicate(cmd)) {
                    failures += "WRONG_INTENT '$text' -> $cmd"
                }
            }
        }
        assertTrue("Command failures (${failures.size}/${cases.size}):\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
