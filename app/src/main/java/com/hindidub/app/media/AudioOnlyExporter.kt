package com.hindidub.app.media

import android.content.Context
import com.hindidub.app.dub.DubClipInput
import com.hindidub.app.dub.TimelineMath
import com.hindidub.app.dub.TimelineTrackAssembler
import com.hindidub.app.settings.AudioOutputFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Exports a full-length, exact-duration Hindi-dubbed audio file (M4A/AAC or WAV)
 * with silence gaps preserved — WITHOUT copying or muxing any video track.
 * Ideal for fast dubbing and attaching the audio track in a video editor.
 */
object AudioOnlyExporter {
    private const val SAMPLE_RATE = TimelineMath.OUTPUT_SAMPLE_RATE

    suspend fun exportDubbedAudio(
        context: Context,
        sourceDisplayName: String,
        totalDurationMs: Long,
        clips: List<DubClipInput>,
        audioFormat: AudioOutputFormat,
        customFolderUri: String?,
        customFolderLabel: String?,
        tempDir: File,
        onProgress: (Float, String) -> Unit
    ): MuxResult {
        tempDir.mkdirs()
        val tempFile = File(tempDir, "dubbed_audio_only_${System.currentTimeMillis()}.${audioFormat.extension}")
        var placedCount = 0
        var truncatedCount = 0

        try {
            when (audioFormat) {
                AudioOutputFormat.M4A_AAC -> {
                    onProgress(0.05f, "Encoding synced Hindi audio (M4A/AAC)...")
                    VideoMuxerEngine.encodeDubbedTrackToM4a(
                        clips = clips,
                        totalDurationMs = totalDurationMs,
                        outM4aFile = tempFile,
                        onReport = { r ->
                            placedCount++
                            if (r.wasTruncated) truncatedCount++
                        },
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.85f, "Encoding synced Hindi M4A (${(p * 100).toInt()}%)...")
                        }
                    )
                }

                AudioOutputFormat.WAV -> {
                    onProgress(0.05f, "Writing synced Hindi audio (WAV)...")
                    val (placed, truncated) = writeStreamingWav(
                        clips = clips,
                        totalDurationMs = totalDurationMs,
                        outWavFile = tempFile,
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.85f, "Writing synced Hindi WAV (${(p * 100).toInt()}%)...")
                        }
                    )
                    placedCount = placed
                    truncatedCount = truncated
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.92f, "Saving ${audioFormat.extension.uppercase()} file...")

            val saved = OutputSaver.saveOutputFile(
                context = context,
                srcFile = tempFile,
                sourceDisplayName = sourceDisplayName,
                extension = audioFormat.extension,
                mimeType = audioFormat.mimeType,
                isVideo = false,
                customFolderUri = customFolderUri,
                customFolderLabel = customFolderLabel
            )

            onProgress(1f, "Saved to ${saved.folderDisplay}/${saved.finalFileName}")
            return MuxResult(
                galleryUri = saved.uri,
                displayName = saved.finalFileName,
                folderDisplay = saved.folderDisplay,
                mimeType = saved.mimeType,
                isAudioOnly = true,
                durationMs = totalDurationMs,
                sizeBytes = tempFile.length(),
                placedClips = placedCount,
                truncatedClips = truncatedCount
            )
        } finally {
            tempFile.delete()
        }
    }

    private suspend fun writeStreamingWav(
        clips: List<DubClipInput>,
        totalDurationMs: Long,
        outWavFile: File,
        onProgress: (Float) -> Unit
    ): Pair<Int, Int> {
        val totalSamples = TimelineMath.msToSample(totalDurationMs.coerceAtLeast(1L), SAMPLE_RATE)
        var writtenSamples = 0L
        var placed = 0
        var truncated = 0
        var lastReportMs = 0L

        val byteScratch = ByteArray(8192 * 2)
        val byteBuf = ByteBuffer.wrap(byteScratch).order(ByteOrder.LITTLE_ENDIAN)

        // Write 44-byte placeholder header first, then stream PCM chunks, then patch header sizes
        BufferedOutputStream(FileOutputStream(outWavFile), 64 * 1024).use { out ->
            out.write(ByteArray(44))

            TimelineTrackAssembler.streamDubbedPcm16(
                clips = clips,
                totalDurationMs = totalDurationMs,
                sampleRate = SAMPLE_RATE,
                chunkSamples = 4096,
                deleteClipsAfterUse = true,
                onReport = { r ->
                    placed++
                    if (r.wasTruncated) truncated++
                }
            ) { pcm16, count ->
                byteBuf.clear()
                for (i in 0 until count) {
                    byteBuf.putShort(pcm16[i])
                }
                out.write(byteScratch, 0, count * 2)
                writtenSamples += count.toLong()
                val now = System.currentTimeMillis()
                if (now - lastReportMs >= 150L) {
                    lastReportMs = now
                    onProgress((writtenSamples.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f))
                }
            }
            out.flush()
        }

        currentCoroutineContext().ensureActive()

        val dataBytes = writtenSamples * 2L
        val riffSize = (36L + dataBytes).coerceAtMost(UInt.MAX_VALUE.toLong()).toInt()
        val dataSizeInt = dataBytes.coerceAtMost(UInt.MAX_VALUE.toLong()).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(riffSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSizeInt)
        }
        RandomAccessFile(outWavFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header.array())
        }
        onProgress(1f)
        return placed to truncated
    }
}
