// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.Hello
import io.github.amruthwo.roadtriphero.core.Msg
import io.github.amruthwo.roadtriphero.core.Ping
import io.github.amruthwo.roadtriphero.core.Pong
import io.github.amruthwo.roadtriphero.core.Ports
import io.github.amruthwo.roadtriphero.core.Status
import io.github.amruthwo.roadtriphero.core.Welcome
import io.github.amruthwo.roadtriphero.core.Wire
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

private const val TAG = "RTH-HQ"

/** Accepts tablets on the control port. One thread per tablet; a car has a handful. */
class ControlServer {
    @Volatile private var server: ServerSocket? = null

    fun start() {
        thread(name = "rth-control", isDaemon = true) {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Ports.CONTROL)) }
                server = ss
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    socket.tcpNoDelay = true
                    socket.soTimeout = 15_000 // tablets ping every second; silence means gone
                    thread(name = "rth-client", isDaemon = true) { ClientSession(socket).run() }
                }
            } catch (e: Exception) {
                Log.i(TAG, "control server stopped: $e")
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        Hq.disconnectAll()
    }
}

class ClientSession(private val socket: Socket) {
    private val out = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
    val remoteAddress: String? = socket.inetAddress?.hostAddress
    private var deviceId: String? = null

    fun send(msg: Msg) {
        val line = Wire.encode(msg)
        try {
            synchronized(out) {
                out.write(line)
                out.write("\n")
                out.flush()
            }
        } catch (e: Exception) {
            close()
        }
    }

    fun close() = runCatching { socket.close() }

    fun run() {
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            while (true) {
                val line = reader.readLine() ?: break
                val recvNs = Hq.now()
                when (val msg = Wire.decode(line)) {
                    is Ping -> send(Pong(msg.seq, msg.clientSendNs, recvNs, Hq.now()))
                    is Hello -> {
                        deviceId = msg.deviceId
                        val cfg = Hq.onHello(this, msg)
                        send(Welcome(hqName = Prefs.deviceName, hqVersionCode = BuildConfig.VERSION_CODE,
                            hqVersionName = BuildConfig.VERSION_NAME, config = cfg, carWifi = CarWifi.activeCredentials()))
                        send(Hq.catalog.value)
                        send(Hq.state.value)
                    }
                    is Status -> deviceId?.let { Hq.onStatus(it, msg) }
                    is Command -> deviceId?.let { Hq.onCommand(it, msg) }
                    else -> {}
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "client ${deviceId ?: remoteAddress} dropped: $e")
        } finally {
            close()
            deviceId?.let { Hq.onDisconnect(it, this) }
        }
    }
}

/**
 * Minimal HTTP/1.1 file server for video (with Range support, which ExoPlayer needs for seeking)
 * and for HQ's own APK, so tablets can update from the phone with no internet.
 */
class MediaServer(private val context: Context) {
    @Volatile private var server: ServerSocket? = null

    fun start() {
        thread(name = "rth-media", isDaemon = true) {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Ports.MEDIA)) }
                server = ss
                while (!ss.isClosed) {
                    val socket = ss.accept()
                    thread(name = "rth-http", isDaemon = true) { handle(socket) }
                }
            } catch (e: Exception) {
                Log.i(TAG, "media server stopped: $e")
            }
        }
    }

    fun stop() = runCatching { server?.close() }

    private class Source(val length: Long, val mime: String, val open: () -> InputStream)

    private fun bytesSource(bytes: ByteArray, mime: String) = Source(bytes.size.toLong(), mime) { bytes.inputStream() }

    private fun resolve(path: String): Source? {
        if (path == "/apk") {
            val f = File(context.applicationInfo.sourceDir)
            return Source(f.length(), "application/vnd.android.package-archive") { FileInputStream(f) }
        }
        if (path.startsWith("/thumb/")) {
            val item = Hq.libraryItem(path.removePrefix("/thumb/")) ?: return null
            val bmp = Library.thumbnail(context, item) ?: return null
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            return bytesSource(out.toByteArray(), "image/jpeg")
        }
        if (path.startsWith("/media/")) {
            val item = Hq.libraryItem(path.removePrefix("/media/")) ?: return null
            val uri = Uri.parse(item.uri)
            val cr = context.contentResolver
            val len = cr.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return null
            if (len <= 0) return null
            return Source(len, cr.getType(uri) ?: "video/mp4") { cr.openInputStream(uri)!! }
        }
        return null
    }

    private fun handle(socket: Socket): Unit = socket.use { s ->
        try {
            s.soTimeout = 30_000
            val input = s.getInputStream()
            val requestLine = readLine(input) ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val h = readLine(input) ?: break
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0) ?: return
            val path = parts.getOrNull(1)?.substringBefore('?') ?: return
            val out = s.getOutputStream()
            if (method != "GET" && method != "HEAD") return respond(out, "405 Method Not Allowed")
            val src = resolve(path) ?: return respond(out, "404 Not Found")

            var start = 0L
            var end = src.length - 1
            val range = headers["range"]
            val partial = range != null && range.startsWith("bytes=")
            if (partial) {
                val spec = range!!.removePrefix("bytes=").substringBefore(',')
                val a = spec.substringBefore('-')
                val b = spec.substringAfter('-')
                if (a.isEmpty()) {
                    start = (src.length - (b.toLongOrNull() ?: 0)).coerceAtLeast(0)
                } else {
                    start = a.toLongOrNull() ?: 0
                    b.toLongOrNull()?.let { end = minOf(it, src.length - 1) }
                }
                if (start >= src.length || start > end) {
                    return respond(out, "416 Range Not Satisfiable", "Content-Range: bytes */${src.length}\r\n")
                }
            }
            val count = end - start + 1
            val head = buildString {
                append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${src.mime}\r\n")
                append("Content-Length: $count\r\n")
                append("Accept-Ranges: bytes\r\n")
                if (partial) append("Content-Range: bytes $start-$end/${src.length}\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.US_ASCII))
            if (method == "HEAD") return
            src.open().use { inp ->
                skipFully(inp, start)
                val buf = ByteArray(64 * 1024)
                var left = count
                while (left > 0) {
                    val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
            out.flush()
        } catch (e: Exception) {
            // Clients routinely abort range requests when seeking; not an error.
        }
    }

    private fun skipFully(inp: InputStream, n: Long) {
        if (inp is FileInputStream) { inp.channel.position(n); return }
        var left = n
        while (left > 0) {
            val k = inp.skip(left)
            if (k <= 0) { if (inp.read() < 0) return; left-- } else left -= k
        }
    }

    private fun respond(out: OutputStream, status: String, extra: String = "") {
        out.write("HTTP/1.1 $status\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
    }
}
