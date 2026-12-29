package com.hindidub.app.tts

import com.hindidub.app.settings.TtsModelId

data class TtsModelSpec(
    val id: TtsModelId,
    val archiveUrl: String,
    val archiveFileName: String,
    val expectedArchiveBytes: Long,
    val expectedSha256: String,
    val extractedDirName: String,
    val requiredFiles: List<String>,
    val sampleRate: Int,
    val licenseSummary: String
)

object TtsModelCatalog {

    val piper = TtsModelSpec(
        id = TtsModelId.PIPER,
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-rohan-medium.tar.bz2",
        archiveFileName = "vits-piper-hi_IN-rohan-medium.tar.bz2",
        expectedArchiveBytes = 67_221_139L,
        expectedSha256 = "f0bb7781724951e9c90c49f68abfe821cffcbc198a9ae0031366d045a6ad5488",
        extractedDirName = "vits-piper-hi_IN-rohan-medium",
        requiredFiles = listOf("hi_IN-rohan-medium.onnx", "tokens.txt"),
        sampleRate = 22_050,
        licenseSummary = "Trained on IIT Madras IndicTTS Hindi Mono Male dataset (attribution required)."
    )

    val kokoro = TtsModelSpec(
        id = TtsModelId.KOKORO,
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2",
        archiveFileName = "kokoro-multi-lang-v1_0.tar.bz2",
        expectedArchiveBytes = 349_894_751L,
        expectedSha256 = "554078e536e7f426be00f3bda601307dbc26b3baa3607af962abe61fe167c25c",
        extractedDirName = "kokoro-multi-lang-v1_0",
        requiredFiles = listOf("model.onnx", "voices.bin", "tokens.txt"),
        sampleRate = 24_000,
        licenseSummary = "Kokoro-82M weights: Apache License 2.0."
    )

    val supertonic = TtsModelSpec(
        id = TtsModelId.SUPERTONIC,
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        archiveFileName = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        expectedArchiveBytes = 128_774_318L,
        expectedSha256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427",
        extractedDirName = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11",
        requiredFiles = listOf(
            "duration_predictor.int8.onnx",
            "text_encoder.int8.onnx",
            "vector_estimator.int8.onnx",
            "vocoder.int8.onnx",
            "tts.json",
            "unicode_indexer.bin",
            "voice.bin"
        ),
        sampleRate = 44_100,
        licenseSummary = "Supertonic 3 weights: BigScience Open RAIL-M License (machine-generated speech disclosure required)."
    )

    val allSpecs: List<TtsModelSpec> = listOf(piper, kokoro, supertonic)

    fun specFor(id: TtsModelId): TtsModelSpec = when (id) {
        TtsModelId.PIPER -> piper
        TtsModelId.KOKORO -> kokoro
        TtsModelId.SUPERTONIC -> supertonic
    }
}
