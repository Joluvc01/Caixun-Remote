package com.joluvc01.tvremote.media

import android.content.Context
import com.joluvc01.tvremote.SettingsStore
import com.joluvc01.tvremote.adb.TvConnection
import com.joluvc01.tvremote.util.Net
import com.joluvc01.tvremote.util.Shell
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Publica el archivo en el servidor local y pide a la TV que abra la URL. */
class PlaybackManager(
    private val context: Context,
    private val settings: SettingsStore,
    private val connection: TvConnection,
) {

    data class Playback(
        val item: MediaItem,
        val url: String,
        val playerPackage: String?,
        /** El reproductor elegido falló y se usó el intent automático. */
        val autoFallback: Boolean = false,
    )

    private val mutex = Mutex()
    private var server: MediaStreamServer? = null
    private var serverRequestedPort: Int = -1

    private val _state = MutableStateFlow<Playback?>(null)
    val state: StateFlow<Playback?> = _state.asStateFlow()

    suspend fun play(item: MediaItem) = mutex.withLock {
        val ip = Net.localIpv4(settings.state.value.host)
            ?: throw IOException("El móvil no tiene IP en la red local. Comprueba el Wi-Fi.")

        val stream = ensureServerLocked()
        val token = stream.publish(item)
        // El nombre al final ayuda a los reproductores que deducen el contenedor
        // por la extensión; el servidor solo usa el token.
        val encodedName = java.net.URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val url = "http://$ip:${stream.port}/m/$token/$encodedName"
        val mime = item.mime.ifBlank { "application/octet-stream" }
        val chosen = settings.state.value.playerPackage.ifBlank { null }
        var player = chosen
        var autoFallback = false

        var output = start(url, mime, player)
        if (chosen != null && firstFailure(output) != null) {
            // El paquete elegido ya no existe o no puede abrir este tipo:
            // se vuelve a «Automático» y se recuerda para no repetir el fallo.
            settings.update { it.copy(playerPackage = "") }
            player = null
            autoFallback = true
            output = start(url, mime, null)
        }

        val failure = firstFailure(output)
        if (failure != null) {
            throw IOException(
                "La TV no pudo abrir el archivo. Prueba el reproductor «Automático» " +
                    "o instala VLC. (${output.lineSequence().firstOrNull { it.isNotBlank() } ?: failure})"
            )
        }

        runCatching { MediaStreamService.start(context, item.name) }
        _state.value = Playback(item, url, player, autoFallback)
    }

    private suspend fun start(url: String, mime: String, player: String?): String {
        val command = buildString {
            append("am start -a android.intent.action.VIEW -d ")
            append(Shell.quote(url))
            append(" -t ")
            append(Shell.quote(mime))
            if (player != null) {
                append(" -p ")
                append(player)
            }
        }
        return connection.executeText(command, 15_000)
    }

    private fun firstFailure(output: String): String? =
        ERROR_MARKERS.firstOrNull { output.contains(it, ignoreCase = true) }

    /** Parada desde la UI: cierra el servidor y el servicio. */
    fun stop() {
        stopFromService()
        MediaStreamService.stop(context)
    }

    /** Parada desde la notificación: no vuelve a llamar al servicio (evita recursión). */
    fun stopFromService() {
        server?.close()
        server = null
        serverRequestedPort = -1
        _state.value = null
    }

    private fun ensureServerLocked(): MediaStreamServer {
        val wanted = settings.state.value.streamPort
        val current = server
        if (current != null && serverRequestedPort == wanted) return current

        current?.close()
        val created = MediaStreamServer(context, wanted)
        server = created
        serverRequestedPort = wanted
        return created
    }

    private companion object {
        val ERROR_MARKERS = listOf(
            "Error: Activity not started",
            "unable to resolve Intent",
            "Error type 3",
            "Exception occurred",
        )
    }
}
