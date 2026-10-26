package com.joluvc01.tvremote.media

import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializa la lista de archivos para `SharedPreferences`. Tolera entradas
 * corruptas: se descartan una a una en vez de perder toda la lista.
 */
object MediaItemCodec {

    fun encode(items: List<MediaItem>): String {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("uri", item.uri)
                    put("name", item.name)
                    put("mime", item.mime)
                    put("size", item.size)
                    put("duration", item.durationMs)
                }
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<MediaItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    runCatching {
                        val obj = array.getJSONObject(i)
                        MediaItem(
                            id = obj.getString("id"),
                            uri = obj.getString("uri"),
                            name = obj.optString("name", "archivo"),
                            mime = obj.optString("mime", "application/octet-stream"),
                            size = obj.optLong("size", -1L),
                            durationMs = obj.optLong("duration", 0L),
                        )
                    }.getOrNull()
                        ?.takeIf { it.id.isNotBlank() && it.uri.isNotBlank() }
                        ?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }
}
