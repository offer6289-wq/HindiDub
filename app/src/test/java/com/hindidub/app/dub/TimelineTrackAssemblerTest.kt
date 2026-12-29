package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class TimelineTrackAssemblerTest {

    @Test
    fun streamDubbedPcm16_placesClipsAtExactWindowsAndKeepsSilenceExact() {
        val sr = 16_000
        val totalDurationMs = 10_000L // 10 seconds total
        val clip1 = File.createTempFile("hd_c1_", ".wav")
        val clip2 = File.createTempFile("hd_c2_", ".wav")

        try {
            // Clip 1: 1.0s tone placed at 00:02.00 -> 00:03.00
            val tone1 = FloatArray(sr) { i -> 0.5f * sin(2.0 * PI * 440.0 * i / sr).toFloat() }
            WavFileCodec.writeMono16BitWav(clip1, tone1, sr)

            // Clip 2: 1.0s tone placed at 00:07.00 -> 00:08.00
            val tone2 = FloatArray(sr) { i -> 0.5f * sin(2.0 * PI * 330.0 * i / sr).toFloat() }
            WavFileCodec.writeMono16BitWav(clip2, tone2, sr)

            val output = ArrayList<Short>(sr * 10)
            val totalEmitted = TimelineTrackAssembler.streamDubbedPcm16(
                clips = listOf(
                    DubClipInput(segmentIndex = 2, startMs = 7_000L, endMs = 8_000L, wavFile = clip2),
                    DubClipInput(segmentIndex = 1, startMs = 2_000L, endMs = 3_000L, wavFile = clip1)
                ),
                totalDurationMs = totalDurationMs,
                sampleRate = sr,
                chunkSamples = 1024,
                deleteClipsAfterUse = false
            ) { chunk, count ->
                for (i in 0 until count) output.add(chunk[i])
            }

            // 1) EXACT duration match
            val expectedSamples = TimelineMath.msToSample(totalDurationMs, sr)
            assertEquals(expectedSamples, totalEmitted)
            assertEquals(expectedSamples.toInt(), output.size)

            // 2) Initial silence [0s, 1.95s] must be pure digital zero
            for (i in 0 until (sr * 195 / 100)) {
                assertEquals("Expected silence at sample $i", 0.toShort(), output[i])
            }

            // 3) Window 1 [2.1s, 2.9s] must have strong Hindi audio energy
            val win1Peak = (sr * 21 / 10 until sr * 29 / 10).maxOf { abs(output[it].toInt()) }
            assertTrue("Expected audible clip 1, got peak=$win1Peak", win1Peak > 5_000)

            // 4) Middle silence gap [3.2s, 6.9s] must remain pure digital zero
            for (i in (sr * 32 / 10) until (sr * 69 / 10)) {
                assertEquals("Expected middle silence gap at sample $i", 0.toShort(), output[i])
            }

            // 5) Window 2 [7.1s, 7.9s] must have strong Hindi audio energy
            val win2Peak = (sr * 71 / 10 until sr * 79 / 10).maxOf { abs(output[it].toInt()) }
            assertTrue("Expected audible clip 2, got peak=$win2Peak", win2Peak > 5_000)

            // 6) Trailing silence [8.2s, 10.0s] must remain pure digital zero
            for (i in (sr * 82 / 10) until output.size) {
                assertEquals("Expected trailing silence at sample $i", 0.toShort(), output[i])
            }
        } finally {
            clip1.delete()
            clip2.delete()
        }
    }
}
