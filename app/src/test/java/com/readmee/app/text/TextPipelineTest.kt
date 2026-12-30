package com.readmee.app.text

import com.readmee.app.tts.TextChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPipelineTest {

    @Test
    fun `wrapped lines and hyphenation become clean paragraphs`() {
        val lines = listOf(
            "It was a bright cold day in April, and the clocks were",
            "striking thirteen. Winston Smith, his chin nuzzled into his",
            "breast in an effort to escape the vile wind, slip-",
            "ped quickly through the glass doors.",
            "",
            "The hallway smelt of boiled cabbage and old rag mats.",
        )
        val text = TextCleaner.toParagraphs(lines)
        val paragraphs = text.split("\n\n")
        assertEquals(2, paragraphs.size)
        assertTrue(paragraphs[0].contains("clocks were striking thirteen"))
        assertTrue(paragraphs[0].contains("slipped quickly"))
        assertFalse(text.contains("slip- "))
    }

    @Test
    fun `running headers and page numbers are removed`() {
        val words = listOf("apple", "river", "stone", "cloud", "ember", "maple")
        val pages = (1..6).map { n ->
            listOf("THE GREAT NOVEL", "Body text about the ${words[n - 1]} continues here.", "$n")
        }
        val cleaned = TextCleaner.stripPageFurniture(pages)
        cleaned.forEach { lines ->
            assertEquals(1, lines.size)
            assertTrue(lines[0].startsWith("Body text"))
        }
    }

    @Test
    fun `chunks cover the text, respect paragraphs and keep abbreviations together`() {
        val content = "Mr. Smith went to Washington. He met Dr. Jones there.\n\n" +
            "A second paragraph begins here! Does it end? Yes."
        val chunks = TextChunker.chunk(content)
        assertTrue(chunks.isNotEmpty())
        // No chunk spans two paragraphs.
        val paragraphs = TextChunker.paragraphs(content)
        chunks.forEach { c ->
            val p = paragraphs[c.paragraph]
            assertTrue(c.start >= p.start && c.end <= p.end)
        }
        // Offsets point at the right text.
        chunks.forEach { c -> assertEquals(c.text, TextCleaner.forSpeech(content.substring(c.start, c.end))) }
        assertTrue(chunks.none { it.text == "Mr." || it.text.endsWith("Dr.") })
    }

    @Test
    fun `very long sentences are split under the limit`() {
        val sentence = (1..120).joinToString(", ") { "word$it" } + "."
        val chunks = TextChunker.chunk(sentence)
        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue("chunk too long: ${it.text.length}", it.end - it.start <= 320) }
        assertEquals(sentence.length, chunks.last().end)
    }

    @Test
    fun `cjk sentences split without spaces`() {
        val chunks = TextChunker.chunk("今天天气很好。我们去公园吧！你觉得怎么样？")
        assertEquals(1, chunks.size) // short: grouped into one passage
        assertTrue(chunks[0].text.startsWith("今天"))
    }

    @Test
    fun `language detection covers several scripts and latin languages`() {
        assertEquals(
            "en",
            LanguageDetector.detect(
                "The quick brown fox jumps over the lazy dog and it was the best of times, it was the worst of times, and that is all there is to it for the time being.",
            ),
        )
        assertEquals(
            "es",
            LanguageDetector.detect(
                "El perro de la casa es muy grande y los niños que viven en la ciudad lo quieren mucho para jugar con una pelota en el parque del barrio.",
            ),
        )
        assertEquals(
            "de",
            LanguageDetector.detect(
                "Der Hund ist nicht groß, aber die Kinder spielen mit dem Ball auf der Straße und das ist eine schöne Sache, die sich zu sehen lohnt mit den Eltern.",
            ),
        )
        assertEquals("bn", LanguageDetector.detect("আমার সোনার বাংলা, আমি তোমায় ভালোবাসি। চিরদিন তোমার আকাশ, তোমার বাতাস"))
        assertEquals(
            "bg",
            LanguageDetector.detect(
                "Някъде далеч в планината живееше старец, който всеки ден ходеше до реката и събираше камъни за своята къща.",
            ),
        )
        assertEquals(
            "ru",
            LanguageDetector.detect("Где-то далеко в горах жил старик, который каждый день ходил к реке и собирал камни для своего дома."),
        )
        // Swahili is not a voice language: the detector never returns it.
        assertEquals(
            "en",
            LanguageDetector.detect(
                "Watoto wa shule walikuwa wanacheza mpira katika uwanja na walimu wao walikuwa wanaangalia kwa furaha sana leo hii.",
            ),
        )
        assertTrue(LanguageDetector.isUnspeakable("bn"))
        assertFalse(LanguageDetector.isUnspeakable("ru"))
    }

    @Test
    fun bookLanguageAcceptsOnlyVoiceLanguages() {
        val english =
            "The quick brown fox jumps over the lazy dog and it was the best of times, " +
                "it was the worst of times, and that is all there is to it."
        assertEquals("en", LanguageDetector.bookLanguage(english, null))
        assertEquals("de", LanguageDetector.bookLanguage("Kurz.", "de-DE"))
        assertEquals("en", LanguageDetector.bookLanguage("Short.", null))
        // Bengali text, and a declared language the voices don't speak, are both refused.
        val bengali = runCatching { LanguageDetector.bookLanguage("আমার সোনার বাংলা, আমি তোমায় ভালোবাসি। চিরদিন তোমার আকাশ", "bn") }
        assertTrue(bengali.exceptionOrNull() is com.readmee.app.pdf.UnsupportedLanguageException)
        val swahili = runCatching { LanguageDetector.bookLanguage("Watoto wa shule walikuwa wanacheza mpira.", "sw") }
        assertTrue(swahili.exceptionOrNull() is com.readmee.app.pdf.UnsupportedLanguageException)
        assertEquals("ja", LanguageDetector.detect("これは日本語の文章です。今日はとても良い天気ですね。"))
        assertEquals("ru", LanguageDetector.detect("Это предложение написано на русском языке для проверки."))
        assertEquals("ar", LanguageDetector.detect("هذه جملة مكتوبة باللغة العربية للاختبار فقط"))
    }

    @Test
    fun `normalize is idempotent and upgrades raw text`() {
        val raw = "First line of a para-\ngraph that wraps\nacross lines.\n\nSecond paragraph."
        val once = TextCleaner.normalizeChapter(raw)
        assertEquals(once, TextCleaner.normalizeChapter(once))
        assertTrue(once.startsWith("First line of a paragraph that wraps across lines."))
    }

    @Test
    fun `metadata titles are cleaned`() {
        assertEquals("Quarterly report", TextCleaner.cleanTitle("Microsoft Word - Quarterly_report.docx"))
        assertEquals(null, TextCleaner.cleanTitle("untitled"))
        assertEquals(null, TextCleaner.cleanTitle("  "))
    }
}
