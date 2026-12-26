package com.plexquest.app.ui

import com.plexquest.app.plex.BlurColors
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.Tag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface Route {
    val id: String

    data object Home : Route { override val id = "home" }
    data object Search : Route { override val id = "search" }
    data object Playlists : Route { override val id = "playlists" }
    data object Watchlist : Route { override val id = "watchlist" }
    data object Settings : Route { override val id = "settings" }
    /** [genre] or [studio] narrows it to one kind of title, reached from a title page. */
    data class Library(val sectionId: String, val title: String, val type: String, val genre: Tag? = null, val studio: String? = null) : Route {
        override val id = listOfNotNull("library/$sectionId", genre?.id, studio).joinToString("/")
    }
    /** [season] picks which season a show opens on. */
    data class Detail(val ratingKey: String, val season: String? = null) : Route { override val id = "detail/$ratingKey" }
    /** [field] is how the server credits them: actor or director. */
    data class Person(val personId: String, val name: String, val photo: String?, val field: String = "actor") : Route { override val id = "$field/$personId" }
    data class Collection(val item: PlexItem) : Route { override val id = "list/${item.type}/${item.ratingKey}" }
}

/** A plain back stack, shared so the controller's B button and on-screen buttons agree. */
class Navigator {
    private val _stack = MutableStateFlow<List<Route>>(listOf(Route.Home))
    val stack: StateFlow<List<Route>> = _stack.asStateFlow()

    private val _mood = MutableStateFlow<BlurColors?>(null)
    /** Colours of the artwork on show; the window tints itself with these. */
    val mood: StateFlow<BlurColors?> = _mood.asStateFlow()

    private val _menu = MutableStateFlow<PlexItem?>(null)
    /** The title whose quick actions are open. */
    val menu: StateFlow<PlexItem?> = _menu.asStateFlow()
    fun showMenu(item: PlexItem?) { _menu.value = item }

    fun open(route: Route) = _stack.update { if (it.last().id == route.id) it else it + route }
    /** Moves to a top-level place, forgetting how the viewer got there. */
    fun switchTo(route: Route) { _stack.value = if (route == Route.Home) listOf(Route.Home) else listOf(Route.Home, route) }
    fun back(): Boolean {
        if (_stack.value.size <= 1) return false
        _stack.update { it.dropLast(1) }
        return true
    }
    fun reset() { _menu.value = null; _stack.value = listOf(Route.Home); _mood.value = null }
    fun setMood(colors: BlurColors?) { _mood.value = colors }

    /** Opens whatever [item] is: a list, a show at the right episode, or a title page. */
    fun openItem(item: PlexItem) = open(
        when (item.type) {
            "collection", "playlist" -> Route.Collection(item)
            "season" -> Route.Detail(item.parentRatingKey ?: item.ratingKey, season = item.ratingKey)
            else -> Route.Detail(item.ratingKey)
        },
    )
}
