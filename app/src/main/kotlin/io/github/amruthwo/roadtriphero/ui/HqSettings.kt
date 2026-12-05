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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
internal fun HqSettingsScreen(onLeaveHq: () -> Unit, onTour: () -> Unit) {
    val context = LocalContext.current
    val offset by Hq.hqAudioOffsetMs.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var hqName by remember { mutableStateOf(Prefs.deviceName) }
    Tiles(header = { BatteryReminder("If Android puts HQ to sleep, the videos stop on every tablet.") }, cards = listOf(
        {
            TileCard {
                Text("Regular hotspot (alternative)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The car Wi-Fi on the Devices tab is easiest. If you'd rather share this phone's internet, " +
                        "stop the car Wi-Fi (it stays off), turn on the regular hotspot, and connect each tablet once.",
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
        },
        {
            TileCard {
                Text("This phone's audio timing", style = MaterialTheme.typography.titleMedium)
                Text("If the car stereo sounds ahead of or behind the tablets, nudge it here.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { Hq.hqAudioOffsetMs.value = offset - 10; Hq.pushAllConfigs() }) { Text("−10 ms") }
                    Text("$offset ms", fontFamily = FontFamily.Monospace)
                    TextButton(onClick = { Hq.hqAudioOffsetMs.value = offset + 10; Hq.pushAllConfigs() }) { Text("+10 ms") }
                }
            }
        },
        {
            TileCard {
                Text("Updates", style = MaterialTheme.typography.titleMedium)
                UpdateSection()
                Text("Tablets connected to HQ can update straight from this phone, no internet needed.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        {
            TileCard {
                Text("About", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("This phone: $hqName", style = MaterialTheme.typography.bodyLarge)
                        Text("Road Trip Hero ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { renaming = true }) { Text("Rename") }
                }
                Text("Free software under the GNU GPL v3 or later.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}")))
                }) { Text("Source code on GitHub") }
                TextButton(onClick = onTour) { Text("Show the tour again") }
                OutlinedButton(onClick = { confirmLeave = true }) { Text("Stop HQ and change device type") }
            }
        },
    ))
    if (renaming) {
        var text by remember { mutableStateOf(hqName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename this phone") },
            text = { OutlinedTextField(text, { text = it.take(30) }, singleLine = true, supportingText = { Text("Tablets see this name.") }) },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) { Prefs.deviceName = text.trim(); hqName = Prefs.deviceName }
                    renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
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

