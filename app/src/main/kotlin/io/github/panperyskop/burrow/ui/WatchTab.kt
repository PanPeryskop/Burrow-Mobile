package io.github.panperyskop.burrow.ui

import android.Manifest
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.AppItem
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.core.ProblemKind
import io.github.panperyskop.burrow.core.ServiceAction
import io.github.panperyskop.burrow.core.Topic
import io.github.panperyskop.burrow.core.Variable
import io.github.panperyskop.burrow.core.Work
import io.github.panperyskop.burrow.work.Notices
import io.github.panperyskop.burrow.work.Watchman
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun rememberNotify(then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberPicker(ActivityResultContracts.RequestPermission()) { then() }
    return { if (Build.VERSION.SDK_INT >= 33 && !Notices.allowed(context)) ask(Manifest.permission.POST_NOTIFICATIONS) else then() }
}

@Composable
fun WatchTab(inside: PaddingValues) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val apps by core.apps.collectAsStateWithLifecycle()
    val problems by core.problems.collectAsStateWithLifecycle()
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val alerts = remember(vault) { core.burrow.alertChoices() }
    val on = alerts.enabled
    val doing = rememberDoing()
    val check = { doing.run("Checking") { Watchman.round(context, core, byHand = true) } }
    val enable = rememberNotify {
        core.act("Burrow watches your servers now") {
            core.burrow.setAlertChoices(core.burrow.alertChoices().copy(enabled = true))
            Watchman.plan(context, core)
        }
        check()
    }
    PullToRefreshBox(doing.busy, check, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = inside.calculateBottomPadding() + 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item { TabTitle(if (hosts.isEmpty()) "Nothing to watch yet" else if (doing.busy) "Checking" else if (!on && problems.isEmpty()) "Not watching" else say(hosts, problems, true, alerts.skipHosts)) }
            if (!on && hosts.isNotEmpty()) {
                item {
                    Card(color = MaterialTheme.colorScheme.primaryContainer) {
                        Text("Know before your users do", style = MaterialTheme.typography.titleLarge)
                        Text("Burrow checks your servers every 15 minutes, also when it is closed. When something breaks you get a notification with Restart and Logs in it.")
                        Big("Watch my servers", Modifier.fillMaxWidth(), R.drawable.ic_bell, onClick = enable)
                    }
                }
            }
            items(problems.size, key = { problems[it].key }) { i -> ProblemCard(problems[i], hosts.find { it.id == problems[i].hostId }, doing) }
            if (hosts.isNotEmpty()) item { Row(Modifier.padding(top = 8.dp)) { Big("Check now", Modifier.fillMaxWidth(), R.drawable.ic_refresh, tonal = true, enabled = !doing.busy) { check() } } }
            heading("Apps")
            if (apps.isEmpty()) item { Hint("Apps you deploy with Burrow on the computer show up here after sync. You can read their logs, restart them and go back to the previous version.") }
            items(apps.size, key = { "a-${apps[it].id}" }) { i -> AppLine(apps[i], i, apps.size) { nav.go(AppPlace(apps[i].id)) } }
            heading("More")
            item { Line("What to watch", 0, 2, sub = if (on) "Alerts are on" else "Alerts are off", lead = { Sign(if (on) R.drawable.ic_bell else R.drawable.ic_bell_slash) }, trail = { Sign(R.drawable.ic_caret_right) }) { nav.go(AlertsPlace) } }
            item { Line("Certificates", 1, 2, sub = "How long your domains are safe", lead = { Sign(R.drawable.ic_certificate) }, trail = { Sign(R.drawable.ic_caret_right) }) { nav.go(CertificatesPlace) } }
        }
    }
}

@Composable
private fun ProblemCard(p: ProblemItem, host: HostItem?, doing: Doing) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    var ask by remember { mutableStateOf<Ask?>(null) }
    val colors = MaterialTheme.colorScheme
    val service = p.service
    val kind = p.serviceKind
    val app = p.appId
    val hostId = p.hostId
    Card(Modifier.padding(bottom = 8.dp), color = colors.errorContainer, shape = MaterialTheme.shapes.extraLarge) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (host != null) {
                Token(host, 56.dp, mood = Mood.Trouble)
            } else {
                Badge(shapeOf(p.key), 56.dp, colors.error, colors.onError, mood = Mood.Trouble, content = { Sign(R.drawable.ic_warning, tint = colors.onError) })
            }
            Column(Modifier.weight(1f)) {
                Text(Notices.title(p, host), style = MaterialTheme.typography.titleLarge, color = colors.onErrorContainer)
                Text(p.text.removePrefix("${host?.name}: "), style = MaterialTheme.typography.bodyMedium, color = colors.onErrorContainer)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                app != null -> {
                    Big("Restart", Modifier.weight(1f), bad = true, enabled = !doing.busy) {
                        doing.run("Restarting the app", "Restarted") {
                            core.burrow.restartApp(app)
                            Watchman.round(context, core, byHand = true)
                        }
                    }
                    Big("Logs, rollback", Modifier.weight(1.3f), tonal = true) { nav.go(AppPlace(app)) }
                }
                hostId != null && service != null && kind != null -> {
                    Big("Restart", Modifier.weight(1f), bad = true, enabled = !doing.busy) {
                        doing.run("Restarting $service", "$service was restarted") {
                            core.burrow.serviceAction(hostId, kind, service, ServiceAction.RESTART)
                            Watchman.round(context, core, byHand = true)
                        }
                    }
                    Big("Logs", Modifier.weight(1f), tonal = true) { nav.go(LogsPlace(hostId, kind.name, service)) }
                }
                hostId != null && p.kind == ProblemKind.DISK -> {
                    Big("Free some space", Modifier.weight(1f), bad = true) { nav.go(DiskPlace(hostId)) }
                }
                hostId != null -> {
                    Big("Open the server", Modifier.weight(1f), tonal = true) { nav.go(HostPlace(hostId)) }
                    if (host?.mac?.isNotEmpty() == true) Big("Wake it", Modifier.weight(1f), tonal = true) { core.act("Signal sent") { core.burrow.wakeHost(hostId) } }
                }
                p.kind == ProblemKind.CERTIFICATE -> Big("See certificates", Modifier.weight(1f), tonal = true) { nav.go(CertificatesPlace) }
            }
        }
        TextButton({
            ask = Ask("Stop telling me about it?", "You can bring it back in What to watch.", "Ignore it", bad = false) {
                core.act("Ignored") {
                    val c = core.burrow.alertChoices()
                    core.burrow.setAlertChoices(c.copy(ignored = c.ignored + p.key))
                    Watchman.round(context, core, byHand = true)
                }
            }
        }) { Text("Ignore this one", color = colors.onErrorContainer) }
    }
    Confirm(ask) { ask = null }
}

@Composable
private fun AppLine(a: AppItem, index: Int, count: Int, onClick: () -> Unit) {
    val ok = a.lastStatus.isBlank() || a.lastStatus.equals("ok", true) || a.lastStatus.contains("success", true)
    Line(
        a.name,
        index,
        count,
        sub = listOf(a.domain.ifEmpty { a.hostName }, a.lastDeploy).filter { it.isNotBlank() }.joinToString(", "),
        lead = { Badge(shapeOf(a.id), 44.dp, if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onSecondaryContainer, content = { Sign(R.drawable.ic_rocket, size = 20.dp) }) },
        trail = { Sign(R.drawable.ic_caret_right) },
        onClick = onClick,
    )
}

@Composable
fun AppPage(id: String) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val apps by core.apps.collectAsStateWithLifecycle()
    val app = apps.find { it.id == id } ?: return Page("App", { nav.back() }) { item { Hint("This app is no longer saved.") } }
    WithHost(app.hostId) { host ->
        val doing = rememberDoing()
        var ask by remember { mutableStateOf<Ask?>(null) }
        var work by remember { mutableStateOf<Work?>(null) }
        val status = rememberLoad("app/$id") { core.burrow.appStatus(id) }
        val logs = rememberLoad("applogs/$id") { core.burrow.appLogs(id, 200u) }

        fun back(release: String?) {
            ask = Ask(
                if (release == null) "Go back to the previous version?" else "Go back to $release?",
                "${app.name} on ${host.name} will switch to it at once. The version you have now stays on the server.",
                "Go back",
                bad = false,
            ) { runCatching { core.burrow.rollBack(id, release) }.onSuccess { work = it }.onFailure { core.say(it.message.orEmpty(), false) } }
        }
        Page(
            app.name,
            { nav.back() },
            subtitle = listOf(app.domain, host.name).filter { it.isNotBlank() }.joinToString(" on "),
            refreshing = status.busy && status.value != null,
            onRefresh = {
                status.reload()
                logs.reload()
            },
            bottom = {
                BusyBar(doing)
                if (!doing.busy) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Big("Restart", Modifier.weight(1f), R.drawable.ic_refresh) {
                                doing.run("Restarting ${app.name}") {
                                    core.say(core.burrow.restartApp(id).lastOrNull { it.isNotBlank() } ?: "Restarted")
                                    status.reload()
                                    logs.reload()
                                }
                            }
                            val older = status.value?.releases.orEmpty().any { it != status.value?.current }
                            Big("Go back", Modifier.weight(1f), R.drawable.ic_rollback, tonal = true, enabled = older) { back(null) }
                        }
                    }
                }
            },
        ) {
            loaded(status, "Asking about ${app.name}") { s ->
                item {
                    Card(color = if (s.responding) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Sign(if (s.responding) R.drawable.ic_check_circle else R.drawable.ic_x_circle, size = 30.dp)
                            Text(if (s.responding) "It responds" else "It does not respond", style = MaterialTheme.typography.titleLarge)
                        }
                        s.lines.filter { it.isNotBlank() }.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (s.releases.isNotEmpty()) heading("Versions on the server")
                items(s.releases.size) { i ->
                    val r = s.releases[i]
                    Line(r, i, s.releases.size, trail = { if (r == s.current) Text("Now", style = MaterialTheme.typography.labelLarge) else TextButton({ back(r) }) { Text("Go back to it") } })
                }
            }
            heading("Logs") { TextButton({ logs.reload() }) { Text("Refresh") } }
            loaded(logs, "Reading logs") { text -> item { Output(text.lines().takeLast(120).joinToString("\n"), wrap = true) } }
            heading("More")
            val more = listOfNotNull(
                app.domain.takeIf { it.isNotBlank() }?.let { Act(R.drawable.ic_globe, "Open the site", it) { nav.web(if (it.startsWith("http")) it else "https://$it") } },
                app.port.takeIf { it > 0u }?.let { Act(R.drawable.ic_tunnel, "Open through a tunnel", "Port $it, without the domain") { core.act { nav.web(core.burrow.openPort(app.hostId, it)) } } },
                Act(R.drawable.ic_sliders, "Variables", "What the app gets from .env") { nav.go(AppVariablesPlace(id)) },
                Act(R.drawable.ic_folder, "Files", app.remoteDir) { nav.go(FilesPlace(app.hostId, app.remoteDir)) },
                Act(R.drawable.ic_server, "Server", host.name) { nav.go(HostPlace(app.hostId)) },
            )
            items(more.size) { i -> Line(more[i].title, i, more.size, sub = more[i].sub, lead = { Sign(more[i].icon) }, onClick = more[i].run) }
            item { Hint("New versions are deployed from Burrow on the computer, where the code is.") }
        }
        work?.let { w ->
            WorkSheet(w) {
                work = null
                status.reload()
                logs.reload()
            }
        }
        Confirm(ask) { ask = null }
    }
}

@Composable
private fun WorkSheet(work: Work, onClose: () -> Unit) {
    var state by remember { mutableStateOf(work.state()) }
    LaunchedEffect(work) {
        while (!state.done) {
            delay(250)
            state = withContext(Dispatchers.IO) { work.state() }
        }
    }
    Sheet(work.title(), { if (state.done) onClose() }) {
        val error = state.error
        when {
            !state.done -> Waiting("Working")
            error != null -> Trouble(error)
            else -> Text("Done", style = MaterialTheme.typography.titleLarge)
        }
        Output(state.lines.takeLast(80).joinToString("\n"), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, wrap = true)
        if (state.done) Big("Close", Modifier.fillMaxWidth(), onClick = onClose) else if (state.canStop) Big("Stop", Modifier.fillMaxWidth(), tonal = true) { work.stop() }
    }
}

@Composable
fun AppVariablesPage(id: String) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    val list = remember { mutableStateListOf<Variable>().apply { addAll(core.burrow.appVariables(id)) } }
    var seen by remember { mutableStateOf(false) }
    val app = remember { core.apps.value.find { it.id == id } }
    Page("Variables", { nav.back() }, subtitle = app?.name, spacing = 8.dp, actions = { Tap(if (seen) R.drawable.ic_eye_slash else R.drawable.ic_eye, if (seen) "Hide values" else "Show values") { seen = !seen } }, bottom = {
        BusyBar(doing)
        if (!doing.busy) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Big("Save and restart the app", Modifier.fillMaxWidth()) { doing.run("Saving") { core.say(core.burrow.saveAppVariables(id, list.filter { it.name.isNotBlank() }).ifBlank { "Saved" }) } }
            }
        }
    }) {
        items(list.size) { i ->
            val v = list[i]
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field("Name", v.name, { list[i] = v.copy(name = it) }, Modifier.weight(1f), mono = true)
                    Tap(R.drawable.ic_trash, "Remove ${v.name}") { list.removeAt(i) }
                }
                if (seen) Field("Value", v.value, { list[i] = v.copy(value = it) }, mono = true) else Text("•".repeat(v.value.length.coerceIn(3, 20)), Modifier.padding(start = 16.dp))
            }
        }
        item {
            TextButton({
                list.add(Variable("", ""))
                seen = true
            }) { Text("Add a variable") }
        }
    }
}

@Composable
fun AlertsPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val choices = remember(vault) { core.burrow.alertChoices() }
    fun save(next: io.github.panperyskop.burrow.core.AlertChoices) = core.act {
        core.burrow.setAlertChoices(next)
        Watchman.plan(context, core)
    }
    val turnOn = rememberNotify { save(choices.copy(enabled = true)) }
    Page("What to watch", { nav.back() }) {
        item { Toggle("Alerts", choices.enabled, 0, 1, sub = "Burrow checks the servers also when it is closed") { if (it) turnOn() else save(choices.copy(enabled = false)) } }
        if (choices.enabled) {
            heading("How often")
            item { Choice(listOf(15u to "15 min", 30u to "30 min", 60u to "1 hour", 180u to "3 hours"), choices.everyMins.coerceAtLeast(15u)) { save(choices.copy(everyMins = it)) } }
            item { Hint("Android does not let apps check more often, and may wait longer to save the battery.") }
            if (core.burrow.hasPassword()) item { Hint("You use a master password. After the phone restarts, open Burrow once so it can check again.") }
            heading("Tell me when")
            item { Toggle("A server does not answer", choices.down, 0, 5) { save(choices.copy(down = it)) } }
            item { Toggle("A disk is over ${choices.diskPercent}% full", choices.disk, 1, 5) { save(choices.copy(disk = it)) } }
            item { Toggle("A service stops", choices.services, 2, 5) { save(choices.copy(services = it)) } }
            item { Toggle("A certificate is about to end", choices.certs, 3, 5) { save(choices.copy(certs = it)) } }
            item { Toggle("An app does not respond", choices.apps, 4, 5) { save(choices.copy(apps = it)) } }
            if (choices.disk) {
                heading("Disk limit")
                item { Choice(listOf(80u, 85u, 90u, 95u).map { it to "$it%" }, choices.diskPercent) { save(choices.copy(diskPercent = it)) } }
            }
            heading("Servers")
            items(hosts.size) { i ->
                val h = hosts[i]
                Toggle(h.name, h.id !in choices.skipHosts, i, hosts.size) { on -> save(choices.copy(skipHosts = if (on) choices.skipHosts - h.id else choices.skipHosts + h.id)) }
            }
            if (choices.ignored.isNotEmpty()) item { TextButton({ save(choices.copy(ignored = emptyList())) }) { Text("Bring back ${choices.ignored.size} ignored") } }
        }
        item { Spacer(Modifier.padding(4.dp)) }
        item { Hint("These choices are shared with Burrow on your computers when you use sync.") }
    }
}

@Composable
fun CertificatesPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var adding by remember { mutableStateOf(false) }
    val load = rememberLoad("certificates") { core.burrow.certificates() }
    fun domains(change: (List<String>) -> List<String>) = doing.run("Saving") {
        core.burrow.setWatchedDomains(change(core.burrow.watchedDomains()))
        load.reload()
    }
    Page("Certificates", { nav.back() }, refreshing = load.busy && load.value != null, onRefresh = load::reload, bottom = { BusyBar(doing) }, floating = { AddButton("Add a domain") { adding = true } }) {
        loaded(load, "Checking certificates") { list ->
            if (list.isEmpty()) item { Empty(R.drawable.ic_certificate, "No domains yet", "Add a domain and Burrow tells you before its certificate ends.") }
            items(list.size) { i ->
                val c = list[i]
                Line(
                    c.domain,
                    i,
                    list.size,
                    sub = c.error ?: c.problem ?: c.daysLeft?.let { "Good for $it more days" },
                    container = if (c.needsAttention) MaterialTheme.colorScheme.errorContainer else androidx.compose.ui.graphics.Color.Unspecified,
                    lead = { Sign(if (c.needsAttention) R.drawable.ic_warning else R.drawable.ic_check_circle, tint = if (c.needsAttention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary) },
                    trail = if (c.domain in core.burrow.watchedDomains()) ({ Tap(R.drawable.ic_trash, "Stop watching ${c.domain}") { domains { it - c.domain } } }) else null,
                )
            }
        }
    }
    if (adding) NameDialog("Watch a domain", "", "Add", { adding = false }, label = "example.com") { d -> domains { (it + d.removePrefix("https://").removePrefix("http://").substringBefore('/')).distinct() } }
}
