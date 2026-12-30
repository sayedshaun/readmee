package com.readmee.app.ocr

import android.content.Context
import com.readmee.app.net.ResumableDownloader
import com.readmee.app.net.SizeManifest
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A text-recognition model for one family of writing systems (PaddleOCR, Apache-2.0).
 * Together they cover every language the voices speak; [languages] lists which.
 */
enum class OcrScript(val id: String, val repo: String, val languages: Set<String>) {
    /** PP-OCRv6: Latin-script languages, Greek and Japanese. */
    STANDARD(
        "standard",
        "PP-OCRv6_small_rec_onnx",
        setOf(
            "en", "es", "fr", "de", "it", "pt", "nl", "pl", "cs", "ro", "hu", "fi", "sv", "da",
            "tr", "vi", "id", "el", "ja", "hr", "sk", "sl", "et", "lt", "lv",
        ),
    ),

    // Fallbacks in the order they're tried: by how many readers each serves.
    CYRILLIC("cyrillic", "cyrillic_PP-OCRv5_mobile_rec_onnx", setOf("ru", "uk", "bg")),
    ARABIC("arabic", "arabic_PP-OCRv5_mobile_rec_onnx", setOf("ar")),
    DEVANAGARI("devanagari", "devanagari_PP-OCRv5_mobile_rec_onnx", setOf("hi")),
    KOREAN("korean", "korean_PP-OCRv5_mobile_rec_onnx", setOf("ko")),
    ;

    companion object {
        /**
         * The order to try scripts on a scan: the standard model, then the script of the
         * phone's language, then the rest. Nobody picks a language; the page decides.
         */
        fun candidates(): List<OcrScript> {
            val device = Locale.getDefault().language
            val local = entries.firstOrNull { device in it.languages }
            return (listOfNotNull(STANDARD, local) + entries).distinct()
        }
    }
}

/** Downloads (on demand) and locates the shared text detector and per-script recognizers. */
class OcrModels(context: Context) {

    companion object {
        private const val HF = "https://huggingface.co/PaddlePaddle"
        private const val DETECTOR_REPO = "PP-OCRv6_small_det_onnx"
        const val DETECTOR = "det.onnx"
        fun recognizer(script: OcrScript) = "rec-${script.id}.onnx"
        fun dictionary(script: OcrScript) = "rec-${script.id}.yml"
    }

    val dir = File(context.applicationContext.filesDir, "ocr-model")
    private val manifest = SizeManifest(File(dir, "manifest.txt"))
    private val downloader = ResumableDownloader()
    private val lock = Mutex()

    private val _installed = MutableStateFlow(scan())

    /** Scripts whose models are fully downloaded. */
    val installed: StateFlow<Set<OcrScript>> = _installed.asStateFlow()

    private fun filesFor(script: OcrScript) = listOf(DETECTOR, recognizer(script), dictionary(script))

    private fun scan(): Set<OcrScript> = OcrScript.entries.filter { manifest.matches(dir, filesFor(it)) }.toSet()

    fun isInstalled(script: OcrScript) = script in _installed.value

    /** Downloads the detector and [script]'s recognizer if needed. */
    suspend fun ensure(script: OcrScript, onProgress: (done: Long, total: Long) -> Unit) = lock.withLock {
        if (manifest.matches(dir, filesFor(script))) return@withLock
        val items = listOf(
            ResumableDownloader.Item("$HF/$DETECTOR_REPO/resolve/main/inference.onnx", File(dir, DETECTOR)),
            ResumableDownloader.Item("$HF/${script.repo}/resolve/main/inference.onnx", File(dir, recognizer(script))),
            ResumableDownloader.Item("$HF/${script.repo}/resolve/main/inference.yml", File(dir, dictionary(script))),
        )
        val sizes = downloader.download(items, onProgress)
        manifest.write(manifest.read() + sizes.mapKeys { it.key.name })
        _installed.value = scan()
    }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    fun delete() {
        dir.deleteRecursively()
        _installed.value = emptySet()
    }
}
