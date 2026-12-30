package com.readmee.app.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLayoutTest {

    private fun line(left: Int, top: Int, right: Int, text: String, height: Int = 30) =
        OcrLine(left.toFloat(), top.toFloat(), right.toFloat(), (top + height).toFloat(), text, 0.95f)

    @Test
    fun singleColumnKeepsOrderAndMarksParagraphsByIndentAndGap() {
        val lines = listOf(
            line(100, 100, 900, "The first paragraph starts here and"),
            line(100, 140, 900, "continues on a second line."),
            line(160, 180, 900, "An indented line starts a new paragraph"),
            line(100, 220, 600, "that ends here."),
            line(100, 320, 900, "After a gap, another paragraph."),
        )
        val out = PageLayout.toLines(lines.shuffled())
        assertEquals(
            listOf(
                "The first paragraph starts here and",
                "continues on a second line.",
                "",
                "An indented line starts a new paragraph",
                "that ends here.",
                "",
                "After a gap, another paragraph.",
            ),
            out,
        )
    }

    @Test
    fun twoColumnsReadLeftColumnFirstBelowAFullWidthTitle() {
        val lines = mutableListOf(line(100, 40, 1500, "A Title Across Both Columns"))
        for (i in 0 until 5) lines += line(100, 120 + i * 40, 750, "left $i")
        for (i in 0 until 5) lines += line(850, 120 + i * 40, 1500, "right $i")
        val text = PageLayout.toLines(lines.shuffled()).filter { it.isNotEmpty() }
        assertEquals(listOf("A Title Across Both Columns") + (0 until 5).map { "left $it" } + (0 until 5).map { "right $it" }, text)
    }

    @Test
    fun fragmentsOfOneRowAreJoinedInReadingOrder() {
        val lines = listOf(line(500, 100, 900, "world"), line(100, 102, 450, "Hello"))
        assertEquals(listOf("Hello world"), PageLayout.toLines(lines))
        assertEquals(listOf("world Hello"), PageLayout.toLines(lines, rightToLeft = true))
    }

    @Test
    fun lowConfidenceNoiseIsDropped() {
        val lines = listOf(
            line(100, 100, 900, "Real text"),
            OcrLine(100f, 200f, 400f, 230f, "~#%", 0.2f),
        )
        assertEquals(listOf("Real text"), PageLayout.toLines(lines))
        assertTrue(PageLayout.toLines(emptyList()).isEmpty())
    }
}
