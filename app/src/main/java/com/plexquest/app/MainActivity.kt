package com.plexquest.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.plexquest.app.data.Session
import com.plexquest.app.playback.Frame
import com.plexquest.app.playback.PlayerController
import com.plexquest.app.ui.DockedPlayer
import com.plexquest.app.ui.LocalApi
import com.plexquest.app.ui.LocalGraph
import com.plexquest.app.ui.PlayerControls
import com.plexquest.app.ui.PlexQuestTheme
import com.plexquest.app.ui.Prompt
import com.plexquest.app.ui.Shape
import com.plexquest.app.ui.Subtitles
import com.plexquest.app.ui.Tone
import com.plexquest.app.ui.screens.BrowseApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One resizable window. Losing focus to the app beside it changes nothing here: only being hidden
 * altogether can pause the film, and only if the viewer prefers that.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.player.state.map { it.playing }.distinctUntilChanged().collect { playing ->
                    if (playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        setContent { PlexQuestTheme { CompositionLocalProvider(LocalGraph provides graph) { WindowRoot { VideoSurface(graph.player) } } } }
    }

    /** For anyone with a keyboard paired; only reached when no text field wanted the key. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val player = graph.player
        if (!player.state.value.active) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> player.toggle()
            KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_MEDIA_REWIND -> player.seekBy(-PlayerController.SEEK_BACK_MS)
            KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> player.seekBy(PlayerController.SEEK_FORWARD_MS)
            else -> return super.onKeyDown(keyCode, event)
        }
        graph.hud.show()
        return true
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !graph.prefs.settings.value.playWhenHidden) graph.player.pause()
    }
}

private val DockHeight = 84.dp

@Composable
fun WindowRoot(picture: @Composable () -> Unit) {
    val graph = LocalGraph.current
    val state by graph.player.state.collectAsState()
    val session by graph.session.state.collectAsState()
    val stack by graph.navigator.stack.collectAsState()
    val docked by graph.hud.docked.collectAsState()
    val controls by graph.hud.visible.collectAsState()
    val settings by graph.prefs.settings.collectAsState()
    val note by graph.hud.note.collectAsState()
    val api = (session as? Session.Ready)?.api
    val watching = state.active && api != null
    val full = watching && !docked

    BackHandler(full || stack.size > 1) { if (full) graph.hud.dock(true) else graph.navigator.back() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().padding(bottom = if (watching && docked) DockHeight else 0.dp)) { BrowseApp() }
        if (watching) CompositionLocalProvider(LocalApi provides api!!) {
            val dockedWidth = DockHeight * 16 / 9
            if (docked) DockedPlayer(state, dockedWidth, Modifier.align(Alignment.BottomCenter).height(DockHeight))
            // One picture that changes size, so shrinking it never interrupts the video.
            Box(
                (if (docked) Modifier.align(Alignment.BottomStart).size(dockedWidth, DockHeight) else Modifier.fillMaxSize())
                    .background(Color.Black)
                    .pointerInput(docked) {
                        awaitPointerEventScope { while (true) { if (awaitPointerEvent().type == PointerEventType.Move && !docked) graph.hud.show() } }
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { if (docked) graph.hud.dock(false) else graph.player.toggle() },
                Alignment.Center,
            ) {
                BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
                    val f = Frame.of(maxWidth.value, maxHeight.value, state.aspect, state.stereo, settings.fillWindow && !docked)
                    Box(Modifier.size(f.width.dp, f.height.dp).clipToBounds()) {
                        Box(Modifier.layout { measurable, limits ->
                            val p = measurable.measure(Constraints.fixed(f.surfaceWidth.dp.roundToPx(), f.surfaceHeight.dp.roundToPx()))
                            layout(limits.maxWidth, limits.maxHeight) { p.place(f.x.dp.roundToPx(), f.y.dp.roundToPx()) }
                        }) { picture() }
                        if (!docked) Subtitles(Modifier.fillMaxSize())
                    }
                }
            }
            if (full && !controls) Box(Modifier.fillMaxSize().padding(16.dp), Alignment.BottomEnd) { Prompt(state) }
            AnimatedVisibility(full && controls, enter = fadeIn(), exit = fadeOut()) { PlayerControls(Modifier.fillMaxSize()) }
        }
        note?.let {
            Text(
                it, Modifier.align(Alignment.TopCenter).padding(24.dp).clip(Shape.Pill).background(Tone.Cream).padding(horizontal = 22.dp, vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = Tone.Velvet, style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun VideoSurface(player: PlayerController) = AndroidView({ context ->
    SurfaceView(context).apply {
        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = player.attachSurface(holder.surface)
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) = player.detachSurface(holder.surface)
        })
    }
}, Modifier.fillMaxSize())
