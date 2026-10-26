package com.joluvc01.tvremote.adb

/**
 * Perfiles de sonido que se aplican por ADB con `settings put global`.
 *
 * La Caixun guarda el procesado de audio en ajustes globales. El perfil
 * «Estable» es el que quitó la distorsión a volumen medio en las pruebas con
 * el altavoz interno; «Cine» conserva el procesado pero mantiene el limitador;
 * «Original» restaura los valores de fábrica.
 */
object SoundProfile {

    const val STABLE = "stable"
    const val CINEMA = "cinema"
    const val ORIGINAL = "original"

    val ALL = listOf(STABLE, CINEMA, ORIGINAL)

    fun sanitize(id: String): String = id.takeIf { it in ALL } ?: STABLE

    fun label(id: String): String = when (sanitize(id)) {
        CINEMA -> "Cine"
        ORIGINAL -> "Original"
        else -> "Estable"
    }

    fun description(id: String): String = when (sanitize(id)) {
        CINEMA -> "Efectos y surround activos, ecualizador plano y limitador encendido."
        ORIGINAL -> "Valores de fábrica, incluido el ecualizador con 500 Hz a -30."
        else -> "Sin efectos, sin nivelación, sin surround y con limitador. El más limpio."
    }

    fun commands(id: String): List<String> = when (sanitize(id)) {
        CINEMA -> cinema()
        ORIGINAL -> original()
        else -> stable()
    }

    private fun stable(): List<String> = listOf(
        put("sound_effect", "Off"),
        put("sound_auto_volume_leveling", "0"),
        put("sound_sound_surround", "0"),
        put("sound_surround", "0"),
        put("sound_dts_drc", "0"),
        put("sound_dts_limiter", "1"),
        put("sound_equalizer", "0"),
    ) + flatEqualizer() + listOf(
        put("sound_bass", "50"),
        put("sound_treble", "50"),
    )

    private fun cinema(): List<String> = listOf(
        put("sound_effect", "On"),
        put("sound_auto_volume_leveling", "0"),
        put("sound_sound_surround", "1"),
        put("sound_surround", "0"),
        put("sound_dts_drc", "1"),
        put("sound_dts_limiter", "1"),
        put("sound_equalizer", "0"),
    ) + flatEqualizer() + listOf(
        put("sound_bass", "50"),
        put("sound_treble", "50"),
    )

    private fun original(): List<String> = listOf(
        put("sound_effect", "On"),
        put("sound_auto_volume_leveling", "1"),
        put("sound_sound_surround", "1"),
        put("sound_surround", "0"),
        put("sound_dts_drc", "1"),
        put("sound_dts_limiter", "0"),
        put("sound_equalizer", "0"),
        put("sound_equalizer_detail_120hz", "0"),
        put("sound_equalizer_detail_500hz", "-30"),
        put("sound_equalizer_detail_1500hz", "0"),
        put("sound_equalizer_detail_5000hz", "0"),
        put("sound_equalizer_detail_10000hz", "0"),
        put("sound_bass", "50"),
        put("sound_treble", "50"),
    )

    private fun flatEqualizer(): List<String> = listOf(
        put("sound_equalizer_detail_120hz", "0"),
        put("sound_equalizer_detail_500hz", "0"),
        put("sound_equalizer_detail_1500hz", "0"),
        put("sound_equalizer_detail_5000hz", "0"),
        put("sound_equalizer_detail_10000hz", "0"),
    )

    private fun put(key: String, value: String): String = "settings put global $key $value"
}
