package com.hindidub.app.asr

import com.hindidub.app.model.SourceLanguage

data class RemoteModelSpec(
    val localFileName: String,
    val displayName: String,
    val primaryUrl: String,
    val fallbackUrl: String,
    val expectedMinBytesUncompressed: Long,
    val magicPrefix: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteModelSpec) return false
        return localFileName == other.localFileName
    }

    override fun hashCode(): Int = localFileName.hashCode()
}

object ModelCatalog {
    private const val GITHUB_RAW_BASE = "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models"
    private const val HF_BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main"

    const val VAD_FILE_NAME = "silero_vad.onnx"

    fun vadSpec(): RemoteModelSpec = RemoteModelSpec(
        localFileName = VAD_FILE_NAME,
        displayName = "Voice Activity Detector (Silero VAD)",
        primaryUrl = "$GITHUB_RAW_BASE/silero_vad.onnx.gz",
        fallbackUrl = "$HF_BASE/silero_vad.onnx.gz",
        expectedMinBytesUncompressed = 500_000L
    )

    fun asrSpec(language: SourceLanguage): RemoteModelSpec {
        val fileName = language.modelFileName
        val label = when (fileName) {
            "en-es-it-pt.tzf" -> "TinyASR Speech Model (EN/ES/IT/PT)"
            "hi-mr-ur.tzf" -> "TinyASR Speech Model (HI/MR/UR)"
            "fr-de.tzf" -> "TinyASR Speech Model (FR/DE)"
            else -> "TinyASR Speech Model (${language.displayName})"
        }
        return RemoteModelSpec(
            localFileName = fileName,
            displayName = label,
            primaryUrl = "$GITHUB_RAW_BASE/$fileName.gz",
            fallbackUrl = "$HF_BASE/$fileName.gz",
            expectedMinBytesUncompressed = 20_000_000L,
            magicPrefix = byteArrayOf('T'.code.toByte(), 'Z'.code.toByte(), 'F'.code.toByte())
        )
    }

    fun requiredSpecs(language: SourceLanguage): List<RemoteModelSpec> = listOf(
        vadSpec(),
        asrSpec(language)
    )
}
