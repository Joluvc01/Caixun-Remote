package com.joluvc01.tvremote.util

/** Comillas y escapado para comandos que se envían al shell de la TV. */
object Shell {

    /** Comilla simple segura para sh: '...' con '\\'' para las comillas internas. */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /**
     * `input text` no acepta espacios literales (se envían como %s) y el shell
     * interpreta metacaracteres, así que se escapan con barra invertida.
     */
    fun inputText(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '\'' -> append("\\'")
                '"' -> append("\\\"")
                ' ' -> append("%s")
                '\n', '\r', '\t' -> append("%s")
                ';', '&', '(', ')', '|', '<', '>', '$', '`', '*', '?', '#', '~', '^', '{', '}' -> {
                    append('\\').append(ch)
                }
                else -> append(ch)
            }
        }
    }
}
