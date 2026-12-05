// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.CommandAction
import io.github.amruthwo.roadtriphero.core.FolderEntry
import io.github.amruthwo.roadtriphero.core.Folders
import io.github.amruthwo.roadtriphero.core.MediaInfo
import io.github.amruthwo.roadtriphero.tablet.Tablet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private object ThumbCache {
    val cache = LruCache<String, ImageBitmap>(60)

    suspend fun load(url: String): ImageBitmap? = cache.get(url) ?: withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 3_000
            c.readTimeout = 10_000
            try { c.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap() } finally { c.disconnect() }
        }.getOrNull()?.also { cache.put(url, it) }
    }
}

@Composable
private fun RemoteThumb(mediaId: String, modifier: Modifier) {
    val img by produceState<ImageBitmap?>(null, mediaId) { value = Tablet.thumbUrl(mediaId)?.let { ThumbCache.load(it) } }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Filled.Movie, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, color: Color, size: Dp = 56.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (enabled) color else color.copy(alpha = 0.3f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Kid.Ink, modifier = Modifier.size(size * 0.55f)) }
}

private enum class BrowseTab(val label: String, val color: Color) {
    UP_NEXT("Up next", Kid.Yellow), ALL("All videos", Kid.Teal), BOOKMARKS("Bookmarks", Kid.Purple)
}

/** Navigator's big-button browser: what's queued, everything on HQ, and bookmarks. */
@Composable
fun BrowsePanel(onClose: () -> Unit) {
    val catalog by Tablet.catalog.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var folderPath by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val byId = catalog.library.associateBy { it.id }
    fun send(c: Command) = Tablet.send(c)

    Column(Modifier.fillMaxSize().background(Color(0xF0101014)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BrowseTab.entries.forEachIndexed { i, t ->
                Box(
                    Modifier.clip(RoundedCornerShape(28.dp)).background(if (tab == i) t.color else Color.White.copy(alpha = 0.12f))
                        .clickable { tab = i }.padding(horizontal = 22.dp, vertical = 14.dp),
                ) { Text(t.label, color = if (tab == i) Kid.Ink else Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.weight(1f))
            RoundIcon(Icons.Filled.Close, "Close", Color.White, onClick = onClose)
        }
        Spacer(Modifier.height(16.dp))
        when (BrowseTab.entries[tab]) {
            BrowseTab.UP_NEXT -> {
                if (catalog.playlist.isEmpty()) EmptyText("Nothing in Up next yet. Add some from All videos!")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(catalog.playlist, key = { i, id -> "$i:$id" }) { i, id ->
                        // Videos this screen isn't allowed to show stay out of its list.
                        val m = byId[id] ?: return@itemsIndexed
                        val current = i == catalog.currentIndex
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (current) Kid.Yellow.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                                .clickable { send(Command(CommandAction.PLAY_INDEX, index = i)) }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RemoteThumb(id, Modifier.width(128.dp).aspectRatio(16f / 9f))
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.title, color = Color.White, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (current) FontWeight.Bold else null)
                                Text(if (current) "Playing now" else formatTime(m.durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RoundIcon(Icons.Filled.KeyboardArrowUp, "Move up", Kid.Teal, enabled = i > 0) {
                                    send(Command(CommandAction.QUEUE_MOVE, index = i, toIndex = i - 1))
                                }
                                RoundIcon(Icons.Filled.KeyboardArrowDown, "Move down", Kid.Teal, enabled = i < catalog.playlist.lastIndex) {
                                    send(Command(CommandAction.QUEUE_MOVE, index = i, toIndex = i + 1))
                                }
                                RoundIcon(Icons.Filled.Delete, "Remove", Kid.Red, enabled = !current) {
                                    send(Command(CommandAction.QUEUE_REMOVE, index = i))
                                }
                            }
                        }
                    }
                }
            }
            BrowseTab.ALL -> {
                if (catalog.library.isEmpty()) EmptyText("No videos on HQ yet.")
                val searching = query.isNotBlank()
                val (folders, videos) = if (searching) emptyList<FolderEntry>() to Folders.search(catalog.library, query)
                    else Folders.list(catalog.library, folderPath)
                if (catalog.library.isNotEmpty()) {
                    TextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp), singleLine = true,
                        placeholder = { Text("Search", fontSize = 20.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp),
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = { if (searching) IconButton({ query = "" }) { Icon(Icons.Filled.Close, "Clear search") } },
                        shape = RoundedCornerShape(28.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.White.copy(alpha = 0.12f), unfocusedContainerColor = Color.White.copy(alpha = 0.12f),
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                            focusedLeadingIconColor = Color.White, unfocusedLeadingIconColor = Color.White.copy(alpha = 0.7f),
                            focusedTrailingIconColor = Color.White, unfocusedTrailingIconColor = Color.White,
                            focusedPlaceholderColor = Color.White.copy(alpha = 0.6f), unfocusedPlaceholderColor = Color.White.copy(alpha = 0.6f),
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Kid.Yellow,
                        ),
                    )
                    if (searching && videos.isEmpty()) EmptyText("Nothing matches \"${query.trim()}\".")
                }
                if (folderPath.isNotEmpty() && !searching) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                        RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Color.White) { folderPath = Folders.parent(folderPath) }
                        Spacer(Modifier.width(16.dp))
                        Text(Folders.name(folderPath), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(
                            Modifier.clip(RoundedCornerShape(28.dp)).background(Kid.Teal)
                                .clickable { send(Command(CommandAction.QUEUE_ADD_FOLDER, folder = folderPath)) }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, tint = Kid.Ink)
                            Text("  Add all to Up next", color = Kid.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(220.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(folders, key = { "f:" + it.path }) { f -> FolderTile(f, onOpen = { folderPath = f.path }) }
                    items(videos, key = { it.id }) { m -> VideoTile(m, onPlay = {
                        send(Command(CommandAction.SELECT, mediaId = m.id)); onClose()
                    }, onQueue = { send(Command(CommandAction.QUEUE_ADD, mediaId = m.id)) }) }
                }
            }
            BrowseTab.BOOKMARKS -> {
                if (catalog.bookmarks.isEmpty()) EmptyText("No bookmarks yet. Tap the bookmark button while watching to save a spot.")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(catalog.bookmarks, key = { it.id }) { b ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f))
                                .clickable { send(Command(CommandAction.BOOKMARK_GOTO, bookmarkId = b.id)); onClose() }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Bookmark, null, tint = Kid.Purple, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(b.label, color = Color.White, fontSize = 20.sp)
                                Text("${b.mediaTitle} · ${formatTime(b.positionMs)}", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            RoundIcon(Icons.Filled.Delete, "Delete", Kid.Red) { send(Command(CommandAction.BOOKMARK_DELETE, bookmarkId = b.id)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.8f), fontSize = 20.sp, modifier = Modifier.padding(24.dp))
}

@Composable
private fun FolderTile(f: FolderEntry, onOpen: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).clickable(onClick = onOpen).padding(8.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Kid.Purple.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Folder, null, tint = Kid.Yellow, modifier = Modifier.size(72.dp)) }
        Text(f.name, color = Color.White, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text("${f.videoCount} video${if (f.videoCount == 1) "" else "s"}", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
    }
}

@Composable
private fun VideoTile(m: MediaInfo, onPlay: () -> Unit, onQueue: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).clickable(onClick = onPlay).padding(8.dp)) {
        Box {
            RemoteThumb(m.id, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Box(Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(Kid.Yellow), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, "Play now", tint = Kid.Ink, modifier = Modifier.size(34.dp))
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.title, color = Color.White, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(formatTime(m.durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            }
            RoundIcon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Up next", Kid.Teal, size = 48.dp, onClick = onQueue)
        }
    }
}
