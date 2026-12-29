package com.hindidub.app.dub

import com.hindidub.app.settings.TtsModelId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.tanh

/**
 * Pure Kotlin timeline placement and **zero-truncation** speech-fitting math.
 *
 * Guarantees:
 * 1. Complete Hindi speech is NEVER truncated or fade-cut mid-sentence.
 * 2. Normal clips that already fit stay at natural 1.0x speed.
 * 3. Longer clips use the neural TTS model's own calibrated speed parameter first
 *    (up to 1.48x), with re-synthesis when the real synthesized audio is still long.
 * 4. Small excesses spill smoothly into the following silence gap without overlapping
 *    the next segment (`nextSegmentStartMs - 25ms`).
 * 5. Post-synthesis WSOLA time-stretching (up to 1.50x max normally) handles any
 *    remaining residue cleanly without losing a single word.
 */
object TimelineMath {
    const val MIN_STRETCH_FACTOR = 0.90f
    const val MAX_STRETCH_FACTOR = 1.50f
    const val EMERGENCY_MAX_STRETCH = 2.0f
    const val MIN_MODEL_SPEED = 0.88f
    const val MAX_MODEL_SPEED = 1.48f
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
        val usedEmergencyFit: Boolean = false
    ) {
        val targetWindowMs: Long get() = (targetEndMs - startMs).coerceAtLeast(MIN_CLIP_DURATION_MS)
        val startSample: Long get() = msToSample(startMs)
        val maxAllowedSamples: Long get() = msToSample(maxAllowedDurationMs)
    }

    /**
     * Empirical Devanagari non-space characters per second at 1.0x speed per model/voice.
     */
    fun calibratedCharsPerSecond(modelId: TtsModelId, speakerId: Int = 0): Float = when (modelId) {
        TtsModelId.PIPER -> 14.5f
        TtsModelId.KOKORO -> if (speakerId in 31..32) 13.0f else 13.8f
        TtsModelId.SUPERTONIC -> 11.2f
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
     * Computes the available window before the next segment starts (minus [GUARD_GAP_MS]),
     * clamped to [totalVideoDurationMs]. Allows speech to spill into following silence.
     */
    fun computeAvailableWindowMs(
        segmentStartMs: Long,
        segmentEndMs: Long,
        nextSegmentStartMs: Long?,
        totalVideoDurationMs: Long
    ): Long {
        val safeTotalMs = totalVideoDurationMs.coerceAtLeast(1L)
        val startMs = segmentStartMs.coerceIn(0L, (safeTotalMs - 1L).coerceAtLeast(0L))
        val targetEndMs = segmentEndMs.coerceIn(startMs + 1L, max(startMs + 1L, safeTotalMs))
        val maxEndByNext = if (nextSegmentStartMs != null) {
            (nextSegmentStartMs - GUARD_GAP_MS).coerceAtLeast(targetEndMs)
        } else {
            safeTotalMs
        }
        val maxAllowedEndMs = min(maxEndByNext, safeTotalMs).coerceAtLeast(startMs + 1L)
        return (maxAllowedEndMs - startMs).coerceAtLeast(1L)
    }

    /**
     * Computes the gentle WSOLA stretch factor so the **entire** Hindi clip fits cleanly
     * without ever truncating a single word.
     *
     * - Fits in `[startMs, endMs]` -> stays at natural `1.0f`.
     * - Fits in silence gap before next segment -> stays at `1.0f` (natural spillover!).
     * - Longer than available gap -> speeds up smoothly up to `1.50x` (`MAX_STRETCH_FACTOR`).
     */
    fun computeFitPlan(
        segmentStartMs: Long,
        segmentEndMs: Long,
        rawClipDurationMs: Long,
        nextSegmentStartMs: Long?,
        totalVideoDurationMs: Long
    ): FitPlan {
        val safeTotalMs = totalVideoDurationMs.coerceAtLeast(1L)
        val startMs = segmentStartMs.coerceIn(0L, (safeTotalMs - 1L).coerceAtLeast(0L))
        val targetEndMs = segmentEndMs.coerceIn(startMs + 1L, max(startMs + 1L, safeTotalMs))

        val maxEndByNext = if (nextSegmentStartMs != null) {
            (nextSegmentStartMs - GUARD_GAP_MS).coerceAtLeast(startMs + 1L)
        } else {
            safeTotalMs
        }
        val maxAllowedEndMs = min(maxEndByNext, safeTotalMs).coerceAtLeast(startMs + 1L)
        val maxAllowedDurationMs = (maxAllowedEndMs - startMs).coerceAtLeast(1L)
        val safeClipMs = rawClipDurationMs.coerceAtLeast(1L)

        var usedEmergency = false
        val stretchFactor = when {
            // Fits comfortably in original dialogue window or trailing silence gap -> keep natural 1.0x!
            safeClipMs <= maxAllowedDurationMs -> 1.0f
            else -> {
                val needed = safeClipMs.toFloat() / maxAllowedDurationMs.toFloat()
                if (needed <= MAX_STRETCH_FACTOR) {
                    needed
                } else {
                    usedEmergency = true
                    MAX_STRETCH_FACTOR
                }
            }
        }

        val expectedMs = (safeClipMs.toDouble() / stretchFactor.toDouble()).roundToLong().coerceAtLeast(1L)

        return FitPlan(
            startMs = startMs,
            targetEndMs = targetEndMs,
            maxAllowedEndMs = maxAllowedEndMs,
            rawClipDurationMs = safeClipMs,
            stretchFactor = stretchFactor,
            expectedDurationMs = expectedMs,
            maxAllowedDurationMs = maxAllowedDurationMs,
            usedEmergencyFit = usedEmergency
        )
    }

    /**
     * Estimates the initial native TTS model speed before synthesis using per-model/voice
     * character-rate calibration. Keeps normal lines at 1.0x and speeds up only when needed
     * to fit the available window (including following silence).
     */
    fun estimateInitialModelSpeed(
        hindiText: String,
        targetWindowMs: Long,
        availableWindowMs: Long = targetWindowMs,
        modelId: TtsModelId = TtsModelId.PIPER,
        speakerId: Int = 0
    ): Float {
        val effectiveWindow = max(targetWindowMs, availableWindowMs)
        if (effectiveWindow <= 0L) return 1.0f
        val nonSpaceChars = hindiText.count { !it.isWhitespace() }
        if (nonSpaceChars == 0) return 1.0f

        val cps = calibratedCharsPerSecond(modelId, speakerId)
        val estimatedSec = nonSpaceChars / cps
        val windowSec = effectiveWindow / 1000f
        val targetSec = targetWindowMs.coerceAtLeast(MIN_CLIP_DURATION_MS) / 1000f

        return when {
            // Already fits cleanly inside original dialogue window -> stay at natural 1.0x
            estimatedSec <= targetSec * 1.05f -> 1.0f
            // Fits comfortably in the following silence gap -> keep natural 1.0x
            estimatedSec <= windowSec * 0.98f -> 1.0f
            // Longer than available space -> speed up natively up to MAX_MODEL_SPEED (1.48x)
            else -> ((estimatedSec / windowSec) * 1.02f).coerceIn(1.0f, MAX_MODEL_SPEED)
        }
    }

    /**
     * Computes a faster re-synthesis model speed after measuring the real trimmed clip duration.
     * Returns null if no re-synthesis is needed (clip already fits, or already at max speed).
     */
    fun computeResynthesisSpeed(
        currentSpeed: Float,
        measuredTrimmedMs: Long,
        availableWindowMs: Long
    ): Float? {
        if (availableWindowMs <= 0L || measuredTrimmedMs <= availableWindowMs) return null
        if (currentSpeed >= MAX_MODEL_SPEED - 0.02f) return null
        val ratio = measuredTrimmedMs.toFloat() / availableWindowMs.toFloat()
        val minCandidate = min(currentSpeed + 0.08f, MAX_MODEL_SPEED)
        val candidate = (currentSpeed * ratio * 1.04f).coerceIn(minCandidate, MAX_MODEL_SPEED)
        return if (candidate > currentSpeed + 0.04f) candidate else null
    }

    /**
     * Trims leading and trailing near-silence added by TTS engines while preserving
     * natural breath padding so no consonant onset/offset is ever clipped.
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
        fadeInMs: Int = 6,
        fadeOutMs: Int = 18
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
