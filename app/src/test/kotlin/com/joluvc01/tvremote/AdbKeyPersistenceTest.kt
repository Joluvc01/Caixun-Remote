package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.AdbClient
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbKeyPersistenceTest {

    @Test
    fun `la clave se recarga igual desde el disco`() {
        val dir = Files.createTempDirectory("claves-adb").toFile()
        try {
            val first = AdbClient.loadOrCreateKey(dir)
            val second = AdbClient.loadOrCreateKey(dir)

            assertEquals(AdbClient.fingerprint(first), AdbClient.fingerprint(second))
            assertArrayEquals(first.public.encoded, second.public.encoded)
            assertArrayEquals(first.private.encoded, second.private.encoded)
            assertTrue(File(dir, "adbkey").length() > 0)
            assertTrue(File(dir, "adbkey.pub").length() > 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `crea el directorio si no existe`() {
        val base = Files.createTempDirectory("claves-adb").toFile()
        val dir = File(base, "keys")
        try {
            val key = AdbClient.loadOrCreateKey(dir)
            assertTrue(dir.isDirectory)
            assertTrue(AdbClient.fingerprint(key).isNotBlank())
        } finally {
            base.deleteRecursively()
        }
    }
}
