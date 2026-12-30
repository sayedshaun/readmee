package com.readmee.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.readmee.app.MainActivity
import com.readmee.app.R
import com.readmee.app.ReadMeeApp
import com.readmee.app.pdf.EpubDrmException
import com.readmee.app.pdf.ImportStage
import com.readmee.app.pdf.OcrUnavailableException
import com.readmee.app.pdf.PdfNoTextException
import com.readmee.app.pdf.PdfPasswordProtectedException
import com.readmee.app.pdf.PdfUnreadableException
import com.readmee.app.pdf.UnsupportedLanguageException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Progress of the import currently running. */
data class ImportProgress(val fileName: String, val progress: Float, val queued: Int, val stage: ImportStage = ImportStage.Reading)

/** A short, human description of an import stage. */
fun ImportStage.describe(progress: Float): String = when (this) {
    ImportStage.Reading -> "Reading pages · ${(progress * 100).toInt()}%"

    is ImportStage.DownloadingOcr ->
        "Downloading text recognition · ${bytesDone / 1_000_000} of ${(bytesTotal / 1_000_000).coerceAtLeast(1)} MB"

    is ImportStage.Recognizing -> "Recognizing scanned pages · $page of $pageCount"

    ImportStage.Chapters -> "Finding chapters"
}

sealed interface ImportEvent {
    data class Imported(val bookId: String, val title: String) : ImportEvent
    data class Failed(val fileName: String, val message: String) : ImportEvent
}

/**
 * Imports PDFs one after another in the foreground, so a large book keeps
 * importing when the app is closed. Progress is published for the library.
 */
class ImportService : Service() {

    companion object {
        const val CHANNEL_ID = "import_channel"
        private const val NOTIFICATION_ID = 1002
        private const val RESULT_NOTIFICATION_ID = 1003
        private const val TAG = "ImportService"
        private const val EXTRA_URI = "pdf_uri"

        private val _progress = MutableStateFlow<ImportProgress?>(null)
        val progress: StateFlow<ImportProgress?> = _progress.asStateFlow()

        private val _events = MutableSharedFlow<ImportEvent>(extraBufferCapacity = 8)
        val events: SharedFlow<ImportEvent> = _events.asSharedFlow()

        fun startImport(context: Context, uri: Uri) {
            val intent = Intent(context, ImportService::class.java)
                .putExtra(EXTRA_URI, uri.toString())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = Channel<Uri>(Channel.UNLIMITED)
    private var queued = 0
    private var lastNotified = 0L

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (uri in queue) {
                importOne(uri)
                queued--
                if (queued <= 0) {
                    _progress.value = null
                    ServiceCompat.stopForeground(this@ImportService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(buildProgressNotification(getString(R.string.import_preparing), 0f))
        val uri = intent?.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        if (uri != null) {
            queued++
            queue.trySend(uri)
        } else if (queued <= 0) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun importOne(uri: Uri) {
        val container = ReadMeeApp.from(this).container
        val name = displayName(uri)
        val baseName = name.substringBeforeLast('.')
        _progress.value = ImportProgress(baseName, 0f, queued - 1)
        updateProgress(baseName, 0f)

        val temp = File.createTempFile("import", ".book", cacheDir)
        try {
            withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                } ?: throw PdfUnreadableException(null)
            }
            val book = container.bookRepository.importBook(temp, baseName) { p, stage ->
                _progress.value = ImportProgress(baseName, p, queued - 1, stage)
                updateProgress(baseName, p, stage)
            }
            _events.tryEmit(ImportEvent.Imported(book.id, book.title))
            showResult(getString(R.string.import_done_title), book.title, book.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Import failed for $name", e)
            val message = when (e) {
                is PdfPasswordProtectedException, is PdfNoTextException, is PdfUnreadableException,
                is OcrUnavailableException, is EpubDrmException, is UnsupportedLanguageException,
                -> e.message!!

                is SecurityException -> "ReadMee no longer has permission to open this file."

                is OutOfMemoryError -> "This PDF is too large to import on this device."

                else -> "Something went wrong while importing."
            }
            _events.tryEmit(ImportEvent.Failed(baseName, message))
            showResult(getString(R.string.import_failed_title, baseName), message, null)
        } finally {
            withContext(Dispatchers.IO) { temp.delete() }
        }
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
    }

    private fun goForeground(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
        }
    }

    private fun updateProgress(name: String, progress: Float, stage: ImportStage = ImportStage.Reading) {
        val now = System.currentTimeMillis()
        if (now - lastNotified < 400 && progress < 1f) return
        lastNotified = now
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildProgressNotification(name, progress, stage.describe(progress)))
    }

    private fun buildProgressNotification(text: String, progress: Float, detail: String? = null): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_import)
            .setContentTitle(getString(R.string.import_in_progress))
            .setContentText(text)
            .setSubText(detail)
            .setProgress(100, (progress * 100).toInt(), progress <= 0f)
            .setContentIntent(openAppIntent(null))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()

    private fun showResult(title: String, text: String, bookId: String?) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent(bookId))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(RESULT_NOTIFICATION_ID + (bookId?.hashCode() ?: 0), notification)
    }

    private fun openAppIntent(bookId: String?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (bookId != null) {
                action = MainActivity.ACTION_OPEN_BOOK
                putExtra(MainActivity.EXTRA_BOOK_ID, bookId)
            }
        }
        return PendingIntent.getActivity(
            this,
            bookId?.hashCode() ?: 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _progress.value = null
        scope.cancel()
        super.onDestroy()
    }
}
