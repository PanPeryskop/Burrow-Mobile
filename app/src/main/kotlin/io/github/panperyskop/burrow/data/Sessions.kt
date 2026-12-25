package io.github.panperyskop.burrow.data

import io.github.panperyskop.burrow.core.Link
import io.github.panperyskop.burrow.core.Terminal
import io.github.panperyskop.burrow.core.Watcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class Session(private val core: Core, val id: Long, val hostId: String, val keep: String?, open: (Watcher) -> Terminal) {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val shown = MutableStateFlow<Screen?>(null)
    private val state = MutableStateFlow<Link>(Link.Connecting)
    private val hint = MutableStateFlow<String?>(null)
    private val offers = MutableStateFlow<List<Int>>(emptyList())

    val screen: StateFlow<Screen?> = shown.asStateFlow()
    val link: StateFlow<Link> = state.asStateFlow()
    val suggestion: StateFlow<String?> = hint.asStateFlow()
    val ports: StateFlow<List<Int>> = offers.asStateFlow()

    val terminal: Terminal = open(object : Watcher {
        override fun updated() {
            signal.trySend(Unit)
        }
    })

    private val reader = core.scope.launch {
        for (unused in signal) read()
    }

    init {
        refresh()
    }

    fun refresh() {
        signal.trySend(Unit)
    }

    fun forgetPort(port: Int) = offers.update { it - port }

    fun close() {
        core.scope.launch(Dispatchers.IO) {
            terminal.hangUp()
            reader.cancel()
        }
    }

    private fun read() {
        shown.value = Screen.read(terminal.frame())
        state.value = terminal.link()
        hint.value = terminal.suggestion()
        val fresh = terminal.newPorts().map { it.toInt() }
        if (fresh.isNotEmpty()) offers.update { (it + fresh).distinct().takeLast(3) }
    }
}

class Sessions(private val core: Core) {
    private val list = MutableStateFlow<List<Session>>(emptyList())
    val all: StateFlow<List<Session>> = list.asStateFlow()
    private var next = 1L

    @Volatile
    var size: Pair<Int, Int> = 48 to 28

    @Synchronized
    fun open(hostId: String, keep: String? = null): Session {
        val (cols, rows) = size
        val session = Session(core, next++, hostId, keep) { watcher ->
            core.burrow.openTerminal(hostId, cols.toUShort(), rows.toUShort(), keep, watcher)
        }
        list.update { it + session }
        return session
    }

    fun find(id: Long): Session? = list.value.find { it.id == id }

    fun of(hostId: String): Session? = list.value.lastOrNull { it.hostId == hostId }

    fun close(session: Session) {
        list.update { it - session }
        session.close()
    }

    fun closeAll() = list.value.forEach(::close)
}
