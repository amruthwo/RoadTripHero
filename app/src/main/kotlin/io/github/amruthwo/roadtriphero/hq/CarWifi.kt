// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.WifiCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * HQ's own Wi-Fi network for the car, made with Wi-Fi Direct ("autonomous group owner").
 *
 * Apps can't switch on the phone's regular hotspot, but on Android 10+ they can create a
 * Wi-Fi Direct group with a fixed name and password. Tablets see it as an ordinary Wi-Fi
 * network, so they join it once and reconnect automatically on later trips. It carries no
 * internet, which in a car full of kids is a feature.
 */
object CarWifi {
    /** Wi-Fi Direct network names must start with "DIRECT-" plus two characters. */
    const val SSID = "DIRECT-RT-RoadTripHero"

    sealed interface State {
        data object Off : State
        data object Starting : State
        data class On(val credentials: WifiCredentials, val band: String, val clients: Int) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state

    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 29

    fun credentials() = WifiCredentials(SSID, Prefs.carWifiPassphrase)

    /** The credentials to hand to tablets, if the network is up. */
    fun activeCredentials(): WifiCredentials? = (_state.value as? State.On)?.credentials

    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, requiredPermission()) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context) {
        val app = context.applicationContext
        if (!supported) { _state.value = State.Error("Needs Android 10 or newer on the HQ phone. Use the phone's hotspot instead."); return }
        if (!hasPermission(app)) { _state.value = State.Error("Allow \"Nearby devices\" for Road Trip Hero, then try again."); return }
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wm.isWifiEnabled) { _state.value = State.Error("Turn on Wi-Fi first. It doesn't need to be connected to anything."); return }
        if (_state.value is State.On || _state.value == State.Starting) return
        _state.value = State.Starting
        val mgr = manager ?: (app.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager).also { manager = it }
        val ch = channel ?: mgr.initialize(app, Looper.getMainLooper()) {
            channel = null
            _state.value = State.Error("Wi-Fi Direct stopped. Tap Start to try again.")
        }.also { channel = it }
        // Remove any leftover group (ours or another app's) before creating ours.
        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = create(mgr, ch, preferred = true)
            override fun onFailure(reason: Int) = create(mgr, ch, preferred = true)
        })
    }

    @SuppressLint("MissingPermission", "NewApi")
    private fun create(mgr: WifiP2pManager, ch: WifiP2pManager.Channel, preferred: Boolean) {
        val band = when {
            !preferred -> WifiP2pConfig.GROUP_OWNER_BAND_AUTO
            Prefs.carWifi5Ghz -> WifiP2pConfig.GROUP_OWNER_BAND_5GHZ
            // 2.4 GHz by default: plenty for 480p, and some cheap tablets have no 5 GHz radio.
            else -> WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
        }
        val config = WifiP2pConfig.Builder()
            .setNetworkName(SSID)
            .setPassphrase(Prefs.carWifiPassphrase)
            .setGroupOperatingBand(band)
            .enablePersistentMode(false)
            .build()
        mgr.createGroup(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                // The group takes a moment to come up; then read back what we actually got.
                android.os.Handler(Looper.getMainLooper()).postDelayed({ refresh() }, 800)
            }
            override fun onFailure(reason: Int) {
                if (preferred) create(mgr, ch, preferred = false)
                else _state.value = State.Error("Couldn't start the car Wi-Fi (${reasonText(reason)}).")
            }
        })
    }

    /** Re-reads the group (e.g. to update the connected-tablet count). */
    @SuppressLint("MissingPermission")
    fun refresh() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestGroupInfo(ch) { g: WifiP2pGroup? ->
            if (g == null) {
                if (_state.value is State.On) _state.value = State.Error("The car Wi-Fi stopped. Tap Start to try again.")
                return@requestGroupInfo
            }
            val freq = if (Build.VERSION.SDK_INT >= 29) g.frequency else 0
            val band = when {
                freq in 2400..2500 -> "2.4 GHz"
                freq in 4900..5900 -> "5 GHz"
                freq > 5900 -> "6 GHz"
                else -> ""
            }
            _state.value = State.On(
                WifiCredentials(g.networkName ?: SSID, g.passphrase ?: Prefs.carWifiPassphrase), band, g.clientList.size,
            )
        }
    }

    fun stop() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.removeGroup(ch, null)
        _state.value = State.Off
    }

    private fun reasonText(r: Int) = when (r) {
        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct not supported"
        WifiP2pManager.BUSY -> "Wi-Fi is busy; try again"
        WifiP2pManager.ERROR -> "internal error"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "no service"
        else -> "code $r"
    }

    /** A standard Wi-Fi QR code: most tablet camera apps join the network when they scan it. */
    fun qrText(c: WifiCredentials): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
        return "WIFI:T:WPA;S:${esc(c.ssid)};P:${esc(c.passphrase)};;"
    }
}
