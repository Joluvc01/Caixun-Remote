package com.joluvc01.tvremote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.joluvc01.tvremote.adb.ConnState
import com.joluvc01.tvremote.adb.ScreenSize

/** Modo del touchpad: toque absoluto o gestos de foco. */
const val POINTER_MODE_TOUCH = 0
const val POINTER_MODE_DPAD = 1

/**
 * Pestaña **Puntero**: un pad que se mapea a la pantalla de la TV.
 *
 * - **Toque**: toca el pad donde quieras pulsar en la TV; desliza para
 *   arrastrar y mantén para una pulsación larga.
 * - **Flechas**: los arrastres se convierten en teclas de foco (D-pad); tocar
 *   es OK y mantener es Atrás. Funciona en cualquier app de TV.
 *
 * No dibuja un cursor porque ADB no puede mover el puntero del sistema: los
 * eventos inyectados no pasan por el `CursorInputMapper` de Android.
 */
@Composable
fun PointerScreen(
    conn: ConnState,
    screen: ScreenSize?,
    mode: Int,
    onModeChange: (Int) -> Unit,
    onTap: (Int, Int) -> Unit,
    onSwipe: (Int, Int, Int, Int) -> Unit,
    onLongPress: (Int, Int) -> Unit,
    onDpad: (String, Int) -> Unit,
    onBack: () -> Unit,
    onRefreshScreen: () -> Unit,
) {
    val connected = conn is ConnState.Connected
    val active = connected && screen != null
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    var touch by remember { mutableStateOf<Offset?>(null) }
    var lastAction by remember { mutableStateOf<String?>(null) }
    val stepPx = with(LocalDensity.current) { 44.dp.toPx() }

    fun targetAt(position: Offset): Pair<Int, Int>? {
        val s = screen ?: return null
        return mapPointerToScreen(
            padWidth = padSize.width,
            padHeight = padSize.height,
            screenWidth = s.width,
            screenHeight = s.height,
            x = position.x,
            y = position.y,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Touchpad", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = when {
                        !connected -> "Conecta la TV para usar el puntero"
                        screen == null -> "Falta leer el tamaño de la pantalla"
                        mode == POINTER_MODE_TOUCH -> "Toca la TV justo donde quieras pulsar"
                        else -> "Desliza para mover el foco, como un mando"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRefreshScreen, enabled = connected) {
                Icon(Icons.Filled.Refresh, contentDescription = "Leer tamaño de pantalla")
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = mode == POINTER_MODE_TOUCH,
                onClick = { onModeChange(POINTER_MODE_TOUCH) },
                label = { Text("Toque") },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = mode == POINTER_MODE_DPAD,
                onClick = { onModeChange(POINTER_MODE_DPAD) },
                label = { Text("Flechas") },
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = screen?.let { "${it.width}×${it.height}" } ?: "—",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(24.dp),
                )
                .onSizeChanged { padSize = it }
                .pointerInput(active, mode, screen, padSize) {
                    if (!active) return@pointerInput
                    detectTapGestures(
                        onPress = { position ->
                            touch = position
                            tryAwaitRelease()
                            touch = null
                        },
                        onTap = { position ->
                            val point = targetAt(position)
                            if (point != null) {
                                if (mode == POINTER_MODE_TOUCH) {
                                    onTap(point.first, point.second)
                                    lastAction = "Toque · ${point.first}, ${point.second}"
                                } else {
                                    onDpad("KEYCODE_DPAD_CENTER", 1)
                                    lastAction = "OK"
                                }
                            }
                        },
                        onLongPress = { position ->
                            val point = targetAt(position)
                            if (point != null) {
                                if (mode == POINTER_MODE_TOUCH) {
                                    onLongPress(point.first, point.second)
                                    lastAction = "Pulsación larga · ${point.first}, ${point.second}"
                                } else {
                                    onBack()
                                    lastAction = "Atrás"
                                }
                            }
                        },
                    )
                }
                .pointerInput(active, mode, screen, padSize) {
                    if (!active) return@pointerInput
                    var start = Offset.Zero
                    var end = Offset.Zero
                    detectDragGestures(
                        onDragStart = { position ->
                            start = position
                            end = position
                            touch = position
                        },
                        onDrag = { change, _ ->
                            end = change.position
                            touch = change.position
                            change.consume()
                        },
                        onDragEnd = {
                            touch = null
                            if (mode == POINTER_MODE_TOUCH) {
                                val from = targetAt(start)
                                val to = targetAt(end)
                                if (from != null && to != null) {
                                    onSwipe(from.first, from.second, to.first, to.second)
                                    lastAction = "Arrastre · ${to.first}, ${to.second}"
                                }
                            } else {
                                val gesture = dpadGesture(
                                    dx = end.x - start.x,
                                    dy = end.y - start.y,
                                    stepPx = stepPx,
                                )
                                if (gesture != null) {
                                    onDpad(gesture.code, gesture.steps)
                                    lastAction =
                                        "Foco · ${directionLabel(gesture.code)} ×${gesture.steps}"
                                }
                            }
                        },
                        onDragCancel = { touch = null },
                    )
                },
        ) {
            Canvas(Modifier.matchParentSize()) {
                val guide = Color.Gray.copy(alpha = 0.16f)
                for (i in 1..5) {
                    val x = size.width * i / 6f
                    val y = size.height * i / 6f
                    drawLine(guide, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    drawLine(guide, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                val c = center
                drawLine(guide, Offset(c.x - 16.dp.toPx(), c.y), Offset(c.x + 16.dp.toPx(), c.y), 2.dp.toPx())
                drawLine(guide, Offset(c.x, c.y - 16.dp.toPx()), Offset(c.x, c.y + 16.dp.toPx()), 2.dp.toPx())
            }

            touch?.let { position ->
                Canvas(Modifier.matchParentSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = 26.dp.toPx(),
                        center = position,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f),
                        radius = 10.dp.toPx(),
                        center = position,
                    )
                }
            }

            if (!active) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.84f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (!connected) "Conecta la TV para usar el touchpad"
                            else "No sé el tamaño de la pantalla",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (connected && screen == null) {
                            Button(onClick = onRefreshScreen) { Text("Leer pantalla") }
                        }
                    }
                }
            }

            lastAction?.let { action ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                ) {
                    Text(
                        text = action,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        Text(
            text = if (mode == POINTER_MODE_TOUCH) {
                "Toca: pulsar · Desliza: arrastrar o hacer scroll · Mantén: pulsación larga"
            } else {
                "Desliza: mover el foco · Toca: OK · Mantén: atrás"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun directionLabel(code: String): String = when (code) {
    "KEYCODE_DPAD_UP" -> "arriba"
    "KEYCODE_DPAD_DOWN" -> "abajo"
    "KEYCODE_DPAD_LEFT" -> "izquierda"
    else -> "derecha"
}
