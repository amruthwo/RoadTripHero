// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Wc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.PaddingValues
import io.github.amruthwo.roadtriphero.core.DeviceConfig
import io.github.amruthwo.roadtriphero.core.Folders
import io.github.amruthwo.roadtriphero.core.NoticeKind
import io.github.amruthwo.roadtriphero.hq.DeviceEntry
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.hq.LibraryItem
import kotlinx.coroutines.delay

/** Ready-made messages for the back seat. */
private val QUICK_MESSAGES = listOf(
    "🍎" to "Snack time!",
    "👀" to "Look out the window!",
    "🚻" to "Bathroom break soon!",
    "🍔" to "Lunch stop coming up!",
    "🏁" to "Almost there!",
    "🤫" to "Inside voices, please!",
    "🎶" to "Sing-along time!",
    "❤️" to "We love you!",
)

/** Rest stop, messages and quiet time, under the player on the Remote tab. */
@Composable
fun CarToolsCard() {
    val notice by Hq.notice.collectAsState()
    val sleepAt by Hq.sleepAtNs.collectAsState()
    val afterThis by Hq.stopAfterThis.collectAsState()
    var messaging by remember { mutableStateOf(false) }
    var quietPicking by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (notice.kind) {
                NoticeKind.REST_STOP -> {
                    Text("🚻 Rest stop: everything's paused and the spot is bookmarked.", style = MaterialTheme.typography.bodyLarge)
                    BigButton("Back on the road", Icons.Filled.PlayArrow, Hq::endRestStop)
                }
                NoticeKind.QUIET -> {
                    Text("🌙 Quiet time: the screens are dark.", style = MaterialTheme.typography.bodyLarge)
                    BigButton("End quiet time", Icons.Filled.Bedtime, Hq::endQuiet)
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Rest stop", Icons.Filled.Wc, Modifier.weight(1f), Hq::startRestStop)
                        ToolButton("Message", Icons.Filled.Campaign, Modifier.weight(1f)) { messaging = true }
                        ToolButton("Quiet time", Icons.Filled.Bedtime, Modifier.weight(1f)) { quietPicking = true }
                    }
                    if (sleepAt != null || afterThis) {
                        var left by remember { mutableLongStateOf(0L) }
                        LaunchedEffect(sleepAt) {
                            while (true) { left = ((sleepAt ?: 0L) - Hq.now()) / 60_000_000_000L + 1; delay(5_000) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (afterThis) "🌙 Quiet time after this video" else "🌙 Quiet time in $left min",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                            )
                            TextButton({ Hq.setSleepTimer(null); Hq.setStopAfterThis(false) }) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }
    if (messaging) MessageDialog { messaging = false }
    if (quietPicking) QuietDialog { quietPicking = false }
}

@Composable
private fun ToolButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick, modifier.heightIn(min = 64.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            FitText(label, maxSize = MaterialTheme.typography.labelLarge.fontSize, minSize = 9.sp, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun BigButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(icon, null); Spacer(Modifier.width(8.dp)); Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageDialog(onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Message the back seat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((emoji, msg) in QUICK_MESSAGES) {
                        AssistChip(onClick = { Hq.sendMessage(msg, emoji); onDone() }, label = { Text("$emoji $msg") })
                    }
                }
                OutlinedTextField(text, { text = it.take(120) }, label = { Text("Or write your own") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton({ Hq.sendMessage(text, "💬"); onDone() }, enabled = text.isNotBlank()) { Text("Send") }
        },
        dismissButton = { TextButton(onDone) { Text("Cancel") } },
    )
}

@Composable
private fun QuietDialog(onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Quiet time") },
        text = {
            Column {
                Text("Pauses every screen and turns it dark until you end it.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.padding(4.dp))
                for ((label, action) in listOf<Pair<String, () -> Unit>>(
                    "Now" to Hq::startQuiet,
                    "After this video" to { Hq.setStopAfterThis(true) },
                    "In 15 minutes" to { Hq.setSleepTimer(15) },
                    "In 30 minutes" to { Hq.setSleepTimer(30) },
                    "In 1 hour" to { Hq.setSleepTimer(60) },
                )) {
                    TextButton({ action(); onDone() }, Modifier.fillMaxWidth()) { Text(label, Modifier.fillMaxWidth()) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDone) { Text("Cancel") } },
    )
}

// ------------------------------------------------------------------ per-tablet: own show and folder limits

/** "Watching" on a device card: its own show (with controls) and which folders it may show. */
@Composable
fun DeviceWatchSection(d: DeviceEntry) {
    val cfg = d.config
    val solo by Hq.solo.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var limiting by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Its own show", style = MaterialTheme.typography.bodyLarge)
            Text("Watch something different from everyone else", style = MaterialTheme.typography.bodySmall)
        }
        Switch(cfg.ownShow, { Hq.setOwnShow(d.id, it) })
    }
    if (cfg.ownShow) {
        val s = solo[d.id]
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s?.media?.title ?: "Nothing picked yet", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s?.media != null) {
                    IconButton({ Hq.soloTogglePlay(d.id) }) {
                        Icon(if (s.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.playing) "Pause" else "Play")
                    }
                    IconButton({ Hq.soloNext(d.id) }) { Icon(Icons.Filled.SkipNext, "Next") }
                }
                TextButton({ picking = true }) { Text("Pick") }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Allowed videos", style = MaterialTheme.typography.bodyLarge)
            Text(if (cfg.folders.isEmpty()) "Everything" else "Only " + cfg.folders.joinToString(", ") { it.substringAfterLast('/') },
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton({ limiting = true }) { Text("Change") }
    }
    if (picking) VideoPickerDialog(cfg, onPick = { Hq.soloSelect(d.id, it) }, onDone = { picking = false })
    if (limiting) FolderLimitDialog(cfg, onSave = { f -> Hq.updateDevice(d.id) { it.copy(folders = f) } }, onDone = { limiting = false })
}

/** Pick a video for one screen's own show (only what it's allowed to watch). */
@Composable
private fun VideoPickerDialog(cfg: DeviceConfig, onPick: (LibraryItem) -> Unit, onDone: () -> Unit) {
    val library by Hq.library.collectAsState()
    var query by remember { mutableStateOf("") }
    val items = library.filter { cfg.allows(it.folder) && (query.isBlank() || it.title.contains(query, true) || it.folder.contains(query, true)) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Pick a show for ${cfg.name}") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(items, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(item); onDone() }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Thumbnail(item, Modifier.size(width = 80.dp, height = 45.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (item.folder.isNotEmpty()) Text(item.folder, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDone) { Text("Close") } },
    )
}

/** Choose the folders a screen may show. None ticked = everything. */
@Composable
private fun FolderLimitDialog(cfg: DeviceConfig, onSave: (List<String>) -> Unit, onDone: () -> Unit) {
    val library by Hq.library.collectAsState()
    // Every folder and parent folder in the library, in order.
    val all = library.map { it.folder }.filter { it.isNotEmpty() }
        .flatMap { f -> f.split('/').runningReduce { a, b -> "$a/$b" } }.distinct().sortedWith(io.github.amruthwo.roadtriphero.core.NaturalOrder)
    val chosen = remember { mutableStateListOf<String>().apply { addAll(cfg.folders) } }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("What ${cfg.name} can show") },
        text = {
            Column {
                Text("Tick folders to allow only those. Anything else shows \"Something else is on\" on this screen.",
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                if (all.isEmpty()) Text("Add folders in the Library first.")
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(all) { f ->
                        val coveredByParent = chosen.any { it != f && Folders.isInside(f, it) }
                        Row(Modifier.fillMaxWidth().padding(start = (f.count { it == '/' } * 20).dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(f in chosen || coveredByParent, { on -> if (on) chosen += f else chosen -= f }, enabled = !coveredByParent)
                            Text(f.substringAfterLast('/'))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ onSave(chosen.toList()); onDone() }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton({ onSave(emptyList()); onDone() }) { Text("Allow everything") }
                TextButton(onDone) { Text("Cancel") }
            }
        },
    )
}
