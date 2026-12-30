package com.readmee.app.ocr

/** One recognized line of text and its box, in page pixels. */
data class OcrLine(val left: Float, val top: Float, val right: Float, val bottom: Float, val text: String, val confidence: Float) {
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2
}

/**
 * Puts recognized lines into reading order and returns them as text lines, with a
 * blank line wherever a new paragraph starts — the same shape the text-layer path
 * produces, so the shared cleanup (hyphen rejoining, paragraphs, chapters) applies.
 */
object PageLayout {

    private const val MIN_CONFIDENCE = 0.5f

    fun toLines(recognized: List<OcrLine>, rightToLeft: Boolean = false): List<String> {
        val lines = recognized.filter { it.text.isNotBlank() && it.confidence >= MIN_CONFIDENCE && it.height > 0 }
        if (lines.isEmpty()) return emptyList()

        val gutter = findGutter(lines)
        val out = mutableListOf<String>()
        if (gutter == null) {
            emitColumn(lines, out, rightToLeft)
            return out
        }

        // Lines crossing the gutter (titles, full-width figures) split the page into bands;
        // within a band, read the left column then the right.
        val spanning = lines.filter { it.left < gutter && it.right > gutter }.sortedBy { it.top }
        val bands = mutableListOf<MutableList<OcrLine>>(mutableListOf())
        val columnLines = lines.filterNot { it in spanning }.sortedBy { it.centerY }
        var s = 0
        for (line in columnLines) {
            while (s < spanning.size && spanning[s].centerY < line.centerY) {
                bands += mutableListOf(spanning[s]) // a spanning line is its own band
                bands += mutableListOf<OcrLine>()
                s++
            }
            bands.last() += line
        }
        while (s < spanning.size) {
            bands += mutableListOf(spanning[s])
            s++
        }

        for (band in bands) {
            if (band.isEmpty()) continue
            val left = band.filter { it.right <= gutter || it in spanning }
            val right = band.filter { it.left >= gutter && it !in spanning }
            // Right-to-left scripts read the right column first.
            val (first, second) = if (rightToLeft) right to left else left to right
            emitColumn(first, out, rightToLeft)
            if (second.isNotEmpty()) {
                if (first.isNotEmpty()) out += ""
                emitColumn(second, out, rightToLeft)
            }
            out += ""
        }
        return out
    }

    /** An x position with text on both sides that (almost) no line crosses, or null for one column. */
    private fun findGutter(lines: List<OcrLine>): Float? {
        if (lines.size < 6) return null
        val left = lines.minOf { it.left }
        val right = lines.maxOf { it.right }
        val width = right - left
        if (width <= 0) return null
        var best: Float? = null
        var bestCrossing = Int.MAX_VALUE
        for (step in 30..70) {
            val x = left + width * step / 100f
            val crossing = lines.count { it.left < x && it.right > x }
            if (crossing < bestCrossing) {
                bestCrossing = crossing
                best = x
            }
        }
        val x = best ?: return null
        val onLeft = lines.count { it.right <= x }
        val onRight = lines.count { it.left >= x }
        val allowed = maxOf(1, (lines.size * 0.15f).toInt())
        return if (onLeft >= 3 && onRight >= 3 && bestCrossing <= allowed) x else null
    }

    /** Emits one column top to bottom, joining fragments of the same row and marking paragraph breaks. */
    private fun emitColumn(column: List<OcrLine>, out: MutableList<String>, rightToLeft: Boolean = false) {
        if (column.isEmpty()) return
        val rows = mergeRows(column, rightToLeft)
        val lineHeight = rows.map { it.height }.sorted()[rows.size / 2]

        // Paragraph indents are measured from the side the text starts on.
        fun start(l: OcrLine) = if (rightToLeft) -l.right else l.left
        val margin = rows.map { start(it) }.sorted()[rows.size / 10]

        rows.forEachIndexed { i, row ->
            if (i > 0) {
                val prev = rows[i - 1]
                val gap = row.top - prev.bottom
                val indented = start(row) - margin > lineHeight * 0.8f && start(prev) - margin < lineHeight * 0.4f
                if (gap > lineHeight * 0.9f || indented) out += ""
            }
            out += row.text
        }
    }

    private fun mergeRows(column: List<OcrLine>, rightToLeft: Boolean): List<OcrLine> {
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (line in column.sortedBy { it.centerY }) {
            val row = rows.lastOrNull()
            val anchor = row?.maxByOrNull { it.height }
            val overlap = if (anchor == null) 0f else minOf(anchor.bottom, line.bottom) - maxOf(anchor.top, line.top)
            if (anchor != null && overlap > minOf(anchor.height, line.height) * 0.5f) {
                row += line
            } else {
                rows += mutableListOf(line)
            }
        }
        return rows.map { parts ->
            val sorted = if (rightToLeft) parts.sortedByDescending { it.right } else parts.sortedBy { it.left }
            val text = StringBuilder()
            for (part in sorted) {
                val piece = part.text.trim()
                if (text.isNotEmpty() && !(isCjk(text.last()) && isCjk(piece.first()))) text.append(' ')
                text.append(piece)
            }
            OcrLine(
                left = sorted.minOf { it.left },
                top = sorted.minOf { it.top },
                right = sorted.maxOf { it.right },
                bottom = sorted.maxOf { it.bottom },
                text = text.toString(),
                confidence = sorted.minOf { it.confidence },
            )
        }
    }

    private fun isCjk(c: Char): Boolean {
        val block = Character.UnicodeBlock.of(c)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
            block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
    }
}
