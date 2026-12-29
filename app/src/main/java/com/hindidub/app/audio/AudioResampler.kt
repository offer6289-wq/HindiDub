package com.hindidub.app.audio

import kotlin.math.floor

/**
 * Stateful streaming resampler that converts arbitrary multi-channel PCM float frames
 * into 16 kHz mono float samples in [-1, 1], maintaining exact phase across chunks so
 * long videos never drift or glitch at chunk boundaries.
 */
class StreamingMonoResampler(
    private val inputSampleRate: Int,
    private val channelCount: Int,
    private val targetSampleRate: Int = 16_000
) {
    private val step: Double = inputSampleRate.toDouble() / targetSampleRate.toDouble()
    private var nextInputPos: Double = 0.0
    private var prevSample: Float = 0f
    private var hasPrev: Boolean = false
    private var outBuffer = FloatArray(16_384)

    /**
     * Feeds interleaved mono/multi-channel samples and emits resampled 16 kHz mono floats.
     * Note: [inputSamples] length must be divisible by [channelCount] (trailing partial frame ignored).
     */
    fun process(interleavedSamples: FloatArray, sampleCount: Int = interleavedSamples.size): FloatArray {
        val frames = sampleCount / channelCount.coerceAtLeast(1)
        if (frames <= 0) return FloatArray(0)

        // Mix down current chunk to mono
        val mono = FloatArray(frames)
        if (channelCount <= 1) {
            System.arraycopy(interleavedSamples, 0, mono, 0, frames)
        } else {
            val inv = 1f / channelCount.toFloat()
            var idx = 0
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channelCount) {
                    sum += interleavedSamples[idx++]
                }
                mono[f] = (sum * inv).coerceIn(-1f, 1f)
            }
        }

        if (inputSampleRate == targetSampleRate) {
            prevSample = mono[frames - 1]
            hasPrev = true
            return mono
        }

        val estimatedOut = (frames / step).toInt() + 4
        if (outBuffer.size < estimatedOut) {
            outBuffer = FloatArray(estimatedOut)
        }
        var outCount = 0

        // Sample index space: -1 is prevSample (if hasPrev), 0..frames-1 are mono[0..frames-1]
        var pos = nextInputPos
        while (pos < frames - 1) {
            val base = floor(pos).toInt()
            val frac = (pos - base).toFloat()
            val s0 = if (base < 0) {
                if (hasPrev) prevSample else mono[0]
            } else {
                mono[base]
            }
            val s1 = if (base + 1 < 0) {
                if (hasPrev) prevSample else mono[0]
            } else {
                mono[base + 1]
            }
            if (outCount >= outBuffer.size) {
                outBuffer = outBuffer.copyOf(outBuffer.size * 2)
            }
            outBuffer[outCount++] = (s0 + (s1 - s0) * frac).coerceIn(-1f, 1f)
            pos += step
        }

        // Preserve fractional position relative to the next chunk's index 0
        nextInputPos = pos - frames.toDouble()
        prevSample = mono[frames - 1]
        hasPrev = true

        return outBuffer.copyOf(outCount)
    }

    fun reset() {
        nextInputPos = 0.0
        prevSample = 0f
        hasPrev = false
    }
}
