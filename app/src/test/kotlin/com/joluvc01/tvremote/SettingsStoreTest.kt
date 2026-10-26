package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.SoundProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsStoreTest {

    @Test
    fun `sanea los valores fuera de rango`() {
        val settings = sanitizeSettings(
            AppSettings(
                host = "   ",
                port = 0,
                mac = "  aa:bb:cc:dd:ee:ff  ",
                powerMode = "POWER",
                streamPort = -4,
                playerPackage = "  org.videolan.vlc  ",
                soundProfile = "inexistente",
            )
        )

        assertEquals("192.168.1.17", settings.host)
        assertEquals(1, settings.port)
        assertEquals("aa:bb:cc:dd:ee:ff", settings.mac)
        assertEquals("sleep", settings.powerMode)
        assertEquals(0, settings.streamPort)
        assertEquals("org.videolan.vlc", settings.playerPackage)
        assertEquals(SoundProfile.STABLE, settings.soundProfile)
    }

    @Test
    fun `conserva los valores validos y recorta los limites`() {
        val valid = sanitizeSettings(
            AppSettings(
                host = " 192.168.1.17 ",
                port = 5555,
                mac = "AA:BB:CC:DD:EE:FF",
                powerMode = "toggle",
                streamPort = 70_000,
                playerPackage = "org.videolan.vlc",
                soundProfile = SoundProfile.CINEMA,
            )
        )
        assertEquals("192.168.1.17", valid.host)
        assertEquals(5555, valid.port)
        assertEquals("toggle", valid.powerMode)
        assertEquals(65535, valid.streamPort)
        assertEquals(SoundProfile.CINEMA, valid.soundProfile)

        assertEquals(65535, sanitizeSettings(valid.copy(port = 70_000)).port)
    }
}
