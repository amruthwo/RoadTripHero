// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlin.random.Random

/**
 * Runs the games on HQ. Not thread-safe: HQ calls it under one lock.
 * Every change bumps [GameState.epoch]; HQ broadcasts the state when [handle] or [tick] returns true.
 */
class GameEngine(private val nowNs: () -> Long, private val random: Random = Random.Default) {
    /** Who's acting, and what their role lets them do. */
    data class Who(val id: String, val name: String, val canStart: Boolean, val canPlay: Boolean, val joinOnOpen: Boolean = canPlay)

    var state = GameState()
        private set

    // Secrets HQ keeps from the screens.
    private var memoryLayout: List<Int> = emptyList()
    private var memoryFirst = -1
    private var memorySecond = -1
    private var memoryHideAtNs = 0L
    private var triviaQuestions: List<GameContent.Question> = emptyList()
    private var triviaCorrect = -1
    private var triviaRevealUntilNs = 0L
    /** Questions already asked this trip, per level, so they don't repeat soon. */
    private val usedQuestions = mutableMapOf<Int, MutableSet<Int>>()

    private var finishedAtNs = 0L

    private fun set(s: GameState): Boolean {
        if (s.phase == GamePhase.FINISHED && state.phase != GamePhase.FINISHED) finishedAtNs = nowNs()
        state = s.copy(epoch = state.epoch + 1)
        return true
    }

    fun handle(who: Who, a: GameAction): Boolean {
        val s = state
        val inGame = s.players.any { it.id == who.id }
        val mayRun = who.canStart || who.id == s.hostId
        return when (a.action) {
            GameActionType.OPEN -> {
                val kind = a.kind ?: return false
                if (!who.canStart || s.phase == GamePhase.PLAYING && s.kind != null) return false
                set(GameState(kind = kind, phase = GamePhase.LOBBY, hostId = who.id, hostName = who.name,
                    players = if (who.canPlay && who.joinOnOpen) listOf(Player(who.id, who.name, 0)) else emptyList()))
            }
            GameActionType.JOIN -> {
                val kind = s.kind ?: return false
                if (s.phase != GamePhase.LOBBY || !who.canPlay || inGame || s.players.size >= kind.maxPlayers) return false
                set(s.copy(players = s.players + Player(who.id, who.name, nextColor(s.players))))
            }
            GameActionType.LEAVE -> {
                if (!inGame) return false
                if (s.phase == GamePhase.LOBBY) {
                    val left = s.players.filter { it.id != who.id }
                    if (left.isEmpty() && who.id == s.hostId) set(GameState()) else set(s.copy(players = left))
                } else setAway(who.id, true)
            }
            GameActionType.START -> {
                val kind = s.kind ?: return false
                if (s.phase != GamePhase.LOBBY || !mayRun || s.players.size < kind.minPlayers) return false
                start(kind, s.players)
            }
            GameActionType.PLAY_AGAIN -> {
                val kind = s.kind ?: return false
                if (s.phase != GamePhase.FINISHED || !mayRun) return false
                val here = s.players.filter { !it.away }.map { it.copy(score = 0) }
                if (here.size < kind.minPlayers) return false
                start(kind, here)
            }
            GameActionType.END -> if (mayRun && s.kind != null) set(GameState()) else false
            GameActionType.OPTION -> {
                val max = when (s.kind) {
                    GameKind.TRIVIA -> 1
                    GameKind.COLORING -> GameContent.coloringTemplates.size - 1
                    else -> return false
                }
                if (s.phase != GamePhase.LOBBY || !mayRun || a.index !in 0..max || a.index == s.option) return false
                set(s.copy(option = a.index))
            }
            GameActionType.FINISH -> {
                if (s.phase != GamePhase.PLAYING || !mayRun) return false
                when (s.kind) {
                    GameKind.PLATES -> set(s.copy(phase = GamePhase.FINISHED, winners = topScorers(s.players).takeIf { s.players.any { it.score > 0 } } ?: emptyList()))
                    GameKind.COLORING -> set(s.copy(phase = GamePhase.FINISHED, winners = emptyList()))
                    else -> false
                }
            }
            GameActionType.MOVE -> {
                if (s.phase != GamePhase.PLAYING || !inGame) return false
                when (s.kind) {
                    GameKind.BINGO -> bingoMark(who.id, a.index)
                    GameKind.MEMORY -> memoryFlip(who.id, a.index)
                    GameKind.DOTS -> dotsLine(who.id, a.horizontal, a.index)
                    GameKind.TRIVIA -> triviaAnswer(who.id, a.index)
                    GameKind.PLATES -> plateClaim(who.id, a.index)
                    GameKind.TAP_RACE -> raceTaps(who.id, a.index)
                    GameKind.COLORING -> paint(a.values)
                    null -> false
                }
            }
        }
    }

    /** Timers: Memory flips mismatches back; Trivia closes and reveals questions. */
    fun tick(): Boolean {
        val s = state
        val now = nowNs()
        // A finished game nobody closes ends by itself (so the show can carry on).
        if (s.phase == GamePhase.FINISHED) return if (now - finishedAtNs >= FINISHED_CLOSE_NS) set(GameState()) else false
        if (s.phase != GamePhase.PLAYING) return false
        return when (s.kind) {
            GameKind.MEMORY -> if (memorySecond >= 0 && now >= memoryHideAtNs) {
                val shown = s.memory!!.shown.toMutableList()
                shown[memoryFirst] = null; shown[memorySecond] = null
                memoryFirst = -1; memorySecond = -1
                set(s.copy(memory = s.memory.copy(shown = shown), turn = nextTurn(s, s.turn)))
            } else false
            GameKind.TRIVIA -> {
                val t = s.trivia ?: return false
                when {
                    !t.revealing && now >= t.deadlineNs -> reveal()
                    t.revealing && now >= triviaRevealUntilNs -> nextQuestion()
                    else -> false
                }
            }
            GameKind.TAP_RACE -> {
                val r = s.race ?: return false
                if (now < r.endNs + RACE_SETTLE_NS) return false
                val players = s.players.map { it.copy(score = r.taps[it.id] ?: 0) }
                val winners = if (players.any { it.score > 0 }) topScorers(players) else emptyList()
                set(s.copy(phase = GamePhase.FINISHED, players = players, winners = winners))
            }
            else -> false
        }
    }

    /** A player disconnected (or came back). Turns skip players who are away. */
    fun setAway(id: String, away: Boolean): Boolean {
        val s = state
        if (s.players.none { it.id == id && it.away != away }) return false
        var next = s.copy(players = s.players.map { if (it.id == id) it.copy(away = away) else it })
        if (away && next.phase == GamePhase.LOBBY) next = next.copy(players = next.players.filter { it.id != id })
        if (away && next.turn == id && next.phase == GamePhase.PLAYING) {
            if (next.kind == GameKind.MEMORY && memoryFirst >= 0 && memorySecond < 0) {
                val shown = next.memory!!.shown.toMutableList(); shown[memoryFirst] = null; memoryFirst = -1
                next = next.copy(memory = next.memory.copy(shown = shown))
            }
            if (memorySecond < 0) next = next.copy(turn = nextTurn(next, id))
        }
        set(next)
        if (next.kind == GameKind.TRIVIA && next.phase == GamePhase.PLAYING) maybeRevealEarly()
        return true
    }

    // ------------------------------------------------------------------ starting

    private fun start(kind: GameKind, players: List<Player>): Boolean {
        val ps = players.map { it.copy(score = 0) }
        memoryFirst = -1; memorySecond = -1
        triviaPicks.clear(); triviaFastest = null
        val base = state.copy(phase = GamePhase.PLAYING, players = ps, winners = emptyList(), turn = null,
            bingo = emptyList(), memory = null, dots = null, trivia = null, plates = null, race = null, canvas = null)
        return when (kind) {
            GameKind.BINGO -> set(base.copy(bingo = ps.map { p ->
                BingoCard(p.id, GameContent.bingoSpots.indices.shuffled(random).take(BINGO_CELLS), List(BINGO_CELLS) { false })
            }))
            GameKind.MEMORY -> {
                val pairs = when { ps.size <= 2 -> 8; ps.size <= 4 -> 10; else -> 12 }
                val faces = GameContent.memoryFaces.indices.shuffled(random).take(pairs)
                memoryLayout = (faces + faces).shuffled(random)
                set(base.copy(turn = ps.first().id, memory = MemoryBoard(4, List(memoryLayout.size) { null }, List(memoryLayout.size) { null })))
            }
            GameKind.DOTS -> {
                val (r, c) = if (ps.size <= 2) 4 to 4 else 5 to 5
                set(base.copy(turn = ps.first().id, dots = DotsBoard(r, c,
                    List((r + 1) * c) { null }, List(r * (c + 1)) { null }, List(r * c) { null })))
            }
            GameKind.PLATES -> set(base.copy(plates = PlateBoard(List(GameContent.plates.size) { null })))
            GameKind.TAP_RACE -> {
                val start = nowNs() + RACE_COUNTDOWN_NS
                set(base.copy(race = TapRace(start, start + RACE_LENGTH_NS)))
            }
            GameKind.COLORING -> set(base.copy(canvas = ColoringCanvas(GameContent.COLORING_COLS, GameContent.COLORING_ROWS,
                List(GameContent.COLORING_COLS * GameContent.COLORING_ROWS) { -1 }, state.option)))
            GameKind.TRIVIA -> {
                val level = state.option
                val bank = GameContent.trivia(level)
                val used = usedQuestions.getOrPut(level) { mutableSetOf() }
                var fresh = bank.indices.filter { it !in used }
                if (fresh.size < TRIVIA_ROUND) { used.clear(); fresh = bank.indices.toList() }
                val pick = fresh.shuffled(random).take(TRIVIA_ROUND)
                used += pick
                triviaQuestions = pick.map { bank[it] }
                state = base.copy(epoch = state.epoch)
                askQuestion(0)
            }
        }
    }

    // ------------------------------------------------------------------ License Plate Hunt

    private fun plateClaim(id: String, index: Int): Boolean {
        val s = state
        val b = s.plates ?: return false
        if (index !in b.claimedBy.indices) return false
        val owner = b.claimedBy[index]
        val delta = when (owner) {
            null -> 1
            id -> -1 // tapped by mistake: let go of it
            else -> return false
        }
        val claimed = b.claimedBy.toMutableList().also { it[index] = if (owner == null) id else null }
        return set(s.copy(plates = PlateBoard(claimed),
            players = s.players.map { if (it.id == id) it.copy(score = it.score + delta) else it }))
    }

    // ------------------------------------------------------------------ Tap Race

    private fun raceTaps(id: String, count: Int): Boolean {
        val s = state
        val r = s.race ?: return false
        val now = nowNs()
        if (now < r.startNs || now > r.endNs + RACE_LATE_NS) return false
        val c = count.coerceIn(0, RACE_MAX_TAPS)
        if (c <= (r.taps[id] ?: 0)) return false
        return set(s.copy(race = r.copy(taps = r.taps + (id to c))))
    }

    // ------------------------------------------------------------------ Co-op Coloring

    private fun paint(values: List<Int>): Boolean {
        val s = state
        val c = s.canvas ?: return false
        val color = values.firstOrNull() ?: return false
        if (color !in -1 until GameContent.COLORING_COLORS) return false
        val cells = c.cells.toMutableList()
        var changed = false
        for (k in values.drop(1).take(400)) {
            if (k in cells.indices && cells[k] != color) { cells[k] = color; changed = true }
        }
        return if (changed) set(s.copy(canvas = c.copy(cells = cells))) else false
    }

    private fun nextColor(players: List<Player>): Int = (0 until 8).firstOrNull { c -> players.none { it.color == c } } ?: players.size % 8

    // ------------------------------------------------------------------ Car Bingo

    private fun bingoMark(id: String, cell: Int): Boolean {
        val s = state
        val card = s.bingo.firstOrNull { it.playerId == id } ?: return false
        if (cell !in 0 until BINGO_CELLS) return false
        val marked = card.marked.toMutableList().also { it[cell] = !it[cell] }
        val cards = s.bingo.map { if (it.playerId == id) it.copy(marked = marked) else it }
        if (bingoLine(marked)) {
            return set(s.copy(bingo = cards, phase = GamePhase.FINISHED, winners = listOf(id),
                players = s.players.map { if (it.id == id) it.copy(score = it.score + 1) else it }))
        }
        return set(s.copy(bingo = cards))
    }

    // ------------------------------------------------------------------ Memory Match

    private fun memoryFlip(id: String, card: Int): Boolean {
        val s = state
        val board = s.memory ?: return false
        if (s.turn != id || memorySecond >= 0 || card !in memoryLayout.indices) return false
        if (board.shown[card] != null) return false // face up already (or matched)
        val shown = board.shown.toMutableList().also { it[card] = memoryLayout[card] }
        if (memoryFirst < 0) {
            memoryFirst = card
            return set(s.copy(memory = board.copy(shown = shown)))
        }
        val first = memoryFirst
        if (memoryLayout[first] == memoryLayout[card]) {
            memoryFirst = -1
            val matched = board.matchedBy.toMutableList().also { it[first] = id; it[card] = id }
            val players = s.players.map { if (it.id == id) it.copy(score = it.score + 1) else it }
            var next = s.copy(memory = board.copy(shown = shown, matchedBy = matched), players = players)
            if (matched.all { it != null }) next = next.copy(phase = GamePhase.FINISHED, winners = topScorers(players), turn = null)
            return set(next) // a match: same player goes again
        }
        memorySecond = card
        memoryHideAtNs = nowNs() + MEMORY_SHOW_NS
        return set(s.copy(memory = board.copy(shown = shown)))
    }

    // ------------------------------------------------------------------ Dots & Boxes

    private fun dotsLine(id: String, horizontal: Boolean, index: Int): Boolean {
        val s = state
        val b = s.dots ?: return false
        if (s.turn != id) return false
        val lines = if (horizontal) b.hLines else b.vLines
        if (index !in lines.indices || lines[index] != null) return false
        val h = b.hLines.toMutableList(); val v = b.vLines.toMutableList()
        if (horizontal) h[index] = id else v[index] = id
        // Boxes this line borders.
        val candidates = if (horizontal) {
            val r = index / b.cols; val c = index % b.cols
            listOf(r - 1 to c, r to c)
        } else {
            val r = index / (b.cols + 1); val c = index % (b.cols + 1)
            listOf(r to c - 1, r to c)
        }
        val boxes = b.boxes.toMutableList()
        var closed = 0
        for ((r, c) in candidates) {
            if (r !in 0 until b.rows || c !in 0 until b.cols) continue
            val k = r * b.cols + c
            if (boxes[k] != null) continue
            val done = h[r * b.cols + c] != null && h[(r + 1) * b.cols + c] != null &&
                v[r * (b.cols + 1) + c] != null && v[r * (b.cols + 1) + c + 1] != null
            if (done) { boxes[k] = id; closed++ }
        }
        val players = if (closed > 0) s.players.map { if (it.id == id) it.copy(score = it.score + closed) else it } else s.players
        var next = s.copy(dots = b.copy(hLines = h, vLines = v, boxes = boxes), players = players)
        next = when {
            boxes.all { it != null } -> next.copy(phase = GamePhase.FINISHED, winners = topScorers(players), turn = null)
            closed > 0 -> next // closed a box: go again
            else -> next.copy(turn = nextTurn(next, id))
        }
        return set(next)
    }

    // ------------------------------------------------------------------ Buzzer Trivia

    private fun askQuestion(n: Int): Boolean {
        val q = triviaQuestions[n]
        val choices = (q.wrong.take(3) + q.answer).shuffled(random)
        triviaCorrect = choices.indexOf(q.answer)
        return set(state.copy(trivia = TriviaRound(n + 1, triviaQuestions.size, q.text, choices, nowNs() + TRIVIA_ANSWER_NS)))
    }

    private val triviaPicks = mutableMapOf<String, Int>()
    private var triviaFastest: String? = null

    private fun triviaAnswer(id: String, choice: Int): Boolean {
        val t = state.trivia ?: return false
        if (t.revealing || id in t.answered || choice !in t.choices.indices) return false
        triviaPicks[id] = choice
        if (choice == triviaCorrect && triviaFastest == null) triviaFastest = id
        set(state.copy(trivia = t.copy(answered = t.answered + id)))
        maybeRevealEarly()
        return true
    }

    private fun maybeRevealEarly() {
        val s = state
        val t = s.trivia ?: return
        if (!t.revealing && s.players.filter { !it.away }.all { it.id in t.answered }) reveal()
    }

    private fun reveal(): Boolean {
        val s = state
        val t = s.trivia ?: return false
        val players = s.players.map { p ->
            val right = triviaPicks[p.id] == triviaCorrect
            p.copy(score = p.score + (if (right) 1 else 0) + (if (p.id == triviaFastest) 1 else 0))
        }
        triviaRevealUntilNs = nowNs() + TRIVIA_REVEAL_NS
        return set(s.copy(players = players, trivia = t.copy(revealing = true, correct = triviaCorrect,
            picks = triviaPicks.toMap(), fastest = triviaFastest)))
    }

    private fun nextQuestion(): Boolean {
        val t = state.trivia ?: return false
        triviaPicks.clear(); triviaFastest = null
        return if (t.number >= t.total) {
            set(state.copy(phase = GamePhase.FINISHED, winners = topScorers(state.players)))
        } else askQuestion(t.number)
    }

    // ------------------------------------------------------------------ helpers

    private fun nextTurn(s: GameState, from: String?): String? {
        val ps = s.players
        if (ps.isEmpty()) return null
        val start = ps.indexOfFirst { it.id == from }
        for (k in 1..ps.size) {
            val p = ps[(start + k + ps.size) % ps.size]
            if (!p.away) return p.id
        }
        return from
    }

    private fun topScorers(players: List<Player>): List<String> {
        val best = players.maxOfOrNull { it.score } ?: return emptyList()
        return players.filter { it.score == best }.map { it.id }
    }

    companion object {
        const val BINGO_SIZE = 4
        const val BINGO_CELLS = BINGO_SIZE * BINGO_SIZE
        const val TRIVIA_ROUND = 10
        const val MEMORY_SHOW_NS = 1_500_000_000L
        const val TRIVIA_ANSWER_NS = 20_000_000_000L
        const val TRIVIA_REVEAL_NS = 4_000_000_000L
        const val FINISHED_CLOSE_NS = 90_000_000_000L
        /** Tap Race: "3, 2, 1" before the start, 10 seconds of tapping, then a moment for late counts to arrive. */
        const val RACE_COUNTDOWN_NS = 3_500_000_000L
        const val RACE_LENGTH_NS = 10_000_000_000L
        const val RACE_LATE_NS = 800_000_000L
        const val RACE_SETTLE_NS = 1_200_000_000L
        const val RACE_MAX_TAPS = 250

        fun bingoLine(marked: List<Boolean>): Boolean {
            val n = BINGO_SIZE
            fun m(r: Int, c: Int) = marked[r * n + c]
            return (0 until n).any { r -> (0 until n).all { c -> m(r, c) } } ||
                (0 until n).any { c -> (0 until n).all { r -> m(r, c) } } ||
                (0 until n).all { m(it, it) } || (0 until n).all { m(it, n - 1 - it) }
        }
    }
}
