package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Test

class SnowEncodingTest {

    @Test
    fun totalSnowDepthUsesWmoCodeTable3889() {
        assertEquals("4/001", SynopEncoder.groupSnow("/", 1))
        assertEquals("4/996", SynopEncoder.groupSnow("/", 996))
        assertEquals("4/997", SynopEncoder.groupSnow("/", 997))
        assertEquals("4/998", SynopEncoder.groupSnow("/", 998))
        assertEquals("4/999", SynopEncoder.groupSnow("/", 999))
    }

    @Test
    fun freshSnowUsesWmoCodeTable3870() {
        assertEquals("93100", SynopEncoder.groupFreshSnow(0.0))
        assertEquals("93191", SynopEncoder.groupFreshSnow(0.1))
        assertEquals("93196", SynopEncoder.groupFreshSnow(0.6))
        assertEquals("93101", SynopEncoder.groupFreshSnow(1.0))
        assertEquals("93155", SynopEncoder.groupFreshSnow(55.0))
        assertEquals("93156", SynopEncoder.groupFreshSnow(60.0))
        assertEquals("93190", SynopEncoder.groupFreshSnow(400.0))
        assertEquals("93197", SynopEncoder.groupFreshSnow(1097.0))
        assertEquals("93198", SynopEncoder.groupFreshSnow(1098.0))
        assertEquals("93199", SynopEncoder.groupFreshSnow(1099.0))
    }
}
