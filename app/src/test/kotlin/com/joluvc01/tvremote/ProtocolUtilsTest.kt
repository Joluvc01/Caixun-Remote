package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.WakeOnLan
import com.joluvc01.tvremote.util.Net
import com.joluvc01.tvremote.util.Shell
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProtocolUtilsTest {

    @Test
    fun `magic packet tiene 6 bytes ff y 16 repeticiones de la mac`() {
        val mac = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
        val packet = WakeOnLan.magicPacket("AA:BB:CC:DD:EE:FF")

        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, packet.copyOfRange(0, 6))
        repeat(16) { index ->
            assertArrayEquals(mac, packet.copyOfRange(6 + index * 6, 12 + index * 6))
        }
    }

    @Test
    fun `magic packet acepta mac sin separadores`() {
        assertEquals(102, WakeOnLan.magicPacket("aabbccddeeff").size)
        assertEquals(102, WakeOnLan.magicPacket("aa-bb-cc-dd-ee-ff").size)
    }

    @Test
    fun `magic packet rechaza mac invalida`() {
        assertThrows(IllegalArgumentException::class.java) {
            WakeOnLan.magicPacket("no-es-una-mac")
        }
    }

    @Test
    fun `input text convierte espacios y escapa metacaracteres`() {
        assertEquals("hola%smundo", Shell.inputText("hola mundo"))
        assertEquals("a\\;b", Shell.inputText("a;b"))
        assertEquals("precio%s\\$%s5", Shell.inputText("precio \$ 5"))
    }

    @Test
    fun `quote protege comillas simples`() {
        assertEquals("'normal'", Shell.quote("normal"))
        assertEquals("'a'\\''b'", Shell.quote("a'b"))
    }

    @Test
    fun `mime por extension`() {
        assertEquals("video/x-matroska", Net.guessMime("Pelicula.MKV"))
        assertEquals("audio/mpeg", Net.guessMime("cancion.mp3"))
        assertEquals("video/mp4", Net.guessMime("clip.mp4"))
        assertEquals("application/octet-stream", Net.guessMime("archivo.raro"))
    }

    @Test
    fun `tamano legible`() {
        assertEquals("512 B", Net.humanSize(512))
        assertEquals("1.0 KB", Net.humanSize(1024))
        assertEquals("1.5 MB", Net.humanSize(1024L * 1024 + 512 * 1024))
    }
}
