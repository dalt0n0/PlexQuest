package com.plexquest.app.plex

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class SortOrder(val label: String, val query: String) {
    ADDED("Recently added", "addedAt:desc"),
    TITLE("Title", "titleSort"),
    RELEASED("Release date", "originallyAvailableAt:desc"),
    RATING("Rating", "audienceRating:desc"),
    WATCHED("Recently watched", "lastViewedAt:desc"),
}

@Serializable
data class LibraryQuery(
    val sort: SortOrder = SortOrder.ADDED,
    val unwatchedOnly: Boolean = false,
    val genre: String? = null,
    val studio: String? = null,
)

data class Page(val items: List<PlexItem>, val total: Int)

/** Everything PlexQuest asks of a media server. */
class PlexApi(private val http: PlexHttp, val server: PlexServer) {
    private val root = server.baseUrl.toHttpUrl()

    /** Last good reply per screen, so going back is instant while fresh data loads. */
    private val cache = ConcurrentHashMap<String, Any>()

    @Suppress("UNCHECKED_CAST") fun <T> cached(key: String): T? = cache[key] as T?
    fun remember(key: String, value: Any) { cache[key] = value }

    /** Bumped when watch state changes, so open screens know to refresh. */
    val revision = MutableStateFlow(0)
    fun forgetAll() { cache.clear(); revision.value++ }

    fun url(path: String, vararg query: Pair<String, Any?>): HttpUrl {
        // Keys from the server may already carry a query string.
        val b = root.newBuilder(path.trimStart('/').let { "/$it" })!!
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v.toString()) }
        return b.build()
    }

    private suspend fun get(path: String, vararg query: Pair<String, Any?>): MediaContainer =
        http.json<ContainerEnvelope>(Request.Builder().url(url(path, *query)).build()).container

    /** Video libraries only. Music and photos have better homes than a cinema. */
    suspend fun libraries(): List<Directory> =
        get("library/sections").directories.filter { it.type == "movie" || it.type == "show" }

    suspend fun home(): List<Hub> {
        val watching = orNull { get("hubs/continueWatching/items", "X-Plex-Container-Size" to 30).metadata }.orEmpty()
        val hubs = orNull { get("hubs", "count" to 24, "excludeFields" to "summary").hubs } ?: legacyHome()
        return buildList {
            if (watching.isNotEmpty()) add(Hub(title = "Continue watching", hubIdentifier = "continue", metadata = watching))
            hubs.forEach { hub ->
                val duplicatesWatching = watching.isNotEmpty() &&
                    hub.hubIdentifier.lowercase().let { "continue" in it || "ondeck" in it }
                val video = hub.metadata.filter { it.type in VIDEO_TYPES }
                if (!duplicatesWatching && video.isNotEmpty()) add(hub.copy(metadata = video))
            }
        }
    }

    private suspend fun legacyHome(): List<Hub> = listOf(
        Hub(title = "Continue watching", hubIdentifier = "ondeck", metadata = get("library/onDeck").metadata),
        Hub(title = "Recently added", hubIdentifier = "recent", metadata = get("library/recentlyAdded").metadata),
    )

    suspend fun libraryPage(sectionId: String, query: LibraryQuery, start: Int, size: Int = PAGE): Page {
        val c = get(
            "library/sections/$sectionId/all",
            "sort" to query.sort.query,
            "unwatched" to if (query.unwatchedOnly) 1 else null,
            "genre" to query.genre,
            "studio" to query.studio,
            "X-Plex-Container-Start" to start,
            "X-Plex-Container-Size" to size,
        )
        return Page(c.metadata, c.totalSize ?: (start + c.metadata.size))
    }

    /** How many titles start with each letter, for jumping around a library sorted by title. */
    suspend fun letters(sectionId: String, query: LibraryQuery): List<Directory> = get(
        "library/sections/$sectionId/firstCharacter",
        "unwatched" to if (query.unwatchedOnly) 1 else null, "genre" to query.genre, "studio" to query.studio,
    ).directories

    /** Asks every video library at once. Guest roles and directors are credited on episodes, not on the show. */
    suspend fun credits(personId: String, field: String = "actor"): Credits = coroutineScope {
        val sections = libraries()
        suspend fun find(section: Directory, type: Int) =
            get("library/sections/${section.key}/all", "type" to type, field to personId, "sort" to "originallyAvailableAt:desc").metadata
        val films = sections.filter { it.type == "movie" }.map { async { find(it, 1) } }
        val shows = sections.filter { it.type == "show" }.map { async { if (field == "actor") find(it, 2) else orNull { find(it, 2) }.orEmpty() } }
        val episodes = sections.filter { it.type == "show" }.map { async { orNull { find(it, 4) }.orEmpty() } }
        val regular = shows.awaitAll().flatten()
        val known = regular.map { it.ratingKey }.toSet()
        Credits(films.awaitAll().flatten(), regular, episodes.awaitAll().flatten().filter { it.grandparentRatingKey !in known })
    }

    suspend fun genres(sectionId: String): List<Directory> = get("library/sections/$sectionId/genre").directories
    suspend fun collections(sectionId: String): List<PlexItem> = get("library/sections/$sectionId/collections").metadata
    suspend fun playlists(): List<PlexItem> = get("playlists", "playlistType" to "video").metadata
    suspend fun listItems(item: PlexItem): List<PlexItem> =
        if (item.type == "playlist") get("playlists/${item.ratingKey}/items").metadata
        else get("library/collections/${item.ratingKey}/children").metadata

    suspend fun item(ratingKey: String): PlexItem = get(
        "library/metadata/$ratingKey",
        "includeChapters" to 1, "includeMarkers" to 1, "includeOnDeck" to 1, "includeExtras" to 1,
    ).metadata.firstOrNull() ?: throw PlexException("That's no longer on the server", 404)

    suspend fun children(ratingKey: String): List<PlexItem> = get("library/metadata/$ratingKey/children").metadata
    suspend fun related(ratingKey: String): List<Hub> =
        get("library/metadata/$ratingKey/related", "count" to 16).hubs
            .map { h -> h.copy(metadata = h.metadata.filter { it.type in VIDEO_TYPES }) }
            .filter { it.metadata.isNotEmpty() }

    suspend fun search(text: String): List<Hub> =
        get("hubs/search", "query" to text, "limit" to 24).hubs
            .filter { it.type in setOf("movie", "show", "episode", "collection") && it.metadata.isNotEmpty() }

    /** The episode after [episode], crossing into the next season when needed. */
    suspend fun nextEpisode(episode: PlexItem): PlexItem? {
        val show = episode.grandparentRatingKey ?: return null
        val all = get("library/metadata/$show/allLeaves").metadata
        val at = all.indexOfFirst { it.ratingKey == episode.ratingKey }
        return if (at < 0) null else all.getOrNull(at + 1)
    }

    /** What pressing Play on [item] should play: itself, the episode a show is up to, or a list in order. */
    suspend fun playable(item: PlexItem): List<PlexItem> = when (item.type) {
        "show" -> item(item.ratingKey).onDeck?.metadata.orEmpty().ifEmpty {
            val all = get("library/metadata/${item.ratingKey}/allLeaves").metadata
            listOfNotNull(all.firstOrNull { (it.parentIndex ?: 0) > 0 } ?: all.firstOrNull())
        }.take(1)
        "season" -> children(item.ratingKey).let { all -> all.filter { !it.isWatched }.ifEmpty { all } }
        "collection", "playlist" -> listItems(item).filter { it.isPlayable }
        else -> listOf(item)
    }

    /** The same titles as they exist in this server's libraries. */
    suspend fun findHere(wanted: List<PlexItem>): List<Wanted> = coroutineScope {
        val lane = Semaphore(6)
        wanted.map { w ->
            async {
                lane.withPermit {
                    Wanted(w, get("library/all", "type" to if (w.type == "show") 2 else 1, "guid" to w.guid).metadata.firstOrNull { w.guid != null && it.guid == w.guid })
                }
            }
        }.awaitAll()
    }

    suspend fun removeFromContinueWatching(ratingKey: String) {
        http.text(Request.Builder().url(url("actions/removeFromContinueWatching", "ratingKey" to ratingKey)).put(ByteArray(0).toRequestBody()).build())
        forgetAll()
    }

    suspend fun findSubtitles(ratingKey: String, language: String): List<Stream> =
        get("library/metadata/$ratingKey/subtitles", "language" to language, "hearingImpaired" to 0, "forced" to 0).streams.filter { it.key != null }

    /** Returns before the file has arrived; it turns up on the item a few seconds later. */
    suspend fun addSubtitle(ratingKey: String, key: String) {
        http.text(Request.Builder().url(url("library/metadata/$ratingKey/subtitles", "key" to key)).put(ByteArray(0).toRequestBody()).build())
    }

    suspend fun setWatched(ratingKey: String, watched: Boolean) {
        http.text(
            Request.Builder().url(
                url(if (watched) ":/scrobble" else ":/unscrobble", "key" to ratingKey, "identifier" to "com.plexapp.plugins.library"),
            ).build(),
        )
        forgetAll()
    }

    /** Remembers the chosen tracks on the server, so other Plex apps pick them up too. */
    suspend fun selectStreams(partId: String, audioId: String?, subtitleId: String?) {
        http.text(
            Request.Builder()
                .url(url("library/parts/$partId", "audioStreamID" to audioId, "subtitleStreamID" to (subtitleId ?: "0"), "allParts" to 1))
                .put(ByteArray(0).toRequestBody())
                .build(),
        )
    }

    suspend fun reportTimeline(item: PlexItem, state: String, positionMs: Long, durationMs: Long, session: String) {
        http.text(
            Request.Builder()
                .url(url(
                    ":/timeline",
                    "ratingKey" to item.ratingKey, "key" to "/library/metadata/${item.ratingKey}",
                    "identifier" to "com.plexapp.plugins.library",
                    "state" to state, "time" to positionMs, "duration" to durationMs,
                ))
                .header("X-Plex-Session-Identifier", session)
                .build(),
        )
    }

    suspend fun stopTranscode(session: String) {
        http.text(Request.Builder().url(url("video/:/transcode/universal/stop", "session" to session)).build())
    }

    /** Artwork resized by the server: full-size posters would swamp headset memory. */
    fun image(path: String?, width: Int, height: Int): String? {
        if (path.isNullOrEmpty()) return null
        if (path.startsWith("http")) return path
        return url(
            "photo/:/transcode",
            "url" to path, "width" to width, "height" to height, "minSize" to 1, "upscale" to 1,
        ).toString()
    }

    fun scrubThumbnail(part: Part, positionMs: Long): String? =
        if (part.indexes.isNullOrEmpty()) null else url("library/parts/${part.id}/indexes/sd/${positionMs / 10_000 * 10_000}").toString()

    companion object {
        const val PAGE = 60
        val VIDEO_TYPES = setOf("movie", "show", "season", "episode", "clip", "collection")
    }
}

/** Null on failure, but never swallows cancellation. */
suspend inline fun <T> orNull(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
