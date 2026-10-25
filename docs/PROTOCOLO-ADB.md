# Protocolo ADB de la Caixun Apollo Pro4K

Notas de ingeniería inversa y referencia de la implementación que hay en
`AdbClient.java`. Sirve para entender por qué el cliente no usa ninguna
librería y por qué el handshake difiere del estándar de AOSP.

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

---

## 2. Handshake

### 2.1 Clave ya autorizada

```
host → TV   CNXN  version=0x01000001  maxdata=262144  "host::\0"
TV → host   AUTH  arg0=1  token(20 B)
host → TV   AUTH  arg0=2  firma(256 B)
TV → host   CNXN  "device::ro.product.name=Caixun_4K_ATV3;…"
```

Tiempo medido en la LAN: **150–220 ms**.

### 2.2 Clave nueva (primera vez del móvil)

```
host → TV   CNXN
TV → host   AUTH  arg0=1  token₁
host → TV   AUTH  arg0=2  firma(token₁)      ← se verifica contra adb_keys y falla
TV → host   AUTH  arg0=1  token₂             ← "rechazada, prueba otra vez"
host → TV   AUTH  arg0=3  clave pública      ← blob de ~313 B
TV          (muestra «¿Permitir depuración por USB?»)
usuario     (marca «Permitir siempre» + Permitir)
TV → host   CNXN
```

Si el usuario pulsa **Cancelar**, la TV no responde y el socket acaba en
timeout; el cliente lo traduce a «la TV rechazó la clave».

### 2.3 Los valores de `AUTH` están desplazados +1

En AOSP: `TOKEN=0`, `SIGNATURE=1`, `RSAPUBLICKEY=2`.
En este adbd (MStar/MediaTek): **`TOKEN=1`, `SIGNATURE=2`, `RSAPUBLICKEY=3`**.

Consecuencias prácticas:

- Esperar `arg0=0` para el token hace que el cliente se quede bloqueado.
- Responder la firma con `arg0=1` no produce ninguna respuesta (la TV lo ignora).
- La clave pública **solo** se acepta con `arg0=3`.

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
La implementación correcta:

```java
byte[] prefix = {
    0x30, (byte) (13 + token.length),   // SEQUENCE
    0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, // SHA-1
    0x04, (byte) token.length           // OCTET STRING
};
byte[] digestInfo = concat(prefix, token);

Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
c.init(Cipher.ENCRYPT_MODE, clavePrivada);   // "cifrar" con la privada = firmar
byte[] firma = c.doFinal(digestInfo);        // 256 B para RSA-2048
```

> Ojo con el byte de longitud: `0x21` para un token de 20 B. Un valor erróneo
> hace que la TV rechace la firma sin decir por qué.

### Blob de clave pública

Formato de `adb_auth_host.cpp`:

```
[u32 LE longitud_SPKI][SPKI DER (294 B)][u32 LE longitud_comentario][comentario + NUL]
```

El comentario usado es `caixun-remote@android\0`; el total resultante son
313 B. Cualquier otro `arg0` distinto de 3 se ignora.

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

### Servicios observados en esta TV

| Servicio | Resultado |
|---|---|
| `shell:<cmd>` | ✅ funciona (PTY en modo raw, binario intacto) |
| `exec-out:<cmd>` | ❌ abre pero devuelve 0 bytes |
| `exec-in:<cmd>` | no probado |
| `sync:` | no probado (no se usa) |

Por eso la captura de pantalla va por `shell:screencap -p`.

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

Solución: buscar la firma `89 50 4E 47 0D 0A 1A 0A` y recortar desde ahí
(`pngOffset()` en `MainActivity`). El PNG llega íntegro: el PTY de `shell:`
no altera los bytes.

---

## 6. Comandos usados por el mando

| Acción | Comando |
|---|---|
| Cruceta | `input keyevent KEYCODE_DPAD_UP` (etc.) |
| OK | `input keyevent KEYCODE_DPAD_CENTER` |
| Atrás / Inicio / Apps | `KEYCODE_BACK` / `KEYCODE_HOME` / `KEYCODE_APP_SWITCH` |
| Entradas | `input keyevent KEYCODE_TV_INPUT` |
| Volumen / Mute | `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` / `KEYCODE_VOLUME_MUTE` |
| Power | `input keyevent KEYCODE_POWER` |
| Lanzar app | `monkey -p <pkg> -c android.intent.category.LEANBACK_LAUNCHER 1` |
| Texto | `input text <texto escapado>` |
| Captura | `screencap -p` |

Notas:

- `input text` no admite espacios literales → se envían como `%s`.
- Caracteres especiales del shell se escapan con `\`.
- `KEYCODE_TV_INPUT` abre el selector de entradas; el botón físico del mando
  usa `KEYCODE_TV` y abre Live TV, por eso el mando propio usa el primero.

---

## 7. Timeouts y reconexión

| Fase | Timeout |
|---|---|
| `Socket.connect` | 5 s |
| Handshake normal | 15 s |
| Espera del diálogo de autorización | 60–120 s |
| Comando shell | 8 s |
| Captura | 20 s |

Si un comando falla, `MainActivity.run()` cierra el cliente, reconecta y
reintenta **una vez**; si vuelve a fallar, muestra «Fallo: …».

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

---

## 8. Cómo reproducir el handshake

Con las herramientas del proyecto:

```bash
# 1. Capturar el handshake del adb oficial (hex en /tmp/opencode/adb-handshake.log)
javac -d /tmp/prototest test/DumpProxy.java
java -cp /tmp/prototest DumpProxy 5556 192.168.1.17 5555 &
adb connect 127.0.0.1:5556

# 2. Probar la firma contra la TV con la clave del portátil
javac -d /tmp/prototest app/src/main/java/com/joluvc01/tvremote/AdbClient.java test/ProtoTest.java
java -cp /tmp/prototest ProtoTest 192.168.1.17 5555

# 3. Probar el flujo de clave nueva (pide aceptar el diálogo en la TV)
javac -d /tmp/prototest test/PubProbe.java
java -cp /tmp/prototest PubProbe 3 192.168.1.17 5555 120 /tmp/clave-nueva
```
