# Protocolo ADB de la Caixun Apollo Pro4K

Notas de ingeniería inversa y referencia de la implementación que hay en
`AdbClient.kt`. Sirve para entender por qué el cliente no usa ninguna librería
ADB y por qué el handshake difiere del estándar de AOSP. Incluye también el
flujo de multimedia (HTTP + `Range`) que usa la v2.

---

## 1. Transporte

- TCP directo a `192.168.1.17:5555` (adbd en modo `tcp`).
- Sin TLS: el cifrado de ADB (`adb tls`) no está activo en esta TV.
- Cada mensaje = cabecera de **24 bytes** little-endian + carga útil opcional.

### Cabecera

| Offset | Tamaño | Campo | Notas |
|---|---|---|---|
| 0 | 4 | `command` | 4 caracteres ASCII en little-endian (`"CNXN"` = `0x4e584e43`) |
| 4 | 4 | `arg0` | significado según el comando |
| 8 | 4 | `arg1` | ídem |
| 12 | 4 | `data_length` | bytes de carga útil |
| 16 | 4 | `data_crc32` | CRC-32 (IEEE) de la carga útil |
| 20 | 4 | `magic` | `command ^ 0xFFFFFFFF` |

Comandos usados:

| ASCII | Valor | Uso |
|---|---|---|
| `CNXN` | `0x4e584e43` | conexión / versión y max payload |
| `AUTH` | `0x48545541` | autenticación |
| `OPEN` | `0x4e45504f` | abrir un stream de servicio |
| `OKAY` | `0x59414b4f` | confirmación |
| `WRTE` | `0x45545257` | datos del stream |
| `CLSE` | `0x45534c43` | cierre del stream |

El cliente valida `magic` y limita `data_length` a 16 MiB para no reservar
memoria con una cabecera corrupta. El CRC solo se comprueba si el emisor lo
informa: el adbd moderno de AOSP pone `data_crc32 = 0` (campo obsoleto) y el
`adb` oficial ya no lo verifica. Esta TV manda 0, así que exigirlo rompía el
handshake.

---

## 2. Handshake

### 2.1 Clave ya autorizada

```
host → TV   CNXN  version=0x01000001  maxdata=262144  "host::\0"
TV → host   AUTH  arg0=base  token(20 B)
host → TV   AUTH  arg0=base+1  firma(256 B)
TV → host   CNXN  "device::ro.product.name=Caixun_4K_ATV3;…"
```

Tiempo medido en la LAN: **150–220 ms**.

### 2.2 Clave nueva (primera vez del móvil)

```
host → TV   CNXN
TV → host   AUTH  base      token₁
host → TV   AUTH  base+1    firma(token₁)      ← se verifica contra adb_keys y falla
TV → host   AUTH  base      token₂             ← "rechazada, prueba otra vez"
host → TV   AUTH  base+2    clave pública      ← base64 RSAPublicKey + NUL (~702 B)
TV          (muestra «¿Permitir depuración por USB?»)
usuario     (marca «Permitir siempre» + Permitir)
TV → host   CNXN
```

Si el usuario pulsa **Cancelar**, la TV no responde y el socket acaba en
timeout; el cliente lo traduce a «la TV rechazó la clave».

La casilla **«Permitir siempre»** no es opcional si se quiere evitar el diálogo:
sin marcarla, la TV no actualiza su `adb_keys` y la autorización vale solo para
esa sesión. Al reconectar (o cuando el adbd de la TV se reinicia) vuelve a pedir
permiso aunque el móvil use exactamente la misma clave. Además, la clave debe
enviarse en el formato correcto (ver «Clave pública de AUTH»): si se manda el
DER X.509, la TV la acepta para esa sesión pero guarda bytes inválidos y el
diálogo reaparece siempre. La app guarda el par RSA en `files/keys/` del móvil y
muestra su huella en Ajustes para detectar si alguna vez cambia.

### 2.3 Los valores de `AUTH` están desplazados +1… pero no se fijan

En AOSP: `TOKEN=0`, `SIGNATURE=1`, `RSAPUBLICKEY=2`.
En este adbd (MStar/MediaTek): **`TOKEN=1`, `SIGNATURE=2`, `RSAPUBLICKEY=3`**.

Consecuencias prácticas:

- Esperar `arg0=0` para el token hace que el cliente se quede bloqueado.
- Responder la firma con `arg0=1` no produce ninguna respuesta (la TV lo ignora).
- La clave pública **solo** se acepta con `base+2`.

La v2 no asume un desplazamiento concreto. En el primer mensaje `AUTH` guarda
`tokenArg = arg0` y a partir de ahí responde:

```
firma        → AUTH  tokenArg + 1
clave pública → AUTH  tokenArg + 2
```

Así el mismo APK funciona con esta TV (`1/2/3`) y con un adbd AOSP estándar
(`0/1/2`). Los tests JVM cubren ambos casos con un adbd simulado.

---

## 3. La firma: el token se firma «en crudo»

El estándar firma el token con `SHA1withRSA`, es decir: se calcula
`SHA1(token)` y se envuelve en un `DigestInfo`. **Esta TV no**: espera que el
token de 20 bytes se use *directamente* como digest.

Descifrando con la clave pública la firma de 256 B que envía el `adb` oficial
se obtiene:

```
30 21                              SEQUENCE (33 bytes)
   30 09                           AlgorithmIdentifier
      06 05 2b 0e 03 02 1a         OID 1.3.14.3.2.26 (SHA-1)
      05 00                        NULL
   04 14                           OCTET STRING (20 bytes)
      8c 6f 69 24 87 79 ca be 1b b5 0c ac 35 04 5e 1e 8f b2 65 b1
      └────────────── token recibido, sin hashear ──────────────┘
```

Por eso `Signature.getInstance("SHA1withRSA")` falla (hashea dos veces).
La implementación correcta (Kotlin):

```kotlin
val prefix = byteArrayOf(
    0x30, (13 + token.size).toByte(),   // SEQUENCE
    0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, // SHA-1
    0x04, token.size.toByte(),          // OCTET STRING
)
val digestInfo = prefix + token

val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
cipher.init(Cipher.ENCRYPT_MODE, clavePrivada)  // "cifrar" con la privada = firmar
val firma = cipher.doFinal(digestInfo)          // 256 B para RSA-2048
```

> Ojo con el byte de longitud: `0x21` para un token de 20 B. Un valor erróneo
> hace que la TV rechace la firma sin decir por qué.

### Clave pública de `AUTH`

ADB **no** usa el DER X.509. El payload de `AUTH base+2` es el texto base64 de
la estructura `RSAPublicKey` de `adb_auth.h`, seguido de un comentario y un NUL:

```
u32 LE len        = 64 (palabras de 32 bits del módulo, RSA-2048)
u32 LE n0inv      = -1 / n[0] mod 2^32
u8  n[256]        = módulo en little-endian
u8  rr[256]       = R² mod n, con R = 2^2048, en little-endian
u32 LE exponente  = 65537
```

Son 524 B → 700 caracteres base64 + `" caixun-remote@android"` + NUL.
`adb_auth_host.cpp` envía la línea de `adbkey.pub` (base64 + comentario) con el
NUL final; el dispositivo la guarda tal cual en `adb_keys`.

> **Error corregido en la 2.6:** las versiones ≤2.5 enviaban
> `[u32 LE len_SPKI][SPKI DER][u32 LE len_comment][comment + NUL]`. La TV
> aceptaba la clave para la sesión actual, pero escribía esos bytes en
> `/data/misc/adb/adb_keys`; al reconectar no podía decodificarlos
> (`Invalid base64 key &`) y volvía a pedir autorización aunque se marcara
> «Permitir siempre».

La clave se genera una vez (RSA 2048) y se guarda en `files/keys/adbkey` y
`adbkey.pub` (Base64 de PKCS#8 y X.509). La app muestra el **MD5** del blob
`RSAPublicKey` decodificado, en mayúsculas y separado por `:`, igual que el
diálogo de la TV.

---

## 4. Streams de servicio

Para ejecutar algo se abre un stream con `OPEN`:

```
host → TV   OPEN  localId=N  "shell:input keyevent KEYCODE_HOME\0"
TV → host   OKAY  arg0=remoteId  arg1=N
TV → host   WRTE  arg0=remoteId  arg1=N  datos…
host → TV   OKAY  arg0=N  arg1=remoteId
TV → host   CLSE  arg0=remoteId  arg1=N
host → TV   CLSE  arg0=N  arg1=remoteId
```

- `localId` lo elige el host (contador incremental); `remoteId` lo elige la TV.
- Los `OKAY` de vuelta son obligatorios: sin ellos el emisor puede bloquearse.
- El destino **debe** terminar en `\0`.
- La salida llega en varios `WRTE`; hay que concatenar hasta `CLSE`.
- Si llega un `OPEN` de la TV (stream inverso, p. ej. `reverse`), el cliente lo
  rechaza con `CLSE`: no se usa.

### Servicios observados en esta TV

| Servicio | Resultado |
|---|---|
| `shell:<cmd>` | ✅ funciona (PTY en modo raw, binario intacto) |
| `exec-out:<cmd>` | ❌ abre pero devuelve 0 bytes |
| `exec-in:<cmd>` | no probado |
| `sync:` | no probado (no se usa) |

Por eso todo va por `shell:` y la captura de pantalla usa
`shell:screencap -p`. `AdbClient.exec()` mantiene la posibilidad de usar
`exec-out:` si algún día hace falta, pero la app no lo usa con esta TV.

---

## 5. Captura de pantalla

```
shell:screencap -p
```

La TV devuelve 317 KB, pero **antecede** un texto del wrapper MStar:

```
Init wrapper sys mutex successful…    (44 B)
\x89PNG\r\n\x1a\n …                   (PNG completo)
```

Solución: buscar la firma `89 50 4E 47 0D 0A 1A 0A` y recortar desde ahí. En
la v2 lo hace `pngOffset()` en `MainViewModel.kt`. El PNG llega íntegro: el PTY
de `shell:` no altera los bytes.

---

## 6. Comandos usados por el mando

| Acción | Comando |
|---|---|
| Cruceta | `input keyevent KEYCODE_DPAD_UP` (etc.) |
| OK | `input keyevent KEYCODE_DPAD_CENTER` |
| Atrás / Inicio / Apps | `KEYCODE_BACK` / `KEYCODE_HOME` / `KEYCODE_APP_SWITCH` |
| Entradas / TV | `KEYCODE_TV_INPUT` / `KEYCODE_TV` |
| Volumen / Mute | `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` / `KEYCODE_VOLUME_MUTE` |
| Leer volumen | `cmd media_session volume --stream 3 --get` → `volume is 18 in range [0..100]` |
| Ajustar volumen | `input keyevent` repetido N veces (`cmd … --set` da `SecurityException`) |
| Tamaño de pantalla | `wm size` → usa `Override size` si existe, si no `Physical size` |
| Toque en pantalla | `input tap <x> <y>` |
| Arrastre / scroll | `input swipe <x1> <y1> <x2> <y2> <ms>` |
| Pulsación larga | `input swipe <x> <y> <x> <y> 900` |
| Puntero (modo Toque) | los puntos del pad se escalan a `Override size`; el tap se lanza al soltar |
| Puntero (modo Flechas) | cada 44 dp de arrastre → una tecla `KEYCODE_DPAD_*` (1–6) |
| Reproducción | `KEYCODE_MEDIA_PREVIOUS`, `REWIND`, `PLAY_PAUSE`, `FAST_FORWARD`, `NEXT` |
| Encender | `KEYCODE_WAKEUP` (o Wake-on-LAN si no hay conexión) |
| Apagar | `KEYCODE_SLEEP` (por defecto) o `KEYCODE_POWER` |
| Texto | `input text <texto escapado>` |
| Captura | `screencap -p` |
| MAC de la TV | `ip link` (respaldo: `cat /sys/class/net/…/address`) |
| Paquetes instalados | `pm list packages` |
| Reproductores de vídeo | `cmd package query-activities -a android.intent.action.VIEW -t video/mp4` |

Notas:

- `input text` no admite espacios literales → se envían como `%s`.
- Caracteres especiales del shell se escapan con `\`.
- `KEYCODE_TV_INPUT` abre el selector de entradas; el botón físico del mando
  usa `KEYCODE_TV` y abre Live TV, por eso el mando propio usa el primero.
- En esta TV `cat /sys/class/net/*/address` devuelve «Permission denied» al
  usuario `shell`; `ip link` sí muestra `link/ether`. La app parsea esa salida,
  elige la interfaz con IPv4 (`wlan0`) y descarta MAC nulas o multicast. En la
  instalación probada: `wlan0` = `56:6a:30:d5:43:81`.
- `KEYCODE_SLEEP` no alterna el estado (mejor para «apagar»); si la TV no
  responde, la app ofrece `KEYCODE_POWER` como opción.
- Un cursor real por ADB **no es posible**: los eventos inyectados con
  `input mouse …` llegan a la app pero no pasan por el `CursorInputMapper`, que
  es quien mueve y dibuja el puntero del sistema. Por eso el touchpad envía
  toques absolutos o teclas de foco; en el navegador TCL los toques sintéticos
  responden de forma irregular.

---

## 7. Timeouts y reconexión

| Fase | Timeout |
|---|---|
| `Socket.connect` | 5 s |
| Handshake normal | 15 s |
| Espera del diálogo de autorización | 60–120 s |
| Comando shell | 8 s (4 s en la repetición al mantener) |
| Captura | 25 s |
| Lanzar reproducción | 15 s |

La v2 sustituye el `ExecutorService` de la v1 por un **mutex de corrutinas**:
todas las órdenes se serializan, y el estado se publica con `StateFlow`.

- `execute()`: si el comando falla, cierra el cliente, reconecta y reintenta
  **una vez**. Si vuelve a fallar, el error llega a la UI.
- `fire()`: se usa al mantener pulsada una tecla. Solo envía si ya hay
  conexión y **no reconecta**, para no encadenar handshakes si la TV se cayó.
- `close()` no espera al mutex: al cerrar el socket, una lectura bloqueada se
  desbloquea de inmediato.

### Observaciones de campo

- La TV inicia el `AUTH` inmediatamente tras recibir el `CNXN`; si el cliente
  espera el token antes de mandar `CNXN`, se queda colgado.
- Conexiones TCP que quedan abiertas (clientes de prueba, `adb server`
  atascado) provocan `Connect timed out` en intentos posteriores. Antes de
  diagnosticar, `adb kill-server` y cerrar otros clientes.
- La Wi-Fi de la TV se cae de vez en cuando; el reintento con reconexión suele
  resolverlo sin reiniciar nada.
- `uiautomator dump` no ve los nodos del launcher (vistas custom), así que la
  verificación visual se hizo con capturas.
- El adbd de esta TV no responde a `exec-out:` (0 bytes). Todo va por `shell:`.

---

## 8. Multimedia: HTTP con `Range`

La v2 no copia archivos a la TV. El móvil publica el archivo en un servidor
HTTP propio y la TV lo abre con un intent.

### 8.1 Flujo

```
Móvil                                   TV
  │  publica URL con token               │
  │  am start -a VIEW -d <url> -t <mime> │
  ├─────────────────────────────────────►│
  │                                      │  el reproductor pide la URL
  │◄───────────── GET /m/<token>/<nombre>┤
  │───────────── 200 / 206 + bytes ─────►│
  │◄───────────── GET Range: bytes=… ────┤  (adelantar / reanudar)
```

Comando exacto:

```
am start -a android.intent.action.VIEW -d '<url>' -t '<mime>' [-p <paquete>]
```

- La URL se compone con la IP local que esté en la **misma subred que la TV**
  (evita elegir una interfaz VPN o de otro rango).
- El nombre del archivo va URL-encoded al final:
  `http://<ip>:<puerto>/m/<token>/<nombre>`. Algunos reproductores deducen el
  contenedor por la extensión; el servidor solo usa el token.
- El token son 16 bytes aleatorios (128 bits) en hexadecimal.
- Si `am start` devuelve `Error: Activity not started`, `unable to resolve
  Intent` o similar, la app lo muestra como error de reproducción.

### 8.2 Servidor

- `ServerSocket` en todas las interfaces; si el puerto configurado está
  ocupado, cae a `ServerSocket(0)` (puerto efímero) y lo publica en la UI.
- Un hilo por conexión (`newCachedThreadPool`), daemon.
- `GET` y `HEAD`; `405` para el resto.
- `/health` devuelve `ok` (diagnóstico).
- Token desconocido → `404`.

### 8.3 Cabecera `Range`

Se soportan las tres formas:

| Cabecera | Respuesta |
|---|---|
| `bytes=100-499` | `206`, `Content-Range: bytes 100-499/total` |
| `bytes=500-` | `206`, desde 500 hasta el final |
| `bytes=-200` | `206`, últimos 200 bytes |
| sin `Range` | `200`, archivo completo |
| fuera de rango / mal formada | `416`, `Content-Range: bytes */total` |

- El final se recorta al tamaño real del archivo.
- El parser está aislado en `HttpRange.kt` y cubierto por 8 tests JVM.
- La lectura usa `ParcelFileDescriptor.AutoCloseInputStream`, que cierra
  también el descriptor (evita dobles cierres de fd). Se salta al offset con
  `channel.position()` y, si falla, con `skip()`.

> Verificado con la TV real: al abrir un MP4, el reproductor TCL integrado pidió
> `Range: bytes=48-` y recibió `206 Partial Content`. También se probó el
> lanzamiento con `-p com.tcl.browser`.

### 8.4 Servicio en primer plano

`MediaStreamService` (`foregroundServiceType="dataSync"`) mantiene el proceso
vivo mientras la TV reproduce, aunque se apague la pantalla del móvil o se
salga de la app. La notificación muestra el archivo y tiene un botón
**Detener**, que cierra el servidor y para el servicio.

En Android 13+ se pide `POST_NOTIFICATIONS`; sin él la emisión sigue
funcionando, pero la notificación puede no mostrarse.

### 8.5 Enlaces de YouTube a SmartTube

`MainActivity` declara un filtro `ACTION_SEND` + `text/plain` para aparecer en
la hoja de compartir. YouTube envía el título y una URL de `youtu.be`;
`YouTubeLink.kt` extrae la primera URL de YouTube, la normaliza a
`https://www.youtube.com/watch?v=<id>` y descarta el resto del texto.

SmartTube (`org.smarttube.stable` 32.47) declara `VIEW` para los esquemas
`youtube` y `vnd.youtube`, y su `SplashActivity` resuelve la URL. Basta con:

```
am start -a android.intent.action.VIEW \
  -d 'https://www.youtube.com/watch?v=<id>' -p org.smarttube.stable
```

Verificado: la TV pasa a
`org.smarttube.stable/com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackActivity`
y reproduce el vídeo, incluso si SmartTube ya estaba con otro. El paquete se
detecta con `pm list packages` entre las variantes stable/beta conocidas.

La app no reproduce YouTube en el móvil ni descarga el vídeo: solo manda el
enlace por ADB.

---

## 9. Encendido: Wake-on-LAN

Si la TV no responde a ADB, la app envía un **magic packet**:

```
6 × 0xFF + MAC repetida 16 veces = 102 bytes
```

- Se manda a `255.255.255.255` y a la IP de la TV, en los puertos **9 y 7**.
- Después reintenta la conexión ADB 6 veces (~30 s en total) y, si conecta,
  envía `KEYCODE_WAKEUP`.
- La MAC se obtiene de `ip link` (respaldo: `cat /sys/class/net/…/address`) y
  se guarda en ajustes.
- Requiere que la TV tenga activado WoL / «red en modo de espera»; si no, solo
  funciona el `KEYCODE_WAKEUP` cuando adbd sigue vivo.
- **Ciclo verificado en esta TV (24/10/2026):** `input keyevent KEYCODE_SLEEP` →
  `mWakefulness=Asleep`, el puerto 5555 sigue abierto y adbd responde;
  `input keyevent KEYCODE_WAKEUP` → `mWakefulness=Awake` y vuelve al launcher.
  En standby, por tanto, no hace falta WoL: el botón «Encender» usa `WAKEUP`.
- Si algún día se apaga del todo (sin adbd), WoL queda como respaldo:
  `settings get global network_wol` = `1`, `network_wow` = `1` y
  `wifi_sleep_policy` = `2` (no dormir la Wi-Fi).

---

## 10. Cómo reproducir el handshake

Con las herramientas del proyecto:

```bash
# 1. Capturar el handshake del adb oficial (hex en /tmp/opencode/adb-handshake.log)
javac -d /tmp/prototest test/DumpProxy.java
java -cp /tmp/prototest DumpProxy 5556 192.168.1.17 5555 &
adb connect 127.0.0.1:5556

# 2. Probar contra la TV (usa el AdbClient Kotlin ya compilado por Gradle)
./test/run-prototest.sh 192.168.1.17 5555

# 3. Probar el flujo de clave nueva (pide aceptar el diálogo en la TV)
javac -d /tmp/prototest test/PubProbe.java
java -cp /tmp/prototest PubProbe 3 192.168.1.17 5555 120 /tmp/clave-nueva
```

Los tests automáticos del protocolo (sin TV) están en
`app/src/test/kotlin/…` y se ejecutan con `./gradlew testDebugUnitTest`.
