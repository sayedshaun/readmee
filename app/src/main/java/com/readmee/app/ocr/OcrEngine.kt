package com.readmee.app.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import java.io.Closeable
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * PaddleOCR on ONNX Runtime: a detector finds text lines, a recognizer reads each one.
 * Pages are straightened first when the lines are tilted (a skewed scan otherwise
 * makes neighbouring lines bleed into each crop).
 */
class OcrEngine(models: OcrModels, val script: OcrScript) : Closeable {

    companion object {
        private const val DET_MAX_SIDE = 1536
        private const val DET_THRESHOLD = 0.2f
        private const val BOX_THRESHOLD = 0.45f
        private const val UNCLIP_RATIO = 1.4f
        private const val REC_HEIGHT = 48
        private const val REC_MAX_WIDTH = 3200
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f) // BGR order, as the model was trained
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        private val ltrRun = Regex("[a-zA-Z0-9 :*./%+-]")
    }

    private val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
    private val detector = OnnxModel(File(models.dir, OcrModels.DETECTOR), threads)
    private val recognizer = try {
        OnnxModel(File(models.dir, OcrModels.recognizer(script)), threads)
    } catch (e: Throwable) {
        detector.close()
        throw e
    }
    private val characters = parseDictionary(File(models.dir, OcrModels.dictionary(script)))
    val rightToLeft = script == OcrScript.ARABIC

    private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Recognizes every line on [page] (white background). Coordinates are in the returned image. */
    fun read(page: Bitmap): List<OcrLine> {
        var image = page
        var (boxes, skew) = detect(image)
        if (abs(skew) in 0.25f..10f) {
            image = rotate(page, -skew)
            boxes = detect(image).first
        }
        val lines = boxes.mapNotNull { recognize(image, it) }
        if (image !== page) image.recycle()
        return lines
    }

    // ---- Detection ----

    private fun detect(image: Bitmap): Pair<List<Box>, Float> {
        val scale = minOf(1f, DET_MAX_SIDE.toFloat() / maxOf(image.width, image.height))
        val w = ((image.width * scale / 32f).roundToInt() * 32).coerceAtLeast(32)
        val h = ((image.height * scale / 32f).roundToInt() * 32).coerceAtLeast(32)
        val resized = Bitmap.createScaledBitmap(image, w, h, true)
        val pixels = IntArray(w * h)
        resized.getPixels(pixels, 0, w, 0, 0, w, h)
        if (resized !== image) resized.recycle()

        val plane = w * h
        val input = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            input[i] = ((p and 0xFF) / 255f - MEAN[0]) / STD[0] // B
            input[plane + i] = ((p shr 8 and 0xFF) / 255f - MEAN[1]) / STD[1] // G
            input[2 * plane + i] = ((p shr 16 and 0xFF) / 255f - MEAN[2]) / STD[2] // R
        }
        val prob = FloatArray(plane)
        detector.run(input, longArrayOf(1, 3, h.toLong(), w.toLong())).values.copyInto(prob, endIndex = plane)
        return components(prob, w, h, image.width / w.toFloat(), image.height / h.toFloat())
    }

    /** Connected regions of the probability map become boxes; long ones also vote on page skew. */
    private fun components(prob: FloatArray, w: Int, h: Int, sx: Float, sy: Float): Pair<List<Box>, Float> {
        val seen = BooleanArray(prob.size)
        val queue = IntArray(prob.size)
        val boxes = mutableListOf<Box>()
        val angles = mutableListOf<Pair<Float, Int>>()
        for (start in prob.indices) {
            if (seen[start] || prob[start] <= DET_THRESHOLD) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var x0 = w
            var x1 = 0
            var y0 = h
            var y1 = 0
            var n = 0
            var total = 0.0
            var sumX = 0.0
            var sumY = 0.0
            var sumXX = 0.0
            var sumYY = 0.0
            var sumXY = 0.0
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                n++
                total += prob[i]
                sumX += x
                sumY += y
                sumXX += x.toDouble() * x
                sumYY += y.toDouble() * y
                sumXY += x.toDouble() * y
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
                if (x > 0) visit(i - 1, prob, seen, queue, tail).also { if (it) tail++ }
                if (x < w - 1) visit(i + 1, prob, seen, queue, tail).also { if (it) tail++ }
                if (y > 0) visit(i - w, prob, seen, queue, tail).also { if (it) tail++ }
                if (y < h - 1) visit(i + w, prob, seen, queue, tail).also { if (it) tail++ }
            }
            val bw = x1 - x0 + 1
            val bh = y1 - y0 + 1
            if (minOf(bw, bh) < 3 || total / n < BOX_THRESHOLD) continue
            if (bw > 4 * bh) {
                val mx = sumX / n
                val my = sumY / n
                val cxx = sumXX / n - mx * mx
                val cyy = sumYY / n - my * my
                val cxy = sumXY / n - mx * my
                angles += Math.toDegrees(0.5 * atan2(2 * cxy, cxx - cyy)).toFloat() to bw
            }
            // Grow the shrunk text kernel back to the full line, as the model was trained to expect.
            val d = bw * bh * UNCLIP_RATIO / (2f * (bw + bh))
            boxes += Box((x0 - d) * sx, (y0 - d) * sy, (x1 + 1 + d) * sx, (y1 + 1 + d) * sy)
        }
        return boxes to weightedMedian(angles)
    }

    private fun visit(i: Int, prob: FloatArray, seen: BooleanArray, queue: IntArray, tail: Int): Boolean {
        if (seen[i] || prob[i] <= DET_THRESHOLD) return false
        seen[i] = true
        queue[tail] = i
        return true
    }

    private fun weightedMedian(values: List<Pair<Float, Int>>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sortedBy { it.first }
        val half = sorted.sumOf { it.second } / 2.0
        var acc = 0.0
        for ((angle, weight) in sorted) {
            acc += weight
            if (acc >= half) return angle
        }
        return sorted.last().first
    }

    private fun rotate(page: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { setRotate(degrees, page.width / 2f, page.height / 2f) }
        val bounds = RectF(0f, 0f, page.width.toFloat(), page.height.toFloat()).also { matrix.mapRect(it) }
        matrix.postTranslate(-bounds.left, -bounds.top)
        val out = Bitmap.createBitmap(bounds.width().roundToInt(), bounds.height().roundToInt(), Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(page, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out
    }

    // ---- Recognition ----

    private fun recognize(image: Bitmap, box: Box): OcrLine? {
        val left = box.left.roundToInt().coerceIn(0, image.width - 1)
        val top = box.top.roundToInt().coerceIn(0, image.height - 1)
        val right = box.right.roundToInt().coerceIn(left + 1, image.width)
        val bottom = box.bottom.roundToInt().coerceIn(top + 1, image.height)
        val cw = right - left
        val ch = bottom - top
        if (ch < 4 || cw < 4) return null

        val width = ceil(REC_HEIGHT * cw / ch.toFloat()).toInt().coerceIn(16, REC_MAX_WIDTH)
        val crop = Bitmap.createBitmap(image, left, top, cw, ch)
        val scaled = Bitmap.createScaledBitmap(crop, width, REC_HEIGHT, true)
        val pixels = IntArray(width * REC_HEIGHT)
        scaled.getPixels(pixels, 0, width, 0, 0, width, REC_HEIGHT)
        if (scaled !== crop) scaled.recycle()
        crop.recycle()

        val plane = width * REC_HEIGHT
        val input = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            input[i] = (p and 0xFF) / 127.5f - 1f
            input[plane + i] = (p shr 8 and 0xFF) / 127.5f - 1f
            input[2 * plane + i] = (p shr 16 and 0xFF) / 127.5f - 1f
        }

        val text = StringBuilder()
        var confidence = 0.0
        var count = 0
        recognizer.run(input, longArrayOf(1, 3, REC_HEIGHT.toLong(), width.toLong())).let { output ->
            run {
                val steps = output.shape[1].toInt() // shape: [1, steps, classes]
                val classes = output.shape[2].toInt()
                val scores = output.values
                var previous = -1
                for (t in 0 until steps) {
                    var best = 0
                    var bestScore = scores[t * classes]
                    for (c in 1 until classes) {
                        val s = scores[t * classes + c]
                        if (s > bestScore) {
                            bestScore = s
                            best = c
                        }
                    }
                    // CTC: index 0 is "blank"; repeats collapse unless separated by a blank.
                    if (best != 0 && best != previous) {
                        text.append(characters.getOrElse(best - 1) { " " })
                        confidence += bestScore
                        count++
                    }
                    previous = best
                }
            }
        }
        if (count == 0) return null
        val line = if (rightToLeft) reverseRtl(text.toString()) else text.toString()
        return OcrLine(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), line.trim(), (confidence / count).toFloat())
    }

    /** The recognizer reads right-to-left scripts in visual order; flip them, keeping numbers and Latin runs intact. */
    private fun reverseRtl(text: String): String {
        val parts = mutableListOf<String>()
        val run = StringBuilder()
        for (c in text) {
            if (ltrRun.matches(c.toString())) {
                run.append(c)
            } else {
                if (run.isNotEmpty()) {
                    parts += run.toString()
                    run.setLength(0)
                }
                parts += c.toString()
            }
        }
        if (run.isNotEmpty()) parts += run.toString()
        return parts.asReversed().joinToString("")
    }

    override fun close() {
        detector.close()
        recognizer.close()
    }
}

/** Reads PaddleOCR's character list from the model's inference.yml ("character_dict:" YAML list). */
internal fun parseDictionary(yml: File): List<String> {
    val out = ArrayList<String>()
    var inside = false
    yml.forEachLine { raw ->
        if (!inside) {
            if (raw.trim() == "character_dict:") inside = true
            return@forEachLine
        }
        if (out.isNotEmpty() && !raw.trimStart().startsWith("- ") && raw.isNotBlank()) {
            inside = false
            return@forEachLine
        }
        val item = raw.trimStart().removePrefix("- ")
        if (!raw.trimStart().startsWith("- ")) return@forEachLine
        out += when {
            item.length >= 2 && item.startsWith("'") && item.endsWith("'") -> item.substring(1, item.length - 1).replace("''", "'")
            item.length >= 2 && item.startsWith("\"") && item.endsWith("\"") -> unescapeDoubleQuoted(item.substring(1, item.length - 1))
            else -> item
        }
    }
    return out
}

private fun unescapeDoubleQuoted(s: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) {
            when (val n = s[i + 1]) {
                'u' -> if (i + 6 <= s.length) {
                    out.append(s.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 6
                    continue
                }

                'x' -> if (i + 4 <= s.length) {
                    out.append(s.substring(i + 2, i + 4).toInt(16).toChar())
                    i += 4
                    continue
                }

                'n' -> {
                    out.append('\n')
                    i += 2
                    continue
                }

                't' -> {
                    out.append('\t')
                    i += 2
                    continue
                }

                else -> {
                    out.append(n)
                    i += 2
                    continue
                }
            }
        }
        out.append(c)
        i++
    }
    return out.toString()
}
