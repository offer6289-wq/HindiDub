package com.hindidub.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hindidub.app.asr.ModelManager
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.dub.DubbingPipeline
import com.hindidub.app.dub.HindiTtsSynthesizer
import com.hindidub.app.dub.MissingHindiTtsException
import com.hindidub.app.dub.TtsCheckResult
import com.hindidub.app.model.ModelDownloadItem
import com.hindidub.app.model.ModelSetupState
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.VideoMetadata
import com.hindidub.app.translate.HindiTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val selectedLanguage: SourceLanguage = SourceLanguage.ENGLISH,
    val modelSetupState: ModelSetupState = ModelSetupState.Checking,
    val ttsStatus: TtsCheckResult? = null,
    val selectedVideo: VideoMetadata? = null,
    val pipelineStage: PipelineStage = PipelineStage.IDLE,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
    val savedResult: SavedDubResult? = null,
    val errorMessage: String? = null,
    val errorNeedsTtsSettings: Boolean = false,
    val expandedSegmentIds: Set<Int> = emptySet(),
    val showLimitsDialog: Boolean = false
) {
    val isBusy: Boolean
        get() = pipelineStage == PipelineStage.EXTRACTING ||
            pipelineStage == PipelineStage.LISTENING ||
            pipelineStage == PipelineStage.TRANSLATING ||
            pipelineStage == PipelineStage.SYNTHESIZING ||
            pipelineStage == PipelineStage.BUILDING ||
            pipelineStage == PipelineStage.DOWNLOADING

    val isModelsReady: Boolean
        get() = modelSetupState is ModelSetupState.Ready &&
            (modelSetupState as ModelSetupState.Ready).language == selectedLanguage

    val isMissingHindiTts: Boolean
        get() = ttsStatus is TtsCheckResult.MissingHindiVoice

    val totalWordCount: Int
        get() = segments.sumOf { it.words.size }

    val totalSpeechMs: Long
        get() = segments.sumOf { it.durationMs }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val modelManager = ModelManager(application.applicationContext)
    private val transcriber = TinyAsrTranscriber(application.applicationContext, modelManager)
    private val translator = HindiTranslator()
    private val ttsSynthesizer = HindiTtsSynthesizer(application.applicationContext)
    private val pipeline = DubbingPipeline(
        context = application.applicationContext,
        transcriber = transcriber,
        translator = translator,
        ttsSynthesizer = ttsSynthesizer
    )

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null
    private var dubJob: Job? = null

    init {
        ensureModelsReady(SourceLanguage.ENGLISH)
        checkHindiTts()
    }

    fun checkHindiTts() {
        viewModelScope.launch {
            val result = ttsSynthesizer.initializeAndCheckHindi()
            _uiState.update { state ->
                state.copy(
                    ttsStatus = result,
                    errorNeedsTtsSettings = if (result is TtsCheckResult.Ready) false else state.errorNeedsTtsSettings,
                    errorMessage = if (result is TtsCheckResult.Ready && state.errorNeedsTtsSettings) null else state.errorMessage
                )
            }
        }
    }

    fun openTtsSettings() {
        HindiTtsSynthesizer.openTtsSettings(getApplication())
    }

    fun selectLanguage(language: SourceLanguage) {
        if (_uiState.value.isBusy) return
        if (language == _uiState.value.selectedLanguage && _uiState.value.isModelsReady) return

        _uiState.update {
            it.copy(
                selectedLanguage = language,
                errorMessage = null,
                errorNeedsTtsSettings = false
            )
        }
        ensureModelsReady(language)
    }

    fun retryModelDownload() {
        ensureModelsReady(_uiState.value.selectedLanguage)
    }

    private fun ensureModelsReady(language: SourceLanguage) {
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            val asrReady = modelManager.areModelsReady(language)
            val translateReady = translator.isModelReady(language)
            if (asrReady && translateReady) {
                _uiState.update { it.copy(modelSetupState = ModelSetupState.Ready(language)) }
                return@launch
            }

            _uiState.update {
                it.copy(
                    modelSetupState = ModelSetupState.Downloading(
                        items = emptyList(),
                        currentLabel = "Preparing offline models..."
                    ),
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
                    modelManager.ensureModelsDownloaded(language) { items, label ->
                        currentAsrItems = items
                        val allItems = if (language == SourceLanguage.HINDI) {
                            items
                        } else {
                            items + ModelDownloadItem(
                                fileName = translateItemName,
                                displayName = translateDisplayName,
                                isDone = translateReady
                            )
                        }
                        _uiState.update {
                            it.copy(
                                modelSetupState = ModelSetupState.Downloading(
                                    items = allItems,
                                    currentLabel = label
                                )
                            )
                        }
                    }
                }

                if (!translateReady && language != SourceLanguage.HINDI) {
                    val downloadingTranslate = currentAsrItems.map { it.copy(isDone = true) } +
                        ModelDownloadItem(
                            fileName = translateItemName,
                            displayName = translateDisplayName,
                            isIndeterminate = true,
                            isDone = false
                        )
                    _uiState.update {
                        it.copy(
                            modelSetupState = ModelSetupState.Downloading(
                                items = downloadingTranslate,
                                currentLabel = "Downloading $translateDisplayName..."
                            )
                        )
                    }
                    translator.ensureModelDownloaded(language)
                }

                _uiState.update {
                    it.copy(modelSetupState = ModelSetupState.Ready(language))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Model download failed", e)
                _uiState.update {
                    it.copy(
                        modelSetupState = ModelSetupState.Error(
                            message = e.message ?: "Could not download offline models. Check your internet and tap Retry.",
                            detail = "${language.displayName} pack + Hindi translation"
                        )
                    )
                }
            }
        }
    }

    fun onVideoSelected(uri: Uri) {
        val ctx = getApplication<Application>().applicationContext
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Some document providers only grant temporary read access, which is fine for immediate use.
        }

        viewModelScope.launch {
            try {
                val metadata = withContext(Dispatchers.IO) {
                    AudioExtractor.inspectVideo(ctx, uri)
                }
                _uiState.update {
                    it.copy(
                        selectedVideo = metadata,
                        segments = emptyList(),
                        savedResult = null,
                        expandedSegmentIds = emptySet(),
                        pipelineStage = PipelineStage.IDLE,
                        progress = 0f,
                        statusDetail = if (!metadata.hasAudioTrack) {
                            "This video has no audio track."
                        } else "",
                        errorMessage = if (!metadata.hasAudioTrack) {
                            "This video does not contain an audio track to dub."
                        } else null,
                        errorNeedsTtsSettings = false
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect selected video", e)
                _uiState.update {
                    it.copy(
                        errorMessage = "Could not open that video file. Try selecting a standard MP4/MOV video."
                    )
                }
            }
        }
    }

    fun startDubbing() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        if (!state.isModelsReady || state.isBusy) return
        if (!video.hasAudioTrack) {
            _uiState.update {
                it.copy(errorMessage = "This video has no audio track to dub.")
            }
            return
        }

        dubJob?.cancel()
        _uiState.update {
            it.copy(
                pipelineStage = PipelineStage.SYNTHESIZING,
                progress = 0f,
                statusDetail = "Preparing Hindi dubbing...",
                segments = emptyList(),
                savedResult = null,
                expandedSegmentIds = emptySet(),
                errorMessage = null,
                errorNeedsTtsSettings = false
            )
        }

        val uri = Uri.parse(video.uriString)
        val lang = state.selectedLanguage
        val durationMs = video.durationMs

        dubJob = viewModelScope.launch {
            try {
                val result = pipeline.dubLocalVideo(
                    uri = uri,
                    displayName = video.displayName,
                    sourceLanguage = lang,
                    durationMs = durationMs,
                    onStage = { stage, prog, detail ->
                        _uiState.update {
                            it.copy(
                                pipelineStage = stage,
                                progress = prog,
                                statusDetail = detail
                            )
                        }
                    },
                    onSegment = { newSegment ->
                        _uiState.update { current ->
                            current.copy(segments = current.segments + newSegment)
                        }
                    },
                    onSegmentsUpdated = { updated ->
                        _uiState.update { it.copy(segments = updated) }
                    }
                )

                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.SAVED,
                        progress = 1f,
                        savedResult = result,
                        statusDetail = "Saved to Movies/HindiDub/${result.fileName}"
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.CANCELLED,
                        statusDetail = "Dubbing cancelled. Temp files cleaned up."
                    )
                }
            } catch (e: MissingHindiTtsException) {
                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.ERROR,
                        statusDetail = "",
                        errorMessage = e.message,
                        errorNeedsTtsSettings = true,
                        ttsStatus = TtsCheckResult.MissingHindiVoice
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Dubbing failed", e)
                val friendly = when {
                    e.message?.contains("no speech", ignoreCase = true) == true ->
                        "No speech was found in this video, so there is nothing to dub."
                    e.message?.contains("unsupported video codec", ignoreCase = true) == true ->
                        e.message
                    e.message?.contains("no audio", ignoreCase = true) == true ->
                        "This video has no audio track to dub."
                    e.message?.contains("not downloaded", ignoreCase = true) == true ->
                        "Offline models are missing. Please retry the model download."
                    e.message?.contains("Hindi Text-to-Speech", ignoreCase = true) == true ->
                        e.message
                    else ->
                        "Dubbing failed. The video format may be unsupported or the file may be damaged."
                }
                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.ERROR,
                        statusDetail = "",
                        errorMessage = friendly,
                        errorNeedsTtsSettings = false
                    )
                }
            }
        }
    }

    fun cancelDubbing() {
        dubJob?.cancel()
    }

    fun openSavedVideo(result: SavedDubResult) {
        val ctx = getApplication<Application>()
        val uri = Uri.parse(result.galleryUriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(Intent.createChooser(intent, "Open dubbed video"))
        } catch (e: Exception) {
            Log.w(TAG, "No video player found", e)
            _uiState.update {
                it.copy(errorMessage = "No video player app found to open this file.")
            }
        }
    }

    fun shareSavedVideo(result: SavedDubResult) {
        val ctx = getApplication<Application>()
        val uri = Uri.parse(result.galleryUriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share HindiDub video").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(chooser)
        } catch (e: Exception) {
            Log.w(TAG, "Share failed", e)
            _uiState.update {
                it.copy(errorMessage = "Could not open share sheet on this device.")
            }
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
        _uiState.update { it.copy(errorMessage = null, errorNeedsTtsSettings = false) }
    }

    fun setLimitsDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showLimitsDialog = visible) }
    }

    override fun onCleared() {
        super.onCleared()
        downloadJob?.cancel()
        dubJob?.cancel()
        translator.close()
        ttsSynthesizer.shutdown()
        transcriber.close()
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
