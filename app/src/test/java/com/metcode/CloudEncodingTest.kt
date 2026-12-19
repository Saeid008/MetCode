package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudEncodingTest {

    @Test
    fun cuAndCombinedAcAsLayersMatchFirstAwsPlusExample() {
        val layers = listOf(
            CloudTypes.CloudLayer(amount = "1", typeLabel = "CU1", heightM = 1200),
            CloudTypes.CloudLayer(amount = "6", typeLabel = "AC,AS7", heightM = 3000)
        )

        val mainGroup = CloudTypes.derive(layers)
        val supplementaryGroups = listOf(
            SynopEncoder.groupCloudLayer(
                oktas = 1,
                genus = CloudTypes.genusDigit("CU1")!!,
                heightM = 1200
            ),
            SynopEncoder.groupCloudLayer(
                oktas = 6,
                genus = CloudTypes.genusDigit("AC,AS7")!!,
                heightM = 3000
            )
        )

        assertEquals(1, mainGroup.cl)
        assertEquals(7, mainGroup.cm)
        assertEquals(0, mainGroup.ch)
        assertEquals(listOf("81840", "86460"), supplementaryGroups)
    }

    @Test
    fun stratocumulusAndCirrostratusLayersMatchSecondAwsPlusExample() {
        val layers = listOf(
            CloudTypes.CloudLayer(amount = "3", typeLabel = "SC5", heightM = 1200),
            CloudTypes.CloudLayer(amount = "6", typeLabel = "CS6", heightM = 5700)
        )

        val mainGroup = CloudTypes.derive(layers)
        val supplementaryGroups = listOf(
            SynopEncoder.groupCloudLayer(
                oktas = 3,
                genus = CloudTypes.genusDigit("SC5")!!,
                heightM = 1200
            ),
            SynopEncoder.groupCloudLayer(
                oktas = 6,
                genus = CloudTypes.genusDigit("CS6")!!,
                heightM = 5700
            )
        )

        assertEquals(5, mainGroup.cl)
        assertEquals(0, mainGroup.cm)
        assertEquals(6, mainGroup.ch)
        assertEquals(listOf("83640", "86269"), supplementaryGroups)
    }

    @Test
    fun hshsTable1677UsesLowerCodeBetweenListedHeights() {
        assertEquals(69, CloudTypes.hshsCode(5700))
        assertEquals("86269", SynopEncoder.groupCloudLayer(6, 2, 5700))

        assertEquals(70, CloudTypes.hshsCode(6000))
        assertEquals("86270", SynopEncoder.groupCloudLayer(6, 2, 6000))
    }
}
