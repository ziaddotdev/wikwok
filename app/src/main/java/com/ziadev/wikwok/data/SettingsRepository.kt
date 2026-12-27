package com.ziadev.wikwok.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.wikwokDataStore: DataStore<Preferences> by preferencesDataStore(name = "wikwok_settings")

enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    ARABIC("ar");

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class AppThemeMode(val code: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromCode(code: String?): AppThemeMode = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

data class UserSettings(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val defaultWhiteStroke: Boolean = true,
    val defaultNormalizeAudio: Boolean = true,
    val hasSeededStarters: Boolean = false,
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME = stringPreferencesKey("theme_mode")
        val WHITE_STROKE = booleanPreferencesKey("default_white_stroke")
        val NORMALIZE_AUDIO = booleanPreferencesKey("default_normalize_audio")
        val SEEDED_STARTERS = booleanPreferencesKey("has_seeded_starters")
    }

    val settings: Flow<UserSettings> = context.wikwokDataStore.data.map { prefs ->
        UserSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            themeMode = AppThemeMode.fromCode(prefs[Keys.THEME]),
            defaultWhiteStroke = prefs[Keys.WHITE_STROKE] ?: true,
            defaultNormalizeAudio = prefs[Keys.NORMALIZE_AUDIO] ?: true,
            hasSeededStarters = prefs[Keys.SEEDED_STARTERS] ?: false,
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.wikwokDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.wikwokDataStore.edit { it[Keys.THEME] = mode.code }
    }

    suspend fun setDefaultWhiteStroke(enabled: Boolean) {
        context.wikwokDataStore.edit { it[Keys.WHITE_STROKE] = enabled }
    }

    suspend fun setDefaultNormalizeAudio(enabled: Boolean) {
        context.wikwokDataStore.edit { it[Keys.NORMALIZE_AUDIO] = enabled }
    }

    suspend fun markStartersSeeded() {
        context.wikwokDataStore.edit { it[Keys.SEEDED_STARTERS] = true }
    }
}
