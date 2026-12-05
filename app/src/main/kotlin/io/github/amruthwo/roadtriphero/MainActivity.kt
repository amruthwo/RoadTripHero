// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero

import android.Manifest
import android.content.Intent
import android.os.Build
import android.widget.Toast
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.amruthwo.roadtriphero.hq.CarWifi
import io.github.amruthwo.roadtriphero.hq.HqService
import io.github.amruthwo.roadtriphero.hq.Trip
import io.github.amruthwo.roadtriphero.ui.HqRoot
import io.github.amruthwo.roadtriphero.ui.RthTheme
import io.github.amruthwo.roadtriphero.ui.SetupScreen
import io.github.amruthwo.roadtriphero.ui.TabletRoot

class MainActivity : ComponentActivity() {
    private val hqPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // Now that "Nearby devices" may be granted, bring up the car Wi-Fi.
            if (Prefs.carWifiAutoStart && CarWifi.hasPermission(this)) CarWifi.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            var mode by remember { mutableStateOf(Prefs.deviceMode) }
            val switchMode: (DeviceMode?) -> Unit = { m ->
                if (m != DeviceMode.HQ) HqService.stop(this)
                Prefs.deviceMode = m
                mode = m
            }
            when (mode) {
                null -> RthTheme { SetupScreen(onChosen = { m, name ->
                    Prefs.deviceName = name
                    switchMode(m)
                }) }
                DeviceMode.HQ -> {
                    // Runs every time HQ mode is (re)entered, so stopping and re-choosing HQ restarts the servers.
                    LaunchedEffect(Unit) { startHq() }
                    RthTheme { HqRoot(onLeaveHq = { switchMode(null) }) }
                }
                DeviceMode.TABLET -> RthTheme(forceDark = true) {
                    TabletRoot(activity = this, onLeaveTablet = { switchMode(null) })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** A place shared from a map app (text, or a geo: link) becomes HQ's trip destination, after a confirm. */
    private fun handleShare(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
                .joinToString("\n").ifBlank { null }
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        if (Prefs.deviceMode != DeviceMode.HQ) {
            Toast.makeText(this, "Open Road Trip Hero on the HQ phone to set a destination.", Toast.LENGTH_LONG).show()
            return
        }
        Trip.handleShared(text)
    }

    private var askedHqPermissions = false

    private fun startHq() {
        HqService.start(this)
        if (askedHqPermissions) return
        askedHqPermissions = true
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (CarWifi.supported) add(CarWifi.requiredPermission())
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) hqPermissions.launch(wanted.toTypedArray())
    }
}
