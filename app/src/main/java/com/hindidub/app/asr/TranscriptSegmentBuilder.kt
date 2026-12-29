package com.hindidub.app.asr

import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.TranscriptWord
import kotlin.math.roundToLong

/**
 * Pure Kotlin parser for TinyASR `tinyasr_file_next` JSON output and sentence segmenter.
 * Avoids android.jar `org.json` dependency so it runs identically in fast JVM unit tests.
 */
object TranscriptSegmentBuilder {

    /**
     * Parses a JSON array emitted by `tinyasr_file_next`:
     * `[{"text":"Hello,","start":0.52,"end":0.90,"join":true}, ...]`
     */
    fun parseWordsJson(json: String): List<TranscriptWord> {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()

        val result = ArrayList<TranscriptWord>()
        var i = 0
        val n = trimmed.length

        while (i < n && trimmed[i] != '[') i++
        if (i >= n) return emptyList()
        i++ // skip '['

        while (i < n) {
            i = skipWhitespace(trimmed, i)
            if (i >= n || trimmed[i] == ']') break
            if (trimmed[i] == ',') {
                i++
                continue
            }
            if (trimmed[i] != '{') {
                i++
                continue
            }
            i++ // skip '{'

            var text = ""
            var startSec = 0.0
            var endSec = 0.0
            var join = false
            var hasText = false

            while (i < n) {
                i = skipWhitespace(trimmed, i)
                if (i >= n) break
                if (trimmed[i] == '}') {
                    i++
                    break
                }
                if (trimmed[i] == ',') {
                    i++
                    continue
                }
                if (trimmed[i] != '"') {
                    i++
                    continue
                }

                val (key, afterKey) = readJsonString(trimmed, i)
                i = skipWhitespace(trimmed, afterKey)
                if (i < n && trimmed[i] == ':') i++
                i = skipWhitespace(trimmed, i)

                when (key) {
                    "text" -> {
                        if (i < n && trimmed[i] == '"') {
                            val (value, next) = readJsonString(trimmed, i)
                            text = value
                            hasText = true
                            i = next
                        } else {
                            i = skipJsonValue(trimmed, i)
                        }
                    }
                    "start" -> {
                        val (value, next) = readJsonNumber(trimmed, i)
                        startSec = value
                        i = next
                    }
                    "end" -> {
                        val (value, next) = readJsonNumber(trimmed, i)
                        endSec = value
                        i = next
                    }
                    "join" -> {
                        val (value, next) = readJsonBoolean(trimmed, i)
                        join = value
                        i = next
                    }
                    else -> {
                        i = skipJsonValue(trimmed, i)
                    }
                }
            }

            if (hasText && text.isNotBlank()) {
                val startMs = (startSec * 1000.0).roundToLong().coerceAtLeast(0L)
                val endMs = (endSec * 1000.0).roundToLong().coerceAtLeast(startMs)
                result.add(TranscriptWord(text = text, startMs = startMs, endMs = endMs, joinWithoutSpace = join))
            }
        }

        return result
    }

    /**
     * Converts a single TinyASR piece (list of words) into one or more sentence segments.
     * Splits at sentence-ending punctuation or large internal pauses while keeping timestamps
     * strictly monotonic and clamped inside `[0, totalDurationMs]`.
     */
    fun buildSegmentsFromPiece(
        words: List<TranscriptWord>,
        startingIndex: Int,
        totalDurationMs: Long = Long.MAX_VALUE,
        pauseSplitThresholdMs: Long = 900L,
        maxSegmentDurationMs: Long = 18_000L
    ): List<TranscriptSegment> {
        val cleaned = words.filter { it.text.isNotBlank() }
        if (cleaned.isEmpty()) return emptyList()

        val groups = ArrayList<MutableList<TranscriptWord>>()
        var current = ArrayList<TranscriptWord>()

        for (word in cleaned) {
            if (current.isNotEmpty()) {
                val prev = current.last()
                val gapMs = word.startMs - prev.endMs
                val projectedDurationMs = word.endMs - current.first().startMs
                val prevEndsSentence = endsSentence(prev.text)
                val shouldSplit =
                    (prevEndsSentence && (gapMs >= 250L || current.size >= 4)) ||
                        gapMs >= pauseSplitThresholdMs ||
                        (projectedDurationMs > maxSegmentDurationMs && endsClause(prev.text))

                if (shouldSplit) {
                    groups.add(current)
                    current = ArrayList()
                }
            }
            current.add(word)
        }
        if (current.isNotEmpty()) {
            groups.add(current)
        }

        var idx = startingIndex
        return groups.mapNotNull { group ->
            val joined = joinWords(group).trim()
            if (joined.isEmpty()) return@mapNotNull null

            val rawStart = group.first().startMs.coerceAtLeast(0L)
            val rawEnd = group.last().endMs.coerceAtLeast(rawStart + 80L)
            val clampedStart = if (totalDurationMs < Long.MAX_VALUE) {
                rawStart.coerceIn(0L, totalDurationMs)
            } else rawStart
            val clampedEnd = if (totalDurationMs < Long.MAX_VALUE) {
                rawEnd.coerceIn(clampedStart, totalDurationMs)
            } else rawEnd

            TranscriptSegment(
                index = idx++,
                startMs = clampedStart,
                endMs = clampedEnd,
                text = joined,
                words = group.toList()
            )
        }
    }

    fun joinWords(words: List<TranscriptWord>): String {
        val sb = StringBuilder()
        for ((idx, word) in words.withIndex()) {
            val t = word.text
            if (t == "\n" || t == "\n\n") {
                if (sb.isNotEmpty()) sb.append(' ')
                continue
            }
            if (idx > 0 && !word.joinWithoutSpace && sb.isNotEmpty() && sb.last() != ' ') {
                sb.append(' ')
            }
            sb.append(t)
        }
        return sb.toString()
    }

    private fun endsSentence(text: String): Boolean {
        val trimmed = text.trimEnd('"', '\'', ')', ']', '”', '’')
        return trimmed.endsWith(".") ||
            trimmed.endsWith("?") ||
            trimmed.endsWith("!") ||
            trimmed.endsWith("।") ||
            trimmed.endsWith("。") ||
            trimmed.endsWith("？") ||
            trimmed.endsWith("！")
    }

    private fun endsClause(text: String): Boolean {
        val trimmed = text.trimEnd('"', '\'', ')', ']')
        return endsSentence(trimmed) || trimmed.endsWith(",") || trimmed.endsWith(";") || trimmed.endsWith(":")
    }

    private fun skipWhitespace(s: String, start: Int): Int {
        var i = start
        while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) {
            i++
        }
        return i
    }

    private fun readJsonString(s: String, start: Int): Pair<String, Int> {
        var i = start + 1 // skip opening '"'
        val sb = StringBuilder()
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val esc = s[i + 1]) {
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < s.length) {
                            val hex = s.substring(i + 2, i + 6)
                            val codePoint = hex.toIntOrNull(16)
                            if (codePoint != null) {
                                sb.append(codePoint.toChar())
                                i += 6
                            } else {
                                i += 2
                            }
                        } else {
                            i += 2
                        }
                    }
                    else -> { sb.append(esc); i += 2 }
                }
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString() to i
    }

    private fun readJsonNumber(s: String, start: Int): Pair<Double, Int> {
        var i = start
        while (i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) {
            i++
        }
        val num = s.substring(start, i).toDoubleOrNull() ?: 0.0
        return num to i
    }

    private fun readJsonBoolean(s: String, start: Int): Pair<Boolean, Int> {
        return when {
            s.startsWith("true", start) -> true to (start + 4)
            s.startsWith("false", start) -> false to (start + 5)
            else -> false to skipJsonValue(s, start)
        }
    }

    private fun skipJsonValue(s: String, start: Int): Int {
        var i = skipWhitespace(s, start)
        if (i >= s.length) return i
        return when (s[i]) {
            '"' -> readJsonString(s, i).second
            '{' -> {
                var depth = 0
                while (i < s.length) {
                    if (s[i] == '"') {
                        i = readJsonString(s, i).second
                        continue
                    }
                    if (s[i] == '{') depth++
                    if (s[i] == '}') {
                        depth--
                        if (depth == 0) return i + 1
                    }
                    i++
                }
                i
            }
            '[' -> {
                var depth = 0
                while (i < s.length) {
                    if (s[i] == '"') {
                        i = readJsonString(s, i).second
                        continue
                    }
                    if (s[i] == '[') depth++
                    if (s[i] == ']') {
                        depth--
                        if (depth == 0) return i + 1
                    }
                    i++
                }
                i
            }
            else -> {
                while (i < s.length && s[i] != ',' && s[i] != '}' && s[i] != ']') i++
                i
            }
        }
    }
}

object TimecodeFormatter {
    fun formatMs(ms: Long, includeCentiseconds: Boolean = true): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSeconds = safe / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val centis = (safe % 1000L) / 10L

        return when {
            hours > 0 && includeCentiseconds ->
                "%d:%02d:%02d.%02d".format(hours, minutes, seconds, centis)
            hours > 0 ->
                "%d:%02d:%02d".format(hours, minutes, seconds)
            includeCentiseconds ->
                "%02d:%02d.%02d".format(minutes, seconds, centis)
            else ->
                "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
            bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
            else -> "$bytes B"
        }
    }
}
