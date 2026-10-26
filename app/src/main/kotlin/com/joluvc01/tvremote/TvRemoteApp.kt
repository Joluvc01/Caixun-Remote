package com.joluvc01.tvremote

import android.app.Application
import android.content.Context
import com.joluvc01.tvremote.adb.TvConnection
import com.joluvc01.tvremote.adb.TvPower
import com.joluvc01.tvremote.media.MediaRepository
import com.joluvc01.tvremote.media.PlaybackManager
import java.io.File

/** Contenedor manual de dependencias: no hace falta ninguna librería de DI. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings = SettingsStore(appContext)
    val connection = TvConnection(settings, File(appContext.filesDir, "keys"))
    val media = MediaRepository(appContext)
    val playback = PlaybackManager(appContext, settings, connection)
    val power = TvPower(connection, settings)
    val macros = MacroStore(appContext)
}

class TvRemoteApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
