package com.readmee.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.data.settings.AppSettings
import com.readmee.app.data.settings.ThemeMode
import com.readmee.app.di.AppContainer
import com.readmee.app.ocr.OcrScript
import com.readmee.app.tts.ModelState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StorageInfo(val bookCount: Int = 0, val libraryBytes: Long = 0, val modelBytes: Long = 0, val ocrBytes: Long = 0)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val settingsRepo = container.settings
    private val engine = container.playbackEngine

    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val modelState: StateFlow<ModelState> = container.modelManager.state

    /** Whether text recognition for the chosen scan language is downloaded. */
    val ocrInstalled: StateFlow<Set<OcrScript>> = container.ocrModels.installed

    private val _storage = MutableStateFlow(StorageInfo())
    val storage: StateFlow<StorageInfo> = _storage.asStateFlow()

    init {
        viewModelScope.launch {
            combine(container.bookRepository.observeBooks(), modelState, ocrInstalled) { books, _, _ -> books.size }
                .collect { count ->
                    _storage.value = withContext(Dispatchers.IO) {
                        StorageInfo(
                            bookCount = count,
                            libraryBytes = container.bookRepository.libraryStorageBytes(),
                            modelBytes = container.modelFiles.sizeBytes(),
                            ocrBytes = container.ocrModels.sizeBytes(),
                        )
                    }
                }
        }
    }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsRepo.setDynamicColor(enabled) }
    fun setTextScale(scale: Float) = viewModelScope.launch { settingsRepo.setTextScale(scale) }
    fun setAutoScroll(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoScroll(enabled) }
    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settingsRepo.setKeepScreenOn(enabled) }
    fun deleteOcr() = container.ocrModels.delete()
    fun setVoice(voice: TtsVoice) = engine.setVoice(voice)
    fun setSpeed(speed: Float) = engine.setSpeed(speed)

    fun downloadModel() = container.modelManager.download()
    fun cancelDownload() = container.modelManager.cancel()

    fun deleteModel() {
        engine.pause()
        container.modelManager.delete()
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(container) as T
        }
    }
}
