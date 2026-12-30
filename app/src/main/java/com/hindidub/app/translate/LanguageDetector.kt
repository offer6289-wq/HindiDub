package com.hindidub.app.translate

import com.hindidub.app.model.SourceLanguage

data class LanguageDetectionResult(
    val language: SourceLanguage?,
    val confidence: Float,
    val source: String,
    val reason: String = ""
) {
    val isConfident: Boolean
        get() = language != null && confidence >= 0.55f
}

/**
 * Pure Kotlin language detector combining acoustic ASR language ID (from Whisper
 * multilingual when available) and deterministic script + Latin stopword scoring.
 * Never guesses wildly — returns low confidence when text is ambiguous.
 */
object LanguageDetector {

    private val SPANISH_WORDS = setOf(
        "el", "la", "los", "las", "de", "que", "y", "en", "un", "una", "por", "para",
        "con", "no", "es", "su", "al", "lo", "como", "más", "mas", "pero", "sus",
        "le", "ya", "o", "este", "sí", "porque", "esta", "entre", "cuando", "muy",
        "sin", "sobre", "también", "me", "hasta", "hay", "donde", "quien", "desde",
        "todo", "nos", "durante", "todos", "uno", "les", "ni", "contra", "otros",
        "ese", "eso", "ante", "ellos", "e", "esto", "mí", "antes", "hola", "gracias",
        "estoy", "está", "están", "vamos", "tengo", "puede", "puedes", "hacer", "qué"
    )
    private val FRENCH_WORDS = setOf(
        "le", "la", "les", "de", "des", "du", "un", "une", "et", "est", "en", "que",
        "qui", "dans", "pour", "pas", "sur", "plus", "avec", "ce", "cette", "ces",
        "nous", "vous", "ils", "elles", "mais", "ou", "donc", "car", "ne", "je", "tu",
        "il", "elle", "on", "être", "avoir", "faire", "dire", "aller", "voir", "bonjour",
        "merci", "très", "bien", "tout", "comme", "aussi", "c'est", "qu'il", "j'ai"
    )
    private val GERMAN_WORDS = setOf(
        "der", "die", "das", "und", "ist", "in", "den", "von", "zu", "mit", "sich",
        "des", "auf", "für", "nicht", "ein", "eine", "einem", "einen", "einer", "als",
        "auch", "es", "an", "werden", "aus", "er", "hat", "dass", "sie", "nach", "wird",
        "bei", "um", "am", "sind", "noch", "wie", "über", "so", "zum", "aber", "vor",
        "ich", "wir", "ihr", "du", "kann", "hallo", "danke", "sehr", "gut", "nicht"
    )
    private val PORTUGUESE_WORDS = setOf(
        "o", "a", "os", "as", "de", "do", "da", "dos", "das", "em", "no", "na", "um",
        "uma", "e", "é", "que", "para", "com", "não", "por", "mais", "como", "mas",
        "foi", "ao", "ele", "ela", "seu", "sua", "ou", "quando", "muito", "está",
        "estão", "também", "já", "eu", "você", "nós", "olá", "obrigado", "obrigada", "tudo"
    )
    private val ITALIAN_WORDS = setOf(
        "il", "lo", "la", "i", "gli", "le", "di", "del", "della", "dei", "un", "uno",
        "una", "e", "che", "in", "per", "con", "su", "non", "è", "sono", "come", "ma",
        "se", "ci", "ne", "anche", "più", "questo", "questa", "quello", "ciao", "grazie",
        "molto", "bene", "tutto", "noi", "voi", "loro", "sono", "siamo", "cosa", "dove"
    )
    private val ENGLISH_WORDS = setOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "i", "it", "for",
        "not", "on", "with", "he", "as", "you", "do", "at", "this", "but", "his", "by",
        "from", "they", "we", "say", "her", "she", "or", "an", "will", "my", "one",
        "all", "would", "there", "their", "what", "so", "up", "out", "if", "about",
        "who", "get", "which", "go", "me", "when", "make", "can", "like", "time", "no",
        "just", "him", "know", "take", "people", "into", "year", "your", "good", "some",
        "is", "are", "was", "were", "been", "has", "had", "did", "does", "don't", "it's",
        "we're", "i'm", "you're", "they're", "isn't", "can't", "won't", "very", "here"
    )

    fun fromAsrCode(code: String?): LanguageDetectionResult? {
        if (code.isNullOrBlank()) return null
        val norm = code.trim().lowercase()
        val lang = SourceLanguage.fromCodeOrNull(norm) ?: return null
        if (lang == SourceLanguage.AUTO) return null
        return LanguageDetectionResult(
            language = lang,
            confidence = 0.88f,
            source = "Whisper ID ($norm)"
        )
    }

    /**
     * Combines Whisper's acoustic language ID (if available) with script & stopword
     * verification on the actual transcribed text.
     */
    fun detect(
        asrDetectedCode: String?,
        sampleText: String
    ): LanguageDetectionResult {
        val textResult = detectFromText(sampleText)
        val asrResult = fromAsrCode(asrDetectedCode)

        if (asrResult != null && asrResult.language != null) {
            // If script strongly proves CJK/Hangul/Cyrillic/Arabic/Indic, trust script over a mislabeled Latin tag.
            if (textResult.isConfident && textResult.source == "script" && textResult.language != asrResult.language) {
                return textResult
            }
            return asrResult
        }
        return textResult
    }

    fun detectFromText(text: String): LanguageDetectionResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return LanguageDetectionResult(null, 0f, "empty", "No text to detect language from.")
        }

        var hiraganaKatakana = 0
        var hanzi = 0
        var hangul = 0
        var cyrillic = 0
        var arabic = 0
        var devanagari = 0
        var tamil = 0
        var bengali = 0
        var telugu = 0
        var gujarati = 0
        var kannada = 0
        var malayalam = 0
        var gurmukhi = 0
        var latin = 0

        for (c in trimmed) {
            val cp = c.code
            when {
                cp in 0x3040..0x30FF || cp in 0x31F0..0x31FF -> hiraganaKatakana++
                cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF -> hanzi++
                cp in 0xAC00..0xD7AF || cp in 0x1100..0x11FF || cp in 0x3130..0x318F -> hangul++
                cp in 0x0400..0x04FF -> cyrillic++
                cp in 0x0600..0x06FF || cp in 0x0750..0x077F -> arabic++
                cp in 0x0900..0x097F -> devanagari++
                cp in 0x0B80..0x0BFF -> tamil++
                cp in 0x0980..0x09FF -> bengali++
                cp in 0x0C00..0x0C7F -> telugu++
                cp in 0x0A80..0x0AFF -> gujarati++
                cp in 0x0C80..0x0CFF -> kannada++
                cp in 0x0D00..0x0D7F -> malayalam++
                cp in 0x0A00..0x0A7F -> gurmukhi++
                c in 'a'..'z' || c in 'A'..'Z' || cp in 0x00C0..0x024F -> latin++
            }
        }

        val total = hiraganaKatakana + hanzi + hangul + cyrillic + arabic + devanagari +
            tamil + bengali + telugu + gujarati + kannada + malayalam + gurmukhi + latin
        if (total == 0) {
            return LanguageDetectionResult(null, 0f, "none", "Could not recognize script letters.")
        }

        // Japanese uses Kana + Kanji (Hanzi)
        if (hiraganaKatakana >= 2 && (hiraganaKatakana + hanzi).toFloat() / total >= 0.25f) {
            return LanguageDetectionResult(SourceLanguage.JAPANESE, 0.96f, "script")
        }
        val scriptCounts = listOf(
            SourceLanguage.CHINESE to hanzi,
            SourceLanguage.KOREAN to hangul,
            SourceLanguage.RUSSIAN to cyrillic,
            SourceLanguage.ARABIC to arabic,
            SourceLanguage.HINDI to devanagari,
            SourceLanguage.TAMIL to tamil,
            SourceLanguage.BENGALI to bengali,
            SourceLanguage.TELUGU to telugu,
            SourceLanguage.GUJARATI to gujarati,
            SourceLanguage.KANNADA to kannada,
            SourceLanguage.MALAYALAM to malayalam,
            SourceLanguage.PUNJABI to gurmukhi
        )
        val bestScript = scriptCounts.maxByOrNull { it.second }
        if (bestScript != null && bestScript.second >= 2 && bestScript.second.toFloat() / total >= 0.45f) {
            return LanguageDetectionResult(bestScript.first, 0.92f, "script")
        }

        if (latin >= 6 && latin.toFloat() / total >= 0.6f) {
            return detectLatinLanguage(trimmed)
        }

        return LanguageDetectionResult(null, 0.25f, "ambiguous", "Mixed or too little text to identify language confidently.")
    }

    private fun detectLatinLanguage(text: String): LanguageDetectionResult {
        val tokens = text.lowercase()
            .replace(Regex("""[^a-zà-öø-ÿ'’\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return LanguageDetectionResult(null, 0f, "empty")
        }

        val candidates = listOf(
            SourceLanguage.ENGLISH to ENGLISH_WORDS,
            SourceLanguage.SPANISH to SPANISH_WORDS,
            SourceLanguage.FRENCH to FRENCH_WORDS,
            SourceLanguage.GERMAN to GERMAN_WORDS,
            SourceLanguage.PORTUGUESE to PORTUGUESE_WORDS,
            SourceLanguage.ITALIAN to ITALIAN_WORDS
        )
        val scored = candidates.map { (lang, words) ->
            var score = tokens.count { it in words }
            // Bonus diacritics for non-English Latin languages
            if (lang == SourceLanguage.SPANISH && text.any { it in "¿¡ñáéíóú" }) score += 2
            if (lang == SourceLanguage.FRENCH && text.any { it in "çèêëàâœùû" }) score += 2
            if (lang == SourceLanguage.GERMAN && text.any { it in "äöüß" }) score += 2
            if (lang == SourceLanguage.PORTUGUESE && text.any { it in "ãõçêáéíóú" }) score += 2
            if (lang == SourceLanguage.ITALIAN && text.any { it in "àèéìòù" }) score += 1
            lang to score
        }.sortedByDescending { it.second }

        val top = scored[0]
        val second = scored[1]
        if (top.second == 0) {
            return LanguageDetectionResult(null, 0.2f, "latin_unknown", "Latin text did not match a known language clearly.")
        }
        val margin = (top.second - second.second).toFloat() / top.second.toFloat()
        val hitRatio = top.second.toFloat() / tokens.size.coerceAtLeast(1).toFloat()
        val conf = (0.45f + 0.35f * margin + 0.2f * hitRatio.coerceAtMost(1f)).coerceIn(0f, 0.96f)
        return if (top.second >= 2 && (top.second > second.second || top.first == SourceLanguage.ENGLISH && hitRatio >= 0.25f)) {
            LanguageDetectionResult(top.first, conf, "latin_words")
        } else if (tokens.size <= 3 && top.first == SourceLanguage.ENGLISH && top.second >= 1) {
            LanguageDetectionResult(SourceLanguage.ENGLISH, 0.6f, "latin_short")
        } else {
            LanguageDetectionResult(null, 0.35f, "latin_tie", "Unclear between ${top.first.displayName} and ${second.first.displayName}.")
        }
    }
}
