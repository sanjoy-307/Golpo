package com.example.ui.components

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ProjectCodec
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

internal fun validatePlayableMp4Path(path: String): Result<File> {
    if (path.isBlank()) {
        return Result.failure(IllegalArgumentException("ভিডিও ফাইলের পাথ খালি।"))
    }
    if (!ProjectCodec.isAllowedLocalPath(path)) {
        return Result.failure(SecurityException("নিরাপত্তা কারণে এই ফাইল পাথ চালানো যাবে না।"))
    }
    val file = File(path)
    if (!file.exists() || !file.isFile) {
        return Result.failure(IllegalStateException("এক্সপোর্ট করা MP4 ফাইলটি পাওয়া যায়নি।"))
    }
    if (!file.name.lowercase(Locale.ROOT).endsWith(".mp4")) {
        return Result.failure(IllegalArgumentException("শুধু MP4 ভিডিও ফাইল এখানে চালানো যাবে।"))
    }
    if (file.length() <= 0L) {
        return Result.failure(IllegalStateException("MP4 ফাইলটি খালি (0 বাইট)। অনুগ্রহ করে আবার এক্সপোর্ট করুন।"))
    }
    return Result.success(file)
}

internal fun formatPlaybackMs(ms: Int): String {
    val totalSec = (ms.coerceAtLeast(0)) / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%d:%02d", min, sec)
}

private fun formatFileSizeLabel(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}

/**
 * Built-in real Android MP4 player backed by native [VideoView] + [MediaController].
 * Provides play, pause, resume, seek, stop, decoded resolution/duration readout, and
 * honest error reporting when a file cannot be decoded on the device.
 */
@Composable
fun ExportedMp4PlayerDialog(
    filePath: String,
    fileName: String,
    onDismiss: () -> Unit
) {
    val validation = remember(filePath) { validatePlayableMp4Path(filePath) }
    val validFile = validation.getOrNull()
    val lifecycleOwner = LocalLifecycleOwner.current

    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var isPrepared by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var isUserSeeking by remember(filePath) { mutableStateOf(false) }
    var durationMs by remember(filePath) { mutableIntStateOf(0) }
    var positionMs by remember(filePath) { mutableIntStateOf(0) }
    var seekSliderFraction by remember(filePath) { mutableFloatStateOf(0f) }
    var videoWidth by remember(filePath) { mutableIntStateOf(0) }
    var videoHeight by remember(filePath) { mutableIntStateOf(0) }
    var playbackError by remember(filePath) { mutableStateOf(validation.exceptionOrNull()?.message) }

    LaunchedEffect(isPlaying, isPrepared, isUserSeeking, videoViewRef) {
        while (isPrepared && !isUserSeeking) {
            val view = videoViewRef
            if (view != null && isPlaying) {
                val cur = runCatching { view.currentPosition }.getOrDefault(positionMs)
                positionMs = cur.coerceIn(0, durationMs.coerceAtLeast(1))
                seekSliderFraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                if (!view.isPlaying && cur >= durationMs - 150 && durationMs > 0) {
                    isPlaying = false
                }
            }
            delay(180L)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val view = videoViewRef
                if (view != null && view.isPlaying) {
                    runCatching { view.pause() }
                    isPlaying = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    val safeAspect = remember(videoWidth, videoHeight) {
        if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.5f, 2.2f)
        } else {
            16f / 9f
        }
    }

    Dialog(
        onDismissRequest = {
            runCatching { videoViewRef?.stopPlayback() }
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag("mp4_player_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaParts = buildList {
                            if (videoWidth > 0 && videoHeight > 0) add("${videoWidth}×${videoHeight}")
                            if (durationMs > 0) add(formatPlaybackMs(durationMs))
                            validFile?.let { add(formatFileSizeLabel(it.length())) }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" • "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("mp4_player_metadata")
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            runCatching { videoViewRef?.stopPlayback() }
                            onDismiss()
                        },
                        modifier = Modifier.testTag("mp4_player_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "প্লেয়ার বন্ধ করুন")
                    }
                }

                // Video surface or honest error state
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 380.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (validFile != null && playbackError == null) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    val controller = MediaController(ctx)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    setOnPreparedListener { mp ->
                                        videoWidth = mp.videoWidth
                                        videoHeight = mp.videoHeight
                                        durationMs = mp.duration.coerceAtLeast(0)
                                        isPrepared = true
                                        isPlaying = true
                                        start()
                                    }
                                    setOnCompletionListener {
                                        isPlaying = false
                                        positionMs = durationMs
                                        seekSliderFraction = 1f
                                    }
                                    setOnErrorListener { _, what, extra ->
                                        isPrepared = false
                                        isPlaying = false
                                        playbackError = "ভিডিওটি ডিভাইসের ডিকোডারে চালানো যায়নি (কোড: $what/$extra)।"
                                        true
                                    }
                                    setVideoURI(Uri.fromFile(validFile))
                                    requestFocus()
                                    videoViewRef = this
                                }
                            },
                            modifier = Modifier
                                .aspectRatio(safeAspect)
                                .fillMaxSize()
                                .testTag("mp4_player_video_view")
                        )
                        if (!isPrepared) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Filled.ErrorOutline,
                                contentDescription = "প্লেব্যাক ত্রুটি",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = playbackError ?: "ভিডিও ফাইলটি খোলা যায়নি।",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("mp4_player_error_text")
                            )
                        }
                    }
                }

                // Seek bar + time readout
                if (validFile != null && playbackError == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Slider(
                            value = seekSliderFraction,
                            onValueChange = { frac ->
                                isUserSeeking = true
                                seekSliderFraction = frac
                                if (durationMs > 0) {
                                    positionMs = (frac * durationMs).toInt().coerceIn(0, durationMs)
                                }
                            },
                            onValueChangeFinished = {
                                val target = if (durationMs > 0) (seekSliderFraction * durationMs).toInt() else 0
                                runCatching { videoViewRef?.seekTo(target) }
                                positionMs = target
                                isUserSeeking = false
                            },
                            enabled = isPrepared && durationMs > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mp4_player_seek_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatPlaybackMs(positionMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatPlaybackMs(durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Explicit play / pause / stop controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val view = videoViewRef ?: return@Button
                                if (isPlaying) {
                                    runCatching { view.pause() }
                                    isPlaying = false
                                } else {
                                    if (durationMs > 0 && positionMs >= durationMs - 200) {
                                        runCatching { view.seekTo(0) }
                                        positionMs = 0
                                        seekSliderFraction = 0f
                                    }
                                    runCatching { view.start() }
                                    isPlaying = true
                                }
                            },
                            enabled = isPrepared,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("mp4_player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "বিরতি" else "চালান"
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPlaying) "বিরতি (Pause)" else "চালান (Play)")
                        }
                        OutlinedButton(
                            onClick = {
                                val view = videoViewRef ?: return@OutlinedButton
                                runCatching {
                                    if (view.isPlaying) view.pause()
                                    view.seekTo(0)
                                }
                                isPlaying = false
                                positionMs = 0
                                seekSliderFraction = 0f
                            },
                            enabled = isPrepared,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("mp4_player_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "বন্ধ করুন")
                            Spacer(Modifier.width(4.dp))
                            Text("বন্ধ")
                        }
                    }
                }
            }
        }
    }
}
