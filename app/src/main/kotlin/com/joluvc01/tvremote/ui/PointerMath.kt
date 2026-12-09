package com.joluvc01.tvremote.ui

import kotlin.math.abs
import kotlin.math.roundToInt

/** Tecla de foco y repeticiones que produce un arrastre en modo Flechas. */
internal data class DpadGesture(val code: String, val steps: Int)

/**
 * Traduce un punto del pad (en píxeles) a una coordenada de la pantalla de la
 * TV. Devuelve `null` si todavía no se conoce alguno de los dos tamaños.
 */
internal fun mapPointerToScreen(
    padWidth: Int,
    padHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
    x: Float,
    y: Float,
): Pair<Int, Int>? {
    if (padWidth <= 0 || padHeight <= 0 || screenWidth <= 0 || screenHeight <= 0) return null
    val screenX = (x / padWidth * screenWidth).roundToInt().coerceIn(0, screenWidth - 1)
    val screenY = (y / padHeight * screenHeight).roundToInt().coerceIn(0, screenHeight - 1)
    return screenX to screenY
}

/**
 * Convierte un arrastre en una tecla de foco. Manda el eje dominante y suma
 * una repetición por cada [stepPx] píxeles, con un tope de 6 para no inundar
 * el socket ADB.
 */
internal fun dpadGesture(dx: Float, dy: Float, stepPx: Float): DpadGesture? {
    if (stepPx <= 0f) return null
    val horizontal = abs(dx) >= abs(dy)
    val distance = if (horizontal) abs(dx) else abs(dy)
    if (distance < stepPx) return null
    val steps = (distance / stepPx).roundToInt().coerceIn(1, 6)
    val code = when {
        horizontal && dx > 0 -> "KEYCODE_DPAD_RIGHT"
        horizontal -> "KEYCODE_DPAD_LEFT"
        dy > 0 -> "KEYCODE_DPAD_DOWN"
        else -> "KEYCODE_DPAD_UP"
    }
    return DpadGesture(code, steps)
}
