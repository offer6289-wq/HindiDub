package com.hindidub.app.translate

import com.hindidub.app.asr.WhisperSegmentStitcher
import com.hindidub.app.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageDetectorAndOnlineTest {

    @Test
    fun detectsNonLatinScriptsAccurately() {
        assertEquals(SourceLanguage.JAPANESE, LanguageDetector.detectFromText("今日はとても天気がいいので、公園に行きましょう。").language)
        assertEquals(SourceLanguage.CHINESE, LanguageDetector.detectFromText("我们必须在日落之前到达村庄，否则路会很危险。").language)
        assertEquals(SourceLanguage.KOREAN, LanguageDetector.detectFromText("해가 지기 전에 마을에 도착해야 해요.").language)
        assertEquals(SourceLanguage.RUSSIAN, LanguageDetector.detectFromText("Мы должны добраться до деревни до заката.").language)
        assertEquals(SourceLanguage.ARABIC, LanguageDetector.detectFromText("يجب أن نصل إلى القرية قبل غروب الشمس.").language)
        assertEquals(SourceLanguage.HINDI, LanguageDetector.detectFromText("इस दुनिया में ऐसा व्यक्ति था।").language)
    }

    @Test
    fun detectsEnglishAndReturnsUnsureOnEmptyOrGibberish() {
        val en = LanguageDetector.detectFromText("There was such a person in this world and we should listen to him.")
        assertEquals(SourceLanguage.ENGLISH, en.language)
        assertTrue(en.isConfident)

        val empty = LanguageDetector.detectFromText("   ")
        assertFalse(empty.isConfident)
        assertNull(empty.language)

        val nums = LanguageDetector.detectFromText("123 456 !?!")
        assertFalse(nums.isConfident)
    }

    @Test
    fun parsesWhisperDetectedLangFromJson() {
        val json = """{"detectedLang":"ja","segments":[{"t0":0,"t1":120,"noSpeech":0.1,"text":"こんにちは","tokens":[]}]}"""
        assertEquals("ja", WhisperSegmentStitcher.parseDetectedLang(json))
    }

    @Test
    fun onlineHinglishProtocol_hasNoExamplesAndParsesExactNumberedLines() {
        assertFalse(OnlineHinglishProtocol.SYSTEM_PROMPT.contains("level", ignoreCase = true))
        assertFalse(OnlineHinglishProtocol.SYSTEM_PROMPT.contains("boss", ignoreCase = true))
        val parsed = OnlineHinglishProtocol.parseNumberedResponse(
            "1. Is duniya me aisa ek insaan tha.\n2. Humein sunset se pehle gaon pahunchna hai.",
            expectedCount = 2
        )
        assertEquals(
            listOf("Is duniya me aisa ek insaan tha.", "Humein sunset se pehle gaon pahunchna hai."),
            parsed
        )
        assertNull(OnlineHinglishProtocol.parseNumberedResponse("1. Only one line returned.", expectedCount = 2))
    }
}
