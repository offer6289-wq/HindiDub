package com.hindidub.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hindidub.app.asr.TimecodeFormatter
import com.hindidub.app.dub.TtsCheckResult
import com.hindidub.app.model.ModelDownloadItem
import com.hindidub.app.model.ModelSetupState
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.VideoMetadata
import com.hindidub.app.ui.theme.AccentSaffron
import com.hindidub.app.ui.theme.AccentTeal
import com.hindidub.app.ui.theme.AccentTealSoft
import com.hindidub.app.ui.theme.BgDark
import com.hindidub.app.ui.theme.BorderSubtle
import com.hindidub.app.ui.theme.ErrorBg
import com.hindidub.app.ui.theme.ErrorRed
import com.hindidub.app.ui.theme.SurfaceDark
import com.hindidub.app.ui.theme.SurfaceElevated
import com.hindidub.app.ui.theme.TextPrimary
import com.hindidub.app.ui.theme.TextSecondary

@Composable
fun MainScreen(
    state: MainUiState,
    onPickVideo: () -> Unit,
    onSelectLanguage: (SourceLanguage) -> Unit,
    onRetryDownload: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onStartDubbing: () -> Unit,
    onCancelDubbing: () -> Unit,
    onOpenSavedVideo: (SavedDubResult) -> Unit,
    onShareSavedVideo: (SavedDubResult) -> Unit,
    onToggleSegment: (Int) -> Unit,
    onDismissError: () -> Unit,
    onShowLimitsDialog: (Boolean) -> Unit
) {
    Scaffold(
        containerColor = BgDark
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "header") {
                AppHeader(
                    modelReady = state.isModelsReady,
                    ttsStatus = state.ttsStatus,
                    onInfoClick = { onShowLimitsDialog(true) }
                )
            }

            // First-run / downloading offline models (TinyASR + ML Kit Translate)
            if (state.modelSetupState !is ModelSetupState.Ready || !state.isModelsReady) {
                item(key = "model_setup") {
                    ModelSetupCard(
                        setupState = state.modelSetupState,
                        selectedLanguage = state.selectedLanguage,
                        onRetry = onRetryDownload
                    )
                }
            }

            // Missing Hindi TTS voice warning with one-tap Settings button
            if (state.isMissingHindiTts) {
                item(key = "missing_tts") {
                    MissingHindiTtsCard(onOpenTtsSettings = onOpenTtsSettings)
                }
            }

            // Error banner
            state.errorMessage?.let { msg ->
                item(key = "error") {
                    ErrorBanner(
                        message = msg,
                        showTtsSettingsButton = state.errorNeedsTtsSettings,
                        onOpenTtsSettings = onOpenTtsSettings,
                        onDismiss = onDismissError
                    )
                }
            }

            // Saved result card with Open / Share buttons
            state.savedResult?.let { saved ->
                item(key = "saved_result") {
                    SavedVideoCard(
                        result = saved,
                        onOpen = { onOpenSavedVideo(saved) },
                        onShare = { onShareSavedVideo(saved) }
                    )
                }
            }

            // Video picker card
            item(key = "picker") {
                VideoPickerCard(
                    video = state.selectedVideo,
                    enabled = !state.isBusy,
                    onPickVideo = onPickVideo
                )
            }

            // Source language selector
            item(key = "language") {
                LanguageSelectorCard(
                    selected = state.selectedLanguage,
                    enabled = !state.isBusy,
                    onSelect = onSelectLanguage
                )
            }

            // Primary Dub in Hindi button
            item(key = "action") {
                PrimaryActionSection(
                    state = state,
                    onStart = onStartDubbing,
                    onCancel = onCancelDubbing
                )
            }

            // Stage progress card
            if (state.pipelineStage != PipelineStage.IDLE) {
                item(key = "progress") {
                    PipelineProgressCard(
                        stage = state.pipelineStage,
                        progress = state.progress,
                        detail = state.statusDetail,
                        segmentCount = state.segments.size,
                        wordCount = state.totalWordCount,
                        speechMs = state.totalSpeechMs
                    )
                }
            }

            // Transcript & Hindi dub timeline section
            if (state.segments.isNotEmpty()) {
                item(key = "transcript_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Subtitles,
                                contentDescription = null,
                                tint = AccentTeal,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Synced Segments (${state.segments.size})",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }
                        Text(
                            text = "Tap for words",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                items(
                    items = state.segments,
                    key = { it.index }
                ) { segment ->
                    SegmentCard(
                        segment = segment,
                        expanded = segment.index in state.expandedSegmentIds,
                        onToggle = { onToggleSegment(segment.index) }
                    )
                }
            }

            item(key = "footer") {
                HonestLimitsFooter(onDetailsClick = { onShowLimitsDialog(true) })
            }
        }
    }

    if (state.showLimitsDialog) {
        HonestLimitsDialog(onDismiss = { onShowLimitsDialog(false) })
    }
}

@Composable
private fun AppHeader(
    modelReady: Boolean,
    ttsStatus: TtsCheckResult?,
    onInfoClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "HindiDub",
                    color = TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Spacer(Modifier.width(10.dp))
                Surface(
                    color = AccentSaffron.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "PHASE 2",
                        color = AccentSaffron,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            val ttsLine = when (ttsStatus) {
                is TtsCheckResult.Ready -> "On-device dubbing • Hindi voice ready"
                is TtsCheckResult.MissingHindiVoice -> "On-device dubbing • Hindi TTS voice missing"
                else -> "On-device video dubbing • No API keys"
            }
            Text(
                text = ttsLine,
                color = TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (modelReady) {
                Surface(
                    color = AccentTealSoft,
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(AccentTeal)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Offline",
                            color = AccentTeal,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            IconButton(onClick = onInfoClick) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "About and limits",
                    tint = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun MissingHindiTtsCard(onOpenTtsSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AccentSaffron.copy(alpha = 0.12f)),
        border = BorderStroke(1.dp, AccentSaffron.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = AccentSaffron,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Hindi TTS voice not installed",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Your phone needs a Hindi Text-to-Speech voice to speak the translated dialogue. Install Hindi (India) voice data in TTS Settings, then come back.",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpenTtsSettings,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentSaffron,
                    contentColor = Color(0xFF1A1004)
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open TTS Settings", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SavedVideoCard(
    result: SavedDubResult,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AccentTealSoft),
        border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = AccentTeal,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Saved to Gallery (Movies/HindiDub)",
                        color = AccentTeal,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = result.fileName,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val infoLine = buildString {
                append(TimecodeFormatter.formatMs(result.durationMs, includeCentiseconds = false))
                append(" • ")
                append(TimecodeFormatter.formatFileSize(result.sizeBytes))
                append(" • ")
                append("${result.placedClips} synced clips")
                if (result.truncatedClips > 0) {
                    append(" (${result.truncatedClips} trimmed at 1.4×)")
                }
            }
            Text(
                text = infoLine,
                color = TextSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpen,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentTeal,
                        contentColor = Color(0xFF05201D)
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ModelSetupCard(
    setupState: ModelSetupState,
    selectedLanguage: SourceLanguage,
    onRetry: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (setupState) {
                is ModelSetupState.Checking -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = AccentSaffron
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Checking offline speech & translation models...",
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceElevated
                    )
                }

                is ModelSetupState.Downloading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = AccentSaffron
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "First-run model setup",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = setupState.currentLabel,
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (setupState.items.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = AccentSaffron,
                            trackColor = SurfaceElevated
                        )
                    } else {
                        Spacer(Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            setupState.items.forEach { item ->
                                ModelDownloadRow(item)
                            }
                        }
                    }
                }

                is ModelSetupState.Error -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = ErrorRed
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Model download failed",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = setupState.message,
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentSaffron,
                            contentColor = Color(0xFF1A1004)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Retry Download (${selectedLanguage.approxSizeMiB} MiB + Translate)")
                    }
                }

                is ModelSetupState.Ready -> Unit
            }
        }
    }
}

@Composable
private fun ModelDownloadRow(item: ModelDownloadItem) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.displayName,
                color = TextPrimary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            when {
                item.isDone -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Downloaded",
                    tint = AccentTeal,
                    modifier = Modifier.size(16.dp)
                )
                item.isExtracting -> Text(
                    text = "Unpacking...",
                    color = AccentSaffron,
                    fontSize = 11.sp
                )
                item.isIndeterminate -> Text(
                    text = "Downloading...",
                    color = AccentSaffron,
                    fontSize = 11.sp
                )
                item.totalBytes > 0L -> Text(
                    text = "${TimecodeFormatter.formatFileSize(item.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(item.totalBytes)}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                else -> Text(
                    text = "Waiting",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        if (item.isIndeterminate && !item.isDone) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = AccentSaffron,
                trackColor = SurfaceElevated,
                strokeCap = StrokeCap.Round
            )
        } else {
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (item.isDone) AccentTeal else AccentSaffron,
                trackColor = SurfaceElevated,
                strokeCap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    showTtsSettingsButton: Boolean,
    onOpenTtsSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ErrorBg),
        border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = ErrorRed,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = message,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (showTtsSettingsButton) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onOpenTtsSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open TTS Settings", color = AccentSaffron, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun VideoPickerCard(
    video: VideoMetadata?,
    enabled: Boolean,
    onPickVideo: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, if (video != null) AccentTeal.copy(alpha = 0.35f) else BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onPickVideo)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (video != null) AccentTealSoft else SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VideoFile,
                    contentDescription = null,
                    tint = if (video != null) AccentTeal else AccentSaffron,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (video == null) {
                    Text(
                        text = "Pick a video from phone",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Uses system file picker • No storage permission needed",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    Text(
                        text = video.displayName,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    val parts = buildList {
                        if (video.durationMs > 0L) {
                            add(TimecodeFormatter.formatMs(video.durationMs, includeCentiseconds = false))
                        }
                        if (video.width != null && video.height != null) {
                            add("${video.width}×${video.height}")
                        }
                        if (video.audioSampleRate != null) {
                            add("${video.audioSampleRate / 1000} kHz")
                        }
                        if (video.sizeBytes != null && video.sizeBytes > 0L) {
                            add(TimecodeFormatter.formatFileSize(video.sizeBytes))
                        }
                    }
                    Text(
                        text = if (parts.isNotEmpty()) parts.joinToString(" • ") else "Ready to dub",
                        color = AccentTeal,
                        fontSize = 12.sp
                    )
                }
            }
            if (video != null && enabled) {
                TextButton(onClick = onPickVideo) {
                    Text("Change", color = AccentSaffron)
                }
            }
        }
    }
}

@Composable
private fun LanguageSelectorCard(
    selected: SourceLanguage,
    enabled: Boolean,
    onSelect: (SourceLanguage) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Original video language → Hindi dub",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SourceLanguage.entries.forEach { lang ->
                    val isSelected = lang == selected
                    FilterChip(
                        selected = isSelected,
                        enabled = enabled,
                        onClick = { onSelect(lang) },
                        label = {
                            Text(
                                text = lang.displayName,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentSaffron.copy(alpha = 0.2f),
                            selectedLabelColor = AccentSaffron,
                            containerColor = SurfaceElevated,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = enabled,
                            selected = isSelected,
                            borderColor = BorderSubtle,
                            selectedBorderColor = AccentSaffron.copy(alpha = 0.6f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryActionSection(
    state: MainUiState,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    val canStart = state.isModelsReady && state.selectedVideo != null &&
        state.selectedVideo.hasAudioTrack && !state.isBusy

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.isBusy) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Cancel",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            Button(
                onClick = onStart,
                enabled = canStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentSaffron,
                    contentColor = Color(0xFF1A1004),
                    disabledContainerColor = SurfaceElevated,
                    disabledContentColor = TextSecondary
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Dub in Hindi",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (!state.isBusy) {
            Text(
                text = when {
                    !state.isModelsReady -> "Downloading offline speech & translation models..."
                    state.selectedVideo == null -> "Pick a video above, then tap Dub in Hindi. Saves to Movies/HindiDub."
                    state.isMissingHindiTts -> "Install a Hindi TTS voice first so Hindi audio can be generated."
                    else -> "Replaces speech with timeline-synced Hindi dub • Silence gaps stay silent."
                },
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun PipelineProgressCard(
    stage: PipelineStage,
    progress: Float,
    detail: String,
    segmentCount: Int,
    wordCount: Int,
    speechMs: Long
) {
    val accent = when (stage) {
        PipelineStage.SAVED -> AccentTeal
        PipelineStage.ERROR, PipelineStage.CANCELLED -> ErrorRed
        else -> AccentSaffron
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stage.label,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                if (stage != PipelineStage.ERROR && stage != PipelineStage.CANCELLED) {
                    Text(
                        text = "${(progress * 100f).toInt()}%",
                        color = TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accent,
                trackColor = SurfaceElevated,
                strokeCap = StrokeCap.Round
            )

            if (detail.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = detail,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            if (segmentCount > 0) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatChip(label = "Segments", value = "$segmentCount")
                    StatChip(label = "Words", value = "$wordCount")
                    StatChip(
                        label = "Speech",
                        value = TimecodeFormatter.formatMs(speechMs, includeCentiseconds = false)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "$label: ", color = TextSecondary, fontSize = 11.sp)
            Text(
                text = value,
                color = TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentCard(
    segment: TranscriptSegment,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = AccentTealSoft,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "${TimecodeFormatter.formatMs(segment.startMs)} → ${TimecodeFormatter.formatMs(segment.endMs)}",
                        color = AccentTeal,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "%.2fs".format(segment.durationMs / 1000.0),
                        color = TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = segment.text,
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            if (!segment.translatedText.isNullOrBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = segment.translatedText,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 22.sp
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Text(
                        text = "Word timestamps (${segment.words.size})",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        segment.words.forEach { w ->
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${w.text}  ${TimecodeFormatter.formatMs(w.startMs)}",
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HonestLimitsFooter(onDetailsClick: () -> Unit) {
    Surface(
        color = SurfaceDark.copy(alpha = 0.7f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDetailsClick)
            .padding(top = 4.dp)
    ) {
        Text(
            text = "100% on-device • Hindi voice quality depends on your phone's installed Hindi TTS voice. Tap for limits.",
            color = TextSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun HonestLimitsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = "About HindiDub & Limits",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "• TinyASR is speech-to-text only. Hindi voice is generated by your phone's installed Hindi Text-to-Speech engine.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Hindi voice quality depends on the installed Hindi TTS voice on your phone.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Time-stretching is capped at 0.7×–1.4× so dialogue stays natural while matching the original timeline.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• YouTube extraction (coming in Phase 3) can break when YouTube changes things; local video dubbing always works.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Text(
                    text = "• Very long videos (1–3 hours) take time and battery; keep your phone charging.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it", color = AccentSaffron)
            }
        }
    )
}
