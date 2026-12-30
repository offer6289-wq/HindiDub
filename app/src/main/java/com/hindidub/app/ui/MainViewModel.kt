package com.hindidub.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hindidub.app.asr.ModelManager
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.cache.CacheStats
import com.hindidub.app.cache.TranscriptCache
import com.hindidub.app.model.ModelDownloadItem
import com.hindidub.app.model.ModelSetupState
import com.hindidub.app.model.MtModelBundleId
import com.hindidub.app.model.MtModelManager
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.OptionalModelStatus
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.PipelineStepItem
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.VideoMetadata
import com.hindidub.app.service.DubbingForegroundService
import com.hindidub.app.service.DubbingSessionBus
import com.hindidub.app.settings.AppSettings
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.AudioOutputFormat
import com.hindidub.app.settings.OutputMode
import com.hindidub.app.settings.SettingsStore
import com.hindidub.app.settings.TranslationModeId
import com.hindidub.app.settings.TtsModelId
import com.hindidub.app.translate.EncryptedApiKeyStore
import com.hindidub.app.translate.HindiTranslator
import com.hindidub.app.translate.OnlineHinglishProtocol
import com.hindidub.app.translate.OnlineHinglishProvider
import com.hindidub.app.translate.OnlineHinglishTranslator
import com.hindidub.app.translate.OnlineTranslationStyle
import com.hindidub.app.tts.TtsModelManager
import com.hindidub.app.tts.TtsModelStatus
import com.hindidub.app.tts.VoicePreviewManager
import com.hindidub.app.tts.VoicePreviewState
import com.hindidub.app.youtube.YouTubeUrlHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class InputSourceMode {
    LOCAL_FILE,
    YOUTUBE_URL
}

data class MainUiState(
    val showSettingsScreen: Boolean = false,
    val inputMode: InputSourceMode = InputSourceMode.LOCAL_FILE,
    val youtubeUrl: String = "",
    val selectedLanguage: SourceLanguage = SourceLanguage.AUTO,
    val modelSetupState: ModelSetupState = ModelSetupState.Checking,
    val appSettings: AppSettings = AppSettings(),
    val ttsModelStatuses: Map<TtsModelId, TtsModelStatus> = emptyMap(),
    val optionalModelStatuses: Map<OptionalEngineModelId, OptionalModelStatus> = emptyMap(),
    val mtModelStatuses: Map<MtModelBundleId, OptionalModelStatus> = emptyMap(),
    val savedApiKeyMasks: Map<OnlineHinglishProvider, String> = emptyMap(),
    val catalogDownloadedBytes: Long = 0L,
    val availableStorageBytes: Long = -1L,
    val cacheStats: CacheStats = CacheStats(0, 0L),
    val selectedVideo: VideoMetadata? = null,
    val pipelineStage: PipelineStage = PipelineStage.IDLE,
    val progress: Float = 0f,
    val overallProgress: Float = 0f,
    val startedAtMs: Long = 0L,
    val steps: List<PipelineStepItem> = emptyList(),
    val liveOriginalLine: String = "",
    val liveHindiLine: String = "",
    val detectedLanguageLabel: String? = null,
    val translationNotice: String? = null,
    val activeTranslatingIndex: Int? = null,
    val statusDetail: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
    val savedResult: SavedDubResult? = null,
    val showInAppPlayer: Boolean = false,
    val voicePreviewState: VoicePreviewState = VoicePreviewState.Idle,
    val isServiceRunning: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val missingOptionalModePrompt: Boolean = false,
    val offerNllbBundleDownload: Boolean = false,
    val expandedSegmentIds: Set<Int> = emptySet(),
    val showLimitsDialog: Boolean = false,
    val videoOnlyStyleOrder: String? = null,
    val stylePreviewLoading: Boolean = false,
    val stylePreviewOutput: String? = null,
    val stylePreviewError: String? = null
) {
    val isBusy: Boolean
        get() = isServiceRunning ||
            pipelineStage == PipelineStage.EXTRACTING ||
            pipelineStage == PipelineStage.LISTENING ||
            pipelineStage == PipelineStage.TRANSLATING ||
            pipelineStage == PipelineStage.SYNTHESIZING ||
            pipelineStage == PipelineStage.BUILDING ||
            pipelineStage == PipelineStage.DOWNLOADING

    val isAsrModelsReady: Boolean
        get() {
            val checkLang = if (selectedLanguage == SourceLanguage.AUTO) SourceLanguage.ENGLISH else selectedLanguage
            return modelSetupState is ModelSetupState.Ready &&
                (modelSetupState as ModelSetupState.Ready).language == checkLang
        }

    val isSelectedAsrDownloaded: Boolean
        get() {
            val opt = appSettings.asrEngine.optionalModelId ?: return true
            return optionalModelStatuses[opt] is OptionalModelStatus.Downloaded
        }

    val isSelectedTranslationDownloaded: Boolean
        get() {
            val bundle = appSettings.translationMode.mtBundleId ?: return true
            return mtModelStatuses[bundle] is OptionalModelStatus.Downloaded
        }

    val hasMissingSelectedOptionalModel: Boolean
        get() = !isSelectedAsrDownloaded || !isSelectedTranslationDownloaded

    val isSelectedTtsDownloaded: Boolean
        get() = ttsModelStatuses[appSettings.selectedTtsModel] is TtsModelStatus.Downloaded

    val isYouTubeUrlValid: Boolean
        get() = YouTubeUrlHelper.isValidYouTubeUrl(youtubeUrl)

    val canStartDubbing: Boolean
        get() {
            val baseReady = if (appSettings.asrEngine.isWhisper) {
                true
            } else {
                isAsrModelsReady || (selectedLanguage != SourceLanguage.AUTO && !selectedLanguage.supportedByTinyAsr)
            }
            return baseReady && !isBusy && when (inputMode) {
                InputSourceMode.LOCAL_FILE -> selectedVideo != null && selectedVideo.hasAudioTrack
                InputSourceMode.YOUTUBE_URL -> isYouTubeUrlValid
            }
        }

    val totalWordCount: Int
        get() = segments.sumOf { it.words.size }

    val totalSpeechMs: Long
        get() = segments.sumOf { it.durationMs }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsStore = SettingsStore(appContext)
    private val asrModelManager = ModelManager(appContext)
    private val optionalModelManager = OptionalEngineModelManager(appContext)
    private val mtModelManager = MtModelManager(appContext)
    private val apiKeyStore = EncryptedApiKeyStore(appContext)
    private val onlineTranslator = OnlineHinglishTranslator(apiKeyStore)
    private val translator = HindiTranslator()
    private val ttsModelManager = TtsModelManager(appContext)
    private val voicePreviewManager = VoicePreviewManager(appContext, ttsModelManager)
    private val transcriptCache = TranscriptCache(appContext)

    private val _uiState = MutableStateFlow(
        MainUiState(
            appSettings = settingsStore.settings.value,
            ttsModelStatuses = ttsModelManager.statuses.value,
            optionalModelStatuses = optionalModelManager.statuses.value,
            mtModelStatuses = mtModelManager.statuses.value,
            savedApiKeyMasks = loadMaskedApiKeys(),
            cacheStats = transcriptCache.stats()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var asrDownloadJob: Job? = null
    private var voicePreviewJob: Job? = null
    private val ttsDownloadJobs = mutableMapOf<TtsModelId, Job>()
    private val optionalDownloadJobs = mutableMapOf<OptionalEngineModelId, Job>()
    private val mtDownloadJobs = mutableMapOf<MtModelBundleId, Job>()

    init {
        observeSettings()
        observeTtsModelStatuses()
        observeOptionalModelStatuses()
        observeMtModelStatuses()
        observeVoicePreview()
        observeServiceBus()
        ensureAsrModelsReady(SourceLanguage.ENGLISH)
    }

    private fun loadMaskedApiKeys(): Map<OnlineHinglishProvider, String> = buildMap {
        OnlineHinglishProvider.entries.forEach { p ->
            apiKeyStore.maskedKeyHint(p)?.let { put(p, it) }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsStore.settings.collect { s ->
                _uiState.update { it.copy(appSettings = s) }
            }
        }
    }

    private fun observeTtsModelStatuses() {
        viewModelScope.launch {
            ttsModelManager.statuses.collect { statuses ->
                _uiState.update { it.copy(ttsModelStatuses = statuses) }
            }
        }
    }

    private fun observeOptionalModelStatuses() {
        viewModelScope.launch {
            optionalModelManager.statuses.collect { statuses ->
                _uiState.update {
                    it.copy(
                        optionalModelStatuses = statuses,
                        catalogDownloadedBytes = optionalModelManager.totalDownloadedBytes() + mtModelManager.totalDownloadedBytes()
                    )
                }
            }
        }
    }

    private fun observeMtModelStatuses() {
        viewModelScope.launch {
            mtModelManager.statuses.collect { statuses ->
                _uiState.update {
                    it.copy(
                        mtModelStatuses = statuses,
                        catalogDownloadedBytes = optionalModelManager.totalDownloadedBytes() + mtModelManager.totalDownloadedBytes()
                    )
                }
            }
        }
    }

    private fun observeVoicePreview() {
        viewModelScope.launch {
            voicePreviewManager.state.collect { previewState ->
                _uiState.update { it.copy(voicePreviewState = previewState) }
            }
        }
    }

    private fun observeServiceBus() {
        viewModelScope.launch {
            DubbingSessionBus.state.collect { snap ->
                _uiState.update { current ->
                    val newStats = if (snap.stage == PipelineStage.SAVED && !snap.isRunning) {
                        transcriptCache.stats()
                    } else current.cacheStats
                    val resetPlayer = snap.isRunning || snap.savedResult == null
                    val offerNllb = snap.errorMessage?.contains("NLLB-200", ignoreCase = true) == true &&
                        !mtModelManager.isDownloaded(MtModelBundleId.NLLB_200_600M)
                    current.copy(
                        isServiceRunning = snap.isRunning,
                        pipelineStage = snap.stage,
                        progress = snap.progress,
                        overallProgress = snap.overallProgress,
                        startedAtMs = snap.startedAtMs,
                        steps = snap.steps,
                        liveOriginalLine = snap.liveOriginalLine,
                        liveHindiLine = snap.liveHindiLine,
                        detectedLanguageLabel = snap.detectedLanguageLabel,
                        translationNotice = snap.translationNotice,
                        activeTranslatingIndex = snap.activeTranslatingIndex,
                        statusDetail = snap.statusDetail,
                        segments = snap.segments,
                        savedResult = snap.savedResult,
                        showInAppPlayer = if (resetPlayer) false else current.showInAppPlayer,
                        cacheStats = newStats,
                        offerNllbBundleDownload = if (snap.errorMessage != null) offerNllb else current.offerNllbBundleDownload,
                        errorMessage = when {
                            snap.errorMessage != null -> snap.errorMessage
                            snap.isRunning || snap.stage == PipelineStage.SAVED -> null
                            else -> current.errorMessage
                        }
                    )
                }
                if (snap.stage == PipelineStage.SAVED || snap.stage == PipelineStage.DOWNLOADING) {
                    ttsModelManager.refreshStatuses()
                }
            }
        }
    }

    fun openSettings() {
        ttsModelManager.refreshStatuses()
        optionalModelManager.refreshStatuses()
        mtModelManager.refreshStatuses()
        _uiState.update {
            it.copy(
                showSettingsScreen = true,
                savedApiKeyMasks = loadMaskedApiKeys(),
                catalogDownloadedBytes = optionalModelManager.totalDownloadedBytes() + mtModelManager.totalDownloadedBytes(),
                availableStorageBytes = mtModelManager.availableStorageBytes(),
                cacheStats = transcriptCache.stats()
            )
        }
    }

    fun closeSettings() {
        stopVoicePreview()
        _uiState.update { it.copy(showSettingsScreen = false) }
    }

    // --- Full Ranked ASR & Translation Catalog Selection (v1.4.0) ---
    fun selectAsrEngine(engine: AsrEngineId) {
        if (_uiState.value.isBusy) return
        val opt = engine.optionalModelId
        if (opt == null || optionalModelManager.isDownloaded(opt)) {
            settingsStore.setAsrEngine(engine)
            _uiState.update { it.copy(missingOptionalModePrompt = false, errorMessage = null) }
        } else {
            downloadOptionalModel(opt, autoSelectOnComplete = true)
        }
    }

    fun selectTranslationMode(mode: TranslationModeId) {
        if (_uiState.value.isBusy) return
        val bundle = mode.mtBundleId
        if (bundle == null || mtModelManager.isDownloaded(bundle)) {
            settingsStore.setTranslationMode(mode)
            _uiState.update { it.copy(missingOptionalModePrompt = false, offerNllbBundleDownload = false, errorMessage = null) }
        } else {
            downloadMtBundle(bundle, autoSelectOnComplete = true)
        }
    }

    fun selectOnlineProvider(provider: OnlineHinglishProvider) {
        settingsStore.setOnlineProvider(provider)
    }

    fun saveOnlineApiKey(provider: OnlineHinglishProvider, rawKey: String) {
        try {
            apiKeyStore.saveApiKey(provider, rawKey)
            _uiState.update {
                it.copy(
                    savedApiKeyMasks = loadMaskedApiKeys(),
                    infoMessage = if (rawKey.isBlank()) {
                        "${provider.displayName} API key cleared."
                    } else {
                        "${provider.displayName} API key saved encrypted on this phone."
                    }
                )
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(errorMessage = e.message ?: "Could not save API key securely.") }
        }
    }

    fun clearOnlineApiKey(provider: OnlineHinglishProvider) {
        apiKeyStore.clearApiKey(provider)
        _uiState.update {
            it.copy(
                savedApiKeyMasks = loadMaskedApiKeys(),
                infoMessage = "${provider.displayName} API key removed."
            )
        }
    }

    fun selectOnlineStyle(style: OnlineTranslationStyle) {
        settingsStore.setOnlineStyle(style)
        _uiState.update { it.copy(stylePreviewOutput = null, stylePreviewError = null) }
    }

    fun saveDefaultCustomStyleOrder(order: String) {
        val clean = order.trim()
        settingsStore.setDefaultCustomStyleOrder(clean, recordHistory = true)
        _uiState.update {
            it.copy(
                videoOnlyStyleOrder = null,
                infoMessage = if (clean.isEmpty()) {
                    "Default style instruction cleared."
                } else {
                    "Saved as your default style instruction."
                }
            )
        }
    }

    fun applyVideoOnlyStyleOrder(order: String) {
        val clean = order.trim()
        if (clean.isNotEmpty()) {
            settingsStore.recordStyleOrderHistory(clean)
        }
        _uiState.update {
            it.copy(
                videoOnlyStyleOrder = clean.ifEmpty { null },
                infoMessage = if (clean.isEmpty()) {
                    "Cleared per-video style override."
                } else {
                    "Style order applied to this video only."
                }
            )
        }
    }

    fun clearVideoOnlyStyleOrder() {
        _uiState.update { it.copy(videoOnlyStyleOrder = null) }
    }

    fun clearStyleOrderHistory() {
        settingsStore.clearStyleOrderHistory()
    }

    fun previewStyleOrder(order: String, sampleLine: String = OnlineHinglishProtocol.SAMPLE_PREVIEW_LINE) {
        val cur = _uiState.value
        val provider = cur.appSettings.onlineProvider
        val style = cur.appSettings.onlineStyle
        val cleanOrder = order.trim().ifEmpty {
            cur.videoOnlyStyleOrder?.trim().orEmpty().ifEmpty { cur.appSettings.defaultCustomStyleOrder.trim() }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(stylePreviewLoading = true, stylePreviewOutput = null, stylePreviewError = null) }
            try {
                val preview = onlineTranslator.previewLine(
                    provider = provider,
                    style = style,
                    customOrder = cleanOrder.ifEmpty { null },
                    sampleLine = sampleLine.trim().ifEmpty { OnlineHinglishProtocol.SAMPLE_PREVIEW_LINE },
                    source = if (cur.selectedLanguage == SourceLanguage.AUTO) SourceLanguage.ENGLISH else cur.selectedLanguage
                )
                if (cleanOrder.isNotEmpty()) {
                    settingsStore.recordStyleOrderHistory(cleanOrder)
                }
                _uiState.update { it.copy(stylePreviewLoading = false, stylePreviewOutput = preview, stylePreviewError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        stylePreviewLoading = false,
                        stylePreviewError = e.message ?: "Preview failed. Check your API key and internet."
                    )
                }
            }
        }
    }

    fun downloadMtBundle(id: MtModelBundleId, autoSelectOnComplete: Boolean = false) {
        if (mtDownloadJobs[id]?.isActive == true) return
        mtDownloadJobs[id] = viewModelScope.launch {
            try {
                mtModelManager.downloadBundle(id)
                if (autoSelectOnComplete) {
                    val trMatch = TranslationModeId.entries.firstOrNull { it.mtBundleId == id }
                    if (trMatch != null) {
                        settingsStore.setTranslationMode(trMatch)
                        _uiState.update {
                            it.copy(
                                missingOptionalModePrompt = false,
                                offerNllbBundleDownload = false,
                                errorMessage = null,
                                infoMessage = "${trMatch.shortName} ready and selected."
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "MT bundle download failed for ${id.id}: ${e.message}")
            }
        }
    }

    fun pauseMtDownload(id: MtModelBundleId) {
        mtDownloadJobs.remove(id)?.cancel()
        mtModelManager.markPaused(id)
    }

    fun deleteMtBundle(id: MtModelBundleId) {
        mtDownloadJobs.remove(id)?.cancel()
        mtModelManager.deleteBundle(id)
        val cur = settingsStore.settings.value
        if (cur.translationMode.mtBundleId == id) {
            settingsStore.setTranslationMode(TranslationModeId.MLKIT_HINDI)
            _uiState.update {
                it.copy(
                    infoMessage = "${id.displayName} deleted. Switched to ML Kit Translate.",
                    missingOptionalModePrompt = false
                )
            }
        }
    }

    fun downloadNllbAndSwitchFromBanner() {
        openSettings()
        downloadMtBundle(MtModelBundleId.NLLB_200_600M, autoSelectOnComplete = true)
    }

    fun downloadOptionalModel(id: OptionalEngineModelId, autoSelectOnComplete: Boolean = false) {
        if (optionalDownloadJobs[id]?.isActive == true) return
        optionalDownloadJobs[id] = viewModelScope.launch {
            try {
                optionalModelManager.downloadModel(id)
                if (autoSelectOnComplete) {
                    val asrMatch = AsrEngineId.entries.firstOrNull { it.optionalModelId == id }
                    if (asrMatch != null) {
                        settingsStore.setAsrEngine(asrMatch)
                        _uiState.update {
                            it.copy(
                                missingOptionalModePrompt = false,
                                infoMessage = "${asrMatch.shortName} ready and selected."
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Optional model download failed for ${id.id}: ${e.message}")
            }
        }
    }

    fun pauseOptionalDownload(id: OptionalEngineModelId) {
        optionalDownloadJobs.remove(id)?.cancel()
        optionalModelManager.markPaused(id)
    }

    fun deleteOptionalModel(id: OptionalEngineModelId) {
        optionalDownloadJobs.remove(id)?.cancel()
        optionalModelManager.deleteModel(id)
        val cur = settingsStore.settings.value
        if (cur.asrEngine.optionalModelId == id) {
            settingsStore.setAsrEngine(AsrEngineId.TINYASR)
            _uiState.update {
                it.copy(
                    infoMessage = "${id.displayName} deleted. Switched back to default TinyASR.",
                    missingOptionalModePrompt = false
                )
            }
        }
    }

    // --- Settings actions ---
    fun selectTtsModel(model: TtsModelId) {
        settingsStore.setTtsModel(model)
    }

    fun selectKokoroSpeaker(sid: Int) {
        settingsStore.setKokoroSpeakerId(sid)
    }

    fun selectSupertonicSpeaker(sid: Int) {
        settingsStore.setSupertonicSpeakerId(sid)
    }

    fun selectOutputMode(mode: OutputMode) {
        settingsStore.setOutputMode(mode)
    }

    fun selectAudioFormat(format: AudioOutputFormat) {
        settingsStore.setAudioFormat(format)
    }

    fun onSaveFolderPicked(uri: Uri) {
        try {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(uri, takeFlags)
            val label = DocumentFile.fromTreeUri(appContext, uri)?.name ?: uri.lastPathSegment ?: "Custom folder"
            settingsStore.setSaveFolder(uri.toString(), label)
        } catch (e: Exception) {
            Log.e(TAG, "Failed persisting folder permission", e)
            _uiState.update {
                it.copy(errorMessage = "Could not gain write access to that folder. Try choosing another folder.")
            }
        }
    }

    fun resetSaveFolder() {
        settingsStore.setSaveFolder(null, null)
    }

    fun downloadTtsModel(id: TtsModelId) {
        if (ttsDownloadJobs[id]?.isActive == true) return
        ttsDownloadJobs[id] = viewModelScope.launch {
            try {
                ttsModelManager.ensureModelDownloaded(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "TTS model download failed for ${id.id}: ${e.message}")
            }
        }
    }

    fun downloadAllTtsModels() {
        TtsModelId.entries.forEach { id ->
            if (!ttsModelManager.isDownloaded(id)) {
                downloadTtsModel(id)
            }
        }
    }

    fun cancelTtsDownload(id: TtsModelId) {
        ttsDownloadJobs.remove(id)?.cancel()
    }

    fun deleteTtsModel(id: TtsModelId) {
        cancelTtsDownload(id)
        voicePreviewManager.deletePreviewsForModel(id)
        ttsModelManager.deleteModel(id)
    }

    fun previewVoice(modelId: TtsModelId, speakerId: Int) {
        if (_uiState.value.isBusy) return
        voicePreviewJob?.cancel()
        voicePreviewJob = viewModelScope.launch {
            voicePreviewManager.togglePreview(modelId, speakerId)
        }
    }

    fun downloadThenPreview(modelId: TtsModelId, speakerId: Int) {
        if (_uiState.value.isBusy) return
        voicePreviewJob?.cancel()
        voicePreviewJob = viewModelScope.launch {
            try {
                if (!ttsModelManager.isDownloaded(modelId)) {
                    ttsModelManager.ensureModelDownloaded(modelId)
                }
                if (ttsModelManager.isDownloaded(modelId) && !_uiState.value.isBusy) {
                    voicePreviewManager.togglePreview(modelId, speakerId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Download-then-preview failed for ${modelId.id}: ${e.message}")
            }
        }
    }

    fun stopVoicePreview() {
        voicePreviewJob?.cancel()
        voicePreviewJob = null
        voicePreviewManager.stop()
    }

    fun clearTranscriptCache() {
        viewModelScope.launch(Dispatchers.IO) {
            transcriptCache.clearAll()
            val stats = transcriptCache.stats()
            _uiState.update { it.copy(cacheStats = stats) }
        }
    }

    // --- Input & Dubbing ---
    fun setInputMode(mode: InputSourceMode) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(inputMode = mode, errorMessage = null) }
    }

    fun updateYouTubeUrl(url: String) {
        _uiState.update { it.copy(youtubeUrl = url, errorMessage = null) }
    }

    fun selectLanguage(language: SourceLanguage) {
        if (_uiState.value.isBusy) return
        if (language == _uiState.value.selectedLanguage && _uiState.value.isAsrModelsReady) return
        _uiState.update { it.copy(selectedLanguage = language, errorMessage = null, offerNllbBundleDownload = false) }
        val packLang = if (language == SourceLanguage.AUTO) SourceLanguage.ENGLISH else language
        if (packLang.supportedByTinyAsr) {
            ensureAsrModelsReady(packLang)
        }
    }

    fun retryAsrModelDownload() {
        val packLang = if (_uiState.value.selectedLanguage == SourceLanguage.AUTO) SourceLanguage.ENGLISH else _uiState.value.selectedLanguage
        ensureAsrModelsReady(packLang)
    }

    private fun ensureAsrModelsReady(language: SourceLanguage) {
        asrDownloadJob?.cancel()
        asrDownloadJob = viewModelScope.launch {
            val asrReady = asrModelManager.areModelsReady(language)
            val translateReady = !language.supportedByMlKit || translator.isModelReady(language)
            if (asrReady && translateReady) {
                _uiState.update { it.copy(modelSetupState = ModelSetupState.Ready(language)) }
                return@launch
            }

            _uiState.update {
                it.copy(
                    modelSetupState = ModelSetupState.Downloading(emptyList(), "Preparing speech & translation models..."),
                    errorMessage = null
                )
            }

            var currentAsrItems: List<ModelDownloadItem> = emptyList()
            val translateItemName = "mlkit_${language.code}_hi"
            val translateDisplayName = if (language == SourceLanguage.HINDI) {
                "Translation (skipped for Hindi)"
            } else {
                "ML Kit Translate (${language.displayName} → Hindi)"
            }

            try {
                if (!asrReady) {
                    asrModelManager.ensureModelsDownloaded(language) { items, label ->
                        currentAsrItems = items
                        val allItems = if (language == SourceLanguage.HINDI || !language.supportedByMlKit) items else {
                            items + ModelDownloadItem(translateItemName, translateDisplayName, isDone = translateReady)
                        }
                        _uiState.update {
                            it.copy(modelSetupState = ModelSetupState.Downloading(allItems, label))
                        }
                    }
                }
                if (!translateReady && language != SourceLanguage.HINDI && language.supportedByMlKit) {
                    val items = currentAsrItems.map { it.copy(isDone = true) } +
                        ModelDownloadItem(translateItemName, translateDisplayName, isIndeterminate = true)
                    _uiState.update {
                        it.copy(modelSetupState = ModelSetupState.Downloading(items, "Downloading $translateDisplayName..."))
                    }
                    translator.ensureModelDownloaded(language)
                }
                _uiState.update { it.copy(modelSetupState = ModelSetupState.Ready(language)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ASR/Translate model download failed", e)
                _uiState.update {
                    it.copy(
                        modelSetupState = ModelSetupState.Error(
                            message = e.message ?: "Could not download offline models. Check internet and tap Retry.",
                            detail = "${language.displayName} pack + Hindi translation"
                        )
                    )
                }
            }
        }
    }

    fun onVideoSelected(uri: Uri) {
        try {
            appContext.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }

        viewModelScope.launch {
            try {
                val metadata = withContext(Dispatchers.IO) {
                    AudioExtractor.inspectVideo(appContext, uri)
                }
                DubbingSessionBus.clearForNewSource()
                _uiState.update {
                    it.copy(
                        inputMode = InputSourceMode.LOCAL_FILE,
                        selectedVideo = metadata,
                        expandedSegmentIds = emptySet(),
                        errorMessage = if (!metadata.hasAudioTrack) {
                            "This video does not contain an audio track to dub."
                        } else null
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed inspecting selected video", e)
                _uiState.update {
                    it.copy(errorMessage = "Could not open that video file. Try selecting a standard MP4/MOV video.")
                }
            }
        }
    }

    fun startDubbing() {
        val state = _uiState.value
        if (!state.canStartDubbing) {
            if (state.inputMode == InputSourceMode.YOUTUBE_URL && !state.isYouTubeUrlValid) {
                _uiState.update { it.copy(errorMessage = "Please paste a valid YouTube video URL.") }
            }
            return
        }

        // Strict guard: never silently fall back to another ASR or Translation engine.
        val missingNames = buildList {
            val asrOpt = state.appSettings.asrEngine.optionalModelId
            if (asrOpt != null && !optionalModelManager.isDownloaded(asrOpt)) {
                add("${state.appSettings.asrEngine.shortName} (${asrOpt.sizeLabel})")
            }
            val bundle = state.appSettings.translationMode.mtBundleId
            if (bundle != null && !mtModelManager.isDownloaded(bundle)) {
                add("${state.appSettings.translationMode.shortName} (${bundle.sizeLabel})")
            }
        }
        if (missingNames.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    missingOptionalModePrompt = true,
                    errorMessage = "Selected mode needs ${missingNames.joinToString(" and ")} downloaded first. Open Settings to download it, or pick ML Kit Translate."
                )
            }
            return
        }
        if (!state.appSettings.asrEngine.isWhisper &&
            state.selectedLanguage != SourceLanguage.AUTO &&
            !state.selectedLanguage.supportedByTinyAsr
        ) {
            _uiState.update {
                it.copy(
                    missingOptionalModePrompt = true,
                    errorMessage = "TinyASR does not support ${state.selectedLanguage.displayName}. Open Settings and select Whisper small multilingual or large-v3-turbo."
                )
            }
            return
        }
        if (state.selectedLanguage != SourceLanguage.AUTO &&
            !state.appSettings.translationMode.supportsNonEnglish &&
            !state.selectedLanguage.supportedByIndicTransEnIndic &&
            state.selectedLanguage != SourceLanguage.HINDI
        ) {
            _uiState.update {
                it.copy(
                    missingOptionalModePrompt = true,
                    offerNllbBundleDownload = !mtModelManager.isDownloaded(MtModelBundleId.NLLB_200_600M),
                    errorMessage = "${state.appSettings.translationMode.shortName} translates English → Hindi only. For ${state.selectedLanguage.displayName}, download NLLB-200 dist 600M (858 MB) or pick ML Kit / Online Hinglish."
                )
            }
            return
        }

        stopVoicePreview()
        _uiState.update {
            it.copy(
                errorMessage = null,
                infoMessage = null,
                missingOptionalModePrompt = false,
                expandedSegmentIds = emptySet(),
                showInAppPlayer = false
            )
        }

        when (state.inputMode) {
            InputSourceMode.LOCAL_FILE -> {
                val video = state.selectedVideo ?: return
                DubbingForegroundService.startLocalDub(
                    context = appContext,
                    videoUri = Uri.parse(video.uriString),
                    displayName = video.displayName,
                    sizeBytes = video.sizeBytes,
                    language = state.selectedLanguage,
                    durationMs = video.durationMs,
                    styleOverride = state.videoOnlyStyleOrder
                )
            }
            InputSourceMode.YOUTUBE_URL -> {
                DubbingForegroundService.startYouTubeDub(
                    context = appContext,
                    youtubeUrl = state.youtubeUrl.trim(),
                    language = state.selectedLanguage,
                    styleOverride = state.videoOnlyStyleOrder
                )
            }
        }
    }

    fun cancelDubbing() {
        DubbingForegroundService.cancel(appContext)
    }

    fun toggleInAppPlayer() {
        stopVoicePreview()
        _uiState.update { it.copy(showInAppPlayer = !it.showInAppPlayer) }
    }

    fun closeInAppPlayer() {
        _uiState.update { it.copy(showInAppPlayer = false) }
    }

    fun openSavedResult(result: SavedDubResult) {
        val uri = Uri.parse(result.galleryUriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, result.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            appContext.startActivity(Intent.createChooser(intent, "Open dubbed file"))
        } catch (e: Exception) {
            Log.w(TAG, "No app to open ${result.mimeType}", e)
            _uiState.update { it.copy(errorMessage = "No app found on your phone to open this file.") }
        }
    }

    fun shareSavedResult(result: SavedDubResult) {
        val uri = Uri.parse(result.galleryUriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = result.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share HindiDub output").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            appContext.startActivity(chooser)
        } catch (e: Exception) {
            Log.w(TAG, "Share failed", e)
            _uiState.update { it.copy(errorMessage = "Could not open share sheet on this device.") }
        }
    }

    fun toggleSegmentExpanded(index: Int) {
        _uiState.update { state ->
            val updated = state.expandedSegmentIds.toMutableSet()
            if (!updated.add(index)) updated.remove(index)
            state.copy(expandedSegmentIds = updated)
        }
    }

    fun dismissError() {
        DubbingSessionBus.clearError()
        _uiState.update { it.copy(errorMessage = null, missingOptionalModePrompt = false, offerNllbBundleDownload = false) }
    }

    fun dismissInfo() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    fun setLimitsDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showLimitsDialog = visible) }
    }

    override fun onCleared() {
        super.onCleared()
        asrDownloadJob?.cancel()
        voicePreviewJob?.cancel()
        voicePreviewManager.stop()
        ttsDownloadJobs.values.forEach { it.cancel() }
        optionalDownloadJobs.values.forEach { it.cancel() }
        mtDownloadJobs.values.forEach { it.cancel() }
        translator.close()
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
