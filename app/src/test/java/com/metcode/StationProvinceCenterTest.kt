package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationProvinceCenterTest {

    @Test
    fun nehbandanUsesSouthKhorasanCentreCode() {
        val stationIndex = StationData.wmo.indexOf("40827")
        assertTrue("Nehbandan must exist in the station database", stationIndex >= 0)
        assertEquals("OIMB", StationData.provinceCenterIcao[stationIndex])
    }

    @Test
    fun everyStationHasAProvincialCentreCode() {
        assertEquals(StationData.names.size, StationData.provinceCenterIcao.size)
        assertTrue(StationData.provinceCenterIcao.all { it.matches(Regex("[A-Z0-9]{4}")) })
    }
}
