package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationEnglishNamesTest {

    @Test
    fun everyStationHasNonBlankEnglishNameWithoutArabicScript() {
        assertEquals(419, StationData.names.size)
        assertEquals(StationData.wmo.size, StationData.wmo.distinct().size)
        assertEquals(StationData.wmo.toSet(), StationEnglishNames.byWmo.keys)

        val arabicScript = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF]")
        for (wmo in StationData.wmo) {
            val englishName = StationEnglishNames.byWmo.getValue(wmo)
            assertTrue("Blank English name for WMO $wmo", englishName.isNotBlank())
            assertFalse("Arabic-script character in $wmo: $englishName", arabicScript.containsMatchIn(englishName))
        }
    }

    @Test
    fun languageSpecificSearchReturnsOriginalIndicesIncludingDuplicateNames() {
        val englishNames = StationData.names.indices.map { index ->
            StationEnglishNames.byWmo.getValue(StationData.wmo[index])
        }
        val persianNames = StationData.names

        val mashhad = StationData.wmo.indexOf("40745")
        assertTrue(StationNameAdapter.matchingIndices("mash", englishNames).contains(mashhad))
        assertTrue(StationNameAdapter.matchingIndices("مشهد", persianNames).contains(mashhad))

        val duplicateIndices = StationNameAdapter.matchingIndices("same", listOf("Same Station", "Same Station"))
        assertEquals(listOf(0, 1), duplicateIndices)
    }

    @Test
    fun stationIdentityAndMetadataMatchThePreChangeSnapshot() {
        val records = StationData.names.indices.joinToString("\\n") { index ->
            listOf(
                StationData.names[index],
                StationData.wmo[index],
                StationData.icao[index],
                StationData.heightsM[index].toString(),
                StationData.latN[index].toString(),
                StationData.lonE[index].toString()
            ).joinToString("|")
        }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(records.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals("23c3d415f51114d5b9dc158fca7a624825bdfc0dd5c56ab03a5889465beb072a", digest)
    }
}
