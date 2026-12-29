package com.hindidub.app.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.hindidub.app.dub.ClipPlacementReport
import com.hindidub.app.dub.DubClipInput
import com.hindidub.app.dub.TimelineMath
import com.hindidub.app.dub.TimelineTrackAssembler
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MuxResult(
    val galleryUri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val placedClips: Int,
    val truncatedClips: Int
)

/**
 * Encodes the timeline-synced Hindi dub track (44.1 kHz mono PCM -> AAC-LC) via MediaCodec,
 * copies the original video track untouched via MediaExtractor/MediaMuxer (preserving quality,
 * resolution, FPS, and rotation), and saves the resulting MP4 into `Movies/HindiDub`.
 */
object VideoMuxerEngine {
    private const val TAG = "VideoMuxerEngine"
    private const val AAC_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
    private const val AAC_BITRATE = 96_000
    private const val SAMPLE_RATE = TimelineMath.OUTPUT_SAMPLE_RATE
    private const val CHANNEL_COUNT = 1
    private const val TIMEOUT_US = 10_000L

    private val MP4_VIDEO_MIMES = setOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_MPEG4,
        MediaFormat.MIMETYPE_VIDEO_H263
    )

    suspend fun muxDubbedVideoAndSaveToGallery(
        context: Context,
        sourceVideoUri: Uri,
        sourceDisplayName: String,
        totalDurationMs: Long,
        clips: List<DubClipInput>,
        tempDir: File,
        onProgress: (Float, String) -> Unit
    ): MuxResult {
        tempDir.mkdirs()
        val tempOutFile = File(tempDir, "dubbed_output_${System.currentTimeMillis()}.mp4")
        val aacTempFile = File(tempDir, "dubbed_audio_${System.currentTimeMillis()}.aac")

        var placedCount = 0
        var truncatedCount = 0

        try {
            // 1) Stream timeline-placed Hindi dub PCM16 straight into an AAC MediaCodec encoder
            //    and write ADTS AAC frames? Better: encode straight into a temp M4A audio-only MP4
            //    with MediaMuxer so we don't have to synthesize ADTS headers manually!
            onProgress(0.05f, "Fitting Hindi clips to original timestamps...")
            encodeDubbedTrackToM4a(
                clips = clips,
                totalDurationMs = totalDurationMs,
                outM4aFile = aacTempFile,
                onReport = { report ->
                    placedCount++
                    if (report.wasTruncated) truncatedCount++
                },
                onProgress = { p ->
                    onProgress(0.05f + p * 0.50f, "Encoding synced Hindi audio...")
                }
            )

            currentCoroutineContext().ensureActive()

            // 2) Copy original video track + new AAC dubbed audio track into final MP4
            onProgress(0.60f, "Muxing original video with Hindi audio...")
            val rotation = readVideoRotation(context, sourceVideoUri)
            muxVideoAndAudio(
                context = context,
                sourceVideoUri = sourceVideoUri,
                dubbedAudioFile = aacTempFile,
                outputMp4File = tempOutFile,
                rotationDegrees = rotation,
                totalDurationMs = totalDurationMs,
                onProgress = { p ->
                    onProgress(0.60f + p * 0.30f, "Building video file...")
                }
            )

            currentCoroutineContext().ensureActive()

            // 3) Save into Movies/HindiDub via MediaStore
            onProgress(0.92f, "Saving to Gallery (Movies/HindiDub)...")
            val outName = buildOutputFileName(sourceDisplayName)
            val galleryUri = saveMp4ToGallery(context, tempOutFile, outName)
            val sizeBytes = tempOutFile.length()

            onProgress(1.0f, "Saved to Movies/HindiDub/$outName")
            Log.i(TAG, "Saved dubbed video: $outName ($sizeBytes bytes, $placedCount clips, $truncatedCount trimmed)")

            return MuxResult(
                galleryUri = galleryUri,
                displayName = outName,
                durationMs = totalDurationMs,
                sizeBytes = sizeBytes,
                placedClips = placedCount,
                truncatedClips = truncatedCount
            )
        } finally {
            aacTempFile.delete()
            tempOutFile.delete()
        }
    }

    private suspend fun encodeDubbedTrackToM4a(
        clips: List<DubClipInput>,
        totalDurationMs: Long,
        outM4aFile: File,
        onReport: (ClipPlacementReport) -> Unit,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(AAC_MIME, SAMPLE_RATE, CHANNEL_COUNT).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }

        val encoder = MediaCodec.createEncoderByType(AAC_MIME)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()
        val totalSamples = TimelineMath.msToSample(totalDurationMs.coerceAtLeast(1L), SAMPLE_RATE)
        var submittedSamples = 0L
        var lastReportMs = 0L

        fun drainEncoder(endOfStream: Boolean) {
            var eosRetries = 0
            while (true) {
                val outIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) TIMEOUT_US else 0L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                        eosRetries++
                        if (eosRetries > 250) {
                            Log.w(TAG, "AAC encoder EOS drain timed out after $eosRetries retries")
                            break
                        }
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxerStarted) throw IOException("Audio encoder output format changed twice")
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        eosRetries = 0
                        val outBuf = encoder.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0 && muxerStarted) {
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                            }
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }
        }

        fun feedPcmBytes(byteArray: ByteArray, byteCount: Int) {
            var offset = 0
            while (offset < byteCount) {
                val inIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val inBuf = encoder.getInputBuffer(inIndex) ?: continue
                    inBuf.clear()
                    val take = minOf(inBuf.remaining(), byteCount - offset)
                    val aligned = (take / 2) * 2
                    if (aligned <= 0) break
                    inBuf.put(byteArray, offset, aligned)
                    val ptsUs = (submittedSamples * 1_000_000L) / SAMPLE_RATE.toLong()
                    encoder.queueInputBuffer(inIndex, 0, aligned, ptsUs, 0)
                    submittedSamples += (aligned / 2).toLong()
                    offset += aligned
                }
                drainEncoder(endOfStream = false)
            }
        }

        try {
            val byteScratch = ByteArray(8192 * 2)
            val byteBuf = ByteBuffer.wrap(byteScratch).order(ByteOrder.LITTLE_ENDIAN)

            TimelineTrackAssembler.streamDubbedPcm16(
                clips = clips,
                totalDurationMs = totalDurationMs,
                sampleRate = SAMPLE_RATE,
                chunkSamples = 4096,
                deleteClipsAfterUse = true,
                onReport = onReport
            ) { pcm16, count ->
                byteBuf.clear()
                for (i in 0 until count) {
                    byteBuf.putShort(pcm16[i])
                }
                feedPcmBytes(byteScratch, count * 2)
                val now = System.currentTimeMillis()
                if (now - lastReportMs >= 120L) {
                    lastReportMs = now
                    val frac = (submittedSamples.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f)
                    onProgress(frac)
                }
            }

            currentCoroutineContext().ensureActive()

            // Signal end-of-stream to AAC encoder
            var eosQueued = false
            while (!eosQueued) {
                val inIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val ptsUs = (submittedSamples * 1_000_000L) / SAMPLE_RATE.toLong()
                    encoder.queueInputBuffer(inIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                } else {
                    drainEncoder(endOfStream = false)
                }
            }
            drainEncoder(endOfStream = true)
            onProgress(1f)
        } finally {
            try { encoder.stop() } catch (_: Exception) {}
            try { encoder.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer.stop() } catch (_: Exception) {}
            try { muxer.release() } catch (_: Exception) {}
        }
    }

    private suspend fun muxVideoAndAudio(
        context: Context,
        sourceVideoUri: Uri,
        dubbedAudioFile: File,
        outputMp4File: File,
        rotationDegrees: Int,
        totalDurationMs: Long,
        onProgress: (Float) -> Unit
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            if (sourceVideoUri.scheme == "file" && sourceVideoUri.path != null) {
                videoExtractor.setDataSource(sourceVideoUri.path!!)
            } else {
                videoExtractor.setDataSource(context, sourceVideoUri, null)
            }
            audioExtractor.setDataSource(dubbedAudioFile.absolutePath)

            var srcVideoTrack = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    srcVideoTrack = i
                    videoFormat = fmt
                    break
                }
            }
            if (srcVideoTrack < 0 || videoFormat == null) {
                throw IOException("Selected file does not contain a video track.")
            }

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME) ?: ""
            if (videoMime !in MP4_VIDEO_MIMES) {
                throw IOException("Unsupported video codec ($videoMime) for MP4 export. Please use an H.264/H.265 MP4 video.")
            }

            var srcAudioTrack = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    srcAudioTrack = i
                    audioFormat = fmt
                    break
                }
            }
            if (srcAudioTrack < 0 || audioFormat == null) {
                throw IOException("Internal error: encoded Hindi audio track missing.")
            }

            videoExtractor.selectTrack(srcVideoTrack)
            audioExtractor.selectTrack(srcAudioTrack)

            muxer = MediaMuxer(outputMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotationDegrees != 0) {
                muxer.setOrientationHint(rotationDegrees)
            }
            val dstVideoTrack = muxer.addTrack(videoFormat)
            val dstAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            val totalUs = (totalDurationMs * 1000L).coerceAtLeast(1L)

            // Copy video samples untouched
            while (true) {
                currentCoroutineContext().ensureActive()
                buffer.clear()
                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoExtractor.sampleTime.coerceAtLeast(0L)
                info.flags = mapExtractorFlags(videoExtractor.sampleFlags)
                muxer.writeSampleData(dstVideoTrack, buffer, info)
                videoExtractor.advance()
                onProgress(((info.presentationTimeUs.toFloat() / totalUs.toFloat()) * 0.7f).coerceIn(0f, 0.7f))
            }

            // Copy dubbed AAC audio samples untouched
            while (true) {
                currentCoroutineContext().ensureActive()
                buffer.clear()
                val size = audioExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = audioExtractor.sampleTime.coerceAtLeast(0L)
                info.flags = mapExtractorFlags(audioExtractor.sampleFlags)
                muxer.writeSampleData(dstAudioTrack, buffer, info)
                audioExtractor.advance()
                onProgress(0.7f + ((info.presentationTimeUs.toFloat() / totalUs.toFloat()) * 0.3f).coerceIn(0f, 0.3f))
            }
        } finally {
            videoExtractor.release()
            audioExtractor.release()
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun mapExtractorFlags(sampleFlags: Int): Int {
        var flags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return flags
    }

    private fun readVideoRotation(context: Context, uri: Uri): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) {
                retriever.setDataSource(uri.path!!)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            0
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun buildOutputFileName(sourceDisplayName: String): String {
        val base = sourceDisplayName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(40)
            .ifEmpty { "video" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "HindiDub_${base}_${stamp}.mp4"
    }

    private fun saveMp4ToGallery(context: Context, srcMp4: File, fileName: String): Uri {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/HindiDub")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create gallery entry in Movies/HindiDub.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(srcMp4).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                    out.flush()
                } ?: throw IOException("Could not open gallery output stream.")
                val done = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                return uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "HindiDub"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            FileInputStream(srcMp4).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, 64 * 1024)
                    out.flush()
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(dest.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            return Uri.fromFile(dest)
        }
    }
}
