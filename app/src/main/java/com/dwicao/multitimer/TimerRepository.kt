package com.dwicao.multitimer

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

object Now {
    fun elapsedMs(): Long = SystemClock.elapsedRealtime()
    fun wallMs(): Long = System.currentTimeMillis()
}

/**
 * Single owner of engine state. Every mutation goes through here so the
 * Rust engine, the persisted snapshot file, the UI `StateFlow`, exact
 * alarms, and the foreground service can never disagree.
 *
 * All public methods are `@Synchronized`: the UI ticker, the foreground
 * service ticker, and alarm receivers may all tick concurrently, and the
 * engine guarantees each expiry cycle is emitted exactly once.
 */
class TimerRepository(private val appContext: Context) {
    private val stateFile = File(appContext.filesDir, "timers-state.json")

    private val _timers = MutableStateFlow<List<TimerUiState>>(emptyList())
    val timers: StateFlow<List<TimerUiState>> = _timers.asStateFlow()

    private val _events = MutableSharedFlow<TickEventUi>(extraBufferCapacity = 32)
    val events: SharedFlow<TickEventUi> = _events.asSharedFlow()

    init {
        restore()
    }

    @Synchronized
    fun create(spec: TimerSpecData): TimerUiState {
        val state = NativeEngine.create(spec, Now.elapsedMs(), Now.wallMs())
        afterMutation()
        return state
    }

    @Synchronized
    fun pause(id: String) {
        runCatching { NativeEngine.pause(id, Now.elapsedMs()) }
        afterMutation()
    }

    @Synchronized
    fun resume(id: String) {
        runCatching { NativeEngine.resume(id, Now.elapsedMs(), Now.wallMs()) }
        afterMutation()
    }

    @Synchronized
    fun addTime(id: String, deltaMs: Long) {
        runCatching { NativeEngine.addTime(id, deltaMs, Now.elapsedMs(), Now.wallMs()) }
        afterMutation()
    }

    @Synchronized
    fun dismiss(id: String) {
        runCatching { NativeEngine.dismiss(id) }
        afterMutation()
    }

    /** Restart a finished (or any) timer as a fresh timer with same settings. */
    @Synchronized
    fun restart(old: TimerUiState) {
        val spec = TimerSpecData(
            id = UUID.randomUUID().toString(),
            name = old.name,
            durationMs = old.durationMs,
            colorArgb = old.colorArgb,
            repeatTotal = old.repeatTotal,
            soundUri = old.soundUri,
        )
        runCatching { NativeEngine.dismiss(old.id) }
        runCatching { NativeEngine.create(spec, Now.elapsedMs(), Now.wallMs()) }
        afterMutation()
    }

    /**
     * Advance the engine to now. Returns expiry events produced by *this*
     * call; the caller (service or alarm receiver) is responsible for
     * alerting on them. Also republishes snapshots so the UI stays live
     * even if the service ticker is not running.
     */
    @Synchronized
    fun tick(): List<TickEventUi> {
        val events = runCatching { NativeEngine.tick(Now.elapsedMs(), Now.wallMs()) }
            .getOrDefault(emptyList())
        refresh()
        if (events.isNotEmpty()) {
            persist()
            events.forEach { _events.tryEmit(it) }
            AlarmScheduler.rescheduleAll(appContext, _timers.value)
        }
        return events
    }

    @Synchronized
    fun currentTimers(): List<TimerUiState> {
        refresh()
        return _timers.value
    }

    @Synchronized
    fun runningTimers(): List<TimerUiState> =
        currentTimers().filter { it.status == TimerStatus.RUNNING }

    private fun afterMutation() {
        refresh()
        persist()
        AlarmScheduler.rescheduleAll(appContext, _timers.value)
        TimerController.syncService(appContext, _timers.value)
    }

    private fun refresh() {
        _timers.value = runCatching { NativeEngine.all(Now.elapsedMs()) }
            .getOrDefault(emptyList())
    }

    private fun persist() {
        runCatching {
            val tmp = File(appContext.filesDir, "timers-state.json.tmp")
            tmp.writeText(NativeEngine.exportState())
            tmp.renameTo(stateFile)
        }
    }

    private fun restore() {
        runCatching {
            if (stateFile.exists()) {
                val saved = stateFile.readText()
                if (saved.isNotBlank()) {
                    NativeEngine.importState(saved, Now.elapsedMs(), Now.wallMs())
                }
            }
        }
        refresh()
    }
}
