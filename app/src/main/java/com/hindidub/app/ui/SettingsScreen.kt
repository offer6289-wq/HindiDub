package com.hindidub.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hindidub.app.asr.TimecodeFormatter
import com.hindidub.app.model.MtModelBundleId
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalModelStatus
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.AudioOutputFormat
import com.hindidub.app.settings.OutputMode
import com.hindidub.app.settings.TranslationModeId
import com.hindidub.app.settings.TtsModelId
import com.hindidub.app.settings.TtsSpeakers
import com.hindidub.app.translate.OnlineHinglishProtocol
import com.hindidub.app.translate.OnlineHinglishProvider
import com.hindidub.app.translate.OnlineTranslationStyle
import com.hindidub.app.tts.TtsModelCatalog
import com.hindidub.app.tts.TtsModelStatus
import com.hindidub.app.tts.VoicePreviewKey
import com.hindidub.app.tts.VoicePreviewState
import com.hindidub.app.ui.theme.AccentSaffron
import com.hindidub.app.ui.theme.AccentTeal
import com.hindidub.app.ui.theme.AccentTealSoft
import com.hindidub.app.ui.theme.BgDark
import com.hindidub.app.ui.theme.BorderSubtle
import com.hindidub.app.ui.theme.ErrorRed
import com.hindidub.app.ui.theme.SurfaceDark
import com.hindidub.app.ui.theme.SurfaceElevated
import com.hindidub.app.ui.theme.TextPrimary
import com.hindidub.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onSelectAsrEngine: (AsrEngineId) -> Unit,
    onSelectTranslationMode: (TranslationModeId) -> Unit,
    onSelectOnlineProvider: (OnlineHinglishProvider) -> Unit = {},
    onSelectOnlineStyle: (OnlineTranslationStyle) -> Unit = {},
    onSaveDefaultStyleOrder: (String) -> Unit = {},
    onClearStyleOrderHistory: () -> Unit = {},
    onPreviewStyleOrder: (String) -> Unit = {},
    onSaveOnlineApiKey: (OnlineHinglishProvider, String) -> Unit = { _, _ -> },
    onClearOnlineApiKey: (OnlineHinglishProvider) -> Unit = {},
    onDownloadOptionalModel: (OptionalEngineModelId) -> Unit,
    onPauseOptionalModel: (OptionalEngineModelId) -> Unit,
    onDeleteOptionalModel: (OptionalEngineModelId) -> Unit,
    onDownloadMtBundle: (MtModelBundleId) -> Unit = {},
    onPauseMtBundle: (MtModelBundleId) -> Unit = {},
    onDeleteMtBundle: (MtModelBundleId) -> Unit = {},
    onDismissInfo: () -> Unit,
    onSelectTtsModel: (TtsModelId) -> Unit,
    onDownloadModel: (TtsModelId) -> Unit,
    onDownloadAllModels: () -> Unit,
    onCancelModelDownload: (TtsModelId) -> Unit,
    onDeleteModel: (TtsModelId) -> Unit,
    onPreviewVoice: (TtsModelId, Int) -> Unit,
    onDownloadThenPreview: (TtsModelId, Int) -> Unit,
    onStopPreview: () -> Unit,
    onSelectKokoroSpeaker: (Int) -> Unit,
    onSelectSupertonicSpeaker: (Int) -> Unit,
    onSelectOutputMode: (OutputMode) -> Unit,
    onSelectAudioFormat: (AudioOutputFormat) -> Unit,
    onChooseSaveFolder: () -> Unit,
    onResetSaveFolder: () -> Unit,
    onClearCache: () -> Unit
) {
    val settings = state.appSettings
    val allDownloaded = TtsModelId.entries.all { state.ttsModelStatuses[it] is TtsModelStatus.Downloaded }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = {
                    Text("Settings", color = TextPrimary, fontWeight = FontWeight.Bold)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            state.infoMessage?.let { msg ->
                item(key = "settings_info") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AccentTealSoft),
                        border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(msg, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = onDismissInfo, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            // 0) Full Ranked Model Catalog (v1.4.0)
            item {
                SectionHeader(icon = Icons.Rounded.Tune, title = "Model Catalog (Ranked: Heavy → Light)")
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Active: ${settings.modeSummaryShort()}",
                                color = AccentTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Used: ${TimecodeFormatter.formatFileSize(state.catalogDownloadedBytes)}",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        if (state.availableStorageBytes > 0L) {
                            Text(
                                text = "Free storage: ${TimecodeFormatter.formatFileSize(state.availableStorageBytes)} • Heaviest at top, fastest/lightest at bottom.",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }

                        // LIST A — Kaun sunega (ASR), ranked A1 (heaviest) -> A6 (lightest)
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Kaun sunega (ASR) — Heaviest to Lightest",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        AsrEngineId.entries.forEach { engine ->
                            val opt = engine.optionalModelId
                            if (opt == null) {
                                DefaultModeOptionCard(
                                    rank = engine.rank,
                                    title = engine.displayName,
                                    qualityLabel = engine.qualityLabel,
                                    speedLabel = engine.speedLabel,
                                    languageLabel = engine.languageLabel,
                                    description = engine.description,
                                    sizeLabel = engine.approxSizeLabel,
                                    isSelected = settings.asrEngine == engine,
                                    enabled = !state.isBusy,
                                    onSelect = { onSelectAsrEngine(engine) }
                                )
                            } else {
                                OptionalModeOptionCard(
                                    rank = engine.rank,
                                    modelId = opt,
                                    title = engine.displayName,
                                    qualityLabel = engine.qualityLabel,
                                    speedLabel = engine.speedLabel,
                                    languageLabel = engine.languageLabel,
                                    recommendedBadge = if (engine.isRecommended) "Recommended" else null,
                                    description = engine.description,
                                    availableStorageBytes = state.availableStorageBytes,
                                    isSelected = settings.asrEngine == engine,
                                    status = state.optionalModelStatuses[opt] ?: OptionalModelStatus.NotDownloaded,
                                    enabled = !state.isBusy,
                                    onSelect = { onSelectAsrEngine(engine) },
                                    onDownload = { onDownloadOptionalModel(opt) },
                                    onPause = { onPauseOptionalModel(opt) },
                                    onDelete = { onDeleteOptionalModel(opt) }
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        // LIST B — Dedicated Translation Models (Exact -> Light) + Online Hinglish
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Translate, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Translation Catalog — Most Exact to Lightest",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TranslationModeId.entries.forEach { mode ->
                            val bundle = mode.mtBundleId
                            when {
                                bundle != null -> {
                                    MtBundleOptionCard(
                                        rank = mode.rank,
                                        bundleId = bundle,
                                        title = mode.displayName,
                                        qualityLabel = mode.qualityLabel,
                                        speedLabel = mode.speedLabel,
                                        languageLabel = mode.languageLabel,
                                        recommendedBadge = if (mode.isRecommended) mode.recommendedBadgeText else null,
                                        description = mode.description,
                                        availableStorageBytes = state.availableStorageBytes,
                                        isSelected = settings.translationMode == mode,
                                        status = state.mtModelStatuses[bundle] ?: OptionalModelStatus.NotDownloaded,
                                        enabled = !state.isBusy,
                                        onSelect = { onSelectTranslationMode(mode) },
                                        onDownload = { onDownloadMtBundle(bundle) },
                                        onPause = { onPauseMtBundle(bundle) },
                                        onDelete = { onDeleteMtBundle(bundle) }
                                    )
                                }
                                mode.isOnline -> {
                                    OnlineHinglishOptionCard(
                                        rank = mode.rank,
                                        mode = mode,
                                        isSelected = settings.translationMode == mode,
                                        selectedProvider = settings.onlineProvider,
                                        selectedStyle = settings.onlineStyle,
                                        defaultCustomOrder = settings.defaultCustomStyleOrder,
                                        styleOrderHistory = settings.styleOrderHistory,
                                        previewLoading = state.stylePreviewLoading,
                                        previewOutput = state.stylePreviewOutput,
                                        previewError = state.stylePreviewError,
                                        savedKeyMasks = state.savedApiKeyMasks,
                                        enabled = !state.isBusy,
                                        onSelectMode = { onSelectTranslationMode(mode) },
                                        onSelectProvider = onSelectOnlineProvider,
                                        onSelectStyle = onSelectOnlineStyle,
                                        onSaveDefaultOrder = onSaveDefaultStyleOrder,
                                        onClearHistory = onClearStyleOrderHistory,
                                        onPreviewOrder = onPreviewStyleOrder,
                                        onSaveKey = onSaveOnlineApiKey,
                                        onClearKey = onClearOnlineApiKey
                                    )
                                }
                                else -> {
                                    DefaultModeOptionCard(
                                        rank = mode.rank,
                                        title = mode.displayName,
                                        qualityLabel = mode.qualityLabel,
                                        speedLabel = mode.speedLabel,
                                        languageLabel = mode.languageLabel,
                                        description = mode.description,
                                        sizeLabel = mode.approxSizeLabel,
                                        isSelected = settings.translationMode == mode,
                                        enabled = !state.isBusy,
                                        onSelect = { onSelectTranslationMode(mode) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1) Neural TTS Model Manager
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SectionHeader(icon = Icons.Rounded.RecordVoiceOver, title = "Hindi TTS Model Manager")
                    if (!allDownloaded) {
                        TextButton(onClick = onDownloadAllModels) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Download all", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TtsModelId.entries.forEach { id ->
                        val activeSidForModel = when (id) {
                            TtsModelId.PIPER -> 0
                            TtsModelId.KOKORO -> settings.kokoroSpeakerId
                            TtsModelId.SUPERTONIC -> settings.supertonicSpeakerId
                        }
                        TtsModelCard(
                            model = id,
                            isSelected = settings.selectedTtsModel == id,
                            status = state.ttsModelStatuses[id] ?: TtsModelStatus.NotDownloaded,
                            previewKey = VoicePreviewKey(id, activeSidForModel),
                            previewState = state.voicePreviewState,
                            isDubbingBusy = state.isBusy,
                            onSelect = { onSelectTtsModel(id) },
                            onDownload = { onDownloadModel(id) },
                            onCancel = { onCancelModelDownload(id) },
                            onDelete = { onDeleteModel(id) },
                            onPreview = { onPreviewVoice(id, activeSidForModel) },
                            onDownloadThenPreview = { onDownloadThenPreview(id, activeSidForModel) },
                            onStopPreview = onStopPreview
                        )
                    }
                }
            }

            // 2) Voice / Speaker Selector (with per-voice Preview / Voice suno)
            item {
                val activeModel = settings.selectedTtsModel
                val activeModelDownloaded = state.ttsModelStatuses[activeModel] is TtsModelStatus.Downloaded
                SpeakerPickerCard(
                    selectedModel = activeModel,
                    selectedSid = settings.activeSpeakerId(),
                    isModelDownloaded = activeModelDownloaded,
                    isDubbingBusy = state.isBusy,
                    previewState = state.voicePreviewState,
                    onSelectSpeaker = { sid ->
                        when (activeModel) {
                            TtsModelId.KOKORO -> onSelectKokoroSpeaker(sid)
                            TtsModelId.SUPERTONIC -> onSelectSupertonicSpeaker(sid)
                            TtsModelId.PIPER -> Unit
                        }
                    },
                    onPreviewSpeaker = { sid -> onPreviewVoice(activeModel, sid) },
                    onDownloadThenPreviewSpeaker = { sid -> onDownloadThenPreview(activeModel, sid) },
                    onStopPreview = onStopPreview
                )
            }

            // 3) Output Type (Audio Only / Video Attached) + Audio Format
            item {
                SectionHeader(icon = Icons.Rounded.VideoFile, title = "Output Type")
            }

            item {
                OutputTypeCard(
                    selectedMode = settings.outputMode,
                    selectedFormat = settings.audioFormat,
                    onSelectMode = onSelectOutputMode,
                    onSelectFormat = onSelectAudioFormat
                )
            }

            // 4) Save Folder
            item {
                SectionHeader(icon = Icons.Rounded.Folder, title = "Save Folder")
            }

            item {
                SaveFolderCard(
                    currentLabel = settings.effectiveSaveFolderDisplay(),
                    hasCustomFolder = !settings.saveFolderUri.isNullOrBlank(),
                    onChooseFolder = onChooseSaveFolder,
                    onResetFolder = onResetSaveFolder
                )
            }

            // 5) Cache Management
            item {
                SectionHeader(icon = Icons.Rounded.Storage, title = "Transcript & Translation Cache")
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${state.cacheStats.entryCount} cached video(s) • ${TimecodeFormatter.formatFileSize(state.cacheStats.totalBytes)}",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Cache tracks ASR & translation mode. Switching only TTS or translation reuses earlier steps.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onClearCache,
                            enabled = state.cacheStats.entryCount > 0,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle)
                        ) {
                            Text("Clear", color = if (state.cacheStats.entryCount > 0) ErrorRed else TextSecondary)
                        }
                    }
                }
            }

            // 6) Licenses & Synthetic Speech Disclosure
            item {
                SectionHeader(icon = Icons.Rounded.Policy, title = "Licenses & AI Speech Disclosure")
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "• Audio generated by HindiDub neural TTS models is machine-generated synthetic speech.",
                            color = AccentSaffron,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "• Piper Hindi (Rohan): trained on IIT Madras IndicTTS Hindi Mono Male dataset (attribution required).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Kokoro-82M weights: Apache License 2.0.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Supertonic 3 weights: BigScience Open RAIL-M License (see THIRD_PARTY_LICENSES/SUPERTONIC_OPENRAIL_M_LICENSE.txt in repo).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Whisper mode: whisper.cpp v1.9.6 (MIT License) + OpenAI Whisper small.en (MIT License).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Translation engines (ONNX Runtime v1.28.2, MIT): IndicTrans2 1B & dist 200M (ai4bharat, MIT License, public ONNX mirrors by hari31416), NLLB-200 dist 600M (Meta/Xenova, CC BY-NC 4.0 — non-commercial use only), MADLAD-400 3B (Google/Kutalia, Apache-2.0).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Core runtime: sherpa-onnx v2.0.4 (Apache-2.0) + piper-phonemize v1.6.1 (GPL-3.0) + TinyASR (Apache-2.0) + NewPipeExtractor (GPL-3.0).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SectionHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Icon(icon, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TtsModelCard(
    model: TtsModelId,
    isSelected: Boolean,
    status: TtsModelStatus,
    previewKey: VoicePreviewKey,
    previewState: VoicePreviewState,
    isDubbingBusy: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onPreview: () -> Unit,
    onDownloadThenPreview: () -> Unit,
    onStopPreview: () -> Unit
) {
    val borderColor = if (isSelected) AccentSaffron else BorderSubtle
    val spec = TtsModelCatalog.specFor(model)
    val isThisGenerating = previewState is VoicePreviewState.Generating && previewState.key == previewKey
    val isThisPlaying = previewState is VoicePreviewState.Playing && previewState.key == previewKey
    val thisError = (previewState as? VoicePreviewState.Error)?.takeIf { it.key == previewKey }?.message
    val thisNeedsDownload = previewState is VoicePreviewState.NeedsDownload && previewState.key == previewKey

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                RadioButton(
                    selected = isSelected,
                    onClick = onSelect,
                    colors = RadioButtonDefaults.colors(selectedColor = AccentSaffron, unselectedColor = TextSecondary),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = model.displayName,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Surface(color = SurfaceElevated, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = model.approxSizeLabel,
                                color = TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = model.badge,
                        color = if (isSelected) AccentSaffron else AccentTeal,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = model.description,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = spec.licenseSummary,
                        color = TextSecondary.copy(alpha = 0.8f),
                        fontSize = 10.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when (status) {
                is TtsModelStatus.NotDownloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SurfaceElevated,
                                contentColor = AccentSaffron
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download (${model.approxSizeLabel})", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onDownloadThenPreview,
                            enabled = !isDubbingBusy,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Download & preview", tint = AccentTeal, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Suno", color = if (isDubbingBusy) TextSecondary else AccentTeal, fontSize = 12.sp)
                        }
                    }
                    if (thisNeedsDownload) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Download ${model.shortName} first to preview its exact voice.",
                            color = AccentSaffron,
                            fontSize = 11.sp
                        )
                    }
                }

                is TtsModelStatus.Downloading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimecodeFormatter.formatFileSize(status.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(status.totalBytes)}",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", color = ErrorRed, fontSize = 12.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { status.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceElevated,
                        strokeCap = StrokeCap.Round
                    )
                }

                is TtsModelStatus.Verifying -> {
                    Text(status.label, color = AccentSaffron, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceElevated
                    )
                }

                is TtsModelStatus.Extracting -> {
                    Text(status.label, color = AccentTeal, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AccentTeal,
                        trackColor = SurfaceElevated
                    )
                }

                is TtsModelStatus.Downloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Ready • ${TimecodeFormatter.formatFileSize(status.diskBytes)}",
                                color = AccentTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { if (isThisPlaying || isThisGenerating) onStopPreview() else onPreview() },
                                enabled = !isDubbingBusy,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isThisPlaying || isThisGenerating) AccentSaffron else AccentTeal.copy(alpha = 0.7f)
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                when {
                                    isThisGenerating -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 2.dp,
                                            color = AccentSaffron
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Stop", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    isThisPlaying -> {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Stop preview", tint = AccentSaffron, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Stop", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    else -> {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Preview voice", tint = AccentTeal, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            "Voice suno",
                                            color = if (isDubbingBusy) TextSecondary else AccentTeal,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete model", tint = ErrorRed, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                    if (isDubbingBusy) {
                        Spacer(Modifier.height(4.dp))
                        Text("Voice preview is paused while dubbing is running.", color = TextSecondary, fontSize = 11.sp)
                    } else if (thisError != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(thisError, color = ErrorRed, fontSize = 11.sp)
                    }
                }

                is TtsModelStatus.Error -> {
                    Text(status.message, color = ErrorRed, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry Download", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeakerPickerCard(
    selectedModel: TtsModelId,
    selectedSid: Int,
    isModelDownloaded: Boolean,
    isDubbingBusy: Boolean,
    previewState: VoicePreviewState,
    onSelectSpeaker: (Int) -> Unit,
    onPreviewSpeaker: (Int) -> Unit,
    onDownloadThenPreviewSpeaker: (Int) -> Unit,
    onStopPreview: () -> Unit
) {
    val speakers = TtsSpeakers.speakersFor(selectedModel)
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Voice / Speaker (${selectedModel.shortName})",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                if (!isModelDownloaded) {
                    Text(
                        text = "Download first",
                        color = AccentSaffron,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            if (isDubbingBusy) {
                Text(
                    text = "Preview unavailable while dubbing is in progress.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            speakers.forEach { spk ->
                val active = spk.sid == selectedSid
                val key = VoicePreviewKey(selectedModel, spk.sid)
                val isGenerating = previewState is VoicePreviewState.Generating && previewState.key == key
                val isPlaying = previewState is VoicePreviewState.Playing && previewState.key == key
                val rowError = (previewState as? VoicePreviewState.Error)?.takeIf { it.key == key }?.message

                Surface(
                    color = if (active) AccentSaffron.copy(alpha = 0.12f) else SurfaceElevated,
                    border = BorderStroke(1.dp, if (active) AccentSaffron.copy(alpha = 0.7f) else BorderSubtle),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSpeaker(spk.sid) }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                RadioButton(
                                    selected = active,
                                    onClick = { onSelectSpeaker(spk.sid) },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = AccentSaffron,
                                        unselectedColor = TextSecondary
                                    ),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = spk.label,
                                    color = if (active) AccentSaffron else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                            TextButton(
                                onClick = {
                                    when {
                                        isPlaying || isGenerating -> onStopPreview()
                                        !isModelDownloaded -> onDownloadThenPreviewSpeaker(spk.sid)
                                        else -> onPreviewSpeaker(spk.sid)
                                    }
                                },
                                enabled = !isDubbingBusy,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                when {
                                    isGenerating -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 2.dp,
                                            color = AccentSaffron
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text("Stop", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    isPlaying -> {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = AccentSaffron, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("Stop", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    !isModelDownloaded -> {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = "Download & preview", tint = AccentSaffron, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            "Get & Suno",
                                            color = if (isDubbingBusy) TextSecondary else AccentSaffron,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    else -> {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Preview", tint = AccentTeal, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            "Preview",
                                            color = if (isDubbingBusy) TextSecondary else AccentTeal,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                        if (rowError != null) {
                            Text(rowError, color = ErrorRed, fontSize = 11.sp, modifier = Modifier.padding(start = 30.dp, bottom = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutputTypeCard(
    selectedMode: OutputMode,
    selectedFormat: AudioOutputFormat,
    onSelectMode: (OutputMode) -> Unit,
    onSelectFormat: (AudioOutputFormat) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutputMode.entries.forEach { mode ->
                val active = mode == selectedMode
                Surface(
                    color = if (active) AccentTealSoft else SurfaceElevated,
                    border = BorderStroke(1.dp, if (active) AccentTeal.copy(alpha = 0.7f) else BorderSubtle),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectMode(mode) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = active,
                            onClick = { onSelectMode(mode) },
                            colors = RadioButtonDefaults.colors(selectedColor = AccentTeal, unselectedColor = TextSecondary),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = if (mode == OutputMode.AUDIO_ONLY) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile,
                            contentDescription = null,
                            tint = if (active) AccentTeal else TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.displayName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(mode.description, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                }
            }

            if (selectedMode == OutputMode.AUDIO_ONLY) {
                Spacer(Modifier.height(2.dp))
                Text("Audio file format", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioOutputFormat.entries.forEach { fmt ->
                        val active = fmt == selectedFormat
                        FilterChip(
                            selected = active,
                            onClick = { onSelectFormat(fmt) },
                            label = { Text(fmt.extension.uppercase(), fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentSaffron.copy(alpha = 0.2f),
                                selectedLabelColor = AccentSaffron,
                                containerColor = SurfaceElevated,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
                Text(
                    text = selectedFormat.displayName,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun SaveFolderCard(
    currentLabel: String,
    hasCustomFolder: Boolean,
    onChooseFolder: () -> Unit,
    onResetFolder: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = currentLabel,
                color = AccentTeal,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (hasCustomFolder) "Custom folder (applies to video & audio outputs)" else "Default MediaStore folder (never overwrites existing files)",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onChooseFolder,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Choose save folder", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                if (hasCustomFolder) {
                    OutlinedButton(
                        onClick = onResetFolder,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text("Reset", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultModeOptionCard(
    rank: Int,
    title: String,
    qualityLabel: String,
    speedLabel: String,
    languageLabel: String,
    description: String,
    sizeLabel: String,
    isSelected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        color = if (isSelected) AccentTealSoft else SurfaceElevated,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) AccentTeal else BorderSubtle),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(
                selected = isSelected,
                onClick = if (enabled) onSelect else null,
                colors = RadioButtonDefaults.colors(selectedColor = AccentTeal, unselectedColor = TextSecondary),
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "#$rank  $title",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(color = SurfaceDark, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = sizeLabel,
                            color = AccentTeal,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CatalogMiniChip("Quality: $qualityLabel", AccentTeal)
                    CatalogMiniChip("Speed: $speedLabel", AccentSaffron)
                }
                Text(
                    text = "$languageLabel • Built-in default",
                    color = AccentTeal,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(description, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun OptionalModeOptionCard(
    rank: Int,
    modelId: OptionalEngineModelId,
    title: String,
    qualityLabel: String,
    speedLabel: String,
    languageLabel: String,
    recommendedBadge: String?,
    description: String,
    availableStorageBytes: Long,
    isSelected: Boolean,
    status: OptionalModelStatus,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit
) {
    val isDownloaded = status is OptionalModelStatus.Downloaded
    val lowSpaceWarning = !isDownloaded &&
        availableStorageBytes > 0L &&
        availableStorageBytes < modelId.expectedBytes + 300L * 1024L * 1024L

    val borderColor = when {
        isSelected -> AccentSaffron
        isDownloaded -> AccentTeal.copy(alpha = 0.45f)
        recommendedBadge != null -> AccentTeal.copy(alpha = 0.35f)
        else -> BorderSubtle
    }
    val bgColor = if (isSelected) AccentSaffron.copy(alpha = 0.1f) else SurfaceElevated

    Surface(
        color = bgColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                RadioButton(
                    selected = isSelected,
                    onClick = if (enabled) onSelect else null,
                    colors = RadioButtonDefaults.colors(selectedColor = AccentSaffron, unselectedColor = TextSecondary),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "#$rank  $title",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(color = SurfaceDark, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = modelId.sizeLabel,
                                color = AccentSaffron,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CatalogMiniChip("Quality: $qualityLabel", AccentSaffron)
                        CatalogMiniChip("Speed: $speedLabel", AccentTeal)
                        if (recommendedBadge != null) {
                            Surface(color = AccentTealSoft, shape = RoundedCornerShape(5.dp)) {
                                Text(
                                    text = recommendedBadge,
                                    color = AccentTeal,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(languageLabel, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = when (status) {
                                is OptionalModelStatus.Downloaded -> "• Downloaded"
                                is OptionalModelStatus.Downloading -> "• Downloading ${(status.progress * 100f).toInt()}%"
                                is OptionalModelStatus.Paused -> "• Paused (${(status.progress * 100f).toInt()}%)"
                                is OptionalModelStatus.Verifying -> "• Verifying..."
                                is OptionalModelStatus.Error -> "• Needs retry"
                                is OptionalModelStatus.NotDownloaded -> "• Not downloaded"
                            },
                            color = when (status) {
                                is OptionalModelStatus.Downloaded -> AccentTeal
                                is OptionalModelStatus.Error -> ErrorRed
                                else -> TextSecondary
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(description, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                    if (lowSpaceWarning) {
                        Text(
                            text = "Low storage warning: ${TimecodeFormatter.formatFileSize(availableStorageBytes)} free, needs ~${modelId.sizeLabel} + buffer.",
                            color = ErrorRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else if (modelId.isHeavyWarning && !isDownloaded) {
                        Text(
                            text = "Heavy model — needs ~${modelId.minFreeRamMb / 1000.0} GB free RAM while running.",
                            color = AccentSaffron.copy(alpha = 0.85f),
                            fontSize = 10.sp
                        )
                    }
                    Text(modelId.licenseSummary, color = TextSecondary.copy(alpha = 0.78f), fontSize = 9.sp)
                }
            }

            Spacer(Modifier.height(8.dp))

            when (status) {
                is OptionalModelStatus.NotDownloaded -> {
                    Button(
                        onClick = onDownload,
                        enabled = enabled,
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SurfaceDark,
                            contentColor = AccentSaffron
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download (${modelId.sizeLabel})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                is OptionalModelStatus.Downloading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimecodeFormatter.formatFileSize(status.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(status.totalBytes)} (${(status.progress * 100f).toInt()}%)",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        TextButton(onClick = onPause, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = AccentSaffron, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause", color = AccentSaffron, fontSize = 12.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { status.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceDark,
                        strokeCap = StrokeCap.Round
                    )
                }

                is OptionalModelStatus.Paused -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimecodeFormatter.formatFileSize(status.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(status.totalBytes)} paused",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Row {
                            TextButton(onClick = onDownload, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = AccentSaffron, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Resume", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete partial", tint = ErrorRed, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { status.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentTeal.copy(alpha = 0.6f),
                        trackColor = SurfaceDark,
                        strokeCap = StrokeCap.Round
                    )
                }

                is OptionalModelStatus.Verifying -> {
                    Text(status.label, color = AccentSaffron, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceDark
                    )
                }

                is OptionalModelStatus.Downloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Ready • ${TimecodeFormatter.formatFileSize(status.diskBytes)} (SHA-256 verified)",
                                color = AccentTeal,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete model", tint = ErrorRed, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                is OptionalModelStatus.Error -> {
                    Text(status.message, color = ErrorRed, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (status.downloadedBytes > 0L) "Resume / Retry" else "Retry Download", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (status.downloadedBytes > 0L) {
                            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Clear partial", tint = ErrorRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MtBundleOptionCard(
    rank: Int,
    bundleId: MtModelBundleId,
    title: String,
    qualityLabel: String,
    speedLabel: String,
    languageLabel: String,
    recommendedBadge: String?,
    description: String,
    availableStorageBytes: Long,
    isSelected: Boolean,
    status: OptionalModelStatus,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit
) {
    val isDownloaded = status is OptionalModelStatus.Downloaded
    val lowSpaceWarning = !isDownloaded &&
        availableStorageBytes > 0L &&
        availableStorageBytes < bundleId.totalExpectedBytes + 300L * 1024L * 1024L

    val borderColor = when {
        isSelected -> AccentSaffron
        isDownloaded -> AccentTeal.copy(alpha = 0.45f)
        recommendedBadge != null -> AccentTeal.copy(alpha = 0.35f)
        else -> BorderSubtle
    }
    val bgColor = if (isSelected) AccentSaffron.copy(alpha = 0.1f) else SurfaceElevated

    Surface(
        color = bgColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                RadioButton(
                    selected = isSelected,
                    onClick = if (enabled) onSelect else null,
                    colors = RadioButtonDefaults.colors(selectedColor = AccentSaffron, unselectedColor = TextSecondary),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "#$rank  $title",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(color = SurfaceDark, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = bundleId.sizeLabel,
                                color = if (isDownloaded) AccentTeal else AccentSaffron,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CatalogMiniChip("Quality: $qualityLabel", AccentTeal)
                        CatalogMiniChip("Speed: $speedLabel", AccentSaffron)
                        if (recommendedBadge != null) {
                            CatalogMiniChip(recommendedBadge, AccentTeal)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(languageLabel, color = if (bundleId == MtModelBundleId.NLLB_200_600M) AccentSaffron else TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = when (status) {
                                is OptionalModelStatus.Downloaded -> "• Downloaded"
                                is OptionalModelStatus.Downloading -> "• Downloading ${(status.progress * 100f).toInt()}%"
                                is OptionalModelStatus.Paused -> "• Paused (${(status.progress * 100f).toInt()}%)"
                                is OptionalModelStatus.Verifying -> "• Verifying..."
                                is OptionalModelStatus.Error -> "• Needs retry"
                                is OptionalModelStatus.NotDownloaded -> "• Not downloaded"
                            },
                            color = when (status) {
                                is OptionalModelStatus.Downloaded -> AccentTeal
                                is OptionalModelStatus.Error -> ErrorRed
                                else -> TextSecondary
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(description, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                    if (lowSpaceWarning) {
                        Text(
                            text = "Low storage warning: ${TimecodeFormatter.formatFileSize(availableStorageBytes)} free, needs ~${bundleId.sizeLabel} + buffer.",
                            color = ErrorRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    } else if (bundleId.isHeavyWarning && !isDownloaded) {
                        Text(
                            text = "Heavy model — needs ~${bundleId.minFreeRamMb / 1000.0} GB free RAM while running.",
                            color = AccentSaffron.copy(alpha = 0.85f),
                            fontSize = 10.sp
                        )
                    }
                    Text(bundleId.licenseSummary, color = TextSecondary.copy(alpha = 0.82f), fontSize = 9.sp)
                }
            }

            Spacer(Modifier.height(8.dp))

            when (status) {
                is OptionalModelStatus.NotDownloaded -> {
                    Button(
                        onClick = onDownload,
                        enabled = enabled,
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceDark, contentColor = AccentSaffron),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download (${bundleId.sizeLabel})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                is OptionalModelStatus.Downloading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimecodeFormatter.formatFileSize(status.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(status.totalBytes)} (${(status.progress * 100f).toInt()}%)",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        TextButton(onClick = onPause, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = AccentSaffron, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause", color = AccentSaffron, fontSize = 12.sp)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { status.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceDark,
                        strokeCap = StrokeCap.Round
                    )
                }
                is OptionalModelStatus.Paused -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${TimecodeFormatter.formatFileSize(status.downloadedBytes)} / ${TimecodeFormatter.formatFileSize(status.totalBytes)} paused",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Row {
                            TextButton(onClick = onDownload, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = AccentSaffron, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Resume", color = AccentSaffron, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete partial", tint = ErrorRed, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { status.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentTeal.copy(alpha = 0.6f),
                        trackColor = SurfaceDark,
                        strokeCap = StrokeCap.Round
                    )
                }
                is OptionalModelStatus.Verifying -> {
                    Text(status.label, color = AccentSaffron, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = AccentSaffron,
                        trackColor = SurfaceDark
                    )
                }
                is OptionalModelStatus.Downloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentTeal, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Ready • ${TimecodeFormatter.formatFileSize(status.diskBytes)} (verified)",
                                color = AccentTeal,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete model", tint = ErrorRed, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                is OptionalModelStatus.Error -> {
                    Text(status.message, color = ErrorRed, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentSaffron, contentColor = Color(0xFF1A1004)),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (status.downloadedBytes > 0L) "Resume / Retry" else "Retry Download", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (status.downloadedBytes > 0L) {
                            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Clear partial", tint = ErrorRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineHinglishOptionCard(
    rank: Int,
    mode: TranslationModeId,
    isSelected: Boolean,
    selectedProvider: OnlineHinglishProvider,
    selectedStyle: OnlineTranslationStyle,
    defaultCustomOrder: String,
    styleOrderHistory: List<String>,
    previewLoading: Boolean,
    previewOutput: String?,
    previewError: String?,
    savedKeyMasks: Map<OnlineHinglishProvider, String>,
    enabled: Boolean,
    onSelectMode: () -> Unit,
    onSelectProvider: (OnlineHinglishProvider) -> Unit,
    onSelectStyle: (OnlineTranslationStyle) -> Unit,
    onSaveDefaultOrder: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPreviewOrder: (String) -> Unit,
    onSaveKey: (OnlineHinglishProvider, String) -> Unit,
    onClearKey: (OnlineHinglishProvider) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    var draftOrder by remember(defaultCustomOrder) { mutableStateOf(defaultCustomOrder) }
    val hasActiveProviderKey = savedKeyMasks[selectedProvider] != null

    Surface(
        color = if (isSelected) AccentSaffron.copy(alpha = 0.08f) else SurfaceElevated,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) AccentSaffron else BorderSubtle),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelectMode)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                RadioButton(
                    selected = isSelected,
                    onClick = if (enabled) onSelectMode else null,
                    colors = RadioButtonDefaults.colors(selectedColor = AccentSaffron, unselectedColor = TextSecondary),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "#$rank  ${mode.displayName}",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(color = SurfaceDark, shape = RoundedCornerShape(6.dp)) {
                            Text("0 MB", color = AccentTeal, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CatalogMiniChip("Quality: ${mode.qualityLabel}", AccentTeal)
                        CatalogMiniChip("Speed: ${mode.speedLabel}", AccentSaffron)
                    }
                    Text(mode.description, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }

            OnlineHinglishProvider.entries.forEach { provider ->
                val isProvActive = isSelected && selectedProvider == provider
                val mask = savedKeyMasks[provider]
                var draftKey by remember(provider) { mutableStateOf("") }

                Surface(
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, if (isProvActive) AccentTeal else BorderSubtle),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = enabled) {
                            onSelectMode()
                            onSelectProvider(provider)
                        }
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                RadioButton(
                                    selected = isProvActive,
                                    onClick = if (enabled) {
                                        {
                                            onSelectMode()
                                            onSelectProvider(provider)
                                        }
                                    } else null,
                                    colors = RadioButtonDefaults.colors(selectedColor = AccentTeal, unselectedColor = TextSecondary),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(provider.displayName, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (mask != null) "Encrypted key saved: $mask" else "No key saved • ${provider.modelLabel}",
                                        color = if (mask != null) AccentTeal else TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            TextButton(
                                onClick = { runCatching { uriHandler.openUri(provider.keyUrl) } },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Get free key", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = draftKey,
                                onValueChange = { draftKey = it },
                                enabled = enabled,
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                placeholder = { Text("Paste free key (${provider.keyHint})", fontSize = 11.sp) },
                                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondary) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentTeal,
                                    unfocusedBorderColor = BorderSubtle,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    onSaveKey(provider, draftKey)
                                    draftKey = ""
                                },
                                enabled = enabled && draftKey.isNotBlank(),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color(0xFF06201D)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            if (mask != null) {
                                IconButton(onClick = { onClearKey(provider) }, enabled = enabled, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove key", tint = ErrorRed, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Translation style selector (3 choices)
            Surface(
                color = SurfaceDark,
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Translation style",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OnlineTranslationStyle.entries.forEach { style ->
                        val activeStyle = selectedStyle == style
                        Surface(
                            color = if (activeStyle) AccentTeal.copy(alpha = 0.1f) else SurfaceElevated,
                            border = BorderStroke(1.dp, if (activeStyle) AccentTeal else BorderSubtle),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = enabled) {
                                    onSelectMode()
                                    onSelectStyle(style)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                RadioButton(
                                    selected = activeStyle,
                                    onClick = if (enabled) {
                                        {
                                            onSelectMode()
                                            onSelectStyle(style)
                                        }
                                    } else null,
                                    colors = RadioButtonDefaults.colors(selectedColor = AccentTeal, unselectedColor = TextSecondary),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (style == OnlineTranslationStyle.EVERYDAY_HINDI) "${style.displayName} (Default)" else style.displayName,
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = style.description,
                                        color = TextSecondary,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                        }
                    }

                    // Show exact verbatim system instruction
                    Text(
                        text = "System instruction sent to API:",
                        color = AccentSaffron,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = BgDark,
                        border = BorderStroke(1.dp, BorderSubtle),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = selectedStyle.systemInstruction,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }

                    // Editable "My style instruction"
                    Text(
                        text = "My style instruction (optional, stored only on this phone)",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = draftOrder,
                        onValueChange = { draftOrder = it },
                        enabled = enabled,
                        minLines = 2,
                        maxLines = 4,
                        placeholder = {
                            Text(
                                "e.g. mujhe normal Hindi chahiye, kuch words English me hi rehne do",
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
                    Text(
                        text = "Exactness rules always stay locked: exact meaning only, nothing added/invented, names & numbers unchanged, translated line only.",
                        color = TextSecondary,
                        fontSize = 9.sp,
                        lineHeight = 13.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSaveDefaultOrder(draftOrder) },
                            enabled = enabled,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color(0xFF06201D)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onPreviewOrder(draftOrder) },
                            enabled = enabled && !previewLoading && hasActiveProviderKey,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, AccentSaffron),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (previewLoading) {
                                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = AccentSaffron)
                            } else {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = AccentSaffron, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("Preview", color = AccentSaffron, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (draftOrder.isNotBlank() || defaultCustomOrder.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    draftOrder = ""
                                    onSaveDefaultOrder("")
                                },
                                enabled = enabled,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Clear", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }

                    if (!hasActiveProviderKey) {
                        Text(
                            text = "Save a free ${selectedProvider.displayName} API key above to use Preview.",
                            color = AccentSaffron,
                            fontSize = 10.sp
                        )
                    }
                    if (!previewOutput.isNullOrBlank()) {
                        Surface(
                            color = AccentTeal.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, AccentTeal.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Sample: ${OnlineHinglishProtocol.SAMPLE_PREVIEW_LINE}",
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                                Text(
                                    text = "Output: $previewOutput",
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    if (!previewError.isNullOrBlank()) {
                        Text(text = previewError, color = ErrorRed, fontSize = 10.sp)
                    }

                    if (styleOrderHistory.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                                Text("Recent style orders", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = onClearHistory,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("Clear", color = ErrorRed, fontSize = 10.sp)
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            styleOrderHistory.forEach { past ->
                                FilterChip(
                                    selected = draftOrder.trim() == past,
                                    onClick = { draftOrder = past },
                                    label = { Text(past, fontSize = 10.sp, maxLines = 1) },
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
                }
            }
        }
    }
}

@Composable
private fun CatalogMiniChip(text: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}
