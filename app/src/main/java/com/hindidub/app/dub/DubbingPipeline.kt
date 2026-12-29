package com.hindidub.app.dub

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.media.VideoMuxerEngine
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.translate.HindiTranslator
import com.hindidub.app.youtube.YouTubeExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class MissingHindiTtsException : IOException(
    "No Hindi voice is installed on your phone. Tap 'Open TTS Settings' to install Hindi speech data."
)

/**
 * End-to-end on-device Hindi dubbing pipeline supporting both local video files (SAF)
 * and YouTube URLs (NewPipeExtractor). Uses streaming temp files and bounded RAM so
 * 1-3 hour videos can be processed safely, cleaning up all temp files afterwards.
 */
class DubbingPipeline(
    private val context: Context,
    private val transcriber: TinyAsrTranscriber,
    private val translator: HindiTranslator,
    private val ttsSynthesizer: HindiTtsSynthesizer
) {

    suspend fun dubYouTubeVideo(
        youtubeUrl: String,
        sourceLanguage: SourceLanguage,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        checkFreeDiskSpace(minFreeBytes = 250L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            // Verify Hindi TTS voice early before downloading a large YouTube video
            ensureHindiTtsReady(onStage)
            currentCoroutineContext().ensureActive()

            onStage(PipelineStage.DOWNLOADING, 0.02f, "Resolving YouTube stream...")
            val ytMedia = YouTubeExtractor.downloadVideoAndAudio(
                rawUrl = youtubeUrl,
                targetDir = File(jobTempDir, "youtube"),
                onProgress = { p, detail ->
                    onStage(PipelineStage.DOWNLOADING, p, detail)
                }
            )

            currentCoroutineContext().ensureActive()

            val inspectedDurationMs = if (ytMedia.durationMs > 0L) {
                ytMedia.durationMs
            } else {
                AudioExtractor.inspectVideo(context, Uri.fromFile(ytMedia.videoFile)).durationMs
            }

            return runCoreDubbing(
                videoUri = Uri.fromFile(ytMedia.videoFile),
                audioUri = Uri.fromFile(ytMedia.audioFile),
                displayName = ytMedia.title,
                sourceLanguage = sourceLanguage,
                durationMs = inspectedDurationMs,
                jobTempDir = jobTempDir,
                onStage = onStage,
                onSegment = onSegment,
                onSegmentsUpdated = onSegmentsUpdated
            )
        } finally {
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    suspend fun dubLocalVideo(
        uri: Uri,
        displayName: String,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        checkFreeDiskSpace(minFreeBytes = 150L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            ensureHindiTtsReady(onStage)
            currentCoroutineContext().ensureActive()

            val effectiveDur = if (durationMs > 0L) {
                durationMs
            } else {
                AudioExtractor.inspectVideo(context, uri).durationMs
            }

            return runCoreDubbing(
                videoUri = uri,
                audioUri = uri,
                displayName = displayName,
                sourceLanguage = sourceLanguage,
                durationMs = effectiveDur,
                jobTempDir = jobTempDir,
                onStage = onStage,
                onSegment = onSegment,
                onSegmentsUpdated = onSegmentsUpdated
            )
        } finally {
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    private suspend fun ensureHindiTtsReady(
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit
    ) {
        onStage(PipelineStage.SYNTHESIZING, 0f, "Checking Hindi voice on phone...")
        when (val ttsCheck = ttsSynthesizer.initializeAndCheckHindi()) {
            is TtsCheckResult.MissingHindiVoice -> throw MissingHindiTtsException()
            is TtsCheckResult.Error -> throw IOException(ttsCheck.message)
            is TtsCheckResult.Ready -> {
                Log.i(TAG, "TTS check OK: ${ttsCheck.voiceLabel} (offline=${ttsCheck.isOffline})")
            }
        }
    }

    private suspend fun runCoreDubbing(
        videoUri: Uri,
        audioUri: Uri,
        displayName: String,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        jobTempDir: File,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        val clipsDir = File(jobTempDir, "tts_clips").apply { mkdirs() }

        try {
            // 1. Listening (TinyASR with Silero VAD + word timestamps)
            val rawSegments = transcriber.transcribeVideo(
                uri = audioUri,
                language = sourceLanguage,
                durationMs = durationMs,
                onStage = onStage,
                onSegment = onSegment
            )

            if (rawSegments.isEmpty()) {
                throw IOException("No speech was detected in this video, so there is nothing to dub.")
            }

            currentCoroutineContext().ensureActive()

            // 2. Translating (ML Kit on-device, segment-by-segment preserving timestamps)
            onStage(PipelineStage.TRANSLATING, 0f, "Translating ${rawSegments.size} segments to Hindi...")
            val translatedSegments = translator.translateSegments(
                segments = rawSegments,
                source = sourceLanguage,
                onProgress = { done, total, _ ->
                    val frac = if (total > 0) done.toFloat() / total.toFloat() else 1f
                    onStage(
                        PipelineStage.TRANSLATING,
                        frac,
                        "Translating $done / $total segments to Hindi..."
                    )
                }
            )
            onSegmentsUpdated(translatedSegments)

            currentCoroutineContext().ensureActive()

            // 3. Creating Hindi voice (Android TTS synthesizeToFile per segment)
            val clips = ArrayList<DubClipInput>(translatedSegments.size)
            for ((i, seg) in translatedSegments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val hindiText = (seg.translatedText ?: seg.text).trim()
                if (hindiText.isEmpty()) continue

                val outFile = File(clipsDir, "seg_${seg.index}.wav")
                val initialRate = TimelineMath.estimateInitialTtsRate(hindiText, seg.durationMs)
                val ok = ttsSynthesizer.synthesizeToWav(
                    text = hindiText,
                    outputFile = outFile,
                    speechRate = initialRate
                )
                if (ok) {
                    clips.add(
                        DubClipInput(
                            segmentIndex = seg.index,
                            startMs = seg.startMs,
                            endMs = seg.endMs,
                            wavFile = outFile
                        )
                    )
                } else {
                    Log.w(TAG, "Skipping segment ${seg.index} (TTS produced no audio)")
                    outFile.delete()
                }

                val frac = (i + 1).toFloat() / translatedSegments.size.toFloat()
                onStage(
                    PipelineStage.SYNTHESIZING,
                    frac,
                    "Creating Hindi voice ${i + 1} / ${translatedSegments.size}..."
                )
            }

            if (clips.isEmpty()) {
                throw IOException("Hindi Text-to-Speech could not generate audio clips. Check TTS settings.")
            }

            currentCoroutineContext().ensureActive()

            // 4. Time-fit (WSOLA 0.7x-1.4x), place on silent exact-duration track, AAC encode, mux, save
            val effectiveDurationMs = durationMs.coerceAtLeast(
                translatedSegments.maxOfOrNull { it.endMs } ?: 1000L
            )
            val muxResult = withContext(Dispatchers.IO) {
                VideoMuxerEngine.muxDubbedVideoAndSaveToGallery(
                    context = context,
                    sourceVideoUri = videoUri,
                    sourceDisplayName = displayName,
                    totalDurationMs = effectiveDurationMs,
                    clips = clips,
                    tempDir = jobTempDir,
                    onProgress = { p, detail ->
                        onStage(PipelineStage.BUILDING, p, detail)
                    }
                )
            }

            onStage(PipelineStage.SAVED, 1f, "Saved to Movies/HindiDub/${muxResult.displayName}")

            return SavedDubResult(
                galleryUriString = muxResult.galleryUri.toString(),
                fileName = muxResult.displayName,
                durationMs = muxResult.durationMs,
                sizeBytes = muxResult.sizeBytes,
                segmentCount = translatedSegments.size,
                placedClips = muxResult.placedClips,
                truncatedClips = muxResult.truncatedClips
            )
        } catch (e: CancellationException) {
            throw e
        }
    }

    private fun createJobTempDir(): File {
        return File(context.cacheDir, "$JOB_DIR_PREFIX${System.currentTimeMillis()}").apply {
            mkdirs()
        }
    }

    private fun checkFreeDiskSpace(minFreeBytes: Long) {
        try {
            val stats = StatFs(context.cacheDir.absolutePath)
            val avail = stats.availableBytes
            if (avail < minFreeBytes) {
                val mb = avail / (1024L * 1024L)
                throw IOException("Low storage space ($mb MB free). Please free at least ${minFreeBytes / (1024L * 1024L)} MB and try again.")
            }
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            // Best-effort check
        }
    }

    companion object {
        private const val TAG = "DubbingPipeline"
        const val JOB_DIR_PREFIX = "dub_job_"

        fun cleanupStaleTempDirs(context: Context) {
            try {
                context.cacheDir.listFiles()
                    ?.filter { it.isDirectory && it.name.startsWith(JOB_DIR_PREFIX) }
                    ?.forEach { dir ->
                        val ok = dir.deleteRecursively()
                        Log.i(TAG, "Cleaned stale temp dir ${dir.name}: $ok")
                    }
            } catch (e: Exception) {
                Log.w(TAG, "Failed cleaning stale temp dirs: ${e.message}")
            }
        }
    }
}
