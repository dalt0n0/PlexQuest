package com.plexquest.app.data

import com.plexquest.app.plex.HomeUser
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexException
import com.plexquest.app.plex.PlexHttp
import com.plexquest.app.plex.PlexServer
import com.plexquest.app.plex.PlexTv
import com.plexquest.app.plex.Resource
import com.plexquest.app.plex.ServerConnector
import com.plexquest.app.plex.orNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Session {
    data object Starting : Session
    data class SignedOut(val error: String? = null) : Session
    data class Linking(val code: String?) : Session
    data class ChooseUser(val users: List<HomeUser>, val busy: String? = null, val error: String? = null) : Session
    data class ChooseServer(val servers: List<Resource>?, val busy: String? = null, val error: String? = null) : Session
    data class Ready(val api: PlexApi, val userName: String?) : Session
}

/** Walks the viewer from signed out to connected, skipping every step that has only one answer. */
class SessionStore(
    private val prefs: Prefs,
    private val http: PlexHttp,
    private val tv: PlexTv,
    private val connector: ServerConnector,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<Session>(Session.Starting)
    val state: StateFlow<Session> = _state.asStateFlow()

    private var accountToken: String? = null
    private var userToken: String? = null
    /** Belongs to the person watching, for the parts of Plex that follow them between servers. */
    val viewerToken get() = userToken
    private var userName: String? = null
    private var job: Job? = null

    /** Only one step runs at a time; starting another abandons the last. */
    private fun step(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch { block() }
    }

    fun start() = step {
        val saved = prefs.load()
        accountToken = saved.accountToken
        userToken = saved.userToken ?: saved.accountToken
        userName = saved.userName
        val token = userToken
        when {
            token == null -> _state.value = Session.SignedOut()
            saved.server != null -> reconnect(saved.server, token)
            else -> showServers(autoPick = true)
        }
    }

    private suspend fun reconnect(server: PlexServer, token: String) {
        // The saved address is almost always right, so try it before asking plex.tv anything.
        http.server = server
        val api = PlexApi(http, server)
        if (orNull { api.libraries() } != null) return ready(api)
        val resource = orNull { tv.servers(token) }?.firstOrNull { it.clientIdentifier == server.id }
        val moved = resource?.let { connector.connect(it, token) }
        if (moved != null) use(moved) else showServers(autoPick = false, error = "Can't reach ${server.name}. Is it switched on?")
    }

    fun beginLink() = step {
        _state.value = Session.Linking(null)
        try {
            while (true) {
                val pin = tv.createPin()
                _state.value = Session.Linking(pin.code)
                val token = waitForLink(pin.id, pin.expiresIn) ?: continue
                signedIn(token)
                return@step
            }
        } catch (e: PlexException) {
            _state.value = Session.SignedOut(e.message)
        }
    }

    private suspend fun waitForLink(id: Long, expiresIn: Long): String? {
        repeat((expiresIn / 2).toInt().coerceIn(1, 900)) {
            delay(2_000)
            // A dropped poll is harmless; the next one will catch up.
            orNull { tv.checkPin(id) }?.authToken?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    private suspend fun signedIn(token: String) {
        val users = tv.homeUsers(token)
        prefs.saveAccount(token)
        accountToken = token
        if (users.size > 1) {
            _state.value = Session.ChooseUser(users)
        } else {
            become(token, users.firstOrNull()?.title ?: "Plex viewer")
        }
    }

    fun chooseUser(user: HomeUser, pin: String?) = step {
        val users = (_state.value as? Session.ChooseUser)?.users ?: return@step
        val account = accountToken ?: return@step
        _state.value = Session.ChooseUser(users, busy = user.uuid)
        try {
            become(tv.switchUser(account, user, pin), user.title)
        } catch (e: PlexException) {
            val wrongPin = user.isProtected && (e.code == 401 || e.code == 403)
            _state.value = Session.ChooseUser(users, error = if (wrongPin) "That PIN isn't right" else e.message)
        }
    }

    private suspend fun become(token: String, name: String) {
        userToken = token
        userName = name
        prefs.saveUser(token, name)
        showServers(autoPick = true)
    }

    fun switchUser() = step {
        val account = accountToken ?: return@step
        val before = _state.value
        val users = orNull { tv.homeUsers(account) }.orEmpty()
        _state.value = if (users.size > 1) Session.ChooseUser(users) else before
    }

    fun switchServer() = step { showServers(autoPick = false) }

    private suspend fun showServers(autoPick: Boolean, error: String? = null) {
        val token = userToken ?: return
        _state.value = Session.ChooseServer(null, error = error)
        val servers = try {
            tv.servers(token).sortedWith(compareByDescending<Resource> { it.owned }.thenByDescending { it.presence }.thenBy { it.name })
        } catch (e: PlexException) {
            if (e.code == 401) return signOutNow("Your Plex sign-in has expired. Please link again.")
            _state.value = Session.ChooseServer(emptyList(), error = error ?: e.message)
            return
        }
        val only = servers.singleOrNull()
        if (autoPick && only != null) connect(only, servers) else _state.value = Session.ChooseServer(servers, error = error)
    }

    fun chooseServer(server: Resource) = step {
        connect(server, (_state.value as? Session.ChooseServer)?.servers ?: listOf(server))
    }

    private suspend fun connect(resource: Resource, all: List<Resource>) {
        val token = userToken ?: return
        _state.value = Session.ChooseServer(all, busy = resource.clientIdentifier)
        val server = connector.connect(resource, token)
        if (server != null) use(server)
        else _state.value = Session.ChooseServer(all, error = "Can't reach ${resource.name}. Is it switched on?")
    }

    fun addServer(address: String) = step {
        val token = userToken ?: return@step
        val all = (_state.value as? Session.ChooseServer)?.servers.orEmpty()
        _state.value = Session.ChooseServer(all, busy = MANUAL)
        try {
            use(connector.connectManually(address, token))
        } catch (e: PlexException) {
            _state.value = Session.ChooseServer(all, error = e.message)
        }
    }

    private suspend fun use(server: PlexServer) {
        http.server = server
        prefs.saveServer(server)
        ready(PlexApi(http, server))
    }

    private fun ready(api: PlexApi) { _state.value = Session.Ready(api, userName) }

    fun signOut() = step { signOutNow(null) }

    private suspend fun signOutNow(message: String?) {
        accountToken = null; userToken = null; userName = null
        http.server = null
        prefs.clearSignIn()
        _state.value = Session.SignedOut(message)
    }

    fun cancelLink() { job?.cancel(); _state.value = Session.SignedOut() }

    companion object { const val MANUAL = "manual" }
}
