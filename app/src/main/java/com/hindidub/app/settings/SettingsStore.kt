package com.hindidub.app.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistent settings store backed by SharedPreferences and exposed as a reactive StateFlow.
 * Shared across UI and [com.hindidub.app.service.DubbingForegroundService].
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings {
        val rawMode = prefs.getString(KEY_TRANSLATION_MODE, TranslationModeId.INDICTRANS2_200M.id)
        val migratedMode = TranslationModeId.fromId(rawMode)
        if (rawMode != null && rawMode != migratedMode.id) {
            prefs.edit().putString(KEY_TRANSLATION_MODE, migratedMode.id).apply()
        }
        return AppSettings(
            asrEngine = AsrEngineId.fromId(prefs.getString(KEY_ASR_ENGINE, AsrEngineId.TINYASR.id)),
            translationMode = migratedMode,
            onlineProvider = com.hindidub.app.translate.OnlineHinglishProvider.fromId(
                prefs.getString(KEY_ONLINE_PROVIDER, com.hindidub.app.translate.OnlineHinglishProvider.GROQ.id)
            ),
            selectedTtsModel = TtsModelId.fromId(prefs.getString(KEY_TTS_MODEL, TtsModelId.PIPER.id)),
            kokoroSpeakerId = prefs.getInt(KEY_KOKORO_SID, 33).let { if (it in 31..34) it else 33 },
            supertonicSpeakerId = prefs.getInt(KEY_SUPERTONIC_SID, 5).let { if (it in 0..9) it else 5 },
            outputMode = OutputMode.fromId(prefs.getString(KEY_OUTPUT_MODE, OutputMode.VIDEO_ATTACHED.id)),
            audioFormat = AudioOutputFormat.fromId(prefs.getString(KEY_AUDIO_FORMAT, AudioOutputFormat.M4A_AAC.id)),
            saveFolderUri = prefs.getString(KEY_SAVE_FOLDER_URI, null),
            saveFolderLabel = prefs.getString(KEY_SAVE_FOLDER_LABEL, null)
        )
    }

    fun refresh(): AppSettings = read().also { _settings.value = it }

    fun setAsrEngine(engine: AsrEngineId) {
        prefs.edit().putString(KEY_ASR_ENGINE, engine.id).apply()
        _settings.value = _settings.value.copy(asrEngine = engine)
    }

    fun setTranslationMode(mode: TranslationModeId) {
        prefs.edit().putString(KEY_TRANSLATION_MODE, mode.id).apply()
        _settings.value = _settings.value.copy(translationMode = mode)
    }

    fun setOnlineProvider(provider: com.hindidub.app.translate.OnlineHinglishProvider) {
        prefs.edit().putString(KEY_ONLINE_PROVIDER, provider.id).apply()
        _settings.value = _settings.value.copy(onlineProvider = provider)
    }

    fun setTtsModel(model: TtsModelId) {
        prefs.edit().putString(KEY_TTS_MODEL, model.id).apply()
        _settings.value = _settings.value.copy(selectedTtsModel = model)
    }

    fun setKokoroSpeakerId(sid: Int) {
        val safe = sid.coerceIn(31, 34)
        prefs.edit().putInt(KEY_KOKORO_SID, safe).apply()
        _settings.value = _settings.value.copy(kokoroSpeakerId = safe)
    }

    fun setSupertonicSpeakerId(sid: Int) {
        val safe = sid.coerceIn(0, 9)
        prefs.edit().putInt(KEY_SUPERTONIC_SID, safe).apply()
        _settings.value = _settings.value.copy(supertonicSpeakerId = safe)
    }

    fun setOutputMode(mode: OutputMode) {
        prefs.edit().putString(KEY_OUTPUT_MODE, mode.id).apply()
        _settings.value = _settings.value.copy(outputMode = mode)
    }

    fun setAudioFormat(format: AudioOutputFormat) {
        prefs.edit().putString(KEY_AUDIO_FORMAT, format.id).apply()
        _settings.value = _settings.value.copy(audioFormat = format)
    }

    fun setSaveFolder(uriString: String?, label: String?) {
        prefs.edit()
            .putString(KEY_SAVE_FOLDER_URI, uriString)
            .putString(KEY_SAVE_FOLDER_LABEL, label)
            .apply()
        _settings.value = _settings.value.copy(saveFolderUri = uriString, saveFolderLabel = label)
    }

    companion object {
        private const val PREFS_NAME = "hindidub_settings"
        private const val KEY_ASR_ENGINE = "asr_engine"
        private const val KEY_TRANSLATION_MODE = "translation_mode"
        private const val KEY_ONLINE_PROVIDER = "online_provider"
        private const val KEY_TTS_MODEL = "tts_model"
        private const val KEY_KOKORO_SID = "kokoro_sid"
        private const val KEY_SUPERTONIC_SID = "supertonic_sid"
        private const val KEY_OUTPUT_MODE = "output_mode"
        private const val KEY_AUDIO_FORMAT = "audio_format"
        private const val KEY_SAVE_FOLDER_URI = "save_folder_uri"
        private const val KEY_SAVE_FOLDER_LABEL = "save_folder_label"
    }
}
