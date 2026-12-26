package com.plexquest.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexException
import com.plexquest.app.plex.PlexItem

/** The window's current size. People park PlexQuest small beside other apps, so everything adapts to it. */
data class WindowSize(val width: Dp, val height: Dp) {
    val narrow get() = width < 640.dp
    val medium get() = width < 1000.dp
    val short get() = height < 480.dp
    val inset get() = if (narrow) 18.dp else if (medium) 26.dp else 36.dp
}
val LocalWindow = staticCompositionLocalOf { WindowSize(1280.dp, 800.dp) }

/** Smallest comfortable target for a pointer ray held at arm's length. */
val Target = 56.dp

/**
 * Everything pressable goes through here: a laser pointer wobbles, so a target must light up
 * clearly the moment it is hovered and respond the moment it is pressed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    selected: Boolean? = null,
    grow: Float = 1f,
    onHold: (() -> Unit)? = null,
    content: @Composable BoxScope.(hot: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val hot = enabled && (hovered || focused)
    val scale by animateFloatAsState(if (pressed) .97f else if (hot) grow else 1f, spring(.7f, 700f), label = "press")
    Box(
        modifier
            .scale(scale)
            .graphicsLayer { alpha = if (enabled) 1f else .45f }
            .hoverable(source, enabled)
            .combinedClickable(source, null, enabled, role = Role.Button, onLongClickLabel = onHold?.let { "More actions" }, onLongClick = onHold, onClick = onClick)
            .semantics {
                if (label != null) contentDescription = label
                if (selected != null) this.selected = selected
            },
    ) { content(hot || pressed) }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, busy: Boolean = false) =
    Pressable(onClick, modifier, enabled = enabled && !busy) { hot ->
        ButtonBody(text, icon, if (hot) Color(0xFFF7B731) else Tone.Amber, Tone.OnAmber, busy)
    }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) =
    Pressable(onClick, modifier, enabled = enabled) { hot -> ButtonBody(text, icon, if (hot) Tone.VeilHover else Tone.Veil, Tone.Cream, false) }

@Composable
private fun ButtonBody(text: String, icon: ImageVector?, fill: Color, ink: Color, busy: Boolean) {
    Row(
        Modifier.heightIn(min = Target).clip(Shape.Pill).background(fill).padding(horizontal = 24.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), ink, 2.5.dp)
        else if (icon != null) Icon(icon, null, Modifier.size(24.dp), ink)
        Text(text, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = Target, active: Boolean = false, filled: Boolean = true) =
    Pressable(onClick, modifier, label = label, selected = active, grow = 1.05f) { hot ->
        val fill = when {
            active -> Tone.Amber
            hot -> Tone.VeilHover
            filled -> Tone.Veil
            else -> Color.Transparent
        }
        Box(Modifier.size(size).clip(Shape.Pill).background(fill), Alignment.Center) {
            Icon(icon, null, Modifier.size(size * .54f), if (active) Tone.OnAmber else Tone.Cream)
        }
    }

@Composable
fun Choice(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Pressable(onClick, modifier, selected = selected) { hot ->
        Box(
            Modifier.heightIn(min = 48.dp).clip(Shape.Pill)
                .background(if (selected) Tone.Cream else if (hot) Tone.VeilHover else Tone.Veil).padding(horizontal = 20.dp),
            Alignment.Center,
        ) { Text(text, color = if (selected) Tone.Velvet else Tone.Cream, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
    }

/** A full-width row in a list or menu, with an optional tick. */
@Composable
fun MenuRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, note: String? = null, selected: Boolean = false, trailing: @Composable (() -> Unit)? = null) =
    Pressable(onClick, modifier.fillMaxWidth(), selected = selected) { hot ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = Target).clip(Shape.Card).background(if (hot) Tone.VeilHover else Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, color = Tone.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) trailing() else if (selected) Icon(Icons.Rounded.Check, "Selected", tint = Tone.Amber)
        }
    }

// ── Artwork ─────────────────────────────────────────────────────────────────

@Composable
fun Artwork(path: String?, width: Int, height: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, align: Alignment = Alignment.Center) {
    val api = LocalApi.current
    AsyncImage(remember(path, api) { api.image(path, width, height) }, null, modifier, contentScale = scale, alignment = align)
}

@Composable
private fun CardArt(path: String?, title: String, w: Int, h: Int, hot: Boolean, modifier: Modifier, overlay: @Composable BoxScope.() -> Unit) {
    Box(
        modifier.clip(Shape.Card).background(Tone.Curtain)
            .border(BorderStroke(3.dp, if (hot) Tone.Cream else Color.Transparent), Shape.Card),
    ) {
        if (path == null) Column(Modifier.align(Alignment.Center).padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Movie, null, tint = Tone.Muted)
            Text(title, color = Tone.Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, maxLines = 4)
        }
        Artwork(path, w, h, Modifier.fillMaxSize().padding(if (hot) 3.dp else 0.dp).clip(Shape.Card))
        overlay()
    }
}

@Composable
private fun BoxScope.ProgressLine(progress: Float) {
    if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth().height(5.dp).clip(Shape.Pill).background(Color(0x99140E10))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceAtLeast(.03f)).clip(Shape.Pill).background(Tone.Amber))
    }
}

@Composable
private fun BoxScope.WatchBadge(item: PlexItem) {
    val left = if (item.type == "show" || item.type == "season") item.unwatchedLeaves else 0
    if (item.isWatched) {
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(Shape.Pill).background(Tone.Scrim), Alignment.Center) {
            Icon(Icons.Rounded.Check, "Watched", Modifier.size(18.dp), Tone.Cream)
        }
    } else if (left > 0) {
        Text(
            "$left", Modifier.align(Alignment.TopEnd).padding(8.dp).clip(Shape.Pill).background(Tone.Scrim).padding(horizontal = 10.dp, vertical = 4.dp)
                .semantics { contentDescription = "$left unwatched" },
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun PosterCard(item: PlexItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val menu = menuFor(item)
    Pressable(onClick, modifier, label = item.displayTitle, grow = 1.04f, onHold = menu) { hot ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardArt(item.posterPath, item.displayTitle, 320, 480, hot, Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                ProgressLine(item.progress); WatchBadge(item); MenuButton(item, hot, menu)
            }
            CardCaption(item.displayTitle, posterNote(item))
        }
    }
}

/** Quick actions, or null for things this server has no copy of. */
@Composable
private fun menuFor(item: PlexItem): (() -> Unit)? {
    val nav = LocalGraph.current.navigator
    return if (item.type in PlexApi.VIDEO_TYPES || item.type == "playlist") ({ nav.showMenu(item) }) else null
}

/** Appears under the pointer; pressing and holding the card does the same for hands. */
@Composable
private fun BoxScope.MenuButton(item: PlexItem, hot: Boolean, onOpen: (() -> Unit)?) {
    if (hot && onOpen != null) Pressable(onOpen, Modifier.align(Alignment.TopStart).padding(6.dp), label = "More actions for ${item.displayTitle}") { over ->
        Box(Modifier.size(48.dp).clip(Shape.Pill).background(if (over) Tone.Cream else Tone.Scrim), Alignment.Center) {
            Icon(Icons.Rounded.MoreVert, null, tint = if (over) Tone.Velvet else Tone.Cream)
        }
    }
}

private fun posterNote(item: PlexItem) = when (item.type) {
    "episode" -> item.episodeCode
    "season" -> item.title
    "collection", "playlist" -> (item.childCount ?: item.leafCount)?.let { if (it == 1) "1 title" else "$it titles" }
    else -> item.year?.toString()
}

/** Wide card for things already under way, where the scene is a better reminder than the poster. */
@Composable
fun SceneCard(item: PlexItem, onClick: () -> Unit, modifier: Modifier = Modifier, listing: Boolean = false) {
    val menu = menuFor(item)
    Pressable(onClick, modifier, label = item.displayTitle, grow = 1.03f, onHold = menu) { hot ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardArt(if (item.type == "episode") item.thumb else item.backdropPath, item.title, 560, 315, hot, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                ProgressLine(item.progress); WatchBadge(item); MenuButton(item, hot, menu)
            }
            if (listing) CardCaption(listOfNotNull(item.index, item.title).joinToString(". "), item.duration?.let(::shortTime))
            else CardCaption(item.displayTitle, listOfNotNull(item.episodeCode, if (item.progress > 0) "${shortTime(item.remainingMs)} left" else null).joinToString(", ").ifEmpty { item.year?.toString() })
        }
    }
}

@Composable
private fun CardCaption(title: String, note: String?) = Column(Modifier.padding(horizontal = 2.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(note.orEmpty(), color = Tone.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun ItemRow(title: String, items: List<PlexItem>, onOpen: (PlexItem) -> Unit, scenes: Boolean = false, inset: Dp = LocalWindow.current.inset) = Column {
    SectionTitle(title, Modifier.padding(horizontal = inset))
    LazyRow(contentPadding = PaddingValues(horizontal = inset, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        items(items, key = { "${it.type}${it.ratingKey}" }) { item ->
            if (scenes) SceneCard(item, { onOpen(item) }, Modifier.width(284.dp)) else PosterCard(item, { onOpen(item) }, Modifier.width(164.dp))
        }
    }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    val w = LocalWindow.current
    Text(
        text, modifier.padding(start = w.inset, end = w.inset, top = if (w.short) 14.dp else 28.dp, bottom = if (w.short) 8.dp else 16.dp),
        style = if (w.narrow) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** Uses the headset's own keyboard, or a real one if it is connected. */
@Composable
fun TextEntry(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, address: Boolean = false, onDone: () -> Unit = {}) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        text, onText, modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint }, singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge.copy(color = Tone.Cream), cursorBrush = SolidColor(Tone.Amber),
        keyboardOptions = KeyboardOptions(keyboardType = if (address) KeyboardType.Uri else KeyboardType.Text, autoCorrectEnabled = false, imeAction = if (address) ImeAction.Go else ImeAction.Search),
        keyboardActions = KeyboardActions { onDone() },
    ) { field ->
        Box(Modifier.fillMaxWidth().heightIn(min = Target).clip(Shape.Pill).background(Tone.Scrim).padding(horizontal = 24.dp), Alignment.CenterStart) {
            if (text.isEmpty()) Text(hint, color = Tone.Muted, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            field()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.headlineMedium)

// ── Loading ─────────────────────────────────────────────────────────────────

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Failed(val message: String, val retry: () -> Unit) : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
}

/** Shows the last known answer at once and swaps in the fresh one when it lands. */
@Composable
fun <T : Any> load(key: String, fetch: suspend PlexApi.() -> T): Loadable<T> {
    val api = LocalApi.current
    val revision by api.revision.collectAsState()
    var attempt by remember(key) { mutableIntStateOf(0) }
    var state by remember(api, key) { mutableStateOf(api.cached<T>(key)?.let { Loadable.Ready(it) } ?: Loadable.Loading as Loadable<T>) }
    LaunchedEffect(api, key, revision, attempt) {
        try {
            val fresh = api.fetch()
            api.remember(key, fresh)
            state = Loadable.Ready(fresh)
        } catch (e: PlexException) {
            if (state !is Loadable.Ready) state = Loadable.Failed(e.message.orEmpty()) { state = Loadable.Loading; attempt++ }
        }
    }
    return state
}

@Composable
fun <T> Loadable<T>.Show(modifier: Modifier = Modifier.fillMaxSize(), content: @Composable (T) -> Unit) = when (this) {
    is Loadable.Loading -> Box(modifier, Alignment.Center) { CircularProgressIndicator(Modifier.size(48.dp), Tone.Amber, 4.dp) }
    is Loadable.Failed -> Notice(message, "Check that your server is switched on, then try again.", modifier) { PrimaryButton("Try again", retry) }
    is Loadable.Ready -> content(value)
}

@Composable
fun Notice(title: String, detail: String?, modifier: Modifier = Modifier.fillMaxSize(), action: @Composable (() -> Unit)? = null) = Box(modifier, Alignment.Center) {
    Column(Modifier.widthIn(max = 480.dp).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, color = Tone.Muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = 8.dp)) { action() }
    }
}

/** Fades the left and bottom edges to nothing, whatever colour the panel behind happens to be. */
fun Modifier.melt() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.horizontalGradient(0f to Color.Transparent, .65f to Color.Black), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(.35f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

/** A labelled set of mutually exclusive choices. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Options(title: String, all: List<T>, chosen: T, label: (T) -> String, note: String? = null, onChoose: (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { Choice(label(it), it == chosen, { onChoose(it) }) }
    }
    if (note != null) Text(note, color = Tone.Muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Toggle(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (note != null) Text(note, color = Tone.Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Choice("Off", !on, { onChange(false) })
    Choice("On", on, { onChange(true) })
}

/** Buttons rather than a slider: a hand-held ray cannot hold a slider steady to a tenth. */
@Composable
fun Stepper(title: String, value: String, at: Float, range: ClosedFloatingPointRange<Float>, step: Float, modifier: Modifier = Modifier, onChange: (Float) -> Unit) = Row(
    modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    fun go(to: Float) = onChange((Math.round(to / step) * step).coerceIn(range))
    RoundButton(Icons.Rounded.Remove, "Less: $title", { go(at - step) }, size = 48.dp)
    Text(value, Modifier.width(76.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    RoundButton(Icons.Rounded.Add, "More: $title", { go(at + step) }, size = 48.dp)
}

/** A sheet inside the window. */
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) = Box(
    Modifier.fillMaxSize().background(Tone.Scrim).clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
    Alignment.Center,
) {
    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(vertical = 40.dp).clip(Shape.Sheet).background(Tone.Curtain)
            .clickable(remember { MutableInteractionSource() }, null) {}.padding(24.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        SectionTitle(title)
        content()
    }
}

@Composable
fun Inked(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)

fun fadeUp(to: Color) = Brush.verticalGradient(listOf(Color.Transparent, to))

@Composable
fun RowScope.Gap() = Box(Modifier.weight(1f))

// ── Words ───────────────────────────────────────────────────────────────────

fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun shortTime(ms: Long): String {
    val m = (ms + 30_000) / 60_000
    return when {
        m < 1 -> "Under a minute"
        m < 60 -> "$m min"
        m % 60 == 0L -> "${m / 60} hr"
        else -> "${m / 60} hr ${m % 60} min"
    }
}
