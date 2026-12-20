package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "magnos_prefs")

data class MagnosUserSettings(
    val darkObsidianMode: Boolean = true,
    val defaultLanguage: String = "Automático"
)

class MagnosPreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_OBSIDIAN_MODE = booleanPreferencesKey("dark_obsidian_mode")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
    }

    val settingsFlow: Flow<MagnosUserSettings> = context.dataStore.data.map { prefs ->
        MagnosUserSettings(
            darkObsidianMode = prefs[Keys.DARK_OBSIDIAN_MODE] ?: true,
            defaultLanguage = prefs[Keys.DEFAULT_LANGUAGE] ?: "Automático"
        )
    }

    suspend fun setDarkObsidianMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_OBSIDIAN_MODE] = enabled
        }
    }

    suspend fun setDefaultLanguage(language: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_LANGUAGE] = language
        }
    }
}
