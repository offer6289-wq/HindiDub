package com.hindidub.app.service

import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.PipelineStepItem
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.StepState
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DubbingSessionSnapshot(
    val isRunning: Boolean = false,
    val stage: PipelineStage = PipelineStage.IDLE,
    val progress: Float = 0f,
    val overallProgress: Float = 0f,
    val statusDetail: String = "",
    val startedAtMs: Long = 0L,
    val steps: List<PipelineStepItem> = emptyList(),
    val liveOriginalLine: String = "",
    val liveHindiLine: String = "",
    val detectedLanguageLabel: String? = null,
    val translationNotice: String? = null,
    val activeTranslatingIndex: Int? = null,
    val segments: List<TranscriptSegment> = emptyList(),
    val savedResult: SavedDubResult? = null,
    val errorMessage: String? = null,
    val errorNeedsTtsSettings: Boolean = false
)

/**
 * Process-wide observable state shared between [DubbingForegroundService] and ViewModel
 * so live stage checklist, elapsed time, and results survive backgrounding and rotation.
 */
object DubbingSessionBus {
    private val _state = MutableStateFlow(DubbingSessionSnapshot())
    val state: StateFlow<DubbingSessionSnapshot> = _state.asStateFlow()

    fun resetForNewJob(initialSteps: List<PipelineStepItem> = emptyList()) {
        _state.value = DubbingSessionSnapshot(
            isRunning = true,
            stage = PipelineStage.DOWNLOADING,
            progress = 0f,
            overallProgress = 0f,
            statusDetail = "Starting dubbing service...",
            startedAtMs = System.currentTimeMillis(),
            steps = initialSteps
        )
    }

    fun setPlan(steps: List<PipelineStepItem>) {
        _state.update { it.copy(steps = steps) }
    }

    fun updateStep(
        stepId: String,
        newState: StepState,
        detail: String = "",
        stageProgress: Float? = null
    ) {
        _state.update { snap ->
            val updatedSteps = snap.steps.map { item ->
                if (item.id == stepId) {
                    item.copy(
                        state = newState,
                        detail = if (detail.isNotEmpty() || newState != StepState.DONE) detail else item.detail
                    )
                } else item
            }
            val overall = computeOverallProgress(updatedSteps, stageProgress ?: snap.progress)
            snap.copy(
                steps = updatedSteps,
                overallProgress = overall,
                progress = stageProgress ?: snap.progress,
                statusDetail = detail.ifEmpty { snap.statusDetail }
            )
        }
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

    fun updateLiveLines(original: String? = null, hindi: String? = null) {
        _state.update {
            it.copy(
                liveOriginalLine = original ?: it.liveOriginalLine,
                liveHindiLine = hindi ?: it.liveHindiLine
            )
        }
    }

    fun setDetectedLanguage(label: String?) {
        _state.update { it.copy(detectedLanguageLabel = label) }
    }

    fun setTranslationNotice(notice: String?) {
        _state.update { it.copy(translationNotice = notice) }
    }

    fun appendSegment(segment: TranscriptSegment) {
        _state.update {
            it.copy(
                segments = it.segments + segment,
                liveOriginalLine = segment.text
            )
        }
    }

    fun replaceSegments(segments: List<TranscriptSegment>) {
        _state.update { it.copy(segments = segments) }
    }

    fun setActiveTranslatingIndex(index: Int?) {
        _state.update { it.copy(activeTranslatingIndex = index) }
    }

    fun markSaved(result: SavedDubResult) {
        _state.update { snap ->
            val completedSteps = snap.steps.map { item ->
                if (item.state == StepState.SKIPPED_CACHED) item
                else item.copy(state = StepState.DONE)
            }
            snap.copy(
                isRunning = false,
                stage = PipelineStage.SAVED,
                progress = 1f,
                overallProgress = 1f,
                steps = completedSteps,
                activeTranslatingIndex = null,
                savedResult = result,
                statusDetail = "Saved to ${result.folderDisplay}/${result.fileName}",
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
                activeTranslatingIndex = null,
                statusDetail = "Dubbing cancelled. Temp files cleaned up."
            )
        }
    }

    fun markError(message: String, needsTtsSettings: Boolean) {
        _state.update { snap ->
            val updatedSteps = snap.steps.map { item ->
                if (item.state == StepState.ACTIVE) item.copy(state = StepState.ERROR, detail = message)
                else item
            }
            snap.copy(
                isRunning = false,
                stage = PipelineStage.ERROR,
                steps = updatedSteps,
                activeTranslatingIndex = null,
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

    private fun computeOverallProgress(steps: List<PipelineStepItem>, activeFraction: Float): Float {
        if (steps.isEmpty()) return activeFraction.coerceIn(0f, 1f)
        val total = steps.size.toFloat()
        var score = 0f
        for (s in steps) {
            score += when (s.state) {
                StepState.DONE, StepState.SKIPPED_CACHED -> 1f
                StepState.ACTIVE -> activeFraction.coerceIn(0f, 0.99f)
                else -> 0f
            }
        }
        return (score / total).coerceIn(0f, 1f)
    }
}
