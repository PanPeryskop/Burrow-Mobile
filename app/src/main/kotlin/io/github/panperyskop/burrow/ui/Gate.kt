package io.github.panperyskop.burrow.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.Asking
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.data.Fingerprint
import io.github.panperyskop.burrow.data.quietly
import io.github.panperyskop.burrow.ui.theme.Mono
import kotlinx.coroutines.launch

@Composable
private fun Threshold(icon: Int, title: String, text: String, trouble: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 480.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
    ) {
        val scheme = MaterialTheme.colorScheme
        Badge(
            shape = if (trouble) MaterialShapes.Burst else MaterialShapes.Cookie7Sided,
            size = 128.dp,
            fill = if (trouble) scheme.errorContainer else scheme.primary,
            on = scheme.onPrimary,
            content = { Sign(icon, size = 52.dp, tint = if (trouble) scheme.onErrorContainer else scheme.onPrimary) },
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.displaySmall)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@Composable
fun Locked(onTry: () -> Unit) {
    Threshold(R.drawable.ic_fingerprint, "Burrow is locked", "Use your fingerprint, face or the screen lock of this phone.") {
        Big("Unlock", Modifier.fillMaxWidth(), onClick = onTry)
    }
}

@Composable
fun Gate(door: Door) {
    val core = LocalCore.current
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    var text by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val finger = remember { Fingerprint(core.phoneContext) }
    var keepFinger by remember { mutableStateOf(false) }
    val feel = rememberFeel()

    fun step(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            work()
            busy = false
        }
    }

    when (door) {
        is Door.Password -> {
            fun byFinger() = step {
                val password = activity?.let { a -> runCatching { finger.password(a) }.getOrNull() }
                if (password != null && core.unlock(password) != Door.Open) {
                    feel(Touch.Bad)
                    finger.forget()
                }
            }

            fun enter() = step {
                val password = text
                val open = core.unlock(password) == Door.Open
                if (!open) feel(Touch.Bad)
                if (open && keepFinger && activity != null) {
                    quietly { finger.remember(activity, password) }
                }
            }
            LaunchedEffect(Unit) { if (finger.ready) byFinger() }
            Threshold(R.drawable.ic_lock, "Master password", "It opens your servers, keys and passwords. Only you know it, nobody can reset it.") {
                Field("Master password", text, { text = it }, secret = true, error = door.wrong.ifEmpty { null }, action = ImeAction.Go, onDone = ::enter)
                if (!finger.ready && remember { Fingerprint.possible(core.phoneContext) }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Use my fingerprint next time", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(keepFinger, { keepFinger = it })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big(if (busy) "Opening" else "Unlock", Modifier.weight(1f), enabled = text.isNotEmpty() && !busy, onClick = ::enter)
                    if (finger.ready) Big("Fingerprint", icon = R.drawable.ic_fingerprint, tonal = true, enabled = !busy, onClick = ::byFinger)
                }
            }
        }
        is Door.NewPassword -> Threshold(R.drawable.ic_shield_check, "Choose a master password", door.why.ifEmpty { "This phone cannot keep the key of your data by itself, so a password has to protect it." }) {
            Field("New password", text, { text = it }, secret = true, action = ImeAction.Next)
            Field("The same password again", again, { again = it }, secret = true, error = "The passwords are different".takeIf { again.isNotEmpty() && again != text })
            Big("Save password", Modifier.fillMaxWidth(), enabled = text.length >= 8 && text == again && !busy) { step { core.choosePassword(text) } }
            Hint("At least 8 characters.")
        }
        is Door.Lost -> {
            var sure by remember { mutableStateOf<Ask?>(null) }
            Threshold(R.drawable.ic_warning, "Your data did not open", door.why, trouble = true) {
                Big("Try again", Modifier.fillMaxWidth(), enabled = !busy) { step { core.open() } }
                TextButton({
                    sure = Ask("Start with an empty Burrow?", "Servers, keys and passwords saved on this phone will be put aside. You can bring them back with sync or from an exported file.", "Start over") {
                        step { core.startOver() }
                    }
                }) { Text("Start over") }
            }
            Confirm(sure) { sure = null }
        }
        else -> Unit
    }
}

@Composable
fun Questions() {
    val core = LocalCore.current
    val question by core.question.collectAsStateWithLifecycle()
    val now = question ?: return
    fun answer(value: String?) = core.act { core.burrow.answer(now.id, value) }
    when (val asking = now.asking) {
        is Asking.NewServer -> AlertDialog(
            onDismissRequest = { },
            title = { Text("Is this your server?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("You connect to ${asking.server} for the first time. Burrow will remember its key and warn you if it ever changes.")
                    SelectionContainer { Text("${asking.keyType}\n${asking.fingerprint}", style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)) }
                }
            },
            confirmButton = { Button({ answer("") }) { Text("Trust and connect") } },
            dismissButton = { TextButton({ answer(null) }) { Text("Cancel") } },
        )
        is Asking.Login -> {
            var text by remember(now.id) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { },
                title = { Text(asking.server) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (asking.instructions.isNotBlank()) Text(asking.instructions)
                        Field(asking.prompt.trim().trimEnd(':').ifEmpty { "Answer" }, text, { text = it }, secret = asking.hidden, action = ImeAction.Go, onDone = { answer(text) })
                    }
                },
                confirmButton = { Button({ answer(text) }) { Text("Continue") } },
                dismissButton = { TextButton({ answer(null) }) { Text("Cancel") } },
            )
        }
    }
    Spacer(Modifier.size(0.dp))
}
