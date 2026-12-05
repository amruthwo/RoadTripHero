// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.amruthwo.roadtriphero.core.Bookmark
import io.github.amruthwo.roadtriphero.core.DeviceConfig
import io.github.amruthwo.roadtriphero.core.FriendlyNames
import io.github.amruthwo.roadtriphero.core.Wire
import io.github.amruthwo.roadtriphero.hq.LibraryItem
import io.github.amruthwo.roadtriphero.hq.LibraryRoot
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.util.UUID

enum class DeviceMode { HQ, TABLET }

/** Small persistent settings. Everything here is local to this device. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("rth", Context.MODE_PRIVATE)
        if (!sp.contains("deviceId")) sp.edit { putString("deviceId", UUID.randomUUID().toString()) }
    }

    val deviceId: String get() = sp.getString("deviceId", "")!!

    var deviceMode: DeviceMode?
        get() = sp.getString("mode", null)?.let { runCatching { DeviceMode.valueOf(it) }.getOrNull() }
        set(v) = sp.edit { putString("mode", v?.name) }

    var deviceName: String
        get() = sp.getString("name", null) ?: FriendlyNames.forId(deviceId)
        set(v) = sp.edit { putString("name", v) }

    /** HQ's name in games ("Mom", "Dad"…). */
    var hqPlayerName: String
        get() = sp.getString("hqPlayerName", null)?.takeIf { it.isNotBlank() } ?: "Parent"
        set(v) = sp.edit { putString("hqPlayerName", v.trim()) }

    /** Trip champions: wins per player name. */
    var gameTally: Map<String, Int>
        get() = sp.getString("gameTally", null)?.let { runCatching { Wire.json.decodeFromString(tallySer, it) }.getOrNull() } ?: emptyMap()
        set(v) = sp.edit { putString("gameTally", Wire.json.encodeToString(tallySer, v)) }
    private val tallySer = kotlinx.serialization.serializer<Map<String, Int>>()

    /** Whether HQ joins the games it starts. */
    var hqPlaysGames: Boolean
        get() = sp.getBoolean("hqPlaysGames", false)
        set(v) = sp.edit { putBoolean("hqPlaysGames", v) }

    // --- Tablet ---
    var lastHqHost: String?
        get() = sp.getString("lastHqHost", null)
        set(v) = sp.edit { putString("lastHqHost", v) }

    /** The first-launch tour has been seen (or skipped) on this device as HQ / as a tablet. */
    var hqTourSeen: Boolean
        get() = sp.getBoolean("hqTourSeen", false)
        set(v) = sp.edit { putBoolean("hqTourSeen", v) }
    var tabletTourSeen: Boolean
        get() = sp.getBoolean("tabletTourSeen", false)
        set(v) = sp.edit { putBoolean("tabletTourSeen", v) }

    /** This tablet's own extra audio timing, used only while Bluetooth audio is connected. */
    var btAudioOffsetMs: Int
        get() = sp.getInt("btAudioOffsetMs", 0)
        set(v) = sp.edit { putInt("btAudioOffsetMs", v) }

    /** Typed by hand, so tidy it up: "http://192.168.1.24:47631/ " → "192.168.1.24". */
    var manualHqHost: String?
        get() = sp.getString("manualHqHost", null)?.let(::cleanHost)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit { putString("manualHqHost", v) }

    /** Learned: how long before the target time we must call play() for sound to start on time. */
    var startLatencyMs: Float
        get() = sp.getFloat("startLatencyMs", 120f)
        set(v) = sp.edit { putFloat("startLatencyMs", v) }

    // --- HQ: "Are we there yet?" ---
    var tripDestination: io.github.amruthwo.roadtriphero.hq.Trip.Place?
        get() = sp.getString("tripDestination", null)?.let {
            runCatching { Wire.json.decodeFromString(io.github.amruthwo.roadtriphero.hq.Trip.Place.serializer(), it) }.getOrNull()
        }
        set(v) = sp.edit { putString("tripDestination", v?.let { Wire.json.encodeToString(io.github.amruthwo.roadtriphero.hq.Trip.Place.serializer(), it) }) }

    var tripRoute: io.github.amruthwo.roadtriphero.hq.Trip.SavedRoute?
        get() = sp.getString("tripRoute", null)?.let {
            runCatching { Wire.json.decodeFromString(io.github.amruthwo.roadtriphero.hq.Trip.SavedRoute.serializer(), it) }.getOrNull()
        }
        set(v) = sp.edit { putString("tripRoute", v?.let { Wire.json.encodeToString(io.github.amruthwo.roadtriphero.hq.Trip.SavedRoute.serializer(), it) }) }

    /** Straight-line distance when the trip began, for the progress bar when there's no route. */
    var tripStartMeters: Float
        get() = sp.getFloat("tripStartMeters", 0f)
        set(v) = sp.edit { putFloat("tripStartMeters", v) }

    // --- HQ ---
    private val devicesSer = MapSerializer(String.serializer(), DeviceConfig.serializer())
    private val librarySer = ListSerializer(LibraryItem.serializer())
    private val rootsSer = ListSerializer(LibraryRoot.serializer())

    var libraryRoots: List<LibraryRoot>
        get() = sp.getString("libraryRoots", null)?.let { runCatching { Wire.json.decodeFromString(rootsSer, it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit { putString("libraryRoots", Wire.json.encodeToString(rootsSer, v)) }

    var knownDevices: Map<String, DeviceConfig>
        get() = sp.getString("knownDevices", null)?.let {
            runCatching { Wire.json.decodeFromString(devicesSer, it) }.getOrNull()
        } ?: emptyMap()
        set(v) = sp.edit { putString("knownDevices", Wire.json.encodeToString(devicesSer, v)) }

    var library: List<LibraryItem>
        get() = sp.getString("library", null)?.let {
            runCatching { Wire.json.decodeFromString(librarySer, it) }.getOrNull()
        } ?: emptyList()
        set(v) = sp.edit { putString("library", Wire.json.encodeToString(librarySer, v)) }

    private val bookmarksSer = ListSerializer(Bookmark.serializer())
    private val idsSer = ListSerializer(String.serializer())

    var playlist: List<String>
        get() = sp.getString("playlist", null)?.let { runCatching { Wire.json.decodeFromString(idsSer, it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit { putString("playlist", Wire.json.encodeToString(idsSer, v)) }

    var playlistIndex: Int
        get() = sp.getInt("playlistIndex", -1)
        set(v) = sp.edit { putInt("playlistIndex", v) }

    var bookmarks: List<Bookmark>
        get() = sp.getString("bookmarks", null)?.let { runCatching { Wire.json.decodeFromString(bookmarksSer, it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit { putString("bookmarks", Wire.json.encodeToString(bookmarksSer, v)) }

    /** Last (media id, position) so HQ can pick up where it left off. */
    var resume: Pair<String?, Long>
        get() = sp.getString("resumeId", null) to sp.getLong("resumePos", 0)
        set(v) = sp.edit { putString("resumeId", v.first); putLong("resumePos", v.second) }

    /**
     * The car Wi-Fi password: three easy words, e.g. "purple-taco-rocket". Generated once and
     * kept, so tablets remember the network.
     */
    val carWifiPassphrase: String
        get() = sp.getString("carWifiWords", null) ?: run {
            val words = listOf(
                "apple", "banana", "bear", "blue", "cactus", "candy", "cloud", "comet", "cookie", "corn",
                "daisy", "dino", "dragon", "duck", "frog", "giant", "grape", "green", "happy", "jelly",
                "kite", "koala", "lemon", "lion", "llama", "mango", "maple", "melon", "moon", "otter",
                "panda", "peach", "pickle", "pizza", "planet", "puppy", "purple", "rainbow", "robot", "rocket",
                "sunny", "taco", "tiger", "toast", "tulip", "turtle", "waffle", "whale", "yellow", "zebra",
            )
            val rnd = java.security.SecureRandom()
            val p = words.shuffled(rnd).take(3).joinToString("-")
            sp.edit { putString("carWifiWords", p) }
            p
        }

    /** Pick new words (tablets that are connected get the new password automatically). */
    fun newCarWifiPassphrase() = sp.edit { remove("carWifiWords") }

    var carWifiAutoStart: Boolean
        get() = sp.getBoolean("carWifiAuto", true)
        set(v) = sp.edit { putBoolean("carWifiAuto", v) }

    var carWifi5Ghz: Boolean
        get() = sp.getBoolean("carWifi5Ghz", false)
        set(v) = sp.edit { putBoolean("carWifi5Ghz", v) }

    // --- Tablet: the car Wi-Fi this tablet has already saved ---
    var savedCarWifi: String?
        get() = sp.getString("savedCarWifi", null)
        set(v) = sp.edit { putString("savedCarWifi", v) }

    var masterVolume: Float
        get() = sp.getFloat("masterVolume", 0.7f)
        set(v) = sp.edit { putFloat("masterVolume", v) }

    var waitForSlowest: Boolean
        get() = sp.getBoolean("waitForSlowest", true)
        set(v) = sp.edit { putBoolean("waitForSlowest", v) }

    var showSyncStats: Boolean
        get() = sp.getBoolean("showSyncStats", false)
        set(v) = sp.edit { putBoolean("showSyncStats", v) }

    var hqPlaysAudio: Boolean
        get() = sp.getBoolean("hqPlaysAudio", false)
        set(v) = sp.edit { putBoolean("hqPlaysAudio", v) }

    var hqAudioOffsetMs: Int
        get() = sp.getInt("hqAudioOffsetMs", 0)
        set(v) = sp.edit { putInt("hqAudioOffsetMs", v) }
}

/** The host part of what someone typed: drops spaces, "http://", a port and any path. */
fun cleanHost(typed: String): String =
    typed.trim().substringAfter("://").substringBefore('/').let { h ->
        if (h.startsWith("[")) h.substringAfter('[').substringBefore(']') // [ipv6]:port
        else if (h.count { it == ':' } == 1) h.substringBefore(':') else h
    }.trim()
