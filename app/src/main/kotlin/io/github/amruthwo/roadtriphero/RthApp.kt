// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class RthApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_HQ, "HQ server", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    companion object {
        const val CHANNEL_HQ = "hq"
        lateinit var instance: RthApp
            private set
    }
}
