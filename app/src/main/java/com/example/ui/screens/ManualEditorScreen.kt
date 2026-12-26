package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ai.VoiceStatus
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CatalogItem
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.newId
import com.example.ui.components.CartoonPreviewSurface
import com.example.ui.components.CatalogDropdown
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.formatSecondsBn
import com.example.viewmodel.StudioViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManualEditorScreen(
    project: CartoonProject,
    savedCharacters: List<CharacterProfile>,
    selectedSceneIndex: Int,
    voiceStatus: VoiceStatus,
    aiHelperLoading: Boolean,
    isRecording: Boolean,
    recordingTarget: Pair<Int, String>?,
    undoCount: Int,
    redoCount: Int,
    vm: StudioViewModel,
    onBack: () -> Unit,
    onOpenPreview: () -> Unit,
    onOpenExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tabs = listOf("গল্প ও স্ক্রিপ্ট", "চরিত্র", "দৃশ্য ও পটভূমি", "সংলাপ ও ভয়েস", "অ্যানিমেশন ও ক্যামেরা", "সাউন্ড ও ক্যাপশন")
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var editingCharacter by remember { mutableStateOf<CharacterProfile?>(null) }
    var pendingCharImage by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var pendingAudioDialogue by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var pendingRecordDialogue by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var showVersionHistory by remember { mutableStateOf(false) }
    val versions by vm.projectVersions.collectAsState()

    val safeIdx = selectedSceneIndex.coerceIn(0, (project.scenes.size - 1).coerceAtLeast(0))
    val currentScene = project.scenes.getOrNull(safeIdx) ?: CartoonScene()
    val currentSceneDur = currentScene.effectiveDurationSec(project.settings.secondsPerChar)

    val charImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = pendingCharImage
        pendingCharImage = null
        if (uri != null && target != null) {
            vm.importCharacterImage(target.first, uri, target.second)
        }
    }

    val bgImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.importSceneBackground(safeIdx, uri)
    }

    val audioFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingAudioDialogue
        pendingAudioDialogue = null
        if (uri != null && target != null) {
            vm.importDialogueAudio(target.first, target.second, uri)
        }
    }

    val bgmFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBgmAudio(uri)
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = pendingRecordDialogue
        pendingRecordDialogue = null
        if (granted && target != null) {
            vm.toggleRecording(target.first, target.second)
        } else if (!granted) {
            vm.showPermissionDeniedMessage()
        }
    }

    // Stop active recording safely if user presses hardware back button
    BackHandler(enabled = isRecording) {
        recordingTarget?.let { (sIdx, dlId) -> vm.toggleRecording(sIdx, dlId) }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        project.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "হোমে ফিরুন")
                    }
                },
                actions = {
                    IconButton(onClick = vm::undo, enabled = undoCount > 0, modifier = Modifier.testTag("undo_button")) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = vm::redo, enabled = redoCount > 0, modifier = Modifier.testTag("redo_button")) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = vm::saveCurrentProjectNow, modifier = Modifier.testTag("editor_save_button")) {
                        Icon(Icons.Filled.Save, contentDescription = "সংরক্ষণ করুন")
                    }
                    IconButton(onClick = { showVersionHistory = true }, modifier = Modifier.testTag("editor_history_button")) {
                        Icon(Icons.Filled.History, contentDescription = "স্থায়ী ভার্সন হিস্টোরি")
                    }
                    IconButton(onClick = onOpenPreview, modifier = Modifier.testTag("editor_preview_button")) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "প্রিভিউ দেখুন")
                    }
                    IconButton(onClick = onOpenExport, modifier = Modifier.testTag("editor_export_button")) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "এক্সপোর্ট")
                    }
                }
            )
        }
    ) { padding ->
        if (showVersionHistory) {
            AlertDialog(
                onDismissRequest = { showVersionHistory = false },
                title = { Text("স্থায়ী ভার্সন হিস্টোরি (DB)") },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "অ্যাপ বন্ধ হলেও এই স্ন্যাপশটগুলো ডাটাবেসে সংরক্ষিত থাকে (Undo/Redo-এর থেকে আলাদা)।",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (versions.isEmpty()) {
                            Text(
                                text = "এখনো কোনো স্থায়ী ভার্সন সংরক্ষিত হয়নি। Save বা দৃশ্য পরিবর্তন করলে তৈরি হবে।",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            val fmt = remember { java.text.SimpleDateFormat("dd MMM, hh:mm:ss a", java.util.Locale.getDefault()) }
                            versions.forEach { ver ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ver.operation, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                            Text(
                                                fmt.format(java.util.Date(ver.timestamp)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                vm.restoreProjectVersion(ver.versionId)
                                                showVersionHistory = false
                                            },
                                            modifier = Modifier.testTag("restore_version_${ver.versionId}")
                                        ) {
                                            Text("পুনরুদ্ধার")
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showVersionHistory = false }) { Text("বন্ধ") }
                }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (aiHelperLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Compact live preview header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CartoonPreviewSurface(
                    project = project,
                    scene = currentScene,
                    localTimeSec = currentSceneDur * 0.35f,
                    sceneDurationSec = currentSceneDur,
                    bengaliTypeface = vm.activeTypeface(),
                    modifier = Modifier.height(124.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "দৃশ্য ${safeIdx + 1}/${project.scenes.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${Catalogs.locationLabel(currentScene.locationId)} • ${Catalogs.moodLabel(currentScene.moodId)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "মোট সময়: ${formatSecondsBn(project.totalDurationSec)} • ${project.settings.aspectRatio}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onOpenPreview, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("চালান")
                        }
                    }
                }
            }

            // Tabs
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, maxLines = 1) },
                        modifier = Modifier.testTag("editor_tab_$idx")
                    )
                }
            }

            // Tab body
            Box(modifier = Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (selectedTab) {
                        0 -> StoryAndScriptTab(project, vm)
                        1 -> CharactersTab(
                            project = project,
                            savedCharacters = savedCharacters,
                            onAddNew = {
                                editingCharacter = CharacterProfile(
                                    id = newId("ch"),
                                    name = "নতুন চরিত্র ${project.characters.size + 1}"
                                )
                            },
                            onEdit = { editingCharacter = it },
                            onDelete = vm::deleteCharacter,
                            onUseLibrary = vm::addCharacterFromLibrary,
                            onDeleteLibrary = vm::deleteCharacterFromLibrary,
                            onAiSuggest = { vm.aiSuggestCharacter("") { /* auto-added */ } }
                        )
                        2 -> SceneAndWorldTab(
                            project = project,
                            safeIdx = safeIdx,
                            currentScene = currentScene,
                            vm = vm,
                            onPickBgImage = {
                                bgImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                        3 -> DialogueAndVoiceTab(
                            project = project,
                            safeIdx = safeIdx,
                            currentScene = currentScene,
                            voiceStatus = voiceStatus,
                            isRecording = isRecording,
                            recordingTarget = recordingTarget,
                            vm = vm,
                            onPickAudio = { sIdx, dlId ->
                                pendingAudioDialogue = sIdx to dlId
                                audioFilePicker.launch(arrayOf("audio/*"))
                            },
                            onRecordClick = { sIdx, dlId ->
                                val hasPerm = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPerm || isRecording) {
                                    vm.toggleRecording(sIdx, dlId)
                                } else {
                                    pendingRecordDialogue = sIdx to dlId
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        )
                        4 -> AnimationAndCameraTab(project, safeIdx, currentScene, vm)
                        5 -> SoundAndCaptionTab(
                            project = project,
                            safeIdx = safeIdx,
                            currentScene = currentScene,
                            vm = vm,
                            onPickBgm = { bgmFilePicker.launch(arrayOf("audio/*")) }
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    editingCharacter?.let { target ->
        CharacterEditorDialog(
            initial = target,
            onDismiss = { editingCharacter = null },
            onSave = { updated ->
                vm.addOrUpdateCharacter(updated)
                editingCharacter = null
            },
            onSaveToLibrary = { updated ->
                vm.saveCharacterToLibrary(updated)
            },
            onPickImage = { charId, removeBg ->
                pendingCharImage = charId to removeBg
                charImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )
    }
}

@Composable
private fun StoryAndScriptTab(project: CartoonProject, vm: StudioViewModel) {
    // Directly driven by `project` so Undo/Redo and AI regenerations always stay in sync!
    StudioSectionCard(title = "গল্পের তথ্য") {
        OutlinedTextField(
            value = project.name,
            onValueChange = { vm.updateStoryMeta(it, project.title, project.concept, project.fullStory, project.moralOrEnding) },
            label = { Text("প্রজেক্টের নাম") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = project.title,
            onValueChange = { vm.updateStoryMeta(project.name, it, project.concept, project.fullStory, project.moralOrEnding) },
            label = { Text("ভিডিও শিরোনাম (Title)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = project.concept,
            onValueChange = { vm.updateStoryMeta(project.name, project.title, it, project.fullStory, project.moralOrEnding) },
            label = { Text("ধারণা / সারসংক্ষেপ") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = project.fullStory,
            onValueChange = { vm.updateStoryMeta(project.name, project.title, project.concept, it, project.moralOrEnding) },
            label = { Text("সম্পূর্ণ গল্প") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = project.moralOrEnding,
            onValueChange = { vm.updateStoryMeta(project.name, project.title, project.concept, project.fullStory, it) },
            label = { Text("সমাপ্তি / শিক্ষা") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }

    StudioSectionCard(title = "স্ক্রিপ্ট থেকে দৃশ্য তৈরি") {
        Text(
            text = "ফরম্যাট:\n# গ্রামের উঠান | সকাল\nহাশেম দাদু (smile): সুপ্রভাত ময়না!",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = project.rawScript,
            onValueChange = { vm.updateRawScript(it) },
            label = { Text("স্ক্রিপ্ট") },
            minLines = 6,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("script_input")
        )
        Button(
            onClick = { vm.parseScriptIntoScenes(project.rawScript) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("parse_script_button")
        ) {
            Text("স্ক্রিপ্ট থেকে দৃশ্য আপডেট করুন")
        }
    }
}

@Composable
private fun CharactersTab(
    project: CartoonProject,
    savedCharacters: List<CharacterProfile>,
    onAddNew: () -> Unit,
    onEdit: (CharacterProfile) -> Unit,
    onDelete: (String) -> Unit,
    onUseLibrary: (CharacterProfile) -> Unit,
    onDeleteLibrary: (String) -> Unit,
    onAiSuggest: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onAddNew,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("add_character_button")
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("নতুন চরিত্র")
        }
        OutlinedButton(
            onClick = onAiSuggest,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("AI চরিত্র")
        }
    }

    StudioSectionCard(title = "এই প্রজেক্টের চরিত্র (${project.characters.size})") {
        project.characters.forEach { ch ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEdit(ch) },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${ch.name} (${ch.age} বছর)", fontWeight = FontWeight.Bold)
                        Text(
                            "${ch.species} • ${ch.outfitType} • ভয়েস: ${ch.voiceType}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onEdit(ch) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "এডিট")
                    }
                    IconButton(onClick = { onDelete(ch.id) }, enabled = project.characters.size > 1) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "মুছে ফেলুন",
                            tint = if (project.characters.size > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        )
                    }
                }
            }
        }
    }

    if (savedCharacters.isNotEmpty()) {
        StudioSectionCard(title = "আমার রিয়ুজেবল লাইব্রেরি (${savedCharacters.size})") {
            savedCharacters.forEach { ch ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${ch.name} (${ch.species})", modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onUseLibrary(ch) }) { Text("যোগ করুন") }
                    IconButton(onClick = { onDeleteLibrary(ch.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "লাইব্রেরি থেকে মুছুন")
                    }
                }
            }
        }
    }

    StudioSectionCard(title = "রেডিমেড চরিত্র লাইব্রেরি") {
        Catalogs.readyCharacters.forEach { preset ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(preset.name, fontWeight = FontWeight.SemiBold)
                    Text(preset.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { onUseLibrary(preset) }) {
                    Text("যোগ করুন")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneAndWorldTab(
    project: CartoonProject,
    safeIdx: Int,
    currentScene: CartoonScene,
    vm: StudioViewModel,
    onPickBgImage: () -> Unit
) {
    // Timeline chip strip
    StudioSectionCard(title = "দৃশ্য টাইমলাইন (${project.scenes.size} টি)") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(project.scenes) { idx, sc ->
                val selected = idx == safeIdx
                Surface(
                    modifier = Modifier
                        .clickable { vm.selectScene(idx) }
                        .testTag("timeline_scene_$idx"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(
                            "দৃশ্য ${idx + 1}",
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            formatSecondsBn(sc.effectiveDurationSec(project.settings.secondsPerChar)),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = vm::addScene, modifier = Modifier.testTag("add_scene_button")) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" নতুন")
            }
            OutlinedButton(onClick = { vm.duplicateScene(safeIdx) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" কপি")
            }
            OutlinedButton(onClick = { vm.splitScene(safeIdx) }) {
                Icon(Icons.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" ভাগ")
            }
            OutlinedButton(onClick = { vm.deleteScene(safeIdx) }, enabled = project.scenes.size > 1) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" মুছুন")
            }
            IconButton(onClick = { vm.moveScene(safeIdx, safeIdx - 1) }, enabled = safeIdx > 0) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "বামে সরান")
            }
            IconButton(onClick = { vm.moveScene(safeIdx, safeIdx + 1) }, enabled = safeIdx < project.scenes.lastIndex) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "ডানে সরান")
            }
        }
    }

    StudioSectionCard(
        title = "পটভূমি ও পরিবেশ (দৃশ্য ${safeIdx + 1})",
        trailing = {
            OutlinedButton(onClick = { vm.aiSuggestBackground(safeIdx) }) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" AI বেছে নিন")
            }
        }
    ) {
        CatalogDropdown(
            label = "স্থান / ব্যাকগ্রাউন্ড (২৪ টি)",
            items = Catalogs.locations,
            selectedId = currentScene.locationId,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(locationId = id) } }
        )
        CatalogDropdown(
            label = "আবহাওয়া ও সময়",
            items = Catalogs.moods,
            selectedId = currentScene.moodId,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(moodId = id) } }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickBgImage, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Image, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("কাস্টম ছবি")
            }
            if (!currentScene.customBgImagePath.isNullOrBlank()) {
                OutlinedButton(onClick = { vm.updateScene(safeIdx) { it.copy(customBgImagePath = null) } }) {
                    Text("রিসেট")
                }
            }
        }

        Text(
            "দৃশ্যের স্থায়িত্ব: ${if (currentScene.durationOverrideSec > 0f) formatSecondsBn(currentScene.durationOverrideSec) else "অটো (${formatSecondsBn(currentScene.effectiveDurationSec(project.settings.secondsPerChar))})"}",
            style = MaterialTheme.typography.labelMedium
        )
        Slider(
            value = currentScene.durationOverrideSec,
            onValueChange = { v -> vm.updateScene(safeIdx) { it.copy(durationOverrideSec = if (v < 0.5f) 0f else v) } },
            valueRange = 0f..30f
        )
    }

    StudioSectionCard(title = "উপস্থিত চরিত্র ও প্রপস") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            project.characters.forEach { ch ->
                val active = ch.id in currentScene.castIds
                FilterChip(
                    selected = active,
                    onClick = {
                        vm.updateScene(safeIdx) { sc ->
                            val next = if (active && sc.castIds.size > 1) sc.castIds - ch.id else (sc.castIds + ch.id).distinct()
                            sc.copy(castIds = next)
                        }
                    },
                    label = { Text(ch.name) }
                )
            }
        }
        Text("প্রপস / অবজেক্ট", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Catalogs.props.forEach { p ->
                FilterChip(
                    selected = p.id in currentScene.props,
                    onClick = { vm.toggleSceneProp(safeIdx, p.id) },
                    label = { Text(p.labelBn) }
                )
            }
        }
        Text("স্টিকার", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Catalogs.stickerChoices.forEach { em ->
                FilterChip(
                    selected = false,
                    onClick = { vm.addSticker(safeIdx, em) },
                    label = { Text(em) }
                )
            }
        }
        if (currentScene.stickers.isNotEmpty()) {
            var selectedStickerId by remember(safeIdx, currentScene.stickers.size) {
                mutableStateOf(currentScene.stickers.lastOrNull()?.id)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                currentScene.stickers.forEach { st ->
                    FilterChip(
                        selected = st.id == selectedStickerId,
                        onClick = { selectedStickerId = st.id },
                        label = { Text("${st.emoji}") }
                    )
                }
            }
            val activeSticker = currentScene.stickers.firstOrNull { it.id == selectedStickerId }
            if (activeSticker != null) {
                Text("স্টিকার অবস্থান (ডানে-বামে): ${(activeSticker.x * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = activeSticker.x,
                    onValueChange = { vm.updateStickerPosition(safeIdx, activeSticker.id, it, activeSticker.y, activeSticker.size) },
                    valueRange = 0.05f..0.95f
                )
                Text("স্টিকার অবস্থান (উপর-নিচ): ${(activeSticker.y * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = activeSticker.y,
                    onValueChange = { vm.updateStickerPosition(safeIdx, activeSticker.id, activeSticker.x, it, activeSticker.size) },
                    valueRange = 0.05f..0.92f
                )
                Text("স্টিকার সাইজ: ${activeSticker.size.toInt()}", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = activeSticker.size,
                    onValueChange = { vm.updateStickerPosition(safeIdx, activeSticker.id, activeSticker.x, activeSticker.y, it) },
                    valueRange = 20f..120f
                )
                OutlinedButton(
                    onClick = { vm.removeSticker(safeIdx, activeSticker.id) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" নির্বাচিত স্টিকার মুছুন")
                }
            }
        }
    }
}

@Composable
private fun DialogueAndVoiceTab(
    project: CartoonProject,
    safeIdx: Int,
    currentScene: CartoonScene,
    voiceStatus: VoiceStatus,
    isRecording: Boolean,
    recordingTarget: Pair<Int, String>?,
    vm: StudioViewModel,
    onPickAudio: (Int, String) -> Unit,
    onRecordClick: (Int, String) -> Unit
) {
    var newLineText by remember { mutableStateOf("") }
    var newSpeakerId by remember { mutableStateOf(project.characters.firstOrNull()?.id.orEmpty()) }
    val safeSpeakerId = if (project.characters.any { it.id == newSpeakerId }) {
        newSpeakerId
    } else {
        project.characters.firstOrNull()?.id.orEmpty()
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.GraphicEq, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(voiceStatus.messageBn, style = MaterialTheme.typography.bodyMedium)
        }
    }

    StudioSectionCard(
        title = "নতুন সংলাপ যোগ করুন",
        trailing = {
            OutlinedButton(onClick = { vm.aiSuggestDialogue(safeIdx, newLineText) }) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" AI সংলাপ")
            }
        }
    ) {
        CatalogDropdown(
            label = "কে বলছে?",
            items = project.characters.map { CatalogItem(it.id, it.name, it.species) },
            selectedId = safeSpeakerId,
            onSelect = { newSpeakerId = it }
        )
        OutlinedTextField(
            value = newLineText,
            onValueChange = { newLineText = it },
            label = { Text("সংলাপ লিখুন") },
            minLines = 2,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_dialogue_input")
        )
        Button(
            onClick = {
                if (newLineText.isNotBlank() && safeSpeakerId.isNotBlank()) {
                    vm.addDialogue(safeIdx, safeSpeakerId, newLineText)
                    newLineText = ""
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("add_dialogue_button")
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("সংলাপ যুক্ত করুন")
        }
    }

    currentScene.dialogues.forEachIndexed { idx, dl ->
        val speakerName = project.characters.firstOrNull { it.id == dl.speakerId }?.name ?: "চরিত্র"
        val isThisRecording = isRecording && recordingTarget == (safeIdx to dl.id)
        DialogueCard(
            index = idx,
            speakerName = speakerName,
            line = dl,
            isThisRecording = isThisRecording,
            onUpdate = { updated -> vm.updateDialogue(safeIdx, dl.id) { updated } },
            onDelete = { vm.deleteDialogue(safeIdx, dl.id) },
            onTtsPreview = { vm.previewVoice(dl.text, dl.speed, dl.pitch) },
            onSynthWav = { vm.synthesizeDialogueWav(safeIdx, dl) },
            onRecord = { onRecordClick(safeIdx, dl.id) },
            onCancelRecord = { vm.cancelRecording() },
            onImportAudio = { onPickAudio(safeIdx, dl.id) },
            onClearAudio = { vm.clearDialogueAudio(safeIdx, dl.id) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogueCard(
    index: Int,
    speakerName: String,
    line: DialogueLine,
    isThisRecording: Boolean,
    onUpdate: (DialogueLine) -> Unit,
    onDelete: () -> Unit,
    onTtsPreview: () -> Unit,
    onSynthWav: () -> Unit,
    onRecord: () -> Unit,
    onCancelRecord: () -> Unit,
    onImportAudio: () -> Unit,
    onClearAudio: () -> Unit
) {
    StudioSectionCard(
        title = "সংলাপ ${index + 1} • $speakerName",
        trailing = {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "সংলাপ মুছুন", tint = MaterialTheme.colorScheme.error)
            }
        }
    ) {
        OutlinedTextField(
            value = line.text,
            onValueChange = { onUpdate(line.copy(text = it)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("গতি: ${"%.2f".format(line.speed)}x", style = MaterialTheme.typography.labelSmall)
                Slider(value = line.speed, onValueChange = { onUpdate(line.copy(speed = it)) }, valueRange = 0.5f..2f)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("পিচ: ${"%.2f".format(line.pitch)}", style = MaterialTheme.typography.labelSmall)
                Slider(value = line.pitch, onValueChange = { onUpdate(line.copy(pitch = it)) }, valueRange = 0.5f..2f)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = onTtsPreview, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Outlined.VolumeUp, contentDescription = "শুনুন", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("শুনুন", maxLines = 1)
            }
            OutlinedButton(onClick = onSynthWav, modifier = Modifier.height(48.dp)) {
                Text("WAV তৈরি", maxLines = 1)
            }
            OutlinedButton(onClick = onRecord, modifier = Modifier.height(48.dp)) {
                Icon(
                    if (isThisRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = if (isThisRecording) "রেকর্ড থামান" else "রেকর্ড শুরু",
                    modifier = Modifier.size(18.dp),
                    tint = if (isThisRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
                Text(if (isThisRecording) "থামান" else "রেকর্ড", maxLines = 1)
            }
            if (isThisRecording) {
                OutlinedButton(
                    onClick = onCancelRecord,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("cancel_recording_button")
                ) {
                    Text("বাতিল", maxLines = 1, color = MaterialTheme.colorScheme.error)
                }
            }
            OutlinedButton(onClick = onImportAudio, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Outlined.AudioFile, contentDescription = "অডিও ফাইল আমদানি", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("আমদানি", maxLines = 1)
            }
        }
        if (!line.audioPath.isNullOrBlank()) {
            val maxDur = line.audioDurationSec.coerceAtLeast(0.5f)
            val endVal = if (line.trimEndSec > 0f) line.trimEndSec.coerceIn(0f, maxDur) else maxDur
            val minGap = 0.2f.coerceAtMost(maxDur * 0.5f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "সংযুক্ত অডিও: ${formatSecondsBn(line.audioDurationSec)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                OutlinedButton(
                    onClick = onClearAudio,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_audio_button_$index")
                ) {
                    Text("অডিও সরান", maxLines = 1, color = MaterialTheme.colorScheme.error)
                }
            }
            Text("ট্রিম শুরু: ${"%.1f".format(line.trimStartSec)} সে.", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = line.trimStartSec.coerceIn(0f, maxDur),
                onValueChange = { s ->
                    val safeStart = s.coerceIn(0f, (maxDur - minGap).coerceAtLeast(0f))
                    val safeEnd = if (line.trimEndSec > 0f) line.trimEndSec.coerceIn((safeStart + minGap).coerceAtMost(maxDur), maxDur) else 0f
                    onUpdate(line.copy(trimStartSec = safeStart, trimEndSec = safeEnd))
                },
                valueRange = 0f..maxDur
            )
            Text("ট্রিম শেষ: ${"%.1f".format(endVal)} সে.", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = endVal,
                onValueChange = { e ->
                    val clamped = e.coerceIn((line.trimStartSec + minGap).coerceAtMost(maxDur), maxDur)
                    onUpdate(line.copy(trimEndSec = clamped))
                },
                valueRange = 0f..maxDur
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimationAndCameraTab(
    project: CartoonProject,
    safeIdx: Int,
    currentScene: CartoonScene,
    vm: StudioViewModel
) {
    StudioSectionCard(title = "অ্যাকশন ও অ্যানিমেশন") {
        CatalogDropdown(
            label = "প্রধান অ্যাকশন",
            items = Catalogs.animations,
            selectedId = currentScene.primaryAction,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(primaryAction = id) } }
        )
        Text("প্রতিটি চরিত্রের আলাদা ভঙ্গি", style = MaterialTheme.typography.labelMedium)
        currentScene.castIds.forEachIndexed { idx, cid ->
            val ch = project.characters.firstOrNull { it.id == cid } ?: return@forEachIndexed
            val pose = currentScene.charPoses[cid] ?: currentScene.primaryAction
            val defaultX = if (currentScene.castIds.size <= 1) 0.5f else 0.28f + (idx.toFloat() / (currentScene.castIds.size - 1).coerceAtLeast(1)) * 0.44f
            val startX = currentScene.charStartX[cid] ?: defaultX
            val endX = currentScene.charEndX[cid] ?: startX
            val depthY = currentScene.charDepthY[cid] ?: 0.5f
            CatalogDropdown(
                label = ch.name,
                items = Catalogs.animations,
                selectedId = pose,
                onSelect = { next ->
                    vm.updateScene(safeIdx) { it.copy(charPoses = it.charPoses + (cid to next)) }
                }
            )
            Text("${ch.name} শুরুর অবস্থান (X): ${(startX * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = startX.coerceIn(0.05f, 0.95f),
                onValueChange = { v -> vm.updateScene(safeIdx) { it.copy(charStartX = it.charStartX + (cid to v)) } },
                valueRange = 0.05f..0.95f
            )
            Text("${ch.name} শেষের অবস্থান (X): ${(endX * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = endX.coerceIn(0.05f, 0.95f),
                onValueChange = { v -> vm.updateScene(safeIdx) { it.copy(charEndX = it.charEndX + (cid to v)) } },
                valueRange = 0.05f..0.95f
            )
            Text("${ch.name} গভীরতা (Y): ${(depthY * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = depthY.coerceIn(0f, 1f),
                onValueChange = { v -> vm.updateScene(safeIdx) { it.copy(charDepthY = it.charDepthY + (cid to v)) } },
                valueRange = 0f..1f
            )
        }
    }

    StudioSectionCard(title = "ক্যামেরা অ্যাঙ্গেল ও মুভমেন্ট") {
        CatalogDropdown(
            label = "ক্যামেরা অ্যাঙ্গেল",
            items = Catalogs.cameraAngles,
            selectedId = currentScene.cameraAngle,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(cameraAngle = id) } }
        )
        CatalogDropdown(
            label = "ক্যামেরা মুভমেন্ট",
            items = Catalogs.cameraMovements,
            selectedId = currentScene.cameraMovement,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(cameraMovement = id) } }
        )
        Text("জুম: ${"%.2f".format(currentScene.cameraZoom)}x", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = currentScene.cameraZoom,
            onValueChange = { v -> vm.updateScene(safeIdx) { it.copy(cameraZoom = v) } },
            valueRange = 1.0f..2.2f
        )
        CatalogDropdown(
            label = "ট্রানজিশন",
            items = Catalogs.transitions,
            selectedId = currentScene.transition,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(transition = id) } }
        )
        CatalogDropdown(
            label = "কালার ফিল্টার",
            items = Catalogs.filters,
            selectedId = currentScene.filter,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(filter = id) } }
        )
        CatalogDropdown(
            label = "লাইটিং / আলোর আবহ",
            items = Catalogs.lightingOptions,
            selectedId = currentScene.lighting,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(lighting = id) } },
            testTag = "scene_lighting_dropdown"
        )
    }

    StudioSectionCard(title = "ভিজ্যুয়াল স্টাইল ও ফরম্যাট") {
        Text(
            text = "প্রোডাকশন ফরম্যাট",
            style = MaterialTheme.typography.labelLarge
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag("manual_production_format_row")
        ) {
            Catalogs.productionFormats.forEach { fmt ->
                FilterChip(
                    selected = project.settings.productionFormat == fmt.id,
                    onClick = { vm.updateSettings { it.copy(productionFormat = fmt.id) } },
                    label = { Text(fmt.labelBn) },
                    modifier = Modifier.testTag("manual_format_chip_${fmt.id}")
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("9:16" to "9:16 (Reels/Shorts)", "16:9" to "16:9 (YouTube)").forEach { (r, lbl) ->
                FilterChip(
                    selected = project.settings.aspectRatio == r,
                    onClick = { vm.updateSettings { it.copy(aspectRatio = r) } },
                    label = { Text(lbl) }
                )
            }
        }
        CatalogDropdown(
            label = "ভিজ্যুয়াল স্টাইল",
            items = Catalogs.visualStyles,
            selectedId = project.settings.visualStyle,
            onSelect = { id -> vm.updateSettings { it.copy(visualStyle = id) } }
        )
    }
}

@Composable
private fun SoundAndCaptionTab(
    project: CartoonProject,
    safeIdx: Int,
    currentScene: CartoonScene,
    vm: StudioViewModel,
    onPickBgm: () -> Unit
) {
    StudioSectionCard(title = "সাউন্ড এফেক্ট ও মিউজিক") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatalogDropdown(
                label = "SFX (এই দৃশ্যের)",
                items = Catalogs.sfxList,
                selectedId = currentScene.sfxId,
                onSelect = { id -> vm.updateScene(safeIdx) { it.copy(sfxId = id) } },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { vm.previewSfx(currentScene.sfxId) }) {
                Icon(Icons.Outlined.VolumeUp, contentDescription = "SFX শুনুন")
            }
        }
        CatalogDropdown(
            label = "ব্যাকগ্রাউন্ড মিউজিক মুড",
            items = Catalogs.bgmMoods,
            selectedId = project.settings.bgmMood,
            onSelect = { id -> vm.updateSettings { it.copy(bgmMood = id) } }
        )
        CatalogDropdown(
            label = "অ্যাম্বিয়েন্ট সাউন্ড (এই দৃশ্যের)",
            items = Catalogs.ambientSounds,
            selectedId = currentScene.ambientSound,
            onSelect = { id -> vm.updateScene(safeIdx) { it.copy(ambientSound = id) } },
            testTag = "editor_ambient_dropdown"
        )
        OutlinedButton(onClick = onPickBgm, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.AudioFile, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("নিজের MP3/M4A মিউজিক আমদানি")
        }
        Text("মিউজিক ভলিউম: ${(project.settings.musicFileVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = project.settings.musicFileVolume,
            onValueChange = { v -> vm.updateSettings { it.copy(musicFileVolume = v, bgmVolume = v) } },
            valueRange = 0f..1f
        )
        Text("অ্যাম্বিয়েন্ট ভলিউম: ${(project.settings.ambientVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = project.settings.ambientVolume,
            onValueChange = { v -> vm.updateSettings { it.copy(ambientVolume = v) } },
            valueRange = 0f..1f
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("কথার সময় মিউজিক কমবে (Ducking)")
            Switch(
                checked = project.settings.duckBgmOnSpeech,
                onCheckedChange = { c -> vm.updateSettings { it.copy(duckBgmOnSpeech = c) } }
            )
        }
    }

    StudioSectionCard(title = "সাবটাইটেল / ক্যাপশন") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("ক্যাপশন চালু রাখুন")
            Switch(
                checked = project.settings.captionOn,
                onCheckedChange = { c -> vm.updateSettings { it.copy(captionOn = c) } }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("শব্দে শব্দে দেখান (Word-by-Word)")
            Switch(
                checked = project.settings.captionWordByWord,
                onCheckedChange = { c -> vm.updateSettings { it.copy(captionWordByWord = c) } }
            )
        }
        ColorSwatchRow(
            label = "ক্যাপশন রং",
            selectedHex = project.settings.captionColorHex,
            swatches = listOf("#FFD93D", "#FFFFFF", "#72F5E8", "#FF8A2B", "#FF6B8B"),
            onSelect = { hex -> vm.updateSettings { it.copy(captionColorHex = hex) } }
        )
        Text("ক্যাপশন সাইজ: ${project.settings.captionSize.toInt()}", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = project.settings.captionSize,
            onValueChange = { v -> vm.updateSettings { it.copy(captionSize = v) } },
            valueRange = 14f..38f
        )
        Text("ক্যাপশন অবস্থান (উপর-নিচ)", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = project.settings.captionY,
            onValueChange = { v -> vm.updateSettings { it.copy(captionY = v) } },
            valueRange = 300f..590f
        )
        if (project.references.customFontName.isNotBlank()) {
            Text(
                text = "সক্রিয় কাস্টম ফন্ট: ${project.references.customFontName}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
