package com.hindidub.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.hindidub.app.settings.TtsModelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class VoicePreviewKey(
    val modelId: TtsModelId,
    val speakerId: Int
)

sealed interface VoicePreviewState {
    data object Idle : VoicePreviewState
    data class Generating(val key: VoicePreviewKey) : VoicePreviewState
    data class Playing(val key: VoicePreviewKey) : VoicePreviewState
    data class NeedsDownload(val key: VoicePreviewKey) : VoicePreviewState
    data class Error(val key: VoicePreviewKey, val message: String) : VoicePreviewState
}

/**
 * Generates, caches, and plays short Hindi voice samples inside the app for every
 * model + speaker combination (Piper Rohan, Kokoro 4 Hindi voices, Supertonic 10 voices).
 *
 * - Never substitutes a different model/voice if the requested model is missing.
 * - Caches each generated preview WAV so repeat taps play instantly.
 * - Releases the `OfflineTts` instance right after generation to keep RAM free.
 */
class VoicePreviewManager(
    private val context: Context,
    private val modelManager: TtsModelManager
) {
    private val previewDir: File
        get() = File(context.applicationContext.cacheDir, "voice_previews").apply { mkdirs() }

    private val engine = SherpaHindiTtsEngine(context.applicationContext, modelManager)
    private var mediaPlayer: MediaPlayer? = null

    private val _state = MutableStateFlow<VoicePreviewState>(VoicePreviewState.Idle)
    val state: StateFlow<VoicePreviewState> = _state.asStateFlow()

    suspend fun togglePreview(modelId: TtsModelId, speakerId: Int) {
        val key = VoicePreviewKey(modelId, speakerId)
        val cur = _state.value

        // Tapping Stop on active playing/generating voice
        if ((cur is VoicePreviewState.Playing && cur.key == key) ||
            (cur is VoicePreviewState.Generating && cur.key == key)
        ) {
            stop()
            return
        }

        stop()

        if (!modelManager.isDownloaded(modelId)) {
            _state.value = VoicePreviewState.NeedsDownload(key)
            return
        }

        val cachedWav = File(previewDir, "${modelId.id}_sid_${speakerId}.wav")
        try {
            if (!cachedWav.isFile || cachedWav.length() <= 44L) {
                _state.value = VoicePreviewState.Generating(key)
                val tmpWav = File(previewDir, "${modelId.id}_sid_${speakerId}.wav.part")
                val ok = try {
                    engine.synthesizeToWav(
                        modelId = modelId,
                        speakerId = speakerId,
                        rawHindiText = SAMPLE_HINDI_TEXT,
                        speed = 1.0f,
                        outputFile = tmpWav
                    )
                } finally {
                    // Free model RAM immediately after preview generation
                    engine.release()
                }
                if (!ok || !tmpWav.isFile || tmpWav.length() <= 44L) {
                    tmpWav.delete()
                    _state.value = VoicePreviewState.Error(key, "Could not generate preview audio.")
                    return
                }
                if (cachedWav.exists()) cachedWav.delete()
                if (!tmpWav.renameTo(cachedWav)) {
                    tmpWav.copyTo(cachedWav, overwrite = true)
                    tmpWav.delete()
                }
            }

            playFile(key, cachedWav)
        } catch (e: CancellationException) {
            _state.value = VoicePreviewState.Idle
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Voice preview failed for $key", e)
            _state.value = VoicePreviewState.Error(key, "Preview failed: ${e.message ?: "unknown error"}")
        }
    }

    private suspend fun playFile(key: VoicePreviewKey, file: File) = withContext(Dispatchers.Main.immediate) {
        releasePlayerOnly()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    releasePlayerOnly()
                    _state.value = VoicePreviewState.Idle
                }
                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "Preview MediaPlayer error what=$what extra=$extra")
                    releasePlayerOnly()
                    file.delete() // drop corrupt cached clip
                    _state.value = VoicePreviewState.Error(key, "Could not play preview audio.")
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            _state.value = VoicePreviewState.Playing(key)
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting preview MediaPlayer", e)
            releasePlayerOnly()
            _state.value = VoicePreviewState.Error(key, "Playback failed on this phone.")
        }
    }

    fun stop() {
        releasePlayerOnly()
        _state.value = VoicePreviewState.Idle
    }

    fun deletePreviewsForModel(modelId: TtsModelId) {
        val cur = _state.value
        if ((cur is VoicePreviewState.Playing && cur.key.modelId == modelId) ||
            (cur is VoicePreviewState.Generating && cur.key.modelId == modelId)
        ) {
            stop()
        }
        previewDir.listFiles()
            ?.filter { it.name.startsWith("${modelId.id}_sid_") }
            ?.forEach { it.delete() }
    }

    private fun releasePlayerOnly() {
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        } catch (_: Exception) {}
        mediaPlayer = null
    }

    suspend fun close() {
        stop()
        engine.release()
    }

    companion object {
        private const val TAG = "VoicePreviewManager"
        const val SAMPLE_HINDI_TEXT =
            "नमस्ते! हिंदी डब में आपका स्वागत है। यह मेरी आवाज़ का छोटा सा नमूना है।"
    }
}
