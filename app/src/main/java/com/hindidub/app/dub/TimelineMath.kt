package com.hindidub.app.dub

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.tanh

/**
 * Pure Kotlin timeline placement and smooth fit calculations.
 *
 * Strategy for smooth, non-stuttering Hindi dubs:
 * 1. Prefer the neural TTS model's own speed parameter (`0.85f..1.25f`).
 * 2. Apply only **gentle** WSOLA time-stretching (`0.88f..1.18f`) if the synthesized
 *    clip still differs from its window.
 * 3. If a clip is still slightly longer than the original speech window (`endMs`),
 *    allow it to spill naturally into the following silence gap without ever overlapping
 *    the next segment (`nextStartMs - 25ms`).
 * 4. Apply soft fade-in/fade-out ramps and silence trimming with natural breath padding.
 */
object TimelineMath {
    const val MIN_STRETCH_FACTOR = 0.88f
    const val MAX_STRETCH_FACTOR = 1.18f
    const val MIN_MODEL_SPEED = 0.85f
    const val MAX_MODEL_SPEED = 1.25f
    const val OUTPUT_SAMPLE_RATE = 44_100
    const val GUARD_GAP_MS = 25L
    const val MIN_CLIP_DURATION_MS = 80L

    data class FitPlan(
        val startMs: Long,
        val targetEndMs: Long,
        val maxAllowedEndMs: Long,
        val rawClipDurationMs: Long,
        val stretchFactor: Float,
        val expectedDurationMs: Long,
        val maxAllowedDurationMs: Long,
        val willTruncate: Boolean
    ) {
        val targetWindowMs: Long get() = (targetEndMs - startMs).coerceAtLeast(MIN_CLIP_DURATION_MS)
        val startSample: Long get() = msToSample(startMs)
        val maxAllowedSamples: Long get() = msToSample(maxAllowedDurationMs)
    }

    fun msToSample(ms: Long, sampleRate: Int = OUTPUT_SAMPLE_RATE): Long {
        if (ms <= 0L) return 0L
        return ((ms.toDouble() * sampleRate.toDouble()) / 1000.0).roundToLong()
    }

    fun samplesToMs(samples: Long, sampleRate: Int = OUTPUT_SAMPLE_RATE): Long {
        if (samples <= 0L) return 0L
        return ((samples.toDouble() * 1000.0) / sampleRate.toDouble()).roundToLong()
    }

    /**
     * Computes a gentle WSOLA stretch factor clamped to `[0.88f, 1.18f]`.
     * Allows natural spillover into the following silence gap up to `nextSegmentStartMs - 25ms`
     * before applying any speed-up or fade-out truncation.
     */
    fun computeFitPlan(
        segmentStartMs: Long,
        segmentEndMs: Long,
        rawClipDurationMs: Long,
        nextSegmentStartMs: Long?,
        totalVideoDurationMs: Long
    ): FitPlan {
        val safeTotalMs = totalVideoDurationMs.coerceAtLeast(1L)
        val startMs = segmentStartMs.coerceIn(0L, safeTotalMs)
        val targetEndMs = segmentEndMs.coerceIn(startMs + 1L, safeTotalMs)
        val targetWindowMs = (targetEndMs - startMs).coerceAtLeast(MIN_CLIP_DURATION_MS)

        val maxEndByNext = if (nextSegmentStartMs != null) {
            (nextSegmentStartMs - GUARD_GAP_MS).coerceAtLeast(startMs + 1L)
        } else {
            safeTotalMs
        }
        val maxAllowedEndMs = min(maxEndByNext, safeTotalMs).coerceAtLeast(startMs + 1L)
        val maxAllowedDurationMs = (maxAllowedEndMs - startMs).coerceAtLeast(1L)

        val safeClipMs = rawClipDurationMs.coerceAtLeast(1L)

        val stretchFactor = when {
            // If clip fits comfortably inside available space (including trailing silence before next line),
            // keep it completely natural at 1.0x! Only speed up gently if it would collide.
            safeClipMs <= targetWindowMs -> {
                val ratio = safeClipMs.toFloat() / targetWindowMs.toFloat()
                if (ratio < 0.65f) {
                    (safeClipMs.toFloat() / (targetWindowMs.toFloat() * 0.78f))
                        .coerceIn(MIN_STRETCH_FACTOR, 1.0f)
                } else {
                    1.0f
                }
            }
            safeClipMs <= maxAllowedDurationMs -> {
                // Slightly longer than original endMs, but fits inside silence gap: keep gentle (<= 1.08x)
                val targetRatio = safeClipMs.toFloat() / targetWindowMs.toFloat()
                min(targetRatio, 1.08f).coerceIn(1.0f, MAX_STRETCH_FACTOR)
            }
            else -> {
                // Would collide with next segment: apply gentle WSOLA speed-up up to 1.18x max
                (safeClipMs.toFloat() / maxAllowedDurationMs.toFloat())
                    .coerceIn(1.0f, MAX_STRETCH_FACTOR)
            }
        }

        val expectedMs = (safeClipMs.toDouble() / stretchFactor.toDouble()).roundToLong().coerceAtLeast(1L)
        val willTruncate = expectedMs > maxAllowedDurationMs

        return FitPlan(
            startMs = startMs,
            targetEndMs = targetEndMs,
            maxAllowedEndMs = maxAllowedEndMs,
            rawClipDurationMs = safeClipMs,
            stretchFactor = stretchFactor,
            expectedDurationMs = expectedMs,
            maxAllowedDurationMs = maxAllowedDurationMs,
            willTruncate = willTruncate
        )
    }

    /**
     * Suggests a native neural TTS model speed (`0.85f..1.25f`) based on Hindi text length
     * and the original segment window. Using the model's own duration control produces far
     * smoother, more natural Hindi than heavy post-hoc time stretching.
     */
    fun estimateInitialModelSpeed(hindiText: String, targetWindowMs: Long): Float {
        if (targetWindowMs <= 0L) return 1.0f
        val nonSpaceChars = hindiText.count { !it.isWhitespace() }
        if (nonSpaceChars == 0) return 1.0f
        // Empirical average across Piper (~14 chars/s), Kokoro (~14 chars/s), Supertonic (~11-13 chars/s)
        val estimatedSec = nonSpaceChars / 13.0f
        val windowSec = targetWindowMs / 1000f
        val ratio = estimatedSec / windowSec
        return when {
            ratio > 1.12f -> ratio.coerceIn(1.0f, MAX_MODEL_SPEED)
            ratio < 0.72f -> (ratio / 0.80f).coerceIn(MIN_MODEL_SPEED, 1.0f)
            else -> 1.0f
        }
    }

    /**
     * Trims leading and trailing near-silence added by TTS engines while preserving
     * natural breath padding.
     */
    fun trimSilence(
        samples: FloatArray,
        sampleRate: Int,
        threshold: Float = 0.008f,
        padMs: Int = 20
    ): FloatArray {
        if (samples.isEmpty()) return samples
        var first = 0
        while (first < samples.size && abs(samples[first]) < threshold) {
            first++
        }
        if (first >= samples.size) return FloatArray(0)

        var last = samples.size - 1
        while (last > first && abs(samples[last]) < threshold) {
            last--
        }

        val padSamples = (sampleRate * padMs) / 1000
        val start = max(0, first - padSamples)
        val end = min(samples.size, last + 1 + padSamples)
        return samples.copyOfRange(start, end)
    }

    fun applyFades(
        samples: FloatArray,
        sampleRate: Int,
        fadeInMs: Int = 8,
        fadeOutMs: Int = 24
    ) {
        if (samples.isEmpty()) return
        val fadeInLen = min(samples.size / 2, (sampleRate * fadeInMs) / 1000)
        val fadeOutLen = min(samples.size / 2, (sampleRate * fadeOutMs) / 1000)

        for (i in 0 until fadeInLen) {
            samples[i] *= i.toFloat() / fadeInLen.toFloat()
        }
        for (i in 0 until fadeOutLen) {
            val idx = samples.size - fadeOutLen + i
            samples[idx] *= (fadeOutLen - 1 - i).toFloat() / fadeOutLen.toFloat()
        }
    }

    fun softLimit(samples: FloatArray, drive: Float = 1.0f) {
        for (i in samples.indices) {
            val x = samples[i] * drive
            samples[i] = if (abs(x) <= 0.85f) {
                x
            } else {
                tanh(x.toDouble()).toFloat().coerceIn(-0.98f, 0.98f)
            }
        }
    }
}
