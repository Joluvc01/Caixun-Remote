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
        val plan = planRemoval(_items.value, id)
        // Sin esto, cada archivo añadido deja un permiso persistente vivo y
        // Android acaba rechazando los nuevos.
        plan.uri?.let { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        save(plan.remaining)
        _items.value = plan.remaining
    }

    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    /**
     * Tamaño del archivo. Algunos proveedores no publican `OpenableColumns.SIZE`;
     * en ese caso se consulta el descriptor, que es lo que necesita el `Range`.
     */
    private fun querySize(uri: Uri): Long {
        val declared = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
                } ?: -1L
        }.getOrDefault(-1L)
        if (declared > 0) return declared

        val asset = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")
        }.getOrNull()
        asset?.use { if (it.length > 0) return it.length }

        val pfd = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()
        pfd?.use { if (it.statSize > 0) return it.statSize }

        return -1L
    }

    private fun readDuration(uri: Uri): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0L)

    private fun load(): List<MediaItem> =
        MediaItemCodec.decode(prefs.getString(KEY_ITEMS, null))

    private fun save(list: List<MediaItem>) {
        prefs.edit().putString(KEY_ITEMS, MediaItemCodec.encode(list)).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
    }
}

/** Resultado de quitar un archivo: qué permiso liberar y qué queda en la lista. */
internal data class RemovalPlan(
    val uri: String?,
    val remaining: List<MediaItem>,
)

internal fun planRemoval(items: List<MediaItem>, id: String): RemovalPlan {
    val item = items.firstOrNull { it.id == id } ?: return RemovalPlan(null, items)
    return RemovalPlan(item.uri, items.filterNot { it.id == id })
}
