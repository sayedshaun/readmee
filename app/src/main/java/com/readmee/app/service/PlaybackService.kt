package com.readmee.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.session.MediaButtonReceiver
import com.readmee.app.MainActivity
import com.readmee.app.R
import com.readmee.app.ReadMeeApp
import com.readmee.app.playback.PlaybackEngine
import com.readmee.app.playback.PlayerState
import com.readmee.app.playback.PlayerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps listening alive in the background and exposes the shared
 * [PlaybackEngine] to the system: media notification, lock screen,
 * Bluetooth/headset buttons and Android Auto-style controllers.
 */
class PlaybackService : Service() {

    companion object {
        const val CHANNEL_ID = "playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "PlaybackService"

        const val ACTION_TOGGLE = "com.readmee.app.action.TOGGLE"
        const val ACTION_REWIND = "com.readmee.app.action.REWIND"
        const val ACTION_FORWARD = "com.readmee.app.action.FORWARD"
        const val ACTION_PREV_CHAPTER = "com.readmee.app.action.PREV_CHAPTER"
        const val ACTION_NEXT_CHAPTER = "com.readmee.app.action.NEXT_CHAPTER"
        const val ACTION_CLOSE = "com.readmee.app.action.CLOSE"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Could not start playback service", e)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var engine: PlaybackEngine
    private lateinit var session: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private var isForeground = false

    private var coverFor: String? = null
    private var cover: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        engine = ReadMeeApp.from(this).container.playbackEngine

        session = MediaSessionCompat(this, "ReadMee").apply {
            setSessionActivity(contentIntent())
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = engine.play()
                override fun onPause() = engine.pause()
                override fun onStop() = engine.pause()
                override fun onSkipToNext() = engine.nextChapter()
                override fun onSkipToPrevious() = engine.previousChapter()
                override fun onFastForward() = engine.skipPassage(1)
                override fun onRewind() = engine.skipPassage(-1)
            })
            isActive = true
        }

        // Must be in the foreground promptly after startForegroundService().
        goForeground(buildNotification(engine.state.value))

        scope.launch {
            engine.state.collect { state -> render(state) }
        }
        scope.launch {
            engine.state.map { it.book?.coverPath to it.bookId }.distinctUntilChanged().collect { (path, id) ->
                cover = path?.let { withContext(Dispatchers.IO) { decodeCover(it) } }
                coverFor = id
                render(engine.state.value)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isForeground) goForeground(buildNotification(engine.state.value))
        when (intent?.action) {
            ACTION_TOGGLE -> engine.togglePlayPause()

            ACTION_REWIND -> engine.skipPassage(-1)

            ACTION_FORWARD -> engine.skipPassage(1)

            ACTION_PREV_CHAPTER -> engine.previousChapter()

            ACTION_NEXT_CHAPTER -> engine.nextChapter()

            ACTION_CLOSE -> {
                engine.pause()
                stopEverything()
                return START_NOT_STICKY
            }

            Intent.ACTION_MEDIA_BUTTON -> MediaButtonReceiver.handleIntent(session, intent)
        }
        if (engine.state.value.book == null) stopEverything()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away keeps an active listening session; otherwise clean up.
        if (!engine.state.value.isPlaying) stopEverything()
    }

    private fun render(state: PlayerState) {
        updateSession(state)
        if (state.book == null) {
            stopEverything()
            return
        }
        val notification = buildNotification(state)
        if (state.isPlaying || state.status == PlayerStatus.Loading) {
            goForeground(notification)
            acquireWakeLock()
        } else {
            // Paused: the notification stays (so you can resume) but can be dismissed.
            if (isForeground) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                isForeground = false
            }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            releaseWakeLock()
        }
    }

    private fun goForeground(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            )
            isForeground = true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
        }
    }

    private fun stopEverything() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        isForeground = false
        stopSelf()
    }

    private fun updateSession(state: PlayerState) {
        val playbackState = when (state.status) {
            PlayerStatus.Playing -> PlaybackStateCompat.STATE_PLAYING
            PlayerStatus.Buffering, PlayerStatus.Loading -> PlaybackStateCompat.STATE_BUFFERING
            PlayerStatus.Paused, PlayerStatus.Completed -> PlaybackStateCompat.STATE_PAUSED
            PlayerStatus.Error -> PlaybackStateCompat.STATE_ERROR
            PlayerStatus.Idle -> PlaybackStateCompat.STATE_NONE
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(playbackState, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, state.speed)
                .apply { state.error?.let { setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, it) } }
                .build(),
        )
        val book = state.book ?: return
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.currentChapter?.title ?: book.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, book.author ?: book.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, book.title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, book.title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, state.currentChapter?.title)
                .putLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER, state.chapterIndex + 1L)
                .putLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS, state.chapters.size.toLong())
                .apply { if (coverFor == book.id) cover?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) } }
                .build(),
        )
    }

    private fun buildNotification(state: PlayerState): Notification {
        val book = state.book
        val playing = state.isPlaying
        val subtitle = when {
            state.status == PlayerStatus.Error -> state.error ?: getString(R.string.notification_reading)
            state.status == PlayerStatus.Completed -> getString(R.string.notification_finished)
            state.chapters.isNotEmpty() -> state.currentChapter?.title
            else -> getString(R.string.notification_reading)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(book?.title ?: getString(R.string.app_name))
            .setContentText(subtitle)
            .setSubText(
                if (state.chapters.size > 1) {
                    getString(R.string.notification_chapter_progress, state.chapterIndex + 1, state.chapters.size)
                } else {
                    null
                },
            )
            .setLargeIcon(if (coverFor == book?.id) cover else null)
            .setContentIntent(contentIntent())
            .setDeleteIntent(serviceIntent(ACTION_CLOSE))
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_replay, getString(R.string.action_rewind), serviceIntent(ACTION_REWIND))
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                getString(if (playing) R.string.action_pause else R.string.action_play),
                serviceIntent(ACTION_TOGGLE),
            )
            .addAction(R.drawable.ic_forward, getString(R.string.action_forward), serviceIntent(ACTION_FORWARD))
            .addAction(R.drawable.ic_skip_next, getString(R.string.action_next), serviceIntent(ACTION_NEXT_CHAPTER))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_PLAYER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun serviceIntent(action: String): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(this, action.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun decodeCover(path: String): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        BitmapFactory.decodeFile(path, options)
    }.getOrNull()

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReadMee::Playback")
            .apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        session.isActive = false
        session.release()
        scope.cancel()
        super.onDestroy()
    }
}
