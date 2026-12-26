package com.example.ui.screens

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.ui.components.CartoonPreviewSurface
import com.example.ui.components.formatSecondsBn

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    project: CartoonProject,
    playbackTimeSec: Float,
    isPlaying: Boolean,
    sceneAtTime: Triple<Int, CartoonScene, Float>,
    bengaliTypeface: Typeface?,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onSeek: (Float) -> Unit,
    onStepScene: (Int) -> Unit,
    onToggleAspectRatio: () -> Unit,
    onToggleCaptions: () -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenVoiceCommand: () -> Unit = {}
) {
    var fullscreen by remember { mutableStateOf(false) }
    val (sIdx, activeScene, localSec) = sceneAtTime
    val sceneDur = activeScene.effectiveDurationSec(project.settings.secondsPerChar)
    val totalDur = project.totalDurationSec.coerceAtLeast(1f)

    DisposableEffect(Unit) {
        onDispose { onStop() }
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color(0xFF0E0E18),
        topBar = {
            if (!fullscreen) {
                TopAppBar(
                    title = { Text(project.title.ifBlank { project.name }, color = Color.White) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF171728)),
                    navigationIcon = {
                        IconButton(onClick = { onStop(); onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "পিছনে", tint = Color.White)
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenVoiceCommand, modifier = Modifier.testTag("preview_voice_button")) {
                            Icon(Icons.Filled.Mic, contentDescription = "ভয়েস কমান্ড", tint = Color.White)
                        }
                        IconButton(onClick = onToggleAspectRatio) {
                            Icon(Icons.Filled.AspectRatio, contentDescription = "অ্যাসপেক্ট রেশিও বদলান", tint = Color.White)
                        }
                        IconButton(onClick = onToggleCaptions) {
                            Icon(
                                Icons.Filled.ClosedCaption,
                                contentDescription = "ক্যাপশন টগল",
                                tint = if (project.settings.captionOn) MaterialTheme.colorScheme.primary else Color.Gray
                            )
                        }
                        IconButton(onClick = { fullscreen = !fullscreen }) {
                            Icon(
                                if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                contentDescription = "ফুলস্ক্রিন",
                                tint = Color.White
                            )
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Stage
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CartoonPreviewSurface(
                    project = project,
                    scene = activeScene,
                    localTimeSec = localSec,
                    sceneDurationSec = sceneDur,
                    bengaliTypeface = bengaliTypeface,
                    modifier = Modifier.testTag("preview_stage")
                )
                if (fullscreen) {
                    IconButton(
                        onClick = { fullscreen = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    ) {
                        Icon(Icons.Filled.FullscreenExit, contentDescription = "ফুলস্ক্রিন বন্ধ", tint = Color.White)
                    }
                }
            }

            // Visible interactive timeline scrubber (fixes HTML prototype `#sk{display:none}` bug!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "দৃশ্য ${sIdx + 1}/${project.scenes.size} • ${Catalogs.locationLabel(activeScene.locationId)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${formatSecondsBn(playbackTimeSec)} / ${formatSecondsBn(totalDur)}",
                        color = Color(0xFFD0CEE0),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Slider(
                    value = playbackTimeSec.coerceIn(0f, totalDur),
                    onValueChange = onSeek,
                    valueRange = 0f..totalDur,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_scrubber")
                )

                // Transport controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onStepScene(-1) }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "আগের দৃশ্য", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier
                            .size(62.dp)
                            .testTag("preview_play_button")
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "বিরতি" else "চালান",
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onStop, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = "বন্ধ করুন", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    IconButton(onClick = { onStepScene(1) }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "পরের দৃশ্য", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }

                if (!fullscreen) {
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { onStop(); onEdit() }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Filled.Edit, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("এডিট", color = Color.White)
                        }
                        Button(onClick = { onStop(); onExport() }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Filled.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("এক্সপোর্ট")
                        }
                    }
                }
            }
        }
    }
}
