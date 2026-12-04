// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.AudioMode
import io.github.amruthwo.roadtriphero.core.Role
import io.github.amruthwo.roadtriphero.hq.DeviceEntry
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.hq.Library
import io.github.amruthwo.roadtriphero.hq.LibraryItem
import io.github.amruthwo.roadtriphero.update.Updater
import io.github.amruthwo.roadtriphero.util.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private enum class HqTab(val label: String) { REMOTE("Remote"), DEVICES("Devices"), SETTINGS("Settings") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HqRoot(onLeaveHq: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(HqTab.REMOTE) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("RTH · " + tab.label) }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == HqTab.REMOTE, { tab = HqTab.REMOTE },
                    icon = { Icon(Icons.Filled.Movie, null) }, label = { Text("Remote") })
                NavigationBarItem(tab == HqTab.DEVICES, { tab = HqTab.DEVICES },
                    icon = { Icon(Icons.Filled.Devices, null) }, label = { Text("Devices") })
                NavigationBarItem(tab == HqTab.SETTINGS, { tab = HqTab.SETTINGS },
                    icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                HqTab.REMOTE -> RemoteScreen()
                HqTab.DEVICES -> DevicesScreen()
                HqTab.SETTINGS -> HqSettingsScreen(onLeaveHq)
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
private fun Thumbnail(item: LibraryItem?, modifier: Modifier) {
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
private fun RemoteScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Hq.state.collectAsState()
    val library by Hq.library.collectAsState()
    val hqAudio by Hq.hqPlaysAudio.collectAsState()
    val volume by Hq.masterVolume.collectAsState()
    val pos = rememberPosition()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val current = state.media?.let { m -> library.firstOrNull { it.id == m.id } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val items = withContext(Dispatchers.IO) { uris.mapNotNull { Library.fromUri(context, it) } }
            Hq.addToLibrary(items)
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(current, Modifier.size(width = 112.dp, height = 63.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(state.media?.title ?: "Nothing selected", style = MaterialTheme.typography.titleMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val waiting = state.waitingFor.isNotEmpty()
                            Text(
                                when {
                                    waiting -> "Waiting for a slow tablet to catch up…"
                                    state.playing -> "Playing"
                                    state.media != null -> "Paused"
                                    else -> "Pick a video below"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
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
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, null)
                Text("  Library", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }) {
                    Icon(Icons.Filled.Add, null)
                    Text(" Add videos")
                }
            }
        }
        if (library.isEmpty()) {
            item { Text("Add videos from this phone. They play in this order, one after another.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(library, key = { it.id }) { item ->
            val isCurrent = item.id == state.media?.id
            ListItem(
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { Hq.select(item) },
                leadingContent = { Thumbnail(item, Modifier.size(width = 96.dp, height = 54.dp)) },
                headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(formatTime(item.durationMs) + (if (item.height > 0) " · ${item.height}p" else "") +
                        (if (isCurrent) " · now playing" else ""))
                },
                trailingContent = {
                    IconButton(onClick = { Hq.removeFromLibrary(item.id) }) { Icon(Icons.Filled.Delete, "Remove") }
                },
            )
        }
    }
}

@Composable
private fun DevicesScreen() {
    val devices by Hq.devices.collectAsState()
    val wait by Hq.waitForSlowest.collectAsState()
    val stats by Hq.showSyncStats.collectAsState()
    val list = devices.values.sortedWith(compareByDescending<DeviceEntry> { it.online }.thenBy { it.config.name })

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    SettingSwitch("Wait for the slowest tablet", "Pause everyone if one tablet is still loading", wait) {
                        Hq.waitForSlowest.value = it; Hq.pushAllConfigs()
                    }
                    SettingSwitch("Show sync stats on tablets", "For testing: timing numbers in a corner", stats) {
                        Hq.showSyncStats.value = it; Hq.pushAllConfigs()
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    "No tablets yet. On each tablet: connect to this phone's hotspot (or the same Wi-Fi), " +
                        "install Road Trip Hero and choose \"back-seat tablet\". It will find HQ by itself.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(list, key = { it.id }) { DeviceCard(it) }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DeviceCard(d: DeviceEntry) {
    var renaming by remember { mutableStateOf(false) }
    val cfg = d.config
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (d.online) Kid.Teal else MaterialTheme.colorScheme.outline))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(cfg.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(d.hello?.model, d.hello?.let { "Android API ${it.sdkInt}" },
                            d.hello?.appVersionName?.let { "v$it" }, if (!d.online) "offline" else null).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                d.status?.takeIf { d.online && it.batteryPercent >= 0 }?.let { s ->
                    Icon(if (s.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd, null, Modifier.size(18.dp))
                    Text("${s.batteryPercent}%", style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, "Rename") }
            }
            d.status?.takeIf { d.online }?.let { s ->
                val err = abs(s.syncErrorMs)
                Text(
                    "Sync ${if (s.buffering) "loading…" else "${s.syncErrorMs} ms"} · ping ${"%.0f".format(s.clockRttMs)} ms · " +
                        "speed ${"%.3f".format(s.playbackSpeed)}x" + if (s.audible) " · 🔊" else " · 🔇",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = when {
                        s.buffering || err > 100 -> MaterialTheme.colorScheme.error
                        err > 25 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
            }
            val roles = listOf(Role.NAVIGATOR, Role.PASSENGER, Role.CAR_SEAT)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                roles.forEachIndexed { i, r ->
                    SegmentedButton(
                        selected = cfg.role == r,
                        onClick = { Hq.updateDevice(d.id) { it.copy(role = r) } },
                        shape = SegmentedButtonDefaults.itemShape(i, roles.size),
                    ) { Text(r.displayName, maxLines = 1) }
                }
            }
            Text("Sound", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioMode.entries.forEach { m ->
                    FilterChip(selected = cfg.audioMode == m, onClick = { Hq.updateDevice(d.id) { it.copy(audioMode = m) } },
                        label = { Text(m.displayName) })
                }
            }
            Slider(
                value = cfg.volume, onValueChange = { v -> Hq.updateDevice(d.id) { it.copy(volume = v) } },
                enabled = cfg.audioMode != AudioMode.MUTED,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Audio timing", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { Hq.updateDevice(d.id) { it.copy(audioOffsetMs = it.audioOffsetMs - 10) } }) { Text("−10 ms") }
                Text("${cfg.audioOffsetMs} ms", fontFamily = FontFamily.Monospace)
                TextButton(onClick = { Hq.updateDevice(d.id) { it.copy(audioOffsetMs = it.audioOffsetMs + 10) } }) { Text("+10 ms") }
            }
            if (!d.online) {
                TextButton(onClick = { Hq.forgetDevice(d.id) }) { Text("Forget this tablet") }
            }
        }
    }
    if (renaming) {
        var text by remember { mutableStateOf(cfg.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename tablet") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) Hq.updateDevice(d.id) { it.copy(name = text.trim()) }
                    renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HqSettingsScreen(onLeaveHq: () -> Unit) {
    val context = LocalContext.current
    val offset by Hq.hqAudioOffsetMs.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hotspot", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Turn on this phone's Wi-Fi hotspot and connect each tablet to it once. " +
                            "Tablets remember it and reconnect by themselves on later trips.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = {
                        val tether = Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
                        try { context.startActivity(tether) } catch (e: ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                        } catch (e: SecurityException) {
                            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                        }
                    }) { Text("Open hotspot settings") }
                    Text("HQ addresses (type one into a tablet if it can't find HQ):", style = MaterialTheme.typography.bodySmall)
                    Net.localIpv4().forEach { (iface, ip) ->
                        Text("$ip   ($iface)", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This phone's audio timing", style = MaterialTheme.typography.titleMedium)
                    Text("If the car stereo sounds ahead of or behind the tablets, nudge it here.", style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { Hq.hqAudioOffsetMs.value = offset - 10; Hq.pushAllConfigs() }) { Text("−10 ms") }
                        Text("$offset ms", fontFamily = FontFamily.Monospace)
                        TextButton(onClick = { Hq.hqAudioOffsetMs.value = offset + 10; Hq.pushAllConfigs() }) { Text("+10 ms") }
                    }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Updates", style = MaterialTheme.typography.titleMedium)
                    UpdateSection()
                    Text("Tablets connected to HQ can update straight from this phone, no internet needed.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("About", style = MaterialTheme.typography.titleMedium)
                    Text("Road Trip Hero ${BuildConfig.VERSION_NAME} · ${Prefs.deviceName}", style = MaterialTheme.typography.bodyMedium)
                    Text("Free software under the GNU GPL v3 or later.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}")))
                    }) { Text("Source code on GitHub") }
                    OutlinedButton(onClick = { confirmLeave = true }) { Text("Stop HQ and change device type") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Stop HQ?") },
            text = { Text("All tablets will stop playing.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; onLeaveHq() }) { Text("Stop HQ") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
}

