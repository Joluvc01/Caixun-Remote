package com.joluvc01.tvremote

import com.joluvc01.tvremote.ui.DpadGesture
import com.joluvc01.tvremote.ui.dpadGesture
import com.joluvc01.tvremote.ui.mapPointerToScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PointerMathTest {

    @Test
    fun `el centro del pad cae en el centro de la pantalla`() {
        assertEquals(
            960 to 540,
            mapPointerToScreen(1000, 500, 1920, 1080, 500f, 250f),
        )
    }

    @Test
    fun `las esquinas cubren toda la pantalla`() {
        assertEquals(0 to 0, mapPointerToScreen(1000, 500, 1920, 1080, 0f, 0f))
        assertEquals(1919 to 1079, mapPointerToScreen(1000, 500, 1920, 1080, 1000f, 500f))
    }

    @Test
    fun `recorta un punto fuera del pad`() {
        assertEquals(0 to 0, mapPointerToScreen(1000, 500, 1920, 1080, -80f, -20f))
        assertEquals(1919 to 1079, mapPointerToScreen(1000, 500, 1920, 1080, 1500f, 900f))
    }

    @Test
    fun `devuelve null mientras no hay medidas`() {
        assertNull(mapPointerToScreen(0, 500, 1920, 1080, 10f, 10f))
        assertNull(mapPointerToScreen(1000, 0, 1920, 1080, 10f, 10f))
        assertNull(mapPointerToScreen(1000, 500, 0, 1080, 10f, 10f))
    }

    @Test
    fun `un arrastre corto no mueve el foco`() {
        assertNull(dpadGesture(dx = 10f, dy = 8f, stepPx = 50f))
    }

    @Test
    fun `elige el eje dominante`() {
        assertEquals(DpadGesture("KEYCODE_DPAD_RIGHT", 4), dpadGesture(200f, 10f, 50f))
        assertEquals(DpadGesture("KEYCODE_DPAD_LEFT", 2), dpadGesture(-100f, -10f, 50f))
        assertEquals(DpadGesture("KEYCODE_DPAD_DOWN", 3), dpadGesture(20f, 150f, 50f))
        assertEquals(DpadGesture("KEYCODE_DPAD_UP", 2), dpadGesture(-10f, -100f, 50f))
    }

    @Test
    fun `limita las repeticiones a seis`() {
        assertEquals(DpadGesture("KEYCODE_DPAD_DOWN", 6), dpadGesture(0f, 1000f, 50f))
    }
}
