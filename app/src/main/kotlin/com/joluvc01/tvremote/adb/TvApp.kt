package com.joluvc01.tvremote.adb

import java.util.Locale

/** App lanzable instalada en la TV. */
data class TvApp(
    val packageName: String,
    val label: String,
)

/**
 * Nombres legibles para las apps habituales y utilidades para etiquetar las
 * que se descubren en la TV. El shell de Android no expone las etiquetas de
 * las apps, así que las desconocidas se derivan del nombre del paquete.
 */
object TvApps {

    private val KNOWN_LABELS = mapOf(
        "org.smarttube.stable" to "SmartTube",
        "org.smarttube.beta" to "SmartTube Beta",
        "com.teamsmart.videomanager.tv" to "SmartTube",
        "com.xuper.netxxus" to "Xuper TV",
        "com.stremio.one" to "Stremio",
        "com.tcl.browser" to "Navegador",
        "com.netflix.ninja" to "Netflix",
        "com.google.android.youtube.tv" to "YouTube",
        "com.google.android.videos" to "Google TV",
        "org.videolan.vlc" to "VLC",
        "com.brouken.player" to "Just Player",
        "com.mxtech.videoplayer.ad" to "MX Player",
        "org.xbmc.kodi" to "Kodi",
        "org.codesector.novavideoplayer" to "Nova Video Player",
        "com.disney.disneyplus" to "Disney+",
        "com.wbd.stream" to "Max",
        "com.amazon.amazonvideo.livingroom" to "Prime Video",
        "com.spotify.tv.android" to "Spotify",
        "com.google.android.youtube" to "YouTube",
    )

    /** Apps de sistema que no aportan nada en la lista de accesos directos. */
    private val IGNORED = setOf(
        "com.android.systemui",
        "com.android.settings",
        "com.android.tv.settings",
        "com.android.vending",
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.tcl.tv",
        "com.gathin.tvhome",
        "com.msandroid.mobile",
    )

    private val IGNORED_PREFIXES = listOf(
        "com.android.inputmethod.",
        "com.mediatek.",
        "com.mstar.",
    )

    /** Lista de respaldo mientras la TV aún no ha respondido. */
    val fallback: List<TvApp> = listOf(
        TvApp("org.smarttube.stable", "SmartTube"),
        TvApp("com.xuper.netxxus", "Xuper TV"),
        TvApp("com.stremio.one", "Stremio"),
        TvApp("com.tcl.browser", "Navegador"),
        TvApp("com.netflix.ninja", "Netflix"),
        TvApp("com.google.android.youtube.tv", "YouTube"),
        TvApp("org.videolan.vlc", "VLC"),
        TvApp("org.xbmc.kodi", "Kodi"),
    )

    fun label(packageName: String): String {
        KNOWN_LABELS[packageName]?.let { return it }
        val tail = packageName.substringAfterLast('.').ifBlank { packageName }
        return tail.replace('_', ' ')
            .replaceFirstChar { ch -> ch.uppercase(Locale.getDefault()) }
    }

    fun isIgnored(packageName: String): Boolean =
        packageName in IGNORED || IGNORED_PREFIXES.any { packageName.startsWith(it) }
}
