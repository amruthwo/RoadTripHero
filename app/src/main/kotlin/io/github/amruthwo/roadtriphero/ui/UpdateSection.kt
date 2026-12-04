// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.update.Updater
import kotlinx.coroutines.launch

/**
 * "Check for updates" UI. If [hqApkUrl] is given (tablets connected to a newer HQ),
 * also offers updating straight from the phone with no internet needed.
 */
@Composable
fun UpdateSection(hqApkUrl: String? = null, hqVersion: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<Updater.Release?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun downloadAndInstall(url: String) {
        if (!Updater.canInstall(context)) {
            message = "Allow Road Trip Hero to install updates, then try again."
            Updater.openInstallPermissionSettings(context)
            return
        }
        busy = true
        progress = 0f
        scope.launch {
            try {
                val f = Updater.download(context, url) { p -> progress = p }
                Updater.install(context, f)
                message = null
            } catch (e: Exception) {
                message = "Download failed: ${e.message}"
            } finally {
                busy = false
                progress = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Installed version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                message = "Checking GitHub…"
                scope.launch {
                    try {
                        release = Updater.checkGitHub()
                        message = if (release == null) "You're up to date." else null
                    } catch (e: Exception) {
                        message = "Couldn't reach GitHub. (${e.javaClass.simpleName})"
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Check GitHub") }
            if (hqApkUrl != null) {
                Button(enabled = !busy, onClick = { downloadAndInstall(hqApkUrl) }) {
                    Text("Update from HQ" + (hqVersion?.let { " ($it)" } ?: ""))
                }
            }
        }
        release?.let { r ->
            Text("Version ${r.version} is available.", style = MaterialTheme.typography.titleSmall)
            if (r.notes.isNotBlank()) Text(r.notes.take(600), style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy, onClick = { downloadAndInstall(r.apkUrl) }) { Text("Download and install") }
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
