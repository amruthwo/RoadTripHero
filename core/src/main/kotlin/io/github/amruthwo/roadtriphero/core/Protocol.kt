// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Wire protocol between HQ and tablets: one JSON object per line over a TCP socket.
 * All times named `*Ns` are SystemClock.elapsedRealtimeNanos() on the device that produced them.
 * Fields are additive-only so mismatched app versions can still talk (unknown keys are ignored).
 */
object Ports {
    const val CONTROL = 47630
    const val MEDIA = 47631
    const val NSD_SERVICE_TYPE = "_roadtriphero._tcp."
}

const val PROTOCOL_VERSION = 1

@Serializable
sealed interface Msg

/** Tablet -> HQ, first message after connecting. */
@Serializable @SerialName("hello")
data class Hello(
    val protocol: Int = PROTOCOL_VERSION,
    val deviceId: String,
    val name: String,
    val appVersionCode: Int,
    val appVersionName: String,
    val sdkInt: Int,
    val model: String,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    /** "android" for the app, "web" for the browser player (iPads etc.). */
    val platform: String = "android",
) : Msg

/** HQ -> tablet, reply to [Hello]. */
@Serializable @SerialName("welcome")
data class Welcome(
    val protocol: Int = PROTOCOL_VERSION,
    val hqName: String,
    val hqVersionCode: Int,
    val hqVersionName: String,
    val config: DeviceConfig,
    /** HQ's own car Wi-Fi network, so the tablet can join it automatically next time. */
    val carWifi: WifiCredentials? = null,
) : Msg

@Serializable
data class WifiCredentials(val ssid: String, val passphrase: String)

/** Per-device settings, owned by HQ and pushed to the tablet whenever they change. */
@Serializable
data class DeviceConfig(
    val name: String,
    val role: Role = Role.PASSENGER,
    val audioMode: AudioMode = AudioMode.HEADPHONES_ONLY,
    val volume: Float = 1f,
    /** Manual latency nudge, positive = this device plays later. For speakers that lag (e.g. Bluetooth). */
    val audioOffsetMs: Int = 0,
    val showSyncStats: Boolean = false,
    /** Library folders this screen may show; empty = everything. Anything else is hidden on this screen. */
    val folders: List<String> = emptyList(),
    /** Watching its own show instead of the car's (see [PlaybackState.channel]). */
    val ownShow: Boolean = false,
) {
    /** Whether a video in [folder] may be shown on this screen. */
    fun allows(folder: String): Boolean = folders.isEmpty() || folders.any { Folders.isInside(folder, it) }
}

/** Tablet -> HQ clock probe. */
@Serializable @SerialName("ping")
data class Ping(val seq: Int, val clientSendNs: Long) : Msg

/** HQ -> tablet clock probe reply. */
@Serializable @SerialName("pong")
data class Pong(val seq: Int, val clientSendNs: Long, val serverRecvNs: Long, val serverSendNs: Long) : Msg

/** HQ -> all: the single source of truth for what should be playing and where. */
@Serializable @SerialName("state")
data class PlaybackState(
    /** Increments on every change, so stale states can be ignored. */
    val epoch: Long = 0,
    val media: MediaInfo? = null,
    val playing: Boolean = false,
    /** HQ clock time at which the video is (or will be) at [anchorPositionMs]. */
    val anchorServerNs: Long = 0,
    val anchorPositionMs: Long = 0,
    /** Device ids HQ is waiting on (buffering) before resuming. */
    val waitingFor: List<String> = emptyList(),
    /** "" for the car's show; a device id for a screen watching its own show. */
    val channel: String = "",
) : Msg {
    /** Where playback should be at the given HQ time. Before the anchor time a playing state holds at the anchor. */
    fun positionAt(serverNs: Long): Long {
        if (!playing) return anchorPositionMs
        val elapsedMs = (serverNs - anchorServerNs) / 1_000_000
        val pos = anchorPositionMs + maxOf(0L, elapsedMs)
        val dur = media?.durationMs ?: 0L
        return if (dur > 0) minOf(pos, dur) else pos
    }
}

@Serializable
data class MediaInfo(
    val id: String,
    val title: String,
    val durationMs: Long,
    /** Path on HQ's media HTTP server, e.g. "/media/abc123". */
    val path: String,
    /** Library folder, "" for top level, else e.g. "Movies/Pixar". */
    val folder: String = "",
)

@Serializable
enum class CommandAction {
    PLAY, PAUSE, SEEK, NEXT, PREVIOUS,
    /** Play [Command.mediaId] now (from the library). */
    SELECT,
    /** Jump to playlist entry [Command.index]. */
    PLAY_INDEX,
    QUEUE_ADD, QUEUE_REMOVE, QUEUE_MOVE,
    /** Add every video in [Command.folder] (and its subfolders) to the end of Up next. */
    QUEUE_ADD_FOLDER,
    BOOKMARK_ADD, BOOKMARK_GOTO, BOOKMARK_DELETE,
}

/** Tablet -> HQ request. HQ checks the sender's role and may ignore it. */
@Serializable @SerialName("command")
data class Command(
    val action: CommandAction,
    val positionMs: Long? = null,
    val mediaId: String? = null,
    val index: Int? = null,
    val toIndex: Int? = null,
    val bookmarkId: String? = null,
    val folder: String? = null,
) : Msg

@Serializable
data class Bookmark(
    val id: String,
    val mediaId: String,
    val mediaTitle: String,
    val positionMs: Long,
    val label: String,
    val createdAtMs: Long,
)

/**
 * HQ -> all: what can be played. Sent on connect and whenever it changes.
 * Thumbnails are at "/thumb/{id}" on the media server.
 */
@Serializable @SerialName("catalog")
data class Catalog(
    val library: List<MediaInfo> = emptyList(),
    /** Playlist ("Up next"), as media ids, in order. */
    val playlist: List<String> = emptyList(),
    /** Index in [playlist] of what's playing now, or -1. */
    val currentIndex: Int = -1,
    val bookmarks: List<Bookmark> = emptyList(),
) : Msg

/** Tablet -> HQ health report, sent about once a second. */
@Serializable @SerialName("status")
data class Status(
    val batteryPercent: Int,
    val charging: Boolean,
    val positionMs: Long,
    /** Measured playback error, positive = ahead of HQ. */
    val syncErrorMs: Int,
    val playbackSpeed: Float,
    val buffering: Boolean,
    val clockRttMs: Float,
    val audible: Boolean,
) : Msg

/**
 * "Are we there yet?": what tablets may show. HQ keeps its own location to itself; only the
 * remaining distance and time go out. [active] is false when no destination is set.
 */
@Serializable @SerialName("trip")
data class TripInfo(
    val active: Boolean = false,
    val destination: String = "",
    val remainingMeters: Double = 0.0,
    val remainingSeconds: Long = 0,
    /** 0..1 along the route, for the little car on the road. */
    val progress: Float = 0f,
    /** True when there's no route (no internet): a straight-line estimate. */
    val estimated: Boolean = false,
    /** True until HQ has a GPS fix. */
    val waitingForGps: Boolean = false,
    val useMiles: Boolean = false,
) : Msg

/** A debug line from a client, written to HQ's log (the browser player has no logcat of its own). */
@Serializable @SerialName("log")
data class ClientLog(val text: String) : Msg

/** What a [Notice] is. */
@Serializable
enum class NoticeKind {
    NONE,
    /** A quick message from HQ ("Snack time!"). Screens hide it after a few seconds or a tap. */
    MESSAGE,
    /** Everything paused for a break; stays up until HQ ends it. */
    REST_STOP,
    /** Lights out: screens go dark until HQ ends it. */
    QUIET,
}

/** HQ -> all: a full-screen card on every screen (or none). Each new notice gets a new [id]. */
@Serializable @SerialName("notice")
data class Notice(
    val id: Long = 0,
    val kind: NoticeKind = NoticeKind.NONE,
    val text: String = "",
    val emoji: String = "",
) : Msg

/** HQ -> tablet: settings changed. */
@Serializable @SerialName("config")
data class ConfigUpdate(val config: DeviceConfig) : Msg

object Wire {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "t"
    }

    fun encode(msg: Msg): String = json.encodeToString(Msg.serializer(), msg)

    /** Returns null for unparseable or unknown message types, so newer peers don't break older ones. */
    fun decode(line: String): Msg? = try {
        json.decodeFromString(Msg.serializer(), line)
    } catch (e: Exception) {
        null
    }
}
