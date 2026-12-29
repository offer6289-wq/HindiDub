package com.hindidub.app.dub

import org.junit.Assert.assertEquals
import org.junit.Test

class HindiTextNormalizerTest {

    @Test
    fun cleansUrlsSymbolsAndConvertsPeriodToDanda() {
        val raw = "नमस्ते [test] https://example.com 50% & ₹100."
        val normalized = HindiTextNormalizer.normalizeForTts(raw)
        assertEquals("नमस्ते test 50 प्रतिशत और रुपये 100।", normalized)
    }

    @Test
    fun convertsDevanagariDigitsToAsciiAndCollapsesPunctuation() {
        val raw = "२०२६... बहुत   अच्छा!!"
        val normalized = HindiTextNormalizer.normalizeForTts(raw)
        assertEquals("2026। बहुत अच्छा!", normalized)
    }

    @Test
    fun returnsEmptyForPunctuationOnlyInput() {
        assertEquals("", HindiTextNormalizer.normalizeForTts("... *** []"))
    }
}
