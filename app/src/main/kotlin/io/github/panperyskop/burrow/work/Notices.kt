package io.github.panperyskop.burrow.work

import android.annotation.SuppressLint
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.panperyskop.burrow.MainActivity
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.HostItem
import io.github.panperyskop.burrow.core.ProblemItem
import io.github.panperyskop.burrow.core.ProblemKind
import io.github.panperyskop.burrow.core.ServiceKind

object Notices {
    const val RUNNING = 1
    private const val LIVE = "live"
    private const val TROUBLE = "trouble"
    private const val GROUP = "problems"

    fun prepare(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(LIVE, "Open connections", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while terminals or tunnels are open"
                    setShowBadge(false)
                },
                NotificationChannel(TROUBLE, "Server alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "A server is down, a service stopped, a disk is filling up"
                },
            ),
        )
    }

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun running(context: Context, terminals: Int, tunnels: Int): Notification {
        val parts = listOfNotNull(
            count(terminals, "terminal", "terminals"),
            count(tunnels, "tunnel", "tunnels"),
        )
        return NotificationCompat.Builder(context, LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(parts.joinToString(" and ").ifEmpty { "Connecting" } + " open")
            .setContentIntent(open(context, MainActivity.OPEN))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Disconnect all", ActionReceiver.intent(context, ActionReceiver.CLOSE_ALL))
            .build()
    }

    fun problem(context: Context, problem: ProblemItem, host: HostItem?) {
        val service = problem.service
        val kind = problem.serviceKind
        val app = problem.appId
        val builder = NotificationCompat.Builder(context, TROUBLE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(problem, host))
            .setContentText(problem.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(problem.text))
            .setColor(0xFFD8452C.toInt())
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setContentIntent(open(context, MainActivity.PROBLEM, problem.key))
        when {
            service != null && kind != null && problem.hostId != null -> {
                builder.addAction(restart(context, problem))
                builder.addAction(0, "Logs", open(context, MainActivity.PROBLEM, problem.key))
            }
            app != null -> {
                builder.addAction(restart(context, problem))
                builder.addAction(0, "Logs and rollback", open(context, MainActivity.PROBLEM, problem.key))
            }
            problem.hostId != null && problem.kind != ProblemKind.DOWN ->
                builder.addAction(0, "Open terminal", open(context, MainActivity.TERMINAL, problem.hostId))
        }
        post(context, problem.key.hashCode(), builder.build())
    }

    fun recovered(context: Context, keys: List<String>) {
        val manager = NotificationManagerCompat.from(context)
        keys.forEach { manager.cancel(it.hashCode()) }
    }

    fun result(context: Context, key: String, title: String, text: String) {
        post(
            context,
            key.hashCode(),
            NotificationCompat.Builder(context, TROUBLE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open(context, MainActivity.PROBLEM, key))
                .build(),
        )
    }

    fun working(context: Context, key: String, text: String) {
        post(
            context,
            key.hashCode(),
            NotificationCompat.Builder(context, TROUBLE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(text)
                .setProgress(0, 0, true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    private fun restart(context: Context, problem: ProblemItem) =
        NotificationCompat.Action.Builder(0, "Restart", ActionReceiver.restart(context, problem)).setAuthenticationRequired(true).build()

    fun title(problem: ProblemItem, host: HostItem?): String {
        val name = host?.name
        return when (problem.kind) {
            ProblemKind.DOWN -> "${name ?: "A server"} is down"
            ProblemKind.DISK -> "${name ?: "A server"} is running out of disk"
            ProblemKind.SERVICE -> "${problem.service ?: "A service"} stopped" + (name?.let { " on $it" } ?: "")
            ProblemKind.CERTIFICATE -> "A certificate needs attention"
            ProblemKind.SITE -> "A site does not respond"
            ProblemKind.OFFLINE -> "This phone is offline"
        }
    }

    fun kindName(kind: ServiceKind) = when (kind) {
        ServiceKind.PM2 -> "PM2"
        ServiceKind.DOCKER -> "Docker"
        ServiceKind.SYSTEMD -> "systemd"
    }

    fun open(context: Context, action: String, id: String? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(action).putExtra(MainActivity.ID, id)
        return PendingIntent.getActivity(context, (action + id).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, notification: Notification) {
        if (allowed(context)) NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun count(n: Int, one: String, many: String): String? = when (n) {
        0 -> null
        1 -> "1 $one"
        else -> "$n $many"
    }
}
