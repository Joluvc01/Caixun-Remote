package com.joluvc01.tvremote.adb

import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Busca TVs con adbd en la misma subred /24 que el móvil. Es un barrido TCP
 * del puerto 5555: no depende de mDNS ni de códigos QR, que no suelen anunciar
 * el servicio ADB de las TVs.
 */
object TvDiscovery {

    /** Direcciones .1–.254 de la misma /24, sin la IP propia. */
    fun subnetHosts(ip: String): List<String> {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return emptyList()
        val octets = parts.map { it.toIntOrNull() ?: return emptyList() }
        if (octets.any { it !in 0..255 }) return emptyList()
        val own = octets.joinToString(".")
        val prefix = octets.take(3).joinToString(".")
        return (1..254).map { "$prefix.$it" }.filter { it != own }
    }

    suspend fun discover(
        localIp: String,
        port: Int = 5555,
        timeoutMs: Int = 180,
        concurrency: Int = 48,
    ): List<String> = coroutineScope {
        val hosts = subnetHosts(localIp)
        if (hosts.isEmpty()) return@coroutineScope emptyList()

        val gate = Semaphore(concurrency.coerceAtLeast(1))
        hosts.map { host ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    if (probe(host, port, timeoutMs)) host else null
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun probe(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    }.getOrDefault(false)
}
