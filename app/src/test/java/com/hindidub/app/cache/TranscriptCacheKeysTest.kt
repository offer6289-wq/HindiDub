package com.hindidub.app.cache

import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.TranslationModeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TranscriptCacheKeysTest {

    @Test
    fun cacheKeys_differAcrossAsrAndTranslationModes() {
        val url = "https://www.youtube.com/watch?v=abc123"
        val a1b1 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.MLKIT_HINDI)
        val a1b2 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.INDICTRANS2_200M)
        val a2b1 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.MLKIT_HINDI)
        val a2b2 = TranscriptCacheKeys.forYouTube(url, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.NLLB_200_600M)

        assertEquals(4, setOf(a1b1, a1b2, a2b1, a2b2).size)
    }

    @Test
    fun cacheKeys_sameModeAndInput_areDeterministic() {
        val k1 = TranscriptCacheKeys.forLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.INDICTRANS2_200M)
        val k2 = TranscriptCacheKeys.forLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN, TranslationModeId.INDICTRANS2_200M)
        assertEquals(k1, k2)
    }

    @Test
    fun asrOnlyCacheKeys_ignoreTranslationModeButTrackAsrEngine() {
        val tinyKey = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.TINYASR)
        val whisperKey = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN)
        val whisperKeyAgain = TranscriptCacheKeys.asrOnlyForLocalFile("demo.mp4", 12345L, 60_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_SMALL_EN)

        assertNotEquals(tinyKey, whisperKey)
        assertEquals(whisperKey, whisperKeyAgain)
    }
}
