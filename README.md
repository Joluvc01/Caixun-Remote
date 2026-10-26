# tv_remote_adb — mando y multimedia para la Caixun Apollo Pro4K

App Android que controla la TV **Caixun Apollo Pro4K** por Wi-Fi usando el
protocolo **ADB** directamente sobre TCP (`5555`), y que además le envía vídeos
y audios **por streaming** desde el propio móvil. Si compartes un vídeo de
YouTube desde el móvil, la app lo abre en **SmartTube** en la TV. No necesita
root, no instala nada en la TV y no depende de librerías ADB externas: el
protocolo está implementado a mano en Kotlin.

- Paquete: `com.joluvc01.tvremote`
- Nombre en el móvil: **Caixun Remote**
- Versión: 2.6 (versionCode 8), minSdk 26, targetSdk 34
- APK listo para instalar: `dist/caixun-remote-2.6.apk`
- Interfaz: **Mando · Puntero · Multimedia · Ajustes** (Kotlin + Jetpack Compose Material 3)

> **Novedades 2.6:** corregido el **formato de la clave pública ADB**. La app
> enviaba el DER X.509 binario; la TV lo aceptaba para la sesión actual pero
> guardaba bytes inválidos en su `adb_keys` (de ahí el `Invalid base64 key` del
> log). Por eso volvía a pedir la clave RSA en cada conexión aunque se marcara
> «Permitir siempre». Ahora envía la estructura `RSAPublicKey` en base64, que es
> la que adbd guarda y vuelve a leer. La huella de Ajustes usa el mismo MD5 que
> muestra el diálogo de la TV.
>
> **Novedades 2.5:** la conexión ADB ya no se pierde al bloquear el móvil. Un
> servicio en primer plano mantiene la sesión, la app **reconecta sola** si la
> TV se reinicia o cambia de red y ofrece permitir la conexión en segundo plano
> (exclusión del ahorro de energía). Incluye el touchpad y el volumen de la 2.4.
>
> Actualiza sobre la 2.5 sin desinstalar: se mantienen el mismo paquete y la
> misma clave de firma.

> **Probado en la TV real (24–26/10/2026):** handshake en 192–313 ms, `echo`, modelo
> `Apollo Pro4K TV`, navegación, captura PNG y reproducción de un MP4 por HTTP
> con `Range` (`bytes=48-` → `206`) usando el reproductor TCL integrado. La MAC
> se lee con `ip link` porque `/sys/class/net` está bloqueado para el shell.
> Apagado/encendido verificado: `KEYCODE_SLEEP` deja `mWakefulness=Asleep` con
> adbd vivo y `KEYCODE_WAKEUP` la despierta. La TV informa `network_wol=1` y
> `network_wow=1`, así que Wake-on-LAN queda como respaldo si algún día se apaga
> del todo. Compartir un enlace de YouTube abre SmartTube en
> `PlaybackActivity`, tanto si estaba cerrado como si reproducía otro vídeo.
> En la 2.2 se verificó el barrido de la subred
> (`192.168.1.0/24` → `192.168.1.17:5555` en ~1,1 s). En la 2.3 se comprobó
> que el shell no puede fijar el volumen de golpe (`AUDIO_MEDIA_VOLUME` denegado)
> y que `input keyevent` con varias teclas sí mueve el nivel real. En la 2.4 se
> comprobó que ADB **no** puede mover ni dibujar el puntero del sistema (los
> eventos inyectados no pasan por el `CursorInputMapper`): por eso el touchpad
> usa toques absolutos o gestos de foco, nunca un cursor; también se probaron en
> el explorador de archivos el toque, el `swipe` de 250 ms y la pulsación larga
> de 900 ms. En la 2.5 la conexión con el móvil bloqueado se resuelve con un
> servicio en primer plano y reconexión automática. En la 2.6 se comprobó en el
> log de la TV (`adbd_auth: Invalid base64 key &`) que la clave del móvil se
> guardaba corrupta porque se enviaba el DER X.509 en vez del formato
> `RSAPublicKey` en base64; la clave del portátil, que usa el formato correcto,
> sí sobrevivía a los reinicios de la TV.

---

## 1. Requisitos

| Elemento | Detalle |
|---|---|
| TV | Caixun Apollo Pro4K (Google TV 14, 32 bits, sin root) |
| Depuración | *Ajustes → Sistema → Acerca de → pulsar «Compilación» varias veces* → **Opciones de desarrollador → Depuración por USB/ADB** activada |
| Red | Móvil y TV en la misma Wi-Fi; conviene reservar la IP de la TV en el router |
| Móvil | Android 8.0 (API 26) o superior |
| Puerto ADB | `5555` accesible en la TV (`192.168.1.17` en esta instalación) |
| Puertos del stream | `8080` por defecto (se puede cambiar; `0` = automático) |

La TV **no** necesita ninguna app adicional ni estar rooteada. Para reproducir
los archivos hace falta que tenga algún reproductor que acepte una URL HTTP
(VLC, Just Player, MX Player, Kodi…). Si no hay ninguno, la app lo detecta y lo
indica; también se puede instalar VLC en la TV.

---

## 2. Instalación en el móvil

### Opción A — desde el APK

1. Copia `dist/caixun-remote-2.6.apk` al móvil (cable, nube o servidor local).
   Por ejemplo, desde el portátil:
   ```bash
   cd ~/Projects/tv_remote_adb/dist
   python3 -m http.server 8000 --bind 0.0.0.0
   # en el móvil: http://<IP-del-portatil>:8000/caixun-remote-2.6.apk
   ```
2. Abre el APK y permite «instalar apps de origen desconocido» cuando lo pida.
3. Abre **Caixun Remote**.

### Opción B — compilar desde el código

```bash
cd ~/Projects/tv_remote_adb
export JAVA_HOME="$HOME/.local/opt/jdk17"
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug
# resultado: app/build/outputs/apk/debug/app-debug.apk
```

APK de debug y de release se firman con la keystore de debug del equipo
(SHA-256 `9004f4b0be3fd6072ace9569c1f65866fad0e1af24c1464711f330861a88145`),
pensada solo para instalación manual. Mientras se use la misma keystore,
`adb install -r` actualiza sin desinstalar.

Comandos útiles:

```bash
./gradlew assembleDebug          # compila el APK
./gradlew testDebugUnitTest      # 89 tests JVM (protocolo, Range, MAC, YouTube, ajustes, macros…)
./gradlew lintDebug              # análisis estático
```

---

## 3. Primer uso

1. Abre la pestaña **Mando** (o **Ajustes**) y escribe la IP de la TV
   (`192.168.1.17:5555`); pulsa **Conectar**. Si no la sabes, en **Ajustes →
   Conexión** pulsa **Buscar TV en la red**: barre la subred local buscando el
   puerto ADB.
2. En la TV aparece **«¿Permitir depuración por USB?»** con la huella de la
   clave del móvil.
3. Marca **«Permitir siempre desde esta computadora»** y pulsa **Permitir**.

> La casilla es importante: si no se marca, la TV vuelve a preguntar en cada
> conexión nueva. La app espera hasta 2 minutos y muestra
> «Acepta el diálogo en la TV» mientras tanto.

La clave RSA del mando se genera la primera vez y se guarda en el
almacenamiento privado de la app (`files/keys/adbkey`). La IP, la MAC, el
puerto del stream y el reproductor se guardan en `SharedPreferences`.

La app se conecta sola al abrirla (se puede desactivar en **Ajustes**). Si el
socket se ha caído antes de ejecutar un comando, la conexión se rehace y el
comando se reintenta una vez. Un timeout **no** se repite, porque el comando
podría haber llegado ya a la TV (por ejemplo, un `input keyevent` duplicado).
La conexión se comprueba cada 15 s con un `echo` inocuo y la barra superior deja
de mostrar «Conectado» si la TV deja de responder.

Las copias de seguridad están desactivadas (`allowBackup=false` y reglas de
extracción vacías): la clave ADB y los ajustes de red no se restauran en otro
móvil.

---

## 4. Qué hace cada botón (pestañas Mando y Puntero)

| Zona | Botón | Comando ADB |
|---|---|---|
| Conexión | Conectar / Reconectar | handshake + `CNXN` |
| Cruceta | Arriba / Abajo / Izquierda / Derecha | `KEYCODE_DPAD_*` (mantener: disparo inmediato, otro a los 450 ms y luego cada 280 ms) |
| Cruceta | OK | `KEYCODE_DPAD_CENTER` |
| Navegación | Atrás | `KEYCODE_BACK` |
| Navegación | Inicio | `KEYCODE_HOME` |
| Navegación | Apps | `KEYCODE_APP_SWITCH` |
| Navegación | Entradas | `KEYCODE_TV_INPUT` |
| Volumen | Vol + / Vol − | `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` |
| Volumen | Silencio | `KEYCODE_VOLUME_MUTE` |
| Volumen | deslizador | lee el nivel con `cmd media_session volume --stream 3 --get` y envía las pulsaciones que faltan |
| Navegación | TV | `KEYCODE_TV` |
| Multimedia | ⏮ ⏪ ⏯ ⏩ ⏭ | `KEYCODE_MEDIA_PREVIOUS`, `REWIND`, `PLAY_PAUSE`, `FAST_FORWARD`, `NEXT` |
| Energía | Encender | `KEYCODE_WAKEUP` o Wake-on-LAN (ver §7) |
| Energía | Apagar | `KEYCODE_SLEEP` (por defecto) o `KEYCODE_POWER` |
| Captura | Captura | `screencap -p`; se muestra, se guarda o se comparte |
| Macros | botones de macro | secuencia de comandos ADB definida por el usuario |
| Texto | campo + Enviar | `input text …` (limpia el campo al enviar) |

Mantener pulsada la cruceta repite la tecla. Esa repetición usa
un envío «sin reconexión»: si la TV se ha caído, deja de enviar en lugar de
encadenar handshakes.

### Deslizador de volumen

La tarjeta **VOLUMEN** muestra el nivel real de la TV y lo cambia al soltar el
deslizador. Para leerlo se usa:

```
cmd media_session volume --stream 3 --get
```

La TV responde `volume is 18 in range [0..100]`. Fijarlo de golpe **no** es
posible sin root: `cmd media_session volume --stream 3 --set 40` lanza
`SecurityException: … not allowed to perform AUDIO_MEDIA_VOLUME`, y
`settings put system volume_music_speaker` cambia el ajuste pero no el audio.

Por eso la app calcula la diferencia y manda las pulsaciones necesarias en un
solo comando, que `input` acepta con varias teclas:

```
input keyevent KEYCODE_VOLUME_UP KEYCODE_VOLUME_UP …
```

Después vuelve a leer el nivel para corregir cualquier desvío (la TV puede
recortar en los extremos). Mientras llega esa confirmación, el deslizador
conserva el nivel pedido en vez de retroceder; si la TV no responde en unos
segundos, vuelve al nivel real. Los botones **Vol +**, **Vol −** y **Silencio**
siguen funcionando y refrescan el deslizador.

### Texto

`input text` no acepta espacios literales: se envían como `%s`, y los
caracteres con significado para el shell (`; & | < > $ \` * ? # ~ ^ { } ( )`)
se escapan. El campo se vacía al terminar.

### Touchpad (pestaña Puntero)

El pad ocupa el resto de la pantalla y se divide igual que la TV. El tamaño se
lee al conectar con `wm size` (la TV devuelve `Physical size: 3840x2160` y
`Override size: 1920x1080`; `input` usa el override) y se puede refrescar con el
botón de la esquina. Los dos modos se cambian con los chips **Toque** y
**Flechas**:

| Modo | Gesto | Comando ADB |
|---|---|---|
| Toque | tocar | `input tap <x> <y>` |
| Toque | deslizar | `input swipe <x1> <y1> <x2> <y2> 250` |
| Toque | mantener | `input swipe <x> <y> <x> <y> 900` |
| Flechas | tocar | `KEYCODE_DPAD_CENTER` |
| Flechas | deslizar | `KEYCODE_DPAD_*` repetido (1–6 veces según la distancia) |
| Flechas | mantener | `KEYCODE_BACK` |

En **Toque** el dedo apunta directamente: si tocas el centro del pad, se pulsa
el centro de la TV. Sirve en apps que aceptan toque (explorador de archivos,
navegadores…). En **Flechas** el pad se comporta como un mando: funciona en el
launcher, SmartTube, Netflix y cualquier app de TV. El último gesto se muestra
en una etiqueta sobre el pad para saber qué se ha enviado.

**No hay cursor visible** y no es un fallo: ADB no puede mover el puntero del
sistema. Android solo dibuja el cursor con un ratón físico, y los eventos
inyectados con `input mouse …` no pasan por el `CursorInputMapper`. Además, cada
gesto es un comando ADB (~0,2–0,5 s), así que un arrastre continuo con cursor
en vivo no sería fluido. Por eso el modo Toque usa la posición absoluta. El
navegador TCL responde de forma irregular a los toques sintéticos; para él (y
para el launcher) es más fiable el modo **Flechas**.

### Conexión con el móvil bloqueado

Android suspende o mata las apps en segundo plano y puede dormir la radio
Wi-Fi; al bloquear el móvil, el socket ADB se cerraba y había que pulsar
**Conectar** otra vez. Desde la 2.5, al conectar se arranca un servicio en
primer plano (notificación «Caixun Remote») que:

- mantiene la sesión y la radio Wi-Fi activas mientras el móvil está bloqueado;
- comprueba la conexión cada 20 s (cada 2 min con la pantalla apagada) y
  **reconecta sola** si la TV se reinicia, cambia de red o cierra el socket
  (espera creciente hasta 60 s);
- se detiene al pulsar **Desconectar**, en la app o en la notificación.

Se puede desactivar en **Ajustes → Mantener la conexión al bloquear el móvil**.
Para máxima fiabilidad, **Ajustes → Permitir conexión en segundo plano** abre el
diálogo de Android para excluir la app del ahorro de energía (sin eso, en reposo
el sistema puede cortar la red aunque el servicio siga vivo).

> **Autorización que se repite:** hasta la 2.5 la app enviaba la clave pública
> en formato DER binario. La TV la aceptaba para esa sesión, pero guardaba bytes
> inválidos en `adb_keys` y en la siguiente conexión no podía leerla. La 2.6
> envía el formato `RSAPublicKey` en base64, que es el que adbd guarda. Tras
> actualizar, la **primera** conexión puede pedir permiso otra vez: marca
> **«Permitir siempre»** y pulsa Permitir. A partir de ahí la clave sobrevive a
> los reinicios. La huella de Ajustes es el mismo MD5 que muestra la TV, así que
> se pueden comparar letra a letra.
>
> Android TV también puede caducar la autorización si pasan **7 días sin
> conectar** (`adb_allowed_connection_time`). En ese caso vuelve a preguntar una
> vez; no es un fallo de la app.

---

## 5. Multimedia: enviar vídeos y audios a la TV

La pestaña **Multimedia** no copia nada a la TV: el móvil sirve el archivo por
HTTP y la TV lo abre al instante.

### Flujo

```
1. «Añadir archivos» → selector del sistema (solo guarda la URI, con permiso persistente)
2. Eliges un reproductor (Automático o uno detectado en la TV)
3. Pulsas un archivo → el móvil publica una URL con token
4. La TV ejecuta:
   am start -a android.intent.action.VIEW -d <url> -t <mime> [-p <paquete>]
5. El reproductor de la TV pide el archivo por HTTP al móvil (con Range)
```

- La URL tiene la forma
  `http://<ip-móvil>:<puerto>/m/<token>/<nombre-codificado>`. El nombre al
  final ayuda a los reproductores que deducen el contenedor por la extensión;
  el servidor solo usa el token.
- El servidor HTTP implementa `GET`, `HEAD` y **`Range`** (`bytes=inicio-fin`,
  `bytes=inicio-` y `bytes=-sufijo`), imprescindible para adelantar o reanudar.
- Responde `416` si el rango no es válido y `206 Partial Content` cuando toca.
- Se enlaza a todas las interfaces y usa un hilo por conexión. Si el puerto
  configurado está ocupado, cae a un puerto efímero y lo muestra en pantalla.
- Un **servicio en primer plano** mantiene el proceso vivo mientras la TV
  reproduce, aunque apagues la pantalla del móvil o salgas de la app. La
  notificación tiene un botón **Detener**.

### Reproductores

Al conectar, la app consulta:

```
pm list packages
cmd package query-activities -a android.intent.action.VIEW -t video/mp4
```

y combina una lista de reproductores conocidos (VLC, Just Player, MX Player,
Kodi, Nova Video Player, Stremio, Google TV, reproductor TCL) con lo que el
sistema dice que puede abrir vídeo o audio. El elegido se usa con `-p
<paquete>`; «Automático» deja que la TV decida.

> En la TV probada están **VLC 3.7.1** (`org.videolan.vlc`) y el reproductor web
> de TCL (`com.tcl.browser`); ambos abren HTTP. VLC es la opción recomendada
> para audio y para archivos que el navegador no reconozca. La app muestra los
> dos y «Automático» también los resuelve.
>
> La primera vez que se abre VLC en la TV puede pedir acceso a los archivos:
> concédelo (o pulsa Atrás) y vuelve a enviar el archivo. Para el streaming por
> HTTP no se copia nada.

> El móvil debe seguir encendido y en la misma Wi-Fi mientras se reproduce. No
> se ocupa espacio en la TV y se puede adelantar desde el reproductor de la TV.

### Música del móvil: Bluetooth o Wi-Fi

La TV informa `A2DP Source State: Enabled` pero `A2DP Sink State: Disabled`.
Puede enviar audio a unos auriculares Bluetooth, pero **no puede recibir audio
del móvil como altavoz**: el perfil A2DP sink está desactivado en el firmware.
El motivo concreto es la propiedad
`bluetooth.profile.a2dp.sink.enabled=false`; desde `adb shell` no se puede
cambiar (`setprop` falla), `adb root` no está disponible en la build `user` y
el `A2dpSinkService` existe pero `AdapterService` no lo arranca. Haría falta
root o un firmware del fabricante que active el perfil; incluso así el audio
tendría que estar enrutado por la política de audio de la TV.

Alternativas que no tocan el firmware:

- **Wi-Fi con la app** (recomendada): pestaña **Multimedia → Añadir archivos →
  VLC**. El móvil sirve la canción por HTTP y se controla con ⏯ ⏮ ⏭ desde
  **Mando**, sin usar YouTube.
- **Chromecast integrado**: la TV tiene `com.google.android.apps.mediashell`;
  usa el botón de emitir de Spotify, Plex u otra app compatible.
- **Receptor Bluetooth externo**: un receptor Bluetooth con salida HDMI/óptica
  conectado a una entrada de la TV. El móvil se empareja con el receptor, no
  con la TV.

Para música local, la primera opción es la que ya está implementada:

1. Añade la canción con «Añadir archivos» (MP3, M4A, FLAC…).
2. Elige **VLC** como reproductor.
3. Pulsa la canción: el móvil la sirve por Wi-Fi y VLC la reproduce en la TV.
4. Controla la reproducción con ⏯ ⏮ ⏭ de la pestaña **Mando**
   (`KEYCODE_MEDIA_*`), sin usar YouTube.

---

## 6. Compartir un vídeo de YouTube en SmartTube

La app se registra como destino de **`ACTION_SEND`** y
**`ACTION_SEND_MULTIPLE`** con `text/plain`, y también responde a
**`ACTION_VIEW`** para enlaces de YouTube (`youtube.com`, `youtu.be`,
`music.youtube.com` y `youtube-nocookie.com`). Para enviar un vídeo a la TV:

1. En YouTube (o en el navegador), pulsa **Compartir** y elige **Caixun
   Remote**.
2. La app extrae el enlace y lo normaliza:
   - `youtu.be/<id>` → `https://www.youtube.com/watch?v=<id>`
   - `/shorts/<id>`, `/live/<id>`, `/embed/<id>` → `watch?v=<id>`
   - `music.youtube.com` y `m.youtube.com` → `www.youtube.com`
   - Las listas (`/playlist?list=…`) se conservan.
3. Conecta con la TV si hacía falta y ejecuta:

   ```
   am start -a android.intent.action.VIEW \
     -d 'https://www.youtube.com/watch?v=<id>' \
     -p org.smarttube.stable
   ```

4. SmartTube abre el vídeo en la TV. Si ya estaba reproduciendo otro, cambia
   al nuevo.

- Requiere **SmartTube** en la TV. Se reconocen `org.smarttube.stable`,
  `org.smarttube.beta`, `com.teamsmart.videomanager.tv` y
  `com.liskovsoft.smarttubetv.beta`.
- Solo se envía el enlace: el vídeo lo reproduce SmartTube directamente desde
  Internet, no se copia ni se reenvía desde el móvil.
- Si se comparten varios enlaces a la vez, se abre el primero y se avisa del
  total; SmartTube no tiene cola de reproducción en esta app.
- Si el texto compartido no contiene ningún enlace de YouTube, la app avisa y
  no toca la TV.
- Verificado en la TV real: el intent abre
  `org.smarttube.stable/…PlaybackActivity` y reproduce el vídeo; también
  funciona si SmartTube ya estaba abierto con otro vídeo.

---

## 7. Encendido y apagado

| Estado de la TV | Qué hace la app |
|---|---|
| Encendida o en standby con ADB accesible | `input keyevent KEYCODE_WAKEUP` |
| Apagada del todo / adbd inaccesible | **Wake-on-LAN** (magic packet) y reintentos de conexión durante ~30 s |

- **Verificado en esta TV**: `KEYCODE_SLEEP` deja `mWakefulness=Asleep` y adbd
  sigue respondiendo; `KEYCODE_WAKEUP` vuelve a `Awake`. En la práctica el botón
  **Encender** usa `WAKEUP` (no hace falta WoL), pero WoL queda como respaldo.
- El magic packet se envía al broadcast (`255.255.255.255`) y también a la IP
  de la TV, en los puertos **9 y 7**.
- Para que funcione, la TV debe tener activado Wake-on-LAN / «red en modo de
  espera». Si no lo tiene, el botón **Encender** solo funcionará si adbd sigue
  vivo con la pantalla apagada.
- La primera vez, conéctate y pulsa **Leer MAC de la TV** en **Ajustes**; la
  app la obtiene de `ip link` (en esta TV `/sys/class/net` está bloqueado para
  el shell) y la guarda. También se lee sola al conectar si aún no hay MAC.
- Para apagar hay dos modos en **Ajustes**:
  - **Suspender** (`KEYCODE_SLEEP`, por defecto): no alterna el estado.
  - **Power (alternar)** (`KEYCODE_POWER`): si tu TV no responde al primero.

---

## 8. Sonido, macros, capturas y diagnóstico

### Perfiles de sonido

La Caixun guarda el procesado en ajustes globales. En **Ajustes → Sonido** se
aplican por ADB con `settings put global`:

| Perfil | Efectos | Nivelación | Surround | DRC | Limitador | Ecualizador |
|---|---|---|---|---|---|---|
| **Estable** | off | off | off | off | on | plano |
| **Cine** | on | off | on | on | on | plano |
| **Original** | on | on | on | on | off | 500 Hz a -30 |

El perfil aplicado se guarda en `SharedPreferences`. En las pruebas con el
altavoz interno, **Estable** eliminó la distorsión que aparecía a volumen 30 con
el ecualizador de fábrica; no puede corregir la limitación física del altavoz.

### Macros

Una macro es una secuencia de comandos ADB con nombre. Se ejecuta desde la
pestaña **Mando** y se edita en **Ajustes → Macros** (una línea = un comando;
las líneas vacías y las que empiezan por `#` se ignoran).

Ejemplos incluidos:

```text
input keyevent KEYCODE_HOME
monkey -p org.smarttube.stable -c android.intent.category.LEANBACK_LAUNCHER 1
```

También sirven para combinar sonido y apps:

```text
settings put global sound_effect Off
settings put global sound_dts_limiter 1
input keyevent KEYCODE_HOME
```

Las macros se guardan en `SharedPreferences` y se pueden borrar o restaurar.

### Capturas

Tras `screencap -p`, el diálogo permite:

- **Guardar** con el selector del sistema (`ACTION_CREATE_DOCUMENT`, `image/png`).
- **Compartir** con cualquier app. La imagen se escribe en
  `cache/capturas/` y se expone solo esa carpeta mediante `FileProvider`.

### Registro

**Ajustes → Diagnóstico** muestra los últimos comandos. **Exportar registro**
crea un `.txt` con el histórico. Antes de registrar, `LogRedactor` sustituye:

- el texto de `input text …` por `<texto>` (privacidad),
- el token de las URLs `/m/<token>/…` por `/m/…`.

---

## 9. Solución de problemas

| Síntoma | Causa probable | Solución |
|---|---|---|
| `Connect timed out` | Otro cliente ADB ocupa el socket / adbd atascado | `adb kill-server` en el portátil; cerrar otras apps ADB |
| No aparece el diálogo en la TV | La clave ya está autorizada, o la TV está en otra red | Comprobar IP; en la TV: *Opciones de desarrollador → Revocar autorizaciones* y reintentar |
| «la TV rechazó la clave» | Se pulsó **Cancelar** | Volver a conectar y pulsar **Permitir** |
| `Read timed out` durante el handshake | Wi-Fi de la TV caída (pasa a veces) | Esperar unos segundos; la app reintenta una vez reconectando |
| Los comandos no hacen nada | El diálogo sigue abierto o la TV perdió la red | Pulsar Conectar de nuevo; comprobar Wi-Fi de la TV |
| La TV cambió de IP | DHCP | Escribir la nueva IP o reservarla en el router |
| `screencap` falla | Texto del wrapper MStar antes del PNG | La app recorta desde la firma `\x89PNG`; si aun así falla, reintentar |
| El touchpad no reacciona | La app de la TV ignora los toques sintéticos (launcher, SmartTube, navegador TCL) | Cambiar a **Flechas** en la pestaña **Puntero**; el modo Toque solo sirve en apps táctiles |
| El touchpad está bloqueado y pone «No sé el tamaño» | No se ha leído `wm size` | Pulsar el botón de refrescar o **Leer pantalla**; comprobar que la TV responde a `wm size` |
| El toque cae desviado | La TV cambió de resolución o de zoom | Refrescar el tamaño de pantalla y volver a probar |
| Al bloquear el móvil se pierde la conexión | Android suspende la app o duerme la radio Wi-Fi | Activar «Mantener la conexión al bloquear» y «Permitir conexión en segundo plano»; la app reconecta sola (≤2 min en reposo, al instante con el siguiente comando) |
| La TV pide autorización en cada conexión | La clave se guardó corrupta en `adb_keys` (versiones ≤2.5 enviaban DER, no base64) o no se marcó «Permitir siempre» | Actualizar a la 2.6, autorizar una vez con **«Permitir siempre»** y comparar la huella de Ajustes con la del diálogo; si sigue, **Ajustes de desarrollador → Revocar autorizaciones USB** y volver a autorizar portátil y móvil |
| Aparece una notificación «Caixun Remote» | Servicio en primer plano que mantiene la sesión | Es normal; desaparece al desconectar o al desactivar «Mantener la conexión al bloquear» |
| «No pude encender la TV» | Falta la MAC o la TV no admite WoL | Leer la MAC; activar WoL en la TV; probar el modo **Power** |
| La TV no abre el archivo | No hay reproductor compatible o el intent falla | Elegir VLC en el desplegable o instalar VLC en la TV |
| El vídeo se corta al apagar la pantalla | Servicio detenido por el sistema | Mantener la notificación de emisión activa; comprobar que la app no está restringida en batería |
| No se puede adelantar | El reproductor no usa `Range` | Probar VLC o Just Player |
| El puerto 8080 está ocupado | Otra app lo usa | Cambiar el puerto en Ajustes o poner `0` (automático) |
| **Buscar TV** no encuentra nada | La TV está apagada del todo, en otra red o el router aísla a los clientes | Comprobar que el móvil y la TV están en la misma Wi-Fi; encender la TV; desactivar el aislamiento de clientes/AP en el router; escribir la IP a mano |
| La búsqueda tarda o encuentra varias IP | La subred /24 incluye otros equipos con el puerto 5555 abierto | Probar cada resultado; el puerto se puede cambiar en **Ajustes → Conexión** |
| El perfil de sonido no cambia nada | El firmware de la TV ignora esos ajustes globales o los reaplica al cambiar de entrada | Comprobar el sonido en los ajustes de la TV; probar **Original** para volver a fábrica; usar una macro con los `settings put` que sí acepte el firmware |
| El perfil de sonido se pierde tras reiniciar la TV | Algunos firmwares no persisten `settings put global` | Volver a aplicar el perfil al arrancar o crear una macro y ejecutarla |
| El deslizador de volumen no se mueve | Sin conexión, o la TV no informa del nivel | Conectar la TV; pulsar **Leer volumen de la TV**; comprobar `cmd media_session volume --stream 3 --get` por ADB |
| El deslizador tarda al cambiar de nivel | Se envían tantas pulsaciones como pasos (la TV no deja fijarlo de golpe) | Soltar el deslizador cerca del nivel actual o usar **Vol +** / **Vol −** |
| El enlace compartido no abre SmartTube | SmartTube no está instalado o el texto no contenía una URL de YouTube | Instalar SmartTube en la TV; compartir el enlace (no solo el título) |
| No se puede guardar o compartir la captura | El selector del sistema no devolvió un destino o falta la app de destino | Repetir la captura; para compartir, comprobar que hay al menos una app que reciba `image/png` |

El estado de la conexión se ve en la barra superior y en **Ajustes**
(`Conectando…`, `Conectado · IP · modelo`, `Fallo: …`). En **Ajustes →
Diagnóstico** hay un registro de los últimos comandos y un botón **Probar
comando** (`getprop ro.product.model`).

La app muestra la huella **MD5** de su clave pública con el mismo formato que el
diálogo de la TV (por ejemplo `AB:CD:…`), para poder compararlas. **Borrar clave
ADB** elimina la clave del móvil y fuerza a la TV a pedir autorización otra vez;
tras borrarla hay que marcar «Permitir siempre» en la nueva autorización.

---

## 10. Seguridad

- La clave privada RSA vive **solo en el móvil**, en el directorio privado de
  la app. No se envía nunca; solo se envía la firma y, la primera vez, la
  clave pública.
- Las copias de seguridad están desactivadas: `allowBackup=false` más
  `backup_rules.xml` y `data_extraction_rules.xml` sin dominios incluidos. La
  clave ADB no se puede restaurar en otro móvil.
- El registro de diagnóstico se redacta antes de mostrarse o exportarse: oculta
  el texto enviado con `input text` y los tokens de las URLs de medios.
- La TV guarda la clave autorizada en `adb_keys` (zona de sistema). Para
  revocarla: *Opciones de desarrollador → Revocar autorizaciones de depuración*
  o el botón de la app.
- ADB sin cifrar en la LAN: cualquiera con acceso a la red y una clave
  autorizada puede controlar la TV. Es aceptable en una red doméstica; no
  expongas el puerto 5555 a Internet.
- El servidor HTTP de multimedia usa URLs con token aleatorio de 128 bits, pero
  no está autenticado ni cifrado: está pensado para la LAN de casa.
- Al estar firmado con la keystore de debug, no está pensado para publicarse en
  tiendas.

---

## 11. Estructura del proyecto

```
tv_remote_adb/
├── app/
│   ├── build.gradle.kts               # Compose, Material 3, versiones
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml    # INTERNET, FGS, SEND/SEND_MULTIPLE/VIEW, FileProvider
│       │   ├── kotlin/com/joluvc01/tvremote/
│       │   │   ├── adb/
│       │   │   │   ├── AdbClient.kt        # protocolo ADB (handshake, auth, streams)
│       │   │   │   ├── TvConnection.kt     # comandos, reintentos, volumen, pantalla y reproductores
│       │   │   │   ├── TvDiscovery.kt      # barrido de la subred /24 buscando el puerto ADB
│       │   │   │   ├── TvVolume.kt         # nivel de volumen y parser de media_session
│       │   │   │   ├── TvScreen.kt         # tamaño lógico de pantalla y parser de wm size
│       │   │   │   ├── SoundProfile.kt     # perfiles Estable/Cine/Original
│       │   │   │   ├── TvPower.kt          # encender/apagar (WoL + keyevents)
│       │   │   │   ├── RemoteSessionService.kt # FGS que mantiene y recupera la sesión
│       │   │   │   └── WakeOnLan.kt        # magic packet
│       │   │   ├── media/
│       │   │   │   ├── MediaStreamServer.kt # HTTP con Range y un solo token activo
│       │   │   │   ├── HttpRange.kt         # parser de Range (testeable)
│       │   │   │   ├── MediaRepository.kt   # lista de archivos y permisos persistentes
│       │   │   │   ├── MediaItemCodec.kt    # JSON tolerante a entradas corruptas
│       │   │   │   ├── PlaybackManager.kt   # publica + am start + fallback de reproductor
│       │   │   │   └── MediaStreamService.kt# foreground service
│       │   │   ├── ui/                      # Compose: AppRoot, Mando, Puntero, Multimedia, Ajustes
│       │   │   ├── util/                    # IP local, MIME, shell, YouTube, ShareText, LogRedactor
│       │   │   ├── MainActivity.kt          # UI y recepción de SEND/SEND_MULTIPLE/VIEW
│       │   │   ├── MainViewModel.kt
│       │   │   ├── MacroStore.kt            # macros editables + codec JSON
│       │   │   ├── SettingsStore.kt
│       │   │   └── TvRemoteApp.kt
│       │   └── res/                        # tema, icono, reglas de backup y file_paths
│       └── test/kotlin/…                   # 89 tests JVM
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── gradle/wrapper/                    # Gradle 8.9
├── dist/caixun-remote-2.6.apk         # APK listo para instalar
├── docs/PROTOCOLO-ADB.md              # detalle del protocolo, AUTH y streaming
├── test/                              # herramientas de diagnóstico usadas
└── README.md
```

### Piezas principales

- **`AdbClient.kt`**: handshake con detección automática del desplazamiento de
  `AUTH`, firma RSA en crudo, validación de `magic` y de CRC cuando el emisor lo
  informa (el adbd moderno manda CRC 0), `exec` por `shell:`.
- **`TvConnection.kt`**: un mutex serializa todo. Si el socket se ha caído antes
  de ejecutar, reconecta y reintenta una vez; un timeout no se repite. `fire()`
  no reconecta (repetición al mantener). Hace un `echo` de salud cada 15 s, lee
  la MAC, detecta reproductores, lee/ajusta el volumen y lee el tamaño de
  pantalla para el touchpad.
- **`RemoteSessionService.kt`**: servicio en primer plano que mantiene el
  proceso y la radio Wi-Fi despiertos, copia el estado a la notificación y
  reintenta la conexión con espera creciente (5 s → 60 s). Se para al
  desconectar o al desactivar «Mantener la conexión al bloquear».
- **`TvDiscovery.kt`**: barrido concurrente de la subred /24 con `Socket.connect`
  al puerto ADB (48 conexiones a la vez, 180 ms por host).
- **`SoundProfile.kt`**: comandos `settings put global` para Estable, Cine y
  Original.
- **`MediaStreamServer.kt`**: servidor HTTP mínimo, `Range`, un hilo por
  conexión, token de 128 bits y solo la publicación activa. Si falta el tamaño,
  lo consulta al proveedor para no perder el `Range`.
- **`PlaybackManager.kt`**: publica el archivo, elige IP de la misma subred que
  la TV, lanza el intent y, si el reproductor elegido falla, repite en
  «Automático» y vuelve a dejar esa preferencia.
- **`YouTubeLink.kt` / `ShareText.kt`**: extraen y normalizan enlaces de
  `ACTION_SEND`, `ACTION_SEND_MULTIPLE` y `ACTION_VIEW`.
- **`MacroStore.kt`**: macros de comandos ADB en `SharedPreferences` con
  codificación JSON tolerante a errores.
- **`MainViewModel.kt`**: todas las acciones y el estado observable de la UI.

### Tests

`app/src/test/kotlin/…` ejecuta 89 tests JVM sin Android ni TV:

- `AdbProtocolTest`: handshake contra un adbd simulado con `AUTH` desplazado +1
  (esta TV), estándar (AOSP), CRC a 0 (adbd moderno) y rechazo de cabeceras con
  magic inválido.
- `AdbKeyPersistenceTest`: la clave RSA se recarga idéntica desde el disco (la
  TV no vuelve a pedir permiso si no cambia la huella) y se crea el directorio
  si falta.
- `AdbPublicKeyFormatTest`: el payload de `AUTH` usa la estructura
  `RSAPublicKey` en base64 (524 bytes), con `n0inv`, `rr` y exponente correctos,
  comentario estable y NUL final; la huella es el MD5 que muestra la TV.
- `HttpRangeTest`: rangos cerrados, abiertos, sufijo, recorte, 416 y tamaño
  desconocido.
- `NetInfoTest`: parseo de la salida real de `ip link` / `ip -o -4 addr` de esta
  TV, elección de `wlan0` y descarte de MAC nulas o multicast.
- `ActivityQueryTest`: parseo de `cmd package query-activities` en sus dos
  formatos (`packageName=` y `paquete/actividad`).
- `YouTubeLinkTest`: extracción y normalización de enlaces de YouTube
  (`youtu.be`, `watch`, `shorts`, `live`, `music.`, listas y texto con título).
- `ShareTextTest`: `SEND`, `SEND_MULTIPLE` (con deduplicación) y `VIEW`.
- `SettingsStoreTest`: saneamiento de IP, puertos, MAC, modo de energía y perfil
  de sonido.
- `MediaRepositoryTest`: plan de borrado, liberación de la URI, JSON tolerante a
  entradas corruptas y conservación de campos.
- `MacroCodecTest`: ida y vuelta de macros, entradas corruptas y editor de
  comandos.
- `SoundProfileTest`: valores de los tres perfiles y saneamiento del perfil.
- `TvDiscoveryTest`: generación de la subred /24 y rechazo de IP inválidas.
- `LogRedactorTest`: ocultación de texto, tokens y límite de longitud.
- `RetryPolicyTest`: timeout sin reintento, fallos de socket con reintento y
  errores de protocolo sin reintento.
- `ProtocolUtilsTest`: magic packet, escapado de `input text`, comillas, MIME y
  tamaños.
- `VolumeReaderTest`: nivel y rango de `cmd media_session volume --get`, recorte
  y valores inválidos.
- `ScreenSizeReaderTest`: preferencia del tamaño *override* sobre el físico y
  rechazo de tamaños inválidos.
- `PointerMathTest`: mapeo pad→pantalla, recorte de bordes y conversión de
  arrastres a teclas de foco con su número de repeticiones.

---

## 12. Herramientas de diagnóstico (`test/`)

| Archivo | Para qué sirve |
|---|---|
| `ProtoTest.java` | Prueba completa contra la TV con la clave del portátil: handshake, `echo`, `getprop`, `dumpsys`, `screencap`, texto |
| `AuthProbe.java` | Prueba variantes de autenticación (`sig1`, `sig2`, `pub1`, `pub2`, `raw2`) |
| `PubProbe.java` | Reproduce el flujo de clave nueva (firma → rechazo → pubkey → diálogo → `CNXN`) |
| `FakeAdbd.java` | adbd simulado en local para validar el protocolo sin TV |
| `DumpProxy.java` | Proxy que captura el handshake del `adb` oficial (hex) |
| `Verify2.java` | Comprueba qué algoritmo de firma acepta la TV |

`ProtoTest` usa el `AdbClient` de la app, que ahora es Kotlin. La forma más
sencilla de ejecutarlo contra la TV es con el script:

```bash
./test/run-prototest.sh 192.168.1.17 5555
```

Compila las clases Kotlin ya generadas por Gradle junto con `kotlin-stdlib` y
lanza la prueba. Requiere haber ejecutado antes `./gradlew assembleDebug`.

---

## 13. Cómo se llegó al protocolo correcto

1. El `adb` oficial conectaba, pero un cliente propio se quedaba esperando:
   el adbd de esta TV **no** usa los valores de `AUTH` del estándar.
2. Se capturó el handshake real con `DumpProxy`: la TV envía el token como
   `AUTH arg0=1`; el host responde `AUTH arg0=2` con 256 B y la TV acepta.
3. Al descifrar esos 256 B con la clave pública se vio un `DigestInfo` SHA-1
   cuyo *digest* era **el token en crudo**: la TV espera que se firme el token
   como si ya fuese el hash (no hay que volver a hashearlo).
4. Para una clave nueva, tras el rechazo la TV manda otro token y espera la
   clave pública en `AUTH arg0=3`; entonces muestra el diálogo de autorización.

La v2 no fija esos valores: toma el `arg0` del primer `AUTH` como base y
responde `base+1` (firma) y `base+2` (clave pública). Así funciona tanto con
esta TV como con un adbd AOSP estándar.

Todo el detalle (bytes, CRC, magic, diagrama de mensajes, `Range` y flujo de
multimedia) está en [`docs/PROTOCOLO-ADB.md`](docs/PROTOCOLO-ADB.md).

---

## 14. Cambios habituales

- **Cambiar cómo se lee el volumen**: en `adb/TvVolume.kt` (formato de
  `cmd media_session volume --get`).
- **Cambiar el mapeo del touchpad**: en `ui/PointerMath.kt` (proporción
  pad→pantalla y píxeles por paso de foco).
- **Cambiar el modo por defecto del touchpad**: en `ui/AppRoot.kt`
  (`pointerMode` empieza en `POINTER_MODE_TOUCH`).
- **Añadir o cambiar un perfil de sonido**: en `adb/SoundProfile.kt`.
- **Cambiar las macros de ejemplo**: en `MacroStore.DEFAULTS`.
- **Cambiar la IP o el puerto por defecto**: en `SettingsStore.kt`
  (`AppSettings`).
- **Ajustar la velocidad de repetición**: los `450` y `280` (ms) de `HoldKey`
  en `ui/RemoteScreen.kt`.
- **Más tiempo para aceptar el diálogo**: el `120_000` de `connect()` en
  `MainViewModel.kt`.
- **Puerto del stream**: en **Ajustes → Multimedia**, o `streamPort` en
  `SettingsStore.kt`.
- **Añadir un reproductor conocido**: en `TvConnection.detectPlayers()`.
- **Cambiar el intervalo del health check**: el `15_000` de `MainViewModel.kt`
  y el `HEALTH_MS` (20 s) de `adb/RemoteSessionService.kt`.
- **Cambiar la reconexión automática**: `reconnectLoop()` en
  `adb/RemoteSessionService.kt` (espera inicial 5 s, tope 60 s; `HEALTH_MS` y
  `SCREEN_OFF_MS` para la frecuencia de comprobación).
- **Desactivar el servicio en primer plano**: `keepSession` en `SettingsStore.kt`
  (por defecto `true`) o el interruptor de Ajustes.
