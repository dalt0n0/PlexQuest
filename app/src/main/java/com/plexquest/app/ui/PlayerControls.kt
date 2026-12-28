package com.plexquest.app.ui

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plexquest.app.data.*
import com.plexquest.app.playback.*
import com.plexquest.app.plex.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.layout
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

enum class Tray(val label: String) { TRACKS("Sound and subtitles"), CHAPTERS("Chapters"), QUEUE("Up Next"), MORE("More") }

/** Room for a button per tray. Smaller windows share one button and switch trays with tabs. */
private val WindowSize.spacious get() = width >= 1000.dp && !short

/**
 * The remote control. Sits at the bottom of its space with an optional tray above it, so opening a
 * tray never moves the buttons out from under the pointer.
 */
@Composable
fun PlayerControls(modifier: Modifier = Modifier, startTray: Tray? = null) {
    val graph = LocalGraph.current
    val player = graph.player
    val state by player.state.collectAsState()
    val visible by graph.hud.visible.collectAsState()
    var tray by remember { mutableStateOf(startTray) }
    LaunchedEffect(tray, visible) { if (!visible) tray = startTray; graph.hud.hold(tray != null) }

    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            // Any pointer movement over the controls counts as using them.
            awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); graph.hud.show() } }
        },
    ) {
        val window = WindowSize(maxWidth, maxHeight)
        val open = tray
        val error = state.error
        CompositionLocalProvider(LocalWindow provides window) {
            Column(
                Modifier.fillMaxSize().padding(if (window.narrow || window.short) 10.dp else 24.dp),
                Arrangement.spacedBy(12.dp, Alignment.Bottom), Alignment.CenterHorizontally,
            ) {
                when {
                    error != null -> ErrorCard(error, player::retry, player::stop)
                    open != null -> Column(Modifier.weight(1f, fill = false).widthIn(max = 860.dp).fillMaxWidth().clip(Shape.Sheet).background(Tone.Velvet)) {
                        // Small windows have one button for every tray, so the choice moves in here.
                        if (!window.spacious) TrayTabs(open, state, { tray = it }) { tray = null }
                        TrayContent(open, state)
                    }
                    else -> Prompt(state)
                }
                // In a short window an open tray needs all the height there is.
                if (error == null && (open == null || !window.short)) Column(
                    Modifier.widthIn(max = 1040.dp).fillMaxWidth().clip(if (window.narrow) Shape.Sheet else Shape.Panel).background(Tone.Velvet)
                        .padding(horizontal = if (window.narrow) 14.dp else 32.dp, vertical = if (window.short || window.narrow) 8.dp else 20.dp),
                    Arrangement.spacedBy(if (window.short) 0.dp else 10.dp),
                ) {
                    if (!window.short) Heading(state)
                    Timeline(state)
                    Transport(state, open) { tray = if (tray == it) null else it }
                }
            }
        }
    }
}

@Composable
private fun TrayTabs(open: Tray, state: PlayerState, onOpen: (Tray) -> Unit, onClose: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Tray.entries.filter { it != Tray.CHAPTERS || state.chapters.size > 1 }.forEach { Choice(it.label, it == open, { onOpen(it) }) }
    }
    RoundButton(Icons.Rounded.Close, "Close", onClose, size = 48.dp, filled = false)
}

@Composable
private fun Heading(state: PlayerState) {
    val item = state.item ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(item.displayTitle, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.episodeCode?.let { Text("$it, ${item.title}", Modifier.weight(1f, fill = false), color = Tone.Muted, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun Timeline(state: PlayerState) {
    val player = LocalGraph.current.player
    val api = LocalApi.current
    val position by player.position.collectAsState()
    val length = state.durationMs.coerceAtLeast(1)
    var drag by remember { mutableStateOf<Float?>(null) }
    var hover by remember { mutableStateOf<Float?>(null) }
    val shown = drag?.let { (it * length).toLong() } ?: position
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(clock(shown), Modifier.width(72.dp), style = MaterialTheme.typography.titleMedium)
        BoxWithConstraints(Modifier.weight(1f).height(48.dp), Alignment.CenterStart) {
            val wide = maxWidth
            Box(
                Modifier.fillMaxSize().semantics { contentDescription = "Timeline, ${clock(position)} of ${clock(length)}" }
                    .pointerInput(length) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent()
                                hover = if (e.type == PointerEventType.Exit) null else (e.changes.first().position.x / size.width).coerceIn(0f, 1f)
                            }
                        }
                    }
                    .pointerInput(length) {
                        // Seek only on release: every seek is a network round trip.
                        awaitEachGesture {
                            drag = (awaitFirstDown().position.x / size.width).coerceIn(0f, 1f)
                            while (true) {
                                val c = awaitPointerEvent().changes.first()
                                if (!c.pressed) break
                                c.consume()
                                drag = (c.position.x / size.width).coerceIn(0f, 1f)
                            }
                            drag?.let { player.seekTo((it * length).toLong()) }
                            drag = null
                        }
                    }
                    .drawBehind {
                        val thick = if (hover != null || drag != null) 12.dp.toPx() else 8.dp.toPx()
                        bar(0f, 1f, thick, Tone.VeilHover)
                        hover?.let { bar(0f, it, thick, Tone.Veil) }
                        bar(0f, shown.toFloat() / length, thick, Tone.Amber)
                        state.chapters.drop(1).forEach { c ->
                            val x = size.width * c.startTimeOffset / length
                            drawRect(Tone.Velvet, Offset(x - 1.dp.toPx(), center.y - thick / 2), Size(2.dp.toPx(), thick))
                        }
                        drawCircle(Tone.Cream, if (drag != null) 14.dp.toPx() else 10.dp.toPx(), Offset((size.width * shown / length).coerceIn(0f, size.width), center.y))
                    },
            )
            val at = drag ?: hover
            if (at != null) Preview(api, state, (at * length).toLong(), Modifier.align(Alignment.TopStart).offset(x = (wide * at - 100.dp).coerceIn(0.dp, (wide - 200.dp).coerceAtLeast(0.dp))))
        }
        Text("-" + clock(length - shown), Modifier.width(80.dp), color = Tone.Muted, style = MaterialTheme.typography.titleMedium)
    }
}

private fun DrawScope.bar(from: Float, to: Float, thick: Float, color: Color) = drawRoundRect(
    color, Offset(size.width * from, center.y - thick / 2), Size(size.width * (to - from).coerceIn(0f, 1f), thick), CornerRadius(thick / 2),
)

/** Floats above the timeline without taking part in layout, so nothing shifts under the pointer. */
@Composable
private fun Preview(api: PlexApi, state: PlayerState, at: Long, modifier: Modifier) {
    val thumb = state.plan?.let { api.scrubThumbnail(it.part, at) }
    val chapter = state.chapters.lastOrNull { it.startTimeOffset <= at }?.tag?.ifEmpty { null }
    Column(
        modifier.floatAbove().width(200.dp).clip(Shape.Card).background(Tone.Curtain), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (thumb != null) AsyncImage(thumb, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(clock(at), Modifier.padding(6.dp), style = MaterialTheme.typography.titleMedium)
        if (chapter != null) Text(chapter, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), color = Tone.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun Modifier.floatAbove() = layout { measurable, _ ->
    val p = measurable.measure(androidx.compose.ui.unit.Constraints())
    layout(p.width, 0) { p.place(0, -p.height - 8.dp.roundToPx(), 1f) }
}

@Composable
private fun Transport(state: PlayerState, tray: Tray?, onTray: (Tray) -> Unit) {
    val graph = LocalGraph.current
    val player = graph.player
    val window = LocalWindow.current
    val roomy = window.width >= 760.dp
    val tiny = window.width < 400.dp
    val fill = graph.prefs.settings.collectAsState().value.fillWindow
    val main = if (roomy && !window.short) 76.dp else 60.dp
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.align(Alignment.CenterStart), Arrangement.spacedBy(8.dp)) {
            RoundButton(Icons.Rounded.KeyboardArrowDown, "Browse while this plays", { graph.hud.dock(true) }, filled = false)
            if (roomy) RoundButton(Icons.Rounded.Close, "Stop", player::stop, filled = false)
            if (roomy) RoundButton(
                Icons.Rounded.AspectRatio, if (fill) "Show the whole picture" else "Fill the window",
                { graph.prefs.update { it.copy(fillWindow = !fill) } }, active = fill, filled = false,
            )
        }
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(if (roomy) 14.dp else 8.dp), Alignment.CenterVertically) {
            if (!tiny) RoundButton(Icons.Rounded.Replay10, "Back 10 seconds", { player.seekBy(-PlayerController.SEEK_BACK_MS) })
            PlayButton(state, main)
            if (!tiny) RoundButton(Icons.Rounded.Forward30, "Forward 30 seconds", { player.seekBy(PlayerController.SEEK_FORWARD_MS) })
            if (state.nextUp != null && roomy) RoundButton(Icons.Rounded.SkipNext, "Next", player::playNext)
        }
        Row(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(8.dp)) {
            fun open(t: Tray) = { onTray(t) }
            if (window.spacious) {
                if (state.chapters.size > 1) RoundButton(Icons.Rounded.Bookmarks, "Chapters", open(Tray.CHAPTERS), active = tray == Tray.CHAPTERS, filled = false)
                RoundButton(Icons.Rounded.Subtitles, "Sound and subtitles", open(Tray.TRACKS), active = tray == Tray.TRACKS, filled = false)
                RoundButton(Icons.AutoMirrored.Rounded.QueueMusic, "Up Next", open(Tray.QUEUE), active = tray == Tray.QUEUE, filled = false)
                RoundButton(Icons.Rounded.Tune, "Volume, speed, sleep timer and quality", open(Tray.MORE), active = tray == Tray.MORE, filled = false)
            } else RoundButton(Icons.Rounded.Tune, "Options", { onTray(tray ?: Tray.TRACKS) }, active = tray != null, filled = false)
        }
    }
}

@Composable
private fun PlayButton(state: PlayerState, size: androidx.compose.ui.unit.Dp) {
    val player = LocalGraph.current.player
    if (state.buffering) Box(Modifier.size(size), Alignment.Center) { CircularProgressIndicator(Modifier.size(size * .7f), Tone.Amber, 4.dp) }
    else RoundButton(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.playing) "Pause" else "Play", player::toggle, size = size, active = true)
}

/** The strip under the browsing screens. The picture itself is drawn by the window, in the gap on the left. */
@Composable
fun DockedPlayer(state: PlayerState, pictureWidth: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val position by graph.player.position.collectAsState()
    val item = state.item ?: return
    Box(modifier.fillMaxWidth().background(Tone.Velvet)) {
        Row(Modifier.fillMaxSize().padding(start = pictureWidth, end = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Pressable({ graph.hud.dock(false) }, Modifier.weight(1f).fillMaxHeight(), label = "Return to ${item.displayTitle}") { hot ->
                Column(Modifier.fillMaxSize().background(if (hot) Tone.Veil else Color.Transparent).padding(horizontal = 16.dp), Arrangement.Center) {
                    Text(state.error ?: item.displayTitle, color = if (state.error == null) Tone.Cream else Tone.Alert, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${clock(state.durationMs - position)} left", color = Tone.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            PlayButton(state, 52.dp)
            RoundButton(Icons.Rounded.Close, "Stop", graph.player::stop, size = 52.dp, filled = false)
        }
        Box(Modifier.fillMaxWidth(position.toFloat() / state.durationMs.coerceAtLeast(1)).height(3.dp).background(Tone.Amber))
    }
}

/** Skip and next-up buttons. Shown with the controls, and on their own when the controls are hidden. */
@Composable
fun Prompt(state: PlayerState) {
    val player = LocalGraph.current.player
    if (state.subtitlesTooSlow) {
        // Offered, not imposed: some viewers would rather wait than lose the subtitles.
        return Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth(), Arrangement.End) {
            PrimaryButton("Turn off subtitles to stop the pauses", { player.chooseSubtitle(null) }, icon = Icons.Rounded.Subtitles)
        }
    }
    val marker = state.marker ?: return
    val next = state.nextUp
    val text = when {
        marker.type == "intro" -> "Skip intro"
        marker.isFinal && next != null -> "Next: " + (next.episodeCode ?: next.title)
        else -> "Skip credits"
    }
    Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth(), Arrangement.End) { PrimaryButton(text, player::skipMarker, icon = Icons.Rounded.SkipNext) }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit, onStop: () -> Unit) = Column(
    Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(Shape.Sheet).background(Tone.Curtain).padding(28.dp), Arrangement.spacedBy(18.dp),
) {
    Text(message, style = MaterialTheme.typography.titleLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { PrimaryButton("Try again", onRetry); SecondaryButton("Stop", onStop) }
}

// ── Trays ───────────────────────────────────────────────────────────────────

@Composable
private fun TrayContent(tray: Tray, state: PlayerState) = when (tray) {
    Tray.TRACKS -> TracksTray(state)
    Tray.CHAPTERS -> ChaptersTray(state)
    Tray.QUEUE -> QueueTray(state)
    Tray.MORE -> MoreTray(state)
}

@Composable
private fun TracksTray(state: PlayerState) {
    val graph = LocalGraph.current
    val settings by graph.prefs.settings.collectAsState()
    val plan = state.plan ?: return
    var finding by remember(state.item?.ratingKey) { mutableStateOf(false) }
    if (finding) return SubtitleFinder(state) { finding = false }
    val sound: LazyListScope.() -> Unit = {
        item { TrayTitle("Sound") }
        items(plan.part.audio, key = { "a" + it.id }) { a -> MenuRow(a.label, { graph.player.chooseAudio(a) }, note = a.title, selected = a.id == plan.audio?.id) }
    }
    val subtitles: LazyListScope.() -> Unit = {
        item { TrayTitle("Subtitles") }
        item { MenuRow("Off", { graph.player.chooseSubtitle(null) }, selected = plan.subtitle == null) }
        items(plan.part.subtitles, key = { "s" + it.id }) { t -> MenuRow(t.label, { graph.player.chooseSubtitle(t) }, note = t.title, selected = t.id == plan.subtitle?.id) }
        item { MenuRow("Find more subtitles", { finding = true }, trailing = { Icon(Icons.Rounded.Search, null) }) }
        if (plan.subtitle != null && !plan.burnSubtitle) item {
            Stepper("Size", "${(settings.subtitleScale * 100).roundToInt()}%", settings.subtitleScale, .6f..2f, .1f, Modifier.padding(16.dp)) { v -> graph.prefs.update { it.copy(subtitleScale = v) } }
        }
    }
    if (LocalWindow.current.narrow) LazyColumn(Modifier.padding(horizontal = 10.dp)) { subtitles(); sound() }
    else Row(Modifier.padding(20.dp), Arrangement.spacedBy(20.dp)) {
        LazyColumn(Modifier.weight(1f), content = sound)
        LazyColumn(Modifier.weight(1f), content = subtitles)
    }
}

@Composable
private fun TrayTitle(text: String) = Text(text, Modifier.padding(16.dp, 6.dp), color = Tone.Muted, style = MaterialTheme.typography.titleMedium)

/** Searches the subtitle sites the Plex server knows about. */
@Composable
private fun SubtitleFinder(state: PlayerState, onDone: () -> Unit) {
    val graph = LocalGraph.current
    val item = state.item ?: return
    val settings by graph.prefs.settings.collectAsState()
    val own = remember { java.util.Locale.getDefault().language }
    val language = settings.subtitleLanguage ?: own
    var adding by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to sound and subtitles", onDone, size = 48.dp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((listOf(language, own) + LANGUAGES).distinct()) { l ->
                    Choice(java.util.Locale.forLanguageTag(l).displayLanguage, l == language, { graph.prefs.update { it.copy(subtitleLanguage = l) } })
                }
            }
        }
        key(language) {
            load("subtitles/${item.ratingKey}/$language") { findSubtitles(item.ratingKey, language) }.Show(Modifier.fillMaxWidth().height(160.dp)) { found ->
                if (found.isEmpty()) Notice("No subtitles found", "Try another language.", Modifier.fillMaxWidth())
                else LazyColumn {
                    items(found) { s ->
                        MenuRow(
                            s.title ?: s.label,
                            {
                                if (adding == null) {
                                    adding = s.key
                                    scope.launch {
                                        try { graph.player.addSubtitle(s); onDone() } catch (e: PlexException) { graph.hud.say(e.message.orEmpty()) }
                                        adding = null
                                    }
                                }
                            },
                            note = listOfNotNull(s.providerTitle, "For the deaf and hard of hearing".takeIf { s.hearingImpaired }, "Foreign parts only".takeIf { s.forced }).joinToString(", ").ifEmpty { null },
                            trailing = { if (adding == s.key) CircularProgressIndicator(Modifier.size(24.dp), Tone.Amber, 3.dp) else Icon(Icons.Rounded.Add, null) },
                        )
                    }
                }
            }
        }
    }
}

private val LANGUAGES = listOf("en", "es", "fr", "de", "it", "pt", "nl", "sv", "da", "nb", "fi", "pl", "cs", "tr", "ru", "uk", "el", "he", "ar", "hi", "zh", "ja", "ko")

@Composable
private fun QueueTray(state: PlayerState) {
    val player = LocalGraph.current.player
    if (state.upcoming.isEmpty()) return Notice(
        state.following?.let { "Next: ${it.episodeCode ?: it.title}" } ?: "Nothing lined up",
        "Point at any title while you browse and choose Add to Up Next.", Modifier.fillMaxWidth(),
    )
    LazyColumn(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
        items(state.upcoming.size) { i ->
            val item = state.upcoming[i]
            MenuRow(
                item.displayTitle, { player.playUpcoming(i) }, note = listOfNotNull(item.episodeCode?.let { "$it, ${item.title}" }, item.duration?.let(::shortTime)).joinToString(", "),
                trailing = {
                    Row {
                        if (i > 0) RoundButton(Icons.Rounded.VerticalAlignTop, "Play ${item.displayTitle} next", { player.moveToFront(i) }, size = 48.dp, filled = false)
                        RoundButton(Icons.Rounded.Close, "Remove ${item.displayTitle}", { player.removeUpcoming(i) }, size = 48.dp, filled = false)
                    }
                },
            )
        }
        if (state.upcoming.size > 1) item { MenuRow("Clear all", player::clearUpcoming) }
    }
}

@Composable
private fun ChaptersTray(state: PlayerState) {
    val graph = LocalGraph.current
    val position = graph.player.position.collectAsState().value
    val now = state.chapters.indexOfLast { it.startTimeOffset <= position }.coerceAtLeast(0)
    LazyRow(state = rememberLazyListState(now), contentPadding = PaddingValues(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(state.chapters.size) { i ->
            val c = state.chapters[i]
            Pressable({ graph.player.seekTo(c.startTimeOffset) }, Modifier.width(220.dp), selected = i == now) { hot ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Shape.Card).background(Tone.Curtain).border(3.dp, if (hot) Tone.Cream else if (i == now) Tone.Amber else Color.Transparent, Shape.Card)) {
                        Artwork(c.thumb, 440, 248, Modifier.fillMaxSize())
                    }
                    Text(c.tag.ifEmpty { "Chapter ${i + 1}" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(clock(c.startTimeOffset), color = Tone.Muted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun MoreTray(state: PlayerState) {
    val graph = LocalGraph.current
    val player = graph.player
    val s by graph.prefs.settings.collectAsState()
    val local = LocalApi.current.server.kind == ConnectionKind.LOCAL
    Column(Modifier.verticalScroll(rememberScrollState()).padding(if (LocalWindow.current.narrow) 16.dp else 28.dp), Arrangement.spacedBy(22.dp)) {
        Stepper("Volume in PlexQuest", "${(s.volume * 100).roundToInt()}%", s.volume, 0f..1f, .1f) { v -> graph.prefs.update { it.copy(volume = v) } }
        Options("Speed", listOf(.75f, 1f, 1.25f, 1.5f, 2f), state.speed, { if (it == 1f) "Normal" else "${it.toString().removeSuffix(".0")}x" }, onChoose = player::setSpeed)
        val timer = state.sleepAt
        Options<Any?>(
            "Sleep timer", listOf(null, 15, 30, 60, 90, SleepTimer.EndOfVideo), (timer as? SleepTimer.At)?.minutes ?: timer,
            { when (it) { null -> "Off"; is Int -> "$it min"; else -> "When this ends" } },
        ) { if (it == SleepTimer.EndOfVideo) player.sleepAtEnd() else player.setSleepTimer(it as Int?) }
        Options("Quality", Quality.entries, if (local) s.quality else s.remoteQuality, { it.label }) { q ->
            graph.prefs.update { if (local) it.copy(quality = q) else it.copy(remoteQuality = q) }
            player.replan()
        }
        Options("Picture", listOf(false, true), s.fillWindow, { if (it) "Fill the window" else "Whole picture" }) { on -> graph.prefs.update { it.copy(fillWindow = on) } }
        Options("3D file", Stereo.entries, state.stereo, { it.label }, "Shows one eye's picture instead of both", player::setStereo)
        val versions = state.item?.media.orEmpty()
        if (versions.size > 1) Options("Version", versions, versions.firstOrNull { it.id == state.plan?.media?.id }, { m -> m?.title ?: m?.resolutionLabel.orEmpty() }) { m -> m?.let { player.chooseVersion(it.id) } }
        state.plan?.let { Text(listOfNotNull(it.summary, it.reason).joinToString(". "), color = Tone.Muted, style = MaterialTheme.typography.bodyMedium) }
    }
}
