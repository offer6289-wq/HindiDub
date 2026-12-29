package com.hindidub.app.dub

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.cache.CachedTranscriptEntry
import com.hindidub.app.cache.TranscriptCache
import com.hindidub.app.media.AudioOnlyExporter
import com.hindidub.app.media.VideoMuxerEngine
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.settings.AppSettings
import com.hindidub.app.settings.OutputMode
import com.hindidub.app.translate.HindiTranslator
import com.hindidub.app.tts.SherpaHindiTtsEngine
import com.hindidub.app.tts.TtsModelManager
import com.hindidub.app.youtube.YouTubeExtractor
import com.hindidub.app.youtube.YouTubeUrlHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Full v1.1.0 HindiDub pipeline:
 * 1. Auto-downloads selected neural Hindi TTS model (Piper / Kokoro / Supertonic) if missing.
 * 2. Checks persistent transcript + translation cache (skips ASR & translation when switching TTS models!).
 * 3. For YouTube URLs in Audio-Only mode, downloads ONLY the audio stream.
 * 4. Merges tiny fragments into natural sentence-level segments while preserving timeline windows.
 * 5. Synthesizes Hindi using sherpa-onnx v2.0.4 (single reused OfflineTts instance) with native speed control.
 * 6. Gentle WSOLA (0.88x–1.18x) + silence-gap spillover (no overlap) + fade-in/out.
 * 7. Exports either Audio Only (M4A/WAV, no video mux) or Video Attached (MP4 copy) to SAF folder or MediaStore.
 */
class DubbingPipeline(
    private val context: Context,
    private val transcriber: TinyAsrTranscriber,
    private val translator: HindiTranslator,
    private val ttsModelManager: TtsModelManager,
    private val ttsEngine: SherpaHindiTtsEngine,
    private val transcriptCache: TranscriptCache
) {

    suspend fun dubYouTubeVideo(
        youtubeUrl: String,
        sourceLanguage: SourceLanguage,
        settings: AppSettings,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        val watchUrl = YouTubeUrlHelper.normalizeWatchUrl(youtubeUrl)
            ?: throw IOException("Please enter a valid YouTube video URL (youtube.com/watch?v=... or youtu.be/...).")

        val isAudioOnly = settings.outputMode == OutputMode.AUDIO_ONLY
        checkFreeDiskSpace(minFreeBytes = if (isAudioOnly) 180L * 1024L * 1024L else 300L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            // 1) Auto-download selected TTS model if not yet installed
            ensureSelectedTtsModelReady(settings, onStage)
            currentCoroutineContext().ensureActive()

            val cacheKey = transcriptCache.keyForYouTube(watchUrl, sourceLanguage)
            val cached = transcriptCache.get(cacheKey)

            // 2) Download YouTube stream (audio-only when output mode is AUDIO_ONLY!)
            onStage(
                PipelineStage.DOWNLOADING,
                0.02f,
                if (isAudioOnly) "Resolving YouTube audio stream..." else "Resolving YouTube video stream..."
            )
            val ytMedia = YouTubeExtractor.downloadMedia(
                rawUrl = watchUrl,
                targetDir = File(jobTempDir, "youtube"),
                audioOnly = isAudioOnly,
                onProgress = { p, detail ->
                    onStage(PipelineStage.DOWNLOADING, p, detail)
                }
            )

            currentCoroutineContext().ensureActive()

            val mediaForDuration = ytMedia.videoFile ?: ytMedia.audioFile
            val inspectedDurationMs = if (ytMedia.durationMs > 0L) {
                ytMedia.durationMs
            } else {
                AudioExtractor.inspectVideo(context, Uri.fromFile(mediaForDuration)).durationMs
            }

            return runCoreDubbing(
                videoUri = ytMedia.videoFile?.let { Uri.fromFile(it) },
                audioUri = Uri.fromFile(ytMedia.audioFile),
                displayName = ytMedia.title,
                sourceLanguage = sourceLanguage,
                durationMs = inspectedDurationMs,
                settings = settings,
                cacheKey = cacheKey,
                cachedEntry = cached,
                jobTempDir = jobTempDir,
                onStage = onStage,
                onSegment = onSegment,
                onSegmentsUpdated = onSegmentsUpdated
            )
        } finally {
            ttsEngine.release()
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    suspend fun dubLocalVideo(
        uri: Uri,
        displayName: String,
        sizeBytes: Long?,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        settings: AppSettings,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        checkFreeDiskSpace(minFreeBytes = 180L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            ensureSelectedTtsModelReady(settings, onStage)
            currentCoroutineContext().ensureActive()

            val effectiveDur = if (durationMs > 0L) {
                durationMs
            } else {
                AudioExtractor.inspectVideo(context, uri).durationMs
            }

            val cacheKey = transcriptCache.keyForLocalFile(
                displayName = displayName,
                sizeBytes = sizeBytes,
                durationMs = effectiveDur,
                sourceLanguage = sourceLanguage
            )
            val cached = transcriptCache.get(cacheKey)

            return runCoreDubbing(
                videoUri = if (settings.outputMode == OutputMode.VIDEO_ATTACHED) uri else null,
                audioUri = uri,
                displayName = displayName,
                sourceLanguage = sourceLanguage,
                durationMs = effectiveDur,
                settings = settings,
                cacheKey = cacheKey,
                cachedEntry = cached,
                jobTempDir = jobTempDir,
                onStage = onStage,
                onSegment = onSegment,
                onSegmentsUpdated = onSegmentsUpdated
            )
        } finally {
            ttsEngine.release()
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    private suspend fun ensureSelectedTtsModelReady(
        settings: AppSettings,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit
    ) {
        val modelId = settings.selectedTtsModel
        if (ttsModelManager.isDownloaded(modelId)) return

        onStage(PipelineStage.DOWNLOADING, 0f, "Downloading ${modelId.displayName} (${modelId.approxSizeLabel})...")
        ttsModelManager.ensureModelDownloaded(modelId) { p, detail ->
            onStage(PipelineStage.DOWNLOADING, p, detail)
        }
    }

    private suspend fun runCoreDubbing(
        videoUri: Uri?,
        audioUri: Uri,
        displayName: String,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        settings: AppSettings,
        cacheKey: String,
        cachedEntry: CachedTranscriptEntry?,
        jobTempDir: File,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        val clipsDir = File(jobTempDir, "tts_clips").apply { mkdirs() }
        var usedCache = false

        try {
            val translatedSegments: List<TranscriptSegment> = if (cachedEntry != null && cachedEntry.segments.isNotEmpty()) {
                usedCache = true
                Log.i(TAG, "Cache HIT ($cacheKey): reusing ${cachedEntry.segments.size} translated segments")
                onSegmentsUpdated(cachedEntry.segments)
                onStage(
                    PipelineStage.TRANSLATING,
                    1f,
                    "Reusing cached transcript & Hindi translation (${cachedEntry.segments.size} segments)..."
                )
                cachedEntry.segments
            } else {
                // Step 1: TinyASR speech-to-text with exact word timestamps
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

                // Merge tiny choppy fragments into flowing sentence-level segments
                val mergedSegments = SegmentMerger.mergeShortSegments(rawSegments)
                onSegmentsUpdated(mergedSegments)

                currentCoroutineContext().ensureActive()

                // Step 2: ML Kit translate each segment to Hindi (preserving timestamps)
                onStage(PipelineStage.TRANSLATING, 0f, "Translating ${mergedSegments.size} segments to Hindi...")
                val translated = translator.translateSegments(
                    segments = mergedSegments,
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
                onSegmentsUpdated(translated)

                transcriptCache.put(
                    CachedTranscriptEntry(
                        key = cacheKey,
                        durationMs = durationMs,
                        title = displayName,
                        segments = translated,
                        createdAtMs = System.currentTimeMillis()
                    )
                )
                translated
            }

            currentCoroutineContext().ensureActive()

            // Step 3: Neural Hindi TTS via sherpa-onnx v2.0.4 (single reused OfflineTts instance)
            val modelId = settings.selectedTtsModel
            val speakerId = settings.activeSpeakerId()
            val clips = ArrayList<DubClipInput>(translatedSegments.size)

            onStage(PipelineStage.SYNTHESIZING, 0f, "Loading ${modelId.shortName} Hindi voice...")
            for ((i, seg) in translatedSegments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val hindiText = (seg.translatedText ?: seg.text).trim()
                if (hindiText.isEmpty()) continue

                val outFile = File(clipsDir, "seg_${seg.index}.wav")
                val modelSpeed = TimelineMath.estimateInitialModelSpeed(hindiText, seg.durationMs)
                val ok = ttsEngine.synthesizeToWav(
                    modelId = modelId,
                    speakerId = speakerId,
                    rawHindiText = hindiText,
                    speed = modelSpeed,
                    outputFile = outFile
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
                    "${modelId.shortName} voice • ${i + 1} / ${translatedSegments.size} segments"
                )
            }

            if (clips.isEmpty()) {
                throw IOException("${modelId.displayName} could not synthesize audio for these segments.")
            }

            currentCoroutineContext().ensureActive()

            // Step 4: Smooth timeline assembly + export (Audio-Only or Video Attached)
            val effectiveDurationMs = durationMs.coerceAtLeast(
                translatedSegments.maxOfOrNull { it.endMs } ?: 1000L
            )
            val muxResult = withContext(Dispatchers.IO) {
                if (settings.outputMode == OutputMode.AUDIO_ONLY || videoUri == null) {
                    AudioOnlyExporter.exportDubbedAudio(
                        context = context,
                        sourceDisplayName = displayName,
                        totalDurationMs = effectiveDurationMs,
                        clips = clips,
                        audioFormat = settings.audioFormat,
                        customFolderUri = settings.saveFolderUri,
                        customFolderLabel = settings.saveFolderLabel,
                        tempDir = jobTempDir,
                        onProgress = { p, detail ->
                            onStage(PipelineStage.BUILDING, p, detail)
                        }
                    )
                } else {
                    VideoMuxerEngine.muxDubbedVideoAndSaveToGallery(
                        context = context,
                        sourceVideoUri = videoUri,
                        sourceDisplayName = displayName,
                        totalDurationMs = effectiveDurationMs,
                        clips = clips,
                        customFolderUri = settings.saveFolderUri,
                        customFolderLabel = settings.saveFolderLabel,
                        tempDir = jobTempDir,
                        onProgress = { p, detail ->
                            onStage(PipelineStage.BUILDING, p, detail)
                        }
                    )
                }
            }

            onStage(PipelineStage.SAVED, 1f, "Saved to ${muxResult.folderDisplay}/${muxResult.displayName}")

            return SavedDubResult(
                galleryUriString = muxResult.galleryUri.toString(),
                fileName = muxResult.displayName,
                folderDisplay = muxResult.folderDisplay,
                mimeType = muxResult.mimeType,
                isAudioOnly = muxResult.isAudioOnly,
                durationMs = muxResult.durationMs,
                sizeBytes = muxResult.sizeBytes,
                segmentCount = translatedSegments.size,
                placedClips = muxResult.placedClips,
                truncatedClips = muxResult.truncatedClips,
                modelUsed = modelId.shortName,
                usedCache = usedCache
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
