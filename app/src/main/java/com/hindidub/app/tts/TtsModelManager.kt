package com.hindidub.app.tts

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.hindidub.app.settings.TtsModelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface TtsModelStatus {
    data object NotDownloaded : TtsModelStatus
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : TtsModelStatus {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val label: String) : TtsModelStatus
    data class Extracting(val label: String) : TtsModelStatus
    data class Downloaded(val diskBytes: Long) : TtsModelStatus
    data class Error(val message: String) : TtsModelStatus
}

/**
 * Manages downloading, SHA-256 integrity verification, safe `.tar.bz2` extraction,
 * archive cleanup, and deletion of all three neural Hindi TTS models (Piper, Kokoro, Supertonic).
 */
class TtsModelManager(private val context: Context) {

    private val rootDir: File
        get() = File(context.filesDir, "tts_models").apply { mkdirs() }

    private val _statuses = MutableStateFlow(buildInitialStatuses())
    val statuses: StateFlow<Map<TtsModelId, TtsModelStatus>> = _statuses.asStateFlow()

    fun modelDir(id: TtsModelId): File = File(rootDir, TtsModelCatalog.specFor(id).extractedDirName)

    fun isDownloaded(id: TtsModelId): Boolean {
        val spec = TtsModelCatalog.specFor(id)
        val dir = File(rootDir, spec.extractedDirName)
        if (!dir.isDirectory) return false
        return spec.requiredFiles.all { rel ->
            val f = File(dir, rel)
            f.isFile && f.length() > 0L
        }
    }

    fun refreshStatuses() {
        _statuses.update { current ->
            TtsModelId.entries.associateWith { id ->
                val cur = current[id]
                if (cur is TtsModelStatus.Downloading || cur is TtsModelStatus.Verifying || cur is TtsModelStatus.Extracting) {
                    cur
                } else {
                    computeDiskStatus(id)
                }
            }
        }
    }

    fun deleteModel(id: TtsModelId) {
        val spec = TtsModelCatalog.specFor(id)
        File(rootDir, spec.extractedDirName).deleteRecursively()
        File(rootDir, "${spec.archiveFileName}.part").delete()
        File(rootDir, "${spec.extractedDirName}.extracting").deleteRecursively()
        setStatus(id, TtsModelStatus.NotDownloaded)
    }

    suspend fun ensureModelDownloaded(
        id: TtsModelId,
        onProgress: ((progress: Float, detail: String) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        val spec = TtsModelCatalog.specFor(id)
        val finalDir = File(rootDir, spec.extractedDirName)

        if (isDownloaded(id)) {
            setStatus(id, computeDiskStatus(id))
            onProgress?.invoke(1f, "${id.shortName} model ready")
            return@withContext finalDir
        }

        val requiredFree = spec.expectedArchiveBytes * 2L + 64L * 1024L * 1024L
        checkFreeSpace(requiredFree, id.displayName)

        val archiveTemp = File(rootDir, "${spec.archiveFileName}.part")
        val extractTemp = File(rootDir, "${spec.extractedDirName}.extracting")

        try {
            // 1) Download archive
            archiveTemp.delete()
            extractTemp.deleteRecursively()
            extractTemp.mkdirs()

            setStatus(id, TtsModelStatus.Downloading(0L, spec.expectedArchiveBytes))
            onProgress?.invoke(0f, "Downloading ${id.shortName} (${id.approxSizeLabel})...")

            downloadFile(spec.archiveUrl, archiveTemp) { downloaded, total ->
                val effectiveTotal = if (total > 0L) total else spec.expectedArchiveBytes
                setStatus(id, TtsModelStatus.Downloading(downloaded, effectiveTotal))
                val frac = (downloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
                onProgress?.invoke(frac * 0.75f, "Downloading ${id.shortName} • ${(frac * 100).toInt()}%")
            }

            currentCoroutineContext().ensureActive()

            // 2) Verify exact size + SHA-256 checksum
            setStatus(id, TtsModelStatus.Verifying("Checking integrity..."))
            onProgress?.invoke(0.78f, "Verifying ${id.shortName} checksum...")

            val actualSize = archiveTemp.length()
            if (actualSize != spec.expectedArchiveBytes) {
                throw IOException(
                    "Download incomplete (${actualSize / (1024 * 1024)} MB of ${spec.expectedArchiveBytes / (1024 * 1024)} MB). Please retry."
                )
            }
            val actualSha = computeSha256(archiveTemp)
            if (!actualSha.equals(spec.expectedSha256, ignoreCase = true)) {
                throw IOException("Downloaded ${id.shortName} archive failed checksum verification. Please retry.")
            }

            currentCoroutineContext().ensureActive()

            // 3) Stream-extract .tar.bz2 safely with zip-slip protection
            setStatus(id, TtsModelStatus.Extracting("Unpacking model files..."))
            onProgress?.invoke(0.84f, "Unpacking ${id.shortName}...")
            extractTarBz2(archiveTemp, extractTemp, spec.extractedDirName)

            val candidateDir = File(extractTemp, spec.extractedDirName)
            val sourceDir = if (candidateDir.isDirectory) candidateDir else extractTemp

            val allPresent = spec.requiredFiles.all { rel ->
                val f = File(sourceDir, rel)
                f.isFile && f.length() > 0L
            }
            if (!allPresent) {
                throw IOException("Extracted ${id.shortName} archive is missing required model files.")
            }

            // 4) Atomic swap into final directory and delete archive immediately to save storage
            finalDir.deleteRecursively()
            if (!sourceDir.renameTo(finalDir)) {
                sourceDir.copyRecursively(finalDir, overwrite = true)
            }

            archiveTemp.delete()
            extractTemp.deleteRecursively()

            val doneStatus = computeDiskStatus(id)
            setStatus(id, doneStatus)
            onProgress?.invoke(1f, "${id.shortName} model ready")
            Log.i(TAG, "Installed TTS model ${id.id} cleanly at ${finalDir.absolutePath}")
            finalDir
        } catch (e: CancellationException) {
            archiveTemp.delete()
            extractTemp.deleteRecursively()
            setStatus(id, computeDiskStatus(id))
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed downloading/extracting ${id.id}", e)
            archiveTemp.delete()
            extractTemp.deleteRecursively()
            val msg = e.message ?: "Download failed for ${id.shortName}. Check internet connection and retry."
            setStatus(id, TtsModelStatus.Error(msg))
            throw IOException(msg, e)
        }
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
            while (redirects < 6) {
                currentCoroutineContext().ensureActive()
                val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 45_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "HindiDub-Android/1.1")
                }
                conn = connection
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("Redirect missing Location header")
                    connection.disconnect()
                    currentUrl = location
                    redirects++
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("Download server returned HTTP $code")
                }

                val total = connection.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                var lastReportMs = 0L
                val buf = ByteArray(64 * 1024)

                BufferedInputStream(connection.inputStream, 64 * 1024).use { input ->
                    FileOutputStream(dest).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 150L) {
                                lastReportMs = now
                                onBytes(downloaded, total)
                            }
                        }
                        out.flush()
                    }
                }
                onBytes(downloaded, if (total > 0L) total else downloaded)
                return
            }
            throw IOException("Too many redirects while downloading model")
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(128 * 1024)
        BufferedInputStream(FileInputStream(file), 128 * 1024).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun extractTarBz2(archive: File, destDir: File, expectedRoot: String) {
        val destCanonical = destDir.canonicalFile
        val buf = ByteArray(64 * 1024)

        BufferedInputStream(FileInputStream(archive), 64 * 1024).use { fis ->
            BZip2CompressorInputStream(fis, true).use { bzis ->
                TarArchiveInputStream(bzis).use { tar ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val entry = tar.nextEntry ?: break
                        val name = entry.name.replace('\\', '/')
                        if (name.contains("..")) continue

                        // Skip unused bundled espeak-ng-data (piper-phonemize AAR already bundles it)
                        // and unused Kokoro Chinese Jieba dict to save phone storage & extraction time.
                        val rel = name.removePrefix("./").removePrefix("$expectedRoot/")
                        if (rel.startsWith("espeak-ng-data/") || rel == "espeak-ng-data" ||
                            rel.startsWith("dict/") || rel == "dict"
                        ) {
                            continue
                        }

                        val outFile = File(destDir, name.removePrefix("./"))
                        val outCanonical = outFile.canonicalFile
                        if (!outCanonical.path.startsWith(destCanonical.path + File.separator) &&
                            outCanonical != destCanonical
                        ) {
                            throw IOException("Blocked unsafe path in archive: $name")
                        }

                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { out ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = tar.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                }
                                out.flush()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildInitialStatuses(): Map<TtsModelId, TtsModelStatus> =
        TtsModelId.entries.associateWith { computeDiskStatus(it) }

    private fun computeDiskStatus(id: TtsModelId): TtsModelStatus {
        return if (isDownloaded(id)) {
            val bytes = folderSizeBytes(modelDir(id))
            TtsModelStatus.Downloaded(bytes)
        } else {
            TtsModelStatus.NotDownloaded
        }
    }

    private fun setStatus(id: TtsModelId, status: TtsModelStatus) {
        _statuses.update { current -> current + (id to status) }
    }

    private fun folderSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { f -> if (f.isFile) total += f.length() }
        return total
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
        } catch (_: Exception) {}
    }

    companion object {
        private const val TAG = "TtsModelManager"
    }
}
