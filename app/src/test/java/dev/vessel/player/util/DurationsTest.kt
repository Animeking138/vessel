package dev.vessel.player.util

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationsTest {

    @Test
    fun minutesAndSeconds() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:09", formatDuration(9_000))
        assertEquals("12:34", formatDuration(754_000))
        assertEquals("59:59", formatDuration(3_599_000))
    }

    @Test
    fun hoursAppearOnlyWhenNeeded() {
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("2:05:03", formatDuration(7_503_000))
    }

    @Test
    fun negativesClampToZero() {
        assertEquals("0:00", formatDuration(-5_000))
    }

    @Test
    fun subSecondTruncates() {
        assertEquals("0:01", formatDuration(1_999))
    }
}
