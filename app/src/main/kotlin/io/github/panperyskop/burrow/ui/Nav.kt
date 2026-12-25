package io.github.panperyskop.burrow.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.net.toUri
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import io.github.panperyskop.burrow.data.Core
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey
@Serializable data class HostPlace(val id: String) : NavKey
@Serializable data class EditHostPlace(val id: String = "", val quick: String = "", val copy: Boolean = false) : NavKey
@Serializable data class TerminalPlace(val session: Long) : NavKey
@Serializable data class KeptPlace(val host: String) : NavKey
@Serializable data class FilesPlace(val host: String, val path: String = "") : NavKey
@Serializable data class TextPlace(val host: String, val path: String) : NavKey
@Serializable data class ServicesPlace(val host: String) : NavKey
@Serializable data class LogsPlace(val host: String, val kind: String, val name: String) : NavKey
@Serializable data class LogFilesPlace(val host: String) : NavKey
@Serializable data class DockerPlace(val host: String) : NavKey
@Serializable data class DiskPlace(val host: String) : NavKey
@Serializable data class PlansPlace(val host: String) : NavKey
@Serializable data class SecurityPlace(val host: String) : NavKey
@Serializable data class AccessPlace(val host: String) : NavKey
@Serializable data class DatabasesPlace(val host: String) : NavKey
@Serializable data class TablesPlace(val host: String, val kind: String, val container: String, val name: String) : NavKey
@Serializable data class RowsPlace(val host: String, val kind: String, val container: String, val name: String, val schema: String, val table: String, val label: String) : NavKey
@Serializable data class ScanPlace(val host: String) : NavKey
@Serializable data class AppPlace(val id: String) : NavKey
@Serializable data class AppVariablesPlace(val id: String) : NavKey
@Serializable data class BackupsPlace(val host: String = "") : NavKey
@Serializable data object KeysPlace : NavKey
@Serializable data object SnippetsPlace : NavKey
@Serializable data object ManyPlace : NavKey
@Serializable data object UpdatesPlace : NavKey
@Serializable data object ScenariosPlace : NavKey
@Serializable data class EditScenarioPlace(val id: String = "") : NavKey
@Serializable data object TunnelsPlace : NavKey
@Serializable data object SyncPlace : NavKey
@Serializable data object MovePlace : NavKey
@Serializable data object KnownPlace : NavKey
@Serializable data object VisitsPlace : NavKey
@Serializable data object RecordingsPlace : NavKey
@Serializable data object AlertsPlace : NavKey
@Serializable data object CertificatesPlace : NavKey
@Serializable data object SettingsPlace : NavKey
@Serializable data object PasswordPlace : NavKey
@Serializable data object LicensesPlace : NavKey

@Stable
class Nav(private val stack: NavBackStack<NavKey>, private val context: Context, private val core: Core) {
    fun go(place: NavKey) {
        if (stack.lastOrNull() != place) stack.add(place)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun swap(place: NavKey) {
        if (stack.size > 1) stack[stack.lastIndex] = place else stack.add(place)
    }

    fun terminal(hostId: String, keep: String? = null, fresh: Boolean = false) {
        val live = if (fresh || keep != null) null else core.sessions.of(hostId)
        val session = live ?: runCatching { core.sessions.open(hostId, keep) }.getOrElse {
            core.say(it.message ?: "The terminal could not be opened", false)
            return
        }
        val place = TerminalPlace(session.id)
        if (stack.lastOrNull() is TerminalPlace) swap(place) else go(place)
    }

    fun web(link: String) {
        val good = link.startsWith("http://") || link.startsWith("https://")
        if (!good) return core.say("This address cannot be opened in the browser", false)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            core.say("There is no browser on this phone", false)
        }
    }

    fun copy(text: String, what: String = "Copied", secret: Boolean = false) {
        val clip = ClipData.newPlainText("Burrow", text)
        if (secret) {
            val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
            clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) core.say(what)
    }

    fun clipboard(): String? = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()

    fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("No navigation") }
