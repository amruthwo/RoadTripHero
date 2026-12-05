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
import io.github.amruthwo.roadtriphero.core.Notice
import io.github.amruthwo.roadtriphero.core.NoticeKind
import io.github.amruthwo.roadtriphero.core.TallyEntry
import io.github.amruthwo.roadtriphero.core.PlaybackState
import io.github.amruthwo.roadtriphero.core.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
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
    /** The car's show. */
    val state: StateFlow<PlaybackState> = _state

    /** Screens watching their own show, by device id. */
    private val _solo = MutableStateFlow<Map<String, PlaybackState>>(emptyMap())
    val solo: StateFlow<Map<String, PlaybackState>> = _solo

    /** One counter for every playback state HQ sends (car's show and own shows), so a screen that
     *  switches between them never mistakes the new one for an old one. */
    private val epochs = AtomicLong(0)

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
            transform(cur).copy(epoch = epochs.incrementAndGet(), channel = "").also { _state.value = it }
        }
        for ((id, session) in sessions) if (!ownShow(id)) session.send(s)
        if (!s.playing) saveResume(force = true)
    }

    private fun start(item: LibraryItem, startMs: Long) = publish { started(item, startMs) }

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

    private fun played(s: PlaybackState): PlaybackState {
        val media = s.media ?: return s
        val pos = s.positionAt(now()).let { if (media.durationMs > 0 && it >= media.durationMs - 500) 0 else it }
        return s.copy(playing = true, anchorServerNs = now() + START_LEAD_MS * 1_000_000, anchorPositionMs = pos, waitingFor = emptyList())
    }

    private fun paused(s: PlaybackState, waitingFor: List<String> = emptyList()) =
        s.copy(playing = false, anchorServerNs = now(), anchorPositionMs = s.positionAt(now()), waitingFor = waitingFor)

    private fun seeked(s: PlaybackState, positionMs: Long): PlaybackState {
        val dur = s.media?.durationMs ?: 0
        val pos = positionMs.coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
        return if (s.playing) s.copy(anchorServerNs = now() + START_LEAD_MS * 1_000_000, anchorPositionMs = pos)
        else s.copy(anchorServerNs = now(), anchorPositionMs = pos)
    }

    private fun started(item: LibraryItem, startMs: Long) = PlaybackState(
        media = item.toMediaInfo(), playing = true,
        anchorServerNs = now() + (START_LEAD_MS + NEW_MEDIA_LEAD_MS) * 1_000_000, anchorPositionMs = startMs,
    )

    fun play() = publish(::played)

    fun pause(waitingFor: List<String> = emptyList()) = publish { paused(it, waitingFor) }

    fun togglePlay() = if (_state.value.playing) pause() else play()

    fun seek(positionMs: Long) = publish { seeked(it, positionMs) }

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
        noticeTick()
        for ((id, solo) in _solo.value) {
            val m = solo.media ?: continue
            if (solo.playing && m.durationMs > 0 && solo.positionAt(now()) >= m.durationMs) soloNext(id)
        }
        val s = _state.value
        val media = s.media ?: return
        if (s.playing && media.durationMs > 0 && s.positionAt(now()) >= media.durationMs) {
            if (stopAfterThis.value) {
                pause()
                startQuiet()
            } else next()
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

    /** Swaps in a new version of a video (Trip Prep), keeping its id so Up next and bookmarks still work. */
    fun replaceLibraryItem(item: LibraryItem) {
        _library.update { cur -> cur.map { if (it.id == item.id) item else it } }
        Prefs.library = _library.value
        synchronized(lock) { rebuildCatalog() }
    }

    /** Whether any screen is showing this video right now (so its file shouldn't change under it). */
    fun isShowing(id: String): Boolean =
        _state.value.media?.id == id || _solo.value.values.any { it.media?.id == id }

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

    fun addBookmark(label: String? = null, from: PlaybackState = _state.value) {
        val s = from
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
        for (id in sessions.keys) sendCatalogTo(id)
    }

    // ---------------------------------------------------------------- per-screen views

    private fun ownShow(deviceId: String) = _devices.value[deviceId]?.config?.ownShow == true

    private fun configOf(deviceId: String) = _devices.value[deviceId]?.config

    private fun allowedFor(deviceId: String, folder: String) = configOf(deviceId)?.allows(folder) ?: true

    /** The library, Up next and bookmarks as one screen may see them (folder limits, own show). */
    fun catalogFor(deviceId: String): Catalog {
        val c = _catalog.value
        val cfg = configOf(deviceId) ?: return c
        if (cfg.folders.isEmpty() && !cfg.ownShow) return c
        val library = c.library.filter { cfg.allows(it.folder) }
        val ids = library.map { it.id }.toSet()
        val bookmarks = c.bookmarks.filter { it.mediaId in ids }
        if (!cfg.ownShow) return c.copy(library = library, bookmarks = bookmarks)
        // Own show: Up next is the rest of the folder it's watching.
        val cur = _solo.value[deviceId]?.media?.id
        return c.copy(library = library, bookmarks = bookmarks,
            playlist = listOfNotNull(cur) + soloUpNext(deviceId).map { it.id }, currentIndex = if (cur != null) 0 else -1)
    }

    /** What one screen should be playing, freshly stamped so it replaces whatever it had. */
    fun stateFor(deviceId: String): PlaybackState =
        (if (ownShow(deviceId)) _solo.value[deviceId] ?: PlaybackState(channel = deviceId) else _state.value)
            .copy(epoch = epochs.incrementAndGet())

    private fun sendCatalogTo(deviceId: String) { sessions[deviceId]?.send(catalogFor(deviceId)) }

    // ---------------------------------------------------------------- own shows

    /** Lets one screen watch something else. It starts from the car's show, paused, so nothing jumps. */
    fun setOwnShow(deviceId: String, on: Boolean) {
        if (on && _solo.value[deviceId]?.media == null) {
            val m = _state.value
            val media = m.media
            val start = if (media != null && allowedFor(deviceId, media.folder)) paused(m).copy(channel = deviceId)
            else PlaybackState(channel = deviceId)
            _solo.update { it + (deviceId to start) }
        }
        // Back with everyone: its own show is over (so it doesn't keep "playing" unseen).
        if (!on) _solo.update { it - deviceId }
        updateDevice(deviceId) { it.copy(ownShow = on) }
        sessions[deviceId]?.send(stateFor(deviceId))
        sendCatalogTo(deviceId)
    }

    private fun publishSolo(deviceId: String, transform: (PlaybackState) -> PlaybackState) {
        val s = synchronized(lock) {
            val cur = _solo.value[deviceId] ?: PlaybackState(channel = deviceId)
            transform(cur).copy(epoch = epochs.incrementAndGet(), channel = deviceId)
                .also { n -> _solo.update { it + (deviceId to n) } }
        }
        if (ownShow(deviceId)) {
            sessions[deviceId]?.send(s)
            sendCatalogTo(deviceId)
        }
    }

    fun soloSelect(deviceId: String, item: LibraryItem, startMs: Long = 0) {
        if (!allowedFor(deviceId, item.folder)) return
        publishSolo(deviceId) { started(item, startMs) }
    }

    fun soloPlay(deviceId: String) = publishSolo(deviceId, ::played)
    fun soloPause(deviceId: String) = publishSolo(deviceId) { paused(it) }
    fun soloSeek(deviceId: String, positionMs: Long) = publishSolo(deviceId) { seeked(it, positionMs) }

    fun soloTogglePlay(deviceId: String) = if (_solo.value[deviceId]?.playing == true) soloPause(deviceId) else soloPlay(deviceId)

    /** The videos after the current one in its folder (that this screen may watch). */
    private fun soloUpNext(deviceId: String): List<LibraryItem> {
        val cur = _solo.value[deviceId]?.media ?: return emptyList()
        val inFolder = _library.value.filter { it.folder == cur.folder && allowedFor(deviceId, it.folder) }
        val i = inFolder.indexOfFirst { it.id == cur.id }
        return if (i < 0) emptyList() else inFolder.drop(i + 1)
    }

    fun soloNext(deviceId: String) {
        val next = soloUpNext(deviceId).firstOrNull()
        if (next != null) soloSelect(deviceId, next) else soloPause(deviceId)
    }

    fun soloPrevious(deviceId: String) {
        val s = _solo.value[deviceId] ?: return
        val cur = s.media ?: return
        val inFolder = _library.value.filter { it.folder == cur.folder && allowedFor(deviceId, it.folder) }
        val i = inFolder.indexOfFirst { it.id == cur.id }
        if (s.positionAt(now()) > 5_000 || i <= 0) soloSeek(deviceId, 0) else soloSelect(deviceId, inFolder[i - 1])
    }

    // ---------------------------------------------------------------- notices, rest stops, quiet time

    private val _notice = MutableStateFlow(Notice())
    val notice: StateFlow<Notice> = _notice

    /** When the sleep timer goes off (HQ clock), or null. */
    val sleepAtNs = MutableStateFlow<Long?>(null)
    /** Quiet time once the current video ends. */
    val stopAfterThis = MutableStateFlow(false)

    /** Shows that were playing when a rest stop began ("" = the car's show), to start again after. */
    private var resumeAfterBreak = emptySet<String>()
    private const val MESSAGE_SHOW_MS = 12_000L

    private fun showNotice(kind: NoticeKind, text: String = "", emoji: String = "") {
        val n = Notice(System.currentTimeMillis(), kind, text, emoji)
        _notice.value = n
        broadcast(n)
    }

    /** A quick message on every screen ("Snack time! 🍎"). */
    fun sendMessage(text: String, emoji: String = "") {
        if (_notice.value.kind == NoticeKind.REST_STOP || _notice.value.kind == NoticeKind.QUIET) return
        showNotice(NoticeKind.MESSAGE, text.trim().take(120), emoji)
    }

    /** Pauses every show; returns the ones that were playing. */
    private fun pauseEverything(): Set<String> {
        val was = mutableSetOf<String>()
        if (_state.value.playing) { was += ""; pause() }
        for ((id, s) in _solo.value) if (s.playing) { was += id; soloPause(id) }
        return was
    }

    private fun resume(channels: Set<String>) {
        for (id in channels) if (id.isEmpty()) play() else soloPlay(id)
    }

    /** Pause everything, bookmark the spot, and put up a "Rest stop!" card. */
    fun startRestStop() {
        if (_notice.value.kind == NoticeKind.REST_STOP) return
        if (_state.value.media != null) {
            addBookmark("Rest stop · " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
        }
        resumeAfterBreak = resumeAfterBreak + pauseEverything()
        showNotice(NoticeKind.REST_STOP, "Rest stop!", "🚻")
    }

    /** Back on the road: take the card down and carry on where everyone was. */
    fun endRestStop() {
        if (_notice.value.kind != NoticeKind.REST_STOP) return
        showNotice(NoticeKind.NONE)
        resume(resumeAfterBreak)
        resumeAfterBreak = emptySet()
    }

    /** Lights out: pause everything and darken every screen. */
    fun startQuiet() {
        sleepAtNs.value = null
        stopAfterThis.value = false
        pauseEverything()
        resumeAfterBreak = emptySet()
        showNotice(NoticeKind.QUIET, "Quiet time", "🌙")
    }

    fun endQuiet() {
        if (_notice.value.kind == NoticeKind.QUIET) showNotice(NoticeKind.NONE)
    }

    fun setSleepTimer(minutes: Int?) {
        sleepAtNs.value = minutes?.let { now() + it * 60_000_000_000L }
        if (minutes != null) stopAfterThis.value = false
    }

    fun setStopAfterThis(on: Boolean) {
        stopAfterThis.value = on
        if (on) sleepAtNs.value = null
    }

    private fun noticeTick() {
        sleepAtNs.value?.let { if (now() >= it) startQuiet() }
        val n = _notice.value
        if (n.kind == NoticeKind.MESSAGE && System.currentTimeMillis() - n.id > MESSAGE_SHOW_MS) {
            _notice.value = Notice() // screens hide it themselves; this just stops new screens showing an old one
        }
    }

    private val breakKinds = setOf(NoticeKind.REST_STOP, NoticeKind.QUIET)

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
        if (ownShow(deviceId) || s.media?.let { allowedFor(deviceId, it.folder) } == false) return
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
        val cfg = _devices.value[deviceId]?.config ?: return
        val role = cfg.role
        if (!role.allows(cmd.action)) return
        // Breaks and quiet time are HQ's call.
        if (_notice.value.kind in breakKinds && cmd.action == CommandAction.PLAY) return
        if (cfg.ownShow) return onOwnShowCommand(deviceId, cmd)
        val okMedia = { id: String? -> libraryItem(id)?.let { cfg.allows(it.folder) } == true }
        when (cmd.action) {
            CommandAction.SELECT, CommandAction.QUEUE_ADD -> if (!okMedia(cmd.mediaId)) return
            CommandAction.QUEUE_ADD_FOLDER -> if (cfg.folders.isNotEmpty() && cmd.folder?.let { f -> cfg.folders.any { Folders.isInside(f, it) } } != true) return
            CommandAction.BOOKMARK_GOTO -> if (!okMedia(bookmarkMedia(cmd.bookmarkId))) return
            else -> {}
        }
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

    private fun bookmarkMedia(id: String?) = synchronized(lock) { bookmarks.firstOrNull { it.id == id }?.mediaId }

    private fun onOwnShowCommand(deviceId: String, cmd: Command) {
        val cfg = configOf(deviceId) ?: return
        val pick = { id: String? -> libraryItem(id)?.takeIf { cfg.allows(it.folder) } }
        when (cmd.action) {
            CommandAction.PLAY -> soloPlay(deviceId)
            CommandAction.PAUSE -> soloPause(deviceId)
            CommandAction.SEEK -> cmd.positionMs?.let { soloSeek(deviceId, it) }
            CommandAction.NEXT -> soloNext(deviceId)
            CommandAction.PREVIOUS -> soloPrevious(deviceId)
            CommandAction.SELECT -> pick(cmd.mediaId)?.let { soloSelect(deviceId, it) }
            CommandAction.PLAY_INDEX -> cmd.index?.let { catalogFor(deviceId).playlist.getOrNull(it) }?.let(pick)?.let { soloSelect(deviceId, it) }
            CommandAction.BOOKMARK_ADD -> addBookmark("${cfg.name}'s bookmark", _solo.value[deviceId] ?: return)
            CommandAction.BOOKMARK_GOTO -> {
                val b = synchronized(lock) { bookmarks.firstOrNull { it.id == cmd.bookmarkId } } ?: return
                pick(b.mediaId)?.let { soloSelect(deviceId, it, b.positionMs) }
            }
            CommandAction.BOOKMARK_DELETE -> cmd.bookmarkId?.let(::deleteBookmark)
            // Up next belongs to the car's show.
            CommandAction.QUEUE_ADD, CommandAction.QUEUE_ADD_FOLDER, CommandAction.QUEUE_REMOVE, CommandAction.QUEUE_MOVE -> {}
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
        sendCatalogTo(deviceId)
    }

    fun forgetDevice(deviceId: String) {
        _solo.update { it - deviceId }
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
            GameEngine.Who(deviceId, Prefs.hqPlayerName, canStart = true, canPlay = true, joinOnOpen = Prefs.hqPlaysGames)
        } else {
            val d = _devices.value[deviceId] ?: return
            GameEngine.Who(deviceId, d.config.name, d.config.role.canStartGames, d.config.role.canPlayGames)
        }
        val changed = synchronized(games) { games.handle(who, action) }
        if (changed) onGameChanged()
    }

    /** Shows a game paused, so they carry on once the game is closed. */
    private var resumeAfterGame = emptySet<String>()

    /** Trip champions: wins per player name, until the parent resets it. */
    private var tally: Map<String, Int> = Prefs.gameTally

    fun resetTally() {
        tally = emptyMap()
        Prefs.gameTally = tally
        publishGame()
    }

    private fun onGameChanged() {
        val before = _game.value
        val now = synchronized(games) { games.state }
        if (before.phase != GamePhase.FINISHED && now.phase == GamePhase.FINISHED && now.winners.isNotEmpty()) {
            val t = tally.toMutableMap()
            for (p in now.players) if (p.id in now.winners) t[p.name] = (t[p.name] ?: 0) + 1
            tally = t
            Prefs.gameTally = t
        }
        publishGame()
        // The shows pause while a game is on, and pick up again when the game is closed.
        if (before.phase != GamePhase.PLAYING && now.phase == GamePhase.PLAYING) {
            resumeAfterGame = resumeAfterGame + pauseEverything()
        }
        if (before.kind != null && now.kind == null && resumeAfterGame.isNotEmpty()) {
            if (_notice.value.kind !in breakKinds) resume(resumeAfterGame)
            resumeAfterGame = emptySet()
        }
    }

    private fun gameTick() {
        if (synchronized(games) { games.tick() }) onGameChanged()
    }

    private fun gameAway(deviceId: String, away: Boolean) {
        if (synchronized(games) { games.setAway(deviceId, away) }) publishGame()
    }

    private fun publishGame() {
        val g = synchronized(games) { games.state }.copy(
            tally = tally.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { TallyEntry(it.key, it.value) },
        )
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
