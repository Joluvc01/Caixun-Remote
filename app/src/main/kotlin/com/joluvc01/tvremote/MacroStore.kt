package com.joluvc01.tvremote

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Secuencia de comandos ADB que el usuario puede ejecutar con un toque. */
data class Macro(
    val id: String,
    val name: String,
    val commands: List<String>,
)

/** Almacén local de macros. Cada línea del editor es un comando ADB. */
class MacroStore(context: Context) {

    private val prefs = context.getSharedPreferences("macros", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val macros: StateFlow<List<Macro>> = _state.asStateFlow()

    fun save(macro: Macro) {
        val clean = macro.copy(
            id = macro.id.ifBlank { newId() },
            name = macro.name.trim(),
            commands = MacroCodec.parseCommands(macro.commands.joinToString("\n")),
        )
        if (clean.name.isBlank() || clean.commands.isEmpty()) return

        val list = _state.value.toMutableList()
        val index = list.indexOfFirst { it.id == clean.id }
        if (index >= 0) list[index] = clean else list += clean
        persist(list)
    }

    fun remove(id: String) {
        persist(_state.value.filterNot { it.id == id })
    }

    fun restoreDefaults() {
        persist(DEFAULTS)
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun persist(list: List<Macro>) {
        prefs.edit().putString(KEY_MACROS, MacroCodec.encode(list)).apply()
        _state.value = list
    }

    private fun load(): List<Macro> {
        val raw = prefs.getString(KEY_MACROS, null) ?: return DEFAULTS
        return MacroCodec.decode(raw)
    }

    private companion object {
        const val KEY_MACROS = "list"

        val DEFAULTS = listOf(
            Macro(
                id = "smarttube",
                name = "Abrir SmartTube",
                commands = listOf(
                    "input keyevent KEYCODE_HOME",
                    "monkey -p org.smarttube.stable -c android.intent.category.LEANBACK_LAUNCHER 1",
                ),
            ),
            Macro(
                id = "navegador",
                name = "Abrir navegador",
                commands = listOf(
                    "input keyevent KEYCODE_HOME",
                    "monkey -p com.tcl.browser -c android.intent.category.LEANBACK_LAUNCHER 1",
                ),
            ),
        )
    }
}

/** Codificación JSON de las macros, separada para poder probarla sin Android. */
object MacroCodec {

    fun encode(macros: List<Macro>): String {
        val array = JSONArray()
        macros.forEach { macro ->
            array.put(
                JSONObject().apply {
                    put("id", macro.id)
                    put("name", macro.name)
                    put("commands", JSONArray(macro.commands))
                }
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<Macro> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    runCatching {
                        val obj = array.getJSONObject(i)
                        val commands = obj.optJSONArray("commands") ?: JSONArray()
                        Macro(
                            id = obj.getString("id"),
                            name = obj.getString("name").trim(),
                            commands = (0 until commands.length())
                                .map { commands.optString(it).trim() }
                                .filter { it.isNotEmpty() },
                        )
                    }.getOrNull()
                        ?.takeIf { it.id.isNotBlank() && it.name.isNotBlank() && it.commands.isNotEmpty() }
                        ?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Una línea = un comando. Se ignoran líneas vacías y comentarios con #. */
    fun parseCommands(text: String): List<String> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toList()
}
