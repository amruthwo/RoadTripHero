// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui.games

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.roadtriphero.core.GameAction
import io.github.amruthwo.roadtriphero.core.GameActionType
import io.github.amruthwo.roadtriphero.core.GameContent
import io.github.amruthwo.roadtriphero.core.GameKind
import io.github.amruthwo.roadtriphero.core.GamePhase
import io.github.amruthwo.roadtriphero.core.GameState
import io.github.amruthwo.roadtriphero.core.Player
import io.github.amruthwo.roadtriphero.ui.Kid
import kotlinx.coroutines.delay
import kotlin.math.hypot

/** One colour per player (index from HQ). */
val PlayerColors = listOf(
    Kid.Teal, Kid.Yellow, Kid.Purple, Kid.Red,
    Color(0xFF2ECC71), Color(0xFFFF9F1C), Color(0xFFFF5DA2), Color(0xFF3A86FF),
)

fun playerColor(p: Player?) = p?.let { PlayerColors[it.color % PlayerColors.size] } ?: Color.Gray

val GameKind.emoji: String
    get() = when (this) {
        GameKind.BINGO -> "🚗"
        GameKind.MEMORY -> "🃏"
        GameKind.DOTS -> "✏"
        GameKind.TRIVIA -> "❓"
    }

private val GameKind.color: Color
    get() = when (this) {
        GameKind.BINGO -> Kid.Teal
        GameKind.MEMORY -> Kid.Purple
        GameKind.DOTS -> Kid.Yellow
        GameKind.TRIVIA -> Kid.Red
    }

@Composable
private fun Pill(text: String, color: Color, enabled: Boolean = true, big: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(40.dp)).background(if (enabled) color else color.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (big) 36.dp else 22.dp, vertical = if (big) 18.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Kid.Ink, fontSize = if (big) 26.sp else 18.sp, fontWeight = FontWeight.Bold) }
}

/** The big game picker (Navigator/HQ). */
@Composable
fun GamePicker(onPick: (GameKind) -> Unit, onClose: () -> Unit, showClose: Boolean = true) {
    Column(
        Modifier.fillMaxSize().background(Color(0xF2101014)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Let's play!", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (showClose) Pill("Close", Color.White, onClick = onClose)
        }
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(GridCells.Adaptive(260.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(GameKind.entries) { _, k ->
                Column(
                    Modifier.clip(RoundedCornerShape(28.dp)).background(k.color).clickable { onPick(k) }.padding(20.dp),
                ) {
                    Text(k.emoji, fontSize = 48.sp)
                    Text(k.title, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(k.blurb, color = Kid.Ink, fontSize = 16.sp)
                    if (k.minPlayers > 1) Text("${k.minPlayers}–${k.maxPlayers} players", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp)
                }
            }
        }
    }
}

/** "Ellie started Car Bingo! Want to play?" */
@Composable
fun JoinPrompt(state: GameState, onJoin: () -> Unit, onSkip: () -> Unit) {
    val kind = state.kind ?: return
    val host = state.hostName.ifEmpty { "Someone" }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 640.dp).clip(RoundedCornerShape(36.dp))
                .background(Brush.linearGradient(listOf(kind.color, Kid.Purple))).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(kind.emoji, fontSize = 64.sp)
            Text("$host started ${kind.title}!", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("Want to play?", color = Color.White, fontSize = 22.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pill("Join!", Kid.Yellow, big = true, onClick = onJoin)
                Pill("No thanks", Color.White, big = true, onClick = onSkip)
            }
        }
    }
}

/**
 * The game itself, for a player (or HQ watching). [myId] is this device; [mayRun] lets it start/end.
 * [serverNowNs] is HQ's clock, for the trivia countdown.
 */
@Composable
fun GameScreen(
    state: GameState,
    myId: String,
    mayRun: Boolean,
    serverNowNs: () -> Long?,
    onAction: (GameAction) -> Unit,
    onClose: () -> Unit,
) {
    val kind = state.kind ?: return
    val me = state.players.firstOrNull { it.id == myId }
    val runner = mayRun || state.hostId == myId
    fun act(t: GameActionType, index: Int = -1, h: Boolean = false) = onAction(GameAction(t, kind, index, h))

    Column(Modifier.fillMaxSize().background(Color(0xFF101014)).padding(16.dp)) {
        // Header: title, scores, and the grown-up buttons.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${kind.emoji} ${kind.title}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (state.phase != GamePhase.LOBBY) Scoreboard(state)
            if (runner && state.phase != GamePhase.LOBBY) Pill("End", Color.White) { act(GameActionType.END) }
            if (!runner && me == null) Pill("Close", Color.White, onClick = onClose)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state.phase) {
                GamePhase.LOBBY -> Lobby(state, me != null, runner, onJoin = { act(GameActionType.JOIN) },
                    onLeave = { act(GameActionType.LEAVE) }, onStart = { act(GameActionType.START) }, onCancel = { act(GameActionType.END) })
                GamePhase.PLAYING -> when (kind) {
                    GameKind.BINGO -> Bingo(state, myId) { act(GameActionType.MOVE, it) }
                    GameKind.MEMORY -> Memory(state, myId) { act(GameActionType.MOVE, it) }
                    GameKind.DOTS -> Dots(state, myId) { h, i -> act(GameActionType.MOVE, i, h) }
                    GameKind.TRIVIA -> Trivia(state, myId, serverNowNs) { act(GameActionType.MOVE, it) }
                }
                GamePhase.FINISHED -> Finished(state, runner, onAgain = { act(GameActionType.PLAY_AGAIN) },
                    onDone = { act(GameActionType.END) }, onClose = onClose)
            }
        }
    }
}

@Composable
private fun Scoreboard(state: GameState) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in state.players) {
            val turn = state.turn == p.id
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(playerColor(p).copy(alpha = if (p.away) 0.3f else 1f))
                    .then(if (turn) Modifier.border(3.dp, Color.White, RoundedCornerShape(20.dp)) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${p.name}  ${p.score}", color = Kid.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Lobby(state: GameState, joined: Boolean, runner: Boolean, onJoin: () -> Unit, onLeave: () -> Unit, onStart: () -> Unit, onCancel: () -> Unit) {
    val kind = state.kind ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(kind.blurb, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center)
        Text("Who's playing?", color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.players.isEmpty()) Text("Nobody yet", color = Color.White, fontSize = 20.sp)
            for (p in state.players) {
                Box(Modifier.clip(RoundedCornerShape(24.dp)).background(playerColor(p)).padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text(p.name, color = Kid.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!joined) Pill("Join", Kid.Yellow, big = true, onClick = onJoin) else if (!runner) Pill("Leave", Color.White, onClick = onLeave)
            if (runner) {
                val enough = state.players.size >= kind.minPlayers
                Pill(if (enough) "Start!" else "Need ${kind.minPlayers} players", Kid.Teal, enabled = enough, big = true, onClick = onStart)
                Pill("Cancel", Color.White, onClick = onCancel)
            } else Text("Waiting for the game to start…", color = Color.White, fontSize = 18.sp)
        }
    }
}

@Composable
private fun Finished(state: GameState, runner: Boolean, onAgain: () -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    val winners = state.players.filter { it.id in state.winners }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("🎉", fontSize = 72.sp)
        Text(
            when {
                winners.size == 1 -> "${winners[0].name} wins!"
                winners.size > 1 -> "It's a tie! " + winners.joinToString(" & ") { it.name }
                else -> "Game over!"
            },
            color = winners.singleOrNull()?.let { playerColor(it) } ?: Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (runner) {
                Pill("Play again", Kid.Yellow, big = true, onClick = onAgain)
                Pill("Done", Color.White, big = true, onClick = onDone)
            } else Pill("Close", Color.White, big = true, onClick = onClose)
        }
    }
}

// ---------------------------------------------------------------------- Car Bingo

@Composable
private fun Bingo(state: GameState, myId: String, onMark: (Int) -> Unit) {
    val card = state.bingo.firstOrNull { it.playerId == myId }
    if (card == null) {
        // HQ watching without playing: how close everyone is.
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in state.bingo) {
                val p = state.players.firstOrNull { it.id == c.playerId }
                Text("${p?.name}: ${c.marked.count { it }} spotted", color = playerColor(p), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        return
    }
    val color = playerColor(state.players.firstOrNull { it.id == myId })
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Column(Modifier.size(side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until 4) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0 until 4) {
                    val i = r * 4 + c
                    val spot = GameContent.bingoSpots[card.items[i]]
                    val marked = card.marked[i]
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                            .background(if (marked) color else Color.White.copy(alpha = 0.12f))
                            .clickable { onMark(i) }.padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(spot.emoji, fontSize = (side.value / 11).sp)
                        Text(spot.label, color = if (marked) Kid.Ink else Color.White, fontSize = (side.value / 42).coerceAtLeast(11f).sp,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- Memory Match

@Composable
private fun TurnBanner(state: GameState, myId: String) {
    val p = state.players.firstOrNull { it.id == state.turn }
    Text(
        if (state.turn == myId) "Your turn!" else "${p?.name ?: "…"}'s turn",
        color = playerColor(p), fontSize = 26.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun Memory(state: GameState, myId: String, onFlip: (Int) -> Unit) {
    val board = state.memory ?: return
    val rows = board.shown.size / board.cols
    val myTurn = state.turn == myId
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TurnBanner(state, myId)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Cards are square; fit the grid in the space we have.
            val cell = minOf((maxWidth - 8.dp * (board.cols - 1)) / board.cols, (maxHeight - 8.dp * (rows - 1)) / rows)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0 until rows) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in 0 until board.cols) {
                        val i = r * board.cols + c
                        val face = board.shown[i]
                        val owner = board.matchedBy[i]?.let { id -> state.players.firstOrNull { it.id == id } }
                        val flip by animateFloatAsState(if (face != null) 1f else 0f, label = "flip")
                        Box(
                            Modifier.size(cell).clip(RoundedCornerShape(16.dp))
                                .background(
                                    when {
                                        owner != null -> playerColor(owner).copy(alpha = 0.45f)
                                        flip > 0.5f -> Color.White
                                        else -> Kid.Purple
                                    }
                                )
                                .clickable(enabled = myTurn && face == null) { onFlip(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (face != null) Text(GameContent.memoryFaces[face], fontSize = (cell.value * 0.55f).sp)
                            else Text("?", color = Color.White.copy(alpha = 0.6f), fontSize = (cell.value * 0.4f).sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- Dots & Boxes

@Composable
private fun Dots(state: GameState, myId: String, onLine: (Boolean, Int) -> Unit) {
    val b = state.dots ?: return
    val myTurn = state.turn == myId
    fun colorOf(id: String?) = playerColor(state.players.firstOrNull { it.id == id })
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TurnBanner(state, myId)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth * b.rows / b.cols, maxHeight).let { minOf(it * b.cols / b.rows, maxWidth) }
            Canvas(
                Modifier.width(side).aspectRatio(b.cols.toFloat() / b.rows).pointerInput(b, myTurn) {
                    detectTapGestures { pos ->
                        if (!myTurn) return@detectTapGestures
                        val pad = size.width * 0.06f
                        val step = (size.width - 2 * pad) / b.cols
                        // Nearest undrawn line to the tap, within half a box.
                        var best: Triple<Boolean, Int, Float>? = null
                        for (r in 0..b.rows) for (c in 0 until b.cols) {
                            val k = r * b.cols + c
                            if (b.hLines[k] != null) continue
                            val d = distToSeg(pos, Offset(pad + c * step, pad + r * step), Offset(pad + (c + 1) * step, pad + r * step))
                            if (best == null || d < best.third) best = Triple(true, k, d)
                        }
                        for (r in 0 until b.rows) for (c in 0..b.cols) {
                            val k = r * (b.cols + 1) + c
                            if (b.vLines[k] != null) continue
                            val d = distToSeg(pos, Offset(pad + c * step, pad + r * step), Offset(pad + c * step, pad + (r + 1) * step))
                            if (best == null || d < best.third) best = Triple(false, k, d)
                        }
                        best?.takeIf { it.third < step * 0.45f }?.let { onLine(it.first, it.second) }
                    }
                }
            ) {
                val pad = size.width * 0.06f
                val step = (size.width - 2 * pad) / b.cols
                val stroke = step * 0.12f
                for (r in 0 until b.rows) for (c in 0 until b.cols) {
                    b.boxes[r * b.cols + c]?.let { owner ->
                        drawRect(colorOf(owner).copy(alpha = 0.55f), Offset(pad + c * step, pad + r * step), Size(step, step))
                    }
                }
                for (r in 0..b.rows) for (c in 0 until b.cols) {
                    val owner = b.hLines[r * b.cols + c]
                    drawLine(if (owner != null) colorOf(owner) else Color.White.copy(alpha = 0.12f),
                        Offset(pad + c * step, pad + r * step), Offset(pad + (c + 1) * step, pad + r * step),
                        strokeWidth = if (owner != null) stroke else stroke * 0.5f, cap = StrokeCap.Round)
                }
                for (r in 0 until b.rows) for (c in 0..b.cols) {
                    val owner = b.vLines[r * (b.cols + 1) + c]
                    drawLine(if (owner != null) colorOf(owner) else Color.White.copy(alpha = 0.12f),
                        Offset(pad + c * step, pad + r * step), Offset(pad + c * step, pad + (r + 1) * step),
                        strokeWidth = if (owner != null) stroke else stroke * 0.5f, cap = StrokeCap.Round)
                }
                for (r in 0..b.rows) for (c in 0..b.cols) drawCircle(Color.White, stroke * 0.9f, Offset(pad + c * step, pad + r * step))
            }
        }
    }
}

private fun distToSeg(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x; val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

// ---------------------------------------------------------------------- Buzzer Trivia

@Composable
private fun Trivia(state: GameState, myId: String, serverNowNs: () -> Long?, onAnswer: (Int) -> Unit) {
    val t = state.trivia ?: return
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(t.number, t.revealing) { while (true) { delay(200); tick++ } }
    val now = serverNowNs()
    @Suppress("UNUSED_EXPRESSION") tick
    val left = if (now == null) 1f else ((t.deadlineNs - now) / 20_000_000_000f).coerceIn(0f, 1f)
    val answeredByMe = myId in t.answered
    val choiceColors = listOf(Kid.Teal, Kid.Yellow, Kid.Purple, Color(0xFFFF9F1C))
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Question ${t.number} of ${t.total}", color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
        Text(t.question, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 900.dp))
        if (!t.revealing) {
            Box(Modifier.fillMaxWidth(0.6f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.15f))) {
                Box(Modifier.fillMaxWidth(left).fillMaxHeight().background(if (left < 0.25f) Kid.Red else Kid.Yellow))
            }
        } else {
            val fastest = state.players.firstOrNull { it.id == t.fastest }
            Text(if (fastest != null) "⚡ ${fastest.name} was fastest!" else "Nobody got that one!",
                color = playerColor(fastest).takeIf { fastest != null } ?: Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0 until 2) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (col in 0 until 2) {
                    val i = row * 2 + col
                    if (i >= t.choices.size) { Spacer(Modifier.weight(1f)); continue }
                    val mine = t.picks[myId] == i || (answeredByMe && !t.revealing && pickedLocally[myId] == i)
                    val bg = when {
                        t.revealing && i == t.correct -> Color(0xFF2ECC71)
                        t.revealing && mine -> Kid.Red.copy(alpha = 0.7f)
                        t.revealing -> Color.White.copy(alpha = 0.1f)
                        answeredByMe && mine -> choiceColors[i]
                        answeredByMe -> choiceColors[i].copy(alpha = 0.3f)
                        else -> choiceColors[i]
                    }
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(bg)
                            .clickable(enabled = !t.revealing && !answeredByMe) { pickedLocally[myId] = i; onAnswer(i) }
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(t.choices[i], color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            if (t.revealing) {
                                val who = t.picks.filterValues { it == i }.keys.mapNotNull { id -> state.players.firstOrNull { it.id == id } }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (p in who) Box(Modifier.size(18.dp).clip(CircleShape).background(playerColor(p)).border(2.dp, Kid.Ink, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (answeredByMe && !t.revealing) Text("Locked in! Waiting for the others…", color = Color.White, fontSize = 18.sp)
    }
}

/** What this screen picked for the current question (HQ only reveals picks at the end of each question). */
private val pickedLocally = mutableMapOf<String, Int>()

