package com.example.ui.screens

import android.graphics.Typeface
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.CartoonProject
import com.example.domain.Catalogs
import com.example.engine.QualityReport
import com.example.ui.components.CartoonPreviewSurface
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.formatSecondsBn

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    project: CartoonProject,
    isLoading: Boolean,
    bengaliTypeface: Typeface?,
    onBack: () -> Unit,
    onEditManual: () -> Unit,
    onPreview: () -> Unit,
    onExport: () -> Unit,
    onRegenerateAll: () -> Unit,
    onRegenerateScene: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
    qualityReport: QualityReport? = null,
    onRunQualityCheck: () -> Unit = {},
    onRegenerateBackground: (Int) -> Unit = {},
    onRegenerateCharacterLook: (String) -> Unit = {},
    onRegenerateCharacterVoice: (String) -> Unit = {},
    directorSummary: String = "",
    onSaveStory: () -> Unit = {}
) {
    var regenIndex by remember { mutableStateOf<Int?>(null) }
    var regenInstruction by remember { mutableStateOf("") }
    var showRegenAllConfirm by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("রিভিউ ও অনুমোদন") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "পিছনে")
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
                    .widthIn(max = 760.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Story Summary
                StudioSectionCard(title = project.title.ifBlank { project.name }) {
                    if (project.concept.isNotBlank()) {
                        Text(project.concept, style = MaterialTheme.typography.bodyLarge)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InfoPill("${project.scenes.size} দৃশ্য")
                        InfoPill("${project.characters.size} চরিত্র")
                        InfoPill(formatSecondsBn(project.totalDurationSec))
                        project.series?.takeIf { !it.isStandalone }?.let { ser ->
                            InfoPill("পর্ব ${ser.episodeNumber} • ধারাবাহিক")
                        }
                    }
                    if (directorSummary.isNotBlank()) {
                        Text(
                            text = "AI ডিরেক্টর: $directorSummary",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("review_director_summary")
                        )
                    }
                    if (project.fullStory.isNotBlank()) {
                        Text(
                            text = project.fullStory,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (project.moralOrEnding.isNotBlank()) {
                        Text(
                            text = "সমাপ্তি/শিক্ষা: ${project.moralOrEnding}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Automatic Quality Check
                StudioSectionCard(
                    title = "স্বয়ংক্রিয় মান পরীক্ষা (Quality Check)",
                    trailing = {
                        TextButton(
                            onClick = onRunQualityCheck,
                            modifier = Modifier.testTag("review_quality_check_button")
                        ) {
                            Icon(Icons.Filled.Verified, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("যাচাই করুন")
                        }
                    }
                ) {
                    if (qualityReport != null) {
                        Text(
                            text = qualityReport.formatConciseBn(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("review_quality_card")
                        )
                    } else {
                        Text(
                            text = "রেন্ডারের আগে চরিত্র, সংলাপ, অডিও, লিপ-সিঙ্ক ও টাইমলাইন যাচাই করতে 'যাচাই করুন' চাপুন।",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("review_quality_card")
                        )
                    }
                }

                // Character Consistency Sheet with targeted Look & Voice regenerate
                StudioSectionCard(title = "চরিত্র ও সামঞ্জস্য শিট") {
                    project.characters.forEachIndexed { cIdx, ch ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("${ch.name} (${ch.age} বছর • ${ch.species})", fontWeight = FontWeight.Bold)
                                    Text(
                                        "ভয়েস: ${Catalogs.voiceStyles.firstOrNull { it.id == ch.voiceType }?.labelBn ?: ch.voiceType} | পোশাক: ${Catalogs.outfits.firstOrNull { it.id == ch.outfitType }?.labelBn ?: ch.outfitType} | চুল: ${Catalogs.hairStyles.firstOrNull { it.id == ch.hairStyle }?.labelBn ?: ch.hairStyle}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (ch.description.isNotBlank()) {
                                        Text(ch.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                IconButton(
                                    onClick = { onRegenerateCharacterLook(ch.id) },
                                    enabled = !isLoading,
                                    modifier = Modifier.testTag("regen_char_look_$cIdx")
                                ) {
                                    Icon(Icons.Filled.Face, contentDescription = "শুধু লুক পরিবর্তন করুন")
                                }
                                IconButton(
                                    onClick = { onRegenerateCharacterVoice(ch.id) },
                                    enabled = !isLoading,
                                    modifier = Modifier.testTag("regen_char_voice_$cIdx")
                                ) {
                                    Icon(Icons.Filled.RecordVoiceOver, contentDescription = "শুধু ভয়েস পরিবর্তন করুন")
                                }
                            }
                        }
                    }
                }

                // Scene Plan with Single-Scene & Background-Only Regenerate
                StudioSectionCard(title = "দৃশ্যসমূহ (${project.scenes.size} টি)") {
                    project.scenes.forEachIndexed { idx, sc ->
                        val dur = sc.effectiveDurationSec(project.settings.secondsPerChar)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CartoonPreviewSurface(
                                    project = project,
                                    scene = sc,
                                    localTimeSec = dur * 0.35f,
                                    sceneDurationSec = dur,
                                    bengaliTypeface = bengaliTypeface,
                                    captionOverride = false,
                                    modifier = Modifier.width(68.dp)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "দৃশ্য ${idx + 1}: ${sc.title.ifBlank { Catalogs.locationLabel(sc.locationId) }}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${Catalogs.locationLabel(sc.locationId)} • ${Catalogs.moodLabel(sc.moodId)} • ${Catalogs.cameraAngleLabel(sc.cameraAngle)} • ${formatSecondsBn(dur)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = sc.combinedText.ifBlank { "(কোনো সংলাপ নেই)" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    IconButton(
                                        onClick = { onRegenerateBackground(idx) },
                                        enabled = !isLoading,
                                        modifier = Modifier.testTag("regen_bg_$idx")
                                    ) {
                                        Icon(Icons.Filled.Image, contentDescription = "শুধু ব্যাকগ্রাউন্ড পরিবর্তন করুন")
                                    }
                                    IconButton(
                                        onClick = {
                                            regenIndex = idx
                                            regenInstruction = ""
                                        },
                                        enabled = !isLoading,
                                        modifier = Modifier.testTag("regen_scene_$idx")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = "এই দৃশ্যটি আবার তৈরি করুন")
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Action Bar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onEditManual,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("review_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("এডিট")
                    }
                    OutlinedButton(
                        onClick = { showRegenAllConfirm = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("review_regen_all_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("নতুন করে")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onSaveStory,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("review_save_story_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("SAVE STORY", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onExport,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("review_export_button")
                    ) {
                        Icon(Icons.Filled.FileDownload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("SAVE VIDEO", fontWeight = FontWeight.Bold)
                    }
                }
                Button(
                    onClick = onPreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("review_preview_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("প্রিভিউ দেখুন")
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    regenIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { regenIndex = null },
            title = { Text("দৃশ্য ${idx + 1} রিজেনারেট করুন") },
            text = {
                OutlinedTextField(
                    value = regenInstruction,
                    onValueChange = { regenInstruction = it },
                    label = { Text("কী পরিবর্তন চান? (ঐচ্ছিক)") },
                    placeholder = { Text("যেমন: আরও মজার সংলাপ দাও, বৃষ্টির পরিবেশ করো") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRegenerateScene(idx, regenInstruction)
                    regenIndex = null
                }) { Text("রিজেনারেট") }
            },
            dismissButton = {
                TextButton(onClick = { regenIndex = null }) { Text("বাতিল") }
            }
        )
    }

    if (showRegenAllConfirm) {
        AlertDialog(
            onDismissRequest = { showRegenAllConfirm = false },
            title = { Text("পুরো গল্প আবার তৈরি করবেন?") },
            text = { Text("নতুন করে তৈরি করলে বর্তমান গল্প, দৃশ্য ও সংলাপ পরিবর্তিত হতে পারে। নিশ্চিত করতে চান?") },
            confirmButton = {
                Button(
                    onClick = {
                        showRegenAllConfirm = false
                        onRegenerateAll()
                    },
                    modifier = Modifier.testTag("review_regen_all_confirm")
                ) { Text("হ্যাঁ, নতুন করে তৈরি") }
            },
            dismissButton = {
                TextButton(onClick = { showRegenAllConfirm = false }) { Text("বাতিল") }
            }
        )
    }
}

@Composable
private fun InfoPill(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
