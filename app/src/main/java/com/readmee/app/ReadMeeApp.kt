package com.readmee.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.readmee.app.di.AppContainer
import com.readmee.app.service.ImportService
import com.readmee.app.service.PlaybackService
import kotlinx.coroutines.launch

class ReadMeeApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
        // Upgrade books imported by older versions (covers, language, sizes).
        container.appScope.launch {
            runCatching { container.bookRepository.backfillMetadata() }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                PlaybackService.CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ImportService.CHANNEL_ID,
                getString(R.string.import_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.import_channel_description)
                setShowBadge(false)
            },
        )
    }

    companion object {
        fun from(context: Context): ReadMeeApp = context.applicationContext as ReadMeeApp
    }
}
