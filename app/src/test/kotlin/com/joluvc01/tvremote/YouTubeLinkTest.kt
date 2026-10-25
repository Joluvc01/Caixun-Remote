package com.joluvc01.tvremote

import com.joluvc01.tvremote.util.YouTubeLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinkTest {

    @Test
    fun `extrae el enlace corto de youtu be`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract("https://youtu.be/dQw4w9WgXcQ?si=abc123"),
        )
    }

    @Test
    fun `extrae el enlace de watch con lista y parametros`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&start_radio=1",
            ),
        )
    }

    @Test
    fun `acepta el texto que comparte youtube`() {
        val shared = "Never Gonna Give You Up (Official Video)\n" +
            "https://youtu.be/dQw4w9WgXcQ?si=abcdef"
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract(shared),
        )
    }

    @Test
    fun `convierte shorts y live a watch`() {
        assertEquals(
            "https://www.youtube.com/watch?v=abcdefghijk",
            YouTubeLink.extract("https://youtube.com/shorts/abcdefghijk?feature=share"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abcdefghijk",
            YouTubeLink.extract("https://www.youtube.com/live/abcdefghijk?si=xyz"),
        )
    }

    @Test
    fun `unifica music y m youtube`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract("https://music.youtube.com/watch?v=dQw4w9WgXcQ&feature=share"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract("https://m.youtube.com/watch?v=dQw4w9WgXcQ"),
        )
    }

    @Test
    fun `conserva las listas de reproduccion`() {
        assertEquals(
            "https://www.youtube.com/playlist?list=PL1234567890",
            YouTubeLink.extract("https://www.youtube.com/playlist?list=PL1234567890&si=abc"),
        )
    }

    @Test
    fun `quita la puntuacion final del enlace`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeLink.extract("Mira esto (https://youtu.be/dQw4w9WgXcQ)."),
        )
    }

    @Test
    fun `ignora enlaces que no son de youtube`() {
        assertNull(YouTubeLink.extract("https://example.com/video?v=dQw4w9WgXcQ"))
        assertNull(YouTubeLink.extract("no hay ningún enlace"))
        assertNull(YouTubeLink.extract(""))
    }

    @Test
    fun `no confunde un dominio parecido`() {
        assertNull(YouTubeLink.extract("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(YouTubeLink.extract("https://youtube.com.example.org/watch?v=dQw4w9WgXcQ"))
    }
}
