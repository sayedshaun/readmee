package com.readmee.app.data.repository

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
     * Imports a PDF: copies it into app storage, extracts clean chapterized
     * text, detects its language and renders a cover.
     */
    suspend fun importPdf(
        sourceFile: File,
        fallbackTitle: String?,
        onProgress: (Float) -> Unit = {},
    ): Book = withContext(Dispatchers.IO) {
        val bookId = UUID.randomUUID().toString()
        val destFile = File(filesDir, "books/$bookId.pdf").also { it.parentFile?.mkdirs() }
        sourceFile.copyTo(destFile, overwrite = true)

        try {
            val result = pdfExtractor.extract(destFile) { onProgress(it * 0.95f) }
            val coverFile = File(filesDir, "covers/$bookId.jpg")
            val hasCover = CoverRenderer.render(destFile, coverFile)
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
            val sample = chapters.joinToString(" ") { it.content.take(4000) }
            val book = BookEntity(
                id = bookId,
                title = result.info.title ?: TextCleaner.cleanTitle(fallbackTitle) ?: "Untitled",
                author = result.info.author,
                filePath = destFile.absolutePath,
                fileSize = destFile.length(),
                addedAt = System.currentTimeMillis(),
                lastOpenedAt = null,
                progress = 0f,
                language = LanguageDetector.detect(sample),
                coverPath = if (hasCover) coverFile.absolutePath else null,
                totalChars = chapters.sumOf { it.content.length.toLong() },
                chapterCount = chapters.size,
            )
            chapterDao.insertChapters(chapters)
            bookDao.insertBook(book)
            onProgress(1f)
            book.toDomain()
        } catch (e: Throwable) {
            destFile.delete()
            throw e
        }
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
                if (pdf.exists() && CoverRenderer.render(pdf, cover)) {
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

    private fun noCoverMarker(bookId: String) = File(filesDir, "covers/$bookId.none")

    /** Total size of imported PDFs and covers, in bytes. */
    fun libraryStorageBytes(): Long =
        listOf("books", "covers").sumOf { dir ->
            File(filesDir, dir).listFiles()?.sumOf { it.length() } ?: 0L
        }
}
