package com.joluvc01.tvremote.adb

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.CRC32

/**
 * Cliente ADB mínimo escrito a mano.
 *
 * Habla con el adbd de la TV por TCP (normalmente 5555): handshake con clave RSA y
 * ejecución de comandos shell. No depende de ninguna librería ni de Android.
 *
 * Cabecera de 24 bytes little-endian:
 *   comando(4 ascii) arg0 arg1 longitud crc32 magic
 *   magic = comando xor 0xFFFFFFFF
 *
 * Particularidad de la Caixun Apollo Pro4K (y de algunos adbd MStar/MediaTek):
 * los valores de AUTH van desplazados +1 respecto a AOSP. En vez de fijarlos,
 * este cliente toma el arg0 del primer AUTH como base y responde base+1 (firma)
 * y base+2 (clave pública). Así funciona con ambos.
 */
class AdbClient(
    private val host: String,
    private val port: Int,
    private val keyPair: KeyPair,
) : Closeable {

    /** Se invoca desde el hilo de E/S cuando la TV pide autorizar una clave nueva. */
    @Volatile
    var onApproval: (() -> Unit)? = null

    @Volatile private var socket: Socket? = null
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    private var localIdCounter = 0

    /**
     * Handshake completo. Si la TV no conoce esta clave muestra el diálogo
     * "¿Permitir depuración por USB?" y espera hasta [waitMs] a que se acepte.
     */
    @Synchronized
    @Throws(IOException::class)
    fun connect(waitMs: Int) {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, port), 5_000)
            s.tcpNoDelay = true
            s.soTimeout = 15_000
            socket = s
            input = BufferedInputStream(s.getInputStream())
            output = BufferedOutputStream(s.getOutputStream())

            sendMessage(CMD_CNXN, A_VERSION, A_MAX_PAYLOAD, "host::\u0000".toByteArray(StandardCharsets.US_ASCII))

            var tokenArg = Int.MIN_VALUE
            var signatureSent = false
            var pubkeySent = false

            while (true) {
                val m = readMessage()
                when (m.command) {
                    CMD_AUTH -> {
                        if (tokenArg == Int.MIN_VALUE) tokenArg = m.arg0
                        when {
                            !signatureSent -> {
                                signatureSent = true
                                sendMessage(CMD_AUTH, tokenArg + 1, 0, sign(m.payload))
                            }
                            !pubkeySent -> {
                                // Clave desconocida: la TV abre el diálogo de autorización.
                                pubkeySent = true
                                onApproval?.invoke()
                                s.soTimeout = maxOf(waitMs, 60_000)
                                sendMessage(CMD_AUTH, tokenArg + 2, 0, pubkeyBlob())
                            }
                            else -> throw IOException("la TV rechazó la clave (¿pulsaste Cancelar?)")
                        }
                    }
                    CMD_CNXN -> {
                        s.soTimeout = 15_000
                        return
                    }
                    else -> throw IOException(
                        "mensaje inesperado en el handshake: comando=${printable(m.command)} " +
                            "arg0=${m.arg0} arg1=${m.arg1} len=${m.payload.size}"
                    )
                }
            }
        } catch (e: IOException) {
            try { s.close() } catch (_: IOException) { }
            socket = null
            input = null
            output = null
            throw e
        }
    }

    fun isConnected(): Boolean {
        val s = socket ?: return false
        return s.isConnected && !s.isClosed
    }

    /**
     * Ejecuta un comando shell y devuelve la salida (stdout+stderr) en crudo.
     * Abre un stream nuevo por comando: simple y fiable en la red local.
     */
    @Synchronized
    @Throws(IOException::class)
    fun exec(command: String, timeoutMs: Int): ByteArray {
        val s = socket
        if (s == null || !isConnected()) throw IOException("sin conexión")
        s.soTimeout = timeoutMs
        try {
            val localId = ++localIdCounter
            // exec-out: va como servicio directo (sin PTY); el resto, por el shell.
            val destination = if (command.startsWith("exec-out:")) command else "shell:$command"
            sendMessage(CMD_OPEN, localId, 0, (destination + "\u0000").toByteArray(StandardCharsets.UTF_8))

            val buf = ByteArrayOutputStream()
            var remoteId = -1
            while (true) {
                val m = readMessage()
                when {
                    m.command == CMD_OKAY && m.arg1 == localId -> remoteId = m.arg0
                    m.command == CMD_WRTE && m.arg1 == localId -> {
                        buf.write(m.payload)
                        if (remoteId >= 0) sendMessage(CMD_OKAY, localId, remoteId, EMPTY)
                    }
                    m.command == CMD_CLSE && m.arg1 == localId -> {
                        if (remoteId >= 0) sendMessage(CMD_CLSE, localId, remoteId, EMPTY)
                        break
                    }
                    // Streams entrantes (p. ej. reverse) no se usan: se rechazan.
                    m.command == CMD_OPEN -> sendMessage(CMD_CLSE, 0, m.arg0, EMPTY)
                }
            }
            return buf.toByteArray()
        } finally {
            try { s.soTimeout = 15_000 } catch (_: Exception) { }
        }
    }

    fun execText(command: String, timeoutMs: Int): String =
        String(exec(command, timeoutMs), StandardCharsets.UTF_8)

    /**
     * Cierra el socket sin esperar al monitor de [exec]: así una lectura bloqueada
     * se desbloquea inmediatamente al desconectar.
     */
    override fun close() {
        val current = socket
        socket = null
        input = null
        output = null
        try { current?.close() } catch (_: IOException) { }
    }

    // ------------------------------------------------------------------ crypto

    /**
     * El adbd de esta TV trata el token de 20 bytes como un digest ya calculado:
     * hay que firmar DigestInfo(SHA-1, token) en crudo. Con "SHA1withRSA" Java
     * volvería a hashear y la TV rechazaría la firma.
     */
    private fun sign(token: ByteArray): ByteArray {
        try {
            val prefix = byteArrayOf(
                0x30, (13 + token.size).toByte(),
                0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00,
                0x04, token.size.toByte(),
            )
            val digestInfo = ByteArray(prefix.size + token.size)
            System.arraycopy(prefix, 0, digestInfo, 0, prefix.size)
            System.arraycopy(token, 0, digestInfo, prefix.size, token.size)

            val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keyPair.private)
            return cipher.doFinal(digestInfo)
        } catch (e: Exception) {
            throw IOException("firma RSA fallida: $e", e)
        }
    }

    /**
     * Clave pública con el formato que espera adbd: el texto base64 de la
     * estructura `RSAPublicKey` (no el DER X.509), un comentario y el NUL final.
     *
     * Es importante enviar base64: adbd entrega este texto al framework tal
     * cual y la TV lo escribe en `adb_keys`. Con el DER binario anterior la TV
     * guardaba bytes que no puede volver a leer («Invalid base64 key») y por
     * eso pedía autorización en cada conexión aunque se marcara «Permitir
     * siempre».
     */
    private fun pubkeyBlob(): ByteArray = adbPublicKeyPayload(keyPair)

    // --------------------------------------------------------------- protocolo

    private class Message(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray,
    )

    private fun sendMessage(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val out = output ?: throw IOException("sin conexión")
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command).putInt(arg0).putInt(arg1)
        val crc = CRC32().apply { update(payload) }
        header.putInt(payload.size).putInt(crc.value.toInt()).putInt(command xor 0xFFFFFFFF.toInt())
        out.write(header.array())
        out.write(payload)
        out.flush()
    }

    private fun readMessage(): Message {
        val inp = input ?: throw IOException("sin conexión")
        val header = readFully(inp, 24)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val length = bb.int
        val crc = bb.int
        val magic = bb.int

        if (magic != (command xor 0xFFFFFFFF.toInt())) {
            throw IOException("cabecera ADB corrupta (magic inválido)")
        }
        if (length < 0 || length > MAX_FRAME) {
            throw IOException("tamaño de mensaje ADB inválido: $length")
        }
        val payload = if (length > 0) readFully(inp, length) else EMPTY
        // El adbd moderno de AOSP pone data_crc32 = 0 porque el campo está
        // obsoleto (el adb oficial ya no lo comprueba). Se valida solo si el
        // emisor lo calculó de verdad, para no rechazar a esta TV.
        if (crc != 0) {
            val actual = CRC32().apply { update(payload) }.value.toInt()
            if (actual != crc) {
                throw IOException("CRC ADB inválido (esperado ${crc.toUInt()}, recibido ${actual.toUInt()})")
            }
        }
        return Message(command, arg0, arg1, payload)
    }

    private fun readFully(inp: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = inp.read(b, off, n - off)
            if (r < 0) throw EOFException("la TV cerró la conexión")
            off += r
        }
        return b
    }

    companion object {
        private const val A_VERSION = 0x01000001
        private const val A_MAX_PAYLOAD = 256 * 1024
        private const val MAX_FRAME = 16 * 1024 * 1024

        private const val CMD_CNXN = 0x4e584e43
        private const val CMD_AUTH = 0x48545541
        private const val CMD_OPEN = 0x4e45504f
        private const val CMD_OKAY = 0x59414b4f
        private const val CMD_CLSE = 0x45534c43
        private const val CMD_WRTE = 0x45545257

        /** Comentario estable: la TV compara la línea completa de adb_keys. */
        private const val KEY_COMMENT = "caixun-remote@android"

        private const val ADB_KEY_BYTES = 256
        private const val ADB_KEY_WORDS = ADB_KEY_BYTES / 4
        private val TWO_POW_32: BigInteger = BigInteger.ONE.shiftLeft(32)

        private val EMPTY = ByteArray(0)

        /** Los comandos ADB son 4 ASCII en little-endian. */
        private fun printable(c: Int): String = String(
            byteArrayOf(
                (c and 0xff).toByte(),
                ((c shr 8) and 0xff).toByte(),
                ((c shr 16) and 0xff).toByte(),
                ((c shr 24) and 0xff).toByte(),
            ),
            StandardCharsets.US_ASCII,
        )

        /** Carga (o crea) el par RSA 2048 del mando en el directorio indicado. */
        @JvmStatic
        @Throws(Exception::class)
        fun loadOrCreateKey(dir: File): KeyPair {
            if (!dir.exists()) dir.mkdirs()
            val privFile = File(dir, "adbkey")
            val pubFile = File(dir, "adbkey.pub")
            val kf = KeyFactory.getInstance("RSA")
            if (privFile.exists() && pubFile.exists()) {
                val priv = Base64.getDecoder().decode(readAll(privFile).trim())
                val pub = Base64.getDecoder().decode(readAll(pubFile).trim())
                return KeyPair(
                    kf.generatePublic(X509EncodedKeySpec(pub)),
                    kf.generatePrivate(PKCS8EncodedKeySpec(priv)),
                )
            }
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(2048)
            val kp = generator.generateKeyPair()
            writeAll(privFile, Base64.getEncoder().encodeToString(kp.private.encoded))
            writeAll(pubFile, Base64.getEncoder().encodeToString(kp.public.encoded))
            return kp
        }

        /**
         * Clave pública en base64 con el formato de adb (estructura
         * `RSAPublicKey`): [u32 palabras][u32 n0inv][n LE][rr LE][u32 e].
         *
         * `n0inv` es -1/n[0] mod 2^32 y `rr` es R² mod n con R = 2^2048.
         */
        @JvmStatic
        fun adbPublicKeyBase64(kp: KeyPair): String {
            val rsa = kp.public as? RSAPublicKey
                ?: throw IllegalArgumentException("la clave pública no es RSA")
            val n = rsa.modulus
            val nLe = littleEndian(n, ADB_KEY_BYTES)
            val n0 = (0 until 4).fold(0L) { acc, i ->
                acc or ((nLe[i].toLong() and 0xffL) shl (8 * i))
            }
            val n0inv = BigInteger.valueOf(n0).modInverse(TWO_POW_32).negate().mod(TWO_POW_32)

            val struct = ByteArray(4 + 4 + ADB_KEY_BYTES + ADB_KEY_BYTES + 4)
            val bb = ByteBuffer.wrap(struct).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(ADB_KEY_WORDS)
            bb.putInt(n0inv.toInt())
            bb.put(nLe)
            bb.put(littleEndian(BigInteger.ONE.shiftLeft(8 * ADB_KEY_BYTES * 2).mod(n), ADB_KEY_BYTES))
            bb.putInt(rsa.publicExponent.toInt())
            return Base64.getEncoder().encodeToString(struct)
        }

        /**
         * Payload de `AUTH RSAPUBLICKEY`: base64 + comentario + NUL. El adbd
         * guarda esta misma línea en `adb_keys` cuando se marca «Permitir
         * siempre».
         */
        @JvmStatic
        fun adbPublicKeyPayload(kp: KeyPair): ByteArray =
            (adbPublicKeyBase64(kp) + " " + KEY_COMMENT + "\u0000")
                .toByteArray(StandardCharsets.US_ASCII)

        /** Entero positivo a [size] bytes en little-endian (rellena con ceros). */
        private fun littleEndian(value: BigInteger, size: Int): ByteArray {
            val be = value.toByteArray()
            val out = ByteArray(size)
            var i = 0
            while (i < size && i < be.size) {
                out[i] = be[be.size - 1 - i]
                i++
            }
            return out
        }

        /**
         * Huella MD5 de la clave, en el mismo formato que muestra la TV en su
         * diálogo (MD5 del blob base64 decodificado, en mayúsculas y con dos
         * puntos). Así se pueden comparar de un vistazo.
         */
        @JvmStatic
        fun fingerprint(kp: KeyPair): String = try {
            val raw = Base64.getDecoder().decode(adbPublicKeyBase64(kp))
            MessageDigest.getInstance("MD5").digest(raw)
                .joinToString(":") { "%02X".format(it.toInt() and 0xff) }
        } catch (_: Exception) {
            "?"
        }

        private fun readAll(file: File): String = FileInputStream(file).use { fis ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            while (true) {
                val r = fis.read(chunk)
                if (r <= 0) break
                out.write(chunk, 0, r)
            }
            out.toString("UTF-8")
        }

        private fun writeAll(file: File, text: String) {
            FileOutputStream(file).use { out ->
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                // La clave debe sobrevivir a un cierre brusco justo tras crearla.
                runCatching { out.fd.sync() }
            }
        }
    }
}
