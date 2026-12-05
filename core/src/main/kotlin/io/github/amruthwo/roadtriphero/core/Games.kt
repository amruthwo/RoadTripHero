// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Games everyone can play even while seeing each other's screens. HQ runs them; screens just show and tap. */
@Serializable
enum class GameKind(val title: String, val blurb: String, val minPlayers: Int, val maxPlayers: Int) {
    BINGO("Car Bingo", "Spot things out the window. Get a line to win!", 1, 8),
    MEMORY("Memory Match", "Take turns flipping cards to find pairs.", 1, 6),
    DOTS("Dots & Boxes", "Draw lines. Close a box to score and go again!", 2, 4),
    TRIVIA("Buzzer Trivia", "Answer fast! First right answer gets a bonus.", 1, 8),
    PLATES("License Plate Hunt", "Spot plates from other places. Tap one first to claim it!", 1, 8),
    TAP_RACE("Tap Race", "Tap as fast as you can for 10 seconds!", 1, 8),
    COLORING("Co-op Coloring", "Color a picture together, all at once.", 1, 8),
}

@Serializable enum class GamePhase { LOBBY, PLAYING, FINISHED }

@Serializable
data class Player(
    val id: String,
    val name: String,
    /** Index into the player colour palette. */
    val color: Int,
    val score: Int = 0,
    /** Disconnected: turns skip them until they're back. */
    val away: Boolean = false,
)

/** Car Bingo: everyone has their own card; marks are on the honour system. */
@Serializable
data class BingoCard(val playerId: String, val items: List<Int>, val marked: List<Boolean>)

/** Memory Match. Hidden cards are null in [shown]; HQ keeps the layout to itself. */
@Serializable
data class MemoryBoard(
    val cols: Int,
    val shown: List<Int?>,
    /** Player who matched each card, or null. */
    val matchedBy: List<String?>,
)

/** Dots & Boxes on a grid of [rows] × [cols] boxes. Lines hold the id of who drew them. */
@Serializable
data class DotsBoard(
    val rows: Int,
    val cols: Int,
    /** (rows + 1) × cols horizontal lines, row by row. */
    val hLines: List<String?>,
    /** rows × (cols + 1) vertical lines, row by row. */
    val vLines: List<String?>,
    val boxes: List<String?>,
)

@Serializable
data class TriviaRound(
    val number: Int,
    val total: Int,
    val question: String,
    val choices: List<String>,
    /** HQ clock (ns) when answering closes. */
    val deadlineNs: Long,
    /** Who has answered (what they picked stays secret until the reveal). */
    val answered: List<String> = emptyList(),
    val revealing: Boolean = false,
    /** Only filled in during the reveal. */
    val correct: Int = -1,
    val picks: Map<String, Int> = emptyMap(),
    val fastest: String? = null,
)

/** License Plate Hunt: who claimed each place in [GameContent.plates] (null = not spotted yet). */
@Serializable
data class PlateBoard(val claimedBy: List<String?>)

/** Tap Race. Times are HQ's clock; taps count only between [startNs] and [endNs]. */
@Serializable
data class TapRace(val startNs: Long, val endNs: Long, val taps: Map<String, Int> = emptyMap())

/** Co-op Coloring: a [cols] × [rows] grid. Cells hold a colour index (-1 = blank). */
@Serializable
data class ColoringCanvas(val cols: Int, val rows: Int, val cells: List<Int>, val template: Int = 0)

/** Trip champion tally: wins per player name since the parent last reset it. */
@Serializable
data class TallyEntry(val name: String, val wins: Int)

@Serializable @SerialName("game")
data class GameState(
    val epoch: Long = 0,
    val kind: GameKind? = null,
    val phase: GamePhase = GamePhase.LOBBY,
    /** Who opened the lobby (may press Start). */
    val hostId: String = "",
    val hostName: String = "",
    val players: List<Player> = emptyList(),
    /** Whose turn it is (Memory, Dots). */
    val turn: String? = null,
    val winners: List<String> = emptyList(),
    val bingo: List<BingoCard> = emptyList(),
    val memory: MemoryBoard? = null,
    val dots: DotsBoard? = null,
    val trivia: TriviaRound? = null,
    /** The lobby's choice: trivia level (0 easy, 1 hard) or coloring picture ([GameContent.coloringTemplates]). */
    val option: Int = 0,
    val plates: PlateBoard? = null,
    val race: TapRace? = null,
    val canvas: ColoringCanvas? = null,
    /** Filled in by HQ. */
    val tally: List<TallyEntry> = emptyList(),
) : Msg

@Serializable
enum class GameActionType {
    /** Open a lobby for [GameAction.kind] (Navigator/HQ). */
    OPEN,
    JOIN,
    LEAVE,
    /** Start the game from the lobby (host, Navigator or HQ). */
    START,
    /**
     * A move: Bingo square, Memory card, Dots line ([GameAction.horizontal] + index), Trivia answer,
     * plate to claim, Tap Race tap count so far, or Coloring paint ([GameAction.values]).
     */
    MOVE,
    /** Same game, same players, fresh board. */
    PLAY_AGAIN,
    /** Close the game (host, Navigator or HQ). */
    END,
    /** Lobby choice ([GameAction.index]): trivia level, coloring picture. */
    OPTION,
    /** Wrap up a game that doesn't end by itself (License Plate Hunt, Co-op Coloring). */
    FINISH,
}

@Serializable @SerialName("gameAction")
data class GameAction(
    val action: GameActionType,
    val kind: GameKind? = null,
    val index: Int = -1,
    val horizontal: Boolean = false,
    /** Coloring: colour index then the cells to paint. */
    val values: List<Int> = emptyList(),
) : Msg
