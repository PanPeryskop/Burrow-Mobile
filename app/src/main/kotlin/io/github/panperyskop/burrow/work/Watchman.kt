package io.github.panperyskop.burrow.work

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.panperyskop.burrow.BurrowApp
import io.github.panperyskop.burrow.core.ServiceAction
import io.github.panperyskop.burrow.core.ServiceKind
import io.github.panperyskop.burrow.core.Topic
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.data.Mirror
import io.github.panperyskop.burrow.data.PhoneFiles
import io.github.panperyskop.burrow.data.plain
import io.github.panperyskop.burrow.data.quietly
import io.github.panperyskop.burrow.widget.StatusWidget
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object Watchman {
    private const val NAME = "alerts"
    private const val SHORTEST = 15L

    fun follow(context: Context, core: Core) {
        core.scope.launch(Dispatchers.Main) {
            combine(core.sessions.all, core.tunnels) { sessions, tunnels -> sessions.isNotEmpty() || tunnels.any { it.running } }
                .distinctUntilChanged()
                .collect { if (it) KeepAliveService.start(context) }
        }
        core.scope.launch {
            combine(core.problems, core.hosts) { problems, hosts -> problems.map { it.key } to hosts.map { it.id to it.name } }
                .distinctUntilChanged()
                .collect { quietly { StatusWidget().updateAll(context) } }
        }
        core.scope.launch {
            core.hosts.collect { quietly { Shortcuts.refresh(context, it) } }
        }
        core.scope.launch(Dispatchers.Main) {
            var ticking: Job? = null
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START) {
                        ticking = core.scope.launch(Dispatchers.IO) { tend(context, core) }
                    } else if (event == Lifecycle.Event.ON_STOP) {
                        ticking?.cancel()
                    }
                },
            )
        }
    }

    fun plan(context: Context, core: Core) {
        val choices = core.burrow.alertChoices()
        val folder = core.prefs.choices.value.folder.isNotEmpty()
        val work = WorkManager.getInstance(context)
        if (!choices.enabled && !folder) {
            work.cancelUniqueWork(NAME)
            return
        }
        val minutes = maxOf(SHORTEST, choices.everyMins.toLong())
        val request = PeriodicWorkRequestBuilder<CheckWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    suspend fun round(context: Context, core: Core, byHand: Boolean) {
        val round = core.burrow.checkEverything(byHand)
        core.poke(Topic.ALERTS)
        Notices.recovered(context, round.recovered)
        if (!byHand) round.fresh.forEach { p -> Notices.problem(context, p, p.hostId?.let(core::host)) }
    }

    private suspend fun tend(context: Context, core: Core) {
        core.gate.first { it == Door.Open }
        plan(context, core)
        PhoneFiles.clean(context)
        core.scope.launch(currentCoroutineContext()) {
            core.tick(Topic.SYNC).collect {
                quietly { core.burrow.keepSyncing() }
                delay(SETTLE_MS)
            }
        }
        var turn = 0
        while (currentCoroutineContext().isActive) {
            quietly { core.burrow.keepSyncing() }
            if (turn % FOLDER_EVERY == 0) quietly { Mirror.round(context, core) }
            turn++
            delay(TICK_MS)
        }
    }

    private const val SETTLE_MS = 700L
    private const val TICK_MS = 20_000L
    private const val FOLDER_EVERY = 9
}

class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val core = (applicationContext as BurrowApp).core
        if (core.open() != Door.Open) return Result.success()
        core.hosts.first { it.isNotEmpty() || core.burrow.hosts().isEmpty() }
        quietly { Mirror.round(applicationContext, core) }
        if (core.burrow.alertChoices().enabled) quietly { Watchman.round(applicationContext, core, byHand = false) }
        return Result.success()
    }
}

class RestartWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo() = androidx.work.ForegroundInfo(Notices.RUNNING + 1, Notices.running(applicationContext, 1, 0))

    override suspend fun doWork(): Result {
        val core = (applicationContext as BurrowApp).core
        val key = inputData.getString(ActionReceiver.KEY) ?: return Result.failure()
        val host = inputData.getString(ActionReceiver.HOST)
        val app = inputData.getString(ActionReceiver.APP)
        val service = inputData.getString(ActionReceiver.SERVICE)
        val kind = inputData.getString(ActionReceiver.KIND)?.let(ServiceKind::valueOf)
        if (core.open() != Door.Open) {
            Notices.result(applicationContext, key, "Burrow is locked", "Open Burrow with your master password and restart it there.")
            return Result.success()
        }
        runCatching {
            if (app != null) {
                core.burrow.restartApp(app)
                val now = core.burrow.appStatus(app)
                if (now.responding) "It responds again." else "Restarted, but it does not respond yet. Look at the logs."
            } else {
                core.burrow.serviceAction(host!!, kind!!, service!!, ServiceAction.RESTART)
            }
        }.fold(
            { Notices.result(applicationContext, key, "${service ?: "The app"} was restarted", it.ifBlank { "It is running." }) },
            { Notices.result(applicationContext, key, "${service ?: "The app"} was not restarted", it.plain) },
        )
        quietly { Watchman.round(applicationContext, core, byHand = true) }
        return Result.success()
    }
}
