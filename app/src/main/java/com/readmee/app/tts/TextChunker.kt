package com.readmee.app.tts

import com.readmee.app.text.TextCleaner

/** A speakable passage: [start, end) character range in the chapter content. */
data class TextChunk(val start: Int, val end: Int, val paragraph: Int, val text: String)

/** A paragraph of chapter text with its range in the chapter content. */
data class Paragraph(val index: Int, val start: Int, val end: Int)

/**
 * Splits chapter text into short, sentence-aligned passages for synthesis.
 *
 * Passages never cross paragraph boundaries, so the reader can highlight the
 * exact sentence being spoken. Pure Kotlin — unit-testable.
 */
object TextChunker {

    private const val TARGET_CHARS = 160
    private const val MAX_CHARS = 320

    private val sentenceBoundary = Regex("""(?<=[.!?…])["”’»)\]]*\s+|(?<=[。！？])""")
    private val abbreviations = setOf(
        "mr", "mrs", "ms", "dr", "prof", "st", "vs", "etc", "e.g", "i.e", "fig", "no", "vol",
        "pp", "jr", "sr", "inc", "ltd", "co", "cf", "al", "approx", "dept", "est", "u.s",
    )

    fun paragraphs(content: String): List<Paragraph> {
        val result = mutableListOf<Paragraph>()
        var start = 0
        var index = 0
        while (start < content.length) {
            var end = content.indexOf("\n\n", start)
            if (end < 0) end = content.length
            if (content.substring(start, end).isNotBlank()) {
                result += Paragraph(index++, start, end)
            }
            start = end + 2
        }
        return result
    }

    fun chunk(content: String): List<TextChunk> {
        val chunks = mutableListOf<TextChunk>()
        for (para in paragraphs(content)) {
            val sentences = sentenceRanges(content, para.start, para.end)
            var groupStart = -1
            var groupEnd = -1
            for ((s, e) in sentences) {
                if (groupStart < 0) {
                    groupStart = s
                    groupEnd = e
                } else if (e - groupStart <= TARGET_CHARS) {
                    groupEnd = e
                } else {
                    emit(content, groupStart, groupEnd, para.index, chunks)
                    groupStart = s
                    groupEnd = e
                }
            }
            if (groupStart >= 0) emit(content, groupStart, groupEnd, para.index, chunks)
        }
        return chunks
    }

    private fun emit(content: String, start: Int, end: Int, paragraph: Int, out: MutableList<TextChunk>) {
        var s = start
        while (s < end) {
            var e = end
            if (e - s > MAX_CHARS) e = splitPoint(content, s, s + MAX_CHARS)
            val text = TextCleaner.forSpeech(content.substring(s, e))
            if (text.any { it.isLetterOrDigit() }) out += TextChunk(s, e, paragraph, text)
            s = e
            while (s < end && content[s].isWhitespace()) s++
        }
    }

    /** Best place to break an over-long sentence: after a clause mark, else at a space. */
    private fun splitPoint(content: String, start: Int, limit: Int): Int {
        val window = content.substring(start, limit)
        val minimum = (limit - start) / 2
        for (marks in listOf(listOf("; ", ": ", "; "), listOf(", ", "、", "，"))) {
            val idx = marks.maxOf { window.lastIndexOf(it) }
            if (idx >= minimum) return start + idx + 1
        }
        val space = window.lastIndexOf(' ')
        return if (space >= minimum) start + space + 1 else limit
    }

    private fun sentenceRanges(content: String, start: Int, end: Int): List<Pair<Int, Int>> {
        val text = content.substring(start, end)
        val ranges = mutableListOf<Pair<Int, Int>>()
        var cursor = 0
        for (match in sentenceBoundary.findAll(text)) {
            val boundary = match.range.first
            if (boundary <= cursor) continue
            if (isAbbreviation(text, boundary)) continue
            val sentenceEnd = match.range.last + 1
            ranges += (start + cursor) to (start + trimEnd(text, cursor, sentenceEnd))
            cursor = sentenceEnd
        }
        if (cursor < text.length) ranges += (start + cursor) to (start + trimEnd(text, cursor, text.length))
        return ranges.filter { it.second > it.first }
    }

    private fun trimEnd(text: String, from: Int, to: Int): Int {
        var e = to
        while (e > from && text[e - 1].isWhitespace()) e--
        return e
    }

    private fun isAbbreviation(text: String, boundary: Int): Boolean {
        // boundary is just after the punctuation; look at the word before it.
        var i = boundary - 1
        while (i >= 0 && text[i] in "\"”’»)]") i--
        if (i < 0 || text[i] != '.') return false
        val wordEnd = i
        var j = wordEnd - 1
        while (j >= 0 && (text[j].isLetter() || text[j] == '.')) j--
        val word = text.substring(j + 1, wordEnd).lowercase()
        if (word.length == 1 && word[0].isLetter()) return true // initials: "J. R. R."
        return word in abbreviations
    }
}
