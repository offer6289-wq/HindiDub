package com.hindidub.app.cache

import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.TranscriptWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TranscriptCacheCodecTest {

    @Test
    fun roundTripsHindiSegmentsAndEscapedCharacters() {
        val entry = CachedTranscriptEntry(
            key = "abc123",
            durationMs = 12_500L,
            title = "Demo \"Video\"",
            createdAtMs = 1_700_000_000L,
            segments = listOf(
                TranscriptSegment(
                    index = 1,
                    startMs = 1000L,
                    endMs = 4200L,
                    text = "Hello \"world\"!",
                    translatedText = "नमस्ते \"दुनिया\"!",
                    words = listOf(
                        TranscriptWord("Hello", 1000L, 1500L, false),
                        TranscriptWord("\"world\"!", 1550L, 4200L, false)
                    )
                )
            )
        )

        val encoded = TranscriptCacheCodec.encode(entry)
        val decoded = TranscriptCacheCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(entry.key, decoded!!.key)
        assertEquals(entry.durationMs, decoded.durationMs)
        assertEquals(entry.title, decoded.title)
        assertEquals(1, decoded.segments.size)
        assertEquals("नमस्ते \"दुनिया\"!", decoded.segments[0].translatedText)
        assertEquals(2, decoded.segments[0].words.size)
    }
}
