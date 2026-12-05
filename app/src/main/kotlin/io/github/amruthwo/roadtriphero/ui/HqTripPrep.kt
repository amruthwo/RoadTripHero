// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.mutableIntStateOf
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.Switch
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.hq.TripPrep

/** Library tab: "3 videos won't play on iPads · Fix" and conversion progress. */
@Composable
fun TripPrepCard() {
    val context = LocalContext.current
    val library by Hq.library.collectAsState()
    val checks by TripPrep.checks.collectAsState()
    val jobs by TripPrep.jobs.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(library) { TripPrep.checkAll(context) }
    if (library.isEmpty()) return
    val ids = library.map { it.id }.toSet()
    val ipad = checks.filter { it.key in ids && TripPrep.Issue.IPAD in it.value.issues }.size
    val heavy = checks.filter { it.key in ids && TripPrep.Issue.HEAVY in it.value.issues }.size
    val running = jobs.filter { it.status == TripPrep.Status.WAITING || it.status == TripPrep.Status.CONVERTING || it.status == TripPrep.Status.SAVING || it.status == TripPrep.Status.SWAPPING }
    Card(onClick = { open = true }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AutoFixHigh, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Trip Prep", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        running.isNotEmpty() -> running.first().let { "Converting ${it.title}… ${it.progress}%" } +
                            if (running.size > 1) " (+${running.size - 1} more)" else ""
                        ipad + heavy == 0 && checks.keys.containsAll(ids) -> "Every video should play everywhere. 👍"
                        ipad + heavy == 0 -> "Checking videos…"
                        else -> listOfNotNull(
                            ipad.takeIf { it > 0 }?.let { "$it won't play on iPads" },
                            heavy.takeIf { it > 0 }?.let { "$it heavy for older tablets" },
                        ).joinToString(" · ")
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton({ open = true }) { Text(if (ipad + heavy > 0) "Fix" else "Open") }
        }
    }
    if (open) TripPrepDialog { open = false }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TripPrepDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val library by Hq.library.collectAsState()
    val checks by TripPrep.checks.collectAsState()
    val jobs by TripPrep.jobs.collectAsState()
    var quality by remember { mutableStateOf(TripPrep.Quality.HD720) }
    var showAll by remember { mutableStateOf(false) }
    // Nothing ticked to start: pick a few, or use the quick picks.
    val chosen = remember { mutableStateListOf<String>() }
    val notConverted = library.filter { it.originalUri == null }
    val ipad = notConverted.filter { TripPrep.Issue.IPAD in (checks[it.id]?.issues ?: emptySet()) }.map { it.id }
    val heavy = notConverted.filter { TripPrep.Issue.HEAVY in (checks[it.id]?.issues ?: emptySet()) }.map { it.id }
    val needs = notConverted.filter { checks[it.id]?.issues?.isNotEmpty() == true }
    val shown = if (showAll) notConverted else needs
    val converted = library.filter { it.originalUri != null }
    var accessTick by remember { mutableIntStateOf(0) }
    var accessNote by remember { mutableStateOf<String?>(null) }
    val needAccess = remember(chosen.toList(), accessTick) { TripPrep.rootsNeedingAccess(context, library.filter { it.id in chosen }) }
    val allowFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            accessNote = if (TripPrep.grantWrite(context, uri)) null else "That's a different folder. Pick the one named below."
            accessTick++
            TripPrep.moveOldCopies(context)
        }
    }
    LaunchedEffect(Unit) { TripPrep.cleanOrphans(context); TripPrep.moveOldCopies(context) }
    val free = remember(jobs) { TripPrep.freeBytes(context) }
    val needed = library.filter { it.id in chosen }.sumOf { TripPrep.estimateBytes(it, quality) }
    val size = { b: Long -> Formatter.formatShortFileSize(context, b) }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Trip Prep") },
                    navigationIcon = { IconButton(onClose) { Icon(Icons.Filled.Close, "Close") } },
                )
            },
            bottomBar = {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${chosen.size} picked · about ${size(needed)} · ${size(free)} free on this phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (needed > free) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { TripPrep.enqueue(context, library.filter { it.id in chosen }, quality); chosen.clear() },
                        enabled = chosen.isNotEmpty() && needed < free && needAccess.isEmpty(), modifier = Modifier.fillMaxWidth(),
                    ) { Text("Convert ${chosen.size} video${if (chosen.size == 1) "" else "s"}") }
                }
            },
        ) { pad ->
            LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text("Makes MP4 copies that play on every tablet and iPad, using the phone's video hardware. " +
                        "Each copy is saved next to its original, named like \"Movie (RTH 720p).mp4\", and plays in its place. " +
                        "Your original files stay as they are; Undo deletes the copy. " +
                        "Keep HQ open while it works; it's quicker with the phone plugged in.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (needAccess.isNotEmpty()) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("To save copies next to the originals, Trip Prep needs permission to add files to " +
                                (if (needAccess.size == 1) "this folder" else "these folders") +
                                ". Tap Allow, then choose the same folder and tap \"Use this folder\".",
                                style = MaterialTheme.typography.bodyMedium)
                            accessNote?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                            needAccess.forEach { root ->
                                OutlinedButton({ allowFolder.launch(Uri.parse(root.treeUri)) }) { Text("Allow \"${root.name}\"") }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TripPrep.Quality.entries.forEach { q ->
                            FilterChip(quality == q, { quality = q }, label = { Text(q.label.substringBefore(" (")) })
                        }
                    }
                }
                if (jobs.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Converting", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(TripPrep::clearFinished) { Text("Clear finished") }
                        }
                    }
                    items(jobs, key = { "job:" + it.id }) { j ->
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(j.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when (j.status) {
                                        TripPrep.Status.WAITING -> "Waiting"
                                        TripPrep.Status.CONVERTING -> "${j.progress}%"
                                        TripPrep.Status.SAVING -> "Saving next to the original…"
                                        TripPrep.Status.SWAPPING -> "Ready · switches over once it's off screen"
                                        TripPrep.Status.DONE -> "Done ✓"
                                        TripPrep.Status.FAILED -> "Failed"
                                        TripPrep.Status.CANCELLED -> "Cancelled"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                if (j.status == TripPrep.Status.WAITING || j.status == TripPrep.Status.CONVERTING) {
                                    IconButton({ TripPrep.cancel(j.id) }) { Icon(Icons.Filled.Close, "Cancel") }
                                }
                            }
                            if (j.status == TripPrep.Status.CONVERTING) LinearProgressIndicator({ j.progress / 100f }, Modifier.fillMaxWidth())
                            j.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2) }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text(if (showAll) "All videos (${shown.size})" else "Need fixing (${needs.size})",
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text("Show all", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(8.dp))
                        Switch(showAll, { showAll = it; if (!it) chosen.retainAll(needs.map { n -> n.id }.toSet()) })
                    }
                }
                item {
                    // Quick picks: each replaces what's ticked.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val pick = { ids: Collection<String> -> chosen.clear(); chosen.addAll(ids); Unit }
                        if (ipad.isNotEmpty()) AssistChip({ pick(ipad) }, { Text("Won't play on iPads (${ipad.size})") })
                        if (heavy.isNotEmpty()) AssistChip({ pick(heavy) }, { Text("Heavy (${heavy.size})") })
                        if (ipad.isNotEmpty() && heavy.isNotEmpty()) AssistChip({ pick((ipad + heavy).distinct()) }, { Text("Both (${(ipad + heavy).distinct().size})") })
                        if (chosen.isNotEmpty()) AssistChip({ chosen.clear() }, { Text("Select none") })
                    }
                }
                if (shown.isEmpty()) item { Text("Nothing needs fixing. 👍", style = MaterialTheme.typography.bodyMedium) }
                items(shown, key = { it.id }) { item ->
                    val c = checks[item.id]
                    val on = item.id in chosen
                    Row(Modifier.fillMaxWidth().clickable { if (on) chosen -= item.id else chosen += item.id }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { if (it) chosen += item.id else chosen -= item.id })
                        Thumbnail(item, Modifier.size(width = 80.dp, height = 45.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    if (item.width > 0) "${minOf(item.width, item.height)}p" else null,
                                    c?.sizeBytes?.takeIf { it > 0 }?.let(size),
                                ).joinToString(" · ") + (c?.issues?.takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ") { it.label } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (c?.issues?.isNotEmpty() == true) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
                if (converted.isNotEmpty()) {
                    item { Text("Converted (${converted.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                    items(converted, key = { "c:" + it.id }) { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Thumbnail(item, Modifier.size(width = 80.dp, height = 45.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${minOf(item.width, item.height)}p MP4", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton({ TripPrep.undo(context, item) }, enabled = !Hq.isShowing(item.id)) { Text("Undo") }
                        }
                    }
                }
            }
        }
    }
}
