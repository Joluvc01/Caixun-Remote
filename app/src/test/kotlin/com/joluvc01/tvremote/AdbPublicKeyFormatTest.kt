package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.AdbClient
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La TV guarda en `adb_keys` exactamente lo que recibe en `AUTH
 * RSAPUBLICKEY`. Si no es base64 válido, en la siguiente conexión no puede
 * leerlo y vuelve a pedir autorización. Por eso el formato es crítico.
 */
class AdbPublicKeyFormatTest {

    private val keyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val rsa = keyPair.public as RSAPublicKey

    @Test
    fun `usa la estructura RSAPublicKey que guarda adbd`() {
        val base64 = AdbClient.adbPublicKeyBase64(keyPair)
        assertTrue(base64.startsWith("QAAAA")) // len = 64 palabras en little-endian
        assertFalse(base64.startsWith("MII")) // no es el DER X.509

        val raw = Base64.getDecoder().decode(base64)
        assertEquals(524, raw.size)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, bb.int)
        val n0inv = bb.int.toLong() and 0xffffffffL
        val n = ByteArray(256).also { bb.get(it) }
        val rr = ByteArray(256).also { bb.get(it) }
        assertEquals(65537, bb.int)

        assertEquals(rsa.modulus, BigInteger(1, n.reversedArray()))

        val n0 = (0 until 4).fold(0L) { acc, i ->
            acc or ((n[i].toLong() and 0xffL) shl (8 * i))
        }
        val mod = BigInteger.ONE.shiftLeft(32)
        val expectedN0inv = BigInteger.valueOf(n0).modInverse(mod).negate().mod(mod).toLong()
        assertEquals(expectedN0inv, n0inv)

        assertEquals(
            BigInteger.ONE.shiftLeft(4096).mod(rsa.modulus),
            BigInteger(1, rr.reversedArray()),
        )
    }

    @Test
    fun `la huella es el md5 del blob igual que en el dialogo de la TV`() {
        val raw = Base64.getDecoder().decode(AdbClient.adbPublicKeyBase64(keyPair))
        val expected = MessageDigest.getInstance("MD5").digest(raw)
            .joinToString(":") { "%02X".format(it.toInt() and 0xff) }
        assertEquals(expected, AdbClient.fingerprint(keyPair))
        assertEquals(AdbClient.fingerprint(keyPair), AdbClient.fingerprint(keyPair))
    }

    @Test
    fun `el payload lleva comentario estable y NUL final`() {
        val payload = String(AdbClient.adbPublicKeyPayload(keyPair), StandardCharsets.US_ASCII)
        assertTrue(payload.endsWith(" caixun-remote@android\u0000"))
        assertEquals(0, payload.last().toInt())
    }
}
