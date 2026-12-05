// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

object Battery {
    /** (percent, charging) */
    fun read(context: Context): Pair<Int, Boolean> {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1 to false
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return (level * 100 / scale) to charging
    }
}

object Net {
    /** IPv4 addresses of this device, for showing on the HQ settings screen. */
    fun localIpv4(): List<Pair<String, String>> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { ni.name to it.hostAddress!! } }
    }.getOrDefault(emptyList())

    /**
     * When a tablet is on the phone's hotspot, the phone is the Wi-Fi gateway, so this is
     * usually HQ's address with no discovery needed.
     */
    @Suppress("DEPRECATION")
    fun wifiGateway(context: Context): String? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val gw = wm.dhcpInfo?.gateway ?: return null
        if (gw == 0) return null
        return "${gw and 0xff}.${gw shr 8 and 0xff}.${gw shr 16 and 0xff}.${gw shr 24 and 0xff}"
    }
}

/** Tracks whether headphones (wired, USB or Bluetooth) are connected. */
class HeadphoneMonitor(context: Context) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val _connected = MutableStateFlow(check())
    val connected: StateFlow<Boolean> = _connected
    private val _bluetooth = MutableStateFlow(checkBluetooth())
    /** Bluetooth audio is connected: its delay (often 100–300 ms) may need a nudge. */
    val bluetooth: StateFlow<Boolean> = _bluetooth

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { refresh() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { refresh() }
    }

    init { am.registerAudioDeviceCallback(callback, null) }

    fun release() = am.unregisterAudioDeviceCallback(callback)

    private fun refresh() { _connected.value = check(); _bluetooth.value = checkBluetooth() }

    private fun checkBluetooth(): Boolean {
        val types = mutableSetOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= 31) types += AudioDeviceInfo.TYPE_BLE_HEADSET
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }
    }

    private fun check(): Boolean {
        val types = mutableSetOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        )
        if (Build.VERSION.SDK_INT >= 26) types += AudioDeviceInfo.TYPE_USB_HEADSET
        if (Build.VERSION.SDK_INT >= 31) types += AudioDeviceInfo.TYPE_BLE_HEADSET
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }
    }
}

/** Sets the media stream volume from a 0..1 fraction. */
fun setMediaVolume(context: Context, fraction: Float) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val target = Math.round(fraction.coerceIn(0f, 1f) * max)
    if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }
}
