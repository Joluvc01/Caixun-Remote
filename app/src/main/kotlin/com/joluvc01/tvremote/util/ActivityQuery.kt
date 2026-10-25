package com.joluvc01.tvremote.util

/** Parser de la salida de `cmd package query-activities`. */
object ActivityQuery {

    private val PACKAGE_NAME = Regex("""packageName=([A-Za-z0-9_.]+)""")
    private val COMPONENT = Regex("""([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")

    /**
     * Paquetes que pueden abrir un intent. El volcado de ActivityInfo usa
     * `packageName=...`; otras versiones imprimen `paquete/actividad`. Se
     * aceptan ambos formatos y se eliminan duplicados conservando el orden.
     */
    fun parsePackages(output: String): List<String> = buildList {
        PACKAGE_NAME.findAll(output).forEach { add(it.groupValues[1]) }
        COMPONENT.findAll(output).forEach { add(it.groupValues[1]) }
    }.distinct()
}
