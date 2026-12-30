package com.hindidub.app.translate

import android.util.Log
import com.hindidub.app.model.SourceLanguage
import com.hindidub.app.model.TranscriptSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class OnlineTranslationStyle(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    val systemInstruction: String
) {
    EVERYDAY_HINDI(
        id = "everyday_hi",
        displayName = "Normal Hindi + English words",
        shortName = "Normal Hindi",
        description = "Default: roz-marra boli jane wali Hindi; level, boss, phone, doctor jaise common English words English me hi rahenge.",
        systemInstruction =
            "You are a translator for video dubbing. Translate the given line into normal everyday spoken Hindi, the way ordinary people in India actually talk. Do NOT use pure, formal or shuddh Hindi words when a simpler everyday word exists. Keep common English words in English when people normally say them in English (like level, boss, game, phone, school, office, doctor, problem, time, video, download, computer, internet, and all names of people and places). Translate the exact meaning only: add nothing, remove nothing, invent nothing, do not explain. Keep numbers and names unchanged. Reply with ONLY the translated line, nothing else."
    ),
    PURE_HINDI(
        id = "pure_hi",
        displayName = "Pure Hindi",
        shortName = "Pure Hindi",
        description = "Everything in formal, shuddh Hindi (Devanagari script).",
        systemInstruction =
            "You are a translator for video dubbing. Translate the given line into pure, formal, grammatically correct Hindi (shuddh Hindi) written in Devanagari script. Translate common words into Hindi instead of keeping English words, while keeping names of people, places, and numbers accurate. Translate the exact meaning only: add nothing, remove nothing, invent nothing, do not explain. Reply with ONLY the translated line, nothing else."
    ),
    ROMAN_HINGLISH(
        id = "roman_hinglish",
        displayName = "Roman Hinglish",
        shortName = "Roman Hinglish",
        description = "Everyday Hindi meaning written in Roman/English letters.",
        systemInstruction =
            "You are a translator for video dubbing. Translate the given line into normal everyday spoken Hinglish written in Roman/English letters, the way ordinary people in India actually talk. Keep common English words naturally used in speech. Do NOT use pure, formal or shuddh Hindi words. Translate the exact meaning only: add nothing, remove nothing, invent nothing, do not explain. Keep numbers and names unchanged. Reply with ONLY the translated line, nothing else."
    );

    companion object {
        fun fromId(id: String?): OnlineTranslationStyle =
            entries.firstOrNull { it.id == id } ?: EVERYDAY_HINDI
    }
}

data class OnlineTranslationResult(
    val segments: List<TranscriptSegment>,
    val fellBackCount: Int,
    val fallbackNotice: String? = null
)

/**
 * Pure Kotlin prompt builder, response stripper, validator, and batch parser for
 * Online (Groq / Gemini) translation. Zero few-shot examples; exactness rules are
 * always preserved even when the user supplies a custom style order.
 */
object OnlineHinglishProtocol {
    const val BATCH_SIZE = 6
    const val SAMPLE_PREVIEW_LINE = "This level is very difficult, the boss will kill you in one hit."

    private const val MANDATORY_LOCK_RULES =
        "MANDATORY RULES (never override): Translate the exact meaning only — add nothing, remove nothing, invent nothing, do not explain. Keep numbers and names unchanged. Reply with ONLY the translated line, nothing else."

    private val PREFIX_REGEX = Regex(
        """^(?:(?:translation|hindi|hinglish|output|translated line|result)\s*[:\-]\s*|\d{1,3}\s*[.):\-]\s*|[-•*]\s+)""",
        RegexOption.IGNORE_CASE
    )
    private val META_LEAK_REGEX = Regex(
        """\b(?:here is the translation|here's the translation|translated text|as an ai|i cannot translate|explanation:|note:)\b""",
        RegexOption.IGNORE_CASE
    )

    fun buildSystemPrompt(
        style: OnlineTranslationStyle,
        customOrder: String? = null,
        isBatch: Boolean = false
    ): String = buildString {
        append(style.systemInstruction.trim())
        val order = customOrder?.trim().orEmpty()
        if (order.isNotEmpty()) {
            append("\n\nUser style preference (apply to tone and wording only): ")
            append(order)
            append('\n')
            append(MANDATORY_LOCK_RULES)
        }
        if (isBatch) {
            append("\n\nWhen given numbered lines, reply with the exact same count and numbering ('1. <translated line>'). No extra lines, no intro, no quotes.")
        }
    }

    fun buildSingleUserPrompt(line: String, sourceLanguage: SourceLanguage): String =
        if (sourceLanguage == SourceLanguage.AUTO) {
            "Translate this line:\n${line.trim()}"
        } else {
            "Source language: ${sourceLanguage.displayName}\nTranslate this line:\n${line.trim()}"
        }

    fun buildBatchUserPrompt(lines: List<String>, sourceLanguage: SourceLanguage): String = buildString {
        if (sourceLanguage != SourceLanguage.AUTO) {
            append("Source language: ").append(sourceLanguage.displayName).append('\n')
        }
        append("Translate exactly these ").append(lines.size).append(" line(s):\n")
        lines.forEachIndexed { idx, line ->
            append(idx + 1).append(". ").append(line.trim()).append('\n')
        }
    }

    /**
     * Strips markdown fences, quotes, numbering, commentary prefixes, and repeated
     * English originals so only the translated spoken line remains.
     */
    fun cleanSingleLine(raw: String, originalSource: String = ""): String {
        if (raw.isBlank()) return ""
        val lines = raw
            .replace(Regex("""```[a-zA-Z]*\s*"""), "")
            .replace("```", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return ""

        val origNorm = normalizeSimple(originalSource)
        var candidate = lines.firstOrNull { line ->
            val stripped = stripPrefixesAndQuotes(line)
            val norm = normalizeSimple(stripped)
            stripped.isNotEmpty() && !META_LEAK_REGEX.containsMatchIn(line) &&
                (origNorm.isEmpty() || norm != origNorm)
        } ?: lines.first()

        candidate = stripPrefixesAndQuotes(candidate)
        // Strip leading "Original -> Translation" if API echoed source + arrow
        for (sep in listOf("->", "→", "=>")) {
            if (origNorm.isNotEmpty() && candidate.contains(sep)) {
                val left = candidate.substringBefore(sep).trim()
                val right = candidate.substringAfter(sep).trim()
                if (right.isNotEmpty() && normalizeSimple(left) == origNorm) {
                    candidate = stripPrefixesAndQuotes(right)
                    break
                }
            }
        }
        return candidate.replace(Regex("""\s+"""), " ").trim()
    }

    fun validateLine(
        cleaned: String,
        originalSource: String,
        style: OnlineTranslationStyle,
        sourceLanguage: SourceLanguage
    ): Boolean {
        if (cleaned.isBlank()) return false
        if (META_LEAK_REGEX.containsMatchIn(cleaned)) return false

        val src = originalSource.trim()
        if (src.isEmpty()) return true
        // Reject runaway explanations (> 5x original length + generous cushion)
        if (cleaned.length > src.length * 5 + 90) return false

        val srcWords = normalizeSimple(src).split(' ').filter { it.isNotEmpty() }
        val outNorm = normalizeSimple(cleaned)
        if (sourceLanguage != SourceLanguage.HINDI && srcWords.size >= 3 && outNorm == normalizeSimple(src)) {
            return false
        }

        // For Devanagari styles (Normal Hindi + English words / Pure Hindi), expect at least one Devanagari char on real sentences
        if (style != OnlineTranslationStyle.ROMAN_HINGLISH && sourceLanguage != SourceLanguage.HINDI && srcWords.size >= 4) {
            if (cleaned.none { it in '\u0900'..'\u097F' }) return false
        }
        // For Pure Hindi, avoid obvious untranslated long English sentences (> 70% ASCII letters)
        if (style == OnlineTranslationStyle.PURE_HINDI && srcWords.size >= 4) {
            val letters = cleaned.filter { it.isLetter() }
            if (letters.isNotEmpty()) {
                val asciiLetters = letters.count { it in 'a'..'z' || it in 'A'..'Z' }
                if (asciiLetters.toFloat() / letters.length > 0.7f) return false
            }
        }
        return true
    }

    fun parseNumberedResponse(raw: String, expectedCount: Int): List<String>? {
        if (raw.isBlank() || expectedCount <= 0) return null
        val cleaned = raw
            .replace(Regex("""```[a-zA-Z]*\s*"""), "")
            .replace("```", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val numbered = HashMap<Int, String>()
        val numRegex = Regex("""^(\d{1,3})\s*[.):\-]\s*(.+)$""")
        for (line in cleaned) {
            val m = numRegex.matchEntire(line)
            if (m != null) {
                val idx = m.groupValues[1].toIntOrNull() ?: continue
                val txt = stripPrefixesAndQuotes(m.groupValues[2])
                if (idx in 1..expectedCount && txt.isNotEmpty()) {
                    numbered[idx] = txt
                }
            }
        }
        if (numbered.size == expectedCount) {
            return (1..expectedCount).map { numbered[it]!! }
        }
        if (cleaned.size == expectedCount) {
            val unnumbered = cleaned.map { stripPrefixesAndQuotes(it) }
            if (unnumbered.all { it.isNotEmpty() }) return unnumbered
        }
        return null
    }

    private fun stripPrefixesAndQuotes(raw: String): String {
        var s = raw.trim().trim('"', '\'', '“', '”', '‘', '’')
        repeat(2) {
            s = PREFIX_REGEX.replace(s, "").trim()
            s = s.trim('"', '\'', '“', '”', '‘', '’').trim()
        }
        return s
    }

    private fun normalizeSimple(s: String): String =
        s.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}

/**
 * Optional Online translator supporting user-provided free API keys for:
 * - Groq (`https://console.groq.com/keys`, llama-3.3-70b-versatile)
 * - Google AI Studio / Gemini (`https://aistudio.google.com/apikey`, gemini-2.5-flash)
 *
 * Keys are read exclusively from [EncryptedApiKeyStore] (never hardcoded).
 * Supports 3 translation styles + user custom style orders + live preview + strict
 * stripping/validation + retry line-by-line + offline fallback on failure/rate-limit.
 */
class OnlineHinglishTranslator(
    private val keyStore: EncryptedApiKeyStore
) {

    suspend fun previewLine(
        provider: OnlineHinglishProvider,
        style: OnlineTranslationStyle,
        customOrder: String?,
        sampleLine: String = OnlineHinglishProtocol.SAMPLE_PREVIEW_LINE,
        source: SourceLanguage = SourceLanguage.ENGLISH
    ): String = withContext(Dispatchers.IO) {
        val apiKey = keyStore.getApiKey(provider)
            ?: throw IOException("Save a free ${provider.displayName} API key first to preview.")
        val systemPrompt = OnlineHinglishProtocol.buildSystemPrompt(style, customOrder, isBatch = false)
        val userPrompt = OnlineHinglishProtocol.buildSingleUserPrompt(sampleLine, source)
        val raw = callProvider(provider, apiKey, systemPrompt, userPrompt, maxTokens = 200)
        val cleaned = OnlineHinglishProtocol.cleanSingleLine(raw, sampleLine)
        if (cleaned.isBlank()) throw IOException("${provider.displayName} returned an empty preview line. Try again.")
        cleaned
    }

    suspend fun translateSegments(
        segments: List<TranscriptSegment>,
        provider: OnlineHinglishProvider,
        style: OnlineTranslationStyle,
        customOrder: String?,
        source: SourceLanguage,
        fallbackLabel: String,
        offlineFallback: suspend (TranscriptSegment) -> String,
        onSegmentStart: (idx1: Int, total: Int, segment: TranscriptSegment) -> Unit,
        onSegmentDone: (idx1: Int, total: Int, segment: TranscriptSegment) -> Unit
    ): OnlineTranslationResult = withContext(Dispatchers.IO) {
        if (segments.isEmpty()) return@withContext OnlineTranslationResult(emptyList(), 0, null)

        val apiKey = keyStore.getApiKey(provider)
        val out = ArrayList<TranscriptSegment>(segments.size)
        var fallbackCount = 0
        var fallbackNotice: String? = null
        var offlineOnlyNow = apiKey.isNullOrBlank()
        if (offlineOnlyNow) {
            fallbackNotice = "No ${provider.displayName} API key saved — used $fallbackLabel offline."
        }

        val batchSystemPrompt = OnlineHinglishProtocol.buildSystemPrompt(style, customOrder, isBatch = true)
        val singleSystemPrompt = OnlineHinglishProtocol.buildSystemPrompt(style, customOrder, isBatch = false)
        val chunks = segments.chunked(OnlineHinglishProtocol.BATCH_SIZE)
        var globalIdx = 0

        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val lines = chunk.map { it.text.trim() }

            var batchResults: List<String>? = null
            if (!offlineOnlyNow && !apiKey.isNullOrBlank() && lines.size > 1) {
                val prompt = OnlineHinglishProtocol.buildBatchUserPrompt(lines, source)
                try {
                    val raw = callProvider(provider, apiKey, batchSystemPrompt, prompt, maxTokens = 640)
                    batchResults = OnlineHinglishProtocol.parseNumberedResponse(raw, lines.size)
                } catch (e: RateLimitException) {
                    offlineOnlyNow = true
                    fallbackNotice = "${provider.displayName} free limit hit — switched to $fallbackLabel."
                    Log.w(TAG, fallbackNotice!!)
                } catch (e: AuthException) {
                    offlineOnlyNow = true
                    fallbackNotice = "${provider.displayName} key rejected — switched to $fallbackLabel."
                    Log.w(TAG, fallbackNotice!!)
                } catch (e: Exception) {
                    offlineOnlyNow = true
                    fallbackNotice = "No internet / API error — switched to $fallbackLabel."
                    Log.w(TAG, "Online translation batch error (${provider.id}): ${e.message}")
                }
            }

            // Emit strictly line by line; if batch count mismatched or a line fails validation, retry that line separately once.
            for ((localIdx, seg) in chunk.withIndex()) {
                currentCoroutineContext().ensureActive()
                globalIdx++
                onSegmentStart(globalIdx, segments.size, seg)

                val cleanSource = seg.text.trim()
                var candidate = batchResults?.getOrNull(localIdx)?.let {
                    OnlineHinglishProtocol.cleanSingleLine(it, cleanSource)
                }.orEmpty()

                var valid = OnlineHinglishProtocol.validateLine(candidate, cleanSource, style, source)

                if (!valid && !offlineOnlyNow && !apiKey.isNullOrBlank()) {
                    // Retry line by line once (handles batch count mismatch or bad line)
                    try {
                        val singleRaw = callProvider(
                            provider = provider,
                            apiKey = apiKey,
                            systemPrompt = singleSystemPrompt,
                            userPrompt = OnlineHinglishProtocol.buildSingleUserPrompt(cleanSource, source),
                            maxTokens = 220
                        )
                        val retried = OnlineHinglishProtocol.cleanSingleLine(singleRaw, cleanSource)
                        if (OnlineHinglishProtocol.validateLine(retried, cleanSource, style, source)) {
                            candidate = retried
                            valid = true
                        }
                    } catch (e: RateLimitException) {
                        offlineOnlyNow = true
                        fallbackNotice = "${provider.displayName} free limit hit — switched to $fallbackLabel."
                    } catch (e: AuthException) {
                        offlineOnlyNow = true
                        fallbackNotice = "${provider.displayName} key rejected — switched to $fallbackLabel."
                    } catch (e: Exception) {
                        offlineOnlyNow = true
                        fallbackNotice = "No internet / API error — switched to $fallbackLabel."
                    }
                }

                val textOut = if (valid) {
                    candidate
                } else {
                    fallbackCount++
                    if (fallbackNotice == null) {
                        fallbackNotice = "Used $fallbackLabel fallback for $fallbackCount line(s)."
                    }
                    offlineFallback(seg)
                }

                val updated = seg.copy(translatedText = textOut)
                out.add(updated)
                onSegmentDone(globalIdx, segments.size, updated)
            }
        }

        OnlineTranslationResult(out, fallbackCount, fallbackNotice)
    }

    private fun callProvider(
        provider: OnlineHinglishProvider,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String = when (provider) {
        OnlineHinglishProvider.GROQ -> callGroq(apiKey, systemPrompt, userPrompt, maxTokens)
        OnlineHinglishProvider.GEMINI -> callGemini(apiKey, systemPrompt, userPrompt, maxTokens)
    }

    private fun callGroq(apiKey: String, systemPrompt: String, userPrompt: String, maxTokens: Int): String {
        val body = JSONObject().apply {
            put("model", OnlineHinglishProvider.GROQ.modelLabel)
            put("temperature", 0.2)
            put("max_tokens", maxTokens)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", userPrompt))
            )
        }.toString()

        val conn = (URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            when {
                code == 429 -> throw RateLimitException("Groq HTTP 429")
                code == 401 || code == 403 -> throw AuthException("Groq HTTP $code")
                code !in 200..299 -> throw IOException("Groq HTTP $code")
            }
            val root = JSONObject(resp)
            return root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        } finally {
            conn.disconnect()
        }
    }

    private fun callGemini(apiKey: String, systemPrompt: String, userPrompt: String, maxTokens: Int): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${OnlineHinglishProvider.GEMINI.modelLabel}:generateContent?key=$apiKey"
        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject().put("temperature", 0.2).put("maxOutputTokens", maxTokens)
            )
        }.toString()

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            when {
                code == 429 -> throw RateLimitException("Gemini HTTP 429")
                code == 401 || code == 403 -> throw AuthException("Gemini HTTP $code")
                code !in 200..299 -> throw IOException("Gemini HTTP $code")
            }
            val root = JSONObject(resp)
            return root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        } finally {
            conn.disconnect()
        }
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private class RateLimitException(msg: String) : IOException(msg)
    private class AuthException(msg: String) : IOException(msg)

    companion object {
        private const val TAG = "OnlineTranslator"
    }
}
