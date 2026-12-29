package com.hindidub.app.dub

import android.content.Context
import android.net.Uri
import android.util.Log
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.media.VideoMuxerEngine
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.translate.HindiTranslator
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
 * Orchestrates the complete on-device Hindi dubbing pipeline for a local video:
 * 1. Listening (TinyASR with Silero VAD + word timestamps)
 * 2. Translating (ML Kit on-device segment-by-segment -> preserves timestamps)
 * 3. Creating Hindi voice (Android TextToSpeech synthesizeToFile per segment)
 * 4. Building video (WSOLA time-fit 0.7x-1.4x, exact-duration silent track, AAC encode,
 *    copy original video track via MediaMuxer, save via MediaStore to Movies/HindiDub)
 */
class DubbingPipeline(
    private val context: Context,
    private val transcriber: TinyAsrTranscriber,
    private val translator: HindiTranslator,
    private val ttsSynthesizer: HindiTtsSynthesizer
) {

    suspend fun dubLocalVideo(
        uri: Uri,
        displayName: String,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onSegmentsUpdated: (List<TranscriptSegment>) -> Unit
    ): SavedDubResult {
        val jobTempDir = File(context.cacheDir, "dub_job_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        val clipsDir = File(jobTempDir, "tts_clips").apply { mkdirs() }

        try {
            // Check Hindi TTS voice BEFORE spending minutes transcribing & translating
            onStage(PipelineStage.SYNTHESIZING, 0f, "Checking Hindi voice on phone...")
            when (val ttsCheck = ttsSynthesizer.initializeAndCheckHindi()) {
                is TtsCheckResult.MissingHindiVoice -> throw MissingHindiTtsException()
                is TtsCheckResult.Error -> throw IOException(ttsCheck.message)
                is TtsCheckResult.Ready -> {
                    Log.i(TAG, "TTS check OK: ${ttsCheck.voiceLabel} (offline=${ttsCheck.isOffline})")
                }
            }

            currentCoroutineContext().ensureActive()

            // Step 1: Speech-to-text with exact word/sentence timestamps
            val rawSegments = transcriber.transcribeVideo(
                uri = uri,
                language = sourceLanguage,
                durationMs = durationMs,
                onStage = onStage,
                onSegment = onSegment
            )

            if (rawSegments.isEmpty()) {
                throw IOException("No speech was detected in this video, so there is nothing to dub.")
            }

            currentCoroutineContext().ensureActive()

            // Step 2: Translate each segment to Hindi (preserving startMs/endMs)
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

            // Step 3: Synthesize Hindi voice clip per segment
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

            // Step 4: Time-fit (WSOLA 0.7x-1.4x), place on silent exact-duration track, encode AAC, mux, save
            val effectiveDurationMs = durationMs.coerceAtLeast(
                translatedSegments.maxOfOrNull { it.endMs } ?: 1000L
            )
            val muxResult = withContext(Dispatchers.IO) {
                VideoMuxerEngine.muxDubbedVideoAndSaveToGallery(
                    context = context,
                    sourceVideoUri = uri,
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
        } finally {
            // Always clean up temp files on success, error, or cancellation
            runCatching { jobTempDir.deleteRecursively() }
        }
    }

    companion object {
        private const val TAG = "DubbingPipeline"
    }
}
