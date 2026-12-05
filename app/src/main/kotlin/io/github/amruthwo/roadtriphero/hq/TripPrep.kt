// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.hq

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private const val TAG = "RTH-Prep"

/**
 * Trip Prep: finds videos that won't play everywhere (MKV on iPads, 1080p HEVC on old tablets) and
 * converts them on the phone to MP4 (H.264 + AAC) at a chosen size. The original file is kept; the
 * converted copy lives in the app's own storage and can be undone.
 */
@OptIn(UnstableApi::class)
object TripPrep {
    enum class Issue(val label: String) {
        IPAD("Won't play on iPads"),
        HEAVY("Heavy for older tablets"),
    }

    data class Check(
        val container: String,
        val videoCodec: String?,
        val audioCodec: String?,
        val width: Int,
        val height: Int,
        val sizeBytes: Long,
        val issues: Set<Issue>,
    )

    enum class Quality(val label: String, val height: Int?, val videoBitrate: Int) {
        SAME("Same size", null, 0),
        HD720("720p (good for most tablets)", 720, 2_500_000),
        SD480("480p (smallest)", 480, 1_200_000),
    }

    enum class Status { WAITING, CONVERTING, SWAPPING, DONE, FAILED, CANCELLED }

    data class JobState(val id: String, val title: String, val quality: Quality, val status: Status, val progress: Int = 0, val error: String? = null)

    private val _checks = MutableStateFlow<Map<String, Check>>(emptyMap())
    /** Check results by library id (uri-specific: re-checked when a video is converted). */
    val checks: StateFlow<Map<String, Check>> = _checks
    private val checkedUri = mutableMapOf<String, String>()

    private val _jobs = MutableStateFlow<List<JobState>>(emptyList())
    val jobs: StateFlow<List<JobState>> = _jobs

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runner: Job? = null
    @Volatile private var current: Transformer? = null

    // ------------------------------------------------------------------ checking

    /** Checks every library video not checked yet. Slow-ish (opens each file): runs off the main thread. */
    suspend fun checkAll(context: Context) = withContext(Dispatchers.IO) {
        for (item in Hq.library.value) {
            if (checkedUri[item.id] == item.uri) continue
            val c = runCatching { check(context, item) }.getOrNull() ?: continue
            checkedUri[item.id] = item.uri
            _checks.update { it + (item.id to c) }
        }
    }

    private fun check(context: Context, item: LibraryItem): Check {
        val uri = Uri.parse(item.uri)
        val cr = context.contentResolver
        var container = cr.getType(uri)?.takeIf { it.startsWith("video/") }
        if (container == null) {
            val mmr = MediaMetadataRetriever()
            container = try { mmr.setDataSource(context, uri); mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) }
            catch (e: Exception) { null } finally { runCatching { mmr.release() } }
        }
        var video: String? = null; var audio: String? = null
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && video == null) video = mime
                if (mime.startsWith("audio/") && audio == null) audio = mime
            }
        } catch (e: Exception) {
            Log.i(TAG, "can't read ${item.title}: $e")
        } finally {
            ex.release()
        }
        val size = cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
            ?: cr.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
        val c = (container ?: "").lowercase()
        val okContainer = c.isEmpty() || c in setOf("video/mp4", "video/quicktime", "video/3gpp", "video/x-m4v", "video/mpeg4")
        val okVideo = video == null || video == MimeTypes.VIDEO_H264 || video == MimeTypes.VIDEO_H265
        val okAudio = audio == null || audio in setOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3)
        val shortSide = minOf(item.width, item.height).takeIf { it > 0 } ?: item.height
        val heavy = shortSide > 720 || video in setOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_AV1)
        val issues = buildSet {
            if (!(okContainer && okVideo && okAudio)) add(Issue.IPAD)
            if (heavy) add(Issue.HEAVY)
        }
        return Check(c, video, audio, item.width, item.height, size, issues)
    }

    // ------------------------------------------------------------------ space

    private fun outDir(context: Context): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "converted").apply { mkdirs() }

    fun freeBytes(context: Context): Long = runCatching { StatFs(outDir(context).path).availableBytes }.getOrDefault(0L)

    /** Rough size of the converted file. */
    fun estimateBytes(item: LibraryItem, quality: Quality): Long {
        val secs = item.durationMs / 1000
        val videoBps = if (quality.videoBitrate > 0) quality.videoBitrate.toLong()
        else (_checks.value[item.id]?.sizeBytes?.takeIf { secs > 0 }?.let { it * 8 / secs } ?: 3_000_000L)
        return (videoBps + 128_000) * secs / 8
    }

    // ------------------------------------------------------------------ converting

    fun enqueue(context: Context, items: List<LibraryItem>, quality: Quality) {
        val app = context.applicationContext
        _jobs.update { jobs ->
            jobs.filter { it.status == Status.WAITING || it.status == Status.CONVERTING || it.status == Status.SWAPPING } +
                items.filter { i -> jobs.none { it.id == i.id && it.status in setOf(Status.WAITING, Status.CONVERTING, Status.SWAPPING) } }
                    .map { JobState(it.id, it.title, quality, Status.WAITING) }
        }
        if (runner?.isActive != true) runner = scope.launch { runQueue(app) }
    }

    fun cancel(id: String) {
        val j = _jobs.value.firstOrNull { it.id == id } ?: return
        if (j.status == Status.CONVERTING) current?.cancel()
        setJob(id) { it.copy(status = Status.CANCELLED) }
    }

    fun clearFinished() = _jobs.update { l -> l.filter { it.status == Status.WAITING || it.status == Status.CONVERTING || it.status == Status.SWAPPING } }

    private fun setJob(id: String, f: (JobState) -> JobState) = _jobs.update { l -> l.map { if (it.id == id) f(it) else it } }

    private suspend fun runQueue(context: Context) {
        while (true) {
            val job = _jobs.value.firstOrNull { it.status == Status.WAITING } ?: return
            val item = Hq.libraryItem(job.id)
            if (item == null) { setJob(job.id) { it.copy(status = Status.FAILED, error = "Removed from the library") }; continue }
            setJob(job.id) { it.copy(status = Status.CONVERTING, progress = 0) }
            val out = File(outDir(context), "${item.id}-${job.quality.name.lowercase()}-${System.currentTimeMillis()}.mp4")
            val error = convert(context, item, job.quality, out)
            if (_jobs.value.firstOrNull { it.id == job.id }?.status == Status.CANCELLED) { out.delete(); continue }
            if (error != null) {
                out.delete()
                setJob(job.id) { it.copy(status = Status.FAILED, error = error) }
                continue
            }
            // Don't change a file while someone is watching it: swap once it's not on any screen.
            setJob(job.id) { it.copy(status = Status.SWAPPING, progress = 100) }
            while (Hq.isShowing(item.id)) delay(5_000)
            val fresh = Hq.libraryItem(item.id) ?: run { out.delete(); continue }
            val (w, h) = withContext(Dispatchers.IO) { dimensions(context, out) }
            val oldConverted = fresh.uri.takeIf { fresh.originalUri != null }
            Hq.replaceLibraryItem(fresh.copy(uri = Uri.fromFile(out).toString(), width = w, height = h,
                originalUri = fresh.originalUri ?: fresh.uri))
            oldConverted?.let { deleteOurFile(context, it) }
            setJob(job.id) { it.copy(status = Status.DONE) }
            withContext(Dispatchers.IO) { checkAll(context) }
        }
    }

    /** Converts on the main thread (Transformer needs a looper); returns an error message or null. */
    private suspend fun convert(context: Context, item: LibraryItem, quality: Quality, out: File): String? {
        val encoders = DefaultEncoderFactory.Builder(context).apply {
            if (quality.videoBitrate > 0) setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(quality.videoBitrate).build())
        }.build()
        val videoEffects = quality.height?.let { h ->
            // Only shrink: never blow a small video up.
            val short = minOf(item.width, item.height).takeIf { it > 0 } ?: Int.MAX_VALUE
            if (short > h) listOf(Presentation.createForShortSide(h)) else emptyList()
        } ?: emptyList()
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(item.uri)))
            .setEffects(Effects(emptyList(), videoEffects)).build()
        return suspendCancellableCoroutine { cont ->
            val t = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoders)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(null)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        Log.w(TAG, "convert ${item.title} failed", exportException)
                        if (cont.isActive) cont.resume(exportException.message ?: "Couldn't convert this one")
                    }
                })
                .build()
            current = t
            t.start(edited, out.absolutePath)
            val holder = ProgressHolder()
            val poll = scope.launch {
                while (true) {
                    delay(500)
                    if (_jobs.value.firstOrNull { it.id == item.id }?.status == Status.CANCELLED) {
                        t.cancel(); if (cont.isActive) cont.resume("Cancelled"); break
                    }
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) setJob(item.id) { it.copy(progress = holder.progress) }
                }
            }
            cont.invokeOnCancellation { poll.cancel(); t.cancel() }
        }.also { current = null; }
    }

    private fun dimensions(context: Context, f: File): Pair<Int, Int> {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(f.absolutePath)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) h to w else w to h
        } catch (e: Exception) { 0 to 0 } finally { runCatching { mmr.release() } }
    }

    private fun deleteOurFile(context: Context, uri: String) {
        val path = Uri.parse(uri).path ?: return
        if (Uri.parse(uri).scheme == "file" && path.startsWith(outDir(context).path)) File(path).delete()
    }

    /** Goes back to the original file and deletes the converted copy. */
    fun undo(context: Context, item: LibraryItem) {
        val original = item.originalUri ?: return
        if (Hq.isShowing(item.id)) return
        Hq.replaceLibraryItem(item.copy(uri = original, originalUri = null))
        deleteOurFile(context, item.uri)
        scope.launch { checkAll(context) }
    }

    /** Deletes converted copies no video uses any more (e.g. after removing it from the library). */
    fun cleanOrphans(context: Context) {
        if (_jobs.value.any { it.status == Status.CONVERTING || it.status == Status.SWAPPING }) return
        val used = Hq.library.value.mapNotNull { Uri.parse(it.uri).takeIf { u -> u.scheme == "file" }?.path }.toSet()
        outDir(context).listFiles()?.filter { it.path !in used }?.forEach { it.delete() }
    }

    /** Space used by converted copies. */
    fun usedBytes(context: Context): Long = outDir(context).listFiles()?.sumOf { it.length() } ?: 0L
}
