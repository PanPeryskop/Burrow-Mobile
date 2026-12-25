package io.github.panperyskop.burrow.ui

import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.FileItem
import io.github.panperyskop.burrow.core.Files
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.Saved
import io.github.panperyskop.burrow.core.Transfer
import io.github.panperyskop.burrow.core.joinPath
import io.github.panperyskop.burrow.core.parentPath
import io.github.panperyskop.burrow.core.sizeText
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.PhoneFiles
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.ui.theme.Mono
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Opened = ConcurrentHashMap<String, Files>()

private class Taken(val host: String, val paths: List<String>, val copy: Boolean)

private var taken by mutableStateOf<Taken?>(null)

suspend fun Core.files(host: String): Files {
    Opened[host]?.takeIf { it.isOpen() }?.let { return it }
    return burrow.openFiles(host).also { Opened[host] = it }
}

private val Texts = setOf(
    "txt", "md", "conf", "cfg", "ini", "env", "json", "yml", "yaml", "toml", "xml", "html", "css", "js", "ts", "jsx", "tsx", "py", "rb", "php", "go", "rs", "java",
    "kt", "c", "h", "cpp", "sh", "bash", "zsh", "sql", "log", "csv", "service", "timer", "lock", "properties", "gradle", "vue", "svelte", "lua", "pl", "patch", "diff", "pem", "pub",
)

private val Archives = listOf(".zip", ".tar", ".tar.gz", ".tgz", ".tar.xz", ".tar.bz2")

private fun icon(f: FileItem) = when {
    f.isDir -> R.drawable.ic_folder
    Archives.any { f.name.endsWith(it) } -> R.drawable.ic_zip
    f.name.substringAfterLast('.', "") in Texts || '.' !in f.name.drop(1) -> R.drawable.ic_file_text
    else -> R.drawable.ic_file
}

@Composable
fun FilesPage(hostId: String, start: String) = WithHost(hostId) { host -> FilesRoom(host, start) }

@Composable
private fun FilesRoom(host: HostItem, start: String) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val doing = rememberDoing()
    var path by rememberSaveable { mutableStateOf(start) }
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("name") }
    var picked by remember { mutableStateOf<FileItem?>(null) }
    var name by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var menu by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }

    LaunchedEffect(Unit) {
        if (path.isEmpty()) path = runCatching { withContext(Dispatchers.IO) { core.files(host.id).home() } }.getOrDefault("/")
    }
    val load = rememberLoad("files/${host.id}$path", auto = path.isNotEmpty()) { core.files(host.id).list(path) }

    fun change(label: String, done: String? = null, work: suspend (Files) -> Unit) = doing.run(label, done) {
        work(core.files(host.id))
        load.reload()
    }

    fun move(label: String, work: suspend (Files, Transfer) -> Unit) {
        val t = Transfer()
        transfer = t
        doing.run(label) {
            try {
                work(core.files(host.id), t)
            } finally {
                transfer = null
            }
        }
    }

    val upload = rememberPicker(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isEmpty()) return@rememberPicker
        move(if (list.size == 1) "Sending a file" else "Sending ${list.size} files") { files, t ->
            list.forEach { uri ->
                val local = PhoneFiles.bring(context, uri)
                files.upload(local.path, joinPath(path, local.name), t)
                local.parentFile?.deleteRecursively()
            }
            load.reload()
            core.say("Sent to $path")
        }
    }

    fun fetch(names: List<String>, after: (File) -> Unit) = move(if (names.size == 1) "Getting ${names[0]}" else "Getting ${names.size} items") { files, t ->
        names.forEach { n ->
            val local = File(PhoneFiles.room(context), n)
            files.download(joinPath(path, n), local.path, t)
            after(local)
        }
    }

    fun keep(names: List<String>) = fetch(names) {
        PhoneFiles.keep(context, it)
        it.parentFile?.deleteRecursively()
        core.say("Saved in Downloads, Burrow")
    }

    fun open(f: FileItem) {
        when {
            chosen.isNotEmpty() -> chosen = if (f.name in chosen) chosen - f.name else chosen + f.name
            f.isDir -> path = joinPath(path, f.name)
            icon(f) == R.drawable.ic_file_text && f.size < 2_000_000u -> nav.go(TextPlace(host.id, joinPath(path, f.name)))
            else -> picked = f
        }
    }

    BackHandler(chosen.isNotEmpty() || (path != "/" && path != start && path.isNotEmpty() && load.value != null && nested(path))) {
        if (chosen.isNotEmpty()) chosen = emptyList() else path = parentPath(path)
    }

    val order: Comparator<FileItem> = when (sort) {
        "new" -> compareByDescending { it.modified }
        "big" -> compareByDescending { it.size }
        else -> compareBy { it.name.lowercase() }
    }

    Page(
        title = if (chosen.isEmpty()) path.trimEnd('/').substringAfterLast('/').ifEmpty { if (path.isEmpty()) "Files" else "/" } else "${chosen.size} chosen",
        onBack = { if (chosen.isNotEmpty()) chosen = emptyList() else nav.back() },
        actions = {
            Tap(R.drawable.ic_sort, "Sort and filter") { menu = true }
        },
        refreshing = load.busy && load.value != null,
        onRefresh = load::reload,
        bottom = { Column { Progress(doing, transfer) } },
        floating = {
            if (chosen.isNotEmpty()) {
                HorizontalFloatingToolbar(expanded = true) {
                    Tap(R.drawable.ic_download, "Save to phone") { keep(chosen); chosen = emptyList() }
                    Tap(R.drawable.ic_copy, "Copy") { taken = Taken(host.id, chosen.map { joinPath(path, it) }, true); chosen = emptyList() }
                    Tap(R.drawable.ic_arrow_right, "Move") { taken = Taken(host.id, chosen.map { joinPath(path, it) }, false); chosen = emptyList() }
                    Tap(R.drawable.ic_zip, "Compress") { name = "zip" }
                    Tap(R.drawable.ic_trash, "Delete") {
                        val names = chosen
                        ask = Ask("Delete ${names.size} items?", names.joinToString("\n") + "\n\nThis cannot be undone.", "Delete") {
                            chosen = emptyList()
                            change("Deleting", "Deleted") { files -> files.delete(names.map { joinPath(path, it) }) }
                        }
                    }
                }
            } else {
                AddButton("Add") { name = "add" }
            }
        },
    ) {
        item(key = "path") { Trail(path) { path = it } }
        taken?.takeIf { it.host == host.id }?.let { t ->
            item(key = "taken") {
                Card(color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(if (t.copy) "${t.paths.size} to copy" else "${t.paths.size} to move", style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton({ taken = null }) { Text("Cancel") }
                        Spacer(Modifier.weight(1f))
                        TextButton({
                            taken = null
                            change(if (t.copy) "Copying" else "Moving") { it.place(t.paths, path, t.copy) }
                        }) { Text("Put them here") }
                    }
                }
            }
        }
        loaded(load, "Opening files") { all ->
            val list = all.filter { hidden || !it.name.startsWith(".") }.sortedWith(compareByDescending<FileItem> { it.isDir }.then(order))
            if (list.isEmpty()) item { Hint(if (all.isEmpty()) "This folder is empty." else "Only hidden files here. Show them from the sort menu.") }
            items(list.size, key = { list[it].name }) { i ->
                val f = list[i]
                val on = f.name in chosen
                val colors = MaterialTheme.colorScheme
                Line(
                    f.name,
                    i,
                    list.size,
                    sub = if (f.isDir) f.modified else "${sizeText(f.size)}, ${f.modified}",
                    lead = { Sign(if (on) R.drawable.ic_check_circle else icon(f), tint = if (f.isDir || on) colors.primary else colors.onSurfaceVariant) },
                    trail = { Tap(R.drawable.ic_dots, "More for ${f.name}") { picked = f } },
                    container = if (on) colors.primaryContainer else androidx.compose.ui.graphics.Color.Unspecified,
                    onLong = { chosen = if (on) chosen - f.name else chosen + f.name },
                ) { open(f) }
            }
        }
    }

    picked?.let { f ->
        val whole = joinPath(path, f.name)
        Sheet(f.name, { picked = null }) {
            Hint(listOf(f.permissions, f.modified, if (f.isDir) "" else sizeText(f.size)).filter { it.isNotEmpty() }.joinToString(", "))
            Acts(
                listOfNotNull(
                    if (!f.isDir) Act(R.drawable.ic_file_text, "Edit as text") { nav.go(TextPlace(host.id, whole)) } else null,
                    if (!f.isDir) Act(R.drawable.ic_eye, "Open in another app") { fetch(listOf(f.name)) { PhoneFiles.share(context, it, view = true) } } else null,
                    Act(R.drawable.ic_download, "Save to this phone", "To Downloads, Burrow") { keep(listOf(f.name)) },
                    if (!f.isDir) Act(R.drawable.ic_share, "Share") { fetch(listOf(f.name)) { PhoneFiles.share(context, it) } } else null,
                    if (Archives.any { f.name.endsWith(it) }) Act(R.drawable.ic_zip, "Unpack here") { change("Unpacking") { files -> core.say("Unpacked to ${files.extract(path, f.name)}") } } else null,
                    Act(R.drawable.ic_edit, "Rename") { name = "rename:${f.name}" },
                    Act(R.drawable.ic_lock, "Permissions", f.mode) { name = "mode:${f.mode}:${f.name}" },
                    Act(R.drawable.ic_copy, "Copy the path") { nav.copy(whole) },
                    Act(R.drawable.ic_trash, "Delete", bad = true) {
                        ask = Ask("Delete ${f.name}?", if (f.isDir) "The folder goes with everything in it. This cannot be undone." else "This cannot be undone.", "Delete") {
                            change("Deleting", "Deleted") { it.delete(listOf(whole)) }
                        }
                    },
                ),
            ) { picked = null }
        }
    }
    val what = name
    when {
        what == null -> Unit
        what == "add" -> Sheet("Add to this folder", { name = null }) {
            Acts(
                listOf(
                    Act(R.drawable.ic_upload, "Files from this phone") {
                        name = null
                        upload(arrayOf("*/*"))
                    },
                    Act(R.drawable.ic_folder_plus, "New folder") { name = "folder" },
                    Act(R.drawable.ic_file_plus, "New file") { name = "file" },
                ),
            )
        }
        what == "folder" -> NameDialog("New folder", "", "Create", { name = null }) { n -> change("Creating") { it.makeFolder(path, n) } }
        what == "file" -> NameDialog("New file", "", "Create", { name = null }) { n -> change("Creating") { it.makeFile(path, n) } }
        what == "zip" -> NameDialog("Compress to", "archive.zip", "Compress", { name = null }) { n ->
            val names = chosen
            chosen = emptyList()
            change("Compressing", "Done") { it.compress(path, names, n, n.endsWith(".zip")) }
        }
        what.startsWith("rename:") -> what.removePrefix("rename:").let { old -> NameDialog("Rename", old, "Rename", { name = null }) { n -> change("Renaming") { it.rename(path, old, n) } } }
        what.startsWith("mode:") -> what.split(':', limit = 3).let { (_, mode, file) ->
            NameDialog("Permissions of $file", mode, "Save", { name = null }, label = "Like 644 or 755", mono = true) { n -> change("Saving") { it.setMode(joinPath(path, file), n) } }
        }
    }
    if (menu) {
        Sheet("Sort and filter", { menu = false }) {
            Choice(listOf("name" to "By name", "new" to "Newest", "big" to "Largest"), sort) { sort = it }
            Toggle("Show hidden files", hidden, 0, 1) { hidden = it }
            Big("Open a terminal", Modifier.fillMaxWidth(), R.drawable.ic_terminal, tonal = true) { nav.terminal(host.id) }
        }
    }
    Confirm(ask) { ask = null }
}

private fun nested(path: String) = path.count { it == '/' } > 1

@Composable
private fun Trail(path: String, onGo: (String) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onGo("/") }) { Text("/") }
        parts.forEachIndexed { i, p ->
            if (i > 0) Sign(R.drawable.ic_caret_right, size = 12.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ onGo("/" + parts.take(i + 1).joinToString("/")) }) { Text(p) }
        }
    }
}

@Composable
private fun Progress(doing: Doing, transfer: Transfer?) {
    if (transfer == null) return BusyBar(doing)
    var state by remember(transfer) { mutableStateOf(transfer.state()) }
    LaunchedEffect(transfer) {
        while (true) {
            state = transfer.state()
            delay(200)
        }
    }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(doing.label.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (state.total > 0u) "${sizeText(state.done)} of ${sizeText(state.total)}" else sizeText(state.done), style = MaterialTheme.typography.bodyMedium)
                TextButton({
                    transfer.cancel()
                    doing.stop()
                }) { Text("Stop") }
            }
            if (state.total > 0u) LinearWavyProgressIndicator({ (state.done.toDouble() / state.total.toDouble()).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth()) else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun TextPage(hostId: String, path: String) = WithHost(hostId) { host ->
    val core = LocalCore.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val doing = rememberDoing()
    val state = remember { TextFieldState() }
    var saved by remember { mutableStateOf<String?>(null) }
    var stamp by remember { mutableStateOf<UInt?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var wrap by rememberSaveable { mutableStateOf(false) }
    val changed = saved != null && saved != state.text.toString()

    fun read() = scope.launch {
        error = null
        runCatching { withContext(Dispatchers.IO) { core.files(hostId).readText(path) } }
            .onSuccess {
                state.edit { replace(0, length, it.text) }
                saved = it.text
                stamp = it.stamp
            }
            .onFailure { error = it.plain }
    }

    fun save(force: Boolean) {
        val text = state.text.toString()
        doing.run("Saving") {
            when (val answer = core.files(hostId).saveText(path, text, stamp, force)) {
                is Saved.Done -> {
                    stamp = answer.stamp
                    saved = text
                    core.say("Saved on ${host.name}")
                }
                Saved.ChangedOnServer -> ask = Ask("Someone changed this file", "It is different on the server than when you opened it. Your version would replace the other one.", "Replace it") { save(true) }
            }
        }
    }
    LaunchedEffect(Unit) { if (saved == null) read() }
    BackHandler(changed) { ask = Ask("Leave without saving?", "Your changes to ${path.substringAfterLast('/')} will be lost.", "Leave") { nav.back() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(path.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = { Text(parentPath(path), maxLines = 1, overflow = TextOverflow.StartEllipsis) },
                navigationIcon = { BackButton { if (changed) ask = Ask("Leave without saving?", "Your changes will be lost.", "Leave") { nav.back() } else nav.back() } },
                actions = {
                    Tap(R.drawable.ic_font, if (wrap) "Do not wrap lines" else "Wrap lines") { wrap = !wrap }
                    Tap(R.drawable.ic_save, "Save", enabled = changed && !doing.busy) { save(false) }
                },
            )
        },
        bottomBar = { BusyBar(doing) },
    ) { inside ->
        Column(Modifier.fillMaxSize().padding(inside).imePadding()) {
            error?.let { Trouble(it, Modifier.padding(16.dp)) { TextButton({ read() }) { Text("Try again") } } }
            if (saved == null && error == null) Waiting("Opening the file")
            if (saved != null) {
                val side = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
                BasicTextField(
                    state,
                    Modifier.weight(1f).fillMaxWidth().then(side).padding(horizontal = 16.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, color = MaterialTheme.colorScheme.onSurface),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false),
                    lineLimits = TextFieldLineLimits.MultiLine(),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
    Confirm(ask) { ask = null }
}
