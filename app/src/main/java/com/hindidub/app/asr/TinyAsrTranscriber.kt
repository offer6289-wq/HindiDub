package com.hindidub.app.asr

import android.content.Context
import android.net.Uri
import android.util.Log
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

/**
 * Runs TinyASR on a dedicated single thread (pinned to big cores) so its internal
 * thread pool inherits optimal CPU affinity and never blocks the UI thread.
 */
class TinyAsrTranscriber(
    private val context: Context,
    private val modelManager: ModelManager
) {
    private val asrDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "TinyASR-Worker").apply {
            priority = Thread.MAX_PRIORITY - 1
        }
    }.asCoroutineDispatcher()

    @Volatile
    private var loadedModelHandle: Long = 0L

    @Volatile
    private var loadedModelFileName: String? = null

    suspend fun transcribeVideo(
        uri: Uri,
        language: SourceLanguage,
        durationMs: Long,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit
    ): List<TranscriptSegment> = withContext(asrDispatcher) {
        val asrFile = modelManager.asrFile(language)
        val vadFile = modelManager.vadFile()

        if (!asrFile.exists() || !vadFile.exists()) {
            throw IOException("Speech model files are not downloaded yet.")
        }

        val bigCores = TinyAsrNative.nativePinBigCores()
        val threads = bigCores.coerceIn(1, 4).let { if (bigCores <= 0) 2 else it }

        val modelHandle = ensureModelLoaded(asrFile.absolutePath, vadFile.absolutePath, language.modelFileName, threads)

        val fileHandle = TinyAsrNative.nativeFileNew(modelHandle, language.code, DEFAULT_BEAM)
        if (fileHandle == 0L) {
            throw IOException("Could not start speech recognition session.")
        }

        val allSegments = ArrayList<TranscriptSegment>()
        var nextIndex = 1
        var lastProgressEmitMs = 0L

        // Feed audio to TinyASR in ~1-second batches (16,000 samples) to keep memory flat
        // and drain ready pieces incrementally so timestamps stream onto screen as it listens.
        val pushBatchSize = AudioExtractor.TARGET_SAMPLE_RATE // 1.0 sec
        val batchBuffer = FloatArray(pushBatchSize)
        var batchPos = 0

        try {
            onStage(PipelineStage.LISTENING, 0f, "Listening to audio with TinyASR...")

            val totalSamples = AudioExtractor.streamAudioAs16kMonoFloat(
                context = context,
                uri = uri
            ) { chunk, count, posUs, durUs ->
                coroutineContext.ensureActive()
                var offset = 0
                while (offset < count) {
                    val toCopy = minOf(pushBatchSize - batchPos, count - offset)
                    System.arraycopy(chunk, offset, batchBuffer, batchPos, toCopy)
                    batchPos += toCopy
                    offset += toCopy

                    if (batchPos == pushBatchSize) {
                        TinyAsrNative.nativeFilePush(fileHandle, batchBuffer, batchPos)
                        batchPos = 0

                        // Drain any completed sentence pieces right away
                        while (true) {
                            coroutineContext.ensureActive()
                            val json = TinyAsrNative.fileNextJson(fileHandle) ?: break
                            val words = TranscriptSegmentBuilder.parseWordsJson(json)
                            val newSegs = TranscriptSegmentBuilder.buildSegmentsFromPiece(
                                words = words,
                                startingIndex = nextIndex,
                                totalDurationMs = if (durationMs > 0L) durationMs else Long.MAX_VALUE
                            )
                            for (seg in newSegs) {
                                allSegments.add(seg)
                                nextIndex++
                                onSegment(seg)
                            }
                        }
                    }
                }

                val now = System.currentTimeMillis()
                if (now - lastProgressEmitMs >= 150L) {
                    lastProgressEmitMs = now
                    val totalUs = if (durUs > 0L) durUs else durationMs * 1000L
                    val feedProgress = if (totalUs > 0L) {
                        (posUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 0.95f)
                    } else 0f
                    val decodedSec = TinyAsrNative.nativeFilePosition(fileHandle).coerceAtLeast(0f)
                    val decodedLabel = TimecodeFormatter.formatMs((decodedSec * 1000f).toLong(), includeCentiseconds = false)
                    onStage(
                        PipelineStage.LISTENING,
                        feedProgress,
                        "Listening • $decodedLabel decoded (${allSegments.size} segments)"
                    )
                }
            }

            if (batchPos > 0) {
                TinyAsrNative.nativeFilePush(fileHandle, batchBuffer, batchPos)
                batchPos = 0
            }

            coroutineContext.ensureActive()
            onStage(PipelineStage.LISTENING, 0.96f, "Finishing final sentences...")
            TinyAsrNative.nativeFileFinish(fileHandle)

            while (true) {
                coroutineContext.ensureActive()
                val json = TinyAsrNative.fileNextJson(fileHandle) ?: break
                val words = TranscriptSegmentBuilder.parseWordsJson(json)
                val newSegs = TranscriptSegmentBuilder.buildSegmentsFromPiece(
                    words = words,
                    startingIndex = nextIndex,
                    totalDurationMs = if (durationMs > 0L) durationMs else Long.MAX_VALUE
                )
                for (seg in newSegs) {
                    allSegments.add(seg)
                    nextIndex++
                    onSegment(seg)
                }
            }

            Log.i(TAG, "Transcription finished: $totalSamples samples, ${allSegments.size} segments")
            return@withContext allSegments
        } finally {
            TinyAsrNative.nativeFileFree(fileHandle)
        }
    }

    private fun ensureModelLoaded(
        asrPath: String,
        vadPath: String,
        modelFileName: String,
        threads: Int
    ): Long {
        if (loadedModelHandle != 0L && loadedModelFileName == modelFileName) {
            return loadedModelHandle
        }
        releaseModel()
        val handle = TinyAsrNative.nativeLoadModel(asrPath, vadPath, threads)
        loadedModelHandle = handle
        loadedModelFileName = modelFileName
        return handle
    }

    fun releaseModel() {
        val h = loadedModelHandle
        if (h != 0L) {
            loadedModelHandle = 0L
            loadedModelFileName = null
            TinyAsrNative.nativeFreeModel(h)
        }
    }

    fun close() {
        releaseModel()
        asrDispatcher.close()
    }

    companion object {
        private const val TAG = "TinyAsrTranscriber"
        private const val DEFAULT_BEAM = 4
    }
}
