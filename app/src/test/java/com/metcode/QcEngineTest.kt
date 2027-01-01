package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QcEngineTest {

    @Test
    fun firstObservationWaitsForPreviousReport() {
        val result = QcEngine.evaluate(
            QcObservation(20.0, 12.0, 60.0, 900.0, 3.0, 5.0),
            null
        )

        assertEquals(QcStatus.NO_HISTORY, result.status)
        assertTrue(result.findings.isEmpty())
    }

    @Test
    fun missingComparableValuesKeepQcInWaitingState() {
        val current = QcObservation(20.0, null, null, null, null, null)
        val previous = QcObservation(null, null, null, null, null, null)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.NO_HISTORY, result.status)
    }
    @Test
    fun validValuesPassWhenPreviousHourlyReportIsAvailable() {
        val previous = QcObservation(20.0, 12.0, 60.0, 900.0, 3.0, 5.0)
        val current = QcObservation(22.0, 13.0, 58.0, 901.5, 4.0, 6.0)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.PASS, result.status)
        assertTrue(result.findings.isEmpty())
    }

    @Test
    fun airTemperatureChangeAboveOneHourWmoToleranceIsSuspect() {
        val previous = QcObservation(20.0, 12.0, 60.0, 900.0, 3.0, 5.0)
        val current = previous.copy(airTemperatureC = 24.1)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.SUSPECT, result.status)
        assertTrue(result.findings.any { it.messageEn.contains("Air temperature") })
    }

    @Test
    fun exactlyFourDegreesOfAirTemperatureChangeDoesNotTriggerTimeFlag() {
        val previous = QcObservation(20.0, 12.0, 60.0, 900.0, 3.0, 5.0)
        val current = previous.copy(airTemperatureC = 24.0)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.PASS, result.status)
    }

    @Test
    fun dewPointChangeAboveOneHourWmoToleranceIsSuspect() {
        val previous = QcObservation(20.0, 10.0, 60.0, 900.0, 3.0, 5.0)
        val current = previous.copy(dewPointC = 14.1, airTemperatureC = 20.0)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.SUSPECT, result.status)
        assertTrue(result.findings.any { it.messageEn.contains("Dew point changed") })
    }

    @Test
    fun stationPressureChangeAboveOneHourWmoToleranceIsSuspect() {
        val previous = QcObservation(20.0, 10.0, 60.0, 900.0, 3.0, 5.0)
        val current = previous.copy(stationPressureHpa = 903.1)

        val result = QcEngine.evaluate(current, previous)

        assertEquals(QcStatus.SUSPECT, result.status)
        assertTrue(result.findings.any { it.messageEn.contains("Station pressure") })
    }

    @Test
    fun dewPointHigherThanAirTemperatureIsAnError() {
        val result = QcEngine.evaluate(
            QcObservation(10.0, 11.0, 90.0, 900.0, 3.0, 5.0),
            null
        )

        assertEquals(QcStatus.ERROR, result.status)
        assertTrue(result.findings.any { it.messageEn.contains("higher than air temperature") })
    }

    @Test
    fun windGustBelowWindSpeedIsAnError() {
        val result = QcEngine.evaluate(
            QcObservation(20.0, 10.0, 60.0, 900.0, 12.0, 8.0),
            null
        )

        assertEquals(QcStatus.ERROR, result.status)
        assertTrue(result.findings.any { it.messageEn.contains("Wind gust is lower") })
    }

    @Test
    fun valuesOutsideBroadPhysicalRangesAreErrors() {
        val result = QcEngine.evaluate(
            QcObservation(85.0, 10.0, 110.0, 1200.0, 80.0, 160.0),
            null
        )

        assertEquals(QcStatus.ERROR, result.status)
        assertTrue(result.findings.size >= 5)
    }
}
