package com.hindidub.app.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.hindidub.app.asr.TimecodeFormatter
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.ui.theme.AccentSaffron
import com.hindidub.app.ui.theme.AccentTeal
import com.hindidub.app.ui.theme.BorderSubtle
import com.hindidub.app.ui.theme.ErrorRed
import com.hindidub.app.ui.theme.SurfaceDark
import com.hindidub.app.ui.theme.SurfaceElevated
import com.hindidub.app.ui.theme.TextPrimary
import com.hindidub.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * In-app player for completed dubbed videos (VideoView) and separate dubbed audio (MediaPlayer).
 * Handles both MediaStore and SAF content:// URIs cleanly, with graceful fallback to external open.
 */
@Composable
fun InAppMediaPlayer(
    result: SavedDubResult,
    onClose: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val uri = remember(result.galleryUriString) { Uri.parse(result.galleryUriString) }
    var playbackError by remember(result.galleryUriString) { mutableStateOf<String?>(null) }

    Surface(
        color = SurfaceDark,
        border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (result.isAudioOnly) "Yahin suno (In-App Audio)" else "Yahin dekho (In-App Video)",
                    color = AccentTeal,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close player",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (playbackError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = playbackError ?: "Could not play this file inside the app.",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenExternal,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open in external player", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (result.isAudioOnly) {
                InAppAudioPlayerBody(
                    uri = uri,
                    knownDurationMs = result.durationMs,
                    onError = { msg -> playbackError = msg }
                )
            } else {
                InAppVideoPlayerBody(
                    uri = uri,
                    knownDurationMs = result.durationMs,
                    onError = { msg -> playbackError = msg }
                )
            }
        }
    }
}

@Composable
private fun InAppVideoPlayerBody(
    uri: Uri,
    knownDurationMs: Long,
    onError: (String) -> Unit
) {
    var videoViewRef by remember(uri) { mutableStateOf<VideoView?>(null) }
    var isPrepared by remember(uri) { mutableStateOf(false) }
    var isPlaying by remember(uri) { mutableStateOf(false) }
    var positionMs by remember(uri) { mutableIntStateOf(0) }
    var durationMs by remember(uri) { mutableIntStateOf(knownDurationMs.coerceAtLeast(0L).toInt()) }
    var isScrubbing by remember(uri) { mutableStateOf(false) }
    var scrubValueMs by remember(uri) { mutableIntStateOf(0) }

    LaunchedEffect(isPlaying, isPrepared, isScrubbing) {
        while (isPrepared && isPlaying && !isScrubbing) {
            videoViewRef?.let { vv ->
                try {
                    positionMs = vv.currentPosition.coerceAtLeast(0)
                    if (!vv.isPlaying && positionMs >= (durationMs - 150).coerceAtLeast(0)) {
                        isPlaying = false
                    }
                } catch (_: Exception) {
                }
            }
            delay(200L)
        }
    }

    DisposableEffect(uri) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {
            }
            videoViewRef = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setOnPreparedListener { mp ->
                            val dur = mp.duration.takeIf { it > 0 } ?: knownDurationMs.toInt()
                            durationMs = dur.coerceAtLeast(0)
                            isPrepared = true
                            start()
                            isPlaying = true
                        }
                        setOnCompletionListener {
                            isPlaying = false
                            positionMs = durationMs
                        }
                        setOnErrorListener { _, what, extra ->
                            Log.w("InAppVideoPlayer", "VideoView error what=$what extra=$extra uri=$uri")
                            onError("Could not play this video inside the app. Try opening it externally.")
                            true
                        }
                        try {
                            setVideoURI(uri)
                        } catch (e: Exception) {
                            Log.w("InAppVideoPlayer", "Failed setting video URI: $uri", e)
                            onError("Could not load this video file. Try opening it externally.")
                        }
                        videoViewRef = this
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        PlayerControlsRow(
            isPlaying = isPlaying,
            enabled = isPrepared,
            currentMs = if (isScrubbing) scrubValueMs else positionMs,
            durationMs = durationMs,
            onTogglePlay = {
                val vv = videoViewRef ?: return@PlayerControlsRow
                try {
                    if (vv.isPlaying) {
                        vv.pause()
                        isPlaying = false
                    } else {
                        if (durationMs > 0 && vv.currentPosition >= durationMs - 200) {
                            vv.seekTo(0)
                            positionMs = 0
                        }
                        vv.start()
                        isPlaying = true
                    }
                } catch (e: Exception) {
                    Log.w("InAppVideoPlayer", "Toggle play failed", e)
                    onError("Video playback failed. Try opening it externally.")
                }
            },
            onSeekChange = { target ->
                isScrubbing = true
                scrubValueMs = target
            },
            onSeekFinished = {
                val target = scrubValueMs
                isScrubbing = false
                positionMs = target
                try {
                    videoViewRef?.seekTo(target)
                } catch (_: Exception) {
                }
            }
        )
    }
}

@Composable
private fun InAppAudioPlayerBody(
    uri: Uri,
    knownDurationMs: Long,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var mediaPlayerRef by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(uri) { mutableStateOf(false) }
    var isPlaying by remember(uri) { mutableStateOf(false) }
    var positionMs by remember(uri) { mutableIntStateOf(0) }
    var durationMs by remember(uri) { mutableIntStateOf(knownDurationMs.coerceAtLeast(0L).toInt()) }
    var isScrubbing by remember(uri) { mutableStateOf(false) }
    var scrubValueMs by remember(uri) { mutableIntStateOf(0) }

    DisposableEffect(uri) {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(context, uri)
            mp.setOnPreparedListener { prepared ->
                val dur = prepared.duration.takeIf { it > 0 } ?: knownDurationMs.toInt()
                durationMs = dur.coerceAtLeast(0)
                isPrepared = true
                prepared.start()
                isPlaying = true
            }
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.w("InAppAudioPlayer", "MediaPlayer error what=$what extra=$extra uri=$uri")
                onError("Could not play this audio inside the app. Try opening it externally.")
                true
            }
            mp.prepareAsync()
            mediaPlayerRef = mp
        } catch (e: Exception) {
            Log.w("InAppAudioPlayer", "Failed opening audio URI: $uri", e)
            runCatching { mp.release() }
            onError("Could not load this audio file. Try opening it externally.")
        }

        onDispose {
            try {
                if (mp.isPlaying) mp.stop()
            } catch (_: Exception) {
            }
            runCatching { mp.release() }
            mediaPlayerRef = null
        }
    }

    LaunchedEffect(isPlaying, isPrepared, isScrubbing) {
        while (isPrepared && isPlaying && !isScrubbing) {
            mediaPlayerRef?.let { mp ->
                try {
                    positionMs = mp.currentPosition.coerceAtLeast(0)
                } catch (_: Exception) {
                }
            }
            delay(200L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isPrepared) {
                    if (isPlaying) "Playing dubbed Hindi audio..." else "Paused"
                } else {
                    "Loading audio..."
                },
                color = TextSecondary,
                fontSize = 12.sp
            )
        }

        PlayerControlsRow(
            isPlaying = isPlaying,
            enabled = isPrepared,
            currentMs = if (isScrubbing) scrubValueMs else positionMs,
            durationMs = durationMs,
            onTogglePlay = {
                val mp = mediaPlayerRef ?: return@PlayerControlsRow
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                        isPlaying = false
                    } else {
                        if (durationMs > 0 && mp.currentPosition >= durationMs - 200) {
                            mp.seekTo(0)
                            positionMs = 0
                        }
                        mp.start()
                        isPlaying = true
                    }
                } catch (e: Exception) {
                    Log.w("InAppAudioPlayer", "Toggle play failed", e)
                    onError("Audio playback failed. Try opening it externally.")
                }
            },
            onSeekChange = { target ->
                isScrubbing = true
                scrubValueMs = target
            },
            onSeekFinished = {
                val target = scrubValueMs
                isScrubbing = false
                positionMs = target
                try {
                    mediaPlayerRef?.seekTo(target)
                } catch (_: Exception) {
                }
            }
        )
    }
}

@Composable
private fun PlayerControlsRow(
    isPlaying: Boolean,
    enabled: Boolean,
    currentMs: Int,
    durationMs: Int,
    onTogglePlay: () -> Unit,
    onSeekChange: (Int) -> Unit,
    onSeekFinished: () -> Unit
) {
    val safeMax = durationMs.coerceAtLeast(1).toFloat()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onTogglePlay,
            enabled = enabled,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (enabled) AccentTeal else BorderSubtle)
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color(0xFF05201D),
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Slider(
                value = currentMs.coerceIn(0, safeMax.toInt()).toFloat(),
                onValueChange = { onSeekChange(it.toInt()) },
                onValueChangeFinished = onSeekFinished,
                enabled = enabled && durationMs > 0,
                valueRange = 0f..safeMax,
                colors = SliderDefaults.colors(
                    thumbColor = AccentSaffron,
                    activeTrackColor = AccentSaffron,
                    inactiveTrackColor = BorderSubtle
                ),
                modifier = Modifier.height(24.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = TimecodeFormatter.formatMs(currentMs.toLong(), includeCentiseconds = false),
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Text(
                    text = TimecodeFormatter.formatMs(durationMs.toLong(), includeCentiseconds = false),
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }
    }
}
