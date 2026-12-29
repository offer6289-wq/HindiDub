package com.hindidub.app.media

import com.hindidub.app.settings.TtsModelId
import com.hindidub.app.settings.TtsSpeakers
import com.hindidub.app.tts.TtsModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputNamingAndCatalogTest {

    @Test
    fun resolveCollision_appendsIncrementingSuffix() {
        val existing = setOf("HindiDub_clip.mp4", "HindiDub_clip_(1).mp4")
        assertEquals("HindiDub_clip_(2).mp4", OutputNaming.resolveCollision("HindiDub_clip.mp4", existing))
        assertEquals("HindiDub_other.mp4", OutputNaming.resolveCollision("HindiDub_other.mp4", existing))
    }

    @Test
    fun ttsModelCatalog_hasAllThreeVerifiedModelsAndMaleDefaults() {
        assertEquals(3, TtsModelCatalog.allSpecs.size)
        assertEquals(67_221_139L, TtsModelCatalog.piper.expectedArchiveBytes)
        assertEquals(349_894_751L, TtsModelCatalog.kokoro.expectedArchiveBytes)
        assertEquals(128_774_318L, TtsModelCatalog.supertonic.expectedArchiveBytes)
        assertTrue(TtsSpeakers.kokoroHindiSpeakers.any { it.sid == 33 && it.isMale })
        assertTrue(TtsSpeakers.supertonicSpeakers.any { it.sid == 5 && it.isMale })
        assertEquals(10, TtsSpeakers.speakersFor(TtsModelId.SUPERTONIC).size)
    }
}
