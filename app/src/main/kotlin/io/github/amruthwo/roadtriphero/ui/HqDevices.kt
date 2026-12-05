// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.AudioMode
import io.github.amruthwo.roadtriphero.core.Role
import io.github.amruthwo.roadtriphero.hq.CarWifi
import io.github.amruthwo.roadtriphero.hq.DeviceEntry
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.update.Updater
import io.github.amruthwo.roadtriphero.util.Net
import kotlin.math.abs

@Composable
internal fun DevicesScreen() {
    val devices by Hq.devices.collectAsState()
    val wait by Hq.waitForSlowest.collectAsState()
    val stats by Hq.showSyncStats.collectAsState()
    val list = devices.values.sortedWith(compareByDescending<DeviceEntry> { it.online }.thenBy { it.config.name })

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { CarWifiCard() }
        item { BrowserCard() }
        item {
            Card(Modifier.fillMaxWidth()) {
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
                    "No tablets yet. On each tablet: install Road Trip Hero, choose \"back-seat tablet\", and join the car " +
                        "Wi-Fi above (or any Wi-Fi this phone is on). It finds HQ by itself and remembers the car Wi-Fi.",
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
    var more by remember { mutableStateOf(false) }
    val cfg = d.config
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (d.online) Kid.Teal else MaterialTheme.colorScheme.outline))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(cfg.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(d.hello?.model,
                            d.hello?.takeIf { it.platform != "web" }?.let { "Android API ${it.sdkInt}" },
                            d.hello?.takeIf { it.platform != "web" }?.appVersionName?.let { "v$it" }, if (!d.online) "offline" else null).joinToString(" · "),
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
            HorizontalDivider()
            DeviceWatchSection(d)
            // Rarely needed: tucked away.
            TextButton(onClick = { more = !more }) { Text(if (more) "Less" else "More settings") }
            if (more) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Audio timing", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Hq.updateDevice(d.id) { it.copy(audioOffsetMs = it.audioOffsetMs - 10) } }) { Text("−10 ms") }
                    Text("${cfg.audioOffsetMs} ms", fontFamily = FontFamily.Monospace)
                    TextButton(onClick = { Hq.updateDevice(d.id) { it.copy(audioOffsetMs = it.audioOffsetMs + 10) } }) { Text("+10 ms") }
                }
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
private fun CarWifiCard() {
    val context = LocalContext.current
    val st by CarWifi.state.collectAsState()
    var fiveGhz by remember { mutableStateOf(Prefs.carWifi5Ghz) }
    var showQr by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Wifi, null)
                Text("  Car Wi-Fi", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                when (st) {
                    is CarWifi.State.On, CarWifi.State.Starting ->
                        OutlinedButton(onClick = { Prefs.carWifiAutoStart = false; CarWifi.stop() }) { Text("Stop") }
                    else -> Button(onClick = { Prefs.carWifiAutoStart = true; CarWifi.start(context) }, enabled = CarWifi.supported) { Text("Start") }
                }
            }
            when (val s = st) {
                CarWifi.State.Off -> Text(
                    if (CarWifi.supported) "This phone makes its own Wi-Fi network for the tablets. No internet, no hotspot plan needed. " +
                        "Starting it turns off this phone's regular hotspot."
                    else "This phone is older than Android 10, so use its regular hotspot instead (see Settings).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                CarWifi.State.Starting -> Text("Starting…", style = MaterialTheme.typography.bodyMedium)
                is CarWifi.State.Error -> Text(s.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                is CarWifi.State.On -> {
                    Text(
                        "Network  ${s.credentials.ssid}\nPassword  ${s.credentials.passphrase}",
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        listOf(s.band, when (s.clients) { 0 -> "no tablets joined yet"; 1 -> "1 tablet joined"; else -> "${s.clients} tablets joined" })
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { showQr = !showQr }) { Text(if (showQr) "Hide QR code" else "Show QR code for tablets") }
                    if (showQr) {
                        QrCode(CarWifi.qrText(s.credentials), Modifier.size(220.dp).align(Alignment.CenterHorizontally))
                        Text("Scan with the tablet's camera app to join. Tablets already connected to HQ save this network automatically.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (CarWifi.supported) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use 5 GHz", style = MaterialTheme.typography.bodyLarge)
                        Text("Faster, but some cheap tablets can't see 5 GHz networks", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = fiveGhz, onCheckedChange = {
                        fiveGhz = it
                        Prefs.carWifi5Ghz = it
                        if (CarWifi.state.value is CarWifi.State.On) { CarWifi.stop(); CarWifi.start(context) }
                    })
                }
            }
        }
    }
}

/** The browser player's address on each network this phone is on (car Wi-Fi first). */
private fun browserUrls(): List<String> = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<java.net.Inet4Address>()
        .map { it.hostAddress!! }
        .sortedBy { if (it.startsWith("192.168.49.")) 0 else 1 }
        .map { "http://$it:${io.github.amruthwo.roadtriphero.core.Ports.MEDIA}" }
}.getOrDefault(emptyList())

@Composable
internal fun BrowserCard() {
    val wifi by CarWifi.state.collectAsState()
    val urls = remember(wifi) { browserUrls() }
    var showQr by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("iPads & other browsers", style = MaterialTheme.typography.titleMedium)
            Text(
                "No app needed: join the car Wi-Fi, then open this address in Safari. Tap Share → Add to Home Screen " +
                    "to get a Road Trip Hero icon that opens straight to the player next time.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (urls.isEmpty()) {
                Text("Not on any network yet. Start the car Wi-Fi above.", style = MaterialTheme.typography.bodySmall)
            } else {
                Text(urls.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                val creds = (wifi as? CarWifi.State.On)?.credentials
                TextButton(onClick = { showQr = !showQr }) {
                    Text(if (showQr) "Hide QR codes" else if (creds != null) "Show QR codes" else "Show QR code")
                }
                // A QR code holds one thing, so with the car Wi-Fi on there are two: scan the first with the
                // iPad camera to join, then the second to open the player.
                if (showQr) Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                ) {
                    if (creds != null) QrStep("1. Join car Wi-Fi", CarWifi.qrText(creds), Modifier.weight(1f, fill = false))
                    QrStep(if (creds != null) "2. Open the player" else "Open the player", urls.first(), Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

@Composable
private fun QrStep(label: String, text: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        QrCode(text, Modifier.sizeIn(maxWidth = 200.dp).aspectRatio(1f))
    }
}

@Composable
fun QrCode(text: String, modifier: Modifier) {
    val bmp = remember(text) {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
        val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        for (x in 0 until m.width) for (y in 0 until m.height) b.setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        b.asImageBitmap()
    }
    Image(bmp, "QR code", modifier.clip(RoundedCornerShape(8.dp)).background(Color.White), filterQuality = FilterQuality.None)
}
