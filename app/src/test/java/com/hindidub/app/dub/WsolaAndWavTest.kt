package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class WsolaAndWavTest {

    @Test
    fun wsola_speedUp1_4xProducesShorterClipWithSimilarAmplitude() {
        val sr = 24_000
        val input = FloatArray(sr) { i ->
            0.5f * sin(2.0 * PI * 220.0 * i / sr).toFloat()
        }
        val out = WsolaTimeStretcher.stretch(input, sr, speedFactor = 1.4f)
        val expected = (sr / 1.4f).toDouble()
        assertEquals(expected, out.size.toDouble(), sr * 0.04)
        assertTrue(out.maxOf { abs(it) } > 0.35f)
    }

    @Test
    fun wsola_slowDown0_7xProducesLongerClipWithSimilarAmplitude() {
        val sr = 24_000
        val input = FloatArray(sr) { i ->
            0.5f * sin(2.0 * PI * 220.0 * i / sr).toFloat()
        }
        val out = WsolaTimeStretcher.stretch(input, sr, speedFactor = 0.7f)
        val expected = (sr / 0.7f).toDouble()
        assertEquals(expected, out.size.toDouble(), sr * 0.05)
        assertTrue(out.maxOf { abs(it) } > 0.35f)
    }

    @Test
    fun wavCodec_roundTripResamplesAndPreservesSignal() {
        val tmp = File.createTempFile("hindidub_wav_test_", ".wav")
        try {
            val sr = 24_000
            val samples = FloatArray(sr / 2) { i ->
                0.6f * sin(2.0 * PI * 300.0 * i / sr).toFloat()
            }
            WavFileCodec.writeMono16BitWav(tmp, samples, sr)

            val decoded = WavFileCodec.readAsMonoFloat(tmp, targetSampleRate = 44_100)
            assertEquals(44_100, decoded.sampleRate)
            assertEquals(22_050.0, decoded.samples.size.toDouble(), 10.0)
            assertEquals(0.6, decoded.samples.maxOf { abs(it) }.toDouble(), 0.03)
        } finally {
            tmp.delete()
        }
    }
}
