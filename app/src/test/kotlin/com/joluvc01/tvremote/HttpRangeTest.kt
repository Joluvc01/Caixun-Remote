package com.joluvc01.tvremote

import com.joluvc01.tvremote.media.parseHttpRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpRangeTest {

    @Test
    fun `sin cabecera devuelve el archivo completo`() {
        val range = parseHttpRange(null, 1_000)
        assertEquals(0L, range.start)
        assertEquals(999L, range.end)
        assertFalse(range.partial)
        assertFalse(range.invalid)
    }

    @Test
    fun `rango cerrado`() {
        val range = parseHttpRange("bytes=100-499", 1_000)
        assertEquals(100L, range.start)
        assertEquals(499L, range.end)
        assertTrue(range.partial)
        assertFalse(range.invalid)
    }

    @Test
    fun `rango abierto hasta el final`() {
        val range = parseHttpRange("bytes=500-", 1_000)
        assertEquals(500L, range.start)
        assertEquals(999L, range.end)
        assertTrue(range.partial)
    }

    @Test
    fun `sufijo`() {
        val range = parseHttpRange("bytes=-200", 1_000)
        assertEquals(800L, range.start)
        assertEquals(999L, range.end)
        assertTrue(range.partial)
    }

    @Test
    fun `recorta el final al tamano del archivo`() {
        val range = parseHttpRange("bytes=900-5000", 1_000)
        assertEquals(900L, range.start)
        assertEquals(999L, range.end)
        assertTrue(range.partial)
    }

    @Test
    fun `inicio fuera de rango es invalido`() {
        assertTrue(parseHttpRange("bytes=1000-", 1_000).invalid)
        assertTrue(parseHttpRange("bytes=2000-3000", 1_000).invalid)
    }

    @Test
    fun `cabecera mal formada es invalida`() {
        assertTrue(parseHttpRange("items=0-10", 1_000).invalid)
        assertTrue(parseHttpRange("bytes=abc", 1_000).invalid)
        assertTrue(parseHttpRange("bytes=100-50", 1_000).invalid)
        assertTrue(parseHttpRange("bytes=-0", 1_000).invalid)
    }

    @Test
    fun `tamano desconocido ignora el rango`() {
        val range = parseHttpRange("bytes=0-99", -1)
        assertEquals(0L, range.start)
        assertEquals(-1L, range.end)
        assertFalse(range.partial)
        assertFalse(range.invalid)
    }
}
