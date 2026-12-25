package io.github.panperyskop.burrow.work

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.panperyskop.burrow.BurrowApp
import io.github.panperyskop.burrow.data.quietly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class KeepAliveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var awake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val core = (application as BurrowApp).core
        show(core.sessions.all.value.size, core.tunnels.value.count { it.running })
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "burrow:connections")
            .apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION")
        wifi = getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "burrow:connections")
            ?.apply { setReferenceCounted(false) }
        scope.launch {
            combine(core.sessions.all, core.tunnels, core.prefs.choices) { sessions, tunnels, choices ->
                Triple(sessions.size, tunnels.count { it.running }, choices.keepAwake)
            }.distinctUntilChanged().collect { (terminals, tunnels, hold) ->
                if (terminals + tunnels == 0) {
                    stopSelf()
                } else {
                    show(terminals, tunnels)
                    hold(hold)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        hold(false)
        scope.cancel()
        super.onDestroy()
    }

    private fun show(terminals: Int, tunnels: Int) {
        ServiceCompat.startForeground(
            this,
            Notices.RUNNING,
            Notices.running(this, terminals, tunnels),
            if (android.os.Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    private fun hold(on: Boolean) {
        val lock = awake ?: return
        if (on) {
            lock.acquire(HOLD_MS)
            wifi?.acquire()
        } else {
            if (lock.isHeld) lock.release()
            wifi?.takeIf { it.isHeld }?.release()
        }
    }

    companion object {
        private const val HOLD_MS = 6 * 60 * 60 * 1000L

        fun start(context: Context) {
            quietly { ContextCompat.startForegroundService(context, Intent(context, KeepAliveService::class.java)) }
        }
    }
}
