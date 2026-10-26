package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.TvDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDiscoveryTest {

    @Test
    fun `genera las direcciones de la subred sin la propia`() {
        val hosts = TvDiscovery.subnetHosts("192.168.1.17")
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertFalse(hosts.contains("192.168.1.17"))
    }

    @Test
    fun `acepta direcciones con espacios`() {
        val hosts = TvDiscovery.subnetHosts("  10.0.0.9 ")
        assertTrue(hosts.contains("10.0.0.1"))
        assertFalse(hosts.contains("10.0.0.9"))
    }

    @Test
    fun `una ip invalida no genera barrido`() {
        assertTrue(TvDiscovery.subnetHosts("").isEmpty())
        assertTrue(TvDiscovery.subnetHosts("192.168.1").isEmpty())
        assertTrue(TvDiscovery.subnetHosts("192.168.1.300").isEmpty())
        assertTrue(TvDiscovery.subnetHosts("no.es.una.ip").isEmpty())
    }
}
