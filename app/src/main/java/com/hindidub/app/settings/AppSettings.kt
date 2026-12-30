package com.hindidub.app.settings

enum class AsrEngineId(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    val approxSizeLabel: String,
    val requiresDownload: Boolean,
    val englishOnly: Boolean
) {
    TINYASR(
        id = "tinyasr",
        displayName = "Fast (TinyASR)",
        shortName = "TinyASR",
        description = "Small & fast. Works for English, Hindi & other languages.",
        approxSizeLabel = "Included (~31 MB pack)",
        requiresDownload = false,
        englishOnly = false
    ),
    WHISPER_SMALL_EN(
        id = "whisper_small_en",
        displayName = "Quality English (Whisper small.en)",
        shortName = "Whisper",
        description = "Much sharper English transcription. English videos only; slower.",
        approxSizeLabel = "190 MB",
        requiresDownload = true,
        englishOnly = true
    );

    companion object {
        fun fromId(id: String?): AsrEngineId =
            entries.firstOrNull { it.id == id } ?: TINYASR
    }
}

enum class TranslationModeId(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    val approxSizeLabel: String,
    val requiresDownload: Boolean
) {
    MLKIT_HINDI(
        id = "mlkit_hi",
        displayName = "Normal Hindi (ML Kit)",
        shortName = "Normal Hindi",
        description = "Fast, offline, formal/shuddh Hindi translation.",
        approxSizeLabel = "Included (~30 MB pack)",
        requiresDownload = false
    ),
    QWEN_HINGLISH(
        id = "qwen_hinglish",
        displayName = "Hinglish (roz-marra wali Hindi)",
        shortName = "Hinglish",
        description = "Qwen2.5-1.5B everyday spoken Hindi in Devanagari (keeps common English words).",
        approxSizeLabel = "1.04 GB",
        requiresDownload = true
    );

    companion object {
        fun fromId(id: String?): TranslationModeId =
            entries.firstOrNull { it.id == id } ?: MLKIT_HINDI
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
