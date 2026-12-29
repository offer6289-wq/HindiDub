package com.hindidub.app.dub

import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentMergerTest {

    @Test
    fun mergesShortAdjacentFragmentsIntoOneFlowingSentence() {
        val s1 = TranscriptSegment(
            index = 1, startMs = 1_000L, endMs = 1_600L, text = "Hello,",
            words = listOf(TranscriptWord("Hello,", 1_000L, 1_600L))
        )
        val s2 = TranscriptSegment(
            index = 2, startMs = 1_800L, endMs = 3_200L, text = "how are you today?",
            words = listOf(
                TranscriptWord("how", 1_800L, 2_100L),
                TranscriptWord("are", 2_150L, 2_400L),
                TranscriptWord("you", 2_450L, 2_700L),
                TranscriptWord("today?", 2_750L, 3_200L)
            )
        )
        val merged = SegmentMerger.mergeShortSegments(listOf(s1, s2))
        assertEquals(1, merged.size)
        assertEquals(1_000L, merged[0].startMs)
        assertEquals(3_200L, merged[0].endMs)
        assertEquals("Hello, how are you today?", merged[0].text)
    }

    @Test
    fun preservesSeparateSegmentsAcrossLargeSilenceGap() {
        val s1 = TranscriptSegment(
            index = 1, startMs = 1_000L, endMs = 1_700L, text = "Wait.",
            words = listOf(TranscriptWord("Wait.", 1_000L, 1_700L))
        )
        val s2 = TranscriptSegment(
            index = 2, startMs = 4_000L, endMs = 5_500L, text = "Let's go now.",
            words = listOf(TranscriptWord("Let's", 4_000L, 4_400L), TranscriptWord("go", 4_500L, 4_800L), TranscriptWord("now.", 4_900L, 5_500L))
        )
        val merged = SegmentMerger.mergeShortSegments(listOf(s1, s2))
        assertEquals(2, merged.size)
        assertEquals(1_000L, merged[0].startMs)
        assertEquals(4_000L, merged[1].startMs)
    }
}
