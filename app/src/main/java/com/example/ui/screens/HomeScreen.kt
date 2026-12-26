package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.HistoryIntegrityReport
import com.example.data.HistoryMediaStatus
import com.example.domain.CartoonProject
import com.example.ui.components.formatSecondsBn
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioIndigoBright
import com.example.ui.theme.StudioMarigold
import com.example.ui.theme.StudioMarigoldDark
import com.example.ui.theme.StudioTeal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val labelBn: String) {
    ALL("সব"),
    EXPORTED("ভিডিও প্রস্তুত"),
    SERIES("সিরিজ"),
    AI("AI"),
    MANUAL("Manual")
}

@Composable
fun HomeScreen(
    projects: List<CartoonProject>,
    diagnosticsText: String,
    onOpenAiMode: () -> Unit,
    onOpenManualMode: () -> Unit,
    onCreateNewProject: () -> Unit,
    onOpenProject: (CartoonProject) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDuplicateProject: (CartoonProject) -> Unit,
    onDeleteProject: (String) -> Unit,
    onImportJson: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenVoiceCommand: () -> Unit = {},
    themeModeLabel: String = "সিস্টেম",
    onCycleTheme: () -> Unit = {},
    historyIntegrity: HistoryIntegrityReport = HistoryIntegrityReport(),
    onPreviewProject: (CartoonProject) -> Unit = onOpenProject,
    onExportProject: (CartoonProject) -> Unit = onOpenProject,
    onContinueNextEpisode: (CartoonProject) -> Unit = {},
    onRescanIntegrity: () -> Unit = {},
    openHistoryNonce: Int = 0,
    openSettingsNonce: Int = 0,
    ttsResponseEnabled: Boolean = true,
    onToggleTtsResponse: (Boolean) -> Unit = {},
    visualStyle: String = "cartoon2d",
    onChangeVisualStyle: (String) -> Unit = {},
    renderQuality: String = "good",
    onChangeRenderQuality: (String) -> Unit = {},
    aspectRatio: String = "9:16",
    onChangeAspectRatio: (String) -> Unit = {}
) {
    var showDiagnostics by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CartoonProject?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<CartoonProject?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    val listState = rememberLazyListState()

    LaunchedEffect(openHistoryNonce) {
        if (openHistoryNonce > 0) {
            selectedFilter = HistoryFilter.ALL
            searchQuery = ""
            listState.animateScrollToItem(5)
        }
    }
    LaunchedEffect(openSettingsNonce) {
        if (openSettingsNonce > 0) {
            showDiagnostics = true
        }
    }

    val filteredProjects = remember(projects, searchQuery, selectedFilter, historyIntegrity) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        projects.filter { proj ->
            val status = historyIntegrity.statusByProjectId[proj.id] ?: HistoryMediaStatus.DRAFT
            val matchesFilter = when (selectedFilter) {
                HistoryFilter.ALL -> true
                HistoryFilter.EXPORTED -> status == HistoryMediaStatus.READY
                HistoryFilter.SERIES -> proj.series != null && !proj.series.isStandalone
                HistoryFilter.AI -> proj.sourceMode == "ai"
                HistoryFilter.MANUAL -> proj.sourceMode != "ai"
            }
            val matchesQuery = q.isEmpty() ||
                proj.name.lowercase(Locale.ROOT).contains(q) ||
                proj.title.lowercase(Locale.ROOT).contains(q) ||
                proj.series?.seriesTitle?.lowercase(Locale.ROOT)?.contains(q) == true ||
                proj.language.lowercase(Locale.ROOT).contains(q)
            matchesFilter && matchesQuery
        }
    }

    Box(modifier = modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Header Card
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_home_hero),
                            contentDescription = "গল্পকার কার্টুন স্টুডিও ব্যানার",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.15f),
                                            StudioIndigo.copy(alpha = 0.88f)
                                        )
                                    )
                                )
                        )
                        IconButton(
                            onClick = { showDiagnostics = true },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                                .testTag("diagnostics_button")
                        ) {
                            Icon(
                                Icons.Outlined.MedicalInformation,
                                contentDescription = "ডিভাইস ডায়াগনস্টিকস",
                                tint = Color.White
                            )
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "গল্পকার স্টুডিও",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                text = "একটি ছোট ধারণা থেকে সম্পূর্ণ বাংলা কার্টুন গল্প, চরিত্র, দৃশ্য ও ভিডিও তৈরি করুন।",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.92f)
                            )
                        }
                    }
                }
            }

            // Two Main Modes: AI MODE & MANUAL MODE
            item {
                Text(
                    text = "কীভাবে তৈরি করবেন?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ModeSelectionCard(
                        title = "AI MODE",
                        subtitle = "সহজ কিছু প্রশ্নের উত্তর দিন, AI পুরো গল্প, চরিত্র ও দৃশ্য তৈরি করবে।",
                        badge = "সহজ ও দ্রুত",
                        accent = StudioMarigoldDark,
                        softBg = StudioMarigold.copy(alpha = 0.16f),
                        icon = Icons.Filled.AutoAwesome,
                        onClick = onOpenAiMode,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_mode_card")
                    )
                    ModeSelectionCard(
                        title = "MANUAL MODE",
                        subtitle = "চরিত্র, ব্যাকগ্রাউন্ড, সংলাপ, ভয়েস ও ক্যামেরা নিজে নিয়ন্ত্রণ করুন।",
                        badge = "পূর্ণ নিয়ন্ত্রণ",
                        accent = StudioIndigoBright,
                        softBg = StudioIndigoBright.copy(alpha = 0.12f),
                        icon = Icons.Filled.MovieCreation,
                        onClick = onOpenManualMode,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_mode_card")
                    )
                }
            }

            // Quick Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onCreateNewProject,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("new_project_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("নতুন প্রজেক্ট")
                    }
                    OutlinedButton(
                        onClick = onImportJson,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("import_json_button")
                    ) {
                        Icon(Icons.Outlined.FileOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("JSON ইমপোর্ট")
                    }
                }
            }

            // Utility Actions: Voice Command, Theme, Help
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenVoiceCommand,
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp)
                            .testTag("home_voice_button")
                    ) {
                        Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ভয়েস", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onCycleTheme,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("home_theme_button")
                    ) {
                        Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(themeModeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showHelp = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("home_help_button")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("সহায়তা", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Saved Projects / Local History Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "প্রজেক্ট ও হিস্ট্রি (${projects.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = onRescanIntegrity,
                        modifier = Modifier.testTag("history_rescan_button")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "হিস্ট্রি ফাইল পুনরায় যাচাই করুন")
                    }
                }
            }

            // Non-auto-delete assurance + honest integrity summary
            item {
                val hasIssue = historyIntegrity.missingMediaCount > 0 ||
                    historyIntegrity.failedExportCount > 0 ||
                    historyIntegrity.corruptedDbRowCount > 0 ||
                    historyIntegrity.orphanExportFiles.isNotEmpty()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (hasIssue) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (hasIssue) Icons.Outlined.WarningAmber else Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = if (hasIssue) MaterialTheme.colorScheme.error else StudioTeal,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "কোনো প্রজেক্ট বা ভিডিও স্বয়ংক্রিয়ভাবে মুছে ফেলা হয় না — আপনি নিজে ডিলিট না করা পর্যন্ত সব ডিভাইসে সংরক্ষিত থাকে।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (hasIssue) {
                                val notes = buildList {
                                    if (historyIntegrity.missingMediaCount > 0) add("${historyIntegrity.missingMediaCount}টি ভিডিও ফাইল অনুপস্থিত")
                                    if (historyIntegrity.failedExportCount > 0) add("${historyIntegrity.failedExportCount}টি এক্সপোর্ট ব্যর্থ")
                                    if (historyIntegrity.corruptedDbRowCount > 0) add("${historyIntegrity.corruptedDbRowCount}টি ক্ষতিগ্রস্ত রেকর্ড")
                                    if (historyIntegrity.orphanExportFiles.isNotEmpty()) add("${historyIntegrity.orphanExportFiles.size}টি সংযোগবিহীন MP4")
                                }
                                Text(
                                    text = "যাচাই ফলাফল: ${notes.joinToString(" • ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Search & Filter Controls
            if (projects.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("প্রজেক্ট, সিরিজ বা ভাষা খুঁজুন...") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("history_search_input")
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HistoryFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = selectedFilter == filter,
                                    onClick = { selectedFilter = filter },
                                    label = { Text(filter.labelBn) },
                                    modifier = Modifier.testTag("history_filter_${filter.name.lowercase(Locale.ROOT)}")
                                )
                            }
                        }
                    }
                }
            }

            if (projects.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_studio),
                                contentDescription = "কোনো সেভ করা প্রজেক্ট নেই",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(140.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            Text(
                                text = "এখনো কোনো প্রজেক্ট সেভ হয়নি",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "উপরের AI MODE অথবা MANUAL MODE বেছে নিয়ে আপনার প্রথম কার্টুন গল্প শুরু করুন।",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (filteredProjects.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "এই ফিল্টার বা খোঁজার সাথে মিলে যায় এমন কোনো প্রজেক্ট পাওয়া যায়নি।",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(filteredProjects, key = { it.id }) { proj ->
                    val status = historyIntegrity.statusByProjectId[proj.id] ?: HistoryMediaStatus.DRAFT
                    SavedProjectRow(
                        project = proj,
                        mediaStatus = status,
                        onOpen = { onOpenProject(proj) },
                        onPreview = { onPreviewProject(proj) },
                        onExport = { onExportProject(proj) },
                        onContinueNextEpisode = { onContinueNextEpisode(proj) },
                        onRename = {
                            renameTarget = proj
                            renameText = proj.name
                        },
                        onDuplicate = { onDuplicateProject(proj) },
                        onDelete = { deleteTarget = proj }
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showDiagnostics) {
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            title = { Text("সেটিংস ও ডায়াগনস্টিকস") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("থিম মোড: $themeModeLabel", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(
                            onClick = onCycleTheme,
                            modifier = Modifier.testTag("settings_theme_button")
                        ) {
                            Text("পরিবর্তন")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("ভয়েস TTS উত্তর", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = ttsResponseEnabled,
                            onCheckedChange = onToggleTtsResponse,
                            modifier = Modifier.testTag("settings_tts_switch")
                        )
                    }
                    Text("রেন্ডার স্টাইল", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("cartoon2d" to "২D কার্টুন", "3d" to "৩D অ্যানিমেশন", "anime" to "অ্যানিমে", "storybook" to "গল্পের বই").forEach { (id, label) ->
                            FilterChip(
                                selected = visualStyle == id,
                                onClick = { onChangeVisualStyle(id) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_style_$id")
                            )
                        }
                    }
                    Text("রেন্ডার মান ও অনুপাত", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("fast" to "Fast", "good" to "Standard", "hd" to "HD").forEach { (q, label) ->
                            FilterChip(
                                selected = renderQuality == q,
                                onClick = { onChangeRenderQuality(q) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_quality_$q")
                            )
                        }
                        listOf("9:16" to "9:16", "16:9" to "16:9").forEach { (r, label) ->
                            FilterChip(
                                selected = aspectRatio == r,
                                onClick = { onChangeAspectRatio(r) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_aspect_$r")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onRescanIntegrity,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_rescan_button")
                    ) {
                        Text("হিস্ট্রি ও ফাইল অখণ্ডতা পুনরায় যাচাই করুন")
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = diagnosticsText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showDiagnostics = false },
                    modifier = Modifier.testTag("settings_close_button")
                ) { Text("বন্ধ করুন") }
            }
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("গল্পকার দ্রুত গাইড") },
            text = {
                Text(
                    "• AI MODE: গল্পের ধারণা লিখুন — AI চরিত্র, দৃশ্য ও সংলাপ তৈরি করবে (ইন্টারনেট প্রয়োজন)।\n" +
                        "• MANUAL MODE: গল্প, চরিত্র, অবস্থান, অ্যাকশন, ভয়েস, মিউজিক ও ক্যাপশন নিজে সম্পাদনা করুন (অফলাইনেও চলে)।\n" +
                        "• ভয়েস কমান্ড: মাইক বাটনে চাপ দিয়ে বলুন বা লিখুন — যেমন: 'একটা পাঁচ মিনিটের গল্প বানাও', 'scene 3 পরিবর্তন করো', 'শেষে happy ending দাও', 'এই scene-এ বৃষ্টি দাও', 'এই গল্পটা English-এ করো'।",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text("বুঝেছি") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("প্রজেক্টের নাম পরিবর্তন") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("নতুন নাম") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameProject(target.id, renameText)
                    renameTarget = null
                }) { Text("সংরক্ষণ") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("বাতিল") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("প্রজেক্ট স্থায়ীভাবে মুছে ফেলবেন?") },
            text = {
                Text("'${target.name}' প্রজেক্টটি ও এর হিস্ট্রি এই ডিভাইস থেকে স্থায়ীভাবে মুছে যাবে। আপনি নিজে না মুছলে গল্পকার কখনো কোনো প্রজেক্ট মুছে ফেলে না।")
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteProject(target.id)
                    deleteTarget = null
                }) { Text("স্থায়ীভাবে মুছুন") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("বাতিল") }
            }
        )
    }
}

@Composable
private fun ModeSelectionCard(
    title: String,
    subtitle: String,
    badge: String,
    accent: Color,
    softBg: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.5f)),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(softBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(28.dp))
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = softBg
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 3,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedProjectRow(
    project: CartoonProject,
    mediaStatus: HistoryMediaStatus,
    onOpen: () -> Unit,
    onPreview: () -> Unit,
    onExport: () -> Unit,
    onContinueNextEpisode: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val dateLabel = remember(project.updatedAt) {
        SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(project.updatedAt))
    }
    val (statusLabel, statusBg, statusFg) = when (mediaStatus) {
        HistoryMediaStatus.READY -> Triple("ভিডিও প্রস্তুত", StudioTeal.copy(alpha = 0.16f), StudioTeal)
        HistoryMediaStatus.MISSING_MEDIA -> Triple("ভিডিও অনুপস্থিত!", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error)
        HistoryMediaStatus.EXPORT_FAILED -> Triple("এক্সপোর্ট ব্যর্থ", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error)
        HistoryMediaStatus.DRAFT -> Triple("ড্রাফট", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("history_card_${project.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (mediaStatus == HistoryMediaStatus.MISSING_MEDIA || mediaStatus == HistoryMediaStatus.EXPORT_FAILED) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project.scenes.size} দৃশ্য • ${project.characters.size} চরিত্র • ${formatSecondsBn(project.totalDurationSec)} • ${project.language}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "আপডেট: $dateLabel" + if (project.lastQualityScore >= 0) " • মান: ${project.lastQualityScore}/100" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (project.sourceMode == "ai") StudioMarigold.copy(alpha = 0.2f) else StudioTeal.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (project.sourceMode == "ai") "AI" else "Manual",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (project.sourceMode == "ai") StudioMarigoldDark else StudioTeal,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(shape = RoundedCornerShape(50), color = statusBg) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                project.series?.takeIf { !it.isStandalone || it.seriesId.isNotBlank() }?.let { sr ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = StudioIndigoBright.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "পর্ব ${sr.episodeNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = StudioIndigoBright,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpen, modifier = Modifier.testTag("history_open_${project.id}")) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "সম্পাদনা চালিয়ে যান", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onPreview, modifier = Modifier.testTag("history_preview_${project.id}")) {
                    Icon(Icons.Outlined.Preview, contentDescription = "প্রিভিউ দেখুন")
                }
                IconButton(onClick = onContinueNextEpisode, modifier = Modifier.testTag("history_next_ep_${project.id}")) {
                    Icon(Icons.Outlined.AutoStories, contentDescription = "পরের পর্ব তৈরি করুন", tint = StudioIndigoBright)
                }
                IconButton(onClick = onExport, modifier = Modifier.testTag("history_export_${project.id}")) {
                    Icon(Icons.Outlined.IosShare, contentDescription = "এক্সপোর্ট বা শেয়ার করুন")
                }
                IconButton(onClick = onRename, modifier = Modifier.testTag("history_rename_${project.id}")) {
                    Icon(Icons.Outlined.Edit, contentDescription = "নাম বদলান")
                }
                IconButton(onClick = onDuplicate, modifier = Modifier.testTag("history_duplicate_${project.id}")) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "কপি করুন")
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("history_delete_${project.id}")) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "মুছে ফেলুন", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

