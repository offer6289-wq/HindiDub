package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            val tone1 = FloatArray(sr) { i -> 0.5f * sin(2.0 * PI * 440.0 * i / sr).toFloat() }
            WavFileCodec.writeMono16BitWav(clip1, tone1, sr)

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

            val expectedSamples = TimelineMath.msToSample(totalDurationMs, sr)
            assertEquals(expectedSamples, totalEmitted)
            assertEquals(expectedSamples.toInt(), output.size)

            for (i in 0 until (sr * 195 / 100)) {
                assertEquals("Expected silence at sample $i", 0.toShort(), output[i])
            }

            val win1Peak = (sr * 21 / 10 until sr * 29 / 10).maxOf { abs(output[it].toInt()) }
            assertTrue("Expected audible clip 1, got peak=$win1Peak", win1Peak > 5_000)

            for (i in (sr * 32 / 10) until (sr * 69 / 10)) {
                assertEquals("Expected middle silence gap at sample $i", 0.toShort(), output[i])
            }

            val win2Peak = (sr * 71 / 10 until sr * 79 / 10).maxOf { abs(output[it].toInt()) }
            assertTrue("Expected audible clip 2, got peak=$win2Peak", win2Peak > 5_000)

            for (i in (sr * 82 / 10) until output.size) {
                assertEquals("Expected trailing silence at sample $i", 0.toShort(), output[i])
            }
        } finally {
            clip1.delete()
            clip2.delete()
        }
    }

    @Test
    fun streamDubbedPcm16_longHindiSegmentInShortWindowIsSpedUpAndNeverTruncated() {
        val sr = 16_000
        val totalDurationMs = 8_000L
        val longClip = File.createTempFile("hd_long_", ".wav")
        val nextClip = File.createTempFile("hd_next_", ".wav")

        try {
            // Long 2.8s clip with distinct higher-frequency tail marker in its last 300ms
            // placed into a tight 2.0s window right before the next segment at 00:03.05
            val longSamples = FloatArray((sr * 2.8).toInt()) { i ->
                val freq = if (i >= (sr * 2.5).toInt()) 880.0 else 330.0
                0.5f * sin(2.0 * PI * freq * i / sr).toFloat()
            }
            WavFileCodec.writeMono16BitWav(longClip, longSamples, sr)

            val nextSamples = FloatArray(sr) { i -> 0.5f * sin(2.0 * PI * 220.0 * i / sr).toFloat() }
            WavFileCodec.writeMono16BitWav(nextClip, nextSamples, sr)

            val reports = mutableListOf<ClipPlacementReport>()
            val output = ArrayList<Short>(sr * 8)
            val totalEmitted = TimelineTrackAssembler.streamDubbedPcm16(
                clips = listOf(
                    DubClipInput(segmentIndex = 0, startMs = 1_000L, endMs = 3_000L, wavFile = longClip),
                    DubClipInput(segmentIndex = 1, startMs = 3_050L, endMs = 4_500L, wavFile = nextClip)
                ),
                totalDurationMs = totalDurationMs,
                sampleRate = sr,
                chunkSamples = 1024,
                deleteClipsAfterUse = false,
                onReport = { reports.add(it) }
            ) { chunk, count ->
                for (i in 0 until count) output.add(chunk[i])
            }

            assertEquals(TimelineMath.msToSample(totalDurationMs, sr), totalEmitted)
            assertEquals(2, reports.size)

            val longReport = reports.first { it.segmentIndex == 0 }
            val normalReport = reports.first { it.segmentIndex == 1 }

            // Long segment MUST be sped up and NEVER truncated!
            assertFalse("Long Hindi segment must never be truncated", longReport.wasTruncated)
            assertTrue("Expected speed-up > 1.2x for long clip, got ${longReport.stretchFactor}", longReport.stretchFactor > 1.2f)
            assertTrue("Expected full sped-up clip energy preserved", longReport.placedDurationMs >= 1_800L)

            // Normal segment stays at natural 1.0x speed
            assertEquals(1.0f, normalReport.stretchFactor, 0.001f)
            assertFalse(normalReport.wasTruncated)
        } finally {
            longClip.delete()
            nextClip.delete()
        }
    }
}
