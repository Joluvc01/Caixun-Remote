package com.joluvc01.tvremote

import android.content.Context

/** Ajustes persistentes y observables de la app. */
data class AppSettings(
    val host: String = "192.168.1.17",
    val port: Int = 5555,
    val mac: String = "",
    val wolEnabled: Boolean = true,
    /** "sleep" usa KEYCODE_SLEEP; "toggle" usa KEYCODE_POWER. */
    val powerMode: String = "sleep",
    val autoConnect: Boolean = true,
    /** 0 = elegir un puerto libre automáticamente. */
    val streamPort: Int = 8080,
    /** Vacío = reproductor automático (intent genérico). */
    val playerPackage: String = "",
)

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(load())
    val state: kotlinx.coroutines.flow.StateFlow<AppSettings> = _state

    fun update(block: (AppSettings) -> AppSettings) {
        val updated = block(_state.value).sanitized()
        prefs.edit()
            .putString(KEY_HOST, updated.host)
            .putInt(KEY_PORT, updated.port)
            .putString(KEY_MAC, updated.mac)
            .putBoolean(KEY_WOL, updated.wolEnabled)
            .putString(KEY_POWER_MODE, updated.powerMode)
            .putBoolean(KEY_AUTO_CONNECT, updated.autoConnect)
            .putInt(KEY_STREAM_PORT, updated.streamPort)
            .putString(KEY_PLAYER, updated.playerPackage)
            .apply()
        _state.value = updated
    }

    private fun load(): AppSettings = AppSettings(
        host = prefs.getString(KEY_HOST, "192.168.1.17").orEmpty().ifBlank { "192.168.1.17" },
        port = prefs.getInt(KEY_PORT, 5555).coerceIn(1, 65535),
        mac = prefs.getString(KEY_MAC, "").orEmpty(),
        wolEnabled = prefs.getBoolean(KEY_WOL, true),
        powerMode = prefs.getString(KEY_POWER_MODE, "sleep").orEmpty().let {
            if (it == "toggle") it else "sleep"
        },
        autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, true),
        streamPort = prefs.getInt(KEY_STREAM_PORT, 8080).coerceIn(0, 65535),
        playerPackage = prefs.getString(KEY_PLAYER, "").orEmpty(),
    )

    private fun AppSettings.sanitized(): AppSettings = copy(
        host = host.trim().ifBlank { "192.168.1.17" },
        port = port.coerceIn(1, 65535),
        mac = mac.trim(),
        streamPort = streamPort.coerceIn(0, 65535),
        playerPackage = playerPackage.trim(),
    )

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_MAC = "mac"
        const val KEY_WOL = "wol"
        const val KEY_POWER_MODE = "power_mode"
        const val KEY_AUTO_CONNECT = "auto_connect"
        const val KEY_STREAM_PORT = "stream_port"
        const val KEY_PLAYER = "player"
    }
}
