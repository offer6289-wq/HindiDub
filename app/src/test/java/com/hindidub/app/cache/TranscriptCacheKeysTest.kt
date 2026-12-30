package com.hindidub.app.cache

import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.TranslationModeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TranscriptCacheKeysTest {

    @Test
    fun allFourModeCombinations_produceDistinctFullKeys() {
        val url = "https://www.youtube.com/watch?v=abc123"
        val a1b1 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.MLKIT_HINDI)
        val a1b2 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.QWEN_HINGLISH)
        val a2b1 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.MLKIT_HINDI)
        val a2b2 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.QWEN_HINGLISH)

        assertEquals(4, setOf(a1b1, a1b2, a2b1, a2b2).size)
    }

    @Test
    fun sameModeAndInput_hitsSameCacheKey() {
        val k1 = TranscriptCacheKeys.forLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.QWEN_HINGLISH)
        val k2 = TranscriptCacheKeys.forLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.QWEN_HINGLISH)
        assertEquals(k1, k2)
    }

    @Test
    fun asrOnlyCacheKey_distinguishesAsrEnginesAndAllowsTranslationModeReuse() {
        val tinyKey = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.TINYASR)
        val whisperKey = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN)
        val whisperKeyAgain = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN)

        assertNotEquals(tinyKey, whisperKey)
        assertEquals(whisperKey, whisperKeyAgain)
    }
}
