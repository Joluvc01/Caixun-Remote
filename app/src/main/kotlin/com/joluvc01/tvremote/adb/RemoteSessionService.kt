package com.joluvc01.tvremote.adb

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.joluvc01.tvremote.AppContainer
import com.joluvc01.tvremote.MainActivity
import com.joluvc01.tvremote.R
import com.joluvc01.tvremote.TvRemoteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Mantiene viva la conexión ADB mientras el móvil está bloqueado.
 *
 * Android congela o mata las apps en segundo plano y puede apagar la radio
 * Wi-Fi, lo que cierra el socket. Un servicio en primer plano evita las dos
 * cosas y este bucle vuelve a conectar solo si la TV se reinicia o cambia de
 * red. La notificación es obligatoria para un servicio en primer plano, pero
 * se puede desactivar en Ajustes («Mantener la conexión…»).
 *
 * No guarda el estado de la conexión: siempre lee [AppContainer.settings] y
 * [AppContainer.connection], que son únicos para toda la app.
 */
class RemoteSessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = container()
        if (intent?.action == ACTION_STOP) {
            scope.launch {
                runCatching { container?.connection?.disconnect() }
                ServiceCompat.stopForeground(this@RemoteSessionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val keep = container?.settings?.state?.value?.keepSession ?: true
        if (container == null || !keep) {
            stopSelf()
            return START_NOT_STICKY
        }

        showNotification(stateText(container.connection.state.value))
        acquireWifiLock()
        if (loop == null) {
            observeConnection()
            loop = scope.launch { reconnectLoop() }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        runCatching { wifiLock?.release() }
        wifiLock = null
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        super.onDestroy()
    }

    private fun container(): AppContainer? = (application as? TvRemoteApp)?.container

    /** Copia el estado de la conexión a la notificación. */
    private fun observeConnection() {
        val c = container()?.connection ?: return
        scope.launch {
            c.state.collect { state -> notify(stateText(state)) }
        }
    }

    private fun stateText(state: ConnState): String = when (state) {
        is ConnState.Connected ->
            "Conectado a ${state.host}:${state.port}" +
                (state.model?.let { " · $it" } ?: "")
        ConnState.WaitingApproval ->
            "Mira la TV: marca «Permitir siempre» y pulsa Permitir"
        ConnState.Connecting -> "Conectando con la TV…"
        is ConnState.Failed -> "Reconectando con la TV…"
        ConnState.Disconnected -> "Sin conexión"
    }

    /**
     * Vigila la conexión y la recupera sin intervención del usuario. El
     * intervalo crece hasta 60 s para no gastar batería si la TV está apagada.
     */
    private suspend fun reconnectLoop() {
        var backoff = 5_000L
        while (scope.isActive) {
            val container = container() ?: return
            val connection = container.connection
            val settings = container.settings.state.value

            if (connection.isConnected()) {
                val alive = runCatching { connection.healthCheck() }.getOrDefault(false)
                if (alive) {
                    backoff = 5_000L
                    delay(idleDelayMs())
                    continue
                }
            }

            val reconnected = runCatching {
                connection.ensureConnected(settings.host, settings.port, 60_000, quiet = true)
            }.isSuccess
            if (reconnected) {
                backoff = 5_000L
                delay(idleDelayMs())
            } else {
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }
    }

    /**
     * Con la pantalla apagada no hace falta comprobar tan a menudo: el socket
     * no necesita tráfico y un comando del usuario reconecta al instante. Así
     * se evita despertar la CPU cada 20 s durante toda la noche.
     */
    private fun idleDelayMs(): Long {
        val power = getSystemService(PowerManager::class.java)
        return if (power?.isInteractive == false) SCREEN_OFF_MS else HEALTH_MS
    }

    private fun showNotification(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun buildNotification(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_tv)
        .setContentTitle("Caixun Remote")
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        )
        .addAction(
            0,
            "Desconectar",
            PendingIntent.getService(
                this,
                1,
                Intent(this, RemoteSessionService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    /**
     * Evita que la radio Wi-Fi se duerma con la pantalla apagada. No se usa un
     * wakelock: el socket no necesita CPU despierta, solo que la radio siga
     * asociada para recibir respuestas de la TV.
     */
    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        if (wifiLock != null) return
        val manager = applicationContext.getSystemService(WifiManager::class.java) ?: return
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = runCatching {
            manager.createWifiLock(mode, "caixun-remote:adb").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Conexión con la TV",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Mantiene el mando conectado aunque se bloquee el móvil"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "remote_session"
        private const val NOTIFICATION_ID = 43
        private const val ACTION_STOP = "com.joluvc01.tvremote.STOP_SESSION"
        private const val HEALTH_MS = 20_000L
        private const val SCREEN_OFF_MS = 120_000L

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, RemoteSessionService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RemoteSessionService::class.java))
        }
    }
}
