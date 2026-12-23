package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.AssistantLanguage
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.rjDataStore: DataStore<Preferences> by preferencesDataStore(name = "rj_assistant_prefs")

data class LocalWakeSettings(
    val enabled: Boolean = false,
    val phrase: String = "Hey RJ",
    val flexibleMatch: Boolean = true,
    val lastHeard: String = ""
)

class PreferencesStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
        val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val WAKE_FLEXIBLE = booleanPreferencesKey("wake_flexible")
        val WAKE_LAST_HEARD = stringPreferencesKey("wake_last_heard")
    }

    val themeModeFlow: Flow<AppThemeMode> = context.rjDataStore.data.map { prefs ->
        AppThemeMode.fromRaw(prefs[Keys.THEME_MODE])
    }

    val preferredLanguageFlow: Flow<AssistantLanguage> = context.rjDataStore.data.map { prefs ->
        AssistantLanguage.fromRaw(prefs[Keys.PREFERRED_LANGUAGE])
    }

    val voiceEnabledFlow: Flow<Boolean> = context.rjDataStore.data.map { prefs ->
        prefs[Keys.VOICE_ENABLED] ?: true
    }

    val wakeSettingsFlow: Flow<LocalWakeSettings> = context.rjDataStore.data.map { prefs ->
        LocalWakeSettings(
            enabled = prefs[Keys.WAKE_ENABLED] ?: false,
            phrase = prefs[Keys.WAKE_PHRASE]?.takeIf { it.isNotBlank() } ?: "Hey RJ",
            flexibleMatch = prefs[Keys.WAKE_FLEXIBLE] ?: true,
            lastHeard = prefs[Keys.WAKE_LAST_HEARD].orEmpty()
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.rjDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setPreferredLanguage(language: AssistantLanguage) {
        context.rjDataStore.edit { it[Keys.PREFERRED_LANGUAGE] = language.name }
    }

    suspend fun setVoiceEnabled(enabled: Boolean) {
        context.rjDataStore.edit { it[Keys.VOICE_ENABLED] = enabled }
    }

    suspend fun setWakeEnabled(enabled: Boolean) {
        context.rjDataStore.edit { it[Keys.WAKE_ENABLED] = enabled }
    }

    suspend fun setWakePhrase(phrase: String) {
        val cleaned = phrase.trim().take(40).ifBlank { "Hey RJ" }
        context.rjDataStore.edit { it[Keys.WAKE_PHRASE] = cleaned }
    }

    suspend fun setWakeFlexible(flexible: Boolean) {
        context.rjDataStore.edit { it[Keys.WAKE_FLEXIBLE] = flexible }
    }

    suspend fun setWakeLastHeard(heard: String) {
        context.rjDataStore.edit { it[Keys.WAKE_LAST_HEARD] = heard.take(120) }
    }
}
