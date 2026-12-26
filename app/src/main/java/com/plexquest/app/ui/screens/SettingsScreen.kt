package com.plexquest.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plexquest.app.data.*
import com.plexquest.app.plex.*
import com.plexquest.app.ui.*
import kotlinx.coroutines.launch
import com.plexquest.app.BuildConfig

@Composable
fun SettingsScreen(session: Session.Ready) {
    val graph = LocalGraph.current
    val s by graph.prefs.settings.collectAsState()
    val set = graph.prefs::update
    LaunchedEffect(Unit) { graph.navigator.setMood(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = LocalWindow.current.inset, vertical = 28.dp).widthIn(max = 860.dp),
        Arrangement.spacedBy(28.dp),
    ) {
        Text("Settings", style = if (LocalWindow.current.narrow) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium)
        Group("While you do other things") {
            Toggle("Keep playing when the window is hidden", "Sound carries on when you minimise PlexQuest or open a full-screen app", s.playWhenHidden) { on -> set { it.copy(playWhenHidden = on) } }
            Toggle("Pause when you take the headset off", null, s.pauseOffHead) { on -> set { it.copy(pauseOffHead = on) } }
            Toggle("Play over other apps", "Turn this off to pause whenever another app plays sound", s.shareSound) { on -> set { it.copy(shareSound = on) } }
            Stepper("Volume in PlexQuest", "${(s.volume * 100).toInt()}%", s.volume, 0f..1f, .1f) { v -> set { it.copy(volume = v) } }
        }
        Group("Picture and sound") {
            Options("Quality at home", Quality.entries, s.quality, { it.label }) { q -> set { it.copy(quality = q) } }
            Options("Quality away from home", Quality.entries, s.remoteQuality, { it.label }) { q -> set { it.copy(remoteQuality = q) } }
            Toggle("Fill the window", "Crops the edges of the picture instead of showing black bars", s.fillWindow) { on -> set { it.copy(fillWindow = on) } }
            Toggle("Convert HDR to standard colour", "Turn this on if HDR films look washed out", s.convertHdr) { on -> set { it.copy(convertHdr = on) } }
        }
        Group("While you watch") {
            Toggle("Play the next episode automatically", null, s.autoPlayNext) { on -> set { it.copy(autoPlayNext = on) } }
            Options("Intros and credits", SkipMode.entries, s.skipIntros, { it.label }) { m -> set { it.copy(skipIntros = m) } }
            Stepper("Subtitle size", "${(s.subtitleScale * 100).toInt()}%", s.subtitleScale, .6f..2f, .1f) { v -> set { it.copy(subtitleScale = v) } }
        }
        Group("Account") {
            Fact("Watching as", session.userName ?: "Plex viewer")
            Fact("Server", session.api.server.name + when (session.api.server.kind) {
                ConnectionKind.LOCAL -> ", on your network"
                ConnectionKind.REMOTE -> ", over the internet"
                ConnectionKind.RELAY -> ", through Plex Relay (limited to 2 Mbps)"
            })
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                fun leave(action: () -> Unit) { graph.navigator.reset(); action() }
                SecondaryButton("Change viewer", { leave(graph.session::switchUser) })
                SecondaryButton("Change server", { leave(graph.session::switchServer) })
                SecondaryButton("Sign out", { leave(graph.session::signOut) })
            }
        }
        Text("PlexQuest ${BuildConfig.VERSION_NAME}. Not made by or connected with Plex.", color = Tone.Muted, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    SectionTitle(title)
    content()
}

@Composable
private fun Fact(name: String, value: String) = Row {
    Text(name, Modifier.width(180.dp), color = Tone.Muted, style = MaterialTheme.typography.bodyLarge)
    Text(value, style = MaterialTheme.typography.bodyLarge)
}
