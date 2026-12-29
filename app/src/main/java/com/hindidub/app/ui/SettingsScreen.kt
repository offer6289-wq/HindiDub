package com.hindidub.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hindidub.app.asr.TimecodeFormatter
import com.hindidub.app.settings.AudioOutputFormat
import com.hindidub.app.settings.OutputMode
import com.hindidub.app.settings.TtsModelId
import com.hindidub.app.settings.TtsSpeakers
import com.hindidub.app.tts.TtsModelCatalog
import com.hindidub.app.tts.TtsModelStatus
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
    onSelectTtsModel: (TtsModelId) -> Unit,
    onDownloadModel: (TtsModelId) -> Unit,
    onDownloadAllModels: () -> Unit,
    onCancelModelDownload: (TtsModelId) -> Unit,
    onDeleteModel: (TtsModelId) -> Unit,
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
                        TtsModelCard(
                            model = id,
                            isSelected = settings.selectedTtsModel == id,
                            status = state.ttsModelStatuses[id] ?: TtsModelStatus.NotDownloaded,
                            onSelect = { onSelectTtsModel(id) },
                            onDownload = { onDownloadModel(id) },
                            onCancel = { onCancelModelDownload(id) },
                            onDelete = { onDeleteModel(id) }
                        )
                    }
                }
            }

            // 2) Voice / Speaker Selector
            item {
                SpeakerPickerCard(
                    selectedModel = settings.selectedTtsModel,
                    selectedSid = settings.activeSpeakerId(),
                    onSelectSpeaker = { sid ->
                        when (settings.selectedTtsModel) {
                            TtsModelId.KOKORO -> onSelectKokoroSpeaker(sid)
                            TtsModelId.SUPERTONIC -> onSelectSupertonicSpeaker(sid)
                            TtsModelId.PIPER -> Unit
                        }
                    }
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
                                text = "Switching TTS models skips speech recognition & translation.",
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
                            text = "• Runtime: sherpa-onnx v2.0.4 (Apache-2.0) + piper-phonemize v1.6.1 (GPL-3.0) + TinyASR (Apache-2.0) + NewPipeExtractor (GPL-3.0).",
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
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val borderColor = if (isSelected) AccentSaffron else BorderSubtle
    val spec = TtsModelCatalog.specFor(model)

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
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SurfaceElevated,
                            contentColor = AccentSaffron
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download (${model.approxSizeLabel})", fontWeight = FontWeight.SemiBold)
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
                                text = "Downloaded • ${TimecodeFormatter.formatFileSize(status.diskBytes)}",
                                color = AccentTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = ErrorRed, fontSize = 12.sp)
                        }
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
    onSelectSpeaker: (Int) -> Unit
) {
    val speakers = TtsSpeakers.speakersFor(selectedModel)
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Voice / Speaker (${selectedModel.shortName})",
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            if (speakers.size == 1) {
                Text(
                    text = speakers.first().label,
                    color = AccentTeal,
                    fontSize = 13.sp
                )
            } else {
                speakers.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { spk ->
                            val active = spk.sid == selectedSid
                            FilterChip(
                                selected = active,
                                onClick = { onSelectSpeaker(spk.sid) },
                                label = {
                                    Text(spk.label, fontSize = 12.sp, maxLines = 1)
                                },
                                modifier = Modifier.weight(1f),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentSaffron.copy(alpha = 0.2f),
                                    selectedLabelColor = AccentSaffron,
                                    containerColor = SurfaceElevated,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = active,
                                    borderColor = BorderSubtle,
                                    selectedBorderColor = AccentSaffron.copy(alpha = 0.7f)
                                )
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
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
