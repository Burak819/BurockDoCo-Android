package com.burock.doco.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.burock.doco.engine.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore("settings", ReplaceFileCorruptionHandler { emptyPreferences() })

/** On a full disk a change counts only until the app is closed. */
private suspend fun Context.saveSettings(change: (MutablePreferences) -> Unit) {
    try {
        dataStore.edit { change(it) }
    } catch (e: IOException) {
        AppLog.add("The settings could not be saved: $e")
    }
}

/** Settings on disk. The language is not here: Android keeps it per app (see AppCompatDelegate). */
class SettingsStore(private val context: Context) {
    suspend fun loadAppearance(): Appearance {
        val saved = context.dataStore.data.first()
        val default = Appearance()
        return Appearance(
            mode = saved.enum(MODE, default.mode),
            darkTheme = saved.enum(DARK_THEME, default.darkTheme),
            lightTheme = saved.enum(LIGHT_THEME, default.lightTheme),
            custom = CustomTheme(
                saved[CUSTOM_BACKGROUND] ?: default.custom.background,
                saved[CUSTOM_ACCENT] ?: default.custom.accent,
            ),
            orientation = saved.enum(ORIENTATION, default.orientation),
        )
    }

    suspend fun saveAppearance(a: Appearance) {
        context.saveSettings {
            it[MODE] = a.mode.name
            it[DARK_THEME] = a.darkTheme.name
            it[LIGHT_THEME] = a.lightTheme.name
            it[CUSTOM_BACKGROUND] = a.custom.background
            it[CUSTOM_ACCENT] = a.custom.accent
            it[ORIENTATION] = a.orientation.name
        }
    }

    val downloads: Flow<DownloadSettings> = context.dataStore.data.map { saved ->
        val default = DownloadSettings()
        DownloadSettings(
            best = saved[BEST] ?: default.best,
            quality = saved[QUALITY] ?: default.quality,
            clipboard = saved[CLIPBOARD] ?: default.clipboard,
            turkishAudio = saved[TURKISH_AUDIO] ?: default.turkishAudio,
            originalSound = saved[ORIGINAL_SOUND] ?: default.originalSound,
            realGifs = saved[REAL_GIFS] ?: default.realGifs,
            keepHistory = saved[KEEP_HISTORY] ?: default.keepHistory,
        )
    }

    suspend fun saveDownloads(d: DownloadSettings) {
        context.saveSettings {
            it[BEST] = d.best
            it[QUALITY] = d.quality
            it[CLIPBOARD] = d.clipboard
            it[TURKISH_AUDIO] = d.turkishAudio
            it[ORIGINAL_SOUND] = d.originalSound
            it[REAL_GIFS] = d.realGifs
            it[KEEP_HISTORY] = d.keepHistory
        }
    }

    private inline fun <reified T : Enum<T>> Preferences.enum(key: Preferences.Key<String>, default: T): T =
        enumValues<T>().find { it.name == this[key] } ?: default

    private companion object {
        val MODE = stringPreferencesKey("mode")
        val DARK_THEME = stringPreferencesKey("dark_theme")
        val LIGHT_THEME = stringPreferencesKey("light_theme")
        val CUSTOM_BACKGROUND = stringPreferencesKey("custom_background")
        val CUSTOM_ACCENT = stringPreferencesKey("custom_accent")
        val ORIENTATION = stringPreferencesKey("orientation")
        val BEST = booleanPreferencesKey("best")
        val QUALITY = intPreferencesKey("quality")
        val CLIPBOARD = booleanPreferencesKey("clipboard")
        val TURKISH_AUDIO = booleanPreferencesKey("turkish_audio")
        val ORIGINAL_SOUND = booleanPreferencesKey("original_sound")
        val REAL_GIFS = booleanPreferencesKey("real_gifs")
        val KEEP_HISTORY = booleanPreferencesKey("keep_history")
    }
}
