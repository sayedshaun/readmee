package com.readmee.app.pdf

import android.content.Context
import android.util.Log
import com.readmee.app.text.TextCleaner
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.math.ceil

/**
 * PdfBox-backed [PdfTextExtractor].
 *
 * Chapters come from, in order of preference:
 *  1. the PDF's own bookmarks (outline),
 *  2. chapter headings found in the text (several languages),
 *  3. even sections of roughly ten pages.
 */
class PdfBoxTextExtractor(context: Context, private val scannedPages: ScannedPageReader? = null) : PdfTextExtractor {

    companion object {
        private const val TAG = "PdfBoxTextExtractor"
        private const val MIN_CHAPTER_CHARS = 500
        private const val PAGES_PER_SECTION = 10

        /** Pages with fewer letters than this in their text layer are treated as images. */
        private const val MIN_PAGE_LETTERS = 20

        private val headingRegex = Regex(
            """^(?:(?:chapter|chapitre|kapitel|cap[ií]tulo|capitolo|hoofdstuk|rozdzia[łl]|глава|розділ|b[öo]l[üu]m|luku|kapitola|fejezet|part|partie|teil|parte|book|livre|buch|libro)\s+[\p{L}\p{N}]+.*|prologue|epilogue|introduction|preface|foreword|afterword|conclusion|pr[óo]logo|ep[íi]logo|prolog|epilog|einleitung|vorwort|nachwort|第[0-9一二三四五六七八九十百千]+[章节節回部].*)$""",
            RegexOption.IGNORE_CASE,
        )
    }

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    override suspend fun extract(file: File, onProgress: ImportProgressListener): PdfTextExtractor.Result {
        val document = try {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
        } catch (e: InvalidPasswordException) {
            throw PdfPasswordProtectedException()
        } catch (e: Exception) {
            throw PdfUnreadableException(e)
        }

        document.use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            val pageCount = doc.numberOfPages
            val meta = doc.documentInformation
            val info = PdfTextExtractor.PdfInfo(
                title = TextCleaner.titleFromFileName(meta?.title),
                author = meta?.author?.trim()?.takeIf { it.isNotEmpty() && it.length < 120 },
                pageCount = pageCount,
            )

            // 1. Extract every page's text layer as lines.
            val stripper = PDFTextStripper().apply {
                lineSeparator = "\n"
                paragraphEnd = "\n"
            }
            val rawPages = ArrayList<List<String>>(pageCount)
            for (page in 1..pageCount) {
                val text = try {
                    stripper.startPage = page
                    stripper.endPage = page
                    stripper.getText(doc)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to read page $page", e)
                    ""
                }
                rawPages += text.split('\n')
                onProgress.onProgress(page.toFloat() / pageCount, ImportStage.Reading)
            }

            // 2. Pages without a text layer (scans, photos of pages) are read with OCR.
            val imagePages = rawPages.indices.filter { i -> rawPages[i].sumOf { l -> l.count(Char::isLetter) } < MIN_PAGE_LETTERS }
            val reader = scannedPages
            // A few image-only pages in a text book (figures, blank pages) don't justify a model download.
            val worthIt = imagePages.size >= maxOf(1, pageCount / 10) || reader?.isReady() == true
            if (reader != null && imagePages.isNotEmpty() && worthIt) {
                val mostlyScanned = imagePages.size > pageCount / 2
                try {
                    reader.read(file, imagePages, onProgress).forEach { (index, lines) -> rawPages[index] = lines }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "OCR failed", e)
                    if (mostlyScanned) throw e
                }
            }
            onProgress.onProgress(1f, ImportStage.Chapters)

            val pages = TextCleaner.stripPageFurniture(rawPages)
            val letterCount = pages.sumOf { lines -> lines.sumOf { l -> l.count(Char::isLetter) } }
            if (letterCount < 40) throw PdfNoTextException()

            // 2. Chapterize.
            val outline = runCatching { outlineStarts(doc) }.getOrElse {
                Log.w(TAG, "Outline unreadable", it)
                emptyList()
            }
            val chapters = when {
                outline.size >= 2 -> chaptersFromOutline(outline, pages)
                else -> chaptersFromHeadings(pages) ?: chaptersFromSections(pages, info.title)
            }

            val result = chapters.filter { it.content.any(Char::isLetter) }
            if (result.isEmpty()) throw PdfNoTextException()
            Log.d(TAG, "Extracted ${result.size} chapters from ${file.name}")
            return PdfTextExtractor.Result(info, result)
        }
    }

    // ---- Outline ----

    private data class OutlineStart(val title: String, val pageIndex: Int)

    private fun outlineStarts(doc: PDDocument): List<OutlineStart> {
        val outline = doc.documentCatalog?.documentOutline ?: return emptyList()
        var items: List<PDOutlineItem> = outline.children().toList()
        // A single root bookmark (often the book title) wrapping the real chapters.
        while (items.size == 1 && items[0].hasChildren()) items = items[0].children().toList()

        val starts = items.mapNotNull { item ->
            val page = runCatching { item.findDestinationPage(doc) }.getOrNull() ?: return@mapNotNull null
            val index = doc.pages.indexOf(page)
            val title = item.title?.replace(Regex("""\s+"""), " ")?.trim()?.take(90)
            if (index < 0 || title.isNullOrEmpty()) null else OutlineStart(title, index)
        }
        return starts.sortedBy { it.pageIndex }.distinctBy { it.pageIndex }
    }

    private fun chaptersFromOutline(starts: List<OutlineStart>, pages: List<List<String>>): List<PdfTextExtractor.ExtractedChapter> {
        val chapters = mutableListOf<PdfTextExtractor.ExtractedChapter>()
        val first = starts.first().pageIndex
        if (first > 0) {
            val front = TextCleaner.toParagraphs(pages.subList(0, first).flatten())
            if (front.length >= MIN_CHAPTER_CHARS) {
                chapters += PdfTextExtractor.ExtractedChapter("Opening pages", 1, front)
            }
        }
        starts.forEachIndexed { i, start ->
            val end = if (i + 1 < starts.size) starts[i + 1].pageIndex else pages.size
            if (end <= start.pageIndex) return@forEachIndexed
            val content = TextCleaner.toParagraphs(pages.subList(start.pageIndex, end).flatten())
            chapters += PdfTextExtractor.ExtractedChapter(start.title, start.pageIndex + 1, content)
        }
        return mergeTiny(chapters)
    }

    // ---- Headings ----

    private fun chaptersFromHeadings(pages: List<List<String>>): List<PdfTextExtractor.ExtractedChapter>? {
        data class Segment(var title: String?, val startPage: Int, val lines: MutableList<String>)

        val segments = mutableListOf(Segment(null, 1, mutableListOf()))
        var headingCount = 0
        pages.forEachIndexed { pageIndex, lines ->
            lines.forEachIndexed { lineIndex, line ->
                val trimmed = line.trim()
                val prevBlank = lineIndex == 0 || lines[lineIndex - 1].isBlank()
                if (trimmed.length in 3..80 && prevBlank && headingRegex.matches(trimmed)) {
                    headingCount++
                    segments += Segment(trimmed, pageIndex + 1, mutableListOf())
                } else {
                    segments.last().lines += line
                }
            }
        }
        if (headingCount < 2) return null

        val chapters = segments.mapNotNull { seg ->
            val content = TextCleaner.toParagraphs(seg.lines)
            if (seg.title == null && content.length < MIN_CHAPTER_CHARS) {
                null
            } else {
                PdfTextExtractor.ExtractedChapter(seg.title ?: "Opening pages", seg.startPage, content)
            }
        }
        return mergeTiny(chapters).takeIf { it.size >= 2 }
    }

    // ---- Fallback ----

    private fun chaptersFromSections(pages: List<List<String>>, title: String?): List<PdfTextExtractor.ExtractedChapter> {
        if (pages.size <= PAGES_PER_SECTION + 2) {
            return listOf(
                PdfTextExtractor.ExtractedChapter(title ?: "Full text", 1, TextCleaner.toParagraphs(pages.flatten())),
            )
        }
        val sectionCount = ceil(pages.size / PAGES_PER_SECTION.toFloat()).toInt()
        val size = ceil(pages.size / sectionCount.toFloat()).toInt()
        return (0 until sectionCount).mapNotNull { s ->
            val from = s * size
            val to = minOf(pages.size, from + size)
            if (from >= to) return@mapNotNull null
            PdfTextExtractor.ExtractedChapter(
                title = "Pages ${from + 1}–$to",
                startPage = from + 1,
                content = TextCleaner.toParagraphs(pages.subList(from, to).flatten()),
            )
        }
    }

    /** Folds chapters too short to stand alone (e.g. table-of-contents hits) into the previous one. */
    private fun mergeTiny(chapters: List<PdfTextExtractor.ExtractedChapter>): List<PdfTextExtractor.ExtractedChapter> {
        val result = mutableListOf<PdfTextExtractor.ExtractedChapter>()
        for (chapter in chapters) {
            val prev = result.lastOrNull()
            if (prev != null && chapter.content.length < MIN_CHAPTER_CHARS / 2) {
                result[result.size - 1] = prev.copy(
                    content = listOf(prev.content, chapter.title, chapter.content)
                        .filter { it.isNotBlank() }.joinToString("\n\n"),
                )
            } else if (prev != null && prev.content.length < MIN_CHAPTER_CHARS / 2 && result.size == 1) {
                // A tiny first chapter (title page) merges forward.
                result[0] = chapter.copy(
                    title = chapter.title,
                    content = listOf(prev.content, chapter.content).filter { it.isNotBlank() }.joinToString("\n\n"),
                    startPage = prev.startPage,
                )
            } else {
                result += chapter
            }
        }
        return result
    }
}
