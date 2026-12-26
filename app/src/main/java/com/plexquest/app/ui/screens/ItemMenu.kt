package com.plexquest.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.plexquest.app.plex.*
import com.plexquest.app.ui.*
import kotlinx.coroutines.launch

/** Everything you can do to a title without opening it. */
@Composable
fun ItemMenu() {
    val graph = LocalGraph.current
    val api = LocalApi.current
    val item = graph.navigator.menu.collectAsState().value ?: return
    val player by graph.player.state.collectAsState()
    fun close() = graph.navigator.showMenu(null)
    BackHandler(onBack = ::close)

    /** Closes at once and reports back only when there is something to say. */
    fun act(done: String?, block: suspend () -> Unit) {
        close()
        graph.scope.launch {
            try {
                block()
                if (done != null) graph.hud.say(done)
            } catch (e: PlexException) {
                graph.hud.say(e.message.orEmpty())
            }
        }
    }
    suspend fun titles() = api.playable(item).ifEmpty { throw PlexException("There's nothing to play here") }

    val several = item.type == "season" || item.type == "collection" || item.type == "playlist"
    val continuing = item.progress > 0 ||
        api.cached<List<Hub>>("home")?.firstOrNull { it.hubIdentifier == "continue" }?.metadata?.any { it.ratingKey == item.ratingKey } == true
    Sheet(listOfNotNull(item.displayTitle, item.episodeCode, item.title.takeIf { item.type == "season" }).joinToString(", "), ::close) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            MenuRow(if (item.progress > 0) "Resume, ${shortTime(item.remainingMs)} left" else "Play", {
                act(null) { titles().let { graph.watch(api, it.first(), rest = it.drop(1)) } }
            })
            if (item.progress > 0) MenuRow("Play from the start", { act(null) { graph.watch(api, item, fromStart = true) } })
            if (player.active) {
                MenuRow("Play next", { act("Playing next") { graph.player.lineUp(titles(), first = true) } })
                MenuRow("Add to Up Next", { act("Added to Up Next") { graph.player.lineUp(titles(), first = false) } })
            }
            if (item.type == "episode" && item.grandparentRatingKey != null) {
                MenuRow("Go to ${item.displayTitle}", { close(); graph.navigator.open(Route.Detail(item.grandparentRatingKey, item.parentRatingKey)) })
            }
            if (!several || item.type == "season") {
                if (!item.isWatched) MenuRow("Mark as watched", { act(null) { api.setWatched(item.ratingKey, true) } })
                if (item.isWatched || item.progress > 0 || (item.viewedLeafCount ?: 0) > 0) MenuRow("Mark as unwatched", { act(null) { api.setWatched(item.ratingKey, false) } })
            }
            if (continuing) MenuRow("Remove from Continue watching", { act(null) { api.removeFromContinueWatching(item.ratingKey) } })
        }
    }
}
