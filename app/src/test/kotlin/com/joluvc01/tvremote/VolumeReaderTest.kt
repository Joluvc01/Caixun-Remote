package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.VolumeReader
import com.joluvc01.tvremote.adb.VolumeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeReaderTest {

    @Test
    fun `lee el volumen de la salida de media_session`() {
        val output = """
            [V] will control stream=3 (STREAM_MUSIC)
            [V] will get volume
            [V] Connecting to AudioService
            [V] volume is 18 in range [0..100]
        """.trimIndent()

        assertEquals(VolumeState(level = 18, max = 100), VolumeReader.parse(output))
    }

    @Test
    fun `acepta otros rangos`() {
        assertEquals(
            VolumeState(level = 7, max = 15),
            VolumeReader.parse("[V] volume is 7 in range [0..15]"),
        )
    }

    @Test
    fun `recorta un nivel fuera de rango`() {
        assertEquals(
            VolumeState(level = 100, max = 100),
            VolumeReader.parse("[V] volume is 140 in range [0..100]"),
        )
    }

    @Test
    fun `devuelve null si no hay datos`() {
        assertNull(VolumeReader.parse(""))
        assertNull(VolumeReader.parse("[V] Connecting to AudioService"))
    }

    @Test
    fun `ignora un maximo invalido`() {
        assertNull(VolumeReader.parse("[V] volume is 3 in range [0..0]"))
    }

    @Test
    fun `la fraccion va de 0 a 1`() {
        assertEquals(0f, VolumeState(0, 100).fraction, 0.0001f)
        assertEquals(0.5f, VolumeState(50, 100).fraction, 0.0001f)
        assertEquals(1f, VolumeState(100, 100).fraction, 0.0001f)
    }
}
