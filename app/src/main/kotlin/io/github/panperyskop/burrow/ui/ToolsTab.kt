package io.github.panperyskop.burrow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.BackupItem
import io.github.panperyskop.burrow.core.Blank
import io.github.panperyskop.burrow.core.CopyKind
import io.github.panperyskop.burrow.core.KeyItem
import io.github.panperyskop.burrow.core.Play
import io.github.panperyskop.burrow.core.SameAnswer
import io.github.panperyskop.burrow.core.ScenarioItem
import io.github.panperyskop.burrow.core.SnippetItem
import io.github.panperyskop.burrow.core.StepAnswer
import io.github.panperyskop.burrow.core.StepItem
import io.github.panperyskop.burrow.core.StepState
import io.github.panperyskop.burrow.core.Topic
import io.github.panperyskop.burrow.core.UpdateResult
import io.github.panperyskop.burrow.core.Watcher
import io.github.panperyskop.burrow.core.sizeText
import io.github.panperyskop.burrow.data.plain

@Composable
fun ToolsTab(inside: PaddingValues) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val keys by core.keys.collectAsStateWithLifecycle()
    val snippets by core.snippets.collectAsStateWithLifecycle()
    val sync by core.sync.collectAsStateWithLifecycle()
    fun many(n: Int, one: String, more: String, none: String) = if (n == 0) none else if (n == 1) "1 $one" else "$n $more"
    val work = listOf(
        Act(R.drawable.ic_code, "Snippets", many(snippets.size, "command", "commands", "Commands you type often")) { nav.go(SnippetsPlace) },
        Act(R.drawable.ic_lightning, "Run on many servers", "One command, all answers together") { nav.go(ManyPlace) },
        Act(R.drawable.ic_play, "Scenarios", "Several steps, each one checked") { nav.go(ScenariosPlace) },
        Act(R.drawable.ic_package, "Update servers", "Install system updates") { nav.go(UpdatesPlace) },
        Act(R.drawable.ic_save, "Backups", "Databases and folders, kept on this phone") { nav.go(BackupsPlace()) },
    )
    val own = listOf(
        Act(R.drawable.ic_key, "Keys", many(keys.size, "key", "keys", "Log in without a password")) { nav.go(KeysPlace) },
        Act(R.drawable.ic_clock, "Recent connections") { nav.go(VisitsPlace) },
        Act(R.drawable.ic_shield_check, "Known servers", "Whose identity you confirmed") { nav.go(KnownPlace) },
        Act(R.drawable.ic_record, "Recordings", "Terminals you recorded") { nav.go(RecordingsPlace) },
    )
    val app = listOf(
        Act(R.drawable.ic_sync, "Sync", if (sync.ready) "On" else "Same servers here and on your computers") { nav.go(SyncPlace) },
        Act(R.drawable.ic_file, "Export and import", "Move Burrow, or bring servers from OpenSSH") { nav.go(MovePlace) },
        Act(R.drawable.ic_gear, "Settings", "Look, lock, terminal, safety") { nav.go(SettingsPlace) },
    )
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = inside.calculateBottomPadding() + 20.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item { TabTitle("Tools") }
        for ((name, list) in listOf("Do" to work, "Yours" to own, "Burrow" to app)) {
            if (name != "Do") item { Heading(name) }
            items(list.size) { i -> Line(list[i].title, i, list.size, sub = list[i].sub, lead = { Sign(list[i].icon, tint = MaterialTheme.colorScheme.primary) }, onClick = list[i].run) }
        }
    }
}

@Composable
fun KeysPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val keys by core.keys.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<KeyItem?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var install by remember { mutableStateOf<KeyItem?>(null) }
    var rename by remember { mutableStateOf<KeyItem?>(null) }
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val doing = rememberDoing()
    Page("Keys", { nav.back() }, bottom = { BusyBar(doing) }, floating = { AddButton("Add a key") { adding = "choose" } }) {
        if (keys.isEmpty()) {
            item {
                Empty(R.drawable.ic_key, "No keys yet", "With a key you log in without typing a password. Burrow makes one and puts it on your servers for you.") {
                    Big("Make a key") { adding = "make" }
                }
            }
        }
        items(keys.size) { i ->
            val k = keys[i]
            Line(k.name, i, keys.size, sub = if (k.usedBy.isEmpty()) "Not used by any server" else "Used by ${k.usedBy.joinToString(", ")}", lead = { Sign(R.drawable.ic_key, tint = MaterialTheme.colorScheme.primary) }) { picked = k }
        }
    }
    when (adding) {
        "choose" -> Sheet("Add a key", { adding = null }) {
            Acts(listOf(Act(R.drawable.ic_plus, "Make a new key", "Ed25519, small and safe") { adding = "make" }, Act(R.drawable.ic_paste, "Paste a key I have", "OpenSSH or PEM") { adding = "paste" }))
        }
        "make" -> {
            var kind by remember { mutableStateOf("ed25519") }
            var name by remember { mutableStateOf("Phone") }
            Sheet("New key", { adding = null }) {
                Field("Name", name, { name = it }, words = true)
                Choice(listOf("ed25519" to "Ed25519", "rsa" to "RSA 4096"), kind) { kind = it }
                Hint(if (kind == "rsa") "For very old servers. Making it takes a moment." else "The best choice for nearly every server.")
                Big("Make the key", Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !doing.busy) {
                    adding = null
                    doing.run("Making the key", "The key is ready") { core.burrow.makeKey(name.trim(), kind) }
                }
            }
        }
        "paste" -> {
            var name by remember { mutableStateOf("") }
            var text by remember { mutableStateOf("") }
            var phrase by remember { mutableStateOf("") }
            Sheet("Paste a private key", { adding = null }) {
                Field("Name", name, { name = it }, words = true)
                Field("Private key", text, { text = it }, mono = true, lines = 5, placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----")
                Field("Passphrase", phrase, { phrase = it }, secret = true, hint = "Only if the key has one")
                Big("Save the key", Modifier.fillMaxWidth(), enabled = text.isNotBlank() && name.isNotBlank()) {
                    doing.run("Saving", "Saved") {
                        core.burrow.importKey(name.trim(), text, phrase)
                        adding = null
                    }
                }
            }
        }
    }
    picked?.let { k ->
        Sheet(k.name, { picked = null }) {
            Hint(k.fingerprint)
            Acts(
                listOf(
                    Act(R.drawable.ic_server, "Put it on a server", "Then you log in there without a password") { install = k },
                    Act(R.drawable.ic_copy, "Copy the public key", "Safe to give to anyone") { nav.copy(k.publicKey) },
                    Act(R.drawable.ic_share, "Share the public key") { nav.share(k.publicKey) },
                    Act(R.drawable.ic_lock_open, "Copy the private key", "Whoever has it can log in as you", bad = true) {
                        ask = Ask("Copy the private key?", "Anyone who gets it can log in to your servers. Clear the clipboard afterwards.", "Copy it") { core.act { nav.copy(core.burrow.privateKey(k.id), secret = true) } }
                    },
                    Act(R.drawable.ic_edit, "Rename") { rename = k },
                    Act(R.drawable.ic_trash, "Delete", bad = true) {
                        ask = Ask("Delete ${k.name}?", if (k.usedBy.isEmpty()) "This cannot be undone." else "${k.usedBy.joinToString(", ")} will not let you in with it any more.", "Delete") { core.act("Deleted") { core.burrow.deleteKey(k.id) } }
                    },
                ),
            ) { picked = null }
        }
    }
    install?.let { k -> Picker("Put ${k.name} on", hosts.map { it.id to it.name }, null, { install = null }) { h -> doing.run("Putting the key on the server", "Done, the server now uses this key") { core.burrow.installKey(k.id, h, true) } } }
    rename?.let { k -> NameDialog("Rename", k.name, "Rename", { rename = null }) { n -> core.act { core.burrow.renameKey(k.id, n) } } }
    Confirm(ask) { ask = null }
}

@Composable
fun SnippetsPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val list by core.snippets.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<SnippetItem?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    Page("Snippets", { nav.back() }, floating = { AddButton("New snippet") { edit = SnippetItem("", "", "", "", emptyList(), true) } }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_code, "No snippets yet", "Save a command once and run it with two taps. Write {{name}} where you want Burrow to ask for a value.") }
        if (list.size > 8) item { Field("Find", search, { search = it }, Modifier.padding(bottom = 8.dp)) }
        val shown = list.filter { s -> search.trim().lowercase().let { it in s.name.lowercase() || it in s.command.lowercase() || s.tags.any { t -> it in t.lowercase() } } }
        items(shown.size) { i -> Line(shown[i].name.ifEmpty { shown[i].command }, i, shown.size, sub = shown[i].description.ifEmpty { shown[i].command }, lead = { Sign(R.drawable.ic_code) }) { edit = shown[i] } }
    }
    edit?.let { start ->
        var s by remember { mutableStateOf(start) }
        var tags by remember { mutableStateOf(start.tags.joinToString(", ")) }
        Sheet(if (start.id.isEmpty()) "New snippet" else "Snippet", { edit = null }) {
            Field("Name", s.name, { s = s.copy(name = it) }, words = true)
            Field("Command", s.command, { s = s.copy(command = it) }, mono = true, lines = 3, hint = "{{name}} asks for a value, {{port:8080}} suggests one")
            Field("Description", s.description, { s = s.copy(description = it) }, words = true)
            Field("Tags", tags, { tags = it })
            Toggle("Stop on the first error", s.stopOnError, 0, 1) { s = s.copy(stopOnError = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (start.id.isNotEmpty()) {
                    Big("Delete", Modifier.weight(1f), bad = true) {
                        core.act("Deleted") { core.burrow.deleteSnippet(start.id) }
                        edit = null
                    }
                }
                Big("Save", Modifier.weight(1.5f), enabled = s.command.isNotBlank()) {
                    core.act("Saved") { core.burrow.saveSnippet(s.copy(tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() })) }
                    edit = null
                }
            }
        }
    }
}

@Composable
fun SnippetSheet(hostId: String?, onClose: () -> Unit, onPick: (String, Boolean) -> Unit) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val list by core.snippets.collectAsStateWithLifecycle()
    var chosen by remember { mutableStateOf<SnippetItem?>(null) }
    var search by remember { mutableStateOf("") }
    Sheet(chosen?.name ?: "Snippets", onClose) {
        val now = chosen
        if (now == null) {
            if (list.isEmpty()) {
                Hint("Save commands you type often and run them from here.")
                Big("Make the first one", Modifier.fillMaxWidth()) {
                    onClose()
                    nav.go(SnippetsPlace)
                }
            }
            if (list.size > 6) Field("Find", search, { search = it })
            val shown = list.filter { search.trim().lowercase() in (it.name + it.command).lowercase() }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shown.forEachIndexed { i, s -> Line(s.name.ifEmpty { s.command }, i, shown.size, sub = s.command, subLines = 1, container = MaterialTheme.colorScheme.surfaceContainerHigh) { chosen = s } }
            }
        } else {
            Filled(now.id, now.command) { command ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big("Only type it", Modifier.weight(1f), tonal = true) {
                        onClose()
                        onPick(command, false)
                    }
                    Big("Run", Modifier.weight(1f), R.drawable.ic_play) {
                        onClose()
                        onPick(command, true)
                    }
                }
            }
        }
    }
}

@Composable
private fun Filled(id: String, command: String, actions: @Composable (String) -> Unit) {
    val core = LocalCore.current
    val blanks = remember(command) { mutableStateListOf<Blank>().apply { addAll(core.burrow.blanks(command)) } }
    val whole = if (blanks.isEmpty()) command else core.burrow.fill(id, command, blanks.toList())
    blanks.forEachIndexed { i, b -> Field(b.name, b.value, { blanks[i] = b.copy(value = it) }, mono = true) }
    Output(whole, wrap = true)
    core.burrow.dangers(whole).forEach { Trouble(it) }
    actions(whole)
}

@Composable
private fun HostsLine(chosen: Set<String>, onClick: () -> Unit) {
    val core = LocalCore.current
    val hosts by core.hosts.collectAsStateWithLifecycle()
    Line(
        if (chosen.isEmpty()) "Choose servers" else if (chosen.size == 1) "1 server" else "${chosen.size} servers",
        0,
        1,
        sub = hosts.filter { it.id in chosen }.joinToString(", ") { it.name }.ifEmpty { null },
        lead = { Sign(R.drawable.ic_server) },
        trail = { Sign(R.drawable.ic_caret_down) },
        onClick = onClick,
    )
}

@Composable
fun ManyPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var command by rememberSaveable { mutableStateOf("") }
    var pick by remember { mutableStateOf(false) }
    var snippets by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var answers by remember { mutableStateOf<List<SameAnswer>>(emptyList()) }
    fun run() {
        val go = { doing.run("Running on ${chosen.size}") { answers = core.burrow.runEverywhere(chosen, command, true) } }
        val risks = core.burrow.dangers(command)
        if (risks.isEmpty()) go() else ask = Ask("Run this on ${chosen.size} servers?", (listOf(command) + risks).joinToString("\n\n"), "Run it") { go() }
    }
    Page("Run on many servers", { nav.back() }, spacing = 8.dp, bottom = {
        BusyBar(doing, stoppable = true)
        if (!doing.busy) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) { Big("Run", Modifier.fillMaxWidth(), R.drawable.ic_play, enabled = chosen.isNotEmpty() && command.isNotBlank()) { run() } }
    }) {
        item { HostsLine(chosen.toSet()) { pick = true } }
        item { Field("Command", command, { command = it }, mono = true, lines = 3, trail = { Tap(R.drawable.ic_code, "From snippets") { snippets = true } }) }
        if (answers.isNotEmpty()) item { Hint("Servers that answered the same are together.") }
        items(answers.size) { i ->
            val a = answers[i]
            Card(color = if (a.ok) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.errorContainer) {
                Text(a.hosts.joinToString(", "), style = MaterialTheme.typography.titleMedium)
                Output(a.text.trim(), wrap = true)
            }
        }
    }
    if (pick) HostPicker("Which servers?", chosen.toSet(), { pick = false }, "Choose") { chosen = it.toList() }
    if (snippets) SnippetSheet(null, { snippets = false }) { c, _ -> command = c }
    Confirm(ask) { ask = null }
}

@Composable
fun UpdatesPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val doing = rememberDoing()
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var pick by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<UpdateResult>>(emptyList()) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    Page("Update servers", { nav.back() }, spacing = 8.dp, bottom = {
        BusyBar(doing)
        if (!doing.busy) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Big("Install updates", Modifier.fillMaxWidth(), R.drawable.ic_package, enabled = chosen.isNotEmpty()) {
                    ask = Ask("Install updates on ${if (chosen.size == 1) "1 server" else "${chosen.size} servers"}?", "System packages will be updated. Services may restart for a moment.", "Install", bad = false) {
                        doing.run("Updating, it can take a few minutes") { results = core.burrow.updateServers(chosen) }
                    }
                }
            }
        }
    }) {
        item { HostsLine(chosen.toSet()) { pick = true } }
        items(results.size) { i -> Line(results[i].host, i, results.size, sub = results[i].text, subLines = 6, lead = { Sign(if (results[i].ok) R.drawable.ic_check_circle else R.drawable.ic_x_circle, tint = if (results[i].ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error) }) }
    }
    if (pick) HostPicker("Which servers?", chosen.toSet(), { pick = false }, "Choose") { chosen = it.toList() }
    Confirm(ask) { ask = null }
}

@Composable
fun ScenariosPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val list = remember(vault) { core.burrow.scenarios() }
    var start by remember { mutableStateOf<ScenarioItem?>(null) }
    var play by remember { mutableStateOf<Play?>(null) }
    var turn by remember { mutableStateOf(0) }
    val watcher = remember {
        object : Watcher {
            override fun updated() {
                turn++
            }
        }
    }
    Page("Scenarios", { nav.back() }, floating = { AddButton("New scenario") { nav.go(EditScenarioPlace()) } }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_play, "No scenarios yet", "Write down steps you repeat, like updating an app. Burrow runs them one by one, checks each and stops when something is wrong.") }
        items(list.size) { i ->
            val s = list[i]
            Line(s.name, i, list.size, sub = s.description.ifEmpty { if (s.steps.size == 1) "1 step" else "${s.steps.size} steps" }, lead = { Sign(R.drawable.ic_play, tint = MaterialTheme.colorScheme.primary) }, trail = { Tap(R.drawable.ic_edit, "Edit ${s.name}") { nav.go(EditScenarioPlace(s.id)) } }) { start = s }
        }
    }
    start?.let { s ->
        var chosen by remember { mutableStateOf(emptySet<String>()) }
        var pick by remember { mutableStateOf(false) }
        val blanks = remember { mutableStateListOf<Blank>().apply { addAll(s.blanks) } }
        Sheet(s.name, { start = null }) {
            HostsLine(chosen) { pick = true }
            blanks.forEachIndexed { i, b -> Field(b.name, b.value, { blanks[i] = b.copy(value = it) }, mono = true) }
            s.steps.forEachIndexed { i, step -> Text("${i + 1}. ${step.name.ifEmpty { step.command }}", style = MaterialTheme.typography.bodyMedium) }
            Big("Start", Modifier.fillMaxWidth(), R.drawable.ic_play, enabled = chosen.isNotEmpty()) {
                runCatching { core.burrow.playScenario(s.id, chosen.toList(), blanks.toList(), watcher) }
                    .onSuccess {
                        play = it
                        start = null
                    }
                    .onFailure { core.say(it.plain, false) }
            }
        }
        if (pick) HostPicker("Which servers?", chosen, { pick = false }, "Choose") { chosen = it }
    }
    play?.let { p ->
        val state = remember(turn) { p.state() }
        Sheet(state.end ?: if (state.asking) "Continue?" else "Running", { if (state.end != null) play = null }) {
            state.rows.forEach { r ->
                Card(color = if (r.state == StepState.FAILED) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (r.state) {
                            StepState.RUNNING -> LoadingIndicator(Modifier.size(24.dp))
                            StepState.PASSED -> Sign(R.drawable.ic_check_circle, "Done", tint = MaterialTheme.colorScheme.tertiary)
                            StepState.FAILED -> Sign(R.drawable.ic_x_circle, "Failed", tint = MaterialTheme.colorScheme.error)
                            StepState.ASKING -> Sign(R.drawable.ic_info, "Waits for you")
                            else -> Dot(MaterialTheme.colorScheme.outlineVariant, Modifier.padding(6.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(r.title.ifEmpty { r.command }, style = MaterialTheme.typography.titleSmall)
                            Text(listOf(r.host, r.why).filter { it.isNotBlank() }.joinToString(": "), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (r.state == StepState.ASKING) {
                        Output(r.command, wrap = true)
                        r.risks.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    } else if (r.output.isNotBlank() && r.state == StepState.FAILED) {
                        Output(r.output.takeLast(1500), wrap = true)
                    }
                }
            }
            if (state.asking) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Big("Stop", Modifier.weight(1f), bad = true) { p.answer(StepAnswer.STOP) }
                    Big("Skip", Modifier.weight(1f), tonal = true) { p.answer(StepAnswer.SKIP) }
                    Big("Run", Modifier.weight(1f)) { p.answer(StepAnswer.RUN) }
                }
            } else if (state.end != null) {
                Big("Close", Modifier.fillMaxWidth()) { play = null }
            } else {
                Big("Stop", Modifier.fillMaxWidth(), tonal = true) { p.stop() }
            }
        }
    }
}

@Composable
fun EditScenarioPage(id: String) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val old = remember { core.burrow.scenarios().find { it.id == id } }
    val checks = remember { core.burrow.checkLabels() }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var about by rememberSaveable { mutableStateOf(old?.description.orEmpty()) }
    val steps = remember { mutableStateListOf<StepItem>().apply { addAll(old?.steps ?: listOf(StepItem("", "", checks.firstOrNull().orEmpty(), "", false, false))) } }
    var pick by remember { mutableStateOf<Int?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    Page(if (old == null) "New scenario" else "Edit scenario", { nav.back() }, spacing = 10.dp, actions = {
        if (old != null) {
            Tap(R.drawable.ic_trash, "Delete") {
                ask = Ask("Delete ${old.name}?", "This cannot be undone.", "Delete") {
                    core.act("Deleted") { core.burrow.deleteScenario(id) }
                    nav.back()
                }
            }
        }
    }, bottom = {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Big("Save", Modifier.fillMaxWidth(), enabled = name.isNotBlank() && steps.any { it.command.isNotBlank() }) {
                val item = ScenarioItem(id, name.trim(), about.trim(), steps.filter { it.command.isNotBlank() }, emptyList())
                runCatching { core.burrow.saveScenario(item) }.onSuccess { nav.back() }.onFailure { core.say(it.plain, false) }
            }
        }
    }) {
        item { Field("Name", name, { name = it }, words = true) }
        item { Field("Description", about, { about = it }, words = true) }
        items(steps.size) { i ->
            val s = steps[i]
            Card {
                Row { Text("Step ${i + 1}", Modifier.weight(1f).padding(top = 12.dp), style = MaterialTheme.typography.titleMedium); if (steps.size > 1) Tap(R.drawable.ic_trash, "Remove step ${i + 1}") { steps.removeAt(i) } }
                Field("What it does", s.name, { steps[i] = s.copy(name = it) }, words = true)
                Field("Command", s.command, { steps[i] = s.copy(command = it) }, mono = true, lines = 2)
                Line("It worked when", 0, 1, sub = s.check, container = MaterialTheme.colorScheme.surfaceContainerHigh, trail = { Sign(R.drawable.ic_caret_down) }) { pick = i }
                if (s.check != checks.firstOrNull()) Field("Text to look for", s.text, { steps[i] = s.copy(text = it) }, mono = true)
                Toggle("Ask me before it", s.ask, 0, 2) { steps[i] = s.copy(ask = it) }
                Toggle("Go on even if it fails", s.goOn, 1, 2) { steps[i] = s.copy(goOn = it) }
            }
        }
        item { TextButton({ steps.add(StepItem("", "", checks.firstOrNull().orEmpty(), "", false, false)) }) { Text("Add a step") } }
    }
    pick?.let { i -> Picker("It worked when", checks.map { it to it }, steps[i].check, { pick = null }) { steps[i] = steps[i].copy(check = it) } }
    Confirm(ask) { ask = null }
}

@Composable
fun BackupsPage(host: String) {
    val core = LocalCore.current
    val nav = LocalNav.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val doing = rememberDoing()
    var edit by remember { mutableStateOf<BackupItem?>(null) }
    var files by remember { mutableStateOf<BackupItem?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val list = remember(vault, doing.busy) { core.burrow.backups().filter { host.isEmpty() || it.hostId == host } }
    fun fresh() = BackupItem("", "", host.ifEmpty { hosts.firstOrNull()?.id.orEmpty() }, "", CopyKind.POSTGRES, "", "", 24u, 7u, "", true, "")
    Page("Backups", { nav.back() }, bottom = { BusyBar(doing) }, floating = { if (hosts.isNotEmpty()) AddButton("New backup") { edit = fresh() } }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_save, "No backups yet", "Burrow can copy a database or a folder from the server to this phone, and put it back when you need it.") }
        items(list.size) { i ->
            val b = list[i]
            Card(Modifier.padding(bottom = 8.dp), onClick = { edit = b }) {
                Text(b.name.ifEmpty { b.target }, style = MaterialTheme.typography.titleLarge)
                Text("${b.target} on ${b.hostName}")
                Text(if (b.lastAt.isBlank()) "Never made" else "Last ${b.lastAt}" + if (b.lastNote.isNotBlank()) ": ${b.lastNote}" else "", color = if (b.lastOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Big("Back up now", Modifier.weight(1.3f), enabled = !doing.busy) { doing.run("Copying ${b.name.ifEmpty { b.target }}") { core.say(core.burrow.runBackup(b.id)) } }
                    Big("Copies", Modifier.weight(1f), tonal = true) { files = b }
                }
            }
        }
        if (list.isNotEmpty()) item { Hint("On the phone backups are made when you tap the button. Burrow on a computer makes them on schedule.") }
    }
    edit?.let { start ->
        var b by remember { mutableStateOf(start) }
        var pick by remember { mutableStateOf(false) }
        Sheet(if (start.id.isEmpty()) "New backup" else "Backup", { edit = null }) {
            Field("Name", b.name, { b = b.copy(name = it) }, words = true)
            Line("Server", 0, 1, sub = hosts.find { it.id == b.hostId }?.name, container = MaterialTheme.colorScheme.surfaceContainerHigh, trail = { Sign(R.drawable.ic_caret_down) }) { pick = true }
            Choice(listOf(CopyKind.POSTGRES to "Postgres", CopyKind.MYSQL to "MySQL", CopyKind.FOLDER to "Folder"), b.kind) { b = b.copy(kind = it) }
            Field(if (b.kind == CopyKind.FOLDER) "Folder" else "Database", b.target, { b = b.copy(target = it) }, mono = true, placeholder = if (b.kind == CopyKind.FOLDER) "/var/www/app" else "app")
            if (b.kind != CopyKind.FOLDER) Field("Container", b.container, { b = b.copy(container = it) }, mono = true, hint = "Empty when the database runs without Docker")
            Text("Keep the last ${b.keep}", style = MaterialTheme.typography.titleSmall)
            Choice(listOf(3u, 7u, 14u, 30u).map { it to "$it" }, b.keep) { b = b.copy(keep = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (start.id.isNotEmpty()) {
                    Big("Delete", Modifier.weight(1f), bad = true) {
                        ask = Ask("Delete this backup plan?", "Copies you already have stay on the phone.", "Delete") {
                            core.act("Deleted") { core.burrow.deleteBackup(b.id) }
                            edit = null
                        }
                    }
                }
                Big("Save", Modifier.weight(1.5f), enabled = b.target.isNotBlank() && b.hostId.isNotEmpty()) {
                    core.act("Saved") { core.burrow.saveBackup(b) }
                    edit = null
                }
            }
        }
        if (pick) Picker("Server", hosts.map { it.id to it.name }, b.hostId, { pick = false }) { b = b.copy(hostId = it) }
    }
    files?.let { b ->
        val copies = remember { core.burrow.backupFiles(b.id) }
        val context = androidx.compose.ui.platform.LocalContext.current
        Sheet("Copies of ${b.name.ifEmpty { b.target }}", { files = null }) {
            if (copies.isEmpty()) Hint("No copies on this phone yet.")
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                copies.forEachIndexed { i, f ->
                    Line(f.name, i, copies.size, sub = sizeText(f.bytes), container = MaterialTheme.colorScheme.surfaceContainerHigh, trail = {
                        Row {
                            Tap(R.drawable.ic_download, "Save to Downloads") { core.act("Saved in Downloads, Burrow") { io.github.panperyskop.burrow.data.PhoneFiles.keep(context, java.io.File(f.path)) } }
                            Tap(R.drawable.ic_rollback, "Put it back") {
                                ask = Ask("Put this copy back?", "What is in ${b.target} on ${b.hostName} now will be replaced. Burrow makes a safety copy of it first.", "Put it back") {
                                    files = null
                                    doing.run("Putting it back") { core.say(core.burrow.restoreBackup(b.id, f.path, true)) }
                                }
                            }
                        }
                    })
                }
            }
        }
    }
    Confirm(ask) { ask = null }
}

@Composable
fun KnownPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val list = remember(vault) { core.burrow.knownServers() }
    var ask by remember { mutableStateOf<Ask?>(null) }
    Page("Known servers", { nav.back() }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_shield_check, "None yet", "When you connect to a server for the first time, Burrow remembers its key. If the key ever changes, it stops and warns you.") }
        items(list.size) { i ->
            val s = list[i]
            Line("${s.host}:${s.port}", i, list.size, sub = "${s.keyType}, ${s.added}\n${s.fingerprint}", subLines = 4, trail = {
                Tap(R.drawable.ic_trash, "Forget ${s.host}") { ask = Ask("Forget ${s.host}?", "Do it only if you know why its key changed, for example after reinstalling the server.", "Forget") { core.act("Forgotten") { core.burrow.forgetServer(s.host, s.port) } } }
            })
        }
    }
    Confirm(ask) { ask = null }
}

@Composable
fun VisitsPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val hosts by core.hosts.collectAsStateWithLifecycle()
    val list = remember(vault) { core.burrow.visits() }
    Page("Recent connections", { nav.back() }) {
        if (list.isEmpty()) item { Hint("Connections you make will be here.") }
        items(list.size) { i ->
            val v = list[i]
            val h = hosts.find { it.id == v.hostId }
            Line(v.label, i, list.size, sub = "${v.at}, ${v.kind}" + if (v.byAgent) ", by an AI agent" else "", lead = { if (h != null) Token(h, 40.dp) else Sign(R.drawable.ic_server) }, onClick = h?.let { { nav.go(HostPlace(it.id)) } })
        }
    }
}

@Composable
fun RecordingsPage() {
    val nav = LocalNav.current
    val core = LocalCore.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var turn by remember { mutableStateOf(0) }
    val list = remember(turn) { recordings(core) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    Page("Recordings", { nav.back() }) {
        if (list.isEmpty()) item { Empty(R.drawable.ic_record, "No recordings", "Record a terminal from its menu. You get an asciinema file, which you can play on a computer or share.") }
        items(list.size) { i ->
            val f = list[i]
            Line(f.nameWithoutExtension, i, list.size, sub = sizeText(f.length().toULong()), lead = { Sign(R.drawable.ic_record) }, trail = {
                Row {
                    Tap(R.drawable.ic_download, "Save to Downloads") { core.act("Saved in Downloads, Burrow") { io.github.panperyskop.burrow.data.PhoneFiles.keep(context, f) } }
                    Tap(R.drawable.ic_trash, "Delete") {
                        ask = Ask("Delete this recording?", "This cannot be undone.", "Delete") {
                            f.delete()
                            turn++
                        }
                    }
                }
            }) {
                val copy = java.io.File(io.github.panperyskop.burrow.data.PhoneFiles.room(context), f.name)
                f.copyTo(copy)
                io.github.panperyskop.burrow.data.PhoneFiles.share(context, copy)
            }
        }
    }
    Confirm(ask) { ask = null }
}
