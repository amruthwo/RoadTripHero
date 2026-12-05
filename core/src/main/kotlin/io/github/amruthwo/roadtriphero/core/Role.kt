// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlinx.serialization.Serializable

/** Access levels. HQ is the parent's phone; the other three are assigned to tablets by HQ. */
@Serializable
enum class Role(
    val displayName: String,
    val canPlayPause: Boolean,
    val canSeek: Boolean,
    val canBrowse: Boolean,
    val canStartGames: Boolean,
    val canPlayGames: Boolean,
    val seesEta: Boolean,
    val touchLocked: Boolean,
) {
    HQ("HQ", true, true, true, true, true, true, false),
    NAVIGATOR("Navigator", true, true, true, true, true, true, false),
    PASSENGER("Passenger", true, false, false, false, true, true, false),
    CAR_SEAT("Car Seat", false, false, false, false, false, false, true);

    fun allows(action: CommandAction): Boolean = when (action) {
        CommandAction.PLAY, CommandAction.PAUSE -> canPlayPause
        CommandAction.SEEK, CommandAction.NEXT, CommandAction.PREVIOUS -> canSeek
        CommandAction.SELECT, CommandAction.PLAY_INDEX,
        CommandAction.QUEUE_ADD, CommandAction.QUEUE_REMOVE, CommandAction.QUEUE_MOVE, CommandAction.QUEUE_ADD_FOLDER,
        CommandAction.BOOKMARK_ADD, CommandAction.BOOKMARK_GOTO, CommandAction.BOOKMARK_DELETE -> canBrowse
    }
}

/** What a device does with its own audio. */
@Serializable
enum class AudioMode(val displayName: String) {
    /** Always play out loud (e.g. the one tablet feeding the car stereo). */
    SPEAKER("Speaker"),
    /** Muted unless headphones are plugged in or connected. The safe default. */
    HEADPHONES_ONLY("Headphones only"),
    /** Never play audio. */
    MUTED("Muted"),
}
