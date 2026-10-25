package com.joluvc01.tvremote.media

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.joluvc01.tvremote.util.Net
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lista de archivos elegidos con el selector del sistema. Solo guarda URIs con
 * permiso persistente; el archivo no se copia ni se modifica.
 */
class MediaRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("media", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    suspend fun add(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        val list = _items.value.toMutableList()
        var added = 0

        for (uri in uris) {
            if (list.any { it.uri == uri.toString() }) continue
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }

            val name = queryName(uri) ?: uri.lastPathSegment ?: "archivo"
            val mime = context.contentResolver.getType(uri) ?: Net.guessMime(name)
            val size = querySize(uri)
            val duration = readDuration(uri)

            list += MediaItem(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                name = name,
                mime = mime,
                size = size,
                durationMs = duration,
            )
            added++
        }

        if (added > 0) {
            save(list)
            _items.value = list
        }
        added
    }

    fun remove(id: String) {
        val list = _items.value.filterNot { it.id == id }
        save(list)
        _items.value = list
    }

    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    private fun querySize(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
    }.getOrDefault(-1L)

    private fun readDuration(uri: Uri): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0L)

    private fun load(): List<MediaItem> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    add(
                        MediaItem(
                            id = o.getString("id"),
                            uri = o.getString("uri"),
                            name = o.getString("name"),
                            mime = o.optString("mime", "application/octet-stream"),
                            size = o.optLong("size", -1L),
                            durationMs = o.optLong("duration", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<MediaItem>) {
        val array = JSONArray()
        list.forEach { item ->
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
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
    }
}
