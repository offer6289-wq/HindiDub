package com.hindidub.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hindidub.app.MainActivity
import com.hindidub.app.asr.ModelManager
import com.hindidub.app.asr.TinyAsrTranscriber
import com.hindidub.app.asr.WhisperTranscriber
import com.hindidub.app.cache.TranscriptCache
import com.hindidub.app.dub.DubbingPipeline
import com.hindidub.app.dub.PipelineCallbacks
import com.hindidub.app.model.MtModelManager
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.PipelineStepItem
import com.hindidub.app.model.SavedDubResult
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.StepState
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.settings.SettingsStore
import com.hindidub.app.translate.EncryptedApiKeyStore
import com.hindidub.app.translate.HindiTranslator
import com.hindidub.app.translate.MtOnnxTranslator
import com.hindidub.app.translate.OnlineHinglishTranslator
import com.hindidub.app.tts.SherpaHindiTtsEngine
import com.hindidub.app.tts.TtsModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service executing HindiDub jobs (local or YouTube, TinyASR or Whisper,
 * IndicTrans2 / NLLB-200 / MADLAD-400 / ML Kit / Online Hinglish, Audio-Only or MP4 Video)
 * reliably for 1-3 hour inputs.
 */
class DubbingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var settingsStore: SettingsStore
    private lateinit var modelManager: ModelManager
    private lateinit var optionalModelManager: OptionalEngineModelManager
    private lateinit var mtModelManager: MtModelManager
    private lateinit var apiKeyStore: EncryptedApiKeyStore
    private lateinit var transcriber: TinyAsrTranscriber
    private lateinit var whisperTranscriber: WhisperTranscriber
    private lateinit var translator: HindiTranslator
    private lateinit var mtOnnxTranslator: MtOnnxTranslator
    private lateinit var onlineHinglishTranslator: OnlineHinglishTranslator
    private lateinit var ttsModelManager: TtsModelManager
    private lateinit var ttsEngine: SherpaHindiTtsEngine
    private lateinit var transcriptCache: TranscriptCache
    private lateinit var pipeline: DubbingPipeline

    private var lastNotifyMs = 0L
    private var currentNotifyTitle = "HindiDub"
    private var currentSteps: List<PipelineStepItem> = emptyList()

    private val serviceCallbacks = object : PipelineCallbacks {
        override fun onPlanReady(steps: List<PipelineStepItem>) {
            currentSteps = steps
            DubbingSessionBus.setPlan(steps)
        }

        override fun onStepUpdate(stepId: String, state: StepState, detail: String, progress: Float?) {
            currentSteps = currentSteps.map { item ->
                if (item.id == stepId) {
                    item.copy(
                        state = state,
                        detail = if (detail.isNotEmpty() || state != StepState.DONE) detail else item.detail
                    )
                } else item
            }
            DubbingSessionBus.updateStep(stepId, state, detail, progress)
            if (state == StepState.ACTIVE) {
                val stepLabel = currentSteps.firstOrNull { it.id == stepId }?.label ?: currentNotifyTitle
                currentNotifyTitle = stepLabel
                val p = DubbingSessionBus.state.value.overallProgress
                maybeUpdateNotification(stepLabel, detail, p, force = false)
            }
        }

        override fun onStage(stage: PipelineStage, progress: Float, detail: String) {
            DubbingSessionBus.updateStage(stage, progress, detail)
            val title = currentNotifyTitle.ifBlank { stage.label }
            val overall = DubbingSessionBus.state.value.overallProgress
            maybeUpdateNotification(
                title = title,
                text = detail.ifBlank { "${(overall * 100f).toInt()}%" },
                progress = if (currentSteps.isNotEmpty()) overall else progress,
                force = progress >= 1f || stage == PipelineStage.SAVED
            )
        }

        override fun onSegment(segment: TranscriptSegment) {
            DubbingSessionBus.appendSegment(segment)
        }

        override fun onSegmentsUpdated(segments: List<TranscriptSegment>) {
            DubbingSessionBus.replaceSegments(segments)
        }

        override fun onLiveLines(original: String?, hindi: String?) {
            DubbingSessionBus.updateLiveLines(original, hindi)
        }

        override fun onActiveTranslatingSegment(segmentIndex: Int?) {
            DubbingSessionBus.setActiveTranslatingIndex(segmentIndex)
        }

        override fun onDetectedLanguage(label: String?) {
            DubbingSessionBus.setDetectedLanguage(label)
        }

        override fun onTranslationNotice(notice: String?) {
            DubbingSessionBus.setTranslationNotice(notice)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        DubbingPipeline.cleanupStaleTempDirs(applicationContext)

        settingsStore = SettingsStore(applicationContext)
        modelManager = ModelManager(applicationContext)
        optionalModelManager = OptionalEngineModelManager(applicationContext)
        mtModelManager = MtModelManager(applicationContext)
        apiKeyStore = EncryptedApiKeyStore(applicationContext)
        transcriber = TinyAsrTranscriber(applicationContext, modelManager)
        whisperTranscriber = WhisperTranscriber(applicationContext, optionalModelManager)
        translator = HindiTranslator()
        mtOnnxTranslator = MtOnnxTranslator(mtModelManager)
        onlineHinglishTranslator = OnlineHinglishTranslator(apiKeyStore)
        ttsModelManager = TtsModelManager(applicationContext)
        ttsEngine = SherpaHindiTtsEngine(applicationContext, ttsModelManager)
        transcriptCache = TranscriptCache(applicationContext)
        pipeline = DubbingPipeline(
            context = applicationContext,
            transcriber = transcriber,
            whisperTranscriber = whisperTranscriber,
            translator = translator,
            mtOnnxTranslator = mtOnnxTranslator,
            mtModelManager = mtModelManager,
            onlineHinglishTranslator = onlineHinglishTranslator,
            optionalModelManager = optionalModelManager,
            ttsModelManager = ttsModelManager,
            ttsEngine = ttsEngine,
            transcriptCache = transcriptCache
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                Log.i(TAG, "Cancel action received")
                whisperTranscriber.requestCancel()
                mtOnnxTranslator.requestCancel()
                activeJob?.cancel()
                DubbingSessionBus.markCancelled()
                stopSelfCleanly()
                return START_NOT_STICKY
            }

            ACTION_START_LOCAL -> {
                val uriStr = intent.getStringExtra(EXTRA_VIDEO_URI) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_DISPLAY_NAME) ?: "Video"
                val sizeBytes = intent.getLongExtra(EXTRA_SIZE_BYTES, -1L).takeIf { it >= 0L }
                val langCode = intent.getStringExtra(EXTRA_LANG_CODE) ?: SourceLanguage.ENGLISH.code
                val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L)
                val styleOverride = intent.getStringExtra(EXTRA_STYLE_OVERRIDE)
                val lang = SourceLanguage.entries.firstOrNull { it.code == langCode } ?: SourceLanguage.ENGLISH
                val settings = settingsStore.refresh()

                startJob(
                    title = "Dubbing $name (${settings.modeSummaryShort()})",
                    initialStage = PipelineStage.DOWNLOADING
                ) {
                    pipeline.dubLocalVideo(
                        uri = Uri.parse(uriStr),
                        displayName = name,
                        sizeBytes = sizeBytes,
                        sourceLanguage = lang,
                        durationMs = durationMs,
                        settings = settings,
                        callbacks = serviceCallbacks,
                        styleOverride = styleOverride
                    )
                }
            }

            ACTION_START_YOUTUBE -> {
                val url = intent.getStringExtra(EXTRA_YOUTUBE_URL) ?: return START_NOT_STICKY
                val langCode = intent.getStringExtra(EXTRA_LANG_CODE) ?: SourceLanguage.ENGLISH.code
                val styleOverride = intent.getStringExtra(EXTRA_STYLE_OVERRIDE)
                val lang = SourceLanguage.entries.firstOrNull { it.code == langCode } ?: SourceLanguage.ENGLISH
                val settings = settingsStore.refresh()

                startJob(
                    title = "Dubbing YouTube (${settings.modeSummaryShort()})",
                    initialStage = PipelineStage.DOWNLOADING
                ) {
                    pipeline.dubYouTubeVideo(
                        youtubeUrl = url,
                        sourceLanguage = lang,
                        settings = settings,
                        callbacks = serviceCallbacks,
                        styleOverride = styleOverride
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startJob(
        title: String,
        initialStage: PipelineStage,
        block: suspend () -> SavedDubResult
    ) {
        if (activeJob?.isActive == true) {
            Log.w(TAG, "Ignoring start request: dubbing job already running")
            return
        }

        currentSteps = emptyList()
        currentNotifyTitle = title
        DubbingSessionBus.resetForNewJob()
        DubbingSessionBus.updateStage(initialStage, 0f, "Starting...")
        promoteToForeground(buildProgressNotification(title, initialStage.label, 0f))
        acquireWakeLock()

        activeJob = serviceScope.launch {
            try {
                val result = block()
                DubbingSessionBus.markSaved(result)
                postCompletionNotification(
                    title = if (result.isAudioOnly) "HindiDub audio saved" else "HindiDub video saved",
                    text = "${result.folderDisplay}/${result.fileName}"
                )
            } catch (e: CancellationException) {
                DubbingSessionBus.markCancelled()
                postCompletionNotification(
                    title = "HindiDub cancelled",
                    text = "Temp files were cleaned up."
                )
            } catch (e: Exception) {
                Log.e(TAG, "Dubbing job failed", e)
                val friendly = friendlyErrorMessage(e)
                DubbingSessionBus.markError(friendly, needsTtsSettings = false)
                postCompletionNotification(title = "HindiDub failed", text = friendly)
            } finally {
                releaseWakeLock()
                stopSelfCleanly()
            }
        }
    }

    private fun maybeUpdateNotification(title: String, text: String, progress: Float, force: Boolean) {
        val now = System.currentTimeMillis()
        if (force || now - lastNotifyMs >= 350L) {
            lastNotifyMs = now
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(
                NOTIFICATION_ID,
                buildProgressNotification(
                    title = title,
                    text = text.ifBlank { "${(progress * 100f).toInt()}%" },
                    progress = progress
                )
            )
        }
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progress: Float
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, DubbingForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this, 1, cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pct = (progress * 100f).toInt().coerceIn(0, 100)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct, pct == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun postCompletionNotification(title: String, text: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(DONE_NOTIFICATION_ID, notif)
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "HindiDub Progress",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress while dubbing videos into Hindi"
        }
        nm.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HindiDub::DubbingWakeLock").apply {
                setReferenceCounted(false)
                acquire(4L * 60L * 60L * 1000L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire WakeLock: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun stopSelfCleanly() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun friendlyErrorMessage(e: Exception): String =
        com.hindidub.app.tts.TtsEngineHelpers.formatFriendlyError(e)

    override fun onDestroy() {
        activeJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        translator.close()
        mtOnnxTranslator.close()
        transcriber.close()
        whisperTranscriber.close()
        DubbingPipeline.cleanupStaleTempDirs(applicationContext)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "DubbingService"
        private const val CHANNEL_ID = "hindidub_progress"
        private const val NOTIFICATION_ID = 1001
        private const val DONE_NOTIFICATION_ID = 1002

        const val ACTION_START_LOCAL = "com.hindidub.app.action.START_LOCAL"
        const val ACTION_START_YOUTUBE = "com.hindidub.app.action.START_YOUTUBE"
        const val ACTION_CANCEL = "com.hindidub.app.action.CANCEL"

        private const val EXTRA_VIDEO_URI = "video_uri"
        private const val EXTRA_DISPLAY_NAME = "display_name"
        private const val EXTRA_SIZE_BYTES = "size_bytes"
        private const val EXTRA_YOUTUBE_URL = "youtube_url"
        private const val EXTRA_LANG_CODE = "lang_code"
        private const val EXTRA_DURATION_MS = "duration_ms"
        private const val EXTRA_STYLE_OVERRIDE = "style_override"

        fun startLocalDub(
            context: Context,
            videoUri: Uri,
            displayName: String,
            sizeBytes: Long?,
            language: SourceLanguage,
            durationMs: Long,
            styleOverride: String? = null
        ) {
            val intent = Intent(context, DubbingForegroundService::class.java).apply {
                action = ACTION_START_LOCAL
                putExtra(EXTRA_VIDEO_URI, videoUri.toString())
                putExtra(EXTRA_DISPLAY_NAME, displayName)
                putExtra(EXTRA_SIZE_BYTES, sizeBytes ?: -1L)
                putExtra(EXTRA_LANG_CODE, language.code)
                putExtra(EXTRA_DURATION_MS, durationMs)
                if (!styleOverride.isNullOrBlank()) putExtra(EXTRA_STYLE_OVERRIDE, styleOverride)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startYouTubeDub(
            context: Context,
            youtubeUrl: String,
            language: SourceLanguage,
            styleOverride: String? = null
        ) {
            val intent = Intent(context, DubbingForegroundService::class.java).apply {
                action = ACTION_START_YOUTUBE
                putExtra(EXTRA_YOUTUBE_URL, youtubeUrl)
                putExtra(EXTRA_LANG_CODE, language.code)
                if (!styleOverride.isNullOrBlank()) putExtra(EXTRA_STYLE_OVERRIDE, styleOverride)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DubbingForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
