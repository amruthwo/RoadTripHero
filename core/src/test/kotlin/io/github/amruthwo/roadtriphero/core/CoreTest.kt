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
