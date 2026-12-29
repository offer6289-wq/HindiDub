package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineMathTest {

    @Test
    fun computeFitPlan_keepsNatural1xWhenClipFitsWindow() {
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
    fun computeFitPlan_spillsGentlyIntoFollowingSilenceWithoutOverlapping() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 14_000L, // 4s window
            rawClipDurationMs = 4_800L, // 0.8s longer, but 2s silence follows
            nextSegmentStartMs = 16_000L,
            totalVideoDurationMs = 60_000L
        )
        // Allowed gentle speed-up <= 1.08x when silence absorbs spillover
        assertTrue(plan.stretchFactor in 1.0f..1.081f)
        assertFalse(plan.willTruncate)
    }

    @Test
    fun computeFitPlan_clampsGentleWsolaAt1_18xWhenNextLineIsClose() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 12_000L,
            rawClipDurationMs = 6_000L,
            nextSegmentStartMs = 12_050L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(TimelineMath.MAX_STRETCH_FACTOR, plan.stretchFactor, 0.001f)
        assertTrue(plan.willTruncate)
        assertEquals(12_025L, plan.maxAllowedEndMs)
    }

    @Test
    fun computeFitPlan_clampsSlowDownAtMin0_88x() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 5_000L,
            segmentEndMs = 10_000L,
            rawClipDurationMs = 1_500L,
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
        for (i in 300 until 600) samples[i] = 0.5f
        val trimmed = TimelineMath.trimSilence(samples, sr, threshold = 0.01f, padMs = 20)
        assertEquals(340, trimmed.size)
    }

    @Test
    fun applyFades_zerosExactEdges() {
        val samples = FloatArray(2000) { 0.8f }
        TimelineMath.applyFades(samples, sampleRate = 1000, fadeInMs = 10, fadeOutMs = 20)
        assertEquals(0f, samples.first(), 1e-5f)
        assertEquals(0f, samples.last(), 1e-5f)
        assertEquals(0.8f, samples[1000], 1e-5f)
    }

    @Test
    fun estimateInitialModelSpeed_staysWithinModelRange() {
        val fast = TimelineMath.estimateInitialModelSpeed("यह एक बहुत लंबा वाक्य है जो बहुत जल्दी बोलना पड़ेगा ताकि समय में फिट हो सके।", 1500L)
        val slow = TimelineMath.estimateInitialModelSpeed("हाँ", 5000L)
        assertEquals(TimelineMath.MAX_MODEL_SPEED, fast, 0.001f)
        assertEquals(TimelineMath.MIN_MODEL_SPEED, slow, 0.001f)
    }
}
