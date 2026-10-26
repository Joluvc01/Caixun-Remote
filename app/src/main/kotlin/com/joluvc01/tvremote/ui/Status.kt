package com.joluvc01.tvremote.ui

import androidx.compose.ui.graphics.Color
import com.joluvc01.tvremote.adb.ConnState

private val Green = Color(0xFF81C995)
private val Yellow = Color(0xFFFDD663)
private val Red = Color(0xFFF28B82)
private val Gray = Color(0xFF9AA0A6)

fun statusText(state: ConnState): String = when (state) {
    ConnState.Disconnected -> "Sin conexión"
    ConnState.Connecting -> "Conectando…"
    ConnState.WaitingApproval -> "Mira la TV: marca «Permitir siempre»"
    is ConnState.Connected -> buildString {
        append("Conectado · ").append(state.host).append(':').append(state.port)
        state.model?.let { append(" · ").append(it) }
    }
    is ConnState.Failed -> "Fallo: ${state.message}"
}

fun statusColor(state: ConnState): Color = when (state) {
    ConnState.Disconnected -> Gray
    ConnState.Connecting, ConnState.WaitingApproval -> Yellow
    is ConnState.Connected -> Green
    is ConnState.Failed -> Red
}
