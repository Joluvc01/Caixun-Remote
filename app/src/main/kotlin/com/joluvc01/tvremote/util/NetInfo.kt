package com.joluvc01.tvremote.util

/**
 * Utilidades para sacar la MAC de la TV sin root.
 *
 * En esta Caixun, `/sys/class/net/…/address` da «Permission denied» al usuario
 * `shell`, pero `ip link` sí muestra `link/ether`. Estas funciones son puras
 * para poder probarlas con la salida real de la TV.
 */
object NetInfo {

    private val HEADER = Regex("""^\d+:\s+([^:@\s]+)[^:]*:""")
    private val ETHER = Regex("""link/ether\s+([0-9A-Fa-f:]{17})""")
    private val IPV4 = Regex("""^\d+:\s+([^:@\s]+)\s+inet\s+""", RegexOption.MULTILINE)
    private val MAC = Regex("""^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$""")

    /** MAC utilizable: formato válido, no nula y unicast. */
    fun isUsableMac(mac: String): Boolean {
        val clean = mac.trim()
        if (!MAC.matches(clean) || clean == "00:00:00:00:00:00") return false
        return (clean.substring(0, 2).toInt(16) and 1) == 0
    }

    /** Asocia nombre de interfaz → MAC a partir de la salida de `ip link`. */
    fun parseIpLink(output: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var current: String? = null
        output.lineSequence().forEach { line ->
            HEADER.find(line)?.let { current = it.groupValues[1] }
            val mac = ETHER.find(line)?.groupValues?.get(1)
            val iface = current
            if (mac != null && iface != null) result[iface] = mac.lowercase()
        }
        return result
    }

    /** Interfaces con IPv4 a partir de `ip -o -4 addr` (sin loopback). */
    fun parseIpv4Interfaces(output: String): List<String> =
        IPV4.findAll(output)
            .map { it.groupValues[1] }
            .filter { it != "lo" }
            .distinct()
            .toList()

    /**
     * Elige la MAC de la interfaz activa, prefiriendo la que tiene IPv4 y,
     * dentro de ellas, Wi-Fi/Ethernet sobre interfaces virtuales.
     */
    fun chooseMac(byIface: Map<String, String>, active: List<String>): String? {
        val candidates = buildList {
            addAll(active)
            addAll(byIface.keys.filter { it.startsWith("wlan") || it.startsWith("eth") })
        }.distinct().sortedBy { iface ->
            when {
                iface.startsWith("wlan") -> 0
                iface.startsWith("eth") -> 1
                iface.startsWith("dummy") || iface.startsWith("ifb") -> 3
                else -> 2
            }
        }

        return candidates
            .asSequence()
            .mapNotNull { byIface[it] }
            .firstOrNull(::isUsableMac)
            ?.lowercase()
    }
}
