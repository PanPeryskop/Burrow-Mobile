package io.github.panperyskop.burrow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Badge as CountBadge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.core.ProblemKind

@Composable
fun HomePage(tab: Tab, onTab: (Tab) -> Unit) {
    val core = LocalCore.current
    val sessions by core.sessions.all.collectAsStateWithLifecycle()
    val tunnels by core.tunnels.collectAsStateWithLifecycle()
    val problems by core.problems.collectAsStateWithLifecycle()
    val open = sessions.size + tunnels.count { it.running }
    var search by rememberSaveable { mutableStateOf("") }
    BackHandler(tab != Tab.Servers) { onTab(Tab.Servers) }
    Scaffold(
        bottomBar = {
            Column {
                if (tab == Tab.Servers) Finder(search) { search = it }
                ShortNavigationBar {
                    Destination(tab, Tab.Servers, "Servers", R.drawable.ic_server, onTab)
                    Destination(tab, Tab.Open, "Open", R.drawable.ic_terminal_window, onTab, open)
                    Destination(tab, Tab.Watch, "Watch", R.drawable.ic_watch, onTab, problems.size, bad = true)
                    Destination(tab, Tab.Tools, "Tools", R.drawable.ic_wrench, onTab)
                }
            }
        },
    ) { inside ->
        val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(tab, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, label = "tab") { now ->
            when (now) {
                Tab.Servers -> Servers(search, inside, { search = "" }) { onTab(Tab.Watch) }
                Tab.Open -> OpenTab(inside)
                Tab.Watch -> WatchTab(inside)
                Tab.Tools -> ToolsTab(inside)
            }
        }
        ClockShade()
    }
}

@Composable
private fun Destination(now: Tab, tab: Tab, label: String, icon: Int, onTab: (Tab) -> Unit, count: Int = 0, bad: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    ShortNavigationBarItem(
        selected = now == tab,
        onClick = { onTab(tab) },
        icon = {
            BadgedBox(badge = {
                if (count > 0) {
                    CountBadge(
                        containerColor = if (bad) colors.error else colors.primary,
                        contentColor = if (bad) colors.onError else colors.onPrimary,
                    ) { Text("$count") }
                }
            }) { Sign(icon) }
        },
        label = { Text(label) },
        iconPosition = if (low()) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top,
    )
}

@Composable
private fun Finder(text: String, onChange: (String) -> Unit) {
    val nav = LocalNav.current
    val core = LocalCore.current
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    fun go() {
        focus.clearFocus()
        val typed = text.trim()
        val quick = typed.takeIf { '@' in it }?.let(core.burrow::readQuick) ?: return
        if (core.hosts.value.any { it.address == quick.address && it.username == quick.username }) return
        onChange("")
        nav.go(EditHostPlace(quick = typed))
    }
    Row(
        Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = if (low()) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(Modifier.weight(1f).height(56.dp), shape = CircleShape, color = colors.surfaceContainerHigh) {
            Row(Modifier.padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Sign(R.drawable.ic_search, tint = colors.onSurfaceVariant)
                BasicTextField(
                    rememberTyped(text, onChange),
                    Modifier.weight(1f).semantics { contentDescription = "Find a server or type user@address" },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Search),
                    onKeyboardAction = { go() },
                    decorator = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) Text("Find or type user@address", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                            inner()
                        }
                    },
                )
                if (text.isNotEmpty()) Tap(R.drawable.ic_x, "Clear") { onChange("") }
            }
        }
        FilledIconButton({ nav.go(EditHostPlace()) }, Modifier.size(56.dp), shape = MaterialTheme.shapes.large) { Sign(R.drawable.ic_plus, "Add a server", size = 24.dp) }
    }
}

fun say(hosts: List<HostItem>, problems: List<ProblemItem>, watching: Boolean, skipped: List<String> = emptyList()): String {
    val names = hosts.associate { it.id to it.name }
    val down = problems.filter { it.kind == ProblemKind.DOWN }.mapNotNull { names[it.hostId] }
    return when {
        problems.any { it.kind == ProblemKind.OFFLINE } -> "This phone is offline"
        down.size == 1 -> "${down[0]} is down"
        down.size > 1 -> "${down.size} servers are down"
        problems.size == 1 -> "1 problem"
        problems.size > 1 -> "${problems.size} problems"
        watching && hosts.any { it.id in skipped } -> "No problems"
        hosts.size == 1 && watching -> "Your server is fine"
        hosts.size == 2 && watching -> "Both are fine"
        watching -> "All ${hosts.size} are fine"
        hosts.size == 1 -> "1 server"
        else -> "${hosts.size} servers"
    }
}

@Composable
private fun Servers(search: String, inside: PaddingValues, onClear: () -> Unit, onWatch: () -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val haptic = LocalHapticFeedback.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val sessions by core.sessions.all.collectAsStateWithLifecycle()
    val problems by core.problems.collectAsStateWithLifecycle()
    val choices by core.prefs.choices.collectAsStateWithLifecycle()
    val alerts = remember(hosts, problems) { core.burrow.alertChoices() }
    val watching = alerts.enabled
    val words = search.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val shown = hosts.filter { h -> words.all { w -> listOf(h.name, h.address, h.username, h.group, h.notes).any { w in it.lowercase() } || h.tags.any { w in it.lowercase() } } }
    val quick = remember(search, hosts) { search.trim().takeIf { '@' in it || '.' in it }?.let(core.burrow::readQuick) }
    val live = sessions.map { it.hostId }.toSet()
    val hurt = problems.mapNotNull { it.hostId }.toSet()

    fun mood(h: HostItem) = when (h.id) {
        in hurt -> Mood.Trouble
        in live -> Mood.Live
        else -> Mood.Idle
    }

    val groups = buildList {
        if (words.isEmpty()) {
            shown.filter { it.favorite }.takeIf { it.isNotEmpty() && it.size < shown.size }?.let { add("Favourites" to it) }
            val rest = if (isEmpty()) shown else shown.filterNot { it.favorite }
            rest.groupBy { it.group }.toSortedMap(compareBy { it.ifEmpty { "~" } }).forEach { (name, list) -> add(name to list) }
        } else {
            add("" to shown)
        }
    }

    val whole: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = inside.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(if (choices.asList) 2.dp else 8.dp),
    ) {
        if (hosts.isEmpty()) {
            item(span = whole) {
                if (quick != null) Quick(quick.target, search.trim(), onClear, Modifier.statusBarsPadding().padding(top = 28.dp)) else Welcome()
            }
            return@LazyVerticalGrid
        }
        item(span = whole) {
            Column(Modifier.statusBarsPadding().padding(start = 4.dp, top = if (low()) 4.dp else 28.dp, bottom = 10.dp)) {
                Text(say(hosts, problems, watching, alerts.skipHosts), Modifier.semantics { heading() }, style = MaterialTheme.typography.displayMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onWatch,
                        colors = if (problems.isEmpty()) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.filledTonalButtonColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
                    ) { Text(if (problems.isNotEmpty()) "See what is wrong" else if (watching) "Look closer" else "Watch for trouble") }
                    Spacer(Modifier.weight(1f))
                    Tap(if (choices.asList) R.drawable.ic_more else R.drawable.ic_list_checks, if (choices.asList) "Show as shapes" else "Show as a list") {
                        core.prefs.change { it.copy(asList = !it.asList) }
                    }
                }
            }
        }
        if (quick != null && shown.none { it.address == quick.address && it.username == quick.username }) {
            item(span = whole) { Quick(quick.target, search.trim(), onClear) }
        }
        if (shown.isEmpty() && quick == null) {
            item(span = whole) { Hint("No server matches \"${search.trim()}\".", Modifier.padding(top = 12.dp)) }
        }
        for ((name, list) in groups) {
            if (groups.size > 1 || name.isNotEmpty()) {
                item(span = whole, key = "g-$name", contentType = "group") { Heading(name.ifEmpty { "Other" }) }
            }
            if (choices.asList) {
                items(list.size, key = { "l-$name-${list[it].id}" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "line" }) { i ->
                    val h = list[i]
                    Line(
                        h.name,
                        i,
                        list.size,
                        sub = h.target,
                        subLines = 1,
                        lead = { Token(h, 44.dp, mood = mood(h)) },
                        trail = { Tap(R.drawable.ic_terminal, "Terminal on ${h.name}") { nav.terminal(h.id) } },
                        onLong = { nav.terminal(h.id) },
                    ) { nav.go(HostPlace(h.id)) }
                }
            } else {
                items(list, key = { "t-$name-${it.id}" }, contentType = { "token" }) { h ->
                    Column(
                        Modifier.clip(MaterialTheme.shapes.large).combinedClickable(
                            onLongClickLabel = "Open a terminal",
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                nav.terminal(h.id)
                            },
                        ) { nav.go(HostPlace(h.id)) }.padding(vertical = 10.dp, horizontal = 2.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Token(h, 84.dp, mood = mood(h))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (h.production) Sign(R.drawable.ic_shield_check, "Production", size = 13.dp, tint = MaterialTheme.colorScheme.error)
                            Text(h.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        if (words.isEmpty() && hosts.sumOf { it.connectCount.toInt() } < 6) {
            item(span = whole) { Hint("Hold a server to go straight to its terminal.", Modifier.padding(top = 12.dp)) }
        }
    }
}

@Composable
private fun Quick(target: String, typed: String, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    Line(
        "Connect to $target",
        0,
        1,
        modifier,
        sub = "Save it and open a terminal",
        lead = { Sign(R.drawable.ic_lightning, tint = MaterialTheme.colorScheme.primary) },
        container = MaterialTheme.colorScheme.primaryContainer,
    ) {
        onClear()
        nav.go(EditHostPlace(quick = typed))
    }
}

@Composable
private fun Welcome() {
    val nav = LocalNav.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.statusBarsPadding().padding(top = 36.dp, start = 4.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
            Badge(shapeOf("welcome-a"), 92.dp, colors.primary, colors.onPrimary, content = { Sign(R.drawable.ic_terminal, size = 36.dp, tint = colors.onPrimary) })
            Badge(shapeOf("welcome-bb"), 92.dp, colors.secondary, colors.onSecondary, content = { Sign(R.drawable.ic_folder, size = 34.dp, tint = colors.onSecondary) })
            Badge(shapeOf("welcome-dd"), 92.dp, colors.tertiary, colors.onTertiary, content = { Sign(R.drawable.ic_watch, size = 34.dp, tint = colors.onTertiary) })
        }
        Spacer(Modifier.height(8.dp))
        Text("Your servers, in your pocket", style = MaterialTheme.typography.displaySmall)
        Text("Terminals, files, tunnels and alerts. No account and nothing in the cloud.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Line("Take them from my computer", 0, 3, sub = "Sync with Burrow on Windows, macOS or Linux", lead = { Sign(R.drawable.ic_sync) }) { nav.go(SyncPlace) }
            Line("Add a server", 1, 3, sub = "Address, user, password or key", lead = { Sign(R.drawable.ic_plus) }) { nav.go(EditHostPlace()) }
            Line("Open a file", 2, 3, sub = "From Burrow, or an OpenSSH config", lead = { Sign(R.drawable.ic_file) }) { nav.go(MovePlace) }
        }
    }
}
