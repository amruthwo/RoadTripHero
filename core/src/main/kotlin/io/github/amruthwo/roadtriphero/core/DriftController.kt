// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlin.math.abs

/**
 * Decides how to correct a player that is out of step with where HQ says it should be.
 *
 * Small errors are fixed by nudging playback speed (pitch-corrected by the player, so it
 * is inaudible at a few percent). Large errors are fixed with a seek. Because seeks on slow
 * devices land late, we learn how late they land and aim ahead by that much.
 *
 * Targets: devices playing aloud in the same car must stay within ~20 ms of each other or
 * the audio sounds like an echo.
 */
class DriftController(
    /** Within this, leave speed alone. */
    private val deadbandMs: Double = 8.0,
    /** Start correcting once error exceeds this (hysteresis above the deadband). */
    private val engageMs: Double = 15.0,
    /** Beyond this, seek instead of changing speed. */
    private val seekThresholdMs: Double = 400.0,
    /** Speed correction aims to close the gap in about this long. */
    private val convergeSeconds: Double = 2.5,
    private val maxSpeedDelta: Double = 0.05,
    /** After a seek, ignore errors this long while the decoder settles. */
    private val seekSettleMs: Long = 1500,
) {
    sealed interface Action {
        data class SetSpeed(val speed: Float) : Action
        data class Seek(val positionMs: Long) : Action
        data object None : Action
    }

    /** Learned: how far behind the target a seek tends to land (ms). */
    var seekLatencyMs: Double = 250.0
        private set

    private var correcting = false
    private var currentSpeed = 1.0f
    private var lastSeekAtMs = Long.MIN_VALUE / 2
    private var lastSeekTargetMs = 0L
    private var pendingSeekLearn = false

    /**
     * @param errorMs actual minus expected position; positive means this device is ahead.
     * @param expectedMs where the device should be right now.
     * @param nowMs a monotonic clock for settle timing.
     */
    fun update(errorMs: Double, expectedMs: Long, nowMs: Long): Action {
        val sinceSeek = nowMs - lastSeekAtMs
        if (sinceSeek < seekSettleMs) return Action.None

        if (pendingSeekLearn) {
            // Positive error after the settle window means we overshot the aim; negative means we were still late.
            pendingSeekLearn = false
            seekLatencyMs = (seekLatencyMs - 0.5 * errorMs).coerceIn(0.0, 2000.0)
        }

        val mag = abs(errorMs)
        if (mag > seekThresholdMs) {
            lastSeekAtMs = nowMs
            pendingSeekLearn = true
            correcting = false
            currentSpeed = 1.0f
            lastSeekTargetMs = expectedMs + seekLatencyMs.toLong()
            return Action.Seek(lastSeekTargetMs)
        }

        if (!correcting && mag > engageMs) correcting = true
        if (correcting && mag < deadbandMs) correcting = false

        val target = if (correcting) {
            val delta = (-errorMs / 1000.0 / convergeSeconds).coerceIn(-maxSpeedDelta, maxSpeedDelta)
            // Quantize so we don't hammer the audio pipeline with tiny speed changes.
            (Math.round((1.0 + delta) * 400.0) / 400.0).toFloat()
        } else 1.0f

        return if (target != currentSpeed) {
            currentSpeed = target
            Action.SetSpeed(target)
        } else Action.None
    }

    /** Call when playback is (re)started or the media changes, so stale correction state is dropped. */
    fun reset(nowMs: Long, settle: Boolean = true) {
        correcting = false
        currentSpeed = 1.0f
        pendingSeekLearn = false
        lastSeekAtMs = if (settle) nowMs else Long.MIN_VALUE / 2
    }
}
