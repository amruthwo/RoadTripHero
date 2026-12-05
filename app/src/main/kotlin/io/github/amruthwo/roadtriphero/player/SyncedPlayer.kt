// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.DriftController
import io.github.amruthwo.roadtriphero.core.PlaybackState
import kotlin.math.abs
import kotlin.math.max

/**
 * An ExoPlayer that follows HQ's [PlaybackState].
 *
 * Every 50 ms it works out where playback *should* be (from HQ's clock) and compares it with
 * where the player *is*. Starts are scheduled for an exact HQ time, minus a learned start-up
 * latency; ongoing drift is corrected with tiny speed changes and, for big jumps, seeks.
 *
 * Must be used from the main thread.
 *
 * @param serverNow HQ's clock in ns, or null while clock sync isn't ready yet.
 * @param baseUrl e.g. "http://192.168.43.1:47631", or null when not connected.
 */
class SyncedPlayer(
    context: Context,
    private val serverNow: () -> Long?,
    private val baseUrl: () -> String?,
    private val learnStartLatency: Boolean = true,
) {
    val exo: ExoPlayer = ExoPlayer.Builder(
        context,
        // Let the platform AudioTrack time-stretch: speed changes are then seamless instead of
        // flushing ExoPlayer's audio pipeline (which can crackle).
        DefaultRenderersFactory(context).setEnableAudioTrackPlaybackParams(true),
    )
        .setLoadControl(
            DefaultLoadControl.Builder()
                // Buffer generously: Wi-Fi in a car hiccups, and the files are local to HQ anyway.
                .setBufferDurationsMs(20_000, 90_000, 1_000, 2_000)
                .build()
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ false,
        )
        .build()
        .apply {
            playWhenReady = false
            setSeekParameters(SeekParameters.EXACT)
        }

    private val handler = Handler(Looper.getMainLooper())
    private val drift = DriftController()

    var state: PlaybackState = PlaybackState()
        private set

    /** Positive = this device deliberately plays later (to line up with a slower speaker). */
    var audioOffsetMs: Int = 0

    var volume: Float = 1f
        set(v) { field = v; exo.volume = v }

    // Stats, for the debug overlay and status reports.
    var syncErrorMs: Double = 0.0; private set
    var speed: Float = 1f; private set
    val buffering: Boolean get() = exo.playbackState == Player.STATE_BUFFERING
    val seekLatencyMs: Double get() = drift.seekLatencyMs
    var startLatencyMs: Double = Prefs.startLatencyMs.toDouble(); private set

    private var loadedUrl: String? = null
    private var errEma: Double? = null
    private var scheduledAnchor: Long? = null
    private var learnStartAtMs: Long? = null

    private val startRunnable = Runnable {
        exo.play()
        drift.reset(SystemClock.elapsedRealtime(), settle = true)
        errEma = null
        if (learnStartLatency) learnStartAtMs = SystemClock.elapsedRealtime() + 1_000
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 50)
        }
    }

    init {
        handler.post(tickRunnable)
    }

    fun setState(s: PlaybackState) {
        val old = state
        state = s
        if (old.playing != s.playing || old.anchorServerNs != s.anchorServerNs ||
            old.anchorPositionMs != s.anchorPositionMs || old.media?.id != s.media?.id
        ) {
            handler.removeCallbacks(startRunnable)
            scheduledAnchor = null
            learnStartAtMs = null
            errEma = null
            drift.reset(SystemClock.elapsedRealtime(), settle = false)
        }
        tick()
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        exo.release()
    }

    private fun setSpeed(f: Float) {
        if (f != speed) {
            speed = f
            exo.playbackParameters = PlaybackParameters(f)
        }
    }

    private fun seekIfOff(targetMs: Long, toleranceMs: Long = 30) {
        if (abs(exo.currentPosition - targetMs) > toleranceMs) exo.seekTo(max(0L, targetMs))
    }

    private fun tick() {
        val s = state
        val media = s.media
        if (media == null) {
            if (exo.mediaItemCount > 0) {
                exo.stop()
                exo.clearMediaItems()
                loadedUrl = null
            }
            return
        }
        val base = baseUrl() ?: return
        val url = base + media.path
        if (url != loadedUrl) {
            loadedUrl = url
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
            errEma = null
            drift.reset(SystemClock.elapsedRealtime(), settle = false)
        }

        val now = serverNow() ?: run { if (exo.playWhenReady) exo.pause(); return }
        val nowMs = SystemClock.elapsedRealtime()
        val expected = s.positionAt(now) - audioOffsetMs

        if (!s.playing) {
            handler.removeCallbacks(startRunnable)
            if (exo.playWhenReady) exo.pause()
            setSpeed(1f)
            seekIfOff(expected)
            syncErrorMs = 0.0
            return
        }

        val untilStartMs = (s.anchorServerNs - now) / 1e6
        if (untilStartMs > 0) {
            // Pre-roll: park at the anchor and schedule an exact start.
            if (scheduledAnchor != s.anchorServerNs) {
                if (exo.playWhenReady) exo.pause()
                setSpeed(1f)
                seekIfOff(s.anchorPositionMs - audioOffsetMs)
                if (exo.playbackState == Player.STATE_READY && untilStartMs < 300 + startLatencyMs) {
                    scheduledAnchor = s.anchorServerNs
                    handler.postDelayed(startRunnable, max(0.0, untilStartMs - startLatencyMs).toLong())
                }
            }
            return
        }

        if (!exo.playWhenReady) {
            // Joined late, or wasn't ready in time: start now and let drift correction catch up.
            scheduledAnchor = s.anchorServerNs
            exo.play()
            drift.reset(nowMs, settle = false)
            errEma = null
        }
        if (exo.playbackState != Player.STATE_READY) return

        val err = (exo.currentPosition - expected).toDouble()
        val ema = errEma?.let { it * 0.7 + err * 0.3 } ?: err
        errEma = ema
        syncErrorMs = ema

        learnStartAtMs?.let { at ->
            if (nowMs >= at) {
                learnStartAtMs = null
                if (abs(ema) < 400) {
                    // Negative error = sound started late, so start earlier next time.
                    startLatencyMs = (startLatencyMs - 0.6 * ema).coerceIn(0.0, 1500.0)
                    Prefs.startLatencyMs = startLatencyMs.toFloat()
                }
            }
        }

        when (val a = drift.update(ema, expected, nowMs)) {
            is DriftController.Action.SetSpeed -> setSpeed(a.speed)
            is DriftController.Action.Seek -> {
                setSpeed(1f)
                exo.seekTo(max(0L, a.positionMs))
                errEma = null
            }
            DriftController.Action.None -> {}
        }
    }
}
