package com.joluvc01.tvremote.util

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Extrae y normaliza enlaces de YouTube del texto que comparte otra app.
 *
 * YouTube comparte `text/plain` con el título y una URL (`youtu.be/…` o
 * `youtube.com/watch?v=…`). SmartTube acepta esa URL directamente, pero se
 * normalizan las variantes (`shorts`, `live`, `music.`) a `watch?v=…` para que
 * todas abran el vídeo y no una página intermedia.
 */
object YouTubeLink {

    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val VIDEO_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val SHORT_PATH = Regex("""^/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{11})(?:/.*)?$""")
    private val TRAILING = charArrayOf(
        '.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'',
    )

    /** Devuelve la primera URL de YouTube del texto, ya normalizada. */
    fun extract(text: String): String? = extractAll(text).firstOrNull()

    /** Devuelve todas las URLs de YouTube del texto, normalizadas y sin repetir. */
    fun extractAll(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return URL.findAll(text)
            .mapNotNull { normalize(it.value) }
            .distinct()
            .toList()
    }

    /** Normaliza una URL de YouTube; devuelve `null` si no es de YouTube. */
    fun normalize(url: String): String? {
        val cleaned = url.trim().trimEnd(*TRAILING)
        val uri = runCatching { URI(cleaned) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        if (host != "youtu.be" &&
            host != "youtube.com" &&
            !host.endsWith(".youtube.com") &&
            host != "youtube-nocookie.com" &&
            !host.endsWith(".youtube-nocookie.com")
        ) {
            return null
        }

        val path = uri.path.orEmpty()
        if (host == "youtu.be") {
            return videoId(path.trim('/').substringBefore('/'))
        }

        val query = queryParams(uri.rawQuery)
        if (path == "/watch" || path == "/watch/") {
            videoId(query["v"])?.let { return it }
        }
        if (path == "/playlist") {
            val list = query["list"]
            if (!list.isNullOrBlank()) {
                return "https://www.youtube.com/playlist?list=" + encode(list)
            }
        }
        SHORT_PATH.find(path)?.let { return videoId(it.groupValues[1]) }

        // Otras páginas de YouTube (canal, clip, resultados) se dejan tal cual
        // para que SmartTube decida; solo se unifican los subdominios.
        return cleaned
            .replaceFirst("://music.youtube.com", "://www.youtube.com")
            .replaceFirst("://m.youtube.com", "://www.youtube.com")
    }

    private fun videoId(raw: String?): String? {
        val id = raw?.trim().orEmpty()
        return if (VIDEO_ID.matches(id)) "https://www.youtube.com/watch?v=$id" else null
    }

    private fun queryParams(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) {
                null
            } else {
                decode(part.substring(0, separator)) to decode(part.substring(separator + 1))
            }
        }.toMap()
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
