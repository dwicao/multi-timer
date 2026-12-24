package com.dwicao.multitimer

import android.app.Application
import android.content.Context
import androidx.core.content.ContextCompat

class MultiTimerApp : Application() {
    lateinit var repository: TimerRepository
        private set

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
        repository = TimerRepository(this)
    }
}

fun Context.appRepository(): TimerRepository =
    (applicationContext as MultiTimerApp).repository

/** Starts/stops the ticker service to match whether anything is running. */
object TimerController {
    fun syncService(context: Context, timers: List<TimerUiState>) {
        val anyRunning = timers.any { it.status == TimerStatus.RUNNING }
        if (anyRunning) {
            runCatching {
                ContextCompat.startForegroundService(
                    context, android.content.Intent(context, TimerService::class.java)
                )
            }
        } else {
            runCatching {
                context.stopService(android.content.Intent(context, TimerService::class.java))
            }
        }
    }

    fun syncService(context: Context) {
        syncService(context, context.appRepository().currentTimers())
    }
}
