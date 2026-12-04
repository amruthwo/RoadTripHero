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
) : Msg

/** HQ -> tablet, reply to [Hello]. */
@Serializable @SerialName("welcome")
data class Welcome(
    val protocol: Int = PROTOCOL_VERSION,
    val hqName: String,
    val hqVersionCode: Int,
    val hqVersionName: String,
    val config: DeviceConfig,
) : Msg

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
)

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
)

@Serializable
enum class CommandAction { PLAY, PAUSE, SEEK, NEXT, PREVIOUS, SELECT }

/** Tablet -> HQ request. HQ checks the sender's role and may ignore it. */
@Serializable @SerialName("command")
data class Command(val action: CommandAction, val positionMs: Long? = null, val mediaId: String? = null) : Msg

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
