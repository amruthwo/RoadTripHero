// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.tablet

import android.content.Context
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.WifiCredentials

/**
 * Saves HQ's car Wi-Fi on this tablet, so a tablet set up at home (on the house Wi-Fi)
 * joins the car network by itself on the trip.
 */
object CarWifiJoin {
    fun remember(context: Context, c: WifiCredentials): Boolean {
        val key = c.ssid + "\n" + c.passphrase
        if (Prefs.savedCarWifi == key) return true
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ok = try {
            if (Build.VERSION.SDK_INT >= 29) {
                // Android shows a one-time "allow suggested networks?" prompt.
                val s = WifiNetworkSuggestion.Builder().setSsid(c.ssid).setWpa2Passphrase(c.passphrase).build()
                val r = wm.addNetworkSuggestions(listOf(s))
                r == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS ||
                    r == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE
            } else {
                @Suppress("DEPRECATION")
                val conf = WifiConfiguration().apply {
                    SSID = "\"${c.ssid}\""
                    preSharedKey = "\"${c.passphrase}\""
                }
                @Suppress("DEPRECATION")
                val id = wm.addNetwork(conf)
                @Suppress("DEPRECATION")
                if (id != -1) { wm.enableNetwork(id, false); wm.saveConfiguration() }
                id != -1
            }
        } catch (e: Exception) {
            false
        }
        if (ok) Prefs.savedCarWifi = key
        return ok
    }
}
