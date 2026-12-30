package com.readmee.app.text

import com.readmee.app.data.model.TtsLanguage

/**
 * Lightweight, offline language guess for a book's text.
 *
 * Non-Latin scripts are identified by Unicode block; Latin-script languages by
 * the frequency of their most common function words. Only returns languages
 * the TTS model supports; falls back to [fallback] when unsure.
 */
object LanguageDetector {

    private val stopwords: Map<String, Set<String>> = mapOf(
        "en" to setOf("the", "and", "of", "to", "is", "in", "that", "it", "was", "for", "with", "as", "this", "are", "be"),
        "es" to setOf("el", "la", "de", "que", "y", "en", "los", "se", "del", "las", "por", "un", "una", "para", "con", "es"),
        "fr" to setOf("le", "la", "les", "de", "et", "des", "est", "que", "une", "dans", "pour", "qui", "pas", "du", "sur", "au"),
        "de" to setOf("der", "die", "und", "das", "ist", "nicht", "ein", "zu", "den", "mit", "sich", "des", "auf", "eine", "dem"),
        "it" to setOf("il", "di", "che", "la", "e", "per", "un", "non", "una", "del", "della", "sono", "con", "gli", "le"),
        "pt" to setOf("o", "de", "que", "e", "do", "da", "em", "um", "para", "com", "não", "uma", "os", "no", "na", "se"),
        "nl" to setOf("de", "het", "een", "en", "van", "is", "dat", "niet", "op", "te", "zijn", "voor", "met", "die", "ik"),
        "pl" to setOf("i", "w", "nie", "na", "się", "z", "jest", "do", "że", "to", "o", "jak", "ale", "po", "co"),
        "tr" to setOf("ve", "bir", "bu", "da", "de", "için", "ile", "çok", "ne", "gibi", "daha", "olarak", "ama", "her"),
        "sv" to setOf("och", "att", "det", "som", "en", "på", "är", "av", "för", "med", "till", "den", "inte", "har"),
        "da" to setOf("og", "at", "det", "er", "en", "til", "på", "som", "med", "af", "for", "ikke", "der", "den"),
        "fi" to setOf("ja", "on", "ei", "että", "se", "oli", "hän", "mutta", "kun", "niin", "ovat", "myös", "tai"),
        "cs" to setOf("a", "se", "na", "je", "že", "v", "to", "s", "z", "do", "jsou", "jako", "ale", "pro"),
        "ro" to setOf("și", "în", "de", "la", "cu", "a", "nu", "este", "pe", "o", "un", "care", "mai", "din"),
        "hr" to setOf("i", "je", "u", "se", "na", "da", "su", "za", "od", "koji", "ali", "kao", "što", "nije", "bio"),
        "sl" to setOf("in", "je", "v", "se", "na", "da", "za", "so", "ki", "pa", "ne", "tudi", "bi", "kot", "ali"),
        "sk" to setOf("a", "je", "sa", "na", "v", "že", "to", "nie", "som", "aj", "ako", "ale", "pre", "by", "bol"),
        "et" to setOf("ja", "on", "ei", "et", "see", "ka", "oli", "kui", "mis", "aga", "ta", "nii", "veel", "siis"),
        "lt" to setOf("ir", "kad", "yra", "į", "su", "tai", "bet", "ne", "kaip", "buvo", "jis", "jo", "iš", "dar"),
        "lv" to setOf("un", "ir", "ka", "uz", "ar", "no", "par", "bet", "kā", "arī", "tas", "bija", "lai", "vai"),
        "hu" to setOf("a", "az", "és", "hogy", "nem", "is", "egy", "van", "meg", "már", "csak", "de", "ez"),
        "vi" to setOf("và", "của", "là", "có", "không", "được", "những", "một", "các", "trong", "người", "cho"),
        "id" to setOf("yang", "dan", "di", "ini", "itu", "dengan", "untuk", "tidak", "dari", "dalam", "akan", "pada"),
    )

    private val wordRegex = Regex("""\p{L}+""")

    fun detect(text: String, fallback: String = "en"): String {
        val sample = if (text.length > 20_000) text.substring(0, 20_000) else text
        scriptLanguage(sample)?.let { return it }

        val words = wordRegex.findAll(sample.lowercase()).map { it.value }.take(4000).toList()
        if (words.size < 20) return fallback
        val scores = stopwords.mapValues { (_, set) -> words.count { it in set } }
        val best = scores.maxByOrNull { it.value } ?: return fallback
        if (best.value < words.size * 0.04) return fallback
        return best.key
    }

    private fun scriptLanguage(text: String): String? {
        val counts = IntArray(Script.entries.size)
        var letters = 0
        for (ch in text) {
            if (!Character.isLetter(ch)) continue
            letters++
            val script = scriptOf(ch) ?: continue
            counts[script.ordinal]++
        }
        if (letters == 0) return null
        // Japanese text mixes kana with Han characters.
        val kana = counts[Script.KANA.ordinal]
        if (kana > letters * 0.05) return "ja"
        val best = Script.entries.maxByOrNull { counts[it.ordinal] } ?: return null
        if (counts[best.ordinal] < letters * 0.3) return null
        return when (best) {
            Script.CYRILLIC -> when {
                text.count { it in "іїєґІЇЄҐ" } > 3 -> "uk"

                // Bulgarian writes ъ as a vowel and has no ы or э.
                text.count { it == 'ъ' } > letters * 0.01 && text.none { it in "ыэЫЭ" } -> "bg"

                else -> "ru"
            }

            else -> best.code
        }
    }

    private enum class Script(val code: String) {
        BENGALI("bn"),
        DEVANAGARI("hi"),
        ARABIC("ar"),
        CYRILLIC("ru"),
        GREEK("el"),
        THAI("th"),
        HANGUL("ko"),
        KANA("ja"),
        HAN("zh"),
    }

    private fun scriptOf(ch: Char): Script? = when (Character.UnicodeBlock.of(ch)) {
        Character.UnicodeBlock.BENGALI -> Script.BENGALI

        Character.UnicodeBlock.DEVANAGARI -> Script.DEVANAGARI

        Character.UnicodeBlock.ARABIC, Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
        -> Script.ARABIC

        Character.UnicodeBlock.CYRILLIC -> Script.CYRILLIC

        Character.UnicodeBlock.GREEK -> Script.GREEK

        Character.UnicodeBlock.THAI -> Script.THAI

        Character.UnicodeBlock.HANGUL_SYLLABLES, Character.UnicodeBlock.HANGUL_JAMO -> Script.HANGUL

        Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> Script.KANA

        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> Script.HAN

        else -> null
    }

    /** Approximate speaking rate in characters per second at 1× (used for time estimates). */
    fun charsPerSecond(language: String): Float = when (language) {
        "zh", "ja" -> 5f
        "ko" -> 7f
        "th" -> 12f
        else -> 15f
    }

    fun isSupported(code: String) = TtsLanguage.fromCodeOrNull(code) != null

    /**
     * The voice language for a book, from its text and (for EPUBs) its declared language.
     * Throws [com.readmee.app.pdf.UnsupportedLanguageException] when the book is clearly in a
     * language the voices can't speak.
     */
    fun bookLanguage(text: String, declared: String?): String {
        val detected = detect(text, fallback = "")
        if (detected.isNotEmpty() && !isSupported(detected)) {
            throw com.readmee.app.pdf.UnsupportedLanguageException(detected)
        }
        val meta = declared?.lowercase()?.substringBefore('-')?.takeIf { it.length in 2..3 }
        return when {
            meta != null && isSupported(meta) -> meta

            detected.isNotEmpty() -> detected

            meta != null && meta !in setOf("und", "mul", "zxx", "mis") &&
                java.util.Locale.forLanguageTag(meta).displayLanguage.let { it.isNotEmpty() && it != meta } ->
                throw com.readmee.app.pdf.UnsupportedLanguageException(meta)

            else -> "en"
        }
    }

    /**
     * True for languages written in a script no voice can pronounce (Bengali, Chinese, Thai).
     * Unsupported Latin-script languages are still read, with the English voice.
     */
    fun isUnspeakable(code: String) = !isSupported(code) && code in Script.entries.map { it.code }
}
