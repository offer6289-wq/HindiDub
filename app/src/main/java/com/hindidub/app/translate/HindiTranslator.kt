package com.hindidub.app.translate

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device Hindi translation using Google ML Kit Translate.
 * Free, zero API keys, fully offline after the language model downloads.
 */
class HindiTranslator {

    private var cachedSource: SourceLanguage? = null
    private var cachedTranslator: Translator? = null

    fun mapToMlKitLanguage(source: SourceLanguage): String = when (source) {
        SourceLanguage.AUTO, SourceLanguage.ENGLISH -> TranslateLanguage.ENGLISH
        SourceLanguage.HINDI -> TranslateLanguage.HINDI
        SourceLanguage.CHINESE -> TranslateLanguage.CHINESE
        SourceLanguage.JAPANESE -> TranslateLanguage.JAPANESE
        SourceLanguage.KOREAN -> TranslateLanguage.KOREAN
        SourceLanguage.SPANISH -> TranslateLanguage.SPANISH
        SourceLanguage.RUSSIAN -> TranslateLanguage.RUSSIAN
        SourceLanguage.ARABIC -> TranslateLanguage.ARABIC
        SourceLanguage.PORTUGUESE -> TranslateLanguage.PORTUGUESE
        SourceLanguage.ITALIAN -> TranslateLanguage.ITALIAN
        SourceLanguage.FRENCH -> TranslateLanguage.FRENCH
        SourceLanguage.GERMAN -> TranslateLanguage.GERMAN
        SourceLanguage.TAMIL -> TranslateLanguage.TAMIL
        SourceLanguage.BENGALI -> TranslateLanguage.BENGALI
        SourceLanguage.MARATHI -> TranslateLanguage.MARATHI
        SourceLanguage.TELUGU -> TranslateLanguage.TELUGU
        SourceLanguage.GUJARATI -> TranslateLanguage.GUJARATI
        SourceLanguage.KANNADA -> TranslateLanguage.KANNADA
        SourceLanguage.URDU -> TranslateLanguage.URDU
        SourceLanguage.MALAYALAM, SourceLanguage.PUNJABI -> throw IOException(
            "ML Kit does not support ${source.displayName}. Choose NLLB-200 dist 600M, MADLAD-400 3B, or Online Hinglish."
        )
    }

    suspend fun isModelReady(source: SourceLanguage): Boolean = withContext(Dispatchers.IO) {
        if (source == SourceLanguage.HINDI) return@withContext true
        try {
            val manager = RemoteModelManager.getInstance()
            val srcModel = TranslateRemoteModel.Builder(mapToMlKitLanguage(source)).build()
            val hiModel = TranslateRemoteModel.Builder(TranslateLanguage.HINDI).build()
            val srcReady = manager.isModelDownloaded(srcModel).awaitTask()
            val hiReady = manager.isModelDownloaded(hiModel).awaitTask()
            srcReady && hiReady
        } catch (e: Exception) {
            Log.w(TAG, "Failed checking ML Kit model state", e)
            false
        }
    }

    suspend fun ensureModelDownloaded(source: SourceLanguage) = withContext(Dispatchers.IO) {
        if (source == SourceLanguage.HINDI) return@withContext
        val translator = getOrCreateTranslator(source)
        val conditions = DownloadConditions.Builder().build()
        try {
            translator.downloadModelIfNeeded(conditions).awaitTask()
            Log.i(TAG, "ML Kit translation model ready: ${source.code} -> hi")
        } catch (e: Exception) {
            Log.e(TAG, "ML Kit translation model download failed", e)
            throw IOException(
                "Could not download the ${source.displayName} → Hindi translation model. Check your internet connection and retry.",
                e
            )
        }
    }

    /**
     * Translates segments one by one so each segment keeps its exact `startMs` and `endMs`.
     */
    suspend fun translateSegments(
        segments: List<TranscriptSegment>,
        source: SourceLanguage,
        onProgress: (done: Int, total: Int, latestHindi: String) -> Unit
    ): List<TranscriptSegment> = withContext(Dispatchers.IO) {
        if (segments.isEmpty()) return@withContext emptyList()
        if (source == SourceLanguage.HINDI) {
            val passthrough = segments.map { it.copy(translatedText = it.text) }
            onProgress(segments.size, segments.size, passthrough.last().translatedText.orEmpty())
            return@withContext passthrough
        }

        val translator = getOrCreateTranslator(source)
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()

        val result = ArrayList<TranscriptSegment>(segments.size)
        for ((idx, seg) in segments.withIndex()) {
            currentCoroutineContext().ensureActive()
            val cleanText = seg.text.trim()
            val hindi = if (cleanText.isEmpty()) {
                ""
            } else {
                try {
                    translator.translate(cleanText).awaitTask().trim()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed translating segment ${seg.index}: ${e.message}")
                    cleanText
                }
            }
            result.add(seg.copy(translatedText = hindi))
            onProgress(idx + 1, segments.size, hindi)
        }
        result
    }

    suspend fun translateSingle(text: String, source: SourceLanguage): String = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty() || source == SourceLanguage.HINDI) return@withContext clean
        try {
            val translator = getOrCreateTranslator(source)
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
            translator.translate(clean).awaitTask().trim().ifEmpty { clean }
        } catch (e: Exception) {
            Log.w(TAG, "ML Kit fallback failed for segment: ${e.message}")
            clean
        }
    }

    private fun getOrCreateTranslator(source: SourceLanguage): Translator {
        if (cachedSource == source && cachedTranslator != null) {
            return cachedTranslator!!
        }
        cachedTranslator?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(mapToMlKitLanguage(source))
            .setTargetLanguage(TranslateLanguage.HINDI)
            .build()
        return Translation.getClient(options).also {
            cachedSource = source
            cachedTranslator = it
        }
    }

    fun close() {
        try {
            cachedTranslator?.close()
        } catch (_: Exception) {}
        cachedTranslator = null
        cachedSource = null
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    companion object {
        private const val TAG = "HindiTranslator"
    }
}
