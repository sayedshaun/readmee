package com.readmee.app.pdf

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubTextExtractorTest {

    private val para = "It was a bright cold day in April, and the clocks were striking thirteen. ".repeat(12)

    private fun epub(files: Map<String, String>, binary: Map<String, ByteArray> = emptyMap()): File {
        val file = File.createTempFile("test", ".epub").apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            zip.closeEntry()
            (files.mapValues { it.value.toByteArray() } + binary).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private val container = """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
        <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private val opf = """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Test Book</dc:title><dc:creator>Ann Author</dc:creator><dc:language>en-GB</dc:language></metadata>
        <manifest>
          <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
          <item id="title" href="text/title.xhtml" media-type="application/xhtml+xml"/>
          <item id="c1" href="text/part%201.xhtml" media-type="application/xhtml+xml"/>
          <item id="cover" href="images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>
        </manifest>
        <spine><itemref idref="title"/><itemref idref="c1"/></spine></package>"""

    private val nav = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
        <nav epub:type="toc"><ol>
          <li><a href="text/part%201.xhtml">One</a></li>
          <li><a href="text/part%201.xhtml#two">Two</a></li>
        </ol></nav></body></html>"""

    private val chapterFile = """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>x</title><style>p { color: red }</style></head><body>
        <h1>One</h1><p>$para<sup>12</sup></p><p>Second paragraph&nbsp;of one.</p>
        <h1 id="two">Two</h1><p>$para</p></body></html>"""

    @Test
    fun readsMetadataTocChaptersAndCover() = runBlocking {
        val file = epub(
            mapOf(
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf,
                "OEBPS/nav.xhtml" to nav,
                "OEBPS/text/title.xhtml" to "<html><body><h1>Test Book</h1><p>by Ann Author</p></body></html>",
                "OEBPS/text/part 1.xhtml" to chapterFile,
            ),
            mapOf("OEBPS/images/cover.jpg" to byteArrayOf(1, 2, 3)),
        )
        val result = EpubTextExtractor().extract(file)
        assertEquals("Test Book", result.info.title)
        assertEquals("Ann Author", result.info.author)
        assertEquals("en", result.info.language)
        assertEquals(listOf("One", "Two"), result.chapters.map { it.title })
        val one = result.chapters[0].content
        assertTrue(one.startsWith("Test Book")) // tiny title page folds into the first chapter
        assertTrue(one.contains("Second paragraph of one."))
        assertFalse("footnote marker removed", one.contains("12"))
        assertFalse("styles not read", one.contains("color"))
        assertFalse("chapter two not in chapter one", one.contains("\nTwo\n"))
        assertTrue(result.chapters[1].content.startsWith("Two\n\nIt was a bright"))
        assertNotNull(result.coverImage)
    }

    @Test(expected = EpubDrmException::class)
    fun drmProtectedBooksAreRejectedClearly() {
        runBlocking {
            val file = epub(
                mapOf(
                    "META-INF/container.xml" to container,
                    "META-INF/encryption.xml" to
                        """<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
                        <enc:EncryptedData><enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                        <enc:CipherData><enc:CipherReference URI="OEBPS/text/part%201.xhtml"/></enc:CipherData></enc:EncryptedData></encryption>""",
                    "OEBPS/content.opf" to opf,
                ),
            )
            EpubTextExtractor().extract(file)
        }
    }
}
