package com.dwicao.multitimer

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground ticker: keeps the running-timers notification live and
 * refreshes the engine every 250ms while at least one timer runs.
 * Expiry correctness does not depend on this service (exact alarms are
 * the backstop); it stops itself when nothing is running.
 */
class TimerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = appRepository()
        val timers = repo.currentTimers()
        startForegroundCompat(AlertNotifier.runningNotification(this, timers))
        if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    delay(250)
                    val events = repo.tick()
                    events.forEach { AlertNotifier.fire(this@TimerService, it) }
                    val running = repo.runningTimers()
                    if (running.isEmpty()) {
                        stopSelf()
                        break
                    }
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(
                        AlertNotifier.RUNNING_NOTIFICATION_ID,
                        AlertNotifier.runningNotification(this@TimerService, running),
                    )
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AlertNotifier.RUNNING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(AlertNotifier.RUNNING_NOTIFICATION_ID, notification)
        }
    }
}
