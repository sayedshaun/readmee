package com.readmee.app.data.model

/**
 * Domain models - pure Kotlin, no Android dependencies.
 */

data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val filePath: String,
    val fileSize: Long,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val progress: Float = 0f,
    /** ISO language code used for synthesis; empty when not yet detected. */
    val language: String = "",
    val coverPath: String? = null,
    val totalChars: Long = 0,
    val chapterCount: Int = 0,
)

data class Chapter(
    val id: String,
    val bookId: String,
    val title: String,
    val pageNumber: Int,
    val content: String,
)

data class PlaybackPosition(
    val bookId: String,
    val chapterId: String,
    /** Character offset of the current passage inside the chapter's content. */
    val characterOffset: Int,
    val percentage: Float,
    val updatedAt: Long,
)

/** Supertonic 3 ships ten preset speakers. */
enum class TtsVoice(val id: Int, val displayName: String, val isFemale: Boolean) {
    F1(0, "Ava", true),
    F2(1, "Bella", true),
    F3(2, "Clara", true),
    F4(3, "Daisy", true),
    F5(4, "Emma", true),
    M1(5, "Adam", false),
    M2(6, "Ben", false),
    M3(7, "Caleb", false),
    M4(8, "Daniel", false),
    M5(9, "Ethan", false);

    val description: String get() = if (isFemale) "Female voice" else "Male voice"

    companion object {
        fun fromId(id: Int): TtsVoice = entries.find { it.id == id } ?: F1
    }
}

object PlaybackSpeeds {
    val presets = listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.75f, 2.0f)
    const val MIN = 0.5f
    const val MAX = 3.0f

    fun label(speed: Float): String {
        val rounded = (speed * 100).toInt() / 100f
        val text = if (rounded % 1f == 0f) rounded.toInt().toString()
        else rounded.toString().trimEnd('0').trimEnd('.')
        return "${text}×"
    }
}

/** Languages supported by Supertonic 3. */
enum class TtsLanguage(val code: String, val displayName: String, val nativeName: String) {
    ENGLISH("en", "English", "English"),
    SPANISH("es", "Spanish", "Español"),
    FRENCH("fr", "French", "Français"),
    GERMAN("de", "German", "Deutsch"),
    ITALIAN("it", "Italian", "Italiano"),
    PORTUGUESE("pt", "Portuguese", "Português"),
    CHINESE("zh", "Chinese", "中文"),
    JAPANESE("ja", "Japanese", "日本語"),
    KOREAN("ko", "Korean", "한국어"),
    RUSSIAN("ru", "Russian", "Русский"),
    ARABIC("ar", "Arabic", "العربية"),
    HINDI("hi", "Hindi", "हिन्दी"),
    BENGALI("bn", "Bengali", "বাংলা"),
    TURKISH("tr", "Turkish", "Türkçe"),
    DUTCH("nl", "Dutch", "Nederlands"),
    POLISH("pl", "Polish", "Polski"),
    UKRAINIAN("uk", "Ukrainian", "Українська"),
    GREEK("el", "Greek", "Ελληνικά"),
    CZECH("cs", "Czech", "Čeština"),
    ROMANIAN("ro", "Romanian", "Română"),
    HUNGARIAN("hu", "Hungarian", "Magyar"),
    FINNISH("fi", "Finnish", "Suomi"),
    SWEDISH("sv", "Swedish", "Svenska"),
    DANISH("da", "Danish", "Dansk"),
    NORWEGIAN("no", "Norwegian", "Norsk"),
    THAI("th", "Thai", "ไทย"),
    VIETNAMESE("vi", "Vietnamese", "Tiếng Việt"),
    INDONESIAN("id", "Indonesian", "Bahasa Indonesia"),
    MALAY("ms", "Malay", "Bahasa Melayu"),
    TAGALOG("tl", "Tagalog", "Tagalog"),
    SWAHILI("sw", "Swahili", "Kiswahili");

    companion object {
        fun fromCode(code: String): TtsLanguage = entries.find { it.code == code } ?: ENGLISH
        fun fromCodeOrNull(code: String?): TtsLanguage? = entries.find { it.code == code }
    }
}
