package com.readmee.app.text

/**
 * Turns raw PDF text (hard line breaks, hyphenation, running headers, page
 * numbers) into clean paragraphs separated by blank lines — pleasant to read
 * on screen and natural to listen to.
 */
object TextCleaner {

    private val pageNumberLine = Regex(
        """^\s*(?:(?:page|p\.|seite|página|pagina|страница)\s*)?(?:\d{1,4}|[ivxlcdm]{1,7})(?:\s*(?:of|/|von|de)\s*\d{1,4})?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val bulletStart = Regex("""^\s*(?:[•▪◦●■□\-–—*]|\d{1,3}[.)])\s+""")
    private val sentenceEnd = Regex("""[.!?…。！？:;"”’»)\]]$""")

    /**
     * Removes lines that repeat at the top or bottom of many pages
     * (running titles, footers) and bare page numbers.
     */
    fun stripPageFurniture(pages: List<List<String>>): List<List<String>> {
        if (pages.isEmpty()) return pages
        val edgeCounts = HashMap<String, Int>()
        for (lines in pages) {
            val nonBlank = lines.filter { it.isNotBlank() }
            val edges = (nonBlank.take(2) + nonBlank.takeLast(2))
                .filter { it.trim().length <= 90 } // body lines are not furniture
                .map(::normalizeEdge).toSet()
            edges.forEach { edgeCounts[it] = (edgeCounts[it] ?: 0) + 1 }
        }
        val threshold = maxOf(3, (pages.size * 0.4f).toInt())
        val repeated = edgeCounts.filter { it.value >= threshold && it.key.length > 1 }.keys

        return pages.map { lines ->
            val nonBlankIdx = lines.indices.filter { lines[it].isNotBlank() }
            val edgeIdx = (nonBlankIdx.take(2) + nonBlankIdx.takeLast(2)).toSet()
            lines.filterIndexed { i, line ->
                when {
                    pageNumberLine.matches(line) && (i in edgeIdx || line.trim().length <= 4) -> false
                    i in edgeIdx && normalizeEdge(line) in repeated -> false
                    else -> true
                }
            }
        }
    }

    private fun normalizeEdge(line: String) = line.trim().lowercase().replace(Regex("""\d+"""), "#").replace(Regex("""\s+"""), " ")

    /** Joins wrapped lines into paragraphs; paragraphs are separated by "\n\n". */
    fun toParagraphs(lines: List<String>): String {
        val trimmed = lines.map { it.trim().replace(' ', ' ') }
        val lengths = trimmed.filter { it.isNotEmpty() }.map { it.length }.sorted()
        val typical = if (lengths.isEmpty()) 60 else lengths[(lengths.size * 0.8f).toInt().coerceAtMost(lengths.size - 1)]

        val paragraphs = mutableListOf<String>()
        val current = StringBuilder()
        var prevLine = ""

        fun flush() {
            val p = current.toString().replace(Regex("""[ \t]+"""), " ").trim()
            if (p.isNotEmpty()) paragraphs += p
            current.setLength(0)
            prevLine = ""
        }

        for (line in trimmed) {
            if (line.isEmpty()) {
                // A blank line ends a paragraph if the text before it looks finished
                // (or is short, like a heading); otherwise it is layout noise.
                if (current.isNotEmpty() &&
                    (sentenceEnd.containsMatchIn(prevLine) || prevLine.length < typical * 0.6f)
                ) {
                    flush()
                }
                continue
            }
            if (current.isEmpty()) {
                current.append(line)
                prevLine = line
                continue
            }
            val shortFinishedLine = sentenceEnd.containsMatchIn(prevLine) && prevLine.length < typical * 0.72f
            val startsList = bulletStart.containsMatchIn(line)
            if (shortFinishedLine || startsList) {
                flush()
                current.append(line)
                prevLine = line
                continue
            }
            val last = current.last()
            val first = line.first()
            when {
                last == '-' && current.length > 1 && current[current.length - 2].isLetter() && first.isLowerCase() -> {
                    current.setLength(current.length - 1)
                    current.append(line)
                }

                last == '­' -> {
                    current.setLength(current.length - 1)
                    current.append(line)
                }

                isCjk(last) && isCjk(first) -> current.append(line)

                else -> current.append(' ').append(line)
            }
            prevLine = line
        }
        flush()
        return paragraphs.joinToString("\n\n")
    }

    /**
     * Normalizes stored chapter text. Idempotent; also upgrades books imported
     * by older versions, whose text still has raw line breaks.
     */
    fun normalizeChapter(content: String): String {
        if (content.contains("\n\n") && !content.contains(Regex("""[^\n]\n[^\n]"""))) return content.trim()
        return toParagraphs(content.split('\n'))
    }

    /** Text handed to the speech engine: strips symbols that would be read literally. */
    fun forSpeech(text: String): String = text.replace(Regex("""[•▪◦●■□|_~^]+"""), " ")
        .replace(Regex("""\.{3,}"""), "…")
        .replace(Regex("""\s+"""), " ")
        .trim()

    fun isCjk(c: Char): Boolean {
        val block = Character.UnicodeBlock.of(c)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
            block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
    }

    /** A readable title from a file name: "the-time_machine.epub" → "The time machine". */
    fun titleFromFileName(name: String?): String? {
        var t = cleanTitle(name) ?: return null
        if (' ' !in t && ('-' in t || '.' in t)) t = t.replace(Regex("""[-.]+"""), " ").trim()
        if (t == t.lowercase()) t = t.replaceFirstChar { it.titlecase() }
        return t
    }

    /** Cleans PDF metadata titles such as "Microsoft Word - draft_v2.docx". */
    fun cleanTitle(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var t = raw.trim()
            .replace(Regex("""^(Microsoft Word|Microsoft PowerPoint|Word)\s*-\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\.(pdf|epub|docx?|odt|rtf|txt|pages|tex)$""", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (t.length < 2 || t.equals("untitled", true) || Regex("""^[\d\W]+$""").matches(t)) return null
        if (t.length > 120) t = t.take(120).trimEnd() + "…"
        return t
    }
}
