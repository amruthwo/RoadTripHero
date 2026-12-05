// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui.games

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import io.github.amruthwo.roadtriphero.core.TallyEntry
import io.github.amruthwo.roadtriphero.core.ColoringCanvas
import io.github.amruthwo.roadtriphero.ui.Kid
import io.github.amruthwo.roadtriphero.ui.FitText
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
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
        GameKind.PLATES -> "🗺"
        GameKind.TAP_RACE -> "⚡"
        GameKind.COLORING -> "🎨"
    }

private val GameKind.color: Color
    get() = when (this) {
        GameKind.BINGO -> Kid.Teal
        GameKind.MEMORY -> Kid.Purple
        GameKind.DOTS -> Kid.Yellow
        GameKind.TRIVIA -> Kid.Red
        GameKind.PLATES -> Color(0xFF2ECC71)
        GameKind.TAP_RACE -> Color(0xFFFF9F1C)
        GameKind.COLORING -> Color(0xFFFF5DA2)
    }

/**
 * The one button style for games. Two sizes only: big for the main choices on a screen (always used in
 * matching pairs, so they line up), small for the header (End, Close).
 */
@Composable
private fun Pill(text: String, color: Color, enabled: Boolean = true, big: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        // In a row, pills share the space (see [RowPill]); the label shrinks rather than getting cut off.
        modifier.height(if (big) 72.dp else 52.dp).defaultMinSize(minWidth = if (big) 220.dp else 120.dp)
            .clip(RoundedCornerShape(40.dp)).background(if (enabled) color else color.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (big) 32.dp else 22.dp),
        contentAlignment = Alignment.Center,
    ) { FitText(text, color = Kid.Ink, maxSize = if (big) 24.sp else 18.sp, minSize = 12.sp, fontWeight = FontWeight.Bold) }
}

/** A pill side by side with others: they split the row evenly when it's narrow. */
@Composable
private fun RowScope.RowPill(text: String, color: Color, enabled: Boolean = true, big: Boolean = true, onClick: () -> Unit) =
    Pill(text, color, enabled, big, Modifier.weight(1f, fill = false), onClick)

/** The big game picker (Navigator/HQ). */
@Composable
fun GamePicker(
    onPick: (GameKind) -> Unit,
    onClose: () -> Unit,
    showClose: Boolean = true,
    tally: List<TallyEntry> = emptyList(),
    options: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().background(Color(0xF2101014)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Let's play!", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (showClose) Pill("Close", Color.White, onClick = onClose)
        }
        options()
        if (tally.isNotEmpty()) TallyLine(tally, Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(GridCells.Adaptive(260.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(GameKind.entries) { _, k ->
                Column(
                    Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(28.dp)).background(k.color)
                        .clickable { onPick(k) }.padding(20.dp),
                ) {
                    Text(k.emoji, fontSize = 48.sp)
                    Text(k.title, color = Kid.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(k.blurb, color = Kid.Ink, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    Text(if (k.minPlayers > 1) "${k.minPlayers}–${k.maxPlayers} players" else "1–${k.maxPlayers} players",
                        color = Kid.Ink.copy(alpha = 0.7f), fontSize = 14.sp)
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
                RowPill("Join!", Kid.Yellow, big = true, onClick = onJoin)
                RowPill("No thanks", Color.White, big = true, onClick = onSkip)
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
        // Scores sit beside the title on a tablet, and on their own line on a phone held upright.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 600.dp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${kind.emoji} ${kind.title}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.weight(1f))
                    if (!narrow && state.phase != GamePhase.LOBBY) Scoreboard(state)
                    if (runner && state.phase == GamePhase.PLAYING && kind in finishable) Pill("Finish", Kid.Yellow) { act(GameActionType.FINISH) }
                    if (runner && state.phase != GamePhase.LOBBY) Pill("End", Color.White) { act(GameActionType.END) }
                    if (!runner && me == null) Pill("Close", Color.White, onClick = onClose)
                }
                if (narrow && state.phase != GamePhase.LOBBY) Scoreboard(state)
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state.phase) {
                GamePhase.LOBBY -> Lobby(state, me != null, runner, onOption = { act(GameActionType.OPTION, it) }, onJoin = { act(GameActionType.JOIN) },
                    onLeave = { act(GameActionType.LEAVE) }, onStart = { act(GameActionType.START) }, onCancel = { act(GameActionType.END) })
                GamePhase.PLAYING -> when (kind) {
                    GameKind.BINGO -> Bingo(state, myId) { act(GameActionType.MOVE, it) }
                    GameKind.MEMORY -> Memory(state, myId) { act(GameActionType.MOVE, it) }
                    GameKind.DOTS -> Dots(state, myId) { h, i -> act(GameActionType.MOVE, i, h) }
                    GameKind.TRIVIA -> Trivia(state, myId, serverNowNs) { act(GameActionType.MOVE, it) }
                    GameKind.PLATES -> Plates(state, myId) { act(GameActionType.MOVE, it) }
                    GameKind.TAP_RACE -> TapRaceGame(state, myId, serverNowNs) { act(GameActionType.MOVE, it) }
                    GameKind.COLORING -> Coloring(state, me != null) { onAction(GameAction(GameActionType.MOVE, kind, values = it)) }
                }
                GamePhase.FINISHED -> Finished(state, runner, onAgain = { act(GameActionType.PLAY_AGAIN) },
                    onDone = { act(GameActionType.END) }, onClose = onClose)
            }
        }
    }
}

@Composable
private fun Scoreboard(state: GameState) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun Lobby(
    state: GameState, joined: Boolean, runner: Boolean, onOption: (Int) -> Unit,
    onJoin: () -> Unit, onLeave: () -> Unit, onStart: () -> Unit, onCancel: () -> Unit,
) {
    val kind = state.kind ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(kind.blurb, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center)
        val choices = when (kind) {
            GameKind.TRIVIA -> listOf("🐣 Easy", "🦉 Hard")
            GameKind.COLORING -> GameContent.coloringTemplates.map { "${it.emoji} ${it.name}" }
            else -> emptyList()
        }
        if (choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEachIndexed { i, label ->
                val on = state.option == i
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp))
                        .background(if (on) Kid.Yellow else Color.White.copy(alpha = 0.12f))
                        .clickable(enabled = runner) { onOption(i) }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) Kid.Ink else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
        }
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
            if (!joined) RowPill("Join", Kid.Yellow, onClick = onJoin) else if (!runner) RowPill("Leave", Color.White, onClick = onLeave)
            if (runner) {
                val enough = state.players.size >= kind.minPlayers
                RowPill(if (enough) "Start!" else "Need ${kind.minPlayers} players", Kid.Teal, enabled = enough, onClick = onStart)
                RowPill("Cancel", Color.White, big = true, onClick = onCancel)
            } else Text("Waiting for the game to start…", color = Color.White, fontSize = 18.sp)
        }
    }
}

@Composable
private fun Finished(state: GameState, runner: Boolean, onAgain: () -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    val winners = state.players.filter { it.id in state.winners }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val canvas = state.canvas
        if (state.kind == GameKind.COLORING && canvas != null) {
            BoxWithConstraints(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
                val ratio = canvas.cols.toFloat() / canvas.rows
                val w = minOf(maxWidth, maxHeight * ratio)
                Box(Modifier.size(w, w / ratio)) { CanvasView(canvas, emptyMap()) }
            }
        } else Text("🎉", fontSize = 72.sp)
        Text(
            when {
                state.kind == GameKind.COLORING -> "What a masterpiece!"
                winners.size == 1 -> "${winners[0].name} wins!"
                winners.size > 1 -> "It's a tie! " + winners.joinToString(" & ") { it.name }
                else -> "Game over!"
            },
            color = winners.singleOrNull()?.let { playerColor(it) } ?: Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (runner) {
                RowPill("Play again", Kid.Yellow, big = true, onClick = onAgain)
                RowPill("Done", Color.White, big = true, onClick = onDone)
            } else RowPill("Close", Color.White, onClick = onClose)
        }
        if (state.tally.isNotEmpty()) TallyLine(state.tally)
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


private val finishable = setOf(GameKind.PLATES, GameKind.COLORING)

/** "🏆 Trip champs: Ellie 3 · Sam 1" */
@Composable
fun TallyLine(tally: List<TallyEntry>, modifier: Modifier = Modifier) {
    Text(
        "🏆 Trip champs: " + tally.take(6).joinToString(" · ") { "${it.name} ${it.wins}" },
        color = Kid.Yellow, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------- License Plate Hunt

@Composable
private fun Plates(state: GameState, myId: String, onTap: (Int) -> Unit) {
    val b = state.plates ?: return
    val canTap = state.players.any { it.id == myId }
    val spotted = b.claimedBy.count { it != null }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$spotted of ${b.claimedBy.size} spotted · tap one when you see it!", color = Color.White.copy(alpha = 0.8f), fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(GameContent.plates) { i, name ->
                val owner = b.claimedBy[i]?.let { id -> state.players.firstOrNull { it.id == id } }
                val canada = i >= GameContent.FIRST_CANADIAN_PLATE
                Column(
                    Modifier.height(64.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (owner != null) playerColor(owner) else Color.White.copy(alpha = if (canada) 0.18f else 0.1f))
                        .clickable(enabled = canTap && (owner == null || owner.id == myId)) { onTap(i) }
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, color = if (owner != null) Kid.Ink else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(owner?.name ?: if (canada) "🍁 Canada" else "", color = if (owner != null) Kid.Ink else Color.White.copy(alpha = 0.6f),
                        fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- Tap Race

@Composable
private fun TapRaceGame(state: GameState, myId: String, serverNowNs: () -> Long?, onCount: (Int) -> Unit) {
    val race = state.race ?: return
    var now by remember { mutableLongStateOf(serverNowNs() ?: 0L) }
    var myTaps by remember(race.startNs) { mutableIntStateOf(0) }
    var sent by remember(race.startNs) { mutableIntStateOf(0) }
    LaunchedEffect(race.startNs) {
        while (true) {
            now = serverNowNs() ?: now
            if (myTaps > sent) { sent = myTaps; onCount(myTaps) }
            delay(100)
        }
    }
    val playing = state.players.any { it.id == myId }
    val going = now in race.startNs..race.endNs
    val me = state.players.firstOrNull { it.id == myId }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val secs = ((race.startNs - now) / 1_000_000_000.0)
        Text(
            when {
                now < race.startNs -> if (secs > 0.6) "${kotlin.math.ceil(secs - 0.5).toInt().coerceAtLeast(1)}…" else "GO!"
                going -> "TAP! ${((race.endNs - now) / 1_000_000_000L) + 1}"
                else -> "Time's up!"
            },
            color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold,
        )
        // Race track: one lane per player, moving with their taps.
        val best = maxOf(40, race.taps.values.maxOrNull() ?: 0, myTaps)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in state.players) {
                val taps = if (p.id == myId) maxOf(myTaps, race.taps[p.id] ?: 0) else race.taps[p.id] ?: 0
                BoxWithConstraints(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f))) {
                    val x = (maxWidth - 40.dp) * (taps.toFloat() / best)
                    Text("${p.name} · $taps", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
                    Box(Modifier.padding(start = x).size(36.dp).clip(CircleShape).background(playerColor(p)), contentAlignment = Alignment.Center) {
                        Text("🚗", fontSize = 18.sp)
                    }
                }
            }
        }
        if (playing) {
            val color = playerColor(me)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(minOf(maxWidth, maxHeight)).clip(CircleShape)
                    .background(if (going) color else color.copy(alpha = 0.3f))
                    .pointerInput(race.startNs) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            val t = serverNowNs()
                            if (t != null && t in race.startNs..race.endNs) myTaps++
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$myTaps", color = Kid.Ink, fontSize = 64.sp, fontWeight = FontWeight.Bold)
                    Text(if (going) "TAP!" else "Get ready…", color = Kid.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
            }
        }
    }
}

// ---------------------------------------------------------------------- Co-op Coloring

/** Paint colours, by index. White paper underneath. */
val PaintColors = listOf(
    Color(0xFFFF4733), Color(0xFFFF9F1C), Color(0xFFFDBE00), Color(0xFF2ECC71), Color(0xFF23BCC2),
    Color(0xFF3A86FF), Color(0xFF7923E7), Color(0xFFFF5DA2), Color(0xFF8B5A2B), Color(0xFF1B1B1F),
)

@Composable
private fun CanvasView(canvas: ColoringCanvas, pending: Map<Int, Int>, modifier: Modifier = Modifier) {
    val outline = GameContent.coloringTemplates.getOrNull(canvas.template)?.outline ?: emptySet()
    Canvas(modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color.White)) {
        val cw = size.width / canvas.cols; val ch = size.height / canvas.rows
        for (k in canvas.cells.indices) {
            val v = pending[k] ?: canvas.cells[k]
            val r = k / canvas.cols; val c = k % canvas.cols
            if (v >= 0) drawRect(PaintColors[v % PaintColors.size], Offset(c * cw, r * ch), Size(cw + 0.5f, ch + 0.5f))
            else if (k in outline) drawRect(Color(0xFFCFCFD6), Offset(c * cw, r * ch), Size(cw + 0.5f, ch + 0.5f))
        }
        // Light grid so little painters can see the squares.
        for (c in 1 until canvas.cols) drawLine(Color(0x14000000), Offset(c * cw, 0f), Offset(c * cw, size.height))
        for (r in 1 until canvas.rows) drawLine(Color(0x14000000), Offset(0f, r * ch), Offset(size.width, r * ch))
    }
}

@Composable
private fun Coloring(state: GameState, playing: Boolean, onPaint: (List<Int>) -> Unit) {
    val canvas = state.canvas ?: return
    var color by remember { mutableIntStateOf(0) }
    // Painted here but not back from HQ yet, so strokes feel instant.
    val pending = remember { mutableStateMapOf<Int, Int>() }
    val batch = remember { mutableListOf<Int>() }
    LaunchedEffect(canvas) { pending.keys.filter { canvas.cells[it] == pending[it] }.forEach { pending.remove(it) } }
    LaunchedEffect(Unit) {
        while (true) {
            delay(80)
            if (batch.isNotEmpty()) {
                val cells = batch.toList(); batch.clear()
                onPaint(listOf(cells.first()) + cells.drop(1))
            }
        }
    }
    fun paintAt(pos: Offset, w: Float, h: Float) {
        val c = (pos.x / w * canvas.cols).toInt(); val r = (pos.y / h * canvas.rows).toInt()
        if (c !in 0 until canvas.cols || r !in 0 until canvas.rows) return
        val k = r * canvas.cols + c
        if ((pending[k] ?: canvas.cells[k]) == color) return
        pending[k] = color
        if (batch.isNotEmpty() && batch.first() != color) { onPaint(batch.toList()); batch.clear() }
        if (batch.isEmpty()) batch += color
        batch += k
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
          // The biggest picture that fits, keeping its squares square.
          val ratio = canvas.cols.toFloat() / canvas.rows
          val w = minOf(maxWidth, maxHeight * ratio)
          Box(Modifier.size(w, w / ratio)) {
            CanvasView(canvas, pending, Modifier.then(if (!playing) Modifier else Modifier.pointerInput(color) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    paintAt(down.position, size.width.toFloat(), size.height.toFloat())
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        paintAt(ch.position, size.width.toFloat(), size.height.toFloat())
                        ch.consume()
                    }
                }
            }))
          }
        }
        if (playing) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaintColors.forEachIndexed { i, pc ->
                Box(Modifier.size(52.dp).clip(CircleShape).background(pc)
                    .border(if (color == i) 5.dp else 2.dp, if (color == i) Color.White else Color.White.copy(alpha = 0.35f), CircleShape)
                    .clickable { color = i })
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
                .border(if (color == -1) 5.dp else 0.dp, Color.White, CircleShape).clickable { color = -1 },
                contentAlignment = Alignment.Center) { Text("🧽", fontSize = 26.sp) }
        }
    }
}
