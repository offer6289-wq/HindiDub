package com.hindidub.app.settings

import com.hindidub.app.model.OptionalEngineModelId
import kotlin.math.roundToInt

/**
 * LIST A — Ranked heaviest / best quality (rank 1) -> lightest / fastest (rank 6).
 * IDs for existing v1.3.0 entries (`whisper_small_en`, `tinyasr`) are preserved unchanged.
 */
enum class AsrEngineId(
    val rank: Int,
    val id: String,
    val displayName: String,
    val shortName: String,
    val qualityLabel: String,
    val speedLabel: String,
    val languageLabel: String,
    val description: String,
    val approxSizeLabel: String,
    val requiresDownload: Boolean,
    val englishOnly: Boolean,
    val isRecommended: Boolean = false,
    val optionalModelId: OptionalEngineModelId? = null,
    val estimateRealTimeFactor: Float = 0.25f
) {
    WHISPER_LARGE_V3_TURBO(
        rank = 1,
        id = "whisper_large_v3_turbo",
        displayName = "Whisper large-v3-turbo (q5_0)",
        shortName = "Whisper large-v3-turbo",
        qualityLabel = "Best",
        speedLabel = "Bahut slow",
        languageLabel = "Multilingual",
        description = "Sabse best quality, bahut slow — sirf powerful phone / chhote video ke liye.",
        approxSizeLabel = "547 MB",
        requiresDownload = true,
        englishOnly = false,
        optionalModelId = OptionalEngineModelId.WHISPER_LARGE_V3_TURBO,
        estimateRealTimeFactor = 2.6f
    ),
    WHISPER_SMALL_EN(
        rank = 2,
        id = "whisper_small_en",
        displayName = "Whisper small.en (q5_1)",
        shortName = "Whisper small.en",
        qualityLabel = "Bahut achhi",
        speedLabel = "Slow",
        languageLabel = "English only",
        description = "High accuracy English transcription; longer wait on mid-range phones.",
        approxSizeLabel = "181 MB",
        requiresDownload = true,
        englishOnly = true,
        optionalModelId = OptionalEngineModelId.WHISPER_SMALL_EN,
        estimateRealTimeFactor = 0.70f
    ),
    WHISPER_SMALL_MULTI(
        rank = 3,
        id = "whisper_small_multi",
        displayName = "Whisper small multilingual (q5_1)",
        shortName = "Whisper small",
        qualityLabel = "Bahut achhi",
        speedLabel = "Slow",
        languageLabel = "Hindi, English + 90",
        description = "For non-English videos where Whisper accuracy matters most.",
        approxSizeLabel = "181 MB",
        requiresDownload = true,
        englishOnly = false,
        optionalModelId = OptionalEngineModelId.WHISPER_SMALL_MULTI,
        estimateRealTimeFactor = 0.75f
    ),
    WHISPER_BASE_EN(
        rank = 4,
        id = "whisper_base_en",
        displayName = "Whisper base.en (q5_1)",
        shortName = "Whisper base.en",
        qualityLabel = "Achhi",
        speedLabel = "Fast",
        languageLabel = "English only",
        description = "Speed aur quality ka best balance for English videos.",
        approxSizeLabel = "57 MB",
        requiresDownload = true,
        englishOnly = true,
        isRecommended = true,
        optionalModelId = OptionalEngineModelId.WHISPER_BASE_EN,
        estimateRealTimeFactor = 0.25f
    ),
    WHISPER_TINY_EN(
        rank = 5,
        id = "whisper_tiny_en",
        displayName = "Whisper tiny.en (q5_1)",
        shortName = "Whisper tiny.en",
        qualityLabel = "Theek-thaak",
        speedLabel = "Bahut fast",
        languageLabel = "English only",
        description = "Fastest Whisper model; light on RAM, lower accuracy on accents.",
        approxSizeLabel = "31 MB",
        requiresDownload = true,
        englishOnly = true,
        optionalModelId = OptionalEngineModelId.WHISPER_TINY_EN,
        estimateRealTimeFactor = 0.14f
    ),
    TINYASR(
        rank = 6,
        id = "tinyasr",
        displayName = "TinyASR (Default)",
        shortName = "TinyASR",
        qualityLabel = "Theek-thaak",
        speedLabel = "Sabse fast",
        languageLabel = "Multilingual (75+)",
        description = "Default lightweight ASR; fastest overall and works for all languages.",
        approxSizeLabel = "~31 MB pack",
        requiresDownload = false,
        englishOnly = false,
        estimateRealTimeFactor = 0.10f
    );

    val isWhisper: Boolean
        get() = optionalModelId != null

    companion object {
        fun fromId(id: String?): AsrEngineId =
            entries.firstOrNull { it.id == id } ?: TINYASR
    }
}

/**
 * LIST B — Ranked heaviest / best quality (rank 1) -> lightest / fastest (rank 6).
 * IDs for existing v1.3.0 entries (`qwen_hinglish`, `mlkit_hi`) are preserved unchanged.
 * Qwen2.5-3B is intentionally excluded (non-commercial license).
 */
enum class TranslationModeId(
    val rank: Int,
    val id: String,
    val displayName: String,
    val shortName: String,
    val qualityLabel: String,
    val speedLabel: String,
    val languageLabel: String,
    val description: String,
    val approxSizeLabel: String,
    val requiresDownload: Boolean,
    val isRecommended: Boolean = false,
    val recommendedBadgeText: String = "Recommended",
    val optionalModelId: OptionalEngineModelId? = null,
    val estimateRealTimeFactor: Float = 0.05f
) {
    QWEN3_4B(
        rank = 1,
        id = "qwen3_4b",
        displayName = "Qwen3-4B (Q4_K_M)",
        shortName = "Qwen3 4B Hinglish",
        qualityLabel = "Best",
        speedLabel = "Bahut slow",
        languageLabel = "Hinglish (Devanagari)",
        description = "Sabse best quality, bahut slow, zyada RAM chahiye (6+ GB free ideal).",
        approxSizeLabel = "2.50 GB",
        requiresDownload = true,
        optionalModelId = OptionalEngineModelId.QWEN3_4B,
        estimateRealTimeFactor = 2.8f
    ),
    QWEN3_17B(
        rank = 2,
        id = "qwen3_17b",
        displayName = "Qwen3-1.7B (Q4_K_M)",
        shortName = "Qwen3 1.7B Hinglish",
        qualityLabel = "Bahut achhi",
        speedLabel = "Slow",
        languageLabel = "Hinglish (Devanagari)",
        description = "Newer Qwen3 family (thinking off) with stronger Hinglish than Qwen2.5-1.5B.",
        approxSizeLabel = "1.19 GB",
        requiresDownload = true,
        optionalModelId = OptionalEngineModelId.QWEN3_17B,
        estimateRealTimeFactor = 1.25f
    ),
    QWEN_HINGLISH(
        rank = 3,
        id = "qwen_hinglish",
        displayName = "Qwen2.5-1.5B-Instruct (Q4_K_M)",
        shortName = "Qwen 1.5B Hinglish",
        qualityLabel = "Achhi",
        speedLabel = "Slow",
        languageLabel = "Hinglish (Devanagari)",
        description = "Existing Hinglish model kept for compatibility; slower on phones.",
        approxSizeLabel = "1.04 GB",
        requiresDownload = true,
        optionalModelId = OptionalEngineModelId.QWEN_HINGLISH,
        estimateRealTimeFactor = 1.15f
    ),
    QWEN3_06B(
        rank = 4,
        id = "qwen3_06b",
        displayName = "Qwen3-0.6B (Q8_0)",
        shortName = "Qwen3 0.6B Hinglish",
        qualityLabel = "Achhi",
        speedLabel = "Medium-Fast",
        languageLabel = "Hinglish (Devanagari)",
        description = "Official Qwen3 0.6B Q8_0 (thinking off) — great balance for everyday phones.",
        approxSizeLabel = "610 MB",
        requiresDownload = true,
        isRecommended = true,
        recommendedBadgeText = "Recommended",
        optionalModelId = OptionalEngineModelId.QWEN3_06B,
        estimateRealTimeFactor = 0.55f
    ),
    QWEN25_05B(
        rank = 5,
        id = "qwen25_05b",
        displayName = "Qwen2.5-0.5B-Instruct (Q4_K_M)",
        shortName = "Qwen 0.5B Hinglish",
        qualityLabel = "Theek-thaak",
        speedLabel = "Fast",
        languageLabel = "Hinglish (Devanagari)",
        description = "Sabse fast Hinglish model; lightest LLM, lower accuracy than bigger Qwen.",
        approxSizeLabel = "469 MB",
        requiresDownload = true,
        isRecommended = true,
        recommendedBadgeText = "Sabse fast Hinglish",
        optionalModelId = OptionalEngineModelId.QWEN25_05B,
        estimateRealTimeFactor = 0.42f
    ),
    MLKIT_HINDI(
        rank = 6,
        id = "mlkit_hi",
        displayName = "ML Kit Normal Hindi (Default)",
        shortName = "ML Kit",
        qualityLabel = "Achhi (Formal)",
        speedLabel = "Sabse fast",
        languageLabel = "Formal/shuddh Hindi",
        description = "No big download, instant offline formal/shuddh Hindi translation.",
        approxSizeLabel = "~30 MB pack",
        requiresDownload = false,
        estimateRealTimeFactor = 0.04f
    );

    val isQwen: Boolean
        get() = optionalModelId != null

    val isQwen3: Boolean
        get() = optionalModelId?.isQwen3 == true

    companion object {
        fun fromId(id: String?): TranslationModeId =
            entries.firstOrNull { it.id == id } ?: MLKIT_HINDI
    }
}

object DubTimeEstimator {
    /**
     * Returns an honest rough duration range string (e.g. "~1–2 min estimate")
     * based on video duration and chosen ASR + translation models.
     */
    fun estimateLabel(
        durationMs: Long,
        asrEngine: AsrEngineId,
        translationMode: TranslationModeId
    ): String {
        if (durationMs <= 0L) return ""
        val sec = durationMs / 1000.0
        // Rough base cost includes audio extract + TTS synthesis (~0.35x) + mux (~0.08x)
        val factor = 0.43 + asrEngine.estimateRealTimeFactor + translationMode.estimateRealTimeFactor
        val estSec = (sec * factor).coerceAtLeast(10.0)
        val lowSec = (estSec * 0.75).roundToInt().coerceAtLeast(5)
        val highSec = (estSec * 1.35).roundToInt().coerceAtLeast(lowSec + 5)
        return if (highSec < 90) {
            "Est. ~${lowSec}–${highSec}s (approx)"
        } else {
            val lowMin = (lowSec / 60.0).roundToInt().coerceAtLeast(1)
            val highMin = (highSec / 60.0).roundToInt().coerceAtLeast(lowMin + 1)
            "Est. ~${lowMin}–${highMin} min (approx)"
        }
    }
}

enum class TtsModelId(
    val id: String,
    val displayName: String,
    val shortName: String,
    val badge: String,
    val description: String,
    val approxSizeLabel: String
) {
    PIPER(
        id = "piper",
        displayName = "Piper Hindi (Rohan)",
        shortName = "Piper",
        badge = "Fastest • Light",
        description = "Single-speaker Hindi male voice (22 kHz). Fastest synthesis and smallest download.",
        approxSizeLabel = "64 MB"
    ),
    KOKORO(
        id = "kokoro",
        displayName = "Kokoro-82M Hindi",
        shortName = "Kokoro",
        badge = "Most Natural",
        description = "4 Hindi voices (2 male, 2 female, 24 kHz). Very natural tone, heavier on CPU/RAM.",
        approxSizeLabel = "334 MB"
    ),
    SUPERTONIC(
        id = "supertonic",
        displayName = "Supertonic 3 Hindi (INT8)",
        shortName = "Supertonic 3",
        badge = "Balanced • 44 kHz",
        description = "10 expressive voices (5 male, 5 female, 44.1 kHz). Good speed & crisp Hindi reading.",
        approxSizeLabel = "123 MB"
    );

    companion object {
        fun fromId(id: String?): TtsModelId =
            entries.firstOrNull { it.id == id } ?: PIPER
    }
}

enum class OutputMode(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String
) {
    VIDEO_ATTACHED(
        id = "video",
        displayName = "Dubbed Video (MP4)",
        shortName = "Video MP4",
        description = "Copies original video untouched (no re-encode) and attaches Hindi dub audio."
    ),
    AUDIO_ONLY(
        id = "audio",
        displayName = "Dubbed Audio Only",
        shortName = "Audio only",
        description = "Fast route: outputs a full-length synced Hindi audio track with silence gaps."
    );

    companion object {
        fun fromId(id: String?): OutputMode =
            entries.firstOrNull { it.id == id } ?: VIDEO_ATTACHED
    }
}

enum class AudioOutputFormat(
    val id: String,
    val displayName: String,
    val extension: String,
    val mimeType: String
) {
    M4A_AAC(
        id = "m4a",
        displayName = "M4A (AAC • small, editor-friendly)",
        extension = "m4a",
        mimeType = "audio/mp4"
    ),
    WAV(
        id = "wav",
        displayName = "WAV (Uncompressed 16-bit PCM)",
        extension = "wav",
        mimeType = "audio/wav"
    );

    companion object {
        fun fromId(id: String?): AudioOutputFormat =
            entries.firstOrNull { it.id == id } ?: M4A_AAC
    }
}

data class SpeakerOption(
    val sid: Int,
    val label: String,
    val isMale: Boolean
)

object TtsSpeakers {
    val piperSpeakers = listOf(
        SpeakerOption(sid = 0, label = "Rohan (Male, HI-IN)", isMale = true)
    )

    // Verified from kokoro-multi-lang-v1_0/model.onnx metadata
    val kokoroHindiSpeakers = listOf(
        SpeakerOption(sid = 33, label = "hm_omega (Male 1 • Default)", isMale = true),
        SpeakerOption(sid = 34, label = "hm_psi (Male 2)", isMale = true),
        SpeakerOption(sid = 31, label = "hf_alpha (Female 1)", isMale = false),
        SpeakerOption(sid = 32, label = "hf_beta (Female 2)", isMale = false)
    )

    // Verified via pitch probe on sherpa-onnx-supertonic-3-tts-int8 voice.bin
    val supertonicSpeakers = listOf(
        SpeakerOption(sid = 5, label = "M1 (Male 1 • Default)", isMale = true),
        SpeakerOption(sid = 6, label = "M2 (Male 2 • Deep)", isMale = true),
        SpeakerOption(sid = 7, label = "M3 (Male 3)", isMale = true),
        SpeakerOption(sid = 8, label = "M4 (Male 4)", isMale = true),
        SpeakerOption(sid = 9, label = "M5 (Male 5 • Deepest)", isMale = true),
        SpeakerOption(sid = 0, label = "F1 (Female 1)", isMale = false),
        SpeakerOption(sid = 1, label = "F2 (Female 2)", isMale = false),
        SpeakerOption(sid = 2, label = "F3 (Female 3)", isMale = false),
        SpeakerOption(sid = 3, label = "F4 (Female 4)", isMale = false),
        SpeakerOption(sid = 4, label = "F5 (Female 5)", isMale = false)
    )

    fun speakersFor(model: TtsModelId): List<SpeakerOption> = when (model) {
        TtsModelId.PIPER -> piperSpeakers
        TtsModelId.KOKORO -> kokoroHindiSpeakers
        TtsModelId.SUPERTONIC -> supertonicSpeakers
    }
}

data class AppSettings(
    val asrEngine: AsrEngineId = AsrEngineId.TINYASR,
    val translationMode: TranslationModeId = TranslationModeId.MLKIT_HINDI,
    val selectedTtsModel: TtsModelId = TtsModelId.PIPER,
    val kokoroSpeakerId: Int = 33, // hm_omega (Hindi Male)
    val supertonicSpeakerId: Int = 5, // M1 (Male)
    val outputMode: OutputMode = OutputMode.VIDEO_ATTACHED,
    val audioFormat: AudioOutputFormat = AudioOutputFormat.M4A_AAC,
    val saveFolderUri: String? = null,
    val saveFolderLabel: String? = null
) {
    fun modeSummaryShort(): String = "${asrEngine.shortName} + ${translationMode.shortName}"

    fun activeSpeakerId(): Int = when (selectedTtsModel) {
        TtsModelId.PIPER -> 0
        TtsModelId.KOKORO -> kokoroSpeakerId
        TtsModelId.SUPERTONIC -> supertonicSpeakerId
    }

    fun activeSpeakerLabel(): String {
        val sid = activeSpeakerId()
        return TtsSpeakers.speakersFor(selectedTtsModel)
            .firstOrNull { it.sid == sid }?.label
            ?: "Speaker #$sid"
    }

    fun effectiveSaveFolderDisplay(): String {
        if (!saveFolderLabel.isNullOrBlank()) return saveFolderLabel
        return if (outputMode == OutputMode.AUDIO_ONLY) "Music/HindiDub" else "Movies/HindiDub"
    }

    fun outputSummaryShort(): String = when (outputMode) {
        OutputMode.VIDEO_ATTACHED -> "MP4 Video"
        OutputMode.AUDIO_ONLY -> if (audioFormat == AudioOutputFormat.WAV) "WAV Audio" else "M4A Audio"
    }
}
