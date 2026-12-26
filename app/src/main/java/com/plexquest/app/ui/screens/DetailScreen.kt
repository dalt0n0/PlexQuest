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
import com.plexquest.app.data.*
import com.plexquest.app.plex.*
import com.plexquest.app.ui.*
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(route: Route.Detail) {
    val graph = LocalGraph.current
    load("item/${route.ratingKey}") { item(route.ratingKey) }.Show { item ->
        LaunchedEffect(item.blurColors) { graph.navigator.setMood(item.blurColors) }
        Box(Modifier.fillMaxSize()) {
            if (item.type == "show") ShowPage(item, route.season) else TitlePage(item)
            BackButton(Modifier.padding(if (LocalWindow.current.narrow) 14.dp else 28.dp))
        }
    }
}

@Composable
private fun TitlePage(item: PlexItem) {
    val graph = LocalGraph.current
    val api = LocalApi.current
    var version by remember(item.ratingKey) { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val trailer = item.extras?.metadata?.firstOrNull { it.subtype == "trailer" }
    Page(
        item,
        extra = {
            val media = item.media.firstOrNull { it.id == version } ?: item.media.firstOrNull()
            if (media != null) Text(quality(media), color = Tone.Muted, style = MaterialTheme.typography.bodyMedium)
            Summary(item)
        },
        actions = {
            PrimaryButton(
                if (item.progress > 0) "Resume, ${shortTime(item.remainingMs)} left" else "Play",
                { graph.watch(api, item, mediaId = version) }, icon = Icons.Rounded.PlayArrow,
            )
            if (item.progress > 0) RoundButton(Icons.Rounded.Replay, "Play from the start", { graph.watch(api, item, fromStart = true, mediaId = version) })
            WatchedButton(item)
            if (trailer != null) SecondaryButton("Trailer", { graph.watch(api, trailer) })
            if (item.media.size > 1) SecondaryButton("Versions", { choosing = true })
            if (item.type == "episode" && item.grandparentRatingKey != null) {
                SecondaryButton("All episodes", { graph.navigator.open(Route.Detail(item.grandparentRatingKey, item.parentRatingKey)) })
            }
        },
    ) {}
    if (choosing) Sheet("Choose a version", { choosing = false }) {
        Column { item.media.forEach { m -> MenuRow(quality(m), { version = m.id; choosing = false }, selected = (version ?: item.media.first().id) == m.id) } }
    }
}

private fun quality(m: Media) = listOfNotNull(
    m.title, m.resolutionLabel, "HDR".takeIf { m.parts.firstOrNull()?.video?.isHdr == true }, m.videoCodec?.uppercase(),
    m.audioCodec?.uppercase(), m.bitrate?.let { "%.0f Mbps".format(it / 1000f) },
).joinToString("  ")

@Composable
private fun ShowPage(show: PlexItem, startSeason: String?) {
    val graph = LocalGraph.current
    val api = LocalApi.current
    val next = show.onDeck?.metadata?.firstOrNull()
    val seasons = (load("children/${show.ratingKey}") { children(show.ratingKey) } as? Loadable.Ready)?.value.orEmpty().filter { it.type == "season" }
    var chosen by remember { mutableStateOf(startSeason) }
    val season = seasons.firstOrNull { it.ratingKey == chosen } ?: seasons.firstOrNull { it.ratingKey == next?.parentRatingKey } ?: seasons.firstOrNull { (it.index ?: 0) > 0 } ?: seasons.firstOrNull()
    Page(
        show,
        extra = { Summary(show) },
        actions = {
            if (next != null) PrimaryButton(
                (if (next.progress > 0) "Resume " else "Play ") + (next.episodeCode ?: next.title), { graph.watch(api, next) }, icon = Icons.Rounded.PlayArrow,
            )
            WatchedButton(show)
        },
    ) {
        if (season != null) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(contentPadding = PaddingValues(horizontal = LocalWindow.current.inset), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(seasons, key = { it.ratingKey }) { s -> Choice(s.title, s == season, { chosen = s.ratingKey }) }
                }
                key(season.ratingKey) {
                    load("children/${season.ratingKey}") { children(season.ratingKey) }.Show(Modifier.fillMaxWidth().height(260.dp)) { Episodes(it, next) }
                }
            }
        }
    }
}

@Composable
private fun Episodes(episodes: List<PlexItem>, next: PlexItem?) {
    val nav = LocalGraph.current.navigator
    val at = episodes.indexOfFirst { it.ratingKey == next?.ratingKey }.coerceAtLeast(0)
    LazyRow(
        state = rememberLazyListState(at), contentPadding = PaddingValues(horizontal = LocalWindow.current.inset, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(episodes, key = { it.ratingKey }) { e -> SceneCard(e, { nav.openItem(e) }, Modifier.width(284.dp), listing = true) }
    }
}

@Composable
private fun ColumnScope.Summary(item: PlexItem) {
    if (!item.summary.isNullOrBlank()) Text(item.summary, color = Tone.Cream, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun WatchedButton(item: PlexItem) {
    val api = LocalApi.current
    val scope = LocalGraph.current.scope
    var watched by remember(item) { mutableStateOf(item.isWatched) }
    RoundButton(Icons.Rounded.Check, if (watched) "Mark as unwatched" else "Mark as watched", {
        val to = !watched
        watched = to
        scope.launch { if (orNull { api.setWatched(item.ratingKey, to) } == null) watched = !to }
    }, active = watched)
}

@Composable
private fun Page(
    item: PlexItem, extra: @Composable ColumnScope.() -> Unit, actions: @Composable RowScope.() -> Unit, middle: LazyListScope.() -> Unit,
) {
    val nav = LocalGraph.current.navigator
    val related = (load("related/${item.ratingKey}") { related(item.ratingKey) } as? Loadable.Ready)?.value.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Hero(item, null, tall = true, extra = extra, actions = actions) }
        middle()
        if (item.roles.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(item.directors.firstOrNull()?.let { "Cast, directed by ${it.tag}" } ?: "Cast", Modifier.padding(horizontal = LocalWindow.current.inset))
                LazyRow(contentPadding = PaddingValues(horizontal = LocalWindow.current.inset), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(item.roles.take(20)) { Person(it) }
                }
            }
        }
        items(related.size) { i -> ItemRow(related[i].title, related[i].metadata, nav::openItem) }
    }
}

@Composable
private fun Person(role: Role) = Column(Modifier.width(116.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    Box(Modifier.size(100.dp).clip(Shape.Pill).background(Tone.Veil), Alignment.Center) {
        Text(role.tag.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), color = Tone.Muted, style = MaterialTheme.typography.headlineMedium)
        Artwork(role.thumb, 200, 200, Modifier.fillMaxSize().clip(Shape.Pill))
    }
    Text(role.tag, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    Text(role.role.orEmpty(), color = Tone.Muted, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
