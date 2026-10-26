package com.joluvc01.tvremote.util

/**
 * Oculta del registro lo que no debe acabar en una captura o en un archivo
 * exportado: el texto escrito en la TV y los tokens de las URLs de medios.
 */
object LogRedactor {

    private val INPUT_TEXT = Regex("""(input text\s+).*$""")
    private val MEDIA_TOKEN = Regex("""(/m/)[0-9a-fA-F]{16,}""")

    fun redact(command: String, maxLength: Int = 200): String {
        val line = command.lineSequence().firstOrNull().orEmpty()
        val withoutText = INPUT_TEXT.replace(line) { match ->
            match.groupValues[1] + "<texto>"
        }
        val withoutToken = MEDIA_TOKEN.replace(withoutText) { match ->
            match.groupValues[1] + "…"
        }
        return withoutToken.take(maxLength)
    }
}
