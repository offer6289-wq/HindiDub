package com.hindidub.app.service

import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DubbingSessionSnapshot(
    val isRunning: Boolean = false,
    val stage: PipelineStage = PipelineStage.IDLE,
    val progress: Float = 0f,
    val statusDetail: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
    val savedResult: SavedDubResult? = null,
    val errorMessage: String? = null,
    val errorNeedsTtsSettings: Boolean = false
)

/**
 * Process-wide observable state shared between [DubbingForegroundService] and ViewModel
 * so progress survives app backgrounding and screen rotation cleanly.
 */
object DubbingSessionBus {
    private val _state = MutableStateFlow(DubbingSessionSnapshot())
    val state: StateFlow<DubbingSessionSnapshot> = _state.asStateFlow()

    fun resetForNewJob() {
        _state.value = DubbingSessionSnapshot(
            isRunning = true,
            stage = PipelineStage.DOWNLOADING,
            progress = 0f,
            statusDetail = "Starting dubbing service..."
        )
    }

    fun updateStage(stage: PipelineStage, progress: Float, detail: String) {
        _state.update {
            it.copy(
                isRunning = true,
                stage = stage,
                progress = progress.coerceIn(0f, 1f),
                statusDetail = detail
            )
        }
    }

    fun appendSegment(segment: TranscriptSegment) {
        _state.update {
            it.copy(segments = it.segments + segment)
        }
    }

    fun replaceSegments(segments: List<TranscriptSegment>) {
        _state.update { it.copy(segments = segments) }
    }

    fun markSaved(result: SavedDubResult) {
        _state.update {
            it.copy(
                isRunning = false,
                stage = PipelineStage.SAVED,
                progress = 1f,
                savedResult = result,
                statusDetail = "Saved to Movies/HindiDub/${result.fileName}",
                errorMessage = null,
                errorNeedsTtsSettings = false
            )
        }
    }

    fun markCancelled() {
        _state.update {
            it.copy(
                isRunning = false,
                stage = PipelineStage.CANCELLED,
                statusDetail = "Dubbing cancelled. Temp files cleaned up."
            )
        }
    }

    fun markError(message: String, needsTtsSettings: Boolean) {
        _state.update {
            it.copy(
                isRunning = false,
                stage = PipelineStage.ERROR,
                statusDetail = "",
                errorMessage = message,
                errorNeedsTtsSettings = needsTtsSettings
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null, errorNeedsTtsSettings = false) }
    }

    fun clearForNewSource() {
        if (!_state.value.isRunning) {
            _state.value = DubbingSessionSnapshot()
        }
    }
}
