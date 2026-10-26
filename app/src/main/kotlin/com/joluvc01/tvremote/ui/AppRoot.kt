package com.joluvc01.tvremote.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.joluvc01.tvremote.MainViewModel
import com.joluvc01.tvremote.R
import com.joluvc01.tvremote.adb.ConnState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val conn by vm.connState.collectAsStateWithLifecycle()
    val items by vm.mediaItems.collectAsStateWithLifecycle()
    val players by vm.players.collectAsStateWithLifecycle()
    val volume by vm.volume.collectAsStateWithLifecycle()
    val screen by vm.screen.collectAsStateWithLifecycle()
    val macros by vm.macros.collectAsStateWithLifecycle()
    val discovered by vm.discovered.collectAsStateWithLifecycle()
    val playback by vm.playback.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val fingerprint by vm.fingerprint.collectAsStateWithLifecycle()
    val screenshot by vm.screenshot.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pointerMode by rememberSaveable { mutableIntStateOf(POINTER_MODE_TOUCH) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(vm) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("Caixun Remote", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = statusText(conn),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor(conn),
                                maxLines = 1,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                if (conn is ConnState.Connected) vm.disconnect() else vm.connect()
                            },
                        ) {
                            Icon(
                                imageVector = if (conn is ConnState.Connected) Icons.Default.Close
                                else Icons.Default.Refresh,
                                contentDescription = if (conn is ConnState.Connected) "Desconectar" else "Conectar",
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
                if (conn is ConnState.WaitingApproval) ApprovalBanner()
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("Mando") },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_touchpad),
                            contentDescription = null,
                        )
                    },
                    label = { Text("Puntero") },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    label = { Text("Multimedia") },
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Ajustes") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (tab) {
                0 -> RemoteScreen(
                    settings = settings,
                    conn = conn,
                    volume = volume,
                    macros = macros,
                    onSaveConnection = vm::saveConnection,
                    onKey = vm::sendKey,
                    onHold = vm::holdKey,
                    onVolume = vm::setVolume,
                    onRefreshVolume = vm::refreshVolume,
                    onText = vm::sendText,
                    onPowerOn = vm::powerOn,
                    onPowerOff = vm::powerOff,
                    onScreenshot = vm::screenshot,
                    onRunMacro = vm::runMacro,
                )
                1 -> PointerScreen(
                    conn = conn,
                    screen = screen,
                    mode = pointerMode,
                    onModeChange = { pointerMode = it },
                    onTap = vm::pointerTap,
                    onSwipe = vm::pointerSwipe,
                    onLongPress = vm::pointerLongPress,
                    onDpad = vm::pointerDpad,
                    onBack = { vm.sendKey("KEYCODE_BACK") },
                    onRefreshScreen = vm::refreshScreenSize,
                )
                2 -> MediaScreen(
                    mediaItems = items,
                    players = players,
                    playback = playback,
                    settings = settings,
                    onAdd = vm::addMedia,
                    onRemove = vm::removeMedia,
                    onPlay = vm::play,
                    onStop = vm::stopPlayback,
                    onSelectPlayer = vm::setPlayer,
                    onDetectPlayers = vm::detectPlayers,
                )
                else -> SettingsScreen(
                    settings = settings,
                    conn = conn,
                    fingerprint = fingerprint,
                    log = log,
                    players = players,
                    macros = macros,
                    discovered = discovered,
                    busy = busy,
                    onSaveConnection = vm::saveConnection,
                    onConnect = { vm.connect() },
                    onDisconnect = vm::disconnect,
                    onAutoConnect = vm::setAutoConnect,
                    onKeepSession = vm::setKeepSession,
                    onBatteryExemption = vm::requestBatteryExemption,
                    onDiscover = vm::discoverTvs,
                    onUseDiscovered = vm::useDiscovered,
                    onClearDiscovered = vm::clearDiscovered,
                    onSaveMac = vm::setMac,
                    onReadMac = vm::readMac,
                    onWol = vm::setWol,
                    onPowerMode = vm::setPowerMode,
                    onStreamPort = vm::setStreamPort,
                    onSelectPlayer = vm::setPlayer,
                    onDetectPlayers = vm::detectPlayers,
                    onApplySoundProfile = vm::applySoundProfile,
                    onSaveMacro = vm::saveMacro,
                    onDeleteMacro = vm::deleteMacro,
                    onRestoreMacros = vm::restoreMacros,
                    onResetKey = vm::resetKey,
                    onTest = vm::testCommand,
                    onClearLog = vm::clearLog,
                    onExportLog = vm::exportLog,
                )
            }

            if (busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }
        }
    }

    screenshot?.let { bytes ->
        ScreenshotDialog(
            bytes = bytes,
            onDismiss = vm::clearScreenshot,
            onSave = vm::saveScreenshot,
            onShare = vm::shareScreenshot,
        )
    }
}

/**
 * Aviso mientras la TV espera autorización. El detalle importante es marcar
 * «Permitir siempre»: si no, la clave solo vale para esa sesión y la TV vuelve
 * a pedir permiso en cada reconexión.
 */
@Composable
private fun ApprovalBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Warning, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Autoriza el mando en la TV", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Marca «Permitir siempre» y luego pulsa Permitir. " +
                        "Así la TV no volverá a pedírtelo al reconectar.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
