package com.joluvc01.tvremote

import com.joluvc01.tvremote.util.ShareText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTextTest {

    @Test
    fun `action send con titulo y enlace`() {
        val links = ShareText.fromSend(
            "Never Gonna Give You Up",
            "Mira esto: https://youtu.be/dQw4w9WgXcQ?si=abc",
        )
        assertEquals(listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), links)
    }

    @Test
    fun `action send multiple une y elimina duplicados`() {
        val links = ShareText.fromSendMultiple(
            listOf(
                "https://youtu.be/dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10",
                "https://youtube.com/shorts/abcdefghijk?feature=share",
            )
        )
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://www.youtube.com/watch?v=abcdefghijk",
            ),
            links,
        )
    }

    @Test
    fun `action view normaliza el enlace corto`() {
        assertEquals(
            listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            ShareText.fromView("https://youtu.be/dQw4w9WgXcQ"),
        )
    }

    @Test
    fun `ignora acciones sin enlaces de youtube`() {
        assertTrue(ShareText.fromSend(null as CharSequence?).isEmpty())
        assertTrue(ShareText.fromSend("hola sin enlaces").isEmpty())
        assertTrue(ShareText.fromSendMultiple(null).isEmpty())
        assertTrue(ShareText.fromView(null).isEmpty())
        assertTrue(ShareText.fromView("https://example.com/video?v=dQw4w9WgXcQ").isEmpty())
    }
}
