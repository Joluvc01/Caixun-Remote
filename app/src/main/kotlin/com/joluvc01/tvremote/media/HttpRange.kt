package com.joluvc01.tvremote.media

/** Intervalo pedido por la cabecera HTTP `Range`. */
internal data class HttpRange(
    val start: Long,
    val end: Long,
    val partial: Boolean,
    val invalid: Boolean,
)

/**
 * Parsea `bytes=start-end`, `bytes=start-` y `bytes=-sufijo`.
 * Si no hay cabecera (o el tamaño es desconocido) devuelve el archivo completo.
 * Si la cabecera existe pero no es satisfacible, marca [HttpRange.invalid].
 */
internal fun parseHttpRange(header: String?, size: Long): HttpRange {
    if (header == null || size <= 0) {
        return HttpRange(start = 0, end = if (size > 0) size - 1 else -1, partial = false, invalid = false)
    }
    if (!header.startsWith("bytes=", ignoreCase = true)) {
        return HttpRange(0, size - 1, partial = false, invalid = true)
    }

    val spec = header.substringAfter('=').substringBefore(',').trim()
    val dash = spec.indexOf('-')
    if (dash < 0) return HttpRange(0, size - 1, partial = false, invalid = true)

    val first = spec.substring(0, dash).trim()
    val second = spec.substring(dash + 1).trim()

    if (first.isEmpty()) {
        val suffix = second.toLongOrNull()
        if (suffix == null || suffix <= 0) {
            return HttpRange(0, size - 1, partial = false, invalid = true)
        }
        val start = maxOf(0L, size - suffix)
        return HttpRange(start, size - 1, partial = true, invalid = false)
    }

    val start = first.toLongOrNull()
    if (start == null || start < 0 || start >= size) {
        return HttpRange(0, size - 1, partial = false, invalid = true)
    }

    var end = size - 1
    if (second.isNotEmpty()) {
        val parsedEnd = second.toLongOrNull()
        if (parsedEnd == null) return HttpRange(0, size - 1, partial = false, invalid = true)
        end = minOf(parsedEnd, size - 1)
    }
    if (end < start) return HttpRange(0, size - 1, partial = false, invalid = true)

    return HttpRange(start, end, partial = true, invalid = false)
}
