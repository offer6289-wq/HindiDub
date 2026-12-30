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

data class MtBundleFile(
    val relativePath: String,
    val localName: String,
    val expectedBytes: Long,
    val expectedSha256: String? = null
)

/**
 * Verified non-gated ONNX quantized translation model bundles from Hugging Face.
 * Official ai4bharat IndicTrans2 repos are gated; hari31416's public ONNX int8
 * conversions contain the exact same MIT-licensed weights.
 */
enum class MtModelBundleId(
    val id: String,
    val displayName: String,
    val repoId: String,
    val archId: Int, // 0 = IndicTrans2 split, 1 = NLLB-200 merged, 2 = MADLAD-400 merged
    val sizeLabel: String,
    val totalExpectedBytes: Long,
    val minFreeRamMb: Long,
    val licenseSummary: String,
    val isHeavyWarning: Boolean = false,
    val files: List<MtBundleFile>
) {
    INDICTRANS2_1B(
        id = "indictrans2_1b",
        displayName = "IndicTrans2 1B (ONNX int8)",
        repoId = "hari31416/indictrans2-en-indic-1B-ONNX-int8",
        archId = 0,
        sizeLabel = "1.08 GB",
        totalExpectedBytes = 1_135_715_683L,
        minFreeRamMb = 1_800L,
        licenseSummary = "MIT License • Public ONNX int8 mirror of ai4bharat/indictrans2-en-indic-1B (hari31416).",
        isHeavyWarning = true,
        files = listOf(
            MtBundleFile("encoder_model.onnx", "encoder_model.onnx", 1_614_354L, "5e97e1886f2b7655d30b99744547d069e8579c269a13a853a66a76a47a5e4dfd"),
            MtBundleFile("encoder_model.onnx.data", "encoder_model.onnx.data", 412_110_848L, "f3201367f54463be2a6d0fdb42fa66cbfd3e6f9b8896acdd02b5903a4fd7d018"),
            MtBundleFile("decoder_model.onnx", "decoder_model.onnx", 3_088_037L, "664c145298428f00642f7eeb9f5b4e54e5258ce77d2d87b6fcb72717fcfc7296"),
            MtBundleFile("decoder_with_past_model.onnx", "decoder_with_past_model.onnx", 2_790_218L, "c4e3988dc208cf41d6301ced72a08a5b3e4c28eb390a54b2057d9b0730ffd7d1"),
            MtBundleFile("decoder_shared.onnx.data", "decoder_shared.onnx.data", 708_060_144L, "1993e1fbd4a5338a0112c0813d14bf91e7c55ebf59c02f6ae1d7b1a3e05723d2"),
            MtBundleFile("model.SRC", "model.SRC", 759_425L, "3cedc5cbcc740369b76201942a0f096fec7287fee039b55bdb956f301235b914"),
            MtBundleFile("dict.SRC.json", "dict.SRC.json", 645_314L, null),
            MtBundleFile("model.TGT", "model.TGT", 3_256_903L, "ac9257c8e76b8b607705b959cc3d075656ea33032f7a974e467b8941df6e98d4"),
            MtBundleFile("dict.TGT.json", "dict.TGT.json", 3_390_440L, null)
        )
    ),
    INDICTRANS2_200M(
        id = "indictrans2_200m",
        displayName = "IndicTrans2 dist 200M (ONNX int8)",
        repoId = "hari31416/indictrans2-en-indic-dist-200M-ONNX-int8",
        archId = 0,
        sizeLabel = "276 MB",
        totalExpectedBytes = 289_611_894L,
        minFreeRamMb = 700L,
        licenseSummary = "MIT License • Public ONNX int8 mirror of ai4bharat/indictrans2-en-indic-dist-200M (hari31416).",
        files = listOf(
            MtBundleFile("encoder_model.onnx", "encoder_model.onnx", 831_399L, "87c3d6c6fbc48d9d7081927f3bd59915d5443a06cb63460e0d3705bae74de5a9"),
            MtBundleFile("encoder_model.onnx.data", "encoder_model.onnx.data", 73_791_488L, "71a4d119514411a3cb3f9d76d2d88d5c4eac7c8e907397d62d5b29e2468a0c16"),
            MtBundleFile("decoder_model.onnx", "decoder_model.onnx", 2_037_502L, "58c0fafb7ba0f343acba8643a386fab08143d49ef24472cefaecc87080f44e75"),
            MtBundleFile("decoder_with_past_model.onnx", "decoder_with_past_model.onnx", 1_850_479L, "a2e9a87ff7563f5fc87fe8102188be37fb66771cf30970e649ca67be7f895497"),
            MtBundleFile("decoder_shared.onnx.data", "decoder_shared.onnx.data", 203_048_944L, "902314746ac629ae2ff584709c03eecdb0b3f7be4fb70ce0ff1bfbe66f14e574"),
            MtBundleFile("model.SRC", "model.SRC", 759_425L, "3cedc5cbcc740369b76201942a0f096fec7287fee039b55bdb956f301235b914"),
            MtBundleFile("dict.SRC.json", "dict.SRC.json", 645_314L, null),
            MtBundleFile("model.TGT", "model.TGT", 3_256_903L, "ac9257c8e76b8b607705b959cc3d075656ea33032f7a974e467b8941df6e98d4"),
            MtBundleFile("dict.TGT.json", "dict.TGT.json", 3_390_440L, null)
        )
    ),
    NLLB_200_600M(
        id = "nllb_200_600m",
        displayName = "NLLB-200 dist 600M (ONNX int8)",
        repoId = "Xenova/nllb-200-distilled-600M",
        archId = 1,
        sizeLabel = "858 MB",
        totalExpectedBytes = 899_481_856L,
        minFreeRamMb = 1_500L,
        licenseSummary = "CC BY-NC 4.0 — NON-COMMERCIAL USE ONLY • facebook/nllb-200-distilled-600M (Xenova ONNX).",
        isHeavyWarning = false,
        files = listOf(
            MtBundleFile("onnx/encoder_model_quantized.onnx", "encoder_model_quantized.onnx", 419_120_483L, "5cde664eacba07a62f198857ec6c06e09572b1ebb77c8137f1fa99ac604a3a28"),
            MtBundleFile("onnx/decoder_model_merged_quantized.onnx", "decoder_model_merged_quantized.onnx", 475_505_771L, "dd66608c2a4194e78f95548fa0e64f24302303698c5b09fa8e1f9e16ec00676b"),
            MtBundleFile("sentencepiece.bpe.model", "sentencepiece.bpe.model", 4_852_054L, "14bb8dfb35c0ffdea7bc01e56cea38b9e3d5efcdcb9c251d6b40538e1aab555a"),
            MtBundleFile("special_tokens_map.json", "special_tokens_map.json", 3_548L, null)
        )
    ),
    MADLAD_400_3B(
        id = "madlad_400_3b",
        displayName = "MADLAD-400 3B (ONNX int8)",
        repoId = "Kutalia/madlad400-3b-mt-onnx",
        archId = 2,
        sizeLabel = "3.06 GB",
        totalExpectedBytes = 3_212_480_431L,
        minFreeRamMb = 4_200L,
        licenseSummary = "Apache License 2.0 • google/madlad400-3b-mt (Kutalia quantized ONNX). Very slow on phones (~3 GB).",
        isHeavyWarning = true,
        files = listOf(
            MtBundleFile("onnx/encoder_model_quantized.onnx", "encoder_model_quantized.onnx", 1_337_248_123L, "3ab4690aab2174ca29a9ce30cdb8152d9b639606cf2cf48e77112314e064e393"),
            MtBundleFile("onnx/decoder_model_merged_quantized.onnx", "decoder_model_merged_quantized.onnx", 1_870_804_464L, "6bd545f6b67ae96ff21d207c7b630b3df7a97a2379b433e060d2a5ea2a4a9a1d"),
            MtBundleFile("spiece.model", "spiece.model", 4_427_844L, "ef11ac9a22c7503492f56d48dce53be20e339b63605983e9f27d2cd0e0f3922c")
        )
    );

    fun downloadUrlFor(file: MtBundleFile): String =
        "https://huggingface.co/$repoId/resolve/main/${file.relativePath}"
}

/**
 * Resumable multi-file downloader + SHA-256 verifier for dedicated ONNX translation
 * model bundles stored under `filesDir/mt_models/<bundleId>/`.
 */
class MtModelManager(private val context: Context) {

    private val rootDir: File
        get() = File(context.applicationContext.filesDir, "mt_models").apply { mkdirs() }

    private val _statuses = MutableStateFlow(buildInitialStatuses())
    val statuses: StateFlow<Map<MtModelBundleId, OptionalModelStatus>> = _statuses.asStateFlow()

    fun bundleDir(id: MtModelBundleId): File = File(rootDir, id.id)

    fun isDownloaded(id: MtModelBundleId): Boolean {
        val dir = bundleDir(id)
        if (!dir.isDirectory) return false
        return id.files.all { spec ->
            val f = File(dir, spec.localName)
            f.isFile && f.length() == spec.expectedBytes
        }
    }

    fun totalDownloadedBytes(): Long =
        MtModelBundleId.entries.sumOf { id ->
            val dir = bundleDir(id)
            if (dir.isDirectory) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
        }

    fun availableStorageBytes(): Long = try {
        StatFs(rootDir.absolutePath).availableBytes
    } catch (_: Exception) {
        -1L
    }

    fun refreshStatuses() {
        _statuses.update { current ->
            MtModelBundleId.entries.associateWith { id ->
                val cur = current[id]
                if (cur is OptionalModelStatus.Downloading || cur is OptionalModelStatus.Verifying) {
                    cur
                } else {
                    computeDiskStatus(id)
                }
            }
        }
    }

    fun deleteBundle(id: MtModelBundleId) {
        bundleDir(id).deleteRecursively()
        setStatus(id, OptionalModelStatus.NotDownloaded)
    }

    fun markPaused(id: MtModelBundleId) {
        val partial = currentBytesOnDisk(id)
        if (partial > 0L && !isDownloaded(id)) {
            setStatus(id, OptionalModelStatus.Paused(partial, id.totalExpectedBytes))
        } else {
            setStatus(id, computeDiskStatus(id))
        }
    }

    suspend fun downloadBundle(
        id: MtModelBundleId,
        onProgress: ((progress: Float, detail: String) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        val dir = bundleDir(id).apply { mkdirs() }
        if (isDownloaded(id)) {
            setStatus(id, OptionalModelStatus.Downloaded(id.totalExpectedBytes))
            onProgress?.invoke(1f, "${id.displayName} ready")
            return@withContext dir
        }

        val alreadyBytes = currentBytesOnDisk(id).coerceAtMost(id.totalExpectedBytes)
        val remainingNeed = (id.totalExpectedBytes - alreadyBytes).coerceAtLeast(0L) + 180L * 1024L * 1024L
        checkFreeSpace(remainingNeed, id.displayName)

        try {
            var completedFilesBytes = 0L
            for ((idx, spec) in id.files.withIndex()) {
                currentCoroutineContext().ensureActive()
                val finalFile = File(dir, spec.localName)
                if (finalFile.isFile && finalFile.length() == spec.expectedBytes) {
                    completedFilesBytes += spec.expectedBytes
                    continue
                }
                val partFile = File(dir, "${spec.localName}.part")
                if (partFile.isFile && partFile.length() > spec.expectedBytes) {
                    partFile.delete()
                }
                val resumeFrom = if (partFile.isFile) partFile.length() else 0L
                val totalSoFar = completedFilesBytes + resumeFrom
                setStatus(id, OptionalModelStatus.Downloading(totalSoFar, id.totalExpectedBytes))

                if (resumeFrom < spec.expectedBytes) {
                    downloadResumable(
                        urlStr = id.downloadUrlFor(spec),
                        dest = partFile,
                        resumeOffset = resumeFrom,
                        expectedTotal = spec.expectedBytes
                    ) { fileDown, _ ->
                        val overallDown = (completedFilesBytes + fileDown).coerceAtMost(id.totalExpectedBytes)
                        setStatus(id, OptionalModelStatus.Downloading(overallDown, id.totalExpectedBytes))
                        val frac = (overallDown.toFloat() / id.totalExpectedBytes.toFloat()).coerceIn(0f, 1f)
                        onProgress?.invoke(
                            frac * 0.94f,
                            "Downloading ${id.displayName} (${idx + 1}/${id.files.size}) • ${(frac * 100f).toInt()}%"
                        )
                    }
                }

                currentCoroutineContext().ensureActive()
                if (partFile.length() != spec.expectedBytes) {
                    throw IOException(
                        "Incomplete file ${spec.localName} (${partFile.length() / (1024 * 1024)} / ${spec.expectedBytes / (1024 * 1024)} MB). Tap Resume/Retry."
                    )
                }

                if (spec.expectedSha256 != null) {
                    setStatus(id, OptionalModelStatus.Verifying("Verifying ${spec.localName}..."))
                    val sha = computeSha256(partFile)
                    if (!sha.equals(spec.expectedSha256, ignoreCase = true)) {
                        partFile.delete()
                        throw IOException("${spec.localName} failed SHA-256 check and was removed. Please retry.")
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                completedFilesBytes += spec.expectedBytes
            }

            setStatus(id, OptionalModelStatus.Downloaded(id.totalExpectedBytes))
            onProgress?.invoke(1f, "${id.displayName} ready")
            Log.i(TAG, "Verified & installed MT bundle ${id.id} (${id.totalExpectedBytes} bytes)")
            dir
        } catch (e: CancellationException) {
            markPaused(id)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed downloading MT bundle ${id.id}", e)
            val msg = e.message ?: "Download failed for ${id.displayName}. Check internet and retry."
            setStatus(id, OptionalModelStatus.Error(msg, currentBytesOnDisk(id)))
            throw IOException(msg, e)
        }
    }

    private fun currentBytesOnDisk(id: MtModelBundleId): Long {
        val dir = bundleDir(id)
        if (!dir.isDirectory) return 0L
        var total = 0L
        for (spec in id.files) {
            val f = File(dir, spec.localName)
            val p = File(dir, "${spec.localName}.part")
            if (f.isFile && f.length() == spec.expectedBytes) total += spec.expectedBytes
            else if (p.isFile) total += p.length().coerceAtMost(spec.expectedBytes)
        }
        return total
    }

    private fun buildInitialStatuses(): Map<MtModelBundleId, OptionalModelStatus> =
        MtModelBundleId.entries.associateWith { computeDiskStatus(it) }

    private fun computeDiskStatus(id: MtModelBundleId): OptionalModelStatus {
        if (isDownloaded(id)) return OptionalModelStatus.Downloaded(id.totalExpectedBytes)
        val partial = currentBytesOnDisk(id)
        if (partial > 0L) return OptionalModelStatus.Paused(partial, id.totalExpectedBytes)
        return OptionalModelStatus.NotDownloaded
    }

    private fun setStatus(id: MtModelBundleId, status: OptionalModelStatus) {
        _statuses.update { it + (id to status) }
    }

    private fun checkFreeSpace(minBytes: Long, label: String) {
        try {
            val avail = StatFs(rootDir.absolutePath).availableBytes
            if (avail < minBytes) {
                throw IOException(
                    "Not enough storage for $label (${avail / (1024L * 1024L)} MB free, need ~${minBytes / (1024L * 1024L)} MB)."
                )
            }
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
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
                    setRequestProperty("User-Agent", "HindiDub-Android/1.5")
                    if (resumeOffset > 0L) setRequestProperty("Range", "bytes=$resumeOffset-")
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

    companion object {
        private const val TAG = "MtModelManager"
    }
}
