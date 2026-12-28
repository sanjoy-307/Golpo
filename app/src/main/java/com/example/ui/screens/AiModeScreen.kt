package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CatalogItem
import com.example.domain.Catalogs
import com.example.domain.ReferenceAssets
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.UnifiedPipelineStages
import com.example.ui.components.CatalogDropdown
import com.example.ui.components.StudioErrorCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.StudioTeal

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiModeScreen(
    aiState: AiGenerationState,
    onBack: () -> Unit,
    onGenerate: (AiModeConfig) -> Unit,
    onCancel: () -> Unit,
    onRetryReset: () -> Unit,
    modifier: Modifier = Modifier,
    referenceAssets: ReferenceAssets = ReferenceAssets(),
    referenceAnalyzing: Boolean = false,
    onPickReferenceVideo: () -> Unit = {},
    onPickStyleImage: () -> Unit = {},
    onPickCustomFont: () -> Unit = {},
    onAnalyzeReferenceVideo: () -> Unit = {},
    onClearReference: (String) -> Unit = {},
    sessionNonce: Int = 0,
    onNewStory: () -> Unit = {},
    latestSeriesTitle: String = ""
) {
    val aiConfigSaver = remember {
        mapSaver(
            save = { c: AiModeConfig ->
                mapOf(
                    "idea" to c.storyIdea,
                    "len" to c.storyLengthMinutes,
                    "type" to c.storyType,
                    "ctype" to c.customStoryType,
                    "chartype" to c.characterType,
                    "mainname" to c.mainCharacterName,
                    "ccount" to c.characterCount,
                    "lang" to c.language,
                    "voice" to c.voiceStyle,
                    "style" to c.visualStyle,
                    "ending" to c.storyEnding,
                    "world" to c.worldPreference,
                    "refnotes" to c.referenceNotes,
                    "format" to c.productionFormat,
                    "epnum" to c.episodeNumber,
                    "struct" to c.narrativeStructure,
                    "narrator" to c.storytellerMode,
                    "contseries" to c.continueSeriesId
                )
            },
            restore = { m ->
                AiModeConfig(
                    storyIdea = m["idea"] as? String ?: "",
                    storyLengthMinutes = m["len"] as? Float ?: 2f,
                    storyType = m["type"] as? String ?: "moral",
                    customStoryType = m["ctype"] as? String ?: "",
                    characterType = m["chartype"] as? String ?: "mixed",
                    mainCharacterName = m["mainname"] as? String ?: "",
                    characterCount = m["ccount"] as? Int ?: 0,
                    language = m["lang"] as? String ?: "Bangla",
                    voiceStyle = m["voice"] as? String ?: "auto",
                    visualStyle = m["style"] as? String ?: "cartoon2d",
                    storyEnding = m["ending"] as? String ?: "ai_decide",
                    worldPreference = m["world"] as? String ?: "ai_decide",
                    referenceNotes = m["refnotes"] as? String ?: "",
                    productionFormat = m["format"] as? String ?: "normal",
                    episodeNumber = m["epnum"] as? Int ?: 1,
                    narrativeStructure = m["struct"] as? String ?: "auto",
                    storytellerMode = m["narrator"] as? String ?: "auto",
                    continueSeriesId = m["contseries"] as? String ?: ""
                )
            }
        )
    }
    var config by rememberSaveable(stateSaver = aiConfigSaver) { mutableStateOf(AiModeConfig()) }
    var useCustomLength by rememberSaveable { mutableStateOf(false) }
    var lastAppliedSessionNonce by rememberSaveable { mutableIntStateOf(sessionNonce) }
    var userTouchedLength by rememberSaveable { mutableStateOf(false) }
    var userTouchedFormat by rememberSaveable { mutableStateOf(false) }
    var userTouchedStoryType by rememberSaveable { mutableStateOf(false) }
    var userTouchedEnding by rememberSaveable { mutableStateOf(false) }
    var userTouchedCharCount by rememberSaveable { mutableStateOf(false) }
    var userTouchedLanguage by rememberSaveable { mutableStateOf(false) }
    var userTouchedStyle by rememberSaveable { mutableStateOf(false) }
    var showAdvancedOptions by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sessionNonce) {
        if (sessionNonce != lastAppliedSessionNonce) {
            config = AiModeConfig()
            useCustomLength = false
            userTouchedLength = false
            userTouchedFormat = false
            userTouchedStoryType = false
            userTouchedEnding = false
            userTouchedCharCount = false
            userTouchedLanguage = false
            userTouchedStyle = false
            lastAppliedSessionNonce = sessionNonce
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("AI MODE — গল্প তৈরি") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ai_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "পিছনে")
                    }
                },
                actions = {
                    if (aiState !is AiGenerationState.Running) {
                        TextButton(
                            onClick = onNewStory,
                            modifier = Modifier.testTag("ai_new_story_button")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("নতুন গল্প")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (aiState) {
                    is AiGenerationState.Running -> {
                        val stages = UnifiedPipelineStages.labelsBn
                        val activeIdx = aiState.stageIndex.coerceIn(0, stages.lastIndex)
                        StudioSectionCard(title = "গল্পকার আপনার কার্টুন তৈরি করছে...") {
                            LinearProgressIndicator(
                                progress = { ((activeIdx + 1f) / stages.size).coerceIn(0.1f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "ধাপ ${activeIdx + 1}/${stages.size}: ${stages[activeIdx]}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "গল্পকার AI স্টুডিও",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                stages.forEachIndexed { idx, step ->
                                    val done = idx < activeIdx
                                    val active = idx == activeIdx
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        when {
                                            done -> Icon(Icons.Filled.CheckCircle, contentDescription = "সম্পন্ন", tint = StudioTeal, modifier = Modifier.size(20.dp))
                                            active -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            else -> Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            )
                                        }
                                        Text(
                                            text = step,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            color = if (done || active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("ai_cancel_button")
                            ) {
                                Icon(Icons.Outlined.Cancel, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("বাতিল করুন")
                            }
                        }
                    }

                    else -> {
                        if (aiState is AiGenerationState.Error) {
                            StudioErrorCard(
                                title = aiState.title,
                                reason = aiState.reason,
                                actionHint = aiState.actionHint,
                                onRetry = {
                                    onRetryReset()
                                    onGenerate(config)
                                },
                                onNewStory = onNewStory,
                                onDismiss = onRetryReset
                            )
                        }

                        // Quick One-Click Natural Language Creation
                        val quickBrief = remember(config.storyIdea, config) {
                            NaturalStoryPromptParser.parse(config.storyIdea, config)
                        }
                        val buildEffectiveConfig: () -> AiModeConfig = {
                            if (config.storyIdea.isNotBlank()) {
                                val p = quickBrief.config
                                config.copy(
                                    storyLengthMinutes = if (userTouchedLength) config.storyLengthMinutes else p.storyLengthMinutes,
                                    productionFormat = if (userTouchedFormat) config.productionFormat else p.productionFormat,
                                    storyType = if (userTouchedStoryType) config.storyType else p.storyType,
                                    storyEnding = if (userTouchedEnding) config.storyEnding else p.storyEnding,
                                    characterCount = if (userTouchedCharCount) config.characterCount else p.characterCount,
                                    language = if (userTouchedLanguage) config.language else p.language,
                                    visualStyle = if (userTouchedStyle) config.visualStyle else p.visualStyle,
                                    worldPreference = if (config.worldPreference != "ai_decide") config.worldPreference else p.worldPreference,
                                    narrativeStructure = if (config.narrativeStructure !in setOf("auto", "ai_decide")) config.narrativeStructure else p.narrativeStructure,
                                    storytellerMode = if (config.storytellerMode !in setOf("auto", "ai_decide")) config.storytellerMode else p.storytellerMode,
                                    continueSeriesId = config.continueSeriesId.ifBlank { p.continueSeriesId },
                                    episodeNumber = p.episodeNumber,
                                    requestedCastSpecs = p.requestedCastSpecs
                                )
                            } else config
                        }
                        StudioSectionCard(title = "১. অটোমেটিক গল্প তৈরি — শুধু বলুন বা লিখুন") {
                            Text(
                                text = "একটি সাধারণ কথা লিখলেই গল্পকার AI নিজে গল্প, চরিত্র, কণ্ঠ, দৃশ্য, ব্যাকগ্রাউন্ড, ক্যামেরা, মিউজিক, SFX ও সাবটাইটেল তৈরি করবে।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = config.storyIdea,
                                onValueChange = { config = config.copy(storyIdea = it) },
                                label = { Text("এক লাইনে গল্প লিখুন (বাকিটা AI ডিরেক্টর সাজাবে)") },
                                placeholder = { Text("যেমন: ২ মিনিটের একটা শিক্ষামূলক বাংলা কার্টুন গল্প বানাও") },
                                minLines = 3,
                                maxLines = 5,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_story_idea_input")
                            )
                            if (quickBrief.isEpisodeContinuationRequest && latestSeriesTitle.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.fillMaxWidth().testTag("ai_series_continuity_badge")
                                ) {
                                    Text(
                                        text = "ধারাবাহিক সিরিজ: '$latestSeriesTitle'-এর চরিত্র ও কণ্ঠ অক্ষুণ্ণ রেখে পরের পর্ব তৈরি হবে।",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            if (config.storyIdea.isNotBlank() && quickBrief.detectedHintsBn.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.testTag("ai_detected_hints")
                                ) {
                                    quickBrief.detectedHintsBn.forEach { hint ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = StudioTeal.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = hint,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = StudioTeal,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    val applied = buildEffectiveConfig()
                                    config = applied
                                    onGenerate(applied)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("ai_quick_create_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("এক ক্লিকে তৈরি করুন (Auto Director)", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { showAdvancedOptions = !showAdvancedOptions },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("ai_advanced_options_toggle")
                            ) {
                                Text(
                                    if (showAdvancedOptions) "ঐচ্ছিক সেটিংস লুকান"
                                    else "উন্নত / ঐচ্ছিক সেটিংস (দরকার না হলে ছোঁয়ার প্রয়োজন নেই)"
                                )
                            }
                        }

                        if (showAdvancedOptions) {

                        // Story Length
                        StudioSectionCard(title = "২. গল্পের দৈর্ঘ্য") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Catalogs.storyLengths.forEach { (mins, label) ->
                                    FilterChip(
                                        selected = !useCustomLength && config.storyLengthMinutes == mins,
                                        onClick = {
                                            useCustomLength = false
                                            userTouchedLength = true
                                            config = config.copy(storyLengthMinutes = mins)
                                        },
                                        label = { Text(label) }
                                    )
                                }
                                FilterChip(
                                    selected = useCustomLength,
                                    onClick = {
                                        useCustomLength = true
                                        userTouchedLength = true
                                    },
                                    label = { Text("কাস্টম") }
                                )
                            }
                            if (useCustomLength) {
                                Text(
                                    text = "দৈর্ঘ্য: ${"%.1f".format(config.storyLengthMinutes)} মিনিট",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Slider(
                                    value = config.storyLengthMinutes,
                                    onValueChange = {
                                        userTouchedLength = true
                                        config = config.copy(storyLengthMinutes = it)
                                    },
                                    valueRange = 0.5f..8f
                                )
                            }
                        }

                        // Story Type, Production Format & Ending
                        StudioSectionCard(title = "৩. প্রোডাকশন ফরম্যাট, ধরন ও সমাপ্তি") {
                            Text(
                                text = "প্রোডাকশন ফরম্যাট (যেমন: সাধারণ / নাটক / ধারাবাহিক / রোবটিক)",
                                style = MaterialTheme.typography.labelLarge
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.testTag("ai_production_format_row")
                            ) {
                                Catalogs.productionFormats.forEach { fmt ->
                                    FilterChip(
                                        selected = config.productionFormat == fmt.id,
                                        onClick = {
                                            userTouchedFormat = true
                                            config = config.copy(productionFormat = fmt.id)
                                        },
                                        label = { Text(fmt.labelBn) },
                                        modifier = Modifier.testTag("ai_format_chip_${fmt.id}")
                                    )
                                }
                            }
                            CatalogDropdown(
                                label = "গল্পের ধরন (Story Type)",
                                items = Catalogs.storyTypes,
                                selectedId = config.storyType,
                                onSelect = {
                                    userTouchedStoryType = true
                                    config = config.copy(storyType = it)
                                },
                                testTag = "ai_story_type_dropdown"
                            )
                            if (config.storyType == "custom") {
                                OutlinedTextField(
                                    value = config.customStoryType,
                                    onValueChange = {
                                        userTouchedStoryType = true
                                        config = config.copy(customStoryType = it)
                                    },
                                    label = { Text("নিজের গল্পের ধরন লিখুন") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            CatalogDropdown(
                                label = "সমাপ্তি (Ending)",
                                items = Catalogs.endings,
                                selectedId = config.storyEnding,
                                onSelect = {
                                    userTouchedEnding = true
                                    config = config.copy(storyEnding = it)
                                },
                                testTag = "ai_story_ending_dropdown"
                            )
                        }

                        // Characters
                        StudioSectionCard(title = "৪. চরিত্রের বিবরণ") {
                            CatalogDropdown(
                                label = "চরিত্রের ধরন",
                                items = Catalogs.characterTypes,
                                selectedId = config.characterType,
                                onSelect = { config = config.copy(characterType = it) }
                            )
                            OutlinedTextField(
                                value = config.mainCharacterName,
                                onValueChange = { config = config.copy(mainCharacterName = it) },
                                label = { Text("প্রধান চরিত্রের নাম (ঐচ্ছিক)") },
                                placeholder = { Text("ফাঁকা রাখলে AI নিজে নাম দেবে") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "মোট চরিত্র সংখ্যা: ${if (config.characterCount == 0) "AI নিজে ঠিক করবে" else "${config.characterCount} জন"}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "AI ঠিক করবে", 2 to "২ জন", 3 to "৩ জন", 4 to "৪ জন", 5 to "৫ জন").forEach { (cnt, lbl) ->
                                    FilterChip(
                                        selected = config.characterCount == cnt,
                                        onClick = {
                                            userTouchedCharCount = true
                                            config = config.copy(characterCount = cnt)
                                        },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                        }

                        // Language, Voice, Visual Style, World
                        StudioSectionCard(title = "৫. ভাষা, ভয়েস ও ভিজ্যুয়াল স্টাইল") {
                            Text("ভাষা", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Catalogs.languages.forEach { lang ->
                                    FilterChip(
                                        selected = config.language == lang,
                                        onClick = {
                                            userTouchedLanguage = true
                                            config = config.copy(language = lang)
                                        },
                                        label = { Text(lang) }
                                    )
                                }
                            }
                            CatalogDropdown(
                                label = "ভয়েস স্টাইল",
                                items = Catalogs.voiceStyles,
                                selectedId = config.voiceStyle,
                                onSelect = { config = config.copy(voiceStyle = it) }
                            )
                            CatalogDropdown(
                                label = "ভিজ্যুয়াল স্টাইল",
                                items = Catalogs.visualStyles,
                                selectedId = config.visualStyle,
                                onSelect = {
                                    userTouchedStyle = true
                                    config = config.copy(visualStyle = it)
                                }
                            )
                            CatalogDropdown(
                                label = "পটভূমি / জগৎ",
                                items = listOf(CatalogItem("ai_decide", "AI গল্প অনুযায়ী বেছে নেবে", "AI Decide")) + Catalogs.locations,
                                selectedId = config.worldPreference,
                                onSelect = { config = config.copy(worldPreference = it) }
                            )
                        }

                        // Optional Reference Inputs (Video, Style Image, Custom Font)
                        StudioSectionCard(title = "৬. রেফারেন্স ইনপুট (ঐচ্ছিক)") {
                            Text(
                                text = "অগ্রাধিকার: আপনার গল্প ও নির্দেশনা > চরিত্রের সামঞ্জস্য > স্টাইল ছবি > রেফারেন্স ভিডিও > কাস্টম ফন্ট।",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onPickReferenceVideo,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("ai_pick_ref_video_button")
                            ) {
                                Icon(Icons.Outlined.Movie, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (referenceAssets.referenceVideoName.isNotBlank()) {
                                        "ভিডিও: ${referenceAssets.referenceVideoName}"
                                    } else "রেফারেন্স ভিডিও নির্বাচন (MP4)"
                                )
                            }
                            if (!referenceAssets.referenceVideoPath.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = onAnalyzeReferenceVideo,
                                        enabled = !referenceAnalyzing,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("ai_analyze_ref_video_button")
                                    ) {
                                        if (referenceAnalyzing) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("বিশ্লেষণ হচ্ছে...")
                                        } else {
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("ভিডিও স্টাইল বিশ্লেষণ")
                                        }
                                    }
                                    IconButton(onClick = { onClearReference("video") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "ভিডিও সরান")
                                    }
                                }
                            }
                            referenceAssets.styleProfile?.let { profile ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = StudioTeal.copy(alpha = 0.12f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("বিশ্লেষিত স্টাইল প্রোফাইল", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = StudioTeal)
                                        if (profile.summary.isNotBlank()) Text(profile.summary, style = MaterialTheme.typography.bodySmall)
                                        Text("গতি: ${profile.pacing} • শক্তি: ${profile.movementEnergy} • আলো: ${Catalogs.lightingLabel(profile.lightingStyle)}", style = MaterialTheme.typography.labelSmall)
                                        if (profile.cameraLanguage.isNotBlank()) Text("ক্যামেরা: ${profile.cameraLanguage}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onPickStyleImage,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("ai_pick_style_image_button")
                                ) {
                                    Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (referenceAssets.styleImageName.isNotBlank()) "স্টাইল ছবি: ${referenceAssets.styleImageName}" else "স্টাইল রেফারেন্স ছবি নির্বাচন",
                                        maxLines = 1
                                    )
                                }
                                if (!referenceAssets.styleImagePath.isNullOrBlank()) {
                                    IconButton(onClick = { onClearReference("style") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "স্টাইল ছবি সরান")
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onPickCustomFont,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("ai_pick_font_button")
                                ) {
                                    Icon(Icons.Outlined.FontDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (referenceAssets.customFontName.isNotBlank()) "ফন্ট: ${referenceAssets.customFontName}" else "কাস্টম ফন্ট (.ttf/.otf)",
                                        maxLines = 1
                                    )
                                }
                                if (!referenceAssets.customFontPath.isNullOrBlank()) {
                                    IconButton(onClick = { onClearReference("font") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "ফন্ট সরান")
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = config.referenceNotes,
                                onValueChange = { config = config.copy(referenceNotes = it) },
                                label = { Text("স্টাইল/অ্যাকশন নির্দেশনা (ঐচ্ছিক)") },
                                placeholder = { Text("যেমন: ট্র্যাকিং শট, প্রাণবন্ত অ্যাকশন, সোনালি আলো") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Button(
                            onClick = {
                                val applied = buildEffectiveConfig()
                                config = applied
                                onGenerate(applied)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("ai_generate_button"),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("AI দিয়ে সম্পূর্ণ কার্টুন তৈরি করুন", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        } // end showAdvancedOptions

                        Spacer(Modifier.height(84.dp))
                    }
                }
            }
        }
    }
}
