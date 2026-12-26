package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.CartoonProject
import com.example.domain.ExportState
import com.example.engine.QualityReport
import com.example.ui.components.ExportedMp4PlayerDialog
import com.example.ui.components.StudioErrorCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.StudioTeal
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun ExportScreen(
    project: CartoonProject,
    exportState: ExportState,
    youtubeMetadata: String,
    aiHelperLoading: Boolean,
    diagnosticsText: String,
    onBack: () -> Unit,
    onChangeQuality: (String) -> Unit,
    onChangeAspect: (String) -> Unit,
    onExportMp4: () -> Unit,
    onCancelExport: () -> Unit,
    onExportThumb: (youtube16x9: Boolean) -> Unit,
    onExportText: (String) -> Unit,
    onGenerateYoutubeMeta: () -> Unit,
    modifier: Modifier = Modifier,
    qualityReport: QualityReport? = null,
    onRunQualityCheck: () -> Unit = {}
) {
    val context = LocalContext.current
    var showCancelConfirm by remember { mutableStateOf(false) }
    var shareErrorMsg by remember { mutableStateOf<String?>(null) }
    var playerTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    BackHandler(enabled = exportState is ExportState.Running) {
        showCancelConfirm = true
    }

    fun shareFile(path: String, mime: String) {
        try {
            if (!com.example.data.ProjectCodec.isAllowedLocalPath(path)) {
                shareErrorMsg = "নিরাপত্তা কারণে এই ফাইল পাথ শেয়ার করা যাবে না।"
                return
            }
            val file = File(path)
            if (!file.exists()) {
                shareErrorMsg = "ফাইলটি পাওয়া যায়নি। অনুগ্রহ করে আবার এক্সপোর্ট করুন।"
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "ফাইল শেয়ার করুন"))
        } catch (e: Exception) {
            shareErrorMsg = "শেয়ার করা যায়নি: ${e.message ?: "উপযুক্ত অ্যাপ পাওয়া যায়নি"}"
        }
    }

    fun openFileExternally(path: String, mime: String) {
        try {
            if (!com.example.data.ProjectCodec.isAllowedLocalPath(path)) {
                shareErrorMsg = "নিরাপত্তা কারণে এই ফাইল পাথ খোলা যাবে না।"
                return
            }
            val file = File(path)
            if (!file.exists()) {
                shareErrorMsg = "ফাইলটি পাওয়া যায়নি। অনুগ্রহ করে আবার এক্সপোর্ট করুন।"
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "ভিডিও প্লেয়ার বেছে নিন"))
        } catch (e: Exception) {
            shareErrorMsg = "অন্য অ্যাপে খোলা যায়নি: ${e.message ?: "উপযুক্ত ভিডিও প্লেয়ার পাওয়া যায়নি"}"
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("এক্সপোর্ট ও শেয়ার") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (exportState is ExportState.Running) showCancelConfirm = true else onBack()
                    }) {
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
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live Export Status
                when (exportState) {
                    is ExportState.Running -> {
                        StudioSectionCard(title = "এক্সপোর্ট চলছে...") {
                            LinearProgressIndicator(
                                progress = { exportState.progress.coerceIn(0.02f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                            )
                            Text(exportState.statusBn, style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(
                                onClick = onCancelExport,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("export_cancel_button")
                            ) {
                                Text("বাতিল করুন")
                            }
                        }
                    }

                    is ExportState.Success -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_success_card"),
                            shape = RoundedCornerShape(18.dp),
                            color = StudioTeal.copy(alpha = 0.12f)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = "সফল", tint = StudioTeal)
                                    Spacer(Modifier.width(8.dp))
                                    Text(exportState.fileName, fontWeight = FontWeight.Bold, color = StudioTeal)
                                }
                                Text(exportState.note, style = MaterialTheme.typography.bodyMedium)
                                if (exportState.mimeType == "video/mp4") {
                                    Button(
                                        onClick = { playerTarget = exportState.filePath to exportState.fileName },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("export_play_mp4_button")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("ভিডিও চালিয়ে দেখুন", fontWeight = FontWeight.Bold)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { openFileExternally(exportState.filePath, exportState.mimeType) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("export_open_external_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("অন্য অ্যাপে খুলুন")
                                        }
                                        OutlinedButton(
                                            onClick = { shareFile(exportState.filePath, exportState.mimeType) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("export_share_button")
                                        ) {
                                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("শেয়ার / সেভ")
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = { shareFile(exportState.filePath, exportState.mimeType) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("export_share_button")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("ফাইল শেয়ার / সেভ করুন")
                                    }
                                }
                            }
                        }
                    }

                    is ExportState.Error -> {
                        StudioErrorCard(
                            title = exportState.title,
                            reason = exportState.reason,
                            actionHint = exportState.actionHint,
                            onRetry = onExportMp4
                        )
                    }

                    ExportState.Idle -> Unit
                }

                // Video MP4 Export
                StudioSectionCard(title = "MP4 ভিডিও রেন্ডার (H.264)") {
                    Text("ফরম্যাট", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("9:16" to "9:16 (Reels/Shorts)", "16:9" to "16:9 (YouTube)").forEach { (r, lbl) ->
                            FilterChip(
                                selected = project.settings.aspectRatio == r,
                                onClick = { onChangeAspect(r) },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    Text("ভিডিও মান (Quality)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("fast" to "Fast (দ্রুত)", "good" to "Good (স্ট্যান্ডার্ড)", "hd" to "HD (৭২০p)").forEach { (q, lbl) ->
                            FilterChip(
                                selected = project.settings.renderQuality == q,
                                onClick = { onChangeQuality(q) },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    Text(
                        text = "নোট: এটি নেটিভ MediaCodec (H.264 + AAC) এবং MediaMuxer দিয়ে ভয়েস ক্লিপ, SFX ও BGM সহ একটি MP4 ভিডিও তৈরি করে (সঠিক EGL টাইমস্ট্যাম্প সহ)। লাইভ TTS ভয়েস MP4-এ যুক্ত করতে আগে WAV রেকর্ড/তৈরি করে নিন।",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onExportMp4,
                        enabled = exportState !is ExportState.Running,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("export_mp4_button")
                    ) {
                        Icon(Icons.Filled.Movie, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("MP4 ভিডিও তৈরি করুন", fontWeight = FontWeight.Bold)
                    }
                }

                // Thumbnails
                StudioSectionCard(title = "থাম্বনেইল ছবি (PNG)") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onExportThumb(false) },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_thumb_button")
                        ) {
                            Icon(Icons.Outlined.Image, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("ভিডিও থাম্ব")
                        }
                        OutlinedButton(
                            onClick = { onExportThumb(true) },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Image, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("YT 1280×720")
                        }
                    }
                }

                // Script, Subtitles, JSON Plans
                StudioSectionCard(title = "স্ক্রিপ্ট, ক্যাপশন ও প্রজেক্ট ফাইল") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onExportText("srt") },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("SRT")
                        }
                        OutlinedButton(
                            onClick = { onExportText("txt") },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("TXT গল্প")
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onExportText("characters") },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("চরিত্র JSON")
                        }
                        OutlinedButton(
                            onClick = { onExportText("scenes") },
                            enabled = exportState !is ExportState.Running,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("দৃশ্য JSON")
                        }
                    }
                    OutlinedButton(
                        onClick = { onExportText("project") },
                        enabled = exportState !is ExportState.Running,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("export_project_json_button")
                    ) {
                        Text("সম্পূর্ণ প্রজেক্ট JSON সেভ/শেয়ার")
                    }
                }

                // YouTube SEO Metadata via AI
                StudioSectionCard(
                    title = "ইউটিউব টাইটেল, বিবরণ ও ট্যাগ (AI)",
                    trailing = {
                        OutlinedButton(onClick = onGenerateYoutubeMeta, enabled = !aiHelperLoading) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" তৈরি করুন")
                        }
                    }
                ) {
                    if (aiHelperLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    if (youtubeMetadata.isNotBlank()) {
                        Text(youtubeMetadata, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(
                            "বাটনে চাপ দিলে AI আপনার গল্পের জন্য শিরোনাম, বিবরণ ও ট্যাগ লিখে দেবে।",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Pre/Post-Export Automatic Quality Check
                StudioSectionCard(
                    title = "স্বয়ংক্রিয় মান পরীক্ষা",
                    trailing = {
                        TextButton(
                            onClick = onRunQualityCheck,
                            modifier = Modifier.testTag("export_quality_recheck_button")
                        ) {
                            Text("পুনঃযাচাই")
                        }
                    }
                ) {
                    Text(
                        text = qualityReport?.formatConciseBn()
                            ?: "এক্সপোর্টের আগে ও পরে চরিত্র, অডিও, লিপ-সিঙ্ক ও ফাইল অখণ্ডতা স্বয়ংক্রিয়ভাবে যাচাই হবে।",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("export_quality_card")
                    )
                }

                // Device Diagnostics
                StudioSectionCard(title = "ডিভাইস ডায়াগনস্টিকস") {
                    Text(diagnosticsText, style = MaterialTheme.typography.bodyMedium)
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("এক্সপোর্ট বাতিল করবেন?") },
            text = { Text("ভিডিও এক্সপোর্ট এখনো চলছে। এখন বেরিয়ে গেলে অসম্পূর্ণ ফাইলটি বাতিল হবে।") },
            confirmButton = {
                Button(onClick = {
                    showCancelConfirm = false
                    onCancelExport()
                    onBack()
                }) { Text("বাতিল করে ফিরুন") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("চালিয়ে যান") }
            }
        )
    }

    shareErrorMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { shareErrorMsg = null },
            title = { Text("শেয়ার ত্রুটি") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { shareErrorMsg = null }) { Text("ঠিক আছে") }
            }
        )
    }

    playerTarget?.let { (path, name) ->
        ExportedMp4PlayerDialog(
            filePath = path,
            fileName = name,
            onDismiss = { playerTarget = null }
        )
    }
}
