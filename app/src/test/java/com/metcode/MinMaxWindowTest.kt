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

        assertEquals(expected, MinMaxWindowSelector.forObservationHour(11))
        assertEquals(expected, MinMaxWindowSelector.forObservationHour(12))
        assertEquals(expected, MinMaxWindowSelector.forObservationHour(20))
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
            MinMaxWindowSelector.forObservationHour(21)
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

        assertEquals(expected, MinMaxWindowSelector.forObservationHour(5))
        assertEquals(expected, MinMaxWindowSelector.forObservationHour(0))
        assertEquals(expected, MinMaxWindowSelector.forObservationHour(10))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHourOutsideUtcDay() {
        MinMaxWindowSelector.forObservationHour(24)
    }
}
