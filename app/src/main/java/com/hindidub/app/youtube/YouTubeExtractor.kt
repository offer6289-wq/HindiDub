package com.hindidub.app.youtube

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class DownloadedYouTubeMedia(
    val title: String,
    val videoFile: File?, // Null when downloaded in audioOnly mode
    val audioFile: File,
    val durationMs: Long
)

/**
 * Resolves and downloads YouTube streams via NewPipeExtractor (no API keys).
 * - In Audio-Only mode, downloads ONLY the audio stream (saves bandwidth & time).
 * - In Video mode, prefers muxed MP4 H.264, falling back to adaptive MP4 + M4A.
 */
object YouTubeExtractor {
    private const val TAG = "YouTubeExtractor"

    @Volatile
    private var initialized = false

    private fun ensureInitialized() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(SimpleHttpDownloader(), Localization.DEFAULT)
                    initialized = true
                }
            }
        }
    }

    suspend fun downloadMedia(
        rawUrl: String,
        targetDir: File,
        audioOnly: Boolean,
        onProgress: (progress: Float, detail: String) -> Unit
    ): DownloadedYouTubeMedia = withContext(Dispatchers.IO) {
        val watchUrl = YouTubeUrlHelper.normalizeWatchUrl(rawUrl)
            ?: throw IOException("Please enter a valid YouTube video URL (youtube.com/watch?v=... or youtu.be/...).")

        ensureInitialized()
        targetDir.mkdirs()

        onProgress(0.02f, "Connecting to YouTube...")

        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
        } catch (e: PrivateContentException) {
            throw IOException("This YouTube video is private and cannot be downloaded.", e)
        } catch (e: AgeRestrictedContentException) {
            throw IOException("This YouTube video is age-restricted. Try downloading it and picking the local file.", e)
        } catch (e: GeographicRestrictionException) {
            throw IOException("This YouTube video is blocked in your region.", e)
        } catch (e: ReCaptchaException) {
            throw IOException("YouTube temporarily blocked/rate-limited this request. Wait a moment or pick a local gallery video.", e)
        } catch (e: ContentNotAvailableException) {
            throw IOException("This YouTube video is unavailable or deleted.", e)
        } catch (e: Exception) {
            Log.e(TAG, "NewPipe extraction failed for $watchUrl", e)
            throw IOException(
                "Could not extract this YouTube video. YouTube may have changed something — gallery video files always work.",
                e
            )
        }

        if (info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM) {
            throw IOException("Live streams cannot be dubbed. Please pick a finished YouTube video.")
        }

        val title = info.name.orEmpty().ifBlank { "YouTube Video" }
        val durationMs = (info.duration.coerceAtLeast(0L)) * 1000L

        // Fast Audio-Only route: download ONLY the best M4A/MP4 audio stream
        if (audioOnly) {
            val audioStream = pickBestAudioStream(info)
                ?: throw IOException("No compatible audio stream found for this YouTube video.")
            val ext = if (audioStream.format == MediaFormat.WEBMA_OPUS || audioStream.format == MediaFormat.WEBMA) "webm" else "m4a"
            val audioFile = File(targetDir, "yt_audio_only.$ext")
            Log.i(TAG, "Audio-only mode: downloading ${audioStream.averageBitrate}kbps $ext for '$title'")
            downloadStreamWithRanges(
                streamUrl = audioStream.content,
                destFile = audioFile,
                onBytes = { downloaded, total ->
                    val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    onProgress(0.05f + frac * 0.95f, "Downloading audio only • ${(frac * 100).toInt()}%")
                }
            )
            return@withContext DownloadedYouTubeMedia(
                title = title,
                videoFile = null,
                audioFile = audioFile,
                durationMs = durationMs
            )
        }

        // Video mode: prefer muxed MP4 stream first
        val muxedMp4 = info.videoStreams
            .orEmpty()
            .filter { it.format == MediaFormat.MPEG_4 && !it.content.isNullOrBlank() }
            .sortedByDescending { parseResolutionHeight(it.getResolution()) }
            .firstOrNull { parseResolutionHeight(it.getResolution()) <= 1080 }

        if (muxedMp4 != null) {
            val outFile = File(targetDir, "yt_muxed.mp4")
            Log.i(TAG, "Downloading muxed MP4 ${muxedMp4.getResolution()} for '$title'")
            downloadStreamWithRanges(
                streamUrl = muxedMp4.content,
                destFile = outFile,
                onBytes = { downloaded, total ->
                    val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    onProgress(0.05f + frac * 0.95f, "Downloading video (${muxedMp4.getResolution()}) • ${(frac * 100).toInt()}%")
                }
            )
            return@withContext DownloadedYouTubeMedia(
                title = title,
                videoFile = outFile,
                audioFile = outFile,
                durationMs = durationMs
            )
        }

        val videoOnly: VideoStream = info.videoOnlyStreams
            .orEmpty()
            .filter { it.format == MediaFormat.MPEG_4 && !it.content.isNullOrBlank() }
            .sortedWith(
                compareByDescending<VideoStream> { parseResolutionHeight(it.getResolution()) in 360..720 }
                    .thenByDescending { parseResolutionHeight(it.getResolution()) <= 1080 }
                    .thenByDescending { parseResolutionHeight(it.getResolution()) }
            )
            .firstOrNull()
            ?: throw IOException("No compatible MP4 video stream found. Try Audio Only mode in Settings.")

        val audioStream = pickBestAudioStream(info)
            ?: throw IOException("No audio stream found for this YouTube video.")

        val videoFile = File(targetDir, "yt_video.mp4")
        val audioFile = File(targetDir, "yt_audio.m4a")

        downloadStreamWithRanges(
            streamUrl = videoOnly.content,
            destFile = videoFile,
            onBytes = { downloaded, total ->
                val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                onProgress(0.05f + frac * 0.75f, "Downloading video (${videoOnly.getResolution()}) • ${(frac * 100).toInt()}%")
            }
        )

        currentCoroutineContext().ensureActive()

        downloadStreamWithRanges(
            streamUrl = audioStream.content,
            destFile = audioFile,
            onBytes = { downloaded, total ->
                val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                onProgress(0.80f + frac * 0.20f, "Downloading audio • ${(frac * 100).toInt()}%")
            }
        )

        DownloadedYouTubeMedia(
            title = title,
            videoFile = videoFile,
            audioFile = audioFile,
            durationMs = durationMs
        )
    }

    private fun pickBestAudioStream(info: StreamInfo): AudioStream? {
        val list = info.audioStreams.orEmpty().filter { !it.content.isNullOrBlank() }
        return list
            .filter { it.format == MediaFormat.M4A || it.format == MediaFormat.MPEG_4 }
            .maxByOrNull { it.averageBitrate }
            ?: list.maxByOrNull { it.averageBitrate }
    }

    private suspend fun downloadStreamWithRanges(
        streamUrl: String,
        destFile: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        val totalSize = probeContentLength(streamUrl)
        val chunkSize = 2L * 1024L * 1024L
        var downloaded = 0L
        var lastReportMs = 0L
        val buf = ByteArray(64 * 1024)

        FileOutputStream(destFile).use { out ->
            if (totalSize > 0L) {
                while (downloaded < totalSize) {
                    currentCoroutineContext().ensureActive()
                    val end = minOf(downloaded + chunkSize - 1L, totalSize - 1L)
                    val conn = openConnection(streamUrl, "bytes=$downloaded-$end")
                    try {
                        val code = conn.responseCode
                        if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                            throw IOException("YouTube download failed (HTTP $code)")
                        }
                        BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 150L) {
                                    lastReportMs = now
                                    onBytes(downloaded, totalSize)
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            } else {
                val conn = openConnection(streamUrl, rangeHeader = null)
                try {
                    val code = conn.responseCode
                    if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                        throw IOException("YouTube download failed (HTTP $code)")
                    }
                    val reportedLen = conn.contentLengthLong.coerceAtLeast(0L)
                    BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 150L) {
                                lastReportMs = now
                                onBytes(downloaded, reportedLen)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
            out.flush()
        }
        onBytes(downloaded, if (totalSize > 0L) totalSize else downloaded)
    }

    private fun probeContentLength(url: String): Long {
        val conn = openConnection(url, "bytes=0-0")
        return try {
            val code = conn.responseCode
            val range = conn.getHeaderField("Content-Range")
            if (code == HttpURLConnection.HTTP_PARTIAL && !range.isNullOrBlank() && range.contains('/')) {
                range.substringAfter('/').toLongOrNull() ?: -1L
            } else if (code == HttpURLConnection.HTTP_OK) {
                conn.contentLengthLong
            } else {
                -1L
            }
        } catch (_: Exception) {
            -1L
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String, rangeHeader: String?): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", SimpleHttpDownloader.USER_AGENT)
            if (rangeHeader != null) {
                setRequestProperty("Range", rangeHeader)
            }
        }
    }

    private fun parseResolutionHeight(res: String?): Int {
        if (res.isNullOrBlank()) return 0
        return res.filter { it.isDigit() }.toIntOrNull() ?: 0
    }
}
