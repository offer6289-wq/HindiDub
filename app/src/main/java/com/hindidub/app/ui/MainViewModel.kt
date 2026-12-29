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
import com.hindidub.app.model.ModelSetupState
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.VideoMetadata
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
    val selectedVideo: VideoMetadata? = null,
    val pipelineStage: PipelineStage = PipelineStage.IDLE,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
    val errorMessage: String? = null,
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

    val totalWordCount: Int
        get() = segments.sumOf { it.words.size }

    val totalSpeechMs: Long
        get() = segments.sumOf { it.durationMs }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val modelManager = ModelManager(application.applicationContext)
    private val transcriber = TinyAsrTranscriber(application.applicationContext, modelManager)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null
    private var transcribeJob: Job? = null

    init {
        ensureModelsReady(SourceLanguage.ENGLISH)
    }

    fun selectLanguage(language: SourceLanguage) {
        if (_uiState.value.isBusy) return
        if (language == _uiState.value.selectedLanguage && _uiState.value.isModelsReady) return

        _uiState.update {
            it.copy(
                selectedLanguage = language,
                errorMessage = null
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
            if (modelManager.areModelsReady(language)) {
                _uiState.update { it.copy(modelSetupState = ModelSetupState.Ready(language)) }
                return@launch
            }

            _uiState.update {
                it.copy(
                    modelSetupState = ModelSetupState.Downloading(
                        items = emptyList(),
                        currentLabel = "Preparing model download..."
                    ),
                    errorMessage = null
                )
            }

            try {
                modelManager.ensureModelsDownloaded(language) { items, label ->
                    _uiState.update {
                        it.copy(
                            modelSetupState = ModelSetupState.Downloading(
                                items = items,
                                currentLabel = label
                            )
                        )
                    }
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
                            message = e.message ?: "Could not download speech model. Please check internet and retry.",
                            detail = "${language.displayName} pack (${language.approxSizeMiB} MiB)"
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
                        expandedSegmentIds = emptySet(),
                        pipelineStage = PipelineStage.IDLE,
                        progress = 0f,
                        statusDetail = if (!metadata.hasAudioTrack) {
                            "This video has no audio track."
                        } else "",
                        errorMessage = if (!metadata.hasAudioTrack) {
                            "This video does not contain an audio track to transcribe."
                        } else null
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect selected video", e)
                _uiState.update {
                    it.copy(
                        errorMessage = "Could not open that video file. Try selecting a standard MP4/MKV/MOV video."
                    )
                }
            }
        }
    }

    fun startTranscription() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        if (!state.isModelsReady || state.isBusy) return
        if (!video.hasAudioTrack) {
            _uiState.update {
                it.copy(errorMessage = "This video has no audio track to transcribe.")
            }
            return
        }

        transcribeJob?.cancel()
        _uiState.update {
            it.copy(
                pipelineStage = PipelineStage.EXTRACTING,
                progress = 0f,
                statusDetail = "Opening audio track...",
                segments = emptyList(),
                expandedSegmentIds = emptySet(),
                errorMessage = null
            )
        }

        val uri = Uri.parse(video.uriString)
        val lang = state.selectedLanguage
        val durationMs = video.durationMs

        transcribeJob = viewModelScope.launch {
            try {
                val segments = transcriber.transcribeVideo(
                    uri = uri,
                    language = lang,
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
                    }
                )

                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.SAVED,
                        progress = 1f,
                        statusDetail = if (segments.isEmpty()) {
                            "No speech detected in this video."
                        } else {
                            "Done • ${segments.size} segments with timestamps"
                        }
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.CANCELLED,
                        statusDetail = "Transcription cancelled."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Transcription failed", e)
                val friendly = when {
                    e.message?.contains("no audio", ignoreCase = true) == true ->
                        "This video has no audio track to transcribe."
                    e.message?.contains("not downloaded", ignoreCase = true) == true ->
                        "Speech model is missing. Please retry the model download."
                    else ->
                        "Could not transcribe this video. The audio codec may be unsupported or the file may be damaged."
                }
                _uiState.update {
                    it.copy(
                        pipelineStage = PipelineStage.ERROR,
                        statusDetail = "",
                        errorMessage = friendly
                    )
                }
            }
        }
    }

    fun cancelTranscription() {
        transcribeJob?.cancel()
    }

    fun toggleSegmentExpanded(index: Int) {
        _uiState.update { state ->
            val updated = state.expandedSegmentIds.toMutableSet()
            if (!updated.add(index)) updated.remove(index)
            state.copy(expandedSegmentIds = updated)
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun setLimitsDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showLimitsDialog = visible) }
    }

    override fun onCleared() {
        super.onCleared()
        downloadJob?.cancel()
        transcribeJob?.cancel()
        transcriber.close()
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
