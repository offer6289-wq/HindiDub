package com.hindidub.app.cache

import android.content.Context
import android.util.Log
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.TranscriptWord
import com.hindidub.app.settings.AsrEngineId
import com.hindidub.app.settings.TranslationModeId
import java.io.File
import java.security.MessageDigest

data class CacheStats(
    val entryCount: Int,
    val totalBytes: Long
)

data class CachedTranscriptEntry(
    val key: String,
    val durationMs: Long,
    val title: String,
    val segments: List<TranscriptSegment>,
    val createdAtMs: Long
)

/**
 * Pure Kotlin cache key builder so mode isolation is unit-testable on the JVM.
 */
object TranscriptCacheKeys {
    const val CACHE_VERSION = "v4_online_style"

    fun forYouTube(
        normalizedWatchUrl: String,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR,
        translationMode: TranslationModeId = TranslationModeId.MLKIT_HINDI,
        styleVariant: String = ""
    ): String = sha256("yt|$CACHE_VERSION|$normalizedWatchUrl|${sourceLanguage.code}|${asrEngine.id}|${translationMode.id}|$styleVariant")

    fun forLocalFile(
        displayName: String,
        sizeBytes: Long?,
        durationMs: Long,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR,
        translationMode: TranslationModeId = TranslationModeId.MLKIT_HINDI,
        styleVariant: String = ""
    ): String = sha256("file|$CACHE_VERSION|$displayName|${sizeBytes ?: -1L}|$durationMs|${sourceLanguage.code}|${asrEngine.id}|${translationMode.id}|$styleVariant")

    fun asrOnlyForYouTube(
        normalizedWatchUrl: String,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR
    ): String = sha256("asr_yt|$normalizedWatchUrl|${sourceLanguage.code}|${asrEngine.id}")

    fun asrOnlyForLocalFile(
        displayName: String,
        sizeBytes: Long?,
        durationMs: Long,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR
    ): String = sha256("asr_file|$displayName|${sizeBytes ?: -1L}|$durationMs|${sourceLanguage.code}|${asrEngine.id}")

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}

/**
 * Pure Kotlin JSON codec for [CachedTranscriptEntry] so it can be unit-tested on JVM without org.json.
 */
object TranscriptCacheCodec {
    fun encode(entry: CachedTranscriptEntry): String {
        val sb = StringBuilder(2048)
        sb.append("{\n")
        sb.append("\"key\":").append(esc(entry.key)).append(",\n")
        sb.append("\"durationMs\":").append(entry.durationMs).append(",\n")
        sb.append("\"title\":").append(esc(entry.title)).append(",\n")
        sb.append("\"createdAtMs\":").append(entry.createdAtMs).append(",\n")
        sb.append("\"segments\":[\n")
        entry.segments.forEachIndexed { i, seg ->
            if (i > 0) sb.append(",\n")
            sb.append("{\"index\":").append(seg.index)
                .append(",\"startMs\":").append(seg.startMs)
                .append(",\"endMs\":").append(seg.endMs)
                .append(",\"text\":").append(esc(seg.text))
                .append(",\"translatedText\":").append(seg.translatedText?.let(::esc) ?: "null")
                .append(",\"words\":[")
            seg.words.forEachIndexed { wi, w ->
                if (wi > 0) sb.append(',')
                sb.append("{\"t\":").append(esc(w.text))
                    .append(",\"s\":").append(w.startMs)
                    .append(",\"e\":").append(w.endMs)
                    .append(",\"j\":").append(if (w.joinWithoutSpace) "true" else "false")
                    .append('}')
            }
            sb.append("]}")
        }
        sb.append("\n]}")
        return sb.toString()
    }

    fun decode(json: String): CachedTranscriptEntry? {
        val reader = SimpleJsonReader(json)
        if (!reader.consume('{')) return null
        var key = ""
        var durationMs = 0L
        var title = ""
        var createdAtMs = 0L
        val segments = ArrayList<TranscriptSegment>()

        while (!reader.peek('}')) {
            if (reader.isEof()) return null
            val field = reader.readString() ?: return null
            reader.consume(':')
            when (field) {
                "key" -> key = reader.readString() ?: ""
                "durationMs" -> durationMs = reader.readLong()
                "title" -> title = reader.readString() ?: ""
                "createdAtMs" -> createdAtMs = reader.readLong()
                "segments" -> {
                    if (reader.consume('[')) {
                        while (!reader.peek(']')) {
                            if (reader.isEof()) return null
                            readSegment(reader)?.let { segments.add(it) }
                            reader.consume(',')
                        }
                        reader.consume(']')
                    }
                }
                else -> reader.skipValue()
            }
            reader.consume(',')
        }
        if (key.isEmpty() || segments.isEmpty()) return null
        return CachedTranscriptEntry(key, durationMs, title, segments, createdAtMs)
    }

    private fun readSegment(r: SimpleJsonReader): TranscriptSegment? {
        if (!r.consume('{')) return null
        var index = 0
        var startMs = 0L
        var endMs = 0L
        var text = ""
        var translated: String? = null
        val words = ArrayList<TranscriptWord>()

        while (!r.peek('}')) {
            if (r.isEof()) return null
            val field = r.readString() ?: return null
            r.consume(':')
            when (field) {
                "index" -> index = r.readLong().toInt()
                "startMs" -> startMs = r.readLong()
                "endMs" -> endMs = r.readLong()
                "text" -> text = r.readString() ?: ""
                "translatedText" -> translated = r.readNullableString()
                "words" -> {
                    if (r.consume('[')) {
                        while (!r.peek(']')) {
                            if (r.isEof()) return null
                            readWord(r)?.let { words.add(it) }
                            r.consume(',')
                        }
                        r.consume(']')
                    }
                }
                else -> r.skipValue()
            }
            r.consume(',')
        }
        r.consume('}')
        return TranscriptSegment(index, startMs, endMs, text, words, translated)
    }

    private fun readWord(r: SimpleJsonReader): TranscriptWord? {
        if (!r.consume('{')) return null
        var t = ""
        var s = 0L
        var e = 0L
        var j = false
        while (!r.peek('}')) {
            if (r.isEof()) return null
            val field = r.readString() ?: return null
            r.consume(':')
            when (field) {
                "t" -> t = r.readString() ?: ""
                "s" -> s = r.readLong()
                "e" -> e = r.readLong()
                "j" -> j = r.readBoolean()
                else -> r.skipValue()
            }
            r.consume(',')
        }
        r.consume('}')
        return TranscriptWord(t, s, e, j)
    }

    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    private class SimpleJsonReader(private val s: String) {
        private var i = 0
        fun isEof(): Boolean { skipWs(); return i >= s.length }
        fun peek(c: Char): Boolean { skipWs(); return i < s.length && s[i] == c }
        fun consume(c: Char): Boolean {
            skipWs()
            if (i < s.length && s[i] == c) {
                i++
                return true
            }
            return false
        }
        private fun skipWs() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }
        fun readString(): String? {
            skipWs()
            if (i >= s.length || s[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                if (c == '\\' && i < s.length) {
                    when (val esc = s[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (i + 4 <= s.length) {
                            s.substring(i, i + 4).toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            i += 4
                        }
                        else -> sb.append(esc)
                    }
                } else if (c == '"') {
                    return sb.toString()
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }
        fun readNullableString(): String? {
            skipWs()
            if (s.startsWith("null", i)) { i += 4; return null }
            return readString()
        }
        fun readLong(): Long {
            skipWs()
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '-')) i++
            return s.substring(start, i).toLongOrNull() ?: 0L
        }
        fun readBoolean(): Boolean {
            skipWs()
            return when {
                s.startsWith("true", i) -> { i += 4; true }
                s.startsWith("false", i) -> { i += 5; false }
                else -> false
            }
        }
        fun skipValue() {
            skipWs()
            if (i >= s.length) return
            when (s[i]) {
                '"' -> readString()
                '{' -> {
                    var d = 0
                    while (i < s.length) {
                        if (s[i] == '"') { readString(); continue }
                        if (s[i] == '{') d++
                        if (s[i] == '}') { d--; i++; if (d == 0) return; continue }
                        i++
                    }
                }
                '[' -> {
                    var d = 0
                    while (i < s.length) {
                        if (s[i] == '"') { readString(); continue }
                        if (s[i] == '[') d++
                        if (s[i] == ']') { d--; i++; if (d == 0) return; continue }
                        i++
                    }
                }
                else -> while (i < s.length && s[i] != ',' && s[i] != '}' && s[i] != ']') i++
            }
        }
    }
}

/**
 * Disk cache for transcribed (ASR-only) and translated (ASR + Translation mode) segments.
 * - Switching only TTS model hits the full cache (skips ASR + translation).
 * - Switching only translation mode hits the ASR-only cache (skips ASR, re-runs translation only).
 * - Switching ASR engine re-runs both ASR and translation cleanly.
 */
class TranscriptCache(private val context: Context) {

    private val cacheDir: File
        get() = File(context.applicationContext.filesDir, "transcript_cache").apply { mkdirs() }

    init {
        migrateAndClearOldCacheIfNeeded()
    }

    private fun migrateAndClearOldCacheIfNeeded() {
        try {
            val marker = File(cacheDir, ".cache_version")
            val stored = if (marker.isFile) marker.readText(Charsets.UTF_8).trim() else ""
            if (stored != TranscriptCacheKeys.CACHE_VERSION) {
                val removed = cacheDir.listFiles()?.count {
                    it.isFile && it.name != ".cache_version" && it.delete()
                } ?: 0
                marker.writeText(TranscriptCacheKeys.CACHE_VERSION, Charsets.UTF_8)
                Log.i(TAG, "Cleared $removed old cache file(s) during migration to ${TranscriptCacheKeys.CACHE_VERSION}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed cache version check: ${e.message}")
        }
    }

    fun keyForYouTube(
        normalizedWatchUrl: String,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR,
        translationMode: TranslationModeId = TranslationModeId.MLKIT_HINDI,
        styleVariant: String = ""
    ): String = TranscriptCacheKeys.forYouTube(normalizedWatchUrl, sourceLanguage, asrEngine, translationMode, styleVariant)

    fun keyForLocalFile(
        displayName: String,
        sizeBytes: Long?,
        durationMs: Long,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR,
        translationMode: TranslationModeId = TranslationModeId.MLKIT_HINDI,
        styleVariant: String = ""
    ): String = TranscriptCacheKeys.forLocalFile(displayName, sizeBytes, durationMs, sourceLanguage, asrEngine, translationMode, styleVariant)

    fun asrKeyForYouTube(
        normalizedWatchUrl: String,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR
    ): String = TranscriptCacheKeys.asrOnlyForYouTube(normalizedWatchUrl, sourceLanguage, asrEngine)

    fun asrKeyForLocalFile(
        displayName: String,
        sizeBytes: Long?,
        durationMs: Long,
        sourceLanguage: SourceLanguage,
        asrEngine: AsrEngineId = AsrEngineId.TINYASR
    ): String = TranscriptCacheKeys.asrOnlyForLocalFile(displayName, sizeBytes, durationMs, sourceLanguage, asrEngine)

    fun get(key: String): CachedTranscriptEntry? {
        val file = File(cacheDir, "$key.json")
        if (!file.isFile) return null
        return try {
            TranscriptCacheCodec.decode(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            Log.w(TAG, "Corrupt cache entry $key: ${e.message}")
            file.delete()
            null
        }
    }

    fun put(entry: CachedTranscriptEntry) {
        try {
            val file = File(cacheDir, "${entry.key}.json")
            val tmp = File(cacheDir, "${entry.key}.json.part")
            tmp.writeText(TranscriptCacheCodec.encode(entry), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed writing cache entry: ${e.message}")
        }
    }

    fun stats(): CacheStats {
        val files = cacheDir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
        return CacheStats(entryCount = files.size, totalBytes = files.sumOf { it.length() })
    }

    fun clearAll() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        private const val TAG = "TranscriptCache"
    }
}
