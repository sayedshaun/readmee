package com.readmee.app.tts

import android.content.Context
import com.readmee.app.net.ResumableDownloader
import com.readmee.app.net.SizeManifest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Location and completeness of the on-device voice model. */
class ModelFiles(context: Context) {
    val dir = File(context.applicationContext.filesDir, "tts-model")

    private val manifest = SizeManifest(File(dir, "manifest.txt"))

    /** Complete only when every file matches the size recorded after a verified download. */
    fun isComplete(): Boolean = manifest.matches(dir, FILES)

    fun writeManifest(sizes: Map<String, Long>) = manifest.write(sizes)

    fun sizeBytes(): Long = FILES.sumOf { File(dir, it).length() }

    companion object {
        val FILES = listOf(
            "duration_predictor.int8.onnx",
            "text_encoder.int8.onnx",
            "vector_estimator.int8.onnx",
            "vocoder.int8.onnx",
            "tts.json",
            "unicode_indexer.bin",
            "voice.bin",
        )
    }
}

sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Downloading(val progress: Float, val bytesDone: Long, val bytesTotal: Long) : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Downloads the voice model once. Files are written to ".part" files and only
 * renamed when complete, so an interrupted download is resumed (HTTP Range)
 * instead of being mistaken for a finished one.
 */
class ModelManager(private val files: ModelFiles, private val tts: TextToSpeechEngine, private val scope: CoroutineScope) {
    companion object {
        private const val BASE_URL =
            "https://huggingface.co/SayedShaun/supertonic-3-sherpa-onnx-int8/resolve/main"
    }

    private val downloader = ResumableDownloader()

    private val _state = MutableStateFlow<ModelState>(
        if (files.isComplete()) ModelState.Ready else ModelState.NotDownloaded,
    )
    val state: StateFlow<ModelState> = _state.asStateFlow()

    private var job: Job? = null

    fun download() {
        if (job?.isActive == true || files.isComplete()) {
            if (files.isComplete()) _state.value = ModelState.Ready
            return
        }
        job = scope.launch {
            _state.value = ModelState.Downloading(0f, 0, 0)
            try {
                downloadAll()
                _state.value = ModelState.Ready
                // Warm the engine so the first play starts quickly.
                tts.initialize()
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.value = ModelState.NotDownloaded
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ModelManager", "Model download failed", e)
                _state.value = ModelState.Failed(
                    if (e is IOException) {
                        "Download interrupted. Check your connection and try again."
                    } else {
                        e.message ?: "Download failed"
                    },
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Deletes the model (e.g. if it is corrupt) so it can be downloaded again. */
    fun delete() {
        cancel()
        tts.release()
        files.dir.deleteRecursively()
        _state.value = ModelState.NotDownloaded
    }

    private suspend fun downloadAll() {
        val items = ModelFiles.FILES.map { ResumableDownloader.Item("$BASE_URL/$it", File(files.dir, it)) }
        val sizes = downloader.download(items) { done, total ->
            _state.value = ModelState.Downloading(
                progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f,
                bytesDone = done,
                bytesTotal = total,
            )
        }
        files.writeManifest(sizes.mapKeys { it.key.name })
    }
}
