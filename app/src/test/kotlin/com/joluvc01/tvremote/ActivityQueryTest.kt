package com.joluvc01.tvremote

import com.joluvc01.tvremote.util.ActivityQuery
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityQueryTest {

    @Test
    fun `lee packageName del volcado real de la tv`() {
        val output = """
            1 activities found:
              Activity #0:
                priority=0 preferredOrder=0 match=0x608000 specificIndex=-1 isDefault=true
                ActivityInfo:
                  name=com.tcl.browser.portal.browse.activity.PlayWebVideoActivity
                  packageName=com.tcl.browser
                  labelRes=0x7f130300 nonLocalizedLabel=null icon=0x0 banner=0x0
                  ApplicationInfo:
                    name=com.tcl.browser.MainApplication
                    packageName=com.tcl.browser
        """.trimIndent()

        assertEquals(listOf("com.tcl.browser"), ActivityQuery.parsePackages(output))
    }

    @Test
    fun `acepta el formato paquete actividad y elimina duplicados`() {
        val output = """
            Activity #0:
              name=com.example.player/com.example.player.PlayerActivity
              packageName=com.example.player
            Activity #1:
              name=org.videolan.vlc/org.videolan.vlc.gui.video.VideoPlayerActivity
        """.trimIndent()

        assertEquals(
            listOf("com.example.player", "org.videolan.vlc"),
            ActivityQuery.parsePackages(output),
        )
    }

    @Test
    fun `salida vacia no devuelve paquetes`() {
        assertEquals(emptyList<String>(), ActivityQuery.parsePackages(""))
    }
}
