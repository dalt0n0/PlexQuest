package com.plexquest.app

import com.plexquest.app.playback.PlayerState
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.ui.Hud
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HudTest {
    private val player = MutableStateFlow(PlayerState())
    private fun playing(key: String) = PlayerState(item = PlexItem(ratingKey = key), playing = true)

    @Test fun `controls fade while playing but stay while paused`() = runTest {
        val hud = Hud(player, backgroundScope)
        player.value = playing("1"); runCurrent()
        assertTrue(hud.visible.value)
        advanceTimeBy(Hud.LINGER_MS + 1); assertFalse(hud.visible.value)
        player.value = player.value.copy(playing = false); runCurrent()
        advanceTimeBy(Hud.LINGER_MS * 3); assertTrue(hud.visible.value)
    }

    @Test fun `an open tray keeps the controls up`() = runTest {
        val hud = Hud(player, backgroundScope)
        player.value = playing("1"); runCurrent()
        hud.hold(true)
        advanceTimeBy(Hud.LINGER_MS * 3); assertTrue(hud.visible.value)
        hud.hold(false)
        advanceTimeBy(Hud.LINGER_MS + 1); assertFalse(hud.visible.value)
    }

    @Test fun `the next episode stays docked, and stopping undocks`() = runTest {
        val hud = Hud(player, backgroundScope)
        player.value = playing("1"); runCurrent()
        hud.dock(true)
        player.value = playing("2"); runCurrent()
        assertTrue(hud.docked.value)
        player.value = PlayerState(); runCurrent()
        assertFalse(hud.docked.value)
    }
}
