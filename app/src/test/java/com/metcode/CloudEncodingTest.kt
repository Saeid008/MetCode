package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudEncodingTest {

    @Test
    fun combinedAcAsLayerUsesWmoTieBreakAndKeepsCm7() {
        val layer = CloudTypes.CloudLayer(
            amount = "6",
            typeLabel = "AC,AS7",
            heightM = 3000
        )

        val mainGroup = CloudTypes.derive(listOf(layer))
        val supplementaryGroup = SynopEncoder.groupCloudLayer(
            oktas = 6,
            genus = CloudTypes.genusDigit(layer.typeLabel)!!,
            heightM = layer.heightM!!
        )

        assertEquals(7, mainGroup.cm)
        assertEquals("86460", supplementaryGroup)
    }

    @Test
    fun cuLayerAt1200MetresRemains81840() {
        val genus = CloudTypes.genusDigit("CU1")!!
        assertEquals("81840", SynopEncoder.groupCloudLayer(1, genus, 1200))
    }

    @Test
    fun hshsTable1677Encodes5700MetresAs69() {
        assertEquals(69, CloudTypes.hshsCode(5700))
        assertEquals("86269", SynopEncoder.groupCloudLayer(6, 2, 5700))
    }

    @Test
    fun hshsTable1677Encodes6000MetresAs70() {
        assertEquals(70, CloudTypes.hshsCode(6000))
        assertEquals("86270", SynopEncoder.groupCloudLayer(6, 2, 6000))
    }
}
