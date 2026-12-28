package com.mangotini.declutter.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "photo_declutter_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val reminderEnabled = booleanPreferencesKey("reminder_enabled")
        val reminderDay = intPreferencesKey("reminder_day")
        val lastUpdateCheckAt = longPreferencesKey("last_update_check_at")
        val lastScanCompletedAt = longPreferencesKey("last_scan_completed_at")
        val lastScanMode = stringPreferencesKey("last_scan_mode")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error
        }
        .map { prefs ->
            AppSettings(
                reminderEnabled = prefs[Keys.reminderEnabled] ?: false,
                reminderDay = (prefs[Keys.reminderDay] ?: 1).coerceIn(1, 28),
                lastUpdateCheckAt = prefs[Keys.lastUpdateCheckAt] ?: 0L,
                lastScanCompletedAt = prefs[Keys.lastScanCompletedAt] ?: 0L,
                lastScanMode = prefs[Keys.lastScanMode] ?: "",
            )
        }

    suspend fun setReminderEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.reminderEnabled] = enabled }
    }

    suspend fun setReminderDay(day: Int) {
        context.settingsDataStore.edit { it[Keys.reminderDay] = day.coerceIn(1, 28) }
    }

    suspend fun setLastUpdateCheckAt(timeMs: Long) {
        context.settingsDataStore.edit { it[Keys.lastUpdateCheckAt] = timeMs }
    }

    suspend fun setScanCompleted(mode: String, timeMs: Long) {
        context.settingsDataStore.edit {
            it[Keys.lastScanMode] = mode
            it[Keys.lastScanCompletedAt] = timeMs
        }
    }
}
