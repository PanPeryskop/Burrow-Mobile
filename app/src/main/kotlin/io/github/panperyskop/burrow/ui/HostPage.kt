package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.Pulse
import io.github.panperyskop.burrow.core.Tip
import io.github.panperyskop.burrow.core.TipAction
import io.github.panperyskop.burrow.core.sizeText
import io.github.panperyskop.burrow.ui.theme.LocalDark

@Composable
fun HostColors(host: HostItem, content: @Composable () -> Unit) {
    val tint = hostTint(host)
    val dark = LocalDark.current
    val base = MaterialTheme.colorScheme
    val scheme = remember(tint, base, dark) {
        val mix = if (dark) 0.10f else 0.07f
        fun stain(c: Color, by: Float = mix) = androidx.compose.ui.graphics.lerp(c, tint.fill, by)
        base.copy(
            primary = tint.fill,
            onPrimary = tint.on,
            primaryContainer = tint.soft,
            onPrimaryContainer = tint.onSoft,
            secondaryContainer = tint.soft,
            onSecondaryContainer = tint.onSoft,
            surface = stain(base.surface, mix * 0.6f),
            background = stain(base.background, mix * 0.6f),
            surfaceContainerLow = stain(base.surfaceContainerLow),
            surfaceContainer = stain(base.surfaceContainer),
            surfaceContainerHigh = stain(base.surfaceContainerHigh),
            surfaceContainerHighest = stain(base.surfaceContainerHighest),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun WithHost(id: String, content: @Composable (HostItem) -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val host = hosts.find { it.id == id }
    if (host != null) {
        HostColors(host) { content(host) }
    } else if (hosts.isNotEmpty()) {
        LaunchedEffect(Unit) { nav.back() }
    }
}

fun span(secs: ULong): String {
    val s = secs.toLong()
    return when {
        s >= 172_800 -> "${s / 86_400} days"
        s >= 7_200 -> "${s / 3_600} hours"
        else -> "${s / 60} min"
    }
}

@Composable
fun HostPage(id: String) = WithHost(id) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val sessions by core.sessions.all.collectAsStateWithLifecycle()
    val problems by core.problems.collectAsStateWithLifecycle()
    val pulse = rememberLoad("pulse/$id", auto = host.connectCount > 0u) { core.burrow.pulse(id) }
    var more by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val live = sessions.count { it.hostId == id }
    val hurt = problems.filter { it.hostId == id }
    val colors = MaterialTheme.colorScheme

    val tools = listOf(
        Act(R.drawable.ic_cube, "Services", "Containers, PM2 and systemd") { nav.go(ServicesPlace(id)) },
        Act(R.drawable.ic_log, "Logs", "Follow log files live") { nav.go(LogFilesPlace(id)) },
        Act(R.drawable.ic_disk, "Disk", "What takes the space, and what can go") { nav.go(DiskPlace(id)) },
        Act(R.drawable.ic_stack, "Docker", "Images, volumes and compose") { nav.go(DockerPlace(id)) },
        Act(R.drawable.ic_calendar, "Scheduled tasks", "Cron in plain words") { nav.go(PlansPlace(id)) },
        Act(R.drawable.ic_database, "Databases", "Look into Postgres and MySQL") { nav.go(DatabasesPlace(id)) },
        Act(R.drawable.ic_shield, "Security", "Checkup with one tap fixes") { nav.go(SecurityPlace(id)) },
        Act(R.drawable.ic_users, "Access", "Users, keys and the firewall") { nav.go(AccessPlace(id)) },
        Act(R.drawable.ic_save, "Backups", "Copies kept on this phone") { nav.go(BackupsPlace(id)) },
        Act(R.drawable.ic_clock, "What changed", "Compare the server with last time") { nav.go(ScanPlace(id)) },
        Act(R.drawable.ic_terminal, "Kept terminals", "Still running after you left") { nav.go(KeptPlace(id)) },
    )

    Scaffold(
        bottomBar = {
            Surface(color = colors.surface) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big("Files", Modifier.weight(1f), R.drawable.ic_folder, tonal = true) { nav.go(FilesPlace(id)) }
                    Big(if (live > 0) "Back to terminal" else "Terminal", Modifier.weight(if (live > 0) 1.7f else 1.4f), R.drawable.ic_terminal) { nav.terminal(id) }
                }
            }
        },
    ) { inside ->
        val flat = low()
        val list = rememberLazyListState()
        val away by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        PullToRefreshBox(pulse.busy && pulse.value != null, pulse::reload) {
            LazyColumn(
                Modifier.padding(bottom = inside.calculateBottomPadding()),
                state = list,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp),
            ) {
                item {
                    Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp)) {
                        Box(Modifier.fillMaxWidth().padding(top = inside.calculateTopPadding())) {
                            Token(host, if (flat) 110.dp else 190.dp, Modifier.align(Alignment.TopEnd).offset(x = if (flat) (-64).dp else 34.dp, y = if (flat) 6.dp else 44.dp), if (hurt.isNotEmpty()) Mood.Trouble else if (live > 0) Mood.Live else Mood.Idle)
                            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 22.dp)) {
                                Row {
                                    BackButton { nav.back() }
                                    Spacer(Modifier.weight(1f))
                                    Tap(R.drawable.ic_dots, "More") { more = true }
                                }
                                if (!flat) Spacer(Modifier.height(96.dp))
                                Column(Modifier.padding(horizontal = 12.dp)) {
                                    Text(host.name, Modifier.semantics { heading() }.padding(end = 40.dp), style = MaterialTheme.typography.displaySmall, maxLines = 3)
                                    Text(host.target, style = MaterialTheme.typography.bodyLarge)
                                    if (host.production || host.tags.isNotEmpty()) {
                                        Text((listOfNotNull("production".takeIf { host.production }) + host.tags).joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
                items(hurt.size) { i ->
                    Trouble(hurt[i].text.removePrefix("${host.name}: "), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        TextButton({
                            val p = hurt[i]
                            val kind = p.serviceKind
                            val service = p.service
                            val app = p.appId
                            when {
                                app != null -> nav.go(AppPlace(app))
                                service != null && kind != null -> nav.go(LogsPlace(id, kind.name, service))
                                else -> nav.terminal(id)
                            }
                        }) { Text(if (hurt[i].appId != null) "Open the app" else if (hurt[i].service != null) "See its logs" else "Open a terminal") }
                    }
                }
                item { Vitals(host, pulse) }
                if (host.notes.isNotBlank()) item { Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { Text(host.notes) } }
                item { Heading("On this server", Modifier.padding(horizontal = 16.dp)) }
                items(tools.size) { i ->
                    val t = tools[i]
                    Line(t.title, i, tools.size, Modifier.padding(horizontal = 16.dp), sub = t.sub, lead = { Sign(t.icon, tint = colors.primary) }, onClick = t.run)
                }
            }
            if (away) ClockShade()
        }

        if (more) {
            Sheet(host.name, { more = false }) {
                Acts(
                    listOfNotNull(
                        Act(R.drawable.ic_plus, "New terminal") { nav.terminal(id, fresh = true) },
                        Act(R.drawable.ic_record, "Terminal that keeps running", "Stays on the server when the phone loses signal") { nav.terminal(id, keep = "") },
                        Act(R.drawable.ic_edit, "Edit") { nav.go(EditHostPlace(id)) },
                        Act(if (host.favorite) R.drawable.ic_star_fill else R.drawable.ic_star, if (host.favorite) "Remove from favourites" else "Add to favourites") { core.act { core.burrow.setFavorite(id, !host.favorite) } },
                        Act(R.drawable.ic_copy, "Copy address") { nav.copy(host.address) },
                        Act(R.drawable.ic_file_plus, "Make a copy") { core.act("Copied") { core.burrow.copyHost(id) } },
                        if (host.mac.isNotEmpty()) Act(R.drawable.ic_power, "Wake it up", "Sends a Wake-on-LAN signal") { core.act("Signal sent") { core.burrow.wakeHost(id) } } else null,
                        Act(R.drawable.ic_trash, "Delete", bad = true) {
                            ask = Ask("Delete ${host.name}?", "The server itself stays as it is. Its tunnels and backup plans are removed from Burrow.", "Delete") {
                                core.act("Deleted") { core.burrow.deleteHost(id) }
                            }
                        },
                    ),
                ) { more = false }
            }
        }
    }
    Confirm(ask) { ask = null }
}

@Composable
private fun Vitals(host: HostItem, load: Load<Pulse>) {
    val nav = LocalNav.current
    val core = LocalCore.current
    val pulse = load.value
    val error = load.error
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error != null) {
            var tips by remember(error) { mutableStateOf(core.burrow.tipsFor(host.id, error)) }
            Trouble(error) {
                TextButton({ load.reload() }) { Text("Try again") }
            }
            Tips(host, tips)
            LaunchedEffect(error) {
                if (tips.isEmpty()) runCatching { core.burrow.diagnose(host.id) }.onSuccess { if (it.isNotEmpty()) tips = it }
            }
        }
        if (pulse != null) {
            Card(onClick = { load.reload() }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Gauge("Processor", pulse.cpu)
                    Gauge("Memory", pulse.memory, "${sizeText(pulse.memoryUsed)} of ${sizeText(pulse.memoryTotal)}")
                    Gauge("Disk", pulse.disk, "${sizeText(pulse.diskUsed)} of ${sizeText(pulse.diskTotal)}")
                }
                Text("Up for ${span(pulse.uptime)}, load ${"%.2f".format(pulse.load)} on ${pulse.cpus} cores", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val trend = remember(pulse) { core.burrow.trend(host.id, 14u) }
                trend.forecast?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        } else if (error == null) {
            if (load.busy) {
                Waiting("Asking the server")
            } else {
                Card(onClick = { load.reload() }) { Text("Check how it is doing", style = MaterialTheme.typography.titleMedium) }
            }
        }
        if (error != null && host.connectCount == 0u) TextButton({ nav.go(EditHostPlace(host.id)) }) { Text("Edit the server") }
    }
}

@Composable
fun Tips(host: HostItem, tips: List<Tip>, onDone: () -> Unit = {}) {
    val core = LocalCore.current
    val nav = LocalNav.current
    if (tips.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tips.forEachIndexed { i, tip ->
            val action = tip.action
            Line(
                tip.text,
                i,
                tips.size,
                lines = 6,
                trail = action?.let {
                    {
                        TextButton({
                            when (it) {
                                TipAction.Edit -> nav.go(EditHostPlace(host.id))
                                TipAction.ForgetKnown -> core.act("Forgotten") { core.burrow.forgetServer(host.address, host.port) }
                                is TipAction.UsePort -> core.act("Saved") { core.burrow.usePort(host.id, it.port) }
                                TipAction.Wake -> core.act("Signal sent") { core.burrow.wakeHost(host.id) }
                            }
                            onDone()
                        }) { Text(tip.label) }
                    }
                },
            )
        }
    }
}

@Composable
private fun RowScope.Gauge(name: String, percent: Float, detail: String? = null) {
    val colors = MaterialTheme.colorScheme
    val color = if (percent >= 90f) colors.error else colors.primary
    val stroke = with(LocalDensity.current) { Stroke(6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round) }
    Column(
        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$name ${percent.toInt()} percent" + (detail?.let { ", $it" } ?: "") },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularWavyProgressIndicator(
                progress = { (percent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.size(84.dp),
                color = color,
                trackColor = colors.surfaceContainerHighest,
                stroke = stroke,
                trackStroke = stroke,
                amplitude = { if (percent >= 90f) 1f else WavyProgressIndicatorDefaults.indicatorAmplitude(it) * 0.5f },
            )
            Text("${percent.toInt()}%", style = MaterialTheme.typography.titleLarge)
        }
        Text(name, style = MaterialTheme.typography.labelLarge)
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
    }
}
