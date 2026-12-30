package com.hindidub.app.asr

import android.content.Context
import android.net.Uri
import android.util.Log
import com.hindidub.app.audio.AudioExtractor
import com.hindidub.app.model.OptionalEngineModelId
import com.hindidub.app.model.OptionalEngineModelManager
import com.hindidub.app.model.PipelineStage
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import com.hindidub.app.model.TranscriptWord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

interface WhisperProgressCallback {
    fun onProgress(percent: Int)
}

object WhisperNative {
    init {
        System.loadLibrary("whisper_jni")
    }

    external fun nativeLoadModel(modelPath: String): Long
    external fun nativeRequestCancel(handle: Long, cancel: Boolean)
    external fun nativeFreeModel(handle: Long)
    external fun nativeTranscribeChunkUtf8(
        handle: Long,
        audioSamples: FloatArray,
        nSamples: Int,
        nThreads: Int,
        language: String,
        progressCallback: WhisperProgressCallback?
    ): ByteArray?
}

data class WhisperRawSegment(
    val startMs: Long,
    val endMs: Long,
    val noSpeechProb: Float,
    val text: String,
    val tokens: List<TranscriptWord>
)

/**
 * Pure Kotlin parser, overlap deduplicator, and non-English guard for Whisper chunks
 * (fully unit-testable on the JVM).
 */
object WhisperSegmentStitcher {

    private val NON_SPEECH_MARKER_REGEX = Regex(
        """^\[(?:BLANK_AUDIO|MUSIC|APPLAUSE|LAUGHTER|SILENCE|INAUDIBLE|SOUND|NOISE|FOREIGN|SPEAKING.*?)\]$|^\((?:music|applause|laughter|silence|speaking in .*?|foreign.*?|inaudible|noise)\)$""",
        RegexOption.IGNORE_CASE
    )
    private val FOREIGN_TAG_REGEX = Regex(
        """[\[(](?:speaking in (?:a )?(?:foreign|hindi|spanish|french|german|japanese|korean|arabic|chinese|another)[^\]\)]*|foreign language|non-english|hindi|spanish|french|german|japanese|korean|arabic|chinese)[\])]""",
        RegexOption.IGNORE_CASE
    )

    fun parseDetectedLang(json: String): String? {
        val marker = "\"detectedLang\":\""
        val start = json.indexOf(marker)
        if (start < 0) return null
        val vStart = start + marker.length
        val end = json.indexOf('"', vStart)
        if (end <= vStart) return null
        return json.substring(vStart, end).trim().ifEmpty { null }
    }

    fun parseChunkJson(json: String, chunkOffsetMs: Long): List<WhisperRawSegment> {
        val out = ArrayList<WhisperRawSegment>()
        val segsStart = json.indexOf("\"segments\":[")
        if (segsStart < 0) return out
        var i = segsStart + "\"segments\":[".length

        while (i < json.length) {
            while (i < json.length && (json[i] == ' ' || json[i] == ',' || json[i] == '\n' || json[i] == '\r')) i++
            if (i >= json.length || json[i] == ']') break
            if (json[i] != '{') {
                i++
                continue
            }
            val objEnd = findMatchingBrace(json, i)
            if (objEnd < 0) break
            val obj = json.substring(i, objEnd + 1)
            parseSingleSegment(obj, chunkOffsetMs)?.let { out.add(it) }
            i = objEnd + 1
        }
        return out
    }

    /**
     * Stitches newly decoded overlapping chunk segments into [existing], avoiding duplicate
     * lines or words inside the overlap zone (typically 2s between 30s windows).
     */
    fun stitchSegments(
        existing: MutableList<TranscriptSegment>,
        incoming: List<WhisperRawSegment>,
        overlapCutoffMs: Long,
        totalDurationMs: Long
    ): List<TranscriptSegment> {
        val added = ArrayList<TranscriptSegment>()
        val lastExisting = existing.lastOrNull()
        val lastEndMs = lastExisting?.endMs ?: -1L
        val lastNorm = normalizeForDedup(lastExisting?.text.orEmpty())

        for (raw in incoming) {
            val clean = raw.text.trim().replace(Regex("""\s+"""), " ")
            if (clean.isEmpty() || NON_SPEECH_MARKER_REGEX.matches(clean)) continue
            if (raw.noSpeechProb > 0.88f && clean.split(' ').size <= 3) continue

            // Skip segments wholly inside the overlap zone that we already emitted from the previous chunk
            if (lastExisting != null && raw.startMs < overlapCutoffMs) {
                val curNorm = normalizeForDedup(clean)
                val overlapsTime = raw.startMs < lastEndMs - 150L
                val isDuplicateText = curNorm.isNotEmpty() &&
                    (curNorm == lastNorm ||
                        (lastNorm.length >= 10 && lastNorm.contains(curNorm)) ||
                        (curNorm.length >= 10 && curNorm.contains(lastNorm)))
                if (isDuplicateText || (overlapsTime && raw.endMs <= lastEndMs + 250L)) {
                    continue
                }
            }

            // Clamp start strictly after immediately preceding emitted segment to prevent timeline overlap
            val prevEndMs = existing.lastOrNull()?.endMs ?: -1L
            val safeStart = maxOf(
                raw.startMs.coerceIn(0L, totalDurationMs),
                if (prevEndMs >= 0L && raw.startMs < prevEndMs && raw.endMs > prevEndMs + 200L) prevEndMs + 20L else 0L
            )
            val safeEnd = raw.endMs.coerceIn(safeStart + 80L, maxOf(safeStart + 80L, totalDurationMs))

            val words = buildWordsFromRaw(raw, safeStart, safeEnd, clean)
            val seg = TranscriptSegment(
                index = existing.size + 1,
                startMs = safeStart,
                endMs = safeEnd,
                text = clean,
                words = words
            )
            existing.add(seg)
            added.add(seg)
        }
        return added
    }

    /**
     * Checks whether Whisper small.en (English-only) clearly received non-English audio
     * (foreign-language markers, heavy non-ASCII garbage, or pathological repetition).
     */
    fun looksClearlyNonEnglish(segments: List<WhisperRawSegment>): Boolean {
        if (segments.isEmpty()) return false
        var foreignMarkerCount = 0
        var nonLatinChars = 0
        var totalLetters = 0
        var highNoSpeechCount = 0
        val seenTexts = HashMap<String, Int>()

        for (seg in segments) {
            if (FOREIGN_TAG_REGEX.containsMatchIn(seg.text)) foreignMarkerCount++
            if (seg.noSpeechProb > 0.7f) highNoSpeechCount++
            val norm = normalizeForDedup(seg.text)
            if (norm.length >= 6) {
                seenTexts[norm] = (seenTexts[norm] ?: 0) + 1
            }
            for (ch in seg.text) {
                if (ch.isLetter()) {
                    totalLetters++
                    if (ch.code > 0x00FF && ch !in '“'..'”' && ch !in '‘'..'’') {
                        nonLatinChars++
                    }
                }
            }
        }

        if (foreignMarkerCount >= 2 || (segments.size <= 3 && foreignMarkerCount >= 1)) return true
        if (totalLetters >= 20 && nonLatinChars.toFloat() / totalLetters > 0.25f) return true
        val maxRepeat = seenTexts.values.maxOrNull() ?: 0
        if (segments.size >= 4 && maxRepeat >= 4 && highNoSpeechCount * 2 >= segments.size) return true
        return false
    }

    fun normalizeForDedup(text: String): String =
        text.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun buildWordsFromRaw(
        raw: WhisperRawSegment,
        safeStart: Long,
        safeEnd: Long,
        cleanText: String
    ): List<TranscriptWord> {
        if (raw.tokens.isNotEmpty()) {
            // Merge Whisper subword tokens (tokens without leading space attach to the previous word)
            val merged = ArrayList<TranscriptWord>()
            for (tok in raw.tokens) {
                val t = tok.text
                if (t.isBlank()) continue
                val startsNew = t.startsWith(" ") || merged.isEmpty()
                val piece = t.trim()
                if (piece.isEmpty()) continue
                val ws = tok.startMs.coerceIn(safeStart, safeEnd)
                val we = tok.endMs.coerceIn(ws, safeEnd)
                if (startsNew) {
                    merged.add(TranscriptWord(piece, ws, we))
                } else {
                    val prev = merged.removeAt(merged.lastIndex)
                    merged.add(prev.copy(text = prev.text + piece, endMs = maxOf(prev.endMs, we)))
                }
            }
            if (merged.isNotEmpty()) return merged
        }
        // Fallback: spread words evenly across the segment window
        val parts = cleanText.split(' ').filter { it.isNotBlank() }
        if (parts.isEmpty()) return emptyList()
        val step = (safeEnd - safeStart).coerceAtLeast(1L).toDouble() / parts.size
        return parts.mapIndexed { idx, word ->
            val ws = safeStart + (idx * step).toLong()
            val we = if (idx == parts.lastIndex) safeEnd else (safeStart + ((idx + 1) * step).toLong()).coerceAtLeast(ws)
            TranscriptWord(word, ws, we)
        }
    }

    private fun parseSingleSegment(obj: String, chunkOffsetMs: Long): WhisperRawSegment? {
        val t0 = extractLong(obj, "\"t0\":") ?: 0L
        val t1 = extractLong(obj, "\"t1\":") ?: t0
        val noSpeech = extractFloat(obj, "\"noSpeech\":") ?: 0f
        val text = extractString(obj, "\"text\":") ?: ""
        val tokens = ArrayList<TranscriptWord>()
        val tokStart = obj.indexOf("\"tokens\":[")
        if (tokStart >= 0) {
            var i = tokStart + "\"tokens\":[".length
            while (i < obj.length) {
                while (i < obj.length && (obj[i] == ' ' || obj[i] == ',')) i++
                if (i >= obj.length || obj[i] == ']') break
                if (obj[i] != '{') { i++; continue }
                val end = findMatchingBrace(obj, i)
                if (end < 0) break
                val tObj = obj.substring(i, end + 1)
                val tt = extractString(tObj, "\"t\":") ?: ""
                val wt0 = (extractLong(tObj, "\"t0\":") ?: t0) + chunkOffsetMs
                val wt1 = (extractLong(tObj, "\"t1\":") ?: t1) + chunkOffsetMs
                if (tt.isNotEmpty()) {
                    tokens.add(TranscriptWord(tt, wt0, maxOf(wt0, wt1)))
                }
                i = end + 1
            }
        }
        return WhisperRawSegment(
            startMs = (t0 + chunkOffsetMs).coerceAtLeast(0L),
            endMs = (t1 + chunkOffsetMs).coerceAtLeast(0L),
            noSpeechProb = noSpeech,
            text = text,
            tokens = tokens
        )
    }

    private fun findMatchingBrace(s: String, openIdx: Int): Int {
        var depth = 0
        var inStr = false
        var i = openIdx
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun extractLong(obj: String, key: String): Long? {
        val idx = obj.indexOf(key)
        if (idx < 0) return null
        var i = idx + key.length
        while (i < obj.length && obj[i] == ' ') i++
        val start = i
        while (i < obj.length && (obj[i].isDigit() || obj[i] == '-')) i++
        return obj.substring(start, i).toLongOrNull()
    }

    private fun extractFloat(obj: String, key: String): Float? {
        val idx = obj.indexOf(key)
        if (idx < 0) return null
        var i = idx + key.length
        while (i < obj.length && obj[i] == ' ') i++
        val start = i
        while (i < obj.length && (obj[i].isDigit() || obj[i] == '-' || obj[i] == '.' || obj[i] == 'e' || obj[i] == 'E' || obj[i] == '+')) i++
        return obj.substring(start, i).toFloatOrNull()
    }

    private fun extractString(obj: String, key: String): String? {
        val idx = obj.indexOf(key)
        if (idx < 0) return null
        var i = idx + key.length
        while (i < obj.length && obj[i] == ' ') i++
        if (i >= obj.length || obj[i] != '"') return null
        i++
        val sb = StringBuilder()
        while (i < obj.length) {
            val c = obj[i++]
            if (c == '\\' && i < obj.length) {
                when (val esc = obj[i++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> if (i + 4 <= obj.length) {
                        obj.substring(i, i + 4).toIntOrNull(16)?.let { sb.append(it.toChar()) }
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
}

/**
 * Chunked, bounded-RAM Whisper small.en transcriber using whisper.cpp (v1.9.6).
 * Processes 30-second sliding windows with 2-second overlap so 1–3 hour videos run
 * smoothly in constant memory (~2 MB audio buffer). Always frees native weights after finishing.
 */
class WhisperTranscriber(
    private val context: Context,
    private val optionalModelManager: OptionalEngineModelManager
) {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Whisper-Worker").apply { priority = Thread.MAX_PRIORITY - 1 }
    }.asCoroutineDispatcher()

    @Volatile
    private var loadedHandle: Long = 0L

    @Volatile
    private var loadedModelId: OptionalEngineModelId? = null

    private val numThreads: Int by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        when {
            cores >= 8 -> 4
            cores >= 6 -> 3
            cores >= 4 -> 2
            else -> 1
        }
    }

    suspend fun transcribeVideo(
        uri: Uri,
        asrEngine: com.hindidub.app.settings.AsrEngineId,
        sourceLanguage: SourceLanguage,
        durationMs: Long,
        onStage: (stage: PipelineStage, progress: Float, detail: String) -> Unit,
        onSegment: (TranscriptSegment) -> Unit,
        onDetectedLanguage: ((String) -> Unit)? = null
    ): List<TranscriptSegment> = withContext(worker) {
        val modelId = asrEngine.optionalModelId
            ?: throw IOException("${asrEngine.displayName} is not a Whisper model.")

        if (asrEngine.englishOnly && sourceLanguage != SourceLanguage.ENGLISH && sourceLanguage != SourceLanguage.AUTO) {
            throw IOException(
                "${asrEngine.displayName} is English-only. Switch source language to English/Auto or choose a multilingual model (Whisper small / large-v3-turbo / TinyASR)."
            )
        }
        val modelFile = optionalModelManager.modelFile(modelId)
        if (!optionalModelManager.isDownloaded(modelId)) {
            throw IOException("${asrEngine.displayName} (${modelId.sizeLabel}) is not downloaded yet. Download it in Settings first.")
        }

        val handle = ensureLoaded(modelId, modelFile.absolutePath)
        val whisperLang = when {
            asrEngine.englishOnly -> "en"
            sourceLanguage == SourceLanguage.AUTO -> "auto"
            else -> sourceLanguage.code
        }
        val windowSamples = CHUNK_SECONDS * AudioExtractor.TARGET_SAMPLE_RATE
        val overlapSamples = OVERLAP_SECONDS * AudioExtractor.TARGET_SAMPLE_RATE
        val stepSamples = windowSamples - overlapSamples
        val windowBuf = FloatArray(windowSamples)
        var filled = 0
        var chunkStartSample = 0L
        var skippedSilentChunks = 0
        val allSegments = ArrayList<TranscriptSegment>()
        val rawForLanguageCheck = ArrayList<WhisperRawSegment>()
        var reportedDetectedLang: String? = null
        val totalDurMs = durationMs.coerceAtLeast(1L)
        val totalLabel = TimecodeFormatter.formatMs(totalDurMs, includeCentiseconds = false)

        suspend fun processWindow(nSamples: Int, offsetSample: Long, isLast: Boolean) {
            coroutineContext.ensureActive()
            if (nSamples < AudioExtractor.TARGET_SAMPLE_RATE / 2) return
            val offsetMs = (offsetSample * 1000L) / AudioExtractor.TARGET_SAMPLE_RATE
            val chunkDurMs = (nSamples * 1000L) / AudioExtractor.TARGET_SAMPLE_RATE
            val overlapCutoffMs = offsetMs + OVERLAP_SECONDS * 1000L

            val doneLabel = TimecodeFormatter.formatMs(offsetMs, includeCentiseconds = false)
            val baseFrac = (offsetMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 0.98f)
            val spanFrac = (chunkDurMs.toFloat() / totalDurMs.toFloat()).coerceIn(0.01f, 1f - baseFrac)

            // Fast VAD/energy gate: skip completely silent regions without waking Whisper
            if (isMostlySilent(windowBuf, nSamples)) {
                skippedSilentChunks++
                val endLabel = TimecodeFormatter.formatMs(offsetMs + chunkDurMs, includeCentiseconds = false)
                onStage(
                    PipelineStage.LISTENING,
                    if (isLast) 1f else (baseFrac + spanFrac).coerceIn(0f, 0.99f),
                    "${asrEngine.shortName}: silence skipped $doneLabel–$endLabel (${allSegments.size} segments)"
                )
                return
            }

            onStage(
                PipelineStage.LISTENING,
                baseFrac,
                "${asrEngine.shortName} text nikal raha hai… $doneLabel / $totalLabel (${allSegments.size} segments)"
            )

            val jsonBytes = WhisperNative.nativeTranscribeChunkUtf8(
                handle = handle,
                audioSamples = windowBuf,
                nSamples = nSamples,
                nThreads = numThreads,
                language = whisperLang,
                progressCallback = object : WhisperProgressCallback {
                    override fun onProgress(percent: Int) {
                        val p = (baseFrac + spanFrac * (percent.coerceIn(0, 100) / 100f)).coerceIn(0f, 0.99f)
                        onStage(
                            PipelineStage.LISTENING,
                            p,
                            "${asrEngine.shortName} text nikal raha hai… $doneLabel / $totalLabel (${allSegments.size} segments)"
                        )
                    }
                }
            )
            coroutineContext.ensureActive()
            val json = jsonBytes?.decodeToString() ?: ""
            if (json.contains("\"cancelled\":true")) {
                throw CancellationException("Whisper transcription cancelled")
            }
            if (json.contains("\"error\":")) {
                throw IOException("${asrEngine.shortName} failed decoding audio chunk. Try a lighter Whisper model or TinyASR.")
            }

            if (reportedDetectedLang == null) {
                val det = WhisperSegmentStitcher.parseDetectedLang(json)
                if (!det.isNullOrBlank()) {
                    reportedDetectedLang = det
                    onDetectedLanguage?.invoke(det)
                }
            }

            val parsed = WhisperSegmentStitcher.parseChunkJson(json, offsetMs)
            rawForLanguageCheck.addAll(parsed)

            // Early non-English guard ONLY for English-only (.en) models
            if (asrEngine.englishOnly && rawForLanguageCheck.size >= 4 && offsetMs <= 90_000L &&
                WhisperSegmentStitcher.looksClearlyNonEnglish(rawForLanguageCheck)
            ) {
                throw IOException(
                    "This audio does not appear to be English. ${asrEngine.displayName} is English-only — switch to a multilingual model (Whisper small / large-v3-turbo / TinyASR)."
                )
            }

            val effectiveCutoff = if (offsetSample == 0L) -1L else overlapCutoffMs
            val stitched = WhisperSegmentStitcher.stitchSegments(
                existing = allSegments,
                incoming = parsed,
                overlapCutoffMs = effectiveCutoff,
                totalDurationMs = if (durationMs > 0L) durationMs else Long.MAX_VALUE
            )
            for (seg in stitched) {
                onSegment(seg)
            }

            if (isLast) {
                val endLabel = TimecodeFormatter.formatMs(offsetMs + chunkDurMs, includeCentiseconds = false)
                onStage(
                    PipelineStage.LISTENING,
                    1f,
                    "${asrEngine.shortName} done • $endLabel (${allSegments.size} segments)"
                )
            }
        }

        try {
            onStage(PipelineStage.LISTENING, 0f, "Loading ${asrEngine.shortName} ($numThreads threads)...")
            AudioExtractor.streamAudioAs16kMonoFloat(context, uri) { chunk, count, _, _ ->
                coroutineContext.ensureActive()
                var pos = 0
                while (pos < count) {
                    val take = minOf(windowSamples - filled, count - pos)
                    System.arraycopy(chunk, pos, windowBuf, filled, take)
                    filled += take
                    pos += take
                    if (filled == windowSamples) {
                        processWindow(windowSamples, chunkStartSample, isLast = false)
                        System.arraycopy(windowBuf, stepSamples, windowBuf, 0, overlapSamples)
                        filled = overlapSamples
                        chunkStartSample += stepSamples
                    }
                }
            }

            if (filled > 0) {
                processWindow(filled, chunkStartSample, isLast = true)
            }

            if (asrEngine.englishOnly && WhisperSegmentStitcher.looksClearlyNonEnglish(rawForLanguageCheck)) {
                throw IOException(
                    "This audio does not appear to be English. ${asrEngine.displayName} is English-only — switch to a multilingual model (Whisper small / large-v3-turbo / TinyASR)."
                )
            }

            Log.i(TAG, "${asrEngine.shortName} finished: ${allSegments.size} segments (skippedSilentChunks=$skippedSilentChunks)")
            return@withContext allSegments
        } catch (e: CancellationException) {
            WhisperNative.nativeRequestCancel(handle, true)
            throw e
        } finally {
            // Free Whisper RAM immediately before translation & TTS load their models
            releaseModel()
        }
    }

    fun requestCancel() {
        val h = loadedHandle
        if (h != 0L) WhisperNative.nativeRequestCancel(h, true)
    }

    private fun ensureLoaded(modelId: OptionalEngineModelId, modelPath: String): Long {
        if (loadedHandle != 0L && loadedModelId == modelId) return loadedHandle
        releaseModel()
        val h = WhisperNative.nativeLoadModel(modelPath)
        if (h == 0L) {
            throw IOException("Could not load ${modelId.displayName}. Free some RAM or re-download it in Settings.")
        }
        loadedHandle = h
        loadedModelId = modelId
        return h
    }

    fun releaseModel() {
        val h = loadedHandle
        if (h != 0L) {
            loadedHandle = 0L
            loadedModelId = null
            WhisperNative.nativeFreeModel(h)
        }
    }

    fun close() {
        requestCancel()
        releaseModel()
        worker.close()
    }

    private fun isMostlySilent(samples: FloatArray, count: Int): Boolean {
        if (count <= 0) return true
        var sumSq = 0.0
        var peak = 0f
        // Subsample every 4th sample for ultra-fast scan
        val stride = 4
        var scanned = 0
        var i = 0
        while (i < count) {
            val v = samples[i]
            val abs = if (v < 0f) -v else v
            if (abs > peak) peak = abs
            sumSq += (v * v).toDouble()
            scanned++
            i += stride
        }
        val rms = kotlin.math.sqrt(sumSq / scanned.coerceAtLeast(1))
        return rms < 0.0045 && peak < 0.02f
    }

    companion object {
        private const val TAG = "WhisperTranscriber"
        const val CHUNK_SECONDS = 30
        const val OVERLAP_SECONDS = 2
    }
}
