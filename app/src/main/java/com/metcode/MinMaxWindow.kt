package com.metcode

import java.util.Calendar
import java.util.TimeZone

/**
 * UTC observation window used to decide which MinMax report is currently active.
 *
 * Day offsets are relative to the saved observation's UTC date.
 * Both windows use an inclusive start and an exclusive end:
 *  - Maximum: 11:00 <= time < 21:00 UTC.
 *  - Minimum: 21:00 <= time < 11:00 UTC on the following day.
 */
data class MinMaxWindow(
    val isMinimum: Boolean,
    val startDayOffset: Int,
    val startHour: Int,
    val endDayOffset: Int,
    val endHour: Int
)

object MinMaxWindowSelector {
    /** Selects the window from an hour that has already been read in UTC. */
    fun forUtcHour(hour: Int): MinMaxWindow {
        require(hour in 0..23) { "UTC hour must be between 0 and 23" }

        return when {
            hour in 11..20 -> MinMaxWindow(
                isMinimum = false,
                startDayOffset = 0,
                startHour = 11,
                endDayOffset = 0,
                endHour = 21
            )
            hour >= 21 -> MinMaxWindow(
                isMinimum = true,
                startDayOffset = 0,
                startHour = 21,
                endDayOffset = 1,
                endHour = 11
            )
            else -> MinMaxWindow(
                isMinimum = true,
                startDayOffset = -1,
                startHour = 21,
                endDayOffset = 0,
                endHour = 11
            )
        }
    }

    /** Converts an absolute device-clock instant to UTC before selecting its window. */
    fun forUtcInstant(instantMillis: Long): MinMaxWindow {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = instantMillis
        }
        return forUtcHour(utc.get(Calendar.HOUR_OF_DAY))
    }
}
