// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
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
    /** "" for top level, else e.g. "Movies/Pixar". */
    val folder: String = "",
    /** Set once Trip Prep has converted it: the file it was made from ([uri] is then the converted copy). */
    val originalUri: String? = null,
) {
    fun toMediaInfo() = MediaInfo(id = id, title = title, durationMs = durationMs, path = "/media/$id", folder = folder)
}

/** A folder the user added; rescanned by "Refresh" to pick up new videos. */
@Serializable
data class LibraryRoot(val treeUri: String, val name: String)

object Library {
    private val videoExtensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp", "ts", "avi", "mpg", "mpeg")

    /** Builds a library entry for a video the user picked, keeping read access across reboots. */
    fun fromUri(context: Context, uri: Uri, folder: String = "", fileName: String? = null): LibraryItem? {
        if (fileName == null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val title = (fileName ?: context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        })?.substringBeforeLast('.') ?: uri.lastPathSegment ?: "Video"
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            LibraryItem(idFor(uri), uri.toString(), title, dur, w, h, folder)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    /** Display name of a folder the user picked. */
    fun rootName(context: Context, treeUri: Uri): String {
        val doc = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        return context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.replace('/', '-') ?: "Folder"
    }

    /**
     * Finds every video under a folder the user picked, keeping subfolders as library folders
     * ("<root>/<sub>/..."). Slow (reads each file's length and size): call off the main thread.
     * Videos whose ids are in [skip] are not re-read.
     */
    fun scanTree(context: Context, treeUri: Uri, rootPath: String, skip: Set<String>, onProgress: (Int) -> Unit): List<LibraryItem> {
        keepAccess(context, treeUri)
        val out = mutableListOf<LibraryItem>()
        fun walk(docId: String, path: String) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            val entries = context.contentResolver.query(children, cols, null, null, null)?.use { c ->
                buildList<Triple<String, String, String>> { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "")) }
            } ?: return
            for ((id, name, mime) in entries) {
                if (name.startsWith(".")) continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walk(id, "$path/${name.replace('/', '-')}")
                } else if (mime.startsWith("video/") || name.substringAfterLast('.', "").lowercase() in videoExtensions) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    if (idFor(uri) in skip) continue
                    fromUri(context, uri, folder = path, fileName = name)?.let { out += it; onProgress(out.size) }
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(treeUri), rootPath)
        return out
    }

    /** Keeps access to a picked folder across reboots: read and write (Trip Prep saves copies there) when granted. */
    fun keepAccess(context: Context, treeUri: Uri) {
        val cr = context.contentResolver
        runCatching { cr.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { cr.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    }

    /** Ids that mean "already in the library": each video's id and the id of the file it plays now (a Trip Prep copy). */
    fun knownIds(items: List<LibraryItem>): Set<String> = items.flatMap { listOf(it.id, idFor(Uri.parse(it.uri))) }.toSet()

    fun idFor(uri: Uri): String =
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

/** Adding and refreshing whole folders. */
object FolderImport {
    /** Adds a folder the user picked, with all its subfolders. Returns how many videos were added. */
    fun add(context: Context, treeUri: Uri, onProgress: (Int) -> Unit): Int {
        val roots = io.github.amruthwo.roadtriphero.Prefs.libraryRoots
        val existing = roots.firstOrNull { it.treeUri == treeUri.toString() }
        val name = existing?.name ?: run {
            val base = Library.rootName(context, treeUri)
            val taken = roots.map { it.name }.toSet() + Hq.library.value.map { it.folder.substringBefore('/') }
            generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { it !in taken }
        }
        val known = Library.knownIds(Hq.library.value)
        val items = Library.scanTree(context, treeUri, name, known, onProgress)
        if (existing == null) io.github.amruthwo.roadtriphero.Prefs.libraryRoots = roots + LibraryRoot(treeUri.toString(), name)
        Hq.addToLibrary(items)
        return items.size
    }

    /** Rescans every added folder for new videos. Returns how many were added. */
    fun refreshAll(context: Context, onProgress: (Int) -> Unit): Int {
        var total = 0
        for (root in io.github.amruthwo.roadtriphero.Prefs.libraryRoots) {
            val known = Library.knownIds(Hq.library.value)
            val items = runCatching {
                Library.scanTree(context, Uri.parse(root.treeUri), root.name, known) { onProgress(total + it) }
            }.getOrDefault(emptyList())
            Hq.addToLibrary(items)
            total += items.size
        }
        return total
    }
}
