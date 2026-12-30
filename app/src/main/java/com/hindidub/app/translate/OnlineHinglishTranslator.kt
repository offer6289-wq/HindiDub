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

data class OnlineTranslationResult(
    val segments: List<TranscriptSegment>,
    val fellBackCount: Int,
    val fallbackNotice: String? = null
)

/**
 * Pure Kotlin batch prompt + strict response line parser for Online Hinglish mode.
 * Zero few-shot examples (prevents example leakage), strict line-count validation.
 */
object OnlineHinglishProtocol {
    const val BATCH_SIZE = 6

    const val SYSTEM_PROMPT =
        "You are a translator for Hindi dubbing. Translate each numbered input line accurately into everyday spoken Hinglish written in Roman letters (how normal people speak in India). Keep common English words naturally used in speech. Do NOT translate into shuddh/formal Hindi. Translate ONLY what is said — never add, remove, or invent anything. Preserve all names and numbers. Keep each line roughly the same spoken length as the original. Output ONLY the numbered lines in the exact format '1. <roman hinglish>' with the exact same count and order. No quotes, no explanations."

    fun buildUserPrompt(lines: List<String>, sourceLanguage: SourceLanguage): String = buildString {
        append("Source language: ").append(sourceLanguage.displayName).append("\n")
        append("Translate exactly these ").append(lines.size).append(" line(s) into Roman Hinglish:\n")
        lines.forEachIndexed { idx, line ->
            append(idx + 1).append(". ").append(line.trim()).append('\n')
        }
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
                val txt = m.groupValues[2].trim().trim('"', '\'', '“', '”', '‘', '’')
                if (idx in 1..expectedCount && txt.isNotEmpty()) {
                    numbered[idx] = txt
                }
            }
        }
        if (numbered.size == expectedCount) {
            return (1..expectedCount).map { numbered[it]!! }
        }
        if (cleaned.size == expectedCount) {
            val unnumbered = cleaned.map { it.replace(Regex("""^\d{1,3}\s*[.):\-]\s*"""), "").trim().trim('"', '\'') }
            if (unnumbered.all { it.isNotEmpty() }) return unnumbered
        }
        return null
    }
}

/**
 * Optional Online Hinglish translator supporting user-provided free API keys for:
 * - Groq (`https://console.groq.com/keys`, llama-3.3-70b-versatile)
 * - Google AI Studio / Gemini (`https://aistudio.google.com/apikey`, gemini-2.5-flash)
 *
 * Keys are read exclusively from [EncryptedApiKeyStore] (never hardcoded).
 * On rate limit (HTTP 429), no internet, or invalid key, falls back smoothly to the
 * provided offline fallback lambda and surfaces a single concise notice line.
 */
class OnlineHinglishTranslator(
    private val keyStore: EncryptedApiKeyStore
) {

    suspend fun translateSegments(
        segments: List<TranscriptSegment>,
        provider: OnlineHinglishProvider,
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

        val chunks = segments.chunked(OnlineHinglishProtocol.BATCH_SIZE)
        var globalIdx = 0

        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val lines = chunk.map { it.text.trim() }

            var batchResults: List<String>? = null
            if (!offlineOnlyNow && !apiKey.isNullOrBlank()) {
                val prompt = OnlineHinglishProtocol.buildUserPrompt(lines, source)
                try {
                    val raw = callProvider(provider, apiKey, prompt)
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
                    Log.w(TAG, "Online Hinglish error (${provider.id}): ${e.message}")
                }
            }

            // Emit strictly line by line for the live UI checklist & transcript scroll
            for ((localIdx, seg) in chunk.withIndex()) {
                currentCoroutineContext().ensureActive()
                globalIdx++
                onSegmentStart(globalIdx, segments.size, seg)
                val fromApi = batchResults?.getOrNull(localIdx)?.trim()
                val textOut = if (!fromApi.isNullOrEmpty()) {
                    fromApi
                } else {
                    fallbackCount++
                    if (fallbackNotice == null) {
                        fallbackNotice = "Used $fallbackLabel for $fallbackCount line(s)."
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

    private fun callProvider(provider: OnlineHinglishProvider, apiKey: String, userPrompt: String): String {
        return when (provider) {
            OnlineHinglishProvider.GROQ -> callGroq(apiKey, userPrompt)
            OnlineHinglishProvider.GEMINI -> callGemini(apiKey, userPrompt)
        }
    }

    private fun callGroq(apiKey: String, userPrompt: String): String {
        val body = JSONObject().apply {
            put("model", OnlineHinglishProvider.GROQ.modelLabel)
            put("temperature", 0.2)
            put("max_tokens", 512)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", OnlineHinglishProtocol.SYSTEM_PROMPT))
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

    private fun callGemini(apiKey: String, userPrompt: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${OnlineHinglishProvider.GEMINI.modelLabel}:generateContent?key=$apiKey"
        val body = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", OnlineHinglishProtocol.SYSTEM_PROMPT)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject().put("temperature", 0.2).put("maxOutputTokens", 512)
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
        private const val TAG = "OnlineHinglish"
    }
}
