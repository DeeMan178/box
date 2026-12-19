package com.deeman.boxes.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.boxesDataStore: DataStore<Preferences> by preferencesDataStore(name = "boxes_prefs")

data class PrefsSnapshot(
    val spreadsheetId: String? = null,
    val spreadsheetTitle: String? = null,
    val accountEmail: String? = null,
    val lastSyncAt: Long? = null,
    val lastSyncMessage: String? = null,
)

/**
 * Small device-local settings store. Nothing secret is kept here: Google tokens only live in
 * memory for the current process, so a stolen backup cannot be used to read the spreadsheet.
 */
class AppPreferences(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val sheetId = stringPreferencesKey("spreadsheet_id")
        val sheetTitle = stringPreferencesKey("spreadsheet_title")
        val accountEmail = stringPreferencesKey("account_email")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val lastSyncMessage = stringPreferencesKey("last_sync_message")
    }

    val spreadsheetId: Flow<String?> = dataStore.data.map { it[Keys.sheetId] }
    val spreadsheetTitle: Flow<String?> = dataStore.data.map { it[Keys.sheetTitle] }
    val accountEmail: Flow<String?> = dataStore.data.map { it[Keys.accountEmail] }
    val lastSyncAt: Flow<Long?> = dataStore.data.map { it[Keys.lastSyncAt] }

    suspend fun snapshot(): PrefsSnapshot {
        val prefs = dataStore.data.first()
        return PrefsSnapshot(
            spreadsheetId = prefs[Keys.sheetId],
            spreadsheetTitle = prefs[Keys.sheetTitle],
            accountEmail = prefs[Keys.accountEmail],
            lastSyncAt = prefs[Keys.lastSyncAt],
            lastSyncMessage = prefs[Keys.lastSyncMessage],
        )
    }

    suspend fun currentSpreadsheetId(): String? = dataStore.data.first()[Keys.sheetId]?.takeIf { it.isNotBlank() }

    suspend fun currentAccount(): String? = dataStore.data.first()[Keys.accountEmail]?.takeIf { it.isNotBlank() }

    suspend fun setSpreadsheet(id: String?, title: String?) {
        dataStore.edit { prefs ->
            if (id.isNullOrBlank()) {
                prefs.remove(Keys.sheetId)
                prefs.remove(Keys.sheetTitle)
            } else {
                prefs[Keys.sheetId] = id
                prefs[Keys.sheetTitle] = title.orEmpty()
            }
        }
    }

    suspend fun setAccountEmail(email: String?) {
        dataStore.edit { prefs ->
            if (email.isNullOrBlank()) prefs.remove(Keys.accountEmail) else prefs[Keys.accountEmail] = email
        }
    }

    /** Only the error text changes; the timestamp of the last *successful* sync is preserved. */
    suspend fun setSyncMessage(message: String?) {
        dataStore.edit { prefs ->
            if (message.isNullOrBlank()) prefs.remove(Keys.lastSyncMessage) else prefs[Keys.lastSyncMessage] = message
        }
    }

    suspend fun setLastSync(at: Long?, message: String?) {
        dataStore.edit { prefs ->
            if (at == null) prefs.remove(Keys.lastSyncAt) else prefs[Keys.lastSyncAt] = at
            if (message.isNullOrBlank()) prefs.remove(Keys.lastSyncMessage) else prefs[Keys.lastSyncMessage] = message
        }
    }
}
