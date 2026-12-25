package io.github.panperyskop.burrow.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

object PhoneFiles {
    fun room(context: Context): File = File(context.cacheDir, "shared/${UUID.randomUUID()}").apply { mkdirs() }

    fun clean(context: Context) {
        val old = System.currentTimeMillis() - DAY
        File(context.cacheDir, "shared").listFiles().orEmpty().filter { it.lastModified() < old }.forEach(File::deleteRecursively)
    }

    fun mime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    fun keep(context: Context, source: File, folder: String = "Burrow"): Int {
        if (source.isDirectory) return source.listFiles().orEmpty().sumOf { keep(context, it, "$folder/${source.name}") }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, source.name)
            put(MediaStore.Downloads.MIME_TYPE, mime(source.name))
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$folder")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("The file could not be saved in Downloads")
        try {
            resolver.openOutputStream(target)!!.use { out -> source.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(target, values, null, null)
        return 1
    }

    fun write(context: Context, target: Uri, bytes: ByteArray) {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: error("The file could not be saved")
        out.use { it.write(bytes) }
    }

    fun read(context: Context, source: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(source) ?: error("The file could not be opened")
        return input.use { it.readBytes() }
    }

    fun name(context: Context, source: Uri): String {
        val found = context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        return File(found ?: source.lastPathSegment ?: "file").name
    }

    fun bring(context: Context, source: Uri): File {
        val target = File(room(context), name(context, source))
        val input = context.contentResolver.openInputStream(source) ?: error("The file could not be opened")
        input.use { from -> target.outputStream().use(from::copyTo) }
        return target
    }

    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun share(context: Context, file: File, view: Boolean = false) {
        val uri = uri(context, file)
        val type = mime(file.name)
        val intent = if (view) Intent(Intent.ACTION_VIEW).setDataAndType(uri, type) else Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        intent.clipData = android.content.ClipData.newRawUri(null, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private const val DAY = 24 * 60 * 60 * 1000L
}
