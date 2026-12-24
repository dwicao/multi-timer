package com.dwicao.multitimer

/** Timers split for display: Active (Running + Paused) before Finished. */
data class TimerSections(
    val active: List<TimerUiState>,
    val finished: List<TimerUiState>,
)

/** Pure grouping for the home grid; preserves the input (creation) order within each section. */
object TimerGrouping {
    fun group(timers: List<TimerUiState>): TimerSections = TimerSections(
        active = timers.filter { it.status != TimerStatus.FINISHED },
        finished = timers.filter { it.status == TimerStatus.FINISHED },
    )
}
