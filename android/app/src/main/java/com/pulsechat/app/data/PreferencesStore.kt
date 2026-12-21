package com.pulsechat.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pulseChatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsechat_prefs"
)

data class StoredSession(
    val serverUrl: String,
    val token: String?,
    val user: UserDto?
)

class PreferencesStore(
    private val context: Context,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    private val serverUrlKey = stringPreferencesKey("server_url")
    private val authTokenKey = stringPreferencesKey("auth_token")
    private val currentUserKey = stringPreferencesKey("current_user_json")

    val sessionFlow: Flow<StoredSession> = context.pulseChatDataStore.data.map { prefs ->
        val rawUrl = prefs[serverUrlKey] ?: DEFAULT_SERVER_URL
        val token = prefs[authTokenKey]
        val userJson = prefs[currentUserKey]
        val user = if (!userJson.isNullOrBlank()) {
            runCatching { json.decodeFromString<UserDto>(userJson) }.getOrNull()
        } else {
            null
        }
        StoredSession(
            serverUrl = normalizeServerUrl(rawUrl),
            token = token?.takeIf { it.isNotBlank() },
            user = user
        )
    }

    suspend fun loadSession(): StoredSession = sessionFlow.first()

    suspend fun saveServerUrl(url: String): String {
        val normalized = normalizeServerUrl(url)
        context.pulseChatDataStore.edit { prefs ->
            prefs[serverUrlKey] = normalized
        }
        return normalized
    }

    suspend fun saveAuthSession(token: String, user: UserDto) {
        context.pulseChatDataStore.edit { prefs ->
            prefs[authTokenKey] = token
            prefs[currentUserKey] = json.encodeToString(user)
        }
    }

    suspend fun saveUser(user: UserDto) {
        context.pulseChatDataStore.edit { prefs ->
            prefs[currentUserKey] = json.encodeToString(user)
        }
    }

    suspend fun clearAuthSession() {
        context.pulseChatDataStore.edit { prefs ->
            prefs.remove(authTokenKey)
            prefs.remove(currentUserKey)
        }
    }

    companion object {
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:3000"

        fun normalizeServerUrl(raw: String): String {
            var cleaned = raw.trim()
            if (cleaned.isEmpty()) return DEFAULT_SERVER_URL
            if (!cleaned.startsWith("http://", ignoreCase = true) &&
                !cleaned.startsWith("https://", ignoreCase = true)
            ) {
                cleaned = "http://$cleaned"
            }
            return cleaned.trimEnd('/')
        }
    }
}
