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
 * Unified neural Hindi TTS engine powered by sherpa-onnx v2.0.4.
 * Supports Piper Hindi, Kokoro-82M Hindi, and Supertonic 3 Hindi (INT8).
 *
 * - Reuses a single loaded [OfflineTts] instance across all segments in a dubbing job.
 * - Uses `piper-phonemize` with explicit `"hi"` language code for Piper & Kokoro (important:
 *   Kokoro's `tts.lang()` returns `"en-us"`, so we MUST pass `"hi"` explicitly!).
 * - Passes Devanagari directly to Supertonic with `extra = mapOf("lang" to "hi")`.
 */
class SherpaHindiTtsEngine(
    private val context: Context,
    private val modelManager: TtsModelManager
) {
    private val mutex = Mutex()
    private var loadedModelId: TtsModelId? = null
    private var loadedTts: OfflineTts? = null
    private var phonemizerInitialized = false

    private val numThreads: Int by lazy {
        // Sensible default for Snapdragon 8+ Gen 1 (8 cores: 1 prime + 3 big + 4 little) and mid/high arm64 devices
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            cores >= 8 -> 4
            cores >= 6 -> 3
            cores >= 4 -> 2
            else -> 1
        }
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

        val safeSpeed = speed.coerceIn(0.80f, 1.30f)

        mutex.withLock {
            val tts = ensureLoadedLocked(modelId)
            val audio = when (modelId) {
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
                    val genCfg = GenerationConfig(
                        sid = speakerId.coerceIn(0, 9),
                        speed = safeSpeed,
                        numSteps = 5,
                        extra = mapOf("lang" to "hi")
                    )
                    tts.generateWithConfig(text = normalized, config = genCfg)
                }
            }

            val samples = audio.samples
            if (samples.isEmpty() || audio.sampleRate <= 0) {
                return@withLock false
            }

            outputFile.parentFile?.mkdirs()
            WavFileCodec.writeMono16BitWav(outputFile, samples, audio.sampleRate)
            outputFile.exists() && outputFile.length() > 44L
        }
    }

    private fun ensureLoadedLocked(modelId: TtsModelId): OfflineTts {
        if (loadedModelId == modelId && loadedTts != null) {
            return loadedTts!!
        }

        releaseLocked()

        val dir = modelManager.modelDir(modelId)
        if (!modelManager.isDownloaded(modelId)) {
            throw IOException("${modelId.displayName} is not downloaded yet.")
        }

        if (modelId == TtsModelId.PIPER || modelId == TtsModelId.KOKORO) {
            ensurePhonemizerLocked()
        }

        val modelConfig = OfflineTtsModelConfig(
            numThreads = numThreads,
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

        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = "",
            ruleFars = "",
            maxNumSentences = 1,
            silenceScale = 0.15f
        )

        Log.i(TAG, "Loading ${modelId.displayName} with $numThreads CPU thread(s) from ${dir.name}")
        val tts = OfflineTts(assetManager = null, config = config)
        loadedModelId = modelId
        loadedTts = tts
        return tts
    }

    private fun ensurePhonemizerLocked() {
        if (phonemizerInitialized) return
        val rc = piperPhonemizeInitialize(context.applicationContext)
        Log.i(TAG, "piperPhonemizeInitialize(context) returned $rc")
        if (rc <= 0) {
            throw IOException("Could not initialize Hindi phonemizer (code $rc).")
        }
        phonemizerInitialized = true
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
    }
}
