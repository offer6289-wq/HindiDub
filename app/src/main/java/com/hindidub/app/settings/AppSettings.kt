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
 * Dedicated Translation Catalog — ranked most powerful / exact (rank 1) -> lightest / fastest (rank 6).
 * Qwen LLMs are completely removed (they invented lines). Any legacy saved Qwen ID automatically
 * migrates to [INDICTRANS2_200M].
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
    val mtBundleId: com.hindidub.app.model.MtModelBundleId? = null,
    val isOnline: Boolean = false,
    val estimateRealTimeFactor: Float = 0.08f
) {
    INDICTRANS2_1B(
        rank = 1,
        id = "indictrans2_1b",
        displayName = "IndicTrans2 1B (ONNX int8)",
        shortName = "IndicTrans2 1B",
        qualityLabel = "Best Hindi",
        speedLabel = "Slow",
        languageLabel = "English → Hindi (MIT)",
        description = "Most exact Hindi translation (ai4bharat/indictrans2-en-indic-1B public ONNX mirror). Heavy on RAM.",
        approxSizeLabel = "1.08 GB",
        requiresDownload = true,
        mtBundleId = com.hindidub.app.model.MtModelBundleId.INDICTRANS2_1B,
        estimateRealTimeFactor = 0.45f
    ),
    INDICTRANS2_200M(
        rank = 2,
        id = "indictrans2_200m",
        displayName = "IndicTrans2 dist 200M (Default)",
        shortName = "IndicTrans2 200M",
        qualityLabel = "Bahut achhi",
        speedLabel = "Fast",
        languageLabel = "English → Hindi (MIT)",
        description = "Recommended default: exact Hindi translation, fast and light on phones.",
        approxSizeLabel = "276 MB",
        requiresDownload = true,
        isRecommended = true,
        recommendedBadgeText = "Recommended",
        mtBundleId = com.hindidub.app.model.MtModelBundleId.INDICTRANS2_200M,
        estimateRealTimeFactor = 0.14f
    ),
    NLLB_200_600M(
        rank = 3,
        id = "nllb_200_600m",
        displayName = "NLLB-200 dist 600M",
        shortName = "NLLB-200 600M",
        qualityLabel = "Achhi (200 langs)",
        speedLabel = "Medium",
        languageLabel = "200 langs → Hindi • CC BY-NC 4.0",
        description = "Use for Japanese, Chinese, Korean, Spanish, Russian, Arabic & Indian languages. Non-commercial use only.",
        approxSizeLabel = "858 MB",
        requiresDownload = true,
        mtBundleId = com.hindidub.app.model.MtModelBundleId.NLLB_200_600M,
        estimateRealTimeFactor = 0.55f
    ),
    MADLAD_400_3B(
        rank = 4,
        id = "madlad_400_3b",
        displayName = "MADLAD-400 3B (Quantized)",
        shortName = "MADLAD-400 3B",
        qualityLabel = "Best (400+ langs)",
        speedLabel = "Bahut slow",
        languageLabel = "400+ langs → Hindi (Apache-2.0)",
        description = "Optional heaviest all-language option (~3 GB download, slow on phones, high RAM).",
        approxSizeLabel = "3.06 GB",
        requiresDownload = true,
        mtBundleId = com.hindidub.app.model.MtModelBundleId.MADLAD_400_3B,
        estimateRealTimeFactor = 2.4f
    ),
    MLKIT_HINDI(
        rank = 5,
        id = "mlkit_hi",
        displayName = "ML Kit Translate",
        shortName = "ML Kit",
        qualityLabel = "Theek-thaak (Formal)",
        speedLabel = "Sabse fast",
        languageLabel = "Many langs → Hindi",
        description = "Lightest & fastest offline fallback (~30 MB pack). Formal Hindi.",
        approxSizeLabel = "~30 MB pack",
        requiresDownload = false,
        estimateRealTimeFactor = 0.04f
    ),
    ONLINE_HINGLISH(
        rank = 6,
        id = "online_hinglish",
        displayName = "Online API Translation (Free Key)",
        shortName = "Online API",
        qualityLabel = "Everyday Hindi",
        speedLabel = "Fast (Internet)",
        languageLabel = "Normal Hindi / Pure / Hinglish",
        description = "Groq or Gemini with your own free key (encrypted on phone). Supports style picker & custom orders; auto-falls back offline.",
        approxSizeLabel = "0 MB",
        requiresDownload = false,
        isOnline = true,
        estimateRealTimeFactor = 0.08f
    );

    val isOnnxMt: Boolean
        get() = mtBundleId != null

    val supportsNonEnglish: Boolean
        get() = this != INDICTRANS2_1B && this != INDICTRANS2_200M

    companion object {
        private val LEGACY_QWEN_IDS = setOf(
            "qwen3_4b", "qwen3_17b", "qwen_hinglish", "qwen25_15b_hinglish", "qwen3_06b", "qwen25_05b"
        )

        fun fromId(id: String?): TranslationModeId {
            if (id == null || id in LEGACY_QWEN_IDS) return INDICTRANS2_200M
            return entries.firstOrNull { it.id == id } ?: INDICTRANS2_200M
        }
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
    val translationMode: TranslationModeId = TranslationModeId.INDICTRANS2_200M,
    val onlineProvider: com.hindidub.app.translate.OnlineHinglishProvider = com.hindidub.app.translate.OnlineHinglishProvider.GROQ,
    val onlineStyle: com.hindidub.app.translate.OnlineTranslationStyle = com.hindidub.app.translate.OnlineTranslationStyle.EVERYDAY_HINDI,
    val defaultCustomStyleOrder: String = "",
    val styleOrderHistory: List<String> = emptyList(),
    val selectedTtsModel: TtsModelId = TtsModelId.PIPER,
    val kokoroSpeakerId: Int = 33, // hm_omega (Hindi Male)
    val supertonicSpeakerId: Int = 5, // M1 (Male)
    val outputMode: OutputMode = OutputMode.VIDEO_ATTACHED,
    val audioFormat: AudioOutputFormat = AudioOutputFormat.M4A_AAC,
    val saveFolderUri: String? = null,
    val saveFolderLabel: String? = null
) {
    fun modeSummaryShort(): String = if (translationMode.isOnline) {
        "${asrEngine.shortName} + ${onlineProvider.displayName} (${onlineStyle.shortName})"
    } else {
        "${asrEngine.shortName} + ${translationMode.shortName}"
    }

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
