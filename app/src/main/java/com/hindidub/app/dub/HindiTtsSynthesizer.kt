package com.hindidub.app.dub

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface TtsCheckResult {
    data class Ready(val voiceLabel: String, val isOffline: Boolean) : TtsCheckResult
    data object MissingHindiVoice : TtsCheckResult
    data class Error(val message: String) : TtsCheckResult
}

/**
 * Synthesizes Hindi speech per segment using Android's installed TextToSpeech engine.
 * Never crashes when no Hindi TTS voice is installed; reports `MissingHindiVoice` so the UI
 * can display a one-tap button opening TTS settings.
 */
class HindiTtsSynthesizer(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var initSuccess: Boolean = false
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    suspend fun initializeAndCheckHindi(): TtsCheckResult = withContext(Dispatchers.Main.immediate) {
        if (tts == null) {
            val initDeferred = CompletableDeferred<Int>()
            try {
                val engine = TextToSpeech(context.applicationContext) { status ->
                    if (!initDeferred.isCompleted) initDeferred.complete(status)
                }
                tts = engine
                val status = withTimeoutOrNull(12_000L) { initDeferred.await() }
                if (status != TextToSpeech.SUCCESS) {
                    shutdown()
                    return@withContext TtsCheckResult.Error(
                        "Android Text-to-Speech could not start on this phone."
                    )
                }
                initSuccess = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed creating TextToSpeech", e)
                shutdown()
                return@withContext TtsCheckResult.Error(
                    "Could not initialize Android Text-to-Speech."
                )
            }
        }

        val engine = tts ?: return@withContext TtsCheckResult.Error("TTS engine unavailable.")
        if (!initSuccess) {
            return@withContext TtsCheckResult.Error("TTS engine failed to initialize.")
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null) {
                    pending.remove(utteranceId)?.complete(true)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != null) {
                    pending.remove(utteranceId)?.complete(false)
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(TAG, "TTS error utterance=$utteranceId code=$errorCode")
                if (utteranceId != null) {
                    pending.remove(utteranceId)?.complete(false)
                }
            }
        })

        val hindiIn = Locale("hi", "IN")
        val hindiGeneric = Locale("hi")

        val availabilityIn = engine.isLanguageAvailable(hindiIn)
        val availabilityGeneric = engine.isLanguageAvailable(hindiGeneric)
        val bestAvail = maxOf(availabilityIn, availabilityGeneric)

        if (bestAvail == TextToSpeech.LANG_MISSING_DATA ||
            bestAvail == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            return@withContext TtsCheckResult.MissingHindiVoice
        }

        val chosenLocale = if (availabilityIn >= TextToSpeech.LANG_AVAILABLE) hindiIn else hindiGeneric
        engine.language = chosenLocale

        // Prefer an offline Hindi voice so dubbing works fully offline
        val hindiVoices = try {
            engine.voices.orEmpty().filter { v ->
                v.locale.language.equals("hi", ignoreCase = true)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val selectedVoice: Voice? = hindiVoices
            .sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.locale.country.equals("IN", ignoreCase = true) }
                    .thenByDescending { it.quality }
            )
            .firstOrNull()

        if (selectedVoice != null) {
            try {
                engine.voice = selectedVoice
            } catch (e: Exception) {
                Log.w(TAG, "Could not assign preferred voice: ${e.message}")
            }
        }

        val label = selectedVoice?.name ?: "Hindi (${chosenLocale.displayName})"
        val isOffline = selectedVoice?.let { !it.isNetworkConnectionRequired } ?: true
        Log.i(TAG, "Hindi TTS ready: voice=$label offline=$isOffline avail=$bestAvail")
        TtsCheckResult.Ready(label, isOffline)
    }

    suspend fun synthesizeToWav(
        text: String,
        outputFile: File,
        speechRate: Float = 1.0f,
        timeoutMs: Long = 20_000L
    ): Boolean {
        val engine = tts ?: return false
        val clean = text.trim()
        if (clean.isEmpty()) return false

        val clampedRate = speechRate.coerceIn(0.7f, 1.4f)
        val utteranceId = "hd_${UUID.randomUUID()}"
        val deferred = CompletableDeferred<Boolean>()
        pending[utteranceId] = deferred

        return try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            withContext(Dispatchers.Main.immediate) {
                engine.setSpeechRate(clampedRate)
                engine.setPitch(1.0f)
                val params = Bundle()
                val res = engine.synthesizeToFile(clean, params, outputFile, utteranceId)
                if (res != TextToSpeech.SUCCESS) {
                    pending.remove(utteranceId)
                    return@withContext false
                }
                true
            }.let { queued ->
                if (!queued) return false
            }

            val ok = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
            ok && outputFile.exists() && outputFile.length() > 44L
        } catch (e: Exception) {
            Log.w(TAG, "synthesizeToWav failed: ${e.message}")
            false
        } finally {
            pending.remove(utteranceId)
        }
    }

    fun shutdown() {
        pending.values.forEach { it.complete(false) }
        pending.clear()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
        initSuccess = false
    }

    companion object {
        private const val TAG = "HindiTtsSynthesizer"

        fun openTtsSettings(context: Context) {
            val candidates = listOf(
                Intent("com.android.settings.TTS_SETTINGS"),
                Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
                Intent(android.provider.Settings.ACTION_SETTINGS)
            )
            for (intent in candidates) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    return
                }
            }
        }
    }
}
