package io.github.panperyskop.burrow.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.panperyskop.burrow.BurrowApp
import io.github.panperyskop.burrow.core.ProblemItem

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CLOSE_ALL -> {
                val core = (context.applicationContext as BurrowApp).core
                core.sessions.closeAll()
                core.act { core.burrow.stopAllTunnels() }
            }
            RESTART -> {
                val key = intent.getStringExtra(KEY) ?: return
                val request = OneTimeWorkRequestBuilder<RestartWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setInputData(
                        workDataOf(
                            KEY to key,
                            HOST to intent.getStringExtra(HOST),
                            APP to intent.getStringExtra(APP),
                            SERVICE to intent.getStringExtra(SERVICE),
                            KIND to intent.getStringExtra(KIND),
                        ),
                    )
                    .build()
                Notices.working(context, key, "Restarting ${intent.getStringExtra(SERVICE) ?: "the app"}")
                WorkManager.getInstance(context).enqueueUniqueWork("restart-$key", ExistingWorkPolicy.KEEP, request)
            }
        }
    }

    companion object {
        const val CLOSE_ALL = "io.github.panperyskop.burrow.CLOSE_ALL"
        const val RESTART = "io.github.panperyskop.burrow.RESTART"
        const val KEY = "key"
        const val HOST = "host"
        const val APP = "app"
        const val SERVICE = "service"
        const val KIND = "kind"

        fun intent(context: Context, action: String): PendingIntent = pending(context, action, Intent(context, ActionReceiver::class.java).setAction(action))

        fun restart(context: Context, problem: ProblemItem): PendingIntent = pending(
            context,
            RESTART + problem.key,
            Intent(context, ActionReceiver::class.java)
                .setAction(RESTART)
                .putExtra(KEY, problem.key)
                .putExtra(HOST, problem.hostId)
                .putExtra(APP, problem.appId)
                .putExtra(SERVICE, problem.service)
                .putExtra(KIND, problem.serviceKind?.name),
        )

        private fun pending(context: Context, id: String, intent: Intent) =
            PendingIntent.getBroadcast(context, id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
