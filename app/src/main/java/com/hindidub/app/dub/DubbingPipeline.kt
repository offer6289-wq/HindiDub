package com.hindidub.app.dub

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.asr.WhisperTranscriber
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.cache.CachedTranscriptEntry
import com.hindidub.app.cache.TranscriptCache
import com.hindidub.app.media.AudioOnlyExporter
import com.hindidub.app.media.VideoMuxerEngine
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.PipelinePlan
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.PipelineStepItem
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.StepState
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.settings.AppSettings
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.OutputMode
import com.hindidub.app.settings.TranslationModeId
import com.hindidub.app.settings.TtsModelId
import com.hindidub.app.translate.HindiTranslator
import com.hindidub.app.translate.QwenHinglishTranslator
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

interface PipelineCallbacks {
    fun onPlanReady(steps: List<PipelineStepItem>)
    fun onStepUpdate(stepId: String, state: StepState, detail: String = "", progress: Float? = null)
    fun onStage(stage: PipelineStage, progress: Float, detail: String)
    fun onSegment(segment: TranscriptSegment)
    fun onSegmentsUpdated(segments: List<TranscriptSegment>)
    fun onLiveLines(original: String? = null, hindi: String? = null)
}

/**
 * Complete HindiDub pipeline supporting all 4 combinations of:
 * - ASR: TinyASR (default) or Whisper small.en
 * - Translation: ML Kit Normal Hindi (default) or Qwen2.5-1.5B Hinglish
 *
 * Enforces strict single-heavy-model RAM safety:
 *   ASR -> unload -> Translation -> unload -> TTS -> unload
 */
class DubbingPipeline(
    private val context: Context,
    private val transcriber: TinyAsrTranscriber,
    private val whisperTranscriber: WhisperTranscriber,
    private val translator: HindiTranslator,
    private val qwenTranslator: QwenHinglishTranslator,
    private val optionalModelManager: OptionalEngineModelManager,
    private val ttsModelManager: TtsModelManager,
    private val ttsEngine: SherpaHindiTtsEngine,
    private val transcriptCache: TranscriptCache
) {

    suspend fun dubYouTubeVideo(
        youtubeUrl: String,
        sourceLanguage: SourceLanguage,
        settings: AppSettings,
        callbacks: PipelineCallbacks
    ): SavedDubResult {
        val watchUrl = YouTubeUrlHelper.normalizeWatchUrl(youtubeUrl)
            ?: throw IOException("Please enter a valid YouTube video URL (youtube.com/watch?v=... or youtu.be/...).")

        validateOptionalModesBeforeStart(settings, sourceLanguage)

        val isAudioOnly = settings.outputMode == OutputMode.AUDIO_ONLY
        val needsModelDownload = !ttsModelManager.isDownloaded(settings.selectedTtsModel)
        val plan = buildPlan(needsModelDownload, isYouTube = true, isAudioOnly = isAudioOnly, settings = settings)
        callbacks.onPlanReady(plan)

        checkFreeDiskSpace(minFreeBytes = if (isAudioOnly) 180L * 1024L * 1024L else 300L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            if (needsModelDownload) {
                ensureSelectedTtsModelReady(settings, callbacks)
                currentCoroutineContext().ensureActive()
            }

            val cacheKey = transcriptCache.keyForYouTube(
                watchUrl, sourceLanguage, settings.asrEngine, settings.translationMode
            )
            val asrCacheKey = transcriptCache.asrKeyForYouTube(
                watchUrl, sourceLanguage, settings.asrEngine
            )
            val cached = transcriptCache.get(cacheKey)
            val cachedAsr = if (cached == null) transcriptCache.get(asrCacheKey) else null

            val what = if (isAudioOnly) "YouTube audio" else "YouTube video"
            callbacks.onStepUpdate(PipelinePlan.STEP_DOWNLOAD_INPUT, StepState.ACTIVE, "Resolving $what...", 0.02f)
            callbacks.onStage(PipelineStage.DOWNLOADING, 0.02f, "Resolving $what...")

            val ytMedia = YouTubeExtractor.downloadMedia(
                rawUrl = watchUrl,
                targetDir = File(jobTempDir, "youtube"),
                audioOnly = isAudioOnly,
                onProgress = { p, detail ->
                    callbacks.onStepUpdate(PipelinePlan.STEP_DOWNLOAD_INPUT, StepState.ACTIVE, detail, p)
                    callbacks.onStage(PipelineStage.DOWNLOADING, p, detail)
                }
            )
            callbacks.onStepUpdate(PipelinePlan.STEP_DOWNLOAD_INPUT, StepState.DONE, "Downloaded $what", 1f)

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
                asrCacheKey = asrCacheKey,
                cachedEntry = cached,
                cachedAsrEntry = cachedAsr,
                jobTempDir = jobTempDir,
                callbacks = callbacks
            )
        } finally {
            transcriber.releaseModel()
            whisperTranscriber.releaseModel()
            qwenTranslator.releaseModel()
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
        callbacks: PipelineCallbacks
    ): SavedDubResult {
        validateOptionalModesBeforeStart(settings, sourceLanguage)

        val isAudioOnly = settings.outputMode == OutputMode.AUDIO_ONLY
        val needsModelDownload = !ttsModelManager.isDownloaded(settings.selectedTtsModel)
        val plan = buildPlan(needsModelDownload, isYouTube = false, isAudioOnly = isAudioOnly, settings = settings)
        callbacks.onPlanReady(plan)

        checkFreeDiskSpace(minFreeBytes = 180L * 1024L * 1024L)
        val jobTempDir = createJobTempDir()

        try {
            if (needsModelDownload) {
                ensureSelectedTtsModelReady(settings, callbacks)
                currentCoroutineContext().ensureActive()
            }

            val effectiveDur = if (durationMs > 0L) {
                durationMs
            } else {
                AudioExtractor.inspectVideo(context, uri).durationMs
            }

            val cacheKey = transcriptCache.keyForLocalFile(
                displayName = displayName,
                sizeBytes = sizeBytes,
                durationMs = effectiveDur,
                sourceLanguage = sourceLanguage,
                asrEngine = settings.asrEngine,
                translationMode = settings.translationMode
            )
            val asrCacheKey = transcriptCache.asrKeyForLocalFile(
                displayName = displayName,
                sizeBytes = sizeBytes,
                durationMs = effectiveDur,
                sourceLanguage = sourceLanguage,
                asrEngine = settings.asrEngine
            )
            val cached = transcriptCache.get(cacheKey)
            val cachedAsr = if (cached == null) transcriptCache.get(asrCacheKey) else null

            return runCoreDubbing(
                videoUri = if (!isAudioOnly) uri else null,
                audioUri = uri,
                displayName = displayName,
                sourceLanguage = sourceLanguage,
                durationMs = effectiveDur,
                settings = settings,
                cacheKey = cacheKey,
                asrCacheKey = asrCacheKey,
                cachedEntry = cached,
                cachedAsrEntry = cachedAsr,
                jobTempDir = jobTempDir,
                callbacks = callbacks
            )
        } finally {
            transcriber.releaseModel()
            whisperTranscriber.releaseModel()
            qwenTranslator.releaseModel()
            ttsEngine.release()
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    private fun buildPlan(
        needsModelDownload: Boolean,
        isYouTube: Boolean,
        isAudioOnly: Boolean,
        settings: AppSettings
    ): List<PipelineStepItem> {
        val asrStepLabel = when (settings.asrEngine) {
            AsrEngineId.TINYASR -> "Listening / extracting text (TinyASR)"
            AsrEngineId.WHISPER_SMALL_EN -> "Whisper text nikal raha hai…"
        }
        val translateStepLabel = when (settings.translationMode) {
            TranslationModeId.MLKIT_HINDI -> "Translating to Hindi (ML Kit)"
            TranslationModeId.QWEN_HINGLISH -> "Hinglish me translate ho raha hai (Qwen)…"
        }
        return PipelinePlan.buildSteps(
            needsTtsModelDownload = needsModelDownload,
            isYouTube = isYouTube,
            isAudioOnly = isAudioOnly,
            audioFormatLabel = settings.audioFormat.extension.uppercase(),
            modelShortName = settings.selectedTtsModel.shortName,
            saveFolderLabel = settings.effectiveSaveFolderDisplay(),
            asrStepLabel = asrStepLabel,
            translateStepLabel = translateStepLabel
        )
    }

    /**
     * Never silently substitutes another engine if the user explicitly chose Whisper or Qwen.
     */
    private fun validateOptionalModesBeforeStart(settings: AppSettings, sourceLanguage: SourceLanguage) {
        if (settings.asrEngine == AsrEngineId.WHISPER_SMALL_EN) {
            if (!optionalModelManager.isDownloaded(OptionalEngineModelId.WHISPER_SMALL_EN)) {
                throw IOException("Whisper small.en model (190 MB) is not downloaded yet. Download it in Settings or switch to Fast (TinyASR).")
            }
            if (sourceLanguage != SourceLanguage.ENGLISH) {
                throw IOException("Whisper small.en is for English videos only. Pick English as source language or switch to Fast (TinyASR) mode.")
            }
            checkFreeRam(OptionalEngineModelId.WHISPER_SMALL_EN.minFreeRamMb, "Whisper small.en")
        }
        if (settings.translationMode == TranslationModeId.QWEN_HINGLISH) {
            if (!optionalModelManager.isDownloaded(OptionalEngineModelId.QWEN_HINGLISH)) {
                throw IOException("Qwen Hinglish model (1.04 GB) is not downloaded yet. Download it in Settings or switch to Normal Hindi (ML Kit).")
            }
            checkFreeRam(OptionalEngineModelId.QWEN_HINGLISH.minFreeRamMb, "Qwen2.5-1.5B Hinglish")
        }
    }

    private suspend fun ensureSelectedTtsModelReady(
        settings: AppSettings,
        callbacks: PipelineCallbacks
    ) {
        val modelId = settings.selectedTtsModel
        callbacks.onStepUpdate(
            PipelinePlan.STEP_DOWNLOAD_TTS,
            StepState.ACTIVE,
            "Downloading ${modelId.shortName} (${modelId.approxSizeLabel})...",
            0f
        )
        callbacks.onStage(PipelineStage.DOWNLOADING, 0f, "Downloading ${modelId.displayName}...")
        ttsModelManager.ensureModelDownloaded(modelId) { p, detail ->
            callbacks.onStepUpdate(PipelinePlan.STEP_DOWNLOAD_TTS, StepState.ACTIVE, detail, p)
            callbacks.onStage(PipelineStage.DOWNLOADING, p, detail)
        }
        callbacks.onStepUpdate(PipelinePlan.STEP_DOWNLOAD_TTS, StepState.DONE, "${modelId.shortName} ready", 1f)
    }

    private suspend fun runCoreDubbing(
        videoUri: Uri?,
        audioUri: Uri,
        displayName: String,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        settings: AppSettings,
        cacheKey: String,
        asrCacheKey: String,
        cachedEntry: CachedTranscriptEntry?,
        cachedAsrEntry: CachedTranscriptEntry?,
        jobTempDir: File,
        callbacks: PipelineCallbacks
    ): SavedDubResult {
        val clipsDir = File(jobTempDir, "tts_clips").apply { mkdirs() }
        var usedCache = false

        try {
            val translatedSegments: List<TranscriptSegment> = if (cachedEntry != null && cachedEntry.segments.isNotEmpty()) {
                usedCache = true
                Log.i(TAG, "Full Cache HIT ($cacheKey): reusing ${cachedEntry.segments.size} segments (${settings.modeSummaryShort()})")
                callbacks.onSegmentsUpdated(cachedEntry.segments)
                callbacks.onStepUpdate(PipelinePlan.STEP_EXTRACT_AUDIO, StepState.SKIPPED_CACHED, "Cached")
                callbacks.onStepUpdate(PipelinePlan.STEP_LISTEN_ASR, StepState.SKIPPED_CACHED, "Cached (${cachedEntry.segments.size} lines, ${settings.asrEngine.shortName})")
                callbacks.onStepUpdate(PipelinePlan.STEP_TRANSLATE, StepState.SKIPPED_CACHED, "Cached (${settings.translationMode.shortName})")
                callbacks.onStage(
                    PipelineStage.TRANSLATING,
                    1f,
                    "Cached ${settings.modeSummaryShort()} (${cachedEntry.segments.size} lines)"
                )
                cachedEntry.segments
            } else {
                // Step 1: ASR (TinyASR or Whisper) — reuse ASR-only cache if only translation mode changed!
                val mergedSegments: List<TranscriptSegment> = if (cachedAsrEntry != null && cachedAsrEntry.segments.isNotEmpty()) {
                    Log.i(TAG, "ASR Cache HIT ($asrCacheKey): skipping ${settings.asrEngine.shortName}, re-running ${settings.translationMode.shortName}")
                    callbacks.onSegmentsUpdated(cachedAsrEntry.segments)
                    callbacks.onStepUpdate(PipelinePlan.STEP_EXTRACT_AUDIO, StepState.SKIPPED_CACHED, "Cached")
                    callbacks.onStepUpdate(PipelinePlan.STEP_LISTEN_ASR, StepState.SKIPPED_CACHED, "Cached (${cachedAsrEntry.segments.size} lines, ${settings.asrEngine.shortName})")
                    cachedAsrEntry.segments
                } else {
                    callbacks.onStepUpdate(PipelinePlan.STEP_EXTRACT_AUDIO, StepState.ACTIVE, "Opening audio stream...", 0.1f)
                    var markedExtractDone = false
                    val onAsrStage: (PipelineStage, Float, String) -> Unit = { stage, prog, detail ->
                        if (!markedExtractDone && stage == PipelineStage.LISTENING && prog > 0.01f) {
                            markedExtractDone = true
                            callbacks.onStepUpdate(PipelinePlan.STEP_EXTRACT_AUDIO, StepState.DONE, "Audio ready", 1f)
                        }
                        callbacks.onStepUpdate(PipelinePlan.STEP_LISTEN_ASR, StepState.ACTIVE, detail, prog)
                        callbacks.onStage(stage, prog, detail)
                    }
                    val onAsrSeg: (TranscriptSegment) -> Unit = { seg ->
                        callbacks.onSegment(seg)
                        callbacks.onLiveLines(original = seg.text)
                    }

                    val rawSegments = try {
                        when (settings.asrEngine) {
                            AsrEngineId.TINYASR -> transcriber.transcribeVideo(
                                uri = audioUri,
                                language = sourceLanguage,
                                durationMs = durationMs,
                                onStage = onAsrStage,
                                onSegment = onAsrSeg
                            )
                            AsrEngineId.WHISPER_SMALL_EN -> whisperTranscriber.transcribeVideo(
                                uri = audioUri,
                                sourceLanguage = sourceLanguage,
                                durationMs = durationMs,
                                onStage = onAsrStage,
                                onSegment = onAsrSeg
                            )
                        }
                    } finally {
                        // Strict RAM hygiene: unload ASR before loading Translation or TTS
                        transcriber.releaseModel()
                        whisperTranscriber.releaseModel()
                    }

                    if (!markedExtractDone) {
                        callbacks.onStepUpdate(PipelinePlan.STEP_EXTRACT_AUDIO, StepState.DONE, "Audio ready", 1f)
                    }

                    if (rawSegments.isEmpty()) {
                        throw IOException("No speech was detected in this video, so there is nothing to dub.")
                    }

                    val merged = SegmentMerger.mergeShortSegments(rawSegments)
                    callbacks.onStepUpdate(
                        PipelinePlan.STEP_LISTEN_ASR,
                        StepState.DONE,
                        "${merged.size} segments (${settings.asrEngine.shortName})",
                        1f
                    )
                    callbacks.onSegmentsUpdated(merged)

                    // Save ASR-only cache so switching translation mode later skips ASR completely
                    transcriptCache.put(
                        CachedTranscriptEntry(
                            key = asrCacheKey,
                            durationMs = durationMs,
                            title = displayName,
                            segments = merged,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                    merged
                }

                currentCoroutineContext().ensureActive()

                // Step 2: Translate (ML Kit Normal Hindi OR Qwen2.5-1.5B Hinglish)
                val startDetail = when (settings.translationMode) {
                    TranslationModeId.MLKIT_HINDI -> "Translating ${mergedSegments.size} lines..."
                    TranslationModeId.QWEN_HINGLISH -> "Loading Qwen2.5-1.5B for Hinglish…"
                }
                callbacks.onStepUpdate(PipelinePlan.STEP_TRANSLATE, StepState.ACTIVE, startDetail, 0f)
                callbacks.onStage(PipelineStage.TRANSLATING, 0f, startDetail)

                val translated: List<TranscriptSegment>
                val doneDetail: String
                when (settings.translationMode) {
                    TranslationModeId.MLKIT_HINDI -> {
                        translated = translator.translateSegments(
                            segments = mergedSegments,
                            source = sourceLanguage,
                            onProgress = { done, total, latestHindi ->
                                val frac = if (total > 0) done.toFloat() / total.toFloat() else 1f
                                val detail = "Translating: $done / $total"
                                callbacks.onStepUpdate(PipelinePlan.STEP_TRANSLATE, StepState.ACTIVE, detail, frac)
                                callbacks.onStage(PipelineStage.TRANSLATING, frac, detail)
                                if (latestHindi.isNotBlank()) callbacks.onLiveLines(hindi = latestHindi)
                            }
                        )
                        doneDetail = "${translated.size} lines (ML Kit)"
                    }

                    TranslationModeId.QWEN_HINGLISH -> {
                        val stats = try {
                            qwenTranslator.translateSegments(
                                segments = mergedSegments,
                                source = sourceLanguage,
                                onProgress = { done, total, latestHinglish ->
                                    val frac = if (total > 0) done.toFloat() / total.toFloat() else 1f
                                    val detail = "Hinglish (Qwen): $done / $total"
                                    callbacks.onStepUpdate(PipelinePlan.STEP_TRANSLATE, StepState.ACTIVE, detail, frac)
                                    callbacks.onStage(PipelineStage.TRANSLATING, frac, detail)
                                    if (latestHinglish.isNotBlank()) callbacks.onLiveLines(hindi = latestHinglish)
                                }
                            )
                        } finally {
                            // Unload Qwen LLM RAM before TTS model loads
                            qwenTranslator.releaseModel()
                        }
                        translated = stats.segments
                        doneDetail = if (stats.mlKitFallbackCount > 0) {
                            "${translated.size} Hinglish lines (${stats.mlKitFallbackCount} ML Kit fallback)"
                        } else {
                            "${translated.size} Hinglish lines (Qwen)"
                        }
                    }
                }

                callbacks.onStepUpdate(PipelinePlan.STEP_TRANSLATE, StepState.DONE, doneDetail, 1f)
                callbacks.onSegmentsUpdated(translated)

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

            // Step 3: Neural Hindi TTS with calibrated initial speed + automatic faster re-synthesis
            val modelId = settings.selectedTtsModel
            val speakerId = settings.activeSpeakerId()
            val clips = ArrayList<DubClipInput>(translatedSegments.size)
            val totalSegs = translatedSegments.size
            val effectiveDurationMs = durationMs.coerceAtLeast(
                translatedSegments.maxOfOrNull { it.endMs } ?: 1000L
            )

            callbacks.onStepUpdate(
                PipelinePlan.STEP_SYNTHESIZE,
                StepState.ACTIVE,
                "${modelId.shortName} loading voice...",
                0f
            )
            callbacks.onStage(PipelineStage.SYNTHESIZING, 0f, "Loading ${modelId.shortName} Hindi voice...")

            for ((i, seg) in translatedSegments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val hindiText = (seg.translatedText ?: seg.text).trim()
                if (hindiText.isEmpty()) continue

                val nextStartMs = translatedSegments.getOrNull(i + 1)?.startMs
                val availableWindowMs = TimelineMath.computeAvailableWindowMs(
                    segmentStartMs = seg.startMs,
                    segmentEndMs = seg.endMs,
                    nextSegmentStartMs = nextStartMs,
                    totalVideoDurationMs = effectiveDurationMs
                )

                val outFile = File(clipsDir, "seg_${seg.index}.wav")
                val synthesizedOk = synthesizeFittedClip(
                    modelId = modelId,
                    speakerId = speakerId,
                    hindiText = hindiText,
                    targetWindowMs = seg.durationMs,
                    availableWindowMs = availableWindowMs,
                    outFile = outFile
                )

                if (synthesizedOk) {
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

                val frac = (i + 1).toFloat() / totalSegs.toFloat()
                val detail = "Awaaz ban rahi hai: ${i + 1} / $totalSegs"
                callbacks.onStepUpdate(PipelinePlan.STEP_SYNTHESIZE, StepState.ACTIVE, detail, frac)
                callbacks.onStage(PipelineStage.SYNTHESIZING, frac, detail)
                callbacks.onLiveLines(original = seg.text, hindi = hindiText)
            }

            if (clips.isEmpty()) {
                throw IOException("${modelId.displayName} could not synthesize audio for these segments.")
            }
            callbacks.onStepUpdate(PipelinePlan.STEP_SYNTHESIZE, StepState.DONE, "${clips.size} voice clips ready", 1f)

            currentCoroutineContext().ensureActive()

            // Step 4: Smooth zero-truncation timeline assembly + export (Audio-Only or Video Attached)
            val isAudioOnly = settings.outputMode == OutputMode.AUDIO_ONLY || videoUri == null
            callbacks.onStepUpdate(
                PipelinePlan.STEP_BUILD_OUTPUT,
                StepState.ACTIVE,
                if (isAudioOnly) "Building dubbed audio..." else "Attaching Hindi audio to video...",
                0.05f
            )

            var markedSaveActive = false
            val muxResult = withContext(Dispatchers.IO) {
                val progressRelay: (Float, String) -> Unit = { p, detail ->
                    if (!markedSaveActive && p >= 0.91f) {
                        markedSaveActive = true
                        callbacks.onStepUpdate(PipelinePlan.STEP_BUILD_OUTPUT, StepState.DONE, "Output built", 1f)
                        callbacks.onStepUpdate(PipelinePlan.STEP_SAVE, StepState.ACTIVE, detail, 0.5f)
                    } else if (markedSaveActive) {
                        callbacks.onStepUpdate(PipelinePlan.STEP_SAVE, StepState.ACTIVE, detail, 0.85f)
                    } else {
                        callbacks.onStepUpdate(PipelinePlan.STEP_BUILD_OUTPUT, StepState.ACTIVE, detail, (p / 0.90f).coerceIn(0f, 1f))
                    }
                    callbacks.onStage(PipelineStage.BUILDING, p, detail)
                }

                if (isAudioOnly) {
                    AudioOnlyExporter.exportDubbedAudio(
                        context = context,
                        sourceDisplayName = displayName,
                        totalDurationMs = effectiveDurationMs,
                        clips = clips,
                        audioFormat = settings.audioFormat,
                        customFolderUri = settings.saveFolderUri,
                        customFolderLabel = settings.saveFolderLabel,
                        tempDir = jobTempDir,
                        onProgress = progressRelay
                    )
                } else {
                    VideoMuxerEngine.muxDubbedVideoAndSaveToGallery(
                        context = context,
                        sourceVideoUri = videoUri!!,
                        sourceDisplayName = displayName,
                        totalDurationMs = effectiveDurationMs,
                        clips = clips,
                        customFolderUri = settings.saveFolderUri,
                        customFolderLabel = settings.saveFolderLabel,
                        tempDir = jobTempDir,
                        onProgress = progressRelay
                    )
                }
            }

            if (!markedSaveActive) {
                callbacks.onStepUpdate(PipelinePlan.STEP_BUILD_OUTPUT, StepState.DONE, "Output built", 1f)
            }
            callbacks.onStepUpdate(PipelinePlan.STEP_SAVE, StepState.DONE, "${muxResult.folderDisplay}/${muxResult.displayName}", 1f)
            callbacks.onStepUpdate(PipelinePlan.STEP_COMPLETE, StepState.DONE, "Ready to play!", 1f)
            callbacks.onStage(PipelineStage.SAVED, 1f, "Saved to ${muxResult.folderDisplay}/${muxResult.displayName}")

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
                truncatedClips = 0,
                modelUsed = "${settings.modeSummaryShort()} • ${modelId.shortName}",
                usedCache = usedCache
            )
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun synthesizeFittedClip(
        modelId: TtsModelId,
        speakerId: Int,
        hindiText: String,
        targetWindowMs: Long,
        availableWindowMs: Long,
        outFile: File
    ): Boolean {
        var speed = TimelineMath.estimateInitialModelSpeed(
            hindiText = hindiText,
            targetWindowMs = targetWindowMs,
            availableWindowMs = availableWindowMs,
            modelId = modelId,
            speakerId = speakerId
        )

        var ok = ttsEngine.synthesizeToWav(modelId, speakerId, hindiText, speed, outFile)
        if (!ok) return false

        repeat(2) {
            currentCoroutineContext().ensureActive()
            val trimmedMs = measureTrimmedDurationMs(outFile) ?: return ok
            val fasterSpeed = TimelineMath.computeResynthesisSpeed(
                currentSpeed = speed,
                measuredTrimmedMs = trimmedMs,
                availableWindowMs = availableWindowMs
            ) ?: return ok

            Log.d(TAG, "Re-synthesizing ${modelId.shortName} clip (${trimmedMs}ms > ${availableWindowMs}ms) at ${"%.2f".format(fasterSpeed)}x")
            val retryFile = File(outFile.parentFile, "${outFile.name}.retry.wav")
            val retryOk = ttsEngine.synthesizeToWav(modelId, speakerId, hindiText, fasterSpeed, retryFile)
            if (retryOk && retryFile.length() > 44L) {
                retryFile.copyTo(outFile, overwrite = true)
                retryFile.delete()
                speed = fasterSpeed
                ok = true
            } else {
                retryFile.delete()
                return ok
            }
        }
        return ok
    }

    private fun measureTrimmedDurationMs(wavFile: File): Long? {
        return try {
            val clip = WavFileCodec.readAsMonoFloat(wavFile, targetSampleRate = 16_000)
            val trimmed = TimelineMath.trimSilence(clip.samples, clip.sampleRate)
            if (trimmed.isEmpty()) 0L else TimelineMath.samplesToMs(trimmed.size.toLong(), clip.sampleRate)
        } catch (_: Exception) {
            null
        }
    }

    private fun createJobTempDir(): File =
        File(context.cacheDir, "$JOB_DIR_PREFIX${System.currentTimeMillis()}").apply { mkdirs() }

    private fun checkFreeDiskSpace(minFreeBytes: Long) {
        try {
            val avail = StatFs(context.cacheDir.absolutePath).availableBytes
            if (avail < minFreeBytes) {
                val mb = avail / (1024L * 1024L)
                throw IOException("Low storage space ($mb MB free). Please free at least ${minFreeBytes / (1024L * 1024L)} MB and try again.")
            }
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun checkFreeRam(minAvailMb: Long, label: String) {
        try {
            val am = context.getSystemService(ActivityManager::class.java) ?: return
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val availMb = info.availMem / (1024L * 1024L)
            if (info.lowMemory || availMb < minAvailMb) {
                Log.w(TAG, "Low RAM warning for $label: ${availMb}MB free (recommended ${minAvailMb}MB)")
                if (availMb < (minAvailMb * 0.55).toLong()) {
                    throw IOException(
                        "Not enough free RAM for $label (${availMb} MB free, need about $minAvailMb MB). Close background apps and retry."
                    )
                }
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
