package io.github.panperyskop.burrow.work

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import io.github.panperyskop.burrow.MainActivity
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.ui.shapeOf
import io.github.panperyskop.burrow.ui.tintOf

fun tokenBitmap(context: Context, shape: RoundedPolygon, size: Int, fill: Int, on: Int, text: String): Bitmap {
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val path = shape.normalized().toPath()
    path.transform(Matrix().apply { setScale(size.toFloat(), size.toFloat()) })
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    canvas.drawPath(path, paint)
    paint.color = on
    paint.typeface = ResourcesCompat.getFont(context, R.font.funnel_display)
    paint.isFakeBoldText = true
    paint.textSize = size * 0.34f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(text, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2, paint)
    return bitmap
}

object Shortcuts {
    fun refresh(context: Context, hosts: List<HostItem>) {
        val room = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtMost(4) - 1
        val best = hosts.filter { it.favorite || it.connectCount > 0u }
            .sortedWith(compareByDescending<HostItem> { it.favorite }.thenByDescending { it.connectCount })
            .take(room)
        val list = best.map { terminal(context, it) } + watch(context)
        ShortcutManagerCompat.setDynamicShortcuts(context, list)
    }

    private fun terminal(context: Context, host: HostItem): ShortcutInfoCompat {
        val tint = tintOf(host.color, dark = false)
        val icon = tokenBitmap(context, shapeOf(host.id), ICON, tint.fill.toArgb(), tint.on.toArgb(), host.initials)
        return ShortcutInfoCompat.Builder(context, "host-${host.id}")
            .setShortLabel(host.name.ifEmpty { host.address })
            .setIcon(IconCompat.createWithBitmap(icon))
            .setIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.TERMINAL).putExtra(MainActivity.ID, host.id))
            .build()
    }

    private fun watch(context: Context) = ShortcutInfoCompat.Builder(context, "watch")
        .setShortLabel("Check servers")
        .setIcon(IconCompat.createWithResource(context, R.drawable.shortcut_watch))
        .setIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.WATCH))
        .build()

    private const val ICON = 192
}
