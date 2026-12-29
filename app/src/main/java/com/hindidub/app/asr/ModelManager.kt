package com.hindidub.app.asr

import android.content.Context
import android.util.Log
import com.hindidub.app.model.ModelDownloadItem
import com.hindidub.app.model.SourceLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class ModelManager(private val context: Context) {

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun vadFile(): File = File(modelsDir, ModelCatalog.VAD_FILE_NAME)

    fun asrFile(language: SourceLanguage): File = File(modelsDir, language.modelFileName)

    fun areModelsReady(language: SourceLanguage): Boolean {
        return ModelCatalog.requiredSpecs(language).all { spec ->
            isValidFile(File(modelsDir, spec.localFileName), spec)
        }
    }

    fun deleteAllModels() {
        modelsDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun ensureModelsDownloaded(
        language: SourceLanguage,
        onProgress: (List<ModelDownloadItem>, String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val specs = ModelCatalog.requiredSpecs(language)
        val states = specs.map { spec ->
            val file = File(modelsDir, spec.localFileName)
            ModelDownloadItem(
                fileName = spec.localFileName,
                displayName = spec.displayName,
                isDone = isValidFile(file, spec)
            )
        }.toMutableList()

        onProgress(states.toList(), "Checking downloaded models...")

        for (i in specs.indices) {
            currentCoroutineContext().ensureActive()
            val spec = specs[i]
            val targetFile = File(modelsDir, spec.localFileName)
            if (isValidFile(targetFile, spec)) {
                states[i] = states[i].copy(isDone = true)
                continue
            }

            onProgress(states.toList(), "Downloading ${spec.displayName}...")
            downloadAndDecompress(
                spec = spec,
                targetFile = targetFile,
                onUpdate = { downloaded, total, extracting ->
                    states[i] = states[i].copy(
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        isExtracting = extracting,
                        isDone = false,
                        error = null
                    )
                    val label = if (extracting) {
                        "Unpacking ${spec.displayName}..."
                    } else {
                        "Downloading ${spec.displayName}..."
                    }
                    onProgress(states.toList(), label)
                }
            )

            states[i] = states[i].copy(isExtracting = false, isDone = true)
            onProgress(states.toList(), "${spec.displayName} ready")
        }
    }

    private suspend fun downloadAndDecompress(
        spec: RemoteModelSpec,
        targetFile: File,
        onUpdate: (downloaded: Long, total: Long, extracting: Boolean) -> Unit
    ) {
        val urls = listOf(spec.primaryUrl, spec.fallbackUrl)
        val gzTemp = File(modelsDir, "${spec.localFileName}.gz.part")
        val rawTemp = File(modelsDir, "${spec.localFileName}.part")
        var lastError: Exception? = null

        for (urlStr in urls) {
            currentCoroutineContext().ensureActive()
            try {
                Log.i(TAG, "Downloading ${spec.localFileName} from $urlStr")
                downloadFile(urlStr, gzTemp) { downloaded, total ->
                    onUpdate(downloaded, total, false)
                }

                currentCoroutineContext().ensureActive()
                onUpdate(gzTemp.length(), gzTemp.length(), true)
                decompressGzip(gzTemp, rawTemp)

                if (!isValidFile(rawTemp, spec)) {
                    throw IOException("Downloaded model file failed integrity check")
                }

                if (targetFile.exists() && !targetFile.delete()) {
                    throw IOException("Could not replace existing model file")
                }
                if (!rawTemp.renameTo(targetFile)) {
                    rawTemp.copyTo(targetFile, overwrite = true)
                    rawTemp.delete()
                }
                gzTemp.delete()
                Log.i(TAG, "Model ${spec.localFileName} ready (${targetFile.length()} bytes)")
                return
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    gzTemp.delete()
                    rawTemp.delete()
                    throw e
                }
                Log.w(TAG, "Download attempt failed for $urlStr: ${e.message}", e)
                lastError = e
                gzTemp.delete()
                rawTemp.delete()
            }
        }

        throw IOException(
            "Could not download ${spec.displayName}. Check your internet connection and tap Retry.",
            lastError
        )
    }

    private suspend fun downloadFile(
        urlStr: String,
        dest: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        var currentUrl = urlStr
        var redirects = 0
        var conn: HttpURLConnection? = null

        try {
            while (redirects < 5) {
                currentCoroutineContext().ensureActive()
                val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "HindiDub-Android/0.1")
                }
                conn = connection
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("Redirect without Location header")
                    connection.disconnect()
                    currentUrl = location
                    redirects++
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("Server returned HTTP $code")
                }

                val total = connection.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                var lastReportMs = 0L
                val buf = ByteArray(64 * 1024)

                BufferedInputStream(connection.inputStream, 64 * 1024).use { input ->
                    FileOutputStream(dest).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 100L) {
                                lastReportMs = now
                                onBytes(downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
                onBytes(downloaded, if (total > 0L) total else downloaded)
                return
            }
            throw IOException("Too many redirects")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun decompressGzip(src: File, dest: File) {
        val buf = ByteArray(64 * 1024)
        GZIPInputStream(BufferedInputStream(FileInputStream(src), 64 * 1024)).use { gis ->
            FileOutputStream(dest).use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = gis.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.flush()
            }
        }
    }

    private fun isValidFile(file: File, spec: RemoteModelSpec): Boolean {
        if (!file.exists() || !file.isFile) return false
        if (file.length() < spec.expectedMinBytesUncompressed) return false
        val magic = spec.magicPrefix ?: return true
        return try {
            FileInputStream(file).use { fis ->
                val head = ByteArray(magic.size)
                val read = fis.read(head)
                read == magic.size && head.contentEquals(magic)
            }
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val TAG = "ModelManager"
    }
}
