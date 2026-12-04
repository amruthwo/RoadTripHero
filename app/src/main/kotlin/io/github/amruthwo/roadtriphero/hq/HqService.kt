// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.amruthwo.roadtriphero.MainActivity
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.R
import io.github.amruthwo.roadtriphero.RthApp
import io.github.amruthwo.roadtriphero.core.PlaybackState
import io.github.amruthwo.roadtriphero.core.Ports
import io.github.amruthwo.roadtriphero.player.SyncedPlayer
import io.github.amruthwo.roadtriphero.util.setMediaVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps HQ running while the parent uses other apps: the control and media servers,
 * network announcement, and (optionally) playing the audio on this phone for the car stereo.
 */
class HqService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val control = ControlServer()
    private lateinit var media: MediaServer
    private var nsd: NsdManager? = null
    private var nsdListener: NsdManager.RegistrationListener? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var localPlayer: SyncedPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val tapIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n: Notification = NotificationCompat.Builder(this, RthApp.CHANNEL_HQ)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Road Trip Hero HQ is running")
            .setContentText("Tablets can connect and play")
            .setContentIntent(tapIntent)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, 1, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )

        Hq.load()
        media = MediaServer(applicationContext)
        control.start()
        media.start()
        registerNsd()

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wm.createWifiLock(mode, "rth:hq").apply { setReferenceCounted(false); acquire() }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rth:hq").apply { setReferenceCounted(false); acquire() }

        scope.launch {
            while (isActive) {
                Hq.tick()
                delay(250)
            }
        }
        scope.launch {
            combine(Hq.hqPlaysAudio, Hq.masterVolume, Hq.hqAudioOffsetMs, Hq.state, ::LocalAudio).collect { a ->
                if (a.enabled) {
                    val p = localPlayer ?: SyncedPlayer(
                        this@HqService,
                        serverNow = { Hq.now() },
                        baseUrl = { "http://127.0.0.1:${Ports.MEDIA}" },
                    ).also { localPlayer = it }
                    p.audioOffsetMs = a.offsetMs
                    setMediaVolume(this@HqService, a.volume)
                    p.setState(a.state)
                } else {
                    localPlayer?.release()
                    localPlayer = null
                }
            }
        }
    }

    private data class LocalAudio(val enabled: Boolean, val volume: Float, val offsetMs: Int, val state: PlaybackState)

    private fun registerNsd() {
        val mgr = getSystemService(Context.NSD_SERVICE) as NsdManager
        val info = NsdServiceInfo().apply {
            serviceName = "RTH-" + Prefs.deviceName.replace(' ', '-')
            serviceType = Ports.NSD_SERVICE_TYPE
            port = Ports.CONTROL
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
        nsd = mgr
        nsdListener = l
    }

    override fun onDestroy() {
        scope.cancel()
        localPlayer?.release()
        localPlayer = null
        control.stop()
        media.stop()
        nsdListener?.let { l -> runCatching { nsd?.unregisterService(l) } }
        wifiLock?.release()
        wakeLock?.release()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, HqService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, HqService::class.java))
    }
}
