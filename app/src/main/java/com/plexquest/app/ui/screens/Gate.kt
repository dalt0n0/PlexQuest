package com.plexquest.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.plexquest.app.data.Session
import com.plexquest.app.data.SessionStore
import com.plexquest.app.plex.HomeUser
import com.plexquest.app.plex.Resource
import com.plexquest.app.ui.LocalWindow
import com.plexquest.app.ui.TextEntry
import com.plexquest.app.ui.LocalGraph
import com.plexquest.app.ui.MenuRow
import com.plexquest.app.ui.Pressable
import com.plexquest.app.ui.PrimaryButton
import com.plexquest.app.ui.RoundButton
import com.plexquest.app.ui.SecondaryButton
import com.plexquest.app.ui.Shape
import com.plexquest.app.ui.Tone

/** Everything between putting the headset on and seeing a library. */
@Composable
fun Gate(session: Session) {
    val store = LocalGraph.current.session
    Box(Modifier.fillMaxSize().padding(LocalWindow.current.inset), Alignment.Center) {
        when (session) {
            is Session.Starting, is Session.Ready -> CircularProgressIndicator(Modifier.size(56.dp), Tone.Amber, 4.dp)
            is Session.SignedOut -> Welcome(session.error, store::beginLink)
            is Session.Linking -> LinkCode(session.code, store::cancelLink)
            is Session.ChooseUser -> Users(session, store::chooseUser)
            is Session.ChooseServer -> Servers(session, store)
        }
    }
}

@Composable
private fun Welcome(error: String?, onBegin: () -> Unit) = Column(
    Modifier.widthIn(max = 640.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally,
) {
    Text("Your Plex library, beside everything else", style = (if (LocalWindow.current.medium) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displayLarge), textAlign = TextAlign.Center)
    Text("Link your Plex account to begin. You'll type a short code on your phone or computer.", color = Tone.Muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    if (error != null) Text(error, color = Tone.Alert, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    PrimaryButton("Link Plex account", onBegin, Modifier.padding(top = 12.dp))
}

@Composable
private fun LinkCode(code: String?, onCancel: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Text("On your phone or computer, go to", color = Tone.Muted, style = MaterialTheme.typography.bodyLarge)
        Text("plex.tv/link", style = MaterialTheme.typography.displayMedium)
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = code?.let { "Code ${it.toList().joinToString(" ")}" } ?: "Getting a code" },
            Arrangement.spacedBy(14.dp),
        ) {
            repeat(4) { i ->
                val small = LocalWindow.current.narrow || LocalWindow.current.short
                Box(Modifier.size(if (small) 64.dp else 104.dp, if (small) 72.dp else 128.dp).clip(Shape.Card).background(Tone.Veil), Alignment.Center) {
                    Text(code?.getOrNull(i)?.uppercase() ?: "", color = Tone.Amber, style = MaterialTheme.typography.displayLarge.copy(fontSize = if (small) 44.sp else 76.sp, lineHeight = 80.sp))
                }
            }
        }
        Text("Enter this code there. This screen moves on by itself.", color = Tone.Muted, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Open the headset browser", {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://plex.tv/link")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
            SecondaryButton("Cancel", onCancel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Users(s: Session.ChooseUser, onChoose: (HomeUser, String?) -> Unit) {
    var locked by remember { mutableStateOf<HomeUser?>(null) }
    val user = locked
    if (user != null) return PinPad(user, s.busy != null, s.error, { locked = null }) { onChoose(user, it) }
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(36.dp)) {
        Text("Who's watching?", style = MaterialTheme.typography.displayMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            s.users.forEach { u ->
                Pressable({ if (u.isProtected) locked = u else onChoose(u, null) }, label = u.title, enabled = s.busy == null, grow = 1.05f) { hot ->
                    Column(Modifier.width(140.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(124.dp).clip(Shape.Pill).background(Tone.Veil).border(3.dp, if (hot) Tone.Cream else Color.Transparent, Shape.Pill),
                            Alignment.Center,
                        ) {
                            Text(u.title.take(1).uppercase(), style = MaterialTheme.typography.displayMedium)
                            AsyncImage(u.thumb, null, Modifier.fillMaxSize().padding(4.dp).clip(Shape.Pill), contentScale = ContentScale.Crop)
                            if (s.busy == u.uuid) CircularProgressIndicator(Modifier.size(124.dp), Tone.Amber, 4.dp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (u.isProtected) Icon(Icons.Rounded.Lock, "PIN needed", Modifier.size(18.dp), Tone.Muted)
                            Text(u.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (s.error != null) Text(s.error, color = Tone.Alert, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PinPad(user: HomeUser, busy: Boolean, error: String?, onBack: () -> Unit, onPin: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    LaunchedEffect(error, busy) { if (error != null && !busy) pin = "" }
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("PIN for ${user.title}", style = MaterialTheme.typography.displayMedium)
        Row(Modifier.semantics(true) { contentDescription = "${pin.length} of 4 digits entered" }, Arrangement.spacedBy(16.dp)) {
            repeat(4) { Box(Modifier.size(20.dp).clip(Shape.Pill).background(if (it < pin.length) Tone.Amber else Tone.VeilHover)) }
        }
        Text(error.orEmpty(), color = Tone.Alert, style = MaterialTheme.typography.bodyLarge)
        listOf("123", "456", "789", "< 0").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.padEnd(3).forEach { c ->
                    when {
                        c.isDigit() -> Pressable({ if (pin.length < 4) { pin += c; if (pin.length == 4) onPin(pin) } }, enabled = !busy) { hot ->
                            Box(Modifier.size(88.dp, 68.dp).clip(Shape.Pill).background(if (hot) Tone.VeilHover else Tone.Veil), Alignment.Center) {
                                Text("$c", style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                        else -> Box(Modifier.size(88.dp, 68.dp))
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SecondaryButton("Someone else", onBack, icon = Icons.AutoMirrored.Rounded.ArrowBack)
            RoundButton(Icons.AutoMirrored.Rounded.Backspace, "Delete digit", { pin = pin.dropLast(1) })
        }
    }
}

@Composable
private fun Servers(s: Session.ChooseServer, store: SessionStore) {
    var typing by remember { mutableStateOf(false) }
    if (typing) return ServerAddress(s, { typing = false }, store::addServer)
    Column(Modifier.widthIn(max = 620.dp), Arrangement.spacedBy(20.dp)) {
        Text("Choose a server", style = MaterialTheme.typography.displayMedium)
        if (s.error != null) Text(s.error, color = Tone.Alert, style = MaterialTheme.typography.bodyLarge)
        val servers = s.servers
        when {
            servers == null -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(48.dp), Tone.Amber, 4.dp) }
            servers.isEmpty() -> Text("No servers are linked to this account. Start Plex Media Server, or enter its address.", color = Tone.Muted, style = MaterialTheme.typography.bodyLarge)
            else -> LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(servers, key = Resource::clientIdentifier) { r ->
                    MenuRow(r.name, { if (s.busy == null) store.chooseServer(r) }, note = listOfNotNull(if (r.owned) "Yours" else "Shared with you", "offline".takeIf { !r.presence }).joinToString(", ")) {
                        if (s.busy == r.clientIdentifier) CircularProgressIndicator(Modifier.size(28.dp), Tone.Amber, 3.dp)
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Enter an address", { typing = true })
            SecondaryButton("Look again", store::switchServer)
            SecondaryButton("Sign out", store::signOut)
        }
    }
}

@Composable
private fun ServerAddress(s: Session.ChooseServer, onBack: () -> Unit, onConnect: (String) -> Unit) {
    var address by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 700.dp), Arrangement.spacedBy(18.dp)) {
        Text("Server address", style = MaterialTheme.typography.displayMedium)
        Text("For example 192.168.1.20 or 192.168.1.20:32400", color = Tone.Muted, style = MaterialTheme.typography.bodyLarge)
        TextEntry(address, { address = it }, "Server address", address = true) { if (address.isNotBlank()) onConnect(address) }
        if (s.error != null) Text(s.error, color = Tone.Alert, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Connect", { onConnect(address) }, enabled = address.isNotBlank(), busy = s.busy != null)
            SecondaryButton("Back", onBack)
        }
    }
}
