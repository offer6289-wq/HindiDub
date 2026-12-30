package com.hindidub.app.translate

import android.util.Log
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.settings.TranslationModeId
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
    val retryCount: Int
)

/**
 * Zero-example Roman Hinglish prompt builder and single-segment validator.
 * NO few-shot examples anywhere so style examples can never leak into real output.
 */
object HinglishSingleLineProtocol {

    // EXACT verbatim system instruction (zero examples!)
    const val SYSTEM_PROMPT: String =
        "You are a translator for Hindi dubbing. Translate the user's English line into everyday spoken Hinglish, the way normal people talk in India, written in Roman letters. Keep common English words people naturally say. Not shuddh/formal Hindi. Translate ONLY the line given, exactly its meaning — do not add anything, do not remove anything, do not invent content. Keep names and numbers correct. Keep the line about the same spoken length as the original. Output ONLY the translated line in Roman Hinglish. No explanation, no quotes, no numbering, nothing extra."

    private val THINK_BLOCK_REGEX =
        Regex("""<think>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    private val LEAKED_META_MARKERS = listOf(
        "you are a translator",
        "system prompt",
        "as an ai",
        "here is the translation",
        "here's the translation",
        "ye level bahut difficult",
        "is level mein boss",
        "pehle app ko download karo"
    )

    fun stripThinkingBlocks(raw: String): String =
        raw.replace(THINK_BLOCK_REGEX, "")
            .replace("<think>", "", ignoreCase = true)
            .replace("</think>", "", ignoreCase = true)
            .trim()

    fun sanitizeSingleLine(raw: String): String {
        var s = stripThinkingBlocks(raw)
        // Take the first non-empty line only
        s = s.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("```") && it != "→" && it != "->" }
            .orEmpty()
        s = s.trim('"', '\'', '“', '”', '‘', '’', '`')
        s = s.replace(Regex("""^(?:translation|hinglish|output|hindi)\s*:\s*""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""^\d{1,3}\s*[.):\-]\s*"""), "")
        s = s.replace(Regex("""^[→\->•*\s]+"""), "")
        s = s.trim('"', '\'', '“', '”', '‘', '’', '`')
        s = s.replace(Regex("""\s+"""), " ").trim()
        return s
    }

    /**
     * Validates a single translated Roman Hinglish line against the original English input.
     * Rejects empty output, Devanagari output, verbatim English echo, meta/example leakage,
     * and runaway/truncated length.
     */
    fun validateRomanHinglish(originalEnglish: String, rawOutput: String): String? {
        val cleaned = sanitizeSingleLine(rawOutput)
        if (cleaned.isBlank()) return null

        // Roman Hinglish is required for display/storage (transliteration to Devanagari happens before TTS only)
        if (cleaned.any { it in '\u0900'..'\u097F' }) return null

        val lowerOut = cleaned.lowercase()
        if (LEAKED_META_MARKERS.any { lowerOut.contains(it) }) return null

        val normIn = normalizeWords(originalEnglish)
        val normOut = normalizeWords(cleaned)
        if (normOut.isEmpty()) return null

        // Must not echo the English original verbatim
        if (normIn == normOut) return null

        // Reject near-identical English echo (for sentences with >= 4 words)
        val inWords = normIn.split(' ').filter { it.isNotBlank() }
        val outWords = normOut.split(' ').filter { it.isNotBlank() }
        if (inWords.size >= 4) {
            val overlap = inWords.toSet().intersect(outWords.toSet()).size.toFloat() / inWords.toSet().size.toFloat()
            if (overlap >= 0.85f) return null
        }

        // Guard against runaway invention or severely cut output
        val maxChars = maxOf(140, originalEnglish.length * 4)
        val maxWords = maxOf(16, inWords.size * 3)
        if (cleaned.length > maxChars || outWords.size > maxWords) return null
        if (inWords.size >= 4 && outWords.size < 2) return null

        return cleaned
    }

    /**
     * Computes a generous token cap (at least 3x estimated input tokens) so no line is cut mid-sentence.
     */
    fun computeMaxOutputTokens(inputLine: String): Int {
        val estInputTokens = maxOf(12, (inputLine.length / 3) + 6)
        return (estInputTokens * 4).coerceIn(96, 384)
    }

    private fun normalizeWords(s: String): String =
        s.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
}

/**
 * Offline Qwen2.5 / Qwen3 Roman Hinglish translator backed by llama.cpp (v1.2.0).
 * - ZERO few-shot examples in prompt (prevents example leakage).
 * - Strictly ONE segment per call with KV cache cleared between every call.
 * - Uses model's proper GGUF chat template (`llama_chat_apply_template`).
 * - temp=0.2, top_p=0.9, repeat_penalty=1.1; retries once at temp=0.0 if invalid,
 *   then falls back to ML Kit for that segment only (logged & reported).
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
        translationMode: TranslationModeId,
        source: SourceLanguage,
        onSegmentStart: (indexOneBased: Int, total: Int, segment: TranscriptSegment) -> Unit,
        onSegmentDone: (indexOneBased: Int, total: Int, updatedSegment: TranscriptSegment) -> Unit
    ): HinglishTranslationStats = withContext(worker) {
        if (segments.isEmpty()) return@withContext HinglishTranslationStats(emptyList(), 0, 0)
        if (source == SourceLanguage.HINDI) {
            val passthrough = ArrayList<TranscriptSegment>(segments.size)
            for ((i, seg) in segments.withIndex()) {
                val updated = seg.copy(translatedText = seg.text)
                passthrough.add(updated)
                onSegmentDone(i + 1, segments.size, updated)
            }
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
        var retryCount = 0

        try {
            for ((i, seg) in segments.withIndex()) {
                coroutineContext.ensureActive()
                val idx1 = i + 1
                onSegmentStart(idx1, segments.size, seg)

                val inputLine = seg.text.trim()
                val maxToks = HinglishSingleLineProtocol.computeMaxOutputTokens(inputLine)

                // Attempt 1: temp = 0.2, top_p = 0.9, repeat_penalty = 1.1
                var validated = runGenerate(
                    handle = handle,
                    userPrompt = inputLine,
                    maxTokens = maxToks,
                    temperature = TEMPERATURE,
                    isQwen3 = modelId.isQwen3
                )?.let { HinglishSingleLineProtocol.validateRomanHinglish(inputLine, it) }

                // Attempt 2: retry once at temperature = 0.0 (greedy)
                if (validated == null) {
                    coroutineContext.ensureActive()
                    retryCount++
                    Log.w(TAG, "Segment ${seg.index} failed validation on temp=$TEMPERATURE; retrying at temp=0.0")
                    validated = runGenerate(
                        handle = handle,
                        userPrompt = inputLine,
                        maxTokens = maxToks,
                        temperature = 0.0f,
                        isQwen3 = modelId.isQwen3
                    )?.let { HinglishSingleLineProtocol.validateRomanHinglish(inputLine, it) }
                }

                val finalText = if (validated != null) {
                    validated
                } else {
                    mlKitFallbacks++
                    Log.w(TAG, "Segment ${seg.index} fell back to ML Kit after retry failed")
                    fallbackTranslator.translateSingle(inputLine, source)
                }

                val updated = seg.copy(translatedText = finalText)
                result.add(updated)
                onSegmentDone(idx1, segments.size, updated)
            }

            Log.i(
                TAG,
                "${modelId.displayName} finished: ${result.size} segments (retries=$retryCount, mlKitFallbacks=$mlKitFallbacks)"
            )
            return@withContext HinglishTranslationStats(result, mlKitFallbacks, retryCount)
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
        temperature: Float,
        isQwen3: Boolean
    ): String? {
        return try {
            val bytes = LlamaNative.nativeGenerateUtf8(
                handle = handle,
                systemPrompt = HinglishSingleLineProtocol.SYSTEM_PROMPT,
                userPrompt = userPrompt,
                maxTokens = maxTokens,
                temperature = temperature,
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
        private const val TEMPERATURE = 0.2f
        private const val TOP_P = 0.9f
        private const val TOP_K = 40
        private const val REPEAT_PENALTY = 1.1f
    }
}
