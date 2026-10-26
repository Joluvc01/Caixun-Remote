package com.joluvc01.tvremote

import android.content.Context
import com.joluvc01.tvremote.adb.SoundProfile

/** Ajustes persistentes y observables de la app. */
data class AppSettings(
    val host: String = "192.168.1.17",
    val port: Int = 5555,
    val mac: String = "",
    val wolEnabled: Boolean = true,
    /** "sleep" usa KEYCODE_SLEEP; "toggle" usa KEYCODE_POWER. */
    val powerMode: String = "sleep",
    val autoConnect: Boolean = true,
    /** Mantiene la conexión ADB viva con el móvil bloqueado (servicio en primer plano). */
    val keepSession: Boolean = true,
    /** 0 = elegir un puerto libre automáticamente. */
    val streamPort: Int = 8080,
    /** Vacío = reproductor automático (intent genérico). */
    val playerPackage: String = "",
    /** Perfil de sonido aplicado por ADB: stable, cinema u original. */
    val soundProfile: String = SoundProfile.STABLE,
)

/**
 * Reglas de saneamiento compartidas por el almacén y los tests. Todo lo que
 * entra por la UI termina aquí antes de persistirse.
 */
internal fun sanitizeSettings(input: AppSettings): AppSettings = input.copy(
    host = input.host.trim().ifBlank { "192.168.1.17" },
    port = input.port.coerceIn(1, 65535),
    mac = input.mac.trim(),
    powerMode = if (input.powerMode == "toggle") "toggle" else "sleep",
    streamPort = input.streamPort.coerceIn(0, 65535),
    playerPackage = input.playerPackage.trim(),
    soundProfile = SoundProfile.sanitize(input.soundProfile),
)

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(load())
    val state: kotlinx.coroutines.flow.StateFlow<AppSettings> = _state

    fun update(block: (AppSettings) -> AppSettings) {
        val updated = sanitizeSettings(block(_state.value))
        prefs.edit()
            .putString(KEY_HOST, updated.host)
            .putInt(KEY_PORT, updated.port)
            .putString(KEY_MAC, updated.mac)
            .putBoolean(KEY_WOL, updated.wolEnabled)
            .putString(KEY_POWER_MODE, updated.powerMode)
            .putBoolean(KEY_AUTO_CONNECT, updated.autoConnect)
            .putBoolean(KEY_KEEP_SESSION, updated.keepSession)
            .putInt(KEY_STREAM_PORT, updated.streamPort)
            .putString(KEY_PLAYER, updated.playerPackage)
            .putString(KEY_SOUND_PROFILE, updated.soundProfile)
            .apply()
        _state.value = updated
    }

    private fun load(): AppSettings = sanitizeSettings(
        AppSettings(
            host = prefs.getString(KEY_HOST, "192.168.1.17").orEmpty(),
            port = prefs.getInt(KEY_PORT, 5555),
            mac = prefs.getString(KEY_MAC, "").orEmpty(),
            wolEnabled = prefs.getBoolean(KEY_WOL, true),
            powerMode = prefs.getString(KEY_POWER_MODE, "sleep").orEmpty(),
            autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, true),
            keepSession = prefs.getBoolean(KEY_KEEP_SESSION, true),
            streamPort = prefs.getInt(KEY_STREAM_PORT, 8080),
            playerPackage = prefs.getString(KEY_PLAYER, "").orEmpty(),
            soundProfile = prefs.getString(KEY_SOUND_PROFILE, SoundProfile.STABLE).orEmpty(),
        )
    )

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_MAC = "mac"
        const val KEY_WOL = "wol"
        const val KEY_POWER_MODE = "power_mode"
        const val KEY_AUTO_CONNECT = "auto_connect"
        const val KEY_KEEP_SESSION = "keep_session"
        const val KEY_STREAM_PORT = "stream_port"
        const val KEY_PLAYER = "player"
        const val KEY_SOUND_PROFILE = "sound_profile"
    }
}
