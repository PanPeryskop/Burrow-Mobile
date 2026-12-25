package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.Link
import io.github.panperyskop.burrow.core.TunnelItem
import io.github.panperyskop.burrow.core.TunnelKind
import io.github.panperyskop.burrow.data.Session
import io.github.panperyskop.burrow.terminal.paletteOf
import io.github.panperyskop.burrow.ui.theme.Mono

@Composable
fun low(): Boolean = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

@Composable
fun TabTitle(text: String) {
    Text(text, Modifier.statusBarsPadding().padding(start = 4.dp, top = if (low()) 4.dp else 28.dp, bottom = if (low()) 6.dp else 12.dp).semantics { heading() }, style = MaterialTheme.typography.displayMedium)
}

@Composable
fun OpenTab(inside: PaddingValues) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val sessions by core.sessions.all.collectAsStateWithLifecycle()
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val tunnels by core.tunnels.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<TunnelItem?>(null) }
    val running = tunnels.count { it.running }
    val title = when {
        sessions.isEmpty() && running == 0 -> "Nothing is open"
        running == 0 -> if (sessions.size == 1) "1 terminal open" else "${sessions.size} terminals open"
        sessions.isEmpty() -> if (running == 1) "1 tunnel open" else "$running tunnels open"
        else -> "${sessions.size + running} connections open"
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = inside.calculateBottomPadding() + 20.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item { TabTitle(title) }
        items(sessions, key = { "s-${it.id}" }) { s ->
            hosts.find { it.id == s.hostId }?.let { SessionCard(s, it) }
        }
        if (sessions.isEmpty()) {
            item { Hint("Terminals you open wait here, also when you leave Burrow for another app.") }
        }
        heading("Tunnels") { TextButton({ edit = newTunnel(hosts.firstOrNull()?.id.orEmpty()) }) { Text("Add") } }
        tunnelLines(tunnels) { edit = it }
        if (tunnels.isNotEmpty()) item { TextButton({ nav.go(TunnelsPlace) }) { Text("How tunnels work") } }
    }
    edit?.let { TunnelSheet(it) { edit = null } }
}

@Composable
private fun SessionCard(session: Session, host: HostItem) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val choices by core.prefs.choices.collectAsStateWithLifecycle()
    val palette = paletteOf(choices.palette)
    val screen by session.screen.collectAsStateWithLifecycle()
    val link by session.link.collectAsStateWithLifecycle()
    val lines = screen?.let { s ->
        val last = (0 until s.rows).lastOrNull { s.rowText(it).isNotBlank() } ?: 0
        (maxOf(0, last - 5)..last).joinToString("\n") { s.rowText(it).trimEnd() }
    }.orEmpty()
    Surface(onClick = { nav.go(TerminalPlace(session.id)) }, modifier = Modifier.padding(bottom = 10.dp), shape = MaterialTheme.shapes.extraLarge, color = Color(palette.back), contentColor = Color(palette.fore)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Token(host, 40.dp, mood = if (link is Link.Closed) Mood.Trouble else Mood.Live)
                Column(Modifier.weight(1f)) {
                    Text(host.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when (val l = link) {
                            Link.Connecting -> "Connecting"
                            Link.Connected -> session.keepText()
                            is Link.Closed -> l.why.ifEmpty { "Disconnected" }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Tap(R.drawable.ic_x, "Disconnect ${host.name}") { core.sessions.close(session) }
            }
            Box(Modifier.fillMaxWidth().height(104.dp).padding(horizontal = 18.dp, vertical = 10.dp), contentAlignment = Alignment.BottomStart) {
                Text(lines, softWrap = false, overflow = TextOverflow.Clip, style = TextStyle(fontFamily = Mono, fontSize = 10.sp, lineHeight = 13.5.sp, color = Color(palette.fore).copy(alpha = 0.8f)))
            }
        }
    }
}

private fun Session.keepText() = if (keep != null) "Keeps running on the server" else "Connected"

fun newTunnel(host: String) = TunnelItem("", "", host, "", TunnelKind.LOCAL, "127.0.0.1", 8080u, "127.0.0.1", 80u, false, false, false, "", 0u, "", "")

fun describe(t: TunnelItem): String = when (t.kind) {
    TunnelKind.LOCAL -> "Port ${t.bindPort} on this phone goes to ${t.destHost}:${t.destPort} at ${t.hostName}"
    TunnelKind.REMOTE -> "Port ${t.bindPort} on ${t.hostName} goes to ${t.destHost}:${t.destPort} from this phone"
    TunnelKind.SOCKS -> "SOCKS proxy on port ${t.bindPort}, out through ${t.hostName}"
}

fun LazyListScope.tunnelLines(tunnels: List<TunnelItem>, onEdit: (TunnelItem) -> Unit) {
    if (tunnels.isEmpty()) item { Hint("A tunnel shows something from behind the server, like a database panel, as if it ran on this phone.") }
    items(tunnels.size, key = { "t-${tunnels[it].id}" }) { i -> TunnelLine(tunnels[i], i, tunnels.size, onEdit) }
}

@Composable
private fun TunnelLine(t: TunnelItem, index: Int, count: Int, onEdit: (TunnelItem) -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val colors = MaterialTheme.colorScheme
    val web = t.running && t.openUrl.isNotEmpty()
    Line(
        t.name.ifEmpty { "Port ${t.bindPort}" },
        index,
        count,
        sub = if (t.running) t.address.ifEmpty { t.status } else t.status.ifEmpty { describe(t) },
        container = if (t.running) colors.primaryContainer else Color.Unspecified,
        lead = { Sign(if (web) R.drawable.ic_globe else R.drawable.ic_tunnel, tint = if (t.running) colors.primary else colors.onSurfaceVariant) },
        trail = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.running && t.address.isNotEmpty()) Tap(R.drawable.ic_copy, "Copy the address") { nav.copy(t.openUrl.ifEmpty { t.address }) }
                Switch(t.running, { on -> core.act { if (on) core.burrow.startTunnel(t.id) else core.burrow.stopTunnel(t.id) } })
            }
        },
        onLong = { onEdit(t) },
    ) { if (web) nav.web(t.openUrl) else onEdit(t) }
}

@Composable
fun TunnelSheet(start: TunnelItem, onClose: () -> Unit) {
    val core = LocalCore.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    var t by remember { mutableStateOf(start) }
    var bind by remember { mutableStateOf(start.bindPort.toString()) }
    var dest by remember { mutableStateOf(start.destPort.toString()) }
    var pick by remember { mutableStateOf(false) }
    val new = start.id.isEmpty()
    Sheet(if (new) "New tunnel" else "Tunnel", onClose) {
        Choice(listOf(TunnelKind.LOCAL to "To this phone", TunnelKind.REMOTE to "From this phone", TunnelKind.SOCKS to "SOCKS"), t.kind) { t = t.copy(kind = it) }
        Line("Server", 0, 1, sub = hosts.find { it.id == t.hostId }?.name ?: "Choose", container = MaterialTheme.colorScheme.surfaceContainerHigh, lead = { Sign(R.drawable.ic_server) }, trail = { Sign(R.drawable.ic_caret_down) }) { pick = true }
        Field("Name", t.name, { t = t.copy(name = it) }, words = true, placeholder = "Admin panel")
        if (t.kind != TunnelKind.SOCKS) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(if (t.kind == TunnelKind.LOCAL) "Address behind the server" else "Address seen from the phone", t.destHost, { t = t.copy(destHost = it.trim()) }, Modifier.weight(1.6f), type = KeyboardType.Uri)
                Field("Port", dest, { dest = it }, Modifier.weight(1f), digits = 5)
            }
        }
        Field(if (t.kind == TunnelKind.REMOTE) "Port on the server" else "Port on this phone", bind, { bind = it }, digits = 5, hint = "Above 1024".takeIf { t.kind != TunnelKind.REMOTE })
        val shared = t.bindAddress != "127.0.0.1"
        Toggle("Open to other devices", shared, 0, 2, sub = "Everyone in this Wi-Fi network can use it") { t = t.copy(bindAddress = if (it) "0.0.0.0" else "127.0.0.1") }
        Toggle("Start with Burrow", t.autoStart, 1, 2) { t = t.copy(autoStart = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!new) {
                Big("Delete", Modifier.weight(1f), bad = true) {
                    core.act("Deleted") { core.burrow.deleteTunnel(t.id) }
                    onClose()
                }
            }
            Big(if (new) "Save and start" else "Save", Modifier.weight(1.5f), enabled = t.hostId.isNotEmpty() && bind.isNotEmpty()) {
                val item = t.copy(bindPort = bind.toUShortOrNull() ?: 0u, destPort = dest.toUShortOrNull() ?: 0u, name = t.name.trim())
                core.act {
                    val id = core.burrow.saveTunnel(item)
                    if (new) core.burrow.startTunnel(id)
                }
                onClose()
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    if (pick) Picker("Server", hosts.map { it.id to it.name }, t.hostId, { pick = false }) { t = t.copy(hostId = it) }
}

@Composable
fun TunnelsPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val tunnels by core.tunnels.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<TunnelItem?>(null) }
    Page("Tunnels", { nav.back() }, floating = { AddButton("New tunnel") { edit = newTunnel(hosts.firstOrNull()?.id.orEmpty()) } }) {
        tunnelLines(tunnels) { edit = it }
        heading("Which one do I need?")
        item {
            Card {
                Text("To this phone", style = MaterialTheme.typography.titleMedium)
                Text("Something works only on the server, like a panel on port 3000. The tunnel shows it in the browser of this phone.")
                Text("From this phone", style = MaterialTheme.typography.titleMedium)
                Text("Something works on this phone or in your network, and the server should reach it.")
                Text("SOCKS", style = MaterialTheme.typography.titleMedium)
                Text("Apps that support a proxy go out to the internet through the server.")
            }
        }
        item { Hint("Tap a running tunnel to open it in the browser. Hold it to edit.") }
    }
    edit?.let { TunnelSheet(it) { edit = null } }
}
