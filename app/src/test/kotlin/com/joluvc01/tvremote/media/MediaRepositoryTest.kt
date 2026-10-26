package com.joluvc01.tvremote.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRepositoryTest {

    private fun item(id: String, uri: String = "content://media/$id") = MediaItem(
        id = id,
        uri = uri,
        name = "$id.mp4",
        mime = "video/mp4",
        size = 1_000,
        durationMs = 5_000,
    )

    @Test
    fun `al quitar un archivo devuelve su uri y el resto de la lista`() {
        val items = listOf(item("uno"), item("dos"), item("tres"))
        val plan = planRemoval(items, "dos")

        assertEquals("content://media/dos", plan.uri)
        assertEquals(listOf("uno", "tres"), plan.remaining.map { it.id })
    }

    @Test
    fun `un id inexistente no libera permisos ni cambia la lista`() {
        val items = listOf(item("uno"))
        val plan = planRemoval(items, "fantasma")

        assertNull(plan.uri)
        assertEquals(items, plan.remaining)
    }

    @Test
    fun `la codificacion conserva todos los campos`() {
        val items = listOf(item("uno"), item("dos", "content://media/dos?x=1"))
        val decoded = MediaItemCodec.decode(MediaItemCodec.encode(items))
        assertEquals(items, decoded)
    }

    @Test
    fun `una entrada corrupta no borra el resto de la lista`() {
        val raw = """
            [
              {"id":"uno","uri":"content://media/uno","name":"uno.mp4","mime":"video/mp4","size":10,"duration":20},
              {"name":"sin id ni uri"},
              {"id":"dos","uri":"content://media/dos"}
            ]
        """.trimIndent()

        val decoded = MediaItemCodec.decode(raw)
        assertEquals(listOf("uno", "dos"), decoded.map { it.id })
        assertEquals("application/octet-stream", decoded[1].mime)
        assertEquals(-1L, decoded[1].size)
    }

    @Test
    fun `json invalido o vacio no rompe la carga`() {
        assertTrue(MediaItemCodec.decode(null).isEmpty())
        assertTrue(MediaItemCodec.decode("   ").isEmpty())
        assertTrue(MediaItemCodec.decode("no es json").isEmpty())
    }
}
