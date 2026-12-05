// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.GameAction
import io.github.amruthwo.roadtriphero.core.GameActionType
import io.github.amruthwo.roadtriphero.core.GamePhase
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.ui.games.GamePicker
import io.github.amruthwo.roadtriphero.ui.games.GameScreen

/** HQ's Games tab: pick a game for the kids, watch along, or play too. */
@Composable
fun HqGamesScreen() {
    val game by Hq.game.collectAsState()
    val me = Prefs.deviceId
    fun act(a: GameAction) = Hq.onGameAction(me, a)
    if (game.kind == null) {
        GamePicker(onPick = { act(GameAction(GameActionType.OPEN, it)) }, onClose = {}, showClose = false, tally = game.tally) {
            HqPlayerOptions()
            if (game.tally.isNotEmpty()) TextButton(Hq::resetTally) { Text("Reset trip champs", color = Kid.Yellow) }
        }
    } else {
        GameScreen(state = game, myId = me, mayRun = true, serverNowNs = { Hq.now() }, onAction = ::act, onClose = {})
    }
}

/** "Parent plays too" switch and the name HQ plays under. */
@Composable
private fun HqPlayerOptions() {
    var plays by remember { mutableStateOf(Prefs.hqPlaysGames) }
    var name by remember { mutableStateOf(Prefs.hqPlayerName) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
        focusedBorderColor = Kid.Yellow, unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
        focusedLabelColor = Kid.Yellow, unfocusedLabelColor = Color.White.copy(alpha = 0.7f), cursorColor = Kid.Yellow,
    )
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Switch(plays, { plays = it; Prefs.hqPlaysGames = it })
        Spacer(Modifier.width(10.dp))
        Text("I'm playing too", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(16.dp))
        if (plays) OutlinedTextField(
            name, { name = it.take(16); Prefs.hqPlayerName = name },
            label = { Text("My name") }, singleLine = true, colors = colors, modifier = Modifier.widthIn(max = 200.dp),
        )
    }
}

/** Shown on any HQ tab when a kid opens a game, so a parent can join in. */
@Composable
fun HqJoinBanner(onOpenGames: () -> Unit) {
    val game by Hq.game.collectAsState()
    var dismissed by rememberSaveable { mutableStateOf("") }
    val me = Prefs.deviceId
    val key = "${game.hostId}:${game.kind}"
    val kind = game.kind ?: return
    if (game.phase != GamePhase.LOBBY || game.hostId == me || game.players.any { it.id == me } || dismissed == key) return
    if (game.players.size >= kind.maxPlayers) return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${game.hostName} started ${kind.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            TextButton({ dismissed = key }) { Text("Not now") }
            FilledTonalButton({ Hq.onGameAction(me, GameAction(GameActionType.JOIN)); onOpenGames() }) { Text("Play") }
        }
    }
}
