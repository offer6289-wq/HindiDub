package com.hindidub.app.model

enum class SourceLanguage(
    val code: String,
    val displayName: String,
    val modelFileName: String,
    val approxSizeMiB: Double
) {
    ENGLISH("en", "English", "en-es-it-pt.tzf", 30.7),
    HINDI("hi", "Hindi", "hi-mr-ur.tzf", 30.4),
    SPANISH("es", "Spanish", "en-es-it-pt.tzf", 30.7),
    PORTUGUESE("pt", "Portuguese", "en-es-it-pt.tzf", 30.7),
    ITALIAN("it", "Italian", "en-es-it-pt.tzf", 30.7),
    FRENCH("fr", "French", "fr-de.tzf", 30.8),
    GERMAN("de", "German", "fr-de.tzf", 30.8)
}

data class ModelDownloadItem(
    val fileName: String,
    val displayName: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val isExtracting: Boolean = false,
    val isIndeterminate: Boolean = false,
    val isDone: Boolean = false,
    val error: String? = null
) {
    val progress: Float
        get() = when {
            isDone -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

sealed interface ModelSetupState {
    data object Checking : ModelSetupState
    data class Downloading(
        val items: List<ModelDownloadItem>,
        val currentLabel: String
    ) : ModelSetupState
    data class Ready(val language: SourceLanguage) : ModelSetupState
    data class Error(
        val message: String,
        val detail: String? = null
    ) : ModelSetupState
}

data class VideoMetadata(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long?,
    val width: Int?,
    val height: Int?,
    val hasAudioTrack: Boolean,
    val audioSampleRate: Int?,
    val audioChannelCount: Int?
)

data class TranscriptWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val joinWithoutSpace: Boolean = false
)

data class TranscriptSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<TranscriptWord>,
    val translatedText: String? = null
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class SavedDubResult(
    val galleryUriString: String,
    val fileName: String,
    val folderDisplay: String,
    val mimeType: String,
    val isAudioOnly: Boolean,
    val durationMs: Long,
    val sizeBytes: Long,
    val segmentCount: Int,
    val placedClips: Int,
    val truncatedClips: Int,
    val modelUsed: String = "",
    val usedCache: Boolean = false
)

enum class PipelineStage(val label: String) {
    IDLE("Ready"),
    DOWNLOADING("Downloading"),
    EXTRACTING("Extracting audio"),
    LISTENING("Listening (speech to text)"),
    TRANSLATING("Translating"),
    SYNTHESIZING("Creating Hindi voice"),
    BUILDING("Building output"),
    SAVED("Saved"),
    ERROR("Error"),
    CANCELLED("Cancelled")
}
