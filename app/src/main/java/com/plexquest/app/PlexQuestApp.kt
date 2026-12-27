package com.plexquest.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.plexquest.app.data.Prefs
import com.plexquest.app.data.SessionStore
import com.plexquest.app.playback.PlayerController
import com.plexquest.app.data.Watchlist
import com.plexquest.app.playback.ExtraDecoders
import com.plexquest.app.playback.HeadsetRemoval
import com.plexquest.app.playback.PlaybackService
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexHttp
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.PlexTv
import com.plexquest.app.plex.ServerConnector
import com.plexquest.app.ui.Hud
import com.plexquest.app.ui.Navigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * State that must outlive the window: closing or hiding it does not have to end the film.
 */
class AppGraph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val prefs = Prefs(context, scope)
    val http = PlexHttp(prefs.clientId)
    private val tv = PlexTv(http)
    val session = SessionStore(prefs, http, tv, ServerConnector(http), scope)
    val watchlist = Watchlist(tv) { session.viewerToken }
    val player = PlayerController(context, http, prefs, scope)
    val navigator = Navigator()
    val hud = Hud(player.state, scope)

    init {
        HeadsetRemoval { if (prefs.settings.value.pauseOffHead) player.pause() }.register(context)
        scope.launch {
            // The service marks PlexQuest as playing media, so the system leaves it running when hidden.
            player.state.map { it.active }.distinctUntilChanged().collect { active ->
                val service = Intent(context, PlaybackService::class.java)
                if (active) runCatching { context.startService(service) } else context.stopService(service)
            }
        }
    }

    /** Plays something the viewer picked, giving it the full window. */
    fun watch(api: PlexApi, item: PlexItem, fromStart: Boolean = false, mediaId: String? = null, rest: List<PlexItem> = emptyList()) {
        hud.dock(false)
        player.play(api, item, fromStart, mediaId, rest)
    }

    /** Ends the film before [action] changes the viewer or server, as it belongs to the old one. */
    fun leaveSession(action: () -> Unit) {
        val stopped = player.stop()
        scope.launch {
            // Signing out drops the token, so give the last position a moment to reach the server.
            withTimeoutOrNull(1_500) { stopped.join() }
            navigator.reset()
            action()
        }
    }
}

class PlexQuestApp : Application(), ImageLoaderFactory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.session.start()
        graph.scope.launch(Dispatchers.Default) {
            Log.i("PlexQuest", "extra decoders: TrueHD ${ExtraDecoders.audio("audio/true-hd")}, DTS ${ExtraDecoders.audio("audio/vnd.dts")}")
        }
    }

    override fun newImageLoader() = ImageLoader.Builder(this).okHttpClient(graph.http.client).crossfade(220).build()
}

val Context.graph: AppGraph get() = (applicationContext as PlexQuestApp).graph
