package com.burock.doco.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore("settings", ReplaceFileCorruptionHandler { emptyPreferences() })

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
        context.dataStore.edit {
            it[MODE] = a.mode.name
            it[DARK_THEME] = a.darkTheme.name
            it[LIGHT_THEME] = a.lightTheme.name
            it[CUSTOM_BACKGROUND] = a.custom.background
            it[CUSTOM_ACCENT] = a.custom.accent
            it[ORIENTATION] = a.orientation.name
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
    }
}
