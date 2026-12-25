package io.github.panperyskop.burrow.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.system.Os
import android.util.Log
import io.github.panperyskop.burrow.core.AppItem
import io.github.panperyskop.burrow.core.Bridge
import io.github.panperyskop.burrow.core.Burrow
import io.github.panperyskop.burrow.core.BurrowException
import io.github.panperyskop.burrow.core.Gate
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.KeyItem
import io.github.panperyskop.burrow.core.Places
import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.core.Question
import io.github.panperyskop.burrow.core.SnippetItem
import io.github.panperyskop.burrow.core.SyncState
import io.github.panperyskop.burrow.core.Topic
import io.github.panperyskop.burrow.core.TunnelItem
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class Note(val text: String, val good: Boolean)

sealed interface Door {
    data object Opening : Door
    data object Open : Door
    data class Password(val wrong: String = "") : Door
    data class NewPassword(val why: String) : Door
    data class Lost(val why: String) : Door
}

val Throwable.plain: String
    get() = (this as? BurrowException.Failed)?.reason ?: message ?: "Something went wrong"

inline fun quietly(run: () -> Unit) {
    try {
        run()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Burrow", e.javaClass.simpleName)
    }
}

class Core(private val context: Context) {
    val phoneContext: Context get() = context
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = Prefs(context)
    val phoneKeys = PhoneKeys(context)
    var pickerOpened = -10_000L

    private val ticks = Topic.entries.associateWith { MutableStateFlow(0) }
    private val notes = MutableSharedFlow<Note>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val said: SharedFlow<Note> = notes.asSharedFlow()

    private val door = MutableStateFlow<Door>(Door.Opening)
    val gate: StateFlow<Door> = door.asStateFlow()
    private val opening = Mutex()

    val recent = ConcurrentHashMap<String, Kept>()
    val link = MutableStateFlow<String?>(null)

    val burrow: Burrow

    init {
        System.setProperty("jna.debug_load", "false")
        val files = File(context.filesDir, "work").apply { mkdirs() }
        Os.setenv("TMPDIR", context.cacheDir.path, true)
        burrow = Burrow(Places(context.noBackupFilesDir.path, files.path, deviceName()), PhoneBridge())
    }

    val hosts = live(Topic.VAULT, emptyList<HostItem>()) { burrow.hosts() }
    val apps = live(Topic.VAULT, emptyList<AppItem>()) { burrow.apps() }
    val keys = live(Topic.VAULT, emptyList<KeyItem>()) { burrow.keys() }
    val snippets = live(Topic.VAULT, emptyList<SnippetItem>()) { burrow.snippets() }
    val tunnels: StateFlow<List<TunnelItem>> =
        combine(tick(Topic.VAULT), tick(Topic.TUNNELS), door) { _, _, now -> if (now == Door.Open) burrow.tunnels() else emptyList() }
            .flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, emptyList())
    val problems = live(Topic.ALERTS, emptyList<ProblemItem>()) { burrow.lastProblems() }
    val sync = live(Topic.SYNC, SyncState(false, false, null, false, false, emptyList(), "")) { burrow.syncState() }
    val question: StateFlow<Question?> = tick(Topic.QUESTION).let { ticks ->
        combine(ticks, door) { _, _ -> burrow.question() }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, null)
    }

    val sessions = Sessions(this)

    fun tick(topic: Topic): StateFlow<Int> = ticks.getValue(topic).asStateFlow()

    fun poke(topic: Topic) = ticks.getValue(topic).update { it + 1 }

    fun say(text: String, good: Boolean = true) {
        notes.tryEmit(Note(text, good))
    }

    fun host(id: String): HostItem? = hosts.value.find { it.id == id }

    suspend fun open(): Door = pass { burrow.openVault() }

    suspend fun unlock(password: String): Door = pass({ Door.Password(it) }) { burrow.unlock(password) }

    suspend fun choosePassword(password: String): Door = pass({ Door.NewPassword(it) }) { burrow.choosePassword(password) }

    suspend fun startOver(): Door = pass { burrow.startOver() }

    fun act(done: String? = null, work: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) {
            runCatching { work() }
                .onSuccess { done?.let { say(it) } }
                .onFailure { say(it.plain, false) }
        }
    }

    private suspend fun pass(refused: (String) -> Door = { Door.Lost(it) }, step: () -> Gate): Door = opening.withLock {
        if (door.value == Door.Open) return Door.Open
        val next = withContext(Dispatchers.IO) {
            runCatching(step).fold(
                {
                    when (it) {
                        Gate.Open -> Door.Open
                        Gate.AskPassword -> Door.Password()
                        is Gate.ChoosePassword -> Door.NewPassword(it.why)
                        is Gate.Lost -> Door.Lost(it.why)
                    }
                },
                { refused(it.plain) },
            )
        }
        door.value = next
        if (next == Door.Open) {
            Topic.entries.forEach(::poke)
            scope.launch(Dispatchers.IO) {
                quietly { burrow.startAutomaticTunnels() }
                quietly { burrow.keepSyncing() }
            }
        }
        next
    }

    private fun <T> live(topic: Topic, empty: T, read: () -> T): StateFlow<T> =
        combine(tick(topic), door) { _, now -> if (now == Door.Open) read() else empty }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, empty)

    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private inner class PhoneBridge : Bridge {
        override fun changed(topic: Topic) {
            poke(topic)
        }

        override fun say(text: String, good: Boolean) {
            this@Core.say(text, good)
        }

        override fun openLink(link: String) {
            this@Core.link.value = link
        }

        override fun getKey(id: String): ByteArray? = guarded { phoneKeys.get(id) }

        override fun setKey(id: String, key: ByteArray) = guarded { phoneKeys.set(id, key) }

        override fun removeKey(id: String) = guarded { phoneKeys.remove(id) }

        private fun <T> guarded(work: () -> T): T = try {
            work()
        } catch (e: Exception) {
            throw BurrowException.Failed("The key of this phone did not work: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}

class Kept(val value: Any, val at: Long)
