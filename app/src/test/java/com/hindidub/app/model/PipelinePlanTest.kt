package com.hindidub.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipelinePlanTest {

    @Test
    fun buildSteps_localVideoWithDownloadedModelSkipsDownloadSteps() {
        val steps = PipelinePlan.buildSteps(
            needsTtsModelDownload = false,
            isYouTube = false,
            isAudioOnly = false,
            audioFormatLabel = "M4A",
            modelShortName = "Piper",
            saveFolderLabel = "Movies/HindiDub"
        )
        val ids = steps.map { it.id }
        assertFalse(ids.contains(PipelinePlan.STEP_DOWNLOAD_TTS))
        assertFalse(ids.contains(PipelinePlan.STEP_DOWNLOAD_INPUT))
        assertTrue(ids.contains(PipelinePlan.STEP_EXTRACT_AUDIO))
        assertTrue(ids.contains(PipelinePlan.STEP_LISTEN_ASR))
        assertTrue(ids.contains(PipelinePlan.STEP_TRANSLATE))
        assertTrue(ids.contains(PipelinePlan.STEP_SYNTHESIZE))
        val buildLabel = steps.first { it.id == PipelinePlan.STEP_BUILD_OUTPUT }.label
        assertTrue(buildLabel.contains("video", ignoreCase = true))
        assertEquals(PipelinePlan.STEP_COMPLETE, ids.last())
    }

    @Test
    fun buildSteps_youTubeAudioOnlyOmitsVideoMuxText() {
        val steps = PipelinePlan.buildSteps(
            needsTtsModelDownload = false,
            isYouTube = true,
            isAudioOnly = true,
            audioFormatLabel = "M4A",
            modelShortName = "Kokoro",
            saveFolderLabel = "Music/HindiDub"
        )
        val ids = steps.map { it.id }
        assertTrue(ids.contains(PipelinePlan.STEP_DOWNLOAD_INPUT))
        assertTrue(steps.first { it.id == PipelinePlan.STEP_DOWNLOAD_INPUT }.label.contains("audio", ignoreCase = true))
        val buildLabel = steps.first { it.id == PipelinePlan.STEP_BUILD_OUTPUT }.label
        assertFalse("Audio-only step must not mention video", buildLabel.contains("video", ignoreCase = true))
        assertTrue(buildLabel.contains("M4A"))
        assertTrue(steps.first { it.id == PipelinePlan.STEP_SYNTHESIZE }.label.contains("Kokoro"))
    }

    @Test
    fun buildSteps_includesModelDownloadFirstWhenMissing() {
        val steps = PipelinePlan.buildSteps(
            needsTtsModelDownload = true,
            isYouTube = true,
            isAudioOnly = false,
            audioFormatLabel = "M4A",
            modelShortName = "Supertonic",
            saveFolderLabel = "MyDubs"
        )
        assertEquals(PipelinePlan.STEP_DOWNLOAD_TTS, steps.first().id)
        assertTrue(steps.first().label.contains("Supertonic"))
        assertTrue(steps.any { it.id == PipelinePlan.STEP_SAVE && it.label.contains("MyDubs") })
    }

    @Test
    fun buildSteps_usesCustomAsrAndTranslationEngineLabels() {
        val steps = PipelinePlan.buildSteps(
            needsTtsModelDownload = false,
            isYouTube = false,
            isAudioOnly = true,
            audioFormatLabel = "M4A",
            modelShortName = "Piper",
            saveFolderLabel = "Music/HindiDub",
            asrStepLabel = "Whisper text nikal raha hai…",
            translateStepLabel = "Hinglish me translate ho raha hai (Qwen)…"
        )
        assertEquals("Whisper text nikal raha hai…", steps.first { it.id == PipelinePlan.STEP_LISTEN_ASR }.label)
        assertEquals("Hinglish me translate ho raha hai (Qwen)…", steps.first { it.id == PipelinePlan.STEP_TRANSLATE }.label)
    }
}
