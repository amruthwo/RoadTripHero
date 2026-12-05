// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.GameAction
import io.github.amruthwo.roadtriphero.core.GameActionType
import io.github.amruthwo.roadtriphero.hq.Hq
import io.github.amruthwo.roadtriphero.ui.games.GamePicker
import io.github.amruthwo.roadtriphero.ui.games.GameScreen

/** HQ's Games tab: pick a game for the kids, watch along, or join in. */
@Composable
fun HqGamesScreen() {
    val game by Hq.game.collectAsState()
    val me = Prefs.deviceId
    fun act(a: GameAction) = Hq.onGameAction(me, a)
    if (game.kind == null) {
        GamePicker(onPick = { act(GameAction(GameActionType.OPEN, it)) }, onClose = {}, showClose = false)
    } else {
        GameScreen(state = game, myId = me, mayRun = true, serverNowNs = { Hq.now() }, onAction = ::act, onClose = {})
    }
}
