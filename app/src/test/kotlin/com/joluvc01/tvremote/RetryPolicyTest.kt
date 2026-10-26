package com.joluvc01.tvremote

import com.joluvc01.tvremote.adb.isRetryableConnectionError
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun `un timeout no se reintenta porque el comando pudo ejecutarse`() {
        assertFalse(isRetryableConnectionError(SocketTimeoutException("timeout")))
    }

    @Test
    fun `los fallos de socket si se reintentan`() {
        assertTrue(isRetryableConnectionError(SocketException("broken pipe")))
        assertTrue(isRetryableConnectionError(EOFException("la TV cerró la conexión")))
        assertTrue(isRetryableConnectionError(UnknownHostException("192.168.1.17")))
        assertTrue(isRetryableConnectionError(IOException("sin conexión")))
        assertTrue(isRetryableConnectionError(IOException("la TV cerró la conexión")))
    }

    @Test
    fun `los errores de protocolo no se reintentan`() {
        assertFalse(isRetryableConnectionError(IOException("cabecera ADB corrupta")))
        assertFalse(isRetryableConnectionError(IllegalStateException("otro error")))
    }
}
