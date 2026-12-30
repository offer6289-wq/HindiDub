package com.hindidub.app.translate

import android.util.Log
import com.hindidub.app.model.MtModelBundleId
import com.hindidub.app.model.MtModelManager
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors

object MtOnnxNative {
    init {
        // Ensure sherpa-onnx's bundled libonnxruntime.so is loaded first so dlopen resolves it cleanly.
        try {
            System.loadLibrary("onnxruntime")
        } catch (t: Throwable) {
            Log.w("MtOnnxNative", "Preload libonnxruntime notice: ${t.message}")
        }
        System.loadLibrary("mt_onnx_jni")
    }

    external fun nativeLoadModel(modelDir: String, archId: Int, nThreads: Int): Long
    external fun nativeTranslateUtf8(
        handle: Long,
        textUtf8: ByteArray,
        srcLang: String,
        tgtLang: String,
        maxNewTokens: Int
    ): ByteArray?
    external fun nativeRequestCancel(handle: Long, cancel: Boolean)
    external fun nativeFreeModel(handle: Long)
}

/**
 * Unified on-device dedicated machine translation engine powered by ONNX Runtime
 * (reusing libonnxruntime.so bundled in sherpa-onnx v2.0.4 — zero extra APK bloat).
 *
 * Translates strictly one segment at a time with live per-line callbacks and
 * immediately frees model RAM when finished.
 */
class MtOnnxTranslator(
    private val mtModelManager: MtModelManager
) {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MtOnnx-Worker").apply { priority = Thread.NORM_PRIORITY }
    }.asCoroutineDispatcher()

    @Volatile
    private var loadedHandle: Long = 0L

    @Volatile
    private var loadedBundle: MtModelBundleId? = null

    private val numThreads: Int by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            cores >= 8 -> 4
            cores >= 6 -> 3
            else -> 2
        }
    }

    suspend fun translateSegments(
        segments: List<TranscriptSegment>,
        bundle: MtModelBundleId,
        source: SourceLanguage,
        onSegmentStart: (idx1: Int, total: Int, segment: TranscriptSegment) -> Unit,
        onSegmentDone: (idx1: Int, total: Int, segment: TranscriptSegment) -> Unit
    ): List<TranscriptSegment> = withContext(worker) {
        if (segments.isEmpty()) return@withContext emptyList()
        if (source == SourceLanguage.HINDI) {
            return@withContext segments.mapIndexed { idx, seg ->
                val done = seg.copy(translatedText = seg.text.trim())
                onSegmentDone(idx + 1, segments.size, done)
                done
            }
        }
        if (bundle.archId == 0 && !source.supportedByIndicTransEnIndic) {
            throw IOException(
                "${bundle.displayName} translates English → Hindi only. For ${source.displayName}, select NLLB-200 dist 600M, MADLAD-400 3B, ML Kit, or Online Hinglish."
            )
        }
        if (!mtModelManager.isDownloaded(bundle)) {
            throw IOException("${bundle.displayName} (${bundle.sizeLabel}) is not downloaded yet. Download it in Settings first.")
        }

        val dir = mtModelManager.bundleDir(bundle)
        val handle = ensureLoaded(bundle, dir.absolutePath)
        val srcTag = when (bundle.archId) {
            0 -> "eng_Latn"
            1 -> source.nllbCode
            else -> source.code
        }
        val tgtTag = when (bundle.archId) {
            0, 1 -> "hin_Deva"
            else -> "hi"
        }

        val out = ArrayList<TranscriptSegment>(segments.size)
        try {
            for ((i, seg) in segments.withIndex()) {
                currentCoroutineContext().ensureActive()
                onSegmentStart(i + 1, segments.size, seg)
                val cleanText = seg.text.trim()
                val hindi = if (cleanText.isEmpty()) {
                    ""
                } else {
                    val maxTokens = (cleanText.length * 2 + 24).coerceIn(48, 160)
                    val resBytes = MtOnnxNative.nativeTranslateUtf8(
                        handle = handle,
                        textUtf8 = cleanText.toByteArray(Charsets.UTF_8),
                        srcLang = srcTag,
                        tgtLang = tgtTag,
                        maxNewTokens = maxTokens
                    )
                    val res = resBytes?.decodeToString()?.trim().orEmpty()
                    if (res == "__CANCELLED__") {
                        throw CancellationException("Translation cancelled")
                    }
                    if (res.startsWith("__ERROR__:")) {
                        throw IOException("${bundle.displayName} failed: ${res.removePrefix("__ERROR__:")}")
                    }
                    res.ifBlank { cleanText }
                }
                val updated = seg.copy(translatedText = hindi)
                out.add(updated)
                onSegmentDone(i + 1, segments.size, updated)
            }
            out
        } catch (e: CancellationException) {
            MtOnnxNative.nativeRequestCancel(handle, true)
            throw e
        } finally {
            releaseModel()
        }
    }

    suspend fun translateSingle(
        text: String,
        bundle: MtModelBundleId,
        source: SourceLanguage
    ): String = withContext(worker) {
        val clean = text.trim()
        if (clean.isEmpty() || source == SourceLanguage.HINDI) return@withContext clean
        val dir = mtModelManager.bundleDir(bundle)
        val handle = ensureLoaded(bundle, dir.absolutePath)
        val srcTag = if (bundle.archId == 0) "eng_Latn" else if (bundle.archId == 1) source.nllbCode else source.code
        val tgtTag = if (bundle.archId == 2) "hi" else "hin_Deva"
        val res = MtOnnxNative.nativeTranslateUtf8(
            handle = handle,
            textUtf8 = clean.toByteArray(Charsets.UTF_8),
            srcLang = srcTag,
            tgtLang = tgtTag,
            maxNewTokens = (clean.length * 2 + 24).coerceIn(48, 160)
        )?.decodeToString()?.trim().orEmpty()
        if (res.isBlank() || res.startsWith("__ERROR__") || res == "__CANCELLED__") {
            throw IOException("Offline translation failed for segment.")
        }
        res
    }

    fun requestCancel() {
        val h = loadedHandle
        if (h != 0L) MtOnnxNative.nativeRequestCancel(h, true)
    }

    private fun ensureLoaded(bundle: MtModelBundleId, modelDir: String): Long {
        if (loadedHandle != 0L && loadedBundle == bundle) return loadedHandle
        releaseModel()
        Log.i(TAG, "Loading ${bundle.displayName} from $modelDir ($numThreads threads)")
        val h = MtOnnxNative.nativeLoadModel(modelDir, bundle.archId, numThreads)
        if (h == 0L) {
            throw IOException("Could not load ${bundle.displayName}. Free some RAM or re-download it in Settings.")
        }
        loadedHandle = h
        loadedBundle = bundle
        return h
    }

    fun releaseModel() {
        val h = loadedHandle
        if (h != 0L) {
            loadedHandle = 0L
            loadedBundle = null
            MtOnnxNative.nativeFreeModel(h)
        }
    }

    fun close() {
        requestCancel()
        releaseModel()
        worker.close()
    }

    companion object {
        private const val TAG = "MtOnnxTranslator"
    }
}
