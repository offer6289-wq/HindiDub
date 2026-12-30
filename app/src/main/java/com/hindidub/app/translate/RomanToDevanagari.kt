package com.hindidub.app.translate

/**
 * Deterministic Roman Hinglish -> Devanagari transliterator used ONLY right before
 * neural Hindi TTS synthesis (Piper / Kokoro / Supertonic).
 *
 * The displayed, stored, and cached translation remains Roman Hinglish as requested.
 * Any text that already contains Devanagari (e.g. ML Kit fallback or Hindi source)
 * is returned unchanged.
 */
object RomanToDevanagari {

    private val WORD_REGEX = Regex("""([A-Za-z]+(?:[''][A-Za-z]+)?|[^A-Za-z]+)""")

    // High-frequency Hinglish + common English loanwords (lowercased) -> accurate spoken Devanagari
    private val DICT: Map<String, String> = mapOf(
        // Pronouns & determiners
        "i" to "आई", "my" to "माय", "you" to "यू", "your" to "योर",
        "main" to "मैं", "mai" to "मैं", "mein" to "में", "me" to "में", "mujhe" to "मुझे",
        "mujhko" to "मुझको", "mera" to "मेरा", "meri" to "मेरी", "mere" to "मेरे",
        "hum" to "हम", "hume" to "हमें", "humein" to "हमें", "ham" to "हम",
        "hamara" to "हमारा", "hamari" to "हमारी", "hamare" to "हमारे",
        "tum" to "तुम", "tumhe" to "तुम्हें", "tumhein" to "तुम्हें", "tumhara" to "तुम्हारा",
        "tumhari" to "तुम्हारी", "tumhare" to "तुम्हारे", "tu" to "तू", "tujhe" to "तुझे",
        "tera" to "तेरा", "teri" to "तेरी", "tere" to "तेरे",
        "aap" to "आप", "aapko" to "आपको", "aapka" to "आपका", "aapki" to "आपकी", "aapke" to "आपके",
        "wo" to "वो", "woh" to "वो", "ve" to "वे", "unhe" to "उन्हें", "unhein" to "उन्हें",
        "unhone" to "उन्होंने", "unka" to "उनका", "unki" to "उनकी", "unke" to "उनके",
        "use" to "उसे", "usey" to "उसे", "usne" to "उसने", "usse" to "उससे", "usko" to "उसको",
        "uska" to "उसका", "uski" to "उसकी", "uske" to "उसके", "usmein" to "उसमें",
        "ye" to "ये", "yeh" to "ये", "yah" to "यह", "is" to "इस", "ise" to "इसे",
        "isko" to "इसको", "isne" to "इसने", "isse" to "इससे", "iska" to "इसका",
        "iski" to "इसकी", "iske" to "इसके", "isme" to "इसमें", "ismein" to "इसमें",
        "inhe" to "इन्हें", "inko" to "इनको", "inka" to "इनका", "inki" to "इनकी",
        "kisi" to "किसी", "kisiko" to "किसी को", "koi" to "कोई", "kuch" to "कुछ",
        "sab" to "सब", "sabhi" to "सभी", "sabko" to "सबको", "sabne" to "सबने",
        "apna" to "अपना", "apni" to "अपनी", "apne" to "अपने", "khud" to "खुद",
        "ek" to "एक", "do" to "दो", "teen" to "तीन", "char" to "चार", "paanch" to "पाँच",

        // Postpositions, conjunctions, particles
        "hai" to "है", "hain" to "हैं", "hun" to "हूँ", "hoon" to "हूँ", "ho" to "हो",
        "tha" to "था", "thi" to "थी", "the" to "थे", "thee" to "थी", "thin" to "थीं",
        "hoga" to "होगा", "hogi" to "होगी", "honge" to "होंगे",
        "ka" to "का", "ki" to "की", "ke" to "के", "ko" to "को", "se" to "से",
        "par" to "पर", "pe" to "पे", "tak" to "तक", "aur" to "और", "or" to "या",
        "ya" to "या", "lekin" to "लेकिन", "magar" to "मगर", "parantu" to "परंतु",
        "bhi" to "भी", "toh" to "तो", "to" to "तो", "hi" to "ही", "hee" to "ही",
        "nahi" to "नहीं", "nahin" to "नहीं", "nai" to "नहीं", "na" to "ना", "mat" to "मत",
        "haan" to "हाँ", "han" to "हाँ", "ji" to "जी", "bas" to "बस", "ab" to "अब",
        "abhi" to "अभी", "tab" to "तब", "jab" to "जब", "kab" to "कब", "kya" to "क्या",
        "kyun" to "क्यों", "kyon" to "क्यों", "kyunki" to "क्योंकि", "kaise" to "कैसे",
        "kaisa" to "कैसा", "kaisi" to "कैसी", "aisa" to "ऐसा", "aisi" to "ऐसी", "aise" to "ऐसे",
        "waisa" to "वैसा", "waisi" to "वैसी", "waise" to "वैसे", "jaisa" to "जैसा",
        "yahan" to "यहाँ", "yaha" to "यहाँ", "wahan" to "वहाँ", "waha" to "वहाँ",
        "kahan" to "कहाँ", "kaha" to "कहाँ", "jahan" to "जहाँ", "idhar" to "इधर", "udhar" to "उधर",
        "saath" to "साथ", "sath" to "साथ", "liye" to "लिए", "lie" to "लिए",
        "baad" to "बाद", "pehle" to "पहले", "pahle" to "पहले", "paas" to "पास",
        "andar" to "अंदर", "bahar" to "बाहर", "upar" to "ऊपर", "neeche" to "नीचे",
        "niche" to "नीचे", "aage" to "आगे", "peeche" to "पीछे", "saamne" to "सामने",
        "agar" to "अगर", "phir" to "फिर", "fir" to "फिर", "bahut" to "बहुत", "bohot" to "बहुत",
        "bohut" to "बहुत", "zyada" to "ज़्यादा", "jyada" to "ज़्यादा", "thoda" to "थोड़ा",
        "thodi" to "थोड़ी", "thode" to "थोड़े", "bilkul" to "बिल्कुल", "sirf" to "सिर्फ",
        "wala" to "वाला", "wali" to "वाली", "wale" to "वाले",

        // Common verbs & Hinglish words
        "kar" to "कर", "karo" to "करो", "karna" to "करना", "karni" to "करनी", "karne" to "करने",
        "karta" to "करता", "karti" to "करती", "karte" to "करते", "kiya" to "किया", "kiye" to "किये",
        "karke" to "करके", "karunga" to "करूँगा", "karungi" to "करूँगी", "karoge" to "करोगे",
        "karega" to "करेगा", "karegi" to "करेगी", "karenge" to "करेंगे",
        "raha" to "रहा", "rahi" to "रही", "rahe" to "रहे", "raho" to "रहो",
        "gaya" to "गया", "gayi" to "गई", "gaye" to "गए", "jaa" to "जा", "ja" to "जा",
        "jao" to "जाओ", "jana" to "जाना", "jaana" to "जाना", "jaata" to "जाता", "jaati" to "जाती",
        "jaate" to "जाते", "aaya" to "आया", "aayi" to "आई", "aaye" to "आए", "aao" to "आओ",
        "aana" to "आना", "aa" to "आ", "ata" to "आता", "aata" to "आता", "aati" to "आती",
        "dekh" to "देख", "dekho" to "देखो", "dekhna" to "देखना", "dekha" to "देखा", "dekhi" to "देखी",
        "sun" to "सुन", "suno" to "सुनो", "sunna" to "सुनना", "suna" to "सुना",
        "bol" to "बोल", "bolo" to "बोलो", "bolna" to "बोलना", "bola" to "बोला", "bolta" to "बोलता",
        "bata" to "बता", "batao" to "बताओ", "batana" to "बताना", "bataya" to "बताया",
        "bataunga" to "बताऊँगा", "bataungi" to "बताऊँगी", "batayega" to "बताएगा", "batayenge" to "बताएंगे",
        "samajh" to "समझ", "samjho" to "समझो", "samjha" to "समझा", "samjhi" to "समझी",
        "samajhna" to "समझना", "samajhta" to "समझता", "samajhti" to "समझती",
        "lag" to "लग", "laga" to "लगा", "lagi" to "लगी", "lage" to "लगे", "lagta" to "लगता",
        "le" to "ले", "lo" to "लो", "lena" to "लेना", "liya" to "लिया",
        "de" to "दे", "dena" to "देना", "diya" to "दिया", "deta" to "देता", "deti" to "देती",
        "mil" to "मिल", "mila" to "मिला", "mili" to "मिली", "mile" to "मिले", "milta" to "मिलता",
        "ruko" to "रुको", "ruk" to "रुक", "rukna" to "रुकना", "chalo" to "चलो", "chal" to "चल",
        "hua" to "हुआ", "hui" to "हुई", "hue" to "हुए", "hota" to "होता", "hoti" to "होती", "hote" to "होते",
        "rakho" to "रखो", "rakh" to "रख", "rakhna" to "रखना", "kholo" to "खोलो", "khol" to "खोल",
        "soch" to "सोच", "socho" to "सोचो", "socha" to "सोचा", "padta" to "पड़ता", "padti" to "पड़ती",
        "chahiye" to "चाहिए", "chahta" to "चाहता", "chahti" to "चाहती", "chahte" to "चाहते",
        "sak" to "सक", "sakta" to "सकता", "sakti" to "सकती", "sakte" to "सकते",
        "keh" to "कह", "kehna" to "कहना", "kehne" to "कहने", "kaha" to "कहा",
        "koshish" to "कोशिश", "mehnat" to "मेहनत", "duniya" to "दुनिया", "insaan" to "इंसान",
        "insan" to "इंसान", "aadmi" to "आदमी", "ladka" to "लड़का", "ladki" to "लड़की",
        "log" to "लोग", "dost" to "दोस्त", "dosto" to "दोस्तों", "doston" to "दोस्तों",
        "kahani" to "कहानी", "puri" to "पूरी", "poori" to "पूरी", "saari" to "सारी", "sari" to "सारी",
        "baat" to "बात", "bat" to "बात", "kaam" to "काम", "kam" to "कम", "roz" to "रोज़", "roj" to "रोज़",
        "har" to "हर", "din" to "दिन", "raat" to "रात", "aaj" to "आज", "kal" to "कल", "waqt" to "वक्त",
        "samay" to "समय", "jagah" to "जगह", "tarah" to "तरह", "cheez" to "चीज़", "chiz" to "चीज़",
        "shuru" to "शुरू", "khatam" to "ख़त्म", "achha" to "अच्छा", "accha" to "अच्छा", "acha" to "अच्छा",
        "achhi" to "अच्छी", "achi" to "अच्छी", "achhe" to "अच्छे", "bura" to "बुरा", "sahi" to "सही",
        "galat" to "गलत", "naya" to "नया", "nayi" to "नयी", "naye" to "नये", "purana" to "पुराना",
        "bada" to "बड़ा", "badi" to "बड़ी", "bade" to "बड़े", "chhota" to "छोटा", "chhoti" to "छोटी",
        "yaar" to "यार", "bhai" to "भाई", "dhyan" to "ध्यान", "dhyaan" to "ध्यान", "dhanyavad" to "धन्यवाद",
        "shukriya" to "शुक्रिया", "namaste" to "नमस्ते", "pata" to "पता", "lagta" to "लगता",
        "asli" to "असली", "zindagi" to "ज़िंदगी", "sabse" to "सबसे", "pehle" to "पहले",
        "pareshan" to "परेशान", "asaan" to "आसान", "mushkil" to "मुश्किल", "zaroor" to "ज़रूर",
        "zaruri" to "ज़रूरी", "shayad" to "शायद", "asman" to "आसमान", "dil" to "दिल",
        "aankh" to "आँख", "haath" to "हाथ", "ghar" to "घर", "paani" to "पानी", "khana" to "खाना",

        // Common English loanwords spoken in Hinglish
        "download" to "डाउनलोड", "upload" to "अपलोड", "video" to "वीडियो", "videos" to "वीडियोज़",
        "audio" to "ऑडियो", "channel" to "चैनल", "subscribe" to "सब्सक्राइब", "like" to "लाइक",
        "share" to "शेयर", "comment" to "कमेंट", "watch" to "वॉच", "friends" to "फ्रेंड्स",
        "friend" to "फ्रेंड", "story" to "स्टोरी", "world" to "वर्ल्ड", "person" to "पर्सन",
        "people" to "पीपल", "notice" to "नोटिस", "noticed" to "नोटिस्ड", "understand" to "अंडरस्टैंड",
        "trying" to "ट्राइंग", "try" to "ट्राई", "wait" to "वेट", "work" to "वर्क", "worked" to "वर्क्ड",
        "working" to "वर्किंग", "hard" to "हार्ड", "every" to "एवरी", "everyday" to "एवरीडे",
        "day" to "डे", "nobody" to "नोबडी", "someone" to "समवन", "everyone" to "एवरीवन",
        "whole" to "होल", "full" to "फुल", "tell" to "टेल", "say" to "से", "saying" to "सेइंग",
        "level" to "लेवल", "game" to "गेम", "games" to "गेम्स", "boss" to "बॉस",
        "difficult" to "डिफिकल्ट", "easy" to "ईज़ी", "defeat" to "डिफीट", "win" to "विन",
        "play" to "प्ले", "playing" to "प्लेइंग", "start" to "स्टार्ट", "stop" to "स्टॉप",
        "open" to "ओपन", "close" to "क्लोज़", "click" to "क्लिक", "tap" to "टैप",
        "button" to "बटन", "app" to "ऐप", "apps" to "ऐप्स", "phone" to "फोन", "mobile" to "मोबाइल",
        "computer" to "कंप्यूटर", "laptop" to "लैपटॉप", "internet" to "इंटरनेट", "online" to "ऑनलाइन",
        "offline" to "ऑफलाइन", "settings" to "सेटिंग्स", "setting" to "सेटिंग", "menu" to "मेनू",
        "update" to "अपडेट", "install" to "इंस्टॉल", "system" to "सिस्टम", "file" to "फाइल",
        "folder" to "फोल्डर", "save" to "सेव", "delete" to "डिलीट", "cancel" to "कैंसल",
        "restart" to "रीस्टार्ट", "sync" to "सिंक", "screen" to "स्क्रीन", "sound" to "साउंड",
        "voice" to "वॉइस", "music" to "म्यूज़िक", "time" to "टाइम", "today" to "टुडे",
        "tomorrow" to "टुमॉरो", "first" to "फर्स्ट", "next" to "नेक्स्ट", "last" to "लास्ट",
        "new" to "न्यू", "old" to "ओल्ड", "good" to "गुड", "great" to "ग्रेट", "awesome" to "ऑसम",
        "amazing" to "अमेज़िंग", "strong" to "स्ट्रॉन्ग", "health" to "हेल्थ", "potion" to "पोशन",
        "fight" to "फाइट", "thanks" to "थैंक्स", "thank" to "थैंक", "sorry" to "सॉरी",
        "please" to "प्लीज़", "welcome" to "वेलकम", "back" to "बैक", "hello" to "हेलो", "hi" to "हाय",
        "ok" to "ओके", "okay" to "ओके", "yes" to "येस", "no" to "नो", "really" to "रियली",
        "very" to "वेरी", "only" to "ओनली", "problem" to "प्रॉब्लम", "solution" to "सॉल्यूशन",
        "check" to "चेक", "use" to "यूज़", "free" to "फ्री", "fast" to "फास्ट", "slow" to "स्लो",
        "best" to "बेस्ट", "quality" to "क्वालिटी", "speed" to "स्पीड", "power" to "पावर",
        "life" to "लाइफ", "love" to "लव", "happy" to "हैप्पी", "sad" to "सैड", "angry" to "एंग्री",
        "focus" to "फोकस", "plan" to "प्लान", "idea" to "आइडिया", "team" to "टीम", "point" to "पॉइंट",
        "number" to "नंबर", "name" to "नेम", "part" to "पार्ट", "side" to "साइड", "right" to "राइट",
        "left" to "लेफ्ट", "real" to "रियल", "fake" to "फेक", "true" to "ट्रू", "actually" to "एक्चुअली",
        "basically" to "बेसिकली", "seriously" to "सीरियसली", "clearly" to "क्लियरली",
        "finally" to "फाइनली", "definitely" to "डेफिनेटली", "simple" to "सिंपल", "normal" to "नॉर्मल",
        "special" to "स्पेशल", "ready" to "रेडी", "done" to "डन", "help" to "हेल्प", "need" to "नीड",
        "want" to "वॉन्ट", "know" to "नो", "think" to "थिंक", "make" to "मेक", "feel" to "फील",
        "follow" to "फॉलो", "link" to "लिंक", "search" to "सर्च", "account" to "अकाउंट",
        "password" to "पासवर्ड", "camera" to "कैमरा", "photo" to "फोटो", "gallery" to "गैलरी",
        "movie" to "मूवी", "show" to "शो", "series" to "सीरीज़", "episode" to "एपिसोड",
        "bosses" to "बॉसेज़", "guys" to "गाइज़", "dude" to "ड्यूड", "bro" to "ब्रो",
        "school" to "स्कूल", "office" to "ऑफिस", "doctor" to "डॉक्टर", "train" to "ट्रेन",
        "market" to "मार्केट", "station" to "स्टेशन", "hospital" to "हॉस्पिटल",
        "college" to "कॉलेज", "class" to "क्लास", "teacher" to "टीचर", "student" to "स्टूडेंट",
        "kill" to "किल", "hit" to "हिट", "water" to "वाटर", "rest" to "रेस्ट",
        "night" to "नाइट", "morning" to "मॉर्निंग", "evening" to "ईवनिंग", "one" to "वन",
        "two" to "टू", "three" to "थ्री", "city" to "सिटी", "village" to "विलेज",
        "road" to "रोड", "bus" to "बस", "car" to "कार", "bike" to "बाइक",
        "ticket" to "टिकट", "hotel" to "होटल", "bank" to "बैंक", "police" to "पुलिस",
        "downloaded" to "डाउनलोड", "watched" to "वॉच्ड", "channel" to "चैनल",
        "subscribe" to "सब्सक्राइब", "comment" to "कमेंट", "share" to "शेयर"
    )

    private val CONS_DIGRAPHS = listOf(
        "chh" to "छ", "shh" to "ष", "ksh" to "क्ष", "gya" to "ज्ञ",
        "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ",
        "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ",
        "sh" to "श", "ng" to "ङ", "ny" to "ञ", "zh" to "ज़"
    )

    private val CONS_SINGLE = mapOf(
        'k' to "क", 'q' to "क", 'c' to "क", 'g' to "ग", 'j' to "ज", 'z' to "ज़",
        't' to "त", 'd' to "द", 'n' to "न", 'p' to "प", 'f' to "फ", 'b' to "ब",
        'm' to "म", 'y' to "य", 'r' to "र", 'l' to "ल", 'v' to "व", 'w' to "व",
        's' to "स", 'h' to "ह", 'x' to "क्स"
    )

    private val VOWEL_INDEP = listOf(
        "aa" to "आ", "ee" to "ई", "ii" to "ई", "oo" to "ऊ", "uu" to "ऊ",
        "ai" to "ऐ", "ay" to "ए", "au" to "औ", "ou" to "औ", "ei" to "ए",
        "a" to "अ", "e" to "ए", "i" to "इ", "o" to "ओ", "u" to "उ"
    )

    private val VOWEL_MATRA = listOf(
        "aa" to "ा", "ee" to "ी", "ii" to "ी", "oo" to "ू", "uu" to "ू",
        "ai" to "ै", "au" to "ौ", "ou" to "ौ", "ei" to "े",
        "a" to "", "e" to "े", "i" to "ि", "o" to "ो", "u" to "ु"
    )

    fun containsDevanagari(text: String): Boolean = text.any { it in '\u0900'..'\u097F' }

    /**
     * Converts Roman Hinglish OR embedded English words inside mixed Hindi+English text
     * into Devanagari right before neural Hindi TTS synthesis (Piper / Kokoro / Supertonic).
     * Existing Devanagari text, numbers, and punctuation are left untouched.
     */
    fun transliterate(input: String): String {
        if (input.isBlank() || input.none { it in 'a'..'z' || it in 'A'..'Z' }) return input
        val out = StringBuilder(input.length * 2)
        for (match in WORD_REGEX.findAll(input)) {
            val token = match.value
            if (token.first() in 'a'..'z' || token.first() in 'A'..'Z') {
                out.append(convertWord(token))
            } else {
                out.append(token)
            }
        }
        return out.toString()
    }

    private fun convertWord(raw: String): String {
        val lower = raw.lowercase()
        DICT[lower]?.let { return it }

        // Handle simple English contractions / apostrophes
        if (lower.contains('\'')) {
            val base = lower.substringBefore('\'')
            DICT[base]?.let { return it }
        }

        // Handle simple plural "-s" if base word is in dictionary (e.g. "levels" -> "लेवल्स")
        if (lower.length > 3 && lower.endsWith('s')) {
            val singular = lower.dropLast(1)
            DICT[singular]?.let { return it + "्स" }
        }

        return phoneticConvert(lower)
    }

    private fun phoneticConvert(word: String): String {
        val sb = StringBuilder(word.length * 2)
        var i = 0
        var prevWasConsonant = false

        while (i < word.length) {
            // Try vowel sequence first
            val vowelMatch = if (prevWasConsonant) {
                VOWEL_MATRA.firstOrNull { (k, _) -> word.startsWith(k, i) }
            } else {
                VOWEL_INDEP.firstOrNull { (k, _) -> word.startsWith(k, i) }
            }
            if (vowelMatch != null) {
                val (key, dev) = vowelMatch
                // Final "i" in Hindi sounds slightly longer (ी), e.g. "karani" -> "करनी"
                val finalDev = if (prevWasConsonant && key == "i" && i + key.length == word.length) "ी" else dev
                sb.append(finalDev)
                i += key.length
                prevWasConsonant = false
                continue
            }

            // Try consonant digraphs
            val diMatch = CONS_DIGRAPHS.firstOrNull { (k, _) -> word.startsWith(k, i) }
            if (diMatch != null) {
                if (prevWasConsonant) sb.append('्')
                sb.append(diMatch.second)
                i += diMatch.first.length
                prevWasConsonant = true
                continue
            }

            // Try single consonant
            val ch = word[i]
            val cDev = CONS_SINGLE[ch]
            if (cDev != null) {
                // Collapse doubled consonants (e.g. "tt" -> "त", "ll" -> "ल") cleanly for TTS
                if (i + 1 < word.length && word[i + 1] == ch && ch != 'r') {
                    if (prevWasConsonant) sb.append('्')
                    sb.append(cDev)
                    i += 2
                    prevWasConsonant = true
                    continue
                }
                // Nasal 'n' before a consonant often becomes anusvara (ं)
                if (ch == 'n' && prevWasConsonant.not() && i + 1 < word.length && word[i + 1] in "kgcjtdpb") {
                    sb.append('ं')
                    i++
                    prevWasConsonant = false
                    continue
                }
                if (prevWasConsonant) sb.append('्')
                sb.append(cDev)
                i++
                prevWasConsonant = true
                continue
            }

            sb.append(ch)
            i++
            prevWasConsonant = false
        }
        return sb.toString()
    }
}
