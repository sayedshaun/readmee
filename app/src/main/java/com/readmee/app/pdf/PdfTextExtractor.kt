package com.readmee.app.pdf

import java.io.File

/** What an import is doing right now, for progress messages. */
sealed interface ImportStage {
    data object Reading : ImportStage
    data class DownloadingOcr(val bytesDone: Long, val bytesTotal: Long) : ImportStage
    data class Recognizing(val page: Int, val pageCount: Int) : ImportStage
    data object Chapters : ImportStage
}

/** Reports overall progress (0f..1f) and the current stage. */
fun interface ImportProgressListener {
    fun onProgress(progress: Float, stage: ImportStage)
}

/** Contract for book text extraction. Interface-based so it can be faked in tests. */
interface PdfTextExtractor {
    /** [language] is the language the file declares, if any. */
    data class PdfInfo(val title: String?, val author: String?, val pageCount: Int, val language: String? = null)

    data class ExtractedChapter(val title: String, val startPage: Int, val content: String)

    /** [coverImage] is an encoded image the file carries as its cover (EPUB), if any. */
    class Result(val info: PdfInfo, val chapters: List<ExtractedChapter>, val coverImage: ByteArray? = null)

    /** Extracts metadata and clean, chapterized text. */
    suspend fun extract(file: File, onProgress: ImportProgressListener = ImportProgressListener { _, _ -> }): Result
}

/**
 * Reads pages that have no text layer (scans, photographed pages) with on-device OCR.
 * [pages] are 0-based page indices; the result maps each to its lines in reading order.
 */
interface ScannedPageReader {
    /** Whether OCR can run now without downloading anything. */
    suspend fun isReady(): Boolean

    suspend fun read(file: File, pages: List<Int>, onProgress: ImportProgressListener): Map<Int, List<String>>
}

class PdfPasswordProtectedException : Exception("This PDF is password-protected")
class PdfNoTextException : Exception("No readable text was found in this file")
class PdfUnreadableException(cause: Throwable?) : Exception("This file could not be read", cause)
class OcrUnavailableException(message: String) : Exception(message)

/** The book is in a language the voices can't speak, so it isn't added. */
class UnsupportedLanguageException(val language: String) :
    Exception(
        "${java.util.Locale.forLanguageTag(language).displayLanguage.ifBlank { language }} isn't supported yet. " +
            "ReadMee reads books in the 31 languages its voices speak.",
    )
