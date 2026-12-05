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

    // --- Tablet ---
    var lastHqHost: String?
        get() = sp.getString("lastHqHost", null)
        set(v) = sp.edit { putString("lastHqHost", v) }

    var manualHqHost: String?
        get() = sp.getString("manualHqHost", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit { putString("manualHqHost", v) }

    /** Learned: how long before the target time we must call play() for sound to start on time. */
    var startLatencyMs: Float
        get() = sp.getFloat("startLatencyMs", 120f)
        set(v) = sp.edit { putFloat("startLatencyMs", v) }

    // --- HQ ---
    private val devicesSer = MapSerializer(String.serializer(), DeviceConfig.serializer())
    private val librarySer = ListSerializer(LibraryItem.serializer())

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

    /** The car Wi-Fi password. Generated once and kept, so tablets remember the network. */
    val carWifiPassphrase: String
        get() = sp.getString("carWifiPass", null) ?: run {
            val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
            val rnd = java.security.SecureRandom()
            val p = (1..12).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
            sp.edit { putString("carWifiPass", p) }
            p
        }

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
