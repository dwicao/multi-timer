package com.dwicao.multitimer

import org.json.JSONArray
import org.json.JSONObject

/** JNI entry points into `libmultitimer_ffi.so` (Rust `multitimer-ffi` crate). */
object NativeBridge {
    init {
        System.loadLibrary("multitimer_ffi")
    }

    @JvmStatic
    external fun nativeCreate(specJson: String, nowElapsedMs: Long, nowWallMs: Long): String

    @JvmStatic
    external fun nativePause(id: String, nowElapsedMs: Long): String

    @JvmStatic
    external fun nativeResume(id: String, nowElapsedMs: Long, nowWallMs: Long): String

    @JvmStatic
    external fun nativeReset(id: String, nowElapsedMs: Long, nowWallMs: Long): String

    @JvmStatic
    external fun nativeAddTime(id: String, deltaMs: Long, nowElapsedMs: Long, nowWallMs: Long): String

    @JvmStatic
    external fun nativeDismiss(id: String): String

    @JvmStatic
    external fun nativeTick(nowElapsedMs: Long, nowWallMs: Long): String

    @JvmStatic
    external fun nativeAll(nowElapsedMs: Long): String

    @JvmStatic
    external fun nativeSnapshot(id: String, nowElapsedMs: Long): String

    @JvmStatic
    external fun nativeExportState(): String

    @JvmStatic
    external fun nativeImportState(json: String, nowElapsedMs: Long, nowWallMs: Long): String
}

data class TimerSpecData(
    val id: String,
    val name: String,
    val durationMs: Long,
    val colorArgb: Long,
    val repeatTotal: Long,
    val soundUri: String? = null,
) {
    fun toJson(): String = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("duration_ms", durationMs)
        .put("color_argb", colorArgb)
        .put("repeat_total", repeatTotal)
        .put("sound_uri", soundUri ?: JSONObject.NULL)
        .toString()
}

enum class TimerStatus { RUNNING, PAUSED, FINISHED }

data class TimerUiState(
    val id: String,
    val name: String,
    val durationMs: Long,
    val remainingMs: Long,
    val status: TimerStatus,
    val repeatsDone: Long,
    val repeatTotal: Long,
    val colorArgb: Long,
    val soundUri: String?,
    val endsWallMs: Long,
    val progress: Float,
)

data class TickEventUi(
    val id: String,
    val cycleFinished: Boolean,
    val finalFinished: Boolean,
    val state: TimerUiState,
)

private fun JSONObject.toTimerUiState(): TimerUiState = TimerUiState(
    id = getString("id"),
    name = getString("name"),
    durationMs = getLong("duration_ms"),
    remainingMs = getLong("remaining_ms"),
    status = when (getString("status")) {
        "paused" -> TimerStatus.PAUSED
        "finished" -> TimerStatus.FINISHED
        else -> TimerStatus.RUNNING
    },
    repeatsDone = getLong("repeats_done"),
    repeatTotal = getLong("repeat_total"),
    colorArgb = getLong("color_argb"),
    soundUri = if (isNull("sound_uri")) null else getString("sound_uri"),
    endsWallMs = getLong("ends_wall_ms"),
    progress = getDouble("progress").toFloat(),
)

private fun checkError(raw: String): JSONObject {
    val obj = JSONObject(raw)
    if (obj.has("error")) {
        throw IllegalStateException("Rust engine: ${obj.optString("error")}")
    }
    return obj
}

/** Kotlin facade over the Rust engine. All methods are cheap JNI+JSON calls. */
object NativeEngine {
    fun create(spec: TimerSpecData, nowElapsedMs: Long, nowWallMs: Long): TimerUiState =
        checkError(NativeBridge.nativeCreate(spec.toJson(), nowElapsedMs, nowWallMs)).toTimerUiState()

    fun pause(id: String, nowElapsedMs: Long): TimerUiState =
        checkError(NativeBridge.nativePause(id, nowElapsedMs)).toTimerUiState()

    fun resume(id: String, nowElapsedMs: Long, nowWallMs: Long): TimerUiState =
        checkError(NativeBridge.nativeResume(id, nowElapsedMs, nowWallMs)).toTimerUiState()

    fun reset(id: String, nowElapsedMs: Long, nowWallMs: Long): TimerUiState =
        checkError(NativeBridge.nativeReset(id, nowElapsedMs, nowWallMs)).toTimerUiState()

    fun addTime(id: String, deltaMs: Long, nowElapsedMs: Long, nowWallMs: Long): TimerUiState =
        checkError(NativeBridge.nativeAddTime(id, deltaMs, nowElapsedMs, nowWallMs)).toTimerUiState()

    fun dismiss(id: String): Boolean =
        checkError(NativeBridge.nativeDismiss(id)).optBoolean("dismissed", false)

    fun tick(nowElapsedMs: Long, nowWallMs: Long): List<TickEventUi> {
        val arr = JSONArray(NativeBridge.nativeTick(nowElapsedMs, nowWallMs))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TickEventUi(
                id = o.getString("id"),
                cycleFinished = o.optBoolean("cycle_finished", false),
                finalFinished = o.optBoolean("final_finished", false),
                state = o.getJSONObject("state").toTimerUiState(),
            )
        }
    }

    fun all(nowElapsedMs: Long): List<TimerUiState> {
        val arr = JSONArray(NativeBridge.nativeAll(nowElapsedMs))
        return (0 until arr.length()).map { arr.getJSONObject(it).toTimerUiState() }
    }

    fun exportState(): String = NativeBridge.nativeExportState()

    fun importState(json: String, nowElapsedMs: Long, nowWallMs: Long) {
        checkError(NativeBridge.nativeImportState(json, nowElapsedMs, nowWallMs))
    }
}
