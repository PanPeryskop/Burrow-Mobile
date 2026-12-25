package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostEdit
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.data.plain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val HostPalette = listOf(0x5B8CFF, 0x8B5CF6, 0xD946B5, 0xF0565B, 0xF08A3C, 0xE0B128, 0x5FB548, 0x1FA58A, 0x22A6D6, 0x7A86A8)

private val ColourNames = listOf("Blue", "Violet", "Pink", "Red", "Orange", "Yellow", "Green", "Teal", "Sky blue", "Grey")

@Composable
fun EditHostPage(place: EditHostPlace) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val keys by core.keys.collectAsStateWithLifecycle()
    val snippets by core.snippets.collectAsStateWithLifecycle()
    val old: HostItem? = remember { hosts.find { it.id == place.id } }
    val start: HostItem? = remember { old ?: place.quick.takeIf { it.isNotEmpty() }?.let(core.burrow::readQuick) }

    var address by rememberSaveable { mutableStateOf(start?.address.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((start?.port ?: 22u).toString()) }
    var user by rememberSaveable { mutableStateOf(start?.username ?: "root") }
    var label by rememberSaveable { mutableStateOf(start?.label.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var changePassword by rememberSaveable { mutableStateOf(old?.hasPassword != true) }
    var key by rememberSaveable { mutableStateOf(start?.keyId.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(start?.group.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(start?.tags.orEmpty().joinToString(", ")) }
    var color by rememberSaveable { mutableStateOf(start?.color?.toInt() ?: (0xFF000000.toInt() or HostPalette[hosts.size % HostPalette.size])) }
    var notes by rememberSaveable { mutableStateOf(start?.notes.orEmpty()) }
    var production by rememberSaveable { mutableStateOf(start?.production == true) }
    var jump by rememberSaveable { mutableStateOf(start?.jumpHost.orEmpty()) }
    var startup by rememberSaveable { mutableStateOf(start?.startupSnippet.orEmpty()) }
    var keepalive by rememberSaveable { mutableStateOf((start?.keepaliveSecs ?: 30u).toString()) }
    var mac by rememberSaveable { mutableStateOf(start?.mac.orEmpty()) }
    var further by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun save(connect: Boolean) {
        if (busy) return
        busy = true
        error = null
        val edit = HostEdit(
            id = old?.id.orEmpty(),
            label = label.trim(),
            address = address.trim(),
            port = port.toUShortOrNull() ?: 22u,
            username = user.trim(),
            password = if (changePassword) password else null,
            keyId = key,
            group = group.trim(),
            tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            color = color.toUInt(),
            notes = notes,
            startupSnippet = startup,
            favorite = old?.favorite == true,
            keepaliveSecs = keepalive.toUIntOrNull() ?: 30u,
            jumpHost = jump,
            production = production,
            mac = mac.trim(),
        )
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { core.burrow.saveHost(edit) } }
                .onSuccess {
                    nav.back()
                    if (connect) nav.terminal(it) else if (old == null) nav.go(HostPlace(it))
                }
                .onFailure { error = it.plain }
            busy = false
        }
    }

    Page(
        title = if (old == null) "New server" else "Edit ${old.name}",
        onBack = { nav.back() },
        spacing = 10.dp,
        bottom = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big("Save", Modifier.weight(1f), tonal = old == null, enabled = address.isNotBlank() && !busy) { save(false) }
                    if (old == null) Big("Save and connect", Modifier.weight(1.6f), enabled = address.isNotBlank() && !busy) { save(true) }
                }
            }
        },
    ) {
        error?.let { item { Trouble(it) } }
        item {
            Field("Address", address, { address = it.trim() }, placeholder = "192.0.2.10 or example.com", type = KeyboardType.Uri, action = ImeAction.Next)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("User", user, { user = it }, Modifier.weight(1f), action = ImeAction.Next)
                Field("Port", port, { port = it }, Modifier.weight(0.6f), digits = 5, action = ImeAction.Next)
            }
        }
        item { Field("Name", label, { label = it }, placeholder = "Shown instead of the address", words = true, action = ImeAction.Next) }
        heading("How to log in")
        item {
            if (changePassword) {
                Field("Password", password, { password = it }, secret = true, hint = "Leave it empty if you use a key, or if Burrow should ask every time")
            } else {
                Line("Password saved", 0, 1, trail = { TextButton({ changePassword = true }) { Text("Change") } })
            }
        }
        item {
            Line("Key", 0, 1, sub = keys.find { it.id == key }?.name ?: "None", lead = { Sign(R.drawable.ic_key) }, trail = { Sign(R.drawable.ic_caret_down) }) { pick = "key" }
        }
        heading("How it looks")
        item {
            val feel = rememberFeel()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HostPalette.forEachIndexed { i, c ->
                    val whole = c or 0xFF000000.toInt()
                    Box(
                        Modifier.size(48.dp).clickable(onClickLabel = "Choose this colour") {
                            if (color != whole) feel(Touch.Pick)
                            color = whole
                        }.semantics { contentDescription = ColourNames.getOrElse(i) { "Colour" } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Badge(if (whole == color) shapeOf(old?.id ?: "new") else androidx.compose.material3.MaterialShapes.Circle, if (whole == color) 46.dp else 32.dp, Color(whole), Color.White)
                    }
                }
            }
        }
        item { Field("Group", group, { group = it }, words = true, hint = core.burrow.groups().takeIf { it.isNotEmpty() }?.joinToString(", ", "You have: ")) }
        item { Field("Tags", tags, { tags = it }, placeholder = "web, staging") }
        item { Toggle("Production", production, 0, 1, sub = "Burrow asks before risky commands here") { production = it } }
        item { TextButton({ further = !further }) { Text(if (further) "Hide the rest" else "More settings") } }
        if (further) {
            item {
                Line("Connect through", 0, 2, sub = hosts.find { it.id == jump }?.name ?: "Directly", lead = { Sign(R.drawable.ic_tunnel) }, trail = { Sign(R.drawable.ic_caret_down) }) { pick = "jump" }
            }
            item {
                Line("Run after connecting", 1, 2, sub = snippets.find { it.id == startup }?.name ?: "Nothing", lead = { Sign(R.drawable.ic_code) }, trail = { Sign(R.drawable.ic_caret_down) }) { pick = "startup" }
            }
            item { Field("Keep alive every (seconds)", keepalive, { keepalive = it }, digits = 4, hint = "0 turns it off") }
            item {
                Field("Network card address (MAC)", mac, { mac = it }, placeholder = "00:00:5e:00:53:01", hint = "Lets Burrow wake the machine up", trail = if (old != null) {
                    { TextButton({ core.act { core.burrow.readMac(old.id).let { found -> mac = found } } }) { Text("Read") } }
                } else {
                    null
                })
            }
            item { Field("Notes", notes, { notes = it }, lines = 3, words = true) }
        }
    }

    when (pick) {
        "key" -> Picker("Key", listOf("" to "None") + keys.map { it.id to it.name }, key, { pick = null }) { key = it }
        "jump" -> Picker("Connect through", listOf("" to "Directly") + hosts.filter { it.id != old?.id }.map { it.id to it.name }, jump, { pick = null }) { jump = it }
        "startup" -> Picker("Run after connecting", listOf("" to "Nothing") + snippets.map { it.id to it.name }, startup, { pick = null }) { startup = it }
    }
}

@Composable
fun <T> Picker(title: String, options: List<Pair<T, String>>, chosen: T?, onClose: () -> Unit, onPick: (T) -> Unit) {
    Sheet(title, onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { i, (value, name) ->
                Line(
                    name,
                    i,
                    options.size,
                    container = if (value == chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    trail = if (value == chosen) ({ Sign(R.drawable.ic_check) }) else null,
                ) {
                    onPick(value)
                    onClose()
                }
            }
        }
    }
}

@Composable
fun HostPicker(title: String, chosen: Set<String>, onClose: () -> Unit, yes: String, onDone: (Set<String>) -> Unit) {
    val core = LocalCore.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(chosen) }
    Sheet(title, onClose) {
        TextButton({ now = if (now.size == hosts.size) emptySet() else hosts.map { it.id }.toSet() }) { Text(if (now.size == hosts.size) "Choose none" else "Choose all") }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            hosts.forEachIndexed { i, h ->
                val on = h.id in now
                Line(
                    h.name,
                    i,
                    hosts.size,
                    lead = { Token(h, 36.dp) },
                    container = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    trail = if (on) ({ Sign(R.drawable.ic_check, "Chosen") }) else null,
                ) { now = if (on) now - h.id else now + h.id }
            }
        }
        Big(yes, Modifier.fillMaxWidth(), enabled = now.isNotEmpty()) {
            onDone(now)
            onClose()
        }
    }
}

