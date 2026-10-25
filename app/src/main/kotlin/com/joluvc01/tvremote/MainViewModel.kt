package com.joluvc01.tvremote

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.joluvc01.tvremote.adb.ConnState
import com.joluvc01.tvremote.adb.TvPlayer
import com.joluvc01.tvremote.media.MediaItem
import com.joluvc01.tvremote.util.Shell
import com.joluvc01.tvremote.util.YouTubeLink
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainViewModel(private val app: TvRemoteApp) : ViewModel() {

    private val container = app.container

    val settings: StateFlow<AppSettings> = container.settings.state
    val connState: StateFlow<ConnState> = container.connection.state
    val log: StateFlow<List<String>> = container.connection.log
    val fingerprint: StateFlow<String> = container.connection.fingerprint
    val mediaItems: StateFlow<List<MediaItem>> = container.media.items
    val playback: StateFlow<com.joluvc01.tvremote.media.PlaybackManager.Playback?> =
        container.playback.state

    private val _players = MutableStateFlow<List<TvPlayer>>(emptyList())
    val players: StateFlow<List<TvPlayer>> = _players.asStateFlow()

    private val _screenshot = MutableStateFlow<ByteArray?>(null)
    val screenshot: StateFlow<ByteArray?> = _screenshot.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            val s = settings.value
            if (!s.autoConnect) return@launch
            runCatching {
                container.connection.ensureConnected(s.host, s.port, 120_000, quiet = true)
                detectPlayersQuietly()
                learnMacQuietly()
            }
        }
    }

    // ------------------------------------------------------------- conexión

    fun connect(host: String? = null, port: Int? = null, force: Boolean = false) {
        val s = settings.value
        val targetHost = (host ?: s.host).trim().ifBlank { s.host }
        val targetPort = (port ?: s.port).coerceIn(1, 65535)
        launchBusy {
            if (force) container.connection.disconnect()
            container.connection.connect(targetHost, targetPort, 120_000)
            if (targetHost != s.host || targetPort != s.port) {
                container.settings.update { it.copy(host = targetHost, port = targetPort) }
            }
            detectPlayersQuietly()
            learnMacQuietly()
            message("Conectado a $targetHost:$targetPort")
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            runCatching { container.connection.disconnect() }
            message("Desconectado")
        }
    }

    fun saveConnection(host: String, port: Int) {
        val cleanHost = host.trim().ifBlank { "192.168.1.17" }
        val cleanPort = port.coerceIn(1, 65535)
        val s = settings.value
        container.settings.update { it.copy(host = cleanHost, port = cleanPort) }
        if (cleanHost != s.host || cleanPort != s.port || !container.connection.isConnected()) {
            connect(cleanHost, cleanPort)
        } else {
            connect(cleanHost, cleanPort, force = true)
        }
    }

    fun setAutoConnect(enabled: Boolean) {
        container.settings.update { it.copy(autoConnect = enabled) }
    }

    // --------------------------------------------------------------- mando

    fun sendKey(code: String) {
        viewModelScope.launch {
            runCatching { container.connection.execute("input keyevent $code", 6_000) }
                .onFailure { message(it) }
        }
    }

    /** Repetición al mantener pulsado: sin reconectar y sin saturar de errores. */
    fun holdKey(code: String) {
        viewModelScope.launch {
            container.connection.fire("input keyevent $code")
        }
    }

    fun sendText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            runCatching {
                container.connection.execute("input text " + Shell.inputText(text), 8_000)
            }.onFailure { message(it) }
        }
    }

    fun launchApp(pkg: String) {
        viewModelScope.launch {
            runCatching {
                val out = container.connection.executeText(
                    "monkey -p $pkg -c android.intent.category.LEANBACK_LAUNCHER 1",
                    10_000,
                )
                if (out.contains("No activities found", true) || out.contains("monkey aborted", true)) {
                    throw IOException("La app no está instalada en la TV: $pkg")
                }
            }.onFailure { message(it) }
        }
    }

    fun screenshot() {
        launchBusy {
            val raw = container.connection.execute("screencap -p", 25_000)
            val offset = pngOffset(raw)
            if (offset < 0) throw IOException("La TV no devolvió un PNG")
            _screenshot.value = raw.copyOfRange(offset, raw.size)
        }
    }

    fun clearScreenshot() {
        _screenshot.value = null
    }

    // ------------------------------------------------------------- energía

    fun powerOn() {
        launchBusy {
            container.power.turnOn()
            message("TV encendida")
        }
    }

    fun powerOff() {
        launchBusy {
            container.power.turnOff()
            message("TV apagada")
        }
    }

    fun readMac() {
        launchBusy {
            val mac = container.connection.readMac()
                ?: throw IOException("No pude leer la MAC. ¿Está conectada la TV?")
            container.settings.update { it.copy(mac = mac) }
            message("MAC guardada: $mac")
        }
    }

    fun setMac(mac: String) {
        container.settings.update { it.copy(mac = mac.trim()) }
    }

    fun setWol(enabled: Boolean) {
        container.settings.update { it.copy(wolEnabled = enabled) }
    }

    fun setPowerMode(mode: String) {
        container.settings.update { it.copy(powerMode = if (mode == "toggle") "toggle" else "sleep") }
    }

    // ------------------------------------------------------------ multimedia

    fun addMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        launchBusy {
            val added = container.media.add(uris)
            message(if (added == 0) "Esos archivos ya estaban en la lista" else "$added archivo(s) añadido(s)")
        }
    }

    fun removeMedia(id: String) {
        container.media.remove(id)
    }

    fun play(item: MediaItem) {
        launchBusy {
            container.playback.play(item)
            message("Reproduciendo en la TV: ${item.name}")
        }
    }

    fun stopPlayback() {
        container.playback.stop()
        message("Emisión detenida")
    }

    fun setPlayer(packageName: String) {
        container.settings.update { it.copy(playerPackage = packageName) }
    }

    fun detectPlayers() {
        launchBusy {
            _players.value = container.connection.detectPlayers()
            message(if (_players.value.isEmpty()) "No encontré reproductores instalados" else
                "Reproductores: ${_players.value.joinToString { it.label }}")
        }
    }

    fun setStreamPort(port: Int) {
        container.settings.update { it.copy(streamPort = port.coerceIn(0, 65535)) }
    }

    // ------------------------------------------------------------- compartir

    /**
     * Abre en SmartTube el enlace de YouTube que llega desde la hoja de
     * compartir del móvil (YouTube envía `ACTION_SEND` con `text/plain`).
     */
    fun openSharedText(text: String?) {
        val link = YouTubeLink.extract(text.orEmpty())
        if (link == null) {
            message("No encontré un enlace de YouTube en lo compartido")
            return
        }
        launchBusy {
            ensureConnected()
            val pkg = findSmartTube()
            val command = "am start -a android.intent.action.VIEW -d ${Shell.quote(link)} -p $pkg"
            val output = container.connection.executeText(command, 15_000)
            val failure = ERROR_MARKERS.firstOrNull { output.contains(it, ignoreCase = true) }
            if (failure != null) {
                throw IOException(
                    "La TV no pudo abrir el enlace en SmartTube. " +
                        (output.lineSequence().firstOrNull { it.isNotBlank() } ?: failure)
                )
            }
            message("Abriendo en SmartTube: $link")
        }
    }

    // ------------------------------------------------------------ ajustes

    fun resetKey() {
        launchBusy {
            container.connection.resetKey()
            message("Clave borrada. La TV pedirá autorización al reconectar.")
        }
    }

    fun testCommand() {
        launchBusy {
            val out = container.connection.executeText("getprop ro.product.model", 6_000).trim()
            message("La TV responde: ${out.ifBlank { "(sin modelo)" }}")
        }
    }

    fun clearLog() {
        container.connection.clearLog()
    }

    // ------------------------------------------------------------- internos

    /** Conecta si hace falta, sin cerrar una conexión ya establecida. */
    private suspend fun ensureConnected() {
        val s = settings.value
        container.connection.ensureConnected(s.host, s.port, 120_000, quiet = false)
    }

    /** Paquete de SmartTube instalado en la TV (stable, beta o fork). */
    private suspend fun findSmartTube(): String {
        val installed = container.connection.executeText("pm list packages", 12_000)
            .lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() }
            .toSet()
        return SMARTTUBE_PACKAGES.firstOrNull { it in installed }
            ?: throw IOException("SmartTube no está instalado en la TV")
    }

    private suspend fun detectPlayersQuietly() {
        if (_players.value.isNotEmpty() || !container.connection.isConnected()) return
        runCatching { _players.value = container.connection.detectPlayers() }
    }

    /**
     * Si aún no hay MAC guardada, la lee al conectar. Así «Encender» puede usar
     * Wake-on-LAN sin que el usuario tenga que pulsar el botón de Ajustes.
     */
    private suspend fun learnMacQuietly() {
        if (settings.value.mac.isNotBlank() || !container.connection.isConnected()) return
        val mac = runCatching { container.connection.readMac() }.getOrNull() ?: return
        container.settings.update { it.copy(mac = mac) }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                message(e)
            } finally {
                _busy.value = false
            }
        }
    }

    private fun message(text: String) {
        _messages.trySend(text)
    }

    private fun message(error: Throwable) {
        message(error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName)
    }

    private fun pngOffset(bytes: ByteArray): Int {
        for (i in 0..bytes.size - 8) {
            if (bytes[i] == 0x89.toByte() &&
                bytes[i + 1] == 'P'.code.toByte() &&
                bytes[i + 2] == 'N'.code.toByte() &&
                bytes[i + 3] == 'G'.code.toByte() &&
                bytes[i + 4] == 0x0d.toByte() &&
                bytes[i + 5] == 0x0a.toByte() &&
                bytes[i + 6] == 0x1a.toByte() &&
                bytes[i + 7] == 0x0a.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    class Factory(private val app: TvRemoteApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(app) as T
    }

    private companion object {
        /** SmartTube stable y variantes habituales. */
        val SMARTTUBE_PACKAGES = listOf(
            "org.smarttube.stable",
            "org.smarttube.beta",
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
        )

        /** Salidas de `am start` que indican que la TV no abrió nada. */
        val ERROR_MARKERS = listOf(
            "Error: Activity not started",
            "unable to resolve Intent",
            "Error type 3",
            "Exception occurred",
        )
    }
}
