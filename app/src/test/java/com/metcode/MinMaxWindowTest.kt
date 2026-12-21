package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Test

class MinMaxWindowTest {

    @Test
    fun elevenAndTwelveUtcSelectMaximumWindow() {
        val expected = MinMaxWindow(
            isMinimum = false,
            startDayOffset = 0,
            startHour = 11,
            endDayOffset = 0,
            endHour = 21
        )

        assertEquals(expected, MinMaxWindowSelector.forUtcHour(11))
        assertEquals(expected, MinMaxWindowSelector.forUtcHour(12))
        assertEquals(expected, MinMaxWindowSelector.forUtcHour(20))
    }

    @Test
    fun twentyOneUtcSelectsMinimumWindowStartingOnSameDate() {
        assertEquals(
            MinMaxWindow(
                isMinimum = true,
                startDayOffset = 0,
                startHour = 21,
                endDayOffset = 1,
                endHour = 11
            ),
            MinMaxWindowSelector.forUtcHour(21)
        )
    }

    @Test
    fun fiveUtcSelectsMinimumWindowStartingOnPreviousDate() {
        val expected = MinMaxWindow(
            isMinimum = true,
            startDayOffset = -1,
            startHour = 21,
            endDayOffset = 0,
            endHour = 11
        )

        assertEquals(expected, MinMaxWindowSelector.forUtcHour(5))
        assertEquals(expected, MinMaxWindowSelector.forUtcHour(0))
        assertEquals(expected, MinMaxWindowSelector.forUtcHour(10))
    }


    @Test
    fun exactUtcBoundariesSwitchWindowsAtElevenAndTwentyOne() {
        fun instant(hour: Int, minute: Int): Long =
            java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(2026, java.util.Calendar.DECEMBER, 21, hour, minute, 0)
            }.timeInMillis

        assertEquals(
            MinMaxWindow(true, -1, 21, 0, 11),
            MinMaxWindowSelector.forUtcInstant(instant(10, 59))
        )
        assertEquals(
            MinMaxWindow(false, 0, 11, 0, 21),
            MinMaxWindowSelector.forUtcInstant(instant(11, 0))
        )
        assertEquals(
            MinMaxWindow(false, 0, 11, 0, 21),
            MinMaxWindowSelector.forUtcInstant(instant(20, 59))
        )
        assertEquals(
            MinMaxWindow(true, 0, 21, 1, 11),
            MinMaxWindowSelector.forUtcInstant(instant(21, 0))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHourOutsideUtcDay() {
        MinMaxWindowSelector.forUtcHour(24)
    }
}
