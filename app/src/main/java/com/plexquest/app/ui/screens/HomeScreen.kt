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
import androidx.compose.ui.graphics.Brush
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
fun HomeScreen() {
    val graph = LocalGraph.current
    val api = LocalApi.current
    load("home") { home() }.Show { hubs ->
        val lead = hubs.firstOrNull()?.metadata?.firstOrNull()
            ?: return@Show Notice("Nothing here yet", "Add films or shows to your Plex server and they'll appear here.")
        LaunchedEffect(lead.blurColors) { graph.navigator.setMood(lead.blurColors) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Hero(lead, if (hubs.first().hubIdentifier == "continue") null else hubs.first().title) {
                    if (lead.isPlayable) {
                        PrimaryButton(
                            if (lead.progress > 0) "Resume, ${shortTime(lead.remainingMs)} left" else listOfNotNull("Play", lead.episodeCode).joinToString(" "),
                            { graph.watch(api, lead) }, icon = Icons.Rounded.PlayArrow,
                        )
                    }
                    SecondaryButton("Details", { graph.navigator.openItem(lead) })
                    RoundButton(Icons.Rounded.MoreVert, "More actions", { graph.navigator.showMenu(lead) })
                }
            }
            hubs.forEachIndexed { i, hub ->
                val continuing = hub.hubIdentifier == "continue"
                // The lead already fills the top of the screen; no need to say it twice.
                val items = if (i == 0) hub.metadata.drop(1) else hub.metadata
                if (items.isNotEmpty()) item(key = hub.hubIdentifier + i) { ItemRow(hub.title, items, graph.navigator::openItem, scenes = continuing) }
            }
        }
    }
}

/** Big picture on the right that melts into the panel, words on the left where the melt is darkest. */
@Composable
fun Hero(item: PlexItem, eyebrow: String?, tall: Boolean = false, extra: @Composable ColumnScope.() -> Unit = {}, actions: @Composable RowScope.() -> Unit) {
    val w = LocalWindow.current
    // Shorter windows get a shorter picture, so there is always a row of titles below it.
    Box(Modifier.fillMaxWidth().heightIn(min = minOf(if (tall) 470.dp else 400.dp, w.height * .5f))) {
        Artwork(
            item.backdropPath, 1280, 720,
            Modifier.matchParentSize().padding(start = if (w.narrow) 0.dp else w.width * .16f).melt(), align = Alignment.TopCenter,
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(if (w.narrow) 1f else if (w.medium) .8f else .62f).padding(start = w.inset, end = if (w.narrow) w.inset else 0.dp, top = if (tall) 96.dp else 40.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            if (eyebrow != null) Text(eyebrow, color = Tone.Muted, style = MaterialTheme.typography.titleMedium)
            Text(item.displayTitle, style = if (w.medium) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displayLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(facts(item), color = Tone.Cream, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            extra()
            if (!tall && !w.short && !item.summary.isNullOrBlank()) Text(item.summary, color = Tone.Muted, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), content = actions)
        }
    }
}

fun facts(item: PlexItem): String = listOfNotNull(
    item.episodeCode?.let { "$it, ${item.title}" },
    item.year?.toString()?.takeIf { item.type != "episode" },
    item.contentRating,
    item.duration?.takeIf { it > 0 && item.type != "show" }?.let(::shortTime),
    item.childCount?.takeIf { item.type == "show" }?.let { if (it == 1) "1 season" else "$it seasons" },
    (item.audienceRating ?: item.rating)?.let { "%.1f out of 10".format(it) },
).joinToString("   ")
