package com.joluvc01.tvremote

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.joluvc01.tvremote.adb.ConnState
import com.joluvc01.tvremote.adb.RemoteSessionService
import com.joluvc01.tvremote.adb.ScreenSize
import com.joluvc01.tvremote.adb.SoundProfile
import com.joluvc01.tvremote.adb.TvDiscovery
import com.joluvc01.tvremote.adb.TvPlayer
import com.joluvc01.tvremote.adb.VolumeState
import com.joluvc01.tvremote.media.MediaItem
import com.joluvc01.tvremote.util.Net
import com.joluvc01.tvremote.util.Shell
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(private val app: TvRemoteApp) : ViewModel() {

    private val container = app.container

    val settings: StateFlow<AppSettings> = container.settings.state
    val connState: StateFlow<ConnState> = container.connection.state
    val log: StateFlow<List<String>> = container.connection.log
    val fingerprint: StateFlow<String> = container.connection.fingerprint
    val mediaItems: StateFlow<List<MediaItem>> = container.media.items
    val macros: StateFlow<List<Macro>> = container.macros.macros
    val playback: StateFlow<com.joluvc01.tvremote.media.PlaybackManager.Playback?> =
        container.playback.state

    private val _players = MutableStateFlow<List<TvPlayer>>(emptyList())
    val players: StateFlow<List<TvPlayer>> = _players.asStateFlow()

    /** Volumen de la TV; `null` mientras no se conozca (sin conexión). */
    private val _volume = MutableStateFlow<VolumeState?>(null)
    val volume: StateFlow<VolumeState?> = _volume.asStateFlow()

    /** Pantalla lógica de la TV, para traducir el touchpad a coordenadas. */
    private val _screen = MutableStateFlow<ScreenSize?>(null)
    val screen: StateFlow<ScreenSize?> = _screen.asStateFlow()

    private val _discovered = MutableStateFlow<List<String>>(emptyList())
    val discovered: StateFlow<List<String>> = _discovered.asStateFlow()

    private val _screenshot = MutableStateFlow<ByteArray?>(null)
    val screenshot: StateFlow<ByteArray?> = _screenshot.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        // Health check: la UI no debe seguir diciendo «Conectado» con la TV caída.
        viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                if (container.connection.isConnected()) {
                    container.connection.healthCheck()
                }
            }
        }

        viewModelScope.launch {
            val s = settings.value
            if (!s.autoConnect) return@launch
            runCatching {
                container.connection.ensureConnected(s.host, s.port, 120_000, quiet = true)
                startSession()
                detectPlayersQuietly()
                learnMacQuietly()
                refreshVolumeQuietly()
                refreshScreenSizeQuietly()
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
            // El servicio arranca en cuanto hay sesión: si el móvil se bloquea
            // mientras se leen volumen o pantalla, la conexión ya está protegida.
            startSession()
            detectPlayersQuietly()
            learnMacQuietly()
            refreshVolumeQuietly()
            refreshScreenSizeQuietly()
            message("Conectado a $targetHost:$targetPort")
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            RemoteSessionService.stop(app)
            runCatching { container.connection.disconnect() }
            _volume.value = null
            _screen.value = null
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

    /** Servicio en primer plano: mantiene el ADB vivo con el móvil bloqueado. */
    fun setKeepSession(enabled: Boolean) {
        container.settings.update { it.copy(keepSession = enabled) }
        if (!enabled) {
            RemoteSessionService.stop(app)
        } else if (container.connection.isConnected()) {
            RemoteSessionService.start(app)
        }
    }

    /**
     * Pide a Android que excluya la app del ahorro de energía. Sin esto, en
     * reposo puede cortar la red y el socket ADB aunque haya un servicio.
     */
    fun requestBatteryExemption() {
        val power = app.getSystemService(PowerManager::class.java)
        if (power?.isIgnoringBatteryOptimizations(app.packageName) == true) {
            message("Android ya permite la conexión en segundo plano")
            return
        }
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${app.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
            .onFailure { message("No pude abrir el ajuste de batería") }
    }

    /** Barrido de la subred local buscando el puerto ADB. */
    fun discoverTvs() {
        launchBusy {
            val local = Net.localIpv4(settings.value.host)
                ?: throw IOException("El móvil no está conectado a una red local")
            val port = settings.value.port
            message("Buscando TVs en ${local.substringBeforeLast('.')}.0/24…")
            _discovered.value = TvDiscovery.discover(localIp = local, port = port)
            message(
                if (_discovered.value.isEmpty()) {
                    "No encontré ninguna TV con el puerto $port abierto"
                } else {
                    "${_discovered.value.size} TV(s): ${_discovered.value.joinToString()}"
                }
            )
        }
    }

    fun useDiscovered(host: String) {
        val port = settings.value.port
        _discovered.value = emptyList()
        saveConnection(host, port)
    }

    fun clearDiscovered() {
        _discovered.value = emptyList()
    }

    // --------------------------------------------------------------- mando

    fun sendKey(code: String) {
        viewModelScope.launch {
            runCatching { container.connection.execute("input keyevent $code", 6_000) }
                .onFailure { message(it) }
            // Los botones de volumen también mueven el deslizador.
            if (code.startsWith("KEYCODE_VOLUME_")) refreshVolumeQuietly()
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

    fun refreshVolume() {
        viewModelScope.launch {
            if (!container.connection.isConnected()) {
                message("Conecta la TV para leer el volumen")
                return@launch
            }
            refreshVolumeQuietly()
            if (_volume.value == null) message("No pude leer el volumen de la TV")
        }
    }

    /**
     * Ajusta el volumen de la TV. La UI ya movió el deslizador; aquí se manda a
     * la TV la diferencia respecto al nivel actual.
     */
    fun setVolume(level: Int) {
        viewModelScope.launch {
            runCatching { container.connection.setVolume(level) }
                .onSuccess { state ->
                    if (state == null) {
                        message("No pude cambiar el volumen de la TV")
                    } else {
                        _volume.value = state
                    }
                }
                .onFailure { message(it) }
        }
    }

    /** Lee el tamaño lógico de la pantalla (lo usa el touchpad). */
    fun refreshScreenSize() {
        viewModelScope.launch {
            if (!container.connection.isConnected()) {
                message("Conecta la TV para leer la pantalla")
                return@launch
            }
            refreshScreenSizeQuietly()
            if (_screen.value == null) message("No pude leer el tamaño de la pantalla")
        }
    }

    /** Toque absoluto en coordenadas de la pantalla de la TV (modo Toque). */
    fun pointerTap(x: Int, y: Int) {
        viewModelScope.launch {
            runCatching { container.connection.tap(x, y) }
                .onFailure { message(it) }
        }
    }

    /** Arrastre de un punto a otro de la pantalla (modo Toque). */
    fun pointerSwipe(x1: Int, y1: Int, x2: Int, y2: Int) {
        viewModelScope.launch {
            runCatching { container.connection.swipe(x1, y1, x2, y2) }
                .onFailure { message(it) }
        }
    }

    /** Pulsación larga en un punto (modo Toque). */
    fun pointerLongPress(x: Int, y: Int) {
        viewModelScope.launch {
            runCatching { container.connection.longPress(x, y) }
                .onFailure { message(it) }
        }
    }

    /** Repite una tecla de foco (modo Flechas). */
    fun pointerDpad(code: String, steps: Int) {
        viewModelScope.launch {
            runCatching { container.connection.sendKeys(code, steps) }
                .onFailure { message(it) }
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

    fun saveScreenshot(uri: Uri) {
        val bytes = _screenshot.value ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IOException("No se pudo abrir el archivo de destino")
                }
                message("Captura guardada")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message(e)
            }
        }
    }

    fun shareScreenshot() {
        val bytes = _screenshot.value ?: return
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "capturas").apply { mkdirs() }
                    val file = File(dir, screenshotName())
                    file.writeBytes(bytes)
                    FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    // ClipData + permiso en el chooser: así cualquier app elegida
                    // recibe acceso temporal, también en Android 12+.
                    clipData = android.content.ClipData.newRawUri("captura", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                app.startActivity(
                    Intent.createChooser(send, "Compartir captura")
                        .addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_ACTIVITY_NEW_TASK,
                        ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message(e)
            }
        }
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
            validatePlayer()
            message(
                if (_players.value.isEmpty()) "No encontré reproductores instalados"
                else "Reproductores: ${_players.value.joinToString { it.label }}"
            )
        }
    }

    fun setStreamPort(port: Int) {
        container.settings.update { it.copy(streamPort = port.coerceIn(0, 65535)) }
    }

    // --------------------------------------------------------------- sonido

    fun applySoundProfile(profile: String) {
        val id = SoundProfile.sanitize(profile)
        launchBusy {
            ensureConnected()
            SoundProfile.commands(id).forEach {
                container.connection.execute(it, 8_000)
            }
            container.settings.update { it.copy(soundProfile = id) }
            message("Perfil de sonido aplicado: ${SoundProfile.label(id)}")
        }
    }

    // ---------------------------------------------------------------- macros

    fun runMacro(macro: Macro) {
        if (macro.commands.isEmpty()) {
            message("La macro «${macro.name}» no tiene comandos")
            return
        }
        launchBusy {
            ensureConnected()
            macro.commands.forEach {
                container.connection.execute(it, 10_000)
            }
            message("Macro ejecutada: ${macro.name}")
        }
    }

    fun saveMacro(id: String?, name: String, commandsText: String) {
        val cleanName = name.trim()
        val commands = MacroCodec.parseCommands(commandsText)
        if (cleanName.isBlank()) {
            message("Ponle un nombre a la macro")
            return
        }
        if (commands.isEmpty()) {
            message("La macro no tiene comandos")
            return
        }
        container.macros.save(
            Macro(
                id = id ?: container.macros.newId(),
                name = cleanName,
                commands = commands,
            )
        )
        message("Macro guardada: $cleanName")
    }

    fun deleteMacro(id: String) {
        container.macros.remove(id)
        message("Macro eliminada")
    }

    fun restoreMacros() {
        container.macros.restoreDefaults()
        message("Macros de ejemplo restauradas")
    }

    // ------------------------------------------------------------- compartir

    /**
     * Abre en SmartTube los enlaces que llegan de la hoja de compartir o de un
     * `ACTION_VIEW`. Si hay varios, se abre el primero (SmartTube no tiene cola).
     */
    fun openSharedLinks(links: List<String>) {
        val target = links.firstOrNull()
        if (target == null) {
            message("No encontré un enlace de YouTube en lo compartido")
            return
        }
        launchBusy {
            ensureConnected()
            val pkg = findSmartTube()
            val command = "am start -a android.intent.action.VIEW -d ${Shell.quote(target)} -p $pkg"
            val output = container.connection.executeText(command, 15_000)
            val failure = ERROR_MARKERS.firstOrNull { output.contains(it, ignoreCase = true) }
            if (failure != null) {
                throw IOException(
                    "La TV no pudo abrir el enlace en SmartTube. " +
                        (output.lineSequence().firstOrNull { it.isNotBlank() } ?: failure)
                )
            }
            val extra = if (links.size > 1) " (${links.size} enlaces; se abre el primero)" else ""
            message("Abriendo en SmartTube: $target$extra")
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

    fun exportLog(uri: Uri) {
        val text = log.value.joinToString("\n").ifBlank { "(sin actividad)" } + "\n"
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("No se pudo abrir el archivo de destino")
                }
                message("Registro exportado")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message(e)
            }
        }
    }

    // ------------------------------------------------------------- internos

    /** Conecta si hace falta, sin cerrar una conexión ya establecida. */
    private suspend fun ensureConnected() {
        val s = settings.value
        container.connection.ensureConnected(s.host, s.port, 120_000, quiet = false)
        if (container.connection.isConnected()) startSession()
    }

    /** Arranca el servicio que mantiene la conexión si el usuario lo quiere. */
    private fun startSession() {
        if (settings.value.keepSession) RemoteSessionService.start(app)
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

    private suspend fun refreshVolumeQuietly() {
        if (!container.connection.isConnected()) return
        runCatching { container.connection.readVolume() }
            .onSuccess { _volume.value = it }
    }

    private suspend fun refreshScreenSizeQuietly() {
        if (!container.connection.isConnected()) return
        runCatching { container.connection.screenSize() }
            .onSuccess { _screen.value = it }
    }

    private suspend fun detectPlayersQuietly() {
        if (!container.connection.isConnected()) return
        // Se refresca en cada conexión: si se cambia de TV o se desinstala una
        // app, la lista y la validación del reproductor deben ser actuales.
        runCatching { _players.value = container.connection.detectPlayers() }
        validatePlayer()
    }

    /** Si el reproductor guardado ya no está instalado, vuelve a «Automático». */
    private fun validatePlayer() {
        val selected = settings.value.playerPackage
        if (selected.isBlank() || _players.value.isEmpty()) return
        if (_players.value.none { it.packageName == selected }) {
            container.settings.update { it.copy(playerPackage = "") }
            message("El reproductor elegido ya no está en la TV; se usará el automático")
        }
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
            } catch (e: CancellationException) {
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

    private fun screenshotName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "caixun-captura-$stamp.png"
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
