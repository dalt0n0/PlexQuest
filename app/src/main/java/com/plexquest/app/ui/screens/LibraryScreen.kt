package com.plexquest.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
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
import androidx.compose.ui.draw.alpha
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap

private val Grid = GridCells.Adaptive(132.dp)
private val GridPadding @Composable get() = PaddingValues(start = LocalWindow.current.inset, end = LocalWindow.current.inset, top = 8.dp, bottom = 36.dp)

@Composable
fun LibraryScreen(route: Route.Library) {
    val nav = LocalGraph.current.navigator
    LaunchedEffect(route) { nav.setMood(null) }
    var sort by rememberSaveable { mutableStateOf(SortOrder.ADDED) }
    var unwatched by rememberSaveable { mutableStateOf(false) }
    var genreKey by rememberSaveable { mutableStateOf<String?>(null) }
    var genreName by rememberSaveable { mutableStateOf<String?>(null) }
    var collections by rememberSaveable { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val narrowed = route.genre != null || route.studio != null
    val query = LibraryQuery(sort, unwatched, route.genre?.id ?: genreKey, route.studio)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (narrowed) Row(Modifier.padding(horizontal = LocalWindow.current.inset, vertical = if (LocalWindow.current.short) 10.dp else 22.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                BackButton()
                Text("${route.genre?.tag ?: route.studio} in ${route.title}", style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else ScreenTitle(route.title)
            Row(Modifier.padding(horizontal = LocalWindow.current.inset).padding(bottom = 16.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Choice("All", !unwatched && !collections, { unwatched = false; collections = false })
                Choice("Unwatched", unwatched && !collections, { unwatched = true; collections = false })
                if (!narrowed) Choice("Collections", collections, { collections = true })
                if (!collections) {
                    Spacer(Modifier.width(12.dp))
                    SecondaryButton(sort.label, { sheet = "sort" }, icon = Icons.AutoMirrored.Rounded.Sort)
                    if (!narrowed) SecondaryButton(genreName ?: "All genres", { sheet = "genre" }, icon = Icons.Rounded.FilterList)
                }
            }
            if (collections) {
                load("collections/${route.sectionId}") { collections(route.sectionId) }.Show { list ->
                    if (list.isEmpty()) Notice("No collections in ${route.title}", null) else ItemGrid(list, nav::openItem)
                }
            } else {
                key(query) { PagedGrid(route.sectionId, query, nav::openItem) }
            }
        }
        when (sheet) {
            "sort" -> Sheet("Sort by", { sheet = null }) {
                Column { SortOrder.entries.forEach { MenuRow(it.label, { sort = it; sheet = null }, selected = it == sort) } }
            }
            "genre" -> Sheet("Genre", { sheet = null }) {
                load("genres/${route.sectionId}") { genres(route.sectionId) }.Show(Modifier.fillMaxWidth().height(200.dp)) { genres ->
                    LazyColumn {
                        item { MenuRow("All genres", { genreKey = null; genreName = null; sheet = null }, selected = genreKey == null) }
                        items(genres, key = { it.key }) { g -> MenuRow(g.title, { genreKey = g.key; genreName = g.title; sheet = null }, selected = genreKey == g.key) }
                    }
                }
            }
        }
    }
}

@Composable
fun ItemGrid(items: List<PlexItem>, onOpen: (PlexItem) -> Unit) = LazyVerticalGrid(
    Grid, contentPadding = GridPadding, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
) { items(items.size) { PosterCard(items[it], { onOpen(items[it]) }) } }

/**
 * Lays out the full library at once and fetches only the pages in view, so the scroll position is
 * honest and jumping to a letter costs one request, however large the library.
 */
@Composable
private fun PagedGrid(sectionId: String, query: LibraryQuery, onOpen: (PlexItem) -> Unit) {
    val api = LocalApi.current
    val pages = remember { mutableStateMapOf<Int, List<PlexItem>>() }
    var refreshed by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val revision by api.revision.collectAsState()
    LaunchedEffect(revision) { if (revision != refreshed) { refreshed = revision; pages.clear() } }

    load("library/$sectionId/$query") { libraryPage(sectionId, query, 0) }.Show { first ->
        if (first.total == 0) return@Show Notice(if (query.unwatchedOnly) "You've watched everything here" else "Nothing matches", null)
        // One request per page, however many of its posters are in view.
        val inView by remember(grid) { derivedStateOf { grid.layoutInfo.visibleItemsInfo.map { it.index / PlexApi.PAGE }.toSet() } }
        inView.forEach { page ->
            if (page > 0 && page !in pages) key(page, refreshed) { LaunchedEffect(Unit) { fetch(api, sectionId, query, page, pages) } }
        }
        Row(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                Grid, Modifier.weight(1f), grid, GridPadding,
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(first.total) { i ->
                    val page = i / PlexApi.PAGE
                    val item = (if (page == 0) first.items else pages[page])?.getOrNull(i % PlexApi.PAGE)
                    if (item != null) PosterCard(item, { onOpen(item) }) else Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(Shape.Card).background(Tone.Veil))
                }
            }
            if (query.sort == SortOrder.TITLE && first.total > PlexApi.PAGE) {
                (load("letters/$sectionId/$query") { letters(sectionId, query) } as? Loadable.Ready)?.value
                    // Only trust the index when it describes exactly the list on show.
                    ?.takeIf { l -> l.sumOf { it.size } == first.total }
                    ?.let { letters -> LetterStrip(letters) { at -> scope.launch { grid.scrollToItem(at) } } }
            }
        }
    }
}

private suspend fun fetch(api: PlexApi, sectionId: String, query: LibraryQuery, page: Int, into: SnapshotStateMap<Int, List<PlexItem>>) {
    // Letting go of a fast scroll should not leave a request behind for every page it crossed.
    kotlinx.coroutines.delay(120)
    while (page !in into) {
        orNull { api.libraryPage(sectionId, query, page * PlexApi.PAGE) }?.let { into[page] = it.items }
            ?: kotlinx.coroutines.delay(5_000)
    }
}

@Composable
private fun LetterStrip(letters: List<Directory>, onJump: (Int) -> Unit) {
    val starts = remember(letters) { letters.runningFold(0) { at, l -> at + l.size } }
    LazyColumn(Modifier.fillMaxHeight().width(64.dp).padding(end = 12.dp)) {
        items(letters.size) { i ->
            Pressable({ onJump(starts[i]) }, label = "Jump to ${letters[i].title}") { hot ->
                Box(Modifier.fillMaxWidth().height(40.dp).clip(Shape.Pill).background(if (hot) Tone.VeilHover else Color.Transparent), Alignment.Center) {
                    Text(letters[i].title, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen() {
    val nav = LocalGraph.current.navigator
    LaunchedEffect(Unit) { nav.setMood(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Playlists")
        load("playlists") { playlists() }.Show { list ->
            if (list.isEmpty()) Notice("No video playlists", "Playlists you make in any Plex app appear here.") else ItemGrid(list, nav::openItem)
        }
    }
}

@Composable
fun WatchlistScreen() {
    val graph = LocalGraph.current
    LaunchedEffect(Unit) { graph.navigator.setMood(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Watchlist")
        load("watchlist") { findHere(graph.watchlist.refresh()) }.Show { list ->
            if (list.isEmpty()) return@Show Notice("Your watchlist is empty", "Add films and shows from their pages here, or in any Plex app.")
            val (here, missing) = list.partition { it.here != null }
            LazyVerticalGrid(
                Grid, contentPadding = GridPadding, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (here.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("In your libraries") }
                    items(here.size) { i -> here[i].here!!.let { PosterCard(it, { graph.navigator.openItem(it) }) } }
                }
                if (missing.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Not in your libraries") }
                    items(missing.size) { i -> WantedCard(missing[i].item) }
                }
            }
        }
    }
}

/** Nothing here to open or play, so the one thing it offers is coming off the list. */
@Composable
private fun WantedCard(item: PlexItem) {
    val graph = LocalGraph.current
    val api = LocalApi.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(Shape.Card).background(Tone.Curtain)) {
            Artwork(item.posterPath, 320, 480, Modifier.fillMaxSize().alpha(.55f))
            RoundButton(Icons.Rounded.BookmarkRemove, "Remove ${item.title} from your watchlist", {
                graph.scope.launch {
                    try { graph.watchlist.set(item, false); api.revision.value++ } catch (e: PlexException) { graph.hud.say(e.message.orEmpty()) }
                }
            }, Modifier.align(Alignment.BottomEnd).padding(6.dp), size = 48.dp)
        }
        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.year?.toString().orEmpty(), color = Tone.Muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun CollectionScreen(list: PlexItem) {
    val graph = LocalGraph.current
    val api = LocalApi.current
    LaunchedEffect(list) { graph.navigator.setMood(list.blurColors) }
    load("list/${list.ratingKey}") { listItems(list) }.Show { items ->
        val playable = items.filter { it.isPlayable }
        fun start(order: List<PlexItem>) = graph.watch(api, order.first(), rest = order.drop(1))
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = LocalWindow.current.inset, vertical = if (LocalWindow.current.short) 10.dp else 22.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                BackButton()
                Text(list.title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (playable.isNotEmpty()) {
                    PrimaryButton("Play all", { start(playable) }, icon = Icons.Rounded.PlayArrow)
                    SecondaryButton("Shuffle", { start(playable.shuffled()) }, icon = Icons.Rounded.Shuffle)
                }
            }
            if (items.isEmpty()) Notice("This list is empty", null) else ItemGrid(items, graph.navigator::openItem)
        }
    }
}

@Composable
fun PersonScreen(person: Route.Person) {
    val nav = LocalGraph.current.navigator
    LaunchedEffect(person) { nav.setMood(null) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = LocalWindow.current.inset, vertical = if (LocalWindow.current.short) 10.dp else 22.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            BackButton()
            Portrait(person.name, person.photo, Modifier.size(72.dp))
            Text(person.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        load("credits/${person.id}") { credits(person.personId, person.field) }.Show { c ->
            val groups = listOf("Films" to c.films, "TV shows" to c.shows, (if (person.field == "actor") "Guest appearances" else "Episodes") to c.guest).filter { it.second.isNotEmpty() }
            if (groups.isEmpty()) return@Show Notice("Nothing else with ${person.name} in your libraries", null)
            LazyVerticalGrid(
                Grid, contentPadding = GridPadding, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                groups.forEach { (title, items) ->
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title) }
                    items(items.size) { PosterCard(items[it], { nav.openItem(items[it]) }) }
                }
            }
        }
    }
}

@Composable
fun SearchScreen() {
    val nav = LocalGraph.current.navigator
    val api = LocalApi.current
    LaunchedEffect(Unit) { nav.setMood(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Hub>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        val q = text.trim()
        error = null
        if (q.length < 2) { results = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(250)
        try { results = api.search(q) } catch (e: PlexException) { error = e.message }
    }
    Column(Modifier.fillMaxSize()) {
        TextEntry(text, { text = it }, "Search films, shows and episodes", Modifier.padding(horizontal = LocalWindow.current.inset).padding(top = 20.dp, bottom = 8.dp))
        val found = results
        when {
            error != null -> Notice("Search didn't work", error)
            found == null -> Notice("Results appear here as you type", null)
            found.isEmpty() -> Notice("Nothing found for \"${text.trim()}\"", null)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(found.size) { i -> ItemRow(found[i].title, found[i].metadata, nav::openItem, scenes = found[i].type == "episode") }
            }
        }
    }
}
