package com.hindidub.app.tts

import android.content.Context
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.hindidub.app.dub.HindiTextNormalizer
import com.hindidub.app.dub.WavFileCodec
import com.hindidub.app.settings.TtsModelId
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Pure Kotlin helpers for TTS initialization, text formatting, and thread selection
 * (unit-tested on JVM without Android runtime).
 */
object TtsEngineHelpers {
    /**
     * Per `csukuangfj/piper-phonemize` `c-api.h`:
     *   - First call: returns sample rate (22050) on success.
     *   - Subsequent calls: returns `0` (already initialized — SUCCESS!).
     *   - Failure: returns `-1` (negative).
     */
    fun isPhonemizerInitSuccess(returnCode: Int): Boolean = returnCode >= 0

    /**
     * Normalizes normalized Hindi text specifically for Supertonic 3's frontend, which
     * expects ASCII sentence endings and appends `.` if it doesn't see one.
     */
    fun formatTextForSupertonic(normalizedHindi: String): String {
        val trimmed = normalizedHindi.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .replace("।", ".")
            .replace("॥", ".")
            .replace(Regex("""\.{2,}"""), ".")
            .replace(Regex("""\s+\."""), ".")
            .trim()
    }

    /**
     * Matches upstream `sherpa-onnx` defaults:
     * - Supertonic runs 4 separate ONNX sessions simultaneously, so 2 threads keeps
     *   memory & thread-pool overhead low and avoids contention on mobile CPUs.
     * - Kokoro benefits from up to 4 threads on 8-core arm64 phones.
     * - Piper is light and fast on 2 threads.
     */
    fun recommendedThreads(modelId: TtsModelId, availableCores: Int): Int = when (modelId) {
        TtsModelId.SUPERTONIC -> if (availableCores >= 4) 2 else 1
        TtsModelId.PIPER -> if (availableCores >= 4) 2 else 1
        TtsModelId.KOKORO -> when {
            availableCores >= 8 -> 4
            availableCores >= 6 -> 3
            availableCores >= 4 -> 2
            else -> 1
        }
    }

    /**
     * Formats TTS/pipeline exceptions into a clean single-line plain-language message
     * without hiding the real root cause behind a misleading internet-connection message.
     */
    fun formatFriendlyError(e: Throwable): String {
        val raw = e.message?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        val causeRaw = e.cause?.message?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        val detail = when {
            raw.isNotBlank() && !looksLikeStackTrace(raw) -> raw.take(220)
            causeRaw.isNotBlank() && !looksLikeStackTrace(causeRaw) -> causeRaw.take(220)
            else -> ""
        }
        return when {
            detail.isNotBlank() && (
                e is IOException ||
                    e is IllegalArgumentException ||
                    e is IllegalStateException ||
                    detail.contains("YouTube", ignoreCase = true) ||
                    detail.contains("Live streams", ignoreCase = true) ||
                    detail.contains("storage", ignoreCase = true) ||
                    detail.contains("no speech", ignoreCase = true) ||
                    detail.contains("codec", ignoreCase = true) ||
                    detail.contains("no audio", ignoreCase = true) ||
                    detail.contains("folder", ignoreCase = true) ||
                    detail.contains("Download", ignoreCase = true) ||
                    detail.contains("checksum", ignoreCase = true) ||
                    detail.contains("phonemizer", ignoreCase = true) ||
                    detail.contains("Piper", ignoreCase = true) ||
                    detail.contains("Kokoro", ignoreCase = true) ||
                    detail.contains("Supertonic", ignoreCase = true) ||
                    detail.contains("Whisper", ignoreCase = true) ||
                    detail.contains("IndicTrans", ignoreCase = true) ||
                    detail.contains("NLLB", ignoreCase = true) ||
                    detail.contains("MADLAD", ignoreCase = true) ||
                    detail.contains("auto-detect", ignoreCase = true) ||
                    detail.contains("Hinglish", ignoreCase = true) ||
                    detail.contains("RAM", ignoreCase = true) ||
                    detail.contains("English", ignoreCase = true) ||
                    detail.contains("OfflineTts", ignoreCase = true) ||
                    detail.contains("voice", ignoreCase = true) ||
                    detail.contains("model", ignoreCase = true) ||
                    detail.contains("ONNX", ignoreCase = true) ||
                    detail.contains("ORT", ignoreCase = true) ||
                    detail.contains("corrupt", ignoreCase = true) ||
                    detail.contains("missing", ignoreCase = true)
                ) -> detail
            detail.isNotBlank() -> "Dubbing failed (${e.javaClass.simpleName}: $detail)"
            else -> "Dubbing failed (${e.javaClass.simpleName}). Check your selected TTS model, video file, or internet connection and try again."
        }
    }

    private fun looksLikeStackTrace(s: String): Boolean =
        s.contains("\n\tat ") || s.contains("at com.hindidub.")
}

/**
 * Unified neural Hindi TTS engine powered by sherpa-onnx v2.0.4.
 * Supports Piper Hindi, Kokoro-82M Hindi, and Supertonic 3 Hindi (INT8).
 *
 * - Reuses a single loaded [OfflineTts] instance across all segments in a dubbing job.
 * - Initializes `piper-phonemize` **once per process** and treats both `22050` (first init)
 *   and `0` (already initialized) as success, throwing only on `< 0`.
 * - Uses `piper-phonemize` with explicit `"hi"` language code for Piper & Kokoro.
 * - Passes Devanagari directly to Supertonic with `extra = hashMapOf("lang" to "hi")`.
 */
class SherpaHindiTtsEngine(
    private val context: Context,
    private val modelManager: TtsModelManager
) {
    private val mutex = Mutex()
    private var loadedModelId: TtsModelId? = null
    private var loadedTts: OfflineTts? = null

    private val availableCores: Int by lazy {
        Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    }

    suspend fun synthesizeToWav(
        modelId: TtsModelId,
        speakerId: Int,
        rawHindiText: String,
        speed: Float,
        outputFile: File
    ): Boolean = withContext(Dispatchers.Default) {
        val normalized = HindiTextNormalizer.normalizeForTts(rawHindiText)
        if (normalized.isEmpty()) return@withContext false

        val safeSpeed = speed.coerceIn(0.85f, 1.48f)

        mutex.withLock {
            val tts = ensureLoadedLocked(modelId)
            val audio = try {
                when (modelId) {
                    TtsModelId.PIPER, TtsModelId.KOKORO -> {
                        val codepoints = phonemizeHindi(normalized)
                        if (codepoints.isEmpty()) {
                            Log.w(TAG, "Empty phoneme codepoints for text: $normalized")
                            return@withLock false
                        }
                        val genCfg = GenerationConfig(
                            sid = if (modelId == TtsModelId.PIPER) 0 else speakerId.coerceIn(31, 34),
                            speed = safeSpeed,
                            phonemeCodepoints = codepoints
                        )
                        // Text is already pre-phonemized; pass empty string per sherpa-onnx v2 contract
                        tts.generateWithConfig(text = "", config = genCfg)
                    }

                    TtsModelId.SUPERTONIC -> {
                        val supertonicText = TtsEngineHelpers.formatTextForSupertonic(normalized)
                        if (supertonicText.isEmpty()) return@withLock false
                        val genCfg = GenerationConfig(
                            sid = speakerId.coerceIn(0, 9),
                            speed = safeSpeed,
                            numSteps = 5,
                            extra = hashMapOf("lang" to "hi")
                        )
                        tts.generateWithConfig(text = supertonicText, config = genCfg)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "${modelId.displayName} synthesis error (sid=$speakerId, speed=$safeSpeed, len=${normalized.length})", e)
                throw IOException("${modelId.displayName} synthesis failed: ${e.message ?: e.javaClass.simpleName}", e)
            }

            // Guard against JNI returning null on native failure
            @Suppress("USELESS_ELVIS")
            val safeAudio = audio
                ?: throw IOException("${modelId.displayName} returned no audio for this sentence.")

            val samples = safeAudio.samples
            if (samples.isEmpty() || safeAudio.sampleRate <= 0) {
                Log.w(TAG, "${modelId.displayName} produced empty audio (sr=${safeAudio.sampleRate}, samples=${samples.size})")
                return@withLock false
            }

            outputFile.parentFile?.mkdirs()
            WavFileCodec.writeMono16BitWav(outputFile, samples, safeAudio.sampleRate)
            outputFile.exists() && outputFile.length() > 44L
        }
    }

    private fun ensureLoadedLocked(modelId: TtsModelId): OfflineTts {
        if (loadedModelId == modelId && loadedTts != null) {
            return loadedTts!!
        }

        releaseLocked()

        val spec = TtsModelCatalog.specFor(modelId)
        val dir = modelManager.modelDir(modelId)
        val missingFiles = spec.requiredFiles.filter { rel ->
            val f = File(dir, rel)
            !f.isFile || f.length() <= 0L
        }
        if (missingFiles.isNotEmpty()) {
            throw IOException(
                "${modelId.displayName} is incomplete or not downloaded (missing: ${missingFiles.joinToString()}). Delete & re-download it in Settings."
            )
        }

        if (modelId == TtsModelId.PIPER || modelId == TtsModelId.KOKORO) {
            ensurePhonemizerLocked()
        }

        val preferredThreads = TtsEngineHelpers.recommendedThreads(modelId, availableCores)
        val threadCandidates = if (preferredThreads > 1) listOf(preferredThreads, 1) else listOf(1)

        var lastError: Exception? = null
        for (threads in threadCandidates) {
            try {
                val config = buildConfig(modelId, dir, threads)
                Log.i(TAG, "Loading ${modelId.displayName} with $threads CPU thread(s) from ${dir.absolutePath}")
                val tts = OfflineTts(assetManager = null, config = config)
                Log.i(
                    TAG,
                    "Loaded ${modelId.displayName}: sampleRate=${tts.sampleRate()}, numSpeakers=${tts.numSpeakers()}, lang=${tts.lang()}"
                )
                loadedModelId = modelId
                loadedTts = tts
                return tts
            } catch (e: Exception) {
                lastError = e
                Log.e(TAG, "Failed loading ${modelId.displayName} with $threads thread(s)", e)
            }
        }

        val fileSummary = spec.requiredFiles.joinToString { rel ->
            val f = File(dir, rel)
            "$rel=${f.length()}B"
        }
        Log.e(TAG, "All load attempts failed for ${modelId.displayName}. Files: $fileSummary")
        throw IOException(
            "${modelId.displayName} failed to load: ${lastError?.message ?: "invalid model files"}. Try deleting and re-downloading it in Settings.",
            lastError
        )
    }

    private fun buildConfig(modelId: TtsModelId, dir: File, threads: Int): OfflineTtsConfig {
        val modelConfig = OfflineTtsModelConfig(
            numThreads = threads,
            debug = false,
            provider = "cpu"
        )

        when (modelId) {
            TtsModelId.PIPER -> {
                modelConfig.vits = OfflineTtsVitsModelConfig(
                    model = File(dir, "hi_IN-rohan-medium.onnx").absolutePath,
                    lexicon = "",
                    tokens = File(dir, "tokens.txt").absolutePath,
                    dataDir = "",
                    dictDir = "",
                    noiseScale = 0.667f,
                    noiseScaleW = 0.8f,
                    lengthScale = 1.0f
                )
            }

            TtsModelId.KOKORO -> {
                modelConfig.kokoro = OfflineTtsKokoroModelConfig(
                    model = File(dir, "model.onnx").absolutePath,
                    voices = File(dir, "voices.bin").absolutePath,
                    tokens = File(dir, "tokens.txt").absolutePath,
                    dataDir = "",
                    lexicon = "",
                    lang = "", // Ignored in sherpa-onnx v2; Hindi phonemes are passed via GenerationConfig
                    dictDir = "",
                    lengthScale = 1.0f
                )
            }

            TtsModelId.SUPERTONIC -> {
                modelConfig.supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = File(dir, "duration_predictor.int8.onnx").absolutePath,
                    textEncoder = File(dir, "text_encoder.int8.onnx").absolutePath,
                    vectorEstimator = File(dir, "vector_estimator.int8.onnx").absolutePath,
                    vocoder = File(dir, "vocoder.int8.onnx").absolutePath,
                    ttsJson = File(dir, "tts.json").absolutePath,
                    unicodeIndexer = File(dir, "unicode_indexer.bin").absolutePath,
                    voiceStyle = File(dir, "voice.bin").absolutePath
                )
            }
        }

        return OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = "",
            ruleFars = "",
            maxNumSentences = 1,
            silenceScale = 0.15f
        )
    }

    private fun ensurePhonemizerLocked() {
        synchronized(phonemizerLock) {
            if (phonemizerInitialized) return

            // Defensively remove any partial/corrupt previous espeak-ng-data extraction
            val appCtx = context.applicationContext
            val espeakDir = File(appCtx.filesDir, "espeak-ng-data")
            if (espeakDir.exists()) {
                val hasCore = File(espeakDir, "phontab").let { it.isFile && it.length() > 0L } &&
                    File(espeakDir, "hi_dict").let { it.isFile && it.length() > 0L }
                if (!hasCore) {
                    Log.w(TAG, "Removing incomplete espeak-ng-data directory before re-initializing")
                    espeakDir.deleteRecursively()
                }
            }

            val rc = piperPhonemizeInitialize(appCtx)
            Log.i(TAG, "piperPhonemizeInitialize(context) returned $rc")
            if (!TtsEngineHelpers.isPhonemizerInitSuccess(rc)) {
                throw IOException("Could not initialize Hindi phonemizer (code $rc). Try restarting the app.")
            }
            phonemizerInitialized = true
        }
    }

    private fun phonemizeHindi(text: String): Array<IntArray> {
        val result = piperPhonemizeText(text, "hi")
            ?: throw IOException("Hindi phonemizer failed for text segment.")
        try {
            val count = result.numSentences
            return Array(count) { i -> result.getPhonemes(i) }
        } finally {
            result.close()
        }
    }

    suspend fun release() = mutex.withLock {
        releaseLocked()
    }

    private fun releaseLocked() {
        try {
            loadedTts?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing OfflineTts: ${e.message}")
        }
        loadedTts = null
        loadedModelId = null
    }

    companion object {
        private const val TAG = "SherpaHindiTtsEngine"
        private val phonemizerLock = Any()

        @Volatile
        private var phonemizerInitialized = false
    }
}
