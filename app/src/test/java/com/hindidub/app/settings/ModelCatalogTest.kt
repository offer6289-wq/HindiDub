package com.hindidub.app.settings

import com.hindidub.app.cache.TranscriptCacheKeys
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun asrCatalog_isInExactRankedOrderHeaviestToLightest() {
        val ids = AsrEngineId.entries.map { it.id }
        assertEquals(
            listOf(
                "whisper_large_v3_turbo",
                "whisper_small_en",
                "whisper_small_multi",
                "whisper_base_en",
                "whisper_tiny_en",
                "tinyasr"
            ),
            ids
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 6), AsrEngineId.entries.map { it.rank })
        assertTrue(AsrEngineId.WHISPER_BASE_EN.isRecommended)
        assertEquals(AsrEngineId.TINYASR, AsrEngineId.fromId("unknown"))
        assertEquals(AsrEngineId.WHISPER_SMALL_EN, AsrEngineId.fromId("whisper_small_en"))
    }

    @Test
    fun translationCatalog_isInExactRankedOrderAndExcludesQwen25_3B() {
        val ids = TranslationModeId.entries.map { it.id }
        assertEquals(
            listOf(
                "qwen3_4b",
                "qwen3_17b",
                "qwen_hinglish",
                "qwen3_06b",
                "qwen25_05b",
                "mlkit_hi"
            ),
            ids
        )
        assertFalse(ids.any { it.contains("3b", ignoreCase = true) })
        assertTrue(TranslationModeId.QWEN3_06B.isRecommended)
        assertTrue(TranslationModeId.QWEN25_05B.isRecommended)
        assertTrue(TranslationModeId.QWEN3_4B.isQwen3)
        assertTrue(TranslationModeId.QWEN3_17B.isQwen3)
        assertTrue(TranslationModeId.QWEN3_06B.isQwen3)
        assertFalse(TranslationModeId.QWEN_HINGLISH.isQwen3)
        assertEquals(TranslationModeId.QWEN_HINGLISH, TranslationModeId.fromId("qwen_hinglish"))
    }

    @Test
    fun existingDownloadedFilenames_preservedForZeroRedownload() {
        assertEquals("ggml-small.en-q5_1.bin", OptionalEngineModelId.WHISPER_SMALL_EN.fileName)
        assertEquals(190_098_681L, OptionalEngineModelId.WHISPER_SMALL_EN.expectedBytes)
        assertEquals("qwen2.5-1.5b-instruct-q4_k_m.gguf", OptionalEngineModelId.QWEN_HINGLISH.fileName)
        assertEquals(1_117_320_736L, OptionalEngineModelId.QWEN_HINGLISH.expectedBytes)
    }

    @Test
    fun cacheKeys_distinguishEveryModelCombination() {
        val allKeys = mutableSetOf<String>()
        for (asr in AsrEngineId.entries) {
            for (tr in TranslationModeId.entries) {
                allKeys.add(TranscriptCacheKeys.forLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, asr, tr))
            }
        }
        assertEquals(36, allKeys.size)

        val baseAsr = TranscriptCacheKeys.asrOnlyForLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_BASE_EN)
        val tinyAsr = TranscriptCacheKeys.asrOnlyForLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, AsrEngineId.WHISPER_TINY_EN)
        assertNotEquals(baseAsr, tinyAsr)
    }

    @Test
    fun timeEstimator_returnsNonEmptyLabel() {
        val heavy = DubTimeEstimator.estimateLabel(60_000L, AsrEngineId.WHISPER_LARGE_V3_TURBO, TranslationModeId.QWEN3_4B)
        val light = DubTimeEstimator.estimateLabel(60_000L, AsrEngineId.TINYASR, TranslationModeId.MLKIT_HINDI)
        assertTrue(heavy.contains("approx"))
        assertTrue(light.contains("approx"))
        assertTrue(AsrEngineId.WHISPER_LARGE_V3_TURBO.estimateRealTimeFactor > AsrEngineId.WHISPER_BASE_EN.estimateRealTimeFactor)
        assertTrue(TranslationModeId.QWEN3_4B.estimateRealTimeFactor > TranslationModeId.QWEN25_05B.estimateRealTimeFactor)
    }
}
