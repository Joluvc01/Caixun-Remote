package com.joluvc01.tvremote.adb

import com.joluvc01.tvremote.SettingsStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Encendido y apagado: ADB cuando está despierta, Wake-on-LAN cuando no. */
class TvPower(
    private val connection: TvConnection,
    private val settings: SettingsStore,
) {

    /**
     * Si ya hay conexión, despierta la pantalla con WAKEUP. Si no, manda un magic
     * packet y reintenta conectar durante ~30 s. La TV debe tener activado
     * Wake-on-LAN / «red en modo de espera» para responder apagada.
     */
    suspend fun turnOn() {
        val s = settings.state.value

        if (connection.isConnected()) {
            // Si WAKEUP falla, la excepción sube: antes se devolvía «encendida»
            // aunque el comando no hubiera llegado a la TV.
            connection.execute("input keyevent KEYCODE_WAKEUP", 4_000)
            return
        }

        if (s.wolEnabled && s.mac.isNotBlank()) {
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { WakeOnLan.send(s.mac, s.host) }
            }
        }

        var lastError: Throwable? = null
        repeat(6) { attempt ->
            delay(if (attempt == 0) 1_000 else 2_000)
            try {
                connection.connect(s.host, s.port, 8_000, quiet = true)
                connection.execute("input keyevent KEYCODE_WAKEUP", 4_000)
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
            }
        }

        val hint = when {
            s.mac.isBlank() -> "Falta la MAC: conéctate una vez y pulsa «Leer MAC de la TV»."
            !s.wolEnabled -> "Wake-on-LAN está desactivado en los ajustes."
            else -> "Comprueba que la TV tenga activado WoL/«red en espera» y esté en la misma Wi-Fi."
        }
        throw IOException("No pude encender la TV. $hint (${lastError?.message ?: "sin respuesta"})")
    }

    /** Suspende la TV. Por defecto KEYCODE_SLEEP; se puede cambiar a POWER (toggle). */
    suspend fun turnOff() {
        val code = if (settings.state.value.powerMode == "toggle") "KEYCODE_POWER" else "KEYCODE_SLEEP"
        connection.execute("input keyevent $code", 6_000)
    }
}
