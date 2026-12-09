# Caixun Remote

Mando para Android TV que controla la **Caixun Apollo Pro4K** por Wi-Fi usando
el protocolo **ADB** (`5555`), implementado a mano en Kotlin. No necesita root,
no instala nada en la TV y tampoco usa librerías ADB externas.

Además del mando, envía vídeo y audio del móvil a la TV por streaming y abre
enlaces de YouTube directamente en SmartTube.

| Dato | Valor |
|---|---|
| Paquete | `com.joluvc01.tvremote` |
| Versión | **1.0-beta** (versionCode 13) · minSdk 26 · targetSdk 34 |
| APK | `dist/caixun-remote-1.0-beta.apk` |
| Interfaz | **Mando · Puntero · Escribir · Multimedia · Ajustes** |

> Las versiones 2.x fueron la fase alfa. La 1.0 beta estrena interfaz simplificada:
> mando con cruceta, pestaña **Puntero** recuperada, **Escribir** para texto y
> sin macros.

---

## Requisitos

| Elemento | Detalle |
|---|---|
| TV | Caixun Apollo Pro4K (Google TV 14, sin root) |
| Depuración | *Ajustes → Sistema → Acerca de → pulsar «Compilación»* → activar **Depuración ADB** |
| Red | Móvil y TV en la misma Wi-Fi (mejor con IP fija para la TV) |
| Móvil | Android 8.0 (API 26) o superior |

---

## Instalar

### Desde el APK

1. Copia `dist/caixun-remote-1.0-beta.apk` al móvil.
2. Ábrelo y permite instalar apps de origen desconocido.
3. Se instala encima de cualquier versión anterior sin desinstalar (mismo paquete
   y misma firma).

Para pasarlo por la red local:

```bash
cd ~/Projects/tv_remote_adb/dist
python3 -m http.server 8000 --bind 0.0.0.0
# en el móvil: http://<IP-del-portátil>:8000/caixun-remote-1.0-beta.apk
```

### Compilar

```bash
export JAVA_HOME="$HOME/.local/opt/jdk17"
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # 79 tests JVM
```

Los APK se firman con la keystore de debug del equipo. Mientras sea la misma,
`adb install -r` actualiza sin desinstalar.

---

## Primer uso

1. Abre **Ajustes → Conexión**, escribe `IP:5555` y pulsa **Conectar**.
   Si no sabes la IP, pulsa **Buscar TV en la red**.
2. En la TV aparecerá **«¿Permitir depuración por USB?»**.
3. Marca **«Permitir siempre desde esta computadora»** y pulsa **Permitir**.

La app se conecta sola al abrirse (se puede desactivar). La clave RSA se guarda
en el almacenamiento privado y la conexión se comprueba cada 15 s.

> Si la TV pide permiso en cada conexión, revoca las autorizaciones en la TV y
> vuelve a autorizar marcando «Permitir siempre». Compara la huella MD5 que
> muestra Ajustes con la del diálogo.

---

## Pestañas

### Mando

De arriba abajo: **cruceta**, **energía** y **acciones**.

| Zona | Botón | Comando ADB |
|---|---|---|
| Cruceta | Arriba / Abajo / Izquierda / Derecha | `KEYCODE_DPAD_*` |
| Cruceta | OK | `KEYCODE_DPAD_CENTER` |
| Energía | Encender / Apagar | `KEYCODE_WAKEUP` / `KEYCODE_SLEEP` |
| Acciones | Atrás / Inicio / Apps | `KEYCODE_BACK` / `HOME` / `APP_SWITCH` |
| Acciones | Entradas / TV | `KEYCODE_TV_INPUT` / `KEYCODE_TV` |
| Acciones | Vol + / Vol − / Silencio | `KEYCODE_VOLUME_*` |
| Captura | Captura | `screencap -p` |

Mantener pulsada la cruceta repite la tecla. La repetición no reconecta: si la
TV se cae, deja de enviar en vez de encadenar handshakes.

### Puntero

Convierte el móvil en un touchpad. El tamaño de la pantalla se lee al conectar
con `wm size` y se puede refrescar con el botón ⟳.

| Modo | Tocar | Deslizar | Mantener |
|---|---|---|---|
| **Toque** | `input tap` | `input swipe` | pulsación larga |
| **Flechas** | OK | `KEYCODE_DPAD_*` repetido | Atrás |

- **Toque** sirve en apps táctiles: el dedo apunta al punto exacto de la TV.
- **Flechas** funciona en launcher, SmartTube, Netflix y cualquier app de TV.
- No hay cursor visible: ADB no puede mover el puntero del sistema. Cada gesto
  es un comando ADB, así que un cursor continuo no sería fluido.

### Escribir

Envía texto al campo que tenga el foco en la TV. El teclado permanece abierto
para enviar varias veces seguidas; **Limpiar** vacía el campo sin enviar.

`input text` no admite espacios literales (se envían como `%s`) y escapa los
caracteres especiales del shell.

### Multimedia

La TV no recibe una copia: el móvil sirve el archivo por HTTP y la TV lo abre.

1. **Añadir archivos** → selector del sistema (guarda la URI con permiso
   persistente).
2. Elige reproductor (**Automático** o uno detectado en la TV).
3. Pulsa el archivo: se publica una URL con token y la TV la abre por intent.
4. El reproductor pide el archivo al móvil con `Range` (se puede adelantar).

Un servicio en primer plano mantiene la emisión al apagar la pantalla del móvil.
**Detener emisión** corta el servidor.

Reproductores reconocidos: VLC, Just Player, MX Player, Kodi, Nova, Stremio,
Google TV y el reproductor TCL. VLC es la opción recomendada para audio.

**Música:** la TV no acepta audio Bluetooth del móvil (A2DP sink desactivado en
el firmware). Usa la app por Wi-Fi con VLC, el Chromecast integrado o un receptor
Bluetooth externo.

### Ajustes

- **Conexión**: IP, puerto, auto-conexión y búsqueda en la red local.
- **Sesión**: mantener la conexión al bloquear el móvil y exclusión del ahorro
  de energía.
- **Encendido**: MAC de la TV, Wake-on-LAN y modo de apagado (Suspender/Power).
- **Multimedia**: puerto del stream y reproductor.
- **Sonido**: perfiles Estable, Cine y Original.
- **Diagnóstico**: últimos comandos, probar comando y exportar registro.
- **Clave ADB**: huella MD5, leer MAC y borrar clave.

---

## Compartir un vídeo de YouTube

1. En YouTube pulsa **Compartir → Caixun Remote**.
2. La app normaliza el enlace (`youtu.be`, `shorts`, `live`, `music.`…).
3. Lo abre en SmartTube de la TV.

Requiere SmartTube instalado (`org.smarttube.stable` o variantes). Solo se envía
el enlace: el vídeo se reproduce desde Internet, sin pasar por el móvil.

---

## Encendido y apagado

| Estado de la TV | Qué hace la app |
|---|---|
| Encendida o en standby con ADB | `KEYCODE_WAKEUP` |
| Apagada del todo | Wake-on-LAN + reintentos ~30 s |

- **Apagar**: por defecto `KEYCODE_SLEEP` (no alterna el estado). Si la TV no
  responde, cambia a **Power** en Ajustes.
- **WoL**: envía el magic packet al broadcast y a la IP de la TV (puertos 9 y 7).
  La TV debe tener activada la red en modo de espera.
- La MAC se lee con `ip link` y se guarda sola al conectar.

---

## Sonido

En **Ajustes → Sonido**, aplicados con `settings put global`:

| Perfil | Efectos | Nivelación | Surround | DRC | Limitador | Ecualizador |
|---|---|---|---|---|---|---|
| **Estable** | off | off | off | off | on | plano |
| **Cine** | on | off | on | on | on | plano |
| **Original** | on | on | on | on | off | 500 Hz a -30 |

**Estable** elimina la distorsión del altavoz interno a volumen alto; no corrige
la limitación física del altavoz.

---

## Capturas

Tras `screencap -p`:

- **Guardar** con el selector del sistema (`image/png`).
- **Compartir** con cualquier app (se escribe en `cache/capturas/` y se expone
  con `FileProvider`).

El registro de diagnóstico oculta el texto enviado y los tokens de las URLs antes
de mostrarse o exportarse.

---

## Solución de problemas

| Síntoma | Solución |
|---|---|
| `Connect timed out` | `adb kill-server` en el portátil; cerrar otros clientes ADB |
| No aparece el diálogo en la TV | Comprobar IP y red; revocar autorizaciones en la TV y reintentar |
| «La TV rechazó la clave» | Volver a conectar y pulsar **Permitir** |
| Los comandos no hacen nada | El diálogo sigue abierto o la TV perdió la red: reconectar |
| La TV cambió de IP | Escribir la nueva IP o reservarla en el router |
| El touchpad no reacciona | Probar el modo **Flechas**; el launcher y SmartTube ignoran toques sintéticos |
| «No sé el tamaño de la pantalla» | Pulsar ⟳ o **Leer pantalla** en **Puntero** |
| El toque cae desviado | Refrescar el tamaño de pantalla |
| Se pierde la conexión al bloquear | Activar «Mantener la conexión» y la exclusión de batería |
| La TV pide autorización siempre | Actualizar, autorizar con «Permitir siempre» y comparar huellas |
| «No pude encender la TV» | Leer la MAC, activar WoL o probar el modo **Power** |
| El vídeo se corta al apagar el móvil | Mantener la notificación de emisión activa |
| El puerto 8080 está ocupado | Cambiar el puerto en Ajustes o poner `0` (automático) |
| **Buscar TV** no encuentra nada | Misma Wi-Fi, TV encendida y sin aislamiento de clientes en el router |

---

## Seguridad

- La clave privada RSA vive solo en el móvil; nunca se envía.
- Copias de seguridad desactivadas: la clave no se restaura en otro móvil.
- ADB va sin cifrar en la LAN. Es aceptable en casa; no expongas el puerto 5555
  a Internet.
- El servidor de multimedia usa un token aleatorio de 128 bits, pero no está
  autenticado ni cifrado: está pensado para la red local.
- Firmado con la keystore de debug: no es para publicar en tiendas.

---

## Estructura

```
app/src/main/kotlin/com/joluvc01/tvremote/
├── adb/        AdbClient, TvConnection, TvDiscovery, TvPower,
│               TvScreen, SoundProfile, RemoteSessionService, WakeOnLan
├── media/      MediaStreamServer, HttpRange, MediaRepository,
│               PlaybackManager, MediaStreamService
├── ui/         AppRoot, RemoteScreen, PointerScreen, TextScreen,
│               MediaScreen, SettingsScreen
├── util/       IP local, MIME, shell, YouTube, ShareText, LogRedactor
├── MainActivity.kt / MainViewModel.kt / SettingsStore.kt / TvRemoteApp.kt
└── test/       79 tests JVM (protocolo, Range, MAC, puntero, ajustes…)
```

El detalle del protocolo (handshake, `AUTH`, CRC, `Range`) está en
[`docs/PROTOCOLO-ADB.md`](docs/PROTOCOLO-ADB.md).

---

## Cambios habituales

| Quiero cambiar… | Dónde |
|---|---|
| Velocidad de repetición de la cruceta | `450` y `280` ms en `ui/RemoteScreen.kt` |
| Mapeo del touchpad | `ui/PointerMath.kt` |
| Modo inicial del puntero | `pointerMode` en `ui/AppRoot.kt` |
| Perfiles de sonido | `adb/SoundProfile.kt` |
| IP o puerto por defecto | `SettingsStore.kt` |
| Tiempo para aceptar el diálogo | `120_000` en `MainViewModel.connect()` |
| Puerto del stream | Ajustes → Multimedia, o `streamPort` en `SettingsStore.kt` |
| Reproductores conocidos | `TvConnection.detectPlayers()` |
| Frecuencia del health check | `15_000` en `MainViewModel` y `HEALTH_MS` del servicio |
