package com.readmee.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.readmee.app.data.model.Book
import com.readmee.app.data.model.Chapter
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.data.repository.BookRepository
import com.readmee.app.data.settings.SettingsRepository
import com.readmee.app.text.LanguageDetector
import com.readmee.app.tts.TextChunk
import com.readmee.app.tts.TextChunker
import com.readmee.app.tts.TextToSpeechEngine
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PlayerStatus { Idle, Loading, Buffering, Playing, Paused, Completed, Error }

sealed interface SleepTimer {
    /** Pause at [endsAtElapsed] (SystemClock.elapsedRealtime). */
    data class At(val endsAtElapsed: Long, val durationMs: Long) : SleepTimer
    data object EndOfChapter : SleepTimer
}

data class ChapterInfo(val id: String, val title: String, val length: Int, val startChar: Long)

data class PlayerState(
    val book: Book? = null,
    val chapters: List<ChapterInfo> = emptyList(),
    val chapterIndex: Int = 0,
    val chapterText: String = "",
    val chunks: List<TextChunk> = emptyList(),
    val chunkIndex: Int = 0,
    val status: PlayerStatus = PlayerStatus.Idle,
    val error: String? = null,
    val voice: TtsVoice = TtsVoice.F1,
    val speed: Float = 1f,
    val language: String = "en",
    val sleepTimer: SleepTimer? = null,
) {
    val bookId: String? get() = book?.id
    val isPlaying: Boolean get() = status == PlayerStatus.Playing || status == PlayerStatus.Buffering
    val currentChapter: ChapterInfo? get() = chapters.getOrNull(chapterIndex)
    val currentChunk: TextChunk? get() = chunks.getOrNull(chunkIndex)
    val totalChars: Long get() = chapters.sumOf { it.length.toLong() }

    val positionChars: Long
        get() = (currentChapter?.startChar ?: 0L) + (currentChunk?.start ?: 0)

    val bookProgress: Float
        get() = if (status == PlayerStatus.Completed) {
            1f
        } else {
            totalChars.takeIf { it > 0 }?.let { positionChars.toFloat() / it } ?: 0f
        }

    val chapterProgress: Float
        get() = currentChapter?.length?.takeIf { it > 0 }?.let { (currentChunk?.start ?: 0).toFloat() / it } ?: 0f

    /** Estimated remaining listening time at the current speed, in seconds. */
    fun remainingSeconds(inChapterOnly: Boolean = false): Long {
        val cps = LanguageDetector.charsPerSecond(language) * speed
        val remaining = if (inChapterOnly) {
            (currentChapter?.length ?: 0) - (currentChunk?.start ?: 0).toLong()
        } else {
            totalChars - positionChars
        }
        return (remaining.coerceAtLeast(0) / cps).toLong()
    }
}

/**
 * Reads a book aloud: synthesizes passages ahead of time on a background
 * thread and streams them through a single [AudioTrack], so playback is
 * gapless, pause/resume is instant and speed changes apply immediately.
 *
 * One instance lives for the whole process; the UI, notification, lock
 * screen and headset buttons all drive the same engine. Call from the main thread.
 */
class PlaybackEngine(
    private val context: Context,
    private val tts: TextToSpeechEngine,
    private val repository: BookRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    companion object {
        private const val TAG = "PlaybackEngine"
        private const val WRITE_FRAMES = 2048
        private const val SILENCE_THRESHOLD = 0.006f
        private const val RESTART_CHUNK_AFTER_MS = 2500L
    }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Called when playback starts so the foreground service can be brought up. */
    var onPlaybackStarted: (() -> Unit)? = null

    @Volatile private var chapters: List<Chapter> = emptyList()
    private val chunkCache = ConcurrentHashMap<Int, List<TextChunk>>()
    private var prewarmJob: Job? = null

    private var session: Job? = null
    private var sessionId = 0

    /** Set when the open book is in a language no voice can speak; play() then explains why. */
    @Volatile private var unspeakable: String? = null

    /** Each chapter's detected language, so a mixed-language book switches voice language per chapter. */
    @Volatile private var chapterLanguages: List<String> = emptyList()
    private val paused = MutableStateFlow(false)

    @Volatile private var track: AudioTrack? = null

    @Volatile private var framesWritten = 0L

    @Volatile private var producerDone = false
    private val marks = ArrayList<Mark>()

    private var lastSavedAt = 0L
    private var sleepJob: Job? = null
    private var timerVolume = 1f
    private var duckVolume = 1f

    private data class Mark(val frame: Long, val chapter: Int, val chunk: Int)

    private class Segment(val chapter: Int, val chunk: Int, val samples: FloatArray?, val sampleRate: Int)

    init {
        scope.launch {
            settings.settings.collect { s ->
                val current = _state.value
                if (current.speed != s.speed) applySpeed(s.speed)
                if (current.voice != s.voice) {
                    _state.update { it.copy(voice = s.voice) }
                    restartIfActive()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    /**
     * Loads [bookId] at its saved position (or at [chapterIndex]/[charOffset]).
     * Keeps the current session when the book is already loaded and no
     * position is requested.
     */
    suspend fun load(bookId: String, autoplay: Boolean = false, chapterIndex: Int? = null, charOffset: Int = 0) {
        if (_state.value.bookId == bookId && _state.value.status != PlayerStatus.Error) {
            if (chapterIndex != null) {
                seekTo(chapterIndex, charOffset, forcePlay = autoplay)
            } else if (autoplay) {
                play()
            }
            return
        }
        stopSession()
        saveNow()

        _state.update { it.copy(status = PlayerStatus.Loading, error = null) }
        val book = repository.getBook(bookId)
        val loaded = book?.let { repository.getChapters(bookId) }.orEmpty()
        if (book == null || loaded.isEmpty()) {
            _state.update {
                PlayerState(
                    voice = it.voice,
                    speed = it.speed,
                    status = PlayerStatus.Error,
                    error = "This book has no readable text.",
                )
            }
            return
        }

        prewarmJob?.cancel()
        chapters = loaded
        chunkCache.clear()
        val position = repository.getPosition(bookId)
        val startChapter = chapterIndex
            ?: position?.let { p -> loaded.indexOfFirst { it.id == p.chapterId }.takeIf { it >= 0 } }
            ?: 0
        // Split text into passages off the main thread so the UI never waits on it.
        withContext(Dispatchers.Default) { chunksFor(startChapter) }
        prewarmJob = scope.launch(Dispatchers.Default) {
            loaded.indices.forEach { i -> if (chapters === loaded) chunksFor(i) }
        }
        var start = 0L
        val infos = loaded.map { c -> ChapterInfo(c.id, c.title, c.content.length, start).also { start += c.content.length } }

        val startOffset = if (chapterIndex != null) charOffset else position?.characterOffset ?: 0
        // The language always comes from the text itself, limited to what the voices speak.
        val detected = withContext(Dispatchers.Default) {
            val sample = loaded.joinToString(" ") { it.content.take(3000) }.take(20_000)
            LanguageDetector.detect(sample, fallback = book.language.takeIf { LanguageDetector.isSupported(it) } ?: "en")
        }
        val language = detected.takeIf { LanguageDetector.isSupported(it) } ?: "en"
        unspeakable = detected.takeIf { LanguageDetector.isUnspeakable(it) }
        chapterLanguages = withContext(Dispatchers.Default) {
            loaded.map { c ->
                LanguageDetector.detect(c.content, fallback = language).takeIf { LanguageDetector.isSupported(it) }
                    ?: language
            }
        }
        if (detected != book.language) scope.launch { repository.setLanguage(book.id, detected) }

        _state.update {
            it.copy(
                book = book.copy(language = detected),
                chapters = infos,
                language = language,
                status = PlayerStatus.Paused,
                error = null,
            )
        }
        showPosition(startChapter, chunkIndexFor(startChapter, startOffset))
        repository.markBookOpened(bookId)
        if (autoplay) play()
    }

    /** Refreshes book metadata (title, cover) after an edit. */
    fun updateBook(book: Book) {
        if (_state.value.bookId == book.id) _state.update { it.copy(book = book) }
    }

    /** Unloads the current book entirely (e.g. it was deleted or dismissed). */
    fun close() {
        stopSession()
        saveNow()
        cancelSleepTimer()
        abandonFocus()
        prewarmJob?.cancel()
        chapters = emptyList()
        unspeakable = null
        chapterLanguages = emptyList()
        chunkCache.clear()
        _state.update { PlayerState(voice = it.voice, speed = it.speed) }
    }

    // ------------------------------------------------------------------
    // Transport
    // ------------------------------------------------------------------

    fun play() {
        val s = _state.value
        if (s.book == null || chapters.isEmpty()) return
        if (!requestFocus()) return
        registerNoisyReceiver()
        onPlaybackStarted?.invoke()

        if (session?.isActive == true) {
            paused.value = false
            runCatching { track?.play() }
            _state.update { it.copy(status = PlayerStatus.Playing) }
            return
        }
        if (s.status == PlayerStatus.Completed) showPosition(0, 0)
        startSession(_state.value.chapterIndex, _state.value.chunkIndex)
    }

    fun pause() {
        if (session?.isActive == true) {
            paused.value = true
            runCatching { track?.pause() }
        }
        unregisterNoisyReceiver()
        if (_state.value.book != null && _state.value.status != PlayerStatus.Completed) {
            _state.update { it.copy(status = PlayerStatus.Paused) }
        }
        saveNow()
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    /** Jumps by whole passages; going back first restarts the current one. */
    fun skipPassage(delta: Int) {
        val s = _state.value
        if (s.book == null) return
        var chapter = s.chapterIndex
        var chunk = s.chunkIndex
        if (delta < 0 && elapsedInCurrentChunkMs() > RESTART_CHUNK_AFTER_MS) {
            seekToChunk(chapter, chunk)
            return
        }
        chunk += delta
        while (chunk < 0 && chapter > 0) {
            chapter--
            chunk += chunksFor(chapter).size
        }
        while (chapter < chapters.size && chunk >= chunksFor(chapter).size) {
            chunk -= chunksFor(chapter).size
            chapter++
        }
        if (chapter >= chapters.size) return
        seekToChunk(chapter, chunk.coerceAtLeast(0))
    }

    fun nextChapter() {
        val s = _state.value
        if (s.chapterIndex + 1 < chapters.size) seekToChunk(s.chapterIndex + 1, 0)
    }

    fun previousChapter() {
        val s = _state.value
        // Like a music player: restart the chapter unless we're at its very start.
        if (s.chunkIndex > 1 || s.chapterIndex == 0) {
            seekToChunk(s.chapterIndex, 0)
        } else {
            seekToChunk(s.chapterIndex - 1, 0)
        }
    }

    fun seekTo(chapter: Int, charOffset: Int, forcePlay: Boolean = false) {
        if (chapter !in chapters.indices) return
        seekToChunk(chapter, chunkIndexFor(chapter, charOffset), forcePlay)
    }

    fun seekToChunk(chapter: Int, chunk: Int, forcePlay: Boolean = false) {
        if (chapter !in chapters.indices) return
        val wasPlaying = _state.value.isPlaying
        stopSession()
        showPosition(chapter, chunk.coerceIn(0, (chunksFor(chapter).size - 1).coerceAtLeast(0)))
        saveNow()
        if (wasPlaying || forcePlay) {
            play()
        } else {
            _state.update { it.copy(status = PlayerStatus.Paused) }
        }
    }

    // ------------------------------------------------------------------
    // Voice, language, speed
    // ------------------------------------------------------------------

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3f)
        applySpeed(clamped)
        scope.launch { settings.setSpeed(clamped) }
    }

    private fun applySpeed(speed: Float) {
        _state.update { it.copy(speed = speed) }
        track?.let { applyParams(it) }
    }

    fun setVoice(voice: TtsVoice) {
        if (voice == _state.value.voice) return
        _state.update { it.copy(voice = voice) }
        scope.launch { settings.setVoice(voice) }
        restartIfActive()
    }

    /** Re-synthesizes from the current passage so a voice/language change is heard immediately. */
    private fun restartIfActive() {
        if (session?.isActive != true) return
        val s = _state.value
        val wasPlaying = s.isPlaying
        stopSession()
        if (wasPlaying) {
            startSession(s.chapterIndex, s.chunkIndex)
        } else {
            _state.update { it.copy(status = PlayerStatus.Paused) }
        }
    }

    // ------------------------------------------------------------------
    // Sleep timer
    // ------------------------------------------------------------------

    fun setSleepTimer(minutes: Int) {
        cancelSleepTimer()
        val duration = minutes * 60_000L
        val endsAt = SystemClock.elapsedRealtime() + duration
        _state.update { it.copy(sleepTimer = SleepTimer.At(endsAt, duration)) }
        sleepJob = scope.launch {
            val fadeMs = 8_000L
            while (isActive) {
                val left = endsAt - SystemClock.elapsedRealtime()
                if (left <= 0) break
                timerVolume = if (left < fadeMs) (left.toFloat() / fadeMs).coerceIn(0.05f, 1f) else 1f
                applyVolume()
                delay(if (left < fadeMs) 100 else 1000)
            }
            pause()
            timerVolume = 1f
            applyVolume()
            _state.update { it.copy(sleepTimer = null) }
        }
    }

    fun setSleepAtChapterEnd() {
        cancelSleepTimer()
        _state.update { it.copy(sleepTimer = SleepTimer.EndOfChapter) }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        timerVolume = 1f
        applyVolume()
        _state.update { it.copy(sleepTimer = null) }
    }

    // ------------------------------------------------------------------
    // Session: producer (synthesis) + writer (AudioTrack) + tracker (UI sync)
    // ------------------------------------------------------------------

    private fun startSession(chapter: Int, chunk: Int) {
        stopSession()
        unspeakable?.let { code ->
            val name = java.util.Locale.forLanguageTag(code).displayLanguage.ifBlank { code }
            _state.update {
                it.copy(
                    status = PlayerStatus.Error,
                    error = "The voices can't read $name yet. They speak 31 languages; $name isn't one of them.",
                )
            }
            return
        }
        paused.value = false
        val id = ++sessionId
        _state.update { it.copy(status = PlayerStatus.Buffering, error = null) }
        session = scope.launch {
            try {
                runSession(chapter, chunk)
                if (id == sessionId) {
                    _state.update { it.copy(status = PlayerStatus.Completed) }
                    val book = _state.value.book
                    val last = chapters.lastOrNull()
                    if (book != null && last != null) {
                        repository.savePosition(book.id, last.id, last.content.length, 1f)
                    }
                    unregisterNoisyReceiver()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Playback failed", e)
                if (id == sessionId) {
                    _state.update { it.copy(status = PlayerStatus.Error, error = e.message ?: "Playback failed") }
                    unregisterNoisyReceiver()
                }
            }
        }
    }

    private fun stopSession() {
        sessionId++
        session?.cancel()
        session = null
        paused.value = false
        // Silence immediately; the writer releases the track on its own thread.
        track?.let {
            runCatching {
                it.pause()
                it.flush()
            }
        }
        track = null
    }

    private suspend fun runSession(startChapter: Int, startChunk: Int) = coroutineScope {
        if (!tts.isInitialized && !tts.initialize()) {
            throw IllegalStateException("The voice couldn't be loaded. Re-download it from Settings.")
        }
        val voice = _state.value.voice
        val language = _state.value.language
        val segments = Channel<Segment>(capacity = 3)
        producerDone = false
        synchronized(marks) { marks.clear() }
        framesWritten = 0

        launch(Dispatchers.Default) {
            produce(startChapter, startChunk, voice, language, segments)
        }
        val tracker = launch { track() }
        withContext(Dispatchers.IO) { write(segments) }
        tracker.cancel()
    }

    private suspend fun produce(startChapter: Int, startChunk: Int, voice: TtsVoice, language: String, out: Channel<Segment>) {
        var failures = 0
        var sampleRate = 44_100
        try {
            for (c in startChapter until chapters.size) {
                val chunks = chunksFor(c)
                val from = if (c == startChapter) startChunk else 0
                for (k in from until chunks.size) {
                    val audio = tts.synthesize(chunks[k].text, voice, 1f, chapterLanguages.getOrNull(c) ?: language)
                    if (audio == null || audio.samples.isEmpty()) {
                        if (++failures >= 3) throw IllegalStateException("The voice engine stopped responding.")
                        continue
                    }
                    failures = 0
                    sampleRate = audio.sampleRate
                    val nextStartsParagraph = chunks.getOrNull(k + 1)?.let { it.paragraph != chunks[k].paragraph } ?: true
                    val pauseMs = if (nextStartsParagraph) 420 else 160
                    out.send(Segment(c, k, shapeSilence(audio.samples, audio.sampleRate, pauseMs), audio.sampleRate))
                }
                // A beat of silence between chapters.
                out.send(Segment(c + 1, -1, FloatArray(sampleRate * 9 / 10), sampleRate))
            }
        } finally {
            producerDone = true
            out.close()
        }
    }

    private suspend fun write(segments: ReceiveChannel<Segment>) {
        var t: AudioTrack? = null
        try {
            for (seg in segments) {
                if (t == null || t.sampleRate != seg.sampleRate) {
                    if (t != null) {
                        drain(t)
                        release(t)
                    }
                    t = createTrack(seg.sampleRate)
                    track = t
                    framesWritten = 0
                    synchronized(marks) { marks.clear() }
                    if (!paused.value) t.play()
                }
                val data = seg.samples ?: continue
                synchronized(marks) { marks += Mark(framesWritten, seg.chapter, seg.chunk) }
                var offset = 0
                while (offset < data.size) {
                    if (paused.value) paused.first { !it }
                    val n = t.write(data, offset, minOf(WRITE_FRAMES, data.size - offset), AudioTrack.WRITE_NON_BLOCKING)
                    when {
                        n < 0 -> throw IllegalStateException("Audio output error ($n)")
                        n == 0 -> delay(15)
                        else -> offset += n
                    }
                }
                framesWritten += data.size
            }
            t?.let { drain(it) }
        } finally {
            t?.let { release(it) }
        }
    }

    private fun release(t: AudioTrack) {
        if (track === t) track = null
        runCatching {
            t.pause()
            t.flush()
            t.release()
        }
    }

    /** Waits until everything written has actually been heard. */
    private suspend fun drain(t: AudioTrack) {
        var lastHead = -1L
        var stalledMs = 0L
        while (true) {
            val head = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (head >= framesWritten - WRITE_FRAMES) break
            if (!paused.value) {
                stalledMs = if (head == lastHead) stalledMs + 60 else 0
                if (stalledMs > 3_000) break
            }
            lastHead = head
            delay(60)
        }
    }

    /** Keeps the UI in sync with what is audible right now (not what was synthesized). */
    private suspend fun track() {
        while (true) {
            delay(70)
            val t = track ?: continue
            val head = runCatching { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrNull() ?: continue
            val mark = synchronized(marks) { marks.lastOrNull { it.frame <= head } } ?: continue
            val s = _state.value
            if (mark.chunk >= 0 && (mark.chapter != s.chapterIndex || mark.chunk != s.chunkIndex)) {
                val chapterChanged = mark.chapter != s.chapterIndex
                showPosition(mark.chapter, mark.chunk)
                if (chapterChanged && s.sleepTimer == SleepTimer.EndOfChapter) {
                    pause()
                    _state.update { it.copy(sleepTimer = null) }
                }
                saveThrottled(chapterChanged)
            }
            if (!paused.value) {
                val starved = head >= framesWritten && !producerDone
                val status = if (starved) PlayerStatus.Buffering else PlayerStatus.Playing
                if (_state.value.status != status && _state.value.status != PlayerStatus.Paused) {
                    _state.update { it.copy(status = status) }
                }
            }
        }
    }

    private fun elapsedInCurrentChunkMs(): Long {
        val t = track ?: return 0
        val head = runCatching { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0)
        val s = _state.value
        val mark = synchronized(marks) { marks.lastOrNull { it.chapter == s.chapterIndex && it.chunk == s.chunkIndex } }
            ?: return 0
        return ((head - mark.frame).coerceAtLeast(0) * 1000 / t.sampleRate.coerceAtLeast(1))
    }

    // ------------------------------------------------------------------
    // Audio plumbing
    // ------------------------------------------------------------------

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun createTrack(sampleRate: Int): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .build()
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer * 2, sampleRate / 5 * 4)) // ~200 ms
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        applyParams(t)
        t.setVolume(timerVolume * duckVolume)
        return t
    }

    private fun applyParams(t: AudioTrack) {
        runCatching {
            t.playbackParams = PlaybackParams().setSpeed(_state.value.speed).setPitch(1f)
        }.onFailure { Log.w(TAG, "Speed change not supported", it) }
    }

    private fun applyVolume() {
        runCatching { track?.setVolume(timerVolume * duckVolume) }
    }

    /** Trims the model's own leading/trailing silence and adds a natural pause. */
    private fun shapeSilence(samples: FloatArray, sampleRate: Int, pauseMs: Int): FloatArray {
        var start = 0
        while (start < samples.size && abs(samples[start]) < SILENCE_THRESHOLD) start++
        var end = samples.size
        while (end > start && abs(samples[end - 1]) < SILENCE_THRESHOLD) end--
        if (start >= end) return FloatArray(sampleRate * pauseMs / 1000)
        val lead = sampleRate * 30 / 1000
        val s = (start - lead).coerceAtLeast(0)
        val tail = sampleRate * pauseMs / 1000
        val out = FloatArray(end - s + tail)
        System.arraycopy(samples, s, out, 0, end - s)
        // Short fade-out avoids a click at the cut.
        val fade = minOf(sampleRate / 200, end - s)
        for (i in 0 until fade) out[end - s - 1 - i] *= i.toFloat() / fade
        return out
    }

    // ------------------------------------------------------------------
    // Position helpers
    // ------------------------------------------------------------------

    private fun chunksFor(chapter: Int): List<TextChunk> {
        chunkCache[chapter]?.let { return it }
        val source = chapters
        val chunks = source.getOrNull(chapter)?.let { TextChunker.chunk(it.content) } ?: return emptyList()
        // Don't cache results computed for a book that has since been replaced.
        return if (chapters === source) chunkCache.getOrPut(chapter) { chunks } else chunks
    }

    private fun chunkIndexFor(chapter: Int, charOffset: Int): Int {
        val chunks = chunksFor(chapter)
        if (chunks.isEmpty()) return 0
        val idx = chunks.indexOfLast { it.start <= charOffset }
        return idx.coerceAtLeast(0)
    }

    private fun showPosition(chapter: Int, chunk: Int) {
        val c = chapter.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val chunks = chunksFor(c)
        _state.update {
            it.copy(
                chapterIndex = c,
                chunkIndex = chunk.coerceIn(0, (chunks.size - 1).coerceAtLeast(0)),
                chunks = chunks,
                chapterText = chapters.getOrNull(c)?.content.orEmpty(),
            )
        }
    }

    private fun saveThrottled(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (force || now - lastSavedAt > 5_000) saveNow()
    }

    private fun saveNow() {
        val s = _state.value
        val book = s.book ?: return
        val chapter = chapters.getOrNull(s.chapterIndex) ?: return
        lastSavedAt = SystemClock.elapsedRealtime()
        val offset = s.currentChunk?.start ?: 0
        val progress = s.bookProgress
        scope.launch { repository.savePosition(book.id, chapter.id, offset, progress) }
    }

    // ------------------------------------------------------------------
    // Audio focus & becoming-noisy
    // ------------------------------------------------------------------

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var resumeOnFocusGain = false
    private var hasFocus = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                duckVolume = 1f
                applyVolume()
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    play()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) {
                    resumeOnFocusGain = true
                    pause()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocusGain = false
                pause()
            }
        }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(focusListener, Handler(Looper.getMainLooper()))
        .build()

    private fun requestFocus(): Boolean {
        if (hasFocus) return true
        val result = audioManager.requestAudioFocus(focusRequest)
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        audioManager.abandonAudioFocusRequest(focusRequest)
        hasFocus = false
    }

    private var noisyRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            context,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyRegistered) return
        runCatching { context.unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }
}
