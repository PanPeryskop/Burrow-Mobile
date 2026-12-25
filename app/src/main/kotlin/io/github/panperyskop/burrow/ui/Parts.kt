package io.github.panperyskop.burrow.ui

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextFieldLabelScope
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.Kept
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.ui.theme.Mono
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalCore = staticCompositionLocalOf<Core> { error("No core") }

private const val FRESH_MS = 15_000L

@Stable
class Load<T : Any>(private val scope: CoroutineScope, private val core: Core, private val key: String, private val fetch: suspend () -> T) {
    @Suppress("UNCHECKED_CAST")
    var value by mutableStateOf(core.recent[key]?.value as T?)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val kept = core.recent[key]
        if (kept == null || System.currentTimeMillis() - kept.at > FRESH_MS) reload()
    }

    fun reload() {
        job?.cancel()
        job = scope.launch {
            busy = true
            try {
                put(withContext(Dispatchers.IO) { fetch() })
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.plain
            }
            busy = false
        }
    }

    fun put(next: T) {
        value = next
        core.recent[key] = Kept(next, System.currentTimeMillis())
    }
}

@Composable
fun <T : Any> rememberLoad(key: String, auto: Boolean = true, fetch: suspend () -> T): Load<T> {
    val scope = rememberCoroutineScope()
    val core = LocalCore.current
    val load = remember(key) { Load(scope, core, key, fetch) }
    LaunchedEffect(load) { if (auto) load.start() }
    return load
}

@Stable
class Doing(private val scope: CoroutineScope, private val core: Core) {
    var label by mutableStateOf<String?>(null)
        private set
    val busy get() = label != null
    private var job: Job? = null

    fun run(name: String, done: String? = null, work: suspend () -> Unit) {
        if (busy) return
        label = name
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                done?.let { core.say(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                core.say(e.plain, false)
            } finally {
                label = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        label = null
    }
}

@Composable
fun rememberDoing(): Doing {
    val scope = rememberCoroutineScope()
    val core = LocalCore.current
    return remember { Doing(scope, core) }
}

@Suppress("ModifierParameter")
@Composable
fun Sign(@DrawableRes id: Int, label: String? = null, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = androidx.compose.material3.LocalContentColor.current) {
    Icon(painterResource(id), label, modifier.size(size), tint)
}

@Composable
fun Tap(@DrawableRes id: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, modifier, enabled = enabled) { Sign(id, label) }
}

@Composable
fun ClockShade() = Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f)))

@Composable
fun BackButton(onBack: () -> Unit) = Tap(R.drawable.ic_arrow_left, "Back", onClick = onBack)

@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    bottom: @Composable () -> Unit = {},
    floating: @Composable () -> Unit = {},
    spacing: Dp = 2.dp,
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                subtitle = subtitle?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = { if (onBack != null) BackButton(onBack) },
                actions = actions,
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        bottomBar = bottom,
        floatingActionButton = floating,
    ) { inside ->
        val body = @Composable {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = inside.calculateBottomPadding() + 96.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content,
            )
        }
        val top = Modifier.padding(top = inside.calculateTopPadding(), start = inside.start(), end = inside.end()).fillMaxSize()
        if (onRefresh != null) {
            PullToRefreshBox(refreshing, onRefresh, top) { body() }
        } else {
            Box(top) { body() }
        }
    }
}

@Composable
private fun PaddingValues.start() = calculateLeftPadding(LocalLayoutDirection.current)

@Composable
private fun PaddingValues.end() = calculateRightPadding(LocalLayoutDirection.current)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.invoke()
    }
}

fun LazyListScope.heading(text: String, action: (@Composable () -> Unit)? = null) = item(contentType = "heading") { Heading(text, action = action) }

@Composable
fun Line(
    title: String,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    sub: String? = null,
    subLines: Int = 2,
    lines: Int = 2,
    mono: Boolean = false,
    lead: (@Composable () -> Unit)? = null,
    trail: (@Composable () -> Unit)? = null,
    container: Color = Color.Unspecified,
    onLong: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    val colors = if (container == Color.Unspecified) ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer) else ListItemDefaults.segmentedColors(containerColor = container)
    val headline = @Composable {
        Text(title, maxLines = lines, overflow = TextOverflow.Ellipsis, fontFamily = if (mono) Mono else null)
    }
    val under: (@Composable () -> Unit)? = sub?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = subLines, overflow = TextOverflow.Ellipsis) } }
    if (onClick != null) {
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            modifier = modifier,
            leadingContent = lead,
            trailingContent = trail,
            supportingContent = under,
            onLongClick = onLong,
            colors = colors,
            content = headline,
        )
    } else {
        SegmentedListItem(
            shapes = shapes,
            modifier = modifier,
            leadingContent = lead,
            trailingContent = trail,
            supportingContent = under,
            colors = colors,
            content = headline,
        )
    }
}

@Composable
fun Toggle(title: String, on: Boolean, index: Int, count: Int, sub: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val shapes = ListItemDefaults.segmentedShapes(index, count)
    SegmentedListItem(
        onClick = { onChange(!on) },
        shapes = shapes,
        modifier = Modifier.semantics { role = Role.Switch },
        enabled = enabled,
        trailingContent = { Switch(on, null, enabled = enabled) },
        supportingContent = sub?.let { { Text(it) } },
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) { Text(title) }
}

@Composable
fun <T> Choice(options: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, onChoose: (T) -> Unit) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, (value, label) ->
            ToggleButton(
                checked = value == chosen,
                onCheckedChange = { onChoose(value) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    placeholder: String? = null,
    error: String? = null,
    secret: Boolean = false,
    mono: Boolean = false,
    lines: Int = 1,
    type: KeyboardType = KeyboardType.Text,
    words: Boolean = false,
    action: ImeAction = ImeAction.Default,
    digits: Int = 0,
    onDone: (() -> Unit)? = null,
    trail: (@Composable () -> Unit)? = null,
) {
    val state = rememberTyped(value, onChange)
    val style = MaterialTheme.typography.bodyLarge.copy(fontFamily = if (mono) Mono else MaterialTheme.typography.bodyLarge.fontFamily)
    val name: @Composable TextFieldLabelScope.() -> Unit = { Text(label) }
    val example: (@Composable () -> Unit)? = placeholder?.let { { Text(it, style = style) } }
    val note: (@Composable () -> Unit)? = (error ?: hint)?.let { { Text(it) } }
    val done = onDone?.let { run -> KeyboardActionHandler { run() } }
    val scheme = MaterialTheme.colorScheme
    val inCard = LocalInCard.current
    val rest = if (inCard) scheme.surfaceContainerHigh else scheme.surfaceContainer
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = if (inCard) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh,
        unfocusedContainerColor = rest,
        errorContainerColor = rest,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
    )
    if (secret) {
        var seen by remember { mutableStateOf(false) }
        SecureTextField(
            state,
            modifier.fillMaxWidth(),
            textStyle = style,
            label = name,
            placeholder = example,
            supportingText = note,
            isError = error != null,
            textObfuscationMode = if (seen) TextObfuscationMode.Visible else TextObfuscationMode.System,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = action),
            onKeyboardAction = done,
            trailingIcon = trail ?: { Tap(if (seen) R.drawable.ic_eye_slash else R.drawable.ic_eye, if (seen) "Hide" else "Show") { seen = !seen } },
            shape = FieldShape,
            colors = colors,
        )
    } else {
        TextField(
            state,
            modifier.fillMaxWidth(),
            textStyle = style,
            label = name,
            placeholder = example,
            supportingText = note,
            isError = error != null,
            inputTransformation = if (digits > 0) InputTransformation { if (length > digits || !asCharSequence().all(Char::isDigit)) revertAllChanges() } else null,
            keyboardOptions = KeyboardOptions(
                capitalization = if (words) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                autoCorrectEnabled = words,
                keyboardType = if (digits > 0) KeyboardType.Number else type,
                imeAction = action,
            ),
            onKeyboardAction = done,
            lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(lines, maxOf(lines, 12)),
            trailingIcon = trail,
            shape = FieldShape,
            colors = colors,
        )
    }
}

private val FieldShape = RoundedCornerShape(18.dp)

@Composable
fun <I, O> rememberPicker(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): (I) -> Unit {
    val core = LocalCore.current
    val launcher = rememberLauncherForActivityResult(contract, onResult)
    return {
        core.pickerOpened = SystemClock.elapsedRealtime()
        launcher.launch(it)
    }
}

@Composable
fun rememberTyped(value: String, onChange: (String) -> Unit): TextFieldState {
    val state = remember { TextFieldState(value) }
    val sent = remember { ArrayDeque<String>() }
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(value) {
        val known = sent.indexOf(value)
        if (known >= 0) repeat(known + 1) { sent.removeFirst() } else if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        var last = value
        snapshotFlow { state.text.toString() }.collect {
            if (it != last) {
                sent.addLast(it)
                change(it)
            }
            last = it
        }
    }
    return state
}

@Composable
fun Sheet(title: String?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            title?.let { Text(it, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall) }
            content()
        }
    }
}

@Composable
fun SheetLine(@DrawableRes icon: Int, title: String, index: Int, count: Int, sub: String? = null, bad: Boolean = false, onClick: () -> Unit) {
    val color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Line(title, index, count, sub = sub, lead = { Sign(icon, tint = color) }, container = MaterialTheme.colorScheme.surfaceContainerHigh, onClick = onClick)
}

class Act(@param:DrawableRes val icon: Int, val title: String, val sub: String? = null, val bad: Boolean = false, val run: () -> Unit)

@Composable
fun Acts(list: List<Act>, onPicked: () -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        list.forEachIndexed { i, a ->
            SheetLine(a.icon, a.title, i, list.size, a.sub, a.bad) {
                onPicked()
                a.run()
            }
        }
    }
}

class Ask(val title: String, val text: String, val yes: String, val bad: Boolean = true, val run: () -> Unit)

@Composable
fun Confirm(ask: Ask?, onClose: () -> Unit) {
    if (ask == null) return
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(ask.title) },
        text = { Text(ask.text, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
        confirmButton = {
            Button(
                onClick = {
                    onClose()
                    ask.run()
                },
                colors = if (ask.bad) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
            ) { Text(ask.yes) }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun NameDialog(title: String, start: String, yes: String, onClose: () -> Unit, label: String = "Name", mono: Boolean = false, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    val finish = {
        if (text.isNotBlank()) {
            onClose()
            onDone(text.trim())
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Field(label, text, { text = it }, mono = mono, action = ImeAction.Done, onDone = finish) },
        confirmButton = { Button(finish, enabled = text.isNotBlank()) { Text(yes) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun Empty(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Badge(
            shape = shapeOf(title),
            size = 84.dp,
            fill = MaterialTheme.colorScheme.primaryContainer,
            on = MaterialTheme.colorScheme.onPrimaryContainer,
            content = { Sign(icon, size = 34.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
        )
        Spacer(Modifier.size(2.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(text, Modifier.widthIn(max = 420.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let {
            Spacer(Modifier.size(4.dp))
            it()
        }
    }
}

@Composable
fun Waiting(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LoadingIndicator(Modifier.size(64.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Trouble(text: String, modifier: Modifier = Modifier, action: (@Composable RowScope.() -> Unit)? = null) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Sign(R.drawable.ic_warning)
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
            }
            action?.let { InError { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, content = it) } }
        }
    }
}

@Composable
fun InError(content: @Composable () -> Unit) = MaterialTheme(MaterialTheme.colorScheme.copy(primary = MaterialTheme.colorScheme.onErrorContainer), content = content)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 4.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

fun <T : Any> LazyListScope.loaded(load: Load<T>, waiting: String, body: LazyListScope.(T) -> Unit) {
    val value = load.value
    val error = load.error
    if (error != null) {
        item(key = "load-error") { Trouble(error, Modifier.padding(bottom = 8.dp)) { TextButton({ load.reload() }) { Text("Try again") } } }
    }
    if (value != null) {
        body(value)
    } else if (error == null) {
        item(key = "load-wait") { Waiting(waiting) }
    }
}

@Composable
fun BusyBar(doing: Doing, stoppable: Boolean = false) {
    AnimatedVisibility(doing.busy) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Row(
                Modifier.fillMaxWidth().padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(doing.label.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (stoppable) TextButton({ doing.stop() }) { Text("Stop", color = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        }
    }
}

@Composable
fun Big(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true, tonal: Boolean = false, bad: Boolean = false, onClick: () -> Unit) {
    val inside: @Composable RowScope.() -> Unit = {
        icon?.let {
            Sign(it, size = 20.dp)
            Spacer(Modifier.size(10.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
    val tall = modifier.heightIn(min = 56.dp)
    when {
        bad -> Button(onClick, tall, enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError), content = inside)
        tonal -> FilledTonalButton(onClick, tall, enabled = enabled, content = inside)
        else -> Button(onClick, tall, enabled = enabled, content = inside)
    }
}

private val LocalInCard = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, shape: Shape = MaterialTheme.shapes.large, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalInCard provides true) {
    val body = @Composable { Column(Modifier.fillMaxWidth().animateContentSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }
    if (onClick != null) Surface(onClick, modifier.fillMaxWidth(), color = color, shape = shape) { body() } else Surface(modifier.fillMaxWidth(), color = color, shape = shape) { body() }
}

@Composable
fun Output(text: String, modifier: Modifier = Modifier, wrap: Boolean = false) {
    SelectionContainer(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.shapes.medium)) {
        val side = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
        Text(text.ifBlank { "No output" }, side.padding(14.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono))
    }
}

@Composable
fun Centered(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)

@Composable
fun rememberTick(every: Long): Int {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(every) {
        while (true) {
            kotlinx.coroutines.delay(every)
            n++
        }
    }
    return n
}

@Composable
fun AddButton(text: String, @DrawableRes icon: Int = R.drawable.ic_plus, onClick: () -> Unit) {
    androidx.compose.material3.SmallExtendedFloatingActionButton(text = { Text(text) }, icon = { Sign(icon, text) }, onClick = onClick)
}
