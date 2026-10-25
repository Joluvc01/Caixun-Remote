package com.joluvc01.tvremote.adb

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Wake-on-LAN: magic packet para despertar la TV cuando adbd no está disponible. */
object WakeOnLan {

    /**
     * 6 bytes 0xFF + la MAC repetida 16 veces (102 bytes).
     * Acepta "aa:bb:cc:dd:ee:ff", "aa-bb-..." o "aabbccddeeff".
     */
    fun magicPacket(mac: String): ByteArray {
        val hex = mac.replace(":", "").replace("-", "").replace(".", "").trim()
        require(hex.length == 12 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "MAC inválida: $mac"
        }
        val address = ByteArray(6) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (i in 0 until 16) {
            System.arraycopy(address, 0, packet, 6 + i * 6, 6)
        }
        return packet
    }

    /** Envía el magic packet al broadcast y, si se puede, también a la IP de la TV. */
    fun send(mac: String, tvHost: String) {
        val packet = magicPacket(mac)
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val targets = buildList {
                runCatching { add(InetAddress.getByName("255.255.255.255")) }
                runCatching { add(InetAddress.getByName(tvHost)) }
            }
            for (target in targets) {
                for (port in intArrayOf(9, 7)) {
                    runCatching { socket.send(DatagramPacket(packet, packet.size, target, port)) }
                }
            }
        }
    }
}
