package com.dwicao.multitimer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * One exact alarm per running timer is the authoritative expiry trigger:
 * it fires even if the ticker service was killed or the device is in Doze.
 */
object AlarmScheduler {

    fun rescheduleAll(context: Context, timers: List<TimerUiState>) {
        timers.forEach { timer ->
            if (timer.status == TimerStatus.RUNNING && timer.endsWallMs > 0) {
                schedule(context, timer)
            } else {
                cancel(context, timer.id)
            }
        }
    }

    fun schedule(context: Context, timer: TimerUiState) {
        if (timer.endsWallMs <= 0) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, timer.id)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            am.canScheduleExactAlarms()
        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, timer.endsWallMs, pi
                )
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endsWallMs, pi)
            }
        } catch (e: SecurityException) {
            // Exact-alarm permission revoked between check and set: fall back.
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endsWallMs, pi)
            }
        }
    }

    fun cancel(context: Context, id: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, id)
        runCatching { am.cancel(pi) }
        pi.cancel()
    }

    /** True when exact alarms may be scheduled right now (API 31+). */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun pendingIntent(context: Context, timerId: String): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_TIMER_ID, timerId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(timerId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestCode(timerId: String): Int =
        timerId.hashCode() and 0x7fffffff
}
