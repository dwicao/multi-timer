package com.dwicao.multitimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerGroupingTest {
    private fun timer(id: String, status: TimerStatus) = TimerUiState(
        id = id,
        name = id,
        durationMs = 60_000,
        remainingMs = if (status == TimerStatus.FINISHED) 0 else 30_000,
        status = status,
        repeatsDone = 0,
        repeatTotal = 1,
        colorArgb = 0,
        soundUri = null,
        endsWallMs = 0,
        progress = 0.5f,
    )

    @Test
    fun splitsActiveAndFinishedPreservingOrder() {
        val timers = listOf(
            timer("a", TimerStatus.RUNNING),
            timer("b", TimerStatus.FINISHED),
            timer("c", TimerStatus.PAUSED),
            timer("d", TimerStatus.FINISHED),
            timer("e", TimerStatus.RUNNING),
        )
        val sections = TimerGrouping.group(timers)
        assertEquals(listOf("a", "c", "e"), sections.active.map { it.id })
        assertEquals(listOf("b", "d"), sections.finished.map { it.id })
    }

    @Test
    fun emptyInputGivesEmptySections() {
        val sections = TimerGrouping.group(emptyList())
        assertTrue(sections.active.isEmpty())
        assertTrue(sections.finished.isEmpty())
    }

    @Test
    fun allFinishedStaysFinishedOnly() {
        val sections = TimerGrouping.group(
            listOf(timer("x", TimerStatus.FINISHED), timer("y", TimerStatus.FINISHED))
        )
        assertTrue(sections.active.isEmpty())
        assertEquals(listOf("x", "y"), sections.finished.map { it.id })
    }
}
