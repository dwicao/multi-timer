package com.dwicao.multitimer

import org.junit.Assert.assertEquals
import org.junit.Test

class TimerFormatTest {
    @Test
    fun tickerFormatsMinutesSeconds() {
        assertEquals("0:00", TimerFormat.remainingTicker(0))
        assertEquals("0:01", TimerFormat.remainingTicker(1_000))
        assertEquals("1:00", TimerFormat.remainingTicker(60_000))
        assertEquals("5:30", TimerFormat.remainingTicker(330_000))
    }

    @Test
    fun tickerRoundsUpPartialSecondAndShowsHours() {
        assertEquals("0:01", TimerFormat.remainingTicker(500))
        assertEquals("1:00:00", TimerFormat.remainingTicker(3_600_000))
        assertEquals("1:02:03", TimerFormat.remainingTicker(3_723_000))
    }

    @Test
    fun tickerClampsNegative() {
        assertEquals("0:00", TimerFormat.remainingTicker(-5_000))
    }

    @Test
    fun durationLabels() {
        assertEquals("45s", TimerFormat.durationLabel(45_000))
        assertEquals("5m", TimerFormat.durationLabel(300_000))
        assertEquals("1m 30s", TimerFormat.durationLabel(90_000))
        assertEquals("1h", TimerFormat.durationLabel(3_600_000))
        assertEquals("1h 5m", TimerFormat.durationLabel(3_900_000))
    }
}
