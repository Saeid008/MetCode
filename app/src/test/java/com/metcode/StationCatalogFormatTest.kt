package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationCatalogFormatTest {

    @Test
    fun builtInCatalogUsesEightColumnsAndStableUniqueWmoIds() {
        assertEquals(419, StationData.records.size)
        assertEquals(StationData.records.size, StationData.wmo.distinct().size)
        assertTrue(StationData.records.all { it.name.isNotBlank() && it.englishName.isNotBlank() })
        assertTrue(StationData.provinceCenterIcao.all { it in StationData.icao })
        assertEquals("OIMB", StationData.recordForWmo("40827")?.provinceCenterIcao)
    }

    @Test
    fun parsesRemoteStationDataSourceAndAllStationFields() {
        val source = "private const val RAW = \"\"\"\n" +
            "نهبندان - 40827|40827|KHMA|1188|31.53|60.03|Nehbandan|OIMB\n" +
            "بیرجند - 40809|40809|OIMB|1504|32.89056|59.28361|Birjand|OIMB\n" +
            "\"\"\""

        val stations = StationData.parseRemoteSource(source)

        assertEquals(2, stations.size)
        assertEquals("Nehbandan", stations[0].englishName)
        assertEquals("OIMB", stations[0].provinceCenterIcao)
        assertEquals(31.53, stations[0].latitude, 0.000001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRowsWithMissingFields() {
        StationData.parseRows("Nehbandan - 40827|40827|KHMA|1188|31.53|60.03|Nehbandan")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateWmoIdentifiers() {
        val duplicated = "Station One - 12345|12345|ABCD|100|35|51|Station One|ABCD\n" +
            "Station Two - 12345|12345|EFGH|200|36|52|Station Two|ABCD"
        StationData.parseRows(duplicated)
    }
}
