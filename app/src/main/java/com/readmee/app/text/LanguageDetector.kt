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
        "no" to setOf("og", "i", "det", "er", "som", "til", "på", "en", "av", "for", "med", "ikke", "har", "jeg"),
        "fi" to setOf("ja", "on", "ei", "että", "se", "oli", "hän", "mutta", "kun", "niin", "ovat", "myös", "tai"),
        "cs" to setOf("a", "se", "na", "je", "že", "v", "to", "s", "z", "do", "jsou", "jako", "ale", "pro"),
        "ro" to setOf("și", "în", "de", "la", "cu", "a", "nu", "este", "pe", "o", "un", "care", "mai", "din"),
        "hu" to setOf("a", "az", "és", "hogy", "nem", "is", "egy", "van", "meg", "már", "csak", "de", "ez"),
        "vi" to setOf("và", "của", "là", "có", "không", "được", "những", "một", "các", "trong", "người", "cho"),
        "id" to setOf("yang", "dan", "di", "ini", "itu", "dengan", "untuk", "tidak", "dari", "dalam", "akan", "pada"),
        "tl" to setOf("ang", "ng", "sa", "na", "at", "mga", "ay", "hindi", "ko", "siya", "niya", "ito"),
        "sw" to setOf("na", "ya", "wa", "kwa", "ni", "za", "katika", "la", "kuwa", "hiyo", "lakini", "sana"),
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
        // Malay and Indonesian share most function words; prefer Indonesian.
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
            Script.CYRILLIC -> if (text.count { it in "іїєґІЇЄҐ" } > 3) "uk" else "ru"
            else -> best.code
        }
    }

    private enum class Script(val code: String) {
        BENGALI("bn"), DEVANAGARI("hi"), ARABIC("ar"), CYRILLIC("ru"), GREEK("el"),
        THAI("th"), HANGUL("ko"), KANA("ja"), HAN("zh"),
    }

    private fun scriptOf(ch: Char): Script? = when (Character.UnicodeBlock.of(ch)) {
        Character.UnicodeBlock.BENGALI -> Script.BENGALI
        Character.UnicodeBlock.DEVANAGARI -> Script.DEVANAGARI
        Character.UnicodeBlock.ARABIC, Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B -> Script.ARABIC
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
}
