package com.hindidub.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hindidub.app.R
import com.hindidub.app.asr.TimecodeFormatter
import com.hindidub.app.model.ModelDownloadItem
import com.hindidub.app.model.ModelSetupState
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.PipelineStepItem
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.StepState
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.VideoMetadata
import com.hindidub.app.translate.OnlineHinglishProtocol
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
import kotlinx.coroutines.delay

@Composable
fun MainScreen(
    state: MainUiState,
    onOpenSettings: () -> Unit,
    onDownloadNllbNow: () -> Unit = {},
    onApplyVideoStyleOrder: (String) -> Unit = {},
    onSaveDefaultStyleOrder: (String) -> Unit = {},
    onClearVideoStyleOrder: () -> Unit = {},
    onClearStyleOrderHistory: () -> Unit = {},
    onPreviewStyleOrder: (String, String) -> Unit = { _, _ -> },
    onSelectInputMode: (InputSourceMode) -> Unit,
    onYouTubeUrlChanged: (String) -> Unit,
    onPickVideo: () -> Unit,
    onSelectLanguage: (SourceLanguage) -> Unit,
    onRetryDownload: () -> Unit,
    onStartDubbing: () -> Unit,
    onCancelDubbing: () -> Unit,
    onToggleInAppPlayer: () -> Unit,
    onCloseInAppPlayer: () -> Unit,
    onOpenSavedResult: (SavedDubResult) -> Unit,
    onShareSavedResult: (SavedDubResult) -> Unit,
    onToggleSegment: (Int) -> Unit,
    onDismissError: () -> Unit,
    onDismissInfo: () -> Unit,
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
                    asrReady = state.isAsrModelsReady || (state.appSettings.asrEngine.isWhisper && state.isSelectedAsrDownloaded),
                    onSettingsClick = onOpenSettings,
                    onInfoClick = { onShowLimitsDialog(true) }
                )
            }

            if (!state.appSettings.asrEngine.isWhisper &&
                (state.modelSetupState !is ModelSetupState.Ready || !state.isAsrModelsReady)
            ) {
                item(key = "model_setup") {
                    ModelSetupCard(
                        setupState = state.modelSetupState,
                        selectedLanguage = state.selectedLanguage,
                        onRetry = onRetryDownload
                    )
                }
            }

            state.infoMessage?.let { msg ->
                item(key = "info") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AccentTealSoft),
                        border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(text = msg, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = onDismissInfo, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            state.translationNotice?.let { notice ->
                item(key = "translation_notice") {
                    Surface(
                        color = AccentSaffron.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, AccentSaffron.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = notice,
                            color = AccentSaffron,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            state.errorMessage?.let { msg ->
                item(key = "error") {
                    ErrorBanner(
                        message = msg,
                        showSettingsAction = state.missingOptionalModePrompt,
                        showNllbDownloadAction = state.offerNllbBundleDownload,
                        onOpenSettings = onOpenSettings,
                        onDownloadNllb = onDownloadNllbNow,
                        onDismiss = onDismissError
                    )
                }
            }

            state.savedResult?.let { saved ->
                item(key = "saved_result") {
                    SavedOutputCard(
                        result = saved,
                        showInAppPlayer = state.showInAppPlayer,
                        onToggleInAppPlayer = onToggleInAppPlayer,
                        onCloseInAppPlayer = onCloseInAppPlayer,
                        onOpen = { onOpenSavedResult(saved) },
                        onShare = { onShareSavedResult(saved) }
                    )
                }
            }

            item(key = "source_card") {
                SourceInputSection(
                    state = state,
                    onSelectInputMode = onSelectInputMode,
                    onYouTubeUrlChanged = onYouTubeUrlChanged,
                    onPickVideo = onPickVideo
                )
            }

            item(key = "language") {
                LanguageSelectorCard(
                    selected = state.selectedLanguage,
                    detectedLabel = state.detectedLanguageLabel,
                    englishOnlyModelName = if (state.appSettings.asrEngine.englishOnly) state.appSettings.asrEngine.shortName else null,
                    tinyAsrSelected = !state.appSettings.asrEngine.isWhisper,
                    indicTransSelected = !state.appSettings.translationMode.supportsNonEnglish,
                    enabled = !state.isBusy,
                    onSelect = onSelectLanguage
                )
            }

            // Compact current-settings summary (Mode • Voice • Output • Save Folder)
            item(key = "settings_summary") {
                ActiveSettingsSummaryCard(
                    state = state,
                    enabled = !state.isBusy,
                    onClick = onOpenSettings
                )
            }

            if (state.appSettings.translationMode.isOnline) {
                item(key = "api_style_order_chat") {
                    ApiStyleOrderChatCard(
                        state = state,
                        enabled = !state.isBusy,
                        onOpenSettings = onOpenSettings,
                        onApplyVideoOrder = onApplyVideoStyleOrder,
                        onSaveDefaultOrder = onSaveDefaultStyleOrder,
                        onClearVideoOrder = onClearVideoStyleOrder,
                        onClearHistory = onClearStyleOrderHistory,
                        onPreview = onPreviewStyleOrder
                    )
                }
            }

            item(key = "action") {
                PrimaryActionSection(
                    state = state,
                    onOpenSettings = onOpenSettings,
                    onStart = onStartDubbing,
                    onCancel = onCancelDubbing
                )
            }

            if (state.pipelineStage != PipelineStage.IDLE) {
                item(key = "progress") {
                    PipelineProgressCard(
                        stage = state.pipelineStage,
                        overallProgress = if (state.steps.isNotEmpty()) state.overallProgress else state.progress,
                        startedAtMs = state.startedAtMs,
                        isBusy = state.isBusy,
                        steps = state.steps,
                        detail = if (!state.detectedLanguageLabel.isNullOrBlank()) "${state.detectedLanguageLabel} • ${state.statusDetail}" else state.statusDetail,
                        liveOriginalLine = state.liveOriginalLine,
                        liveHindiLine = state.liveHindiLine,
                        segmentCount = state.segments.size,
                        wordCount = state.totalWordCount,
                        speechMs = state.totalSpeechMs,
                        showLongVideoHint = (state.selectedVideo?.durationMs ?: 0L) > 20 * 60_000L
                    )
                }
            }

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

                items(items = state.segments, key = { it.index }) { segment ->
                    SegmentCard(
                        segment = segment,
                        isTranslatingNow = segment.index == state.activeTranslatingIndex,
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
    asrReady: Boolean,
    onSettingsClick: () -> Unit,
    onInfoClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.app_logo),
                contentDescription = "HindiDub logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(11.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "HindiDub",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(color = AccentTealSoft, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "v1.5.1",
                            color = AccentTeal,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(1.dp))
                Text(
                    text = "Neural Hindi dubbing • 100% on-device",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (asrReady) {
                Surface(color = AccentTealSoft, shape = CircleShape) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AccentTeal)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Ready", color = AccentTeal, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            IconButton(onClick = onSettingsClick) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = AccentSaffron)
            }
            IconButton(onClick = onInfoClick) {
                Icon(Icons.Rounded.Info, contentDescription = "About and limits", tint = TextSecondary)
            }
        }
    }
}

@Composable
private fun ActiveSettingsSummaryCard(
    state: MainUiState,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val s = state.appSettings
    val missingOptional = state.hasMissingSelectedOptionalModel
    val estLabel = state.selectedVideo?.durationMs?.takeIf { it > 0L }?.let { dur ->
        com.hindidub.app.settings.DubTimeEstimator.estimateLabel(dur, s.asrEngine, s.translationMode)
    }.orEmpty()
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, if (missingOptional) AccentSaffron.copy(alpha = 0.7f) else BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mode: ${s.modeSummaryShort()}",
                    color = if (missingOptional) AccentSaffron else AccentTeal,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val modelStatusText = if (state.isSelectedTtsDownloaded) {
                    "${s.selectedTtsModel.shortName} (Ready)"
                } else {
                    "${s.selectedTtsModel.shortName} (Auto-downloads ${s.selectedTtsModel.approxSizeLabel})"
                }
                Text(
                    text = "$modelStatusText • ${s.outputSummaryShort()}",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Voice: ${s.activeSpeakerLabel()} • Save to: ${s.effectiveSaveFolderDisplay()}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (estLabel.isNotBlank()) {
                    Text(
                        text = estLabel,
                        color = AccentTeal.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (missingOptional) {
                    Text(
                        text = "Model download needed before dubbing — tap Change.",
                        color = AccentSaffron,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Text("Change", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SourceInputSection(
    state: MainUiState,
    onSelectInputMode: (InputSourceMode) -> Unit,
    onYouTubeUrlChanged: (String) -> Unit,
    onPickVideo: () -> Unit
) {
    val selectedTab = if (state.inputMode == InputSourceMode.LOCAL_FILE) 0 else 1

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = SurfaceDark,
                contentColor = AccentSaffron,
                indicator = { tabPositions ->
                    SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = AccentSaffron
                    )
                },
                modifier = Modifier.clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            ) {
                Tab(
                    selected = selectedTab == 0,
                    enabled = !state.isBusy,
                    onClick = { onSelectInputMode(InputSourceMode.LOCAL_FILE) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Local Video", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    selectedContentColor = AccentSaffron,
                    unselectedContentColor = TextSecondary
                )
                Tab(
                    selected = selectedTab == 1,
                    enabled = !state.isBusy,
                    onClick = { onSelectInputMode(InputSourceMode.YOUTUBE_URL) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("YouTube URL", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    selectedContentColor = AccentSaffron,
                    unselectedContentColor = TextSecondary
                )
            }

            if (state.inputMode == InputSourceMode.LOCAL_FILE) {
                VideoPickerBody(
                    video = state.selectedVideo,
                    enabled = !state.isBusy,
                    onPickVideo = onPickVideo
                )
            } else {
                YouTubeInputBody(
                    url = state.youtubeUrl,
                    isValid = state.isYouTubeUrlValid,
                    enabled = !state.isBusy,
                    audioOnly = state.appSettings.outputMode == com.hindidub.app.settings.OutputMode.AUDIO_ONLY,
                    onUrlChanged = onYouTubeUrlChanged
                )
            }
        }
    }
}

@Composable
private fun VideoPickerBody(
    video: VideoMetadata?,
    enabled: Boolean,
    onPickVideo: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onPickVideo)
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
                Text("Pick a video from phone", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.height(2.dp))
                Text("Streams audio directly • No extra video copy", color = TextSecondary, fontSize = 12.sp)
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
                    if (video.durationMs > 0L) add(TimecodeFormatter.formatMs(video.durationMs, includeCentiseconds = false))
                    if (video.width != null && video.height != null) add("${video.width}×${video.height}")
                    if (video.audioSampleRate != null) add("${video.audioSampleRate / 1000} kHz")
                    if (video.sizeBytes != null && video.sizeBytes > 0L) add(TimecodeFormatter.formatFileSize(video.sizeBytes))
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

@Composable
private fun YouTubeInputBody(
    url: String,
    isValid: Boolean,
    enabled: Boolean,
    audioOnly: Boolean,
    onUrlChanged: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.padding(16.dp)) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrlChanged,
            enabled = enabled,
            singleLine = true,
            label = { Text("Paste YouTube video link") },
            placeholder = { Text("https://youtu.be/... or youtube.com/watch?v=...") },
            isError = url.isNotBlank() && !isValid,
            trailingIcon = {
                if (url.isNotEmpty()) {
                    IconButton(onClick = { onUrlChanged("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = TextSecondary)
                    }
                } else {
                    IconButton(onClick = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) onUrlChanged(pasted)
                    }) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", tint = AccentSaffron)
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentSaffron,
                unfocusedBorderColor = BorderSubtle,
                focusedLabelColor = AccentSaffron,
                unfocusedLabelColor = TextSecondary,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                cursorColor = AccentSaffron,
                errorBorderColor = ErrorRed
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                url.isBlank() && audioOnly -> "Audio-only mode active: downloads only the YouTube audio stream."
                url.isBlank() -> "Uses NewPipeExtractor (no API key). Gallery files always work if YouTube blocks extraction."
                isValid && audioOnly -> "Valid link — will download audio only & dub in Hindi."
                isValid -> "Valid YouTube link — ready to download & dub in Hindi."
                else -> "That doesn't look like a valid YouTube video URL."
            },
            color = when {
                url.isNotBlank() && !isValid -> ErrorRed
                isValid -> AccentTeal
                else -> TextSecondary
            },
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SavedOutputCard(
    result: SavedDubResult,
    showInAppPlayer: Boolean,
    onToggleInAppPlayer: () -> Unit,
    onCloseInAppPlayer: () -> Unit,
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
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (result.isAudioOnly) "Audio saved to ${result.folderDisplay}" else "Video saved to ${result.folderDisplay}",
                        color = AccentTeal,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                if (result.modelUsed.isNotEmpty()) append(" • ${result.modelUsed}")
                if (result.usedCache) append(" • Cached transcript")
                append(" • ${result.placedClips} clips")
            }
            Text(text = infoLine, color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))

            // Primary in-app playback CTA: "Yahin dekho" (video) / "Yahin suno" (audio)
            Button(
                onClick = onToggleInAppPlayer,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (showInAppPlayer) SurfaceElevated else AccentSaffron,
                    contentColor = if (showInAppPlayer) AccentSaffron else Color(0xFF1A1004)
                )
            ) {
                Icon(
                    imageVector = if (showInAppPlayer) Icons.Rounded.Close else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        showInAppPlayer -> "Close player"
                        result.isAudioOnly -> "Yahin suno"
                        else -> "Yahin dekho"
                    },
                    fontWeight = FontWeight.Bold
                )
            }

            AnimatedVisibility(visible = showInAppPlayer) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    InAppMediaPlayer(
                        result = result,
                        onClose = onCloseInAppPlayer,
                        onOpenExternal = onOpen
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onOpen,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(17.dp))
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
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = AccentSaffron)
                        Spacer(Modifier.width(10.dp))
                        Text("Checking offline speech & translation models...", color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceElevated
                    )
                }

                is ModelSetupState.Downloading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = AccentSaffron)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("First-run model setup", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(setupState.currentLabel, color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                    if (setupState.items.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = AccentSaffron,
                            trackColor = SurfaceElevated
                        )
                    } else {
                        Spacer(Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            setupState.items.forEach { ModelDownloadRow(it) }
                        }
                    }
                }

                is ModelSetupState.Error -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorRed)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Model download failed", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text(setupState.message, color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry (${selectedLanguage.approxSizeMiB} MiB + Translate)")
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
                item.isDone -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = AccentTeal, modifier = Modifier.size(16.dp))
                item.isExtracting -> Text("Unpacking...", color = AccentSaffron, fontSize = 11.sp)
                item.isIndeterminate -> Text("Downloading...", color = AccentSaffron, fontSize = 11.sp)
                item.totalBytes > 0L -> Text(
                    text = "${TimecodeFormatter.formatFileSize(item.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(item.totalBytes)}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                else -> Text("Waiting", color = TextSecondary, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(5.dp))
        if (item.isIndeterminate && !item.isDone) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = AccentSaffron,
                trackColor = SurfaceElevated,
                strokeCap = StrokeCap.Round
            )
        } else {
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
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
    showSettingsAction: Boolean = false,
    showNllbDownloadAction: Boolean = false,
    onOpenSettings: () -> Unit = {},
    onDownloadNllb: () -> Unit = {},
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
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(text = message, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
            if (showNllbDownloadAction || showSettingsAction) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showNllbDownloadAction) {
                        Button(
                            onClick = onDownloadNllb,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Download NLLB-200 (858 MB)", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                    if (showSettingsAction) {
                        TextButton(
                            onClick = onOpenSettings,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Settings", color = AccentSaffron, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageSelectorCard(
    selected: SourceLanguage,
    detectedLabel: String? = null,
    englishOnlyModelName: String? = null,
    tinyAsrSelected: Boolean = false,
    indicTransSelected: Boolean = false,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Original video language → Hindi dub",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                if (!detectedLabel.isNullOrBlank()) {
                    Surface(color = AccentTealSoft, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = detectedLabel,
                            color = AccentTeal,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (englishOnlyModelName != null && selected != SourceLanguage.ENGLISH && selected != SourceLanguage.AUTO) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$englishOnlyModelName supports English videos only. Pick a multilingual ASR model (Whisper small / large-v3-turbo / TinyASR) for ${selected.displayName}.",
                    color = AccentSaffron,
                    fontSize = 11.sp
                )
            } else if (tinyAsrSelected && selected != SourceLanguage.AUTO && !selected.supportedByTinyAsr) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "TinyASR doesn't include ${selected.displayName}. Switch ASR to Whisper small multilingual or large-v3-turbo in Settings.",
                    color = AccentSaffron,
                    fontSize = 11.sp
                )
            } else if (indicTransSelected && selected != SourceLanguage.AUTO && !selected.supportedByIndicTransEnIndic && selected != SourceLanguage.HINDI) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "IndicTrans2 (en-indic) handles English → Hindi only. Pick NLLB-200 dist 600M, MADLAD-400 3B, ML Kit, or Online Hinglish for ${selected.displayName}.",
                    color = AccentSaffron,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SourceLanguage.entries.forEach { lang ->
                    val isSelected = lang == selected
                    FilterChip(
                        selected = isSelected,
                        enabled = enabled,
                        onClick = { onSelect(lang) },
                        label = {
                            Text(lang.displayName, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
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
    onOpenSettings: () -> Unit = {},
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.isBusy) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Cancel", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Button(
                onClick = onStart,
                enabled = state.canStartDubbing,
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentSaffron,
                    contentColor = Color(0xFF1A1004),
                    disabledContainerColor = SurfaceElevated,
                    disabledContentColor = TextSecondary
                )
            ) {
                Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Dub in Hindi", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (!state.isBusy && state.hasMissingSelectedOptionalModel) {
            Text(
                text = "Selected mode model is not downloaded yet — tap to download in Settings.",
                color = AccentSaffron,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .clickable(onClick = onOpenSettings)
            )
        } else if (!state.isBusy && !state.isSelectedTtsDownloaded) {
            Text(
                text = "Note: ${state.appSettings.selectedTtsModel.displayName} (${state.appSettings.selectedTtsModel.approxSizeLabel}) will download automatically on start.",
                color = AccentSaffron,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun PipelineProgressCard(
    stage: PipelineStage,
    overallProgress: Float,
    startedAtMs: Long,
    isBusy: Boolean,
    steps: List<PipelineStepItem>,
    detail: String,
    liveOriginalLine: String,
    liveHindiLine: String,
    segmentCount: Int,
    wordCount: Int,
    speechMs: Long,
    showLongVideoHint: Boolean
) {
    val accent = when (stage) {
        PipelineStage.SAVED -> AccentTeal
        PipelineStage.ERROR, PipelineStage.CANCELLED -> ErrorRed
        else -> AccentSaffron
    }

    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isBusy, startedAtMs) {
        while (isBusy && startedAtMs > 0L) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
        nowMs = System.currentTimeMillis()
    }
    val elapsedMs = if (startedAtMs > 0L) (nowMs - startedAtMs).coerceAtLeast(0L) else 0L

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
                Text(stage.label, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (startedAtMs > 0L) {
                        Text(
                            text = TimecodeFormatter.formatMs(elapsedMs, includeCentiseconds = false),
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (stage != PipelineStage.ERROR && stage != PipelineStage.CANCELLED) {
                        Text(
                            text = "${(overallProgress.coerceIn(0f, 1f) * 100f).toInt()}%",
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { overallProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                color = accent,
                trackColor = SurfaceElevated,
                strokeCap = StrokeCap.Round
            )

            // Real stage-by-stage checklist
            if (steps.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    steps.forEach { step ->
                        PipelineStepRow(step)
                    }
                }
            } else if (detail.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(detail, color = TextSecondary, fontSize = 12.sp)
            }

            // Live latest line snippet during ASR / Translation / Voice synthesis
            if (isBusy && (liveOriginalLine.isNotBlank() || liveHindiLine.isNotBlank())) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (liveOriginalLine.isNotBlank()) {
                            Text(
                                text = liveOriginalLine,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (liveHindiLine.isNotBlank()) {
                            Text(
                                text = liveHindiLine,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (showLongVideoHint && stage != PipelineStage.SAVED && stage != PipelineStage.ERROR) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Long video — keep your phone charging.", color = AccentSaffron, fontSize = 11.sp)
                }
            }
            if (segmentCount > 0) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatChip("Segments", "$segmentCount")
                    StatChip("Words", "$wordCount")
                    StatChip("Speech", TimecodeFormatter.formatMs(speechMs, includeCentiseconds = false))
                }
            }
        }
    }
}

@Composable
private fun PipelineStepRow(step: PipelineStepItem) {
    val labelColor = when (step.state) {
        StepState.DONE -> AccentTeal
        StepState.SKIPPED_CACHED -> AccentTeal
        StepState.ACTIVE -> TextPrimary
        StepState.ERROR -> ErrorRed
        StepState.PENDING -> TextSecondary.copy(alpha = 0.55f)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
            contentAlignment = Alignment.Center
        ) {
            when (step.state) {
                StepState.DONE, StepState.SKIPPED_CACHED -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Done",
                    tint = AccentTeal,
                    modifier = Modifier.size(16.dp)
                )
                StepState.ACTIVE -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = AccentSaffron
                )
                StepState.ERROR -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Error",
                    tint = ErrorRed,
                    modifier = Modifier.size(16.dp)
                )
                StepState.PENDING -> Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(BorderSubtle)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = step.label,
                    color = labelColor,
                    fontSize = 12.sp,
                    fontWeight = if (step.state == StepState.ACTIVE) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f)
                )
                if (step.state == StepState.SKIPPED_CACHED) {
                    Surface(color = AccentTealSoft, shape = RoundedCornerShape(5.dp)) {
                        Text(
                            text = "Cached",
                            color = AccentTeal,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (step.detail.isNotBlank() && (step.state == StepState.ACTIVE || step.state == StepState.ERROR || step.state == StepState.SKIPPED_CACHED)) {
                Text(
                    text = step.detail,
                    color = if (step.state == StepState.ERROR) ErrorRed else AccentSaffron.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String) {
    Surface(color = SurfaceElevated, shape = RoundedCornerShape(8.dp)) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ", color = TextSecondary, fontSize = 11.sp)
            Text(value, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentCard(
    segment: TranscriptSegment,
    isTranslatingNow: Boolean = false,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = if (isTranslatingNow) AccentSaffron.copy(alpha = 0.09f) else SurfaceDark),
        border = BorderStroke(if (isTranslatingNow) 1.5.dp else 1.dp, if (isTranslatingNow) AccentSaffron else BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = AccentTealSoft, shape = RoundedCornerShape(6.dp)) {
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
                    Text("%.2fs".format(segment.durationMs / 1000.0), color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Spacer(Modifier.width(4.dp))
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(segment.text, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            if (isTranslatingNow) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "translate ho raha hai...",
                    color = AccentSaffron,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else if (!segment.translatedText.isNullOrBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(segment.translatedText, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp)
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Text("Word timestamps (${segment.words.size})", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        segment.words.forEach { w ->
                            Surface(color = SurfaceElevated, shape = RoundedCornerShape(6.dp)) {
                                Text("${w.text}  ${TimecodeFormatter.formatMs(w.startMs)}", color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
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
        modifier = Modifier.fillMaxWidth().clickable(onClick = onDetailsClick).padding(top = 4.dp)
    ) {
        Text(
            text = "Synthetic machine-generated Hindi speech • Tap for licenses, limits & tips.",
            color = TextSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiStyleOrderChatCard(
    state: MainUiState,
    enabled: Boolean,
    onOpenSettings: () -> Unit,
    onApplyVideoOrder: (String) -> Unit,
    onSaveDefaultOrder: (String) -> Unit,
    onClearVideoOrder: () -> Unit,
    onClearHistory: () -> Unit,
    onPreview: (String, String) -> Unit
) {
    val provider = state.appSettings.onlineProvider
    val style = state.appSettings.onlineStyle
    val hasKey = state.savedApiKeyMasks[provider] != null
    val videoOnly = state.videoOnlyStyleOrder
    val defaultOrder = state.appSettings.defaultCustomStyleOrder
    val activeOrder = videoOnly?.takeIf { it.isNotBlank() } ?: defaultOrder.takeIf { it.isNotBlank() }
    var draftOrder by remember(videoOnly, defaultOrder) {
        mutableStateOf(videoOnly ?: defaultOrder)
    }
    var sampleLine by remember { mutableStateOf(OnlineHinglishProtocol.SAMPLE_PREVIEW_LINE) }
    var showSampleEditor by remember { mutableStateOf(false) }

    Surface(
        color = SurfaceDark,
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "API Style Order / Chat",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${provider.displayName} • ${style.shortName}",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                TextButton(
                    onClick = onOpenSettings,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("Style settings", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (!hasKey) {
                Surface(
                    color = AccentSaffron.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, AccentSaffron.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "No ${provider.displayName} key saved yet. Add a free key to use API style orders & Preview.",
                            color = AccentSaffron,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1F1200)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Add key", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (activeOrder != null) {
                Surface(
                    color = AccentTeal.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (!videoOnly.isNullOrBlank()) "Active for this video only" else "Saved default style",
                                color = AccentTeal,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activeOrder,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                if (!videoOnly.isNullOrBlank()) {
                                    onClearVideoOrder()
                                    draftOrder = defaultOrder
                                } else {
                                    onSaveDefaultOrder("")
                                    draftOrder = ""
                                }
                            },
                            enabled = enabled,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear active order", tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            OutlinedTextField(
                value = draftOrder,
                onValueChange = { draftOrder = it },
                enabled = enabled,
                minLines = 2,
                maxLines = 4,
                placeholder = {
                    Text(
                        "Type an order (Hindi/Hinglish/English), e.g. \"is video me thoda funny style rakho\"",
                        fontSize = 11.sp
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentTeal,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onApplyVideoOrder(draftOrder) },
                    enabled = enabled && draftOrder.isNotBlank(),
                    shape = RoundedCornerShape(9.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color(0xFF06201D)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply to this video only", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { onSaveDefaultOrder(draftOrder) },
                    enabled = enabled && draftOrder.isNotBlank(),
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, AccentTeal),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save as default", color = AccentTeal, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onPreview(draftOrder, sampleLine) },
                    enabled = enabled && hasKey && !state.stylePreviewLoading,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, AccentSaffron),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (state.stylePreviewLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = AccentSaffron)
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Preview", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = { showSampleEditor = !showSampleEditor },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(if (showSampleEditor) "Hide sample line" else "Edit sample line", color = TextSecondary, fontSize = 10.sp)
                }
            }

            if (showSampleEditor) {
                OutlinedTextField(
                    value = sampleLine,
                    onValueChange = { sampleLine = it },
                    enabled = enabled,
                    singleLine = false,
                    maxLines = 2,
                    label = { Text("Sample line for preview", fontSize = 10.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentSaffron,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!state.stylePreviewOutput.isNullOrBlank()) {
                Surface(
                    color = AccentTeal.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Sample: $sampleLine", color = TextSecondary, fontSize = 10.sp)
                        Text("Result: ${state.stylePreviewOutput}", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (!state.stylePreviewError.isNullOrBlank()) {
                Text(state.stylePreviewError, color = ErrorRed, fontSize = 11.sp)
            }

            if (state.appSettings.styleOrderHistory.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                        Text("Past style orders (tap to reuse)", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onClearHistory, enabled = enabled, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Clear history", tint = ErrorRed, modifier = Modifier.size(14.dp))
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.appSettings.styleOrderHistory.forEach { past ->
                        FilterChip(
                            selected = draftOrder.trim() == past,
                            onClick = { draftOrder = past },
                            label = { Text(past, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTeal.copy(alpha = 0.16f),
                                selectedLabelColor = AccentTeal,
                                containerColor = SurfaceElevated,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }

            Text(
                text = "Stored only on your phone. Exactness rules (exact meaning, nothing added/invented, names & numbers unchanged, translated line only) are never dropped.",
                color = TextSecondary,
                fontSize = 9.sp,
                lineHeight = 13.sp
            )
        }
    }
}

@Composable
private fun HonestLimitsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("About HindiDub v1.5.1", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("• ASR Catalog (heavy → light): Whisper large-v3-turbo (547 MB), small.en (181 MB), small multilingual (181 MB), base.en (57 MB, Recommended), tiny.en (31 MB), and TinyASR (default). whisper.cpp/Whisper: MIT, TinyASR: Apache-2.0.", color = TextSecondary, fontSize = 12.sp)
                Text("• Translation Catalog (exact → light): IndicTrans2 1B (1.08 GB, MIT), IndicTrans2 dist 200M (276 MB, Recommended default, MIT), NLLB-200 dist 600M (858 MB, 200 langs, CC BY-NC 4.0 — non-commercial use only), MADLAD-400 3B (3.06 GB, Apache-2.0), ML Kit Translate (fast fallback), and Online API Translation (Groq / Gemini with your own encrypted free key, 3 styles + custom order/chat box).", color = TextSecondary, fontSize = 12.sp)
                Text("• Neural Hindi voices run offline via sherpa-onnx v2.0.4: Piper Rohan (64 MB), Kokoro-82M (334 MB), Supertonic 3 int8 (123 MB).", color = TextSecondary, fontSize = 12.sp)
                Text("• Generated Hindi audio is machine-generated synthetic speech.", color = AccentSaffron, fontSize = 12.sp)
                Text("• YouTube extraction can break when YouTube changes things; local gallery video dubbing always works.", color = TextSecondary, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Got it", color = AccentSaffron) }
        }
    )
}
