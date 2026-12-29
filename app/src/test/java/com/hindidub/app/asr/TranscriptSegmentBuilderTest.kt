package com.hindidub.app.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptSegmentBuilderTest {

    @Test
    fun parseWordsJson_handlesStandardTinyAsrOutput() {
        val json = """
            [{"text":"Hello,","start":0.52,"end":0.90},{"text":"world!","start":0.95,"end":1.42}]
        """.trimIndent()

        val words = TranscriptSegmentBuilder.parseWordsJson(json)
        assertEquals(2, words.size)
        assertEquals("Hello,", words[0].text)
        assertEquals(520L, words[0].startMs)
        assertEquals(900L, words[0].endMs)
        assertEquals("world!", words[1].text)
        assertEquals(950L, words[1].startMs)
        assertEquals(1420L, words[1].endMs)
    }

    @Test
    fun parseWordsJson_handlesEscapedQuotesAndJoinFlag() {
        val json = """[{"text":"He said \"hi\"","start":10.00,"end":11.20},{"text":",","start":11.20,"end":11.25,"join":true}]"""
        val words = TranscriptSegmentBuilder.parseWordsJson(json)
        assertEquals(2, words.size)
        assertEquals("""He said "hi"""", words[0].text)
        assertTrue(words[1].joinWithoutSpace)
        assertEquals("""He said "hi",""", TranscriptSegmentBuilder.joinWords(words))
    }

    @Test
    fun parseWordsJson_handlesEmptyAndWhitespace() {
        assertTrue(TranscriptSegmentBuilder.parseWordsJson("").isEmpty())
        assertTrue(TranscriptSegmentBuilder.parseWordsJson("[]").isEmpty())
    }

    @Test
    fun buildSegmentsFromPiece_splitsOnLargeSilenceGap() {
        val json = """
            [
              {"text":"First","start":10.00,"end":10.40},
              {"text":"line","start":10.45,"end":10.90},
              {"text":"Second","start":12.20,"end":12.60},
              {"text":"line","start":12.65,"end":13.10}
            ]
        """.trimIndent()
        val words = TranscriptSegmentBuilder.parseWordsJson(json)
        val segments = TranscriptSegmentBuilder.buildSegmentsFromPiece(words, startingIndex = 1)

        assertEquals(2, segments.size)
        assertEquals("First line", segments[0].text)
        assertEquals(10_000L, segments[0].startMs)
        assertEquals(10_900L, segments[0].endMs)
        assertEquals("Second line", segments[1].text)
        assertEquals(12_200L, segments[1].startMs)
        assertEquals(13_100L, segments[1].endMs)
    }

    @Test
    fun buildSegmentsFromPiece_clampsToTotalDuration() {
        val json = """[{"text":"Hello.","start":9.50,"end":10.80}]"""
        val words = TranscriptSegmentBuilder.parseWordsJson(json)
        val segments = TranscriptSegmentBuilder.buildSegmentsFromPiece(
            words = words,
            startingIndex = 1,
            totalDurationMs = 10_000L
        )
        assertEquals(1, segments.size)
        assertEquals(9_500L, segments[0].startMs)
        assertEquals(10_000L, segments[0].endMs)
    }

    @Test
    fun buildSegmentsFromPiece_splitsOnHindiDanda() {
        val json = """
            [
              {"text":"नमस्ते","start":1.00,"end":1.40},
              {"text":"आप","start":1.45,"end":1.65},
              {"text":"कैसे","start":1.70,"end":2.00},
              {"text":"हैं।","start":2.05,"end":2.35},
              {"text":"मैं","start":2.70,"end":2.90},
              {"text":"ठीक","start":2.95,"end":3.20},
              {"text":"हूँ।","start":3.25,"end":3.50}
            ]
        """.trimIndent()
        val words = TranscriptSegmentBuilder.parseWordsJson(json)
        val segments = TranscriptSegmentBuilder.buildSegmentsFromPiece(words, startingIndex = 1)
        assertEquals(2, segments.size)
        assertEquals("नमस्ते आप कैसे हैं।", segments[0].text)
        assertEquals("मैं ठीक हूँ।", segments[1].text)
    }

    @Test
    fun timecodeFormatter_formatsMinutesAndHours() {
        assertEquals("00:10.25", TimecodeFormatter.formatMs(10_250L))
        assertEquals("01:05", TimecodeFormatter.formatMs(65_000L, includeCentiseconds = false))
        assertEquals("1:02:03.40", TimecodeFormatter.formatMs(3_723_400L))
    }
}
