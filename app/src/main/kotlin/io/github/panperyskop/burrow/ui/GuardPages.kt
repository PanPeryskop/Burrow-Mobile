package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.AccessState
import io.github.panperyskop.burrow.core.AccessStep
import io.github.panperyskop.burrow.core.CopyKind
import io.github.panperyskop.burrow.core.Database
import io.github.panperyskop.burrow.core.DbRows
import io.github.panperyskop.burrow.core.DbTable
import io.github.panperyskop.burrow.core.FindingItem
import io.github.panperyskop.burrow.core.RuleAction
import io.github.panperyskop.burrow.core.ServerUser
import io.github.panperyskop.burrow.core.sizeText
import io.github.panperyskop.burrow.ui.theme.Mono

@Composable
fun SecurityPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var output by remember { mutableStateOf<String?>(null) }
    val load = rememberLoad("security/$hostId") { core.burrow.security(hostId) }

    fun fix(f: FindingItem) {
        val remedy = f.remedy ?: return
        ask = Ask("${f.remedyLabel}?", f.remedySays, f.remedyLabel, bad = false) {
            doing.run(f.remedyLabel) {
                val text = core.burrow.fixSecurity(hostId, remedy)
                if (text.lines().size > 3) output = text else core.say(text.ifBlank { "Done" })
                load.reload()
            }
        }
    }

    Page("Security", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        loaded(load, "Checking ${host.name}") { c ->
            val bad = c.findings.filterNot { it.ok }.sortedByDescending { it.critical }
            val good = c.findings.filter { it.ok }
            item {
                Text(
                    if (bad.isEmpty()) "Nothing to fix" else if (bad.size == 1) "1 thing to fix" else "${bad.size} things to fix",
                    Modifier.padding(bottom = 12.dp),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            if (!c.sudo) item { Hint("This user cannot use sudo without a password, so Burrow sees less and cannot fix things by itself.") }
            items(bad.size) { i ->
                val f = bad[i]
                Finding(f, i, bad.size, onKeys = { nav.go(KeysPlace) }) { fix(f) }
            }
            if (good.isNotEmpty()) heading("Good already")
            items(good.size) { i -> Line(good[i].title, i, good.size, sub = good[i].detail, lead = { Sign(R.drawable.ic_check_circle, tint = MaterialTheme.colorScheme.tertiary) }) }
            if (c.ports.isNotEmpty()) heading("Ports it listens on")
            items(c.ports.size) { i ->
                val p = c.ports[i]
                Line("${p.number}${if (p.udp) " UDP" else ""}", i, c.ports.size, sub = p.program.ifBlank { "Unknown program" }, trail = { Text(if (p.open) "Open to the world" else "Only inside", style = MaterialTheme.typography.bodySmall, color = if (p.open) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) })
            }
        }
    }
    output?.let { Sheet("What happened", { output = null }) { Output(it, wrap = true) } }
    Confirm(ask) { ask = null }
}

@Composable
private fun Finding(f: FindingItem, index: Int, count: Int, onKeys: () -> Unit, onFix: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val on = if (f.critical) colors.onErrorContainer else colors.onSurface
    val keys = "Tools > Keys" in f.detail
    Surface(shape = ListItemDefaults.segmentedShapes(index, count).shape, color = if (f.critical) colors.errorContainer else colors.surfaceContainer, contentColor = on) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Sign(if (f.critical) R.drawable.ic_warning else R.drawable.ic_info, tint = if (f.critical) colors.error else colors.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(f.title, style = MaterialTheme.typography.titleMedium)
                Text(f.detail, style = MaterialTheme.typography.bodyMedium)
                if (f.remedy != null || keys) {
                    Button(
                        if (keys) onKeys else onFix,
                        Modifier.padding(top = 6.dp),
                        colors = if (f.critical) ButtonDefaults.buttonColors(colors.error, colors.onError) else ButtonDefaults.filledTonalButtonColors(),
                    ) { Text(if (keys) "Set up a key" else f.remedyLabel) }
                }
            }
        }
    }
}

@Composable
fun AccessPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var user by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    val load = rememberLoad<AccessState>("access/$hostId") { core.burrow.access(hostId) }

    fun change(label: String, step: AccessStep) = doing.run(label) {
        core.say(core.burrow.changeAccess(hostId, step).ifBlank { "Done" })
        load.reload()
    }

    Page("Access", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        loaded(load, "Reading users and the firewall") { a ->
            if (!a.sudo) item { Hint("This user cannot use sudo without a password, so you can look but not change.") }
            heading("Users") { if (a.sudo) TextButton({ adding = "user" }) { Text("Add") } }
            items(a.users.size) { i ->
                val u = a.users[i]
                Line(
                    u.name,
                    i,
                    a.users.size,
                    sub = listOfNotNull("you".takeIf { u.me }, "admin".takeIf { u.admin }, "blocked".takeIf { u.blocked }, when (u.keys.size) { 0 -> "no keys"; 1 -> "1 key"; else -> "${u.keys.size} keys" }).joinToString(", "),
                    lead = { Sign(if (u.blocked) R.drawable.ic_lock else R.drawable.ic_user) },
                    trail = { Sign(R.drawable.ic_caret_right) },
                ) { user = u.name }
            }
            heading("Firewall") { if (a.sudo && a.firewallOn) TextButton({ adding = "rule" }) { Text("Add") } }
            if (!a.firewallOn) item { Hint(if (a.firewall.isBlank()) "No firewall found. Security can turn one on for you." else "${a.firewall} is off. Security can turn it on for you.") }
            if (a.firewallOn && a.rules.isEmpty()) item { Hint("No rules.") }
            items(a.rules.size) { i ->
                val r = a.rules[i]
                Line(
                    r.text,
                    i,
                    a.rules.size,
                    sub = listOf(r.action, r.note).filter { it.isNotBlank() }.joinToString(", "),
                    trail = if (a.sudo) {
                        { Tap(R.drawable.ic_trash, "Remove the rule") { ask = Ask("Remove this rule?", "${r.text}\n\nSSH on port ${a.sshPort} has to stay open, or you will lose the server.", "Remove") { change("Removing the rule", AccessStep.DropRule(r.raw)) } } }
                    } else {
                        null
                    },
                )
            }
        }
    }
    val state = load.value
    state?.users?.find { it.name == user }?.let { u -> UserSheet(u, state.sudo, { user = null }, { ask = it }, ::change) }
    when (adding) {
        "user" -> NewUser({ adding = null }) { change("Adding the user", it) }
        "rule" -> NewRule({ adding = null }) { change("Adding the rule", it) }
    }
    Confirm(ask) { ask = null }
}

@Composable
private fun UserSheet(u: ServerUser, sudo: Boolean, onClose: () -> Unit, onAsk: (Ask) -> Unit, change: (String, AccessStep) -> Unit) {
    val core = LocalCore.current
    val keys by core.keys.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }
    Sheet(u.name, onClose) {
        if (sudo || u.me) TextButton({ pick = true }) { Text("Let a key in") }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            u.keys.forEachIndexed { i, k ->
                Line(
                    k.comment.ifBlank { k.kind },
                    i,
                    u.keys.size,
                    sub = (if (k.own) "The one you use now\n" else "") + k.fingerprint,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    lead = { Sign(R.drawable.ic_key) },
                    trail = if ((sudo || u.me) && !k.own) ({ Tap(R.drawable.ic_trash, "Remove the key") { onAsk(Ask("Remove this key?", "Whoever has it can no longer log in as ${u.name}.", "Remove") { change("Removing the key", AccessStep.DropKey(u.name, k.blob)) }) } }) else null,
                )
            }
        }
        if (u.keys.isEmpty()) Hint("No keys, so ${u.name} logs in only with a password.")
        if (sudo && !u.me && u.name != "root") {
            Toggle("Admin", u.admin, 0, 2, sub = "Can do everything with sudo") { change("Saving", AccessStep.Admin(u.name, it)) }
            Toggle("Blocked", u.blocked, 1, 2, sub = "Cannot log in") { change("Saving", AccessStep.Block(u.name, it)) }
            Big("Delete ${u.name}", Modifier.fillMaxWidth(), bad = true) {
                onClose()
                onAsk(Ask("Delete ${u.name}?", "Their files stay in the home folder.", "Delete") { change("Deleting", AccessStep.DropUser(u.name, false)) })
            }
        }
    }
    if (pick) {
        if (keys.isEmpty()) {
            pick = false
            core.say("Make a key first, in Tools, Keys")
        } else {
            Picker("Which key?", keys.map { it.publicKey to it.name }, null, { pick = false }) { change("Adding the key", AccessStep.AddKey(u.name, it)) }
        }
    }
}

@Composable
private fun NewUser(onClose: () -> Unit, onDone: (AccessStep) -> Unit) {
    val core = LocalCore.current
    val keys by core.keys.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    Sheet("New user", onClose) {
        Field("Name", name, { name = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' } })
        Field("Public key", key, { key = it }, mono = true, lines = 3, placeholder = "ssh-ed25519 ...", hint = "They log in with it, no password is set")
        keys.takeIf { it.isNotEmpty() }?.let { list ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { k -> androidx.compose.material3.FilterChip(key == k.publicKey, { key = k.publicKey }, { Text(k.name) }) }
            }
        }
        Toggle("Admin", admin, 0, 1, sub = "Can do everything with sudo") { admin = it }
        Big("Add the user", Modifier.fillMaxWidth(), enabled = name.isNotEmpty() && key.isNotBlank()) {
            onClose()
            onDone(AccessStep.AddUser(name, admin, key.trim()))
        }
    }
}

@Composable
private fun NewRule(onClose: () -> Unit, onDone: (AccessStep) -> Unit) {
    var action by remember { mutableStateOf(RuleAction.ALLOW) }
    var port by remember { mutableStateOf("") }
    var udp by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Sheet("New rule", onClose) {
        Choice(listOf(RuleAction.ALLOW to "Allow", RuleAction.BLOCK to "Block", RuleAction.LIMIT to "Limit"), action) { action = it }
        Choice(listOf(false to "TCP", true to "UDP"), udp) { udp = it }
        Field("Port", port, { port = it.trim() }, type = KeyboardType.Number, placeholder = "443")
        Field("Only from", from, { from = it.trim() }, placeholder = "Anywhere", hint = "An address like 192.0.2.10 or a network like 192.0.2.0/24")
        Field("Note", note, { note = it }, words = true)
        Big("Add the rule", Modifier.fillMaxWidth(), enabled = port.isNotEmpty()) {
            onClose()
            onDone(AccessStep.AddRule(action, port, udp, from, note.trim()))
        }
    }
}

@Composable
fun ScanPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val load = rememberLoad("scan/$hostId") { core.burrow.scan(hostId) }
    Page("What changed", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload) {
        loaded(load, "Looking around ${host.name}") { s ->
            val before = s.before
            item {
                Text(
                    if (before == null) "First look saved" else if (s.changes.isEmpty()) "Nothing changed" else if (s.changes.size == 1) "1 change" else "${s.changes.size} changes",
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            item { Hint(if (before == null) "Next time Burrow will show what is different." else "Since $before") }
            s.changes.groupBy { it.area }.forEach { (area, list) ->
                heading(area)
                items(list.size) { i ->
                    val c = list[i]
                    Line(c.text, i, list.size, lead = { Text(c.sign, style = MaterialTheme.typography.titleLarge, color = if (c.sign == "-") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary) })
                }
            }
            heading("Now")
            val facts = listOf("System" to s.os, "Kernel" to s.kernel, "Running for" to s.uptime, "Packages" to "${s.packages}", "Services" to s.services.joinToString(", "), "Ports" to s.ports.joinToString(", ")).filter { it.second.isNotBlank() }
            items(facts.size) { i -> Line(facts[i].second, i, facts.size, sub = facts[i].first) }
        }
    }
}

private fun kindName(kind: CopyKind) = when (kind) {
    CopyKind.POSTGRES -> "Postgres"
    CopyKind.MYSQL -> "MySQL"
    CopyKind.FOLDER -> "Folder"
}

@Composable
fun DatabasesPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val load = rememberLoad("databases/$hostId") { core.burrow.databases(hostId) }
    Page("Databases", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload) {
        loaded(load, "Looking for databases") { list ->
            if (list.isEmpty()) item { Empty(R.drawable.ic_database, "No databases found", "Burrow looks for Postgres and MySQL, on the server and in its containers.") }
            items(list.size) { i ->
                val d = list[i]
                Line(d.name, i, list.size, sub = kindName(d.kind) + if (d.container.isNotEmpty()) " in ${d.container}" else "", lead = { Sign(R.drawable.ic_database) }, trail = { Sign(R.drawable.ic_caret_right) }) {
                    nav.go(TablesPlace(hostId, d.kind.name, d.container, d.name))
                }
            }
        }
    }
}

@Composable
fun TablesPage(p: TablesPlace) = WithHost(p.host) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    val db = Database(CopyKind.valueOf(p.kind), p.container, p.name)
    var sql by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<DbRows?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    val load = rememberLoad("tables/$p") { core.burrow.tables(p.host, db) }
    Page(p.name, { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        item {
            Field("Ask with SQL", sql, { sql = it }, mono = true, lines = 2, hint = "Burrow only reads, it never changes your data", trail = {
                Tap(R.drawable.ic_play, "Run", enabled = sql.isNotBlank() && !doing.busy) { doing.run("Asking the database") { answer = core.burrow.query(p.host, db, sql) } }
            })
        }
        answer?.let { rows ->
            item { Row(Modifier.fillMaxWidth()) { Text(if (rows.rows.size == 1) "1 row" else "${rows.rows.size} rows", Modifier.weight(1f).padding(top = 14.dp)); TextButton({ answer = null }) { Text("Close") } } }
            item { Sheetlike(rows) }
        }
        loaded(load, "Reading the tables") { all ->
            heading(if (all.size == 1) "1 table" else "${all.size} tables")
            if (all.size > 15) item { Field("Find a table", search, { search = it }, Modifier.padding(bottom = 8.dp)) }
            val list = all.filter { search.trim().lowercase() in it.label.lowercase() }
            items(list.size) { i ->
                val t = list[i]
                Line(t.label, i, list.size, sub = if (t.view) "View" else sizeText(t.bytes), lead = { Sign(R.drawable.ic_table) }, trail = { Sign(R.drawable.ic_caret_right) }) {
                    nav.go(RowsPlace(p.host, p.kind, p.container, p.name, t.schema, t.name, t.label))
                }
            }
        }
    }
}

@Composable
fun RowsPage(p: RowsPlace) = WithHost(p.host) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val db = Database(CopyKind.valueOf(p.kind), p.container, p.name)
    val table = DbTable(p.schema, p.table, p.label, false, 0u)
    var sort by rememberSaveable { mutableStateOf<String?>(null) }
    var down by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(0) }
    val load = rememberLoad("rows/$p$sort$down$page") { core.burrow.tableRows(p.host, db, table, sort, down, page.toUInt()) }
    Page(p.label, { nav.back() }, subtitle = "${p.name} on ${host.name}", refreshing = load.busy && load.value != null, onRefresh = load::reload) {
        loaded(load, "Reading rows") { rows ->
            if (rows.rows.isEmpty()) item { Hint(if (page == 0) "This table is empty." else "No more rows.") }
            item {
                Sheetlike(rows, sort, down) {
                    if (sort == it) down = !down else {
                        sort = it
                        down = false
                    }
                    page = 0
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ page-- }, enabled = page > 0) { Text("Earlier") }
                    Text("Page ${page + 1}", Modifier.padding(top = 14.dp))
                    TextButton({ page++ }, enabled = rows.cut || rows.rows.size >= 100) { Text("Next") }
                }
            }
        }
    }
}

@Composable
private fun Sheetlike(rows: DbRows, sort: String? = null, down: Boolean = false, onSort: ((String) -> Unit)? = null) {
    var open by remember { mutableStateOf<List<String?>?>(null) }
    val widths = remember(rows) {
        rows.head.indices.map { c -> (maxOf(rows.head[c].length, rows.rows.take(40).maxOfOrNull { it.getOrNull(c)?.length ?: 4 } ?: 4).coerceIn(4, 26) * 8 + 24).dp }
    }
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainer, MaterialTheme.shapes.medium).horizontalScroll(rememberScrollState()).padding(6.dp)) {
        Row {
            rows.head.forEachIndexed { c, name ->
                TextButton({ onSort?.invoke(name) }, Modifier.width(widths[c]), enabled = onSort != null, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                    Text(name + if (sort == name) (if (down) " ↓" else " ↑") else "", Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                }
            }
        }
        rows.rows.forEachIndexed { r, row ->
            Row(Modifier.background(if (r % 2 == 0) colors.surfaceContainerHigh else Color.Transparent, MaterialTheme.shapes.small).clickable { open = row }) {
                row.forEachIndexed { c, value ->
                    Text(value ?: "null", Modifier.width(widths[c]).padding(horizontal = 8.dp, vertical = 9.dp), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (value == null) colors.outline else colors.onSurface)
                }
            }
        }
    }
    open?.let { row ->
        val nav = LocalNav.current
        Sheet("Row", { open = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEachIndexed { c, value -> Line(value ?: "null", c, row.size, sub = rows.head.getOrNull(c), mono = true, container = colors.surfaceContainerHigh) { nav.copy(value.orEmpty()) } }
            }
            Hint("Tap a value to copy it.")
        }
    }
}


