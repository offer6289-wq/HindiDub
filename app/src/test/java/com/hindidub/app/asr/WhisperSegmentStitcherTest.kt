package com.hindidub.app.asr

import com.hindidub.app.model.TranscriptSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperSegmentStitcherTest {

    @Test
    fun parseChunkJson_extractsSegmentsAndWordTimestampsWithOffset() {
        val json = """
            {"segments":[{"t0":1000,"t1":3200,"noSpeech":0.05,"text":"Hello world!","tokens":[{"t":" Hello","t0":1000,"t1":1500},{"t":" world","t0":1550,"t1":2100},{"t":"!","t0":2100,"t1":2200}]}]}
        """.trimIndent()
        val raw = WhisperSegmentStitcher.parseChunkJson(json, chunkOffsetMs = 28_000L)
        assertEquals(1, raw.size)
        assertEquals(29_000L, raw[0].startMs)
        assertEquals(31_200L, raw[0].endMs)
        assertEquals("Hello world!", raw[0].text)
        assertEquals(3, raw[0].tokens.size)
    }

    @Test
    fun stitchSegments_deduplicatesOverlapZoneAndPreservesOrder() {
        val existing = mutableListOf<TranscriptSegment>()
        val chunk1 = listOf(
            WhisperRawSegment(0L, 4_000L, 0.02f, "Welcome to this tutorial.", emptyList()),
            WhisperRawSegment(27_500L, 29_900L, 0.04f, "Now open the settings menu.", emptyList())
        )
        WhisperSegmentStitcher.stitchSegments(existing, chunk1, overlapCutoffMs = 0L, totalDurationMs = 60_000L)
        assertEquals(2, existing.size)

        // Chunk 2 starts at 28s with 2s overlap (cutoff = 30s) and repeats the overlapping sentence
        val chunk2 = listOf(
            WhisperRawSegment(28_000L, 30_000L, 0.04f, "Now open the settings menu.", emptyList()),
            WhisperRawSegment(28_500L, 29_800L, 0.1f, "open the settings", emptyList()),
            WhisperRawSegment(30_200L, 34_000L, 0.03f, "Tap on the audio option.", emptyList())
        )
        val added = WhisperSegmentStitcher.stitchSegments(existing, chunk2, overlapCutoffMs = 30_000L, totalDurationMs = 60_000L)
        assertEquals(1, added.size)
        assertEquals(3, existing.size)
        assertEquals("Tap on the audio option.", existing.last().text)
        assertEquals(3, existing.last().index)
    }

    @Test
    fun stitchSegments_skipsNonSpeechMarkersAndClampsOverlap() {
        val existing = mutableListOf<TranscriptSegment>()
        val raw = listOf(
            WhisperRawSegment(0L, 2_000L, 0.9f, "[BLANK_AUDIO]", emptyList()),
            WhisperRawSegment(2_100L, 5_000L, 0.05f, "First sentence.", emptyList()),
            WhisperRawSegment(4_800L, 7_500L, 0.05f, "Second sentence.", emptyList())
        )
        WhisperSegmentStitcher.stitchSegments(existing, raw, overlapCutoffMs = 0L, totalDurationMs = 10_000L)
        assertEquals(2, existing.size)
        assertTrue("Second segment must not overlap first", existing[1].startMs >= existing[0].endMs)
    }

    @Test
    fun looksClearlyNonEnglish_flagsForeignMarkersAndNonLatinScript() {
        val english = listOf(
            WhisperRawSegment(0L, 3_000L, 0.05f, "This is a simple English sentence about gaming.", emptyList())
        )
        assertFalse(WhisperSegmentStitcher.looksClearlyNonEnglish(english))

        val foreignTag = listOf(
            WhisperRawSegment(0L, 3_000L, 0.2f, "(speaking in foreign language)", emptyList())
        )
        assertTrue(WhisperSegmentStitcher.looksClearlyNonEnglish(foreignTag))

        val nonLatin = listOf(
            WhisperRawSegment(0L, 3_000L, 0.1f, "नमस्ते दोस्तों आज हम एक नया वीडियो बनाने जा रहे हैं", emptyList())
        )
        assertTrue(WhisperSegmentStitcher.looksClearlyNonEnglish(nonLatin))
    }
}
