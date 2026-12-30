package com.readmee.app.data.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.readmee.app.data.local.BookDao
import com.readmee.app.data.local.BookEntity
import com.readmee.app.data.local.ChapterDao
import com.readmee.app.data.local.ChapterEntity
import com.readmee.app.data.local.PlaybackPositionDao
import com.readmee.app.data.local.PlaybackPositionEntity
import com.readmee.app.data.model.Book
import com.readmee.app.data.model.Chapter
import com.readmee.app.data.model.PlaybackPosition
import com.readmee.app.pdf.CoverRenderer
import com.readmee.app.pdf.ImportProgressListener
import com.readmee.app.pdf.PdfTextExtractor
import com.readmee.app.text.LanguageDetector
import com.readmee.app.text.TextCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Single source of truth for books, chapters and listening positions. */
class BookRepository(
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val positionDao: PlaybackPositionDao,
    private val pdfExtractor: PdfTextExtractor,
    private val epubExtractor: PdfTextExtractor,
    private val filesDir: File,
) {

    private fun BookEntity.toDomain() = Book(
        id = id,
        title = title,
        author = author,
        filePath = filePath,
        fileSize = fileSize,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        progress = progress,
        language = language,
        coverPath = coverPath,
        totalChars = totalChars,
        chapterCount = chapterCount,
    )

    private fun ChapterEntity.toDomain() = Chapter(
        id = id,
        bookId = bookId,
        title = title,
        pageNumber = pageNumber,
        content = TextCleaner.normalizeChapter(content),
    )

    // ---- Books ----

    fun observeBooks(): Flow<List<Book>> =
        bookDao.observeBooks().map { list -> list.map { it.toDomain() } }

    fun observeBook(bookId: String): Flow<Book?> =
        bookDao.observeBook(bookId).map { it?.toDomain() }

    suspend fun getBook(bookId: String): Book? = bookDao.getBookById(bookId)?.toDomain()

    /**
     * Imports a PDF or EPUB: copies it into app storage, extracts clean chapterized
     * text (with OCR for scanned PDF pages), detects its language and sets a cover.
     */
    suspend fun importBook(
        sourceFile: File,
        fallbackTitle: String?,
        onProgress: ImportProgressListener = ImportProgressListener { _, _ -> },
    ): Book = withContext(Dispatchers.IO) {
        // The same file again: open the copy already in the library instead of a duplicate.
        bookDao.getAllBooks().firstOrNull { sameBytes(File(it.filePath), sourceFile) }?.let {
            return@withContext it.toDomain()
        }
        val bookId = UUID.randomUUID().toString()
        val epub = isZip(sourceFile)
        val destFile = File(filesDir, "books/$bookId.${if (epub) "epub" else "pdf"}").also { it.parentFile?.mkdirs() }
        sourceFile.copyTo(destFile, overwrite = true)

        try {
            val result = (if (epub) epubExtractor else pdfExtractor).extract(destFile, onProgress)
            // Only books the voices can speak are added; anything else stops here with a clear message.
            val language = LanguageDetector.bookLanguage(
                result.chapters.joinToString(" ") { it.content.take(4000) }.take(20_000),
                result.info.language,
            )
            val coverFile = File(filesDir, "covers/$bookId.jpg")
            val hasCover = result.coverImage?.let { saveCover(it, coverFile) }
                ?: (!epub && CoverRenderer.render(destFile, coverFile))
            if (!hasCover) noCoverMarker(bookId).apply { parentFile?.mkdirs() }.createNewFile()

            val chapters = result.chapters.mapIndexed { index, c ->
                ChapterEntity(
                    id = UUID.randomUUID().toString(),
                    bookId = bookId,
                    title = c.title,
                    pageNumber = index, // ordering key
                    content = c.content,
                )
            }
            val book = BookEntity(
                id = bookId,
                title = result.info.title ?: TextCleaner.titleFromFileName(fallbackTitle) ?: "Untitled",
                author = result.info.author,
                filePath = destFile.absolutePath,
                fileSize = destFile.length(),
                addedAt = System.currentTimeMillis(),
                lastOpenedAt = null,
                progress = 0f,
                language = language,
                coverPath = if (hasCover) coverFile.absolutePath else null,
                totalChars = chapters.sumOf { it.content.length.toLong() },
                chapterCount = chapters.size,
            )
            chapterDao.insertChapters(chapters)
            bookDao.insertBook(book)
            book.toDomain()
        } catch (e: Throwable) {
            destFile.delete()
            throw e
        }
    }

    private fun sameBytes(a: File, b: File): Boolean {
        if (!a.isFile || a.length() != b.length()) return false
        a.inputStream().buffered().use { x ->
            b.inputStream().buffered().use { y ->
                val bx = ByteArray(64 * 1024)
                val by = ByteArray(64 * 1024)
                while (true) {
                    val n = x.readNBytesCompat(bx)
                    if (n != y.readNBytesCompat(by)) return false
                    if (n <= 0) return true
                    for (i in 0 until n) if (bx[i] != by[i]) return false
                }
            }
        }
    }

    private fun java.io.InputStream.readNBytesCompat(buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val r = read(buf, total, buf.size - total)
            if (r < 0) break
            total += r
        }
        return total
    }

    /** Fills in metadata for books imported by older versions (cover, language, sizes). */
    suspend fun backfillMetadata() = withContext(Dispatchers.IO) {
        for (book in bookDao.getAllBooks()) {
            val coverDone = book.coverPath != null || noCoverMarker(book.id).exists()
            if (book.chapterCount > 0 && book.language.isNotEmpty() && coverDone) continue
            val chapters = chapterDao.getChaptersForBook(book.id)
            var updated = book
            if (book.chapterCount == 0 || book.totalChars == 0L) {
                updated = updated.copy(
                    chapterCount = chapters.size,
                    totalChars = chapters.sumOf { it.content.length.toLong() },
                )
            }
            if (book.language.isEmpty()) {
                updated = updated.copy(
                    language = LanguageDetector.detect(chapters.joinToString(" ") { it.content.take(4000) })
                )
            }
            if (!coverDone) {
                val pdf = File(book.filePath)
                val cover = File(filesDir, "covers/${book.id}.jpg")
                if (pdf.exists() && pdf.extension == "pdf" && CoverRenderer.render(pdf, cover)) {
                    updated = updated.copy(coverPath = cover.absolutePath)
                } else {
                    noCoverMarker(book.id).apply { parentFile?.mkdirs() }.createNewFile()
                }
            }
            val title = TextCleaner.cleanTitle(updated.title)
            if (title != null && title != updated.title) updated = updated.copy(title = title)
            if (updated != book) bookDao.updateBook(updated)
        }
    }

    suspend fun markBookOpened(bookId: String) =
        bookDao.updateLastOpened(bookId, System.currentTimeMillis())

    suspend fun renameBook(bookId: String, title: String) {
        val clean = title.trim()
        if (clean.isNotEmpty()) bookDao.updateTitle(bookId, clean.take(200))
    }

    suspend fun setLanguage(bookId: String, language: String) = bookDao.updateLanguage(bookId, language)

    suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        val book = bookDao.getBookById(bookId)
        if (book != null) {
            File(book.filePath).delete()
            book.coverPath?.let { File(it).delete() }
            noCoverMarker(bookId).delete()
        }
        chapterDao.deleteChaptersForBook(bookId)
        positionDao.deletePosition(bookId)
        bookDao.deleteBookById(bookId)
    }

    // ---- Chapters ----

    suspend fun getChapters(bookId: String): List<Chapter> = withContext(Dispatchers.Default) {
        chapterDao.getChaptersForBook(bookId).map { it.toDomain() }
    }

    // ---- Listening position ----

    suspend fun getPosition(bookId: String): PlaybackPosition? =
        positionDao.getPosition(bookId)?.let {
            PlaybackPosition(it.bookId, it.chapterId, it.characterOffset, it.percentage, it.updatedAt)
        }

    suspend fun savePosition(bookId: String, chapterId: String, charOffset: Int, percentage: Float) {
        val pct = percentage.coerceIn(0f, 1f)
        positionDao.savePosition(
            PlaybackPositionEntity(
                bookId = bookId,
                chapterId = chapterId,
                characterOffset = charOffset,
                percentage = pct,
                updatedAt = System.currentTimeMillis(),
            )
        )
        bookDao.updateProgress(bookId, pct)
    }

    private fun isZip(file: File): Boolean = file.inputStream().use { input ->
        val head = ByteArray(4)
        input.read(head) == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
    }

    /** Saves an embedded cover image as a small JPEG, like rendered PDF covers. */
    private fun saveCover(bytes: ByteArray, dest: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 480) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching false
        val scaled = if (bitmap.width > 480) {
            Bitmap.createScaledBitmap(bitmap, 480, (bitmap.height * 480f / bitmap.width).toInt().coerceAtLeast(1), true)
        } else bitmap
        dest.parentFile?.mkdirs()
        dest.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        true
    }.getOrDefault(false)

    private fun noCoverMarker(bookId: String) = File(filesDir, "covers/$bookId.none")

    /** Total size of imported PDFs and covers, in bytes. */
    fun libraryStorageBytes(): Long =
        listOf("books", "covers").sumOf { dir ->
            File(filesDir, dir).listFiles()?.sumOf { it.length() } ?: 0L
        }
}
