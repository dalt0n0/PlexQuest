package com.plexquest.app

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.plexquest.app.data.Prefs
import com.plexquest.app.plex.LibraryQuery
import com.plexquest.app.plex.Page
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.PlexServer
import com.plexquest.app.ui.LocalApi
import com.plexquest.app.ui.LocalGraph
import com.plexquest.app.ui.PlexQuestTheme
import com.plexquest.app.ui.Route
import com.plexquest.app.ui.screens.LibraryScreen
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SessionChangeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `a new viewer does not inherit the last one's server`() = runBlocking {
        val prefs = Prefs(context, CoroutineScope(Dispatchers.Unconfined))
        prefs.saveUser("parent", "Sam")
        prefs.saveServer(PlexServer("x", "x", "http://127.0.0.1:9", "parent-server"))
        assertNotNull(prefs.load().server)
        prefs.saveUser("child", "Kids")
        assertNull(prefs.load().server)
        assertEquals("Kids", prefs.load().userName)
    }

    @Test fun `changing viewer ends the film and its queue`() {
        val graph = AppGraph(context)
        val api = PlexApi(graph.http, PlexServer("x", "x", "http://127.0.0.1:9", "t"))
        fun film(id: String) = PlexItem(ratingKey = id, type = "movie", title = id)
        graph.player.play(api, film("a"), rest = listOf(film("b")))
        graph.leaveSession {}
        assertNull(graph.player.state.value.item)
        assertEquals(emptyList<PlexItem>(), graph.player.state.value.upcoming)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-land-mdpi")
class LibraryPagingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a page in view is asked for once`() {
        val asked = CopyOnWriteArrayList<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val start = request.requestUrl?.queryParameter("X-Plex-Container-Start") ?: request.getHeader("X-Plex-Container-Start")
                    if (request.path.orEmpty().contains("/all")) asked += start.orEmpty()
                    val items = (0 until 60).joinToString(",") { """{"ratingKey":"$start-$it","type":"movie","title":"Film"}""" }
                    return MockResponse().setBody("""{"MediaContainer":{"totalSize":400,"Metadata":[$items]}}""").setHeadersDelay(400, TimeUnit.MILLISECONDS)
                }
            }
            val graph = AppGraph(ApplicationProvider.getApplicationContext())
            val api = PlexApi(graph.http, PlexServer("x", "x", server.url("/").toString().trimEnd('/'), "t"))
            api.remember("library/1/${LibraryQuery()}", Page((0..59).map { PlexItem(ratingKey = "m$it", type = "movie", title = "Film") }, 400))
            compose.mainClock.autoAdvance = false
            compose.setContent {
                PlexQuestTheme { CompositionLocalProvider(LocalGraph provides graph, LocalApi provides api) { LibraryScreen(Route.Library("1", "Films", "movie")) } }
            }
            compose.mainClock.advanceTimeBy(500)
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(80)
            repeat(30) { compose.mainClock.advanceTimeBy(50); Thread.sleep(50); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        }
        assertEquals(listOf("60"), asked.filter { it != "0" })
    }
}
