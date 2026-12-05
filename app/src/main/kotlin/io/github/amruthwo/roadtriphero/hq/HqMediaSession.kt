// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * A "remote control" Player for Android's media controls (notification, lock screen,
 * quick settings, Bluetooth buttons, car head unit). It plays nothing itself; it mirrors
 * HQ's playlist and state and turns button presses into HQ commands.
 */
@UnstableApi
class HqRemotePlayer(private val context: Context, private val scope: CoroutineScope) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val artwork = ConcurrentHashMap<String, ByteArray>()
    private val artworkLoading = ConcurrentHashMap.newKeySet<String>()

    private val commands = Player.Commands.Builder().addAll(
        COMMAND_PLAY_PAUSE, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        COMMAND_SEEK_TO_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
        COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA,
    ).build()

    /** Call when HQ's state or catalog changes. */
    fun refresh() = invalidateState()

    override fun getState(): State {
        val s = Hq.state.value
        val cat = Hq.catalog.value
        val media = s.media
        val b = State.Builder()
            .setAvailableCommands(commands)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
        if (media == null) {
            return b.setPlaybackState(STATE_IDLE).setPlayWhenReady(false, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build()
        }
        val usePlaylist = cat.currentIndex in cat.playlist.indices && cat.playlist[cat.currentIndex] == media.id
        val ids = if (usePlaylist) cat.playlist else listOf(media.id)
        val items = ids.mapIndexed { i, id ->
            val info = cat.library.firstOrNull { it.id == id } ?: media.takeIf { it.id == id }
            MediaItemData.Builder("$i:$id")
                .setMediaItem(MediaItem.Builder().setMediaId(id).build())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(info?.title ?: "Video")
                        .setArtist("Road Trip Hero")
                        .apply { artworkFor(id)?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                        .build()
                )
                .setDurationUs((info?.durationMs ?: 0) * 1000)
                .setIsSeekable(true)
                .build()
        }
        return b.setPlaylist(items)
            .setCurrentMediaItemIndex(if (usePlaylist) cat.currentIndex else 0)
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(s.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(PositionSupplier { Hq.position() })
            .build()
    }

    private fun artworkFor(id: String): ByteArray? {
        artwork[id]?.let { return it }
        if (artworkLoading.add(id)) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    Hq.libraryItem(id)?.let { Library.thumbnail(context, it) }?.let { bmp ->
                        ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                    }
                }
                if (bytes != null) {
                    artwork[id] = bytes
                    invalidateState()
                }
            }
        }
        return null
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) Hq.play() else Hq.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> Hq.next()
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> Hq.previous()
            COMMAND_SEEK_TO_MEDIA_ITEM -> {
                if (mediaItemIndex != Hq.catalog.value.currentIndex) Hq.playIndex(mediaItemIndex)
                else Hq.seek(positionMs.coerceAtLeast(0))
            }
            else -> Hq.seek(positionMs.coerceAtLeast(0))
        }
        return Futures.immediateVoidFuture()
    }
}
