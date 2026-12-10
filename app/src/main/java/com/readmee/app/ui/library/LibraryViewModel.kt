package com.readmee.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.readmee.app.data.model.Book
import com.readmee.app.di.AppContainer
import com.readmee.app.playback.PlayerState
import com.readmee.app.service.ImportEvent
import com.readmee.app.service.ImportProgress
import com.readmee.app.service.ImportService
import com.readmee.app.tts.ModelState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.bookRepository
    private val engine = container.playbackEngine

    /** Null until the database has answered, so the UI never flashes an empty state. */
    val books: StateFlow<List<Book>?> = repository.observeBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val modelState: StateFlow<ModelState> = container.modelManager.state
    val importProgress: StateFlow<ImportProgress?> = ImportService.progress
    val importEvents: SharedFlow<ImportEvent> = ImportService.events
    val player: StateFlow<PlayerState> = engine.state

    fun downloadModel() = container.modelManager.download()

    /** Plays [bookId] from where it was left, or pauses it if it is the one playing. */
    fun playOrPause(bookId: String) {
        val s = engine.state.value
        if (s.bookId == bookId && s.isPlaying) {
            engine.pause()
            return
        }
        viewModelScope.launch { engine.load(bookId, autoplay = true) }
    }

    fun rename(bookId: String, title: String) {
        viewModelScope.launch {
            repository.renameBook(bookId, title)
            repository.getBook(bookId)?.let(engine::updateBook)
        }
    }

    fun delete(bookId: String) {
        if (engine.state.value.bookId == bookId) engine.close()
        viewModelScope.launch { repository.deleteBook(bookId) }
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(container) as T
        }
    }
}
