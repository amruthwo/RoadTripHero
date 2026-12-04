// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.amruthwo.roadtriphero.hq.HqService
import io.github.amruthwo.roadtriphero.ui.HqRoot
import io.github.amruthwo.roadtriphero.ui.RthTheme
import io.github.amruthwo.roadtriphero.ui.SetupScreen
import io.github.amruthwo.roadtriphero.ui.TabletRoot

class MainActivity : ComponentActivity() {
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
                    startHq()
                    RthTheme { HqRoot(onLeaveHq = { switchMode(null) }) }
                }
                DeviceMode.TABLET -> RthTheme(forceDark = true) {
                    TabletRoot(activity = this, onLeaveTablet = { switchMode(null) })
                }
            }
        }
    }

    private var hqStarted = false

    private fun startHq() {
        if (hqStarted) return
        hqStarted = true
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        HqService.start(this)
    }
}
