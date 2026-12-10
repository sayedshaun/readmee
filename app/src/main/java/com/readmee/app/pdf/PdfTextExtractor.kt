package com.readmee.app.pdf

import java.io.File

/** Contract for PDF text extraction. Interface-based so it can be faked in tests. */
interface PdfTextExtractor {
    data class PdfInfo(val title: String?, val author: String?, val pageCount: Int)

    data class ExtractedChapter(val title: String, val startPage: Int, val content: String)

    data class Result(val info: PdfInfo, val chapters: List<ExtractedChapter>)

    /** Extracts metadata and clean, chapterized text. [onProgress] reports 0f..1f. */
    fun extract(file: File, onProgress: (Float) -> Unit = {}): Result
}

class PdfPasswordProtectedException : Exception("This PDF is password-protected")
class PdfNoTextException : Exception("This PDF has no selectable text — it may be a scanned image")
class PdfUnreadableException(cause: Throwable?) : Exception("This file could not be read as a PDF", cause)
