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
    fun onlineDefaultStyle_usesExactVerbatimPrompt() {
        val expected = "You are a translator for video dubbing. Translate the given line into normal everyday spoken Hindi, the way ordinary people in India actually talk. Do NOT use pure, formal or shuddh Hindi words when a simpler everyday word exists. Keep common English words in English when people normally say them in English (like level, boss, game, phone, school, office, doctor, problem, time, video, download, computer, internet, and all names of people and places). Translate the exact meaning only: add nothing, remove nothing, invent nothing, do not explain. Keep numbers and names unchanged. Reply with ONLY the translated line, nothing else."
        assertEquals(expected, OnlineTranslationStyle.EVERYDAY_HINDI.systemInstruction)
        assertEquals(expected, OnlineHinglishProtocol.buildSystemPrompt(OnlineTranslationStyle.EVERYDAY_HINDI))
        assertEquals(OnlineTranslationStyle.EVERYDAY_HINDI, OnlineTranslationStyle.fromId(null))
        assertEquals(OnlineTranslationStyle.PURE_HINDI, OnlineTranslationStyle.fromId("pure_hi"))
        assertEquals(OnlineTranslationStyle.ROMAN_HINGLISH, OnlineTranslationStyle.fromId("roman_hinglish"))
    }

    @Test
    fun onlinePromptBuilder_keepsMandatoryExactnessRulesWithCustomOrder() {
        val prompt = OnlineHinglishProtocol.buildSystemPrompt(
            style = OnlineTranslationStyle.EVERYDAY_HINDI,
            customOrder = "thoda funny style rakho",
            isBatch = true
        )
        assertTrue(prompt.contains("thoda funny style rakho"))
        assertTrue(prompt.contains("MANDATORY RULES (never override)"))
        assertTrue(prompt.contains("exact meaning only"))
        assertTrue(prompt.contains("Reply with ONLY the translated line"))
        assertTrue(prompt.contains("exact same count and numbering"))
    }

    @Test
    fun onlineCleanerAndValidator_stripExtrasAndValidateStrictly() {
        val src = "This level is very difficult, the boss will kill you in one hit."
        val cleaned = OnlineHinglishProtocol.cleanSingleLine(
            raw = "1. Translation: \"ये level बहुत difficult है, boss तुम्हें एक hit में kill कर देगा।\"",
            originalSource = src
        )
        assertEquals("ये level बहुत difficult है, boss तुम्हें एक hit में kill कर देगा।", cleaned)
        assertTrue(OnlineHinglishProtocol.validateLine(cleaned, src, OnlineTranslationStyle.EVERYDAY_HINDI, SourceLanguage.ENGLISH))

        val echoed = OnlineHinglishProtocol.cleanSingleLine(
            raw = "$src -> ये level बहुत difficult है, boss तुम्हें एक hit में kill कर देगा।",
            originalSource = src
        )
        assertEquals("ये level बहुत difficult है, boss तुम्हें एक hit में kill कर देगा।", echoed)

        assertFalse(OnlineHinglishProtocol.validateLine("", src, OnlineTranslationStyle.EVERYDAY_HINDI, SourceLanguage.ENGLISH))
        assertFalse(OnlineHinglishProtocol.validateLine(src, src, OnlineTranslationStyle.EVERYDAY_HINDI, SourceLanguage.ENGLISH))
        assertFalse(OnlineHinglishProtocol.validateLine("Here is the translation: hello", src, OnlineTranslationStyle.EVERYDAY_HINDI, SourceLanguage.ENGLISH))
        assertFalse(OnlineHinglishProtocol.validateLine("Ye level bahut difficult hai boss kill karega.", src, OnlineTranslationStyle.EVERYDAY_HINDI, SourceLanguage.ENGLISH))
        assertTrue(OnlineHinglishProtocol.validateLine("Ye level bahut difficult hai, boss ek hit mein kill kar dega.", src, OnlineTranslationStyle.ROMAN_HINGLISH, SourceLanguage.ENGLISH))
        assertFalse(OnlineHinglishProtocol.validateLine("यह very difficult level है, boss kill you in one hit कर देगा।", src, OnlineTranslationStyle.PURE_HINDI, SourceLanguage.ENGLISH))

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

    @Test
    fun romanToDevanagari_convertsEmbeddedEnglishWordsWhilePreservingDevanagari() {
        val mixed = "ये level बहुत difficult है, boss एक hit में kill कर देगा।"
        val forTts = RomanToDevanagari.transliterate(mixed)
        assertTrue("Expected Devanagari only for TTS, got: $forTts", forTts.none { it in 'a'..'z' || it in 'A'..'Z' })
        assertTrue(forTts.contains("लेवल"))
        assertTrue(forTts.contains("बॉस"))
        assertTrue(forTts.contains("बहुत"))

        val mixed2 = "doctor ने phone पर station और train की video देख कर water और rest बोला।"
        val forTts2 = RomanToDevanagari.transliterate(mixed2)
        assertTrue("Expected Devanagari only for TTS, got: $forTts2", forTts2.none { it in 'a'..'z' || it in 'A'..'Z' })
        assertTrue(forTts2.contains("डॉक्टर"))
        assertTrue(forTts2.contains("फोन"))
        assertTrue(forTts2.contains("स्टेशन"))
        assertTrue(forTts2.contains("ट्रेन"))
    }
}
