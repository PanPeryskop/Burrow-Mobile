package io.github.panperyskop.burrow.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.CommandBlock
import io.github.panperyskop.burrow.core.Held
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.Link
import io.github.panperyskop.burrow.core.Match
import io.github.panperyskop.burrow.core.Spot
import io.github.panperyskop.burrow.core.TermKey
import io.github.panperyskop.burrow.core.Tip
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.Session
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.terminal.Palette
import io.github.panperyskop.burrow.terminal.Selection
import io.github.panperyskop.burrow.terminal.TerminalHost
import io.github.panperyskop.burrow.terminal.TerminalView
import io.github.panperyskop.burrow.terminal.paletteOf
import io.github.panperyskop.burrow.ui.theme.Mono
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Stick { Off, Once, Locked }

@Stable
class Desk(private val session: Session, private val core: Core) : TerminalHost {
    var ctrl by mutableStateOf(Stick.Off)
    var alt by mutableStateOf(Stick.Off)
    var selection by mutableStateOf<Selection?>(null)
    var risky by mutableStateOf<List<String>?>(null)
    var pasting by mutableStateOf<String?>(null)
    var tappedLink by mutableStateOf<String?>(null)
    var view: TerminalView? = null
    private val terminal = session.terminal

    private fun held(more: Held?): Held {
        val now = Held(ctrl != Stick.Off || more?.ctrl == true, alt != Stick.Off || more?.alt == true, more?.shift == true)
        if (ctrl == Stick.Once) ctrl = Stick.Off
        if (alt == Stick.Once) alt = Stick.Off
        return now
    }

    private fun bottom() {
        if ((session.screen.value?.back ?: 0) > 0) scrollTo(0)
        if (selection != null) selection = null
    }

    override fun type(text: String, held: Held?) {
        bottom()
        terminal.write(text, held(held))
    }

    override fun press(key: TermKey, held: Held?) {
        bottom()
        val now = held(held)
        if (key == TermKey.ENTER && !now.ctrl && !now.alt) {
            val risks = terminal.risks()
            if (risks.isNotEmpty()) {
                risky = risks
                return
            }
        }
        send(key, now)
    }

    fun send(key: TermKey, held: Held = Held(false, false, false)) {
        runCatching { terminal.press(key, held) }.onFailure { core.say(it.plain, false) }
    }

    fun paste(text: String?) {
        if (text.isNullOrEmpty()) return core.say("There is nothing to paste")
        bottom()
        if ('\n' in text.trim() && core.burrow.habits().confirmPaste) pasting = text else terminal.paste(text)
    }

    fun put(text: String) {
        bottom()
        terminal.paste(text)
    }

    override fun resized(cols: Int, rows: Int) {
        core.sessions.size = cols to rows
        terminal.resize(cols.toUShort(), rows.toUShort())
        session.refresh()
    }

    override fun scrollTo(back: Int) {
        terminal.scrollTo(back.toUInt())
        session.refresh()
    }

    override fun wheel(up: Boolean, times: Int, column: Int, row: Int) = terminal.wheel(up, times.toUInt(), column.toUInt(), row.toUInt())

    override fun tapped(column: Int, row: Int) {
        val link = terminal.linkAt(row.toUInt(), column.toUInt())
        when {
            link != null -> tappedLink = link
            terminal.click(column.toUInt(), row.toUInt()) -> Unit
            else -> view?.showKeyboard()
        }
    }

    override fun wordAt(spot: Spot): Selection = terminal.wordAt(spot).let { Selection(it[0], it[1]) }

    override fun selected(selection: Selection?) {
        this.selection = selection
    }

    override fun zoomed(size: Float) = core.prefs.change { it.copy(fontSize = size) }

    fun text(): String = selection?.let { terminal.textOf(it.from, it.to) }.orEmpty()
}

@Composable
fun TerminalPage(id: Long) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val all by core.sessions.all.collectAsStateWithLifecycle()
    val session = all.find { it.id == id }
    if (session == null) {
        LaunchedEffect(id) { nav.back() }
        return
    }
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val host = hosts.find { it.id == session.hostId } ?: return
    HostColors(host) { TerminalRoom(session, host, all) }
}

@Composable
private fun TerminalRoom(session: Session, host: HostItem, all: List<Session>) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val choices by core.prefs.choices.collectAsStateWithLifecycle()
    val palette = paletteOf(choices.palette)
    val back = Color(palette.back)
    val fore = Color(palette.fore)
    val desk = remember(session) { Desk(session, core) }
    val screen by session.screen.collectAsStateWithLifecycle()
    val link by session.link.collectAsStateWithLifecycle()
    val suggestion by session.suggestion.collectAsStateWithLifecycle()
    val ports by session.ports.collectAsStateWithLifecycle()
    var searching by rememberSaveable(session.id) { mutableStateOf(false) }
    var find by remember(session) { mutableStateOf("") }
    var matches by remember(session) { mutableStateOf<List<Match>>(emptyList()) }
    var current by remember(session) { mutableStateOf<Match?>(null) }
    var sheet by remember(session) { mutableStateOf<String?>(null) }
    val root = LocalView.current
    val light = MaterialTheme.colorScheme.surface.let { (it.red + it.green + it.blue) > 1.5f }
    val paletteLight = (back.red + back.green + back.blue) > 1.5f

    androidx.compose.runtime.DisposableEffect(paletteLight, light) {
        val window = root.context.window()
        val bars = window?.let { WindowCompat.getInsetsController(it, root) }
        bars?.isAppearanceLightStatusBars = paletteLight
        bars?.isAppearanceLightNavigationBars = paletteLight
        onDispose {
            bars?.isAppearanceLightStatusBars = light
            bars?.isAppearanceLightNavigationBars = light
        }
    }

    val greeted = rememberSaveable(session.id) { mutableStateOf(false) }
    val greet = rememberNotify { desk.view?.showKeyboard() }
    LaunchedEffect(link) {
        if (link != Link.Connected || greeted.value) return@LaunchedEffect
        greeted.value = true
        if (choices.askedNotices) {
            desk.view?.showKeyboard()
        } else {
            core.prefs.change { it.copy(askedNotices = true) }
            greet()
        }
    }

    LaunchedEffect(find, searching) {
        if (!searching || find.isEmpty()) {
            matches = emptyList()
            current = null
        } else {
            delay(120)
            matches = withContext(Dispatchers.Default) { session.terminal.find(find) }
            current = matches.lastOrNull()
        }
    }
    LaunchedEffect(current) {
        val hit = current ?: return@LaunchedEffect
        val s = session.screen.value ?: return@LaunchedEffect
        val row = hit.line - s.firstLine
        if (row !in 0 until s.rows) {
            val top = s.firstLine + s.back
            desk.scrollTo((top - hit.line + s.rows / 2).toInt().coerceIn(0, s.history))
        }
    }
    BackHandler(desk.selection != null || searching) {
        desk.selection = null
        searching = false
    }

    Column(Modifier.fillMaxSize().background(back).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        TopRow(session, host, all, fore, searching, onSearch = { searching = !searching }, onMore = { sheet = "more" })
        AnimatedVisibility(searching) {
            Finding(find, { find = it }, matches, current, fore) { current = it }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { context ->
                    TerminalView(context, desk).apply {
                        val side = (6 * resources.displayMetrics.density).toInt()
                        setPadding(side, side / 2, side, side / 2)
                        requestFocus()
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    desk.view = view
                    view.palette = palette
                    view.plainKeyboard = choices.plainKeyboard
                    view.touch = choices.touch
                    view.searching = searching || link is Link.Closed
                    view.keepScreenOn = link == Link.Connected
                    view.setFont(choices.fontSize)
                    view.screen = screen
                    view.selection = desk.selection
                    view.matches = matches
                    view.current = current
                },
            )
            Overlay(session, host, link, screen?.back ?: 0, desk)
        }
        ports.lastOrNull()?.let { port ->
            Offer("Something started on port $port", "Open it here", fore, onNo = { session.forgetPort(port) }) {
                session.forgetPort(port)
                core.act { nav.web(core.burrow.openPort(host.id, port.toUShort())) }
            }
        }
        suggestion?.takeIf { desk.selection == null && it.isNotEmpty() }?.let { rest ->
            Surface(
                onClick = rememberFeel().tap { desk.type(rest, null) },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).widthIn(max = 480.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sign(R.drawable.ic_arrow_right, "Finish the command", size = 16.dp)
                    Text(session.terminal.typedCommand().orEmpty() + rest, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono))
                }
            }
        }
        Box {
            KeyRows(desk, palette, onSnippets = { sheet = "snippets" }, onHistory = { sheet = "history" })
            if (desk.selection != null) Surface(Modifier.matchParentSize(), color = back) { SelectionBar(desk) }
        }
    }

    Sheets(sheet, session, host, desk, { sheet = it })
    desk.risky?.let { risks ->
        Confirm(
            Ask("Run this on ${host.name}?", (listOfNotNull(session.terminal.typedCommand()) + risks).joinToString("\n\n"), "Run it") {
                desk.risky = null
                desk.send(TermKey.ENTER)
            },
        ) { desk.risky = null }
    }
    desk.pasting?.let { text ->
        Confirm(Ask("Paste ${text.trim().lines().size} lines?", text.take(1500), "Paste", bad = false) { desk.put(text) }) { desk.pasting = null }
    }
    desk.tappedLink?.let { address ->
        val port = session.terminal.localPortOf(address)
        Sheet(address, { desk.tappedLink = null }) {
            Acts(
                listOfNotNull(
                    port?.let {
                        Act(R.drawable.ic_tunnel, "Open through a tunnel", "Port $it on ${host.name}, shown in the browser of this phone") {
                            core.act { nav.web(core.burrow.openPort(host.id, it)) }
                        }
                    },
                    Act(R.drawable.ic_globe, "Open in the browser") { nav.web(address) },
                    Act(R.drawable.ic_copy, "Copy the address") { nav.copy(address) },
                ),
            ) { desk.tappedLink = null }
        }
    }
}

fun android.content.Context.window(): android.view.Window? = when (this) {
    is android.app.Activity -> window
    is android.content.ContextWrapper -> baseContext.window()
    else -> null
}

@Composable
private fun TopRow(session: Session, host: HostItem, all: List<Session>, fore: Color, searching: Boolean, onSearch: () -> Unit, onMore: () -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fore) {
            BackButton { nav.back() }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                all.forEach { s ->
                    val h = hosts.find { it.id == s.hostId } ?: return@forEach
                    val link by s.link.collectAsStateWithLifecycle()
                    val mood = if (link is Link.Closed) Mood.Trouble else Mood.Idle
                    if (s.id == session.id) {
                        val tint = hostTint(host)
                        Surface(shape = CircleShape, color = tint.soft, contentColor = tint.onSoft) {
                            Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Token(h, 28.dp, mood = mood)
                                Text(h.name, Modifier.widthIn(max = 150.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                if (s.keep != null) Sign(R.drawable.ic_record, "Keeps running on the server", size = 14.dp)
                            }
                        }
                    } else {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).semantics {
                                contentDescription = "Switch to ${h.name}"
                                role = Role.Tab
                            }.tap { nav.swap(TerminalPlace(s.id)) },
                            contentAlignment = Alignment.Center,
                        ) { Token(h, 30.dp, mood = mood) }
                    }
                }
                Tap(R.drawable.ic_plus, "New terminal on ${host.name}") { nav.terminal(host.id, fresh = true) }
            }
            Tap(if (searching) R.drawable.ic_x else R.drawable.ic_search, if (searching) "Close search" else "Search", onClick = onSearch)
            Tap(R.drawable.ic_dots, "More", onClick = onMore)
        }
    }
}

private fun Modifier.tap(run: () -> Unit): Modifier = this.then(
    Modifier.semantics {
        onClick {
            run()
            true
        }
    }.pointerInput(run) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var up = awaitPointerEvent()
            while (up.changes.any { it.pressed }) up = awaitPointerEvent()
            if (up.changes.none { it.isConsumed } && (up.changes.first().position - down.position).getDistance() < 24f) run()
        }
    },
)

@Composable
private fun Finding(text: String, onText: (String) -> Unit, matches: List<Match>, current: Match?, fore: Color, onGo: (Match) -> Unit) {
    val at = matches.indexOf(current)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(
            if (text.isEmpty()) "Search in this terminal" else if (matches.isEmpty()) "Nothing found" else "${at + 1} of ${matches.size}",
            text,
            onText,
            Modifier.weight(1f),
            action = ImeAction.Search,
            onDone = { if (matches.isNotEmpty()) onGo(matches[(at - 1).mod(matches.size)]) },
        )
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fore) {
            Tap(R.drawable.ic_arrow_up, "Earlier", enabled = matches.isNotEmpty()) { onGo(matches[(at - 1).mod(matches.size)]) }
            Tap(R.drawable.ic_arrow_down, "Later", enabled = matches.isNotEmpty()) { onGo(matches[(at + 1).mod(matches.size)]) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Overlay(session: Session, host: HostItem, link: Link, back: Int, desk: Desk) {
    val core = LocalCore.current
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(back > 0 && desk.selection == null, Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
        Surface(onClick = rememberFeel().tap { desk.scrollTo(0) }, shape = MaterialTheme.shapes.large, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Sign(R.drawable.ic_arrow_down, "To the newest line") }
        }
    }
    when (link) {
        Link.Connecting -> Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), shape = CircleShape, color = colors.surfaceContainerHigh) {
            Row(Modifier.padding(start = 8.dp, end = 18.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoadingIndicator(Modifier.size(32.dp))
                Text("Connecting to ${host.name}", style = MaterialTheme.typography.titleSmall)
            }
        }
        is Link.Closed -> if (link.why.startsWith("Login refused") || link.why.startsWith("No way to log in")) Entry(session, host, Modifier.align(Alignment.BottomCenter)) else {
            val nav = LocalNav.current
            val clean = link.why.isEmpty()
            var tips by remember(link) { mutableStateOf<List<Tip>>(if (clean) emptyList() else core.burrow.tipsFor(host.id, link.why)) }
            LaunchedEffect(link) { if (!clean && tips.isEmpty()) runCatching { core.burrow.diagnose(host.id) }.onSuccess { if (it.isNotEmpty()) tips = it } }
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), color = colors.surfaceContainer) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (clean) "Disconnected" else "The connection ended", style = MaterialTheme.typography.headlineSmall)
                    if (!clean) Text(link.why, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    Tips(host, tips.take(2))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Big("Close", Modifier.weight(1f), tonal = true) {
                            nav.back()
                            core.sessions.close(session)
                        }
                        Big("Reconnect", Modifier.weight(1.4f), R.drawable.ic_refresh) { core.act { session.terminal.reconnect() } }
                    }
                }
            }
        }
        Link.Connected -> Unit
    }
}

@Composable
private fun Entry(session: Session, host: HostItem, modifier: Modifier) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val colors = MaterialTheme.colorScheme
    var password by remember { mutableStateOf("") }
    fun enter() {
        if (password.isEmpty()) return
        core.act {
            core.burrow.setPassword(host.id, password)
            session.terminal.reconnect()
        }
    }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), color = colors.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (host.hasPassword) "The server said no" else "What is the password?", style = MaterialTheme.typography.headlineSmall)
            Text(
                if (host.hasPassword) "The saved password or key does not work for ${host.username} on ${host.name}. Type the right password, or check the user and the key." else "For ${host.username} on ${host.name}. Burrow keeps it encrypted on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Field("Password", password, { password = it }, secret = true, action = ImeAction.Go, onDone = ::enter)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Big("Edit server", Modifier.weight(1f), tonal = true) { nav.go(EditHostPlace(host.id)) }
                Big("Connect", Modifier.weight(1f), enabled = password.isNotEmpty()) { enter() }
            }
        }
    }
}

@Composable
private fun Offer(text: String, yes: String, fore: Color, onNo: () -> Unit, onYes: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = fore, style = MaterialTheme.typography.bodyMedium)
        TextButton(onYes) { Text(yes) }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fore) { Tap(R.drawable.ic_x, "No, thanks", onClick = onNo) }
    }
}


@Composable
private fun SelectionBar(desk: Desk) {
    val nav = LocalNav.current
    Bottom {
        Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Big("Copy", Modifier.weight(1f), R.drawable.ic_copy) {
                nav.copy(desk.text())
                desk.selection = null
            }
            Big("Share", Modifier.weight(1f), R.drawable.ic_share, tonal = true) { nav.share(desk.text()) }
            Big("Type", Modifier.weight(1f), R.drawable.ic_paste, tonal = true) { desk.put(desk.text()) }
        }
    }
}

@Composable
private fun Bottom(content: @Composable () -> Unit) {
    val insets = WindowInsets.ime.union(WindowInsets.navigationBars)
    Box(Modifier.windowInsetsPadding(insets).consumeWindowInsets(insets)) { content() }
}

@Composable
private fun KeyRows(desk: Desk, palette: Palette, onSnippets: () -> Unit, onHistory: () -> Unit) {
    val nav = LocalNav.current
    var wide by rememberSaveable { mutableStateOf(false) }
    val look = KeyLook(androidx.compose.ui.graphics.lerp(Color(palette.back), Color(palette.fore), 0.13f), Color(palette.fore))
    Bottom {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AnimatedVisibility(wide) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KeyLine { (1..6).forEach { n -> KeyCap("F$n", look, Modifier.weight(1f)) { desk.press(TermKey.entries[TermKey.F1.ordinal + n - 1]) } } }
                    KeyLine { (7..12).forEach { n -> KeyCap("F$n", look, Modifier.weight(1f)) { desk.press(TermKey.entries[TermKey.F1.ordinal + n - 1]) } } }
                    KeyLine {
                        KeyCap("Home", look, Modifier.weight(1f)) { desk.press(TermKey.HOME) }
                        KeyCap("End", look, Modifier.weight(1f)) { desk.press(TermKey.END) }
                        KeyCap("PgUp", look, Modifier.weight(1f), again = true) { desk.press(TermKey.PAGE_UP) }
                        KeyCap("PgDn", look, Modifier.weight(1f), again = true) { desk.press(TermKey.PAGE_DOWN) }
                        KeyCap("Del", look, Modifier.weight(1f), again = true) { desk.press(TermKey.DELETE) }
                        KeyCap("Ins", look, Modifier.weight(1f)) { desk.press(TermKey.INSERT) }
                    }
                    KeyLine { "{}[]()<>".forEach { c -> KeyCap("$c", look, Modifier.weight(1f)) { desk.type("$c", null) } } }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KeyLine {
                        KeyCap("Esc", look, Modifier.weight(1.1f)) { desk.press(TermKey.ESCAPE) }
                        KeyCap("/", look, Modifier.weight(1f)) { desk.type("/", null) }
                        KeyCap("|", look, Modifier.weight(1f)) { desk.type("|", null) }
                        KeyCap("-", look, Modifier.weight(1f)) { desk.type("-", null) }
                        KeyCap("~", look, Modifier.weight(1f)) { desk.type("~", null) }
                        KeyIcon(R.drawable.ic_code, "Snippets", look, Modifier.weight(1f), onSnippets)
                        KeyIcon(R.drawable.ic_clock, "Earlier commands", look, Modifier.weight(1f), onHistory)
                    }
                    KeyLine {
                        KeyCap("Tab", look, Modifier.weight(1.1f)) { desk.press(TermKey.TAB) }
                        StickCap("Ctrl", desk.ctrl, look, Modifier.weight(1.5f)) { desk.ctrl = it }
                        StickCap("Alt", desk.alt, look, Modifier.weight(1.5f)) { desk.alt = it }
                        KeyIcon(R.drawable.ic_paste, "Paste", look, Modifier.weight(1f)) { desk.paste(nav.clipboard()) }
                        KeyIcon(if (wide) R.drawable.ic_caret_down else R.drawable.ic_dots, if (wide) "Fewer keys" else "More keys", look, Modifier.weight(1f)) { wide = !wide }
                    }
                }
                Pad(look) { desk.press(it) }
            }
        }
    }
}

private class KeyLook(val fill: Color, val on: Color)

@Composable
private fun KeyLine(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable
private fun Modifier.key(label: String, again: Boolean, onDown: (Boolean) -> Unit, press: () -> Unit): Modifier {
    val view = LocalView.current
    val core = LocalCore.current
    val now by rememberUpdatedState(press)
    return semantics {
        contentDescription = label
        role = Role.Button
        onClick {
            now()
            true
        }
    }.pointerInput(again) {
        awaitEachGesture {
            awaitFirstDown().consume()
            onDown(true)
            if (core.prefs.choices.value.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            now()
            var wait = 380L
            while (true) {
                val event = if (again) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()
                if (event == null) {
                    now()
                    wait = 55L
                } else {
                    event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
            }
            onDown(false)
        }
    }
}

@Composable
private fun Cap(label: String, look: KeyLook, modifier: Modifier, again: Boolean = false, fill: Color? = null, press: () -> Unit, content: @Composable () -> Unit) {
    var down by remember { mutableStateOf(false) }
    val round by androidx.compose.animation.core.animateDpAsState(if (down) 22.dp else 13.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "key")
    val base = fill ?: look.fill
    Box(
        modifier.height(42.dp).clip(RoundedCornerShape(round.coerceAtLeast(0.dp)))
            .background(if (down) androidx.compose.ui.graphics.lerp(base, look.on, 0.18f) else base)
            .key(label, again, { down = it }, press),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun KeyCap(label: String, look: KeyLook, modifier: Modifier = Modifier, again: Boolean = false, press: () -> Unit) =
    Cap(label, look, modifier, again, press = press) { Text(label, color = look.on, maxLines = 1, style = MaterialTheme.typography.labelLarge) }

@Composable
private fun KeyIcon(icon: Int, label: String, look: KeyLook, modifier: Modifier = Modifier, press: () -> Unit) =
    Cap(label, look, modifier, press = press) { Sign(icon, size = 19.dp, tint = look.on) }

@Composable
private fun StickCap(label: String, stick: Stick, look: KeyLook, modifier: Modifier, onStick: (Stick) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill = when (stick) {
        Stick.Off -> look.fill
        Stick.Once -> colors.primaryContainer
        Stick.Locked -> colors.primary
    }
    val on = when (stick) {
        Stick.Off -> look.on
        Stick.Once -> colors.onPrimaryContainer
        Stick.Locked -> colors.onPrimary
    }
    Cap(
        when (stick) {
            Stick.Off -> label
            Stick.Once -> "$label, for the next key"
            Stick.Locked -> "$label, held"
        },
        look,
        modifier,
        fill = fill,
        press = { onStick(Stick.entries[(stick.ordinal + 1) % 3]) },
    ) { Text(label, color = on, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun Pad(look: KeyLook, press: (TermKey) -> Unit) {
    val view = LocalView.current
    val core = LocalCore.current
    var lit by remember { mutableStateOf<TermKey?>(null) }
    val colors = MaterialTheme.colorScheme
    val now by rememberUpdatedState(press)

    fun aim(at: Offset, w: Float, h: Float): TermKey {
        val x = at.x / w - 0.5f
        val y = at.y / h - 0.5f
        return if (abs(x) > abs(y)) (if (x < 0) TermKey.LEFT else TermKey.RIGHT) else (if (y < 0) TermKey.UP else TermKey.DOWN)
    }
    Box(
        Modifier.size(90.dp).clip(CircleShape).background(look.fill).semantics {
            contentDescription = "Arrow keys"
            customActions = listOf(TermKey.UP, TermKey.DOWN, TermKey.LEFT, TermKey.RIGHT).map {
                androidx.compose.ui.semantics.CustomAccessibilityAction(it.name.lowercase().replaceFirstChar(Char::uppercase)) {
                    now(it)
                    true
                }
            }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                fun hit(key: TermKey) {
                    lit = key
                    if (core.prefs.choices.value.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    now(key)
                }
                var key = aim(first.position, size.width.toFloat(), size.height.toFloat())
                hit(key)
                var wait = 340L
                while (true) {
                    val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
                    if (event == null) {
                        now(key)
                        wait = 60L
                        continue
                    }
                    val change = event.changes.first()
                    change.consume()
                    if (!change.pressed) break
                    val next = aim(change.position, size.width.toFloat(), size.height.toFloat())
                    if (next != key) {
                        key = next
                        hit(key)
                        wait = 340L
                    }
                }
                lit = null
            }
        },
    ) {
        val arrows = listOf(TermKey.UP to Alignment.TopCenter, TermKey.DOWN to Alignment.BottomCenter, TermKey.LEFT to Alignment.CenterStart, TermKey.RIGHT to Alignment.CenterEnd)
        arrows.forEach { (key, place) ->
            val icon = when (key) {
                TermKey.UP -> R.drawable.ic_arrow_up
                TermKey.DOWN -> R.drawable.ic_arrow_down
                TermKey.LEFT -> R.drawable.ic_arrow_left
                else -> R.drawable.ic_arrow_right
            }
            Sign(icon, modifier = Modifier.align(place).padding(9.dp), size = 18.dp, tint = if (lit == key) colors.primary else look.on)
        }
    }
}

@Composable
private fun Sheets(open: String?, session: Session, host: HostItem, desk: Desk, onOpen: (String?) -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val close = { onOpen(null) }
    when (open) {
        "more" -> {
            val folder = remember { session.terminal.folder() }
            val choices by core.prefs.choices.collectAsStateWithLifecycle()
            val recording = remember { session.terminal.isRecording() }
            Sheet(host.name, close) {
                Acts(
                    listOf(
                        Act(R.drawable.ic_folder, "Files", folder ?: "Browse and edit") { nav.go(FilesPlace(host.id, folder.orEmpty())) },
                        Act(R.drawable.ic_list_checks, "Commands you ran", "Copy the output of one of them") { onOpen("blocks") },
                        Act(R.drawable.ic_keyboard, if (choices.plainKeyboard) "Keyboard with suggestions" else "Keyboard without suggestions", if (choices.plainKeyboard) "For swipe typing and dictation" else "Every letter goes out at once") {
                            core.prefs.change { it.copy(plainKeyboard = !it.plainKeyboard) }
                        },
                        Act(R.drawable.ic_palette, "Colours and text size") { onOpen("look") },
                        Act(if (recording) R.drawable.ic_stop else R.drawable.ic_record_fill, if (recording) "Stop recording" else "Record this terminal") {
                            if (recording) {
                                session.terminal.stopRecording()
                                core.say("Saved in Tools, Recordings")
                            } else {
                                core.act("Recording") { session.terminal.startRecording() }
                            }
                        },
                        Act(R.drawable.ic_share, "Share the whole text") { nav.share(session.terminal.everything()) },
                        Act(R.drawable.ic_server, "Open the server page") { nav.go(HostPlace(host.id)) },
                        Act(R.drawable.ic_x_circle, "Disconnect", if (session.keep != null) "It keeps running on the server" else null, bad = true) {
                            nav.back()
                            core.sessions.close(session)
                        },
                    ).filterNot { it.title.startsWith("Commands") && session.terminal.blocks().isEmpty() },
                ) { onOpen(null) }
            }
        }
        "look" -> Sheet("Colours and text size", close) { TerminalLook() }
        "snippets" -> SnippetSheet(host.id, close) { command, run ->
            desk.put(command)
            if (run) desk.press(TermKey.ENTER)
        }
        "history" -> {
            var search by remember { mutableStateOf("") }
            val list = remember(search) { core.burrow.pastCommands(host.id, search).take(60) }
            Sheet("Earlier commands", close) {
                Field("Search", search, { search = it }, mono = true)
                if (list.isEmpty()) Hint(if (search.isEmpty()) "Commands you type on this server will be here." else "Nothing like that.")
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    list.forEachIndexed { i, c ->
                        Line(c, i, list.size, mono = true, container = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            close()
                            desk.put(c)
                        }
                    }
                }
            }
        }
        "blocks" -> {
            val blocks: List<CommandBlock> = remember { session.terminal.blocks().asReversed().take(50) }
            Sheet("Commands you ran", close) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    blocks.forEachIndexed { i, b ->
                        Line(
                            b.command.ifBlank { "Command" },
                            i,
                            blocks.size,
                            sub = b.summary,
                            mono = true,
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            lead = { Dot(if (b.running) MaterialTheme.colorScheme.primary else if (b.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary) },
                            trail = { Tap(R.drawable.ic_copy, "Copy the output") { nav.copy(session.terminal.outputOf(b.line)) } },
                        ) {
                            close()
                            val s = session.screen.value
                            if (s != null) desk.scrollTo((s.firstLine + s.back - b.line).toInt().coerceIn(0, s.history))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TerminalLook() {
    val core = LocalCore.current
    val choices by core.prefs.choices.collectAsStateWithLifecycle()
    Text("Text size ${"%.0f".format(choices.fontSize)}", style = MaterialTheme.typography.titleSmall)
    val feel = rememberFeel()
    val size = remember { SliderState(choices.fontSize, trackRange = 7f..28f) }
    Slider(size, onValueChange = { v ->
        if (v.roundToInt() != size.value.roundToInt()) feel(Touch.Step)
        size.value = v
        core.prefs.change { it.copy(fontSize = v) }
    })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        io.github.panperyskop.burrow.terminal.Palettes.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { p ->
                    val on = p.name == choices.palette
                    Surface(
                        onClick = {
                            if (!on) feel(Touch.Pick)
                            core.prefs.change { it.copy(palette = p.name) }
                        },
                        modifier = Modifier.weight(1f),
                        shape = if (on) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium,
                        color = Color(p.back),
                        contentColor = Color(p.fore),
                        border = if (on) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..6).forEach { Dot(Color(p.colors[it]), size = 11.dp) } }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun KeptPage(hostId: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var ask by remember { mutableStateOf<Ask?>(null) }
    val load = rememberLoad("kept/$hostId") { core.burrow.keptTerminals(hostId) }
    Page("Kept terminals", { nav.back() }, subtitle = host.name, refreshing = load.busy, onRefresh = load::reload, bottom = { BusyBar(doing) }) {
        loaded(load, "Looking for terminals on ${host.name}") { list ->
            if (list.isEmpty()) {
                item {
                    Empty(R.drawable.ic_terminal, "None yet", "A kept terminal goes on working on the server when the phone loses signal or Burrow closes. You can come back to it from the computer too.") {
                        Big("Start one") { nav.terminal(hostId, keep = "") }
                    }
                }
            }
            items(list.size) { i ->
                val t = list[i]
                Line(
                    t.command.ifEmpty { t.name },
                    i,
                    list.size,
                    sub = listOf(t.created, if (t.attached) "open somewhere now" else "").filter { it.isNotEmpty() }.joinToString(", "),
                    lead = { Sign(R.drawable.ic_terminal) },
                    trail = {
                        Tap(R.drawable.ic_trash, "End it") {
                            ask = Ask("End this terminal?", "Whatever runs in it will be stopped.", "End it") {
                                doing.run("Ending it") {
                                    core.burrow.endKeptTerminal(hostId, t.name)
                                    load.reload()
                                }
                            }
                        }
                    },
                ) { nav.terminal(hostId, keep = t.name) }
            }
        }
    }
    Confirm(ask) { ask = null }
}
