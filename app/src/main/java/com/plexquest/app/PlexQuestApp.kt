package com.plexquest.app

import android.app.Application
import android.content.Context
import android.content.Intent
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.plexquest.app.data.Prefs
import com.plexquest.app.data.SessionStore
import com.plexquest.app.playback.PlayerController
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

/**
 * State that must outlive the window: closing or hiding it does not have to end the film.
 */
class AppGraph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val prefs = Prefs(context, scope)
    val http = PlexHttp(prefs.clientId)
    val session = SessionStore(prefs, http, PlexTv(http), ServerConnector(http), scope)
    val player = PlayerController(context, http, prefs, scope)
    val navigator = Navigator()
    val hud = Hud(player.state, scope)

    init {
        scope.launch {
            // The service marks PlexQuest as playing media, so the system leaves it running when hidden.
            player.state.map { it.active }.distinctUntilChanged().collect { active ->
                val service = Intent(context, PlaybackService::class.java)
                if (active) runCatching { context.startService(service) } else context.stopService(service)
            }
        }
    }

    /** Plays something the viewer picked, giving it the full window. */
    fun watch(api: PlexApi, item: PlexItem, fromStart: Boolean = false, mediaId: String? = null, queue: List<PlexItem> = emptyList()) {
        hud.dock(false)
        player.play(api, item, fromStart, mediaId, queue)
    }
}

class PlexQuestApp : Application(), ImageLoaderFactory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.session.start()
    }

    override fun newImageLoader() = ImageLoader.Builder(this).okHttpClient(graph.http.client).crossfade(220).build()
}

val Context.graph: AppGraph get() = (applicationContext as PlexQuestApp).graph
