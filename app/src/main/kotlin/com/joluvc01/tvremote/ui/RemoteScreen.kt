package com.joluvc01.tvremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joluvc01.tvremote.AppSettings
import com.joluvc01.tvremote.Macro
import com.joluvc01.tvremote.adb.ConnState
import com.joluvc01.tvremote.adb.VolumeState
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun RemoteScreen(
    settings: AppSettings,
    conn: ConnState,
    volume: VolumeState?,
    macros: List<Macro>,
    onSaveConnection: (String, Int) -> Unit,
    onKey: (String) -> Unit,
    onHold: (String) -> Unit,
    onVolume: (Int) -> Unit,
    onRefreshVolume: () -> Unit,
    onText: (String) -> Unit,
    onPowerOn: () -> Unit,
    onPowerOff: () -> Unit,
    onScreenshot: () -> Unit,
    onRunMacro: (Macro) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ConnectionCard(settings, conn, onSaveConnection)

        DPad(onHold = onHold, onKey = onKey)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyButton("Atrás", Modifier.weight(1f)) { onKey("KEYCODE_BACK") }
            KeyButton("Inicio", Modifier.weight(1f)) { onKey("KEYCODE_HOME") }
            KeyButton("Apps", Modifier.weight(1f)) { onKey("KEYCODE_APP_SWITCH") }
            KeyButton("Entradas", Modifier.weight(1f)) { onKey("KEYCODE_TV_INPUT") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyButton("Vol −", Modifier.weight(1f)) { onKey("KEYCODE_VOLUME_DOWN") }
            KeyButton("Vol +", Modifier.weight(1f)) { onKey("KEYCODE_VOLUME_UP") }
            KeyButton("Silencio", Modifier.weight(1f)) { onKey("KEYCODE_VOLUME_MUTE") }
            KeyButton("TV", Modifier.weight(1f)) { onKey("KEYCODE_TV") }
        }

        VolumeCard(
            volume = volume,
            connected = conn is ConnState.Connected,
            onVolume = onVolume,
            onRefresh = onRefreshVolume,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyButton("⏮", Modifier.weight(1f)) { onKey("KEYCODE_MEDIA_PREVIOUS") }
            KeyButton("⏪", Modifier.weight(1f)) { onKey("KEYCODE_MEDIA_REWIND") }
            KeyButton("⏯", Modifier.weight(1f)) { onKey("KEYCODE_MEDIA_PLAY_PAUSE") }
            KeyButton("⏩", Modifier.weight(1f)) { onKey("KEYCODE_MEDIA_FAST_FORWARD") }
            KeyButton("⏭", Modifier.weight(1f)) { onKey("KEYCODE_MEDIA_NEXT") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPowerOn,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1E4D33),
                    contentColor = Color(0xFF9DF2C0),
                ),
            ) { Text("Encender", fontSize = 14.sp) }

            Button(
                onClick = onPowerOff,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF4A2326),
                    contentColor = Color(0xFFFFB4AB),
                ),
            ) { Text("Apagar", fontSize = 14.sp) }

            FilledTonalButton(
                onClick = onScreenshot,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text("Captura", fontSize = 14.sp) }
        }

        Text(
            "Mantén pulsada la cruceta para repetir. El deslizador cambia el volumen " +
                "de la TV. «Encender» usa Wake-on-LAN si la TV está apagada.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (macros.isNotEmpty()) {
            Text(
                "MACROS",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            macros.chunked(2).forEach { chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunk.forEach { macro ->
                        KeyButton(macro.name, Modifier.weight(1f)) { onRunMacro(macro) }
                    }
                    repeat(2 - chunk.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Text(
            "ESCRIBIR EN LA TV",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        var text by rememberSaveable { mutableStateOf("") }
        fun sendText() {
            if (text.isNotBlank()) {
                onText(text)
                text = ""
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("texto para la TV…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendText() }),
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = { sendText() },
                modifier = Modifier.height(56.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar texto")
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ConnectionCard(
    settings: AppSettings,
    conn: ConnState,
    onSaveConnection: (String, Int) -> Unit,
) {
    var input by rememberSaveable(settings.host, settings.port) {
        mutableStateOf("${settings.host}:${settings.port}")
    }

    fun connect() {
        val value = input.trim()
        if (value.isEmpty()) return
        val colon = value.lastIndexOf(':')
        val host = if (colon > 0) value.substring(0, colon) else value
        val port = if (colon > 0) value.substring(colon + 1).toIntOrNull() ?: settings.port else settings.port
        onSaveConnection(host, port)
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(statusColor(conn)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText(conn),
                    color = statusColor(conn),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("IP:puerto") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { connect() }),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { connect() }) {
                    Text(if (conn is ConnState.Connected) "Reconectar" else "Conectar")
                }
            }
        }
    }
}

@Composable
private fun VolumeCard(
    volume: VolumeState?,
    connected: Boolean,
    onVolume: (Int) -> Unit,
    onRefresh: () -> Unit,
) {
    val max = volume?.max ?: 100
    var slider by remember(volume?.max) {
        mutableFloatStateOf(volume?.level?.toFloat() ?: 0f)
    }
    var dragging by remember { mutableStateOf(false) }
    // Nivel pedido a la TV que todavía no ha confirmado. Mientras exista, el
    // deslizador conserva el valor optimista en vez de volver al nivel viejo.
    var pending by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(volume, dragging, pending) {
        if (dragging) return@LaunchedEffect
        val target = pending
        if (target != null) {
            // La TV ya está en el nivel pedido: se deja de esperar.
            if (volume != null && volume.level == target) pending = null
            return@LaunchedEffect
        }
        if (volume != null) slider = volume.level.toFloat()
    }

    // Respaldo: si la TV no confirma (o recorta el valor), se vuelve al nivel real.
    LaunchedEffect(pending) {
        val target = pending ?: return@LaunchedEffect
        delay(VOLUME_CONFIRM_TIMEOUT_MS)
        if (pending == target) {
            pending = null
            volume?.let { slider = it.level.toFloat() }
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "VOLUMEN",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (connected && volume != null) "${slider.roundToInt()}" else "—",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Slider(
                value = slider,
                onValueChange = {
                    dragging = true
                    slider = it
                },
                onValueChangeFinished = {
                    dragging = false
                    val target = slider.roundToInt()
                    pending = target
                    onVolume(target)
                },
                valueRange = 0f..max.toFloat(),
                enabled = connected && volume != null,
            )

            if (connected && volume == null) {
                TextButton(onClick = onRefresh) { Text("Leer volumen de la TV", fontSize = 12.sp) }
            } else if (!connected) {
                Text(
                    "Conecta la TV para leer y cambiar el volumen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DPad(onHold: (String) -> Unit, onKey: (String) -> Unit) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val keySize = (maxWidth / 3.9f).coerceIn(64.dp, 92.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(keySize))
                HoldKey("▲", keySize) { onHold("KEYCODE_DPAD_UP") }
                Spacer(Modifier.size(keySize))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoldKey("◀", keySize) { onHold("KEYCODE_DPAD_LEFT") }
                OkKey(keySize) { onKey("KEYCODE_DPAD_CENTER") }
                HoldKey("▶", keySize) { onHold("KEYCODE_DPAD_RIGHT") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(keySize))
                HoldKey("▼", keySize) { onHold("KEYCODE_DPAD_DOWN") }
                Spacer(Modifier.size(keySize))
            }
        }
    }
}

@Composable
private fun OkKey(size: Dp, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("OK", fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
}

@Composable
private fun HoldKey(label: String, size: Dp, onFire: () -> Unit) {
    val latest = rememberUpdatedState(onFire)
    var pressed by remember { mutableStateOf(false) }
    val background = if (pressed) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceVariant

    Surface(
        modifier = Modifier
            .size(size)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        latest.value()
                        coroutineScope {
                            val repeatJob = launch {
                                delay(450)
                                while (isActive) {
                                    latest.value()
                                    delay(280)
                                }
                            }
                            tryAwaitRelease()
                            repeatJob.cancel()
                        }
                        pressed = false
                    },
                )
            },
        shape = RoundedCornerShape(22.dp),
        color = background,
        tonalElevation = 2.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 26.sp)
        }
    }
}

@Composable
private fun KeyButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Tiempo que el deslizador espera la confirmación de la TV antes de volver al
 * nivel real. Un salto grande tarda ~2 s por cada 10 pasos (`input keyevent`).
 */
private const val VOLUME_CONFIRM_TIMEOUT_MS = 8_000L
