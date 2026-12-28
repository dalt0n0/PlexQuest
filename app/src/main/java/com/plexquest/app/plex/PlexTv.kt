package com.plexquest.app.plex

import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** plex.tv: device linking, Plex Home users and the list of servers. */
class PlexTv(private val http: PlexHttp, base: String = "https://plex.tv", discover: String = "https://discover.provider.plex.tv") {
    private val root = base.toHttpUrl()
    private val catalogue = discover.toHttpUrl()

    private fun url(path: String, block: HttpUrl.Builder.() -> Unit = {}) =
        root.newBuilder().addPathSegments(path).apply(block).build()

    /** Four-character code the viewer types at plex.tv/link on any other device. */
    suspend fun createPin(): Pin =
        http.json(Request.Builder().url(url("api/v2/pins")).post(FormBody.Builder().build()).build())

    suspend fun checkPin(id: Long): Pin = http.json(Request.Builder().url(url("api/v2/pins/$id")).build())

    suspend fun homeUsers(token: String): List<HomeUser> =
        http.json<HomeUsers>(Request.Builder().url(url("api/v2/home/users")).header(PlexHttp.TOKEN, token).build()).users

    /** Returns the token that acts as [user]. */
    suspend fun switchUser(token: String, user: HomeUser, pin: String?): String {
        val request = Request.Builder()
            .url(url("api/v2/home/users/${user.uuid}/switch") { if (pin != null) addQueryParameter("pin", pin) })
            .header(PlexHttp.TOKEN, token)
            .post(FormBody.Builder().build())
            .build()
        return http.json<HomeUser>(request).authToken ?: throw PlexException("Couldn't switch to ${user.title}")
    }

    /** Everything on the watchlist, newest first. */
    suspend fun watchlist(token: String): List<PlexItem> {
        val all = mutableListOf<PlexItem>()
        while (true) {
            val url = catalogue.newBuilder().addPathSegments("library/sections/watchlist/all")
                .addQueryParameter("sort", "watchlistedAt:desc").addQueryParameter("includeCollections", "1").addQueryParameter("includeExternalMedia", "1")
                .addQueryParameter("X-Plex-Container-Start", "${all.size}").addQueryParameter("X-Plex-Container-Size", "100").build()
            val page = http.json<ContainerEnvelope>(Request.Builder().url(url).header(PlexHttp.TOKEN, token).build()).container
            all += page.metadata
            if (page.metadata.isEmpty() || all.size >= (page.totalSize ?: 0)) return all
        }
    }

    suspend fun setWatchlisted(token: String, item: PlexItem, on: Boolean) {
        val id = item.guid?.substringAfterLast('/') ?: return
        val url = catalogue.newBuilder().addPathSegments(if (on) "actions/addToWatchlist" else "actions/removeFromWatchlist").addQueryParameter("ratingKey", id).build()
        http.text(Request.Builder().url(url).header(PlexHttp.TOKEN, token).put(FormBody.Builder().build()).build())
    }

    suspend fun servers(token: String): List<Resource> = http.json<List<Resource>>(
        Request.Builder()
            .url(url("api/v2/resources") {
                addQueryParameter("includeHttps", "1")
                addQueryParameter("includeRelay", "1")
                addQueryParameter("includeIPv6", "1")
            })
            .header(PlexHttp.TOKEN, token)
            .build(),
    ).filter { it.isServer }
}
