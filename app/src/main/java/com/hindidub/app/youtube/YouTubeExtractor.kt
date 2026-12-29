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
    val videoFile: File,
    val audioFile: File, // Same as videoFile when a muxed MP4 stream was downloaded
    val durationMs: Long
)

/**
 * Resolves and downloads YouTube video + audio streams using NewPipeExtractor (no API keys).
 * Prefers H.264/MP4 streams so MediaExtractor/MediaMuxer can copy the video track untouched.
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

    suspend fun downloadVideoAndAudio(
        rawUrl: String,
        targetDir: File,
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
            throw IOException("YouTube temporarily rate-limited this request. Wait a moment or use a local video file.", e)
        } catch (e: ContentNotAvailableException) {
            throw IOException("This YouTube video is unavailable or deleted.", e)
        } catch (e: Exception) {
            Log.e(TAG, "NewPipe extraction failed for $watchUrl", e)
            throw IOException(
                "Could not extract this YouTube video. YouTube may have changed something — local video files always work.",
                e
            )
        }

        if (info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM) {
            throw IOException("Live streams cannot be dubbed. Please pick a finished YouTube video.")
        }

        val title = info.name.orEmpty().ifBlank { "YouTube Video" }
        val durationMs = (info.duration.coerceAtLeast(0L)) * 1000L

        // 1) Prefer a muxed MP4 stream (usually 720p or 360p H.264 + AAC) — simplest & most reliable
        val muxedMp4 = info.videoStreams
            .orEmpty()
            .filter { it.format == MediaFormat.MPEG_4 && !it.content.isNullOrBlank() }
            .sortedByDescending { parseResolutionHeight(it.resolution) }
            .firstOrNull { parseResolutionHeight(it.resolution) <= 1080 }

        if (muxedMp4 != null) {
            val outFile = File(targetDir, "yt_muxed.mp4")
            Log.i(TAG, "Downloading muxed MP4 ${muxedMp4.resolution} for '$title'")
            downloadStreamWithRanges(
                streamUrl = muxedMp4.content,
                destFile = outFile,
                onBytes = { downloaded, total ->
                    val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    onProgress(0.05f + frac * 0.95f, "Downloading video (${muxedMp4.resolution}) • ${(frac * 100).toInt()}%")
                }
            )
            return@withContext DownloadedYouTubeMedia(
                title = title,
                videoFile = outFile,
                audioFile = outFile,
                durationMs = durationMs
            )
        }

        // 2) Fallback: adaptive MP4 video-only (prefer <=720p H.264 for speed & mobile storage) + M4A/MP4 audio
        val videoOnly: VideoStream = info.videoOnlyStreams
            .orEmpty()
            .filter { it.format == MediaFormat.MPEG_4 && !it.content.isNullOrBlank() }
            .sortedWith(
                compareByDescending<VideoStream> { parseResolutionHeight(it.resolution) in 360..720 }
                    .thenByDescending { parseResolutionHeight(it.resolution) <= 1080 }
                    .thenByDescending { parseResolutionHeight(it.resolution) }
            )
            .firstOrNull()
            ?: throw IOException("No compatible MP4 video stream found for this YouTube video.")

        val audioStream: AudioStream = info.audioStreams
            .orEmpty()
            .filter { (it.format == MediaFormat.M4A || it.format == MediaFormat.MPEG_4) && !it.content.isNullOrBlank() }
            .sortedByDescending { it.averageBitrate }
            .firstOrNull()
            ?: info.audioStreams
                .orEmpty()
                .firstOrNull { !it.content.isNullOrBlank() }
            ?: throw IOException("No audio stream found for this YouTube video.")

        val videoFile = File(targetDir, "yt_video.mp4")
        val audioFile = File(targetDir, "yt_audio.m4a")

        Log.i(TAG, "Downloading adaptive video ${videoOnly.resolution} + audio ${audioStream.averageBitrate}kbps for '$title'")
        downloadStreamWithRanges(
            streamUrl = videoOnly.content,
            destFile = videoFile,
            onBytes = { downloaded, total ->
                val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                onProgress(0.05f + frac * 0.75f, "Downloading video (${videoOnly.resolution}) • ${(frac * 100).toInt()}%")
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

    /**
     * Downloads a YouTube CDN stream to disk using ranged chunks (2 MB) to reduce throttling
     * and support clean coroutine cancellation.
     */
    private suspend fun downloadStreamWithRanges(
        streamUrl: String,
        destFile: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        val totalSize = probeContentLength(streamUrl)
        val chunkSize = 2L * 1024L * 1024L // 2 MB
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
