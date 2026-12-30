package com.hindidub.app.model

/**
 * Source language options including Auto detection (default) and manual selection.
 * Maps cleanly to Whisper ISO codes, TinyASR packs (when supported), NLLB Flores-200
 * codes, and IndicTrans2 / MADLAD tags.
 */
enum class SourceLanguage(
    val code: String,
    val displayName: String,
    val nllbCode: String,
    val modelFileName: String,
    val approxSizeMiB: Double,
    val supportedByTinyAsr: Boolean = false,
    val supportedByMlKit: Boolean = false,
    val supportedByIndicTransEnIndic: Boolean = false,
    val isIndianLanguage: Boolean = false
) {
    AUTO("auto", "Auto (Detect)", "auto", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = true, supportedByMlKit = true),
    ENGLISH("en", "English", "eng_Latn", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = true, supportedByMlKit = true, supportedByIndicTransEnIndic = true),
    CHINESE("zh", "Chinese", "zho_Hans", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = false, supportedByMlKit = true),
    JAPANESE("ja", "Japanese", "jpn_Jpan", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = false, supportedByMlKit = true),
    KOREAN("ko", "Korean", "kor_Hang", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = false, supportedByMlKit = true),
    SPANISH("es", "Spanish", "spa_Latn", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = true, supportedByMlKit = true),
    RUSSIAN("ru", "Russian", "rus_Cyrl", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = false, supportedByMlKit = true),
    ARABIC("ar", "Arabic", "arb_Arab", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = false, supportedByMlKit = true),
    HINDI("hi", "Hindi", "hin_Deva", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = true, supportedByMlKit = true, isIndianLanguage = true),
    PORTUGUESE("pt", "Portuguese", "por_Latn", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = true, supportedByMlKit = true),
    ITALIAN("it", "Italian", "ita_Latn", "en-es-it-pt.tzf", 30.7, supportedByTinyAsr = true, supportedByMlKit = true),
    FRENCH("fr", "French", "fra_Latn", "fr-de.tzf", 30.8, supportedByTinyAsr = true, supportedByMlKit = true),
    GERMAN("de", "German", "deu_Latn", "fr-de.tzf", 30.8, supportedByTinyAsr = true, supportedByMlKit = true),
    TAMIL("ta", "Tamil", "tam_Taml", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = true, isIndianLanguage = true),
    BENGALI("bn", "Bengali", "ben_Beng", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = true, isIndianLanguage = true),
    MARATHI("mr", "Marathi", "mar_Deva", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = true, supportedByMlKit = true, isIndianLanguage = true),
    TELUGU("te", "Telugu", "tel_Telu", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = true, isIndianLanguage = true),
    GUJARATI("gu", "Gujarati", "guj_Gujr", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = true, isIndianLanguage = true),
    KANNADA("kn", "Kannada", "kan_Knda", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = true, isIndianLanguage = true),
    MALAYALAM("ml", "Malayalam", "mal_Mlym", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = false, isIndianLanguage = true),
    PUNJABI("pa", "Punjabi", "pan_Guru", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = false, supportedByMlKit = false, isIndianLanguage = true),
    URDU("ur", "Urdu", "urd_Arab", "hi-mr-ur.tzf", 30.4, supportedByTinyAsr = true, supportedByMlKit = true, isIndianLanguage = true);

    companion object {
        fun fromCodeOrNull(code: String?): SourceLanguage? {
            if (code.isNullOrBlank()) return null
            val norm = code.trim().lowercase()
            return entries.firstOrNull { it.code == norm } ?: when (norm) {
                "cmn", "yue", "zh-cn", "zh-tw" -> CHINESE
                "jp" -> JAPANESE
                "kr" -> KOREAN
                "iw" -> null
                else -> null
            }
        }

        fun fromCode(code: String?): SourceLanguage = fromCodeOrNull(code) ?: AUTO
    }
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
    TRANSLATING("Translating to Hindi"),
    SYNTHESIZING("Creating Hindi voice"),
    BUILDING("Building output"),
    SAVED("Complete"),
    ERROR("Error"),
    CANCELLED("Cancelled")
}

enum class StepState {
    PENDING,
    ACTIVE,
    DONE,
    SKIPPED_CACHED,
    ERROR
}

data class PipelineStepItem(
    val id: String,
    val label: String,
    val state: StepState = StepState.PENDING,
    val detail: String = ""
)

/**
 * Pure Kotlin builder for the real stage-by-stage dubbing checklist so UI and
 * notification strictly reflect the actual job configuration (cache hits, YouTube
 * download, model download, audio-only vs video-attached).
 */
object PipelinePlan {
    const val STEP_DOWNLOAD_TTS = "download_tts"
    const val STEP_DOWNLOAD_INPUT = "download_input"
    const val STEP_EXTRACT_AUDIO = "extract_audio"
    const val STEP_LISTEN_ASR = "listen_asr"
    const val STEP_TRANSLATE = "translate"
    const val STEP_SYNTHESIZE = "synthesize"
    const val STEP_BUILD_OUTPUT = "build_output"
    const val STEP_SAVE = "save"
    const val STEP_COMPLETE = "complete"

    fun buildSteps(
        needsTtsModelDownload: Boolean,
        isYouTube: Boolean,
        isAudioOnly: Boolean,
        audioFormatLabel: String,
        modelShortName: String,
        saveFolderLabel: String,
        asrStepLabel: String = "Listening / extracting text (TinyASR)",
        translateStepLabel: String = "Translating to Hindi"
    ): List<PipelineStepItem> = buildList {
        if (needsTtsModelDownload) {
            add(PipelineStepItem(STEP_DOWNLOAD_TTS, "Downloading $modelShortName model"))
        }
        if (isYouTube) {
            val what = if (isAudioOnly) "YouTube audio" else "YouTube video"
            add(PipelineStepItem(STEP_DOWNLOAD_INPUT, "Downloading $what"))
        }
        add(PipelineStepItem(STEP_EXTRACT_AUDIO, "Extracting audio"))
        add(PipelineStepItem(STEP_LISTEN_ASR, asrStepLabel))
        add(PipelineStepItem(STEP_TRANSLATE, translateStepLabel))
        add(PipelineStepItem(STEP_SYNTHESIZE, "$modelShortName creating Hindi voice"))
        if (isAudioOnly) {
            add(PipelineStepItem(STEP_BUILD_OUTPUT, "Building dubbed audio ($audioFormatLabel)"))
        } else {
            add(PipelineStepItem(STEP_BUILD_OUTPUT, "Building audio & attaching to video (MP4)"))
        }
        add(PipelineStepItem(STEP_SAVE, "Saving to $saveFolderLabel"))
        add(PipelineStepItem(STEP_COMPLETE, "Complete"))
    }
}
