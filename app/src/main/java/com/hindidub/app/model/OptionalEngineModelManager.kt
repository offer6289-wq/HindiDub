package com.hindidub.app.model

import android.content.Context
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class OptionalEngineModelId(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedBytes: Long,
    val expectedSha256: String,
    val sizeLabel: String,
    val minFreeRamMb: Long,
    val licenseSummary: String
) {
    WHISPER_SMALL_EN(
        id = "whisper_small_en",
        displayName = "Whisper small.en (q5_1)",
        fileName = "ggml-small.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en-q5_1.bin",
        expectedBytes = 190_098_681L,
        expectedSha256 = "bfdff4894dcb76bbf647d56263ea2a96645423f1669176f4844a1bf8e478ad30",
        sizeLabel = "190 MB",
        minFreeRamMb = 900L,
        licenseSummary = "whisper.cpp & OpenAI Whisper small.en: MIT License."
    ),
    QWEN_HINGLISH(
        id = "qwen25_15b_hinglish",
        displayName = "Qwen2.5-1.5B-Instruct (q4_k_m)",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        expectedBytes = 1_117_320_736L,
        expectedSha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
        sizeLabel = "1.04 GB",
        minFreeRamMb = 1_800L,
        licenseSummary = "llama.cpp: MIT License • Qwen2.5-1.5B-Instruct: Apache License 2.0."
    )
}

sealed interface OptionalModelStatus {
    data object NotDownloaded : OptionalModelStatus
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : OptionalModelStatus {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Paused(val downloadedBytes: Long, val totalBytes: Long) : OptionalModelStatus {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val label: String) : OptionalModelStatus
    data class Downloaded(val diskBytes: Long) : OptionalModelStatus
    data class Error(val message: String, val downloadedBytes: Long = 0L) : OptionalModelStatus
}

/**
 * Manages resumable download, size + SHA-256 verification, pause/resume, retry,
 * and deletion for optional on-demand ASR/Translation models (Whisper small.en & Qwen2.5-1.5B).
 * Models are NEVER bundled in the APK and never marked ready if partial or corrupt.
 */
class OptionalEngineModelManager(private val context: Context) {

    private val rootDir: File
        get() = File(context.applicationContext.filesDir, "optional_models").apply { mkdirs() }

    private val _statuses = MutableStateFlow(buildInitialStatuses())
    val statuses: StateFlow<Map<OptionalEngineModelId, OptionalModelStatus>> = _statuses.asStateFlow()

    fun modelFile(id: OptionalEngineModelId): File = File(rootDir, id.fileName)
    private fun partFile(id: OptionalEngineModelId): File = File(rootDir, "${id.fileName}.part")

    fun isDownloaded(id: OptionalEngineModelId): Boolean {
        val f = modelFile(id)
        return f.isFile && f.length() == id.expectedBytes
    }

    fun refreshStatuses() {
        _statuses.update { current ->
            OptionalEngineModelId.entries.associateWith { id ->
                val cur = current[id]
                if (cur is OptionalModelStatus.Downloading || cur is OptionalModelStatus.Verifying) {
                    cur
                } else {
                    computeDiskStatus(id)
                }
            }
        }
    }

    fun deleteModel(id: OptionalEngineModelId) {
        modelFile(id).delete()
        partFile(id).delete()
        setStatus(id, OptionalModelStatus.NotDownloaded)
    }

    fun markPaused(id: OptionalEngineModelId) {
        val partial = partFile(id).takeIf { it.isFile }?.length() ?: 0L
        if (partial > 0L) {
            setStatus(id, OptionalModelStatus.Paused(partial, id.expectedBytes))
        } else {
            setStatus(id, computeDiskStatus(id))
        }
    }

    suspend fun downloadModel(
        id: OptionalEngineModelId,
        onProgress: ((progress: Float, detail: String) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        val finalFile = modelFile(id)
        if (isDownloaded(id)) {
            setStatus(id, OptionalModelStatus.Downloaded(finalFile.length()))
            onProgress?.invoke(1f, "${id.displayName} ready")
            return@withContext finalFile
        }

        val partialFile = partFile(id)
        val existingBytes = if (partialFile.isFile) partialFile.length().coerceAtMost(id.expectedBytes) else 0L
        val remainingNeed = (id.expectedBytes - existingBytes).coerceAtLeast(0L) + 180L * 1024L * 1024L
        checkFreeSpace(remainingNeed, id.displayName)

        try {
            if (existingBytes > id.expectedBytes) {
                partialFile.delete()
            }
            val resumeFrom = if (partialFile.isFile) partialFile.length() else 0L
            setStatus(id, OptionalModelStatus.Downloading(resumeFrom, id.expectedBytes))
            onProgress?.invoke(
                (resumeFrom.toFloat() / id.expectedBytes.toFloat()).coerceIn(0f, 0.99f),
                if (resumeFrom > 0L) "Resuming ${id.displayName}..." else "Downloading ${id.displayName} (${id.sizeLabel})..."
            )

            if (resumeFrom < id.expectedBytes) {
                downloadResumable(id.downloadUrl, partialFile, resumeFrom, id.expectedBytes) { downloaded, total ->
                    val effectiveTotal = if (total > 0L) total else id.expectedBytes
                    setStatus(id, OptionalModelStatus.Downloading(downloaded, effectiveTotal))
                    val frac = (downloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
                    onProgress?.invoke(frac * 0.92f, "Downloading ${id.displayName} • ${(frac * 100f).toInt()}%")
                }
            }

            currentCoroutineContext().ensureActive()

            setStatus(id, OptionalModelStatus.Verifying("Verifying size & SHA-256..."))
            onProgress?.invoke(0.95f, "Verifying ${id.displayName} integrity...")

            val actualSize = partialFile.length()
            if (actualSize != id.expectedBytes) {
                throw IOException(
                    "Download incomplete (${actualSize / (1024 * 1024)} MB of ${id.expectedBytes / (1024 * 1024)} MB). Tap Resume or Retry."
                )
            }

            val actualSha = computeSha256(partialFile)
            if (!actualSha.equals(id.expectedSha256, ignoreCase = true)) {
                partialFile.delete()
                throw IOException("${id.displayName} failed SHA-256 verification and was removed. Please download again.")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partialFile.renameTo(finalFile)) {
                partialFile.copyTo(finalFile, overwrite = true)
                partialFile.delete()
            }

            setStatus(id, OptionalModelStatus.Downloaded(finalFile.length()))
            onProgress?.invoke(1f, "${id.displayName} ready")
            Log.i(TAG, "Verified & installed optional model ${id.fileName} (${finalFile.length()} bytes)")
            finalFile
        } catch (e: CancellationException) {
            markPaused(id)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed downloading ${id.fileName}", e)
            val partialLen = partialFile.takeIf { it.isFile }?.length() ?: 0L
            val msg = e.message ?: "Download failed for ${id.displayName}. Check internet and tap Retry."
            setStatus(id, OptionalModelStatus.Error(msg, partialLen))
            throw IOException(msg, e)
        }
    }

    private suspend fun downloadResumable(
        urlStr: String,
        dest: File,
        resumeOffset: Long,
        expectedTotal: Long,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        var currentUrl = urlStr
        var redirects = 0
        var conn: HttpURLConnection? = null

        try {
            while (redirects < 8) {
                currentCoroutineContext().ensureActive()
                val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 25_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "HindiDub-Android/1.3")
                    if (resumeOffset > 0L) {
                        setRequestProperty("Range", "bytes=$resumeOffset-")
                    }
                }
                conn = connection
                val code = connection.responseCode
                if (code in 300..399) {
                    val loc = connection.getHeaderField("Location")
                        ?: throw IOException("Redirect missing Location header")
                    connection.disconnect()
                    currentUrl = loc
                    redirects++
                    continue
                }
                if (code == 416) {
                    // Range not satisfiable — restart cleanly
                    connection.disconnect()
                    dest.delete()
                    return downloadResumable(urlStr, dest, 0L, expectedTotal, onBytes)
                }
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException("Download server returned HTTP $code")
                }

                val isAppend = code == HttpURLConnection.HTTP_PARTIAL && resumeOffset > 0L
                val startPos = if (isAppend) resumeOffset else 0L
                val contentLen = connection.contentLengthLong.coerceAtLeast(0L)
                val total = if (isAppend && contentLen > 0L) startPos + contentLen else if (contentLen > 0L) contentLen else expectedTotal

                var downloaded = startPos
                var lastEmit = 0L
                val buf = ByteArray(128 * 1024)

                BufferedInputStream(connection.inputStream, 128 * 1024).use { input ->
                    FileOutputStream(dest, isAppend).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 180L) {
                                lastEmit = now
                                onBytes(downloaded, total)
                            }
                        }
                        out.flush()
                    }
                }
                onBytes(downloaded, total)
                return
            }
            throw IOException("Too many redirects while downloading model")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        BufferedInputStream(FileInputStream(file), 256 * 1024).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun buildInitialStatuses(): Map<OptionalEngineModelId, OptionalModelStatus> =
        OptionalEngineModelId.entries.associateWith { computeDiskStatus(it) }

    private fun computeDiskStatus(id: OptionalEngineModelId): OptionalModelStatus {
        if (isDownloaded(id)) {
            return OptionalModelStatus.Downloaded(modelFile(id).length())
        }
        val part = partFile(id)
        if (part.isFile && part.length() > 0L) {
            return OptionalModelStatus.Paused(part.length(), id.expectedBytes)
        }
        return OptionalModelStatus.NotDownloaded
    }

    private fun setStatus(id: OptionalEngineModelId, status: OptionalModelStatus) {
        _statuses.update { it + (id to status) }
    }

    private fun checkFreeSpace(minBytes: Long, modelLabel: String) {
        try {
            val avail = StatFs(rootDir.absolutePath).availableBytes
            if (avail < minBytes) {
                val availMb = avail / (1024L * 1024L)
                val needMb = minBytes / (1024L * 1024L)
                throw IOException("Not enough storage for $modelLabel ($availMb MB free, need about $needMb MB).")
            }
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "OptionalEngineModelMgr"
    }
}
