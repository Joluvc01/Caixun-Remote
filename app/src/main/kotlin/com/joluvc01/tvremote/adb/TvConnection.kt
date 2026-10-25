package com.joluvc01.tvremote.adb

import com.joluvc01.tvremote.SettingsStore
import java.io.IOException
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

    suspend fun disconnect() = mutex.withLock {
        closeLocked()
        _state.value = ConnState.Disconnected
        log("Desconectado")
    }

    /**
     * Ejecuta un comando. Si la conexión se ha caído, reconecta y lo reintenta una vez.
     */
    suspend fun execute(command: String, timeoutMs: Int = 8_000): ByteArray = mutex.withLock {
        try {
            execLocked(command, timeoutMs)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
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
        val out = executeText("cat /sys/class/net/*/address 2>/dev/null", 6_000)
        val re = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        return out.lineSequence()
            .map { it.trim() }
            .firstOrNull { mac ->
                re.matches(mac) &&
                    mac != "00:00:00:00:00:00" &&
                    (mac.substring(0, 2).toInt(16) and 1) == 0
            }
            ?.lowercase()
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
            "com.tcl.browser" to "Navegador TCL",
        )

        val result = linkedMapOf<String, TvPlayer>()
        known.forEach { (pkg, label) ->
            if (pkg in installed) result[pkg] = TvPlayer(pkg, label)
        }

        // Además, preguntar al sistema qué apps responden a VIEW de vídeo.
        runCatching {
            val query = executeText(
                "cmd package query-activities -a android.intent.action.VIEW -t video/mp4",
                12_000,
            )
            val re = Regex("""([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")
            re.findAll(query).forEach { match ->
                val pkg = match.groupValues[1]
                if (pkg in installed && pkg !in result) result[pkg] = TvPlayer(pkg, pkg)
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
        log("→ ${command.lineSequence().first().take(140)}")
        val out = withContext(Dispatchers.IO) { c.exec(command, timeoutMs) }
        log("← ${out.size} B")
        return out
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
