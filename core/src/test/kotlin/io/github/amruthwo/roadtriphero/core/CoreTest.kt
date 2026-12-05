// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.math.abs

class ClockSyncTest {
    @Test
    fun `recovers offset despite asymmetric jittery latency`() {
        val trueOffset = 123_456_789_000L // HQ clock is ahead by ~123 s
        val rnd = Random(42)
        val sync = ClockSync()
        var local = 1_000_000_000L
        repeat(40) {
            val up = 2_000_000L + (if (rnd.nextInt(3) == 0) rnd.nextLong(0, 150_000_000) else rnd.nextLong(0, 1_000_000))
            val down = 2_000_000L + (if (rnd.nextInt(3) == 0) rnd.nextLong(0, 150_000_000) else rnd.nextLong(0, 1_000_000))
            val t0 = local
            val t1 = t0 + up + trueOffset
            val t2 = t1 + 50_000
            val t3 = t2 - trueOffset + down
            sync.addSample(t0, t1, t2, t3)
            local = t3 + 100_000_000
        }
        assertTrue(sync.isReady)
        val errMs = abs(sync.offsetNs - trueOffset) / 1e6
        assertTrue(errMs < 1.0, "offset error $errMs ms")
    }
}

class PlaybackStateTest {
    private val media = MediaInfo("a", "A", durationMs = 60_000, path = "/media/a")

    @Test
    fun `paused state holds position`() {
        val s = PlaybackState(media = media, playing = false, anchorServerNs = 0, anchorPositionMs = 5_000)
        assertEquals(5_000, s.positionAt(10_000_000_000))
    }

    @Test
    fun `playing state advances and holds before anchor and clamps at end`() {
        val s = PlaybackState(media = media, playing = true, anchorServerNs = 1_000_000_000, anchorPositionMs = 5_000)
        assertEquals(5_000, s.positionAt(500_000_000))
        assertEquals(7_000, s.positionAt(3_000_000_000))
        assertEquals(60_000, s.positionAt(1_000_000_000_000))
    }
}

class DriftControllerTest {
    @Test
    fun `small error is ignored, moderate error adjusts speed, large error seeks`() {
        val d = DriftController()
        assertIs<DriftController.Action.None>(d.update(5.0, 10_000, 0))
        val slow = d.update(100.0, 10_000, 100)
        assertIs<DriftController.Action.SetSpeed>(slow)
        assertTrue(slow.speed < 1f)
        val seek = d.update(-1000.0, 10_000, 200)
        assertIs<DriftController.Action.Seek>(seek)
        assertTrue(seek.positionMs > 10_000)
        // During settle, nothing happens.
        assertIs<DriftController.Action.None>(d.update(-1000.0, 10_000, 300))
    }

    @Test
    fun `speed returns to normal once inside deadband`() {
        val d = DriftController()
        d.update(50.0, 0, 0)
        val back = d.update(3.0, 0, 100)
        assertEquals(DriftController.Action.SetSpeed(1.0f), back)
    }

    @Test
    fun `learns seek latency`() {
        val d = DriftController()
        val before = d.seekLatencyMs
        d.update(-2000.0, 10_000, 0) // seek
        d.update(-100.0, 12_000, 2_000) // landed 100 ms late -> aim further ahead
        assertTrue(d.seekLatencyMs > before)
    }

    @Test
    fun `simulated slow device converges within 30 ms`() {
        // Device clock runs 0.3% slow relative to HQ; seeks land 600 ms late.
        val d = DriftController()
        var actual = 0.0
        var speed = 1.0
        var pendingSeek: Pair<Long, Double>? = null
        var lastErr = 0.0
        for (step in 0 until 1200) { // 100 ms steps -> 120 s
            val now = step * 100L
            val expected = now.toDouble() + 3000
            pendingSeek?.let { (at, target) -> if (now - at >= 600) { actual = target; pendingSeek = null } }
            if (pendingSeek == null) actual += 100 * speed * 0.997
            lastErr = actual - expected
            when (val a = d.update(lastErr, expected.toLong(), now)) {
                is DriftController.Action.SetSpeed -> speed = a.speed.toDouble()
                is DriftController.Action.Seek -> pendingSeek = now to a.positionMs.toDouble() + 0.0
                DriftController.Action.None -> {}
            }
        }
        assertTrue(abs(lastErr) < 30, "final error $lastErr")
    }
}

class WireTest {
    @Test
    fun `round trips and tolerates unknown fields and types`() {
        val m = Command(CommandAction.SEEK, positionMs = 42)
        assertEquals(m, Wire.decode(Wire.encode(m)))
        val withExtra = Wire.encode(m).dropLast(1) + ",\"future\":1}"
        assertEquals(m, Wire.decode(withExtra))
        assertEquals(null, Wire.decode("{\"t\":\"from_the_future\"}"))
        assertEquals(null, Wire.decode("garbage"))
    }
}

class VersionsTest {
    @Test
    fun compare() {
        assertTrue(Versions.isNewer("v0.2.0", "0.1.9"))
        assertTrue(Versions.isNewer("1.0", "0.9.9-debug"))
        assertFalse(Versions.isNewer("v0.1.0", "0.1.0"))
        assertFalse(Versions.isNewer("0.1.0", "0.1.1"))
    }
}

class RoleTest {
    @Test
    fun permissions() {
        assertTrue(Role.NAVIGATOR.allows(CommandAction.SEEK))
        assertFalse(Role.PASSENGER.allows(CommandAction.SEEK))
        assertTrue(Role.PASSENGER.allows(CommandAction.PLAY))
        assertFalse(Role.CAR_SEAT.allows(CommandAction.PLAY))
        assertTrue(FriendlyNames.forId("abc").contains(' '))
    }
}

class CatalogTest {
    @Test
    fun `catalog round trips and only navigators manage the playlist`() {
        val c = Catalog(
            library = listOf(MediaInfo("a", "A", 1000, "/media/a")),
            playlist = listOf("a", "a"), currentIndex = 1,
            bookmarks = listOf(Bookmark("b1", "a", "A", 500, "Gas stop", 0)),
        )
        assertEquals(c, Wire.decode(Wire.encode(c)))
        assertTrue(Role.NAVIGATOR.allows(CommandAction.QUEUE_MOVE))
        assertFalse(Role.PASSENGER.allows(CommandAction.BOOKMARK_ADD))
    }
}

class DriftSmoothnessTest {
    @Test
    fun `a steady 40 ms error is fixed with exactly two speed changes`() {
        val d = DriftController()
        var err = 40.0
        var speed = 1.0
        var changes = 0
        for (step in 0 until 100) {
            err += (speed - 1.0) * 100 // 100 ms per step
            when (val a = d.update(err, 0, step * 100L)) {
                is DriftController.Action.SetSpeed -> { speed = a.speed.toDouble(); changes++ }
                else -> {}
            }
        }
        assertEquals(2, changes)
        assertTrue(abs(err) < 10, "final error $err")
    }
}

class FoldersTest {
    private fun m(id: String, folder: String, title: String = id) = MediaInfo(id, title, 1000, "/media/$id", folder)

    @Test
    fun `natural order puts episode 2 before episode 10`() {
        val names = listOf("Episode 10", "episode 2", "Episode 1", "Bonus")
        assertEquals(listOf("Bonus", "Episode 1", "episode 2", "Episode 10"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun `lists subfolders and videos and collects whole folders`() {
        val lib = listOf(
            m("a", ""), m("b", "Shows"), m("c", "Shows/Bluey", "Ep 10"), m("d", "Shows/Bluey", "Ep 2"),
            m("e", "Shows/Bluey Extras"), m("f", "Movies"),
        )
        val (folders, vids) = Folders.list(lib, "")
        assertEquals(listOf("Movies", "Shows"), folders.map { it.name })
        assertEquals(4, folders.first { it.name == "Shows" }.videoCount)
        assertEquals(listOf("a"), vids.map { it.id })
        val (sub, _) = Folders.list(lib, "Shows")
        assertEquals(listOf("Bluey", "Bluey Extras"), sub.map { it.name })
        // "Shows/Bluey" must not swallow "Shows/Bluey Extras"; episodes in natural order.
        assertEquals(listOf("d", "c"), Folders.allIn(lib, "Shows/Bluey").map { it.id })
        assertEquals("Shows", Folders.parent("Shows/Bluey"))
    }
}

class GeoTest {
    @Test
    fun `decodes the reference polyline`() {
        // Example from Google's polyline algorithm docs.
        val pts = Geo.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-5); assertEquals(-120.2, pts[0].lon, 1e-5)
        assertEquals(43.252, pts[2].lat, 1e-5); assertEquals(-126.453, pts[2].lon, 1e-5)
    }

    @Test
    fun `distance between two cities is about right`() {
        // Seattle to Portland is roughly 234 km in a straight line.
        val d = Geo.distanceMeters(LatLng(47.6062, -122.3321), LatLng(45.5152, -122.6784))
        assertTrue(d in 230_000.0..238_000.0, "got $d")
    }

    @Test
    fun `locates a position along a route and splits what is left`() {
        // A straight road east along the equator, ~111 km, taking an hour.
        val route = Route(listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.5), LatLng(0.0, 1.0)), totalMeters = 111_195.0, totalSeconds = 3600.0)
        val fix = route.locate(LatLng(0.001, 0.25)) // a quarter of the way, ~110 m north of the road
        assertTrue(abs(fix.offRouteMeters - 110) < 5, "off ${fix.offRouteMeters}")
        assertEquals(0.25f, route.progress(fix), 0.01f)
        val (m, s) = route.remaining(fix)
        assertEquals(83_396.0, m, 500.0)
        assertEquals(2700.0, s.toDouble(), 30.0)
    }

    @Test
    fun `friendly text`() {
        assertEquals("about 25 minutes", TripText.duration(24 * 60 + 10))
        assertEquals("about 1 hour 15 min", TripText.duration(77 * 60))
        assertEquals("about 2 hours", TripText.duration(120 * 60))
        assertEquals("42 miles", TripText.distance(42 * 1609.344, miles = true))
        assertEquals("3.5 km", TripText.distance(3500.0, miles = false))
        assertEquals("almost there", TripText.distance(100.0, miles = true))
    }
}

class GameEngineTest {
    private var now = 0L
    private fun engine() = GameEngine({ now }, kotlin.random.Random(42))
    private val nav = GameEngine.Who("nav", "Ellie", canStart = true, canPlay = true)
    private val pass = GameEngine.Who("pass", "Sam", canStart = false, canPlay = true)
    private val seat = GameEngine.Who("seat", "Baby", canStart = false, canPlay = false)

    private fun GameEngine.act(w: GameEngine.Who, t: GameActionType, index: Int = -1, kind: GameKind? = null, h: Boolean = false) =
        handle(w, GameAction(t, kind, index, h))

    private fun lobby(kind: GameKind): GameEngine = engine().apply {
        act(nav, GameActionType.OPEN, kind = kind)
        act(pass, GameActionType.JOIN)
    }

    @Test
    fun `roles decide who can open, join and start`() {
        val e = engine()
        assertTrue(!e.act(pass, GameActionType.OPEN, kind = GameKind.BINGO), "passenger can't open")
        assertTrue(e.act(nav, GameActionType.OPEN, kind = GameKind.BINGO))
        assertTrue(!e.act(seat, GameActionType.JOIN), "car seat can't join")
        assertTrue(e.act(pass, GameActionType.JOIN))
        assertTrue(!e.act(pass, GameActionType.START), "passenger can't start")
        assertTrue(e.act(nav, GameActionType.START))
        assertEquals(GamePhase.PLAYING, e.state.phase)
        assertEquals(listOf(0, 1), e.state.players.map { it.color })
    }

    @Test
    fun `bingo line wins`() {
        val e = lobby(GameKind.BINGO); e.act(nav, GameActionType.START)
        assertEquals(2, e.state.bingo.size)
        for (c in 0 until 3) e.act(pass, GameActionType.MOVE, c)
        assertEquals(GamePhase.PLAYING, e.state.phase)
        e.act(pass, GameActionType.MOVE, 3) // top row complete
        assertEquals(GamePhase.FINISHED, e.state.phase)
        assertEquals(listOf("pass"), e.state.winners)
        now += GameEngine.FINISHED_CLOSE_NS
        assertTrue(e.tick())
        assertEquals(null, e.state.kind, "a finished game closes by itself")
        assertTrue(GameEngine.bingoLine(List(16) { it % 5 == 0 }), "diagonal")
    }

    @Test
    fun `memory match keeps the turn and a miss flips back`() {
        val e = lobby(GameKind.MEMORY); e.act(nav, GameActionType.START)
        val n = e.state.memory!!.shown.size
        assertEquals(16, n)
        // Peek at faces by flipping: find a pair by trying card 0 against the others.
        assertTrue(!e.act(pass, GameActionType.MOVE, 0), "not pass's turn")
        e.act(nav, GameActionType.MOVE, 0)
        val face0 = e.state.memory!!.shown[0]!!
        // Flip a non-matching card: find one by trial on a copy is hard, so just flip 1 and check both outcomes.
        e.act(nav, GameActionType.MOVE, 1)
        val face1 = e.state.memory!!.shown[1]!!
        if (face0 == face1) {
            assertEquals("nav", e.state.turn); assertEquals(1, e.state.players.first { it.id == "nav" }.score)
        } else {
            assertTrue(!e.act(nav, GameActionType.MOVE, 2), "no flips while showing a miss")
            now += GameEngine.MEMORY_SHOW_NS
            assertTrue(e.tick())
            assertEquals(null, e.state.memory!!.shown[0]); assertEquals(null, e.state.memory!!.shown[1])
            assertEquals("pass", e.state.turn)
        }
    }

    @Test
    fun `dots closing a box scores and goes again`() {
        val e = lobby(GameKind.DOTS); e.act(nav, GameActionType.START)
        val b = e.state.dots!!
        assertEquals(4, b.rows)
        // Box (0,0): top h0, bottom h4, left v0, right v1.
        e.act(nav, GameActionType.MOVE, 0, h = true);  assertEquals("pass", e.state.turn)
        e.act(pass, GameActionType.MOVE, 4, h = true); assertEquals("nav", e.state.turn)
        e.act(nav, GameActionType.MOVE, 0, h = false); assertEquals("pass", e.state.turn)
        e.act(pass, GameActionType.MOVE, 1, h = false) // closes it
        assertEquals("pass", e.state.dots!!.boxes[0])
        assertEquals(1, e.state.players.first { it.id == "pass" }.score)
        assertEquals("pass", e.state.turn, "closing a box gives another turn")
        assertTrue(!e.act(pass, GameActionType.MOVE, 1, h = false), "can't redraw a line")
    }

    @Test
    fun `trivia scores right answers with a bonus for the fastest, then moves on`() {
        val e = lobby(GameKind.TRIVIA); e.act(nav, GameActionType.START)
        val t = e.state.trivia!!
        assertEquals(1, t.number); assertEquals(4, t.choices.size)
        // Both answer the same choice; reveal happens once everyone has answered.
        e.act(pass, GameActionType.MOVE, 0)
        assertEquals(listOf("pass"), e.state.trivia!!.answered)
        e.act(nav, GameActionType.MOVE, 0)
        val r = e.state.trivia!!
        assertTrue(r.revealing)
        val right = r.correct == 0
        assertEquals(if (right) 2 else 0, e.state.players.first { it.id == "pass" }.score, "first right gets 1 + 1")
        assertEquals(if (right) 1 else 0, e.state.players.first { it.id == "nav" }.score)
        now += GameEngine.TRIVIA_REVEAL_NS
        e.tick()
        assertEquals(2, e.state.trivia!!.number)
        // Nobody answers: time runs out, then the reveal.
        now += GameEngine.TRIVIA_ANSWER_NS
        e.tick()
        assertTrue(e.state.trivia!!.revealing)
    }

    @Test
    fun `turns skip a player who drops out`() {
        val e = lobby(GameKind.DOTS); e.act(nav, GameActionType.START)
        assertEquals("nav", e.state.turn)
        e.setAway("nav", true)
        assertEquals("pass", e.state.turn)
        e.act(pass, GameActionType.MOVE, 0, h = true)
        assertEquals("pass", e.state.turn, "only player left keeps the turn")
    }

    @Test
    fun `trivia level is a lobby option for runners only`() {
        val e = lobby(GameKind.TRIVIA)
        assertTrue(!e.act(pass, GameActionType.OPTION, 1), "passenger can't change it")
        assertTrue(e.act(nav, GameActionType.OPTION, 1))
        assertEquals(1, e.state.option)
        e.act(nav, GameActionType.START)
        val q = e.state.trivia!!.question
        assertTrue(GameContent.triviaHard.any { it.text == q }, "hard questions")
    }

    @Test
    fun `plates are claimed once, can be let go, and finish picks the top spotter`() {
        val e = lobby(GameKind.PLATES); e.act(nav, GameActionType.START)
        assertTrue(e.act(pass, GameActionType.MOVE, 4))
        assertTrue(!e.act(nav, GameActionType.MOVE, 4), "already claimed")
        e.act(nav, GameActionType.MOVE, 5); e.act(nav, GameActionType.MOVE, 6)
        assertTrue(e.act(nav, GameActionType.MOVE, 6), "let go of a mistake")
        assertEquals(1, e.state.players.first { it.id == "nav" }.score)
        e.act(pass, GameActionType.MOVE, 7)
        assertTrue(!e.act(pass, GameActionType.FINISH), "passenger can't finish")
        e.act(nav, GameActionType.FINISH)
        assertEquals(GamePhase.FINISHED, e.state.phase)
        assertEquals(listOf("pass"), e.state.winners)
    }

    @Test
    fun `tap race counts taps only during the race`() {
        val e = lobby(GameKind.TAP_RACE); e.act(nav, GameActionType.START)
        assertTrue(!e.act(pass, GameActionType.MOVE, 3), "too early")
        now += GameEngine.RACE_COUNTDOWN_NS
        assertTrue(e.act(pass, GameActionType.MOVE, 30))
        assertTrue(!e.act(pass, GameActionType.MOVE, 20), "counts only go up")
        e.act(nav, GameActionType.MOVE, 25)
        now += GameEngine.RACE_LENGTH_NS + GameEngine.RACE_LATE_NS + 1
        assertTrue(!e.act(nav, GameActionType.MOVE, 99), "too late")
        assertTrue(!e.tick()); now += GameEngine.RACE_SETTLE_NS
        assertTrue(e.tick())
        assertEquals(GamePhase.FINISHED, e.state.phase)
        assertEquals(listOf("pass"), e.state.winners)
        assertEquals(30, e.state.players.first { it.id == "pass" }.score)
    }

    @Test
    fun `coloring paints cells for everyone and uses the chosen picture`() {
        val e = lobby(GameKind.COLORING)
        e.act(nav, GameActionType.OPTION, 2)
        e.act(nav, GameActionType.START)
        val c = e.state.canvas!!
        assertEquals(2, c.template)
        assertTrue(e.handle(pass, GameAction(GameActionType.MOVE, values = listOf(3, 0, 1, 2))))
        assertEquals(listOf(3, 3, 3, -1), e.state.canvas!!.cells.take(4))
        assertTrue(e.handle(nav, GameAction(GameActionType.MOVE, values = listOf(-1, 1))), "eraser")
        assertEquals(-1, e.state.canvas!!.cells[1])
        assertTrue(!e.handle(nav, GameAction(GameActionType.MOVE, values = listOf(99, 1))), "bad colour")
        e.act(nav, GameActionType.FINISH)
        assertEquals(GamePhase.FINISHED, e.state.phase)
    }

    @Test
    fun `content is sane`() {
        for (q in GameContent.trivia + GameContent.triviaHard) {
            assertEquals(3, q.wrong.size, q.text)
            assertTrue(q.answer !in q.wrong, q.text)
        }
        assertEquals(64, GameContent.plates.size)
        assertEquals("Alberta", GameContent.plates[GameContent.FIRST_CANADIAN_PLATE])
        assertTrue(GameContent.bingoSpots.size >= 16)
    }
}

class ScreenLimitsTest {
    @Test
    fun `folder limits allow the folder and everything under it`() {
        val all = DeviceConfig(name = "a")
        assertTrue(all.allows("Movies/Scary"))
        val little = DeviceConfig(name = "b", folders = listOf("Kids/Little ones"))
        assertTrue(little.allows("Kids/Little ones"))
        assertTrue(little.allows("Kids/Little ones/Bluey"))
        assertTrue(!little.allows("Kids"))
        assertTrue(!little.allows("Kids/Little ones 2"))
        assertTrue(!little.allows(""))
    }

    @Test
    fun `notices and own-show states survive the wire, and old peers ignore new fields`() {
        val n = Notice(5, NoticeKind.REST_STOP, "Rest stop!", "🚻")
        assertEquals(n, Wire.decode(Wire.encode(n)))
        val s = PlaybackState(epoch = 3, channel = "tab1")
        assertEquals(s, Wire.decode(Wire.encode(s)))
        // A message from an older HQ (no channel/folders) still decodes with defaults.
        val old = Wire.decode("""{"t":"config","config":{"name":"x"}}""") as ConfigUpdate
        assertEquals(emptyList(), old.config.folders)
        assertTrue(!old.config.ownShow)
    }
}

class LibrarySearchTest {
    private fun m(title: String, folder: String = "") = MediaInfo(id = title + folder, title = title, durationMs = 1, path = "/media/x", folder = folder)

    @Test
    fun matchesWordsInTitleAndFolder() {
        val lib = listOf(m("Pokémon: The Movie"), m("Episode 3", "Bluey/Season 2"), m("Episode 3", "Bluey/Season 1"), m("Cars"))
        assertEquals(listOf("Pokémon: The Movie"), Folders.search(lib, "pokemon movie").map { it.title })
        assertEquals(listOf("Bluey/Season 2"), Folders.search(lib, "bluey  season 2 ep").map { it.folder })
        assertEquals(2, Folders.search(lib, "EPISODE").size)
        assertTrue(Folders.search(lib, "   ").isEmpty())
        assertTrue(Folders.search(lib, "trucks").isEmpty())
    }
}
