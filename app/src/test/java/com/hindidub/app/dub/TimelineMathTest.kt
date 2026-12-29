package com.hindidub.app.dub

import com.hindidub.app.settings.TtsModelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertEquals(1.0f, plan.stretchFactor, 0.001f)
        assertFalse(plan.usedEmergencyFit)
    }

    @Test
    fun computeFitPlan_spillsNaturallyIntoFollowingSilenceAt1x() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 14_000L, // 4s original dialogue
            rawClipDurationMs = 4_800L, // 0.8s longer, but 2s silence follows
            nextSegmentStartMs = 16_000L,
            totalVideoDurationMs = 60_000L
        )
        // Fits comfortably before next segment (15_975ms) -> no speed-up needed!
        assertEquals(1.0f, plan.stretchFactor, 0.001f)
        assertEquals(15_975L, plan.maxAllowedEndMs)
        assertFalse(plan.usedEmergencyFit)
    }

    @Test
    fun computeFitPlan_speedsUpLongClipWithoutTruncationUpTo1_50x() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 12_000L,
            rawClipDurationMs = 2_800L,
            nextSegmentStartMs = 12_050L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(12_025L, plan.maxAllowedEndMs)
        assertTrue(plan.stretchFactor in 1.35f..TimelineMath.MAX_STRETCH_FACTOR)
        assertFalse(plan.usedEmergencyFit)
    }

    @Test
    fun computeFitPlan_marksEmergencyFitWhenNeededExceeds1_50x() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 10_000L,
            segmentEndMs = 12_000L,
            rawClipDurationMs = 6_000L,
            nextSegmentStartMs = 12_050L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(TimelineMath.MAX_STRETCH_FACTOR, plan.stretchFactor, 0.001f)
        assertTrue(plan.usedEmergencyFit)
        assertEquals(12_025L, plan.maxAllowedEndMs)
    }

    @Test
    fun computeFitPlan_doesNotSlowDownShortClip() {
        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 5_000L,
            segmentEndMs = 10_000L,
            rawClipDurationMs = 1_500L,
            nextSegmentStartMs = 12_000L,
            totalVideoDurationMs = 60_000L
        )
        assertEquals(1.0f, plan.stretchFactor, 0.001f)
        assertFalse(plan.usedEmergencyFit)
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
        assertTrue(plan.usedEmergencyFit)
    }

    @Test
    fun estimateInitialModelSpeed_keepsNormalLinesAt1xAndSpeedsUpLongLines() {
        val longText = "यह एक बहुत लंबा वाक्य है जो बहुत जल्दी बोलना पड़ेगा ताकि समय में फिट हो सके और कोई भी शब्द न कटे।"
        val normalText = "नमस्ते दोस्तों"
        val fast = TimelineMath.estimateInitialModelSpeed(
            hindiText = longText,
            targetWindowMs = 1_800L,
            availableWindowMs = 1_900L,
            modelId = TtsModelId.SUPERTONIC,
            speakerId = 5
        )
        val normal = TimelineMath.estimateInitialModelSpeed(
            hindiText = normalText,
            targetWindowMs = 3_000L,
            availableWindowMs = 3_500L,
            modelId = TtsModelId.PIPER,
            speakerId = 0
        )
        assertEquals(TimelineMath.MAX_MODEL_SPEED, fast, 0.001f)
        assertEquals(1.0f, normal, 0.001f)
    }

    @Test
    fun computeResynthesisSpeed_requestsFasterPassUntilMaxOrFit() {
        // Fits already -> null
        assertNull(TimelineMath.computeResynthesisSpeed(1.0f, measuredTrimmedMs = 2_800L, availableWindowMs = 3_000L))
        // Too long -> faster speed requested
        val faster = TimelineMath.computeResynthesisSpeed(1.0f, measuredTrimmedMs = 3_600L, availableWindowMs = 3_000L)
        assertNotNull(faster)
        assertTrue(faster!! in 1.15f..TimelineMath.MAX_MODEL_SPEED)
        // Already at max -> null (leave gentle residue to WSOLA)
        assertNull(
            TimelineMath.computeResynthesisSpeed(
                TimelineMath.MAX_MODEL_SPEED,
                measuredTrimmedMs = 3_600L,
                availableWindowMs = 3_000L
            )
        )
    }

    @Test
    fun computeResynthesisSpeed_nearMaxModelSpeedNeverThrowsEmptyRange() {
        // Exact values captured from user phone screenshots (Piper & Supertonic 3)
        val piperNext = TimelineMath.computeResynthesisSpeed(
            currentSpeed = 1.4205329f,
            measuredTrimmedMs = 7_500L,
            availableWindowMs = 6_120L
        )
        assertEquals(TimelineMath.MAX_MODEL_SPEED, piperNext!!, 0.001f)

        val supertonicNext = TimelineMath.computeResynthesisSpeed(
            currentSpeed = 1.4124363f,
            measuredTrimmedMs = 7_200L,
            availableWindowMs = 6_120L
        )
        assertEquals(TimelineMath.MAX_MODEL_SPEED, supertonicNext!!, 0.001f)

        // Boundary sweep from 0.85x to 1.50x must never throw
        var s = 0.85f
        while (s <= 1.50f) {
            val res = TimelineMath.computeResynthesisSpeed(s, measuredTrimmedMs = 8_000L, availableWindowMs = 4_000L)
            if (res != null) {
                assertTrue(res <= TimelineMath.MAX_MODEL_SPEED)
                assertTrue(res > s)
            }
            s += 0.01f
        }
    }

    @Test
    fun timelineBounds_segmentAtExactEndOfVideoNeverThrowsEmptyRange() {
        val avail = TimelineMath.computeAvailableWindowMs(
            segmentStartMs = 60_000L,
            segmentEndMs = 60_000L,
            nextSegmentStartMs = null,
            totalVideoDurationMs = 60_000L
        )
        assertTrue(avail >= 1L)

        val plan = TimelineMath.computeFitPlan(
            segmentStartMs = 60_000L,
            segmentEndMs = 60_500L,
            rawClipDurationMs = 500L,
            nextSegmentStartMs = null,
            totalVideoDurationMs = 60_000L
        )
        assertTrue(plan.maxAllowedDurationMs >= 1L)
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
}
