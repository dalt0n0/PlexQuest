package com.plexquest.app

import com.plexquest.app.data.Quality
import com.plexquest.app.playback.Delivery
import com.plexquest.app.playback.PlaybackPlan
import com.plexquest.app.playback.PlaybackPlanner
import com.plexquest.app.plex.*
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlexClientTest {
    private val servers = mutableListOf<MockWebServer>()
    private val http = PlexHttp("client-1")

    private fun server(handler: (RecordedRequest) -> String?): MockWebServer = MockWebServer().also { s ->
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                handler(request)?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
        }
        s.start()
        servers += s
    }

    private fun MockWebServer.base() = "http://127.0.0.1:$port"
    private fun api(s: MockWebServer) = PlexServer("m1", "Den", s.base(), "secret").let { http.server = it; PlexApi(http, it) }

    @After fun close() = servers.forEach { it.shutdown() }

    @Test fun `reads an item with every quirk plex sends`() = runBlocking<Unit> {
        val s = server {
            """{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"42","type":"episode","title":"Pilot","index":1,"parentIndex":2,
            "grandparentTitle":"Show","grandparentRatingKey":40,"duration":1000,"viewOffset":250,"rating":8,"somethingNew":{"a":1},
            "Media":[{"id":7,"videoResolution":"1080","width":1920,"height":1080,"aspectRatio":"1.78","optimizedForStreaming":1,
              "Part":[{"id":9,"key":"/library/parts/9/1/file.mkv","Stream":[{"id":1,"streamType":2,"codec":"aac","selected":"1","default":true}]}]}],
            "Marker":[{"type":"credits","startTimeOffset":900,"endTimeOffset":1000,"final":true}],
            "UltraBlurColors":{"topLeft":"102030","topRight":"203040","bottomLeft":"000000","bottomRight":"ffffff"}}]}}"""
        }
        val item = api(s).item("42")
        assertEquals("S2 E1", item.episodeCode)
        assertEquals("40", item.grandparentRatingKey)
        assertEquals(.25f, item.progress, .001f)
        assertEquals("1080p", item.media.single().resolutionLabel)
        assertTrue(item.media.single().parts.single().audio.single().selected)
        assertTrue(item.markers.single().isFinal)
        assertEquals("102030", item.blurColors!!.topLeft)
    }

    @Test fun `the token goes to its own server as a header and nowhere else`() = runBlocking<Unit> {
        val mine = server { """{"MediaContainer":{}}""" }
        val other = server { "{}" }
        val api = api(mine)
        api.libraries()
        val seen = mine.takeRequest()
        assertEquals("secret", seen.getHeader("X-Plex-Token"))
        assertEquals("client-1", seen.getHeader("X-Plex-Client-Identifier"))
        assertFalse(seen.requestLine.contains("secret"))
        http.text(Request.Builder().url(other.base()).build())
        assertNull(other.takeRequest().getHeader("X-Plex-Token"))
        assertFalse(api.image("/library/metadata/1/thumb/2", 100, 150)!!.contains("secret"))
    }

    @Test fun `a redirect to another host does not leak the token`() = runBlocking<Unit> {
        val other = server { "{}" }
        val mine = MockWebServer().also { it.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.base() + "/x")); it.start(); servers += it }
        api(mine)
        http.text(Request.Builder().url(mine.base() + "/a").build())
        assertEquals("secret", mine.takeRequest().getHeader("X-Plex-Token"))
        assertNull(other.takeRequest().getHeader("X-Plex-Token"))
    }

    @Test fun `home drops music and duplicate rows`() = runBlocking<Unit> {
        val s = server { r ->
            when {
                r.path!!.startsWith("/hubs/continueWatching") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"movie"}]}}"""
                r.path!!.startsWith("/hubs") -> """{"MediaContainer":{"Hub":[
                    {"title":"Continue","hubIdentifier":"home.continueWatching","Metadata":[{"ratingKey":"1","type":"movie"}]},
                    {"title":"Continue Watching","hubIdentifier":"home.continue","Metadata":[{"ratingKey":"1","type":"movie"}]},
                    {"title":"Albums","hubIdentifier":"home.music.recent","Metadata":[{"ratingKey":"5","type":"album"}]},
                    {"title":"New films","hubIdentifier":"home.movies.recent","more":"1","Metadata":[{"ratingKey":"2","type":"movie"}]}]}}"""
                else -> null
            }
        }
        assertEquals(listOf("Continue watching", "New films"), api(s).home().map { it.title })
    }

    @Test fun `credits gather every library and skip episodes of shows already listed`() = runBlocking<Unit> {
        val s = server { r ->
            val p = r.path!!
            when {
                p.endsWith("/library/sections") -> """{"MediaContainer":{"Directory":[{"key":"1","type":"movie"},{"key":"2","type":"show"},{"key":"3","type":"artist"}]}}"""
                "actor=77" !in p -> null
                p.startsWith("/library/sections/1/all") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"10","type":"movie"}]}}"""
                "type=2" in p -> """{"MediaContainer":{"Metadata":[{"ratingKey":"20","type":"show"}]}}"""
                "type=4" in p -> """{"MediaContainer":{"Metadata":[{"ratingKey":"21","type":"episode","grandparentRatingKey":"20"},{"ratingKey":"31","type":"episode","grandparentRatingKey":"30"}]}}"""
                else -> null
            }
        }
        val c = api(s).credits("77")
        assertEquals(listOf("10"), c.films.map { it.ratingKey })
        assertEquals(listOf("20"), c.shows.map { it.ratingKey })
        assertEquals(listOf("31"), c.guest.map { it.ratingKey })
    }

    @Test fun `watchlist gathers every page and is matched to the server by guid`() = runBlocking<Unit> {
        val seen = mutableListOf<String>()
        val s = server { r ->
            val p = r.path!!; seen += "${r.method} $p ${r.getHeader("X-Plex-Token")}"
            when {
                "watchlist/all" in p && "Start=0" in p -> """{"MediaContainer":{"totalSize":2,"Metadata":[{"ratingKey":"a","guid":"plex://movie/a","type":"movie","title":"A"}]}}"""
                "watchlist/all" in p -> """{"MediaContainer":{"totalSize":2,"Metadata":[{"ratingKey":"b","guid":"plex://show/b","type":"show","title":"B"}]}}"""
                p.startsWith("/library/all") && "type=1" in p -> """{"MediaContainer":{"Metadata":[{"ratingKey":"10","guid":"plex://movie/a","type":"movie"}]}}"""
                p.startsWith("/library/all") -> """{"MediaContainer":{}}"""
                "addToWatchlist" in p -> "{}"
                else -> null
            }
        }
        val http = PlexHttp("me")
        val tv = PlexTv(http, s.url("/").toString(), s.url("/").toString())
        val wanted = tv.watchlist("viewer")
        assertEquals(listOf("A", "B"), wanted.map { it.title })
        val found = api(s).findHere(wanted)
        assertEquals(listOf("10", null), found.map { it.here?.ratingKey })
        tv.setWatchlisted("viewer", wanted[0], true)
        assertTrue(seen.toString(), seen.last().startsWith("PUT /actions/addToWatchlist?ratingKey=a viewer"))
    }

    @Test fun `play picks the right episode of a show and the unwatched part of a season`() = runBlocking<Unit> {
        val s = server { r ->
            when {
                r.path!!.startsWith("/library/metadata/new/allLeaves") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"special","type":"episode","parentIndex":0},{"ratingKey":"pilot","type":"episode","parentIndex":1}]}}"""
                r.path!!.startsWith("/library/metadata/new") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"new","type":"show"}]}}"""
                r.path!!.startsWith("/library/metadata/s1/children") -> """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"episode","viewCount":1},{"ratingKey":"2","type":"episode"}]}}"""
                else -> null
            }
        }
        assertEquals(listOf("pilot"), api(s).playable(PlexItem(ratingKey = "new", type = "show")).map { it.ratingKey })
        assertEquals(listOf("2"), api(s).playable(PlexItem(ratingKey = "s1", type = "season")).map { it.ratingKey })
    }

    @Test fun `conversion starts where the viewer resumes`() {
        val media = Media("1", height = 2160, parts = listOf(Part("1")))
        val plan = com.plexquest.app.playback.PlaybackPlan(com.plexquest.app.playback.Delivery.CONVERT_ALL, media, 0, media.parts[0], null, null)
        val url = com.plexquest.app.playback.PlaybackPlanner.transcodeUrl(api(server { null }), "9", plan, "s", 857_400)
        assertTrue(url, "offset=857&" in url && "videoResolution=1920x1080" in url && "maxVideoBitrate=20000" in url)
    }

    @Test fun `next episode crosses seasons and stops at the end`() = runBlocking<Unit> {
        val s = server { """{"MediaContainer":{"Metadata":[{"ratingKey":"1","parentIndex":1},{"ratingKey":"2","parentIndex":2}]}}""" }
        val api = api(s)
        assertEquals("2", api.nextEpisode(PlexItem(ratingKey = "1", grandparentRatingKey = "9"))?.ratingKey)
        assertNull(api.nextEpisode(PlexItem(ratingKey = "2", grandparentRatingKey = "9")))
    }

    private fun identity(id: String) = """{"MediaContainer":{"machineIdentifier":"$id"}}"""
    private fun MockWebServer.connection(local: Boolean = true, relay: Boolean = false) =
        Connection(uri = base(), address = "", port = port, local = local, relay = relay)

    @Test fun `connects to the address that answers as the right server`() = runBlocking<Unit> {
        val impostor = server { identity("someone-else") }
        val real = server { identity("m1") }
        val dead = Connection(uri = "http://127.0.0.1:1", port = 1, local = true)
        val found = ServerConnector(http).connect(
            Resource("Den", "m1", "server", "t", connections = listOf(dead, impostor.connection(), real.connection())), "acct",
        )
        assertEquals(real.base(), found?.baseUrl)
        assertEquals("t", found?.token)
    }

    @Test fun `prefers home over remote over relay`() = runBlocking<Unit> {
        val a = server { identity("m1") }; val b = server { identity("m1") }; val c = server { identity("m1") }
        val connector = ServerConnector(http)
        val all = listOf(c.connection(false, true), b.connection(false), a.connection())
        fun res(l: List<Connection>) = Resource("Den", "m1", "server", connections = l)
        assertEquals(ConnectionKind.LOCAL, connector.connect(res(all), "x")!!.kind)
        assertEquals(ConnectionKind.REMOTE, connector.connect(res(all.take(2)), "x")!!.kind)
        assertEquals(ConnectionKind.RELAY, connector.connect(res(all.take(1)), "x")!!.kind)
        assertNull(connector.connect(res(emptyList()), "x"))
    }

    @Test fun `understands typed addresses`() {
        val n = ServerConnector::normaliseAddress
        assertEquals("http://192.168.1.5:32400", n("192.168.1.5"))
        assertEquals("http://nas:8080", n(" nas:8080 "))
        assertEquals("https://plex.example.com:443", n("https://plex.example.com/"))
        assertNull(n("not an address"))
        assertNull(n(""))
    }

    @Test fun `linking and switching users`() = runBlocking<Unit> {
        val s = server { r ->
            when {
                r.path == "/api/v2/pins" -> """{"id":5,"code":"AB12","expiresIn":900,"authToken":null}"""
                r.path == "/api/v2/pins/5" -> """{"id":5,"code":"AB12","authToken":"acct"}"""
                r.path == "/api/v2/home/users" -> """{"id":1,"users":[{"uuid":"u1","title":"Sam","protected":true},{"uuid":"u2","title":"Kid","protected":0}]}"""
                r.path!!.startsWith("/api/v2/home/users/u1/switch") && r.requestUrl!!.queryParameter("pin") == "1234" -> """{"uuid":"u1","authToken":"sam"}"""
                else -> null
            }
        }
        val tv = PlexTv(http, s.base())
        assertEquals("AB12", tv.createPin().code)
        assertEquals("acct", tv.checkPin(5).authToken)
        val users = tv.homeUsers("acct")
        assertEquals(listOf(true, false), users.map { it.isProtected })
        assertEquals("sam", tv.switchUser("acct", users[0], "1234"))
        assertNotNull(runCatching { tv.switchUser("acct", users[0], "0000") }.exceptionOrNull())
    }

    @Test fun `transcode address keeps the picture when only sound needs work`() {
        val api = PlexApi(http, PlexServer("m1", "Den", "http://den:32400", "secret"))
        fun url(d: Delivery, q: Quality = Quality.ORIGINAL, burn: Boolean = false) =
            PlaybackPlanner.transcodeUrl(api, "42", PlaybackPlan(d, Media(), 1, Part(), null, null, burn, q), "sess").toHttpUrl()
        val copy = url(Delivery.CONVERT_AUDIO)
        assertEquals("/library/metadata/42", copy.queryParameter("path"))
        assertEquals("1", copy.queryParameter("mediaIndex"))
        assertEquals("1", copy.queryParameter("directStream"))
        assertNull(copy.queryParameter("maxVideoBitrate"))
        val full = url(Delivery.CONVERT_ALL, Quality.P720_4, burn = true)
        assertEquals("0", full.queryParameter("directStream"))
        assertEquals("4000", full.queryParameter("maxVideoBitrate"))
        assertEquals("1280x720", full.queryParameter("videoResolution"))
        assertEquals("burn", full.queryParameter("subtitles"))
        assertFalse(full.toString().contains("secret"))
    }
}
