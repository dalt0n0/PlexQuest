package com.plexquest.app.data

import com.plexquest.app.plex.PlexException
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.PlexTv
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The viewer's plex.tv watchlist. Titles are matched to a server by guid, the one id both sides share. */
class Watchlist(private val tv: PlexTv, private val token: () -> String?) {
    private val _items = MutableStateFlow<List<PlexItem>?>(null)
    /** Null until it has been fetched for the current viewer. */
    val items: StateFlow<List<PlexItem>?> = _items.asStateFlow()
    private var owner: String? = null

    suspend fun refresh(): List<PlexItem> {
        val t = token() ?: throw PlexException("Sign in to see your watchlist")
        if (owner != t) { _items.value = null; owner = t }
        return tv.watchlist(t).also { if (owner == t) _items.value = it }
    }

    /** Fetches once per viewer, for screens that only need to know whether one title is on the list. */
    suspend fun ensure() { if (_items.value == null || owner != token()) refresh() }

    suspend fun set(item: PlexItem, on: Boolean) {
        tv.setWatchlisted(token() ?: return, item, on)
        refresh()
    }
}
