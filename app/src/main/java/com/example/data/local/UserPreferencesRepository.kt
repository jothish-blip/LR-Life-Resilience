package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.localization.AppLanguage
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.lrDataStore: DataStore<Preferences> by preferencesDataStore(name = "lr_preferences")

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val localOnlyProcessing: Boolean = false,
    val aiAssistedAnalysis: Boolean = false,
    val externalAiConsentGranted: Boolean = false,
    val externalReputationChecks: Boolean = false,
    val saveAnalysisHistory: Boolean = true,
    val redactSensitiveInfo: Boolean = true,
    val dataRetentionDays: Int = 30,
    val notificationsEnabled: Boolean = false,
    val safetyRemindersEnabled: Boolean = false,
    val analysisNotificationsEnabled: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language_code")
        val LOCAL_ONLY = booleanPreferencesKey("local_only_processing")
        val AI_ASSISTED = booleanPreferencesKey("ai_assisted_analysis")
        val EXTERNAL_AI_CONSENT = booleanPreferencesKey("external_ai_consent")
        val EXTERNAL_REPUTATION = booleanPreferencesKey("external_reputation_checks")
        val SAVE_HISTORY = booleanPreferencesKey("save_analysis_history")
        val REDACT_SENSITIVE = booleanPreferencesKey("redact_sensitive_info")
        val RETENTION_DAYS = intPreferencesKey("data_retention_days")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SAFETY_REMINDERS = booleanPreferencesKey("safety_reminders_enabled")
        val ANALYSIS_NOTIFICATIONS = booleanPreferencesKey("analysis_notifications_enabled")
    }

    val preferences: Flow<UserPreferences> = context.lrDataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: ThemeMode.SYSTEM,
            language = prefs[Keys.LANGUAGE]?.let { AppLanguage.fromCode(it) } ?: AppLanguage.ENGLISH,
            localOnlyProcessing = prefs[Keys.LOCAL_ONLY] ?: false,
            aiAssistedAnalysis = prefs[Keys.AI_ASSISTED] ?: false,
            externalAiConsentGranted = prefs[Keys.EXTERNAL_AI_CONSENT] ?: false,
            externalReputationChecks = prefs[Keys.EXTERNAL_REPUTATION] ?: false,
            saveAnalysisHistory = prefs[Keys.SAVE_HISTORY] ?: true,
            redactSensitiveInfo = prefs[Keys.REDACT_SENSITIVE] ?: true,
            dataRetentionDays = prefs[Keys.RETENTION_DAYS] ?: 30,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: false,
            safetyRemindersEnabled = prefs[Keys.SAFETY_REMINDERS] ?: false,
            analysisNotificationsEnabled = prefs[Keys.ANALYSIS_NOTIFICATIONS] ?: false
        )
    }

    suspend fun completeOnboarding(
        language: AppLanguage,
        themeMode: ThemeMode,
        notificationsEnabled: Boolean
    ) {
        context.lrDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.LANGUAGE] = language.code
            prefs[Keys.THEME_MODE] = themeMode.name
            prefs[Keys.NOTIFICATIONS_ENABLED] = notificationsEnabled
            prefs[Keys.SAFETY_REMINDERS] = notificationsEnabled
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.lrDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.lrDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setLocalOnlyProcessing(enabled: Boolean) {
        context.lrDataStore.edit { prefs ->
            prefs[Keys.LOCAL_ONLY] = enabled
            if (enabled) {
                prefs[Keys.AI_ASSISTED] = false
                prefs[Keys.EXTERNAL_REPUTATION] = false
            }
        }
    }

    suspend fun setAiAssistedAnalysis(enabled: Boolean, consentGranted: Boolean? = null) {
        context.lrDataStore.edit { prefs ->
            prefs[Keys.AI_ASSISTED] = enabled
            if (consentGranted != null) {
                prefs[Keys.EXTERNAL_AI_CONSENT] = consentGranted
            }
            if (enabled) {
                prefs[Keys.LOCAL_ONLY] = false
            }
        }
    }

    suspend fun setExternalReputationChecks(enabled: Boolean) {
        context.lrDataStore.edit { it[Keys.EXTERNAL_REPUTATION] = enabled }
    }

    suspend fun setSaveAnalysisHistory(enabled: Boolean) {
        context.lrDataStore.edit { it[Keys.SAVE_HISTORY] = enabled }
    }

    suspend fun setRedactSensitiveInfo(enabled: Boolean) {
        context.lrDataStore.edit { it[Keys.REDACT_SENSITIVE] = enabled }
    }

    suspend fun setDataRetentionDays(days: Int) {
        context.lrDataStore.edit { it[Keys.RETENTION_DAYS] = days }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.lrDataStore.edit {
            it[Keys.NOTIFICATIONS_ENABLED] = enabled
            if (!enabled) {
                it[Keys.SAFETY_REMINDERS] = false
                it[Keys.ANALYSIS_NOTIFICATIONS] = false
            }
        }
    }

    suspend fun setSafetyRemindersEnabled(enabled: Boolean) {
        context.lrDataStore.edit { it[Keys.SAFETY_REMINDERS] = enabled }
    }

    suspend fun setAnalysisNotificationsEnabled(enabled: Boolean) {
        context.lrDataStore.edit { it[Keys.ANALYSIS_NOTIFICATIONS] = enabled }
    }

    suspend fun resetAllPreferences() {
        context.lrDataStore.edit { it.clear() }
    }
}
