// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.os.SystemClock
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.Bookmark
import io.github.amruthwo.roadtriphero.core.GamePhase
import io.github.amruthwo.roadtriphero.core.GameAction
import io.github.amruthwo.roadtriphero.core.GameState
import io.github.amruthwo.roadtriphero.core.GameEngine
import io.github.amruthwo.roadtriphero.core.Catalog
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.CommandAction
import io.github.amruthwo.roadtriphero.core.ConfigUpdate
import io.github.amruthwo.roadtriphero.core.DeviceConfig
import io.github.amruthwo.roadtriphero.core.Folders
import io.github.amruthwo.roadtriphero.core.FriendlyNames
import io.github.amruthwo.roadtriphero.core.NaturalOrder
import io.github.amruthwo.roadtriphero.core.Hello
import io.github.amruthwo.roadtriphero.core.Msg
import io.github.amruthwo.roadtriphero.core.PlaybackState
import io.github.amruthwo.roadtriphero.core.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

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
 * HQ's brain: the authoritative playback state, the library, playlist and bookmarks,
 * and the connected devices. Thread-safe; called from the UI and from client socket threads.
 */
object Hq {
    /** How far in the future a start is scheduled, so every device can be parked and ready. */
    private const val START_LEAD_MS = 1_500L
    /** Extra lead when switching videos: tablets must open the new file first. */
    private const val NEW_MEDIA_LEAD_MS = 1_000L
    /** A device that is still buffering this long after a start is "slow" and gets waited for. */
    private const val BUFFER_GRACE_MS = 2_500L
    private const val WAIT_COOLDOWN_NS = 30_000_000_000L
    private val lastWaitFor = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val lock = Any()
    private val sessions = ConcurrentHashMap<String, ClientSession>()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    private val _devices = MutableStateFlow<Map<String, DeviceEntry>>(emptyMap())
    val devices: StateFlow<Map<String, DeviceEntry>> = _devices

    private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
    val library: StateFlow<List<LibraryItem>> = _library

    private val _catalog = MutableStateFlow(Catalog())
    /** Library, playlist and bookmarks as sent to tablets. */
    val catalog: StateFlow<Catalog> = _catalog

    val masterVolume = MutableStateFlow(0.7f)
    val hqPlaysAudio = MutableStateFlow(false)
    val hqAudioOffsetMs = MutableStateFlow(0)
    val waitForSlowest = MutableStateFlow(true)
    val showSyncStats = MutableStateFlow(false)

    private var playlist = mutableListOf<String>()
    private var currentIndex = -1
    private var bookmarks = mutableListOf<Bookmark>()
    private var loaded = false
    private var lastSavedResume = Pair<String?, Long>(null, -1)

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
        val ids = _library.value.map { it.id }.toSet()
        playlist = Prefs.playlist.filter { it in ids }.toMutableList()
        currentIndex = Prefs.playlistIndex.takeIf { it in playlist.indices } ?: -1
        bookmarks = Prefs.bookmarks.filter { it.mediaId in ids }.toMutableList()
        // Pick up where we left off (e.g. after the phone restarted at a gas station), paused.
        val (resumeId, resumePos) = Prefs.resume
        libraryItem(resumeId)?.let { item ->
            _state.value = PlaybackState(media = item.toMediaInfo(), playing = false,
                anchorServerNs = now(), anchorPositionMs = resumePos)
        }
        rebuildCatalog()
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
        if (!s.playing) saveResume(force = true)
    }

    private fun start(item: LibraryItem, startMs: Long) = publish {
        PlaybackState(
            media = item.toMediaInfo(),
            playing = true,
            anchorServerNs = now() + (START_LEAD_MS + NEW_MEDIA_LEAD_MS) * 1_000_000,
            anchorPositionMs = startMs,
        )
    }

    /** Play a library item now. It goes into the playlist right after the current entry. */
    fun select(item: LibraryItem, startMs: Long = 0) {
        synchronized(lock) {
            val cur = playlist.getOrNull(currentIndex)
            if (cur == item.id) {
                // Already the current entry.
            } else {
                currentIndex = if (currentIndex in playlist.indices) currentIndex + 1 else playlist.size
                playlist.add(currentIndex, item.id)
            }
            rebuildCatalog()
        }
        start(item, startMs)
    }

    fun playIndex(index: Int) {
        val item = synchronized(lock) {
            val id = playlist.getOrNull(index) ?: return
            currentIndex = index
            rebuildCatalog()
            libraryItem(id)
        } ?: return
        start(item, 0)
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

    fun hasNext(): Boolean = synchronized(lock) { currentIndex + 1 in playlist.indices }

    fun next() {
        if (hasNext()) playIndex(currentIndex + 1) else pause()
    }

    fun previous() {
        if (position() > 5_000 || currentIndex <= 0) seek(0) else playIndex(currentIndex - 1)
    }

    /** Called ~4x/second by HqService: handles end-of-video and resuming after waiting. */
    fun tick() {
        gameTick()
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
        saveResume(force = false)
    }

    private fun saveResume(force: Boolean) {
        val s = _state.value
        val id = s.media?.id
        val pos = s.positionAt(now())
        if (force || id != lastSavedResume.first || abs(pos - lastSavedResume.second) > 10_000) {
            lastSavedResume = id to pos
            Prefs.resume = id to pos
        }
    }

    // ---------------------------------------------------------------- library & playlist

    private val libraryOrder = compareBy<LibraryItem, String>(NaturalOrder) { it.folder }.thenBy(NaturalOrder) { it.title }

    fun addToLibrary(items: List<LibraryItem>) {
        _library.update { cur -> (cur + items.filter { n -> cur.none { it.id == n.id } }).sortedWith(libraryOrder) }
        Prefs.library = _library.value
        synchronized(lock) { rebuildCatalog() }
    }

    fun removeFromLibrary(id: String) = removeIds(setOf(id))

    /** Removes a folder and everything under it from the library (the files stay on the phone). */
    fun removeFolder(path: String) {
        val ids = _library.value.filter { Folders.isInside(it.folder, path) }.map { it.id }.toSet()
        Prefs.libraryRoots = Prefs.libraryRoots.filterNot { Folders.isInside(it.name, path) }
        removeIds(ids)
    }

    private fun removeIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        _library.update { cur -> cur.filterNot { it.id in ids } }
        Prefs.library = _library.value
        synchronized(lock) {
            val cur = playlist.getOrNull(currentIndex)
            val removedBefore = playlist.take(currentIndex.coerceAtLeast(0)).count { it in ids }
            playlist.removeAll { it in ids }
            currentIndex = if (cur == null || cur in ids) -1 else currentIndex - removedBefore
            bookmarks.removeAll { it.mediaId in ids }
            rebuildCatalog()
        }
    }

    /** Adds every video in a folder (and its subfolders), in library order, to the end of Up next. */
    fun queueAddFolder(path: String) = synchronized(lock) {
        _library.value.filter { Folders.isInside(it.folder, path) }.forEach { playlist.add(it.id) }
        rebuildCatalog()
    }

    fun libraryItem(id: String?): LibraryItem? = id?.let { i -> _library.value.firstOrNull { it.id == i } }

    fun queueAdd(mediaId: String) = synchronized(lock) {
        if (libraryItem(mediaId) == null) return@synchronized
        playlist.add(mediaId)
        rebuildCatalog()
    }

    fun queueRemove(index: Int) = synchronized(lock) {
        if (index !in playlist.indices || index == currentIndex) return@synchronized
        playlist.removeAt(index)
        if (index < currentIndex) currentIndex--
        rebuildCatalog()
    }

    fun queueMove(from: Int, to: Int) = synchronized(lock) {
        if (from !in playlist.indices || to !in playlist.indices || from == to) return@synchronized
        val id = playlist.removeAt(from)
        playlist.add(to, id)
        currentIndex = when {
            currentIndex == from -> to
            from < currentIndex && to >= currentIndex -> currentIndex - 1
            from > currentIndex && to <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        rebuildCatalog()
    }

    fun clearUpNext() = synchronized(lock) {
        playlist = playlist.take(currentIndex + 1).toMutableList()
        rebuildCatalog()
    }

    // ---------------------------------------------------------------- bookmarks

    fun addBookmark(label: String? = null) {
        val s = _state.value
        val media = s.media ?: return
        val b = Bookmark(
            id = UUID.randomUUID().toString().take(8),
            mediaId = media.id, mediaTitle = media.title, positionMs = s.positionAt(now()),
            label = label?.takeIf { it.isNotBlank() } ?: ("Bookmark · " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())),
            createdAtMs = System.currentTimeMillis(),
        )
        synchronized(lock) {
            bookmarks.add(0, b)
            rebuildCatalog()
        }
    }

    fun goToBookmark(id: String) {
        val b = synchronized(lock) { bookmarks.firstOrNull { it.id == id } } ?: return
        if (_state.value.media?.id == b.mediaId) {
            seek(b.positionMs)
            if (!_state.value.playing) play()
        } else {
            libraryItem(b.mediaId)?.let { select(it, b.positionMs) }
        }
    }

    fun deleteBookmark(id: String) = synchronized(lock) {
        bookmarks.removeAll { it.id == id }
        rebuildCatalog()
    }

    /** Call with [lock] held. */
    private fun rebuildCatalog() {
        val c = Catalog(
            library = _library.value.map { it.toMediaInfo() },
            playlist = playlist.toList(),
            currentIndex = currentIndex,
            bookmarks = bookmarks.toList(),
        )
        if (c == _catalog.value) return
        _catalog.value = c
        Prefs.playlist = c.playlist
        Prefs.playlistIndex = c.currentIndex
        Prefs.bookmarks = c.bookmarks
        broadcast(c)
    }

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
        gameAway(hello.deviceId, false)
        return effective(config)
    }

    fun onDisconnect(deviceId: String, session: ClientSession) {
        if (!sessions.remove(deviceId, session)) return
        _devices.update { m -> m[deviceId]?.let { m + (deviceId to it.copy(online = false)) } ?: m }
        gameAway(deviceId, true)
    }

    fun onStatus(deviceId: String, status: Status) {
        _devices.update { m ->
            m[deviceId]?.let { m + (deviceId to it.copy(status = status, lastSeenMs = System.currentTimeMillis())) } ?: m
        }
        val s = _state.value
        if (waitForSlowest.value && s.playing && status.buffering &&
            (now() - s.anchorServerNs) / 1_000_000 > BUFFER_GRACE_MS
        ) {
            // Don't let one struggling device stop-start everyone: wait for it at most once per 30 s.
            val last = lastWaitFor[deviceId] ?: Long.MIN_VALUE
            if (now() - last > WAIT_COOLDOWN_NS) {
                lastWaitFor[deviceId] = now()
                pause(waitingFor = listOf(deviceId))
            }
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
            CommandAction.SELECT -> libraryItem(cmd.mediaId)?.let { select(it) }
            CommandAction.PLAY_INDEX -> cmd.index?.let(::playIndex)
            CommandAction.QUEUE_ADD -> cmd.mediaId?.let(::queueAdd)
            CommandAction.QUEUE_ADD_FOLDER -> cmd.folder?.let(::queueAddFolder)
            CommandAction.QUEUE_REMOVE -> cmd.index?.let(::queueRemove)
            CommandAction.QUEUE_MOVE -> if (cmd.index != null && cmd.toIndex != null) queueMove(cmd.index!!, cmd.toIndex!!)
            CommandAction.BOOKMARK_ADD -> addBookmark(devices.value[deviceId]?.config?.name?.let { "$it's bookmark" })
            CommandAction.BOOKMARK_GOTO -> cmd.bookmarkId?.let(::goToBookmark)
            CommandAction.BOOKMARK_DELETE -> cmd.bookmarkId?.let(::deleteBookmark)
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

    fun sendToAll(msg: Msg) = broadcast(msg)

    // ---------------------------------------------------------------- games

    private val games = GameEngine(::now)
    private val _game = MutableStateFlow(GameState())
    val game: StateFlow<GameState> = _game

    /** A game action from a tablet, or from HQ's own Games tab (deviceId = this phone's id). */
    fun onGameAction(deviceId: String, action: GameAction) {
        val who = if (deviceId == Prefs.deviceId) {
            GameEngine.Who(deviceId, "HQ", canStart = true, canPlay = true, joinOnOpen = false)
        } else {
            val d = _devices.value[deviceId] ?: return
            GameEngine.Who(deviceId, d.config.name, d.config.role.canStartGames, d.config.role.canPlayGames)
        }
        val before = _game.value.phase
        val changed = synchronized(games) { games.handle(who, action) }
        if (!changed) return
        publishGame()
        // The show pauses while a game is on.
        if (before != GamePhase.PLAYING && _game.value.phase == GamePhase.PLAYING && _state.value.playing) pause()
    }

    private fun gameTick() {
        if (synchronized(games) { games.tick() }) publishGame()
    }

    private fun gameAway(deviceId: String, away: Boolean) {
        if (synchronized(games) { games.setAway(deviceId, away) }) publishGame()
    }

    private fun publishGame() {
        val g = synchronized(games) { games.state }
        _game.value = g
        broadcast(g)
    }

    private fun broadcast(msg: Msg) {
        for (s in sessions.values) s.send(msg)
    }

    val onlineCount: Int get() = sessions.size

    fun disconnectAll() {
        sessions.values.forEach { it.close() }
        sessions.clear()
        _devices.update { m -> m.mapValues { it.value.copy(online = false) } }
    }
}
