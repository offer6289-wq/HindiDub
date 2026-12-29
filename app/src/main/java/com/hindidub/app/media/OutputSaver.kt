package com.hindidub.app.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedFileHandle(
    val uri: Uri,
    val finalFileName: String,
    val folderDisplay: String,
    val mimeType: String
)

/**
 * Pure Kotlin filename sanitizer & collision-safe naming helper (unit-tested on JVM).
 */
object OutputNaming {
    fun buildBaseName(sourceDisplayName: String, extension: String): String {
        val cleanBase = sourceDisplayName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(40)
            .ifEmpty { "video" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "HindiDub_${cleanBase}_${stamp}.$extension"
    }

    fun resolveCollision(desiredName: String, existingNames: Set<String>): String {
        if (desiredName !in existingNames) return desiredName
        val stem = desiredName.substringBeforeLast('.')
        val ext = desiredName.substringAfterLast('.', "")
        var n = 1
        while (n < 10_000) {
            val candidate = if (ext.isNotEmpty()) "${stem}_($n).$ext" else "${stem}_($n)"
            if (candidate !in existingNames) return candidate
            n++
        }
        return "${stem}_${System.currentTimeMillis()}.$ext"
    }
}

/**
 * Saves finished MP4/M4A/WAV files either into the user's chosen Storage Access Framework
 * folder (`ACTION_OPEN_DOCUMENT_TREE` persisted URI) OR into MediaStore defaults:
 * - Video: `Movies/HindiDub`
 * - Audio: `Music/HindiDub`
 *
 * Always avoids overwriting existing files.
 */
object OutputSaver {

    fun saveOutputFile(
        context: Context,
        srcFile: File,
        sourceDisplayName: String,
        extension: String,
        mimeType: String,
        isVideo: Boolean,
        customFolderUri: String?,
        customFolderLabel: String?
    ): SavedFileHandle {
        val desiredName = OutputNaming.buildBaseName(sourceDisplayName, extension)

        if (!customFolderUri.isNullOrBlank()) {
            try {
                return saveToSafTree(
                    context = context,
                    srcFile = srcFile,
                    desiredName = desiredName,
                    mimeType = mimeType,
                    treeUriStr = customFolderUri,
                    folderLabel = customFolderLabel ?: "Selected folder"
                )
            } catch (e: Exception) {
                throw IOException(
                    "Could not save into your chosen folder (${customFolderLabel ?: "selected folder"}). Re-select it in Settings or reset to default.",
                    e
                )
            }
        }

        return saveToMediaStoreDefault(
            context = context,
            srcFile = srcFile,
            desiredName = desiredName,
            mimeType = mimeType,
            isVideo = isVideo
        )
    }

    private fun saveToSafTree(
        context: Context,
        srcFile: File,
        desiredName: String,
        mimeType: String,
        treeUriStr: String,
        folderLabel: String
    ): SavedFileHandle {
        val treeUri = Uri.parse(treeUriStr)
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Selected folder is no longer accessible.")
        if (!treeDoc.canWrite()) {
            throw IOException("Write permission to selected folder was revoked.")
        }

        val existing = treeDoc.listFiles().mapNotNull { it.name }.toSet()
        val uniqueName = OutputNaming.resolveCollision(desiredName, existing)
        val targetDoc = treeDoc.createFile(mimeType, uniqueName)
            ?: throw IOException("Could not create file in selected folder.")

        try {
            context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                FileInputStream(srcFile).use { input ->
                    input.copyTo(out, 64 * 1024)
                }
                out.flush()
            } ?: throw IOException("Could not open output stream in selected folder.")
            return SavedFileHandle(
                uri = targetDoc.uri,
                finalFileName = uniqueName,
                folderDisplay = folderLabel,
                mimeType = mimeType
            )
        } catch (e: Exception) {
            runCatching { targetDoc.delete() }
            throw e
        }
    }

    private fun saveToMediaStoreDefault(
        context: Context,
        srcFile: File,
        desiredName: String,
        mimeType: String,
        isVideo: Boolean
    ): SavedFileHandle {
        val resolver = context.contentResolver
        val relFolder = if (isVideo) "${Environment.DIRECTORY_MOVIES}/HindiDub" else "${Environment.DIRECTORY_MUSIC}/HindiDub"
        val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, desiredName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relFolder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: throw IOException("Could not create gallery entry in $relFolder.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(srcFile).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                    out.flush()
                } ?: throw IOException("Could not open output stream for $relFolder.")
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null)
                return SavedFileHandle(
                    uri = uri,
                    finalFileName = desiredName,
                    folderDisplay = relFolder,
                    mimeType = mimeType
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), "HindiDub").apply { mkdirs() }
            val existing = dir.list()?.toSet().orEmpty()
            val uniqueName = OutputNaming.resolveCollision(desiredName, existing)
            val dest = File(dir, uniqueName)
            FileInputStream(srcFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, 64 * 1024)
                    out.flush()
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            return SavedFileHandle(
                uri = Uri.fromFile(dest),
                finalFileName = uniqueName,
                folderDisplay = relFolder,
                mimeType = mimeType
            )
        }
    }
}
