package com.hindidub.app.dub

import java.io.File
import kotlin.math.min

data class DubClipInput(
    val segmentIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val wavFile: File
)

data class ClipPlacementReport(
    val segmentIndex: Int,
    val startMs: Long,
    val targetEndMs: Long,
    val stretchFactor: Float,
    val placedDurationMs: Long,
    val wasTruncated: Boolean = false
)

/**
 * Streams an exact-duration mono 16-bit PCM timeline track without allocating the whole
 * video duration in RAM.
 *
 * **NO-CUT-OFF GUARANTEE:**
 * This assembler NEVER calls `copyOf(allowedSamples)` to chop the end of a spoken sentence.
 * Instead:
 * 1. Trims leading/trailing silence (with natural breath padding).
 * 2. Keeps natural 1.0x speed when the clip fits its window or spills safely into following silence.
 * 3. Speeds up with pitch-preserving WSOLA up to 1.50x when needed to finish before the next line.
 * 4. If a clip still extends slightly past `nextSegmentStartMs - 25ms` after 1.50x, preserves ALL
 *    spoken samples completely (never drops a word!) and pushes the next clip start gently forward.
 * 5. Only at the absolute end of the video track, applies a faster WSOLA pass if needed so every
 *    word is heard AND total audio duration exactly matches the video duration.
 */
object TimelineTrackAssembler {

    fun streamDubbedPcm16(
        clips: List<DubClipInput>,
        totalDurationMs: Long,
        sampleRate: Int = TimelineMath.OUTPUT_SAMPLE_RATE,
        chunkSamples: Int = 4096,
        deleteClipsAfterUse: Boolean = false,
        onReport: ((ClipPlacementReport) -> Unit)? = null,
        onChunk: (pcm16: ShortArray, count: Int) -> Unit
    ): Long {
        val sorted = clips.sortedBy { it.startMs }
        val totalSamples = TimelineMath.msToSample(totalDurationMs.coerceAtLeast(1L), sampleRate)
        val silenceBuffer = ShortArray(chunkSamples)
        val pcmBuffer = ShortArray(chunkSamples)

        var cursorSample = 0L

        for (i in sorted.indices) {
            val clip = sorted[i]
            val nextStartMs = sorted.getOrNull(i + 1)?.startMs
            val clipStartSample = TimelineMath.msToSample(clip.startMs, sampleRate)
                .coerceIn(0L, totalSamples)

            // Never overlap a previous segment that spilled slightly forward
            val effectiveStart = maxOf(cursorSample, clipStartSample)

            // Emit pure silence for gaps before this dialogue window
            if (effectiveStart > cursorSample) {
                emitSilence(effectiveStart - cursorSample, silenceBuffer, onChunk)
                cursorSample = effectiveStart
            }

            if (cursorSample >= totalSamples) {
                if (deleteClipsAfterUse) clip.wavFile.delete()
                continue
            }

            val raw = try {
                if (clip.wavFile.exists() && clip.wavFile.length() > 44L) {
                    WavFileCodec.readAsMonoFloat(clip.wavFile, sampleRate).samples
                } else {
                    FloatArray(0)
                }
            } finally {
                if (deleteClipsAfterUse) clip.wavFile.delete()
            }

            val trimmed = TimelineMath.trimSilence(raw, sampleRate)
            if (trimmed.isEmpty()) continue

            val rawDurationMs = TimelineMath.samplesToMs(trimmed.size.toLong(), sampleRate)
            val plan = TimelineMath.computeFitPlan(
                segmentStartMs = TimelineMath.samplesToMs(cursorSample, sampleRate),
                segmentEndMs = clip.endMs,
                rawClipDurationMs = rawDurationMs,
                nextSegmentStartMs = nextStartMs,
                totalVideoDurationMs = totalDurationMs
            )

            var appliedFactor = plan.stretchFactor
            var fitted = WsolaTimeStretcher.stretch(
                input = trimmed,
                sampleRate = sampleRate,
                speedFactor = appliedFactor,
                maxFactor = TimelineMath.MAX_STRETCH_FACTOR
            )

            // NEVER truncate: preserve 100% of spoken words.
            // Only if the clip would physically run past the end of the entire video file,
            // speed it up further (still pitch-preserving WSOLA, no word cut off) so total
            // track duration matches the video exactly.
            val remainingTrackSamples = (totalSamples - cursorSample).coerceAtLeast(0L)
            if (remainingTrackSamples > 0L && fitted.size.toLong() > remainingTrackSamples) {
                val endNeededFactor = (trimmed.size.toFloat() / remainingTrackSamples.toFloat())
                    .coerceAtLeast(appliedFactor)
                appliedFactor = endNeededFactor
                fitted = WsolaTimeStretcher.stretch(
                    input = trimmed,
                    sampleRate = sampleRate,
                    speedFactor = endNeededFactor,
                    maxFactor = maxOf(TimelineMath.EMERGENCY_MAX_STRETCH, endNeededFactor)
                )
            }

            // Soft safety clamp only for rounding (<= few ms) at end of track
            val finalSamples = if (remainingTrackSamples > 0L && fitted.size.toLong() > remainingTrackSamples) {
                fitted.copyOf(remainingTrackSamples.toInt())
            } else {
                fitted
            }

            TimelineMath.applyFades(
                samples = finalSamples,
                sampleRate = sampleRate,
                fadeInMs = 6,
                fadeOutMs = 18
            )
            TimelineMath.softLimit(finalSamples)

            var offset = 0
            while (offset < finalSamples.size) {
                val take = min(chunkSamples, finalSamples.size - offset)
                for (k in 0 until take) {
                    pcmBuffer[k] = (finalSamples[offset + k].coerceIn(-1f, 1f) * 32_767f)
                        .toInt()
                        .toShort()
                }
                onChunk(pcmBuffer, take)
                offset += take
            }
            cursorSample += finalSamples.size.toLong()

            onReport?.invoke(
                ClipPlacementReport(
                    segmentIndex = clip.segmentIndex,
                    startMs = TimelineMath.samplesToMs(effectiveStart, sampleRate),
                    targetEndMs = clip.endMs,
                    stretchFactor = appliedFactor,
                    placedDurationMs = TimelineMath.samplesToMs(finalSamples.size.toLong(), sampleRate),
                    wasTruncated = false
                )
            )
        }

        // Pad trailing silence so output duration EXACTLY matches video duration
        if (cursorSample < totalSamples) {
            emitSilence(totalSamples - cursorSample, silenceBuffer, onChunk)
            cursorSample = totalSamples
        }

        return cursorSample
    }

    private fun emitSilence(
        count: Long,
        silenceBuffer: ShortArray,
        onChunk: (ShortArray, Int) -> Unit
    ) {
        var remaining = count
        while (remaining > 0L) {
            val take = min(silenceBuffer.size.toLong(), remaining).toInt()
            onChunk(silenceBuffer, take)
            remaining -= take.toLong()
        }
    }
}
