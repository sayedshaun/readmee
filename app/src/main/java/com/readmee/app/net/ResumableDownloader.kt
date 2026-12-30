package com.readmee.app.net

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads files so that an interrupted download is resumed rather than
 * restarted or mistaken for a finished one: bytes go to "<name>.part" (continued
 * with HTTP Range) and the file is renamed only once its size matches the server's.
 */
class ResumableDownloader(private val client: OkHttpClient = sharedClient) {

    data class Item(val url: String, val dest: File)

    /**
     * Downloads every item that is missing or incomplete; files already matching the
     * server size are kept. Returns the verified size of each destination file.
     */
    suspend fun download(items: List<Item>, onProgress: (bytesDone: Long, bytesTotal: Long) -> Unit): Map<File, Long> =
        withContext(Dispatchers.IO) {
            val sizes = items.associate { item ->
                item.dest to (
                    contentLength(item.url).takeIf { it > 0 }
                        ?: throw IOException("Couldn't reach the download server")
                    )
            }
            val total = sizes.values.sum()
            var done = 0L
            val pending = items.filter { item ->
                if (item.dest.length() == sizes.getValue(item.dest)) {
                    done += item.dest.length()
                    false
                } else {
                    item.dest.delete()
                    true
                }
            }
            done += pending.sumOf { partOf(it.dest).length() }
            onProgress(done, total)

            for (item in pending) {
                coroutineContext.ensureActive()
                val expected = sizes.getValue(item.dest)
                val part = partOf(item.dest).also { it.parentFile?.mkdirs() }
                if (part.length() > expected) {
                    done -= part.length()
                    part.delete()
                }
                val existing = part.length()
                if (existing < expected) {
                    val request = Request.Builder().url(item.url)
                        .header("Accept-Encoding", "identity") // exact bytes, so sizes and Range offsets line up
                        .apply { if (existing > 0) header("Range", "bytes=$existing-") }
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("Server error ${response.code}")
                        val append = response.code == 206
                        if (!append) done -= existing
                        val body = response.body ?: throw IOException("Empty response")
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
                                        onProgress(done, total)
                                    }
                                }
                            }
                        }
                    }
                }
                if (part.length() != expected) {
                    part.delete()
                    throw IOException("Incomplete download")
                }
                if (!part.renameTo(item.dest)) throw IOException("Could not save ${item.dest.name}")
                onProgress(done, total)
            }
            sizes
        }

    private fun partOf(dest: File) = File(dest.parentFile, "${dest.name}.part")

    private fun contentLength(url: String): Long {
        val request = Request.Builder().url(url).head()
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { response ->
            return response.header("Content-Length")?.toLongOrNull() ?: -1L
        }
    }

    companion object {
        val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}

/** A "name=size" list written after a verified download; files count as installed only if they still match. */
class SizeManifest(private val file: File) {

    fun write(sizes: Map<String, Long>) {
        file.parentFile?.mkdirs()
        file.writeText(sizes.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

    fun read(): Map<String, Long> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            file.readLines().mapNotNull { line ->
                val parts = line.split('=', limit = 2)
                if (parts.size != 2) null else parts[0] to parts[1].trim().toLong()
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    /** True when every named file in [dir] exists with its recorded size. */
    fun matches(dir: File, names: Collection<String>): Boolean {
        val sizes = read()
        return names.all { name -> sizes[name]?.let { File(dir, name).length() == it } == true }
    }
}
