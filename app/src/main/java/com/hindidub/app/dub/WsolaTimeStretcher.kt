package com.hindidub.app.dub

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin pitch-preserving WSOLA (Waveform Similarity Overlap-Add) time-stretcher.
 *
 * speedFactor > 1.0 speeds up playback (shorter duration, e.g. 1.4x -> ~71% length).
 * speedFactor < 1.0 slows down playback (longer duration, e.g. 0.7x -> ~143% length).
 */
object WsolaTimeStretcher {

    fun stretch(
        input: FloatArray,
        sampleRate: Int,
        speedFactor: Float,
        maxFactor: Float = TimelineMath.MAX_STRETCH_FACTOR
    ): FloatArray {
        val factor = speedFactor.coerceIn(
            TimelineMath.MIN_STRETCH_FACTOR,
            maxFactor
        )
        if (input.isEmpty() || abs(factor - 1.0f) < 0.025f) {
            return input.copyOf()
        }

        // Window ~24 ms, synthesis hop = half window (50% overlap -> COLA with Hann window)
        val rawWin = ((sampleRate * 0.024).roundToInt()).coerceAtLeast(128)
        val winSize = if (rawWin % 2 == 0) rawWin else rawWin + 1
        val synHop = winSize / 2
        val anaHop = synHop * factor.toDouble()
        val searchRadius = max(32, (sampleRate * 0.008).roundToInt())

        if (input.size <= winSize + searchRadius) {
            // Very short clip: simple linear resample fallback
            return linearResampleLength(input, max(1, (input.size / factor).roundToInt()))
        }

        val targetOutLen = max(winSize, (input.size / factor).roundToInt())
        val output = FloatArray(targetOutLen + winSize)
        val weight = FloatArray(targetOutLen + winSize)

        val window = FloatArray(winSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i.toDouble() / winSize.toDouble()))).toFloat()
        }

        // Copy first frame directly
        var outPos = 0
        for (i in 0 until winSize) {
            output[i] = input[i] * window[i]
            weight[i] = window[i]
        }

        var prevBestInPos = 0
        var frameIdx = 1

        while (true) {
            outPos = frameIdx * synHop
            if (outPos >= targetOutLen) break

            val expectedInPos = (frameIdx * anaHop).roundToInt()
            if (expectedInPos >= input.size - winSize) break

            // Reference overlap region follows the previous frame naturally
            val refStart = prevBestInPos + synHop
            val bestInPos = if (refStart + synHop <= input.size) {
                findBestOffset(
                    input = input,
                    refStart = refStart,
                    expectedStart = expectedInPos,
                    compareLen = synHop,
                    searchRadius = searchRadius,
                    winSize = winSize
                )
            } else {
                expectedInPos
            }

            for (i in 0 until winSize) {
                val srcIdx = bestInPos + i
                if (srcIdx >= input.size) break
                val w = window[i]
                output[outPos + i] += input[srcIdx] * w
                weight[outPos + i] += w
            }

            prevBestInPos = bestInPos
            frameIdx++
        }

        val result = FloatArray(targetOutLen)
        for (i in 0 until targetOutLen) {
            val w = weight[i]
            result[i] = if (w > 1e-4f) (output[i] / w).coerceIn(-1f, 1f) else 0f
        }
        return result
    }

    private fun findBestOffset(
        input: FloatArray,
        refStart: Int,
        expectedStart: Int,
        compareLen: Int,
        searchRadius: Int,
        winSize: Int
    ): Int {
        val minStart = max(0, expectedStart - searchRadius)
        val maxStart = min(input.size - winSize, expectedStart + searchRadius)
        if (minStart >= maxStart) return expectedStart.coerceIn(0, (input.size - winSize).coerceAtLeast(0))

        var bestOffset = expectedStart.coerceIn(minStart, maxStart)
        var bestScore = Float.NEGATIVE_INFINITY

        // Step by 2 for fast correlation on mobile CPUs with virtually identical alignment
        var candidate = minStart
        while (candidate <= maxStart) {
            var corr = 0f
            var energy = 0f
            var k = 0
            while (k < compareLen) {
                val r = input[refStart + k]
                val c = input[candidate + k]
                corr += r * c
                energy += c * c
                k += 2
            }
            val score = if (energy > 1e-6f) corr / kotlin.math.sqrt(energy) else corr
            if (score > bestScore) {
                bestScore = score
                bestOffset = candidate
            }
            candidate += 2
        }
        return bestOffset
    }

    private fun linearResampleLength(input: FloatArray, outLen: Int): FloatArray {
        if (outLen <= 1 || input.size <= 1) return input.copyOf(outLen)
        val out = FloatArray(outLen)
        val scale = (input.size - 1).toDouble() / (outLen - 1).toDouble()
        for (i in 0 until outLen) {
            val pos = i * scale
            val base = pos.toInt().coerceIn(0, input.size - 2)
            val frac = (pos - base).toFloat()
            out[i] = input[base] + (input[base + 1] - input[base]) * frac
        }
        return out
    }
}
