package com.readmee.app.di

import android.content.Context
import androidx.room.Room
import com.readmee.app.data.local.ReadMeeDatabase
import com.readmee.app.data.repository.BookRepository
import com.readmee.app.data.settings.SettingsRepository
import com.readmee.app.ocr.OcrModels
import com.readmee.app.ocr.OcrPageReader
import com.readmee.app.pdf.EpubTextExtractor
import com.readmee.app.pdf.PdfBoxTextExtractor
import com.readmee.app.pdf.PdfTextExtractor
import com.readmee.app.playback.PlaybackEngine
import com.readmee.app.service.PlaybackService
import com.readmee.app.tts.ModelFiles
import com.readmee.app.tts.ModelManager
import com.readmee.app.tts.SherpaOnnxTextToSpeechEngine
import com.readmee.app.tts.TextToSpeechEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-rolled dependency container; every dependency is constructor-injected. */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    /** Lives as long as the process: owns playback and downloads. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: ReadMeeDatabase by lazy {
        Room.databaseBuilder(appContext, ReadMeeDatabase::class.java, ReadMeeDatabase.NAME)
            .addMigrations(ReadMeeDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()
    }

    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    val ocrModels: OcrModels by lazy { OcrModels(appContext) }

    private val pdfExtractor: PdfTextExtractor by lazy {
        PdfBoxTextExtractor(appContext, OcrPageReader(ocrModels))
    }

    val bookRepository: BookRepository by lazy {
        BookRepository(
            bookDao = database.bookDao(),
            chapterDao = database.chapterDao(),
            positionDao = database.playbackPositionDao(),
            pdfExtractor = pdfExtractor,
            epubExtractor = EpubTextExtractor(),
            filesDir = appContext.filesDir,
        )
    }

    val modelFiles: ModelFiles by lazy { ModelFiles(appContext) }

    val ttsEngine: TextToSpeechEngine by lazy { SherpaOnnxTextToSpeechEngine(modelFiles) }

    val modelManager: ModelManager by lazy { ModelManager(modelFiles, ttsEngine, appScope) }

    val playbackEngine: PlaybackEngine by lazy {
        PlaybackEngine(appContext, ttsEngine, bookRepository, settings, appScope).also { engine ->
            engine.onPlaybackStarted = { PlaybackService.start(appContext) }
        }
    }
}
