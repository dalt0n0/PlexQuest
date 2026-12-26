package com.plexquest.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.plexquest.app.data.*
import com.plexquest.app.plex.*
import com.plexquest.app.ui.*
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

/** The browsing interface. Navigation moves from a labelled rail, to icons, to a bottom bar as the window shrinks. */
@Composable
fun BrowseApp() {
    val graph = LocalGraph.current
    val session by graph.session.state.collectAsState()
    val mood by graph.navigator.mood.collectAsState()
    BoxWithConstraints(Modifier.fillMaxSize().background(moodBrush(mood))) {
        CompositionLocalProvider(LocalWindow provides WindowSize(maxWidth, maxHeight)) {
            when (val s = session) {
                is Session.Ready -> CompositionLocalProvider(LocalApi provides s.api) { Shell(s); ItemMenu() }
                else -> Gate(s)
            }
        }
    }
}

@Composable
private fun Shell(session: Session.Ready) {
    val stack by LocalGraph.current.navigator.stack.collectAsState()
    val window = LocalWindow.current
    if (window.narrow) Column(Modifier.fillMaxSize()) {
        Screens(stack.last(), session, Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().background(Tone.Velvet).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp)) {
            places(stack).forEach { RailItem(it, false) }
        }
    } else Row(Modifier.fillMaxSize()) {
        val labels = !window.medium
        Column(
            Modifier.width(if (labels) 224.dp else 92.dp).fillMaxHeight().background(Color(0x33140E10)).padding(horizontal = if (labels) 14.dp else 8.dp, vertical = if (window.short) 10.dp else 24.dp)
                .verticalScroll(rememberScrollState()),
            Arrangement.spacedBy(4.dp),
        ) { places(stack).forEach { RailItem(it, labels) } }
        Screens(stack.last(), session, Modifier.weight(1f))
    }
}

@Composable
private fun Screens(route: Route, session: Session.Ready, modifier: Modifier) {
    val saved = rememberSaveableStateHolder()
    AnimatedContent(route, modifier, { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, contentKey = Route::id, label = "screen") { r ->
        // Keeps scroll positions, so Back returns to where the viewer was pointing.
        saved.SaveableStateProvider(r.id) {
            when (r) {
                Route.Home -> HomeScreen()
                Route.Search -> SearchScreen()
                Route.Watchlist -> WatchlistScreen()
                Route.Playlists -> PlaylistsScreen()
                Route.Settings -> SettingsScreen(session)
                is Route.Library -> LibraryScreen(r)
                is Route.Detail -> DetailScreen(r)
                is Route.Person -> PersonScreen(r)
                is Route.Collection -> CollectionScreen(r.item)
            }
        }
    }
}

private data class Place(val name: String, val icon: ImageVector, val route: Route, val here: Boolean)

@Composable
private fun places(stack: List<Route>): List<Place> {
    val libraries = (load("libraries") { libraries() } as? Loadable.Ready)?.value.orEmpty()
    // A title opened from Home still belongs to Home, so light up the place it was opened from.
    val home = stack.getOrNull(1)?.takeIf { it is Route.Library || it is Route.Search || it is Route.Watchlist || it is Route.Playlists || it is Route.Settings } ?: Route.Home
    fun place(name: String, icon: ImageVector, route: Route) = Place(name, icon, route, home.id == route.id)
    return listOf(place("Search", Icons.Rounded.Search, Route.Search), place("Home", Icons.Rounded.Home, Route.Home)) +
        libraries.map { place(it.title, if (it.type == "movie") Icons.Rounded.Movie else Icons.Rounded.Tv, Route.Library(it.key, it.title, it.type)) } +
        listOf(place("Watchlist", Icons.Rounded.Bookmarks, Route.Watchlist), place("Playlists", Icons.AutoMirrored.Rounded.PlaylistPlay, Route.Playlists), place("Settings", Icons.Rounded.Settings, Route.Settings))
}

@Composable
private fun RailItem(place: Place, labelled: Boolean) {
    val nav = LocalGraph.current.navigator
    Pressable({ nav.switchTo(place.route) }, label = place.name, selected = place.here) { hot ->
        val shape = Modifier.clip(Shape.Card).background(if (place.here) Tone.VeilHover else if (hot) Tone.Veil else Color.Transparent)
        if (labelled) Row(Modifier.fillMaxWidth().height(Target).then(shape).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            PlaceIcon(place)
            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else Column(Modifier.size(76.dp, 60.dp).then(shape).padding(horizontal = 4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            // Libraries share icons, so even the smallest layout names them.
            PlaceIcon(place)
            Text(place.name, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PlaceIcon(place: Place) = Icon(place.icon, null, Modifier.size(24.dp), if (place.here) Tone.Amber else Tone.Cream)

/** Title bar for every place reached by going deeper. */
@Composable
fun BackButton(modifier: Modifier = Modifier) {
    val nav = LocalGraph.current.navigator
    RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { nav.back() }, modifier)
}
