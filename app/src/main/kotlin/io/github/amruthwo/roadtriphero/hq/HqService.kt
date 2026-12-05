// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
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
import android.util.Log
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps HQ running while the parent uses other apps: the control and media servers,
 * the car Wi-Fi, network announcement, Android media controls, and (optionally) playing
 * the audio on this phone for the car stereo.
 */
@OptIn(UnstableApi::class)
class HqService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val control = ControlServer()
    private lateinit var media: MediaServer
    private var nsd: NsdManager? = null
    private var nsdListener: NsdManager.RegistrationListener? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var localPlayer: SyncedPlayer? = null
    private lateinit var remotePlayer: HqRemotePlayer
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Hq.load()
        remotePlayer = HqRemotePlayer(this, scope)
        session = MediaSession.Builder(this, remotePlayer)
            .setId("rth-hq")
            .setSessionActivity(openAppIntent())
            .build()

        Trip.load()
        goForeground(withLocation = false)

        media = MediaServer(applicationContext)
        control.start()
        media.start()
        registerNsd()
        if (Prefs.carWifiAutoStart && CarWifi.supported && CarWifi.hasPermission(this)) CarWifi.start(this)

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wm.createWifiLock(mode, "rth:hq").apply { setReferenceCounted(false); acquire() }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rth:hq").apply { setReferenceCounted(false); acquire() }

        scope.launch {
            var n = 0
            while (isActive) {
                Hq.tick()
                if (++n % 20 == 0) CarWifi.refresh() // every ~5 s: tablet count
                delay(250)
            }
        }
        // "Are we there yet?": GPS only while a trip is set (and the user allowed location).
        scope.launch { Trip.destination.collect { updateLocationTracking() } }
        // Keep Android's media controls and our notification in step with HQ.
        scope.launch {
            combine(Hq.state, Hq.catalog) { _, _ -> Unit }.collect { remotePlayer.refresh() }
        }
        scope.launch {
            // Only re-post the notification when something shown in it changes (not on every tablet status report).
            combine(Hq.state, Hq.devices, CarWifi.state) { s, d, w ->
                listOf(s.media?.title, s.playing, d.values.count { it.online }, w is CarWifi.State.On)
            }.distinctUntilChanged().collect {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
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

    private var tracking = false
    private val locationListener = android.location.LocationListener { loc -> Trip.onLocation(loc.latitude, loc.longitude) }

    private fun goForeground(withLocation: Boolean) {
        var type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        if (withLocation && Build.VERSION.SDK_INT >= 29) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: Exception) {
            // Android refuses location type unless the app is visible when it's added; carry on without it.
            Log.i("RTH-HQ", "foreground with location refused: $e")
            if (withLocation) ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        }
    }

    /** Starts or stops GPS to match whether a trip is set. Safe to call any time (e.g. after permission is granted). */
    @android.annotation.SuppressLint("MissingPermission")
    private fun updateLocationTracking() {
        val want = Trip.destination.value != null && hasLocationPermission(this)
        if (want == tracking) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        if (want) {
            goForeground(withLocation = true)
            for (provider in listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)) {
                if (!runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) continue
                lm.getLastKnownLocation(provider)?.let { Trip.onLocation(it.latitude, it.longitude) }
                lm.requestLocationUpdates(provider, 5_000L, 25f, locationListener, mainLooper)
            }
            tracking = true
        } else {
            lm.removeUpdates(locationListener)
            goForeground(withLocation = false)
            tracking = false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LOCATION) updateLocationTracking()
        when (intent?.action) {
            ACTION_TOGGLE -> Hq.togglePlay()
            ACTION_NEXT -> Hq.next()
            ACTION_PREVIOUS -> Hq.previous()
            ACTION_BACK10 -> Hq.skipBy(-10_000)
            ACTION_FWD10 -> Hq.skipBy(10_000)
        }
        return START_STICKY
    }

    private data class LocalAudio(val enabled: Boolean, val volume: Float, val offsetMs: Int, val state: PlaybackState)

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, HqService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("PrivateResource")
    private fun buildNotification(): Notification {
        val s = Hq.state.value
        val online = Hq.devices.value.values.count { it.online }
        val tablets = when (online) { 0 -> "No tablets connected"; 1 -> "1 tablet"; else -> "$online tablets" }
        val wifi = (CarWifi.state.value as? CarWifi.State.On)?.let { " · Car Wi-Fi on" } ?: ""
        val b = NotificationCompat.Builder(this, RthApp.CHANNEL_HQ)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s.media?.title ?: "Road Trip Hero HQ")
            .setContentText(tablets + wifi)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        if (s.media != null) {
            // Android 13+ draws the buttons from the media session; these are for older phones.
            b.addAction(R.drawable.ic_skip_previous, "Previous", action(ACTION_PREVIOUS, 1))
            b.addAction(
                if (s.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (s.playing) "Pause" else "Play", action(ACTION_TOGGLE, 2),
            )
            b.addAction(R.drawable.ic_skip_next, "Next", action(ACTION_NEXT, 3))
            b.setStyle(MediaStyleNotificationHelper.MediaStyle(session).setShowActionsInCompactView(0, 1, 2))
        }
        return b.build()
    }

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
        runCatching { (getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager).removeUpdates(locationListener) }
        scope.cancel()
        session.release()
        remotePlayer.release()
        localPlayer?.release()
        localPlayer = null
        CarWifi.stop()
        control.stop()
        media.stop()
        nsdListener?.let { l -> runCatching { nsd?.unregisterService(l) } }
        wifiLock?.release()
        wakeLock?.release()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val ACTION_LOCATION = "rth.location"

        fun hasLocationPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

        /** Call after the user grants location, so a running HQ starts tracking. */
        fun locationPermissionChanged(context: Context) {
            context.startService(Intent(context, HqService::class.java).setAction(ACTION_LOCATION))
        }
        private const val ACTION_TOGGLE = "rth.toggle"
        private const val ACTION_NEXT = "rth.next"
        private const val ACTION_PREVIOUS = "rth.previous"
        private const val ACTION_BACK10 = "rth.back10"
        private const val ACTION_FWD10 = "rth.fwd10"

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, HqService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, HqService::class.java))
    }
}
