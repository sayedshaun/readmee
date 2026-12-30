package com.readmee.app.pdf

import android.util.Log
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

class EpubDrmException : Exception("This EPUB is copy-protected (DRM), so ReadMee can't read its text")

/**
 * Reads EPUB 2 and 3 books. The text is already digital, so no OCR is involved:
 * chapters follow the book's own table of contents (falling back to its reading
 * order), and the cover comes from the package metadata.
 */
class EpubTextExtractor : PdfTextExtractor {

    companion object {
        private const val TAG = "EpubTextExtractor"
        private const val MIN_CHAPTER_CHARS = 500
        private val BLOCKS = setOf(
            "p", "div", "section", "article", "aside", "header", "footer", "blockquote", "li", "ul", "ol",
            "h1", "h2", "h3", "h4", "h5", "h6", "pre", "table", "tr", "dt", "dd", "figure", "figcaption", "hr",
        )
        private val SKIP = setOf("script", "style", "head", "title", "svg", "math", "rt", "rp")
        private val FONT_OBFUSCATION = setOf(
            "http://www.idpf.org/2008/embedding",
            "http://ns.adobe.com/pdf/enc#RC",
        )
    }

    /** One file of the reading order, its text and where its anchors fall in that text. */
    private class SpineDoc(val path: String, val text: String, val anchors: Map<String, Int>, val heading: String?)

    private data class TocEntry(val title: String, val path: String, val fragment: String?)

    override suspend fun extract(file: File, onProgress: ImportProgressListener): PdfTextExtractor.Result = try {
        ZipFile(file).use { zip -> read(zip, onProgress) }
    } catch (e: EpubDrmException) {
        throw e
    } catch (e: PdfNoTextException) {
        throw e
    } catch (e: Exception) {
        throw PdfUnreadableException(e)
    }

    private fun read(zip: ZipFile, onProgress: ImportProgressListener): PdfTextExtractor.Result {
        checkDrm(zip)
        val opfPath = Jsoup.parse(zip.text("META-INF/container.xml"), "", Parser.xmlParser())
            .selectFirst("rootfile[full-path]")?.attr("full-path")
            ?: throw PdfUnreadableException(null)
        val opf = Jsoup.parse(zip.text(opfPath), "", Parser.xmlParser())
        val base = opfPath.substringBeforeLast('/', "")

        // Manifest and reading order.
        data class Item(val href: String, val type: String, val properties: String)
        val manifest = opf.select("manifest > item").associate { item ->
            item.attr("id") to Item(resolve(base, item.attr("href")), item.attr("media-type"), item.attr("properties"))
        }
        val spine = opf.select("spine > itemref")
            .filter { it.attr("linear") != "no" }
            .mapNotNull { manifest[it.attr("idref")] }
            .filter { it.type.contains("html") }
            .map { it.href }
            .distinct()
        if (spine.isEmpty()) throw PdfNoTextException()

        val title = opf.selectFirst("metadata > *|title, metadata > title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val author = opf.selectFirst("metadata > *|creator, metadata > creator")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val language = opf.selectFirst("metadata > *|language, metadata > language")?.text()
            ?.trim()?.lowercase()?.substringBefore('-')?.takeIf { it.length in 2..3 }

        // Table of contents: EPUB 3 nav document, else EPUB 2 NCX.
        val toc = runCatching {
            val nav = manifest.values.firstOrNull { "nav" in it.properties.split(' ') }
            val ncxId = opf.selectFirst("spine")?.attr("toc")
            val ncx = manifest[ncxId] ?: manifest.values.firstOrNull { it.type == "application/x-dtbncx+xml" }
            when {
                nav != null -> navToc(zip, nav.href)
                ncx != null -> ncxToc(zip, ncx.href)
                else -> emptyList()
            }
        }.getOrElse {
            Log.w(TAG, "Unreadable table of contents", it)
            emptyList()
        }
            .filter { it.path in spine }

        // Text of every spine document, recording where each TOC anchor lands.
        val anchorsByPath = toc.groupBy({ it.path }, { it.fragment }).mapValues { (_, f) -> f.filterNotNull().toSet() }
        val docs = spine.mapIndexed { i, path ->
            onProgress.onProgress((i + 1f) / spine.size, ImportStage.Reading)
            val html = runCatching { zip.text(path) }.getOrNull()
            if (html == null) {
                SpineDoc(path, "", emptyMap(), null)
            } else {
                toText(path, Jsoup.parse(html), anchorsByPath[path].orEmpty())
            }
        }
        onProgress.onProgress(1f, ImportStage.Chapters)

        val chapters = mergeTiny(
            if (toc.size >= 2) chaptersFromToc(toc, docs) else chaptersFromSpine(docs),
        ).filter { it.content.any(Char::isLetter) }
        if (chapters.isEmpty()) throw PdfNoTextException()

        return PdfTextExtractor.Result(
            info = PdfTextExtractor.PdfInfo(title, author, spine.size, language),
            chapters = chapters,
            coverImage = cover(zip, opf, manifest.mapValues { it.value.href to it.value.properties }),
        )
    }

    // ---- DRM ----

    private fun checkDrm(zip: ZipFile) {
        val entry = zip.getEntry("META-INF/encryption.xml") ?: return
        val xml = Jsoup.parse(zip.getInputStream(entry).bufferedReader().readText(), "", Parser.xmlParser())
        val protectedContent = xml.select("*|EncryptedData, EncryptedData").any { data ->
            val algorithm = data.selectFirst("*|EncryptionMethod, EncryptionMethod")?.attr("Algorithm").orEmpty()
            algorithm !in FONT_OBFUSCATION
        }
        if (protectedContent) throw EpubDrmException()
    }

    // ---- Table of contents ----

    private fun navToc(zip: ZipFile, navPath: String): List<TocEntry> {
        val doc = Jsoup.parse(zip.text(navPath))
        val nav = doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" || it.attr("role") == "doc-toc" }
            ?: doc.selectFirst("nav") ?: return emptyList()
        var list = nav.selectFirst("ol") ?: return emptyList()
        // A single top entry (often the book title) wrapping the real chapters.
        while (true) {
            val items = list.children().filter { it.tagName() == "li" }
            val nested = items.singleOrNull()?.selectFirst("> ol")
            if (nested != null) list = nested else break
        }
        val base = navPath.substringBeforeLast('/', "")
        return list.children().filter { it.tagName() == "li" }.mapNotNull { li ->
            val a = li.selectFirst("> a[href], > span > a[href]") ?: li.selectFirst("a[href]") ?: return@mapNotNull null
            entry(a.text(), base, a.attr("href"))
        }
    }

    private fun ncxToc(zip: ZipFile, ncxPath: String): List<TocEntry> {
        val doc = Jsoup.parse(zip.text(ncxPath), "", Parser.xmlParser())
        var points = doc.select("navMap > navPoint")
        while (points.size == 1 && points[0].select("> navPoint").isNotEmpty()) points = points[0].select("> navPoint")
        val base = ncxPath.substringBeforeLast('/', "")
        return points.mapNotNull { point ->
            val label = point.selectFirst("> navLabel > text")?.text().orEmpty()
            val src = point.selectFirst("> content")?.attr("src") ?: return@mapNotNull null
            entry(label, base, src)
        }
    }

    private fun entry(label: String, base: String, href: String): TocEntry? {
        val title = label.replace(Regex("""\s+"""), " ").trim().take(90)
        if (title.isEmpty() || href.startsWith("http")) return null
        val path = resolve(base, href.substringBefore('#'))
        val fragment = href.substringAfter('#', "").takeIf { it.isNotEmpty() }
        return TocEntry(title, path, fragment)
    }

    // ---- Text ----

    private fun toText(path: String, doc: Document, anchors: Set<String>): SpineDoc {
        val body = doc.body()
        // Footnote markers ("12", "*") would be read aloud mid-sentence.
        body.select("sup:matches(^\\W*\\d{1,3}\\W*$), a[epub:type=noteref], a[role=doc-noteref]").remove()
        val heading = body.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.length in 1..90 }

        val out = StringBuilder()
        val found = HashMap<String, Int>()
        NodeTraversor.traverse(
            object : NodeVisitor {
                var skipDepth = -1

                override fun head(node: Node, depth: Int) {
                    if (skipDepth >= 0) return
                    when (node) {
                        is Element -> {
                            val tag = node.normalName()
                            if (tag in SKIP) {
                                skipDepth = depth
                                return
                            }
                            val id = node.id()
                            if (id.isNotEmpty() && id in anchors && id !in found) found[id] = out.length
                            if (tag in BLOCKS) breakParagraph(out)
                            if (tag == "br") out.append('\n')
                        }

                        is TextNode -> {
                            val text = node.text()
                            if (text.isNotBlank()) {
                                if (out.isNotEmpty() && text.first().isWhitespace() && !out.last().isWhitespace()) out.append(' ')
                                out.append(text.trim())
                                if (text.last().isWhitespace()) out.append(' ')
                            }
                        }
                    }
                }

                override fun tail(node: Node, depth: Int) {
                    if (skipDepth == depth) {
                        skipDepth = -1
                        return
                    }
                    if (skipDepth >= 0) return
                    if (node is Element && node.normalName() in BLOCKS) breakParagraph(out)
                }
            },
            body,
        )

        // Tidy lines but keep offsets valid for the anchors by only trimming trailing space.
        val text = out.toString()
        return SpineDoc(path, text, found, heading)
    }

    private fun breakParagraph(out: StringBuilder) {
        while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
        if (out.isEmpty()) return
        if (!out.endsWith("\n\n")) out.append(if (out.endsWith("\n")) "\n" else "\n\n")
    }

    private fun clean(text: String): String = text.split(Regex("""\n\s*\n""")).map { p ->
        p.lines().joinToString("\n") { it.replace(Regex("""[ \t ]+"""), " ").trim() }.trim()
    }.filter { it.isNotEmpty() }.joinToString("\n\n")

    // ---- Chapters ----

    private fun chaptersFromToc(toc: List<TocEntry>, docs: List<SpineDoc>): List<PdfTextExtractor.ExtractedChapter> {
        val index = docs.withIndex().associate { it.value.path to it.index }
        data class Start(val title: String, val doc: Int, val offset: Int)
        val starts = toc.mapNotNull { e ->
            val d = index[e.path] ?: return@mapNotNull null
            val offset = e.fragment?.let { docs[d].anchors[it] } ?: 0
            Start(e.title, d, offset)
        }.sortedWith(compareBy({ it.doc }, { it.offset })).distinctBy { it.doc to it.offset }

        fun textBetween(fromDoc: Int, fromOffset: Int, toDoc: Int, toOffset: Int): String {
            val sb = StringBuilder()
            for (d in fromDoc..minOf(toDoc, docs.size - 1)) {
                val t = docs[d].text
                val a = if (d == fromDoc) fromOffset.coerceIn(0, t.length) else 0
                val b = if (d == toDoc) toOffset.coerceIn(a, t.length) else t.length
                if (b > a) sb.append(t, a, b).append("\n\n")
            }
            return clean(sb.toString())
        }

        val chapters = mutableListOf<PdfTextExtractor.ExtractedChapter>()
        val first = starts.first()
        val opening = textBetween(0, 0, first.doc, first.offset)
        val longOpening = opening.length >= MIN_CHAPTER_CHARS
        if (longOpening) chapters += PdfTextExtractor.ExtractedChapter("Opening pages", 1, opening)
        starts.forEachIndexed { i, s ->
            val next = starts.getOrNull(i + 1)
            var content = if (next != null) {
                textBetween(s.doc, s.offset, next.doc, next.offset)
            } else {
                textBetween(s.doc, s.offset, docs.size - 1, Int.MAX_VALUE)
            }
            // A short title page or dedication is kept, at the start of the first chapter.
            if (i == 0 && !longOpening && opening.isNotEmpty()) content = opening + "\n\n" + content
            chapters += PdfTextExtractor.ExtractedChapter(s.title, s.doc + 1, content)
        }
        return chapters
    }

    private fun chaptersFromSpine(docs: List<SpineDoc>): List<PdfTextExtractor.ExtractedChapter> = docs.mapIndexed { i, d ->
        PdfTextExtractor.ExtractedChapter(d.heading ?: "Section ${i + 1}", i + 1, clean(d.text))
    }

    /** Folds near-empty sections (title pages, dedications) into their neighbours. */
    private fun mergeTiny(chapters: List<PdfTextExtractor.ExtractedChapter>): List<PdfTextExtractor.ExtractedChapter> {
        val result = mutableListOf<PdfTextExtractor.ExtractedChapter>()
        var carry = ""
        for (chapter in chapters) {
            val content = listOf(carry, chapter.content).filter { it.isNotBlank() }.joinToString("\n\n")
            carry = ""
            if (content.length < MIN_CHAPTER_CHARS / 2 && result.isEmpty()) {
                carry = content // tiny opening material joins the first real chapter
                continue
            }
            val prev = result.lastOrNull()
            if (prev != null && chapter.content.length < MIN_CHAPTER_CHARS / 5) {
                result[result.size - 1] = prev.copy(content = listOf(prev.content, content).filter { it.isNotBlank() }.joinToString("\n\n"))
            } else {
                result += chapter.copy(content = content)
            }
        }
        if (carry.isNotBlank()) {
            if (result.isEmpty()) {
                result += PdfTextExtractor.ExtractedChapter("Full text", 1, carry)
            } else {
                result[result.size - 1] = result.last().copy(content = result.last().content + "\n\n" + carry)
            }
        }
        return result
    }

    // ---- Cover ----

    private fun cover(zip: ZipFile, opf: Document, manifest: Map<String, Pair<String, String>>): ByteArray? {
        val href = manifest.values.firstOrNull { "cover-image" in it.second.split(' ') }?.first
            ?: opf.selectFirst("meta[name=cover]")?.attr("content")?.let { manifest[it]?.first }
            ?: return null
        return runCatching {
            zip.getEntry(href)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
        }.getOrNull()
    }

    // ---- Zip helpers ----

    private fun ZipFile.text(path: String): String {
        val entry = getEntry(path) ?: getEntry(URLDecoder.decode(path, "UTF-8"))
            ?: throw java.io.FileNotFoundException(path)
        return getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** Resolves [href] (URL-encoded, maybe with ../) against the directory [base] inside the zip. */
    private fun resolve(base: String, href: String): String {
        val decoded = runCatching { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
        val parts = ArrayDeque<String>()
        if (!decoded.startsWith("/")) base.split('/').filter { it.isNotEmpty() }.forEach { parts.addLast(it) }
        for (seg in decoded.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }
}
