package com.joluvc01.tvremote.util

/**
 * Normaliza lo que llega desde la hoja de compartir o desde un enlace abierto
 * con la app. Android entrega el texto de formas distintas según la acción:
 * `SEND` (uno), `SEND_MULTIPLE` (varios) y `VIEW` (en el campo data).
 */
object ShareText {

    fun fromSend(vararg texts: CharSequence?): List<String> =
        links(texts.mapNotNull { it?.toString() })

    fun fromSendMultiple(texts: List<CharSequence?>?): List<String> =
        links(texts.orEmpty().mapNotNull { it?.toString() })

    fun fromView(data: String?): List<String> = links(listOfNotNull(data))

    private fun links(texts: List<String>): List<String> =
        texts.flatMap { YouTubeLink.extractAll(it) }.distinct()
}
