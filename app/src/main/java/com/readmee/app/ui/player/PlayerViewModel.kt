package com.readmee.app.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.readmee.app.data.model.Book
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.data.settings.AppSettings
import com.readmee.app.di.AppContainer
import com.readmee.app.playback.PlayerState
import com.readmee.app.playback.VoicePreviewer
import com.readmee.app.tts.ModelState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PlayerViewModel(
    val bookId: String,
    private val container: AppContainer,
) : ViewModel() {

    private val engine = container.playbackEngine
    private val previewer = VoicePreviewer(container.ttsEngine)
    private var previewJob: Job? = null

    val player: StateFlow<PlayerState> = engine.state

    val book: StateFlow<Book?> = container.bookRepository.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val modelState: StateFlow<ModelState> = container.modelManager.state

    private var loadRequested = false

    init {
        // Load the voice in the background so pressing play starts speaking sooner.
        if (container.modelManager.state.value is ModelState.Ready) {
            viewModelScope.launch { container.ttsEngine.initialize() }
        }
    }

    /**
     * Prepares this book in the engine, unless another book is playing right now:
     * browsing should never interrupt what you're listening to.
     */
    fun ensureLoaded() {
        val s = engine.state.value
        if (loadRequested || s.bookId == bookId || s.isPlaying || s.status == com.readmee.app.playback.PlayerStatus.Loading) return
        loadRequested = true
        viewModelScope.launch { engine.load(bookId) }
    }

    /** Switches playback to this book (used when another book was playing). */
    fun listenHere() {
        viewModelScope.launch { engine.load(bookId, autoplay = true) }
    }

    fun togglePlayPause() {
        previewer.stop()
        engine.togglePlayPause()
    }

    fun skipPassage(delta: Int) = engine.skipPassage(delta)
    fun nextChapter() = engine.nextChapter()
    fun previousChapter() = engine.previousChapter()
    fun seekToChapter(index: Int) = engine.seekToChunk(index, 0)
    fun seekToChunk(index: Int) = engine.seekToChunk(engine.state.value.chapterIndex, index)

    /** Tap on the text: play from that sentence. */
    fun playFrom(charOffset: Int) {
        previewer.stop()
        engine.seekTo(engine.state.value.chapterIndex, charOffset, forcePlay = true)
    }

    fun setSpeed(speed: Float) = engine.setSpeed(speed)
    fun setLanguage(code: String) = engine.setLanguage(code)
    fun setSleepTimer(minutes: Int) = engine.setSleepTimer(minutes)
    fun setSleepAtChapterEnd() = engine.setSleepAtChapterEnd()
    fun cancelSleepTimer() = engine.cancelSleepTimer()
    fun downloadModel() = container.modelManager.download()

    fun setVoice(voice: TtsVoice) {
        engine.setVoice(voice)
        val s = engine.state.value
        if (s.isPlaying) return
        // While paused, let the listener hear the new voice on the current passage.
        val sample = s.currentChunk?.text?.take(160) ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch { previewer.preview(sample, voice, s.language, s.speed) }
    }

    override fun onCleared() {
        previewer.stop()
    }

    companion object {
        fun factory(bookId: String, container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = PlayerViewModel(bookId, container) as T
        }
    }
}
