package com.hindidub.app.translate

import android.util.Log
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

object LlamaNative {
    init {
        System.loadLibrary("llama_jni")
    }

    external fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int, nBatch: Int): Long
    external fun nativeRequestCancel(handle: Long, cancel: Boolean)
    external fun nativeFreeModel(handle: Long)
    external fun nativeGenerateUtf8(
        handle: Long,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        noThinkPrefill: Boolean
    ): ByteArray?
}

data class HinglishTranslationStats(
    val segments: List<TranscriptSegment>,
    val mlKitFallbackCount: Int,
    val singleRetryCount: Int
)

/**
 * Pure Kotlin prompt builder, line-count validator, and Devanagari Hinglish sanitizer
 * (fully unit-testable on the JVM).
 */
object HinglishBatchProtocol {
    const val DEFAULT_BATCH_SIZE = 5

    private val THINK_BLOCK_REGEX = Regex("""<think>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    val SYSTEM_PROMPT: String = """
        You are a Hindi video dubbing translator.
        Translate each English line into natural, everyday spoken Hinglish the way people in India actually talk — NOT formal/shuddh Hindi.
        Strict rules:
        1. Write EVERYTHING in Devanagari script ONLY (zero English/Roman letters A-Z).
        2. Keep common English words that Indians say daily, transliterated into Devanagari (for example: लेवल, गेम, बॉस, डिफिकल्ट, वीडियो, चैनल, डाउनलोड, कंप्यूटर, मोबाइल, बटन, सेटिंग, अपडेट, सिस्टम, फाइल).
        3. Keep names, numbers, and technical terms accurate.
        4. Keep each line roughly similar in spoken length to the English original so it fits its video timing.
        5. Return ONLY the translated lines with the exact same numbering (1., 2., ...). No notes, no explanations, no quotes.

        Examples:
        1. This level is very difficult, we have to defeat the boss first.
        →
        1. ये लेवल बहुत डिफिकल्ट है, हमें पहले बॉस को डिफीट करना होगा।

        1. First download the app and open the settings menu on your phone.
        →
        1. पहले ऐप को डाउनलोड करो और अपने फोन में सेटिंग्स मेनू खोलो।

        1. Don't forget to subscribe to this channel for more awesome videos.
        →
        1. ऐसे और शानदार वीडियो के लिए इस चैनल को सब्सक्राइब करना मत भूलना।
    """.trimIndent()

    fun stripThinkingBlocks(raw: String): String =
        raw.replace(THINK_BLOCK_REGEX, "").replace("<think>", "").replace("</think>", "").trim()

    fun buildBatchPrompt(lines: List<String>): String = buildString {
        append("Translate these ").append(lines.size)
            .append(" lines into everyday spoken Hinglish in Devanagari script ONLY. Output EXACTLY ")
            .append(lines.size).append(" numbered lines:\n")
        lines.forEachIndexed { idx, line ->
            append(idx + 1).append(". ").append(line.trim()).append('\n')
        }
    }

    fun buildSinglePrompt(line: String): String =
        "Translate this single line into everyday spoken Hinglish in Devanagari script ONLY (no Roman letters, no notes, no quotes):\n${line.trim()}"

    /**
     * Parses a numbered multi-line LLM response and verifies exact segment count & order.
     * Returns null if count doesn't match or any line is empty / contains excessive Roman text.
     */
    fun parseAndValidateBatch(rawOutput: String, expectedCount: Int): List<String>? {
        val cleaned = stripThinkingBlocks(rawOutput)
        if (expectedCount <= 0 || cleaned.isBlank()) return null

        val nonEmptyLines = cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("```") && it != "→" && it != "->" }
            .toList()

        // Strictly reject extra or duplicate numbered lines so segments are never dropped or merged
        val numbered = HashMap<Int, String>()
        val numRegex = Regex("""^(\d{1,3})\s*[.):\-]\s*(.+)$""")
        for (line in nonEmptyLines) {
            val m = numRegex.matchEntire(line)
            if (m != null) {
                val n = m.groupValues[1].toIntOrNull() ?: return null
                if (n !in 1..expectedCount || numbered.containsKey(n)) {
                    return null
                }
                numbered[n] = sanitizeSpokenLine(m.groupValues[2])
            }
        }

        val candidates: List<String> = when {
            numbered.size == expectedCount && nonEmptyLines.size == expectedCount ->
                (1..expectedCount).map { numbered[it] ?: return null }
            numbered.isEmpty() && nonEmptyLines.size == expectedCount ->
                nonEmptyLines.map { sanitizeSpokenLine(it) }
            else -> return null
        }

        if (candidates.any { it.isBlank() || containsTooManyRomanLetters(it) || !containsDevanagari(it) }) {
            return null
        }
        return candidates
    }

    fun parseSingleLine(rawOutput: String): String? {
        val candidate = stripThinkingBlocks(rawOutput).lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("```") && it != "→" }
            ?.let(::sanitizeSpokenLine)
            ?: return null
        if (candidate.isBlank() || containsTooManyRomanLetters(candidate) || !containsDevanagari(candidate)) {
            return null
        }
        return candidate
    }

    fun sanitizeSpokenLine(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""^\d{1,3}\s*[.):\-]\s*"""), "")
        s = s.replace(Regex("""^[→\->•*\s]+"""), "")
        s = s.trim('"', '\'', '“', '”', '‘', '’', '`')
        s = s.replace(Regex("""\s+"""), " ").trim()
        return s
    }

    fun containsDevanagari(s: String): Boolean = s.any { it in '\u0900'..'\u097F' }

    fun containsTooManyRomanLetters(s: String): Boolean {
        val roman = s.count { it in 'a'..'z' || it in 'A'..'Z' }
        return roman > 0 // Strict rule: Devanagari script only so Hindi TTS pronounces cleanly
    }
}

/**
 * Offline Qwen2.5 / Qwen3 Hinglish translator backed by llama.cpp (v1.2.0).
 * - Reuses the system-prompt KV cache across batches (see llama_jni.cpp).
 * - Enforces non-thinking mode for Qwen3 models (`<think>\n\n</think>\n\n` prefill + regex strip).
 * - Applies repetition penalty (1.12) to prevent Devanagari token loops.
 * - Tuned batch sizes per model size; retry once → per-segment LLM → ML Kit fallback (logged & counted).
 * - Always unloads LLM RAM before TTS starts.
 */
class QwenHinglishTranslator(
    private val optionalModelManager: OptionalEngineModelManager,
    private val fallbackTranslator: HindiTranslator
) {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "QwenLlama-Worker").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()

    @Volatile
    private var loadedHandle: Long = 0L

    @Volatile
    private var loadedModelId: OptionalEngineModelId? = null

    private val numThreads: Int by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            cores >= 8 -> 4
            cores >= 6 -> 3
            cores >= 4 -> 2
            else -> 1
        }
    }

    suspend fun translateSegments(
        segments: List<TranscriptSegment>,
        translationMode: com.hindidub.app.settings.TranslationModeId,
        source: SourceLanguage,
        onProgress: (done: Int, total: Int, latestHinglish: String) -> Unit
    ): HinglishTranslationStats = withContext(worker) {
        if (segments.isEmpty()) return@withContext HinglishTranslationStats(emptyList(), 0, 0)
        if (source == SourceLanguage.HINDI) {
            val passthrough = segments.map { it.copy(translatedText = it.text) }
            onProgress(segments.size, segments.size, passthrough.last().translatedText.orEmpty())
            return@withContext HinglishTranslationStats(passthrough, 0, 0)
        }

        val modelId = translationMode.optionalModelId
            ?: throw IOException("${translationMode.displayName} is not a Qwen model.")
        val modelFile = optionalModelManager.modelFile(modelId)
        if (!optionalModelManager.isDownloaded(modelId)) {
            throw IOException("${translationMode.displayName} (${modelId.sizeLabel}) is not downloaded yet. Download it in Settings first.")
        }

        val handle = ensureLoaded(modelId, modelFile.absolutePath)
        val result = ArrayList<TranscriptSegment>(segments.size)
        var mlKitFallbacks = 0
        var singleRetries = 0
        var doneCount = 0

        try {
            val batches = segments.chunked(modelId.batchSize.coerceIn(3, 10))
            for (batch in batches) {
                coroutineContext.ensureActive()
                val sourceLines = batch.map { it.text.trim() }
                val prompt = HinglishBatchProtocol.buildBatchPrompt(sourceLines)
                val maxToks = (sourceLines.sumOf { it.length } * 2 + 48).coerceIn(192, 640)

                // Attempt 1: batch translation (KV-cached system prompt)
                var translatedLines = runGenerate(handle, prompt, maxToks, modelId.isQwen3)
                    ?.let { HinglishBatchProtocol.parseAndValidateBatch(it, batch.size) }

                // Attempt 2: retry batch once on validation failure
                if (translatedLines == null) {
                    coroutineContext.ensureActive()
                    Log.w(TAG, "${modelId.displayName} batch of ${batch.size} failed validation; retrying once...")
                    translatedLines = runGenerate(handle, prompt, maxToks, modelId.isQwen3)
                        ?.let { HinglishBatchProtocol.parseAndValidateBatch(it, batch.size) }
                }

                if (translatedLines != null) {
                    for (i in batch.indices) {
                        val seg = batch[i]
                        val hi = translatedLines[i]
                        result.add(seg.copy(translatedText = hi))
                        doneCount++
                        onProgress(doneCount, segments.size, hi)
                    }
                } else {
                    Log.w(TAG, "Batch retry failed; falling back to per-segment ${modelId.displayName} translation")
                    for (seg in batch) {
                        coroutineContext.ensureActive()
                        singleRetries++
                        val singlePrompt = HinglishBatchProtocol.buildSinglePrompt(seg.text)
                        val singleOut = runGenerate(handle, singlePrompt, 160, modelId.isQwen3)
                            ?.let { HinglishBatchProtocol.parseSingleLine(it) }
                        val finalLine = if (singleOut != null) {
                            singleOut
                        } else {
                            mlKitFallbacks++
                            Log.w(TAG, "Segment ${seg.index} fell back to ML Kit Hindi")
                            fallbackTranslator.translateSingle(seg.text, source)
                        }
                        result.add(seg.copy(translatedText = finalLine))
                        doneCount++
                        onProgress(doneCount, segments.size, finalLine)
                    }
                }
            }

            Log.i(
                TAG,
                "${modelId.displayName} finished: ${result.size} segments (singleRetries=$singleRetries, mlKitFallbacks=$mlKitFallbacks)"
            )
            return@withContext HinglishTranslationStats(result, mlKitFallbacks, singleRetries)
        } catch (e: CancellationException) {
            LlamaNative.nativeRequestCancel(handle, true)
            throw e
        } finally {
            releaseModel()
        }
    }

    private fun runGenerate(
        handle: Long,
        userPrompt: String,
        maxTokens: Int,
        isQwen3: Boolean
    ): String? {
        return try {
            val bytes = LlamaNative.nativeGenerateUtf8(
                handle = handle,
                systemPrompt = HinglishBatchProtocol.SYSTEM_PROMPT,
                userPrompt = userPrompt,
                maxTokens = maxTokens,
                temperature = TEMPERATURE,
                topP = TOP_P,
                topK = TOP_K,
                repeatPenalty = REPEAT_PENALTY,
                noThinkPrefill = isQwen3
            ) ?: return null
            bytes.decodeToString().trim().takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "llama generate failed: ${e.message}")
            null
        }
    }

    fun requestCancel() {
        val h = loadedHandle
        if (h != 0L) LlamaNative.nativeRequestCancel(h, true)
    }

    private fun ensureLoaded(modelId: OptionalEngineModelId, modelPath: String): Long {
        if (loadedHandle != 0L && loadedModelId == modelId) return loadedHandle
        releaseModel()
        val h = LlamaNative.nativeLoadModel(
            modelPath = modelPath,
            nCtx = modelId.nCtx,
            nThreads = numThreads,
            nBatch = modelId.nBatch
        )
        if (h == 0L) {
            throw IOException("Could not load ${modelId.displayName}. Free some RAM or re-download it in Settings.")
        }
        loadedHandle = h
        loadedModelId = modelId
        return h
    }

    fun releaseModel() {
        val h = loadedHandle
        if (h != 0L) {
            loadedHandle = 0L
            loadedModelId = null
            LlamaNative.nativeFreeModel(h)
        }
    }

    fun close() {
        requestCancel()
        releaseModel()
        worker.close()
    }

    companion object {
        private const val TAG = "QwenHinglishTranslator"
        private const val TEMPERATURE = 0.25f
        private const val TOP_P = 0.85f
        private const val TOP_K = 20
        private const val REPEAT_PENALTY = 1.12f
    }
}
