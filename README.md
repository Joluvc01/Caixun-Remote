# tv_remote_adb — mando propio para la Caixun Apollo Pro4K

App Android que controla la TV **Caixun Apollo Pro4K** por Wi-Fi usando el
protocolo **ADB** directamente sobre TCP (`5555`). No necesita root, no instala
nada en la TV y no depende de librerías externas: el protocolo está implementado
a mano en Java.

- Paquete: `com.joluvc01.tvremote`
- Nombre en el móvil: **Caixun Remote**
- Versión: 1.0 (versionCode 1), minSdk 26, targetSdk 34
- APK compilado: `dist/caixun-remote-1.0.apk`

---

## 1. Requisitos

| Elemento | Detalle |
|---|---|
| TV | Caixun Apollo Pro4K (Google TV 14, 32 bits, sin root) |
| Depuración | *Ajustes → Sistema → Acerca de → compilar varias veces* → **Opciones de desarrollador → Depuración por USB/ADB** activada |
| Red | Móvil y TV en la misma Wi-Fi; conviene reservar la IP de la TV en el router |
| Móvil | Android 8.0 (API 26) o superior |
| Puerto | `5555` accesible en la TV (`192.168.1.17` en esta instalación) |

La TV **no** necesita ninguna app adicional ni estar rooteada.

---

## 2. Instalación en el móvil

### Opción A — desde el APK

1. Copia `dist/caixun-remote-1.0.apk` al móvil (cable, nube o servidor local).
   Por ejemplo, desde el portátil:
   ```bash
   cd ~/Projects/tv_remote_adb/dist
   python3 -m http.server 8000 --bind 0.0.0.0
   # en el móvil: http://<IP-del-portatil>:8000/caixun-remote-1.0.apk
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

El APK de debug se firma solo con la keystore de debug del equipo
(SHA-256 `9004f4b0be3fd6072ace9569c1f65866fad0e1af24c1464711f330861a88145`).
Mientras se use la misma keystore, `adb install -r` actualiza sin desinstalar.

---

## 3. Primer uso

1. Escribe la IP de la TV (`192.168.1.17:5555`) y pulsa **Conectar**.
2. En la TV aparece **«¿Permitir depuración por USB?»** con la huella de la
   clave del móvil.
3. Marca **«Permitir siempre desde esta computadora»** y pulsa **Permitir**.

> La casilla es importante: si no se marca, la TV vuelve a preguntar en cada
> conexión nueva. La app espera hasta 2 minutos y muestra
> «Acepta ¿Permitir depuración por USB? en la TV» mientras tanto.

La clave RSA del mando se genera la primera vez y se guarda en el
almacenamiento privado de la app (`files/keys/adbkey`). La IP se guarda en
`SharedPreferences` y se rellena al abrir.

---

## 4. Qué hace cada botón

| Zona | Botón | Comando ADB |
|---|---|---|
| Conexión | Conectar | handshake + `CNXN` |
| Cruceta | Arriba / Abajo / Izquierda / Derecha | `KEYCODE_DPAD_*` (mantener: disparo inmediato, otro a los 450 ms y luego cada 280 ms) |
| Cruceta | OK | `KEYCODE_DPAD_CENTER` |
| Navegación | Atrás | `KEYCODE_BACK` |
| Navegación | Inicio | `KEYCODE_HOME` |
| Navegación | Apps | `KEYCODE_APP_SWITCH` |
| Navegación | Entradas | `KEYCODE_TV_INPUT` |
| Volumen | Vol + / Vol − | `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` (mantener = repetir) |
| Volumen | Mute | `KEYCODE_VOLUME_MUTE` |
| Energía | Power | `KEYCODE_POWER` |
| Apps | SmartTube, Xuper TV, Stremio, Navegador, Netflix, YouTube | ver tabla siguiente |
| Texto | campo + Enviar | `input text …` (limpia el campo al enviar) |
| Captura | Captura | `screencap -p`, se muestra en un diálogo |

### Accesos rápidos

| Etiqueta | Paquete | Lanzamiento |
|---|---|---|
| SmartTube | `org.smarttube.stable` | `monkey -p … -c android.intent.category.LEANBACK_LAUNCHER 1` |
| Xuper TV | `com.xuper.netxxus` | ídem |
| Stremio | `com.stremio.one` | ídem |
| Navegador | `com.tcl.browser` | ídem |
| Netflix | `com.netflix.ninja` | ídem |
| YouTube | `com.google.android.youtube.tv` | ídem |

Se usa `monkey` con la categoría LEANBACK para no depender de conocer la
actividad principal de cada app (Netflix y YouTube no exponen un
`LAUNCHER` clásico).

### Texto

`input text` no acepta espacios literales: se envían como `%s`, y los
caracteres con significado para el shell (`; & | < > $ \` * ? # ~ ^ { } ( )`)
se escapan. El campo se vacía al terminar.

---

## 5. Solución de problemas

| Síntoma | Causa probable | Solución |
|---|---|---|
| `Connect timed out` | Otro cliente ADB ocupa el socket / adbd atascado | `adb kill-server` en el portátil; cerrar otras apps ADB |
| No aparece el diálogo en la TV | La clave ya está autorizada, o la TV está en otra red | Comprobar IP; en la TV: *Opciones de desarrollador → Revocar autorizaciones* y reintentar |
| «la TV rechazó la clave» | Se pulsó **Cancelar** | Volver a conectar y pulsar **Permitir** |
| `Read timed out` durante el handshake | Wi-Fi de la TV caída (pasa a veces) | Esperar unos segundos; la app reintenta una vez reconectando |
| Los comandos no hacen nada | El diálogo sigue abierto o la TV perdió la red | Pulsar Conectar de nuevo; comprobar Wi-Fi de la TV |
| La TV cambió de IP | DHCP | Escribir la nueva IP o reservarla en el router |
| `screencap` falla | Texto del wrapper MStar antes del PNG | La app recorta desde la firma `\x89PNG`; si aun así falla, reintentar |

La app guarda el estado en la barra inferior (`Conectando…`, `Conectado ✓`,
`Fallo: …`). Cada comando, si falla, cierra el cliente, reconecta una vez y
lo reintenta.

---

## 6. Seguridad

- La clave privada RSA vive **solo en el móvil**, en el directorio privado de
  la app. No se envía nunca; solo se envía la firma y, la primera vez, la
  clave pública.
- La TV guarda la clave autorizada en `adb_keys` (zona de sistema). Para
  revocarla: *Opciones de desarrollador → Revocar autorizaciones de depuración*.
- ADB sin cifrar en la LAN: cualquiera con acceso a la red y una clave
  autorizada puede controlar la TV. Es aceptable en una red doméstica; no
  expongas el puerto 5555 a Internet.
- Al ser un APK de debug, no está pensado para publicarse en tiendas.

---

## 7. Estructura del proyecto

```
tv_remote_adb/
├── app/
│   ├── build.gradle                  # minSdk 26, target 34, sin dependencias
│   └── src/main/
│       ├── AndroidManifest.xml       # INTERNET, activity principal
│       ├── java/com/joluvc01/tvremote/
│       │   ├── AdbClient.java        # protocolo ADB completo (handshake, auth, streams)
│       │   └── MainActivity.java     # interfaz, botones, reconexión, captura
│       └── res/layout/activity_main.xml
├── build.gradle / settings.gradle / gradle.properties
├── gradle/wrapper/                   # Gradle 8.9
├── dist/caixun-remote-1.0.apk        # APK listo para instalar
├── docs/PROTOCOLO-ADB.md             # detalle del protocolo y de esta TV
├── test/                             # herramientas de diagnóstico usadas
└── README.md
```

### `AdbClient.java`

- `connect(esperaMs)`: TCP → `CNXN` → token → firma → (si hace falta) clave
  pública → espera `CNXN`.
- `exec(cmd, timeoutMs)`: abre un stream `shell:cmd` (o `exec-out:` si el
  comando ya lo lleva), lee `OKAY/WRTE/CLSE` y devuelve la salida cruda.
- `execText`, `close`, `isConnected`.
- `loadOrCreateKey(dir)`: genera/carga el par RSA 2048 en formato propio
  (Base64 de PKCS#8 y X.509).
- `onPedirAprobacion`: callback que la UI usa para avisar del diálogo.

### `MainActivity.java`

- Hilos: un `ExecutorService` de un solo hilo para toda la E/S; la UI se
  actualiza con un `Handler` del hilo principal.
- `hold()`: repetición al mantener pulsado (inmediata, a los 450 ms y luego
  cada 280 ms). Usa `fire()`, que no reconecta para no encadenar handshakes.
- `run()`: ejecuta, y si falla reconecta y reintenta una vez.
- `pngOffset()`: localiza la firma PNG por si `screencap` antepone texto.

---

## 8. Herramientas de diagnóstico (`test/`)

| Archivo | Para qué sirve |
|---|---|
| `ProtoTest.java` | Prueba completa contra la TV con la clave del portátil: handshake, `echo`, `getprop`, `dumpsys`, `screencap`, texto |
| `AuthProbe.java` | Prueba variantes de autenticación (`sig1`, `sig2`, `pub1`, `pub2`, `raw2`) |
| `PubProbe.java` | Reproduce el flujo de clave nueva (firma → rechazo → pubkey → diálogo → `CNXN`) |
| `FakeAdbd.java` | adbd simulado en local para validar el protocolo sin TV |
| `DumpProxy.java` | Proxy que captura el handshake del `adb` oficial (hex) |
| `Verify2.java` | Comprueba qué algoritmo de firma acepta la TV |

Compilar y ejecutar, por ejemplo:

```bash
javac -d /tmp/prototest app/src/main/java/com/joluvc01/tvremote/AdbClient.java test/ProtoTest.java
java -cp /tmp/prototest ProtoTest 192.168.1.17 5555
```

---

## 9. Cómo se llegó al protocolo correcto

1. El `adb` oficial conectaba, pero un cliente propio se quedaba esperando:
   el adbd de esta TV **no** usa los valores de `AUTH` del estándar.
2. Se capturó el handshake real con `DumpProxy`: la TV envía el token como
   `AUTH arg0=1`; el host responde `AUTH arg0=2` con 256 B y la TV acepta.
3. Al descifrar esos 256 B con la clave pública se vio un `DigestInfo` SHA-1
   cuyo *digest* era **el token en crudo**: la TV espera que se firme el token
   como si ya fuese el hash (no hay que volver a hashearlo).
4. Para una clave nueva, tras el rechazo la TV manda otro token y espera la
   clave pública en `AUTH arg0=3`; entonces muestra el diálogo de autorización.

Todo el detalle (bytes, CRC, magic, diagrama de mensajes) está en
[`docs/PROTOCOLO-ADB.md`](docs/PROTOCOLO-ADB.md).

---

## 10. Cambios habituales

- **Añadir una app al mando**: añadir la etiqueta→paquete en `apps` (MainActivity),
  un botón en `activity_main.xml` y su caso en `appId()`.
- **Cambiar la IP por defecto**: constante en `onCreate` (`sp.getString(KEY_HOST, …)`).
- **Ajustar la velocidad de repetición**: los `450` y `280` (ms) de `hold()`
  en `MainActivity.java`.
- **Más tiempo para aceptar el diálogo**: el `120_000` de `connect()`.
