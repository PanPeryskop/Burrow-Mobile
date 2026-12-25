package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.DiskHint
import io.github.panperyskop.burrow.core.DiskItem
import io.github.panperyskop.burrow.core.DockerData
import io.github.panperyskop.burrow.core.DockerItem
import io.github.panperyskop.burrow.core.DockerStep
import io.github.panperyskop.burrow.core.Held
import io.github.panperyskop.burrow.core.Link
import io.github.panperyskop.burrow.core.LogTail
import io.github.panperyskop.burrow.core.Planned
import io.github.panperyskop.burrow.core.Plans
import io.github.panperyskop.burrow.core.ServiceAction
import io.github.panperyskop.burrow.core.ServiceItem
import io.github.panperyskop.burrow.core.ServiceKind
import io.github.panperyskop.burrow.core.Watcher
import io.github.panperyskop.burrow.core.sizeText
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.ui.theme.Mono
import io.github.panperyskop.burrow.work.Notices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
fun ServicesPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var kind by rememberSaveable { mutableStateOf<ServiceKind?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<ServiceItem?>(null) }
    var touched by rememberSaveable { mutableStateOf("") }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val load = rememberLoad("services/$hostId") { core.burrow.services(hostId, ServiceKind.entries) }

    fun act(s: ServiceItem, action: ServiceAction) {
        val (doingWord, done) = when (action) {
            ServiceAction.START -> "Starting" to "started"
            ServiceAction.STOP -> "Stopping" to "stopped"
            ServiceAction.RESTART -> "Restarting" to "restarted"
        }
        val run = {
            touched = s.name
            doing.run("$doingWord ${s.name}", "${s.name} was $done") {
                core.burrow.serviceAction(hostId, s.kind, s.name, action)
                delay(600)
                load.reload()
            }
        }
        if (action == ServiceAction.STOP || host.production) {
            val verb = action.name.lowercase().replaceFirstChar(Char::uppercase)
            ask = Ask("$verb ${s.name}?", "It is on ${host.name}" + if (host.production) ", which is a production server." else ".", verb) { run() }
        } else {
            run()
        }
    }

    Page("Services", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        loaded(load, "Looking at what runs on ${host.name}") { data ->
            val kinds = data.items.map { it.kind }.distinct()
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    if (kinds.size > 1) Choice(listOf<Pair<ServiceKind?, String>>(null to "All") + kinds.map { it to Notices.kindName(it) }, kind) { kind = it }
                    if (data.items.size > 12) Field("Find a service", search, { search = it })
                }
            }
            val list = data.items.filter { (kind == null || it.kind == kind) && search.trim().lowercase() in it.name.lowercase() }
            val broken = list.filter { it.failed }
            val rest = list.filterNot { it.failed }.sortedWith(compareByDescending<ServiceItem> { it.name == touched }.thenByDescending { it.running }.thenBy { it.name.lowercase() })
            if (list.isEmpty()) item { Hint("Nothing here.") }
            if (broken.isNotEmpty()) {
                heading("Failed")
                items(broken.size) { ServiceLine(broken[it], it, broken.size) { picked = broken[it] } }
                heading("The rest")
            }
            items(rest.size) { ServiceLine(rest[it], it, rest.size) { picked = rest[it] } }
            if (data.problems.isNotEmpty()) item { Hint(data.problems.joinToString("\n")) }
        }
    }
    picked?.let { s ->
        Sheet(s.name, { picked = null }) {
            Hint(listOf(Notices.kindName(s.kind), s.state, s.uptime, s.detail).filter { it.isNotBlank() }.joinToString(", "))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.running) {
                    Big("Restart", Modifier.weight(1f), R.drawable.ic_refresh) {
                        picked = null
                        act(s, ServiceAction.RESTART)
                    }
                    Big("Stop", Modifier.weight(1f), R.drawable.ic_stop, tonal = true) {
                        picked = null
                        act(s, ServiceAction.STOP)
                    }
                } else {
                    Big("Start", Modifier.weight(1f), R.drawable.ic_play) {
                        picked = null
                        act(s, ServiceAction.START)
                    }
                }
            }
            Acts(
                listOfNotNull(
                    Act(R.drawable.ic_log, "Logs", "Live, with search") { nav.go(LogsPlace(hostId, s.kind.name, s.name)) },
                    if (s.kind == ServiceKind.DOCKER && s.running) {
                        Act(R.drawable.ic_terminal, "Shell inside") {
                            val command = core.burrow.containerShell(s.name)
                            nav.terminal(hostId, fresh = true)
                            core.sessions.of(hostId)?.let { t ->
                                core.act {
                                    t.link.first { it != Link.Connecting }
                                    delay(400)
                                    t.terminal.write(command + "\n", Held(false, false, false))
                                }
                            }
                        }
                    } else {
                        null
                    },
                ) + s.ports.map { p ->
                    Act(R.drawable.ic_globe, "Open port $p", "Through a tunnel, in the browser of this phone") { core.act { nav.web(core.burrow.openPort(hostId, p)) } }
                },
            ) { picked = null }
        }
    }
    Confirm(ask) { ask = null }
}

private val ServiceItem.state: String get() = if (status == "dead") "stopped" else status

@Composable
private fun ServiceLine(s: ServiceItem, index: Int, count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val numbers = listOfNotNull(s.cpu?.let { "${"%.0f".format(it)}% cpu" }, s.memory?.let { sizeText(it) }, s.restarts?.takeIf { it > 0u }?.let { "$it restarts" })
    Line(
        s.name,
        index,
        count,
        sub = (listOf(s.state) + numbers).filter { it.isNotBlank() }.joinToString(", "),
        lead = { Dot(if (s.failed) colors.error else if (s.running) colors.tertiary else colors.outlineVariant, size = 12.dp) },
        trail = { Text(Notices.kindName(s.kind), style = MaterialTheme.typography.bodySmall) },
        container = if (s.failed) colors.errorContainer else Color.Unspecified,
        onClick = onClick,
    )
}

private const val LOG_ROOM = 5000

@Composable
fun LogsPage(hostId: String, kind: ServiceKind?, name: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    val lines = remember { mutableStateListOf<String>() }
    var error by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var finding by rememberSaveable { mutableStateOf(false) }
    var wrap by rememberSaveable { mutableStateOf(true) }
    var follow by remember { mutableStateOf(true) }
    val list = rememberLazyListState()

    LaunchedEffect(turn) {
        val signal = Channel<Unit>(Channel.CONFLATED)
        val watcher = object : Watcher {
            override fun updated() {
                signal.trySend(Unit)
            }
        }
        error = null
        lines.clear()
        var tail: LogTail? = null
        try {
            tail = withContext(Dispatchers.IO) { core.burrow.followLog(hostId, kind, name, watcher) }
            while (true) {
                val fresh = withContext(Dispatchers.IO) { tail.take() }
                lines.addAll(fresh)
                if (lines.size > LOG_ROOM) lines.removeRange(0, lines.size - LOG_ROOM)
                error = tail.ended()
                if (error != null) break
                signal.receive()
                delay(60)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.plain
        } finally {
            tail?.stop()
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to !list.canScrollForward }.collect { (moving, end) -> if (moving || end) follow = end }
    }
    val shown = if (search.isBlank()) lines else lines.filter { it.contains(search.trim(), ignoreCase = true) }
    LaunchedEffect(lines.size, search) { if (follow && shown.isNotEmpty()) list.scrollToItem(shown.lastIndex) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(name.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    subtitle = { Text(host.name) },
                    navigationIcon = { BackButton { nav.back() } },
                    actions = {
                        Tap(R.drawable.ic_search, "Search") { finding = !finding }
                        Tap(R.drawable.ic_font, if (wrap) "Do not wrap lines" else "Wrap lines") { wrap = !wrap }
                        Tap(R.drawable.ic_share, "Share") { nav.share(shown.joinToString("\n")) }
                    },
                )
                if (finding) Field("Show lines with", search, { search = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        },
        bottomBar = {
            BusyBar(doing)
            if (!doing.busy) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (kind != null) {
                            Big("Restart", Modifier.weight(1f), R.drawable.ic_refresh) {
                                doing.run("Restarting $name", "$name was restarted") { core.burrow.serviceAction(hostId, kind, name, ServiceAction.RESTART) }
                            }
                        }
                        Big("Terminal", Modifier.weight(1f), R.drawable.ic_terminal, tonal = true) { nav.terminal(hostId) }
                    }
                }
            }
        },
        floatingActionButton = { if (!follow && lines.isNotEmpty()) AddButton("Newest", R.drawable.ic_arrow_down) { follow = true } },
    ) { inside ->
        LaunchedEffect(follow) { if (follow && shown.isNotEmpty()) list.scrollToItem(shown.lastIndex) }
        Column(Modifier.padding(inside).fillMaxSize()) {
            error?.let { Trouble(it, Modifier.padding(16.dp)) { TextButton({ turn++ }) { Text("Follow again") } } }
            if (lines.isEmpty() && error == null) Waiting("Waiting for the first line")
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                SelectionContainer {
                    LazyColumn(
                        Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())),
                        state = list,
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        items(shown) { line ->
                            Text(line, softWrap = wrap, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = shade(line))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun shade(line: String): Color {
    val low = line.lowercase()
    return when {
        listOf("error", "fatal", "panic", "exception", "crit").any { it in low } -> MaterialTheme.colorScheme.error
        "warn" in low -> Color(0xFFC98A12)
        else -> MaterialTheme.colorScheme.onSurface
    }
}

@Composable
fun LogFilesPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    var path by rememberSaveable { mutableStateOf("") }
    val load = rememberLoad("logfiles/$hostId") {
        val found = core.burrow.runEverywhere(listOf(hostId), "ls -1t /var/log/*.log /var/log/*/*.log /var/log/syslog /var/log/messages ~/.pm2/logs/*.log 2>/dev/null | head -60", false)
        found.flatMap { it.text.lines() }.map { it.trim() }.filter { it.startsWith("/") }.distinct().ifEmpty { core.burrow.logFiles() }
    }
    Page("Logs", { nav.back() }, subtitle = host.name) {
        item {
            Field("Follow a file", path, { path = it }, placeholder = "/var/log/app.log", mono = true, onDone = { if (path.isNotBlank()) nav.go(LogsPlace(hostId, "", path.trim())) }, trail = {
                Tap(R.drawable.ic_arrow_right, "Follow", enabled = path.isNotBlank()) { nav.go(LogsPlace(hostId, "", path.trim())) }
            })
        }
        loaded(load, "Looking for logs") { known ->
            heading("Written to lately")
            items(known.size) { i -> Line(known[i].substringAfterLast('/'), i, known.size, sub = known[i].substringBeforeLast('/'), lead = { Sign(R.drawable.ic_log) }) { nav.go(LogsPlace(hostId, "", known[i])) } }
        }
        item { Hint("Logs of containers and services are under Services.") }
    }
}

@Composable
fun DockerPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var file by remember { mutableStateOf<Pair<String, String>?>(null) }
    val load = rememberLoad<DockerData>("docker/$hostId") { core.burrow.docker(hostId) }

    fun step(label: String, step: DockerStep) = doing.run(label, "Done") {
        core.burrow.dockerStep(hostId, step)
        load.reload()
    }

    Page("Docker", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        loaded(load, "Asking Docker") { d ->
            if (d.projects.isNotEmpty()) heading("Compose")
            items(d.projects.size) { i ->
                val p = d.projects[i]
                Line(p.name, i, d.projects.size, sub = p.services.joinToString("\n") { "${it.service}: ${it.status}" }, subLines = 12, lead = { Sign(R.drawable.ic_stack) }, trail = { Sign(R.drawable.ic_caret_right) }) {
                    doing.run("Opening the file") { file = p.file to core.burrow.composeFile(hostId, p.file) }
                }
            }
            val unused = d.images.filterNot { it.used }
            heading("Images") {
                if (unused.isNotEmpty()) {
                    TextButton({
                        ask = Ask("Remove ${unused.size} unused images?", "It frees up to ${sizeText(unused.sumOf { it.size ?: 0u })}. Docker downloads them again when they are needed.", "Remove") { step("Removing images", DockerStep.UnusedImages) }
                    }) { Text("Remove unused") }
                }
            }
            if (d.images.isEmpty()) item { Hint("No images.") }
            items(d.images.size) { DockerLine(d.images[it], it, d.images.size) { x -> ask = Ask("Remove ${x.name}?", "Docker downloads it again when it is needed.", "Remove") { step("Removing", DockerStep.RemoveImage(x)) } } }
            heading("Volumes")
            if (d.volumes.isEmpty()) item { Hint("No volumes.") }
            items(d.volumes.size) { DockerLine(d.volumes[it], it, d.volumes.size) { x -> ask = Ask("Remove the volume ${x.name}?", "All data in it will be gone. This cannot be undone.", "Remove") { step("Removing", DockerStep.RemoveVolume(x.id)) } } }
            if (d.cache > 0u) {
                heading("Build cache")
                item {
                    Line(sizeText(d.cache), 0, 1, sub = "Speeds up building images, safe to clear", trail = { TextButton({ step("Clearing the cache", DockerStep.BuildCache) }) { Text("Clear") } })
                }
            }
        }
    }
    file?.let { (path, text) -> Sheet(path.substringAfterLast('/'), { file = null }) { Output(text) } }
    Confirm(ask) { ask = null }
}

@Composable
private fun DockerLine(x: DockerItem, index: Int, count: Int, onRemove: (DockerItem) -> Unit) = Line(
    x.name,
    index,
    count,
    sub = listOfNotNull(x.size?.let(::sizeText), if (x.used) "in use" else "unused", x.about.takeIf { it.isNotBlank() }).joinToString(", "),
    trail = if (x.used) null else ({ Tap(R.drawable.ic_trash, "Remove ${x.name}") { onRemove(x) } }),
)

@Composable
fun DiskPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var path by rememberSaveable { mutableStateOf("/") }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val hints = rememberLoad("hints/$hostId") { core.burrow.diskHints(hostId) }
    val load = rememberLoad("disk/$hostId$path") { core.burrow.disk(hostId, path) }
    androidx.activity.compose.BackHandler(path != "/") { path = io.github.panperyskop.burrow.core.parentPath(path) }

    fun clean(h: DiskHint) {
        ask = Ask("${h.title}?", "${h.detail}\n\n${h.command}", "Free ${sizeText(h.bytes)}") {
            doing.run(h.title, "Freed ${sizeText(h.bytes)}") {
                core.burrow.cleanUp(hostId, h)
                hints.reload()
                load.reload()
            }
        }
    }

    Page("Disk", { nav.back() }, subtitle = host.name, refreshing = load.busy && load.value != null, onRefresh = {
        load.reload()
        hints.reload()
    }, bottom = { BusyBar(doing) }) {
        val easy = hints.value.orEmpty().filter { it.bytes > 0u }
        if (path == "/" && easy.isNotEmpty()) {
            heading("Easy to free")
            items(easy.size) { i ->
                Line(easy[i].title, i, easy.size, sub = easy[i].detail, lead = { Sign(R.drawable.ic_broom, tint = MaterialTheme.colorScheme.primary) }, trail = { Text(sizeText(easy[i].bytes), style = MaterialTheme.typography.titleMedium) }) { clean(easy[i]) }
            }
        }
        heading(if (path == "/") "What takes the space" else path) {
            if (path != "/") TextButton({ path = io.github.panperyskop.burrow.core.parentPath(path) }) { Text("Up") }
        }
        loaded(load, "Adding up folders, it can take a minute") { d ->
            val used = d.used
            val size = d.size
            if (used != null && size != null) item { Hint("${sizeText(used)} of ${sizeText(size)} is taken.") }
            items(d.items.size) { i -> DiskLine(d.items[i], d.total, i, d.items.size, { ask = Ask("Delete ${it.name}?", "${it.path}\n${sizeText(it.bytes)}\n\nThis cannot be undone.", "Delete") {
                doing.run("Deleting", "Deleted") {
                    core.burrow.deleteBig(hostId, it.path)
                    load.reload()
                }
            } }) { if (it.isDir) path = it.path }
            }
        }
    }
    Confirm(ask) { ask = null }
}

@Composable
private fun DiskLine(x: DiskItem, total: ULong, index: Int, count: Int, onDelete: (DiskItem) -> Unit, onOpen: (DiskItem) -> Unit) {
    val part = if (total > 0u) (x.bytes.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
    val colors = MaterialTheme.colorScheme
    Box {
        Line(
            x.name,
            index,
            count,
            sub = "${sizeText(x.bytes)}, ${if (part > 0f && part < 0.01f) "under 1" else (part * 100).toInt().toString()}%",
            lead = {
                Badge(androidx.compose.material3.MaterialShapes.Circle, 44.dp, colors.surfaceContainerHighest, colors.onSurface, content = {
                    androidx.compose.material3.CircularProgressIndicator({ part }, Modifier.padding(3.dp), color = colors.primary, trackColor = Color.Transparent, strokeWidth = 5.dp)
                    Sign(if (x.isDir) R.drawable.ic_folder else R.drawable.ic_file, size = 16.dp)
                })
            },
            trail = if (x.protected) null else ({ Tap(R.drawable.ic_trash, "Delete ${x.name}") { onDelete(x) } }),
            onClick = { onOpen(x) },
        )
    }
}

@Composable
fun PlansPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var root by rememberSaveable { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Planned?>(null) }
    var fresh by remember { mutableStateOf(false) }
    val load = rememberLoad<Plans>("plans/$hostId$root") { core.burrow.plans(hostId, root) }

    fun save(p: Planned?, replace: UInt?) = doing.run("Saving", "Saved") {
        core.burrow.savePlan(hostId, root, load.value?.raw.orEmpty(), p, replace)
        load.reload()
    }

    Page("Scheduled tasks", { nav.back() }, subtitle = load.value?.zone?.takeIf { it.isNotBlank() }?.let { "${host.name}, time zone $it" } ?: host.name, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }, floating = {
        AddButton("Add a task") {
            fresh = true
            edit = Planned(true, "0 3 * * *", "", "", "", 0u)
        }
    }) {
        if (host.username != "root") item { Choice(listOf(false to host.username, true to "root"), root, Modifier.padding(bottom = 10.dp)) { root = it } }
        loaded(load, "Reading the schedule") { d ->
            if (d.items.isEmpty()) item { Empty(R.drawable.ic_calendar, "Nothing scheduled", "Let the server do something by itself, like a backup every night.") }
            items(d.items.size) { i ->
                val p = d.items[i]
                Line(
                    p.says.ifBlank { p.`when` },
                    i,
                    d.items.size,
                    sub = p.command + if (p.on && p.next.isNotBlank()) "\nNext: ${p.next}" else "",
                    subLines = 4,
                    trail = { androidx.compose.material3.Switch(p.on, { save(p.copy(on = it), p.line) }) },
                ) {
                    fresh = false
                    edit = p
                }
            }
        }
    }
    edit?.let { p -> PlanSheet(p, fresh, { edit = null }, { save(it, if (fresh) null else p.line) }, { save(null, p.line) }) }
}

@Composable
private fun PlanSheet(start: Planned, fresh: Boolean, onClose: () -> Unit, onSave: (Planned) -> Unit, onDelete: () -> Unit) {
    val core = LocalCore.current
    var time by remember { mutableStateOf(start.`when`) }
    var command by remember { mutableStateOf(start.command) }
    val choices = remember { core.burrow.planChoices() }
    val says = remember(time) { core.burrow.explainPlan(time) }
    Sheet(if (fresh) "New task" else "Scheduled task", onClose) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { c -> androidx.compose.material3.FilterChip(time == c.value, { time = c.value }, { Text(c.label) }) }
        }
        Field("When", time, { time = it }, mono = true, hint = says, error = if (says == null) "Burrow does not understand this time" else null)
        Field("Command", command, { command = it }, mono = true, lines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!fresh) {
                Big("Delete", Modifier.weight(1f), bad = true) {
                    onClose()
                    onDelete()
                }
            }
            Big("Save", Modifier.weight(1.5f), enabled = says != null && command.isNotBlank()) {
                onClose()
                onSave(start.copy(`when` = time.trim(), command = command.trim()))
            }
        }
    }
}
