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
) : Msg

@Serializable
enum class GameActionType {
    /** Open a lobby for [GameAction.kind] (Navigator/HQ). */
    OPEN,
    JOIN,
    LEAVE,
    /** Start the game from the lobby (host, Navigator or HQ). */
    START,
    /** A move: Bingo square, Memory card, Dots line ([GameAction.horizontal] + index), or Trivia answer. */
    MOVE,
    /** Same game, same players, fresh board. */
    PLAY_AGAIN,
    /** Close the game (host, Navigator or HQ). */
    END,
}

@Serializable @SerialName("gameAction")
data class GameAction(
    val action: GameActionType,
    val kind: GameKind? = null,
    val index: Int = -1,
    val horizontal: Boolean = false,
) : Msg
