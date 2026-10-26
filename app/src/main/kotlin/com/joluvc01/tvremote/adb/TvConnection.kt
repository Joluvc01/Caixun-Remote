package com.joluvc01.tvremote.adb

import com.joluvc01.tvremote.SettingsStore
import com.joluvc01.tvremote.util.ActivityQuery
import com.joluvc01.tvremote.util.LogRedactor
import com.joluvc01.tvremote.util.NetInfo
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyPair
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ConnState {
    data object Disconnected : ConnState
    data object Connecting : ConnState
    data object WaitingApproval : ConnState
    data class Connected(val host: String, val port: Int, val model: String?) : ConnState
    data class Failed(val message: String) : ConnState
}

data class TvPlayer(val packageName: String, val label: String)

/**
 * Solo se reintenta un comando cuando el fallo indica que el socket se cayó
 * antes de ejecutarlo. Un timeout no se repite: `input keyevent` o `am start`
 * ya podrían haber llegado a la TV y se duplicarían.
 */
internal fun isRetryableConnectionError(error: Throwable): Boolean = when (error) {
    is SocketTimeoutException -> false
    is InterruptedIOException -> false
    is EOFException -> true
    is SocketException -> true
    is UnknownHostException -> true
    is IOException -> {
        val message = error.message.orEmpty()
        message == "sin conexión" ||
            message.contains("cerró la conexión", ignoreCase = true) ||
            message.contains("broken pipe", ignoreCase = true) ||
            message.contains("connection reset", ignoreCase = true)
    }
    else -> false
}

/**
 * Capa de alto nivel sobre [AdbClient]: serializa los comandos, reconecta una vez
 * si algo falla y publica el estado para la UI.
 */
class TvConnection(
    private val settings: SettingsStore,
    private val keysDir: java.io.File,
) {

    private val mutex = Mutex()
    private var client: AdbClient? = null
    private var currentHost: String = ""
    private var currentPort: Int = 0
    private var keyPair: KeyPair? = null

    private val _state = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _fingerprint = MutableStateFlow("")
    val fingerprint: StateFlow<String> = _fingerprint.asStateFlow()

    fun isConnected(): Boolean = client?.isConnected() == true

    suspend fun connect(host: String, port: Int, waitMs: Int = 120_000, quiet: Boolean = false) {
        mutex.withLock { connectLocked(host, port, waitMs, quiet) }
    }

    /**
     * Conecta solo si no hay una conexión viva al mismo destino. Evita que dos
     * flujos simultáneos (arranque automático y enlace compartido) cierren y
     * reabran el socket sin necesidad.
     */
    suspend fun ensureConnected(host: String, port: Int, waitMs: Int = 120_000, quiet: Boolean = false) {
        mutex.withLock {
            if (client?.isConnected() == true && currentHost == host && currentPort == port) {
                return@withLock
            }
            connectLocked(host, port, waitMs, quiet)
        }
    }

    suspend fun disconnect() = mutex.withLock {
        closeLocked()
        _state.value = ConnState.Disconnected
        log("Desconectado")
    }

    /**
     * Ejecuta un comando. Si el socket se cayó, reconecta y lo reintenta una
     * vez. Si el comando pudo ejecutarse (timeout), no lo repite.
     */
    suspend fun execute(command: String, timeoutMs: Int = 8_000): ByteArray = mutex.withLock {
        try {
            execLocked(command, timeoutMs)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isRetryableConnectionError(e)) {
                log("! ${msg(e)} — no se reintenta")
                // Un timeout deja el stream a medias: se cierra para no leer la
                // respuesta del comando anterior en el siguiente.
                closeLocked()
                _state.value = ConnState.Failed(msg(e))
                throw e
            }
            log("! ${msg(e)} — reconectando")
            closeLocked()
            val s = settings.state.value
            connectLocked(s.host, s.port, 60_000, quiet = true)
            log("↻ reintentando el comando")
            execLocked(command, timeoutMs)
        }
    }

    /**
     * Envía un comando solo si ya hay conexión y sin reconectar. Se usa en la
     * repetición al mantener pulsado para no encadenar handshakes si la TV se cayó.
     */
    suspend fun fire(command: String, timeoutMs: Int = 4_000): Boolean = mutex.withLock {
        val c = client ?: return@withLock false
        if (!c.isConnected()) return@withLock false
        runCatching {
            withContext(Dispatchers.IO) { c.exec(command, timeoutMs) }
        }.isSuccess
    }

    suspend fun executeText(command: String, timeoutMs: Int = 8_000): String =
        String(execute(command, timeoutMs), Charsets.UTF_8)

    /** MAC de la interfaz de red de la TV (wlan0/eth0), para Wake-on-LAN. */
    suspend fun readMac(): String? {
        // En esta TV /sys/class/net/*/address está bloqueado para el shell,
        // pero `ip link` sí muestra link/ether. Se prueba primero esa vía.
        val links = runCatching { executeText("ip link 2>/dev/null", 6_000) }.getOrDefault("")
        val addrs = runCatching { executeText("ip -o -4 addr 2>/dev/null", 6_000) }.getOrDefault("")
        val fromIp = NetInfo.chooseMac(
            NetInfo.parseIpLink(links),
            NetInfo.parseIpv4Interfaces(addrs),
        )
        if (fromIp != null) return fromIp

        // Respaldo para TVs donde el shell sí puede leer sysfs.
        val sys = runCatching {
            executeText("cat /sys/class/net/*/address 2>/dev/null", 6_000)
        }.getOrDefault("")
        return sys.lineSequence()
            .map { it.trim() }
            .firstOrNull(NetInfo::isUsableMac)
            ?.lowercase()
    }

    /** Volumen actual del stream de música (`STREAM_MUSIC`). */
    suspend fun readVolume(): VolumeState? {
        val output = runCatching {
            executeText("cmd media_session volume --stream 3 --get 2>/dev/null", 8_000)
        }.getOrDefault("")
        return VolumeReader.parse(output)
    }

    /**
     * Lleva el volumen de música a [level].
     *
     * El shell de la TV no puede fijarlo de golpe: `cmd media_session volume
     * --set` acaba en un `SecurityException` (falta `AUDIO_MEDIA_VOLUME`), y
     * escribir `settings put system volume_music_speaker` no cambia el audio
     * real. Por eso se envían las pulsaciones de volumen que faltan en un solo
     * comando (`input keyevent` acepta varias teclas).
     */
    suspend fun setVolume(level: Int): VolumeState? {
        val current = readVolume() ?: return null
        val target = level.coerceIn(0, current.max)
        val delta = target - current.level
        if (delta != 0) {
            val key = if (delta > 0) "KEYCODE_VOLUME_UP" else "KEYCODE_VOLUME_DOWN"
            val steps = minOf(kotlin.math.abs(delta), MAX_VOLUME_STEPS)
            val keys = List(steps) { key }.joinToString(" ")
            execute("input keyevent $keys", 30_000)
        }
        return readVolume() ?: VolumeState(target, current.max)
    }

    /** Tamaño lógico de la pantalla, que es el que usan los comandos `input`. */
    suspend fun screenSize(): ScreenSize? {
        val output = runCatching { executeText("wm size 2>/dev/null", 6_000) }.getOrDefault("")
        return ScreenSizeReader.parse(output)
    }

    /** Pulsa en una coordenada de la pantalla de la TV. */
    suspend fun tap(x: Int, y: Int) {
        execute("input tap $x $y", 8_000)
    }

    /** Arrastra o desliza de un punto a otro. */
    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 250) {
        val duration = durationMs.coerceIn(50, 5_000)
        execute("input swipe $x1 $y1 $x2 $y2 $duration", 10_000)
    }

    /** Mantiene pulsado un punto (pulsación larga). */
    suspend fun longPress(x: Int, y: Int) {
        execute("input swipe $x $y $x $y 900", 10_000)
    }

    /** Repite una tecla [times] veces en un solo comando. */
    suspend fun sendKeys(code: String, times: Int) {
        val count = times.coerceIn(1, 8)
        execute("input keyevent " + List(count) { code }.joinToString(" "), 8_000)
    }

    /** Apps de la TV que pueden abrir un vídeo/audio por intent. */
    suspend fun detectPlayers(): List<TvPlayer> {
        val installed = executeText("pm list packages", 12_000)
            .lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() }
            .toSet()

        val known = linkedMapOf(
            "org.videolan.vlc" to "VLC",
            "com.brouken.player" to "Just Player",
            "com.mxtech.videoplayer.ad" to "MX Player",
            "org.xbmc.kodi" to "Kodi",
            "org.codesector.novavideoplayer" to "Nova Video Player",
            "com.stremio.one" to "Stremio",
            "com.google.android.videos" to "Google TV",
            // El reproductor web integrado de TCL es el que reproduce HTTP en
            // esta TV (verificado con vídeo MP4 y peticiones Range).
            "com.tcl.browser" to "Reproductor TCL",
        )

        val result = linkedMapOf<String, TvPlayer>()
        known.forEach { (pkg, label) ->
            if (pkg in installed) result[pkg] = TvPlayer(pkg, label)
        }

        // Además, preguntar al sistema qué apps responden a VIEW de vídeo/audio.
        listOf("video/mp4", "audio/mpeg").forEach { mime ->
            runCatching {
                val query = executeText(
                    "cmd package query-activities -a android.intent.action.VIEW -t $mime",
                    12_000,
                )
                ActivityQuery.parsePackages(query).forEach { pkg ->
                    if (pkg in installed && pkg !in result) result[pkg] = TvPlayer(pkg, pkg)
                }
            }
        }

        return result.values.toList()
    }

    /** Borra la clave RSA: la TV volverá a pedir autorización en la próxima conexión. */
    suspend fun resetKey() = mutex.withLock {
        closeLocked()
        keyPair = null
        java.io.File(keysDir, "adbkey").delete()
        java.io.File(keysDir, "adbkey.pub").delete()
        _fingerprint.value = ""
        _state.value = ConnState.Disconnected
        log("Clave ADB borrada; la TV pedirá autorización de nuevo")
    }

    fun clearLog() {
        _log.value = emptyList()
    }

    /**
     * Comprueba que el socket sigue vivo con un `echo` inocuo. Si la TV se ha
     * apagado o ha cambiado de red, la UI deja de mostrar «Conectado».
     */
    suspend fun healthCheck(): Boolean = mutex.withLock {
        val c = client ?: return@withLock false
        if (!c.isConnected()) {
            markLost("socket cerrado")
            return@withLock false
        }

        val ok = runCatching {
            withContext(Dispatchers.IO) {
                c.exec("echo ok", 4_000).toString(Charsets.UTF_8).trim() == "ok"
            }
        }.getOrDefault(false)

        if (!ok) {
            markLost("la TV no respondió")
            return@withLock false
        }
        true
    }

    // ------------------------------------------------------------------ interno

    private suspend fun connectLocked(host: String, port: Int, waitMs: Int, quiet: Boolean) {
        if (client?.isConnected() == true && currentHost == host && currentPort == port) return
        closeLocked()
        if (!quiet) _state.value = ConnState.Connecting
        log("Conectando a $host:$port…")

        val kp = keyPair ?: withContext(Dispatchers.IO) {
            AdbClient.loadOrCreateKey(keysDir)
        }.also {
            keyPair = it
            _fingerprint.value = AdbClient.fingerprint(it)
            log("Clave ADB: ${_fingerprint.value}")
        }

        val c = AdbClient(host, port, kp)
        c.onApproval = {
            _state.value = ConnState.WaitingApproval
            log("La TV pide autorizar la clave (marca «Permitir siempre»)")
        }

        try {
            withContext(Dispatchers.IO) { c.connect(waitMs) }
            client = c
            currentHost = host
            currentPort = port

            val model = runCatching {
                withContext(Dispatchers.IO) { c.execText("getprop ro.product.model", 4_000).trim() }
            }.getOrNull()?.takeIf { it.isNotEmpty() }

            _state.value = ConnState.Connected(host, port, model)
            log("Conectado${model?.let { " · $it" } ?: ""}")
        } catch (e: Exception) {
            c.close()
            client = null
            if (!quiet) _state.value = ConnState.Failed(msg(e))
            log("Fallo al conectar: ${msg(e)}")
            throw e
        }
    }

    private suspend fun execLocked(command: String, timeoutMs: Int): ByteArray {
        if (client?.isConnected() != true) {
            val s = settings.state.value
            connectLocked(s.host, s.port, 60_000, quiet = true)
        }
        val c = client ?: throw IOException("sin conexión")
        log("→ ${LogRedactor.redact(command)}")
        val out = withContext(Dispatchers.IO) { c.exec(command, timeoutMs) }
        log("← ${out.size} B")
        return out
    }

    private fun markLost(reason: String) {
        if (client == null) return
        closeLocked()
        if (_state.value is ConnState.Connected) {
            _state.value = ConnState.Failed("Conexión perdida: $reason")
            log("! Conexión perdida ($reason)")
        }
    }

    private fun closeLocked() {
        client?.close()
        client = null
        currentHost = ""
        currentPort = 0
    }

    private fun log(line: String) {
        val stamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        _log.value = (_log.value + "$stamp  $line").takeLast(80)
    }

    private fun msg(e: Throwable): String =
        e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}

/** Tope de pulsaciones por ajuste: ningún mando sano necesita más. */
private const val MAX_VOLUME_STEPS = 100
