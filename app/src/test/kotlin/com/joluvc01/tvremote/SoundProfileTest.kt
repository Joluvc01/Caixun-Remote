package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.SoundProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundProfileTest {

    @Test
    fun `estable deja el limitador encendido y quita los efectos`() {
        val commands = SoundProfile.commands(SoundProfile.STABLE)
        assertTrue(commands.contains("settings put global sound_effect Off"))
        assertTrue(commands.contains("settings put global sound_dts_limiter 1"))
        assertTrue(commands.contains("settings put global sound_auto_volume_leveling 0"))
        assertTrue(commands.contains("settings put global sound_equalizer_detail_500hz 0"))
    }

    @Test
    fun `cine conserva el procesado pero mantiene el limitador`() {
        val commands = SoundProfile.commands(SoundProfile.CINEMA)
        assertTrue(commands.contains("settings put global sound_effect On"))
        assertTrue(commands.contains("settings put global sound_dts_drc 1"))
        assertTrue(commands.contains("settings put global sound_dts_limiter 1"))
        assertTrue(commands.contains("settings put global sound_equalizer_detail_500hz 0"))
    }

    @Test
    fun `original restaura el ecualizador de fabrica`() {
        val commands = SoundProfile.commands(SoundProfile.ORIGINAL)
        assertTrue(commands.contains("settings put global sound_equalizer_detail_500hz -30"))
        assertTrue(commands.contains("settings put global sound_dts_limiter 0"))
        assertTrue(commands.contains("settings put global sound_auto_volume_leveling 1"))
    }

    @Test
    fun `un perfil desconocido cae en estable`() {
        assertEquals(SoundProfile.STABLE, SoundProfile.sanitize("raro"))
        assertEquals("Estable", SoundProfile.label("raro"))
        assertEquals(
            SoundProfile.commands(SoundProfile.STABLE),
            SoundProfile.commands("raro"),
        )
    }
}
