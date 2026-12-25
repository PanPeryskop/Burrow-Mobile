package io.github.panperyskop.burrow.data

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.github.panperyskop.burrow.core.FolderRound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

object Mirror {
    private val turn = Mutex()

    suspend fun round(context: Context, core: Core): FolderRound? = turn.withLock {
        val place = core.prefs.choices.value.folder.ifEmpty { return null }
        withContext(Dispatchers.IO) {
            val tree = DocumentFile.fromTreeUri(context, place.toUri())
            if (tree == null || !tree.canRead()) error("Burrow can no longer open the shared folder. Choose it again.")
            val local = File(context.cacheDir, "folder").apply { mkdirs() }
            val there = tree.listFiles().filter { it.isFile && isCopy(it.name) }
            local.listFiles().orEmpty().filter { f -> there.none { it.name == f.name } }.forEach(File::delete)
            there.forEach { copyIn(context, it, File(local, it.name!!)) }
            val round = core.burrow.syncFolder(local.path)
            if (round.written) copyOut(context, tree, File(local, round.ownFile))
            round
        }
    }

    private fun isCopy(name: String?) = name != null && name.startsWith("burrow-") && name.endsWith(".sync")

    private fun copyIn(context: Context, from: DocumentFile, to: File) {
        if (to.exists() && to.length() == from.length() && to.lastModified() == from.lastModified()) return
        context.contentResolver.openInputStream(from.uri)?.use { input -> to.outputStream().use(input::copyTo) }
        to.setLastModified(from.lastModified())
    }

    private fun copyOut(context: Context, tree: DocumentFile, from: File) {
        val target: Uri = tree.findFile(from.name)?.uri
            ?: tree.createFile("application/octet-stream", from.name)?.uri
            ?: error("Burrow could not write to the shared folder")
        val out = context.contentResolver.openOutputStream(target, "wt") ?: error("Burrow could not write to the shared folder")
        out.use { from.inputStream().use { input -> input.copyTo(it) } }
    }
}
