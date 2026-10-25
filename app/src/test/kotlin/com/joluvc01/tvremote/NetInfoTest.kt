package com.joluvc01.tvremote

import com.joluvc01.tvremote.util.NetInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Salidas reales capturadas de la Caixun Apollo Pro4K. */
class NetInfoTest {

    private val ipLink = """
        1: lo: <LOOPBACK,UP,LOWER_UP> mtu 65536 qdisc noqueue state UNKNOWN mode DEFAULT group default qlen 1000
            link/loopback 00:00:00:00:00:00 brd 00:00:00:00:00:00
        2: dummy0: <BROADCAST,NOARP,UP,LOWER_UP> mtu 1500 qdisc noqueue state UNKNOWN mode DEFAULT group default qlen 1000
            link/ether 8a:34:98:04:94:3c brd ff:ff:ff:ff:ff:ff
        5: eth0: <NO-CARRIER,BROADCAST,MULTICAST,UP> mtu 1500 qdisc pfifo_fast state DOWN mode DEFAULT group default qlen 1000
            link/ether 5c:85:7e:ef:12:97 brd ff:ff:ff:ff:ff:ff
        6: tunl0@NONE: <NOARP> mtu 1480 qdisc noop state DOWN mode DEFAULT group default qlen 1000
            link/ipip 0.0.0.0 brd 0.0.0.0
        15: wlan0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc mq state UP mode DORMANT group default qlen 3000
            link/ether 56:6a:30:d5:43:81 brd ff:ff:ff:ff:ff:ff
        16: p2p0: <NO-CARRIER,BROADCAST,MULTICAST,UP> mtu 1500 qdisc mq state DOWN mode DORMANT group default qlen 1000
            link/ether 3a:54:39:7d:75:fa brd ff:ff:ff:ff:ff:ff
    """.trimIndent()

    private val ipv4 = """
        1: lo    inet 127.0.0.1/8 scope host lo\       valid_lft forever preferred_lft forever
        15: wlan0    inet 192.168.1.17/24 brd 192.168.1.255 scope global wlan0\       valid_lft forever preferred_lft forever
    """.trimIndent()

    @Test
    fun `extrae todas las macs de ip link`() {
        val macs = NetInfo.parseIpLink(ipLink)
        assertEquals("56:6a:30:d5:43:81", macs["wlan0"])
        assertEquals("5c:85:7e:ef:12:97", macs["eth0"])
        assertEquals("8a:34:98:04:94:3c", macs["dummy0"])
        assertEquals("3a:54:39:7d:75:fa", macs["p2p0"])
        // `lo` usa link/loopback, no link/ether: no se incluye.
        assertNull(macs["lo"])
    }

    @Test
    fun `detecta la interfaz con ipv4`() {
        assertEquals(listOf("wlan0"), NetInfo.parseIpv4Interfaces(ipv4))
    }

    @Test
    fun `elige la mac de wlan0 en la tv real`() {
        val mac = NetInfo.chooseMac(
            NetInfo.parseIpLink(ipLink),
            NetInfo.parseIpv4Interfaces(ipv4),
        )
        assertEquals("56:6a:30:d5:43:81", mac)
    }

    @Test
    fun `prefiere wlan sobre dummy aunque dummy tenga ip`() {
        val mac = NetInfo.chooseMac(
            NetInfo.parseIpLink(ipLink),
            listOf("dummy0", "wlan0"),
        )
        assertEquals("56:6a:30:d5:43:81", mac)
    }

    @Test
    fun `usa eth si no hay wlan`() {
        val mac = NetInfo.chooseMac(
            mapOf("eth0" to "5c:85:7e:ef:12:97"),
            emptyList(),
        )
        assertEquals("5c:85:7e:ef:12:97", mac)
    }

    @Test
    fun `descarta macs nulas o multicast`() {
        assertFalse(NetInfo.isUsableMac("00:00:00:00:00:00"))
        assertFalse(NetInfo.isUsableMac("01:00:5e:00:00:01"))
        assertFalse(NetInfo.isUsableMac("no-es-mac"))
        assertTrue(NetInfo.isUsableMac("56:6A:30:D5:43:81"))
    }

    @Test
    fun `sin datos no inventa una mac`() {
        assertNull(NetInfo.chooseMac(emptyMap(), emptyList()))
        assertNull(NetInfo.chooseMac(mapOf("wlan0" to "00:00:00:00:00:00"), listOf("wlan0")))
    }
}
