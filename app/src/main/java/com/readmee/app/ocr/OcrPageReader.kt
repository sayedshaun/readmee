package com.readmee.app.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import com.readmee.app.pdf.ImportProgressListener
import com.readmee.app.pdf.ImportStage
import com.readmee.app.pdf.OcrUnavailableException
import com.readmee.app.pdf.ScannedPageReader
import com.readmee.app.pdf.UnsupportedLanguageException
import com.readmee.app.text.LanguageDetector
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * [ScannedPageReader] backed by on-device PaddleOCR. The writing system is found from the
 * pages themselves; models download the first time a scan needs them.
 */
class OcrPageReader(private val models: OcrModels) : ScannedPageReader {

    companion object {
        private const val TAG = "OcrPageReader"

        /** Render size: enough for small print without making detection slow. */
        private const val LONG_SIDE_PX = 2200
        private const val BLANK_INK = 0.002f

        /** Below this mean confidence a model didn't really read the page. */
        private const val READABLE = 0.75f

        /** Pages sampled for the one with the most text, to judge the script. */
        private const val SAMPLE_PAGES = 4
    }

    override suspend fun isReady(): Boolean = models.isInstalled(OcrScript.STANDARD)

    override suspend fun read(file: File, pages: List<Int>, onProgress: ImportProgressListener): Map<Int, List<String>> =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val script = chooseScript(renderer, pages, onProgress)
                withContext(Dispatchers.Default) {
                    val result = HashMap<Int, List<String>>()
                    OcrEngine(models, script).use { engine ->
                        pages.forEachIndexed { n, index ->
                            coroutineContext.ensureActive()
                            onProgress.onProgress(n.toFloat() / pages.size, ImportStage.Recognizing(n + 1, pages.size))
                            val bitmap = render(renderer, index) ?: return@forEachIndexed
                            try {
                                val started = System.currentTimeMillis()
                                result[index] = PageLayout.toLines(engine.read(bitmap), engine.rightToLeft)
                                Log.d(TAG, "Page ${index + 1}: ${result[index]?.size} lines in ${System.currentTimeMillis() - started} ms")
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        onProgress.onProgress(1f, ImportStage.Recognizing(pages.size, pages.size))
                    }
                    result
                }
            }
        }

    /**
     * Reads a sample page with each script in turn ([OcrScript.candidates]) and keeps the first
     * whose text is a language the voices speak. Usually the first try settles it.
     *
     * Confidence alone isn't enough: a model reads an unknown alphabet as confident look-alike
     * letters (Russian through the Latin model comes out as Latin gibberish), so the text itself
     * must also be recognisable.
     */
    private suspend fun chooseScript(renderer: PdfRenderer, pages: List<Int>, onProgress: ImportProgressListener): OcrScript {
        val sample = withContext(Dispatchers.Default) { densestPage(renderer, pages.take(SAMPLE_PAGES)) }
            ?: return OcrScript.STANDARD // blank pages: nothing to read either way
        try {
            for (script in OcrScript.candidates()) {
                install(script, onProgress)
                onProgress.onProgress(0f, ImportStage.Recognizing(0, pages.size))
                val (text, score) = withContext(Dispatchers.Default) {
                    OcrEngine(models, script).use { engine ->
                        val lines = engine.read(sample)
                        PageLayout.toLines(lines, engine.rightToLeft).joinToString(" ") to confidence(lines)
                    }
                }
                val language = LanguageDetector.detect(text, fallback = "")
                Log.d(TAG, "Script ${script.id}: confidence $score, language '$language'")
                if (language.isEmpty() || score < READABLE) continue
                // Clearly a language with no voice (Chinese, Thai…): stop without trying more models.
                if (!LanguageDetector.isSupported(language)) throw UnsupportedLanguageException(language)
                if (script == OcrScript.STANDARD || language in script.languages) return script
            }
            throw OcrUnavailableException(
                "This scan's language isn't supported. ReadMee reads books in the 31 languages its voices speak.",
            )
        } finally {
            sample.recycle()
        }
    }

    /** The page with the most ink among [pages]: the best sample of the book's writing. */
    private fun densestPage(renderer: PdfRenderer, pages: List<Int>): Bitmap? {
        var best: Bitmap? = null
        var bestInk = 0f
        for (index in pages) {
            val bitmap = render(renderer, index) ?: continue
            val ink = inkCoverage(bitmap)
            if (ink > bestInk) {
                best?.recycle()
                best = bitmap
                bestInk = ink
            } else {
                bitmap.recycle()
            }
        }
        return best
    }

    private suspend fun install(script: OcrScript, onProgress: ImportProgressListener) {
        if (models.isInstalled(script)) return
        try {
            models.ensure(script) { done, total ->
                val fraction = if (total > 0) done.toFloat() / total else 0f
                onProgress.onProgress(fraction, ImportStage.DownloadingOcr(done, total))
            }
        } catch (e: IOException) {
            throw OcrUnavailableException(
                "This PDF is scanned. Connect to the internet once so ReadMee can download text recognition.",
            )
        }
    }

    /** Mean recognition confidence, weighted by line length. */
    private fun confidence(lines: List<OcrLine>): Float {
        val chars = lines.sumOf { it.text.length }
        if (chars < 40) return 0f
        return (lines.sumOf { it.confidence.toDouble() * it.text.length } / chars).toFloat()
    }

    /** Renders one page on white, or null when it is out of range or blank. */
    private fun render(renderer: PdfRenderer, index: Int): Bitmap? {
        if (index !in 0 until renderer.pageCount) return null
        val bitmap = renderer.openPage(index).use { page ->
            val scale = LONG_SIDE_PX.toFloat() / maxOf(page.width, page.height)
            Bitmap.createBitmap(
                (page.width * scale).roundToInt().coerceAtLeast(1),
                (page.height * scale).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            ).also {
                it.eraseColor(Color.WHITE)
                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
        if (inkCoverage(bitmap) < BLANK_INK) {
            bitmap.recycle()
            return null
        }
        return bitmap
    }

    /** Share of sampled pixels that are dark; near zero means a blank page. */
    private fun inkCoverage(bitmap: Bitmap): Float {
        val step = 4
        val row = IntArray(bitmap.width)
        var ink = 0
        var total = 0
        for (y in 0 until bitmap.height step step) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in row.indices step step) {
                val c = row[x]
                val luma = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                if (luma < 160) ink++
                total++
            }
        }
        return if (total == 0) 0f else ink.toFloat() / total
    }
}
