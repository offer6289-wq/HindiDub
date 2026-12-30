package com.hindidub.app.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishBatchProtocolTest {

    @Test
    fun systemPrompt_containsThreeExamplesAndDevanagariRule() {
        val prompt = HinglishBatchProtocol.SYSTEM_PROMPT
        assertTrue(prompt.contains("Devanagari"))
        assertTrue(prompt.contains("ये लेवल बहुत डिफिकल्ट है"))
        assertTrue(prompt.contains("पहले ऐप को डाउनलोड करो"))
        assertTrue(prompt.contains("सब्सक्राइब करना मत भूलना"))
    }

    @Test
    fun parseAndValidateBatch_acceptsValidNumberedDevanagariLines() {
        val raw = """
            1. ये लेवल बहुत डिफिकल्ट है, हमें पहले बॉस को डिफीट करना होगा।
            2. अपने फोन में सेटिंग्स मेनू ओपन करो।
            3. वीडियो को लाइक और चैनल को सब्सक्राइब करो।
        """.trimIndent()

        val parsed = HinglishBatchProtocol.parseAndValidateBatch(raw, expectedCount = 3)
        assertNotNull(parsed)
        assertEquals(3, parsed!!.size)
        assertTrue(parsed[0].startsWith("ये लेवल"))
        assertFalse(parsed[0].startsWith("1."))
        assertEquals("अपने फोन में सेटिंग्स मेनू ओपन करो।", parsed[1])
    }

    @Test
    fun parseAndValidateBatch_rejectsWrongLineCount() {
        val raw = """
            1. ये पहला लाइन है।
            2. ये दूसरा लाइन है।
        """.trimIndent()
        assertNull(HinglishBatchProtocol.parseAndValidateBatch(raw, expectedCount = 3))

        val tooMany = """
            1. ये पहला लाइन है।
            2. ये दूसरा लाइन है।
            3. ये तीसरा लाइन है।
            4. ये चौथा लाइन है।
        """.trimIndent()
        assertNull(HinglishBatchProtocol.parseAndValidateBatch(tooMany, expectedCount = 3))
    }

    @Test
    fun parseAndValidateBatch_rejectsRomanLetterLeakage() {
        val raw = """
            1. ये level बहुत difficult है।
            2. अपने फोन में सेटिंग्स खोलो।
        """.trimIndent()
        assertNull(HinglishBatchProtocol.parseAndValidateBatch(raw, expectedCount = 2))
    }

    @Test
    fun parseAndValidateBatch_reordersOutOfOrderNumberedLines() {
        val raw = """
            2. दूसरी लाइन यहाँ है।
            1. पहली लाइन यहाँ है।
        """.trimIndent()
        val parsed = HinglishBatchProtocol.parseAndValidateBatch(raw, expectedCount = 2)
        assertNotNull(parsed)
        assertEquals("पहली लाइन यहाँ है।", parsed!![0])
        assertEquals("दूसरी लाइन यहाँ है।", parsed[1])
    }

    @Test
    fun parseSingleLine_stripsQuotesAndBulletPrefixes() {
        val parsed = HinglishBatchProtocol.parseSingleLine("→ \"ये गेम बहुत आसान है।\"")
        assertEquals("ये गेम बहुत आसान है।", parsed)
        assertNull(HinglishBatchProtocol.parseSingleLine("This game is easy"))
        assertNull(HinglishBatchProtocol.parseSingleLine("ये game आसान है"))
    }

    @Test
    fun parseAndValidateBatch_stripsQwen3ThinkingBlocks() {
        val raw = """
            <think>
            Let me translate these two lines naturally into Devanagari Hinglish.
            </think>
            1. ये लेवल बहुत डिफिकल्ट है।
            2. अपने फोन की सेटिंग्स ओपन करो।
        """.trimIndent()
        val parsed = HinglishBatchProtocol.parseAndValidateBatch(raw, expectedCount = 2)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals("ये लेवल बहुत डिफिकल्ट है।", parsed[0])
        assertEquals("अपने फोन की सेटिंग्स ओपन करो।", parsed[1])
    }
}
