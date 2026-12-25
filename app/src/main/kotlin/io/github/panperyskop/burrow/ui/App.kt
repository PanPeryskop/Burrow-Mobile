package io.github.panperyskop.burrow.ui

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.github.panperyskop.burrow.Errand
import io.github.panperyskop.burrow.MainActivity
import io.github.panperyskop.burrow.core.ServiceKind
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.data.Fingerprint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

enum class Tab { Servers, Open, Watch, Tools }

@Composable
fun App(errand: MutableStateFlow<Errand?>) {
    val core = LocalCore.current
    val door by core.gate.collectAsStateWithLifecycle()
    val choices by core.prefs.choices.collectAsStateWithLifecycle()
    var passed by rememberSaveable { mutableStateOf(!choices.lock) }
    var left by rememberSaveable { mutableLongStateOf(0L) }
    val places = rememberSaveableStateHolder()
    val feel = rememberFeel()
    val locked = remember { mutableStateOf(false) }
    LaunchedEffect(door) {
        if (door == Door.Open && locked.value) feel(Touch.Good)
        locked.value = door is Door.Password
    }
    var patience by rememberSaveable { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        val now = SystemClock.elapsedRealtime()
        left = if (passed) now else 0L
        patience = if (now - core.pickerOpened < 2_000) 120_000L else 0L
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val away = SystemClock.elapsedRealtime() - left
        if (choices.lock && left > 0 && (away < 0 || away >= maxOf(choices.lockAfter * 1000L, patience))) passed = false
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box {
            when {
                door == Door.Opening -> Unit
                door != Door.Open -> Gate(door)
                !passed && choices.lock -> {
                    val activity = LocalActivity.current
                    var turn by remember { mutableStateOf(0) }
                    LaunchedEffect(turn) { if (activity != null && (!Fingerprint.lockPossible(activity) || Fingerprint.owner(activity))) passed = true }
                    Locked { turn++ }
                }
                else -> places.SaveableStateProvider("rooms") { Rooms(errand) }
            }
            Messages(Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun Messages(modifier: Modifier) {
    val core = LocalCore.current
    val host = remember { SnackbarHostState() }
    val bad = remember { mutableStateOf(false) }
    val feel = rememberFeel()
    LaunchedEffect(Unit) {
        core.said.collect { note ->
            host.currentSnackbarData?.dismiss()
            bad.value = !note.good
            feel(if (note.good) Touch.Good else Touch.Bad)
            val long = note.text.length > 70 || !note.good
            val answer = host.showSnackbar(note.text, withDismissAction = long, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short)
            if (answer == SnackbarResult.Dismissed) bad.value = false
        }
    }
    SnackbarHost(host, modifier.imePadding().navigationBarsPadding().padding(bottom = 76.dp)) {
        val colors = MaterialTheme.colorScheme
        Snackbar(
            it,
            shape = MaterialTheme.shapes.large,
            containerColor = if (bad.value) colors.errorContainer else colors.inverseSurface,
            contentColor = if (bad.value) colors.onErrorContainer else colors.inverseOnSurface,
            dismissActionContentColor = if (bad.value) colors.onErrorContainer else colors.inverseOnSurface,
        )
    }
}

@Composable
private fun Rooms(errand: MutableStateFlow<Errand?>) {
    val core = LocalCore.current
    val context = LocalContext.current
    val stack = rememberNavBackStack(Home)
    val nav = remember(stack) { Nav(stack, context, core) }
    var tab by rememberSaveable { mutableStateOf(Tab.Servers) }
    val task by errand.collectAsStateWithLifecycle()

    LaunchedEffect(task) {
        val now = task ?: return@LaunchedEffect
        errand.value = null
        when (now.action) {
            MainActivity.OPEN -> {
                nav.home()
                tab = Tab.Open
            }
            MainActivity.WATCH -> {
                nav.home()
                tab = Tab.Watch
            }
            MainActivity.TERMINAL -> now.id?.let { id ->
                core.hosts.first { list -> list.any { it.id == id } }
                nav.home()
                nav.terminal(id)
            }
            MainActivity.HOST -> now.id?.let { id ->
                nav.home()
                nav.go(HostPlace(id))
            }
            MainActivity.PROBLEM -> {
                nav.home()
                tab = Tab.Watch
                core.problems.value.find { it.key == now.id }?.let { p ->
                    val service = p.service
                    val kind = p.serviceKind
                    val app = p.appId
                    val host = p.hostId
                    when {
                        app != null -> nav.go(AppPlace(app))
                        host != null && service != null && kind != null -> nav.go(LogsPlace(host, kind.name, service))
                        host != null -> nav.go(HostPlace(host))
                    }
                }
            }
            MainActivity.LINK -> now.id?.let { nav.go(EditHostPlace(quick = it.removePrefix("ssh://").trimEnd('/'))) }
        }
    }

    val link by core.link.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        link?.let {
            core.link.value = null
            nav.web(it)
        }
    }

    val hosts by core.hosts.collectAsStateWithLifecycle()
    var askedNetwork by rememberSaveable { mutableStateOf(false) }
    val network = rememberLocalNetwork { }
    LaunchedEffect(hosts) {
        if (!askedNetwork && hosts.any { nearby(it.address) }) {
            askedNetwork = true
            network()
        }
    }

    CompositionLocalProvider(LocalNav provides nav) {
        val move = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
        val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val zoom = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        NavDisplay(
            backStack = stack,
            onBack = { nav.back() },
            transitionSpec = { ContentTransform(slideInHorizontally(move) { it / 3 } + fadeIn(fade), fadeOut(fade) + scaleOut(zoom, 0.96f)) },
            popTransitionSpec = { ContentTransform(fadeIn(fade) + scaleIn(zoom, 0.96f), slideOutHorizontally(move) { it / 3 } + fadeOut(fade)) },
            predictivePopTransitionSpec = { ContentTransform(fadeIn(tween(200)) + scaleIn(tween(300), 0.94f), slideOutHorizontally(tween(300)) { it / 2 } + fadeOut(tween(200))) },
            entryProvider = entryProvider<NavKey> {
                entry<Home> { HomePage(tab) { tab = it } }
                entry<HostPlace> { HostPage(it.id) }
                entry<EditHostPlace> { EditHostPage(it) }
                entry<TerminalPlace> { TerminalPage(it.session) }
                entry<KeptPlace> { KeptPage(it.host) }
                entry<FilesPlace> { FilesPage(it.host, it.path) }
                entry<TextPlace> { TextPage(it.host, it.path) }
                entry<ServicesPlace> { ServicesPage(it.host) }
                entry<LogsPlace> { LogsPage(it.host, it.kind.takeIf(String::isNotEmpty)?.let(ServiceKind::valueOf), it.name) }
                entry<LogFilesPlace> { LogFilesPage(it.host) }
                entry<DockerPlace> { DockerPage(it.host) }
                entry<DiskPlace> { DiskPage(it.host) }
                entry<PlansPlace> { PlansPage(it.host) }
                entry<SecurityPlace> { SecurityPage(it.host) }
                entry<AccessPlace> { AccessPage(it.host) }
                entry<DatabasesPlace> { DatabasesPage(it.host) }
                entry<TablesPlace> { TablesPage(it) }
                entry<RowsPlace> { RowsPage(it) }
                entry<ScanPlace> { ScanPage(it.host) }
                entry<AppPlace> { AppPage(it.id) }
                entry<AppVariablesPlace> { AppVariablesPage(it.id) }
                entry<BackupsPlace> { BackupsPage(it.host) }
                entry<KeysPlace> { KeysPage() }
                entry<SnippetsPlace> { SnippetsPage() }
                entry<ManyPlace> { ManyPage() }
                entry<UpdatesPlace> { UpdatesPage() }
                entry<ScenariosPlace> { ScenariosPage() }
                entry<EditScenarioPlace> { EditScenarioPage(it.id) }
                entry<TunnelsPlace> { TunnelsPage() }
                entry<SyncPlace> { SyncPage() }
                entry<MovePlace> { MovePage() }
                entry<KnownPlace> { KnownPage() }
                entry<VisitsPlace> { VisitsPage() }
                entry<RecordingsPlace> { RecordingsPage() }
                entry<AlertsPlace> { AlertsPage() }
                entry<CertificatesPlace> { CertificatesPage() }
                entry<SettingsPlace> { SettingsPage() }
                entry<PasswordPlace> { PasswordPage() }
                entry<LicensesPlace> { LicensesPage() }
            },
        )
        Questions()
    }
}

fun nearby(address: String): Boolean {
    val parts = address.split('.').mapNotNull { it.toIntOrNull() }
    if (parts.size != 4) return address.endsWith(".local") || address.startsWith("fe80:") || '.' !in address && ':' !in address
    return parts[0] == 10 || parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31 || parts[0] == 169 && parts[1] == 254
}
