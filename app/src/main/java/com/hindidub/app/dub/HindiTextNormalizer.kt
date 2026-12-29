package com.hindidub.app.dub

/**
 * Pure Kotlin Hindi text normalizer to reduce stuttering, awkward pauses, and skipped symbols
 * when feeding text into neural Hindi TTS models (Piper, Kokoro, Supertonic).
 */
object HindiTextNormalizer {

    private val URL_REGEX = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val BRACKETS_REGEX = Regex("""[\[\]{}<>*_`~#@|]+""")
    private val REPEAT_PUNCT_REGEX = Regex("""([।?!.,]){2,}""")
    private val SPACE_BEFORE_PUNCT_REGEX = Regex("""\s+([।?!.,;:])""")
    private val PUNCT_NO_SPACE_REGEX = Regex("""([।?!,;:])([^\s।?!.,;:"'”’)])""")

    private val HINDI_DIGITS = mapOf(
        '0' to "०", '1' to "१", '2' to "२", '3' to "३", '4' to "४",
        '5' to "५", '6' to "६", '7' to "७", '8' to "८", '9' to "९"
    )

    fun normalizeForTts(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""

        // Strip URLs and stray formatting symbols
        s = URL_REGEX.replace(s, " ")
        s = BRACKETS_REGEX.replace(s, " ")

        // Normalize fancy quotes, dashes, and ellipses
        s = s.replace("...", "। ")
            .replace("…", "। ")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace("“", "")
            .replace("”", "")
            .replace("‘", "")
            .replace("’", "")
            .replace("\"", "")

        // Common symbols pronounced cleanly in Hindi
        s = s.replace("%", " प्रतिशत ")
            .replace("&", " और ")
            .replace("₹", " रुपये ")
            .replace("$", " डॉलर ")
            .replace("+", " प्लस ")
            .replace("=", " बराबर ")
            .replace("/", " ")

        // Replace Hindi Devanagari digits with ASCII digits so espeak-ng/piper-phonemize & Supertonic handle them consistently
        s = buildString(s.length) {
            for (ch in s) {
                val ascii = HINDI_DIGITS.entries.firstOrNull { it.value == ch.toString() }?.key
                append(ascii ?: ch)
            }
        }

        // Convert trailing sentence period on Devanagari lines into danda for natural Hindi prosody
        if (s.endsWith(".") && s.any { it in '\u0900'..'\u097F' }) {
            s = s.dropLast(1) + "।"
        }

        s = REPEAT_PUNCT_REGEX.replace(s) { it.value.first().toString() }
        s = SPACE_BEFORE_PUNCT_REGEX.replace(s, "$1")
        s = PUNCT_NO_SPACE_REGEX.replace(s, "$1 $2")
        s = MULTI_SPACE_REGEX.replace(s, " ").trim()

        // Ensure meaningful text remains (ignore punctuation-only remnants)
        if (s.none { it.isLetterOrDigit() }) return ""
        return s
    }
}
