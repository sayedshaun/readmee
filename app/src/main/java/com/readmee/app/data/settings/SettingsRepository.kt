package com.readmee.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.readmee.app.data.model.TtsVoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val voice: TtsVoice = TtsVoice.F1,
    val speed: Float = 1.0f,
    val textScale: Float = 1.0f,
    val autoScroll: Boolean = true,
    val keepScreenOn: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** User preferences, persisted with DataStore. */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val VOICE = intPreferencesKey("voice_id")
        val SPEED = floatPreferencesKey("speed")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            themeMode = p[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = p[Keys.DYNAMIC] ?: false,
            voice = TtsVoice.fromId(p[Keys.VOICE] ?: TtsVoice.F1.id),
            speed = p[Keys.SPEED] ?: 1.0f,
            textScale = p[Keys.TEXT_SCALE] ?: 1.0f,
            autoScroll = p[Keys.AUTO_SCROLL] ?: true,
            keepScreenOn = p[Keys.KEEP_SCREEN_ON] ?: false,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.THEME] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = context.dataStore.edit { it[Keys.DYNAMIC] = enabled }
    suspend fun setVoice(voice: TtsVoice) = context.dataStore.edit { it[Keys.VOICE] = voice.id }
    suspend fun setSpeed(speed: Float) = context.dataStore.edit { it[Keys.SPEED] = speed }
    suspend fun setTextScale(scale: Float) = context.dataStore.edit { it[Keys.TEXT_SCALE] = scale }
    suspend fun setAutoScroll(enabled: Boolean) = context.dataStore.edit { it[Keys.AUTO_SCROLL] = enabled }
    suspend fun setKeepScreenOn(enabled: Boolean) = context.dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
}
