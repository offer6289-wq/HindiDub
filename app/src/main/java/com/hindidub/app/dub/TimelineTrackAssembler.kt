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
    val wasTruncated: Boolean
)

/**
 * Streams an exact-duration mono 16-bit PCM timeline track without allocating the whole
 * video duration in RAM. Silence gaps remain pure digital zero, and each Hindi clip is
 * trimmed, WSOLA time-fitted (0.7x-1.4x), faded, soft-limited, and placed at its exact
 * original `startMs`.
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
        val silenceBuffer = ShortArray(chunkSamples) // all zeros
        val pcmBuffer = ShortArray(chunkSamples)

        var cursorSample = 0L

        for (i in sorted.indices) {
            val clip = sorted[i]
            val nextStartMs = sorted.getOrNull(i + 1)?.startMs
            val clipStartSample = TimelineMath.msToSample(clip.startMs, sampleRate)
                .coerceIn(0L, totalSamples)

            // If a previous clip somehow ran past this start, clamp forward safely
            val effectiveStart = maxOf(cursorSample, clipStartSample)

            // Emit pure silence for the gap before this dialogue window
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

            val stretched = WsolaTimeStretcher.stretch(
                input = trimmed,
                sampleRate = sampleRate,
                speedFactor = plan.stretchFactor
            )

            val remainingTrackSamples = (totalSamples - cursorSample).coerceAtLeast(0L)
            val allowedSamples = minOf(plan.maxAllowedSamples, remainingTrackSamples).toInt()
            if (allowedSamples <= 0) continue
            val willTruncate = stretched.size > allowedSamples
            val finalSamples = if (willTruncate) {
                stretched.copyOf(allowedSamples)
            } else {
                stretched
            }

            TimelineMath.applyFades(
                samples = finalSamples,
                sampleRate = sampleRate,
                fadeInMs = 6,
                fadeOutMs = if (willTruncate) 30 else 18
            )
            TimelineMath.softLimit(finalSamples)

            // Emit fitted clip in fixed-size 16-bit PCM chunks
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
                    stretchFactor = plan.stretchFactor,
                    placedDurationMs = TimelineMath.samplesToMs(finalSamples.size.toLong(), sampleRate),
                    wasTruncated = willTruncate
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
