// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.os.SystemClock
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.CommandAction
import io.github.amruthwo.roadtriphero.core.ConfigUpdate
import io.github.amruthwo.roadtriphero.core.DeviceConfig
import io.github.amruthwo.roadtriphero.core.FriendlyNames
import io.github.amruthwo.roadtriphero.core.Hello
import io.github.amruthwo.roadtriphero.core.Msg
import io.github.amruthwo.roadtriphero.core.PlaybackState
import io.github.amruthwo.roadtriphero.core.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class DeviceEntry(
    val id: String,
    val config: DeviceConfig,
    val online: Boolean = false,
    val hello: Hello? = null,
    val status: Status? = null,
    val address: String? = null,
    val lastSeenMs: Long = 0,
)

/**
 * HQ's brain: the authoritative playback state, the library, and the connected devices.
 * Thread-safe; called from the UI and from client socket threads.
 */
object Hq {
    /** How far in the future a start is scheduled, so every device can be parked and ready. */
    private const val START_LEAD_MS = 1_500L
    /** A device that is still buffering this long after a start is "slow" and gets waited for. */
    private const val BUFFER_GRACE_MS = 2_500L

    private val lock = Any()
    private val sessions = ConcurrentHashMap<String, ClientSession>()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    private val _devices = MutableStateFlow<Map<String, DeviceEntry>>(emptyMap())
    val devices: StateFlow<Map<String, DeviceEntry>> = _devices

    private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
    val library: StateFlow<List<LibraryItem>> = _library

    val masterVolume = MutableStateFlow(0.7f)
    val hqPlaysAudio = MutableStateFlow(false)
    val hqAudioOffsetMs = MutableStateFlow(0)
    val waitForSlowest = MutableStateFlow(true)
    val showSyncStats = MutableStateFlow(false)

    private var loaded = false

    fun load(): Unit = synchronized(lock) {
        if (loaded) return
        loaded = true
        _library.value = Prefs.library
        _devices.value = Prefs.knownDevices.mapValues { (id, cfg) -> DeviceEntry(id, cfg) }
        masterVolume.value = Prefs.masterVolume
        hqPlaysAudio.value = Prefs.hqPlaysAudio
        hqAudioOffsetMs.value = Prefs.hqAudioOffsetMs
        waitForSlowest.value = Prefs.waitForSlowest
        showSyncStats.value = Prefs.showSyncStats
    }

    fun now(): Long = SystemClock.elapsedRealtimeNanos()
    fun position(): Long = _state.value.positionAt(now())

    // ---------------------------------------------------------------- playback

    private fun publish(transform: (PlaybackState) -> PlaybackState) {
        val s = synchronized(lock) {
            val cur = _state.value
            transform(cur).copy(epoch = cur.epoch + 1).also { _state.value = it }
        }
        broadcast(s)
    }

    fun select(item: LibraryItem, startMs: Long = 0, autoplay: Boolean = true) = publish {
        PlaybackState(
            media = item.toMediaInfo(),
            playing = autoplay,
            anchorServerNs = now() + if (autoplay) START_LEAD_MS * 1_000_000 + 1_000_000_000 else 0,
            anchorPositionMs = startMs,
        )
    }

    fun play() = publish { s ->
        val media = s.media ?: return@publish s
        val pos = s.positionAt(now()).let { if (media.durationMs > 0 && it >= media.durationMs - 500) 0 else it }
        s.copy(playing = true, anchorServerNs = now() + START_LEAD_MS * 1_000_000, anchorPositionMs = pos, waitingFor = emptyList())
    }

    fun pause(waitingFor: List<String> = emptyList()) = publish { s ->
        s.copy(playing = false, anchorServerNs = now(), anchorPositionMs = s.positionAt(now()), waitingFor = waitingFor)
    }

    fun togglePlay() = if (_state.value.playing) pause() else play()

    fun seek(positionMs: Long) = publish { s ->
        val dur = s.media?.durationMs ?: 0
        val pos = positionMs.coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
        if (s.playing) s.copy(anchorServerNs = now() + START_LEAD_MS * 1_000_000, anchorPositionMs = pos)
        else s.copy(anchorServerNs = now(), anchorPositionMs = pos)
    }

    fun skipBy(deltaMs: Long) = seek(position() + deltaMs)

    fun next() {
        val lib = _library.value
        val i = lib.indexOfFirst { it.id == _state.value.media?.id }
        if (i >= 0 && i + 1 < lib.size) select(lib[i + 1]) else pause()
    }

    fun previous() {
        if (position() > 5_000) { seek(0); return }
        val lib = _library.value
        val i = lib.indexOfFirst { it.id == _state.value.media?.id }
        if (i > 0) select(lib[i - 1]) else seek(0)
    }

    /** Called ~4x/second by HqService: handles end-of-video and resuming after waiting. */
    fun tick() {
        val s = _state.value
        val media = s.media ?: return
        if (s.playing && media.durationMs > 0 && s.positionAt(now()) >= media.durationMs) {
            next()
            return
        }
        if (!s.playing && s.waitingFor.isNotEmpty()) {
            val devs = _devices.value
            val stillWaiting = s.waitingFor.filter { id -> devs[id]?.let { it.online && it.status?.buffering == true } == true }
            if (stillWaiting.isEmpty()) play()
        }
    }

    // ---------------------------------------------------------------- library

    fun addToLibrary(items: List<LibraryItem>) {
        _library.update { cur -> cur + items.filter { n -> cur.none { it.id == n.id } } }
        Prefs.library = _library.value
    }

    fun removeFromLibrary(id: String) {
        _library.update { cur -> cur.filterNot { it.id == id } }
        Prefs.library = _library.value
    }

    fun libraryItem(id: String): LibraryItem? = _library.value.firstOrNull { it.id == id }

    // ---------------------------------------------------------------- devices

    fun onHello(session: ClientSession, hello: Hello): DeviceConfig {
        val entry = _devices.value[hello.deviceId]
        val config = entry?.config ?: DeviceConfig(name = hello.name.ifBlank { FriendlyNames.forId(hello.deviceId) })
        sessions.put(hello.deviceId, session)?.takeIf { it !== session }?.close()
        _devices.update {
            it + (hello.deviceId to DeviceEntry(
                id = hello.deviceId, config = config, online = true, hello = hello,
                status = entry?.status, address = session.remoteAddress, lastSeenMs = System.currentTimeMillis(),
            ))
        }
        persistDevices()
        return effective(config)
    }

    fun onDisconnect(deviceId: String, session: ClientSession) {
        if (!sessions.remove(deviceId, session)) return
        _devices.update { m -> m[deviceId]?.let { m + (deviceId to it.copy(online = false)) } ?: m }
    }

    fun onStatus(deviceId: String, status: Status) {
        _devices.update { m ->
            m[deviceId]?.let { m + (deviceId to it.copy(status = status, lastSeenMs = System.currentTimeMillis())) } ?: m
        }
        val s = _state.value
        if (waitForSlowest.value && s.playing && status.buffering &&
            (now() - s.anchorServerNs) / 1_000_000 > BUFFER_GRACE_MS
        ) {
            pause(waitingFor = listOf(deviceId))
        }
    }

    fun onCommand(deviceId: String, cmd: Command) {
        val role = _devices.value[deviceId]?.config?.role ?: return
        if (!role.allows(cmd.action)) return
        when (cmd.action) {
            CommandAction.PLAY -> play()
            CommandAction.PAUSE -> pause()
            CommandAction.SEEK -> cmd.positionMs?.let { seek(it) }
            CommandAction.NEXT -> next()
            CommandAction.PREVIOUS -> previous()
            CommandAction.SELECT -> cmd.mediaId?.let(::libraryItem)?.let { select(it) }
        }
    }

    fun updateDevice(deviceId: String, transform: (DeviceConfig) -> DeviceConfig) {
        var newCfg: DeviceConfig? = null
        _devices.update { m ->
            val e = m[deviceId] ?: return@update m
            val cfg = transform(e.config).also { newCfg = it }
            m + (deviceId to e.copy(config = cfg))
        }
        persistDevices()
        newCfg?.let { sessions[deviceId]?.send(ConfigUpdate(effective(it))) }
    }

    fun forgetDevice(deviceId: String) {
        sessions.remove(deviceId)?.close()
        _devices.update { it - deviceId }
        persistDevices()
    }

    /** Re-sends every device its config, after a global setting (master volume, stats) changes. */
    fun pushAllConfigs() {
        Prefs.masterVolume = masterVolume.value
        Prefs.showSyncStats = showSyncStats.value
        Prefs.waitForSlowest = waitForSlowest.value
        Prefs.hqPlaysAudio = hqPlaysAudio.value
        Prefs.hqAudioOffsetMs = hqAudioOffsetMs.value
        for ((id, session) in sessions) {
            _devices.value[id]?.let { session.send(ConfigUpdate(effective(it.config))) }
        }
    }

    private fun effective(cfg: DeviceConfig) =
        cfg.copy(volume = cfg.volume * masterVolume.value, showSyncStats = showSyncStats.value)

    private fun persistDevices() {
        Prefs.knownDevices = _devices.value.mapValues { it.value.config }
    }

    private fun broadcast(msg: Msg) {
        for (s in sessions.values) s.send(msg)
    }

    fun disconnectAll() {
        sessions.values.forEach { it.close() }
        sessions.clear()
        _devices.update { m -> m.mapValues { it.value.copy(online = false) } }
    }
}
