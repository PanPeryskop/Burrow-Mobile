package io.github.panperyskop.burrow.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.panperyskop.burrow.BurrowApp
import io.github.panperyskop.burrow.MainActivity
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.ui.say
import io.github.panperyskop.burrow.ui.shapeOf
import io.github.panperyskop.burrow.ui.tintOf
import io.github.panperyskop.burrow.work.tokenBitmap

class StatusWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val core = (context.applicationContext as BurrowApp).core
        core.open()
        provideContent {
            val door by core.gate.collectAsState()
            val hosts by core.hosts.collectAsState()
            val problems by core.problems.collectAsState()
            val choices = if (door == Door.Open) core.burrow.alertChoices() else null
            GlanceTheme { Body(door == Door.Open, hosts, problems, choices?.enabled == true, choices?.skipHosts.orEmpty()) }
        }
    }
}

@Composable
private fun Body(open: Boolean, hosts: List<HostItem>, problems: List<ProblemItem>, watching: Boolean, skipped: List<String>) {
    val context = LocalContext.current
    val size = LocalSize.current
    val hurt = problems.mapNotNull { it.hostId }.toSet()
    val bad = problems.isNotEmpty()
    val title = when {
        !open -> "Unlock Burrow"
        hosts.isEmpty() -> "Add a server"
        else -> say(hosts, problems, watching, skipped)
    }
    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp)
            .background(if (bad) GlanceTheme.colors.errorContainer else GlanceTheme.colors.widgetBackground)
            .padding(16.dp)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.WATCH))),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            title,
            style = TextStyle(color = if (bad) GlanceTheme.colors.onErrorContainer else GlanceTheme.colors.onSurface, fontSize = if (size.width > 200.dp) 26.sp else 18.sp, fontWeight = FontWeight.Bold),
            maxLines = 2,
        )
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val token = (size.height * 0.34f).coerceIn(40.dp, 64.dp)
        val room = ((size.width - 24.dp) / (token + 8.dp)).toInt().coerceIn(1, 6)
        if (open && hosts.isNotEmpty() && size.height > 90.dp) {
            Spacer(GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                hosts.sortedByDescending { it.id in hurt }.take(room).forEach { h ->
                    val trouble = h.id in hurt
                    val tint = tintOf(h.color, dark = night)
                    val fill = if (trouble) (if (night) Color(0xFFFF8A73) else Color(0xFFD8452C)) else tint.fill
                    val shape = if (trouble) MaterialShapes.Burst else shapeOf(h.id)
                    Image(
                        ImageProvider(tokenBitmap(context, shape, 192, fill.toArgb(), (if (!night) Color.White else if (trouble) Color(0xFF4A0E04) else tint.on).toArgb(), h.initials)),
                        contentDescription = h.name,
                        modifier = GlanceModifier.size(token).clickable(actionStartActivity(Intent(context, MainActivity::class.java).setAction(MainActivity.TERMINAL).putExtra(MainActivity.ID, h.id))),
                    )
                    Spacer(GlanceModifier.width(8.dp))
                }
            }
        }
    }
}

class StatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatusWidget()
}
