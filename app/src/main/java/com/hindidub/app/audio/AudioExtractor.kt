package com.hindidub.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.hindidub.app.model.VideoMetadata
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.ByteOrder

object AudioExtractor {
    private const val TAG = "AudioExtractor"
    private const val TIMEOUT_US = 10_000L
    const val TARGET_SAMPLE_RATE = 16_000

    fun inspectVideo(context: Context, uri: Uri): VideoMetadata {
        var displayName = "Selected video"
        var sizeBytes: Long? = null

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    displayName = cursor.getString(nameIdx)
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        val extractor = MediaExtractor()
        return try {
            if (uri.scheme == "file" && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }
            var durationUs = 0L
            var width: Int? = null
            var height: Int? = null
            var hasAudio = false
            var sampleRate: Int? = null
            var channels: Int? = null

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val d = format.getLong(MediaFormat.KEY_DURATION)
                    if (d > durationUs) durationUs = d
                }
                if (mime.startsWith("video/") && width == null) {
                    if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                        width = format.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                } else if (mime.startsWith("audio/") && !hasAudio) {
                    hasAudio = true
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            VideoMetadata(
                uriString = uri.toString(),
                displayName = displayName,
                durationMs = (durationUs / 1000L).coerceAtLeast(0L),
                sizeBytes = sizeBytes,
                width = width,
                height = height,
                hasAudioTrack = hasAudio,
                audioSampleRate = sampleRate,
                audioChannelCount = channels
            )
        } finally {
            extractor.release()
        }
    }

    /**
     * Streams decoded 16 kHz mono float32 audio chunks from the video's audio track
     * directly to [onChunk]. Never loads the full audio into RAM.
     */
    suspend fun streamAudioAs16kMonoFloat(
        context: Context,
        uri: Uri,
        onChunk: suspend (samples: FloatArray, count: Int, positionUs: Long, durationUs: Long) -> Unit
    ): Long {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var totalFramesEmitted = 0L

        try {
            if (uri.scheme == "file" && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            var durationUs = 0L

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val d = format.getLong(MediaFormat.KEY_DURATION)
                    if (d > durationUs) durationUs = d
                }
                if (mime.startsWith("audio/") && audioTrackIndex < 0) {
                    audioTrackIndex = i
                    audioFormat = format
                }
            }

            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IOException("This video has no audio track to transcribe.")
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Unsupported audio format in this video.")
            extractor.selectTrack(audioTrackIndex)

            var currentSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            var currentChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var currentEncoding = if (audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            var resampler = StreamingMonoResampler(currentSampleRate, currentChannels, TARGET_SAMPLE_RATE)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var interleavedScratch = FloatArray(16_384)

            Log.i(TAG, "Decoding audio mime=$mime sr=$currentSampleRate ch=$currentChannels durUs=$durationUs")

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIndex, 0, sampleSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        val newSr = if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else currentSampleRate
                        val newCh = if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else currentChannels
                        val newEnc = if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else currentEncoding

                        if (newSr != currentSampleRate || newCh != currentChannels) {
                            currentSampleRate = newSr
                            currentChannels = newCh
                            resampler = StreamingMonoResampler(currentSampleRate, currentChannels, TARGET_SAMPLE_RATE)
                        }
                        currentEncoding = newEnc
                        Log.i(TAG, "Output PCM format changed: sr=$currentSampleRate ch=$currentChannels enc=$currentEncoding")
                    }
                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val sampleCount = decodePcmToFloat(outBuf, currentEncoding) { needed ->
                                if (interleavedScratch.size < needed) {
                                    interleavedScratch = FloatArray(needed)
                                }
                                interleavedScratch
                            }

                            if (sampleCount >= currentChannels) {
                                val alignedCount = (sampleCount / currentChannels) * currentChannels
                                val resampled = resampler.process(interleavedScratch, alignedCount)
                                if (resampled.isNotEmpty()) {
                                    totalFramesEmitted += resampled.size
                                    onChunk(resampled, resampled.size, bufferInfo.presentationTimeUs, durationUs)
                                }
                            }
                        }

                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return totalFramesEmitted
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    private fun decodePcmToFloat(
        buffer: java.nio.ByteBuffer,
        encoding: Int,
        getScratch: (Int) -> FloatArray
    ): Int {
        return when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floatBuf = buffer.asFloatBuffer()
                val count = floatBuf.remaining()
                val out = getScratch(count)
                floatBuf.get(out, 0, count)
                for (i in 0 until count) {
                    out[i] = out[i].coerceIn(-1f, 1f)
                }
                count
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val count = buffer.remaining()
                val out = getScratch(count)
                for (i in 0 until count) {
                    val v = (buffer.get().toInt() and 0xFF) - 128
                    out[i] = (v / 128f).coerceIn(-1f, 1f)
                }
                count
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val count = buffer.remaining() / 3
                val out = getScratch(count)
                for (i in 0 until count) {
                    val b0 = buffer.get().toInt() and 0xFF
                    val b1 = buffer.get().toInt() and 0xFF
                    val b2 = buffer.get().toInt() // signed high byte
                    val sample = (b2 shl 16) or (b1 shl 8) or b0
                    out[i] = (sample / 8_388_608f).coerceIn(-1f, 1f)
                }
                count
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val intBuf = buffer.asIntBuffer()
                val count = intBuf.remaining()
                val out = getScratch(count)
                for (i in 0 until count) {
                    out[i] = (intBuf.get() / 2_147_483_648f).coerceIn(-1f, 1f)
                }
                count
            }
            else -> { // ENCODING_PCM_16BIT default
                val shortBuf = buffer.asShortBuffer()
                val count = shortBuf.remaining()
                val out = getScratch(count)
                for (i in 0 until count) {
                    out[i] = (shortBuf.get() / 32_768f).coerceIn(-1f, 1f)
                }
                count
            }
        }
    }
}
