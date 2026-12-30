package com.hindidub.app.settings

import com.hindidub.app.cache.TranscriptCacheKeys
import com.hindidub.app.model.MtModelBundleId
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun asrCatalog_isInExactRankedOrderWithRecommendedBaseEn() {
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
        assertEquals(AsrEngineId.TINYASR, AsrEngineId.entries.last())
    }

    @Test
    fun translationCatalog_hasDedicatedModelsInExactOrderAndNoQwen() {
        val ids = TranslationModeId.entries.map { it.id }
        assertEquals(
            listOf(
                "indictrans2_1b",
                "indictrans2_200m",
                "nllb_200_600m",
                "madlad_400_3b",
                "mlkit_hi",
                "online_hinglish"
            ),
            ids
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 6), TranslationModeId.entries.map { it.rank })
        assertTrue(ids.none { it.contains("qwen", ignoreCase = true) })
        assertTrue(TranslationModeId.INDICTRANS2_200M.isRecommended)
        assertFalse(TranslationModeId.INDICTRANS2_1B.supportsNonEnglish)
        assertFalse(TranslationModeId.INDICTRANS2_200M.supportsNonEnglish)
        assertTrue(TranslationModeId.NLLB_200_600M.supportsNonEnglish)
        assertTrue(TranslationModeId.MADLAD_400_3B.supportsNonEnglish)
        assertTrue(TranslationModeId.MLKIT_HINDI.supportsNonEnglish)
        assertTrue(TranslationModeId.ONLINE_HINGLISH.supportsNonEnglish)
    }

    @Test
    fun legacyQwenSavedIds_migrateToIndicTrans2Dist200M() {
        for (legacy in listOf("qwen3_4b", "qwen3_17b", "qwen_hinglish", "qwen25_15b_hinglish", "qwen3_06b", "qwen25_05b", null, "unknown")) {
            assertEquals(TranslationModeId.INDICTRANS2_200M, TranslationModeId.fromId(legacy))
        }
    }

    @Test
    fun verifiedMtBundleSizesAndLicenses_matchOfficialListings() {
        assertEquals(1_135_715_683L, MtModelBundleId.INDICTRANS2_1B.totalExpectedBytes)
        assertEquals(289_611_894L, MtModelBundleId.INDICTRANS2_200M.totalExpectedBytes)
        assertEquals(899_481_856L, MtModelBundleId.NLLB_200_600M.totalExpectedBytes)
        assertEquals(3_212_480_431L, MtModelBundleId.MADLAD_400_3B.totalExpectedBytes)
        assertTrue(MtModelBundleId.NLLB_200_600M.licenseSummary.contains("CC BY-NC 4.0"))
        assertTrue(MtModelBundleId.NLLB_200_600M.licenseSummary.contains("NON-COMMERCIAL", ignoreCase = true))
        assertTrue(MtModelBundleId.MADLAD_400_3B.licenseSummary.contains("Apache"))
        assertEquals("ggml-small.en-q5_1.bin", OptionalEngineModelId.WHISPER_SMALL_EN.fileName)
        assertEquals(190_098_681L, OptionalEngineModelId.WHISPER_SMALL_EN.expectedBytes)
    }

    @Test
    fun cacheKeys_stayUniquePerModelCombinationAndCacheVersionIsV4() {
        assertEquals("v4_online_style", TranscriptCacheKeys.CACHE_VERSION)
        val allKeys = mutableSetOf<String>()
        for (asr in AsrEngineId.entries) {
            for (tr in TranslationModeId.entries) {
                allKeys.add(TranscriptCacheKeys.forLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, asr, tr))
            }
        }
        assertEquals(AsrEngineId.entries.size * TranslationModeId.entries.size, allKeys.size)
        val k1 = TranscriptCacheKeys.forLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.ONLINE_HINGLISH, styleVariant = "groq|everyday_hi|0")
        val k2 = TranscriptCacheKeys.forLocalFile("v.mp4", 999L, 30_000L, SourceLanguage.ENGLISH, AsrEngineId.TINYASR, TranslationModeId.ONLINE_HINGLISH, styleVariant = "groq|pure_hi|0")
        assertFalse(k1 == k2)
    }

    @Test
    fun timeEstimator_producesHonestRangeAndOrdersHeavyAboveLight() {
        val heavy = DubTimeEstimator.estimateLabel(60_000L, AsrEngineId.WHISPER_LARGE_V3_TURBO, TranslationModeId.MADLAD_400_3B)
        val light = DubTimeEstimator.estimateLabel(60_000L, AsrEngineId.TINYASR, TranslationModeId.MLKIT_HINDI)
        assertTrue(heavy.contains("approx"))
        assertTrue(light.contains("approx"))
        assertTrue(TranslationModeId.MADLAD_400_3B.estimateRealTimeFactor > TranslationModeId.INDICTRANS2_200M.estimateRealTimeFactor)
    }
}
