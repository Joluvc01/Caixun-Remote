package com.joluvc01.tvremote.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun RemoteScreen(
    onKey: (String) -> Unit,
    onHold: (String) -> Unit,
    onPowerOn: () -> Unit,
    onPowerOff: () -> Unit,
    onScreenshot: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Cruceta arriba.
        DPad(onHold = onHold, onKey = onKey)

        // Encendido.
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
        }

        // Botones de acción.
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

        FilledTonalButton(
            onClick = onScreenshot,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text("Captura", fontSize = 14.sp) }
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
