package com.dwicao.multitimer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import androidx.core.app.NotificationCompat

object TimerActions {
    const val RESTART = "com.dwicao.multitimer.action.RESTART"
    const val DISMISS = "com.dwicao.multitimer.action.DISMISS"
    const val PAUSE = "com.dwicao.multitimer.action.PAUSE"
    const val RESUME = "com.dwicao.multitimer.action.RESUME"
    const val EXTRA_TIMER_ID = "timer_id"
}

object AlertNotifier {
    const val CHANNEL_RUNNING = "timers_running"
    const val CHANNEL_FINISHED = "timers_finished"
    const val RUNNING_NOTIFICATION_ID = 1001

    fun finishedNotificationId(timerId: String): Int =
        100_000 + (timerId.hashCode() and 0x3fffffff)

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RUNNING, "Running timers", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Countdowns currently running" }
        )
        val alarmSound: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_FINISHED, "Timer finished", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a timer finishes"
                setSound(alarmSound, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 150, 300, 150, 300)
            }
        )
    }

    fun runningNotification(context: Context, timers: List<TimerUiState>): android.app.Notification {
        val running = timers.filter { it.status == TimerStatus.RUNNING }
        val nearest = running.minByOrNull { it.remainingMs }
        val title = nearest?.let {
            "${it.name} · ${TimerFormat.remainingTicker(it.remainingMs)}"
        } ?: "Multi Timer"
        val text = when (running.size) {
            0 -> "No timers running"
            1 -> "1 timer running"
            else -> "${running.size} timers running"
        }
        return NotificationCompat.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context))
            .build()
    }

    /** Alert for one expiry event: full alert on final finish, shorter on cycle rollover. */
    fun fire(context: Context, event: TickEventUi) {
        ensureChannels(context)
        val state = event.state
        val title = if (event.finalFinished) {
            "${state.name} — time's up!"
        } else {
            "${state.name} — cycle ${state.repeatsDone} done, next started"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_FINISHED)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(TimerFormat.durationLabel(state.durationMs))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$title\nDuration: ${TimerFormat.durationLabel(state.durationMs)}")
            )
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(context))
        if (event.finalFinished) {
            builder.addAction(0, "Run again", actionIntent(context, TimerActions.RESTART, state.id, 1))
            builder.addAction(0, "Delete", actionIntent(context, TimerActions.DISMISS, state.id, 2))
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(finishedNotificationId(state.id), builder.build())
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(context: Context, action: String, timerId: String, slot: Int): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).apply {
            this.action = action
            putExtra(TimerActions.EXTRA_TIMER_ID, timerId)
        }
        return PendingIntent.getBroadcast(
            context,
            (timerId.hashCode() and 0xffff) * 4 + slot,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

}
