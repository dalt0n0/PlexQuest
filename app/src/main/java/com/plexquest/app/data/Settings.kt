package com.plexquest.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.plexquest.app.plex.PlexJson
import com.plexquest.app.plex.PlexServer
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

private val Context.dataStore by preferencesDataStore(name = "plexquest_prefs")

enum class Quality(val label: String, val kbps: Int?, val maxHeight: Int) {
    ORIGINAL("Original", null, 4320),
    K4_40("4K, 40 Mbps", 40_000, 2160),
    P1080_20("1080p, 20 Mbps", 20_000, 1080),
    P1080_8("1080p, 8 Mbps", 8_000, 1080),
    P720_4("720p, 4 Mbps", 4_000, 720),
    P480_2("480p, 2 Mbps", 2_000, 480),
}

enum class SkipMode(val label: String) { ASK("Show a button"), AUTO("Skip automatically"), OFF("Do nothing") }

@Serializable
data class Settings(
    val quality: Quality = Quality.ORIGINAL,
    val remoteQuality: Quality = Quality.P1080_20,
    val convertHdr: Boolean = false,
    val autoPlayNext: Boolean = true,
    val skipIntros: SkipMode = SkipMode.ASK,
    val subtitleScale: Float = 1f,
    /** Quieter than the headset's own volume, so another app can be heard over the film. */
    val volume: Float = 1f,
    /** Carries on with sound when the window is minimised or covered by a full-screen app. */
    val playWhenHidden: Boolean = true,
    /** Ignores other apps asking for the speakers, which would otherwise pause the film. */
    val shareSound: Boolean = true,
    /** Pauses when the headset is taken off, so nobody loses their place. */
    val pauseOffHead: Boolean = true,
    /** Crops the picture to the window instead of leaving black bars. */
    val fillWindow: Boolean = false,
    /** Two-letter language for subtitle searches; null follows the headset. */
    val subtitleLanguage: String? = null,
)

/** Persists the sign-in and preferences. The app sandbox is the trust boundary; backups are disabled. */
class Prefs(private val context: Context, private val scope: CoroutineScope) {
    private val accountToken = stringPreferencesKey("auth_token")
    private val userToken = stringPreferencesKey("user_token")
    private val userName = stringPreferencesKey("username")
    private val serverJson = stringPreferencesKey("server_v3")
    private val settingsJson = stringPreferencesKey("settings_v1")

    data class SignIn(val accountToken: String?, val userToken: String?, val userName: String?, val server: PlexServer?)

    /** Unique per install, so several headsets on one account show up as separate devices. */
    val clientId: String by lazy {
        val p = context.getSharedPreferences("device", Context.MODE_PRIVATE)
        p.getString("client_id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("client_id", it).apply() }
    }

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    suspend fun load(): SignIn {
        val p = context.dataStore.data.first()
        p[settingsJson]?.let { json -> decode<Settings>(json)?.let { _settings.value = it } }
        return SignIn(p[accountToken], p[userToken], p[userName], p[serverJson]?.let { decode<PlexServer>(it) })
    }

    fun update(change: (Settings) -> Settings) {
        _settings.update(change)
        scope.launch { context.dataStore.edit { it[settingsJson] = PlexJson.encodeToString(_settings.value) } }
    }

    suspend fun saveAccount(token: String) { context.dataStore.edit { it[accountToken] = token } }

    /** Forgets the server too: its saved token belongs to whoever was watching before. */
    suspend fun saveUser(token: String, name: String) {
        context.dataStore.edit { it[userToken] = token; it[userName] = name; it.remove(serverJson) }
    }

    suspend fun saveServer(server: PlexServer?) {
        context.dataStore.edit {
            if (server == null) it.remove(serverJson) else it[serverJson] = PlexJson.encodeToString(server)
        }
    }

    suspend fun clearSignIn() {
        context.dataStore.edit { listOf(accountToken, userToken, userName, serverJson).forEach { k -> it.remove(k) } }
    }

    private inline fun <reified T> decode(json: String): T? = runCatching { PlexJson.decodeFromString<T>(json) }.getOrNull()
}
