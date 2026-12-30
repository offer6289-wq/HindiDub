package com.hindidub.app.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RomanToDevanagariTest {

    @Test
    fun transliterate_convertsCommonHinglishLinesToDevanagari() {
        val line1 = RomanToDevanagari.transliterate("Is duniya mein ek aisa insaan tha.")
        assertTrue(RomanToDevanagari.containsDevanagari(line1))
        assertTrue(line1.contains("दुनिया"))
        assertTrue(line1.contains("इंसान"))

        val line2 = RomanToDevanagari.transliterate("Is video ko download karo aur apne friends ke saath dekho.")
        assertTrue(line2.contains("वीडियो"))
        assertTrue(line2.contains("डाउनलोड"))
        assertTrue(line2.contains("फ्रेंड्स"))
        assertTrue(line2.contains("देखो"))

        val line3 = RomanToDevanagari.transliterate("Ruko, main tumhe poori story bataunga.")
        assertTrue(line3.contains("रुको"))
        assertTrue(line3.contains("स्टोरी"))
        assertTrue(line3.contains("बताऊँगा"))
    }

    @Test
    fun transliterate_leavesExistingDevanagariUntouched() {
        val dev = "ये पहले से हिंदी में है।"
        assertEquals(dev, RomanToDevanagari.transliterate(dev))
    }

    @Test
    fun transliterate_handlesUnknownWordsPhonetically() {
        val out = RomanToDevanagari.transliterate("namaskar dost")
        assertTrue(RomanToDevanagari.containsDevanagari(out))
        assertTrue(out.contains("दोस्त"))
    }
}
