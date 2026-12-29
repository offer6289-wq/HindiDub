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
import com.hindidub.app.dub.DubbingPipeline
import com.hindidub.app.dub.HindiTtsSynthesizer
import com.hindidub.app.dub.MissingHindiTtsException
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.translate.HindiTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that executes HindiDub jobs reliably for long (1-3 hour) videos
 * even when the screen turns off or the user switches apps, with a Cancel action button
 * and automatic temp-file cleanup.
 */
class DubbingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var modelManager: ModelManager
    private lateinit var transcriber: TinyAsrTranscriber
    private lateinit var translator: HindiTranslator
    private lateinit var ttsSynthesizer: HindiTtsSynthesizer
    private lateinit var pipeline: DubbingPipeline

    private var lastNotifyMs = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        DubbingPipeline.cleanupStaleTempDirs(applicationContext)

        modelManager = ModelManager(applicationContext)
        transcriber = TinyAsrTranscriber(applicationContext, modelManager)
        translator = HindiTranslator()
        ttsSynthesizer = HindiTtsSynthesizer(applicationContext)
        pipeline = DubbingPipeline(
            context = applicationContext,
            transcriber = transcriber,
            translator = translator,
            ttsSynthesizer = ttsSynthesizer
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                Log.i(TAG, "Cancel action received")
                activeJob?.cancel()
                DubbingSessionBus.markCancelled()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_START_LOCAL -> {
                val uriStr = intent.getStringExtra(EXTRA_VIDEO_URI) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_DISPLAY_NAME) ?: "Video"
                val langCode = intent.getStringExtra(EXTRA_LANG_CODE) ?: SourceLanguage.ENGLISH.code
                val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L)
                val lang = SourceLanguage.entries.firstOrNull { it.code == langCode } ?: SourceLanguage.ENGLISH
                startJob(
                    title = "Dubbing $name",
                    initialStage = PipelineStage.SYNTHESIZING
                ) {
                    pipeline.dubLocalVideo(
                        uri = Uri.parse(uriStr),
                        displayName = name,
                        sourceLanguage = lang,
                        durationMs = durationMs,
                        onStage = ::handleProgress,
                        onSegment = DubbingSessionBus::appendSegment,
                        onSegmentsUpdated = DubbingSessionBus::replaceSegments
                    )
                }
            }
            ACTION_START_YOUTUBE -> {
                val url = intent.getStringExtra(EXTRA_YOUTUBE_URL) ?: return START_NOT_STICKY
                val langCode = intent.getStringExtra(EXTRA_LANG_CODE) ?: SourceLanguage.ENGLISH.code
                val lang = SourceLanguage.entries.firstOrNull { it.code == langCode } ?: SourceLanguage.ENGLISH
                startJob(
                    title = "Dubbing YouTube video",
                    initialStage = PipelineStage.DOWNLOADING
                ) {
                    pipeline.dubYouTubeVideo(
                        youtubeUrl = url,
                        sourceLanguage = lang,
                        onStage = ::handleProgress,
                        onSegment = DubbingSessionBus::appendSegment,
                        onSegmentsUpdated = DubbingSessionBus::replaceSegments
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startJob(
        title: String,
        initialStage: PipelineStage,
        block: suspend () -> com.hindidub.app.model.SavedDubResult
    ) {
        if (activeJob?.isActive == true) {
            Log.w(TAG, "Ignoring start request: dubbing job already running")
            return
        }

        DubbingSessionBus.resetForNewJob()
        DubbingSessionBus.updateStage(initialStage, 0f, "Starting...")
        promoteToForeground(buildProgressNotification(title, initialStage.label, 0f))
        acquireWakeLock()

        activeJob = serviceScope.launch {
            try {
                val result = block()
                DubbingSessionBus.markSaved(result)
                postCompletionNotification(
                    title = "HindiDub saved to Gallery",
                    text = "Movies/HindiDub/${result.fileName}"
                )
            } catch (e: CancellationException) {
                DubbingSessionBus.markCancelled()
                postCompletionNotification(
                    title = "HindiDub cancelled",
                    text = "Temp files were cleaned up."
                )
            } catch (e: MissingHindiTtsException) {
                DubbingSessionBus.markError(
                    message = e.message ?: "No Hindi TTS voice installed.",
                    needsTtsSettings = true
                )
                postCompletionNotification(
                    title = "Hindi voice needed",
                    text = "Open HindiDub to install a Hindi TTS voice."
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

    private fun handleProgress(stage: PipelineStage, progress: Float, detail: String) {
        DubbingSessionBus.updateStage(stage, progress, detail)
        val now = System.currentTimeMillis()
        if (now - lastNotifyMs >= 350L || progress >= 1f || stage == PipelineStage.SAVED) {
            lastNotifyMs = now
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(
                NOTIFICATION_ID,
                buildProgressNotification(
                    title = stage.label,
                    text = detail.ifBlank { "${(progress * 100f).toInt()}%" },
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
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(DONE_NOTIFICATION_ID, notif)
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
                // Safety timeout: 4 hours max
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

    private fun friendlyErrorMessage(e: Exception): String {
        val m = e.message ?: ""
        return when {
            m.contains("valid YouTube", ignoreCase = true) ||
                m.contains("YouTube", ignoreCase = true) ||
                m.contains("Live streams", ignoreCase = true) ||
                m.contains("Low storage", ignoreCase = true) ||
                m.contains("no speech", ignoreCase = true) ||
                m.contains("Unsupported video codec", ignoreCase = true) ||
                m.contains("no audio", ignoreCase = true) ||
                m.contains("Hindi Text-to-Speech", ignoreCase = true) -> m
            else -> "Dubbing failed. Check the video format or internet connection and try again."
        }
    }

    override fun onDestroy() {
        activeJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        translator.close()
        ttsSynthesizer.shutdown()
        transcriber.close()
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
        private const val EXTRA_YOUTUBE_URL = "youtube_url"
        private const val EXTRA_LANG_CODE = "lang_code"
        private const val EXTRA_DURATION_MS = "duration_ms"

        fun startLocalDub(
            context: Context,
            videoUri: Uri,
            displayName: String,
            language: SourceLanguage,
            durationMs: Long
        ) {
            val intent = Intent(context, DubbingForegroundService::class.java).apply {
                action = ACTION_START_LOCAL
                putExtra(EXTRA_VIDEO_URI, videoUri.toString())
                putExtra(EXTRA_DISPLAY_NAME, displayName)
                putExtra(EXTRA_LANG_CODE, language.code)
                putExtra(EXTRA_DURATION_MS, durationMs)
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
            language: SourceLanguage
        ) {
            val intent = Intent(context, DubbingForegroundService::class.java).apply {
                action = ACTION_START_YOUTUBE
                putExtra(EXTRA_YOUTUBE_URL, youtubeUrl)
                putExtra(EXTRA_LANG_CODE, language.code)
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
