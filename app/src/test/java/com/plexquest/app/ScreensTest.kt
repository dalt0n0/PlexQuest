package com.plexquest.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.media3.common.text.Cue
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.SuccessResult
import com.github.takahirom.roborazzi.captureRoboImage
import com.plexquest.app.data.Session
import com.plexquest.app.playback.Delivery
import com.plexquest.app.playback.PlaybackPlan
import com.plexquest.app.playback.PlayerState
import com.plexquest.app.plex.*
import com.plexquest.app.ui.*
import com.plexquest.app.ui.screens.*
import java.net.URLDecoder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders each screen at panel size into build/outputs/roborazzi for a human to look at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-land-mdpi")
abstract class ScreenShots {
    @get:Rule val compose = createComposeRule()
    protected lateinit var graph: AppGraph
    protected lateinit var api: PlexApi

    private val names = listOf("Harbour Lights", "The Long Orbit", "Paper Tigers of the North", "Nine Bridges", "Salt", "A Quiet Engine", "Marigold", "Wintering", "The Cartographer's Daughter", "Low Tide")
    protected val blur = BlurColors("7a3b2a", "2a4a5a", "4a2040", "162a3a")
    protected fun film(i: Int, seen: Boolean = false, at: Long? = null) = PlexItem(
        ratingKey = "m$i", type = "movie", title = names[i % 10], year = 2009 + i, thumb = "/p$i", art = "/a$i", duration = 7_260_000, viewOffset = at,
        viewCount = if (seen) 1 else null, contentRating = "PG-13", audienceRating = 8.1, blurColors = blur,
        summary = "A lighthouse keeper on the last manned station on the coast starts receiving signals from a ship that sank forty years ago, and has to decide who else to tell before the winter storms close the only road out.",
        genres = listOf(Tag("9", "Drama"), Tag("10", "Mystery")), studio = "Northlight", librarySectionID = "1", librarySectionTitle = "Films", guid = "plex://movie/$i", directors = listOf(Tag("4", "Ines Okafor")),
        roles = listOf("Mara Lindqvist" to "Keeper", "Tom Achebe" to "Harbour master", "Yuki Brandt" to "The Voice", "Leo Santos" to "Radio operator").map { Role(it.first, it.first, it.second) },
        media = listOf(
            Media(id = "1", videoResolution = "4k", videoCodec = "hevc", audioCodec = "truehd", bitrate = 48_000, width = 3840, height = 1600,
                parts = listOf(Part(id = "1", indexes = null, streams = listOf(
                    Stream("1", 1, "hevc", colorTrc = "smpte2084"), Stream("2", 2, "truehd", extendedDisplayTitle = "English (TrueHD 7.1)"), Stream("3", 2, "ac3", extendedDisplayTitle = "English (AC3 Stereo)", title = "Director's commentary"),
                    Stream("4", 3, "srt", key = "/s", extendedDisplayTitle = "English (SRT External)"), Stream("5", 3, "pgs", extendedDisplayTitle = "French (PGS)"))))),
            Media(id = "2", videoResolution = "1080", videoCodec = "h264", audioCodec = "aac", bitrate = 9_000),
        ),
        chapters = (0..7).map { Chapter(listOf("Arrival", "First signal", "The road", "Radio silence", "Ebb", "The keeper", "Storm", "Morning")[it], it + 1, it * 900_000L, (it + 1) * 900_000L, "/c$it") },
    )
    protected fun episode(i: Int) = PlexItem(
        ratingKey = "e$i", type = "episode", title = listOf("Pilot light", "Undertow", "The ferryman", "Glass", "Homecoming")[i % 5], index = i + 1, parentIndex = 2, parentRatingKey = "s2",
        grandparentRatingKey = "show", grandparentTitle = "Tideline", grandparentThumb = "/p20", grandparentArt = "/a20", thumb = "/a${i + 30}", duration = 3_120_000,
        viewOffset = if (i == 2) 1_400_000 else null, viewCount = if (i < 2) 1 else null, blurColors = blur,
    )
    protected val show = PlexItem(ratingKey = "show", type = "show", title = "Tideline", year = 2021, childCount = 3, leafCount = 24, viewedLeafCount = 10, contentRating = "TV-14", audienceRating = 8.7,
        thumb = "/p20", art = "/a20", summary = "Three siblings return to run their family's failing ferry company, and find the river is carrying more than passengers.", blurColors = blur, onDeck = OnDeck(listOf(episode(2))))

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        Coil.setImageLoader(ImageLoader.Builder(app).components { add(coil.intercept.Interceptor { chain ->
            val key = URLDecoder.decode(chain.request.data.toString(), "UTF-8")
            SuccessResult(android.graphics.drawable.BitmapDrawable(app.resources, art(key)), chain.request, DataSource.MEMORY)
        }) }.build())
        graph = AppGraph(app)
        api = PlexApi(graph.http, PlexServer("x", "Living room server", "http://127.0.0.1:9", "t"))
        api.remember("libraries", listOf(Directory("1", "Films", "movie"), Directory("2", "TV shows", "show"), Directory("3", "Documentaries", "movie")))
    }

    /** Stand-in artwork: a plain two-tone wash, different for each path. */
    private fun art(key: String): Bitmap {
        val seed = Regex("/[apc](\\d+)").find(key)?.groupValues?.get(1)?.toInt() ?: 3
        val poster = "/p" in key.substringAfter("url=")
        val b = Bitmap.createBitmap(if (poster) 320 else 640, if (poster) 480 else 360, Bitmap.Config.ARGB_8888)
        val hue = (seed * 47f + 15) % 360
        Canvas(b).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, b.width * .6f, b.height.toFloat(), android.graphics.Color.HSVToColor(floatArrayOf(hue, .55f, .85f)), android.graphics.Color.HSVToColor(floatArrayOf((hue + 50) % 360, .7f, .25f)), Shader.TileMode.CLAMP)
        })
        return b
    }

    protected fun shot(name: String, background: Color = Color.Black, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PlexQuestTheme {
                CompositionLocalProvider(LocalGraph provides graph, LocalApi provides api) {
                    Box(Modifier.fillMaxSize().background(background)) { content() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    protected fun browse(name: String, route: Route? = null) {
        val f = graph.session.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(graph.session) as kotlinx.coroutines.flow.MutableStateFlow<Session>).value = Session.Ready(api, "Sam")
        route?.let(graph.navigator::switchTo)
        shot(name) { WindowRoot { Box(Modifier.fillMaxSize().background(Color(0xFF35506A))) } }
    }
}

class BrowseScreensTest : ScreenShots() {
    @Test fun home() = home("home")
    @Test @Config(qualifiers = "w800dp-h600dp-land-mdpi") fun homeMedium() = home("small_home_medium")
    @Test @Config(qualifiers = "w480dp-h720dp-mdpi") fun homeNarrow() = home("small_home_narrow")
    @Test @Config(qualifiers = "w800dp-h600dp-land-mdpi") fun docked() = home("small_docked") {
        val f = graph.player.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(graph.player) as kotlinx.coroutines.flow.MutableStateFlow<PlayerState>).value = PlayerState(item = film(4), playing = true, durationMs = 7_260_000, videoWidth = 1920, videoHeight = 1080)
        graph.hud.dock(true)
    }
    private fun home(name: String, before: (() -> Unit)? = null) {
        api.remember("home", listOf(
            Hub("Continue watching", hubIdentifier = "continue", metadata = listOf(film(0, at = 2_400_000), episode(2), film(3, at = 5_900_000), film(4, at = 900_000))),
            Hub("Recently added films", hubIdentifier = "r", metadata = (1..9).map { film(it, seen = it == 3) }),
        ))
        before?.invoke()
        browse(name)
    }
    @Test fun library() {
        api.remember("library/1/${LibraryQuery()}", Page((0..59).map { film(it % 12, seen = it % 5 == 0) }, 400)); browse("library", Route.Library("1", "Films", "movie"))
    }
    @Test fun film() {
        api.remember("item/m0", film(0, at = 2_400_000)); api.remember("related/m0", listOf(Hub("More like this", metadata = (2..8).map { film(it) }))); browse("film", Route.Detail("m0"))
    }
    @Test fun series() {
        api.remember("item/show", show); api.remember("related/show", emptyList<Hub>())
        api.remember("children/show", (1..3).map { PlexItem(ratingKey = "s$it", type = "season", title = "Season $it", index = it) }); api.remember("children/s2", (0..4).map(::episode))
        browse("series", Route.Detail("show"))
    }
    @Test @Config(qualifiers = "w480dp-h720dp-mdpi") fun filmNarrow() {
        api.remember("item/m0", film(0, at = 2_400_000)); api.remember("related/m0", emptyList<Hub>()); browse("small_film", Route.Detail("m0"))
    }
    @Test @Config(qualifiers = "w480dp-h720dp-mdpi") fun libraryNarrow() {
        api.remember("library/1/${LibraryQuery()}", Page((0..59).map { film(it % 12) }, 400)); browse("small_library", Route.Library("1", "Films", "movie"))
    }
    @Test @Config(qualifiers = "w480dp-h500dp-mdpi") fun linkingNarrow() = shot("small_linking", Tone.Velvet) { CompositionLocalProvider(LocalWindow provides WindowSize(480.dp, 500.dp)) { Gate(Session.Linking("K7QX")) } }
    @Test fun person() {
        api.remember("credits/actor/7", Credits(listOf(film(0), film(3), film(6)), listOf(show), listOf(episode(1), episode(3)))); browse("person", Route.Person("7", "Mara Lindqvist", null))
    }
    @Test fun watchlist() {
        api.remember("watchlist", listOf(Wanted(film(1), film(1)), Wanted(film(2), film(2)), Wanted(film(5), null), Wanted(film(7), null))); browse("watchlist", Route.Watchlist)
    }
    @Test fun genre() {
        api.remember("library/1/${LibraryQuery(genre = "9")}", Page((0..11).map { film(it) }, 12)); browse("genre", Route.Library("1", "Films", "movie", genre = Tag("9", "Drama")))
    }
    @Test fun itemMenu() {
        graph.navigator.showMenu(film(3, at = 900_000)); home("item_menu")
    }
    @Test fun search() = browse("search", Route.Search)
    @Test fun settings() = browse("settings", Route.Settings)
    @Test fun welcome() = shot("welcome", Tone.Velvet) { Gate(Session.SignedOut()) }
    @Test fun linking() = shot("linking", Tone.Velvet) { Gate(Session.Linking("K7QX")) }
    @Test fun users() = shot("users", Tone.Velvet) { Gate(Session.ChooseUser(listOf(HomeUser("1", "Sam"), HomeUser("2", "Priya", isProtected = true), HomeUser("3", "Kids")))) }
    @Test fun servers() = shot("servers", Tone.Velvet) { Gate(Session.ChooseServer(listOf(Resource("Living room server", "a", owned = true, presence = true), Resource("Priya's NAS", "b")), error = "Can't reach Priya's NAS. Is it switched on?")) }
}

class PlayerScreensTest : ScreenShots() {
    private fun controls(name: String, tray: Tray?) {
        val f = graph.player.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        val item = film(0)
        @Suppress("UNCHECKED_CAST") (f.get(graph.player) as kotlinx.coroutines.flow.MutableStateFlow<PlayerState>).value = PlayerState(
            item = item, playing = true, durationMs = item.duration!!, queue = listOf(film(2)), rest = listOf(episode(3), film(5)), marker = Marker("intro", 0, 90_000),
            plan = PlaybackPlan(Delivery.DIRECT, item.media[0], 0, item.media[0].parts[0], item.media[0].parts[0].audio[0], item.media[0].parts[0].subtitles[0]),
        )
        graph.player.javaClass.getDeclaredField("_position").apply { isAccessible = true }.let { @Suppress("UNCHECKED_CAST") (it.get(graph.player) as kotlinx.coroutines.flow.MutableStateFlow<Long>).value = 2_532_000 }
        graph.hud.show()
        shot(name, Color(0xFF35506A)) { PlayerControls(Modifier.fillMaxSize(), tray) }
    }
    @Test fun controls() = controls("controls", null)
    @Test fun tracks() = controls("controls_tracks", Tray.TRACKS)
    @Test fun chapters() = controls("controls_chapters", Tray.CHAPTERS)
    @Test @Config(qualifiers = "w560dp-h720dp-mdpi") fun narrow() = controls("small_controls_narrow", null)
    @Test @Config(qualifiers = "w560dp-h720dp-mdpi") fun narrowTray() = controls("small_controls_tray", Tray.TRACKS)
    @Test @Config(qualifiers = "w500dp-h300dp-land-mdpi") fun tiny() = controls("small_controls_tiny", null)
    @Test @Config(qualifiers = "w500dp-h300dp-land-mdpi") fun tinyTray() = controls("small_controls_tiny_tray", Tray.MORE)
    @Test fun queue() = controls("controls_queue", Tray.QUEUE)
    @Test @Config(qualifiers = "w800dp-h600dp-land-mdpi") fun mediumTray() = controls("small_controls_medium", Tray.QUEUE)
    @Test fun more() = controls("controls_more", Tray.MORE)
    @Test fun subtitles() = shot("subtitles", Color(0xFFB9C7CF)) {
        SubtitleCues(listOf(Cue.Builder().setText("You heard it too, didn't you?\nThe ship on the water.").build()), 1f, Modifier.fillMaxSize())
    }
}
