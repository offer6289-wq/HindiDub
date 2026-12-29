package com.hindidub.app.dub

import com.hindidub.app.audio.StreamingMonoResampler
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedAudioClip(
    val samples: FloatArray,
    val sampleRate: Int
) {
    val durationMs: Long
        get() = TimelineMath.samplesToMs(samples.size.toLong(), sampleRate)
}

/**
 * Pure Kotlin WAV reader/writer supporting PCM 8/16/24/32-bit and IEEE float32 WAV files
 * produced by Android's `TextToSpeech.synthesizeToFile`.
 */
object WavFileCodec {

    fun readAsMonoFloat(file: File, targetSampleRate: Int = TimelineMath.OUTPUT_SAMPLE_RATE): DecodedAudioClip {
        val bytes = BufferedInputStream(FileInputStream(file), 32 * 1024).use { it.readBytes() }
        if (bytes.size < 44) {
            throw IOException("WAV file too small (${bytes.size} bytes)")
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (readTag(buf, 0) != "RIFF" || readTag(buf, 8) != "WAVE") {
            throw IOException("Invalid WAV header")
        }

        var pos = 12
        var audioFormat = 1 // 1 = PCM int, 3 = IEEE float
        var numChannels = 1
        var sampleRate = 24_000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = readTag(buf, pos)
            val chunkSize = buf.getInt(pos + 4)
            val payloadStart = pos + 8
            if (chunkSize < 0 || payloadStart > bytes.size) break

            when (id) {
                "fmt " -> {
                    if (payloadStart + 16 <= bytes.size) {
                        audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                        numChannels = (buf.getShort(payloadStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                        sampleRate = buf.getInt(payloadStart + 4).coerceAtLeast(8_000)
                        bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
                        // WAVE_FORMAT_EXTENSIBLE (0xFFFE)
                        if (audioFormat == 0xFFFE && chunkSize >= 40 && payloadStart + 26 <= bytes.size) {
                            audioFormat = buf.getShort(payloadStart + 24).toInt() and 0xFFFF
                        }
                    }
                }
                "data" -> {
                    dataOffset = payloadStart
                    dataSize = minOf(chunkSize, bytes.size - payloadStart)
                    break
                }
            }
            pos = payloadStart + chunkSize + (chunkSize and 1)
        }

        if (dataOffset < 0 || dataSize <= 0) {
            return DecodedAudioClip(FloatArray(0), targetSampleRate)
        }

        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val totalSamples = dataSize / bytesPerSample
        val frameCount = totalSamples / numChannels
        val interleaved = FloatArray(frameCount * numChannels)

        buf.position(dataOffset)
        when {
            audioFormat == 3 && bitsPerSample == 32 -> {
                for (i in interleaved.indices) {
                    interleaved[i] = buf.float.coerceIn(-1f, 1f)
                }
            }
            bitsPerSample == 8 -> {
                for (i in interleaved.indices) {
                    val v = (buf.get().toInt() and 0xFF) - 128
                    interleaved[i] = (v / 128f).coerceIn(-1f, 1f)
                }
            }
            bitsPerSample == 24 -> {
                for (i in interleaved.indices) {
                    val b0 = buf.get().toInt() and 0xFF
                    val b1 = buf.get().toInt() and 0xFF
                    val b2 = buf.get().toInt()
                    val v = (b2 shl 16) or (b1 shl 8) or b0
                    interleaved[i] = (v / 8_388_608f).coerceIn(-1f, 1f)
                }
            }
            bitsPerSample == 32 -> {
                for (i in interleaved.indices) {
                    interleaved[i] = (buf.int / 2_147_483_648f).coerceIn(-1f, 1f)
                }
            }
            else -> { // 16-bit signed PCM
                for (i in interleaved.indices) {
                    interleaved[i] = (buf.short / 32_768f).coerceIn(-1f, 1f)
                }
            }
        }

        val resampler = StreamingMonoResampler(
            inputSampleRate = sampleRate,
            channelCount = numChannels,
            targetSampleRate = targetSampleRate
        )
        val mono = resampler.process(interleaved, interleaved.size)
        return DecodedAudioClip(mono, targetSampleRate)
    }

    fun writeMono16BitWav(file: File, samples: FloatArray, sampleRate: Int) {
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }

        BufferedOutputStream(FileOutputStream(file), 32 * 1024).use { out ->
            out.write(header.array())
            val pcm = ByteBuffer.allocate(minOf(samples.size, 8192) * 2).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < samples.size) {
                pcm.clear()
                val take = minOf(8192, samples.size - idx)
                for (k in 0 until take) {
                    val s = (samples[idx + k].coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
                    pcm.putShort(s)
                }
                out.write(pcm.array(), 0, take * 2)
                idx += take
            }
            out.flush()
        }
    }

    private fun readTag(buf: ByteBuffer, offset: Int): String {
        val arr = ByteArray(4)
        for (i in 0 until 4) arr[i] = buf.get(offset + i)
        return String(arr, Charsets.US_ASCII)
    }
}
