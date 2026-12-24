package com.dwicao.multitimer

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Fired by AlarmManager at each timer's wall-clock deadline. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val repo = context.appRepository()
        val events = repo.tick()
        events.forEach { AlertNotifier.fire(context, it) }
        AlarmScheduler.rescheduleAll(context, repo.currentTimers())
        TimerController.syncService(context, repo.currentTimers())
    }

    companion object {
        const val EXTRA_TIMER_ID = "timer_id"
    }
}

/** Notification actions: Restart / Dismiss (and service-side pause/resume hooks). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent ?: return
        val id = act.getStringExtra(TimerActions.EXTRA_TIMER_ID) ?: return
        val repo = context.appRepository()
        when (act.action) {
            TimerActions.RESTART -> {
                val timer = repo.currentTimers().firstOrNull { it.id == id }
                if (timer != null) repo.restart(timer)
                cancelFinished(context, id)
            }
            TimerActions.DISMISS -> {
                repo.dismiss(id)
                AlarmScheduler.cancel(context, id)
                cancelFinished(context, id)
            }
            TimerActions.PAUSE -> repo.pause(id)
            TimerActions.RESUME -> repo.resume(id)
        }
        AlarmScheduler.rescheduleAll(context, repo.currentTimers())
        TimerController.syncService(context, repo.currentTimers())
    }

    private fun cancelFinished(context: Context, timerId: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(AlertNotifier.finishedNotificationId(timerId))
    }
}

/** After reboot: engine state was restored by Application init; re-arm alarms/service. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val repo = context.appRepository()
        val events = repo.tick()
        events.forEach { AlertNotifier.fire(context, it) }
        AlarmScheduler.rescheduleAll(context, repo.currentTimers())
        // Starting a specialUse FGS from BOOT_COMPLETED may be rejected on
        // some Android versions/OEMs; exact alarms still guarantee expiry.
        TimerController.syncService(context, repo.currentTimers())
    }
}
