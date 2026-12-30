package com.hindidub.app.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishSingleLineProtocolTest {

    @Test
    fun systemPrompt_matchesVerbatimAndContainsZeroExamples() {
        val expected = "You are a translator for Hindi dubbing. Translate the user's English line into everyday spoken Hinglish, the way normal people talk in India, written in Roman letters. Keep common English words people naturally say. Not shuddh/formal Hindi. Translate ONLY the line given, exactly its meaning — do not add anything, do not remove anything, do not invent content. Keep names and numbers correct. Keep the line about the same spoken length as the original. Output ONLY the translated line in Roman Hinglish. No explanation, no quotes, no numbering, nothing extra."
        assertEquals(expected, HinglishSingleLineProtocol.SYSTEM_PROMPT)
        assertFalse(HinglishSingleLineProtocol.SYSTEM_PROMPT.lowercase().contains("example"))
        assertFalse(HinglishSingleLineProtocol.SYSTEM_PROMPT.lowercase().contains("boss"))
        assertFalse(HinglishSingleLineProtocol.SYSTEM_PROMPT.lowercase().contains("difficult"))
        assertFalse(HinglishSingleLineProtocol.SYSTEM_PROMPT.lowercase().contains("subscribe"))
    }

    @Test
    fun validateRomanHinglish_acceptsCleanRomanLine() {
        val eng = "There was such a person in this world."
        val out = "Is duniya mein ek aisa insaan tha."
        assertEquals(out, HinglishSingleLineProtocol.validateRomanHinglish(eng, out))
    }

    @Test
    fun validateRomanHinglish_rejectsExampleLeakageAndDevanagariAndEcho() {
        val eng = "There was such a person in this world."
        assertNull(HinglishSingleLineProtocol.validateRomanHinglish(eng, "Ye level bahut difficult hai, humein pehle boss ko defeat karna hoga."))
        assertNull(HinglishSingleLineProtocol.validateRomanHinglish(eng, "इस दुनिया में एक ऐसा इंसान था।"))
        assertNull(HinglishSingleLineProtocol.validateRomanHinglish(eng, eng))
        assertNull(HinglishSingleLineProtocol.validateRomanHinglish(eng, "   "))
    }

    @Test
    fun validateRomanHinglish_stripsQuotesPrefixAndThinkingTags() {
        val eng = "Download this video and watch it with your friends."
        val raw = "<think>translating</think>\n\"1. Is video ko download karo aur apne friends ke saath dekho.\""
        assertEquals(
            "Is video ko download karo aur apne friends ke saath dekho.",
            HinglishSingleLineProtocol.validateRomanHinglish(eng, raw)
        )
    }

    @Test
    fun computeMaxOutputTokens_isAtLeastThreeTimesInput() {
        val short = "Wait, I will tell you the whole story."
        val cap = HinglishSingleLineProtocol.computeMaxOutputTokens(short)
        assertTrue(cap >= short.length) // comfortably >= 3x token count
        assertNotNull(cap)
    }
}
