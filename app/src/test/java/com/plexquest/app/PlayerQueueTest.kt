package com.plexquest.app

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.plexquest.app.playback.HeadsetRemoval
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.PlexServer
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlayerQueueTest {
    private lateinit var graph: AppGraph
    private lateinit var api: PlexApi
    private fun film(id: String) = PlexItem(ratingKey = id, type = "movie", title = id)
    private val player get() = graph.player
    private val upcoming get() = player.state.value.upcoming.map { it.ratingKey }
    private val playing get() = player.state.value.item?.ratingKey

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext())
        api = PlexApi(graph.http, PlexServer("x", "x", "http://127.0.0.1:9", "t"))
    }

    @Test fun `titles lined up by hand come before the rest of a playlist`() {
        player.play(api, film("a"), rest = listOf(film("b"), film("c")))
        player.lineUp(listOf(film("x")), first = false)
        player.lineUp(listOf(film("w")), first = true)
        assertEquals(listOf("w", "x", "b", "c"), upcoming)
        player.playNext()
        assertEquals("w", playing)
        assertEquals(listOf("x", "b", "c"), upcoming)
    }

    @Test fun `choosing something else keeps what was lined up but not the old playlist`() {
        player.play(api, film("a"), rest = listOf(film("b")))
        player.lineUp(listOf(film("x")), first = false)
        player.play(api, film("z"))
        assertEquals(listOf("x"), upcoming)
        player.stop()
        assertEquals(emptyList<String>(), upcoming)
        player.lineUp(listOf(film("x")), first = false)
        assertEquals("nothing to queue behind", emptyList<String>(), upcoming)
    }

    @Test fun `reordering, removing and jumping ahead`() {
        player.play(api, film("a"), rest = listOf(film("b"), film("c"), film("d")))
        player.moveToFront(2)
        assertEquals(listOf("d", "b", "c"), upcoming)
        player.removeUpcoming(1)
        assertEquals(listOf("d", "c"), upcoming)
        player.playUpcoming(1)
        assertEquals("c", playing)
        assertEquals(listOf("d"), upcoming)
        player.clearUpcoming()
        assertEquals(emptyList<String>(), upcoming)
    }

    @Test fun `only taking the headset off counts as removal`() {
        var removed = 0
        val r = HeadsetRemoval { removed++ }
        val c = ApplicationProvider.getApplicationContext<Context>()
        r.onReceive(c, Intent(HeadsetRemoval.MOUNT).putExtra("state", true))
        r.onReceive(c, Intent(HeadsetRemoval.MOUNT))
        assertEquals(0, removed)
        r.onReceive(c, Intent(HeadsetRemoval.MOUNT).putExtra("state", false))
        assertEquals(1, removed)
    }
}
