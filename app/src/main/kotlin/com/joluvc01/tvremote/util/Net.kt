package com.joluvc01.tvremote.util

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

object Net {

    /** IPv4 local, prefiriendo la misma subred que la TV y luego Wi-Fi/Ethernet. */
    fun localIpv4(preferredHost: String? = null): String? {
        val addresses = try {
            NetworkInterface.getNetworkInterfaces()
                ?.toList()
                ?.filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                ?.sortedBy { iface ->
                    when {
                        iface.name.startsWith("wlan") -> 0
                        iface.name.startsWith("eth") -> 1
                        iface.name.startsWith("ap") -> 2
                        else -> 3
                    }
                }
                ?.flatMap { it.inetAddresses.toList() }
                ?.filterIsInstance<Inet4Address>()
                ?.filter { it.isSiteLocalAddress && !it.isLoopbackAddress }
                ?.mapNotNull { it.hostAddress }
                ?: return null
        } catch (_: Exception) {
            return null
        }

        if (!preferredHost.isNullOrBlank()) {
            val prefix = preferredHost.substringBeforeLast('.', "")
            if (prefix.isNotEmpty()) {
                addresses.firstOrNull { it.startsWith("$prefix.") }?.let { return it }
            }
        }
        return addresses.firstOrNull()
    }

    fun humanSize(bytes: Long): String {
        if (bytes < 0) return "?"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.US, "%.1f %s", value, units[unit])
    }

    fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/avi"
        "mov" -> "video/quicktime"
        "ts", "m2ts", "mts" -> "video/mp2t"
        "mpg", "mpeg" -> "video/mpeg"
        "3gp" -> "video/3gpp"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    fun isVideo(mime: String): Boolean = mime.startsWith("video/")
    fun isAudio(mime: String): Boolean = mime.startsWith("audio/")
}
