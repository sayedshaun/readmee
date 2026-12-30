package com.readmee.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.readmee.app.data.settings.AppSettings
import com.readmee.app.data.settings.ThemeMode
import com.readmee.app.service.ImportService
import com.readmee.app.ui.ReadMeeNavHost
import com.readmee.app.ui.theme.ReadMeeTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val ACTION_OPEN_PLAYER = "com.readmee.app.action.OPEN_PLAYER"
        const val ACTION_OPEN_BOOK = "com.readmee.app.action.OPEN_BOOK"
        const val EXTRA_BOOK_ID = "book_id"
    }

    private val container by lazy { ReadMeeApp.from(this).container }

    /** A book the UI should open (from a notification), consumed by the nav host. */
    private val pendingBook = mutableStateOf<String?>(null)

    private val pdfPicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> uris.forEach(::importPdf) }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            ReadMeeTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) {
                ReadMeeNavHost(
                    container = container,
                    onPickPdf = {
                        askForNotificationPermission()
                        pdfPicker.launch(arrayOf("application/pdf", "application/epub+zip"))
                    },
                    pendingBook = pendingBook.value,
                    onPendingBookConsumed = { pendingBook.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let(::importPdf)

            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.let(::importPdf)

            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.forEach(::importPdf)

            ACTION_OPEN_PLAYER -> container.playbackEngine.state.value.bookId?.let { pendingBook.value = it }

            ACTION_OPEN_BOOK -> intent.getStringExtra(EXTRA_BOOK_ID)?.let { pendingBook.value = it }

            debugImportAction -> if (BuildConfig.DEBUG) {
                // Debug builds only: import a PDF pushed into the app's own external folder.
                val dir = getExternalFilesDir(null) ?: return
                val file = java.io.File(dir, intent.getStringExtra("name") ?: return)
                if (file.canonicalPath.startsWith(dir.canonicalPath) && file.exists()) {
                    ImportService.startImport(this, Uri.fromFile(file))
                }
            }
        }
    }

    private val debugImportAction = "com.readmee.app.DEBUG_IMPORT"

    private fun importPdf(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        askForNotificationPermission()
        ImportService.startImport(this, uri)
    }

    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
