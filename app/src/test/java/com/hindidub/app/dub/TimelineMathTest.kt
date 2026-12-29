package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineMathTest {

    @Test
    fun computeFitPlan_keepsExactStartAndNormalRateWhenClipFits() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 14_000L,
            rawClipDurationMs = 3_600L,
            nextSegmentStartMs = 16_000L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(10_000L, plan.startMs)
        assertEquals(1.0f, plan.stretchFactor, 0.01f)
        assertFalse(plan.willTruncate)
    }

    @Test
    fun computeFitPlan_speedsUpWithinCapWhenClipSlightlyLong() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 14_000L, // 4s window
            rawClipDurationMs = 5_000L, // 5s Hindi -> needs 1.25x speed-up
            nextSegmentStartMs = 15_000L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(1.25f, plan.stretchFactor, 0.01f)
        assertEquals(4_000L, plan.expectedDurationMs)
        assertFalse(plan.willTruncate)
    }

    @Test
    fun computeFitPlan_clampsSpeedUpAtMax1_4xAndMarksTruncateIfNoGap() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 12_000L, // 2s window
            rawClipDurationMs = 6_000L, // way too long (would need 3.0x)
            nextSegmentStartMs = 12_050L, // almost no gap
            totalVideoDurationMs = 60_000L
        )
        assertEquals(TimelineMath.MAX_STRETCH_FACTOR, plan.stretchFactor, 0.001f)
        assertTrue(plan.willTruncate)
        assertEquals(12_025L, plan.maxAllowedEndMs)
    }

    @Test
    fun computeFitPlan_clampsSlowDownAtMin0_7xWhenClipVeryShort() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 5_000L,
            segmentEndMs = 10_000L, // 5s window
            rawClipDurationMs = 1_500L, // very short
            nextSegmentStartMs = 12_000L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(TimelineMath.MIN_STRETCH_FACTOR, plan.stretchFactor, 0.001f)
        assertFalse(plan.willTruncate)
    }

    @Test
    fun computeFitPlan_clampsEndToTotalVideoDuration() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 18_000L,
            segmentEndMs = 20_000L,
            rawClipDurationMs = 4_000L,
            nextSegmentStartMs = null,
            totalVideoDurationMs = 20_000L
        )
        assertEquals(20_000L, plan.maxAllowedEndMs)
        assertTrue(plan.willTruncate)
    }

    @Test
    fun trimSilence_removesLeadingAndTrailingZerosWithPadding() {
        val sr = 1000
        val samples = FloatArray(1000)
        // Put audible speech at 300..600 ms
        for (i in 300 until 600) samples[i] = 0.5f

        val trimmed = TimelineMath.trimSilence(samples, sr, threshold = 0.01f, padMs = 15)
        // Expected roughly 300ms + 2*15ms = 330 samples
        assertEquals(330, trimmed.size)
    }

    @Test
    fun applyFades_zerosExactEdges() {
        val samples = FloatArray(2000) { 0.8f }
        TimelineMath.applyFades(samples, sampleRate = 1000, fadeInMs = 10, fadeOutMs = 20)
        assertEquals(0f, samples.first(), 1e-5f)
        assertEquals(0f, samples.last(), 1e-5f)
        assertEquals(0.8f, samples[1000], 1e-5f)
    }
}
