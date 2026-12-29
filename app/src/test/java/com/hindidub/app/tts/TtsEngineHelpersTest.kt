package com.hindidub.app.tts

import com.hindidub.app.settings.TtsModelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TtsEngineHelpersTest {

    @Test
    fun phonemizerInit_acceptsFirstCallAndAlreadyInitializedCodeZero() {
        assertTrue(TtsEngineHelpers.isPhonemizerInitSuccess(22_050))
        assertTrue(TtsEngineHelpers.isPhonemizerInitSuccess(0))
        assertFalse(TtsEngineHelpers.isPhonemizerInitSuccess(-1))
        assertFalse(TtsEngineHelpers.isPhonemizerInitSuccess(-42))
    }

    @Test
    fun formatTextForSupertonic_replacesDandaWithAsciiPeriod() {
        val out = TtsEngineHelpers.formatTextForSupertonic("नमस्ते। हिंदी डब तैयार है।")
        assertEquals("नमस्ते. हिंदी डब तैयार है.", out)
        assertFalse(out.contains("।"))
        assertFalse(out.contains(".."))
    }

    @Test
    fun recommendedThreads_usesConservativeTwoThreadsForSupertonicAndPiper() {
        assertEquals(2, TtsEngineHelpers.recommendedThreads(TtsModelId.SUPERTONIC, 8))
        assertEquals(2, TtsEngineHelpers.recommendedThreads(TtsModelId.PIPER, 8))
        assertEquals(4, TtsEngineHelpers.recommendedThreads(TtsModelId.KOKORO, 8))
        assertEquals(1, TtsEngineHelpers.recommendedThreads(TtsModelId.SUPERTONIC, 2))
    }

    @Test
    fun formatFriendlyError_preservesRealOfflineTtsAndSupertonicRootCause() {
        val illArg = IllegalArgumentException("Invalid OfflineTtsConfig: failed to create native OfflineTts")
        assertEquals(
            "Invalid OfflineTtsConfig: failed to create native OfflineTts",
            TtsEngineHelpers.formatFriendlyError(illArg)
        )

        val io = IOException("Supertonic 3 Hindi synthesis failed: Ort::Exception")
        assertTrue(TtsEngineHelpers.formatFriendlyError(io).contains("Supertonic 3 Hindi"))

        val runtime = RuntimeException("OfflineTts_newFromFile: unexpected tensor shape")
        assertEquals(
            "OfflineTts_newFromFile: unexpected tensor shape",
            TtsEngineHelpers.formatFriendlyError(runtime)
        )
    }

    @Test
    fun formatFriendlyError_stripsStackTraces() {
        val stack = RuntimeException("boom\n\tat com.hindidub.app.tts.SherpaHindiTtsEngine.foo(File.kt:12)")
        val formatted = TtsEngineHelpers.formatFriendlyError(stack)
        assertFalse(formatted.contains("\tat "))
        assertTrue(formatted.contains("RuntimeException"))
    }
}
