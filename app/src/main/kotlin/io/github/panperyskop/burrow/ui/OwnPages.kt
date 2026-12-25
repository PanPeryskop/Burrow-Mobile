package io.github.panperyskop.burrow.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.BuildConfig
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.BundlePart
import io.github.panperyskop.burrow.core.FolderRound
import io.github.panperyskop.burrow.core.Habits
import io.github.panperyskop.burrow.core.SyncChoices
import io.github.panperyskop.burrow.core.SyncWay
import io.github.panperyskop.burrow.core.Topic
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.Fingerprint
import io.github.panperyskop.burrow.data.Mirror
import io.github.panperyskop.burrow.data.PhoneFiles
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.ui.theme.Look
import io.github.panperyskop.burrow.work.Watchman
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun recordings(core: Core): List<File> =
    File(core.phoneContext.noBackupFilesDir, "recordings").listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.lastModified() }

@Composable
fun SyncPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val state by core.sync.collectAsStateWithLifecycle()
    val prefs by core.prefs.choices.collectAsStateWithLifecycle()
    val choices = remember(vault) { core.burrow.syncChoices() }
    val doing = rememberDoing()
    var password by remember { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf<String?>(null) }
    var folderPassword by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf<FolderRound?>(null) }

    fun save(next: SyncChoices) = core.act {
        core.burrow.setSyncChoices(next)
        core.burrow.keepSyncing()
        core.poke(Topic.SYNC)
    }
    val local = rememberLocalNetwork { save(core.burrow.syncChoices().copy(enabled = true)) }
    fun folderNow() = doing.run("Reading the shared folder") {
        round = Mirror.round(context, core)
        core.say(round?.taken?.ifBlank { "Up to date" } ?: "Up to date")
    }
    val pickFolder = rememberPicker(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberPicker
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        doing.run("Setting the folder up") {
            core.prefs.change { it.copy(folder = uri.toString()) }
            core.burrow.setFolder(true, uri.toString())
            Watchman.plan(context, core)
            round = Mirror.round(context, core)
        }
    }

    Page("Sync", { nav.back() }, bottom = { BusyBar(doing) }) {
        heading("In the same Wi-Fi")
        item {
            Toggle("Sync with my computers", choices.enabled, 0, 1, sub = "Straight between devices, encrypted, without any cloud") { on ->
                if (!on) save(choices.copy(enabled = false)) else if (choices.password.isEmpty()) typing = true else local()
            }
        }
        if (typing || (choices.enabled && state.wrongPassword)) {
            item {
                Card(Modifier.padding(top = 8.dp)) {
                    Text(if (state.wrongPassword) "The passwords are different" else "Sync password", style = MaterialTheme.typography.titleMedium)
                    Text("Type the same one in Burrow on the computer, in Settings, Sync. It protects your data on the way.")
                    Field("Sync password", password, { password = it }, secret = true, action = ImeAction.Done)
                    Row {
                        TextButton({ password = core.burrow.strongPassword().also { nav.copy(it, "Copied, paste it on the computer", secret = true) } }) { Text("Make a strong one") }
                    }
                    Big("Turn on", Modifier.fillMaxWidth(), enabled = password.isNotBlank()) {
                        typing = false
                        core.act {
                            core.burrow.setSyncChoices(core.burrow.syncChoices().copy(password = password.trim()))
                            withContext(Dispatchers.Main) { local() }
                        }
                    }
                }
            }
        }
        if (choices.enabled) {
            state.error?.let { item { Trouble(it, Modifier.padding(vertical = 6.dp)) } }
            if (state.otherVersion) item { Hint("Another device has a different version of Burrow. Update both.") }
            heading("Devices") {
                TextButton({ core.act { core.burrow.lookForComputers(true) } }, enabled = !state.scanning) { Text(if (state.scanning) "Looking" else "Look again") }
            }
            if (state.computers.isEmpty()) item { Hint("Open Burrow on the computer with sync turned on. This phone is ${state.address.ifEmpty { "not in a Wi-Fi network" }}.") }
            items(state.computers.size, key = { state.computers[it].id }) { i ->
                val c = state.computers[i]
                Line(c.name, i, state.computers.size, sub = c.last.ifEmpty { c.address }, lead = { Sign(R.drawable.ic_desktop, tint = if (c.lastOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }, trail = {
                    TextButton({ core.act { core.burrow.syncWith(c.id) } }, enabled = c.canSync && !c.busy) { Text(if (c.busy) "Syncing" else "Sync now") }
                })
            }
            item { TextButton({ address = "" }) { Text("Add by address") } }
            heading("Direction")
            item { Choice(listOf(SyncWay.TWO_WAY to "Both ways", SyncWay.RECEIVE to "Only to this phone", SyncWay.SEND to "Only from it"), choices.way) { save(choices.copy(way = it)) } }
            item { Toggle("Sync by itself", choices.auto, 0, 1, sub = "Whenever Burrow is open in the same network") { save(choices.copy(auto = it)) } }
            item { TextButton({ typing = true }) { Text("Change the sync password") } }
        }
        heading("Through a shared folder")
        if (prefs.folder.isEmpty()) {
            item { Hint("Works from anywhere. Choose a folder that Nextcloud, Google Drive, Syncthing or another app keeps the same on your devices. Burrow puts only encrypted files there.") }
            item { Big("Choose a folder", Modifier.fillMaxWidth(), R.drawable.ic_folder, tonal = true) { if (choices.folderPassword.isEmpty()) folderPassword = "" else pickFolder(null) } }
        } else {
            item {
                Card {
                    Text(Uri.decode(prefs.folder).substringAfterLast(':').ifEmpty { "Shared folder" }, style = MaterialTheme.typography.titleMedium)
                    round?.let { r ->
                        Text(if (r.others.isEmpty()) "No other device has written here yet." else "Also here: ${r.others.joinToString(", ")}")
                        r.problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Big("Sync now", Modifier.weight(1f), enabled = !doing.busy) { folderNow() }
                        Big("Stop using it", Modifier.weight(1f), tonal = true) {
                            core.act {
                                core.burrow.setFolder(false, prefs.folder)
                                core.prefs.change { it.copy(folder = "") }
                                Watchman.plan(context, core)
                            }
                        }
                    }
                    TextButton({ folderPassword = choices.folderPassword }) { Text("Change the folder password") }
                }
            }
        }
    }
    if (address != null) {
        NameDialog("Address of the computer", "", "Look for it", { address = null }, label = "192.168.1.20 or a Tailscale name") { a ->
            core.act {
                val now = core.burrow.syncChoices()
                core.burrow.setSyncChoices(now.copy(addresses = (now.addresses + a).distinct()))
                core.burrow.lookForComputers(false)
            }
        }
    }
    folderPassword?.let { start ->
        var text by remember { mutableStateOf(start) }
        Sheet("Password of the folder", { folderPassword = null }) {
            Text("Files in the folder are encrypted with it. Use the same one on every device.")
            Field("Password", text, { text = it }, secret = true)
            TextButton({ text = core.burrow.strongPassword().also { nav.copy(it, secret = true) } }) { Text("Make a strong one and copy it") }
            Big("Save", Modifier.fillMaxWidth(), enabled = text.isNotBlank()) {
                core.act {
                    core.burrow.setSyncChoices(core.burrow.syncChoices().copy(folderPassword = text.trim()))
                    withContext(Dispatchers.Main) {
                        folderPassword = null
                        if (prefs.folder.isEmpty()) pickFolder(null)
                    }
                }
            }
        }
    }
}

@Composable
fun rememberLocalNetwork(then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberPicker(ActivityResultContracts.RequestPermission()) { then() }
    return {
        val needed = Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(LOCAL_NETWORK) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needed) ask(LOCAL_NETWORK) else then()
    }
}

const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

private const val BURROW_MIME = "application/octet-stream"

@Composable
fun MovePage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val doing = rememberDoing()
    var exporting by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf<ByteArray?>(null) }
    var incoming by remember { mutableStateOf<ByteArray?>(null) }
    val save = rememberPicker(ActivityResultContracts.CreateDocument(BURROW_MIME)) { uri ->
        val bytes = ready
        if (uri != null && bytes != null) core.act("Saved") { PhoneFiles.write(context, uri, bytes) }
        ready = null
    }
    val open = rememberPicker(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doing.run("Reading the file") { incoming = PhoneFiles.read(context, uri) }
    }
    val servers = rememberPicker(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            doing.run("Reading the file") {
                val found = core.burrow.importServers(PhoneFiles.name(context, uri), String(PhoneFiles.read(context, uri)))
                core.say((listOf(if (found.items == 1u) "1 server added" else "${found.items} servers added") + found.notes).joinToString(". "))
            }
        }
    }
    Page("Export and import", { nav.back() }, bottom = { BusyBar(doing) }) {
        item { Line("Export to a file", 0, 1, sub = "Choose what goes in. It is encrypted with a password you set.", lead = { Sign(R.drawable.ic_export) }) { exporting = true } }
        heading("Bring in")
        item { Line("A file from Burrow", 0, 2, sub = "Made on this phone or on a computer, ends with .burrow", lead = { Sign(R.drawable.ic_file) }) { open(arrayOf("*/*")) } }
        item { Line("Servers from another app", 1, 2, sub = "An OpenSSH config, a CSV from Termius or an Ansible inventory", lead = { Sign(R.drawable.ic_import) }) { servers(arrayOf("*/*")) } }
    }
    if (exporting) {
        val parts = remember { core.burrow.bundleParts().filter { it.count > 0u } }
        var on by remember { mutableStateOf(parts.map { it.id }.toSet()) }
        var secrets by remember { mutableStateOf(true) }
        var password by remember { mutableStateOf("") }
        Sheet("Export", { exporting = false }) {
            Parts(parts, on) { on = it }
            Toggle("With passwords and private keys", secrets, 0, 1) { secrets = it }
            Field("Password for the file", password, { password = it }, secret = true, hint = "You will need it to open the file")
            Big("Save the file", Modifier.fillMaxWidth(), enabled = on.isNotEmpty() && (password.length >= 8 || !secrets)) {
                doing.run("Encrypting") {
                    ready = core.burrow.exportBundle(on.toList(), secrets, password)
                    withContext(Dispatchers.Main) {
                        exporting = false
                        save(core.burrow.bundleName())
                    }
                }
            }
        }
    }
    incoming?.let { bytes ->
        var password by remember { mutableStateOf("") }
        var parts by remember { mutableStateOf<List<BundlePart>?>(null) }
        var on by remember { mutableStateOf(emptySet<String>()) }
        var replace by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        fun look() = doing.run("Opening") {
            runCatching { core.burrow.lookIntoBundle(bytes, password) }
                .onSuccess {
                    parts = it.filter { p -> p.count > 0u }
                    on = it.map { p -> p.id }.toSet()
                    error = null
                }
                .onFailure { error = it.plain }
        }
        Sheet("Import", { incoming = null }) {
            val found = parts
            if (found == null) {
                Field("Password of the file", password, { password = it }, secret = true, error = error, hint = "Leave it empty if the file has none", onDone = { look() }, action = ImeAction.Go)
                Big("Open", Modifier.fillMaxWidth(), enabled = !doing.busy) { look() }
            } else {
                Parts(found, on) { on = it }
                Toggle("Replace what is the same here", replace, 0, 1, sub = "Otherwise your version stays") { replace = it }
                Big("Import", Modifier.fillMaxWidth(), enabled = on.isNotEmpty() && !doing.busy) {
                    doing.run("Importing") {
                        val done = core.burrow.importBundle(bytes, password, on.toList(), replace)
                        core.say((listOf("${done.items} items added") + done.notes).joinToString(". "))
                        incoming = null
                    }
                }
            }
        }
    }
}

@Composable
private fun Parts(parts: List<BundlePart>, on: Set<String>, onChange: (Set<String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.forEachIndexed { i, p -> Toggle(p.label, p.id in on, i, parts.size, sub = "${p.count}") { onChange(if (it) on + p.id else on - p.id) } }
    }
}

@Composable
fun SettingsPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val vault by core.tick(Topic.VAULT).collectAsStateWithLifecycle()
    val c by core.prefs.choices.collectAsStateWithLifecycle()
    val h: Habits = remember(vault) { core.burrow.habits() }
    var look by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    fun habit(next: Habits) = core.act { core.burrow.setHabits(next) }
    Page("Settings", { nav.back() }) {
        heading("Look")
        item { Choice(listOf(Look.System to "Like the phone", Look.Light to "Light", Look.Dark to "Dark"), c.look) { v -> core.prefs.change { it.copy(look = v) } } }
        item { Toggle("Colours from my wallpaper", c.wallpaper, 0, 2, enabled = Build.VERSION.SDK_INT >= 31) { v -> core.prefs.change { it.copy(wallpaper = v) } } }
        item { Line("Terminal colours and text size", 1, 2, sub = c.palette, trail = { Sign(R.drawable.ic_caret_right) }) { look = true } }
        heading("Vibration")
        item { Toggle("When I touch something", c.touch, 0, 2, sub = "Buttons, switches and gestures, and when something works or fails") { v -> core.prefs.change { it.copy(touch = v) } } }
        item { Toggle("On keys above the keyboard", c.haptics, 1, 2) { v -> core.prefs.change { it.copy(haptics = v) } } }
        heading("Lock")
        item {
            Toggle("Ask for my fingerprint or screen lock", c.lock, 0, 3) { v ->
                if (v && !Fingerprint.lockPossible(context)) core.say("Set a screen lock on this phone first", false) else core.prefs.change { it.copy(lock = v) }
            }
        }
        item { Toggle("Hide Burrow in recent apps", c.hideInRecents, 1, 3, sub = if (Build.VERSION.SDK_INT < 33) "Also turns off screenshots" else null) { v -> core.prefs.change { it.copy(hideInRecents = v) } } }
        item { Line("Master password", 2, 3, sub = if (core.burrow.hasPassword()) "On" else "Off, the key is kept in the secure chip of this phone", trail = { Sign(R.drawable.ic_caret_right) }) { nav.go(PasswordPlace) } }
        if (c.lock) item { Hint("Lock when you leave Burrow", Modifier.padding(top = 10.dp)) }
        if (c.lock) item { Choice(listOf(0 to "At once", 60 to "After 1 min", 300 to "After 5 min", 1800 to "After 30 min"), c.lockAfter) { v -> core.prefs.change { it.copy(lockAfter = v) } } }
        heading("Terminal")
        item { Toggle("Keyboard without suggestions", c.plainKeyboard, 0, 5, sub = "Turn it off for swipe typing and dictation") { v -> core.prefs.change { it.copy(plainKeyboard = v) } } }
        item { Toggle("Keep connections awake", c.keepAwake, 1, 5, sub = "Stops Android from dropping them when the screen is off, uses more battery") { v -> core.prefs.change { it.copy(keepAwake = v) } } }
        item { Toggle("Remember commands", h.rememberCommands, 2, 5, sub = "Only on this phone") { habit(h.copy(rememberCommands = it)) } }
        item { Toggle("Suggest the rest of a command", h.suggestCommands, 3, 5) { habit(h.copy(suggestCommands = it)) } }
        item { Toggle("Offer to open new ports", h.offerForwards, 4, 5, sub = "When a program on the server starts listening") { habit(h.copy(offerForwards = it)) } }
        if (h.rememberCommands) item { TextButton({ ask = Ask("Forget all commands?", "Suggestions will start from zero.", "Forget") { core.act("Forgotten") { core.burrow.forgetCommands(null) } } }) { Text("Forget remembered commands") } }
        heading("Safety")
        item { Toggle("Ask before risky commands on production", h.warnProduction, 0, 3, sub = "Like rm -rf or a reboot") { habit(h.copy(warnProduction = it)) } }
        item { Toggle("Ask on every server", h.warnEverywhere, 1, 3) { habit(h.copy(warnEverywhere = it)) } }
        item { Toggle("Ask before pasting many lines", h.confirmPaste, 2, 3) { habit(h.copy(confirmPaste = it)) } }
        heading("About")
        item { Line("Burrow ${BuildConfig.VERSION_NAME}", 0, 3, sub = "Free and open, MIT license", lead = { Sign(R.drawable.ic_info) }) { nav.web("https://github.com/PanPeryskop/Burrow-Mobile") } }
        item { Line("Burrow for the computer", 1, 3, sub = "Windows, macOS and Linux", lead = { Sign(R.drawable.ic_desktop) }) { nav.web("https://github.com/PanPeryskop/burrow") } }
        item { Line("Licenses", 2, 3, sub = "Work of other people that Burrow uses", lead = { Sign(R.drawable.ic_certificate) }) { nav.go(LicensesPlace) } }
    }
    if (look) Sheet("Terminal", { look = false }) { TerminalLook() }
    Confirm(ask) { ask = null }
}

@Composable
fun PasswordPage() {
    val core = LocalCore.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val doing = rememberDoing()
    val finger = remember { Fingerprint(context) }
    var has by remember { mutableStateOf(core.burrow.hasPassword()) }
    var fingerOn by remember { mutableStateOf(finger.ready) }
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf<Ask?>(null) }
    val fits = new.length >= 8 && new == again
    Page("Master password", { nav.back() }, spacing = 10.dp, bottom = { BusyBar(doing) }) {
        item {
            Hint(
                if (has) "Burrow asks for it after the phone restarts or the app is closed. Until you type it, alerts cannot check your servers."
                else "Now your data opens by itself on this phone, with a key kept in its secure chip. A master password is a stronger lock, but nobody can reset it, and alerts stop until you type it.",
            )
        }
        if (has) item { Field("Password you have now", old, { old = it }, secret = true) }
        item { Field("New password", new, { new = it }, secret = true, hint = "At least 8 characters") }
        item { Field("The same again", again, { again = it }, secret = true, error = "The passwords are different".takeIf { again.isNotEmpty() && again != new }) }
        item {
            Big(if (has) "Change it" else "Set the password", Modifier.fillMaxWidth(), enabled = fits && !doing.busy && (!has || old.isNotEmpty())) {
                doing.run("Encrypting your data", "Saved") {
                    if (has) core.burrow.changePassword(old, new) else core.burrow.addPassword(new)
                    finger.forget()
                    fingerOn = false
                    has = true
                    old = new
                    new = ""
                    again = ""
                }
            }
        }
        if (has) {
            if (Fingerprint.possible(context)) {
                item {
                    Toggle("Unlock with my fingerprint", fingerOn, 0, 1, sub = "Type your current password above first".takeIf { !fingerOn && old.isEmpty() }) { on ->
                        if (!on) {
                            finger.forget()
                            fingerOn = false
                        } else if (old.isNotEmpty() && activity != null) {
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) { core.burrow.checkPassword(old) }
                                    fingerOn = finger.remember(activity, old)
                                }.onFailure { core.say(it.plain, false) }
                            }
                        }
                    }
                }
            }
            item {
                Big("Remove the password", Modifier.fillMaxWidth(), tonal = true, enabled = old.isNotEmpty() && !doing.busy) {
                    ask = Ask("Remove the master password?", "Your data will open by itself on this phone.", "Remove") {
                        doing.run("Saving", "Removed") {
                            core.burrow.removePassword(old)
                            finger.forget()
                            has = false
                            fingerOn = false
                            old = ""
                        }
                    }
                }
            }
        }
    }
    Confirm(ask) { ask = null }
}

@Composable
fun LicensesPage() {
    val nav = LocalNav.current
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { text = withContext(Dispatchers.IO) { context.assets.open("licenses.txt").bufferedReader().readText() } }
    val parts = remember(text) { text.split("\n\n") }
    Page("Licenses", { nav.back() }) {
        items(parts.size) { Text(parts[it], Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall) }
    }
}
