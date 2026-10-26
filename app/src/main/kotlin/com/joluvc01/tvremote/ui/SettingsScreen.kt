package com.joluvc01.tvremote.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joluvc01.tvremote.AppSettings
import com.joluvc01.tvremote.BuildConfig
import com.joluvc01.tvremote.Macro
import com.joluvc01.tvremote.adb.ConnState
import com.joluvc01.tvremote.adb.SoundProfile
import com.joluvc01.tvremote.adb.TvPlayer
import com.joluvc01.tvremote.util.Net
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    conn: ConnState,
    fingerprint: String,
    log: List<String>,
    players: List<TvPlayer>,
    macros: List<Macro>,
    discovered: List<String>,
    busy: Boolean,
    onSaveConnection: (String, Int) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onAutoConnect: (Boolean) -> Unit,
    onKeepSession: (Boolean) -> Unit,
    onBatteryExemption: () -> Unit,
    onDiscover: () -> Unit,
    onUseDiscovered: (String) -> Unit,
    onClearDiscovered: () -> Unit,
    onSaveMac: (String) -> Unit,
    onReadMac: () -> Unit,
    onWol: (Boolean) -> Unit,
    onPowerMode: (String) -> Unit,
    onStreamPort: (Int) -> Unit,
    onSelectPlayer: (String) -> Unit,
    onDetectPlayers: () -> Unit,
    onApplySoundProfile: (String) -> Unit,
    onSaveMacro: (String?, String, String) -> Unit,
    onDeleteMacro: (String) -> Unit,
    onRestoreMacros: () -> Unit,
    onResetKey: () -> Unit,
    onTest: () -> Unit,
    onClearLog: () -> Unit,
    onExportLog: (Uri) -> Unit,
) {
    var host by remember(settings.host) { mutableStateOf(settings.host) }
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var mac by remember(settings.mac) { mutableStateOf(settings.mac) }
    var streamPortText by remember(settings.streamPort) { mutableStateOf(settings.streamPort.toString()) }
    var showReset by remember { mutableStateOf(false) }

    var editingMacroId by remember { mutableStateOf<String?>(null) }
    var macroName by remember { mutableStateOf("") }
    var macroCommands by remember { mutableStateOf("") }
    var showMacroEditor by remember { mutableStateOf(false) }

    fun openMacroEditor(macro: Macro?) {
        editingMacroId = macro?.id
        macroName = macro?.name.orEmpty()
        macroCommands = macro?.commands?.joinToString("\n").orEmpty()
        showMacroEditor = true
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let(onExportLog) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section("Conexión") {
            Text(
                text = statusText(conn),
                color = statusColor(conn),
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("IP de la TV") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                    modifier = Modifier.width(104.dp),
                    label = { Text("Puerto") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = settings.autoConnect, onCheckedChange = onAutoConnect)
                Spacer(Modifier.width(8.dp))
                Text("Conectar al abrir la app", style = MaterialTheme.typography.bodySmall)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = settings.keepSession, onCheckedChange = onKeepSession)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Mantener la conexión al bloquear el móvil",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (settings.keepSession) {
                Text(
                    "Android puede cortar la red en reposo. La app reconecta sola, pero " +
                        "para que no se caiga conviene permitirle funcionar en segundo plano.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onBatteryExemption) {
                    Text("Permitir conexión en segundo plano")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSaveConnection(host, portText.toIntOrNull() ?: settings.port) },
                    modifier = Modifier.weight(1f),
                ) { Text("Guardar y conectar") }
                if (conn is ConnState.Connected) {
                    TextButton(onClick = onDisconnect) { Text("Desconectar") }
                } else {
                    TextButton(onClick = onConnect) { Text("Conectar") }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDiscover, enabled = !busy) { Text("Buscar TV en la red") }
                if (discovered.isNotEmpty()) {
                    TextButton(onClick = onClearDiscovered) { Text("Ocultar") }
                }
            }

            if (discovered.isNotEmpty()) {
                Text(
                    "Toca una TV para usar su IP:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    discovered.forEach { found ->
                        FilterChip(
                            selected = found == settings.host,
                            onClick = { onUseDiscovered(found) },
                            label = { Text("$found:${settings.port}") },
                        )
                    }
                }
            }

            if (fingerprint.isNotBlank()) {
                Text(
                    "Huella de la clave (igual que en la TV): $fingerprint",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                "Si la TV vuelve a pedir permiso, marca «Permitir siempre» en su " +
                    "diálogo y comprueba que la huella coincide con esta.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            TextButton(
                onClick = { showReset = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Borrar clave ADB y pedir autorización de nuevo") }
        }

        Section("Encendido y apagado") {
            Text(
                "Para encenderla estando apagada hace falta Wake-on-LAN y que la TV " +
                    "lo permita en modo de espera. La primera vez, conéctate y lee su MAC.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = mac,
                onValueChange = { mac = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("MAC de la TV") },
                placeholder = { Text("aa:bb:cc:dd:ee:ff") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onReadMac, enabled = !busy) { Text("Leer MAC de la TV") }
                TextButton(onClick = { onSaveMac(mac) }) { Text("Guardar MAC") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = settings.wolEnabled, onCheckedChange = onWol)
                Spacer(Modifier.width(8.dp))
                Text("Usar Wake-on-LAN al encender", style = MaterialTheme.typography.bodySmall)
            }

            Text("Modo de apagado", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.powerMode == "sleep",
                    onClick = { onPowerMode("sleep") },
                    label = { Text("Suspender") },
                )
                FilterChip(
                    selected = settings.powerMode == "toggle",
                    onClick = { onPowerMode("toggle") },
                    label = { Text("Power (alternar)") },
                )
            }

            if (settings.powerMode == "sleep") {
                Text(
                    "KEYCODE_SLEEP suspende la pantalla sin alternar el estado. " +
                        "Si tu TV no responde, prueba «Power».",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Section("Sonido") {
            Text(
                "Perfiles guardados en la TV con `settings put`. Se aplican al instante " +
                    "y se conservan mientras no los cambies.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoundProfile.ALL.forEach { profile ->
                    FilterChip(
                        selected = settings.soundProfile == profile,
                        onClick = { onApplySoundProfile(profile) },
                        label = { Text(SoundProfile.label(profile)) },
                    )
                }
            }

            Text(
                SoundProfile.description(settings.soundProfile),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Estable quita efectos y nivelación y deja el limitador encendido; " +
                    "Cine conserva el procesado; Original restaura los valores de fábrica.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Section("Macros") {
            Text(
                "Cada línea es un comando ADB que se ejecuta en orden. " +
                    "Puedes combinarlos con los perfiles de sonido.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (macros.isEmpty()) {
                Text(
                    "No hay macros. Crea una o restaura los ejemplos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            macros.forEach { macro ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(macro.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${macro.commands.size} comando(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { openMacroEditor(macro) }) { Text("Editar") }
                    TextButton(
                        onClick = { onDeleteMacro(macro.id) },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("Borrar") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { openMacroEditor(null) }) { Text("Añadir macro") }
                TextButton(onClick = onRestoreMacros) { Text("Restaurar ejemplos") }
            }
        }

        Section("Multimedia") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = streamPortText,
                    onValueChange = { streamPortText = it.filter { ch -> ch.isDigit() }.take(5) },
                    modifier = Modifier.width(120.dp),
                    label = { Text("Puerto") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Button(onClick = { onStreamPort(streamPortText.toIntOrNull() ?: 8080) }) {
                    Text("Guardar")
                }
            }

            Text(
                "IP del móvil: ${Net.localIpv4() ?: "sin red local"} · 0 = puerto automático",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Reproductor en la TV", style = MaterialTheme.typography.bodySmall)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = settings.playerPackage.isBlank(),
                    onClick = { onSelectPlayer("") },
                    label = { Text("Automático") },
                )
                players.forEach { player ->
                    FilterChip(
                        selected = settings.playerPackage == player.packageName,
                        onClick = { onSelectPlayer(player.packageName) },
                        label = { Text(player.label) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDetectPlayers, enabled = !busy) { Text("Detectar reproductores") }
            }

            Text(
                "El archivo se sirve por HTTP desde este móvil y la TV lo abre con un intent. " +
                    "Si no hay reproductor compatible, instala VLC en la TV.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Section("Diagnóstico") {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0A0D12)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = log.takeLast(12).joinToString("\n").ifBlank { "(sin actividad)" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFFB8C0CC),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onTest, enabled = !busy) { Text("Probar comando") }
                TextButton(onClick = onClearLog) { Text("Limpiar registro") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { exportLauncher.launch(logFileName()) }) {
                    Text("Exportar registro")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text(
                "Caixun Remote ${BuildConfig.VERSION_NAME} · control por ADB directo (sin root)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("Borrar clave ADB") },
            text = {
                Text(
                    "La TV olvidará este móvil y volverá a pedir permiso al conectar. " +
                        "¿Quieres continuar?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReset = false
                        onResetKey()
                    },
                ) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("Cancelar") }
            },
        )
    }

    if (showMacroEditor) {
        AlertDialog(
            onDismissRequest = { showMacroEditor = false },
            title = { Text(if (editingMacroId == null) "Nueva macro" else "Editar macro") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = macroName,
                        onValueChange = { macroName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Nombre") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = macroCommands,
                        onValueChange = { macroCommands = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Comandos ADB, uno por línea") },
                        minLines = 4,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                    Text(
                        "Ejemplo: input keyevent KEYCODE_HOME",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveMacro(editingMacroId, macroName, macroCommands)
                        showMacroEditor = false
                    },
                ) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showMacroEditor = false }) { Text("Cancelar") }
            },
        )
    }
}

private fun logFileName(): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    return "caixun-registro-$stamp.txt"
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}
