package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.localization.AppLanguage
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.deviceOnlyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lr_device_only_preferences"
)

data class DeviceOnlySettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ENGLISH
)

/**
 * Strictly non-account device settings repository.
 *
 * Security invariant: Never stores user identity, email, phone, UID, analyses, trusted contacts,
 * checklists, or consent records locally. Only stores device appearance & language shell defaults.
 */
class DevicePreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("device_theme_mode")
        val LANGUAGE = stringPreferencesKey("device_language_code")
    }

    val settings: Flow<DeviceOnlySettings> = context.deviceOnlyDataStore.data.map { prefs ->
        DeviceOnlySettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: ThemeMode.SYSTEM,
            language = prefs[Keys.LANGUAGE]?.let { AppLanguage.fromCode(it) } ?: AppLanguage.ENGLISH
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.deviceOnlyDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.deviceOnlyDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }
}
