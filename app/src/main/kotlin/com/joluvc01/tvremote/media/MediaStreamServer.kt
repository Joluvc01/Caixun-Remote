package com.joluvc01.tvremote.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servidor HTTP mínimo para que la TV reproduzca archivos del móvil sin copiarlos.
 *
 * Soporta GET/HEAD, `Range` (imprescindible para adelantar) y una URL opaca por
 * archivo. Se enlaza a todas las interfaces y usa un hilo por conexión.
 */
class MediaStreamServer(
    private val context: Context,
    requestedPort: Int,
) : Closeable {

    private val server: ServerSocket = try {
        ServerSocket(requestedPort)
    } catch (_: IOException) {
        ServerSocket(0)
    }

    val port: Int = server.localPort

    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "media-http").apply { isDaemon = true }
    }
    private val tokens = ConcurrentHashMap<String, MediaItem>()
    private val running = AtomicBoolean(true)

    private val acceptThread = Thread({ acceptLoop() }, "media-accept").apply {
        isDaemon = true
        start()
    }

    /** Publica un archivo y devuelve el token con el que la TV lo pedirá. */
    fun publish(item: MediaItem): String {
        val random = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val token = buildString(32) {
            random.forEach { byte -> append("%02x".format(byte.toInt() and 0xff)) }
        }
        tokens[token] = item
        // Solo la reproducción activa debe seguir accesible: los tokens
        // anteriores se acumulaban hasta cerrar el servidor.
        tokens.keys.filter { it != token }.forEach { tokens.remove(it) }
        return token
    }

    private fun acceptLoop() {
        while (running.get()) {
            try {
                val socket = server.accept()
                pool.execute { handle(socket) }
            } catch (e: IOException) {
                if (running.get()) Log.w(TAG, "accept: ${e.message}")
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 15_000
                val input = BufferedInputStream(s.getInputStream())
                val output = BufferedOutputStream(s.getOutputStream())

                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    respondText(output, "400 Bad Request", "Bad Request")
                    return
                }
                val method = parts[0].uppercase()
                val rawPath = parts[1]
                val path = rawPath.substringBefore('?')

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }

                if (path == "/health") {
                    respondText(output, "200 OK", "ok")
                    return
                }
                if (method != "GET" && method != "HEAD") {
                    respondText(output, "405 Method Not Allowed", "Method Not Allowed")
                    return
                }

                val token = if (path.startsWith("/m/")) {
                    path.removePrefix("/m/").substringBefore('/')
                } else {
                    ""
                }
                val item = tokens[token]
                if (item == null) {
                    respondText(output, "404 Not Found", "Not Found")
                    return
                }

                serve(item, method, headers["range"], output)
            } catch (e: IOException) {
                // El reproductor cierra la conexión al buscar o al terminar: es normal.
                Log.d(TAG, "conexión cerrada: ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "error sirviendo media: ${e.message}")
            }
        }
    }

    private fun serve(
        item: MediaItem,
        method: String,
        rangeHeader: String?,
        output: OutputStream,
    ) {
        // El tamaño puede faltar en la lista (proveedor sin SIZE): se consulta
        // aquí para no perder el Range y poder adelantar.
        val size = if (item.size > 0) item.size else resolveSize(item)
        val range = parseHttpRange(rangeHeader, size)
        val start = range.start
        val end = range.end
        val partial = range.partial

        if (range.invalid) {
            val body = "Range Not Satisfiable".toByteArray()
            val head = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                "Content-Range: bytes */$size\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            output.write(head.toByteArray(Charsets.US_ASCII))
            if (method != "HEAD") output.write(body)
            output.flush()
            return
        }

        val length = if (end >= 0) end - start + 1 else -1L
        val status = if (partial) "206 Partial Content" else "200 OK"

        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            append("Content-Type: ").append(item.mime).append("\r\n")
            if (length >= 0) {
                append("Content-Length: ").append(length).append("\r\n")
                if (partial) {
                    append("Content-Range: bytes ").append(start).append('-').append(end)
                        .append('/').append(size).append("\r\n")
                }
            }
            append("Accept-Ranges: bytes\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        if (method != "HEAD") {
            copyBody(item, start, length, output)
        }
        output.flush()
    }

    /** Tamaño real del archivo cuando [MediaItem.size] no lo conoce. */
    private fun resolveSize(item: MediaItem): Long {
        val uri = Uri.parse(item.uri)
        val asset = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")
        }.getOrNull()
        asset?.use { if (it.length > 0) return it.length }

        val pfd = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()
        pfd?.use { if (it.statSize > 0) return it.statSize }

        return -1L
    }

    private fun copyBody(item: MediaItem, start: Long, length: Long, output: OutputStream) {
        val pfd = context.contentResolver.openFileDescriptor(Uri.parse(item.uri), "r")
            ?: throw IOException("no se pudo abrir ${item.name}")

        // AutoCloseInputStream cierra también el ParcelFileDescriptor: cerrar los
        // dos por separado podría cerrar un fd reutilizado por otro hilo.
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { fis ->
            if (start > 0) {
                try {
                    fis.channel.position(start)
                } catch (_: Exception) {
                    skipFully(fis, start)
                }
            }
            val buffer = ByteArray(64 * 1024)
            var remaining = length
            while (remaining != 0L) {
                val want = if (remaining > 0) minOf(buffer.size.toLong(), remaining).toInt() else buffer.size
                val read = fis.read(buffer, 0, want)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (remaining > 0) remaining -= read
            }
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped > 0) {
                left -= skipped
            } else if (input.read() < 0) {
                return
            } else {
                left--
            }
        }
    }

    private fun respondText(output: OutputStream, status: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("US-ASCII")
            if (b == '\n'.code) return out.toString("US-ASCII").removeSuffix("\r")
            if (out.size() >= 8192) return null
            out.write(b)
        }
    }

    override fun close() {
        if (!running.compareAndSet(true, false)) return
        runCatching { server.close() }
        pool.shutdownNow()
        tokens.clear()
        acceptThread.interrupt()
    }

    private companion object {
        const val TAG = "MediaServer"
    }
}
