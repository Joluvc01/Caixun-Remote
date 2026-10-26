package com.joluvc01.tvremote.adb

/** Volumen del stream de música de la TV y su máximo. */
data class VolumeState(val level: Int, val max: Int) {
    init {
        require(max > 0) { "El máximo de volumen debe ser positivo" }
    }

    val fraction: Float get() = level.toFloat() / max
}

/** Interpreta la salida de `cmd media_session volume --stream 3 --get`. */
object VolumeReader {

    private val PATTERN = Regex("""volume is (\d+) in range \[(\d+)\.\.(\d+)]""")

    fun parse(output: String): VolumeState? {
        val match = PATTERN.find(output) ?: return null
        val level = match.groupValues[1].toIntOrNull() ?: return null
        val max = match.groupValues[3].toIntOrNull() ?: return null
        if (max <= 0) return null
        return VolumeState(level.coerceIn(0, max), max)
    }
}
