package com.readmee.app.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File

/** Renders a PDF's first page to a JPEG thumbnail used as the book cover. */
object CoverRenderer {

    private const val WIDTH = 480

    fun render(pdf: File, dest: File): Boolean = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount == 0) return false
                renderer.openPage(0).use { page ->
                    val ratio = page.height.toFloat() / page.width.coerceAtLeast(1)
                    val height = (WIDTH * ratio).toInt().coerceIn(WIDTH / 2, WIDTH * 2)
                    val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    if (inkCoverage(bitmap) < MIN_INK) {
                        // A plain text title page makes a dull cover; the app draws a designed one instead.
                        bitmap.recycle()
                        return false
                    }
                    dest.parentFile?.mkdirs()
                    dest.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    bitmap.recycle()
                    true
                }
            }
        }
    } catch (e: Exception) {
        Log.w("CoverRenderer", "Cover render failed for ${pdf.name}", e)
        false
    }

    private const val MIN_INK = 0.12f

    /** Fraction of sampled pixels that are not near-white. */
    private fun inkCoverage(bitmap: Bitmap): Float {
        var ink = 0
        var total = 0
        val step = 6
        for (y in 0 until bitmap.height step step) {
            for (x in 0 until bitmap.width step step) {
                val c = bitmap.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (r < 225 || g < 225 || b < 225) ink++
                total++
            }
        }
        return if (total == 0) 0f else ink.toFloat() / total
    }
}
