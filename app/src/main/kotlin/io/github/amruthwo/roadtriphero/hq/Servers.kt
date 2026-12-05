// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.ClientLog
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.GameAction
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
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread

private const val TAG = "RTH-HQ"

/** A bidirectional stream of protocol lines: a plain TCP socket (app) or a WebSocket (browser). */
interface Transport {
    val remoteAddress: String?
    /** Next message text, or null when the peer closed. */
    fun receive(): String?
    fun send(text: String)
    fun close()
}

/** The Android app's transport: one JSON message per line over TCP. */
class LineTransport(private val socket: Socket) : Transport {
    private val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
    private val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
    override val remoteAddress: String? = socket.inetAddress?.hostAddress
    override fun receive(): String? = reader.readLine()
    override fun send(text: String) = synchronized(writer) { writer.write(text); writer.write("\n"); writer.flush() }
    override fun close() { runCatching { socket.close() } }
}

/** Minimal RFC 6455 WebSocket (server side, text frames) for the browser player. */
class WebSocketTransport(private val socket: Socket, private val input: InputStream) : Transport {
    private val out: OutputStream = socket.getOutputStream()
    override val remoteAddress: String? = socket.inetAddress?.hostAddress

    override fun receive(): String? {
        val message = ByteArrayOutputStream()
        while (true) {
            val b0 = input.read()
            if (b0 < 0) return null
            val b1 = readByte()
            val fin = b0 and 0x80 != 0
            val opcode = b0 and 0x0f
            var len = (b1 and 0x7f).toLong()
            if (len == 126L) len = ((readByte() shl 8) or readByte()).toLong()
            else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or readByte().toLong() } }
            if (len > 1_000_000) return null
            val mask = if (b1 and 0x80 != 0) ByteArray(4) { readByte().toByte() } else null
            val payload = ByteArray(len.toInt())
            var off = 0
            while (off < payload.size) {
                val n = input.read(payload, off, payload.size - off)
                if (n < 0) throw EOFException()
                off += n
            }
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (opcode) {
                0x8 -> { runCatching { frame(0x8, ByteArray(0)) }; return null } // close
                0x9 -> frame(0xA, payload) // ping -> pong
                0xA -> {} // pong
                0x0, 0x1, 0x2 -> {
                    message.write(payload)
                    if (fin) return message.toString("UTF-8")
                }
            }
        }
    }

    private fun readByte(): Int {
        val b = input.read()
        if (b < 0) throw EOFException()
        return b
    }

    override fun send(text: String) = frame(0x1, text.toByteArray(Charsets.UTF_8))

    private fun frame(opcode: Int, payload: ByteArray) = synchronized(out) {
        out.write(0x80 or opcode)
        when {
            payload.size < 126 -> out.write(payload.size)
            payload.size < 65536 -> { out.write(126); out.write(payload.size shr 8); out.write(payload.size and 0xff) }
            else -> { out.write(127); for (i in 7 downTo 0) out.write(((payload.size.toLong() shr (8 * i)) and 0xff).toInt()) }
        }
        out.write(payload)
        out.flush()
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        fun acceptKey(key: String): String = Base64.encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key.trim() + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
            Base64.NO_WRAP,
        )
    }
}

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
                    thread(name = "rth-client", isDaemon = true) { ClientSession(LineTransport(socket)).run() }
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

class ClientSession(private val transport: Transport) {
    val remoteAddress: String? get() = transport.remoteAddress
    private var deviceId: String? = null

    // Each client gets its own sender thread: callers (often the main thread) never touch the network,
    // and one slow device can't hold up the others.
    private val outbox = java.util.concurrent.LinkedBlockingQueue<Pair<Msg, Long>>()
    @Volatile private var closed = false
    private val sender = thread(name = "rth-send", isDaemon = true) {
        try {
            while (!closed) {
                val (msg, queuedAt) = outbox.take()
                val startNs = System.nanoTime()
                transport.send(Wire.encode(msg))
                val waitedMs = (startNs - queuedAt) / 1_000_000
                val sendMs = (System.nanoTime() - startNs) / 1_000_000
                if (waitedMs > 300 || sendMs > 300) {
                    Log.i(TAG, "slow send to ${deviceId?.take(6)}: ${msg::class.simpleName} queued ${waitedMs} ms, write ${sendMs} ms, ${outbox.size} behind it")
                }
            }
        } catch (e: InterruptedException) {
            // closing
        } catch (e: Exception) {
            Log.i(TAG, "send to ${deviceId ?: remoteAddress} failed: $e")
            close()
        }
    }

    fun send(msg: Msg) {
        if (!closed) outbox.offer(msg to System.nanoTime())
    }

    fun close() {
        closed = true
        sender.interrupt()
        transport.close()
    }

    fun run() {
        try {
            while (true) {
                val line = transport.receive() ?: break
                val recvNs = Hq.now()
                when (val msg = Wire.decode(line)) {
                    is Ping -> send(Pong(msg.seq, msg.clientSendNs, recvNs, Hq.now()))
                    is Hello -> {
                        deviceId = msg.deviceId
                        val cfg = Hq.onHello(this, msg)
                        send(Welcome(hqName = Prefs.deviceName, hqVersionCode = BuildConfig.VERSION_CODE,
                            hqVersionName = BuildConfig.VERSION_NAME, config = cfg,
                            carWifi = CarWifi.activeCredentials().takeIf { msg.platform == "android" }))
                        send(Hq.catalogFor(msg.deviceId))
                        send(Hq.stateFor(msg.deviceId))
                        send(Trip.info.value)
                        send(Hq.game.value)
                        Hq.notice.value.takeIf { it.kind != io.github.amruthwo.roadtriphero.core.NoticeKind.NONE }?.let { send(it) }
                    }
                    is Status -> deviceId?.let { Hq.onStatus(it, msg) }
                    is Command -> deviceId?.let { Hq.onCommand(it, msg) }
                    is GameAction -> deviceId?.let { Hq.onGameAction(it, msg) }
                    is ClientLog -> Log.i("RTH-WEB", "${deviceId?.take(6)}: ${msg.text.take(300)}")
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
 * Minimal HTTP/1.1 server on the media port:
 *  - /media/{id}  video, with Range support (players need it for seeking)
 *  - /thumb/{id}  JPEG thumbnail
 *  - /apk         HQ's own APK, so tablets can update with no internet
 *  - /ws          WebSocket for the browser player
 *  - everything else: the browser player's files (app assets under web/)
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

    private val webVersion: String by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString() }.getOrDefault("0")
    }

    private enum class CachePolicy { LONG, REVALIDATE, NEVER }

    private class Source(
        val length: Long, val mime: String, val cache: CachePolicy = CachePolicy.REVALIDATE,
        val avgBytesPerSec: Long = 0, val open: () -> InputStream,
    )

    private fun bytesSource(bytes: ByteArray, mime: String, cache: CachePolicy = CachePolicy.NEVER) =
        Source(bytes.size.toLong(), mime, cache) { bytes.inputStream() }

    private val webTypes = mapOf(
        "html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8",
        "png" to "image/png", "svg" to "image/svg+xml", "webmanifest" to "application/manifest+json", "json" to "application/json",
    )

    private fun resolve(path: String): Source? {
        if (path == "/apk") {
            val f = File(context.applicationInfo.sourceDir)
            return Source(f.length(), "application/vnd.android.package-archive") { FileInputStream(f) }
        }
        if (path.startsWith("/thumb/")) {
            val item = Hq.libraryItem(path.removePrefix("/thumb/")) ?: return null
            val bmp = Library.thumbnail(context, item) ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            return bytesSource(out.toByteArray(), "image/jpeg", cache = CachePolicy.LONG)
        }
        if (path.startsWith("/media/")) {
            val item = Hq.libraryItem(path.removePrefix("/media/")) ?: return null
            val uri = Uri.parse(item.uri)
            val cr = context.contentResolver
            val len = cr.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return null
            if (len <= 0) return null
            val avgBytesPerSec = if (item.durationMs > 0) len * 1000 / item.durationMs else 0L
            return Source(len, cr.getType(uri) ?: "video/mp4", avgBytesPerSec = avgBytesPerSec) { cr.openInputStream(uri)!! }
        }
        // Browser player files. The page reloads itself when /version changes, i.e. after HQ updates.
        if (path == "/version") return bytesSource(webVersion.toByteArray(), "text/plain")
        val name = if (path == "/" || path.isEmpty()) "index.html" else path.removePrefix("/")
        if (name.contains("..")) return null
        var bytes = runCatching { context.assets.open("web/$name").use { it.readBytes() } }.getOrNull() ?: return null
        if (name == "index.html") bytes = String(bytes).replace("{{V}}", webVersion).toByteArray()
        return bytesSource(bytes, webTypes[name.substringAfterLast('.')] ?: "application/octet-stream")
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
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
            val out = socket.getOutputStream()

            if (path == "/ws" && headers["upgrade"].equals("websocket", ignoreCase = true)) {
                val key = headers["sec-websocket-key"] ?: return respond(out, "400 Bad Request")
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${WebSocketTransport.acceptKey(key)}\r\n\r\n").toByteArray(Charsets.US_ASCII))
                out.flush()
                socket.tcpNoDelay = true
                socket.soTimeout = 15_000
                ClientSession(WebSocketTransport(socket, input)).run()
                return
            }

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
                append(when (src.cache) {
                    CachePolicy.LONG -> "Cache-Control: max-age=86400\r\n"
                    CachePolicy.NEVER -> "Cache-Control: no-store\r\n" // web player files: always fresh
                    CachePolicy.REVALIDATE -> "Cache-Control: no-cache\r\n" // videos: iOS won't play no-store video
                })
                if (partial) append("Content-Range: bytes $start-$end/${src.length}\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.US_ASCII))
            if (method == "HEAD") return
            // Browsers (Safari especially) download the whole video as fast as the Wi-Fi allows, which
            // swamps the car network and delays everyone's sync messages. Pace them at 3x the video's
            // bitrate after a 20 s head start. The Android app buffers sensibly by itself.
            val isBrowser = headers["user-agent"]?.contains("Mozilla") == true
            val pace = if (isBrowser && src.avgBytesPerSec > 0) maxOf(src.avgBytesPerSec * 3, 400_000L) else 0L
            val burst = pace * 20
            val t0 = System.nanoTime()
            src.open().use { inp ->
                skipFully(inp, start)
                val buf = ByteArray(64 * 1024)
                var left = count
                var sent = 0L
                while (left > 0) {
                    val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    left -= n
                    sent += n
                    if (pace > 0 && sent > burst) {
                        val aheadMs = (sent - burst) * 1000 / pace - (System.nanoTime() - t0) / 1_000_000
                        if (aheadMs > 0) Thread.sleep(aheadMs)
                    }
                }
            }
            out.flush()
        } catch (e: Exception) {
            // Clients routinely abort range requests when seeking; not an error.
        } finally {
            runCatching { socket.close() }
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
