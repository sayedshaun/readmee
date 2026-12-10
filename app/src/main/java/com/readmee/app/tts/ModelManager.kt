package com.readmee.app.tts

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Location and completeness of the on-device voice model. */
class ModelFiles(context: Context) {
    val dir = File(context.applicationContext.filesDir, "tts-model")

    private val manifest = File(dir, "manifest.txt")

    /** Complete only when every file matches the size recorded after a verified download. */
    fun isComplete(): Boolean {
        if (!manifest.exists()) return false
        val sizes = runCatching {
            manifest.readLines().mapNotNull { line ->
                val (name, size) = line.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                name to size.trim().toLong()
            }.toMap()
        }.getOrNull() ?: return false
        return FILES.all { name ->
            val expected = sizes[name] ?: return false
            File(dir, name).length() == expected
        }
    }

    fun writeManifest(sizes: Map<String, Long>) {
        manifest.writeText(sizes.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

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
class ModelManager(
    private val files: ModelFiles,
    private val tts: TextToSpeechEngine,
    private val scope: CoroutineScope,
) {
    companion object {
        private const val BASE_URL =
            "https://huggingface.co/SayedShaun/supertonic-3-sherpa-onnx-int8/resolve/main"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _state = MutableStateFlow<ModelState>(
        if (files.isComplete()) ModelState.Ready else ModelState.NotDownloaded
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
                withContext(Dispatchers.IO) { downloadAll() }
                _state.value = ModelState.Ready
                // Warm the engine so the first play starts quickly.
                tts.initialize()
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.value = ModelState.NotDownloaded
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ModelManager", "Model download failed", e)
                _state.value = ModelState.Failed(
                    if (e is IOException) "Download interrupted. Check your connection and try again."
                    else e.message ?: "Download failed"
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
        files.dir.mkdirs()

        // Exact sizes from the server; existing files that match are kept.
        val sizes = ModelFiles.FILES.associateWith { name ->
            contentLength(name).takeIf { it > 0 }
                ?: throw IOException("Couldn't reach the download server")
        }
        val total = sizes.values.sum()
        var done = 0L
        val pending = ModelFiles.FILES.filter { name ->
            val dest = File(files.dir, name)
            if (dest.length() == sizes.getValue(name)) {
                done += dest.length(); false
            } else {
                dest.delete(); true
            }
        }
        done += pending.sumOf { File(files.dir, "$it.part").length() }

        for (name in pending) {
            coroutineContext.ensureActive()
            val expected = sizes.getValue(name)
            val dest = File(files.dir, name)
            val part = File(files.dir, "$name.part")
            if (part.length() > expected) {
                done -= part.length()
                part.delete()
            }
            val existing = part.length()
            if (existing < expected) {
                val request = Request.Builder().url("$BASE_URL/$name")
                    .header("Accept-Encoding", "identity") // exact bytes, so sizes and Range offsets line up
                    .apply { if (existing > 0) header("Range", "bytes=$existing-") }
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Server error ${response.code} for $name")
                    val append = response.code == 206
                    if (!append) done -= existing
                    val body = response.body ?: throw IOException("Empty response for $name")
                    body.byteStream().use { input ->
                        FileOutputStream(part, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var lastEmit = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 150) {
                                    lastEmit = now
                                    _state.value = ModelState.Downloading(
                                        progress = (done.toFloat() / total).coerceIn(0f, 1f),
                                        bytesDone = done,
                                        bytesTotal = total,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (part.length() != expected) {
                part.delete()
                throw IOException("Incomplete download for $name")
            }
            if (!part.renameTo(dest)) throw IOException("Could not save $name")
        }
        files.writeManifest(sizes)
    }

    private fun contentLength(name: String): Long {
        val request = Request.Builder().url("$BASE_URL/$name").head()
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { response ->
            return response.header("Content-Length")?.toLongOrNull() ?: -1L
        }
    }
}
