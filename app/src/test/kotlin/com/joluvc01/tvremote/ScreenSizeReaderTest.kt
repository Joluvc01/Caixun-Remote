package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.ScreenSize
import com.joluvc01.tvremote.adb.ScreenSizeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenSizeReaderTest {

    @Test
    fun `prefiere el tamano de override`() {
        val output = """
            Physical size: 3840x2160
            Override size: 1920x1080
        """.trimIndent()

        assertEquals(ScreenSize(width = 1920, height = 1080), ScreenSizeReader.parse(output))
    }

    @Test
    fun `usa el fisico si no hay override`() {
        assertEquals(
            ScreenSize(width = 3840, height = 2160),
            ScreenSizeReader.parse("Physical size: 3840x2160"),
        )
    }

    @Test
    fun `devuelve null si no hay datos`() {
        assertNull(ScreenSizeReader.parse(""))
        assertNull(ScreenSizeReader.parse("Invalid command: size"))
    }

    @Test
    fun `ignora tamanos invalidos`() {
        assertNull(ScreenSizeReader.parse("Override size: 0x1080"))
        assertNull(ScreenSizeReader.parse("Physical size: 1920x0"))
        assertNull(ScreenSizeReader.parse("Physical size: anchoxalto"))
    }
}
