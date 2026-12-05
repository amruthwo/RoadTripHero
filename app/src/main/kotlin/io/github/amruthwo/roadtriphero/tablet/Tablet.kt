// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.tablet

import android.content.Context
import android.content.res.Resources
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.Catalog
import io.github.amruthwo.roadtriphero.core.ClockSync
import io.github.amruthwo.roadtriphero.core.ConfigUpdate
import io.github.amruthwo.roadtriphero.core.DeviceConfig
import io.github.amruthwo.roadtriphero.core.Hello
import io.github.amruthwo.roadtriphero.core.Msg
import io.github.amruthwo.roadtriphero.core.Notice
import io.github.amruthwo.roadtriphero.core.PlaybackState
import io.github.amruthwo.roadtriphero.core.Ping
import io.github.amruthwo.roadtriphero.core.Pong
import io.github.amruthwo.roadtriphero.core.Ports
import io.github.amruthwo.roadtriphero.core.Status
import io.github.amruthwo.roadtriphero.core.TripInfo
import io.github.amruthwo.roadtriphero.core.GameState
import io.github.amruthwo.roadtriphero.core.Welcome
import io.github.amruthwo.roadtriphero.core.Wire
import io.github.amruthwo.roadtriphero.util.Net
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.coroutines.resume

private const val TAG = "RTH-Tablet"

/**
 * The tablet's link to HQ: finds it, stays connected, keeps the clocks in sync,
 * and exposes HQ's playback state and this device's config.
 */
object Tablet {
    enum class Conn { SEARCHING, CONNECTED }

    private val _conn = MutableStateFlow(Conn.SEARCHING)
    val conn: StateFlow<Conn> = _conn

    private val _host = MutableStateFlow<String?>(null)
    val host: StateFlow<String?> = _host

    private val _state = MutableStateFlow(PlaybackState())
    /** What this screen plays: HQ's state, minus any video this screen isn't allowed to show. */
    val state: StateFlow<PlaybackState> = _state

    /** HQ's state as received. */
    @Volatile private var rawState = PlaybackState()

    private val _blocked = MutableStateFlow(false)
    /** True while the car's show is from a folder this screen isn't allowed to show. */
    val blocked: StateFlow<Boolean> = _blocked

    private val _notice = MutableStateFlow(Notice())
    /** Rest stop, quiet time or a message from HQ. */
    val notice: StateFlow<Notice> = _notice

    private fun applyState() {
        val s = rawState
        val media = s.media
        val blocked = media != null && !_config.value.allows(media.folder)
        _blocked.value = blocked
        _state.value = if (blocked) s.copy(media = null, playing = false) else s
    }

    private val _config = MutableStateFlow(DeviceConfig(name = ""))
    val config: StateFlow<DeviceConfig> = _config

    private val _catalog = MutableStateFlow(Catalog())
    val catalog: StateFlow<Catalog> = _catalog

    private val _game = MutableStateFlow(GameState())
    val game: StateFlow<GameState> = _game

    private val _trip = MutableStateFlow(TripInfo())

    /** "Are we there yet?" as HQ last reported it, and when (elapsedRealtime) it arrived. */

    val trip: StateFlow<TripInfo> = _trip

    @Volatile var tripReceivedAt = 0L

        private set

    private val _welcome = MutableStateFlow<Welcome?>(null)
    val welcome: StateFlow<Welcome?> = _welcome

    val clock = ClockSync()

    /** Filled in by the player; sent to HQ once a second. */
    @Volatile var statusProvider: (() -> Status?)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var socket: Socket? = null
    /** Outgoing messages, built at write time (so ping timestamps are as late as possible). */
    @Volatile private var outbox: Channel<() -> Msg>? = null

    /** HQ's clock, or null when it can't be trusted. Null also while disconnected, so playback pauses
     *  instead of running on from the buffer when HQ goes away. */
    fun serverNowOrNull(): Long? =
        if (clock.isReady && _conn.value == Conn.CONNECTED) clock.toServer(SystemClock.elapsedRealtimeNanos()) else null

    fun thumbUrl(mediaId: String): String? = mediaBaseUrl()?.let { "$it/thumb/$mediaId" }

    fun mediaBaseUrl(): String? = _host.value?.takeIf { _conn.value == Conn.CONNECTED }?.let { "http://$it:${Ports.MEDIA}" }

    fun start(context: Context) {
        if (job?.isActive == true) return
        if (_config.value.name.isEmpty()) _config.value = DeviceConfig(name = Prefs.deviceName)
        val app = context.applicationContext
        job = scope.launch {
            var backoff = 500L
            while (isActive) {
                val s = connect(app)
                if (s != null) {
                    backoff = 500L
                    runSession(app, s)
                } else {
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(4_000)
                }
            }
        }
    }

    /** Drop the current connection and search again (e.g. after the manual HQ address changes). */
    fun reconnect() = runCatching { socket?.close() }

    fun send(msg: Msg) = send { msg }

    private fun send(build: () -> Msg) {
        outbox?.trySend(build)
    }

    private suspend fun connect(context: Context): Socket? {
        val candidates = listOfNotNull(Prefs.manualHqHost, Prefs.lastHqHost, Net.wifiGateway(context)).distinct()
        for (host in candidates) tryConnect(host)?.let { return it }
        val found = discoverNsd(context) ?: return null
        return tryConnect(found)
    }

    private fun tryConnect(host: String): Socket? = try {
        Socket().apply {
            tcpNoDelay = true
            connect(InetSocketAddress(host, Ports.CONTROL), 1_500)
            soTimeout = 15_000
        }
    } catch (e: Exception) {
        null
    }

    private suspend fun discoverNsd(context: Context): String? {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wm = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wm.createMulticastLock("rth:nsd").apply { setReferenceCounted(false); acquire() }
        try {
            return withTimeoutOrNull(6_000) {
                suspendCancellableCoroutine { cont ->
                    var resolving = false
                    val listener = object : NsdManager.DiscoveryListener {
                        override fun onDiscoveryStarted(serviceType: String) {}
                        override fun onDiscoveryStopped(serviceType: String) {}
                        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                        override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                            if (resolving) return
                            resolving = true
                            @Suppress("DEPRECATION")
                            nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { resolving = false }
                                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                    @Suppress("DEPRECATION")
                                    val h = serviceInfo.host?.hostAddress
                                    if (h != null && cont.isActive) cont.resume(h)
                                }
                            })
                        }
                    }
                    nsd.discoverServices(Ports.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
                    cont.invokeOnCancellation { runCatching { nsd.stopServiceDiscovery(listener) } }
                }
            }
        } catch (e: Exception) {
            return null
        } finally {
            lock.release()
        }
    }

    private suspend fun runSession(context: Context, s: Socket) {
        val host = s.inetAddress.hostAddress
        socket = s
        val w = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
        val box = Channel<() -> Msg>(Channel.UNLIMITED)
        outbox = box
        val writerJob = scope.launch {
            try {
                for (build in box) {
                    w.write(Wire.encode(build()))
                    w.write("\n")
                    w.flush()
                }
            } catch (e: Exception) {
                runCatching { s.close() }
            }
        }
        clock.reset()
        val dm = Resources.getSystem().displayMetrics
        send(
            Hello(
                deviceId = Prefs.deviceId, name = Prefs.deviceName,
                appVersionCode = BuildConfig.VERSION_CODE, appVersionName = BuildConfig.VERSION_NAME,
                sdkInt = Build.VERSION.SDK_INT, model = "${Build.MANUFACTURER} ${Build.MODEL}",
                screenWidthDp = (dm.widthPixels / dm.density).toInt(), screenHeightDp = (dm.heightPixels / dm.density).toInt(),
            )
        )
        val pinger = scope.launch {
            var seq = 0
            while (isActive) {
                val n = seq
                send { Ping(n, SystemClock.elapsedRealtimeNanos()) }
                delay(if (seq < 20) 100 else 1_000)
                seq++
            }
        }
        val reporter = scope.launch {
            while (isActive) {
                delay(1_000)
                statusProvider?.invoke()?.let { send(it) }
            }
        }
        try {
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            var lastEpoch = -1L
            while (true) {
                val line = reader.readLine() ?: break
                val t3 = SystemClock.elapsedRealtimeNanos()
                when (val msg = Wire.decode(line)) {
                    is Pong -> clock.addSample(msg.clientSendNs, msg.serverRecvNs, msg.serverSendNs, t3)
                    is PlaybackState -> if (msg.epoch > lastEpoch) {
                        lastEpoch = msg.epoch
                        rawState = msg
                        applyState()
                    }
                    is Notice -> _notice.value = msg
                    is Catalog -> _catalog.value = msg
                    is GameState -> _game.value = msg
                    is TripInfo -> { tripReceivedAt = SystemClock.elapsedRealtime(); _trip.value = msg }
                    is Welcome -> {
                        _welcome.value = msg
                        msg.carWifi?.let { CarWifiJoin.remember(context, it) }
                        _config.value = msg.config
                        _notice.value = Notice()
                        applyState()
                        Prefs.lastHqHost = host
                        _host.value = host
                        _conn.value = Conn.CONNECTED
                    }
                    is ConfigUpdate -> {
                        _config.value = msg.config
                        applyState()
                        if (msg.config.name.isNotBlank()) Prefs.deviceName = msg.config.name
                    }
                    else -> {}
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "connection lost: $e")
        } finally {
            pinger.cancel()
            reporter.cancel()
            outbox = null
            box.close()
            writerJob.cancel()
            socket = null
            runCatching { s.close() }
            _conn.value = Conn.SEARCHING
            // Keep the last state so the screen doesn't flash; the player pauses without a clock.
        }
    }
}
