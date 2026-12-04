// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import io.github.amruthwo.roadtriphero.core.MediaInfo
import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class LibraryItem(
    val id: String,
    val uri: String,
    val title: String,
    val durationMs: Long,
    val width: Int = 0,
    val height: Int = 0,
) {
    fun toMediaInfo() = MediaInfo(id = id, title = title, durationMs = durationMs, path = "/media/$id")
}

object Library {
    /** Builds a library entry for a video the user picked, keeping read access across reboots. */
    fun fromUri(context: Context, uri: Uri): LibraryItem? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val title = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.substringBeforeLast('.') ?: uri.lastPathSegment ?: "Video"
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            LibraryItem(idFor(uri), uri.toString(), title, dur, w, h)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun idFor(uri: Uri): String =
        MessageDigest.getInstance("SHA-1").digest(uri.toString().toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }

    private val thumbs = LruCache<String, Bitmap>(40)

    /** Slow: call off the main thread. */
    fun thumbnail(context: Context, item: LibraryItem): Bitmap? {
        thumbs.get(item.id)?.let { return it }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, Uri.parse(item.uri))
            val at = (item.durationMs * 1000 / 10).coerceAtLeast(0) // 10% in, past black intros
            val frame = mmr.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scaled = Bitmap.createScaledBitmap(frame, 320, (320f * frame.height / frame.width).toInt().coerceAtLeast(1), true)
            if (scaled != frame) frame.recycle()
            thumbs.put(item.id, scaled)
            scaled
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}
