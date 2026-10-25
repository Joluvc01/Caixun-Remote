package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.AdbClient
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Valida el protocolo ADB contra un adbd simulado, sin necesidad de la TV. */
class AdbProtocolTest {

    @Test
    fun `handshake con desplazamiento de la TV y ejecucion shell`() {
        FakeAdbd(authOffset = 1, output = "hola\n".toByteArray()).use { fake ->
            val client = AdbClient("127.0.0.1", fake.port, KEY)
            try {
                client.connect(5_000)
                assertTrue(client.isConnected())
                assertEquals("hola\n", String(client.exec("echo hola", 5_000), Charsets.UTF_8))
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun `handshake con desplazamiento estandar de AOSP`() {
        FakeAdbd(authOffset = 0, output = "ok".toByteArray()).use { fake ->
            val client = AdbClient("127.0.0.1", fake.port, KEY)
            try {
                client.connect(5_000)
                assertEquals("ok", String(client.exec("getprop", 5_000), Charsets.UTF_8))
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun `acepta mensajes con crc cero como el adbd moderno`() {
        FakeAdbd(authOffset = 1, output = "ok".toByteArray(), zeroCrc = true).use { fake ->
            val client = AdbClient("127.0.0.1", fake.port, KEY)
            try {
                client.connect(5_000)
                assertEquals("ok", String(client.exec("echo", 5_000), Charsets.UTF_8))
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun `rechaza una cabecera con magic invalido`() {
        FakeAdbd(authOffset = 1, output = ByteArray(0), corruptMagic = true).use { fake ->
            val client = AdbClient("127.0.0.1", fake.port, KEY)
            try {
                val error = assertThrows(IOException::class.java) { client.connect(5_000) }
                assertTrue(error.message.orEmpty().contains("magic"))
            } finally {
                client.close()
            }
        }
    }

    private class FakeAdbd(
        private val authOffset: Int,
        private val output: ByteArray,
        private val corruptMagic: Boolean = false,
        private val zeroCrc: Boolean = false,
    ) : Closeable {

        private val server = ServerSocket(0)
        val port: Int = server.localPort
        private var failure: Throwable? = null
        private val thread = Thread({ run() }, "fake-adbd").apply {
            isDaemon = true
            start()
        }

        private fun run() {
            try {
                server.accept().use { socket ->
                    socket.tcpNoDelay = true
                    val input = socket.getInputStream()
                    val sink = socket.getOutputStream()
                    var signatureSeen = false

                    while (true) {
                        val message = read(input) ?: break
                        when (message.command) {
                            CMD_CNXN -> send(
                                sink, CMD_AUTH, authOffset, 0,
                                ByteArray(20) { it.toByte() },
                            )
                            CMD_AUTH -> {
                                if (!signatureSeen) {
                                    check(message.arg0 == authOffset + 1) {
                                        "firma con arg0=${message.arg0}, esperaba ${authOffset + 1}"
                                    }
                                    check(message.payload.size == 256) {
                                        "firma de ${message.payload.size} B, esperaba 256"
                                    }
                                    signatureSeen = true
                                    if (corruptMagic) {
                                        send(
                                            sink, CMD_AUTH, authOffset, 0, ByteArray(0),
                                            badMagic = true,
                                        )
                                    } else {
                                        send(
                                            sink, CMD_CNXN, 0, 4096,
                                            "device::ro.product.model=FakeTV;\u0000".toByteArray(),
                                        )
                                    }
                                }
                            }
                            CMD_OPEN -> {
                                val localId = message.arg0
                                val remoteId = 7
                                send(sink, CMD_OKAY, remoteId, localId, ByteArray(0))
                                send(sink, CMD_WRTE, remoteId, localId, output)
                                send(sink, CMD_CLSE, remoteId, localId, ByteArray(0))
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                failure = e
            }
        }

        override fun close() {
            runCatching { server.close() }
            thread.join(2_000)
            failure?.let { error ->
                if (error !is SocketException) throw AssertionError("fallo del adbd falso", error)
            }
        }

        private fun read(input: InputStream): Message? {
            val header = ByteArray(24)
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read < 0) return null
                offset += read
            }
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val length = buffer.int
            buffer.int
            buffer.int
            val payload = ByteArray(length)
            offset = 0
            while (offset < length) {
                val read = input.read(payload, offset, length - offset)
                if (read < 0) return null
                offset += read
            }
            return Message(command, arg0, arg1, payload)
        }

        private fun send(
            output: OutputStream,
            command: Int,
            arg0: Int,
            arg1: Int,
            payload: ByteArray,
            badMagic: Boolean = false,
        ) {
            val crc = if (zeroCrc) 0 else CRC32().apply { update(payload) }.value.toInt()
            val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command)
                .putInt(arg0)
                .putInt(arg1)
                .putInt(payload.size)
                .putInt(crc)
                .putInt(if (badMagic) 0 else command xor -1)
                .array()
            output.write(header)
            output.write(payload)
            output.flush()
        }

        private data class Message(
            val command: Int,
            val arg0: Int,
            val arg1: Int,
            val payload: ByteArray,
        )
    }

    private companion object {
        const val CMD_CNXN = 0x4e584e43
        const val CMD_AUTH = 0x48545541
        const val CMD_OPEN = 0x4e45504f
        const val CMD_OKAY = 0x59414b4f
        const val CMD_CLSE = 0x45534c43
        const val CMD_WRTE = 0x45545257

        val KEY: KeyPair by lazy {
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        }
    }
}
