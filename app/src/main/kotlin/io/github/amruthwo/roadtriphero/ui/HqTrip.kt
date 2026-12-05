// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.Manifest
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amruthwo.roadtriphero.core.TripText
import io.github.amruthwo.roadtriphero.hq.HqService
import io.github.amruthwo.roadtriphero.hq.Trip
import kotlinx.coroutines.launch
import java.util.Date

/** HQ's "Are we there yet?" card: set a destination, see what the tablets see. */
@Composable
internal fun TripCard() {
    val context = LocalContext.current
    val dest by Trip.destination.collectAsState()
    val info by Trip.info.collectAsState()
    val note by Trip.note.collectAsState()
    val share by Trip.pendingShare.collectAsState()
    var searching by remember { mutableStateOf(false) }
    var hasLocation by remember { mutableStateOf(HqService.hasLocationPermission(context)) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocation = HqService.hasLocationPermission(context)
        HqService.locationPermissionChanged(context)
    }
    fun start(place: Trip.Place) {
        Trip.setDestination(place)
        if (!HqService.hasLocationPermission(context)) {
            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Flag, null)
                Text("  Are we there yet?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            val d = dest
            if (d == null) {
                Text(
                    "Set where you're headed, and the tablets get a button that shows how much longer. " +
                        "Search here, or share a place from your maps app to Road Trip Hero.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { searching = true }) { Icon(Icons.Filled.Search, null); Text("  Set destination") }
            } else {
                Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    !hasLocation -> {
                        Text("Location is off for Road Trip Hero, so HQ can't tell how far along you are.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = {
                            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }) { Text("Allow location") }
                    }
                    info.waitingForGps -> Text("Waiting for GPS…", style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        val arrive = DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + info.remainingSeconds * 1000))
                        Text(
                            "${TripText.distance(info.remainingMeters, info.useMiles)} · ${TripText.duration(info.remainingSeconds)} · arrive around $arrive",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(progress = { info.progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
                else if (info.estimated && !info.waitingForGps) Text("Straight-line estimate (no route yet).", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { searching = true }) { Text("Change") }
                    TextButton(onClick = { Trip.end() }) { Text("End trip") }
                }
            }
        }
    }

    if (searching) DestinationSearchDialog(onDismiss = { searching = false }, onPick = { searching = false; start(it) })

    when (val s = share) {
        null -> {}
        Trip.Share.Finding -> AlertDialog(
            onDismissRequest = { Trip.pendingShare.value = null },
            title = { Text("Finding that place…") },
            text = { CircularProgressIndicator() },
            confirmButton = { TextButton(onClick = { Trip.pendingShare.value = null }) { Text("Cancel") } },
        )
        Trip.Share.NotFound -> AlertDialog(
            onDismissRequest = { Trip.pendingShare.value = null },
            title = { Text("Couldn't find that place") },
            text = { Text("Try searching for it instead.") },
            confirmButton = { TextButton(onClick = { Trip.pendingShare.value = null; searching = true }) { Text("Search") } },
            dismissButton = { TextButton(onClick = { Trip.pendingShare.value = null }) { Text("Cancel") } },
        )
        is Trip.Share.Found -> AlertDialog(
            onDismissRequest = { Trip.pendingShare.value = null },
            title = { Text("Head to ${s.place.name}?") },
            text = { Text("Tablets will be able to check how much longer it'll take.") },
            confirmButton = { TextButton(onClick = { Trip.pendingShare.value = null; start(s.place) }) { Text("Set destination") } },
            dismissButton = { TextButton(onClick = { Trip.pendingShare.value = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DestinationSearchDialog(onDismiss: () -> Unit, onPick: (Trip.Place) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Trip.Place>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun search() {
        if (query.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            runCatching { Trip.search(query.trim()) }
                .onSuccess { results = it; if (it.isEmpty()) error = "Nothing found. Try adding the town or state." }
                .onFailure { error = "Couldn't search. Is the phone online?" }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where are you headed?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Place, address or town") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    trailingIcon = { IconButton(onClick = { search() }) { Icon(Icons.Filled.Search, "Search") } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                results?.takeIf { it.isNotEmpty() }?.let { list ->
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list) { p ->
                            Column(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 10.dp)) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                Text(p.detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider()
                        }
                    }
                }
                Text("Search and routes by OpenStreetMap. © OpenStreetMap contributors.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
