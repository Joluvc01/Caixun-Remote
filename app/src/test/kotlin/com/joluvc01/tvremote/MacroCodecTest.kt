package com.joluvc01.tvremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroCodecTest {

    @Test
    fun `codifica y recupera las macros`() {
        val macros = listOf(
            Macro("uno", "Modo cine", listOf("input keyevent KEYCODE_HOME", "echo ok")),
            Macro("dos", "Apagar", listOf("input keyevent KEYCODE_SLEEP")),
        )
        assertEquals(macros, MacroCodec.decode(MacroCodec.encode(macros)))
    }

    @Test
    fun `una macro corrupta no borra las demas`() {
        val raw = """
            [
              {"id":"uno","name":"Buena","commands":["echo ok"]},
              {"id":"dos","name":"","commands":["echo ok"]},
              {"id":"tres","name":"Sin comandos","commands":[]},
              {"name":"sin id","commands":["echo ok"]}
            ]
        """.trimIndent()

        val decoded = MacroCodec.decode(raw)
        assertEquals(listOf("uno"), decoded.map { it.id })
    }

    @Test
    fun `el editor ignora lineas vacias y comentarios`() {
        val commands = MacroCodec.parseCommands(
            """
            # abre el inicio

              input keyevent KEYCODE_HOME
              echo ok
            """.trimIndent()
        )
        assertEquals(
            listOf("input keyevent KEYCODE_HOME", "echo ok"),
            commands,
        )
    }

    @Test
    fun `json invalido devuelve lista vacia`() {
        assertTrue(MacroCodec.decode(null).isEmpty())
        assertTrue(MacroCodec.decode("no es json").isEmpty())
    }
}
