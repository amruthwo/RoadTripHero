// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.amruthwo.roadtriphero.DeviceMode
import io.github.amruthwo.roadtriphero.Prefs

/** First launch: is this the parent's phone or a kid's tablet? */
@Composable
fun SetupScreen(onChosen: (DeviceMode, String) -> Unit) {
    var name by remember { mutableStateOf(Prefs.deviceName) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Road Trip Hero", style = MaterialTheme.typography.displaySmall)
            Text(
                "Synced movies for the back seat. One phone is HQ; every tablet connects to it.",
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text("Device name") }, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            )
            Button(
                onClick = { onChosen(DeviceMode.HQ, name.ifBlank { Prefs.deviceName }) },
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(72.dp),
            ) {
                Icon(Icons.Filled.PhoneAndroid, null)
                Text("  This is the HQ phone", style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalButton(
                onClick = { onChosen(DeviceMode.TABLET, name.ifBlank { Prefs.deviceName }) },
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(72.dp),
            ) {
                Icon(Icons.Filled.Tablet, null)
                Text("  This is a back-seat tablet", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "You can change this later in Settings.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
