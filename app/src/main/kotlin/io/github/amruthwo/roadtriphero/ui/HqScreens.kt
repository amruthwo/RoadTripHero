// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.Image as LogoImage
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.height
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.R
import io.github.amruthwo.roadtriphero.core.FolderEntry
import io.github.amruthwo.roadtriphero.core.Folders
import io.github.amruthwo.roadtriphero.hq.FolderImport
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.hq.Library
import io.github.amruthwo.roadtriphero.hq.LibraryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class HqTab(val label: String) { REMOTE("Remote"), LIBRARY("Library"), DEVICES("Devices"), SETTINGS("Settings"), GAMES("Games") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HqRoot(onLeaveHq: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(HqTab.REMOTE) }
    var touring by rememberSaveable { mutableStateOf(!Prefs.hqTourSeen) }
    if (touring) {
        Tour(hqTour, onDone = { Prefs.hqTourSeen = true; touring = false })
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(painterResource(R.drawable.rth_logo), "Road Trip Hero", Modifier.height(40.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(tab.label)
                }
            })
        },
        bottomBar = {
          Column {
            if (tab != HqTab.GAMES) HqJoinBanner(onOpenGames = { tab = HqTab.GAMES })
            NavigationBar {
                NavigationBarItem(tab == HqTab.REMOTE, { tab = HqTab.REMOTE },
                    icon = { Icon(Icons.Filled.Movie, null) }, label = { Text("Remote") })
                NavigationBarItem(tab == HqTab.LIBRARY, { tab = HqTab.LIBRARY },
                    icon = { Icon(Icons.Filled.VideoLibrary, null) }, label = { Text("Library") })
                NavigationBarItem(tab == HqTab.GAMES, { tab = HqTab.GAMES },
                    icon = { Icon(Icons.Filled.SportsEsports, null) }, label = { Text("Games") })
                NavigationBarItem(tab == HqTab.DEVICES, { tab = HqTab.DEVICES },
                    icon = { Icon(Icons.Filled.Devices, null) }, label = { Text("Devices") })
                NavigationBarItem(tab == HqTab.SETTINGS, { tab = HqTab.SETTINGS },
                    icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
            }
          }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                HqTab.REMOTE -> RemoteScreen(onOpenLibrary = { tab = HqTab.LIBRARY })
                HqTab.LIBRARY -> LibraryScreen()
                HqTab.GAMES -> HqGamesScreen()
                HqTab.DEVICES -> DevicesScreen()
                HqTab.SETTINGS -> HqSettingsScreen(onLeaveHq, onTour = { touring = true })
            }
        }
    }
}

@Composable
private fun rememberPosition(): Long {
    var pos by remember { mutableLongStateOf(Hq.position()) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = Hq.position()
            delay(250)
        }
    }
    return pos
}

@Composable
fun Thumbnail(item: LibraryItem?, modifier: Modifier) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item?.id) {
        value = item?.let { withContext(Dispatchers.IO) { Library.thumbnail(context, it)?.asImageBitmap() } }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Filled.Movie, null, Modifier.align(Alignment.Center))
    }
}

@Composable
private fun SectionHeader(text: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
private fun RemoteScreen(onOpenLibrary: () -> Unit) {
    val state by Hq.state.collectAsState()
    val catalog by Hq.catalog.collectAsState()
    val library by Hq.library.collectAsState()
    val hqAudio by Hq.hqPlaysAudio.collectAsState()
    val volume by Hq.masterVolume.collectAsState()
    val pos = rememberPosition()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val byId = library.associateBy { it.id }
    val current = byId[state.media?.id]

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(current, Modifier.size(width = 112.dp, height = 63.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(state.media?.title ?: "Nothing selected", style = MaterialTheme.typography.titleMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                when {
                                    state.waitingFor.isNotEmpty() -> "Waiting for a slow tablet to catch up…"
                                    state.playing -> "Playing"
                                    state.media != null -> "Paused"
                                    else -> "Pick something in the Library"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { Hq.addBookmark() }, enabled = state.media != null) {
                            Icon(Icons.Filled.BookmarkAdd, "Bookmark this spot")
                        }
                    }
                    val dur = (state.media?.durationMs ?: 0L).coerceAtLeast(1L)
                    Slider(
                        value = dragging ?: (pos.toFloat() / dur).coerceIn(0f, 1f),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { Hq.seek((it * dur).toLong()) }; dragging = null },
                        enabled = state.media != null,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(dragging?.let { (it * dur).toLong() } ?: pos), style = MaterialTheme.typography.labelMedium)
                        Text(formatTime(state.media?.durationMs ?: 0), style = MaterialTheme.typography.labelMedium)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = Hq::previous, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.SkipPrevious, "Previous") }
                        IconButton(onClick = { Hq.skipBy(-10_000) }, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.Replay10, "Back 10 seconds") }
                        FilledIconButton(onClick = Hq::togglePlay, modifier = Modifier.size(72.dp), enabled = state.media != null) {
                            Icon(if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                if (state.playing) "Pause" else "Play", Modifier.size(40.dp))
                        }
                        IconButton(onClick = { Hq.skipBy(10_000) }, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.Forward10, "Forward 10 seconds") }
                        IconButton(onClick = Hq::next, modifier = Modifier.size(56.dp)) { Icon(Icons.Filled.SkipNext, "Next") }
                    }
                    HorizontalDivider()
                    Text("Volume, all devices", style = MaterialTheme.typography.labelLarge)
                    Slider(value = volume, onValueChange = { Hq.masterVolume.value = it }, onValueChangeFinished = { Hq.pushAllConfigs() })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Play audio on this phone", style = MaterialTheme.typography.bodyLarge)
                            Text("For the car stereo, over Bluetooth or a cable", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = hqAudio, onCheckedChange = { Hq.hqPlaysAudio.value = it; Hq.pushAllConfigs() })
                    }
                }
            }
        }

        item { CarToolsCard() }
        item { TripCard() }

        item {
            SectionHeader("Up next") {
                if (catalog.playlist.size > catalog.currentIndex + 1) TextButton(onClick = Hq::clearUpNext) { Text("Clear") }
                TextButton(onClick = onOpenLibrary) { Icon(Icons.Filled.Add, null); Text(" Add") }
            }
        }
        if (catalog.playlist.isEmpty()) {
            item { Text("Nothing queued. Add videos from the Library to play them one after another.", style = MaterialTheme.typography.bodyMedium) }
        }
        itemsIndexed(catalog.playlist, key = { i, id -> "$i:$id" }) { i, id ->
            PlaylistRow(
                index = i, item = byId[id], isCurrent = i == catalog.currentIndex, isPast = i < catalog.currentIndex,
                isFirst = i == 0, isLast = i == catalog.playlist.lastIndex,
            )
        }

        if (catalog.bookmarks.isNotEmpty()) {
            item { SectionHeader("Bookmarks") }
            items(catalog.bookmarks, key = { it.id }) { b ->
                Card(
                    onClick = { Hq.goToBookmark(b.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bookmark, null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.label, style = MaterialTheme.typography.bodyLarge)
                            Text("${b.mediaTitle} · ${formatTime(b.positionMs)}", style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { Hq.deleteBookmark(b.id) }) { Icon(Icons.Filled.Close, "Delete bookmark") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(index: Int, item: LibraryItem?, isCurrent: Boolean, isPast: Boolean, isFirst: Boolean, isLast: Boolean) {
    Card(
        onClick = { Hq.playIndex(index) },
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(item, Modifier.size(width = 80.dp, height = 45.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item?.title ?: "Missing video", style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                    color = if (isPast) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                Text((if (isCurrent) "Now playing · " else "") + formatTime(item?.durationMs ?: 0), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { Hq.queueMove(index, index - 1) }, enabled = !isFirst) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
            IconButton(onClick = { Hq.queueMove(index, index + 1) }, enabled = !isLast) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
            IconButton(onClick = { Hq.queueRemove(index) }, enabled = !isCurrent) { Icon(Icons.Filled.Delete, "Remove") }
        }
    }
}

@Composable
private fun LibraryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library by Hq.library.collectAsState()
    val catalog by Hq.catalog.collectAsState()
    val state by Hq.state.collectAsState()
    var path by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf<FolderEntry?>(null) }
    val byId = library.associateBy { it.id }
    val searching = query.isNotBlank()
    val (folders, videos) = if (searching) emptyList<FolderEntry>() to Folders.search(catalog.library, query)
        else Folders.list(catalog.library, path)
    // If the folder we're in was removed, go back up to one that still exists.
    LaunchedEffect(catalog.library, path) {
        if (path.isNotEmpty() && catalog.library.none { Folders.isInside(it.folder, path) }) path = Folders.parent(path)
    }
    BackHandler(enabled = path.isNotEmpty() || searching) { if (searching) query = "" else path = Folders.parent(path) }

    fun runImport(label: String, block: suspend () -> Int) {
        busy = label
        scope.launch {
            val n = withContext(Dispatchers.IO) { runCatching { block() }.getOrDefault(0) }
            busy = if (n == 0) "No new videos found." else null
            if (n == 0) { delay(2500); busy = null }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) runImport("Adding videos…") {
            val items = uris.mapNotNull { Library.fromUri(context, it) }
            Hq.addToLibrary(items)
            items.size
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runImport("Looking for videos…") {
            FolderImport.add(context, uri) { n -> busy = "Adding videos… $n found" }
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { folderPicker.launch(null) }, enabled = busy == null) {
                    Icon(Icons.Filled.CreateNewFolder, null); Text(" Add folder")
                }
                OutlinedButton(onClick = { filePicker.launch(arrayOf("video/*")) }, enabled = busy == null) {
                    Icon(Icons.Filled.Add, null); Text(" Add videos")
                }
                Spacer(Modifier.weight(1f))
                if (Prefs.libraryRoots.isNotEmpty()) {
                    IconButton(onClick = {
                        runImport("Checking folders for new videos…") { FolderImport.refreshAll(context) { n -> busy = "Adding videos… $n found" } }
                    }, enabled = busy == null) { Icon(Icons.Filled.Refresh, "Check folders for new videos") }
                }
            }
        }
        busy?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
        if (library.isNotEmpty()) item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search videos") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (searching) IconButton({ query = "" }) { Icon(Icons.Filled.Close, "Clear search") } },
            )
        }
        if (searching) {
            item { Text(if (videos.isEmpty()) "No videos match." else "${videos.size} found", style = MaterialTheme.typography.bodySmall) }
        }
        if (path.isEmpty() && !searching) item { TripPrepCard() }
        if (path.isNotEmpty() && !searching) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { path = Folders.parent(path) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up one folder") }
                    Text(path.replace("/", " › "), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { Hq.queueAddFolder(path) }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add this folder to Up next") }
                }
            }
        }
        if (library.isEmpty()) {
            item {
                Text("Add a folder of videos (subfolders are kept), or pick single videos. Tap a video to play it now, " +
                    "or + to add it (or a whole folder) to Up next.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(folders, key = { "f:" + it.path }) { f ->
            Card(onClick = { path = f.path }) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Folder, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${f.videoCount} video${if (f.videoCount == 1) "" else "s"} · ${formatTime(f.totalDurationMs)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { Hq.queueAddFolder(f.path) }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add folder to Up next") }
                    IconButton(onClick = { confirmRemove = f }) { Icon(Icons.Filled.Delete, "Remove folder from library") }
                }
            }
        }
        items(videos, key = { it.id }) { m ->
            val item = byId[m.id] ?: return@items
            Card(onClick = { Hq.select(item) }) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumbnail(item, Modifier.size(width = 112.dp, height = 63.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text((if (searching && m.folder.isNotEmpty()) m.folder.replace("/", " › ") + " · " else "") +
                            formatTime(item.durationMs) + (if (item.height > 0) " · ${item.height}p" else "") +
                            (if (item.id == state.media?.id) " · now playing" else ""), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { Hq.queueAdd(item.id) }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to Up next") }
                    IconButton(onClick = { Hq.removeFromLibrary(item.id) }) { Icon(Icons.Filled.Delete, "Remove from library") }
                }
            }
        }
    }

    confirmRemove?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove \"${f.name}\"?") },
            text = { Text("${f.videoCount} video${if (f.videoCount == 1) "" else "s"} will be removed from the library. The files stay on this phone.") },
            confirmButton = { TextButton(onClick = { Hq.removeFolder(f.path); confirmRemove = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
        )
    }
}
