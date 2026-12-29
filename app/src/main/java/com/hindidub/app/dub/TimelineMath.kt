package com.hindidub.app.dub

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.tanh

/**
 * Pure Kotlin timeline placement and fit calculations.
 * Enforces strict sync with the original speech windows while keeping stretch rates natural.
 */
object TimelineMath {
    const val MIN_STRETCH_FACTOR = 0.7f
    const val MAX_STRETCH_FACTOR = 1.4f
    const val OUTPUT_SAMPLE_RATE = 44_100
    const val GUARD_GAP_MS = 25L
    const val MIN_CLIP_DURATION_MS = 60L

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
     * Computes how much to speed up (> 1.0) or gently slow down (< 1.0) a synthesized
     * Hindi clip so it aligns with its original dialogue window `[startMs, endMs]`.
     *
     * Rules:
     * - Start time is ALWAYS pinned to the original segment's `startMs`.
     * - Stretch factor is strictly clamped to `[0.7f, 1.4f]` so voice never sounds broken.
     * - Never overlaps the next segment's start (leaves a small guard gap).
     * - If the clip is still longer than `maxAllowedDurationMs` after 1.4x speed-up,
     *   `willTruncate` is true and the assembler applies a smooth fade-out at the boundary.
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
        val rawRatio = safeClipMs.toFloat() / targetWindowMs.toFloat()

        val stretchFactor = when {
            rawRatio > 1.02f -> rawRatio.coerceIn(1.0f, MAX_STRETCH_FACTOR)
            // Only slow down gently when the Hindi clip is noticeably shorter than the window,
            // aiming for ~85% fill so natural phrasing isn't overly dragged out.
            rawRatio < 0.78f -> (safeClipMs.toFloat() / (targetWindowMs.toFloat() * 0.85f))
                .coerceIn(MIN_STRETCH_FACTOR, 1.0f)
            else -> 1.0f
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
     * Suggests an initial Android TTS speech rate hint (`0.75f..1.35f`) based on the
     * ratio of spoken text length to segment duration, before fine-tuning with WSOLA.
     */
    fun estimateInitialTtsRate(hindiText: String, targetWindowMs: Long): Float {
        if (targetWindowMs <= 0L) return 1.0f
        val nonSpaceChars = hindiText.count { !it.isWhitespace() }
        if (nonSpaceChars == 0) return 1.0f
        // Typical Android Hindi TTS speaks ~13-14 Devanagari chars/sec at 1.0x rate
        val estimatedSec = nonSpaceChars / 13.5f
        val windowSec = targetWindowMs / 1000f
        val ratio = estimatedSec / windowSec
        return when {
            ratio > 1.15f -> ratio.coerceIn(1.0f, 1.35f)
            ratio < 0.65f -> (ratio / 0.75f).coerceIn(0.80f, 1.0f)
            else -> 1.0f
        }
    }

    /**
     * Trims leading and trailing near-silence added by Android TTS engines while keeping
     * a small natural padding around the speech.
     */
    fun trimSilence(
        samples: FloatArray,
        sampleRate: Int,
        threshold: Float = 0.008f,
        padMs: Int = 15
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

    /**
     * Applies smooth linear fade-in and fade-out ramps to prevent clicks/pops.
     */
    fun applyFades(
        samples: FloatArray,
        sampleRate: Int,
        fadeInMs: Int = 6,
        fadeOutMs: Int = 20
    ) {
        if (samples.isEmpty()) return
        val fadeInLen = min(samples.size / 2, (sampleRate * fadeInMs) / 1000)
        val fadeOutLen = min(samples.size / 2, (sampleRate * fadeOutMs) / 1000)

        for (i in 0 until fadeInLen) {
            val g = i.toFloat() / fadeInLen.toFloat()
            samples[i] *= g
        }
        for (i in 0 until fadeOutLen) {
            val g = (fadeOutLen - 1 - i).toFloat() / fadeOutLen.toFloat()
            val idx = samples.size - fadeOutLen + i
            samples[idx] *= g
        }
    }

    /**
     * Soft limiter so clips stay clean and never harsh-clip when converted to 16-bit PCM.
     */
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
