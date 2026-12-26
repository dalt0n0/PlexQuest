package com.plexquest.app.ui

import com.plexquest.app.playback.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Decides when the player controls are on show: whenever they are needed and never for longer. */
class Hud(private val player: StateFlow<PlayerState>, private val scope: CoroutineScope) {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private val _docked = MutableStateFlow(false)
    /** Shrunk to a strip along the bottom, leaving the rest of the window free for browsing. */
    val docked: StateFlow<Boolean> = _docked.asStateFlow()
    fun dock(on: Boolean) { _docked.value = on; if (!on) show() }

    /** An open tray keeps the controls up while the viewer reads it. */
    private var held = false
    private var timer: Job? = null

    init {
        scope.launch {
            player.map { Triple(it.item?.ratingKey, it.playing, it.error != null) }.distinctUntilChanged().collect { (item) ->
                if (item == null) { _docked.value = false; hide() } else show()
            }
        }
    }

    fun show() {
        _visible.value = true
        timer?.cancel()
        timer = scope.launch {
            delay(LINGER_MS)
            val s = player.value
            if (s.playing && s.error == null && !held) _visible.value = false
        }
    }

    fun hide() { held = false; timer?.cancel(); _visible.value = false }
    fun toggle() = if (_visible.value) hide() else show()
    fun hold(on: Boolean) { held = on; if (_visible.value) show() }

    private val _note = MutableStateFlow<String?>(null)
    /** A few words confirming something that has no other visible result. */
    val note: StateFlow<String?> = _note.asStateFlow()
    private var noteTimer: Job? = null
    fun say(text: String) {
        _note.value = text
        noteTimer?.cancel()
        noteTimer = scope.launch { delay(3_000); _note.value = null }
    }

    companion object { const val LINGER_MS = 5_000L }
}
