package com.joluvc01.tvremote

import com.joluvc01.tvremote.util.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactorTest {

    @Test
    fun `oculta el texto escrito en la tv`() {
        val redacted = LogRedactor.redact("input text hola%smundo")
        assertTrue(redacted.endsWith("<texto>"))
        assertFalse(redacted.contains("hola"))
    }

    @Test
    fun `oculta el token de la url de medios`() {
        val command = "am start -a android.intent.action.VIEW " +
            "-d 'http://192.168.1.5:8080/m/0123456789abcdef0123456789abcdef/pelicula.mp4'"
        val redacted = LogRedactor.redact(command)
        assertTrue(redacted.contains("/m/…"))
        assertFalse(redacted.contains("0123456789abcdef"))
        assertTrue(redacted.contains("pelicula.mp4"))
    }

    @Test
    fun `deja intactos los comandos normales`() {
        assertEquals(
            "input keyevent KEYCODE_HOME",
            LogRedactor.redact("input keyevent KEYCODE_HOME"),
        )
    }

    @Test
    fun `limita el tamano de una linea larga`() {
        val redacted = LogRedactor.redact("x".repeat(500), maxLength = 40)
        assertEquals(40, redacted.length)
    }
}
