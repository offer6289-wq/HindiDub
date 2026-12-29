package com.hindidub.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StreamingMonoResamplerTest {

    @Test
    fun stereo48kToMono16k_producesExpectedLengthAndPreservesAmplitude() {
        val resampler = StreamingMonoResampler(inputSampleRate = 48_000, channelCount = 2, targetSampleRate = 16_000)
        // 1 second of stereo 48kHz = 48,000 frames (96,000 interleaved samples)
        val frames = 48_000
        val input = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = 0.5f * sin(2.0 * PI * 440.0 * i / 48_000.0).toFloat()
            input[i * 2] = s
            input[i * 2 + 1] = s
        }

        // Feed in small chunks to verify streaming boundary continuity
        var totalOut = 0
        var maxAmp = 0f
        val chunkFrames = 1024
        var frameOffset = 0
        while (frameOffset < frames) {
            val take = minOf(chunkFrames, frames - frameOffset)
            val chunk = input.copyOfRange(frameOffset * 2, (frameOffset + take) * 2)
            val out = resampler.process(chunk)
            totalOut += out.size
            for (v in out) {
                val a = abs(v)
                if (a > maxAmp) maxAmp = a
            }
            frameOffset += take
        }

        // Should be within a few samples of 16,000
        assertEquals(16_000.0, totalOut.toDouble(), 5.0)
        assertEquals(0.5, maxAmp.toDouble(), 0.03)
    }

    @Test
    fun passthrough16kMono_returnsExactValues() {
        val resampler = StreamingMonoResampler(inputSampleRate = 16_000, channelCount = 1, targetSampleRate = 16_000)
        val input = floatArrayOf(0.1f, -0.2f, 0.3f, 0.4f)
        val out = resampler.process(input)
        assertEquals(4, out.size)
        for (i in input.indices) {
            assertEquals(input[i], out[i], 1e-6f)
        }
    }

    @Test
    fun stereoOppositePhases_cancelToSilence() {
        val resampler = StreamingMonoResampler(inputSampleRate = 16_000, channelCount = 2, targetSampleRate = 16_000)
        val input = floatArrayOf(0.8f, -0.8f, -0.5f, 0.5f, 0.3f, -0.3f)
        val out = resampler.process(input)
        assertEquals(3, out.size)
        assertTrue(out.all { abs(it) < 1e-6f })
    }
}
