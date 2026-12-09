package com.joluvc01.tvremote.adb

/** Tamaño lógico de la pantalla de la TV, el que esperan los comandos `input`. */
data class ScreenSize(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "La pantalla debe tener un tamaño positivo" }
    }
}

/**
 * Interpreta `wm size`. La TV imprime el tamaño físico (3840x2160) y, si está
 * activo, un tamaño de sustitución (1920x1080); `input` usa este último.
 */
object ScreenSizeReader {

    private val OVERRIDE = Regex("""Override size:\s*(\d+)x(\d+)""")
    private val PHYSICAL = Regex("""Physical size:\s*(\d+)x(\d+)""")

    fun parse(output: String): ScreenSize? {
        val match = OVERRIDE.find(output) ?: PHYSICAL.find(output) ?: return null
        val width = match.groupValues[1].toIntOrNull() ?: return null
        val height = match.groupValues[2].toIntOrNull() ?: return null
        if (width <= 0 || height <= 0) return null
        return ScreenSize(width, height)
    }
}
